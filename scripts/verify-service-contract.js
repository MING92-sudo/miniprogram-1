const assert = require('assert')

let lastRequest = null
let lastUpload = null
global.wx = {
  getStorageSync: () => '',
  setStorageSync: () => {},
  removeStorageSync: () => {},
  getAccountInfoSync: () => ({ miniProgram: { envVersion: 'develop' } }),
  request: (options) => {
    lastRequest = options
    options.success({ statusCode: 200, data: { code: 0, message: 'ok', data: { ok: true } } })
  },
  uploadFile: (options) => {
    lastUpload = options
    options.success({ statusCode: 200, data: JSON.stringify({ code: 0, message: 'ok', data: { fileId: 'f1' } }) })
  }
}

const config = require('../config/index')
const { formatTime } = require('../utils/util')
const { mockRequest, mockRequestEnveloped } = require('../mock/server')

async function checkMockEnvelope() {
  const raw = await mockRequest({ method: 'GET', url: '/auth/client/me' })
  const enveloped = await mockRequestEnveloped({ method: 'GET', url: '/auth/client/me' })
  assert.deepStrictEqual(enveloped, raw, 'mock 信封解包后应与裸路由数据一致')

  let rejected = null
  try {
    await mockRequestEnveloped({ method: 'GET', url: '/__not_found__' })
  } catch (e) {
    rejected = e
  }
  assert.strictEqual(rejected && rejected.code, 404, '未命中 mock 路由应按业务码 404 拒绝')
}

async function checkRequestEnvelope() {
  config.useMock = true
  const api = require('../utils/request')
  const data = await api.request({ method: 'GET', url: '/auth/client/me' })
  assert.strictEqual(data.principalType, 'CUSTOMER', 'mock 模式下 services 应拿到与生产一致的业务数据')

  config.useMock = false
  lastRequest = null
  const result = await api.post('/x', { a: 1 }, { needAuth: false })
  assert.deepStrictEqual(result, { ok: true }, '生产信封应解包为业务数据')
  assert.ok(lastRequest.header['X-Idempotency-Key'], 'POST 必须自动携带幂等键')
  assert.ok(!('Authorization' in lastRequest.header), 'needAuth:false 不应注入 Authorization')

  global.wx.request = (options) => {
    lastRequest = options
    options.success({ statusCode: 200, data: { code: 1003, message: 'locked' } })
  }
  let rejected = null
  try {
    await api.get('/y')
  } catch (e) {
    rejected = e
  }
  assert.strictEqual(rejected && rejected.code, 1003, '业务错误码必须原样抛出')
}

async function checkUploadTransport() {
  const { uploadImage, uploadSignatureByToken } = require('../services/upload')
  lastUpload = null
  const uploaded = await uploadImage('p.png', {}, 'tok')
  assert.deepStrictEqual(uploaded, { fileId: 'f1' }, '上传响应应按统一信封解包')
  assert.strictEqual(lastUpload.header.Authorization, 'Bearer tok', '上传应使用传入令牌')
  assert.ok(!lastUpload.header['X-Idempotency-Key'], '上传不注入 JSON 写请求的幂等头')
  assert.ok(!('Content-Type' in lastUpload.header), '上传不应覆盖 multipart 的 Content-Type')

  lastUpload = null
  await uploadSignatureByToken('r1', 'share', 'p.png')
  assert.strictEqual(lastUpload.header['X-Share-Token'], 'share', '分享链上传应带 X-Share-Token')
  assert.ok(!('Authorization' in lastUpload.header), '分享链上传不应带 Authorization')
}

async function checkContractRoutes() {
  const list = await mockRequest({ method: 'GET', url: '/contracts' })
  assert.ok(list.list.length >= 2, 'mock 合同列表应包含演示数据')
  assert.ok(list.list.every(c => c.projectId && c.projectName), '合同列表必须带项目维度')

  const ledger = await mockRequest({ method: 'GET', url: '/contracts-ledger' })
  assert.strictEqual(ledger.find(c => c.id === 'ct_1').units, 2, '台账台量按合同电梯关联聚合')

  const detail = await mockRequest({ method: 'GET', url: '/contracts/ct_1' })
  assert.deepStrictEqual(detail.elevators.map(e => e.id), ['el_1', 'el_2'])

  const today = formatTime(new Date()).slice(0, 10)
  const endDate = formatTime(new Date(Date.now() + 365 * 86400000)).slice(0, 10)
  let rejected = null
  try {
    await mockRequest({ method: 'POST', url: '/contracts', data: {
      contractNo: 'HT-TEST-CONFLICT', projectId: 'pj_1', startDate: today, endDate, amount: 1000
    } })
  } catch (e) { rejected = e }
  assert.strictEqual(rejected && rejected.code, 422, '同项目生效合同应拒绝')
  assert.strictEqual(rejected.message, '项目已有生效合同')

  rejected = null
  try {
    await mockRequest({ method: 'POST', url: '/contracts', data: {
      contractNo: 'HT-TEST-CROSS', projectId: 'pj_2', elevatorIds: ['el_1'], startDate: today, endDate, amount: 1000
    } })
  } catch (e) { rejected = e }
  assert.strictEqual(rejected && rejected.code, 422, '跨项目电梯应拒绝')
  assert.strictEqual(rejected.message, '电梯不属于该项目')

  const created = await mockRequest({ method: 'POST', url: '/contracts', data: {
    contractNo: 'HT-TEST-NEW', projectId: 'pj_3', startDate: today, endDate, amount: 1000
  } })
  assert.strictEqual(created.projectId, 'pj_3')
  assert.ok(/^WB-\d{6}-\d{3}$/.test(created.contractNo), '合同号应由系统生成 WB-yyyyMM-序号')
  assert.strictEqual(created.useUnitId, 'uu_1', '使用单位应从项目抄快照')
  assert.strictEqual(created.projectName, '待签项目')
}

async function checkBillingRoutes() {
  const generated = await mockRequest({ method: 'POST', url: '/contracts/ct_3/billing-plan', data: { cycle: 'QUARTER' } })
  assert.ok(generated.plans.length >= 1, '收费计划应至少生成一期')
  assert.strictEqual(generated.plans[0].periodNo, 1, '期次应从 1 连续编号')
  const total = generated.plans.reduce((s, p) => s + p.amount, 0)
  assert.strictEqual(Math.round(total), 180000, '分期金额合计应等于合同金额')

  const text = await mockRequest({ method: 'GET', url: '/contracts/ct_3/remind-text' })
  assert.ok(text.text.includes('HT-2026-002'), '催缴话术应包含合同号')

  const today = formatTime(new Date()).slice(0, 10)
  const receipt = await mockRequest({ method: 'POST', url: '/contracts/ct_3/receipts', data: {
    amount: 1000, payDate: today, payMethod: 'TRANSFER'
  } })
  assert.ok(receipt.applies.length >= 1, '收款应按最早到期核销')
  const afterReceipt = await mockRequest({ method: 'GET', url: '/contracts/ct_3/ledger' })
  assert.strictEqual(afterReceipt.received, 1000, '台账已收应为净收款额')

  const voided = await mockRequest({ method: 'POST', url: `/receipts/${receipt.id}/void` })
  assert.strictEqual(voided.amount, -1000, '红字冲销应记负金额流水')
  const afterVoid = await mockRequest({ method: 'GET', url: '/contracts/ct_3/ledger' })
  assert.strictEqual(afterVoid.received, 0, '冲销后已收应回退')
  assert.strictEqual(afterVoid.plans.reduce((s, p) => s + p.applied, 0), 0, '冲销后核销额应回退')

  const summary = await mockRequest({ method: 'GET', url: '/billing/summary' })
  assert.ok(summary.receivable >= 180000, '汇总应收应包含合同计划')
  assert.ok(Array.isArray(summary.overduePlans) && Array.isArray(summary.paidPlans), '汇总应派生欠费/已收清单')

  const reminded = await mockRequest({ method: 'POST', url: '/contracts/ct_3/remind', data: { channel: 'SITE_MSG' } })
  assert.strictEqual(reminded.contractId, 'ct_3', '催缴应写入合同记录')
  let repeated = null
  try {
    await mockRequest({ method: 'POST', url: '/contracts/ct_3/remind', data: {} })
  } catch (e) { repeated = e }
  assert.strictEqual(repeated && repeated.code, 422, '30 天内重复催缴应拒绝')

  await mockRequest({ method: 'POST', url: '/auth/login', data: { phone: '13800003005', password: '123456' } })
  const messages = await mockRequest({ method: 'GET', url: '/messages' })
  assert.ok(messages.list.some((m) => m.title === '合同缴费提醒'), '客户单位消息中心应收到催缴站内消息')
}

function checkMockRouteOrder() {
  const { routes } = require('../mock/server')
  const segments = (p) => p.split('/').filter(Boolean)
  for (let i = 0; i < routes.length; i++) {
    const a = segments(routes[i][1])
    for (let j = i + 1; j < routes.length; j++) {
      if (routes[i][0] !== routes[j][0]) continue
      const b = segments(routes[j][1])
      if (a.length !== b.length) continue
      let shadows = true
      let staticShadow = false
      for (let k = 0; k < a.length; k++) {
        if (a[k].startsWith(':')) {
          if (!b[k].startsWith(':')) staticShadow = true
          continue
        }
        if (a[k] !== b[k]) {
          shadows = false
          break
        }
      }
      if (shadows && staticShadow) {
        throw new Error(`mock 路由顺序错误: ${routes[i][0]} ${routes[i][1]} 会遮蔽 ${routes[j][1]}`)
      }
    }
  }
}

async function main() {
  await checkMockEnvelope()
  await checkRequestEnvelope()
  await checkUploadTransport()
  await checkContractRoutes()
  await checkBillingRoutes()
  checkMockRouteOrder()
  console.log('verify-service-contract: 信封、幂等、上传、合同项目维度、收费核销与路由顺序一致')
}

main().catch((e) => {
  console.error('verify-service-contract 失败:', e && e.message ? e.message : e)
  process.exit(1)
})
