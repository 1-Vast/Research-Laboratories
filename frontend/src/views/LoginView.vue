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
const demoAccounts = [
  { name: 'leader', role: '项目负责人', action: '立项与派发任务' },
  { name: 'pi', role: '实验室负责人', action: '审批与成员维护' },
  { name: 'researcher_a', role: '科研人员 A', action: '交付任务与成果' },
  { name: 'researcher_b', role: '科研人员 B', action: '查看实验室 B' },
  { name: 'admin', role: '系统管理员', action: '管理账号与实验室' },
]

function selectAccount(name: string) {
  username.value = name
  password.value = 'Labflow@2026'
  error.value = ''
}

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
        <summary>选择演示身份</summary>
        <p>点选身份填入账号和初始密码，再点击登录。</p>
        <div class="demo-accounts">
          <button v-for="account in demoAccounts" :key="account.name" type="button"
                  :disabled="loading" :aria-pressed="username === account.name"
                  @click="selectAccount(account.name)">
            <span>{{ account.role }}<small>{{ account.action }}</small></span>
            <code>{{ account.name }}</code>
          </button>
        </div>
      </details>
    </form>
  </AuthLayout>
</template>
