import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import './ui'  // M2 自建组件库 token 层；M5 已移除 Element Plus
import { useAuthStore } from './stores/auth'

const app = createApp(App)
const pinia = createPinia()
app.use(pinia)
app.use(router)

async function boot() {
  const auth = useAuthStore(pinia)
  if (auth.token) {
    try {
      await auth.loadMe()
    } catch {
      auth.clearSession()
    }
  }
  app.mount('#app')
}

boot()
