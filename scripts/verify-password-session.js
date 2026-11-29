// 改密后会话吊销的前端契约：成功回调必须清本地登录态并强制重新登录（不再有"员工不改会话"分支）。
const fs = require('fs')
const path = require('path')
const assert = require('assert')
const ROOT = path.join(__dirname, '..')

const page = fs.readFileSync(path.join(ROOT, 'pages/profile/password.js'), 'utf8')
const results = []
function check(name, fn) {
  try { fn(); results.push({ name, ok: true }) } catch (e) { results.push({ name, ok: false, err: e.message }) }
}

check('改密页已从 utils/auth 引入 clearAuth', () => {
  assert(/const\s*\{[^}]*clearAuth[^}]*\}\s*=\s*require\(['"]\.\.\/\.\.\/utils\/auth['"]\)/.test(page),
    '未从 utils/auth 解构 clearAuth')
})

check('成功回调调用 clearAuth 清理本地登录态', () => {
  assert(/\.then\(\(\)\s*=>\s*\{[\s\S]*?clearAuth\(\)/.test(page), '.then 成功回调中未调用 clearAuth()')
})

check('改密成功后强制跳转登录页', () => {
  assert(/reLaunch\(\{[^}]*url:\s*['"]\/pages\/login\/index['"]/.test(page),
    '未 reLaunch 到登录页')
})

check('不再保留"员工改密不动会话"的旧分支', () => {
  assert(!/员工改密不动会话/.test(page), '仍存在员工改密不清会话的旧注释')
  assert(!/修改成功，请牢记新密码/.test(page), '仍存在旧的"无需重新登录"提示')
})

let failed = 0
for (const r of results) {
  console.log(`${r.ok ? 'PASS' : 'FAIL'}  ${r.name}${r.err ? ' — ' + r.err : ''}`)
  if (!r.ok) failed++
}
console.log(`\n${results.length - failed}/${results.length} checks passed`)
process.exit(failed ? 1 : 0)
