const { get, put, post } = require('../../utils/request')

function getProjects(params) { return get('/projects', params) }
function getContracts(params) { return get('/contracts', params) }
function getUsers(params) { return get('/users', params) }
function getRolesMatrix() {
  return get('/admin/permissions/matrix').then((data) => {
    const roles = (data.roles || []).map((r) => r.code)
    return (data.capabilities || []).map((c) => {
      const states = {}
      roles.forEach((r) => { states[r] = (data.states && data.states[c.code] && data.states[c.code][r]) || '-' })
      return { code: c.code, states }
    })
  })
}
function getStats() { return get('/stats') }
function getAudit(params) { return get('/audit', params) }
function getSettings() { return get('/settings') }
function updateSetting(key, value) { return put('/settings/' + key, { value }) }
function getBillingSummary() { return get('/billing/summary') }
function getBillingLedger(contractId) { return get('/contracts/' + contractId + '/ledger') }
function remindContract(contractId) { return post('/contracts/' + contractId + '/remind', {}) }

module.exports = {
  getProjects, getContracts, getUsers, getRolesMatrix, getStats, getAudit, getSettings, updateSetting,
  getBillingSummary, getBillingLedger, remindContract
}