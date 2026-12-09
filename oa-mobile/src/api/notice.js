import { get, put } from '@/utils/request'

/** 通知公告（oa-cloud-system，前缀 /api/notice） */
export const noticePageApi = (params) => get('/api/notice/page', params)
export const noticeDetailApi = (id, userId) => get(`/api/notice/${id}`, { userId })
export const noticeUnreadCountApi = (userId) =>
  get('/api/notice/unreadCount', { userId }, { silent: true })
export const noticeMarkReadApi = (id, userId) =>
  put(`/api/notice/${id}/read?userId=${userId}`)
export const noticeReadAllApi = (userId) =>
  put('/api/notice/readAll', null, { params: { userId } })
