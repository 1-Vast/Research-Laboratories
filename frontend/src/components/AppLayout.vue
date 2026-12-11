<script setup lang="ts">
import { computed, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { authState, clearAuth, hasPermission } from '../stores/auth'
import { logout } from '../api/auth'

const route = useRoute()
const router = useRouter()
const mainContent = ref<HTMLElement | null>(null)
const displayName = computed(() => authState.user?.displayName || authState.user?.username || '')
const roles = computed(() => authState.user?.roles.map((role) => role.name).join(' / '))

interface NavigationLink {
  path: string
  label: string
  permission?: string
  relatedRoutes?: string[]
}

const workspaceLinks: NavigationLink[] = [
  { path: '/workbench', label: '工作台' },
  { path: '/projects', label: '科研项目', permission: 'project:read', relatedRoutes: ['project-detail', 'reports'] },
  { path: '/tasks', label: '我的任务', permission: 'task:read' },
  { path: '/resources', label: '资源预约', permission: 'resource:read' },
]
const adminLinks: NavigationLink[] = [
  { path: '/admin/users', label: '用户管理', permission: 'user:manage' },
  { path: '/admin/roles', label: '角色与权限', permission: 'role:manage' },
  { path: '/admin/audit', label: '审计日志', permission: 'audit:read' },
]
const navigation = computed(() => [
  { label: '实验室', links: workspaceLinks.filter((item) => !item.permission || hasPermission(item.permission)) },
  { label: '系统管理', links: adminLinks.filter((item) => item.permission && hasPermission(item.permission)) },
].filter((group) => group.links.length > 0))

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
        <span class="brand-mark" aria-hidden="true">L</span>
        <span>LabFlow</span>
      </RouterLink>

      <nav class="layout-nav" aria-label="主导航">
        <div v-for="group in navigation" :key="group.label" class="nav-group">
          <div class="nav-label">{{ group.label }}</div>
          <RouterLink
            v-for="item in group.links"
            :key="item.path"
            :to="item.path"
            active-class="active"
            :class="{ active: item.relatedRoutes?.includes(String(route.name)) }"
          >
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
