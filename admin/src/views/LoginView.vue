<template>
  <div class="login-wrap">
    <div class="login-left">
      <div class="login-brand">
        <img class="login-mark" src="/logo.png" alt="博威" style="object-fit:contain;background:transparent;box-shadow:none" />
        <div>
          <b style="font-size:18px;letter-spacing:.06em">博威无纸化</b>
          <div class="label-mono mt2">ELEVATOR MAINTENANCE PLATFORM</div>
        </div>
      </div>
      <h1 class="login-h1">电梯维保<span>管理端</span><br>权限驱动的无纸化运营</h1>
    </div>
    <div class="login-right">
      <div class="login-card">
        <h2 style="text-align:center">登录</h2>
        <Form :rules="rules" :modelValue="model" @submit="onSubmit" v-slot="{ errors }">
          <div class="form-grid one">
            <FormField label="后台账号" required hint="手机号" :error="errors.phone">
              <input name="phone" v-model="model.phone" class="ctl mono" autocomplete="username" placeholder="11 位手机号" />
            </FormField>
            <FormField label="密码" required hint="≥6" :error="errors.password">
              <input name="password" type="password" v-model="model.password" class="ctl" autocomplete="current-password" placeholder="至少 6 位" />
            </FormField>
          </div>
          <div class="form-foot mt16">
            <button class="btn btn-primary btn-lg btn-block" :disabled="loading" type="submit">
              <svg class="ic" aria-hidden="true"><use href="#i-logout" /></svg>{{ loading ? '登录中…' : '登 录' }}
            </button>
          </div>
          <p v-if="serverError" class="f12 c-sig mt8">{{ serverError }}</p>
        </Form>
      </div>
    </div>
  </div>
</template>
<script setup>
// 登录页：左右分栏 + 业务链；鉴权走真实后端，页面不提供任何预置账号
import { reactive, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import Form from '../ui/Form.vue'
import FormField from '../ui/FormField.vue'
import { useAuthStore } from '../stores/auth'
const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const model = reactive({ phone: '', password: '' })
const loading = ref(false)
const serverError = ref('')
const rules = {
  phone: [(v) => (v ? '' : '请输入后台账号')],
  password: [(v) => ((v && v.length >= 6) ? '' : '密码至少 6 位')]
}
async function onSubmit() {
  loading.value = true; serverError.value = ''
  try {
    await auth.login(model.phone, model.password)
    router.push(route.query.redirect || '/dashboard')
  } catch (e) {
    serverError.value = (e && e.message) || '登录失败，请重试'
  } finally { loading.value = false }
}
</script>