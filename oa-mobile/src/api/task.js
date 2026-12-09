import { get, put } from '@/utils/request'

/** 任务（oa-cloud-task，前缀 /api/task） */
export const myReceivedApi = (userId, tab) => get('/api/task/myReceived', { userId, tab })
export const myPublishedApi = (userId) => get('/api/task/myPublished', { userId })
export const receivedTabCountsApi = (userId) =>
  get('/api/task/myReceived/tabCounts', { userId }, { silent: true })
export const taskDetailApi = (id) => get(`/api/task/${id}`)
export const updateTaskStatusApi = (id, statusId, userId) =>
  put(`/api/task/${id}/status?statusId=${statusId}&userId=${userId}`)
