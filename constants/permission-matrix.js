// 由 scripts/generate-permission-mirror.js 从 V87/V35/V67.1 生成，勿手改。
// 唯一授权事实源是 sys_role_capability（V87 种子）；本文件仅供 mock/脚本与前端兜底展示。
const ROLE = {
  PLATFORM_ADMIN: 'PLATFORM_ADMIN',
  INST_MGR: 'INST_MGR',
  INST_PM: 'INST_PM',
  INST_CLERK: 'INST_CLERK',
  INSTALLER: 'INSTALLER',
  MAINT_MGR: 'MAINT_MGR',
  MAINT_SUP: 'MAINT_SUP',
  LEADER: 'LEADER',
  MAINT_TECH: 'MAINT_TECH',
  MAINT_BIZ: 'MAINT_BIZ',
  MAINT_QUALITY: 'MAINT_QUALITY',
  CLIENT_ADMIN: 'CLIENT_ADMIN',
  CLIENT_SIGNER: 'CLIENT_SIGNER'
}
const ALIAS = {
  ADMIN: 'PLATFORM_ADMIN',
  SYS_ADMIN: 'PLATFORM_ADMIN',
  INSTALL_MANAGER: 'INST_PM',
  INSTALL_CLERK: 'INST_CLERK',
  INSTALL_WORKER: 'INSTALLER',
  MAINT_MANAGER: 'MAINT_MGR',
  WORKER: 'MAINT_TECH',
  ASSISTANT: 'MAINT_TECH',
  MAINT_BIZ: 'MAINT_BIZ',
  MAINT_QUALITY: 'MAINT_QUALITY',
  UNIT_ADMIN: 'CLIENT_ADMIN'
}
const SCOPE = {
  PLATFORM_ADMIN: 'ALL',
  INST_MGR: 'ORG',
  INST_PM: 'PROJECT',
  INST_CLERK: 'PROJECT',
  INSTALLER: 'SELF',
  MAINT_MGR: 'ALL',
  MAINT_SUP: 'TEAM',
  LEADER: 'TEAM',
  MAINT_TECH: 'SELF',
  MAINT_BIZ: 'ORG',
  MAINT_QUALITY: 'ORG',
  CLIENT_ADMIN: 'ORG_FLAT',
  CLIENT_SIGNER: 'ORG_FLAT'
}
const STATES = {
  "handover:view": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y",
    "INST_PM": "C",
    "INST_CLERK": "C",
    "INSTALLER": "C",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y",
    "LEADER": "Y",
    "MAINT_TECH": "C"
  },
  "handover:create": {
    "PLATFORM_ADMIN": "Y",
    "INST_PM": "Y",
    "INST_CLERK": "Y"
  },
  "handover:edit": {
    "PLATFORM_ADMIN": "Y",
    "INST_PM": "Y",
    "INST_CLERK": "C"
  },
  "handover:doc_upload": {
    "PLATFORM_ADMIN": "Y",
    "INST_PM": "Y",
    "INST_CLERK": "Y"
  },
  "handover:doc_delete": {
    "PLATFORM_ADMIN": "Y",
    "INST_PM": "Y",
    "INST_CLERK": "Y"
  },
  "handover:submit": {
    "PLATFORM_ADMIN": "Y",
    "INST_PM": "Y"
  },
  "handover:review": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y"
  },
  "handover:review_return": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y"
  },
  "handover:receive": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y"
  },
  "handover:inspect": {
    "PLATFORM_ADMIN": "Y",
    "INSTALLER": "Y",
    "MAINT_TECH": "Y"
  },
  "handover:rectify": {
    "PLATFORM_ADMIN": "Y",
    "INST_PM": "Y",
    "INST_CLERK": "Y",
    "INSTALLER": "Y"
  },
  "handover:sign_install": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y",
    "INSTALLER": "Y"
  },
  "handover:sign_maint": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y"
  },
  "handover:void": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y",
    "MAINT_MGR": "Y"
  },
  "handover:export": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y",
    "LEADER": "Y"
  },
  "handover:notify_client": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y"
  },
  "project:view": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "C",
    "INST_PM": "C",
    "INST_CLERK": "C",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y",
    "LEADER": "Y"
  },
  "project:edit": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y"
  },
  "contract:view": {
    "PLATFORM_ADMIN": "Y",
    "INST_PM": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "C",
    "LEADER": "C",
    "MAINT_BIZ": "Y"
  },
  "contract:edit": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_BIZ": "Y"
  },
  "contract:billing_view": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "C",
    "LEADER": "C",
    "MAINT_BIZ": "Y"
  },
  "contract:billing_edit": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_BIZ": "Y"
  },
  "elevator:view": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "C",
    "INST_PM": "C",
    "INST_CLERK": "C",
    "INSTALLER": "C",
    "MAINT_MGR": "C",
    "MAINT_SUP": "C",
    "LEADER": "C",
    "MAINT_TECH": "C",
    "MAINT_BIZ": "C",
    "MAINT_QUALITY": "C"
  },
  "elevator:edit": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y"
  },
  "elevator:qr": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y",
    "MAINT_TECH": "Y"
  },
  "elevator:transfer": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y"
  },
  "elevator:export": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "C",
    "LEADER": "C"
  },
  "plan:view": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y",
    "LEADER": "Y",
    "MAINT_TECH": "C"
  },
  "plan:generate": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y"
  },
  "task:accept": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_TECH": "Y"
  },
  "task:assign_partner": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y",
    "MAINT_TECH": "Y"
  },
  "checklist:fill": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_TECH": "Y"
  },
  "record:view": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y",
    "LEADER": "Y",
    "MAINT_TECH": "C"
  },
  "record:submit": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_TECH": "Y"
  },
  "record:review": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y"
  },
  "record:sign_request": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y",
    "MAINT_TECH": "Y"
  },
  "record:sign": {
    "PLATFORM_ADMIN": "Y"
  },
  "record:refuse": {
    "PLATFORM_ADMIN": "Y"
  },
  "record:archive": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y"
  },
  "record:amend": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y"
  },
  "record:export": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y",
    "LEADER": "Y"
  },
  "order:create": {
    "PLATFORM_ADMIN": "Y"
  },
  "order:create_proxy": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y"
  },
  "order:view_pool": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y",
    "LEADER": "Y",
    "MAINT_TECH": "C"
  },
  "order:view_own": {
    "PLATFORM_ADMIN": "Y"
  },
  "order:grab": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_TECH": "Y"
  },
  "order:dispatch": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y"
  },
  "order:arrive": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_TECH": "C"
  },
  "order:process": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_TECH": "C"
  },
  "order:submit": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_TECH": "Y"
  },
  "order:confirm": {
    "PLATFORM_ADMIN": "Y"
  },
  "order:close": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y"
  },
  "order:cancel": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y"
  },
  "order:escalate": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y"
  },
  "order:export": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y",
    "LEADER": "Y"
  },
  "client:invite": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_SUP": "Y"
  },
  "client:user_manage": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "C",
    "MAINT_BIZ": "Y"
  },
  "client:elevator_view": {
    "PLATFORM_ADMIN": "Y",
    "CLIENT_ADMIN": "Y",
    "CLIENT_SIGNER": "Y"
  },
  "client:report": {
    "PLATFORM_ADMIN": "Y",
    "CLIENT_ADMIN": "Y",
    "CLIENT_SIGNER": "Y"
  },
  "client:sign": {
    "PLATFORM_ADMIN": "Y",
    "CLIENT_ADMIN": "Y",
    "CLIENT_SIGNER": "Y"
  },
  "client:evaluate": {
    "PLATFORM_ADMIN": "Y",
    "CLIENT_ADMIN": "Y",
    "CLIENT_SIGNER": "Y"
  },
  "client:download": {
    "PLATFORM_ADMIN": "Y",
    "CLIENT_ADMIN": "Y",
    "CLIENT_SIGNER": "Y"
  },
  "user:view": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "C",
    "MAINT_MGR": "C",
    "MAINT_SUP": "C",
    "LEADER": "C"
  },
  "user:create": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y"
  },
  "user:disable": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y"
  },
  "user:signature": {
    "PLATFORM_ADMIN": "Y"
  },
  "role:assign": {
    "PLATFORM_ADMIN": "Y"
  },
  "invite:manage": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y"
  },
  "stats:view": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "Y",
    "LEADER": "Y"
  },
  "stats:export": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "C",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "C",
    "LEADER": "C"
  },
  "audit:view": {
    "PLATFORM_ADMIN": "Y"
  },
  "config:manage": {
    "PLATFORM_ADMIN": "Y"
  },
  "data:export_sensitive": {
    "PLATFORM_ADMIN": "Y"
  },
  "report:view": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_SUP": "C",
    "LEADER": "C",
    "MAINT_QUALITY": "C"
  },
  "report:retry": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y"
  },
  "region:view": {
    "PLATFORM_ADMIN": "Y"
  },
  "region:write": {
    "PLATFORM_ADMIN": "Y"
  },
  "template:view": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_QUALITY": "C"
  },
  "template:write": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y",
    "MAINT_QUALITY": "Y"
  },
  "template:toggle": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_QUALITY": "Y"
  },
  "platform:worker_view": {
    "PLATFORM_ADMIN": "Y",
    "INST_PM": "C",
    "INST_CLERK": "C",
    "MAINT_MGR": "C",
    "MAINT_SUP": "C",
    "LEADER": "C"
  },
  "platform:worker_register": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_MGR": "Y"
  },
  "platform:sync": {
    "PLATFORM_ADMIN": "Y"
  },
  "record:spotcheck": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_QUALITY": "Y"
  },
  "client:edit": {
    "PLATFORM_ADMIN": "Y",
    "MAINT_BIZ": "Y"
  },
  "user:reset_password": {
    "PLATFORM_ADMIN": "Y",
    "INST_MGR": "Y",
    "MAINT_MGR": "Y"
  }
}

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
