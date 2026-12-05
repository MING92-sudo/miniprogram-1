import http from './client'


/** 工单池列表：默认分页 size=20，管理端列表传大 size 拉全量 */
export function workOrders(params) {
  return http.get('/work-orders', { params: params || {} })
}

/** 未认领 PENDING 幂等 ok； */
export function releaseToPool(id) {
  return http.post(`/admin/orders/${id}/release-to-pool`, {})
}

/** 管理端派单：仅未认领 PENDING 工单；指定主维保后工单离开区域池。 */
export function assignOrder(id, data) {
  return http.post(`/admin/orders/${id}/assign`, data)
}
