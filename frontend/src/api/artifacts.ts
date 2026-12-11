import { isAxiosError } from 'axios'
import http from './http'
import type { ApiResponse, PageResult } from '../types'

export type ArtifactType = 'EXPERIMENT_REPORT' | 'CODE_LINK' | 'PAPER_METADATA' | 'DATASET_DESCRIPTION'
export type ArtifactStatus = 'DRAFT' | 'SUBMITTED' | 'PUBLISHED' | 'RETURNED'

export interface ArtifactMaterial {
  title: string
  type: ArtifactType
  description?: string
  sourceUrl?: string
}

export interface ArtifactInfo extends ArtifactMaterial {
  id: number
  projectId: number
  authorId: number
  status: ArtifactStatus
  reviewNote?: string
  updatedAt: string
  version: number
}

export interface ArtifactAttachment {
  id: number
  fileName: string
  sizeBytes: number
  contentType: string
  ready: boolean
  uploadedAt?: string
}

export interface ArtifactDetail {
  artifact: ArtifactInfo
  attachments: ArtifactAttachment[]
  canEdit: boolean
  canReview: boolean
}

export async function listArtifacts(projectId: number, page: number, size: number, status?: ArtifactStatus) {
  const response = await http.get<ApiResponse<PageResult<ArtifactInfo>>>(`/projects/${projectId}/artifacts`, {
    params: { page, size, status },
  })
  return response.data.data
}

export async function getArtifact(id: number) {
  const response = await http.get<ApiResponse<ArtifactDetail>>(`/artifacts/${id}`)
  return response.data.data
}

export async function createArtifact(projectId: number, material: ArtifactMaterial) {
  const response = await http.post<ApiResponse<ArtifactInfo>>(`/projects/${projectId}/artifacts`, material)
  return response.data.data
}

export function updateArtifact(id: number, material: ArtifactMaterial, version: number) {
  return http.patch(`/artifacts/${id}`, { material, version })
}

export function deleteArtifact(id: number, version: number) {
  return http.delete(`/artifacts/${id}`, { params: { version } })
}

export function submitArtifact(id: number, version: number) {
  return http.post(`/artifacts/${id}/submit`, { version })
}

export function reviewArtifact(id: number, version: number, decision: 'APPROVE' | 'RETURN', note: string) {
  return http.post(`/artifacts/${id}/review`, { version, decision, note })
}

export async function uploadArtifactAttachment(artifactId: number, file: File) {
  const response = await http.post<ApiResponse<ArtifactAttachment>>('/attachments', {
    artifactId, fileName: file.name, sizeBytes: file.size,
  })
  const data = new FormData()
  data.append('file', file)
  await http.put(`/attachments/${response.data.data.id}/content`, data, { timeout: 60000 })
}

export function removeArtifactAttachment(id: number) {
  return http.delete(`/attachments/${id}`)
}

export async function downloadArtifactAttachment(attachment: ArtifactAttachment) {
  let content: Blob
  try {
    const response = await http.get<Blob>(`/attachments/${attachment.id}/content`, {
      responseType: 'blob', timeout: 60000,
    })
    content = response.data
  } catch (error) {
    if (isAxiosError(error) && error.response?.data instanceof Blob
      && error.response.data.type.includes('application/json')) {
      const body = await error.response.data.text()
      try {
        error.response.data = JSON.parse(body)
      } catch {
        // The shared error handler can fall back to the response's status.
      }
    }
    throw error
  }
  const url = URL.createObjectURL(content)
  const link = document.createElement('a')
  link.href = url
  link.download = attachment.fileName
  document.body.append(link)
  link.click()
  link.remove()
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}
