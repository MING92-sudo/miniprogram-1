import axios from 'axios'

export const API_BASE = import.meta.env.VITE_API_BASE || '/api'

/** 幂等键（AGENTS §3：所有写接口自动携带 X-Idempotency-Key） */
export function idempotencyKey() {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) {
    return crypto.randomUUID()
  }
  return 'idem-' + Date.now() + '-' + Math.random().toString(36).slice(2, 12)
}

/** 统一解析 {code,message,data} 响应。 */
export function resolveEnvelope(body) {
  if (body && typeof body === 'object' && 'code' in body) {
    if (body.code === 0) {
      return body.data
    }
    const err = new Error(body.message || `业务错误 ${body.code}`)
    err.code = body.code
    err.data = body.data || null
    throw err
  }
  return body
}

export function isAuthError(e) {
  return Boolean(e) && (e.code === 401 || e.response?.status === 401)
}

/** 二进制响应的 envelope 甄别：服务端以 JSON envelope 覆写二进制（如 HTTP 200 的 401）时抛错，否则原样返回 blob */
export async function resolveBlobResponse(blob, contentType) {
  if (!/json/i.test(contentType || '')) return blob
  let body
  try { body = JSON.parse(await blob.text()) } catch { return blob }
  if (!(body && typeof body === 'object' && 'code' in body) || body.code === 0) return blob
  resolveEnvelope(body)
  return blob
}

// 401 统一跳登录：由 auth store 注册，避免 api ↔ router 循环依赖
let unauthorizedHandler = null
export function onUnauthorized(fn) {
  unauthorizedHandler = fn
}

const http = axios.create({ baseURL: API_BASE, timeout: 30000 })

http.interceptors.request.use((cfg) => {
  const token = localStorage.getItem('admin_token')
  if (token) {
    cfg.headers.set('Authorization', `Bearer ${token}`)
  }
  const m = (cfg.method || '').toLowerCase()
  if ((m === 'post' || m === 'put' || m === 'patch') && !cfg.headers.get('X-Idempotency-Key')) {
    cfg.headers.set('X-Idempotency-Key', idempotencyKey())
  }
  return cfg
})

function rejectEnvelope(e) {
  if (isAuthError(e) && unauthorizedHandler) {
    unauthorizedHandler()
  }
  return Promise.reject(e)
}

http.interceptors.response.use(
  async (resp) => {
    try {
      if (resp.data instanceof Blob) {
        return await resolveBlobResponse(resp.data, resp.headers?.['content-type'])
      }
      return resolveEnvelope(resp.data)
    } catch (e) {
      return rejectEnvelope(e)
    }
  },
  (error) => {
    const body = error.response && error.response.data
    if (body && typeof body === 'object' && 'code' in body) {
      try {
        return resolveEnvelope(body)
      } catch (e) {
        return rejectEnvelope(e)
      }
    }
    const status = error.response ? error.response.status : 0
    // 网关/代理直返的 401（无 envelope）也要统一跳登录；envelope 路径已在上面 return，不会重复触发
    if (status === 401 && unauthorizedHandler) {
      unauthorizedHandler()
    }
    const err = new Error(status === 0 ? '网络异常，请检查后端服务' : `请求失败 (${status})`)
    err.code = status || -1
    return Promise.reject(err)
  }
)

export default http
