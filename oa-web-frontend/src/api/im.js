import { http } from '@/utils/request'

export const imConversationsApi = () => http.get('/api/im/conversations')
export const imUnreadSummaryApi = (config) => http.get('/api/im/unread-summary', undefined, config)
export const imCreatePrivateApi = (targetUserId) => http.post('/api/im/conversation/private', { targetUserId })
export const imCreateGroupApi = (data) => http.post('/api/im/conversation/group', data)
export const imMessagesApi = (conversationId, params) => http.get(`/api/im/conversation/${conversationId}/messages`, { params })
export const imSendMessageApi = (data) => http.post('/api/im/message/send', data)
export const imMarkReadApi = (conversationId) => http.post(`/api/im/conversation/${conversationId}/read`)
export const imMembersApi = (conversationId) => http.get(`/api/im/conversation/${conversationId}/members`)
export const imUpdateSettingApi = (conversationId, data) => http.put(`/api/im/conversation/${conversationId}/setting`, data)
export const imContactsApi = () => http.get('/api/im/contacts')
export const imDeptsApi = () => http.get('/api/im/depts')
export const imOnlineApi = (userId) => http.get(`/api/im/online/${userId}`)
export const imUploadApi = (formData) => http.post('/api/im/file/upload', formData, {
  headers: { 'Content-Type': 'multipart/form-data' }
})
