// 真后端联调（119.27.174.46）：验证新流程——配合人指定即自动签到（无动态码）、签退前可改选（清旧签名）、签退自动套员工档案签名。
// 支持断点续跑：已签到(1003)、已填清单等状态自动识别跳过。
// 用法：先 cli auto 启动 IDE（--auto-port 9420），config/index.js 已指向服务器，WO_ID=xxx node scripts/e2e/integration-new-flow.js
const automator = require('miniprogram-automator')
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
let fail = 0
function assert(name, cond, extra) {
  console.log((cond ? 'PASS ' : 'FAIL ') + name + (cond ? '' : '  → ' + (extra || '')))
  if (!cond) fail++
}
const RUNNER = (p) => {
  const order = require('services/order.js')
  return (async () => {
    switch (p.op) {
      case 'list': return await order.getOrderList(p.params || { page: 1, size: 50 })
      case 'detail': return await order.getOrderDetail(p.orderId)
      case 'checkin': return await order.checkin(p.orderId, p.body)
      case 'candidates': return await order.partnerCandidates(p.orderId)
      case 'assignPartner': return await order.assignPartner(p.orderId, p.employeeId)
      case 'checklist': return await order.getChecklist(p.orderId)
      case 'submitItem': return await order.submitChecklistItem(p.orderId, p.itemId, p.body)
      case 'checkout': return await order.checkout(p.orderId, p.body || {})
      case 'record': return await order.getRecordDetail(p.recordId)
      default: throw new Error('unknown op ' + p.op)
    }
  })().then(d => ({ ok: true, data: d })).catch(e => ({ ok: false, code: e && e.code, message: e && (e.errMsg || e.message) }))
}
async function callSvc(mp, params) {
  return mp.evaluate(RUNNER, params).catch(e => ({ ok: false, code: -1, message: 'evaluate: ' + e.message }))
}
;(async () => {
  const WO = process.env.WO_ID
  const PHOTO_FILE_ID = process.env.PHOTO_FILE_ID || 'file_bxKXGDknTA-VQEGJOZYdig'
  const PHONE = process.env.TEST_PHONE || '19911112222'
  const PASSWORD = process.env.TEST_PASSWORD || 'TestDebug#2026'
  if (!WO) { console.log('需要 WO_ID'); process.exit(2) }
  let mp
  for (let i = 1; i <= 8; i++) {
    try { mp = await automator.connect({ wsEndpoint: 'ws://localhost:9420', timeout: 25000 }); break }
    catch (e) { console.log('connect 第' + i + '次: ' + e.message.slice(0, 50)); await sleep(6000) }
  }
  if (!mp) { console.log('CONNECT_FAIL'); process.exit(2) }
  console.log('connected')

  // ── A. UI 登录 ──
  await mp.evaluate(() => wx.clearStorageSync())
  await mp.reLaunch('/pages/login/index'); await sleep(2500)
  let p = await mp.currentPage()
  assert('A1 登录页加载', p && p.path === 'pages/login/index', p && p.path)
  await p.setData({ phone: PHONE, password: PASSWORD, agreed: true })
  await p.callMethod('onSubmit'); await sleep(4000)
  p = await mp.currentPage()
  assert('A2 测试号登录落 maint/home', p && p.path === 'pages/maint/home/index', JSON.stringify({ path: p && p.path }))
  await mp.screenshot({ path: 'scripts/e2e/shots/int-01-home.png' }).catch(() => {})

  // ── B. 工单列表含目标工单 ──
  const list = await callSvc(mp, { op: 'list' })
  let items = []
  const ld = list.data
  if (Array.isArray(ld)) items = ld
  else if (ld && Array.isArray(ld.list)) items = ld.list
  else if (ld && ld.data && Array.isArray(ld.data.list)) items = ld.data.list
  const target = items.find(o => o.id === WO)
  assert('B1 工单列表含测试工单', list.ok && !!target, JSON.stringify(list).slice(0, 150))
  assert('B2 工单双人（主=联调测试号）', target && target.workerName === '联调测试号' && !!target.assistantName, JSON.stringify({ w: target && target.workerName, a: target && target.assistantName }))

  // ── C. 主维保签到（已签到则续跑跳过）──
  const ck = await callSvc(mp, { op: 'checkin', orderId: WO, body: { latitude: 29.563811, longitude: 106.552956, collectedAt: new Date().toISOString().slice(0, 19).replace('T', ' ') } })
  if (ck.ok) assert('C1 主维保签到成功', true)
  else if (ck.code === 1003) console.log('SKIP C1（此前已签到，续跑）')
  else assert('C1 主维保签到成功', false, JSON.stringify(ck).slice(0, 200))
  const ck2 = await callSvc(mp, { op: 'checkin', orderId: WO, body: { latitude: 29.56, longitude: 106.55 } })
  assert('C2 重复签到拦截 1003', !ck2.ok && ck2.code === 1003, JSON.stringify(ck2))

  // ── D. 选配合人 → 自动登记签到（新流程核心：无动态码）──
  const cands = await callSvc(mp, { op: 'candidates', orderId: WO })
  let candList = []
  const cd = cands.data
  if (Array.isArray(cd)) candList = cd
  else if (cd && Array.isArray(cd.list)) candList = cd.list
  else if (cd && cd.data && Array.isArray(cd.data.list)) candList = cd.data.list
  const wang = candList.find(c => c.name === '王刚' || c.id === 'emp_nKZD2mLWTtye23YeGO8Gqw')
  assert('D1 配合人候选含王刚', cands.ok && !!wang, JSON.stringify(candList.map(c => c.name)).slice(0, 120))
  const ap = await callSvc(mp, { op: 'assignPartner', orderId: WO, employeeId: 'emp_nKZD2mLWTtye23YeGO8Gqw' })
  assert('D2 指定配合人成功（无需动态码）', ap.ok, JSON.stringify(ap).slice(0, 250))
  const detail = await callSvc(mp, { op: 'detail', orderId: WO })
  const od = detail.data || {}
  assert('D3 配合人已自动登记签到（assistantCheckedIn=true）', detail.ok && od.assistantCheckedIn === true, JSON.stringify({ a: od.assistantName, ac: od.assistantCheckedIn }))

  // ── E. 签退前改选配合人（自动清旧签名+重新自动签到）──
  const liyi = candList.find(c => c.name === '李燚')
  if (liyi && liyi.id) {
    const ap2 = await callSvc(mp, { op: 'assignPartner', orderId: WO, employeeId: liyi.id })
    const d2 = await callSvc(mp, { op: 'detail', orderId: WO })
    assert('E1 签退前改选为李燚成功且自动签到', ap2.ok && (d2.data || {}).assistantName === '李燚' && (d2.data || {}).assistantCheckedIn === true, JSON.stringify({ ok: ap2.ok, a: (d2.data || {}).assistantName, ac: (d2.data || {}).assistantCheckedIn }).slice(0, 200))
    const ap3 = await callSvc(mp, { op: 'assignPartner', orderId: WO, employeeId: 'emp_nKZD2mLWTtye23YeGO8Gqw' })
    const d3 = await callSvc(mp, { op: 'detail', orderId: WO })
    assert('E2 改回王刚成功且自动签到', ap3.ok && (d3.data || {}).assistantName === '王刚' && (d3.data || {}).assistantCheckedIn === true, JSON.stringify({ ok: ap3.ok, a: (d3.data || {}).assistantName, ac: (d3.data || {}).assistantCheckedIn }).slice(0, 200))
  } else {
    console.log('SKIP E（候选无李燚）')
  }

  // ── F. 清单填满（照片走 photoFileIds，后端落档解析 URL）──
  const cl = await callSvc(mp, { op: 'checklist', orderId: WO })
  let clItems = []
  const cld = cl.data
  if (Array.isArray(cld)) clItems = cld
  else if (cld && Array.isArray(cld.items)) clItems = cld.items
  else if (cld && cld.data && Array.isArray(cld.data.items)) clItems = cld.data.items
  let done = 0
  const errs = []
  for (const it of clItems) {
    const body = { result: 'NORMAL' }
    if (it.judgeType === 'NUMERIC') body.value = it.valueMin != null ? it.valueMin : (it.valueMax != null ? it.valueMax : 8)
    if (it.judgeType === 'MANUFACTURER') body.valueText = '符合本机说明书要求'
    if (it.photoRequired) body.photoFileIds = [PHOTO_FILE_ID]
    const r = await callSvc(mp, { op: 'submitItem', orderId: WO, itemId: it.id, body })
    if (r && r.ok !== false) done++
    else errs.push((it.name || it.id) + ': ' + (r && r.message))
  }
  assert('F1 清单项全部提交成功', clItems.length > 0 && done === clItems.length, 'done=' + done + '/' + clItems.length + ' errs=' + errs.slice(0, 3).join(' | '))

  // ── G. 签退（时长门槛临时 0；REG 已禁用 → 不写真实平台）──
  const co = await callSvc(mp, { op: 'checkout', orderId: WO, body: {} })
  const coData = co.data || {}
  assert('G1 签退成功生成记录', co.ok && !!coData.recordId, JSON.stringify(co).slice(0, 250))
  assert('G2 自动上报被禁用 → SUBMITTED（不写真实平台）', coData.reportStatus === 'SUBMITTED', 'reportStatus=' + coData.reportStatus)

  // ── H. 记录详情：签名随账号自动套用（新流程核心）──
  const rd = await callSvc(mp, { op: 'record', recordId: coData.recordId })
  const rec = rd.data || {}
  const rs = JSON.stringify(rec)
  assert('H1 记录详情可读', rd.ok && rec.id === coData.recordId, JSON.stringify(rd).slice(0, 150))
  assert('H2 记录含签名（来自员工档案自动套用）', rs.indexOf('signature') > -1, rs.slice(0, 200))
  assert('H3 结论自动补 S0（无异常项）', (rec.problemCodes || []).join() === 'S0', JSON.stringify(rec.problemCodes))

  // ── I. 记录预览页 UI 渲染 ──
  await mp.reLaunch('/pkg-maintenance/pages/record-detail/index?recordId=' + coData.recordId)
  await sleep(2500)
  p = await mp.currentPage()
  const dd = p && p.path === 'pkg-maintenance/pages/record-detail/index' ? await p.data() : null
  assert('I1 记录预览页渲染无错', dd && dd.error === '' && dd.record, JSON.stringify({ path: p && p.path, err: dd && dd.error }))
  await mp.screenshot({ path: 'scripts/e2e/shots/int-02-record.png' }).catch(() => {})

  console.log(fail === 0 ? 'ALL PASS' : fail + ' FAIL')
  await mp.disconnect()
  process.exit(fail === 0 ? 0 : 1)
})().catch(e => { console.error('ERR', e.message); process.exit(1) })
