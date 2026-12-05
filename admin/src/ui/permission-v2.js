// 角色词汇 + 数据范围展示；授权状态由 permission-runtime 提供（/auth/me）。
import { stateForRoles as runtimeStateForRoles, stateForRole as runtimeStateForRole, canonicalCodes } from './permission-runtime'
import { ROLE, ALIAS, SCOPE } from './permission-roles'

export { canonicalCodes, runtimeStateForRole as stateForRole, ROLE, ALIAS, SCOPE }

/** 角色先归一为规范码，再查运行时权限（/auth/me）。 */
export function stateForRoles(roles, code) {
  const list = Array.isArray(roles) ? roles.map(canonical).filter(Boolean) : []
  return runtimeStateForRoles(list, code)
}

export function canonical(anyCode) {
  if (anyCode == null) return null
  if (ROLE[anyCode]) return anyCode
  return ALIAS[anyCode] || null
}

export function state(role, code) {
  return runtimeStateForRole(canonical(role), code)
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
  return role !== 'LEADER' && state(role, 'elevator:edit') === 'Y'
}
