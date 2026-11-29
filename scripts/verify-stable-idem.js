const path = require('path')
const assert = require('assert')
const ROOT = path.join(__dirname, '..')

// 页面级稳定幂等键：进入表单生成一次，提交失败/超时重试复用，成功后清空。
const idem = require(path.join(ROOT, 'utils/idem-key.js'))

function fakePage(initial) {
  const page = { data: Object.assign({}, initial) }
  page.setData = (patch) => Object.assign(page.data, patch)
  return page
}

let checks = 0
function check(name, fn) {
  fn()
  checks++
  console.log('  ok  ' + name)
}

// 1. 首次 acquire 生成键，再次 acquire 复用同一键（重试不产生新键）
check('acquire 生成一次且重试复用', () => {
  const page = fakePage({})
  const k1 = idem.acquire(page, 'idemKey')
  const k2 = idem.acquire(page, 'idemKey')
  assert(k1 && typeof k1 === 'string', '应生成非空字符串键')
  assert.strictEqual(k1, k2, '重试必须复用同一个键')
})

// 2. 成功后 release 清空，下次 acquire 生成新键（新一次提交）
check('release 后生成新键', () => {
  const page = fakePage({})
  const k1 = idem.acquire(page, 'idemKey')
  idem.release(page, 'idemKey')
  assert.strictEqual(page.data.idemKey, '', 'release 应清空键')
  const k2 = idem.acquire(page, 'idemKey')
  assert.notStrictEqual(k1, k2, '新一轮提交应生成新键')
})

// 3. 不同字段互不干扰（页面同时有报修键和移交键）
check('不同字段互不干扰', () => {
  const page = fakePage({})
  const a = idem.acquire(page, 'faultIdemKey')
  const b = idem.acquire(page, 'handoverIdemKey')
  assert.notStrictEqual(a, b)
  idem.release(page, 'faultIdemKey')
  assert.strictEqual(idem.acquire(page, 'handoverIdemKey'), b, '释放一个字段不影响另一个')
})

// 4. 已有键的页面（预置）不会覆盖
check('预置键不会被覆盖', () => {
  const page = fakePage({ idemKey: 'prefilled' })
  assert.strictEqual(idem.acquire(page, 'idemKey'), 'prefilled')
})

// 5. 静态检查：创建类 service 调用处显式透传 idempotencyKey
const fs = require('fs')
const reportPage = fs.readFileSync(path.join(ROOT, 'pages/order/report/index.js'), 'utf8')
const handoverPage = fs.readFileSync(path.join(ROOT, 'pkg-handover/pages/create/index.js'), 'utf8')
check('报修页透传 idempotencyKey', () => {
  assert(/idempotencyKey/.test(reportPage), '报修页未透传 idempotencyKey')
  assert(/idem\.acquire|acquire\(/.test(reportPage), '报修页未用 acquire 生成稳定键')
  assert(/idem\.release|release\(/.test(reportPage), '报修页成功后未 release 键')
})
check('移交页透传 idempotencyKey', () => {
  assert(/idempotencyKey/.test(handoverPage), '移交页未透传 idempotencyKey')
  assert(/idem\.acquire|acquire\(/.test(handoverPage), '移交页未用 acquire 生成稳定键')
  assert(/idem\.release|release\(/.test(handoverPage), '移交页成功后未 release 键')
})

console.log('stable-idem verify passed: ' + checks + ' checks')
