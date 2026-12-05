import { TEST_STATES } from './__fixtures__/permission-test-states.js'

// 运行时权限事实源：/auth/me 的 permissions map；测试环境回退到 V87 生成的夹具。
let runtime = null

export function setRuntimePermissions(permissions) {
  runtime = permissions && typeof permissions === 'object' ? permissions : null
}

export function stateForRoles(roles, code) {
  if (code == null) {
    if (import.meta.env.MODE === 'test') throw new Error('未知权限码: null')
    return 'DENY'
  }
  if (runtime) return runtime[code] || 'DENY'
  if (import.meta.env.MODE === 'test') {
    const known = Object.values(TEST_STATES).some(row => code in row)
    if (!known) throw new Error('未知权限码: ' + code)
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

export function canonicalCodes() {
  if (runtime) return new Set(Object.keys(runtime))
  if (import.meta.env.MODE === 'test') return new Set(Object.keys(TEST_STATES.PLATFORM_ADMIN || {}))
  return new Set()
}
