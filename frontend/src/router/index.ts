import { isAxiosError } from 'axios'
import { createRouter, createWebHistory } from 'vue-router'
import LoginView from '../views/LoginView.vue'
import RegisterView from '../views/RegisterView.vue'
import WorkbenchView from '../views/WorkbenchView.vue'
import UsersView from '../views/UsersView.vue'
import RolesView from '../views/RolesView.vue'
import AuditView from '../views/AuditView.vue'
import ProjectsView from '../views/ProjectsView.vue'
import ProjectDetailView from '../views/ProjectDetailView.vue'
import TasksView from '../views/TasksView.vue'
import ReportsView from '../views/ReportsView.vue'
import ResourcesView from '../views/ResourcesView.vue'
import LabsView from '../views/LabsView.vue'
import ArtifactsView from '../views/ArtifactsView.vue'
import { authState, clearAuth, hasPermission, setToken, setUser } from '../stores/auth'
import { fetchMe, tryRefresh } from '../api/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/workbench' },
    { path: '/login', name: 'login', component: LoginView, meta: { public: true } },
    { path: '/register', name: 'register', component: RegisterView, meta: { public: true } },
    { path: '/workbench', name: 'workbench', component: WorkbenchView },
    {
      path: '/projects',
      name: 'projects',
      component: ProjectsView,
      meta: { permission: 'project:read' },
    },
    {
      path: '/projects/:id',
      name: 'project-detail',
      component: ProjectDetailView,
      meta: { permission: 'project:read' },
    },
    {
      path: '/tasks',
      name: 'tasks',
      component: TasksView,
      meta: { permission: 'task:read' },
    },
    {
      path: '/reports',
      name: 'reports',
      component: ReportsView,
      meta: { permission: 'report:read' },
    },
    { path: '/resources', name: 'resources', component: ResourcesView, meta: { permission: 'resource:read' } },
    { path: '/labs', name: 'labs', component: LabsView, meta: { anyPermission: ['lab:read', 'lab:create', 'lab:appoint', 'lab:member:manage'] } },
    { path: '/projects/:id/artifacts', name: 'artifacts', component: ArtifactsView, meta: { permission: 'artifact:read' } },
    {
      path: '/admin/users',
      name: 'admin-users',
      component: UsersView,
      meta: { permission: 'user:manage' },
    },
    {
      path: '/admin/roles',
      name: 'admin-roles',
      component: RolesView,
      meta: { permission: 'role:manage' },
    },
    {
      path: '/admin/audit',
      name: 'admin-audit',
      component: AuditView,
      meta: { permission: 'audit:read' },
    },
    { path: '/:pathMatch(.*)*', redirect: '/workbench' },
  ],
})

router.beforeEach(async (to) => {
  if (to.meta.public) {
    return true
  }
  try {
    if (!authState.token) {
      const refreshed = await tryRefresh()
      if (!refreshed) return { path: '/login', query: { redirect: to.fullPath } }
      setToken(refreshed.accessToken)
      setUser(refreshed.user)
    }
    if (!authState.user) setUser(await fetchMe())
  } catch (error) {
    if (isAxiosError(error) && error.response?.status === 401) {
      clearAuth()
      return { path: '/login', query: { redirect: to.fullPath } }
    }
    return { path: '/login', query: { redirect: to.fullPath, retrySession: '1' } }
  }
  const required = to.meta.permission as string | undefined
  const anyPermission = to.meta.anyPermission as string[] | undefined
  if ((required && !hasPermission(required)) || (anyPermission && !anyPermission.some(hasPermission))) {
    return { path: '/workbench' }
  }
  return true
})

export default router
