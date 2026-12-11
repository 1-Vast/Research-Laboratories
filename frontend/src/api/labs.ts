import http from './http'
import type { ApiResponse, LabDetails, LabInfo, LabMemberInfo } from '../types'

export async function listManagedLabs(): Promise<LabInfo[]> {
  const { data } = await http.get<ApiResponse<LabInfo[]>>('/labs/managed')
  return data.data
}

export async function listAdministrationLabs(): Promise<LabDetails[]> {
  const { data } = await http.get<ApiResponse<LabDetails[]>>('/labs/administration')
  return data.data
}

export async function getLab(id: number): Promise<LabDetails> {
  const { data } = await http.get<ApiResponse<LabDetails>>(`/labs/${id}`)
  return data.data
}

export async function createLab(form: { code: string; name: string; description?: string }): Promise<LabDetails> {
  const { data } = await http.post<ApiResponse<LabDetails>>('/labs', form)
  return data.data
}

export async function listLabMembers(labId: number): Promise<LabMemberInfo[]> {
  const { data } = await http.get<ApiResponse<LabMemberInfo[]>>(`/labs/${labId}/members`)
  return data.data
}

export async function listLabPis(labId: number): Promise<LabMemberInfo[]> {
  const { data } = await http.get<ApiResponse<LabMemberInfo[]>>(`/labs/${labId}/pis`)
  return data.data
}

async function findCandidate(labId: number, username: string, forAppointment: boolean): Promise<number> {
  const { data } = await http.get<ApiResponse<number>>(`/labs/${labId}/member-candidates`, {
    params: { username, forAppointment },
  })
  return data.data
}

export async function appointLabPi(labId: number, username: string): Promise<void> {
  const userId = await findCandidate(labId, username, true)
  await http.patch(`/labs/${labId}/pi`, { userId })
}

export async function revokeLabPi(labId: number, userId: number): Promise<void> {
  await http.delete(`/labs/${labId}/pi/${userId}`)
}

export async function addLabMember(labId: number, username: string): Promise<void> {
  const userId = await findCandidate(labId, username, false)
  await http.put(`/labs/${labId}/members/${userId}`)
}

export async function removeLabMember(labId: number, userId: number): Promise<void> {
  await http.delete(`/labs/${labId}/members/${userId}`)
}
