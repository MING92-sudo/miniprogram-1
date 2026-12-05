import { defineStore } from 'pinia'
import * as authApi from '../api/auth'
import { onUnauthorized } from '../api/client'
import { setRuntimePermissions } from '../ui/permission-runtime'
import { stateForRoles } from '../ui/permission-v2'
import router from '../router'

const ADMIN_READ_ROLES = ['LEADER', 'PLATFORM_ADMIN']
const ADMIN_WRITE_ROLES = ['PLATFORM_ADMIN']

function persist(token, user, role, roles, permissions) {
  if (token) {
    localStorage.setItem('admin_token', token)
    localStorage.setItem('admin_user', JSON.stringify(user))
    localStorage.setItem('admin_role', role)
    localStorage.setItem('admin_roles', JSON.stringify(roles || []))
    localStorage.setItem('admin_permissions', JSON.stringify(permissions || {}))
  } else {
    localStorage.removeItem('admin_token')
    localStorage.removeItem('admin_user')
    localStorage.removeItem('admin_role')
    localStorage.removeItem('admin_roles')
    localStorage.removeItem('admin_permissions')
  }
}

/** permissions 为 null 表示尚未从 /auth/me 加载；生产 fail-closed，测试回退 V87 夹具。 */
function stateFor(s, capability) {
  if (s.permissions && typeof s.permissions === 'object') {
    return s.permissions[capability] || 'DENY'
  }
  const roles = Array.isArray(s.roles) && s.roles.length ? s.roles : (s.role ? [s.role] : [])
  return stateForRoles(roles, capability)
}

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: localStorage.getItem('admin_token') || '',
    user: JSON.parse(localStorage.getItem('admin_user') || 'null'),
    role: localStorage.getItem('admin_role') || '',
    roles: JSON.parse(localStorage.getItem('admin_roles') || '[]'),
    permissions: JSON.parse(localStorage.getItem('admin_permissions') || 'null')
  }),
  getters: {
    isLogin: (s) => Boolean(s.token),
    canWrite: (s) => ADMIN_WRITE_ROLES.includes(s.role),
    isSysAdmin: (s) => s.role === 'PLATFORM_ADMIN',
    canRead: (s) => ADMIN_READ_ROLES.includes(s.role),
    stateOf: (s) => (capability) => stateFor(s, capability),
    can: (s) => (capability) => {
      const st = stateFor(s, capability)
      return st === 'Y' || st === 'C'
    },
    userName: (s) => (s.user && s.user.name) || s.role || ''
  },
  actions: {
    async login(phone, password) {
      // client=admin：后端校验管理端角色白名单，维保人员/客户账号登录被拒（403）
      const data = await authApi.login(phone, password)
      this.token = data.token
      this.user = data.userInfo
      this.role = data.role
      this.roles = Array.isArray(data.roles) ? data.roles : []
      this.permissions = data.permissions && typeof data.permissions === 'object' ? data.permissions : null
      setRuntimePermissions(this.permissions, this.roles)
      persist(data.token, data.userInfo, data.role, this.roles, this.permissions)
      return data
    },
    async loadMe() {
      const data = await authApi.me()
      this.role = data.role || this.role
      if (Array.isArray(data.roles) && data.roles.length) this.roles = data.roles
      this.permissions = data.permissions && typeof data.permissions === 'object' ? data.permissions : {}
      setRuntimePermissions(this.permissions, this.roles)
      if (data.userInfo) this.user = data.userInfo
      persist(this.token, this.user, this.role, this.roles, this.permissions)
      return data
    },
    async logout() {
      // 先吊销服务端会话：此时 token 仍在 localStorage，请求正常携带 Authorization
      await authApi.logout().catch(() => {})
      this.token = ''
      this.user = null
      this.role = ''
      this.roles = []
      this.permissions = null
      setRuntimePermissions(null, [])
      persist('', null, '', [], null)
      router.push('/login')
    },
    clearSession() {
      this.token = ''
      this.user = null
      this.role = ''
      this.roles = []
      this.permissions = null
      setRuntimePermissions(null, [])
      persist('', null, '', [], null)
    }
  }
})

onUnauthorized(() => {
  const auth = useAuthStore()
  auth.clearSession()
  router.push('/login')
})
