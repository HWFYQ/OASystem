import { http } from '@/utils/request'

/**
 * 流程审批服务 API
 * 后端 Controller @RequestMapping("/api/process")
 * —— 修正：移除错误的重复 /process 路径段
 */

// ==================== 核心流程接口 ====================
// 创建流程（通用 Map 参数，内部根据 processType 分发 7 类表单）
export const processCreateApi = (data) => http.post('/api/process', data)

// 考勤补卡：后端校验考勤记录并在最终审批后写回 aoa_attends
export const attendancePatchCreateApi = (data) => http.post('/api/process/attendance-patch', data)
export const attendancePatchContextApi = (date) => http.get('/api/process/attendance-patch/context', { date })

// 审批（result=1通过 / result=2驳回，附带opinion、reviewerId等）
export const processReviewApi = (processId, data) => http.post(`/api/process/${processId}/review`, data)

// 我发起的流程（分页）
export const processMyStartedApi = (params) => http.get('/api/process/myStarted', params)
// 别名 /mine
export const processMineApi = (params) => http.get('/api/process/mine', params)

// 我待办的流程（分页）
export const processMyTodoApi = (params) => http.get('/api/process/myTodo', params)
// 别名 /pending
export const processPendingApi = (params) => http.get('/api/process/pending', params)

// 我已审批 / 已处理的流程（分页）
export const processApprovedApi = (params) => http.get('/api/process/approved', params)

// 流程统计（我发起的 / 待我审批 / 已办审批 / 抄送我的）
export const processStatisticsApi = (userId) => http.get('/api/process/statistics', { userId })

// 字典（process_status / process_type）由后端从 aoa_dict 读取，前端不硬编码
export const processDictApi = (model) => http.get(`/api/process/dict/${model}`)

// 可发起的流程类型（名称/图标/配色/类型码全部由后端维护）
export const processTypesApi = () => http.get('/api/process/types')

// 通用分页列表（多条件：processName/processType/processStatus/userId/startDate/endDate）
export const processPageApi = (params) => http.get('/api/process/page', params)

// 搜索（不分页，返回 List<Map>）
export const processSearchApi = (params) => http.get('/api/process/search', params)

// 撤回流程（是否可撤回由后端判定）
export const processRecallApi = (id, userId) => http.post(`/api/process/${id}/recall`, null, { params: { userId } })

// --- 可配置审批引擎：扩展动作 ---
// 转办：把当前任务交给他人
export const processTransferApi = (id, toUserId, remark) => http.post(`/api/process/${id}/transfer`, { toUserId, remark })
// 加签：临时增加本节点审批人（加签后按会签处理）
export const processAddSignApi = (id, userIds, remark) => http.post(`/api/process/${id}/add-sign`, { userIds, remark })
// 催办：发起人催促当前审批人
export const processUrgeApi = (id, content) => http.post(`/api/process/${id}/urge`, { content })
// 终止：管理员在任意节点终止流程
export const processTerminateApi = (id, reason) => http.post(`/api/process/${id}/terminate`, { reason })
// 审批链：查看节点、审批人与处理状态
export const processFlowApi = (id) => http.get(`/api/process/${id}/flow`)

// 流程详情（含 formList / timeline 等后端已组装好的展示字段）
export const processDetailApi = (id, userId) => http.get(`/api/process/${id}`, { userId })

// 流程表单（带当前节点字段级权限 read / edit / hide）
export const processFormApi = (id, userId) => http.get(`/api/process/${id}/form`, { userId })

// ==================== AI 能力（oa-cloud-ai） ====================
// AI 智能填单：自然语言描述转表单
export const aiFormFillApi     = (data)  => http.post('/api/ai/form/fill', data)
// AI 合规预审：提交前检查表单问题
export const aiFormPrecheckApi = (data)  => http.post('/api/ai/form/precheck', data)
// 支持智能填单的流程类型
export const aiFormTypesApi    = ()      => http.get('/api/ai/form/types')
// AI 审批摘要
export const aiProcessSummaryApi = (processId) => http.get(`/api/ai/process/${processId}/summary`)
// AI 风险预警
export const aiProcessRiskApi    = (processId) => http.get(`/api/ai/process/${processId}/risk`)
// AI 语音转写（音频 base64，不落库）
export const aiSpeechTranscribeApi = (audio, fileName, language) =>
  http.post('/api/ai/speech/transcribe', { audio, fileName, language })

// ==================== 抄送（aoa_process_cc） ====================
// 抄送我的（分页，isRead: 0未读 1已读，空表示全部）
export const processCcMineApi    = (params) => http.get('/api/process/cc/mine', params)
// 抄送未读数量
export const processCcUnreadApi  = ()       => http.get('/api/process/cc/unread')
// 标记单条已读
export const processCcReadApi    = (ccId)   => http.put(`/api/process/cc/${ccId}/read`)
// 一键全部已读
export const processCcReadAllApi = ()       => http.put('/api/process/cc/read-all')
// 补抄送
export const processCcAddApi     = (processId, userIds, nodeCode) =>
  http.post(`/api/process/cc/${processId}/users`, { userIds, nodeCode })

// ==================== 流程定义管理（审批链可配置） ====================
// 定义
export const processDefListApi    = ()              => http.get('/api/process/definition/list')
export const processDefDetailApi  = (defId)         => http.get(`/api/process/definition/${defId}`)
export const processDefCreateApi  = (data)          => http.post('/api/process/definition', data)
export const processDefUpdateApi  = (defId, data)   => http.put(`/api/process/definition/${defId}`, data)
export const processDefStatusApi  = (defId, status) => http.put(`/api/process/definition/${defId}/status`, null, { params: { status } })
// 节点
export const processNodeListApi   = (defId)                  => http.get(`/api/process/definition/${defId}/nodes`)
export const processNodeCreateApi = (defId, data)            => http.post(`/api/process/definition/${defId}/nodes`, data)
export const processNodeUpdateApi = (defId, nodeId, data)    => http.put(`/api/process/definition/${defId}/nodes/${nodeId}`, data)
export const processNodeDeleteApi = (defId, nodeId)          => http.delete(`/api/process/definition/${defId}/nodes/${nodeId}`)
export const processNodeSortApi   = (defId, nodeCodes)       => http.post(`/api/process/definition/${defId}/nodes/sort`, nodeCodes)
// 连线
export const processLinkListApi   = (defId)                  => http.get(`/api/process/definition/${defId}/links`)
export const processLinkCreateApi = (defId, data)            => http.post(`/api/process/definition/${defId}/links`, data)
export const processLinkUpdateApi = (defId, linkId, data)    => http.put(`/api/process/definition/${defId}/links/${linkId}`, data)
export const processLinkDeleteApi = (defId, linkId)          => http.delete(`/api/process/definition/${defId}/links/${linkId}`)
// 版本：发布新版本（复制节点与连线，原版本转历史）
export const processDefPublishApi  = (defId)            => http.post(`/api/process/definition/${defId}/publish`)
// 版本：某业务类型的版本历史
export const processDefVersionsApi = (processType)      => http.get('/api/process/definition/versions', { processType })
// 选项
export const processDefRoleOptionsApi = () => http.get('/api/process/definition/role-options')

// ==================== 流程数据分析 ====================
// 流程瓶颈分析：节点停留时长 / 流程类型耗时 / 优化建议
export const processBottleneckApi = () => http.get('/api/process/analysis/bottleneck')
// 审批时长趋势（按类型 + 日期区间）
export const processTrendApi = (params = {}) => http.get('/api/process/analysis/trend', params)

// ==================== 7 类专属表单接口 ====================
// 请假
export const holidayAddApi    = (data) => http.post('/api/process/holiday', data)
export const holidayDetailApi = (id)   => http.get(`/api/process/holiday/${id}`)
export const holidayUpdateApi = (data) => http.put('/api/process/holiday', data)

// 报销（含 details=[{type,name,money,time}] 数组）
export const bursementAddApi    = (data) => http.post('/api/process/bursement', data)
export const bursementDetailApi = (id)   => http.get(`/api/process/bursement/${id}`)

// 出差（evection表单 + money钱对象）
export const evectionAddApi    = (data) => http.post('/api/process/evection', data)
export const evectionDetailApi = (id)   => http.get(`/api/process/evection/${id}`)

// 加班
export const overtimeAddApi    = (data) => http.post('/api/process/overtime', data)
export const overtimeDetailApi = (id)   => http.get(`/api/process/overtime/${id}`)
export const overtimeUpdateApi = (data) => http.put('/api/process/overtime', data)

// 转正
export const regularAddApi    = (data) => http.post('/api/process/regular', data)
export const regularDetailApi = (id)   => http.get(`/api/process/regular/${id}`)
export const regularUpdateApi = (data) => http.put('/api/process/regular', data)

// 离职
export const resignAddApi    = (data) => http.post('/api/process/resign', data)
export const resignDetailApi = (id)   => http.get(`/api/process/resign/${id}`)
export const resignUpdateApi = (data) => http.put('/api/process/resign', data)

// ==================== 便签 notepaper ====================
export const notepaperAddApi      = (data)    => http.post('/api/process/notepaper', data)
export const notepaperListApi     = (creater) => http.get('/api/process/notepaper/list', { creater })
export const notepaperUpdateApi   = (data)    => http.put('/api/process/notepaper', data)
export const notepaperDeleteApi   = (id)      => http.delete(`/api/process/notepaper/${id}`)
