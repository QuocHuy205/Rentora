import { createHash, randomBytes } from 'node:crypto';

const expiry = [
  ['listing', 'expire_listing', 'p_listing_id'],
  ['verification', 'expire_verification', 'p_case_id'],
  ['viewing', 'expire_viewing', 'p_appointment_id'],
  ['request', 'expire_rental_request', 'p_request_id'],
  ['hold', 'expire_tenancy_holds', 'p_room_id'],
  ['initial_agreement', 'expire_initial_agreement', 'p_agreement_id'],
  ['renewal', 'expire_renewal', 'p_agreement_id'],
  ['invitation', 'expire_tenancy_invitation', 'p_invite_id'],
];

async function batch(jobs, execute) {
  const result = await Promise.allSettled(jobs.map(execute));
  return {
    claimed: result.length,
    completed: result.filter(item => item.status === 'fulfilled' && item.value !== false).length,
    interrupted: result.filter(item => item.status === 'rejected').length,
  };
}

export async function expireOperations(rpc, limit) {
  const result = {};
  for (const [kind, name, idArgument] of expiry) {
    const jobs = await rpc('list_due_operations', { p_kind: kind, p_limit: limit });
    result[kind] = await batch(jobs, job => rpc(name, {
      [idArgument]: job.id,
      ...(kind === 'hold' ? { p_property_id: job.property_id } : {}),
    }));
  }
  return result;
}

async function deliveryOutcome(send, payload, allowInvalid = false) {
  try {
    const result = await send(payload);
    if (['sent', 'retryable', 'permanent'].includes(result) || (allowInvalid && result === 'invalid_token')) return result;
    return 'retryable';
  } catch {
    return 'retryable';
  }
}

export async function dispatchPush(rpc, limit, appVariant, send) {
  const jobs = await rpc('claim_notification_outbox', { p_limit: limit });
  return batch(jobs, async job => {
    const lease = { p_outbox_id: job.id, p_lease_id: job.lease_id };
    const scope = { ...lease, p_app_variant: appVariant };
    const get = args => rpc('get_consented_push_delivery', { ...scope, ...args });
    let after = null;
    let sent = false, retry = false, permanent = false;
    while (true) {
      const page = await get({ p_after_id: after });
      if (!page.length) break;
      await Promise.all(page.map(async target => {
        const [current] = await get({ p_installation_id: target.installation_id, p_generation: target.generation });
        if (!current) return;
        const outcome = await deliveryOutcome(send, { token: current.token, eventId: current.event_id, kind: current.kind }, true);
        if (outcome === 'invalid_token') {
          await rpc('invalidate_installation', { p_id: current.installation_id, p_generation: current.generation, p_token: current.token });
        } else if (outcome === 'sent') sent = true;
        else if (outcome === 'retryable') retry = true;
        else permanent = true;
      }));
      after = page.at(-1).installation_id;
    }
    // Partial success may be retried. Consumers use the stable event ID to deduplicate.
    const outcome = retry ? 'retryable' : sent ? 'sent' : permanent ? 'permanent' : 'no_installations';
    return rpc('finish_notification_outbox', { ...lease, p_outcome: outcome });
  });
}

export async function dispatchInvitationEmail(rpc, limit, send) {
  const jobs = await rpc('claim_invitation_email', { p_limit: limit });
  return batch(jobs, async job => {
    const lease = { p_invite_id: job.id, p_lease_id: job.lease_id };
    const token = randomBytes(32).toString('hex');
    const digest = createHash('sha256').update(token).digest('hex');
    const prepared = await rpc('prepare_invitation_email', { ...lease, p_digest: digest });
    const outcome = prepared ? await deliveryOutcome(send, {
      email: prepared.email, token, inviteId: job.id, leaseId: job.lease_id,
    }) : 'permanent';
    return rpc('finish_invitation_email', { ...lease, p_outcome: outcome });
  });
}

export async function cleanMedia({ rpc, removeMedia }, limit) {
  const jobs = await rpc('claim_media_cleanup', { p_limit: limit });
  return batch(jobs, async job => {
    await removeMedia(job);
    return rpc('finish_media_cleanup', { p_asset_id: job.id, p_lease_id: job.lease_id });
  });
}
