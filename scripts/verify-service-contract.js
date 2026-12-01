const assert = require('assert')

let lastRequest = null
let lastUpload = null
global.wx = {
  getStorageSync: () => '',
  setStorageSync: () => {},
  removeStorageSync: () => {},
  getAccountInfoSync: () => ({ miniProgram: { envVersion: 'develop' } }),
  cloud: { callContainer: () => {} },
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
  config.cloud.enabled = false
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
  checkMockRouteOrder()
  console.log('verify-service-contract: mock/prod 信封、幂等头、上传链路与路由顺序一致')
}

main().catch((e) => {
  console.error('verify-service-contract 失败:', e && e.message ? e.message : e)
  process.exit(1)
})
