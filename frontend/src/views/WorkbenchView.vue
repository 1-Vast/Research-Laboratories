<script setup lang="ts">
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppLayout from '../components/AppLayout.vue'
import { changePassword } from '../api/auth'
import { apiErrorMessage } from '../api/http'
import { authState, clearAuth, hasPermission } from '../stores/auth'

const router = useRouter()
const user = computed(() => authState.user)
const permissions = computed(() => user.value?.permissions ?? [])
const shortcuts = [
  { path: '/projects', label: '科研项目', description: '查看项目、成员和进度周报', permission: 'project:read' },
  { path: '/tasks', label: '我的任务', description: '查看分派给我的任务', permission: 'task:read' },
  { path: '/resources', label: '资源预约', description: '查找资源和预约记录', permission: 'resource:read' },
]
const visibleShortcuts = computed(() => shortcuts.filter((item) => hasPermission(item.permission)))

const currentPassword = ref('')
const newPassword = ref('')
const passwordError = ref('')
const passwordNotice = ref('')
const submitting = ref(false)

async function submitPassword() {
  passwordError.value = ''
  passwordNotice.value = ''
  submitting.value = true
  try {
    await changePassword(currentPassword.value, newPassword.value)
    passwordNotice.value = '密码已修改，全部会话已吊销，正在跳转登录页…'
    clearAuth()
    await router.push('/login')
  } catch (err) {
    passwordError.value = apiErrorMessage(err)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <AppLayout>
    <div class="stack">
      <section class="card workbench-header">
        <h1>工作台</h1>
        <p>{{ user?.displayName || user?.username }}，欢迎回来。</p>
      </section>

      <section v-if="visibleShortcuts.length" class="card">
        <h2>常用入口</h2>
        <div class="workbench-shortcuts">
          <RouterLink v-for="item in visibleShortcuts" :key="item.path" :to="item.path">
            <strong>{{ item.label }}</strong>
            <p class="muted">{{ item.description }}</p>
          </RouterLink>
        </div>
      </section>

      <section class="card">
        <h2>当前用户</h2>
        <p><strong>{{ user?.displayName }}</strong>（{{ user?.username }}）</p>
        <p v-if="user?.email" class="muted">{{ user.email }}</p>
        <div v-if="user?.roles.length" class="chips">
          <span v-for="role in user.roles" :key="role.code" class="tag">{{ role.name }}</span>
        </div>
      </section>

      <section class="card">
        <h2>修改密码</h2>
        <p class="muted" style="font-size: 13px">
          修改成功后服务端会吊销全部会话（含当前浏览器），需要用新密码重新登录。
        </p>
        <p v-if="passwordError" class="error" role="alert">{{ passwordError }}</p>
        <p v-if="passwordNotice" class="notice">{{ passwordNotice }}</p>
        <form @submit.prevent="submitPassword">
          <div class="grid-2">
            <div class="field">
              <label for="current-password">当前密码</label>
              <input id="current-password" v-model="currentPassword" type="password" required
                     autocomplete="current-password" />
            </div>
            <div class="field">
              <label for="new-password">新密码（至少 8 位，含字母和数字）</label>
              <input id="new-password" v-model="newPassword" type="password" required minlength="8"
                     autocomplete="new-password" />
            </div>
          </div>
          <div class="actions">
            <button class="primary" type="submit" :disabled="submitting">
              {{ submitting ? '提交中…' : '修改密码' }}
            </button>
          </div>
        </form>
      </section>

      <section class="card">
        <h2>我的权限（共 {{ permissions.length }} 项）</h2>
        <p class="muted" style="font-size: 13px">
          权限由后端按数据库实时下发，管理员修改角色权限后下一次请求即生效；前端仅用于展示。
        </p>
        <div class="chips">
          <span v-for="permission in permissions" :key="permission" class="tag ok">{{ permission }}</span>
        </div>
      </section>
    </div>
  </AppLayout>
</template>
