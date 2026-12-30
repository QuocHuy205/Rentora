import { randomUUID } from 'node:crypto'
import { setTimeout as wait } from 'node:timers/promises'

export async function runAuth04({ check, createFixture, group, instrument, api, me, sql, signIn, onAvd, screenWith, tapLabel }, sessionOnly) {
  const rpc = (user, name, body) => api('/rest/v1/rpc/' + name,
    { method: 'POST', schema: true, token: user.tokens.access_token, body })
  const own = async user => {
    const response = await me(user.tokens.access_token)
    check(response.status === 200 && response.data.length === 1 && response.data[0].account_id === user.accountId)
    return response.data[0]
  }
  let a, b, started
  await group('AUTH04 dedicated guest and isolated verified fixtures', async () => {
    check(onAvd('emu', 'avd', 'name').split('\n')[0].trim() === 'Rentora_Auth04_API_33')
    await instrument('auth01_guest')
    if (!sessionOnly) a = await createFixture('a')
    b = await createFixture('b')
    if (!sessionOnly) check(a.accountId !== b.accountId)
  })
  if (sessionOnly) return verifySession()
  await group('AVD verified profile and Hosted version, replay, validation', async () => {
    a.key = randomUUID()
    await instrument('auth04_profile', a)
    started = Date.now()
    const row = await own(a)
    check(row.profile_version === 2 && row.profile_status === 'complete')
    const data = { p_display_name: 'Rentora Auth Fixture', p_phone_e164: '+84912345678', p_expected_version: 1, p_idempotency_key: a.key }
    const replay = await rpc(a, 'upsert_profile', data)
    check(replay.status === 200 && replay.data.replayed && replay.data.version === 2)
    check((await rpc(a, 'upsert_profile', { ...data, p_display_name: 'Mismatch' })).status === 409)
    check((await rpc(a, 'upsert_profile', { ...data, p_idempotency_key: randomUUID() })).status === 409)
    check((await rpc(a, 'upsert_profile', { ...data, p_phone_e164: '123' })).status === 422)
    check((await me(b.tokens.access_token, '?account_id=eq.' + a.accountId)).data.length === 0)
  })
  await group('AVD restored session, refresh rotation and authorized avatar round trip', async () => {
    await instrument('auth01_restore')
    await instrument('auth04_avatar', a)
  })
  await group('Hosted avatar wrong scope, private read and attachment denial', async () => {
    const row = await own(a)
    const asset = row.avatar_asset_id
    check(asset && row.profile_version === 3)
    const path = '/functions/v1/get-media-url'
    for (const token of [undefined, b.tokens.access_token]) {
      check((await api(path, { method: 'POST', token, body: { asset_id: asset } })).status === 404)
    }
    check([400, 403, 404].includes((await api('/storage/v1/object/profile-media/ready/' + asset,
      { token: a.tokens.access_token })).status))
    const attach = { p_asset_id: asset, p_expected_version: 1, p_idempotency_key: randomUUID() }
    check((await rpc(b, 'set_profile_avatar', attach)).status === 422)
    check((await rpc(a, 'set_profile_avatar', attach)).status === 409)
    const intent = { p_purpose: 'avatar', p_property_id: randomUUID(), p_listing_id: null,
      p_mime: 'image/png', p_bytes: 128, p_idempotency_key: randomUUID() }
    check((await rpc(b, 'begin_upload', intent)).status === 422)
    check((await rpc(b, 'begin_upload', { ...intent, p_property_id: null, p_bytes: 5242881 })).status === 422)
  })
  await group('AVD real S05 and presentation mode', async () => {
    onAvd('shell', 'am', 'start', '-W', '-n', 'vn.rentora.app.debug/vn.rentora.app.MainActivity')
    tapLabel(await screenWith('Tin nhắn'), 'Tài khoản')
    tapLabel(await screenWith('Rentora Auth Fixture'), 'Rentora Auth Fixture')
    await screenWith('Thay ảnh đại diện')
    onAvd('shell', 'input', 'keyevent', '4')
    tapLabel(await screenWith('Rentora Auth Fixture'), 'Chuyển')
    await screenWith('Tổng quan')
    check((await own(a)).status === 'active')
  })
  console.log('Waiting for the real five-minute recent-auth window to expire')
  await wait(Math.max(0, started + 307000 - Date.now()))
  await group('Stale AMR, explicit password step-up, deletion and pending access denial', async () => {
    a.key = randomUUID()
    const data = { p_expected_version: 1, p_confirm: true, p_idempotency_key: a.key }
    const stale = await rpc(a, 'request_account_deletion', data)
    check(stale.status === 403 && stale.data.message === 'STEP_UP_REQUIRED')
    await instrument('auth04_delete', a)
    const row = await own(a)
    check(row.status === 'pending_deletion' && row.account_version === 2 && row.deletion_request_id)
    const replay = await rpc(a, 'request_account_deletion', data)
    check(replay.status === 200 && replay.data.replayed && replay.data.resource_id === row.deletion_request_id)
    const count = sql("select count(*)::int n from private.identity_outbox where account_id='" + a.accountId + "'")
    check(count[0].n === 1)
    check((await rpc(a, 'upsert_profile', { p_display_name: 'Blocked', p_phone_e164: null,
      p_expected_version: 3, p_idempotency_key: randomUUID() })).status === 403)
    check((await api('/functions/v1/get-media-url', { token: a.tokens.access_token, method: 'POST',
      body: { asset_id: row.avatar_asset_id } })).status === 404)
  })
  await verifySession()

  async function verifySession() {
    await group('AVD password change, rejected old and accepted new password', async () => {
      b.replacement = randomUUID() + '!b1'
      await instrument('auth04_password', b)
      b.password = b.replacement
      b.tokens = await signIn(b)
      check((await own(b)).avatar_asset_id === null)
    })
    await group('AVD restricted then revoked session', async () => {
      check(sql("update private.accounts set status='restricted',restricted_at=clock_timestamp() where auth_user_id='" +
        b.authId + "' and id='" + b.accountId + "' returning id").length === 1)
      await instrument('auth01_restricted')
      check([200, 204].includes((await api('/auth/v1/logout?scope=global', { token: b.tokens.access_token, method: 'POST' })).status))
      await instrument('auth04_revoked', b)
      await instrument('auth01_guest')
    })
  }
}

export async function cleanAvatar({ user, sql, api, check }) {
  check(/^auth04-[a-f0-9-]{36}-[ab]@example[.]test$/.test(user.email))
  const filter = "uploader_account_id='" + user.accountId + "' and purpose='avatar' and bucket_id='profile-media'"
  const assets = sql('select id from private.media_assets where ' + filter)
  for (const { id } of assets) {
    check(/^[a-f0-9-]{36}$/.test(id))
    const prefixes = ['staged/' + id, 'ready/' + id]
    const deleted = await api('/storage/v1/object/profile-media', { method: 'DELETE', admin: true, body: { prefixes } })
    check(deleted.status === 200)
    check(sql("select count(*)::int n from storage.objects where bucket_id='profile-media' and name in ('" +
      prefixes.join("','") + "')")[0].n === 0)
    sql("update private.profiles set avatar_asset_id=null where account_id='" + user.accountId +
      "' and avatar_asset_id='" + id + "'")
    sql("update private.media_assets set state='deleted',original_deleted_at=clock_timestamp() where id='" + id + "' and " + filter)
  }
}
