import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import './ui'  // M2 自建组件库 token 层；M5 已移除 Element Plus
import { useAuthStore } from './stores/auth'
import { isAuthError } from './api/client'
import { setRuntimePermissions } from './ui/permission-runtime'

const app = createApp(App)
const pinia = createPinia()
app.use(pinia)

async function boot() {
  const auth = useAuthStore(pinia)
  setRuntimePermissions(auth.permissions, auth.roles)
  if (auth.token) {
    try {
      await auth.loadMe()
    } catch (e) {
      // 只有 401 才清会话；后端重启/代理超时等网络错误不应把用户踢下线
      if (isAuthError(e)) auth.clearSession()
    }
  }
  // 先回源权限再启动路由：初始导航的守卫必须看到最新角色/权限
  app.use(router)
  await router.isReady()
  app.mount('#app')
}

boot()
