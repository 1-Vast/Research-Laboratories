<script setup lang="ts">
import { computed, ref } from 'vue'
import AuthLayout from '../components/AuthLayout.vue'
import { useRoute, useRouter } from 'vue-router'
import { login } from '../api/auth'
import { apiErrorMessage } from '../api/http'
import { setToken, setUser } from '../stores/auth'

const router = useRouter()
const route = useRoute()
const username = ref('')
const password = ref('')
const error = ref('')
const redirect = computed(() => {
  const target = route.query.redirect
  return typeof target === 'string' && target.startsWith('/') && !target.startsWith('//')
    ? target
    : '/workbench'
})
const loading = ref(false)

async function submit() {
  error.value = ''
  loading.value = true
  try {
    const result = await login(username.value.trim(), password.value)
    setToken(result.accessToken)
    setUser(result.user)
    await router.push(redirect.value)
  } catch (err) {
    error.value = apiErrorMessage(err)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <AuthLayout title="登录 LabFlow" description="使用实验室账号进入工作台。">
    <div v-if="route.query.retrySession === '1'" class="notice" role="status">
      暂时无法连接服务器恢复登录。
      <RouterLink :to="redirect">重试恢复登录</RouterLink>
    </div>
    <form @submit.prevent="submit">
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <div class="field">
        <label for="username">用户名</label>
        <input id="username" v-model="username" autocomplete="username" required />
      </div>
      <div class="field">
        <label for="password">密码</label>
        <input id="password" v-model="password" type="password" autocomplete="current-password" required />
      </div>
      <div class="actions">
        <button class="primary" type="submit" :disabled="loading">
          {{ loading ? '登录中…' : '登录' }}
        </button>
        <RouterLink to="/register">注册新账号</RouterLink>
      </div>
      <details class="auth-demo">
        <summary>查看演示账号</summary>
        <p>演示口令：<code>Labflow@2026</code></p>
        <dl>
          <dt>管理员</dt><dd>admin_demo</dd>
          <dt>实验室负责人</dt><dd>pi_demo</dd>
          <dt>项目负责人</dt><dd>leader_demo</dd>
          <dt>科研人员</dt><dd>researcher_a、researcher_b</dd>
        </dl>
      </details>
    </form>
  </AuthLayout>
</template>
