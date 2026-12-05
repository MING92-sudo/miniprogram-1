import http from './client'

/** 记录单复核：{pass:true} 通过；{pass:false,reason} 退回 */
export function reviewRecord(id, body) {
  return http.post(`/work-orders/${id}/review`, body)
}

/** 送使用单位签署（双签完成后才可发起） */
export function signRequest(id) {
  return http.post(`/work-orders/${id}/sign-request`, {})
}

/** 归档后修订（v2 + 版本留痕，不重报） */
export function amendRecord(id, body) {
  return http.post(`/records/${id}/amend`, body)
}
