#!/usr/bin/env node
// 从 V87 权限种子生成前端/mock 只读镜像；--write 写入，--check 与磁盘比较。
// 唯一授权事实源是 sys_role_capability（V87 种子），本文件只是生成产物。
const fs = require('fs')
const path = require('path')

const ROOT = path.resolve(__dirname, '..')
const V87 = path.join(ROOT, 'backend/src/main/resources/db/migration/V87__rbac_db_source.sql')
const V35 = path.join(ROOT, 'backend/src/main/resources/db/migration/V35__rbac_v2_schema.sql')
const V67 = path.join(ROOT, 'backend/src/main/resources/db/migration/V67.1__leader_readonly.sql')
const OUT = path.join(ROOT, 'constants/permission-matrix.js')
const OUT_FIXTURE = path.join(ROOT, 'admin/src/ui/__fixtures__/permission-test-states.js')
const OUT_ROLES = path.join(ROOT, 'admin/src/ui/permission-roles.js')

const ROLES = ['PLATFORM_ADMIN', 'INST_MGR', 'INST_PM', 'INST_CLERK', 'INSTALLER',
  'MAINT_MGR', 'MAINT_SUP', 'LEADER', 'MAINT_TECH', 'MAINT_BIZ', 'MAINT_QUALITY',
  'CLIENT_ADMIN', 'CLIENT_SIGNER']

// 旧角色码仅为 mock/历史数据兼容，不参与授权事实（后端已无 ALIAS）。
const ALIAS = {
  ADMIN: 'PLATFORM_ADMIN', SYS_ADMIN: 'PLATFORM_ADMIN',
  INSTALL_MANAGER: 'INST_PM', INSTALL_CLERK: 'INST_CLERK', INSTALL_WORKER: 'INSTALLER',
  MAINT_MANAGER: 'MAINT_MGR', WORKER: 'MAINT_TECH', ASSISTANT: 'MAINT_TECH',
  MAINT_BIZ: 'MAINT_BIZ', MAINT_QUALITY: 'MAINT_QUALITY', UNIT_ADMIN: 'CLIENT_ADMIN'
}

const GRANT = /\('([A-Z_]+)',\s*'([a-z][a-z_]*:[a-z][a-z_]*)',\s*'(Y|C|DENY)'\)/g
const CAPABILITY = /\('([a-z][a-z_]*:[a-z][a-z_]*)'/g

function read(file) {
  return fs.readFileSync(file, 'utf8').replace(/\r\n/g, '\n')
}

function states() {
  const sql = read(V87)
  const out = {}
  let match
  GRANT.lastIndex = 0
  while ((match = GRANT.exec(sql)) !== null) {
    const [, role, code, state] = match
    if (code.startsWith('console:')) continue
    if (state === 'DENY') continue
    if (!out[code]) out[code] = {}
    out[code][role] = state
  }
  return out
}

/** V87 声明的能力码全集；校验每个业务码至少有授权行，防止正则/种子漏码静默通过。 */
function capabilityCodes() {
  const sql = read(V87)
  const start = sql.indexOf('INSERT INTO sys_capability')
  if (start < 0) throw new Error('V87 缺少 sys_capability INSERT')
  const block = sql.slice(start, sql.indexOf(';', start))
  return [...block.matchAll(CAPABILITY)].map((m) => m[1])
}

function scopes() {
  const out = {}
  const sql = read(V35)
  const start = sql.indexOf('INSERT INTO sys_role_scope')
  const block = sql.slice(start, sql.indexOf(';', start))
  for (const match of block.matchAll(/\('([A-Z_]+)',\s*'([A-Z_]+)'/g)) {
    out[match[1]] = match[2]
  }
  const leader = /'LEADER'\s*,\s*'([A-Z_]+)'/.exec(read(V67))
  if (leader) out.LEADER = leader[1]
  for (const role of ROLES) {
    if (!out[role]) throw new Error('缺少角色数据范围: ' + role)
  }
  return out
}

function build() {
  const stateMap = states()
  const caps = capabilityCodes()
  const declared = new Set(caps)
  if (declared.size !== caps.length) throw new Error('V87 sys_capability 存在重复能力码')
  for (const code of caps) {
    if (!code.startsWith('console:') && !stateMap[code]) {
      throw new Error('V87 能力码缺少授权行: ' + code)
    }
  }
  for (const code of Object.keys(stateMap)) {
    if (!declared.has(code)) throw new Error('授权行引用未声明能力码: ' + code)
  }
  const scopeMap = scopes()
  const roleStates = {}
  for (const [code, row] of Object.entries(stateMap)) {
    for (const [role, state] of Object.entries(row)) {
      if (!roleStates[role]) roleStates[role] = {}
      roleStates[role][code] = state
    }
  }
  const roleLines = ROLES.map((r) => `  ${r}: '${r}'`).join(',\n')
  const aliasLines = Object.entries(ALIAS).map(([k, v]) => `  ${k}: '${v}'`).join(',\n')
  const scopeLines = ROLES.map((r) => `  ${r}: '${scopeMap[r]}'`).join(',\n')
  const mirror = `// 由 scripts/generate-permission-mirror.js 从 V87/V35/V67.1 生成，勿手改。
// 唯一授权事实源是 sys_role_capability（V87 种子）；本文件仅供 mock/脚本与前端兜底展示。
const ROLE = {
${roleLines}
}
const ALIAS = {
${aliasLines}
}
const SCOPE = {
${scopeLines}
}
const STATES = ${JSON.stringify(stateMap, null, 2)}

function canonical(anyCode) {
  if (anyCode == null) return null
  if (ROLE[anyCode]) return anyCode
  return ALIAS[anyCode] || null
}
function state(role, code) {
  if (code == null || !STATES[code]) throw new Error('未知权限码: ' + code)
  const r = canonical(role)
  if (r == null) return 'DENY'
  return STATES[code][r] || 'DENY'
}
function allowsNew(role, code) { return state(role, code) === 'Y' }
function canonicalCodes() { return new Set(Object.keys(STATES)) }
function canonicalRoles() { return new Set(Object.keys(ROLE)) }
function defaultScope(role) {
  const r = canonical(role)
  return r == null ? null : (SCOPE[r] || null)
}

module.exports = { ROLE, ALIAS, SCOPE, canonical, state, allowsNew, canonicalCodes, canonicalRoles, defaultScope }
`
  const fixture = `// 由 scripts/generate-permission-mirror.js 从 V87 生成：权限码词汇 + 测试夹具，勿手改。
export const TEST_STATES = ${JSON.stringify(roleStates, null, 2)}
`
  const rolesFile = `// 由 scripts/generate-permission-mirror.js 从 V87/V35/V67.1 生成，勿手改。
export const ROLE = {
${roleLines}
}
export const ALIAS = {
${aliasLines}
}
export const SCOPE = {
${scopeLines}
}
`
  return { mirror, fixture, rolesFile, codeCount: Object.keys(stateMap).length }
}

const result = build()
if (process.argv.includes('--write')) {
  fs.mkdirSync(path.dirname(OUT_FIXTURE), { recursive: true })
  fs.writeFileSync(OUT, result.mirror, 'utf8')
  fs.writeFileSync(OUT_FIXTURE, result.fixture, 'utf8')
  fs.writeFileSync(OUT_ROLES, result.rolesFile, 'utf8')
  console.log('wrote permission mirror + fixture + roles: ' + result.codeCount + ' codes')
} else {
  const mirrorOk = read(OUT) === result.mirror
  const fixtureOk = read(OUT_FIXTURE) === result.fixture
  const rolesOk = read(OUT_ROLES) === result.rolesFile
  if (!mirrorOk || !fixtureOk || !rolesOk) {
    console.error('权限镜像/测试夹具/角色词汇与 V87 种子不一致；请运行 node scripts/generate-permission-mirror.js --write')
    process.exit(1)
  }
  console.log('verified permission mirror + fixture + roles: ' + result.codeCount + ' codes')
}
