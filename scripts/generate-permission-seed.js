#!/usr/bin/env node
// 从静态权限矩阵生成 V87 种子；--write 写入，--check 与磁盘比较。
const fs = require('fs')
const path = require('path')

const ROOT = path.resolve(__dirname, '..')
const MATRIX = path.join(ROOT, 'backend/src/main/java/com/cqwlw/maintenance/auth/PermissionMatrix.java')
const ROLES = path.join(ROOT, 'backend/src/main/java/com/cqwlw/maintenance/auth/RoleCatalog.java')
const LABELS = path.join(ROOT, 'admin/src/ui/labels.js')
const OUT = path.join(ROOT, 'backend/src/main/resources/db/migration/V87__rbac_db_source.sql')

const DDL = `CREATE TABLE sys_role (
  role_code      VARCHAR(32)  NOT NULL PRIMARY KEY,
  name           VARCHAR(64)  NOT NULL,
  department     VARCHAR(16)  NULL,
  principal_type VARCHAR(16)  NOT NULL DEFAULT 'EMPLOYEE',
  admin_console  TINYINT      NOT NULL DEFAULT 0,
  parent_role    VARCHAR(32)  NULL,
  builtin        TINYINT      NOT NULL DEFAULT 0,
  status         TINYINT      NOT NULL DEFAULT 1,
  sort           INT          NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色目录：PLATFORM_ADMIN 冻结，其余授权可编辑';

CREATE TABLE sys_capability (
  code   VARCHAR(64) NOT NULL PRIMARY KEY,
  module VARCHAR(32) NOT NULL,
  name   VARCHAR(64) NOT NULL,
  access VARCHAR(8)  NOT NULL,
  sort   INT         NOT NULL DEFAULT 0,
  status TINYINT     NOT NULL DEFAULT 1
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='能力目录';

CREATE TABLE sys_role_capability (
  role_code VARCHAR(32) NOT NULL,
  cap_code  VARCHAR(64) NOT NULL,
  state     VARCHAR(1)  NOT NULL COMMENT 'Y/C；无行=DENY',
  PRIMARY KEY (role_code, cap_code),
  KEY idx_rc_cap (cap_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色×能力三态授权';`

function read(file) {
  return fs.readFileSync(file, 'utf8').replace(/\r\n/g, '\n')
}

function parseMatrix() {
  const src = read(MATRIX).replace(/\/\/[^\n]*/g, '')
  const constants = {}
  for (const m of src.matchAll(/public static final String\s+(\w+)\s*=\s*"([^"]+)"/g)) {
    constants[m[1]] = m[2]
  }
  const aliasBlock = src.match(/String\s+PA\s*=\s*"PLATFORM_ADMIN"([\s\S]*?);/)
  if (!aliasBlock) throw new Error('未找到后端规范角色别名声明')
  const aliases = { PA: 'PLATFORM_ADMIN' }
  for (const m of aliasBlock[1].matchAll(/(\w+)\s*=\s*"([^"]+)"/g)) {
    aliases[m[1]] = m[2]
  }
  const states = {}
  for (const m of src.matchAll(/\b([yc])\(\s*([A-Z][A-Z0-9_]*)\s*((?:,[^)]*)?)\)/g)) {
    if (/\bvoid\s*$/.test(src.slice(Math.max(0, m.index - 12), m.index))) continue
    const code = constants[m[2]]
    if (!code) throw new Error('未知矩阵常量: ' + m[2])
    const row = states[code] || (states[code] = {})
    const args = m[3] ? m[3].slice(1).split(',').map(s => s.trim()).filter(Boolean) : []
    for (const arg of args) {
      const role = aliases[arg] || constants[arg] || arg.replace(/^"|"$/g, '')
      row[role] = m[1] === 'y' ? 'Y' : 'C'
    }
  }
  for (const code of Object.keys(states)) states[code].PLATFORM_ADMIN = 'Y'
  return { constants, states }
}

function parseRoles() {
  const src = read(ROLES)
  const constants = {}
  for (const m of src.matchAll(/public static final String\s+(\w+)\s*=\s*"([^"]+)";/g)) {
    constants[m[1]] = m[2]
  }
  const resolve = (token) => {
    if (token === 'null') return null
    return constants[token] || token.replace(/^"|"$/g, '')
  }
  const re = /CANONICAL\.put\((\w+),\s*new Role\((\w+),\s*(\w+|null),\s*"([^"]+)",\s*(true|false),\s*(\w+|null)\)\);/g
  const roles = []
  for (const m of src.matchAll(re)) {
    const code = resolve(m[1])
    roles.push({
      code,
      name: m[4],
      department: resolve(m[3]),
      principalType: code.startsWith('CLIENT') ? 'CUSTOMER' : 'EMPLOYEE',
      adminConsole: m[5] === 'true',
      parent: resolve(m[6]),
      builtin: code === 'PLATFORM_ADMIN',
      sort: roles.length,
    })
  }
  if (roles.length !== 13) throw new Error('规范角色数不是 13: ' + roles.length)
  return roles
}

function parseLabels() {
  const src = read(LABELS)
  const labels = {}
  for (const m of src.matchAll(/'([a-z][a-z_]*:[a-z][a-z_]*)':\s*'([^']*)'/g)) {
    labels[m[1]] = m[2]
  }
  return labels
}

function accessOf(code) {
  if (/:(view|read|list|download|export|view_pool|view_own|billing_view|elevator_view|worker_view)$/.test(code)) return 'READ'
  if (/:(create|edit|update|delete|submit|sign|sign_install|sign_maint|confirm|review|review_return|void|rectify|inspect|receive|dispatch|grab|accept|assign_partner|generate|toggle|register|sync|amend|archive|refuse|spotcheck|transfer|reset_password|disable|invite|user_manage|notify_client)$/.test(code)) return 'WRITE'
  return 'ACTION'
}

function sqlStr(value) {
  return value == null ? 'NULL' : `'${String(value).replace(/'/g, "''")}'`
}

function build() {
  const { states } = parseMatrix()
  const roles = parseRoles()
  const labels = parseLabels()
  const matrixCodes = Object.keys(states)
  if (matrixCodes.length !== 86) throw new Error('矩阵能力码数不是 86: ' + matrixCodes.length)

  states['console:read'] = {}
  states['console:write'] = {}
  for (const role of roles) {
    if (role.adminConsole) {
      states['console:read'][role.code] = role.code === 'PLATFORM_ADMIN' ? 'Y' : 'C'
    }
    if (role.code === 'PLATFORM_ADMIN') states['console:write'][role.code] = 'Y'
  }
  const capCodes = ['console:read', 'console:write', ...matrixCodes]

  const roleValues = roles.map(r => `  (${sqlStr(r.code)}, ${sqlStr(r.name)}, ${sqlStr(r.department)}, ${sqlStr(r.principalType)}, ${r.adminConsole ? 1 : 0}, ${sqlStr(r.parent)}, ${r.builtin ? 1 : 0}, 1, ${r.sort})`).join(',\n')
  const capValues = capCodes.map((code, i) => `  (${sqlStr(code)}, ${sqlStr(code.split(':')[0])}, ${sqlStr(labels[code] || code)}, '${accessOf(code)}', ${i}, 1)`).join(',\n')

  const grants = []
  roles.forEach((role, ri) => capCodes.forEach((cap, ci) => {
    const state = states[cap] && states[cap][role.code]
    if (state) grants.push({ role: role.code, cap, state, ri, ci })
  }))
  grants.sort((a, b) => a.ri - b.ri || a.ci - b.ci)
  const grantValues = grants.map(g => `  (${sqlStr(g.role)}, ${sqlStr(g.cap)}, '${g.state}')`).join(',\n')

  const sql = `-- 权限数据库事实源：角色目录、能力目录、角色×能力三态授权。
-- 种子由 scripts/generate-permission-seed.js 生成，请勿手改。
-- V87 一经发布即冻结；后续矩阵变更请追加 V88+ 迁移，不要重写本文件。

${DDL}

INSERT INTO sys_role (role_code, name, department, principal_type, admin_console, parent_role, builtin, status, sort) VALUES
${roleValues};

INSERT INTO sys_capability (code, module, name, access, sort, status) VALUES
${capValues};

INSERT INTO sys_role_capability (role_code, cap_code, state) VALUES
${grantValues};
`
  return { sql, roles: roles.length, caps: capCodes.length, grants: grants.length }
}

const result = build()
if (process.argv.includes('--write')) {
  if (fs.existsSync(OUT) && !process.argv.includes('--force')) {
    console.error('V87 已存在且可能已执行；禁止原地重写。请追加 V88+ 迁移，首次生成才可显式 --force。')
    process.exit(1)
  }
  fs.writeFileSync(OUT, result.sql, 'utf8')
  console.log(`wrote ${path.relative(ROOT, OUT)}: ${result.roles} roles, ${result.caps} caps, ${result.grants} grants`)
} else if (process.argv.includes('--check')) {
  const current = read(OUT)
  if (current !== result.sql) {
    console.error('V87 种子与静态矩阵不一致。V87 已发布时请追加 V88+ 迁移并更新 PermissionSeedEquivalenceTest；首次生成才使用 --write。')
    process.exit(1)
  }
  console.log(`verified V87: ${result.roles} roles, ${result.caps} caps, ${result.grants} grants`)
} else {
  console.log(`would write ${path.relative(ROOT, OUT)}: ${result.roles} roles, ${result.caps} caps, ${result.grants} grants`)
}
