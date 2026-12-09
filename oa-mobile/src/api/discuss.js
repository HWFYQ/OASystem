import { get, post } from '@/utils/request'

/** 讨论区（oa-cloud-discuss） */
export const discussPageApi = (params) => get('/api/discuss/page', params)
export const discussDetailApi = (id, userId) => get(`/api/discuss/${id}`, { userId })
export const discussDictApi = (model) => get(`/api/discuss/dict/${model}`, {}, { silent: true })
export const discussAddApi = (data) => post('/api/discuss/create', data)
export const discussLoveApi = (id, userId) => post(`/api/discuss/${id}/love?userId=${userId}`)

/** 回复：JSON 形态 { discussId, replyContent, userId } */
export const replyListApi = (discussId, currentUserId) =>
  get('/api/reply/list', { discussId, currentUserId })
export const replyAddApi = (data) => post('/api/reply/json', data)

/** 投票：展示结构 + 提交 */
export const voteViewApi = (discussId, userId) =>
  get(`/api/vote/view/${discussId}`, { userId })
export const voteSubmitApi = (data) => post('/api/vote/submit/json', data)
