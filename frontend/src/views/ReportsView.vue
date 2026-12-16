<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import AppLayout from '../components/AppLayout.vue'
import PageHeading from '../components/PageHeading.vue'
import { apiErrorMessage } from '../api/http'
import {
  createReport,
  deleteReport,
  getProjectPermissions,
  listProjectTasks,
  listReports,
  reviewReport,
  submitReport,
  updateReport,
} from '../api/research'
import { authState, hasPermission } from '../stores/auth'
import { formatDate, reportStatusLabel, statusTagClass } from '../utils/labels'
import type { ReportInfo, TaskInfo } from '../types'

const route = useRoute()
const projectId = route.query.projectId ? Number(route.query.projectId) : null

const reports = ref<ReportInfo[]>([])
const tasks = ref<TaskInfo[]>([])
const isLeader = ref(false)
const isPi = ref(false)
const archived = ref<boolean>()
const contextError = ref('')
const writable = computed(() => archived.value === false)
const total = ref(0)
const selectedWeek = ref('')
const appliedWeek = ref('')
const page = ref(1)
const size = ref(10)
const error = ref('')
const loading = ref(false)
const busy = ref(false)

const editing = ref(false)
const editor = ref<HTMLElement | null>(null)
const editingId = ref<number | null>(null)
const editingNote = ref<string>()
const form = reactive({
  weekStart: '',
  work: '',
  blockers: '',
  nextPlan: '',
  taskIds: [] as number[],
  version: 0,
})

const myId = computed(() => authState.user?.id ?? 0)
const canReview = computed(
  () => (isLeader.value || isPi.value) && hasPermission('report:review'),
)
const canCreate = computed(() => writable.value && hasPermission('report:create'))

async function load() {
  if (projectId === null) {
    loading.value = false
    return
  }
  loading.value = true
  error.value = ''
  try {
    const result = await listReports(projectId, {
      page: page.value,
      size: size.value,
      weekStart: appliedWeek.value || undefined,
    })
    reports.value = result.items
    total.value = result.total
  } catch (err) {
    error.value = apiErrorMessage(err)
  } finally {
    loading.value = false
  }
}

function applyWeek() {
  appliedWeek.value = selectedWeek.value
  page.value = 1
  return load()
}

function clearWeek() {
  selectedWeek.value = ''
  return applyWeek()
}

async function loadContext() {
  if (projectId === null) {
    return
  }
  try {
    const [perms, taskPage] = await Promise.all([
      getProjectPermissions(projectId),
      listProjectTasks(projectId, { page: 1, size: 100 }),
    ])
    isLeader.value = perms.leader
    archived.value = perms.archived ?? false
    isPi.value = perms.labPi
    tasks.value = taskPage.items
  } catch (err) {
    contextError.value = apiErrorMessage(err)
  }
}

async function run(action: () => Promise<unknown>) {
  busy.value = true
  error.value = ''
  try {
    await action()
    await load()
  } catch (err) {
    error.value = apiErrorMessage(err)
  } finally {
    busy.value = false
  }
}

function startCreate() {
  editingId.value = null
  editingNote.value = undefined
  form.weekStart = new Date().toISOString().slice(0, 10)
  form.work = ''
  form.blockers = ''
  form.nextPlan = ''
  form.taskIds = []
  form.version = 0
  editing.value = true
  void nextTick(() => editor.value?.focus())
}

function startEdit(report: ReportInfo) {
  editingId.value = report.id
  editingNote.value = report.status === 'RETURNED' ? report.reviewNote : undefined
  form.weekStart = report.weekStart
  form.work = report.work ?? ''
  form.blockers = report.blockers ?? ''
  form.nextPlan = report.nextPlan ?? ''
  form.taskIds = [...report.taskIds]
  form.version = report.version
  editing.value = true
  void nextTick(() => editor.value?.focus())
}

async function save() {
  if (projectId === null) return
  busy.value = true
  error.value = ''
  try {
    if (editingId.value === null) {
      await createReport(projectId, {
        weekStart: form.weekStart,
        work: form.work || undefined,
        blockers: form.blockers || undefined,
        nextPlan: form.nextPlan || undefined,
        taskIds: form.taskIds,
      })
    } else {
      await updateReport(editingId.value, {
        work: form.work || undefined,
        blockers: form.blockers || undefined,
        nextPlan: form.nextPlan || undefined,
        taskIds: form.taskIds,
        version: form.version,
      })
    }
    editing.value = false
    await load()
  } catch (err) {
    error.value = apiErrorMessage(err)
  } finally {
    busy.value = false
  }
}

function submit(report: ReportInfo) {
  run(() => submitReport(report.id, report.version))
}

function approve(report: ReportInfo) {
  run(() => reviewReport(report.id, { decision: 'APPROVE', version: report.version }))
}

function sendBack(report: ReportInfo) {
  const note = window.prompt('填写退回意见（必填）')
  if (!note) return
  run(() => reviewReport(report.id, { decision: 'REJECT', note, version: report.version }))
}

function remove(report: ReportInfo) {
  if (!window.confirm('确认删除该周报草稿？')) return
  run(() => deleteReport(report.id))
}

onMounted(async () => {
  await loadContext()
  await load()
})
</script>

<template>
  <AppLayout>
    <PageHeading title="进度周报" description="按项目记录本周进展、阻塞和下一步计划。">
      <template v-if="projectId !== null" #context>
        <RouterLink :to="'/projects/' + projectId" class="page-context">← 返回项目</RouterLink>
      </template>
      <template #actions>
          <button v-if="canCreate" type="button" class="primary" @click="startCreate">写周报</button>
      </template>
    </PageHeading>
    <p v-if="archived" class="notice">项目已归档，周报仅供查看。</p>
    <p v-if="contextError" class="error" role="alert">{{ contextError }}，暂时只能查看周报。</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <section v-if="editing && writable" ref="editor" class="card editor-panel" tabindex="-1" aria-labelledby="report-editor-title">
      <h2 id="report-editor-title">{{ editingId === null ? '新建周报' : '编辑周报' }}</h2>
      <p v-if="editingNote" class="notice review-note"><strong>退回意见</strong>　{{ editingNote }}</p>
      <p class="notice">周起始日会自动归一到所在周的周一；提交后正文只读，需要修改请让负责人退回。</p>
      <form @submit.prevent="save">
        <div class="grid-2">
          <div class="field">
            <label for="r-week">周内任意一天</label>
            <input id="r-week" v-model="form.weekStart" type="date" :disabled="editingId !== null" required />
          </div>
          <div class="field">
            <label for="r-tasks">关联任务（可选）</label>
            <select id="r-tasks" v-model="form.taskIds" multiple size="4">
              <option v-for="task in tasks" :key="task.id" :value="task.id">{{ task.title }}</option>
            </select>
          </div>
        </div>
        <div class="field">
          <label for="r-work">本周工作</label>
          <input id="r-work" v-model="form.work" maxlength="4000" />
        </div>
        <div class="field">
          <label for="r-block">阻塞项</label>
          <input id="r-block" v-model="form.blockers" maxlength="2000" />
        </div>
        <div class="field">
          <label for="r-next">下周计划</label>
          <input id="r-next" v-model="form.nextPlan" maxlength="2000" />
        </div>
        <div class="actions">
          <button class="primary" type="submit" :disabled="busy">保存草稿</button>
          <button type="button" @click="editing = false">取消</button>
        </div>
      </form>
    </section>

    <section class="card record-panel">

      <p v-if="projectId === null" class="notice">
        请从项目详情页进入周报页面（周报按项目归档）。
      </p>

      <template v-if="projectId !== null">
        <form class="report-filters" @submit.prevent="applyWeek">
          <div class="field">
            <label for="report-filter-week">按周筛选</label>
            <input id="report-filter-week" v-model="selectedWeek" type="date" aria-describedby="report-filter-hint" />
          </div>
          <button type="submit" class="primary" :disabled="loading">筛选</button>
          <button type="button" :disabled="loading || (!selectedWeek && !appliedWeek)" @click="clearWeek">清除</button>
        </form>
        <p id="report-filter-hint" class="muted">选择所在周的任意一天。<span role="status">共 {{ total }} 份周报</span></p>

        <div class="table-scroll" role="region" aria-label="进度周报" tabindex="0">
        <table class="record-table" role="table">
          <thead role="rowgroup">
            <tr role="row">
              <th scope="col" role="columnheader">周起始</th>
              <th scope="col" role="columnheader">状态</th>
              <th scope="col" role="columnheader">本周工作</th>
              <th scope="col" role="columnheader">阻塞项</th>
              <th v-if="writable" scope="col" role="columnheader">操作</th>
            </tr>
          </thead>
          <tbody role="rowgroup">
            <tr role="row" v-for="report in reports" :key="report.id">
              <td role="cell" class="record-title">{{ formatDate(report.weekStart) }}</td>
              <td role="cell" data-label="状态"><span :class="statusTagClass(report.status)">{{ reportStatusLabel[report.status] }}</span></td>
              <td role="cell" data-label="本周工作">
                <div>
                  {{ report.work || '—' }}
                  <p v-if="report.status === 'RETURNED' && report.reviewNote" class="review-note">
                    <strong>退回意见</strong>　{{ report.reviewNote }}
                  </p>
                </div>
              </td>
              <td role="cell" data-label="阻塞项">{{ report.blockers || '—' }}</td>
              <td v-if="writable" role="cell" class="record-actions">
                <button
                  v-if="report.authorId === myId && ['DRAFT', 'RETURNED'].includes(report.status)"
                  type="button"
                  :disabled="busy"
                  @click="startEdit(report)"
                >
                  编辑
                </button>
                <button
                  v-if="report.authorId === myId && ['DRAFT', 'RETURNED'].includes(report.status)"
                  type="button"
                  class="primary"
                  :disabled="busy"
                  @click="submit(report)"
                >
                  提交
                </button>
                <button
                  v-if="report.authorId === myId && report.status === 'DRAFT'"
                  type="button"
                  :disabled="busy"
                  @click="remove(report)"
                >
                  删除
                </button>
                <template v-if="canReview && report.status === 'SUBMITTED'">
                  <button type="button" class="primary" :disabled="busy" @click="approve(report)">通过</button>
                  <button type="button" :disabled="busy" @click="sendBack(report)">退回</button>
                </template>
              </td>
            </tr>
            <tr role="row" v-if="reports.length === 0 && !loading">
              <td role="cell" :colspan="writable ? 5 : 4" class="muted">
                {{ appliedWeek ? '该周没有符合条件的周报。' : '还没有周报。每周同一个人在同一项目下只能写一份。' }}
              </td>
            </tr>
          </tbody>
        </table>
        </div>

        <div class="actions">
          <button type="button" :disabled="page <= 1 || loading" @click="page -= 1; load()">上一页</button>
          <button
            type="button"
            :disabled="page * size >= total || loading"
            @click="page += 1; load()"
          >
            下一页
          </button>
          <span class="muted">第 {{ page }} 页</span>
        </div>
      </template>
    </section>


  </AppLayout>
</template>

<style scoped>
.review-note { white-space: pre-wrap; overflow-wrap: anywhere; }
td .review-note { margin: 6px 0 0; color: var(--brand-dark); }
</style>
