const buckets = new Set(['listing-media', 'profile-media', 'moderation-media']);
const uuid = /^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;

export function serviceClient(url, key, transport = fetch) {
  const base = new URL(url);
  if (!key || base.username || base.password || base.pathname !== '/' || base.search || base.hash ||
      (base.protocol !== 'https:' && !(base.protocol === 'http:' && base.hostname === '127.0.0.1'))) {
    throw new Error('INVALID_SERVICE_CONFIGURATION');
  }
  async function request(path, method, data, api = false) {
    const response = await transport(new URL(path, base), {
      method, redirect: 'error', signal: AbortSignal.timeout(6000),
      headers: {
        apikey: key,
        ...(key.startsWith('sb_secret_') ? {} : { Authorization: 'Bearer ' + key }),
        'Content-Type': 'application/json',
        ...(api ? { 'Content-Profile': 'api', 'Accept-Profile': 'api' } : {}),
      },
      body: JSON.stringify(data),
    });
    if (!response.ok) {
      await response.body?.cancel();
      throw new Error('SERVICE_REQUEST_FAILED');
    }
    return response.json();
  }

  return {
    rpc: (name, data) => request('/rest/v1/rpc/' + name, 'POST', data, true),
    async removeMedia({ id, bucket, ready }) {
      if (!buckets.has(bucket) || !uuid.test(id) || typeof ready !== 'boolean') throw new Error('INVALID_MEDIA_JOB');
      const directories = ready ? ['staged'] : ['staged', 'ready'];
      await request('/storage/v1/object/' + bucket, 'DELETE', { prefixes: directories.map(dir => dir + '/' + id) });
      const checks = await Promise.all(directories.map(dir => request('/storage/v1/object/list/' + bucket, 'POST', {
        prefix: dir, search: id, limit: 100,
      })));
      if (checks.some(rows => !Array.isArray(rows) || rows.length === 100 || rows.some(row => row.name === id))) {
        throw new Error('MEDIA_DELETE_UNCONFIRMED');
      }
    },
  };
}
