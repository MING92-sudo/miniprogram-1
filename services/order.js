// 工单模块（列表/详情/签到/清单/签退/平台重报）
const { get, post } = require('../utils/request')

// 工单列表（分页 page 从 1 开始，size 默认 20）
function getOrderList(params) {
  return get('/work-orders', params)
}

// 工单详情
function getOrderDetail(orderId) {
  return get(`/work-orders/${orderId}`)
}

// 扫码识别电梯 → 关联工单
function resolveByElevatorCode(elevatorCode) {
  return get('/work-orders/resolve-by-elevator', { elevatorCode })
}

function checkin(orderId, data, options) {
  return post(`/work-orders/${orderId}/checkin`, data, options)
}

function partnerCandidates(orderId) {
  return get(`/work-orders/${orderId}/partner-candidates`)
}

function assignPartner(orderId, employeeId) {
  return post(`/work-orders/${orderId}/assign-partner`, { employeeId })
}

// 获取作业清单（含检查项）
function getChecklist(orderId) {
  return get(`/work-orders/${orderId}/checklist`)
}

// 提交检查项填写结果
function submitChecklistItem(orderId, itemId, data) {
  return post(`/work-orders/${orderId}/checklist/${itemId}`, data)
}

function runItemThisTime(orderId, itemId) {
  return post(`/work-orders/${orderId}/checklist/${itemId}/run-this-time`, {})
}

// 签退提交（后端自动转发平台 2.6，失败不自动重试）
function checkout(orderId, data, options) {
  const idem = options && options.idempotencyKey
  return post(`/work-orders/${orderId}/checkout`, data,
    { idempotencyKey: idem || 'co_' + orderId })
}

function signRequest(recordId) {
  return post(`/work-orders/${recordId}/sign-request`, {}, { idempotencyKey: 'signreq_' + recordId })
}

function getRecordDetail(recordId) {
  return get(`/records/${recordId}`)
}

// 归档投影（PDF 重签 URL + SHA-256）：同 sign-request，后端按记录 id 定位
function getRecordArchive(recordId) {
  return get(`/work-orders/${recordId}/archive`)
}

module.exports = {
  getOrderList,
  getOrderDetail,
  resolveByElevatorCode,
  checkin,
  partnerCandidates,
  assignPartner,
  getChecklist,
  submitChecklistItem,
  runItemThisTime,
  checkout,
  signRequest,
  getRecordArchive,
  getRecordDetail
}
