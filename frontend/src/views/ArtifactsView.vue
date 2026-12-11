<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import AppLayout from '../components/AppLayout.vue'
import PageHeading from '../components/PageHeading.vue'
import { apiErrorMessage } from '../api/http'
import { getProject } from '../api/research'
import {
  createArtifact, deleteArtifact, downloadArtifactAttachment, getArtifact, listArtifacts,
  removeArtifactAttachment, reviewArtifact, submitArtifact, updateArtifact, uploadArtifactAttachment,
  type ArtifactDetail, type ArtifactInfo, type ArtifactMaterial, type ArtifactStatus, type ArtifactType,
} from '../api/artifacts'
import { authState, hasPermission } from '../stores/auth'
import { formatDateTime } from '../utils/labels'

const typeLabels: Record<ArtifactType, string> = {
  EXPERIMENT_REPORT: '实验报告',
  CODE_LINK: '代码链接',
  PAPER_METADATA: '论文元数据',
  DATASET_DESCRIPTION: '数据集说明',
}
const statusLabels: Record<ArtifactStatus, string> = {
  DRAFT: '草稿', SUBMITTED: '待审核', PUBLISHED: '已发布', RETURNED: '已退回',
}
const route = useRoute()
const projectId = computed(() => Number(route.params.id))
const projectName = ref('')
const canCreate = ref(false)
const records = ref<ArtifactInfo[]>([])
const detail = ref<ArtifactDetail | null>(null)
const editing = ref(false)
const updating = ref(false)
const busy = ref(false)
const loading = ref(false)
const error = ref('')
const note = ref('')
const filter = ref<ArtifactStatus | ''>('')
const page = ref(1)
const total = ref(0)
const size = 10
const form = reactive<ArtifactMaterial>({ title: '', type: 'EXPERIMENT_REPORT', description: '', sourceUrl: '' })

async function load() {
  const id = projectId.value
  loading.value = true
  try {
    const result = await listArtifacts(id, page.value, size, filter.value || undefined)
    if (id !== projectId.value) return
    if (!result.items.length && page.value > 1) {
      page.value = Math.max(1, Math.ceil(result.total / size))
      await load()
      return
    }
    records.value = result.items
    total.value = result.total
  } finally {
    loading.value = false
  }
}

async function act(action: () => Promise<unknown>) {
  busy.value = true
  error.value = ''
  try {
    await action()
  } catch (err) {
    error.value = apiErrorMessage(err)
  } finally {
    busy.value = false
  }
}

async function open(id: number) {
  const result = await getArtifact(id)
  if (result.artifact.projectId !== projectId.value) return
  detail.value = result
  editing.value = false
  note.value = ''
}

watch(projectId, () => {
  const id = projectId.value
  records.value = []
  detail.value = null
  editing.value = false
  canCreate.value = false
  projectName.value = ''
  page.value = 1
  void act(async () => {
    await load()
    if (!hasPermission('project:read')) return
    const context = await getProject(id)
    if (id !== projectId.value) return
    projectName.value = context.project.name
    canCreate.value = hasPermission('artifact:create') && context.project.status === 'ACTIVE'
      && context.members.some((member) => member.userId === authState.user?.id && member.active)
  })
}, { immediate: true })

function changePage(next: number) {
  page.value = next
  return act(load)
}

function startEdit(record?: ArtifactInfo) {
  Object.assign(form, {
    title: record?.title ?? '', type: record?.type ?? 'EXPERIMENT_REPORT',
    description: record?.description ?? '', sourceUrl: record?.sourceUrl ?? '',
  })
  if (!record) detail.value = null
  updating.value = Boolean(record)
  editing.value = true
}

function save() {
  return act(async () => {
    if (updating.value && detail.value) {
      const { id, version } = detail.value.artifact
      await updateArtifact(id, form, version)
      await open(id)
    } else {
      const created = await createArtifact(projectId.value, form)
      await open(created.id)
    }
    await load()
  })
}

function submit() {
  const artifact = detail.value?.artifact
  if (!artifact) return
  return act(async () => {
    await submitArtifact(artifact.id, artifact.version)
    await open(artifact.id)
    await load()
  })
}

function review(decision: 'APPROVE' | 'RETURN') {
  const artifact = detail.value?.artifact
  if (!artifact) return
  return act(async () => {
    await reviewArtifact(artifact.id, artifact.version, decision, note.value.trim())
    if (decision === 'APPROVE') await open(artifact.id)
    else detail.value = null
    await load()
  })
}

function remove() {
  const artifact = detail.value?.artifact
  if (!artifact || !window.confirm(`删除成果「${artifact.title}」及它的附件？`)) return
  return act(async () => {
    await deleteArtifact(artifact.id, artifact.version)
    detail.value = null
    await load()
  })
}

function addFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  const id = detail.value?.artifact.id
  if (!file || !id) return
  if (file.size < 1 || file.size > 20 * 1024 * 1024) {
    error.value = '附件大小必须在 1 字节到 20 MB 之间'
    return
  }
  return act(async () => {
    try {
      await uploadArtifactAttachment(id, file)
    } catch (failure) {
      await open(id).catch(() => {})
      throw failure
    }
    await open(id)
    await load()
  })
}

function removeFile(attachmentId: number) {
  const id = detail.value?.artifact.id
  if (!id || !window.confirm('移除此附件？')) return
  return act(async () => {
    await removeArtifactAttachment(attachmentId)
    await open(id)
    await load()
  })
}
</script>

<template>
  <AppLayout>
    <PageHeading title="科研成果" :description="projectName">
      <template #context>
        <RouterLink :to="'/projects/' + projectId" class="page-context">← 返回项目</RouterLink>
      </template>
      <template #actions>
        <button v-if="canCreate" type="button" class="primary" :disabled="busy" @click="startEdit()">登记成果</button>
      </template>
    </PageHeading>

    <p v-if="error" class="error" role="alert">{{ error }}</p>

    <section v-if="editing" class="card editor-panel" aria-labelledby="artifact-edit">
      <h2 id="artifact-edit">{{ updating ? '编辑成果' : '登记成果' }}</h2>
      <form @submit.prevent="save">
        <div class="grid-2">
          <label class="field">标题
            <input v-model.trim="form.title" required maxlength="150">
          </label>
          <label class="field">类型
            <select v-model="form.type">
              <option v-for="(label, type) in typeLabels" :key="type" :value="type">{{ label }}</option>
            </select>
          </label>
        </div>
        <label class="field">摘要
          <textarea v-model="form.description" rows="4" maxlength="4000" />
        </label>
        <label class="field">来源链接
          <input v-model.trim="form.sourceUrl" type="url" maxlength="2048" placeholder="https://">
        </label>
        <div class="actions">
          <button type="submit" class="primary" :disabled="busy">保存</button>
          <button type="button" :disabled="busy" @click="editing = false">取消</button>
        </div>
      </form>
    </section>

    <section v-else-if="detail" class="card record-panel" aria-labelledby="artifact-detail">
      <h2 id="artifact-detail">{{ detail.artifact.title }}</h2>
      <p class="muted">{{ typeLabels[detail.artifact.type] }} · {{ statusLabels[detail.artifact.status] }}</p>
      <p v-if="detail.artifact.description" class="artifact-description">{{ detail.artifact.description }}</p>
      <p v-if="detail.artifact.sourceUrl">
        <a :href="detail.artifact.sourceUrl" target="_blank" rel="noopener noreferrer">打开来源链接</a>
      </p>
      <p v-if="detail.artifact.reviewNote" class="notice">审核意见　{{ detail.artifact.reviewNote }}</p>
      <h3>附件</h3>
      <p v-if="!detail.attachments.length" class="muted">暂无附件</p>
      <ul v-else>
        <li v-for="attachment in detail.attachments" :key="attachment.id">
          <button v-if="attachment.ready" type="button" :disabled="busy"
                  @click="act(() => downloadArtifactAttachment(attachment))">{{ attachment.fileName }}</button>
          <span v-else>{{ attachment.fileName }}（待上传）</span>
          <span class="muted">　{{ Math.ceil(attachment.sizeBytes / 1024) }} KB　</span>
          <button v-if="detail.canEdit && hasPermission('artifact:update')" type="button" :disabled="busy"
                  @click="removeFile(attachment.id)">{{ attachment.ready ? '移除' : '取消上传' }}</button>
        </li>
      </ul>
      <label v-if="detail.canEdit && hasPermission('artifact:update')" class="field">
        添加附件（PDF、PNG、JPEG，最大 20 MB）
        <input type="file" accept=".pdf,.png,.jpg,.jpeg" :disabled="busy" @change="addFile">
      </label>
      <label v-if="detail.canReview" class="field">审核意见（退回时必填）
        <textarea v-model="note" rows="3" maxlength="1000" />
      </label>
      <div class="actions">
        <button v-if="detail.canEdit && hasPermission('artifact:submit')" type="button" class="primary"
                :disabled="busy || detail.attachments.some((attachment) => !attachment.ready)" @click="submit">
          提交审核
        </button>
        <button v-if="detail.canEdit && hasPermission('artifact:update')" type="button" :disabled="busy"
                @click="startEdit(detail.artifact)">编辑</button>
        <button v-if="detail.canEdit && detail.artifact.status === 'DRAFT' && hasPermission('artifact:delete')"
                type="button" :disabled="busy" @click="remove">删除草稿</button>
        <template v-if="detail.canReview">
          <button type="button" class="primary" :disabled="busy" @click="review('APPROVE')">审核并发布</button>
          <button type="button" :disabled="busy || !note.trim()" @click="review('RETURN')">退回修改</button>
        </template>
        <button type="button" :disabled="busy" @click="detail = null">关闭详情</button>
      </div>
    </section>

    <section class="card record-panel" aria-labelledby="artifact-list">
      <h2 id="artifact-list">成果列表</h2>
      <label class="field">按状态筛选
        <select v-model="filter" :disabled="busy" @change="changePage(1)">
          <option value="">全部状态</option>
          <option v-for="(label, status) in statusLabels" :key="status" :value="status">{{ label }}</option>
        </select>
      </label>
      <p v-if="loading" role="status" class="muted">正在加载成果</p>
      <p v-else-if="!records.length" class="muted">暂无可查看的成果</p>
      <div v-else class="table-scroll">
        <table class="record-table">
          <thead><tr><th scope="col">标题</th><th scope="col">类型</th><th scope="col">状态</th><th scope="col">更新时间</th></tr></thead>
          <tbody>
            <tr v-for="record in records" :key="record.id">
              <td class="record-title">
                <button type="button" :disabled="busy" @click="act(() => open(record.id))">{{ record.title }}</button>
              </td>
              <td data-label="类型">{{ typeLabels[record.type] }}</td>
              <td data-label="状态">{{ statusLabels[record.status] }}</td>
              <td data-label="更新时间">{{ formatDateTime(record.updatedAt) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-if="total > size" class="actions">
        <button type="button" :disabled="busy || page === 1" @click="changePage(page - 1)">上一页</button>
        <span class="muted">第 {{ page }} 页，共 {{ total }} 条</span>
        <button type="button" :disabled="busy || page * size >= total" @click="changePage(page + 1)">下一页</button>
      </div>
    </section>
  </AppLayout>
</template>

<style scoped>
.artifact-description { white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
