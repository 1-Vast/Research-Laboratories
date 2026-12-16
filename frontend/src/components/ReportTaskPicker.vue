<script setup lang="ts">
import { ref, watch } from 'vue'
import { apiErrorMessage } from '../api/http'
import { listProjectTasks } from '../api/research'
import type { TaskInfo } from '../types'

const props = defineProps<{ projectId: number }>()
// 复选框只增删当前任务的 ID，翻页和搜索都不重建草稿中的完整关联列表。
const selected = defineModel<number[]>({ required: true })
const tasks = ref<TaskInfo[]>([])
const keyword = ref('')
const page = ref(1)
const size = 20
const total = ref(0)
const loading = ref(false)
const error = ref('')
let latestRequest = 0

async function load(targetPage: number) {
  const request = ++latestRequest
  loading.value = true
  error.value = ''
  try {
    const result = await listProjectTasks(props.projectId, {
      page: targetPage, size, keyword: keyword.value.trim() || undefined,
    })
    if (request !== latestRequest) return
    tasks.value = result.items
    page.value = targetPage
    total.value = result.total
  } catch (err) {
    if (request === latestRequest) error.value = apiErrorMessage(err)
  } finally {
    if (request === latestRequest) loading.value = false
  }
}

watch(keyword, (_, __, onCleanup) => {
  ++latestRequest
  loading.value = true
  const timer = window.setTimeout(() => load(1), 250)
  onCleanup(() => window.clearTimeout(timer))
})
void load(1)
</script>

<template>
  <fieldset class="field picker">
    <legend>关联任务（可选）</legend>
    <input v-model="keyword" type="search" aria-label="搜索关联任务" placeholder="按任务标题搜索"
           @keydown.enter.prevent />
    <div class="selection">
      <span role="status">已选 {{ selected.length }} 项</span>
      <button v-for="id in selected" :key="id" type="button" :aria-label="'取消关联任务 #' + id"
              @click="selected = selected.filter(value => value !== id)">#{{ id }} ×</button>
    </div>
    <div v-if="loading" class="muted" role="status">正在加载任务…</div>
    <div v-else-if="error" role="alert">
      {{ error }} <button type="button" @click="load(1)">重试</button>
    </div>
    <p v-else-if="!tasks.length" class="muted">没有匹配的任务。</p>
    <div v-else class="choices">
      <label v-for="task in tasks" :key="task.id">
        <input v-model="selected" type="checkbox" :value="task.id" />
        {{ task.title }} <span class="muted" aria-hidden="true">#{{ task.id }}</span>
      </label>
    </div>
    <div v-if="total > size && !error" class="actions">
      <button type="button" :disabled="loading || page <= 1" @click="load(page - 1)">上一页</button>
      <span class="muted">第 {{ page }} / {{ Math.ceil(total / size) }} 页</span>
      <button type="button" :disabled="loading || page * size >= total" @click="load(page + 1)">下一页</button>
    </div>
  </fieldset>
</template>

<style scoped>
.picker { margin-inline: 0; padding: 0; border: 0; }
legend { margin-bottom: 6px; font-size: 13px; font-weight: 600; }
.selection { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin: 8px 0; }
.selection button { padding: 2px 8px; min-height: 28px; color: var(--brand); background: var(--brand-soft); }
.choices { max-height: 9rem; overflow-y: auto; padding: 4px; border: 1px solid var(--border); border-radius: 8px; }
.choices label { margin: 0; padding: 5px; font-weight: 400; overflow-wrap: anywhere; cursor: pointer; }
.choices label:hover { background: var(--brand-soft); }
</style>
