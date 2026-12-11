<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import AppLayout from '../components/AppLayout.vue'
import { apiErrorMessage } from '../api/http'
import { cancelBooking, createBooking, createResource, getResource, listBookings, listMyLabs, listResources, reviewBooking, setResourceEnabled, updateResource } from '../api/research'
import { authState, hasPermission } from '../stores/auth'
import type { BookingInfo, BookingStatus, LabInfo, ResourceCategory, ResourceInfo } from '../types'

const categories: Record<ResourceCategory, string> = { WORKSTATION: '工作站', GPU: 'GPU', SERVER: '服务器', EQUIPMENT: '仪器设备' }
const statuses: Record<BookingStatus, string> = { PENDING: '待审批', APPROVED: '已通过', REJECTED: '已驳回', CANCELED: '已取消' }
const labs = ref<LabInfo[]>([])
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
const editing = ref(false)
const editingResource = ref<ResourceInfo | null>(null)
const bookingResource = ref<ResourceInfo | null>(null)
const form = reactive({ labId: '' as number | '', name: '', category: 'WORKSTATION' as ResourceCategory, description: '' })
const bookingForm = reactive({ startAt: '', endAt: '', purpose: '' })

async function loadResources() {
  const result = await listResources({ labId: labId.value || undefined, page: resourcePage.value, size })
  resources.value = result.items
  resourceTotal.value = result.total
}
async function loadBookings() {
  if (!hasPermission('booking:read')) return
  const result = await listBookings({ labId: labId.value || undefined, page: bookingPage.value, size })
  bookings.value = result.items
  bookingTotal.value = result.total
  const ids = [...new Set(result.items.map(booking => booking.resourceId))]
  const results = await Promise.allSettled(ids.map(id => getResource(id)))
  bookingResourceNames.value = Object.fromEntries(results.flatMap((result, index) =>
    result.status === 'fulfilled' ? [[ids[index], result.value.name]] : [],
  ))
}
async function run(action: () => Promise<unknown>) {
  busy.value = true
  error.value = ''
  try {
    await action()
    await Promise.all([loadResources(), loadBookings()])
  } catch (err) {
    error.value = apiErrorMessage(err)
  } finally {
    busy.value = false
  }
}
function filter() {
  resourcePage.value = 1
  bookingPage.value = 1
  run(async () => {})
}
function edit(resource?: ResourceInfo) {
  editingResource.value = resource || null
  form.labId = resource?.labId || labId.value || (labs.value.length === 1 ? labs.value[0].id : '')
  form.name = resource?.name || ''
  form.category = resource?.category || 'WORKSTATION'
  form.description = resource?.description || ''
  editing.value = true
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
  bookingResource.value = resource
  bookingForm.startAt = ''
  bookingForm.endAt = ''
  bookingForm.purpose = ''
}
function saveBooking() {
  const resource = bookingResource.value
  const start = new Date(bookingForm.startAt)
  const end = new Date(bookingForm.endAt)
  if (!resource || !Number.isFinite(start.getTime()) || !Number.isFinite(end.getTime()) || end <= start) {
    error.value = '请选择有效的开始和结束时间，结束时间须晚于开始时间'
    return
  }
  run(async () => {
    await createBooking({ resourceId: resource.id, startAt: start.toISOString(), endAt: end.toISOString(), purpose: bookingForm.purpose })
    bookingResource.value = null
    bookingPage.value = 1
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
  run(() => reviewBooking(booking.id, { decision, reason, version: booking.version }))
}
function cancel(booking: BookingInfo) {
  if (window.confirm('确认取消这条预约？')) run(() => cancelBooking(booking.id, booking.version))
}
function labName(id: number) { return labs.value.find(lab => lab.id === id)?.name || `实验室 #${id}` }
function resourceName(id: number) { return bookingResourceNames.value[id] || resources.value.find(resource => resource.id === id)?.name || `资源 #${id}` }
function date(value: string) { return new Date(value).toLocaleString() }

onMounted(async () => {
  busy.value = true
  try {
    labs.value = await listMyLabs()
    await Promise.all([loadResources(), loadBookings()])
  } catch (err) { error.value = apiErrorMessage(err) }
  finally { busy.value = false }
})
</script>

<template>
  <AppLayout>
    <section class="card">
      <div class="toolbar" style="justify-content: space-between">
        <h2>资源预约</h2>
        <button v-if="hasPermission('resource:manage')" class="primary" type="button" @click="edit()">登记资源</button>
      </div>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <div class="field">
        <label for="resource-lab-filter">实验室</label>
        <select id="resource-lab-filter" v-model="labId" @change="filter">
          <option value="">全部实验室</option>
          <option v-for="lab in labs" :key="lab.id" :value="lab.id">{{ lab.name }}</option>
        </select>
      </div>
      <h3>资源目录</h3>
      <div class="table-scroll" role="region" aria-label="资源目录" tabindex="0">
      <table>
        <thead><tr><th>资源</th><th>实验室</th><th>类别</th><th>状态</th><th>说明</th><th>操作</th></tr></thead>
        <tbody>
          <tr v-for="resource in resources" :key="resource.id">
            <td>{{ resource.name }}</td><td>{{ labName(resource.labId) }}</td><td>{{ categories[resource.category] }}</td>
            <td>{{ resource.enabled ? '可预约' : '已停用' }}</td><td>{{ resource.description || '—' }}</td>
            <td>
              <button v-if="resource.enabled && hasPermission('booking:create')" type="button" :disabled="busy" @click="startBooking(resource)">预约</button>
              <template v-if="hasPermission('resource:manage')">
                <button type="button" :disabled="busy" @click="edit(resource)">编辑</button>
                <button type="button" :disabled="busy" @click="run(() => setResourceEnabled(resource.id, !resource.enabled, resource.version))">{{ resource.enabled ? '停用' : '启用' }}</button>
              </template>
            </td>
          </tr>
          <tr v-if="!resources.length"><td colspan="6" class="muted">暂无资源</td></tr>
        </tbody>
      </table>
      </div>
      <div class="actions">
        <button type="button" :disabled="busy || resourcePage <= 1" @click="resourcePage--; run(async () => {})">上一页</button>
        <span>第 {{ resourcePage }} 页，共 {{ resourceTotal }} 条</span>
        <button type="button" :disabled="busy || resourcePage * size >= resourceTotal" @click="resourcePage++; run(async () => {})">下一页</button>
      </div>
    </section>

    <section v-if="editing" class="card" style="margin-top: 18px">
      <h2>{{ editingResource ? '编辑资源' : '登记资源' }}</h2>
      <form @submit.prevent="saveResource">
        <div class="field"><label for="resource-lab">实验室</label><select id="resource-lab" v-model="form.labId" :disabled="!!editingResource" required><option value="">请选择</option><option v-for="lab in labs" :key="lab.id" :value="lab.id">{{ lab.name }}</option></select></div>
        <div class="field"><label for="resource-name">名称</label><input id="resource-name" v-model="form.name" maxlength="120" required /></div>
        <div class="field"><label for="resource-category">类别</label><select id="resource-category" v-model="form.category"><option v-for="(label, key) in categories" :key="key" :value="key">{{ label }}</option></select></div>
        <div class="field"><label for="resource-description">说明</label><textarea id="resource-description" v-model="form.description" maxlength="500" /></div>
        <div class="actions"><button class="primary" :disabled="busy">保存</button><button type="button" @click="editing = false">取消</button></div>
      </form>
    </section>

    <section v-if="bookingResource" class="card" style="margin-top: 18px">
      <h2>预约 {{ bookingResource.name }}</h2>
      <p class="notice">预约需经实验室负责人审批；结束时间与下一次预约的开始时间可以相同。</p>
      <form @submit.prevent="saveBooking">
        <div class="field"><label for="booking-start">开始时间</label><input id="booking-start" v-model="bookingForm.startAt" type="datetime-local" required /></div>
        <div class="field"><label for="booking-end">结束时间</label><input id="booking-end" v-model="bookingForm.endAt" type="datetime-local" required /></div>
        <div class="field"><label for="booking-purpose">用途</label><textarea id="booking-purpose" v-model="bookingForm.purpose" maxlength="500" /></div>
        <div class="actions"><button class="primary" :disabled="busy">提交预约</button><button type="button" @click="bookingResource = null">取消</button></div>
      </form>
    </section>

    <section v-if="hasPermission('booking:read')" class="card" style="margin-top: 18px">
      <h2>预约记录</h2>
      <p class="muted">显示本人预约；实验室负责人还可查看和审批所属实验室的预约。</p>
      <div class="table-scroll" role="region" aria-label="预约记录" tabindex="0">
      <table>
        <thead><tr><th>资源</th><th>申请人</th><th>时间</th><th>用途</th><th>状态及审批意见</th><th>操作</th></tr></thead>
        <tbody>
          <tr v-for="booking in bookings" :key="booking.id">
            <td>{{ resourceName(booking.resourceId) }}</td><td>{{ booking.applicantId === authState.user?.id ? '我' : `用户 #${booking.applicantId}` }}</td>
            <td>{{ date(booking.startAt) }} — {{ date(booking.endAt) }}</td><td>{{ booking.purpose || '—' }}</td>
            <td>{{ statuses[booking.status] }}<span v-if="booking.reviewReason">：{{ booking.reviewReason }}</span></td>
            <td>
              <button v-if="hasPermission('booking:cancel') && booking.applicantId === authState.user?.id && ['PENDING', 'APPROVED'].includes(booking.status)" type="button" :disabled="busy" @click="cancel(booking)">取消预约</button>
              <template v-if="hasPermission('booking:review') && booking.applicantId !== authState.user?.id && booking.status === 'PENDING'">
                <button type="button" class="primary" :disabled="busy" @click="review(booking, 'APPROVE')">通过</button>
                <button type="button" :disabled="busy" @click="review(booking, 'REJECT')">驳回</button>
              </template>
            </td>
          </tr>
          <tr v-if="!bookings.length"><td colspan="6" class="muted">暂无预约记录</td></tr>
        </tbody>
      </table>
      </div>
      <div class="actions">
        <button type="button" :disabled="busy || bookingPage <= 1" @click="bookingPage--; run(async () => {})">上一页</button>
        <span>第 {{ bookingPage }} 页，共 {{ bookingTotal }} 条</span>
        <button type="button" :disabled="busy || bookingPage * size >= bookingTotal" @click="bookingPage++; run(async () => {})">下一页</button>
      </div>
    </section>
  </AppLayout>
</template>
