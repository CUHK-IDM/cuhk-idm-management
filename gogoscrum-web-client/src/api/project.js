import { get, post, put, del } from './http'

export const initialProjectFilter = (pageSize) => ({ keyword: null, orders: [], page: 1, pageSize: pageSize || 10 })

// 登录定位的结果只交给这一次导航的首屏。不写入本地缓存，也不复用于返回或刷新。
let pendingEntry
export async function withProjectEntry(userId, key, data, navigate) {
  const entry = { userId, key, data }
  pendingEntry = entry
  try {
    return await navigate()
  } finally {
    if (pendingEntry === entry) pendingEntry = null
  }
}
export function takeProjectEntry(userId, key) {
  if (!pendingEntry || pendingEntry.userId !== userId || pendingEntry.key !== key) return
  const { data } = pendingEntry
  pendingEntry = null
  return data
}

export const projectApi = {
  create: (project) => post('/api/projects', project),
  update: (projectId, project) => put(`/api/projects/${projectId}`, project),
  getById: (id, options) => get(`/api/projects/${id}`, options),
  search: (filter, options) => post('/api/projects/search', filter, options),
  delete: (id) => del(`/api/projects/${id}`),
  createInvitation: (invitation) => post(`/api/projects/${invitation.projectId}/invitations`, invitation),
  updateInvitation: (invitation) =>
    put(`/api/projects/${invitation.projectId}/invitations/${invitation.id}`, invitation),
  join: (invitationCode) => post(`/api/projects/invitations/${invitationCode}`),
  transferTo: (projectId, userId, quit) => put(`/api/projects/${projectId}/owner?userId=${userId}&quit=${quit}`),
  archive: (id) => post(`/api/projects/${id}/archive`),
  unarchive: (id) => del(`/api/projects/${id}/archive`),
  updateAvatar: (projectId, file) => put(`/api/projects/${projectId}/avatar`, file),
  deleteAvatar: (projectId) => del(`/api/projects/${projectId}/avatar`),
  getProjectVelocity: (projectId) => get(`/api/projects/${projectId}/velocity`),
  // Member related APIs
  createMember: (projectId, member) => post(`/api/projects/${projectId}/members`, member),
  deleteMember: (projectId, memberId) => del(`/api/projects/${projectId}/members/${memberId}`),
  quit: (projectId) => del(`/api/projects/${projectId}/members/myself`),
  setAsGuest: (projectId, memberId) => put(`/api/projects/${projectId}/members/${memberId}/guest`),
  setAsDeveloper: (projectId, memberId) => put(`/api/projects/${projectId}/members/${memberId}/developer`),

  getByProjectIdAndUserId: (projectId) => get(`/api/members/project/${projectId}`),

  findMembersByInvitation: (projectId, invitationId, page, pageSize) =>
    get(`/api/projects/${projectId}/members`, {
      params: {
        invitationId: invitationId,
        page: page,
        pageSize: pageSize
      }
    })
}
