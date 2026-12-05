import { TEST_STATES } from './__fixtures__/permission-test-states.js'

// 运行时权限事实源：/auth/me 的 permissions map（仅 Y/C）；测试环境回退到 V87 生成的夹具。
let runtime = null
let runtimeRoles = new Set()

export function setRuntimePermissions(permissions, roles) {
  runtime = permissions && typeof permissions === 'object' ? permissions : null
  runtimeRoles = new Set(Array.isArray(roles) ? roles : [])
}

/** 单角色判定：只回答当前会话角色集内的角色；其他角色无法从账号权限映射推断，fail-closed。 */
export function stateForRole(role, code) {
  if (code == null) {
    if (import.meta.env.MODE === 'test') throw new Error('未知权限码: null')
    return 'DENY'
  }
  if (runtime) {
    if (role == null || !runtimeRoles.has(role)) return 'DENY'
    return runtime[code] || 'DENY'
  }
  if (import.meta.env.MODE === 'test') {
    assertKnownCode(code)
    const st = role == null ? null : (TEST_STATES[role] && TEST_STATES[role][code])
    return st === 'Y' ? 'Y' : (st === 'C' ? 'C' : 'DENY')
  }
  return 'DENY'
}

export function stateForRoles(roles, code) {
  if (code == null) {
    if (import.meta.env.MODE === 'test') throw new Error('未知权限码: null')
    return 'DENY'
  }
  if (runtime) return runtime[code] || 'DENY'
  if (import.meta.env.MODE === 'test') {
    assertKnownCode(code)
    let out = 'DENY'
    for (const role of Array.isArray(roles) ? roles : []) {
      const st = TEST_STATES[role] && TEST_STATES[role][code]
      if (st === 'Y') return 'Y'
      if (st === 'C') out = 'C'
    }
    return out
  }
  return 'DENY'
}

function assertKnownCode(code) {
  const known = Object.values(TEST_STATES).some(row => code in row)
  if (!known) throw new Error('未知权限码: ' + code)
}

/** 能力码词汇（V87 种子，86 个；运行期授权状态不改变词汇表）。 */
export function canonicalCodes() {
  const row = TEST_STATES.PLATFORM_ADMIN || Object.values(TEST_STATES)[0] || {}
  return new Set(Object.keys(row))
}
