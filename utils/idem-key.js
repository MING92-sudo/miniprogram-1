// 页面级稳定幂等键：一次提交生命周期内复用同一个键，避免用户重复点击/超时重试时服务端重复建单。
// 约定：进入表单 acquire 一次 → 每次提交（含失败重试）复用 → 成功后 release 清空，下次提交生成新键。
// request.js 的默认随机键保留作兜底，本工具只服务需要「稳定键」的创建类页面。
const { uuid } = require('./util')

function acquire(page, field) {
  const key = field || 'idemKey'
  const current = page.data && page.data[key]
  if (current) {
    return current
  }
  const value = 'idem_' + uuid()
  if (typeof page.setData === 'function') {
    page.setData({ [key]: value })
  } else {
    page.data = page.data || {}
    page.data[key] = value
  }
  return value
}

function release(page, field) {
  const key = field || 'idemKey'
  if (typeof page.setData === 'function') {
    page.setData({ [key]: '' })
  } else if (page.data) {
    page.data[key] = ''
  }
}

module.exports = { acquire, release }
