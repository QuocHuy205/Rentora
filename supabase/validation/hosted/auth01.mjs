import { randomUUID } from 'node:crypto'
import { execFileSync, spawn } from 'node:child_process'
import { readFileSync, unlinkSync, writeFileSync } from 'node:fs'
import { createConnection } from 'node:net'
import { join } from 'node:path'
import { setTimeout as wait } from 'node:timers/promises'

const config = JSON.parse(readFileSync(0, 'utf8'))
const project = 'mzrzxqsmdwnvkjgwejve'
const idPattern = /^[a-f0-9-]{36}$/
const lane = (config.marketplace || config.recover) ? 'mvp' : config.phase04 ? 'auth04' : 'auth01'
const appId = 'vn.rentora.app.debug'
const users = []
const names = []
let runId = randomUUID()
let stage = 'target validation'
let failed = false

function check(condition) {
  if (!condition) throw new Error('Assertion failed')
}

async function api(path, { method = 'GET', body, token, admin = false, schema = false } = {}) {
  const headers = { apikey: admin ? config.secret : config.publishable }
  if (token) headers.Authorization = 'Bearer ' + token
  if (schema) {
    headers['Accept-Profile'] = 'api'
    if (method !== 'GET') headers['Content-Profile'] = 'api'
  }
  if (body) headers['Content-Type'] = 'application/json'
  const response = await fetch('https://' + project + '.supabase.co' + path, {
    method, headers, body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(20_000),
  })
  const data = await response.json().catch(() => null)
  return { status: response.status, data }
}

function sql(statement) {
  const path = join(config.root, '.rentora-local', 'auth01-' + randomUUID() + '.sql')
  try {
    writeFileSync(path, statement, { flag: 'wx' })
    const result = execFileSync(config.cli, ['db', 'query', '--remote=' + project, '--yes', '--output-format', 'json', '--file', path],
      { timeout: 30_000, stdio: ['ignore', 'pipe', 'pipe'] })
    return JSON.parse(result.toString()).rows
  } finally {
    try { unlinkSync(path) } catch (error) { if (error.code !== 'ENOENT') throw error }
  }
}

function onAvd(...args) {
  return execFileSync(config.adb, ['-s', config.emulator, ...args], { timeout: 60_000, stdio: ['ignore', 'pipe', 'pipe'] }).toString()
}

async function screenWith(label) {
  const path = '/data/local/tmp/rentora-auth01-' + runId + '.xml'
  try {
    for (let attempt = 0; attempt < 8; attempt++) {
      if (onAvd('shell', 'uiautomator', 'dump', path).includes('dumped to:')) {
        const screen = onAvd('shell', 'cat', path)
        if ([label].flat().some(value => screen.includes('text="' + value + '"') || screen.includes('content-desc="' + value + '"'))) return screen
      }
      await wait(350)
    }
  } finally {
    onAvd('shell', 'rm', '-f', path)
  }
  throw new Error('AVD screen did not show expected navigation')
}

function tapLabel(screen, label) {
  const node = screen.match(/<node\b[^>]+>/g)?.find(item =>
    item.includes('text="' + label + '"') || item.includes('content-desc="' + label + '"'))
  const bounds = node?.match(/bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/)
  check(bounds)
  const [, x1, y1, x2, y2] = bounds.map(Number)
  onAvd('shell', 'input', 'tap', String(Math.floor((x1 + x2) / 2)), String(Math.floor((y1 + y2) / 2)))
}

async function instrument(mode, user) {
  onAvd('shell', 'am', 'force-stop', appId)
  const args = ['-s', config.emulator, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'mode', mode]
  const socketName = 'rentora-' + lane + '-' + randomUUID().replaceAll('-', '')
  const port = user ? Number(onAvd('forward', 'tcp:0', 'localabstract:' + socketName).trim()) : null
  if (user) {
    check(Number.isInteger(port) && port > 0)
    args.push('-e', 'fixture_socket', socketName)
  }
  args.push(appId + '.test/vn.rentora.app.validation.FoundationValidationRunner')
  try {
    const output = await new Promise((resolve, reject) => {
      const proc = spawn(config.adb, args, { stdio: ['ignore', 'pipe', 'ignore'], timeout: mode === 'mvp_owner' ? 260_000 : 115_000, windowsHide: true })
      let report = ''
      let sent = false
      proc.stdout.on('data', chunk => {
        report += chunk
        if (user && !sent && report.includes('fixture_ready=true')) {
          sent = true
          const socket = createConnection(port, '127.0.0.1', () => socket.write(JSON.stringify({
            authId: user.authId, accountId: user.accountId, email: user.email, password: user.password,
            key: user.key, replacement: user.replacement, mvp: user.mvp,
          }) + '\n'))
          socket.setTimeout(20_000, () => socket.destroy())
          socket.on('error', reject)
        }
      })
      proc.on('error', reject)
      proc.on('close', () => resolve(report))
    })
    if (!output.includes('validation=PASS') && config.marketplace) {
      console.log('MVP step', output.match(/mvp_check=[a-zA-Z_0-9]+/g)?.slice(-2) ?? 'startup')
    }
    const reason = output.match(/(?:avatar_stage|failure_type|failure_at)=[\w:$]+/g)?.join(' ')
    if (!output.includes('validation=PASS') && reason) console.log('AVD ' + reason)
    check(output.includes('validation=PASS'))
  } finally {
    if (port) onAvd('forward', '--remove', 'tcp:' + port)
  }
}

async function signIn(user) {
  const { status, data } = await api('/auth/v1/token?grant_type=password', { method: 'POST',
    body: { email: user.email, password: user.password } })
  check(status === 200 && typeof data.access_token === 'string')
  return data
}

function me(token, query = '') {
  return api('/rest/v1/me' + query, { token, schema: true })
}

async function createFixture(suffix) {
  const user = { email: lane + '-' + runId + '-' + suffix + '@example.test', password: randomUUID() + '!a1' }
  names.push(user.email)
  const prior = sql("select count(*)::int as count from auth.users where email='" + user.email + "'")
  check(prior[0].count === 0)
  const created = await api('/auth/v1/admin/users', { admin: true, method: 'POST',
    body: { email: user.email, password: user.password, email_confirm: true } })
  check(created.status === 200 || created.status === 201)
  check(idPattern.test(created.data.id))
  user.authId = created.data.id
  users.push(user)
  user.tokens = await signIn(user)
  const own = await me(user.tokens.access_token)
  check(own.status === 200 && own.data.length === 1)
  user.accountId = own.data[0].account_id
  check(idPattern.test(user.accountId) && user.accountId !== user.authId)
  check(own.data[0].status === 'active' && own.data[0].profile_status === 'incomplete')
  return user
}

async function group(label, test) {
  stage = label
  await test()
  console.log('PASS ' + label)
}

try {
  check(config.project === project)
  if (config.recover) {
    stage = 'scoped recovery of retired MVP fixtures'
    const code = config.recover
    check(/^mvp_[a-f0-9]{12}$/.test(code))
    const rows = sql("select u.id,u.email,a.id as account from auth.users u join private.accounts a on a.auth_user_id=u.id " +
      "where u.email ~ '^mvp-[0-9a-f-]{36}-(a|b|moderator)@example[.]test$' and 'mvp_'||left(replace(substring(u.email from 5),'-',''),12)='" + code + "'")
    check(rows.length > 0 && rows.length <= 3)
    runId = rows[0].email.slice(4,40)
    check(idPattern.test(runId) && rows.every(row => row.email.startsWith('mvp-' + runId + '-') &&
      idPattern.test(row.id) && idPattern.test(row.account)))
    const accounts = rows.map(row => "'" + row.account + "'").join(',')
    const safe = sql("select exists(select 1 from private.areas where code='" + code + "' and name='Synthetic Dev " + code +
      "' and not is_active) and not exists(select 1 from private.properties where area_code='" + code +
      "' and status<>'archived') and not exists(select 1 from private.system_role_assignments where account_id in (" +
      accounts + ") and revoked_at is null) and not exists(select 1 from private.media_assets m join storage.objects o " +
      "on o.bucket_id=m.bucket_id and o.name='staged/'||m.id where m.uploader_account_id in (" + accounts + ")) as ok")
    check(safe[0].ok === true)
    sql("update private.media_assets set original_deleted_at=clock_timestamp(),state=case when state='ready' then state else 'deleted' end " +
      "where original_deleted_at is null and uploader_account_id in (" + accounts + ") and property_id in " +
      "(select id from private.properties where area_code='" + code + "' and status='archived') returning id")
    for (const row of rows) {
      names.push(row.email)
      users.push({ email: row.email, authId: row.id, accountId: row.account })
    }
  } else if (config.marketplace) {
    const { marketplace } = await import('./marketplace.mjs')
    await marketplace({ check, createFixture, group, instrument, api, sql, onAvd, screenWith, tapLabel, runId, users })
  } else if (config.phase04) {
    const { runAuth04 } = await import('./auth04.mjs')
    await runAuth04({ check, createFixture, group, instrument, api, me, sql, signIn, onAvd, screenWith, tapLabel }, config.sessionOnly)
  } else {
    await runAuth01()
  }
} catch {
  console.error('FAIL ' + stage)
  failed = true
} finally {
  await cleanup()
}

async function runAuth01() {
  let a, b
  await group('Hosted Auth bootstrap and api.me for two real JWTs', async () => {
    a = await createFixture('a')
    b = await createFixture('b')
    check(a.accountId !== b.accountId)
  })
  await group('Hosted anonymous api.me and cross-account isolation', async () => {
    const anonymous = await me()
    check([401, 403].includes(anonymous.status))
    const cross = await me(a.tokens.access_token, '?account_id=eq.' + b.accountId)
    check(cross.status === 200 && cross.data.length === 0)
    const fields = Object.keys((await me(a.tokens.access_token)).data[0]).sort().join(',')
    check(fields === 'account_id,account_version,avatar_asset_id,deletion_request_id,display_name,phone_e164,profile_status,profile_version,status')
  })
  await group('Hosted current Auth user and refresh rotation', async () => {
    const user = await api('/auth/v1/user', { token: a.tokens.access_token })
    check(user.status === 200 && user.data.id === a.authId)
    const refresh = await api('/auth/v1/token?grant_type=refresh_token', { method: 'POST', body: { refresh_token: a.tokens.refresh_token } })
    check(refresh.status === 200 && refresh.data.refresh_token !== a.tokens.refresh_token)
    a.tokens = refresh.data
    check((await me(a.tokens.access_token)).data[0].account_id === a.accountId)
  })

  if (config.emulator) {
    await group('AVD cold guest', () => instrument('auth01_guest'))
    await group('AVD guest discovery and login-required navigation', async () => {
      onAvd('shell', 'am', 'start', '-W', '-n', appId + '/vn.rentora.app.MainActivity')
      const screen = await screenWith('Lưu phòng')
      check(!screen.includes('text="Tin nhắn"'))
      tapLabel(screen, 'Lưu phòng')
      await screenWith('Chào mừng trở lại')
    })
    await group('AVD SDK login and verified profile save', () => instrument('auth01_sign_in', a))
    await group('AVD process recreation and SDK refresh', () => instrument('auth01_restore'))
    await group('AVD verified navigation and renter/host presentation', async () => {
      onAvd('shell', 'am', 'start', '-W', '-n', appId + '/vn.rentora.app.MainActivity')
      const screen = await screenWith('Tin nhắn')
      tapLabel(screen, 'Tài khoản')
      const account = await screenWith('Rentora Auth Fixture')
      tapLabel(account, 'Chuyển')
      await screenWith('Tổng quan')
      check((await me(a.tokens.access_token)).data[0].account_id === a.accountId)
    })
    await group('AVD offline startup closes private access', async () => {
      const wifi = onAvd('shell', 'settings', 'get', 'global', 'wifi_on').trim()
      const data = onAvd('shell', 'settings', 'get', 'global', 'mobile_data').trim()
      try {
        onAvd('shell', 'svc', 'wifi', 'disable')
        onAvd('shell', 'svc', 'data', 'disable')
        await instrument('auth01_offline')
      } finally {
        onAvd('shell', 'svc', 'wifi', wifi === '0' ? 'disable' : 'enable')
        onAvd('shell', 'svc', 'data', data === '0' ? 'disable' : 'enable')
      }
    })
    await group('AVD sign-out and account switch', () => instrument('auth01_switch', b))
  }

  await group('Hosted account status and command denial with the same JWT', async () => {
    const changed = sql("update private.accounts set status='restricted',restricted_at=clock_timestamp() where auth_user_id='" +
      b.authId + "' and id='" + b.accountId + "' returning id")
    check(changed.length === 1)
    const own = await me(b.tokens.access_token)
    check(own.status === 200 && own.data[0].status === 'restricted')
    const denied = await api('/rest/v1/rpc/upsert_profile', { token: b.tokens.access_token, method: 'POST', schema: true,
      body: { p_display_name: 'Restricted fixture', p_phone_e164: null, p_expected_version: own.data[0].profile_version, p_idempotency_key: randomUUID() } })
    check(denied.status === 403)
  })
  if (config.emulator) await group('AVD restricted account closes protected actions', () => instrument('auth01_restricted'))
  await group('Hosted revocation removes API access immediately', async () => {
    const logout = await api('/auth/v1/logout?scope=global', { token: b.tokens.access_token, method: 'POST' })
    check([200, 204].includes(logout.status))
    const oldAuth = await api('/auth/v1/user', { token: b.tokens.access_token })
    check(oldAuth.status === 401 || (oldAuth.status === 403 && oldAuth.data?.error_code === 'session_not_found'))
    const oldMe = await me(b.tokens.access_token)
    check(oldMe.status === 401 || (oldMe.status === 200 && oldMe.data.length === 0))
  })
  if (config.emulator) await group('AVD revoked session and local purge', () => instrument('auth01_revoked'))
}

async function cleanup() {
  for (const user of users) {
    try {
      check(names.includes(user.email) && user.email.startsWith(lane + '-' + runId + '-') && idPattern.test(user.authId))
      if (config.phase04 && user.accountId) {
        const { cleanAvatar } = await import('./auth04.mjs')
        await cleanAvatar({ user, sql, api, check })
      }
      sql("update private.accounts set status='closed',closed_at=clock_timestamp(),auth_user_id=null where auth_user_id='" +
        user.authId + "' and exists (select 1 from auth.users where id='" + user.authId + "' and email='" + user.email + "')")
      const removed = await api('/auth/v1/admin/users/' + user.authId, { admin: true, method: 'DELETE' })
      check([200, 204].includes(removed.status))
    } catch {
      console.error('FAIL synthetic fixture cleanup')
      failed = true
    }
  }
  try {
    if (names.length > 0) {
      const remaining = sql("select count(*)::int as count from auth.users where email in ('" + names.join("','") + "')")
      check(remaining[0].count === 0)
    }
    if (users.length > 0) console.log('PASS cleanup of ' + users.length + ' synthetic Auth users, account history retained')
  } catch {
    console.error('FAIL synthetic Auth cleanup')
    failed = true
  }
  if (failed) process.exitCode = 1
}
