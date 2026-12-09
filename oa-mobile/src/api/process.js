import { get, post, put } from '@/utils/request'

/**
 * 流程审批接口（oa-cloud-process）
 * 后端：ProcessController @RequestMapping("/api/process")
 * 与 PC 端 oa-web-frontend/src/api/process.js 保持同一套 URL 约定。
 */

// ===== 列表与统计 =====
export const myTodoApi = (params) => get('/api/process/myTodo', params)
export const myStartedApi = (params) => get('/api/process/myStarted', params)
export const approvedApi = (params) => get('/api/process/approved', params)
export const processStatisticsApi = (userId) =>
  get('/api/process/statistics', { userId }, { silent: true })

// ===== 抄送我的 =====
export const ccMineApi = (params) => get('/api/process/cc/mine', params)
export const ccUnreadApi = () => get('/api/process/cc/unread', {}, { silent: true })
export const ccReadApi = (ccId) => put(`/api/process/cc/${ccId}/read`)
export const ccReadAllApi = () => put('/api/process/cc/read-all')

// ===== 详情与审批 =====
export const processDetailApi = (processId, userId) =>
  get(`/api/process/${processId}`, { userId })
export const processFlowApi = (processId) => get(`/api/process/${processId}/flow`)
export const reviewApi = (processId, data) => post(`/api/process/${processId}/review`, data)

// ===== 发起流程 =====
export const processTypesApi = () => get('/api/process/types')
// 通用创建：公文发文/收文、用品领用、工作汇报、会议预定都走这里，由 processType 分发
export const processCreateApi = (data) => post('/api/process', data)
export const holidayAddApi = (data) => post('/api/process/holiday', data)
export const bursementAddApi = (data) => post('/api/process/bursement', data)
export const evectionAddApi = (data) => post('/api/process/evection', data)
export const overtimeAddApi = (data) => post('/api/process/overtime', data)
export const regularAddApi = (data) => post('/api/process/regular', data)
export const resignAddApi = (data) => post('/api/process/resign', data)
export const attendancePatchCreateApi = (data) => post('/api/process/attendance-patch', data)
export const attendancePatchContextApi = (date) =>
  get('/api/process/attendance-patch/context', { date })

// ===== 流程动作 =====
export const recallApi = (id, userId) =>
  post(`/api/process/${id}/recall?userId=${userId}`, null)
export const urgeApi = (id, content) => post(`/api/process/${id}/urge`, { content })
export const transferApi = (id, toUserId, remark) =>
  post(`/api/process/${id}/transfer`, { toUserId, remark })

// ===== AI 智能填单 =====
export const aiFormFillApi = (data) => post('/api/ai/form/fill', data)
export const aiFormTypesApi = () => get('/api/ai/form/types')
export const aiFormPrecheckApi = (data) => post('/api/ai/form/precheck', data)
