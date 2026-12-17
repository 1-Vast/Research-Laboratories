<script setup lang="ts">
import { nextTick, onMounted, reactive, ref, watch } from 'vue'
import { isAxiosError } from 'axios'
import { bookingRevision, dismissPendingBooking } from '../stores/bookingEvents'
import AppLayout from '../components/AppLayout.vue'
import PageHeading from '../components/PageHeading.vue'
import { apiErrorMessage } from '../api/http'
import { cancelBooking, createBooking, createResource, getResource, listBookings, listMyLabs, listResources, reviewBooking, setResourceEnabled, updateResource } from '../api/research'
import { authState, hasPermission } from '../stores/auth'
import type { BookingInfo, BookingStatus, LabInfo, ResourceCategory, ResourceInfo } from '../types'

const categories: Record<ResourceCategory, string> = { WORKSTATION: '工作站', GPU: 'GPU', SERVER: '服务器', EQUIPMENT: '仪器设备' }
const statuses: Record<BookingStatus, string> = { PENDING: '待审批', APPROVED: '已通过', REJECTED: '已驳回', CANCELED: '已取消' }
const labs = ref<LabInfo[]>([])
const labLookupFailed = ref(false)
const labId = ref<number | ''>('')
const resources = ref<ResourceInfo[]>([])
const bookings = ref<BookingInfo[]>([])
const bookingResourceNames = ref<Record<number, string>>({})
const resourcePage = ref(1)
const bookingPage = ref(1)
const resourceTotal = ref(0)
const bookingTotal = ref(0)
const size = 10
const error = ref('')
const busy = ref(false)
const saving = ref(false)
const created = ref<BookingInfo | null>(null)
const success = ref<HTMLElement | null>(null)
const editing = ref(false)
const resourceEditor = ref<HTMLElement | null>(null)
const bookingEditor = ref<HTMLElement | null>(null)
const editingResource = ref<ResourceInfo | null>(null)
const bookingResource = ref<ResourceInfo | null>(null)
const form = reactive({ labId: '' as number | '', name: '', category: 'WORKSTATION' as ResourceCategory, description: '' })
const bookingForm = reactive({ startAt: '', endAt: '', purpose: '' })

let resourceRequest = 0
async function loadResources() {
  const request = ++resourceRequest
  const result = await listResources({ labId: labId.value || undefined, page: resourcePage.value, size })
  if (request !== resourceRequest) return
  resources.value = result.items
  resourceTotal.value = result.total
}
let latestRequest = 0
async function loadBookings() {
  if (!hasPermission('booking:read')) return
  const request = ++latestRequest
  const result = await listBookings({ labId: labId.value || undefined, page: bookingPage.value, size, sort: 'id,desc' })
    .catch(err => {
      if (request === latestRequest) throw err
    })
  if (!result || request !== latestRequest) return
  bookings.value = result.items
  for (const booking of result.items) {
    if (booking.status !== 'PENDING') dismissPendingBooking(booking.id)
  }
  bookingTotal.value = result.total
  const ids = [...new Set(result.items.map(booking => booking.resourceId))]
  const results = await Promise.allSettled(ids.map(id => getResource(id)))
  if (request !== latestRequest) return
  bookingResourceNames.value = Object.fromEntries(results.flatMap((result, index) =>
    result.status === 'fulfilled' ? [[ids[index], result.value.name]] : [],
  ))
}
watch(bookingRevision, () => {
  loadBookings().catch(err => { error.value = apiErrorMessage(err) })
})

let currentRun = 0
async function run(action?: () => Promise<unknown>) {
  const runId = ++currentRun
  saving.value = !!action
  busy.value = true
  error.value = ''
  try {
    if (action) await action()
    await Promise.all([loadResources(), loadBookings()])
  } catch (err) {
    if (runId === currentRun) error.value = apiErrorMessage(err)
  } finally {
    if (runId === currentRun) {
      busy.value = false
      saving.value = false
    }
  }
}
function filter() {
  editing.value = false
  editingResource.value = null
  bookingResource.value = null
  created.value = null
  resources.value = []
  bookings.value = []
  resourceTotal.value = 0
  bookingTotal.value = 0
  bookingResourceNames.value = {}
  resourcePage.value = 1
  bookingPage.value = 1
  run()
}
function edit(resource?: ResourceInfo) {
  editingResource.value = resource || null
  form.labId = resource?.labId || labId.value || (labs.value.length === 1 ? labs.value[0].id : '')
  form.name = resource?.name || ''
  form.category = resource?.category || 'WORKSTATION'
  form.description = resource?.description || ''
  editing.value = true
  void nextTick(() => resourceEditor.value?.focus())
}
function saveResource() {
  if (form.labId === '') { error.value = '请选择实验室'; return }
  const payload = { name: form.name.trim(), category: form.category, description: form.description }
  if (!payload.name) { error.value = '请填写资源名称'; return }
  const selectedLabId = form.labId
  run(async () => {
    if (editingResource.value) await updateResource(editingResource.value.id, { ...payload, version: editingResource.value.version })
    else await createResource({ ...payload, labId: selectedLabId })
    editing.value = false
  })
}
function startBooking(resource: ResourceInfo) {
  created.value = null
  bookingResource.value = resource
  bookingForm.startAt = ''
  bookingForm.endAt = ''
  bookingForm.purpose = ''
  void nextTick(() => bookingEditor.value?.focus())
}
function saveBooking() {
  const resource = bookingResource.value
  const start = new Date(bookingForm.startAt)
  const end = new Date(bookingForm.endAt)
  if (!resource || (labId.value !== '' && labId.value !== resource.labId)) {
    error.value = '请重新选择当前实验室的资源'
    return
  }
  if (!Number.isFinite(start.getTime()) || !Number.isFinite(end.getTime()) || end <= start) {
    error.value = '请选择有效的开始和结束时间，结束时间须晚于开始时间'
    return
  }
  if (start.getTime() <= Date.now()) {
    error.value = '预约开始时间必须晚于当前时间'
    return
  }
  run(async () => {
    created.value = await createBooking({ resourceId: resource.id, startAt: start.toISOString(), endAt: end.toISOString(), purpose: bookingForm.purpose })
    bookingResource.value = null
    bookingPage.value = 1
    await nextTick()
    success.value?.focus()
    success.value?.scrollIntoView({ block: 'center' })
  })
}
function review(booking: BookingInfo, decision: 'APPROVE' | 'REJECT') {
  let reason: string | undefined
  if (decision === 'REJECT') {
    const input = window.prompt('填写驳回理由（必填）')
    if (input === null) return
    reason = input.trim()
    if (!reason) { error.value = '请填写驳回理由'; return }
  }
  run(async () => {
    try {
      await reviewBooking(booking.id, { decision, reason, version: booking.version })
      dismissPendingBooking(booking.id)
    } catch (err) {
      // A peer may have reviewed while this page was disconnected. Never retry the write.
      if (isAxiosError(err) && err.response?.status === 409) await loadBookings()
      throw err
    }
  })
}
function cancel(booking: BookingInfo) {
  if (window.confirm('确认取消这条预约？')) run(() => cancelBooking(booking.id, booking.version))
}
function labName(id: number) { return labs.value.find(lab => lab.id === id)?.name || `实验室 #${id}` }
function resourceName(id: number) { return bookingResourceNames.value[id] || resources.value.find(resource => resource.id === id)?.name || `资源 #${id}` }
function date(value: string) { return new Date(value).toLocaleString() }

onMounted(() => {
  void run()
  if (hasPermission('lab:read')) {
    listMyLabs()
      .then(result => { labs.value = result })
      .catch(() => { labLookupFailed.value = true })
  }
})
</script>

<template>
  <AppLayout>
    <PageHeading title="资源预约" description="查看实验资源、申请使用时段并跟踪审批状态。">
      <template #actions>
          <button v-if="hasPermission('resource:manage') && labs.length" class="primary" type="button" @click="edit()">登记资源</button>
      </template>
    </PageHeading>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="labLookupFailed" class="notice" role="status">实验室列表暂不可用，已按编号显示，仍可浏览授权资源。</p>
    <section v-if="editing" ref="resourceEditor" class="card editor-panel" tabindex="-1" aria-labelledby="resource-editor-title">
      <h2 id="resource-editor-title">{{ editingResource ? '编辑资源' : '登记资源' }}</h2>
      <form @submit.prevent="saveResource">
        <p v-if="editingResource">{{ labName(editingResource.labId) }}</p>
        <div v-else class="field"><label for="resource-lab">实验室</label><select id="resource-lab" v-model="form.labId" required><option value="">请选择</option><option v-for="lab in labs" :key="lab.id" :value="lab.id">{{ lab.name }}</option></select></div>
        <div class="field"><label for="resource-name">名称</label><input id="resource-name" v-model="form.name" maxlength="120" required /></div>
        <div class="field"><label for="resource-category">类别</label><select id="resource-category" v-model="form.category"><option v-for="(label, key) in categories" :key="key" :value="key">{{ label }}</option></select></div>
        <div class="field"><label for="resource-description">说明</label><textarea id="resource-description" v-model="form.description" maxlength="500" /></div>
        <div class="actions"><button class="primary" :disabled="busy">保存</button><button type="button" @click="editing = false">取消</button></div>
      </form>
    </section>

    <section v-if="bookingResource" ref="bookingEditor" class="card editor-panel" tabindex="-1" aria-labelledby="booking-editor-title">
      <h2 id="booking-editor-title">预约 {{ bookingResource.name }} · {{ labName(bookingResource.labId) }}</h2>
      <p class="notice">预约需经实验室负责人审批；结束时间与下一次预约的开始时间可以相同。</p>
      <form @submit.prevent="saveBooking">
        <div class="field"><label for="booking-start">开始时间</label><input id="booking-start" v-model="bookingForm.startAt" type="datetime-local" required /></div>
        <div class="field"><label for="booking-end">结束时间</label><input id="booking-end" v-model="bookingForm.endAt" type="datetime-local" required /></div>
        <div class="field"><label for="booking-purpose">用途</label><textarea id="booking-purpose" v-model="bookingForm.purpose" maxlength="500" /></div>
        <div class="actions"><button class="primary" :disabled="busy">提交预约</button><button type="button" @click="bookingResource = null">取消</button></div>
      </form>
    </section>

    <section class="card record-panel">
      <div v-if="labs.length" class="field">
        <label for="resource-lab-filter">实验室</label>
        <select id="resource-lab-filter" v-model="labId" :disabled="saving" @change="filter">
          <option value="">全部实验室</option>
          <option v-for="lab in labs" :key="lab.id" :value="lab.id">{{ lab.name }}</option>
        </select>
      </div>
      <h3>资源目录</h3>
      <div class="table-scroll" role="region" aria-label="资源目录" tabindex="0">
      <table class="record-table" role="table">
        <thead role="rowgroup"><tr role="row"><th scope="col" role="columnheader">资源</th><th scope="col" role="columnheader">实验室</th><th scope="col" role="columnheader">类别</th><th scope="col" role="columnheader">状态</th><th scope="col" role="columnheader">说明</th><th scope="col" role="columnheader">操作</th></tr></thead>
        <tbody role="rowgroup">
          <tr role="row" v-for="resource in resources" :key="resource.id">
            <td role="cell" class="record-title">{{ resource.name }}</td><td role="cell" data-label="实验室">{{ labName(resource.labId) }}</td><td role="cell" data-label="类别">{{ categories[resource.category] }}</td>
            <td role="cell" data-label="状态"><span class="tag" :class="resource.enabled ? 'ok' : 'off'">{{ resource.enabled ? '可预约' : '已停用' }}</span></td><td role="cell" data-label="说明">{{ resource.description || '—' }}</td>
            <td role="cell" class="record-actions">
              <button v-if="resource.enabled && hasPermission('booking:create')" type="button" :disabled="busy" @click="startBooking(resource)">预约</button>
              <template v-if="hasPermission('resource:manage')">
                <button type="button" :disabled="busy" @click="edit(resource)">编辑</button>
                <button type="button" :disabled="busy" @click="run(() => setResourceEnabled(resource.id, !resource.enabled, resource.version))">{{ resource.enabled ? '停用' : '启用' }}</button>
              </template>
            </td>
          </tr>
          <tr role="row" v-if="!resources.length"><td role="cell" colspan="6" class="muted">暂无资源</td></tr>
        </tbody>
      </table>
      </div>
      <div class="actions">
        <button type="button" :disabled="busy || resourcePage <= 1" @click="resourcePage--; run()">上一页</button>
        <span>第 {{ resourcePage }} 页，共 {{ resourceTotal }} 条</span>
        <button type="button" :disabled="busy || resourcePage * size >= resourceTotal" @click="resourcePage++; run()">下一页</button>
      </div>
    </section>

    <section v-if="hasPermission('booking:read')" class="card" style="margin-top: 18px">
      <p v-if="created" ref="success" role="status" class="notice" tabindex="-1">
        预约 #{{ created.id }} 已提交 · {{ resourceName(created.resourceId) }} · {{ date(created.startAt) }} — {{ date(created.endAt) }}
        <button type="button" @click="created = null">知道了</button>
      </p>
      <h2>预约记录</h2>
      <p class="muted">按提交顺序从新到旧显示本人预约；实验室负责人还可查看和审批所属实验室的预约。</p>
      <div class="table-scroll" role="region" aria-label="预约记录" tabindex="0">
      <table class="record-table" role="table">
        <thead role="rowgroup"><tr role="row"><th scope="col" role="columnheader">资源</th><th scope="col" role="columnheader">申请人</th><th scope="col" role="columnheader">时间</th><th scope="col" role="columnheader">用途</th><th scope="col" role="columnheader">状态及审批意见</th><th scope="col" role="columnheader">操作</th></tr></thead>
        <tbody role="rowgroup">
          <tr role="row" v-for="booking in bookings" :key="booking.id" :class="{ submitted: booking.id === created?.id }">
            <td role="cell" class="record-title"><span v-if="booking.id === created?.id" class="tag ok">刚提交</span> {{ resourceName(booking.resourceId) }}</td><td role="cell" data-label="申请人">{{ booking.applicantId === authState.user?.id ? '我' : `用户 #${booking.applicantId}` }}</td>
            <td role="cell" data-label="时间">{{ date(booking.startAt) }} — {{ date(booking.endAt) }}</td><td role="cell" data-label="用途">{{ booking.purpose || '—' }}</td>
            <td role="cell" data-label="状态及审批意见">
              <div>
                <span class="tag" :class="{ ok: booking.status === 'APPROVED', warn: booking.status === 'PENDING', off: booking.status === 'CANCELED' }">
                  {{ statuses[booking.status] }}
                </span>
                <span v-if="booking.reviewReason">{{ booking.reviewReason }}</span>
              </div>
            </td>
            <td role="cell" class="record-actions">
              <button v-if="hasPermission('booking:cancel') && booking.applicantId === authState.user?.id && ['PENDING', 'APPROVED'].includes(booking.status)" type="button" :disabled="busy" @click="cancel(booking)">取消预约</button>
              <template v-if="hasPermission('booking:review') && booking.applicantId !== authState.user?.id && booking.status === 'PENDING'">
                <button type="button" class="primary" :disabled="busy" @click="review(booking, 'APPROVE')">通过</button>
                <button type="button" :disabled="busy" @click="review(booking, 'REJECT')">驳回</button>
              </template>
            </td>
          </tr>
          <tr role="row" v-if="!bookings.length"><td role="cell" colspan="6" class="muted">暂无预约记录</td></tr>
        </tbody>
      </table>
      </div>
      <div class="actions">
        <button type="button" :disabled="busy || bookingPage <= 1" @click="created = null; bookingPage--; run()">上一页</button>
        <span>第 {{ bookingPage }} 页，共 {{ bookingTotal }} 条</span>
        <button type="button" :disabled="busy || bookingPage * size >= bookingTotal" @click="created = null; bookingPage++; run()">下一页</button>
      </div>
    </section>
  </AppLayout>
</template>

<style scoped>
.submitted > td { background: var(--brand-soft); }
</style>
