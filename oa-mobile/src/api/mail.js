import { get, post, del } from '@/utils/request'

/** 邮件（oa-cloud-mail，前缀 /api/mail） */
export const mailInboxApi = (userId, params) => get('/api/mail/inbox', { userId, ...(params || {}) })
export const mailSentApi = (userId, params) => get('/api/mail/sent', { userId, ...(params || {}) })
export const mailStarredApi = (userId, params) => get('/api/mail/starred', { userId, ...(params || {}) })
export const mailDetailApi = (id, userId) => get(`/api/mail/${id}`, { userId })
export const mailSendApi = (data) => post('/api/mail/send', data)
export const mailDeleteApi = (id, userId) => del(`/api/mail/${id}`, { userId })
export const mailReadApi = (pkId) => post(`/api/mail/reciver/${pkId}/read`)
export const mailStarApi = (pkId, starred) =>
  post(`/api/mail/star?pkId=${pkId}&starred=${starred}`)
