// 角色词汇 + 数据范围展示；授权状态由 permission-runtime 提供（/auth/me）。
import { stateForRoles as runtimeStateForRoles, canonicalCodes } from './permission-runtime'

export { canonicalCodes }

/** 角色先归一为规范码，再查运行时权限（/auth/me）。 */
export function stateForRoles(roles, code) {
  const list = Array.isArray(roles) ? roles.map(canonical).filter(Boolean) : []
  return runtimeStateForRoles(list, code)
}

export const ROLE = {
  PLATFORM_ADMIN: 'PLATFORM_ADMIN', INST_MGR: 'INST_MGR',
  INST_PM: 'INST_PM', INST_CLERK: 'INST_CLERK', INSTALLER: 'INSTALLER',
  MAINT_MGR: 'MAINT_MGR', MAINT_SUP: 'MAINT_SUP', LEADER: 'LEADER', MAINT_TECH: 'MAINT_TECH',
  MAINT_BIZ: 'MAINT_BIZ', MAINT_QUALITY: 'MAINT_QUALITY',
  CLIENT_ADMIN: 'CLIENT_ADMIN', CLIENT_SIGNER: 'CLIENT_SIGNER'
}
export const ALIAS = {
  ADMIN: 'PLATFORM_ADMIN', SYS_ADMIN: 'PLATFORM_ADMIN', INSTALL_MANAGER: 'INST_PM',
  INSTALL_CLERK: 'INST_CLERK', INSTALL_WORKER: 'INSTALLER', MAINT_MANAGER: 'MAINT_MGR',
  WORKER: 'MAINT_TECH', ASSISTANT: 'MAINT_TECH',
  MAINT_BIZ: 'MAINT_BIZ', MAINT_QUALITY: 'MAINT_QUALITY', UNIT_ADMIN: 'CLIENT_ADMIN'
}
export const SCOPE = {
  PLATFORM_ADMIN: 'ALL', INST_MGR: 'ORG', INST_PM: 'PROJECT',
  INST_CLERK: 'PROJECT', INSTALLER: 'SELF', MAINT_MGR: 'ALL', MAINT_QUALITY: 'ORG',
  MAINT_BIZ: 'ORG', MAINT_SUP: 'TEAM', LEADER: 'TEAM', MAINT_TECH: 'SELF', CLIENT_ADMIN: 'ORG_FLAT',
  CLIENT_SIGNER: 'ORG_FLAT'
}

export function canonical(anyCode) {
  if (anyCode == null) return null
  if (ROLE[anyCode]) return anyCode
  return ALIAS[anyCode] || null
}

export function state(role, code) {
  return stateForRoles([role], code)
}


export function allowsNew(role, code) {
  return state(role, code) === 'Y'
}

export function canonicalRoles() {
  return new Set(Object.keys(ROLE))
}

export function defaultScope(role) {
  const r = canonical(role)
  return r == null ? null : (SCOPE[r] || null)
}

export function canEditElevator(role) {
  return role !== 'LEADER' && stateForRoles([role], 'elevator:edit') === 'Y'
}
