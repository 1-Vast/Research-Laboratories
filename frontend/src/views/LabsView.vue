<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import AppLayout from '../components/AppLayout.vue'
import PageHeading from '../components/PageHeading.vue'
import { apiErrorMessage } from '../api/http'
import {
  addLabMember,
  appointLabPi,
  createLab,
  getLab,
  listAdministrationLabs,
  listLabMembers,
  listLabPis,
  listManagedLabs,
  removeLabMember,
  revokeLabPi,
} from '../api/labs'
import { listMyLabs } from '../api/research'
import { hasPermission } from '../stores/auth'
import type { LabDetails, LabInfo, LabMemberInfo } from '../types'

const canCreate = computed(() => hasPermission('lab:create'))
const canAppoint = computed(() => hasPermission('lab:appoint'))
const canRead = computed(() => hasPermission('lab:read'))
const canManage = computed(() => hasPermission('lab:member:manage'))

const adminLabs = ref<LabDetails[]>([])
const ownLabs = ref<LabInfo[]>([])
const managedLabs = ref<LabInfo[]>([])
const availableLabs = computed(() => {
  const labs = new Map<number, LabInfo>()
  for (const lab of [...ownLabs.value, ...managedLabs.value, ...adminLabs.value]) {
    labs.set(lab.id, lab)
  }
  return [...labs.values()].sort((left, right) => left.code.localeCompare(right.code))
})

const selectedId = ref<number | null>(null)
const selectedLab = computed(() => availableLabs.value.find((lab) => lab.id === selectedId.value))
const selectedIsManaged = computed(() => managedLabs.value.some((lab) => lab.id === selectedId.value))
const details = ref<LabDetails | null>(null)
const members = ref<LabMemberInfo[]>([])
const pis = ref<LabMemberInfo[]>([])
const detailVersion = ref(0)
const loading = ref(true)
const loadingDetail = ref(false)
const busy = ref(false)
const error = ref('')
const detailError = ref('')
const statusMessage = ref('')
const createForm = reactive({ code: '', name: '', description: '' })
const piUsername = ref('')
const memberUsername = ref('')

async function loadDirectory(preferredId = selectedId.value) {
  loading.value = true
  try {
    const [admin, own, managed] = await Promise.all([
      canCreate.value || canAppoint.value ? listAdministrationLabs() : [],
      canRead.value ? listMyLabs() : [],
      canManage.value ? listManagedLabs() : [],
    ])
    adminLabs.value = admin
    ownLabs.value = own
    managedLabs.value = managed
    selectedId.value = availableLabs.value.some((lab) => lab.id === preferredId)
      ? preferredId
      : availableLabs.value[0]?.id ?? null
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  try {
    await loadDirectory()
  } catch (err) {
    error.value = apiErrorMessage(err)
  }
})

watch(selectedId, () => {
  piUsername.value = ''
  memberUsername.value = ''
})

watch([selectedId, detailVersion], async ([id], _previous, onCleanup) => {
  let current = true
  onCleanup(() => { current = false })
  details.value = adminLabs.value.find((lab) => lab.id === id) ?? null
  members.value = []
  pis.value = []
  detailError.value = ''
  loadingDetail.value = id !== null
  if (id === null) return
  try {
    const [detail, roster, appointments] = await Promise.all([
      ownLabs.value.some((lab) => lab.id === id) && !details.value ? getLab(id) : details.value,
      selectedIsManaged.value ? listLabMembers(id) : [],
      canAppoint.value ? listLabPis(id) : [],
    ])
    if (!current) return
    details.value = detail
    members.value = roster
    pis.value = appointments
  } catch (err) {
    if (current) detailError.value = apiErrorMessage(err)
  } finally {
    if (current) loadingDetail.value = false
  }
})

async function mutate(action: () => Promise<void>, message: string) {
  busy.value = true
  error.value = ''
  statusMessage.value = ''
  try {
    await action()
    statusMessage.value = message
  } catch (err) {
    error.value = apiErrorMessage(err)
  } finally {
    busy.value = false
  }
}

async function submitCreate() {
  await mutate(async () => {
    const lab = await createLab({
      code: createForm.code.trim(),
      name: createForm.name.trim(),
      description: createForm.description.trim() || undefined,
    })
    Object.assign(createForm, { code: '', name: '', description: '' })
    await loadDirectory(lab.id)
  }, '实验室已创建')
}

async function submitPi(labId: number) {
  await mutate(async () => {
    await appointLabPi(labId, piUsername.value.trim())
    piUsername.value = ''
    detailVersion.value++
  }, 'PI 已任命')
}

async function revokePi(labId: number, pi: LabMemberInfo) {
  const warning = pis.value.length === 1 ? ' 撤销后，该实验室将暂时没有 PI，待审批事项需要人工协调。' : ''
  if (!window.confirm(`撤销「${pi.displayName || pi.username}」在本实验室的 PI 任命？该账号将保留普通成员资格和 PI 系统角色。${warning}`)) return
  await mutate(async () => {
    await revokeLabPi(labId, pi.userId)
    await loadDirectory(labId)
    detailVersion.value++
  }, 'PI 任命已撤销')
}

async function submitMember(labId: number) {
  await mutate(async () => {
    await addLabMember(labId, memberUsername.value.trim())
    memberUsername.value = ''
    detailVersion.value++
  }, '成员已加入')
}

async function removeMember(labId: number, member: LabMemberInfo) {
  if (!window.confirm(`移除实验室成员「${member.displayName || member.username}」？`)) return
  await mutate(async () => {
    await removeLabMember(labId, member.userId)
    detailVersion.value++
  }, '成员已移除')
}
</script>

<template>
  <AppLayout>
    <PageHeading title="实验室" />
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="statusMessage" class="muted" role="status">{{ statusMessage }}</p>

    <div class="stack">
      <section v-if="canCreate" class="card editor-panel">
        <h2>登记实验室</h2>
        <form class="inline-form" @submit.prevent="submitCreate">
          <label class="field">
            编码
            <input v-model="createForm.code" required maxlength="32" pattern="[A-Za-z0-9][A-Za-z0-9_\-]{0,31}" />
          </label>
          <label class="field">
            名称
            <input v-model="createForm.name" required maxlength="120" />
          </label>
          <label class="field">
            简介
            <input v-model="createForm.description" maxlength="1000" />
          </label>
          <button type="submit" :disabled="busy || loading">创建实验室</button>
        </form>
      </section>

      <section class="card">
        <p v-if="loading" class="muted" role="status">正在加载实验室…</p>
        <p v-else-if="availableLabs.length === 0" class="muted">暂无可访问的实验室</p>
        <template v-else>
          <div class="toolbar">
            <label for="lab-selector">实验室</label>
            <select id="lab-selector" v-model="selectedId" :disabled="busy">
              <option v-for="lab in availableLabs" :key="lab.id" :value="lab.id">
                {{ lab.code }} · {{ lab.name }}
              </option>
            </select>
          </div>
          <h2 v-if="selectedLab">{{ selectedLab.name }}</h2>
          <p v-if="details?.description">{{ details.description }}</p>
          <p v-if="detailError" class="error" role="alert">{{ detailError }}</p>
          <p v-if="loadingDetail" class="muted" role="status">正在加载实验室详情…</p>
        </template>
      </section>

      <section v-if="canAppoint && selectedLab" class="card">
        <h2>PI 任命</h2>
        <form class="inline-form" @submit.prevent="submitPi(selectedLab.id)">
          <label class="field">
            PI 用户名
            <input v-model="piUsername" required maxlength="64" autocomplete="off" />
          </label>
          <button type="submit" :disabled="busy || loadingDetail">任命 PI</button>
        </form>
        <p class="muted">候选账号需已分配 PI 系统角色。</p>
        <ul v-if="pis.length">
          <li v-for="pi in pis" :key="pi.userId">
            {{ pi.displayName || pi.username }}（{{ pi.username }}{{ pi.enabled ? '' : '，账号已停用' }}）
            <button type="button" :disabled="busy || loadingDetail" @click="revokePi(selectedLab.id, pi)">
              撤销任命
            </button>
          </li>
        </ul>
        <p v-else-if="!loadingDetail && !detailError" class="muted">暂无已任命的 PI。待审批事项需要人工协调。</p>
      </section>

      <section v-if="selectedIsManaged && selectedLab" class="card">
        <h2>实验室成员</h2>
        <form class="inline-form" @submit.prevent="submitMember(selectedLab.id)">
          <label class="field">
            成员用户名
            <input v-model="memberUsername" required maxlength="64" autocomplete="off" />
          </label>
          <button type="submit" :disabled="busy || loadingDetail">加入实验室</button>
        </form>
        <div v-if="members.length" class="table-scroll">
          <table>
            <thead>
              <tr><th scope="col">用户名</th><th scope="col">姓名</th><th scope="col">实验室身份</th><th scope="col">状态</th><th scope="col">操作</th></tr>
            </thead>
            <tbody>
              <tr v-for="member in members" :key="member.userId">
                <td>{{ member.username }}</td>
                <td>{{ member.displayName || '—' }}</td>
                <td>{{ member.memberType === 'PI' ? '实验室负责人' : '普通成员' }}</td>
                <td>{{ member.enabled ? '启用' : '停用' }}</td>
                <td>
                  <button
                    v-if="member.memberType === 'MEMBER'"
                    type="button"
                    :disabled="busy || loadingDetail"
                    @click="removeMember(selectedLab.id, member)"
                  >移除</button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else-if="!loadingDetail && !detailError" class="muted">暂无成员</p>
      </section>
    </div>
  </AppLayout>
</template>
