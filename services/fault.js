// 故障上报与闭环模块
const { get, post } = require('../utils/request')
const { put } = require('../utils/request')

// 故障上报（options 可传 idempotencyKey 做稳定幂等）
function reportFault(data, options) {
  return post('/faults', data, options)
}

// 故障列表
function getFaultList(params) {
  return get('/faults', params)
}

// 故障详情
function getFaultDetail(id) {
  return get(`/faults/${id}`)
}

// 维修过程字段（现场情况/待办事项/处理结果/维修结束时间）
function updateFault(id, data) {
  return put(`/faults/${id}`, data)
}

// 急修单闭环：处理结果 + 使用单位安全管理员签字契约保留、小程序暂无入口：现闭环走 submit → confirm（使用单位确认）
function closeFault(id, data) {
  return post(`/faults/${id}/close`, {
    result: data.result,
    signature: data.signature
  })
}

function grabFault(id) {
  return post(`/faults/${id}/grab`, {}, { idempotencyKey: 'grab_' + id })
}

function arriveFault(id, lat, lng) {
  return post(`/faults/${id}/arrive`, { lat, lng }, { idempotencyKey: 'arrive_' + id })
}

// 提交允许整改后重提：由调用方按“本次提交尝试”传幂等键，避免第二次提交重放第一次结果
function submitFault(id, data, options) {
  return post(`/faults/${id}/submit`, data, { idempotencyKey: options && options.idempotencyKey })
}

function confirmFault(id, pass, reason, signature) {
  return post(`/faults/${id}/confirm`, { pass, reason, signature }, { idempotencyKey: 'confirm_' + id })
}

function cancelFault(id, reason) {
  return post(`/faults/${id}/cancel`, { reason }, { idempotencyKey: 'cancel_' + id })
}

function evaluateFault(id, score, text) {
  return post(`/faults/${id}/evaluate`, { score, text }, { idempotencyKey: 'evaluate_' + id })
}

module.exports = {
  reportFault,
  getFaultList,
  getFaultDetail,
  updateFault,
  closeFault,
  grabFault,
  arriveFault,
  submitFault,
  confirmFault,
  cancelFault,
  evaluateFault
}
