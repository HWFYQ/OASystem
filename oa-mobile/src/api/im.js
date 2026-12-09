import { get, post } from '@/utils/request'

/** 即时通讯（oa-cloud-im，前缀 /api/im） */
export const imConversationsApi = () => get('/api/im/conversations')
export const imMessagesApi = (conversationId, params) =>
  get(`/api/im/conversation/${conversationId}/messages`, params)
export const imSendMessageApi = (data) => post('/api/im/message/send', data)
export const imMarkReadApi = (conversationId) => post(`/api/im/conversation/${conversationId}/read`)
export const imCreatePrivateApi = (targetUserId) =>
  post('/api/im/conversation/private', { targetUserId })
export const imMembersApi = (conversationId) => get(`/api/im/conversation/${conversationId}/members`)
