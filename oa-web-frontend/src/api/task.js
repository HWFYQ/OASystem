import { http } from '@/utils/request'

/**
 * 任务服务 API
 * 后端 Controller @RequestMapping("/api/task")
 * —— 修正：移除错误的重复 /task 路径段
 */

// 我发布的任务
export const taskMyPublishedApi = (userId) => http.get('/api/task/myPublished', { userId })
// 我接收的任务（分组 progress/done/overdue 由后端判定）
export const taskMyReceivedApi  = (userId, tab) => http.get('/api/task/myReceived', { userId, tab })
// 我接收任务的页签数量
export const taskMyReceivedTabCountsApi = (userId) => http.get('/api/task/myReceived/tabCounts', { userId })
// 字典（task_status / task_type）由后端从 aoa_dict 读取，前端不硬编码
export const taskDictApi = (model) => http.get(`/api/task/dict/${model}`)

// 任务看板：左侧任务树 + 按状态分列的卡片（计数、分组、卡字段全部后端组装）
export const taskBoardTreeApi = () => http.get('/api/task/board/tree')
export const taskBoardListApi = (params) => http.get('/api/task/board/list', params)

// 分页列表（支持 title/statusId/publisherId/receiverId/current/size 等）
export const taskPageApi = (params) => http.get('/api/task/page', params)

// 详情
export const taskDetailApi = (id) => http.get(`/api/task/${id}`)

// 新增 / 修改 / 删除
// 使用明确的 create 子路径，避开部分 Gateway 对 /api/task 根路径的匹配差异。
export const taskAddApi    = (data) => http.post('/api/task/create', data)
export const taskUpdateApi = (data) => http.put('/api/task/update', data)
export const taskDeleteApi = (id)   => http.delete(`/api/task/${id}`)

// 更新任务状态（statusId 对应字典 task_status）
export const taskUpdateStatusApi = (id, statusId, userId) =>
  http.put(`/api/task/${id}/status`, null, { params: { statusId, userId } })

// 任务进度 / 执行日志（attachIds 与 progress 会同步到任务主表，作为任务节点数据）
export const taskAddLoggerApi = (id, data, userId) => http.post(`/api/task/${id}/comment`, {
  userId,
  loggerTitle: data.loggerTitle,
  taskDescribe: data.taskDescribe ?? data.loggerContent,
  statusId: data.statusId,
  attachIds: data.attachIds ?? [],
  progress: data.progress
})
