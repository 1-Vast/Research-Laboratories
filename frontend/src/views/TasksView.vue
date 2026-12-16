<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import AppLayout from '../components/AppLayout.vue'
import PageHeading from '../components/PageHeading.vue'
import { apiErrorMessage } from '../api/http'
import {
  cancelTask,
  createTask,
  discardTaskAttachment,
  downloadTaskAttachment,
  getProject,
  getProjectPermissions,
  listMyTasks,
  listProjectMembers,
  listProjectTasks,
  listStagedTaskAttachments,
  listTaskSubmissions,
  reviewTask,
  stageTaskAttachment,
  startTask,
  submitTask,
} from '../api/research'
import { authState, hasPermission } from '../stores/auth'
import { formatDate, priorityLabel, statusTagClass, taskStatusLabel } from '../utils/labels'
import type { ProjectMemberInfo, TaskAttachmentInfo, TaskInfo, TaskStatus, TaskSubmissionInfo } from '../types'

const route = useRoute()
const projectId = route.query.projectId ? Number(route.query.projectId) : null

const tasks = ref<TaskInfo[]>([])
const members = ref<ProjectMemberInfo[]>([])
const isLeader = ref(false)
const isLabPi = ref(false)
const projectLeaderId = ref<number | null>(null)
const total = ref(0)
const page = ref(1)
const size = ref(10)
const status = ref<TaskStatus | ''>('')
const error = ref('')
const loading = ref(false)
const busy = ref(false)
const deliveryTask = ref<TaskInfo | null>(null)
const deliveryContent = ref('')
const stagedAttachments = ref<TaskAttachmentInfo[]>([])
const historyTask = ref<TaskInfo | null>(null)
const history = ref<TaskSubmissionInfo[]>([])
const reviewLabels = { SUBMITTED: '待验收', APPROVED: '已通过', RETURNED: '已退回' }

const creating = ref(false)
const form = reactive({
  assigneeId: '' as string,
  title: '',
  description: '',
  priority: 'NORMAL',
  dueAt: '',
})

const myId = computed(() => authState.user?.id ?? 0)
const canCreate = computed(() => projectId !== null && isLeader.value && hasPermission('task:create'))

let latestRequest = 0
async function load() {
  const request = ++latestRequest
  loading.value = true
  error.value = ''
  try {
    const params = { status: status.value === '' ? undefined : status.value, page: page.value, size: size.value }
    const result = projectId !== null ? await listProjectTasks(projectId, params) : await listMyTasks(params)
    if (request !== latestRequest) return
    tasks.value = result.items
    total.value = result.total
  } catch (err) {
    if (request === latestRequest) error.value = apiErrorMessage(err)
  } finally {
    if (request === latestRequest) loading.value = false
  }
}

async function loadContext() {
  if (projectId === null) {
    return
  }
  try {
    const [memberList, perms, detail] = await Promise.all([
      listProjectMembers(projectId),
      getProjectPermissions(projectId),
      getProject(projectId),
    ])
    members.value = memberList
    isLeader.value = perms.leader
    isLabPi.value = perms.labPi
    projectLeaderId.value = detail.project.leaderId
  } catch (err) {
    error.value = apiErrorMessage(err)
  }
}

async function run(action: () => Promise<unknown>, refreshTasks = true) {
  busy.value = true
  error.value = ''
  try {
    await action()
    if (refreshTasks) {
      await load()
      if (historyTask.value) history.value = await listTaskSubmissions(historyTask.value.id)
    }
  } catch (err) {
    error.value = apiErrorMessage(err)
  } finally {
    busy.value = false
  }
}

function start(task: TaskInfo) {
  run(() => startTask(task.id, task.version))
}

function openDelivery(task: TaskInfo) {
  run(async () => {
    const staged = await listStagedTaskAttachments(task.id)
    deliveryContent.value = ''
    stagedAttachments.value = staged
    deliveryTask.value = task
  }, false)
}

function refreshDeliveryFiles() {
  const task = deliveryTask.value
  if (!task) return
  run(async () => {
    stagedAttachments.value = await listStagedTaskAttachments(task.id)
  }, false)
}

function addDeliveryFiles(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  const task = deliveryTask.value
  if (!task || !files.length) return
  run(async () => {
    for (const file of files) {
      stagedAttachments.value.push(await stageTaskAttachment(task.id, file))
    }
  }, false)
}

function removeDeliveryFile(attachment: TaskAttachmentInfo) {
  const task = deliveryTask.value
  if (!task) return
  run(async () => {
    await discardTaskAttachment(task.id, attachment.id)
    stagedAttachments.value = stagedAttachments.value.filter((item) => item.id !== attachment.id)
  }, false)
}

function submitDelivery() {
  const task = deliveryTask.value
  if (!task) return
  run(async () => {
    await submitTask(task.id, {
      content: deliveryContent.value.trim(),
      version: task.version,
      attachmentIds: stagedAttachments.value.map((attachment) => attachment.id),
    })
    deliveryTask.value = null
  })
}

function openHistory(task: TaskInfo) {
  run(async () => {
    history.value = await listTaskSubmissions(task.id)
    historyTask.value = task
  }, false)
}

function canReview(task: TaskInfo) {
  return hasPermission('task:review') && task.assigneeId !== myId.value && task.status === 'SUBMITTED' &&
    (task.assigneeId === projectLeaderId.value ? isLabPi.value : isLeader.value)
}

function approve(task: TaskInfo) {
  run(() => reviewTask(task.id, { decision: 'APPROVE', version: task.version }))
}

function sendBack(task: TaskInfo) {
  const note = window.prompt('填写退回原因（必填）')
  if (!note) return
  run(() => reviewTask(task.id, { decision: 'REJECT', note, version: task.version }))
}

function cancel(task: TaskInfo) {
  const reason = window.prompt('填写取消原因（必填）')
  if (!reason) return
  run(() => cancelTask(task.id, { reason, version: task.version }))
}

async function submitCreate() {
  if (projectId === null) return
  const assigneeId = Number(form.assigneeId)
  if (!assigneeId) {
    error.value = '请选择受派人'
    return
  }
  busy.value = true
  error.value = ''
  try {
    await createTask(projectId, {
      assigneeId,
      title: form.title.trim(),
      description: form.description || undefined,
      priority: form.priority,
      dueAt: form.dueAt ? new Date(form.dueAt).toISOString() : undefined,
    })
    form.title = ''
    form.description = ''
    form.dueAt = ''
    creating.value = false
    await load()
  } catch (err) {
    error.value = apiErrorMessage(err)
  } finally {
    busy.value = false
  }
}

function prevPage() {
  if (page.value > 1) {
    page.value -= 1
    load()
  }
}

function nextPage() {
  if (page.value * size.value < total.value) {
    page.value += 1
    load()
  }
}

onMounted(async () => {
  await loadContext()
  await load()
})
</script>

<template>
  <AppLayout>
    <PageHeading :title="projectId === null ? '我的任务' : '项目任务'" description="跟进分派、进度与交付验收。">
      <template v-if="projectId !== null" #context>
        <RouterLink :to="'/projects/' + projectId" class="page-context">← 返回项目</RouterLink>
      </template>
      <template #actions>
          <button v-if="canCreate" type="button" class="primary" @click="creating = !creating">
            {{ creating ? '收起' : '分派任务' }}
          </button>
      </template>
    </PageHeading>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <section v-if="canCreate && creating" class="card editor-panel">
      <h2>分派新任务</h2>
      <p class="notice">受派人必须是项目成员；任务只能在「进行中」的项目里创建。</p>
      <form @submit.prevent="submitCreate">
        <div class="grid-2">
          <div class="field">
            <label for="t-assignee">受派人</label>
            <select id="t-assignee" v-model="form.assigneeId" required>
              <option value="" disabled>请选择项目成员</option>
              <option v-for="member in members" :key="member.userId" :value="String(member.userId)">
                用户 {{ member.userId }}{{ member.memberType === 'LEADER' ? '（负责人）' : '' }}
              </option>
            </select>
          </div>
          <div class="field">
            <label for="t-title">任务标题</label>
            <input id="t-title" v-model="form.title" required maxlength="150" />
          </div>
          <div class="field">
            <label for="t-priority">优先级</label>
            <select id="t-priority" v-model="form.priority">
              <option value="LOW">低</option>
              <option value="NORMAL">中</option>
              <option value="HIGH">高</option>
            </select>
          </div>
          <div class="field">
            <label for="t-due">截止时间</label>
            <input id="t-due" v-model="form.dueAt" type="datetime-local" />
          </div>
        </div>
        <div class="field">
          <label for="t-desc">任务描述</label>
          <input id="t-desc" v-model="form.description" maxlength="4000" />
        </div>
        <button class="primary" type="submit" :disabled="busy">创建任务</button>
      </form>
    </section>

    <section v-if="deliveryTask" class="card editor-panel">
      <h2>提交交付 · {{ deliveryTask.title }}</h2>
      <form @submit.prevent="submitDelivery">
        <div class="field">
          <label for="delivery-content">交付正文</label>
          <textarea id="delivery-content" v-model="deliveryContent" rows="4" maxlength="4000" :disabled="busy" />
        </div>
        <div class="field">
          <label for="delivery-files">附件（PDF、PNG、JPEG，每个最多 20 MB）</label>
          <input id="delivery-files" type="file" multiple accept=".pdf,.png,.jpg,.jpeg" :disabled="busy"
            @change="addDeliveryFiles" />
        </div>
        <ul v-if="stagedAttachments.length">
          <li v-for="attachment in stagedAttachments" :key="attachment.id">
            {{ attachment.fileName }}
            <button type="button" :disabled="busy" @click="removeDeliveryFile(attachment)">移除</button>
          </li>
        </ul>
        <p class="muted">正文和附件至少提供一项。附件暂存 24 小时，刷新附件会保留交付正文。</p>
        <div class="actions">
          <button class="primary" type="submit" :disabled="busy || (!deliveryContent.trim() && !stagedAttachments.length)">
            提交
          </button>
          <button type="button" :disabled="busy" @click="refreshDeliveryFiles">刷新附件</button>
          <button type="button" :disabled="busy" @click="deliveryTask = null">关闭</button>
        </div>
      </form>
    </section>

    <section v-if="historyTask" class="card editor-panel">
      <h2>交付历史 · {{ historyTask.title }}</h2>
      <p v-if="!history.length" class="muted">暂无交付记录。</p>
      <article v-for="submission in history" :key="submission.id">
        <h3>第 {{ submission.submissionNo }} 次提交 · {{ reviewLabels[submission.reviewStatus] }}</h3>
        <p class="muted">{{ formatDate(submission.createdAt) }}</p>
        <p v-if="submission.content">{{ submission.content }}</p>
        <p v-if="submission.reviewNote">验收意见 · {{ submission.reviewNote }}</p>
        <ul v-if="submission.attachments.length">
          <li v-for="attachment in submission.attachments" :key="attachment.id">
            <button type="button" :disabled="busy" @click="run(() => downloadTaskAttachment(submission.taskId, attachment), false)">
              下载 {{ attachment.fileName }}
            </button>
          </li>
        </ul>
      </article>
      <button type="button" :disabled="busy" @click="historyTask = null">关闭历史</button>
    </section>

    <section class="card record-panel">

      <div class="toolbar filter-bar">
        <select v-model="status" aria-label="筛选任务状态" @change="page = 1; load()">
          <option value="">全部状态</option>
          <option v-for="(label, key) in taskStatusLabel" :key="key" :value="key">{{ label }}</option>
        </select>
        <span class="filter-count" role="status">共 {{ total }} 条任务</span>
      </div>

      <div class="table-scroll" role="region" aria-label="任务列表" tabindex="0">
      <table class="record-table" role="table">
        <thead role="rowgroup">
          <tr role="row">
            <th scope="col" role="columnheader">任务</th>
            <th scope="col" role="columnheader">状态</th>
            <th scope="col" role="columnheader">优先级</th>
            <th scope="col" role="columnheader">受派人</th>
            <th scope="col" role="columnheader">截止</th>
            <th scope="col" role="columnheader">操作</th>
          </tr>
        </thead>
        <tbody role="rowgroup">
          <tr role="row" v-for="task in tasks" :key="task.id">
            <td role="cell" class="record-title">
              {{ task.title }}
              <div v-if="task.cancelReason" class="muted" style="font-size: 12px">
                取消原因：{{ task.cancelReason }}
              </div>
            </td>
            <td role="cell" data-label="状态"><span :class="statusTagClass(task.status)">{{ taskStatusLabel[task.status] }}</span></td>
            <td role="cell" data-label="优先级"><span class="tag" :class="task.priority === 'HIGH' ? 'warn' : 'off'">{{ priorityLabel[task.priority] }}</span></td>
            <td role="cell" data-label="受派人">{{ task.assigneeId === myId ? '我' : `用户 ${task.assigneeId}` }}</td>
            <td role="cell" data-label="截止">{{ formatDate(task.dueAt) }}</td>
            <td role="cell" class="record-actions">
              <button
                v-if="task.assigneeId === myId && ['TODO', 'RETURNED'].includes(task.status)"
                type="button"
                :disabled="busy"
                @click="start(task)"
              >
                开始
              </button>
              <button
                v-if="hasPermission('task:submit') && task.assigneeId === myId && task.status === 'IN_PROGRESS'"
                type="button"
                class="primary"
                :disabled="busy"
                @click="openDelivery(task)"
              >
                提交交付
              </button>
              <template v-if="canReview(task)">
                <button type="button" class="primary" :disabled="busy" @click="approve(task)">验收</button>
                <button type="button" :disabled="busy" @click="sendBack(task)">退回</button>
              </template>
              <button type="button" :disabled="busy" @click="openHistory(task)">交付历史</button>
              <button
                v-if="isLeader && ['TODO', 'IN_PROGRESS', 'RETURNED'].includes(task.status)"
                type="button"
                :disabled="busy"
                @click="cancel(task)"
              >
                取消
              </button>
            </td>
          </tr>
          <tr role="row" v-if="tasks.length === 0 && !loading">
            <td role="cell" colspan="6" class="muted">
              {{ projectId === null ? '还没有指派给你的任务' : '该项目还没有任务' }}
            </td>
          </tr>
        </tbody>
      </table>
      </div>

      <div class="actions pagination">
        <button type="button" :disabled="page <= 1 || loading" @click="prevPage">上一页</button>
        <button type="button" :disabled="page * size >= total || loading" @click="nextPage">下一页</button>
        <span class="muted">第 {{ page }} 页</span>
      </div>
    </section>


  </AppLayout>
</template>
