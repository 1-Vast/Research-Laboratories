import http from './http'
import type {
  ApiResponse,
  ResourceInfo,
  ResourceCategory,
  BookingInfo,
  BookingStatus,
  LabInfo,
  PageResult,
  ProjectDetailInfo,
  ProjectInfo,
  ProjectMemberInfo,
  ProjectPermissionInfo,
  ProjectReviewInfo,
  ProjectStatus,
  ReportInfo,
  ReportStatus,
  ReviewDecision,
  TaskInfo,
  TaskStatus,
  TaskAttachmentInfo,
  TaskSubmissionInfo,
} from '../types'

// ---------------------------------------------------------------- 实验室

export async function listMyLabs(): Promise<LabInfo[]> {
  const { data } = await http.get<ApiResponse<LabInfo[]>>('/labs')
  return data.data
}

// ---------------------------------------------------------------- 项目

export async function listProjects(params: {
  labId?: number
  status?: ProjectStatus
  keyword?: string
  sort?: string
  page: number
  size: number
}): Promise<PageResult<ProjectInfo>> {
  const { data } = await http.get<ApiResponse<PageResult<ProjectInfo>>>('/projects', { params })
  return data.data
}

export async function getProject(id: number): Promise<ProjectDetailInfo> {
  const { data } = await http.get<ApiResponse<ProjectDetailInfo>>(`/projects/${id}`)
  return data.data
}

export async function createProject(payload: {
  labId: number
  name: string
  objective?: string
  plannedStart?: string
  plannedEnd?: string
}): Promise<ProjectInfo> {
  const { data } = await http.post<ApiResponse<ProjectInfo>>('/projects', payload)
  return data.data
}

export async function updateProject(
  id: number,
  payload: {
    name: string
    objective?: string
    plannedStart?: string
    plannedEnd?: string
    version: number
  },
): Promise<ProjectInfo> {
  const { data } = await http.put<ApiResponse<ProjectInfo>>(`/projects/${id}`, payload)
  return data.data
}

export async function deleteProject(id: number): Promise<void> {
  await http.delete(`/projects/${id}`)
}

export async function submitProject(id: number, version: number): Promise<ProjectInfo> {
  const { data } = await http.post<ApiResponse<ProjectInfo>>(`/projects/${id}/submit`, { version })
  return data.data
}

export async function reviewProject(
  id: number,
  payload: { decision: ReviewDecision; reason?: string; version: number },
): Promise<ProjectInfo> {
  const action = payload.decision === 'APPROVE' ? 'approve' : 'reject'
  const { data } = await http.post<ApiResponse<ProjectInfo>>(`/projects/${id}/${action}`, payload)
  return data.data
}

export async function reopenProject(id: number, version: number): Promise<ProjectInfo> {
  const { data } = await http.post<ApiResponse<ProjectInfo>>(`/projects/${id}/reopen`, { version })
  return data.data
}

export async function requestCloseProject(
  id: number,
  payload: { closeNote: string; version: number },
): Promise<ProjectInfo> {
  const { data } = await http.post<ApiResponse<ProjectInfo>>(`/projects/${id}/close-request`, payload)
  return data.data
}

export async function reviewProjectClose(
  id: number,
  payload: { decision: ReviewDecision; reason?: string; version: number },
): Promise<ProjectInfo> {
  const action = payload.decision === 'APPROVE' ? 'close-approve' : 'close-reject'
  const { data } = await http.post<ApiResponse<ProjectInfo>>(`/projects/${id}/${action}`, payload)
  return data.data
}

export async function listProjectMembers(id: number): Promise<ProjectMemberInfo[]> {
  const { data } = await http.get<ApiResponse<ProjectMemberInfo[]>>(`/projects/${id}/members`)
  return data.data
}

export async function addProjectMember(
  id: number,
  payload: { userId: number; memberType?: 'LEADER' | 'MEMBER' },
): Promise<ProjectMemberInfo> {
  const { data } = await http.post<ApiResponse<ProjectMemberInfo>>(`/projects/${id}/members`, payload)
  return data.data
}

export async function removeProjectMember(id: number, userId: number): Promise<void> {
  await http.delete(`/projects/${id}/members/${userId}`)
}

export async function listProjectReviews(id: number): Promise<ProjectReviewInfo[]> {
  const { data } = await http.get<ApiResponse<ProjectReviewInfo[]>>(`/projects/${id}/reviews`)
  return data.data
}

export async function getProjectPermissions(id: number): Promise<ProjectPermissionInfo> {
  const { data } = await http.get<ApiResponse<ProjectPermissionInfo>>(`/projects/${id}/permissions`)
  return data.data
}

// ---------------------------------------------------------------- 任务

export async function listProjectTasks(
  projectId: number,
  params: { status?: TaskStatus; assigneeId?: number; keyword?: string; page: number; size: number },
): Promise<PageResult<TaskInfo>> {
  const { data } = await http.get<ApiResponse<PageResult<TaskInfo>>>(`/projects/${projectId}/tasks`, { params })
  return data.data
}

export async function listMyTasks(params: {
  status?: TaskStatus
  page: number
  size: number
}): Promise<PageResult<TaskInfo>> {
  const { data } = await http.get<ApiResponse<PageResult<TaskInfo>>>('/tasks/mine', { params })
  return data.data
}

export async function createTask(
  projectId: number,
  payload: { assigneeId: number; title: string; description?: string; priority?: string; dueAt?: string },
): Promise<TaskInfo> {
  const { data } = await http.post<ApiResponse<TaskInfo>>(`/projects/${projectId}/tasks`, payload)
  return data.data
}

export async function startTask(id: number, version: number): Promise<TaskInfo> {
  const { data } = await http.post<ApiResponse<TaskInfo>>(`/tasks/${id}/start`, { version })
  return data.data
}

export async function submitTask(
  id: number,
  payload: { content?: string; version: number; attachmentIds?: string[] },
): Promise<TaskInfo> {
  const { data } = await http.post<ApiResponse<TaskInfo>>(`/tasks/${id}/submit`, payload)
  return data.data
}

export async function reviewTask(
  id: number,
  payload: { decision: ReviewDecision; note?: string; version: number },
): Promise<TaskInfo> {
  const { data } = await http.post<ApiResponse<TaskInfo>>(`/tasks/${id}/review`, payload)
  return data.data
}

export async function cancelTask(id: number, payload: { reason: string; version: number }): Promise<TaskInfo> {
  const { data } = await http.post<ApiResponse<TaskInfo>>(`/tasks/${id}/cancel`, payload)
  return data.data
}

export async function listTaskSubmissions(id: number): Promise<TaskSubmissionInfo[]> {
  const { data } = await http.get<ApiResponse<TaskSubmissionInfo[]>>(`/tasks/${id}/submissions`)
  return data.data
}

export async function listStagedTaskAttachments(id: number): Promise<TaskAttachmentInfo[]> {
  const { data } = await http.get<ApiResponse<TaskAttachmentInfo[]>>(`/tasks/${id}/attachments/staged`)
  return data.data
}

export async function stageTaskAttachment(id: number, file: File): Promise<TaskAttachmentInfo> {
  const body = new FormData()
  body.append('file', file)
  const { data } = await http.post<ApiResponse<TaskAttachmentInfo>>(`/tasks/${id}/attachments`, body, {
    timeout: 60_000,
  })
  return data.data
}

export async function discardTaskAttachment(id: number, attachmentId: string): Promise<void> {
  await http.delete(`/tasks/${id}/attachments/${attachmentId}`)
}

export async function downloadTaskAttachment(id: number, attachment: TaskAttachmentInfo): Promise<void> {
  const { data } = await http.get<Blob>(`/tasks/${id}/attachments/${attachment.id}/content`, { responseType: 'blob' })
  const url = URL.createObjectURL(data)
  const link = document.createElement('a')
  link.href = url
  link.download = attachment.fileName
  link.click()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}

// ---------------------------------------------------------------- 周报

type ReportPage = PageResult<ReportInfo> & { archived: boolean; reviewableIds: number[] }

export async function listReports(
  projectId: number,
  params: { authorId?: number; status?: ReportStatus; weekStart?: string; page: number; size: number },
): Promise<ReportPage> {
  const { data } = await http.get<ApiResponse<ReportPage>>(`/projects/${projectId}/reports`, {
    params,
  })
  return data.data
}

export async function getReport(id: number): Promise<ReportInfo> {
  const { data } = await http.get<ApiResponse<ReportInfo>>(`/reports/${id}`)
  return data.data
}

export async function createReport(
  projectId: number,
  payload: {
    weekStart: string
    work?: string
    blockers?: string
    nextPlan?: string
    taskIds?: number[]
  },
): Promise<ReportInfo> {
  const { data } = await http.post<ApiResponse<ReportInfo>>(`/projects/${projectId}/reports`, payload)
  return data.data
}

export async function updateReport(
  id: number,
  payload: { work?: string; blockers?: string; nextPlan?: string; taskIds?: number[]; version: number },
): Promise<ReportInfo> {
  const { data } = await http.put<ApiResponse<ReportInfo>>(`/reports/${id}`, payload)
  return data.data
}

export async function submitReport(id: number, version: number): Promise<ReportInfo> {
  const { data } = await http.post<ApiResponse<ReportInfo>>(`/reports/${id}/submit`, { version })
  return data.data
}

export async function reviewReport(
  id: number,
  payload: { decision: ReviewDecision; note?: string; version: number },
): Promise<ReportInfo> {
  const { data } = await http.post<ApiResponse<ReportInfo>>(`/reports/${id}/review`, payload)
  return data.data
}

export async function deleteReport(id: number): Promise<void> {
  await http.delete(`/reports/${id}`)
}

// ---------------------------------------------------------------- 资源与预约

export async function listResources(params: { labId?: number; page: number; size: number }): Promise<PageResult<ResourceInfo>> {
  const { data } = await http.get<ApiResponse<PageResult<ResourceInfo>>>('/resources', { params })
  return data.data
}

export async function getResource(id: number): Promise<ResourceInfo> {
  const { data } = await http.get<ApiResponse<ResourceInfo>>(`/resources/${id}`)
  return data.data
}

export async function createResource(payload: { labId: number; name: string; category: ResourceCategory; description?: string }): Promise<ResourceInfo> {
  const { data } = await http.post<ApiResponse<ResourceInfo>>('/resources', payload)
  return data.data
}

export async function updateResource(id: number, payload: { name: string; category: ResourceCategory; description?: string; version: number }): Promise<ResourceInfo> {
  const { data } = await http.put<ApiResponse<ResourceInfo>>(`/resources/${id}`, payload)
  return data.data
}

export async function setResourceEnabled(id: number, enabled: boolean, version: number): Promise<ResourceInfo> {
  const { data } = await http.patch<ApiResponse<ResourceInfo>>(`/resources/${id}/enabled`, { enabled, version })
  return data.data
}

export async function listBookings(params: { sort?: string; labId?: number; status?: BookingStatus; page: number; size: number }): Promise<PageResult<BookingInfo>> {
  const { data } = await http.get<ApiResponse<PageResult<BookingInfo>>>('/bookings', { params })
  return data.data
}

export async function createBooking(payload: { resourceId: number; startAt: string; endAt: string; purpose?: string }): Promise<BookingInfo> {
  const { data } = await http.post<ApiResponse<BookingInfo>>('/bookings', payload)
  return data.data
}

export async function reviewBooking(id: number, payload: { decision: ReviewDecision; reason?: string; version: number }): Promise<BookingInfo> {
  const { data } = await http.post<ApiResponse<BookingInfo>>(`/bookings/${id}/review`, payload)
  return data.data
}

export async function cancelBooking(id: number, version: number): Promise<BookingInfo> {
  const { data } = await http.post<ApiResponse<BookingInfo>>(`/bookings/${id}/cancel`, { version })
  return data.data
}
