const { get, post } = require('../utils/request')

const withKey = (key) => key ? { header: { 'X-Idempotency-Key': key } } : undefined

function getBillingPlan(contractId) {
  return get('/contracts/' + contractId + '/billing-plan')
}

function generateBillingPlan(contractId, data, key) {
  return post('/contracts/' + contractId + '/billing-plan', data, withKey(key))
}

function getBillingLedger(contractId) {
  return get('/contracts/' + contractId + '/ledger')
}

function addReceipt(contractId, data, key) {
  return post('/contracts/' + contractId + '/receipts', data, withKey(key))
}

function voidReceipt(receiptId, key) {
  return post('/receipts/' + receiptId + '/void', {}, withKey(key))
}

function getBillingSummary() {
  return get('/billing/summary')
}

function remindContract(contractId, data, key) {
  return post('/contracts/' + contractId + '/remind', data || {}, withKey(key))
}

function getRemindText(contractId, planId) {
  return get('/contracts/' + contractId + '/remind-text', planId ? { planId } : undefined)
}

module.exports = {
  getBillingPlan,
  generateBillingPlan,
  getBillingLedger,
  addReceipt,
  voidReceipt,
  getBillingSummary,
  remindContract,
  getRemindText
}
