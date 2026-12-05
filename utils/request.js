const config = require('../config/index')
const { ERROR_CODES } = require('../constants/index')
const { getToken, clearAuth } = require('./auth')
const { uuid } = require('./util')

// 401：清登录态（Storage + globalData）并引导重新登录
function handleUnauthorized() {
  clearAuth()
  const app = typeof getApp === 'function' ? getApp() : null
  if (app && typeof app.logout === 'function') {
    app.logout() // 同步清 globalData（内部会再次 clearAuth，幂等无害）
  }
  const { redirectToLogin } = require('./guard')
  redirectToLogin()
}

// 统一处理响应：HTTP 状态码与业务码口径一致
function handleResponse(res, resolve, reject, needAuth) {
  const body = res.data || {}
  // 401：登录态失效；免登录链（needAuth:false）以 401 表链接失效，只按业务错误返回、不清会话
  if (res.statusCode === 401 || body.code === 401) {
    if (needAuth !== false) handleUnauthorized()
    reject({ code: 401, message: (body && body.message) || ERROR_CODES[401] })
    return
  }
  // 业务成功
  if (res.statusCode >= 200 && res.statusCode < 300 && body.code === 0) {
    resolve(body.data)
    return
  }
  // 业务错误
  reject({
    code: body.code != null ? body.code : res.statusCode,
    message: body.message || '请求失败'
  })
}

// 统一传输骨架：鉴权、幂等头、看门狗与响应信封只在这里处理一次。
// 看门狗用于 wx.request 弱网/假死不回调的场景，避免按钮永久 loading。
function createTransport(options, send) {
  const {
    header = {}, needAuth = true, method = 'GET', timeout, idempotencyKey,
    token, json = true, idempotent = true
  } = options
  const h = Object.assign(json ? { 'Content-Type': 'application/json' } : {}, header)
  const authToken = token || (needAuth ? getToken() : '')
  if (needAuth && authToken) {
    h.Authorization = `Bearer ${authToken}`
  }
  const m = String(method).toUpperCase()
  if (idempotent && ['POST', 'PUT', 'PATCH'].indexOf(m) > -1 && !h['X-Idempotency-Key']) {
    h['X-Idempotency-Key'] = idempotencyKey || uuid()
  }
  const timeoutMs = timeout || config.requestTimeout

  return new Promise((resolve, reject) => {
    let settled = false
    let timer = null
    const settle = (fn) => {
      if (settled) return
      settled = true
      if (timer) clearTimeout(timer)
      fn()
    }
    timer = setTimeout(() => {
      settle(() => reject({ code: -1, message: '请求超时，请检查网络后重试' }))
    }, timeoutMs + 2000)
    const onSuccess = (res) => settle(() => handleResponse(res, resolve, reject, needAuth))
    const onFail = (err) => settle(() => reject({ code: -1, message: (err && err.errMsg) || '网络异常' }))
    send({ h, method: m, timeoutMs, onSuccess, onFail })
  })
}

// mock 模式写请求幂等：同 key + 同 body 重放首次成功结果，避免 useMock 下签到/签退重试被误判为重复操作。
const mockIdempotency = new Map()
function mockRequestWithIdempotency(options) {
  const { mockRequestEnveloped } = require('../mock/server')
  const method = String(options.method || 'GET').toUpperCase()
  const key = options.idempotencyKey || (options.header && options.header['X-Idempotency-Key'])
  if (!key || ['POST', 'PUT', 'PATCH'].indexOf(method) < 0) return mockRequestEnveloped(options)
  let fingerprint
  try {
    fingerprint = key + '|' + method + '|' + options.url + '|' + JSON.stringify(options.data || {})
  } catch (e) {
    return mockRequestEnveloped(options)
  }
  if (mockIdempotency.has(fingerprint)) {
    return Promise.resolve(JSON.parse(JSON.stringify(mockIdempotency.get(fingerprint))))
  }
  return mockRequestEnveloped(options).then((data) => {
    try {
      mockIdempotency.set(fingerprint, JSON.parse(JSON.stringify(data)))
    } catch (e) { /* 非 JSON 数据不缓存 */ }
    return data
  })
}

function request(options) {
  // Mock 模式：用与生产相同的信封解包，services 看到的成功数据形状一致
  if (config.useMock) {
    return mockRequestWithIdempotency(options)
  }

  const { url, data } = options
  return createTransport(options, ({ h, method, timeoutMs, onSuccess, onFail }) => {
    // 生产/开发统一走自建后端的 wx.request（备案完成后为 https 合法域名）
    wx.request({
      url: config.apiBaseUrl + url,
      method,
      data,
      header: h,
      timeout: timeoutMs,
      success: onSuccess,
      fail: onFail
    })
  })
}

function get(url, data, options) {
  return request(Object.assign({ url, method: 'GET', data }, options))
}

function post(url, data, options) {
  return request(Object.assign({ url, method: 'POST', data }, options))
}

function put(url, data, options) {
  return request(Object.assign({ url, method: 'PUT', data }, options))
}

function del(url, data, options) {
  return request(Object.assign({ url, method: 'DELETE', data }, options))
}

function patch(url, data, options) {
  return request(Object.assign({ url, method: 'PATCH', data }, options))
}

module.exports = { request, get, post, put, del, patch, createTransport }
