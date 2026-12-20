import { serviceClient } from './supabase.mjs';
import { fcmTransport, invitationTransport } from './providers.mjs';
import { cleanMedia, dispatchInvitationEmail, dispatchPush, expireOperations } from './operations.mjs';

const env = process.env;

try {
  const service = serviceClient(env.RENTORA_WORKER_SUPABASE_URL, env.RENTORA_WORKER_SUPABASE_SECRET);
  const limit = Number(env.RENTORA_WORKER_BATCH ?? 4);
  if (!Number.isInteger(limit) || limit < 1 || limit > 20) throw new Error('INVALID_BATCH');
  const { rpc } = service;
  const jobs = {
    expiry: () => expireOperations(rpc, limit),
    media: () => cleanMedia(service, limit),
    invitations: () => dispatchInvitationEmail(rpc, limit, invitationTransport({
      apiKey: env.RENTORA_WORKER_EMAIL_KEY, sender: env.RENTORA_WORKER_EMAIL_FROM, claimUrl: env.RENTORA_WORKER_INVITATION_URL,
    })),
    push: () => {
      if (!['debug', 'release'].includes(env.RENTORA_WORKER_PUSH_VARIANT)) throw new Error('INVALID_VARIANT');
      return dispatchPush(rpc, limit, env.RENTORA_WORKER_PUSH_VARIANT, fcmTransport({
        projectId: env.RENTORA_WORKER_FCM_PROJECT, clientEmail: env.RENTORA_WORKER_FCM_CLIENT, privateKey: env.RENTORA_WORKER_FCM_KEY,
      }));
    },
    'deletion-hold': () => rpc('has_deletion_requests_on_hold', {}),
  };
  const job = process.argv[2];
  if (!Object.hasOwn(jobs, job)) throw new Error('UNKNOWN_WORKER');
  const report = await jobs[job]();
  process.stdout.write(JSON.stringify({ job, report }) + '\n');
  if (typeof report === 'object' && (report.interrupted || Object.values(report).some(value => value?.interrupted))) {
    process.exitCode = 1;
  }
} catch {
  process.stderr.write('Rentora worker failed\n');
  process.exitCode = 1;
}
