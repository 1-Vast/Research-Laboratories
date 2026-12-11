<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppLayout from '../components/AppLayout.vue'
import WorkspaceIcon from '../components/WorkspaceIcon.vue'
import { changePassword } from '../api/auth'
import { apiErrorMessage } from '../api/http'
import { listMyTasks, listProjects, listResources } from '../api/research'
import type { ProjectInfo, TaskInfo } from '../types'
import { projectStatusLabel, statusTagClass, taskStatusLabel } from '../utils/labels'
import { authState, clearAuth, hasPermission } from '../stores/auth'

const router = useRouter()
const user = computed(() => authState.user)
const permissions = computed(() => user.value?.permissions ?? [])
const shortcuts = [
  { path: '/projects', label: '科研项目', description: '管理立项、成员与周报', permission: 'project:read', icon: 'projects' },
  { path: '/tasks', label: '我的任务', description: '推进任务并提交交付', permission: 'task:read', icon: 'tasks' },
  { path: '/resources', label: '资源预约', description: '浏览设备并预约使用', permission: 'resource:read', icon: 'resources' },
  { path: '/admin/users', label: '用户管理', description: '维护账号与角色分配', permission: 'user:manage', icon: 'users' },
  { path: '/admin/roles', label: '角色与权限', description: '配置角色可执行的操作', permission: 'role:manage', icon: 'roles' },
  { path: '/admin/audit', label: '审计日志', description: '查看系统操作记录', permission: 'audit:read', icon: 'audit' },
]
const visibleShortcuts = computed(() => shortcuts.filter((item) => hasPermission(item.permission)))
const totals = ref<Record<string, number>>({})
const projects = ref<ProjectInfo[]>([])
const tasks = ref<TaskInfo[]>([])
const overviewErrors = ref<string[]>([])
const loadingOverview = ref(true)
const currentDate = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(new Date())
const displayName = computed(() => user.value?.displayName || user.value?.username || '')

onMounted(async () => {
  const requests = [
    { permission: 'project:read', load: async () => {
      const result = await listProjects({ page: 1, size: 3, sort: 'updatedAt,desc' })
      totals.value['/projects'] = result.total
      projects.value = result.items
    } },
    { permission: 'task:read', load: async () => {
      const result = await listMyTasks({ page: 1, size: 3 })
      totals.value['/tasks'] = result.total
      tasks.value = result.items
    } },
    { permission: 'resource:read', load: async () => {
      const result = await listResources({ page: 1, size: 1 })
      totals.value['/resources'] = result.total
    } },
  ].filter(item => hasPermission(item.permission))
  const results = await Promise.allSettled(requests.map(item => item.load()))
  overviewErrors.value = results.flatMap((result, index) => {
    if (result.status !== 'rejected') return []
    const shortcut = shortcuts.find(item => item.permission === requests[index].permission)
    return shortcut ? [shortcut.label] : []
  })
  loadingOverview.value = false
})

const accountOpen = ref(false)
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
    passwordNotice.value = '密码已修改，请用新密码重新登录。'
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
    <div class="workbench">
      <header class="workbench-masthead">
        <div>
          <p class="workbench-date">{{ currentDate }}</p>
          <h1>工作台</h1>
        </div>
        <a class="account-link" href="#workbench-account" @click="accountOpen = true">账户设置 <span aria-hidden="true">↘</span></a>
      </header>

      <section class="workbench-header" aria-label="账号概况">
        <div>
          <p class="eyebrow">{{ user?.roles.map(role => role.name).join(' · ') }}</p>
          <h2>{{ displayName }}<span class="workbench-welcome">，欢迎回来</span></h2>
          <p>在这里查看科研项目、跟进任务和安排实验资源。</p>
        </div>
      </section>

      <div class="workbench-content">
        <section v-if="visibleShortcuts.length" class="workbench-section">
          <h2>常用入口</h2>
          <div class="workbench-shortcuts">
            <RouterLink v-for="item in visibleShortcuts" :key="item.path" :to="item.path">
              <div class="shortcut-top">
                <span class="shortcut-icon"><WorkspaceIcon :name="item.icon" /></span>
                <WorkspaceIcon class="shortcut-arrow" name="arrow" />
              </div>
              <strong>{{ item.label }}</strong>
              <p class="muted">{{ item.description }}</p>
              <span v-if="totals[item.path] !== undefined" class="shortcut-count">{{ totals[item.path] }} 条记录</span>
            </RouterLink>
          </div>
          <p v-if="overviewErrors.length" class="muted" role="status">
            暂时无法加载{{ overviewErrors.join('、') }}概况，可打开相应页面重试。
          </p>
        </section>

        <div v-if="hasPermission('project:read') || hasPermission('task:read')" class="workbench-overview" :aria-busy="loadingOverview">
          <section v-if="hasPermission('project:read')" class="card overview-card">
            <div class="overview-heading"><h2>最近更新的项目</h2><RouterLink to="/projects">全部项目</RouterLink></div>
            <ul v-if="projects.length" class="overview-list">
              <li v-for="project in projects" :key="project.id">
                <RouterLink :to="`/projects/${project.id}`">{{ project.name }}</RouterLink>
                <span :class="statusTagClass(project.status)">{{ projectStatusLabel[project.status] }}</span>
              </li>
            </ul>
            <p v-else class="overview-empty">{{ loadingOverview ? '正在加载…' : overviewErrors.includes('科研项目') ? '加载失败' : '暂时没有可查看的项目。' }}</p>
          </section>
          <section v-if="hasPermission('task:read')" class="card overview-card">
            <div class="overview-heading"><h2>我的任务</h2><RouterLink to="/tasks">任务列表</RouterLink></div>
            <ul v-if="tasks.length" class="overview-list">
              <li v-for="task in tasks" :key="task.id">
                <span>{{ task.title }}</span>
                <span :class="statusTagClass(task.status)">{{ taskStatusLabel[task.status] }}</span>
              </li>
            </ul>
            <p v-else class="overview-empty">{{ loadingOverview ? '正在加载…' : overviewErrors.includes('我的任务') ? '加载失败' : '暂时没有分派给你的任务。' }}</p>
          </section>
        </div>
      </div>

      <details id="workbench-account" class="card account-panel" :open="accountOpen" @toggle="accountOpen = ($event.target as HTMLDetailsElement).open">
        <summary>账户设置 <span>{{ displayName }}</span></summary>
        <div class="account-content">
          <section>
            <h2>账号资料</h2>
            <p class="account-identity"><strong>{{ user?.username }}</strong><span v-if="user?.email">{{ user.email }}</span></p>
            <div v-if="user?.roles.length" class="chips">
              <span v-for="role in user.roles" :key="role.code" class="tag">{{ role.name }}</span>
            </div>
          </section>
          <section>
            <h2>修改密码</h2>
            <p class="muted" style="font-size: 13px">
              修改密码后，你会从所有设备退出，需要用新密码重新登录。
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

          <section>
            <h2>我的权限（共 {{ permissions.length }} 项）</h2>
            <div class="chips">
              <span v-for="permission in permissions" :key="permission" class="tag ok">{{ permission }}</span>
            </div>
          </section>
        </div>
      </details>
    </div>
  </AppLayout>
</template>
