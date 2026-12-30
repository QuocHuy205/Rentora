import { createHmac, randomUUID } from 'node:crypto'
import { setTimeout as delay } from 'node:timers/promises'

// Only for a new isolated moderator fixture. Same TOTP enrollment as db04/publication.mjs.
async function enroll(api, mod, check) {
  const auth = async (name, body) => {
    const res = await api('/auth/v1/factors' + name, { method: 'POST', body, token: mod.tokens.access_token })
    check(res.status === 200)
    return res.data
  }
  const factor = await auth('', { factor_type: 'totp', friendly_name: 'Synthetic MVP moderator' })
  let bits = ''
  for (const ch of factor.totp.secret.replace(/=/g, '')) {
    bits += 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567'.indexOf(ch).toString(2).padStart(5, '0')
  }
  const secret = Buffer.from(bits.match(/.{8}/g).map(group => parseInt(group, 2)))
  const challenge = await auth('/' + factor.id + '/challenge', {})
  const counter = Buffer.alloc(8)
  counter.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30000)))
  const hash = createHmac('sha1', secret).update(counter).digest()
  const code = String((hash.readUInt32BE(hash[19] & 15) & 0x7fffffff) % 1000000).padStart(6, '0')
  mod.tokens = await auth('/' + factor.id + '/verify', { challenge_id: challenge.id, code })
  check(typeof mod.tokens.access_token === 'string')
}

export async function marketplace({ check, group, createFixture, instrument, api, sql, onAvd, screenWith, tapLabel, runId }) {
  const code = 'mvp_' + runId.replaceAll('-', '').slice(0, 12)
  const rpc = async (actor, name, body) => {
    const res = await api('/rest/v1/rpc/' + name, { token: actor.tokens.access_token, schema: true, method: 'POST', body })
    if (res.status !== 200) console.log('RPC', name, res.status)
    check(res.status === 200)
    return res.data
  }
  const ownerHouses = async () => (await rpc(a, 'list_properties', {})).items.filter(p => p.role === 'owner' && p.area_code === code)
  const version = async () => (await rpc(a, 'get_property', { p_property_id: data.house })).version
  const review = async (kind, item, action, expires = null) => rpc(mod, 'moderate_resource', {
    p_kind: kind, p_id: item.id, p_action: action, p_reason_code: 'reviewed', p_internal_note: 'Synthetic MVP validation',
    p_expires_at: expires, p_expected_version: item.version, p_idempotency_key: randomUUID(),
  })
  const data = { code }
  let a, b, mod, catalog = false
  try {
    await group('Isolated AVD and synthetic catalog', async () => {
      check(onAvd('emu','avd','name').split('\n')[0].trim() === 'Rentora_Auth04_API_33')
      await instrument('auth01_guest')
      a = await createFixture('a')
      b = await createFixture('b')
      mod = await createFixture('moderator')
      check(new Set([a.accountId, b.accountId, mod.accountId]).size === 3)
      await enroll(api, mod, check)
      sql("with area as (insert into private.areas(code,name) values('" + code + "','Synthetic Dev " + code +
        "') returning code) insert into private.amenities(code,label) select code,'Synthetic Wi-Fi' from area returning code")
      catalog = true
      data.manager = b.accountId
      a.mvp = b.mvp = data
    })
    await group('D F G H Android owner CRUD, conflict, photo, submission, verification and stats', async () => {
      await instrument('mvp_owner', a)
      const properties = await ownerHouses()
      check(properties.length === 2)
      data.house = properties.find(p => p.name === 'Dev ' + code).id
      data.other = properties.find(p => p.name === 'Control ' + code).id
      check(data.house !== data.other)
    })
    await group('Scoped AAL2 moderator fixture and projection allowlist', async () => {
      sql("insert into private.system_role_assignments(account_id,role) values('" + mod.accountId + "','moderator') returning id")
      sql("insert into private.moderation_scopes(account_id,property_id) values('" + mod.accountId + "','" + data.house + "') returning account_id")
      const listings = (await rpc(a, 'list_managed_listings', { p_property_id: data.house })).items
      check(listings.length === 2 && listings.every(item => item.status === 'in_review'))
      const expires = new Date(Date.now() + 15 * 60_000).toISOString()
      for (const item of listings) await review('listing', item, 'publish', expires)
      const verification = (await rpc(a, 'list_property_verifications', { p_property_id: data.house })).items
      check(verification.length === 1 && verification[0].status === 'pending')
      await review('verification', verification[0], 'reject')
      const first = listings.find(item => item.title === 'Synthetic ' + code + ' 0')
      data.listing = first.id
      const detail = await api('/rest/v1/listing_detail?id=eq.' + first.id, { schema: true })
      const row = detail.data[0].listing
      check(detail.status === 200 && row.id === data.listing && !('address_exact' in row) && !('property_id' in row) &&
        !('room_id' in row) && !JSON.stringify(row).includes('Private ' + code))
      data.asset = row.photo_asset_ids[0]
    })
    await group('A B guest search, sort, filters, cursor, details and signed image', () => instrument('mvp_public', b))
    await group('I Room public cache while offline', async () => {
      const wifi = onAvd('shell','settings','get','global','wifi_on').trim()
      const mobile = onAvd('shell','settings','get','global','mobile_data').trim()
      try {
        onAvd('shell','svc','wifi','disable')
        onAvd('shell','svc','data','disable')
        await delay(1400)
        await instrument('mvp_offline', b)
      } finally {
        onAvd('shell','svc','wifi',wifi === '0' ? 'disable' : 'enable')
        onAvd('shell','svc','data',mobile === '0' ? 'disable' : 'enable')
      }
      await delay(3000)
    })
    await group('A C E G I Android reconnected, listings-only manager, favorites and report deduplication', async () => {
      await instrument('mvp_favorites', b)
      const reports = (await rpc(b, 'list_my_reports', {})).items
      check(reports.length === 1 && reports[0].listing_id === data.listing)
      const claimed = await review('report', { id: reports[0].id, version: 1 }, 'claim')
      await review('report', { id: reports[0].id, version: claimed.version }, 'resolve')
      const cross = await api('/rest/v1/my_favorites', { token: a.tokens.access_token, schema: true })
      check(cross.status === 200 && cross.data.length === 0)
    })
    // Server sort order may put either synthetic listing first.
    const titles = [0, 1].map(i => 'Synthetic ' + code + ' ' + i)
    const open = async label => tapLabel(await screenWith(label), label)
    const back = () => onAvd('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    let milestone = 'S01'
    let uiFailure
    try {
      onAvd('shell','am','start','-W','-n','vn.rentora.app.debug/vn.rentora.app.MainActivity')
      await screenWith(titles)
      milestone = 'S02'
      await open('Bộ lọc tìm kiếm')
      await open('Synthetic Dev ' + code)
      await open('Áp dụng bộ lọc')
      milestone = 'S03'
      const screen = await screenWith(titles)
      await open(titles.find(t => screen.includes('text="' + t + '"')))
      await screenWith('Nhắn tin')
      console.log('PASS Compose S01, S02 and S03 on synthetic area and listing')
      milestone = 'S21'
      await open('Báo cáo tin')
      await screenWith('Giá thuê hoặc chi phí không đúng thực tế')
      back()
      await screenWith('Nhắn tin')
      back()
      await screenWith(titles)
      console.log('PASS Compose S21 report editor')
      milestone = 'S06'
      await open('Quay lại')
      await open('Phòng đã lưu')
      await screenWith('Phòng đã lưu (1)')
      await screenWith(titles[0])
      back()
      await screenWith(titles)
      console.log('PASS Compose S06 scoped favorite')
      milestone = 'S07'
      await open('Tài khoản')
      await open('Chuyển')
      await screenWith('Quản lý tin')
      await open('Tất cả nhà (1)')
      await delay(600)
      await open('Dev ' + code)
      await delay(600)
      const selected = await screenWith('Quản lý tin')
      check(selected.includes('Dev ' + code) && !selected.includes('Tất cả nhà (1)'))
      console.log('PASS Compose S07 property selection')
      milestone = 'S08'
      await open('Nhà và phòng')
      await screenWith('Danh sách phòng (2)')
      await screenWith('Dev ' + code)
      console.log('PASS Compose S08 property references')
      milestone = 'S09 open'
      await open('Tổng quan')
      await open('Quản lý tin')
      milestone = 'S09 header'
      await screenWith('Quản lý tin đăng')
      milestone = 'S09 list'
      await screenWith(titles)
      console.log('PASS Compose S09 managed listings')
    } catch {
      uiFailure = milestone
      console.log('FAIL Compose', milestone)
      const current = onAvd('exec-out','uiautomator','dump','/dev/tty')
      const flags = ['Tất cả nhà (1)','Quản lý tin','Tổng quan','Nhà và phòng','Quản lý tin đăng',
        'Chưa có tin đăng','Thử lại','Chỉnh sửa','Danh sách phòng (2)','Đang hoạt động','Đang hiển thị','Bạn không còn quyền xem thông tin này.']
      console.log('Visible controls', flags.filter(text => current.includes('"' + text + '"')).join(', '))
    }
    await group('E H same member switches to rooms-only, then finance-only', async () => {
      for (const capability of ['rooms', 'finance']) {
        await rpc(a, 'change_property_membership', { p_property_id: data.house, p_account_id: b.accountId,
          p_active: true, p_can_manage_rooms: capability === 'rooms', p_can_manage_listings: false,
          p_can_manage_finances: capability === 'finance', p_expected_version: await version(), p_idempotency_key: randomUUID() })
        await instrument('mvp_' + capability, b)
      }
    })
    await group('B C E J old JWT after revocation, hidden favorite and removal', async () => {
      await rpc(a, 'change_property_membership', { p_property_id: data.house, p_account_id: b.accountId,
        p_active: false, p_can_manage_rooms: false, p_can_manage_listings: false, p_can_manage_finances: false,
        p_expected_version: await version(), p_idempotency_key: randomUUID() })
      const live = await rpc(a, 'get_managed_listing', { p_listing_id: data.listing })
      await rpc(a, 'pause_listing', { p_listing_id: data.listing, p_expected_version: live.version, p_idempotency_key: randomUUID() })
      await instrument('mvp_revoked', b)
    })
    await group('D F J Android archive and account isolation', () => instrument('mvp_archive', a))
    if (uiFailure) await group('Compose ' + uiFailure, () => check(false))
  } finally {
    if (catalog && a && mod) {
      const houses = await ownerHouses()
      for (const house of houses) {
        if (house.status !== 'archived') await rpc(a, 'archive_asset', { p_property_id: house.id,
          p_kind: 'property', p_asset_id: house.id, p_expected_version: house.version, p_idempotency_key: randomUUID() })
      }
      check((await ownerHouses()).every(h => h.status === 'archived'))
      const assets = sql("with scopes as (update private.moderation_scopes set revoked_at=clock_timestamp() where account_id='" +
        mod.accountId + "'), roles as (update private.system_role_assignments set revoked_at=clock_timestamp() where account_id='" +
        mod.accountId + "'), areas as (update private.areas set is_active=false where code='" + code +
        "'), amenities as (update private.amenities set is_active=false where code='" + code +
        "') select id,bucket_id,state from private.media_assets where uploader_account_id='" + a.accountId + "'")
      for (const asset of assets) {
        check(['listing-media','moderation-media'].includes(asset.bucket_id) && /^[a-f0-9-]{36}$/.test(asset.id))
        const removed = await api('/storage/v1/object/' + asset.bucket_id, { admin: true, method: 'DELETE',
          body: { prefixes: ['staged/' + asset.id] } })
        check(removed.status === 200)
      }
      const retired = sql("update private.media_assets m set original_deleted_at=clock_timestamp(),state=case when state='ready' then state else 'deleted' end " +
        "where uploader_account_id='" + a.accountId + "' and not exists(select 1 from storage.objects o " +
        "where o.bucket_id=m.bucket_id and o.name='staged/'||m.id) returning id")
      check(retired.length === assets.length)
      const visible = await api('/rest/v1/rpc/search_listings', { schema: true, method: 'POST', body: {p_area_codes: [code]} })
      check(visible.status === 200 && visible.data.items.length === 0)
      console.log('PASS scoped archive, catalog and temporary permissions retired, originals removed. Historical ready assets:', assets.filter(x => x.state === 'ready').length)
    }
  }
}
