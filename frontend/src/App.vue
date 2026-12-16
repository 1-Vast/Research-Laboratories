<script setup lang="ts">
import { RouterLink, RouterView } from 'vue-router'
import { useBookingEvents } from './stores/bookingEvents'

const notice = useBookingEvents()
const messages = {
  PENDING: '有新的预约待审批',
  APPROVED: '你的预约已通过',
  REJECTED: '你的预约已驳回',
  CANCELED: '申请人已取消预约',
}
</script>

<template>
  <!-- 项目任务与我的任务共用路由。切换项目范围时重建页面，隔离权限、编辑器和未完成的请求。 -->
  <RouterView :key="$route.name === 'tasks' ? String($route.query.projectId ?? '') : undefined" />
  <aside v-if="notice" class="booking-notice" role="status" aria-live="polite">
    <span>{{ messages[notice.status] }} · #{{ notice.id }}</span>
    <RouterLink v-if="$route.name !== 'resources'" to="/resources" @click="notice = null">查看预约</RouterLink>
    <button type="button" aria-label="关闭预约通知" @click="notice = null">×</button>
  </aside>
</template>

<style scoped>
.booking-notice {
  position: fixed;
  inset: auto 1rem 1rem auto;
  z-index: 20;
  display: flex;
  align-items: center;
  gap: 1rem;
  max-width: calc(100vw - 2rem);
  padding: .75rem 1rem;
  background: #104e43;
  color: white;
  border-radius: 10px;
  box-shadow: 0 6px 24px #16342c33;
}
.booking-notice a { color: inherit; text-decoration: underline; white-space: nowrap; }
.booking-notice button { background: transparent; color: inherit; border: 0; font-size: 1.25rem; padding: .25rem; }
</style>
