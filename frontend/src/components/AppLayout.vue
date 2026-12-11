<script setup lang="ts">
import { computed, ref, watchPostEffect } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { authState, clearAuth, hasPermission } from '../stores/auth'
import { logout } from '../api/auth'
import WorkspaceIcon from './WorkspaceIcon.vue'

const route = useRoute()
const router = useRouter()
const mainContent = ref<HTMLElement | null>(null)
const navigationElement = ref<HTMLElement | null>(null)
const displayName = computed(() => authState.user?.displayName || authState.user?.username || '')
const roles = computed(() => authState.user?.roles.map((role) => role.name).join(' / '))

interface NavigationLink {
  path: string
  label: string
  icon: string
  permission?: string
  permissions?: string[]
  relatedRoutes?: string[]
}

const workspaceLinks: NavigationLink[] = [
  { path: '/workbench', label: '工作台', icon: 'dashboard' },
  { path: '/projects', label: '科研项目', icon: 'projects', permission: 'project:read', relatedRoutes: ['project-detail', 'reports', 'artifacts'] },
  { path: '/tasks', label: '我的任务', icon: 'tasks', permission: 'task:read' },
  { path: '/resources', label: '资源预约', icon: 'resources', permission: 'resource:read' },
  { path: '/labs', label: '实验室管理', icon: 'labs', permissions: ['lab:read', 'lab:create', 'lab:appoint', 'lab:member:manage'] },
]
const adminLinks: NavigationLink[] = [
  { path: '/admin/users', label: '用户管理', icon: 'users', permission: 'user:manage' },
  { path: '/admin/roles', label: '角色与权限', icon: 'roles', permission: 'role:manage' },
  { path: '/admin/audit', label: '审计日志', icon: 'audit', permission: 'audit:read' },
]
const navigation = computed(() => [
  { label: '实验室', links: workspaceLinks.filter((item) => item.permissions ? item.permissions.some(hasPermission) : !item.permission || hasPermission(item.permission)) },
  { label: '系统管理', links: adminLinks.filter((item) => item.permission && hasPermission(item.permission)) },
].filter((group) => group.links.length > 0))

watchPostEffect(() => {
  const nav = navigationElement.value
  const link = navigation.value.flatMap(group => group.links).find(item =>
    item.path === route.path || item.relatedRoutes?.includes(String(route.name)),
  )
  if (!nav || !link || nav.scrollWidth <= nav.clientWidth) return
  const active = nav.querySelector<HTMLAnchorElement>('a.active')
  if (!active) return
  const viewport = nav.getBoundingClientRect()
  const item = active.getBoundingClientRect()
  nav.scrollLeft += item.left - viewport.left - (nav.clientWidth - item.width) / 2
})

async function handleLogout() {
  try {
    await logout()
  } finally {
    clearAuth()
    router.push('/login')
  }
}
</script>

<template>
  <div class="layout">
    <a class="skip-link" href="#main-content" @click.prevent="mainContent?.focus()">跳到主要内容</a>
    <header class="layout-header">
      <RouterLink class="brand" to="/workbench" aria-label="LabFlow 工作台">
        <span class="labflow-mark" aria-hidden="true"></span>
        <span>LabFlow</span>
      </RouterLink>

      <nav ref="navigationElement" class="layout-nav" aria-label="主导航">
        <div v-for="group in navigation" :key="group.label" class="nav-group">
          <div class="nav-label">{{ group.label }}</div>
          <RouterLink
            v-for="item in group.links"
            :key="item.path"
            :to="item.path"
            active-class="active"
            :class="{ active: item.relatedRoutes?.includes(String(route.name)) }"
          >
            <WorkspaceIcon class="nav-icon" :name="item.icon" />
            {{ item.label }}
          </RouterLink>
        </div>
      </nav>

      <div class="layout-user">
        <div class="layout-profile">
          <strong>{{ displayName }}</strong>
          <span v-if="roles">{{ roles }}</span>
        </div>
        <button type="button" @click="handleLogout">退出登录</button>
      </div>
    </header>
    <main id="main-content" ref="mainContent" class="layout-main" tabindex="-1">
      <slot />
    </main>
  </div>
</template>
