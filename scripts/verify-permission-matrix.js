const assert = require('assert')
const fs = require('fs')
const path = require('path')
const matrix = require('../constants/permission-matrix')

const javaPath = path.resolve(__dirname, '../backend/src/main/java/com/cqwlw/maintenance/auth/PermissionMatrix.java')
const src = fs.readFileSync(javaPath, 'utf8')
const clean = src.replace(/\/\/[^\n]*/g, '')

const constants = {}
for (const m of clean.matchAll(/public static final String\s+(\w+)\s*=\s*"([^"]+)"/g)) {
  constants[m[1]] = m[2]
}

const aliasBlock = clean.match(/String\s+PA\s*=\s*"PLATFORM_ADMIN"([\s\S]*?);/)
assert.ok(aliasBlock, '未找到后端规范角色别名声明')
const aliases = {}
for (const m of aliasBlock[0].matchAll(/(\w+)\s*=\s*"([^"]+)"/g)) {
  aliases[m[1]] = m[2]
}

const states = {}
for (const m of clean.matchAll(/\b([yc])\(\s*([A-Z][A-Z0-9_]*)\s*((?:,[^)]*)?)\)/g)) {
  if (/\bvoid\s*$/.test(clean.slice(Math.max(0, m.index - 12), m.index))) continue
  const code = constants[m[2]]
  assert.ok(code, '后端权限调用引用了未知常量: ' + m[2])
  const row = states[code] || (states[code] = {})
  const state = m[1] === 'y' ? 'Y' : 'C'
  const args = m[3] ? m[3].slice(1).split(',').map((s) => s.trim()).filter(Boolean) : []
  for (const arg of args) {
    const role = aliases[arg] || constants[arg] || arg.replace(/^"|"$/g, '')
    row[role] = state
  }
}
for (const code of Object.keys(states)) {
  states[code][aliases.PA] = 'Y'
}

const jsCodes = [...matrix.canonicalCodes()].sort()
const javaCodes = Object.keys(states).sort()
assert.deepStrictEqual(javaCodes, jsCodes, '前端权限码集合与后端不一致')

const jsRoles = [...matrix.canonicalRoles()].sort()
const javaRoles = [...new Set(Object.values(states).flatMap((row) => Object.keys(row)))].sort()
assert.deepStrictEqual(javaRoles, jsRoles, '前端规范角色集合与后端不一致')

for (const code of jsCodes) {
  for (const role of jsRoles) {
    const expected = states[code][role] || 'DENY'
    const actual = matrix.state(role, code)
    assert.strictEqual(actual, expected, `${role}/${code}: 前端=${actual} 后端=${expected}`)
  }
}

console.log(`verify-permission-matrix: ${jsCodes.length} 个权限码 × ${jsRoles.length} 个角色三态一致`)
