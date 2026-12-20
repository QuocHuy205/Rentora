import { createSign } from 'node:crypto';

const scope = 'https://www.googleapis.com/auth/firebase.messaging';
const googleTokenUrl = 'https://oauth2.googleapis.com/token';

function send(transport, url, init) {
  return transport(url, { ...init, redirect: 'error', signal: AbortSignal.timeout(8000) });
}

function outcome(response) {
  if (response.ok) return 'sent';
  return response.status === 408 || response.status === 429 || response.status >= 500 ? 'retryable' : 'permanent';
}

export function fcmTransport({ projectId, clientEmail, privateKey }, transport = fetch) {
  if (!/^[a-z][a-z0-9-]{4,28}[a-z0-9]$/.test(projectId) || !clientEmail || !privateKey) throw new Error('INVALID_FCM_CONFIGURATION');
  let token, expiresAt = 0, refresh;
  async function mint() {
    const iat = Math.floor(Date.now() / 1000);
    const encode = payload => Buffer.from(JSON.stringify(payload)).toString('base64url');
    const head = encode({ alg: 'RS256', typ: 'JWT' });
    const body = encode({ iss: clientEmail, scope, aud: googleTokenUrl, iat, exp: iat + 3600 });
    const input = head + '.' + body;
    const signature = createSign('RSA-SHA256').update(input).sign(privateKey).toString('base64url');
    const response = await send(transport, googleTokenUrl, {
      method: 'POST', body: new URLSearchParams({
        grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: input + '.' + signature,
      }),
    });
    if (!response.ok) {
      await response.body?.cancel();
      return null;
    }
    const data = await response.json();
    if (typeof data.access_token !== 'string' || !Number.isFinite(data.expires_in)) return null;
    token = data.access_token;
    expiresAt = Date.now() + data.expires_in * 1000;
    return token;
  }

  async function authorization() {
    if (expiresAt > Date.now() + 60000) return token;
    refresh ??= mint().finally(() => { refresh = undefined; });
    return refresh;
  }

  return async ({ token: destination, eventId, kind }) => {
    const accessToken = await authorization();
    if (!accessToken) return 'retryable';
    const response = await send(transport, 'https://fcm.googleapis.com/v1/projects/' + projectId + '/messages:send', {
      method: 'POST', headers: { Authorization: 'Bearer ' + accessToken, 'Content-Type': 'application/json' },
      body: JSON.stringify({ message: { token: destination, data: { event_id: eventId, kind } } }),
    });
    if (response.status === 404) {
      const data = await response.json().catch(() => null);
      if (data?.error?.details?.some(detail =>
        detail['@type'] === 'type.googleapis.com/google.firebase.fcm.v1.FcmError' && detail.errorCode === 'UNREGISTERED')) {
        return 'invalid_token';
      }
      return 'permanent';
    }
    await response.body?.cancel();
    if (response.status === 401) {
      if (token === accessToken) expiresAt = 0;
      return 'retryable';
    }
    return outcome(response);
  };
}

export function invitationTransport({ apiKey, sender, claimUrl }, transport = fetch) {
  const url = new URL(claimUrl);
  if (!apiKey || !sender || url.protocol !== 'https:' || url.username || url.password || url.search || url.hash) {
    throw new Error('INVALID_EMAIL_CONFIGURATION');
  }
  return async ({ email, token, inviteId, leaseId }) => {
    const link = new URL(url);
    link.hash = new URLSearchParams({ token }).toString();
    const response = await send(transport, 'https://api.resend.com/emails', {
      method: 'POST',
      headers: { Authorization: 'Bearer ' + apiKey, 'Content-Type': 'application/json',
        'Idempotency-Key': inviteId + '/' + leaseId },
      body: JSON.stringify({ from: sender, to: [email], subject: 'Lời mời liên kết hồ sơ thuê Rentora',
        text: 'Mở liên kết để xác nhận lời mời thuê bằng tài khoản Rentora đã xác minh email: ' + link.href }),
    });
    await response.body?.cancel();
    return outcome(response);
  };
}
