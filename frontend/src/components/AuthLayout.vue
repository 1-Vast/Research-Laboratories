<script setup lang="ts">
defineProps<{ title: string; description: string }>()
</script>

<template>
  <main class="auth-page">
    <div class="auth-shell">
      <aside class="auth-art">
        <div class="auth-brand"><span class="labflow-mark" aria-hidden="true"></span>LabFlow</div>
        <div class="auth-art-copy">
          <p>实验室协作平台</p>
          <h2>从立项到交付，<br />记录每一步。</h2>
          <p>项目进度、任务交付与资源预约，都在同一个工作空间。</p>
        </div>
      </aside>
      <section class="auth-card">
        <h1>{{ title }}</h1>
        <p class="sub">{{ description }}</p>
        <slot />
      </section>
    </div>
  </main>
</template>
