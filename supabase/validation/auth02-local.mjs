import { execFileSync, spawn } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { createConnection } from 'node:net'
import { setTimeout as wait } from 'node:timers/promises'

const config = JSON.parse(readFileSync(0, 'utf8'))
const fixture = {
  email: 'auth02-' + randomUUID() + '@example.test',
  password: randomUUID() + '!1',
  replacement: randomUUID() + '!2',
}
const app = 'vn.rentora.app.debug'
const mail = 'http://127.0.0.1:54324'
let stage = 'verify isolated fixture'
let cleanup = false
let failed = false

function check(condition) {
  if (!condition) throw new Error('Assertion failed')
}

function adb(...args) {
  return execFileSync(config.adb, ['-s', config.serial, ...args],
    { timeout: 45_000, stdio: ['ignore', 'pipe', 'pipe'] }).toString().trim()
}

function sql(statement) {
  return execFileSync('docker', ['exec', 'supabase_db_rentora-auth02-validation', 'psql',
    '-XAt', '-U', 'postgres', '-d', 'postgres', '-v', 'ON_ERROR_STOP=1', '-c', statement],
  { timeout: 20_000, stdio: ['ignore', 'pipe', 'pipe'] }).toString().trim()
}

async function instrument(mode, extra = {}) {
  adb('shell', 'am', 'force-stop', app)
  const socketName = 'rentora-auth02-' + randomUUID().replaceAll('-', '')
  const port = Number(adb('forward', 'tcp:0', 'localabstract:' + socketName))
  check(Number.isInteger(port) && port > 0)
  try {
    const output = await new Promise((resolve, reject) => {
      const proc = spawn(config.adb, ['-s', config.serial, 'shell', 'am', 'instrument', '-w', '-r',
        '-e', 'mode', mode, '-e', 'fixture_socket', socketName,
        app + '.test/vn.rentora.app.validation.FoundationValidationRunner'],
      { stdio: ['ignore', 'pipe', 'ignore'], timeout: 115_000, windowsHide: true })
      let report = ''
      let sent = false
      proc.stdout.on('data', chunk => {
        report += chunk
        if (!sent && report.includes('fixture_ready=true')) {
          sent = true
          const socket = createConnection(port, '127.0.0.1', () => socket.write(JSON.stringify({ ...fixture, ...extra }) + '\n'))
          socket.setTimeout(20_000, () => socket.destroy())
          socket.on('error', reject)
        }
      })
      proc.on('error', reject)
      proc.on('close', () => resolve(report))
    })
    if (!output.includes('validation=PASS')) {
      for (const field of output.match(/failure_(?:type|at)=[\w:]+/g) ?? []) console.log(field)
      throw new Error('Instrumentation assertion failed')
    }
    console.log('PASS ' + mode)
  } finally {
    adb('forward', '--remove', 'tcp:' + port)
  }
}

async function fixtureMessages() {
  const response = await fetch(mail + '/api/v1/messages', { signal: AbortSignal.timeout(3_000) })
  check(response.ok)
  const page = await response.json()
  return page.messages.filter(item => item.To.some(to => to.Address === fixture.email))
}

async function mailLink(seen) {
  for (let attempt = 0; attempt < 24; attempt++) {
    const match = (await fixtureMessages()).find(item => !seen.has(item.ID))
    if (match) {
      seen.add(match.ID)
      const message = await fetch(mail + '/api/v1/message/' + encodeURIComponent(match.ID), { signal: AbortSignal.timeout(3_000) })
      check(message.ok)
      const { Text, HTML } = await message.json()
      const links = (Text + '\n' + HTML).match(/https?:\/\/[^\s"'<>]+/g) ?? []
      const link = links.map(value => new URL(value.replaceAll('&amp;', '&'))).find(url =>
        url.origin === 'http://127.0.0.1:54321' && url.pathname === '/auth/v1/verify')
      check(link)
      return link
    }
    await wait(500)
  }
  throw new Error('Local message not received')
}

async function follow(link) {
  const response = await fetch(link, { redirect: 'manual', signal: AbortSignal.timeout(10_000) })
  check(response.status === 303 || response.status === 302)
  const location = response.headers.get('location')
  const callback = new URL(location)
  check(callback.protocol === 'vn.rentora.app.debug:' && callback.host === 'auth' && callback.pathname === '/callback')
  return callback
}

try {
  check(config.project === 'rentora-auth02-validation' && /^emulator-\d+$/.test(config.serial))
  stage = 'verify AVD identity'
  check(adb('emu', 'avd', 'name').split('\n')[0].trim() === 'Rentora_Auth02_API_33')
  stage = 'verify synthetic user is absent'
  check(sql("select count(*) from auth.users where email='" + fixture.email + "'") === '0')
  cleanup = true
  const seen = new Set()
  stage = 'signup and unconfirmed access denial'
  await instrument('auth02_signup')
  const initial = await mailLink(seen)
  const authId = sql("select id from auth.users where email='" + fixture.email + "' and email_confirmed_at is null")
  check(/^[a-f0-9-]{36}$/.test(authId))
  console.log('PASS Mailpit delivered confirmation and user is unconfirmed')
  stage = 'resend after cooldown and previous-link rejection'
  await wait(61_000)
  await instrument('auth02_resend')
  const replacement = await mailLink(seen)
  const stale = await follow(initial)
  check(!stale.searchParams.has('code'))
  await instrument('auth02_rejected', { callback: stale.href })
  stage = 'confirmation, verified session and callback replay'
  const confirm = await follow(replacement)
  check(confirm.searchParams.has('code'))
  await instrument('auth02_confirm', { callback: confirm.href })
  stage = 'confirmed login and password recovery delivery'
  await instrument('auth02_recover')
  const recovery = await follow(await mailLink(seen))
  check(recovery.searchParams.has('code'))
  stage = 'recovery-only callback and process recreation'
  await instrument('auth02_recovery_callback', { callback: recovery.href })
  await instrument('auth02_update')
  stage = 'old-password rejection and new-password login'
  await instrument('auth02_login', { authId })
} catch (error) {
  const reason = ['ENOENT', 'EACCES', 'ETIMEDOUT'].includes(error.code) ? ' (' + error.code + ')' : ''
  console.error('FAIL AUTH-02 local ' + stage + reason)
  failed = true
} finally {
  if (cleanup) {
    try {
      const subject = "select id from auth.users where email='" + fixture.email + "'"
      sql("update private.accounts set status='closed',closed_at=clock_timestamp(),auth_user_id=null where auth_user_id in (" + subject +
        "); delete from auth.users where email='" + fixture.email + "';")
      check(sql("select count(*) from auth.users where email='" + fixture.email + "'") === '0')
      const ids = (await fixtureMessages()).map(item => item.ID)
      if (ids.length) {
        const deleted = await fetch(mail + '/api/v1/messages', {
          method: 'DELETE', body: JSON.stringify({ IDs: ids }),
          headers: { 'Content-Type': 'application/json' }, signal: AbortSignal.timeout(3_000),
        })
        check(deleted.ok && (await fixtureMessages()).length === 0)
      }
      console.log('PASS local synthetic Auth and Mailpit cleanup')
    } catch {
      console.error('FAIL local synthetic Auth cleanup')
      failed = true
    }
  }
  if (failed) process.exitCode = 1
}
