// AI 智能辅助模块 API（后端 oa-cloud-ai，统一前缀 /api/ai）
// 覆盖：会话（aoa_ai_conversation/aoa_ai_message）、执行与工具轨迹（aoa_ai_execution*）、
//       草稿产物下载（aoa_ai_artifact）、定时任务（aoa_ai_scheduled_task）、知识库、智能体、记忆。
import { http } from '@/utils/request'
import { useUserStore } from '@/stores/user'

// 能力开关 / 会话列表 / 会话消息 / 发起对话（返回 executionId）/ 查询执行结果
export const aiCapabilitiesApi = () => http.get('/api/ai/capabilities')
export const aiConversationsApi = () => http.get('/api/ai/conversations')
export const aiMessagesApi = (conversationId) => http.get(`/api/ai/conversations/${conversationId}/messages`)
export const aiChatApi = (data) => http.post('/api/ai/chat', data, { timeout: 60000, silent: true })
export const aiExecutionApi = id => http.get(`/api/ai/executions/${id}`, {}, { silent: true })

// ===== 四项创新：主动任务 / 经验快路径 / 执行回放 / 统一工作编排 =====
export const aiTodayPlanApi = (refresh = false) => http.get('/api/ai/work/today', { refresh }, { timeout: 120000, silent: true })
export const aiProactiveScanApi = () => http.post('/api/ai/work/proactive/scan', {}, { silent: true })
export const aiProactiveListApi = (page = 1) => http.get('/api/ai/work/proactive/list', { page }, { silent: true })
export const aiPlaybookListApi = (limit = 10) => http.get('/api/ai/work/playbook/list', { limit }, { silent: true })
export const aiExecutionTraceApi = (id) => http.get(`/api/ai/work/execution/${id}/trace`, {}, { silent: true })
export const aiExecutionTracesApi = (limit = 20) => http.get('/api/ai/work/execution/traces', { limit }, { silent: true })

// SSE 流式订阅执行进度：token 打字流 + 工具阶段事件 + 最终结果（done）。
// 用 fetch + ReadableStream 而不是 EventSource，因为要带 X-User-Id 头。
export async function aiExecutionStreamApi(id, { onToken, onStage, onDone, signal } = {}) {
  const userStore = useUserStore()
  const headers = { Accept: 'text/event-stream' }
  if (userStore.userInfo?.userId) {
    headers['X-User-Id'] = String(userStore.userInfo.userId)
    headers['X-User-Name'] = encodeURIComponent(userStore.userInfo.userName || userStore.userInfo.userRealname || '')
  }
  const response = await fetch(`${import.meta.env.VITE_API_BASE || '/'}api/ai/executions/${id}/stream`, { headers, signal })
  if (!response.ok || !response.body) throw new Error(`订阅失败（HTTP ${response.status}）`)
  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let eventName = 'message'
  const dispatch = line => {
    if (line === '') { eventName = 'message'; return }
    if (line.startsWith('event:')) { eventName = line.slice(6).trim(); return }
    if (!line.startsWith('data:')) return
    const raw = line.slice(5).trim()
    if (!raw) return
    let data = null
    try { data = JSON.parse(raw) } catch (_) { return }
    if (eventName === 'token' && onToken) onToken(data.t || '')
    else if (eventName === 'stage' && onStage) onStage(data)
    else if (eventName === 'done' && onDone) onDone(data)
  }
  // 持续读取 SSE 流：按空行分帧，逐行分发
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    let index
    while ((index = buffer.indexOf('\n')) >= 0) {
      dispatch(buffer.slice(0, index).replace(/\r$/, ''))
      buffer = buffer.slice(index + 1)
    }
  }
  if (buffer) dispatch(buffer.replace(/\r$/, ''))
}
export const aiStopExecutionApi = id => http.post(`/api/ai/executions/${id}/stop`, {}, { silent: true })
export const aiRegenerateExecutionApi = (id, requestKey) => http.post(`/api/ai/executions/${id}/regenerate`, { requestKey }, { silent: true })
export const aiDecideActionApi = (id, actionId, approved) => http.post(`/api/ai/executions/${id}/actions/${actionId}`, { approved }, { silent: true, timeout: 60000 })
export const aiArtifactDownloadApi = id => http.get(`/api/ai/artifacts/${id}/download`, {}, { responseType: 'blob', silent: true })
export const aiArtifactPreviewApi = id => http.get(`/api/ai/artifacts/${id}/preview`)
export const aiDeleteConversationApi = (conversationId) => http.delete(`/api/ai/conversations/${conversationId}`)
// 【演示功能4】定时任务：任务列表/新建编辑/启停/删除/手动执行/执行记录/发件账号与收件人
// 数据表 aoa_ai_scheduled_task、aoa_ai_scheduled_run；到点执行由后端 @Scheduled 扫描触发。
// 定时任务列表：分页（current/size）+ 搜索 + 状态筛选，返回 { records, total }
export const aiScheduledTasksApi = (params = {}, silent = false) => http.get('/api/ai/scheduled-tasks', params, { silent })
export const aiScheduledTaskDetailApi = id => http.get(`/api/ai/scheduled-tasks/${id}`)
// 一句话创建：只解析不落库，返回 task（可直接提交）与 display（中文展示项）
// silent：错误由面板自己提示一次，避免拦截器 + 组件 catch 弹出两条一样的 toast
export const aiParseScheduledTaskApi = content => http.post('/api/ai/scheduled-tasks/parse', { content }, { silent: true })
export const aiSaveScheduledTaskApi = (id, data) => id
  ? http.put(`/api/ai/scheduled-tasks/${id}`, data)
  : http.post('/api/ai/scheduled-tasks', data)
export const aiEnableScheduledTaskApi = (id, enabled) => http.patch(`/api/ai/scheduled-tasks/${id}/enabled`, { enabled })
export const aiDeleteScheduledTaskApi = (id) => http.delete(`/api/ai/scheduled-tasks/${id}`)
export const aiRunScheduledTaskApi = (id) => http.post(`/api/ai/scheduled-tasks/${id}/run`)
export const aiScheduledTaskRunsApi = (id, page = 1, silent = false) => http.get(`/api/ai/scheduled-tasks/${id}/runs`, { page }, { silent })
export const aiScheduledMailAccountsApi = () => http.get('/api/ai/scheduled-tasks/mail-accounts', {}, { silent: true })
export const aiScheduledMailRecipientsApi = prefix => http.get('/api/ai/scheduled-tasks/mail-recipients', { prefix }, { silent: true })
export const aiTaskNotificationsApi = (page = 1) => http.get('/api/ai/task-notifications', { page })
// AI 事件触发分析（BLOCK 预警等业务事件自动分析）
export const aiTriggerDetailApi = id => http.get(`/api/ai/triggers/${id}`, {}, { silent: true })
// AI 会话记忆：跨对话记住的用户偏好
export const aiMemoriesApi = () => http.get('/api/ai/memories')
export const aiDeleteMemoryApi = id => http.delete(`/api/ai/memories/${id}`)
export const aiTaskUnreadApi = () => http.get('/api/ai/task-notifications/unread', {}, { silent: true })
export const aiReadTaskNotificationApi = id => http.put(`/api/ai/task-notifications/${id}/read`)
export const aiReadAllTaskNotificationsApi = () => http.put('/api/ai/task-notifications/read-all')
// AI 图像识别：视觉模型单独配置（当前文本对话模型不支持图片输入）
export const aiVisionConfigApi = () => http.get('/api/ai/vision/config')
export const aiVisionSaveConfigApi = (data) => http.post('/api/ai/vision/config', data)
export const aiVisionTestApi = (data) => http.post('/api/ai/vision/test', data, { timeout: 120000 })
export const aiVisionRecognizeApi = (data) => http.post('/api/ai/vision/recognize', data, { timeout: 180000 })

// AI 文档解析：上传 PDF/Word/Excel/图片，提取结构化文字，返回 documentId 供对话引用
export const aiDocumentParseApi = (data) => http.post('/api/ai/document/parse', data, { timeout: 180000 })

// AI 发票识别：识别票据图片，返回字段可直接填进报销明细行
export const aiInvoiceRecognizeApi = (data) => http.post('/api/ai/invoice/recognize', data, { timeout: 180000 })
export const aiInvoiceRecordsApi = (limit = 10) => http.get('/api/ai/invoice/records', { limit })

// AI 智能体：只给目标，AI 自主规划并调用工具完成（步数多，超时给足）
export const aiAgentRunApi = (data) => http.post('/api/ai/agent/run', data, { timeout: 300000 })

// 制度知识库（RAG）
export const aiKnowledgeStatusApi = () => http.get('/api/ai/knowledge/status')
export const aiKnowledgeDocsApi = () => http.get('/api/ai/knowledge/docs')
export const aiKnowledgeAddDocApi = (data) => http.post('/api/ai/knowledge/docs', data, { timeout: 180000 })
export const aiKnowledgeUploadDocApi = (formData) => http.post('/api/ai/knowledge/docs/upload', formData, { timeout: 180000 })
export const aiKnowledgeParseApi = (file) => {
  const fd = new FormData()
  fd.append('file', file)
  return http.post('/api/ai/knowledge/parse', fd, { timeout: 120000 })
}
export const aiKnowledgeDeleteDocApi = (docId) => http.delete(`/api/ai/knowledge/docs/${docId}`)
export const aiKnowledgeReindexApi = (docId) => http.post(`/api/ai/knowledge/docs/${docId}/reindex`)
export const aiKnowledgeAskApi = (data) => http.post('/api/ai/knowledge/ask', data, { timeout: 60000 })
export const aiKnowledgeConfigApi = () => http.get('/api/ai/knowledge/config')
export const aiKnowledgeSaveConfigApi = (data) => http.put('/api/ai/knowledge/config', data)

export const aiConfigApi = () => http.get('/api/ai/admin/config')
export const aiSaveConfigApi = (data) => http.put('/api/ai/admin/config', data)
export const aiTestConfigApi = (data) => http.post('/api/ai/admin/config/test', data, { timeout: 130000 })

// ===== 工作洞察：周报汇总、批量预审、空闲排期、流程效率、全站搜索、异常检测 =====
export const aiWorkPeriodsApi = () => http.get('/api/ai/work/summary/periods')
export const aiWorkSummaryApi = (period) => http.get('/api/ai/work/summary', { period })
export const aiWorkSummaryGenerateApi = (period) =>
  http.post('/api/ai/work/summary/generate', { period }, { timeout: 150000, silent: true })
export const aiBatchReviewApi = (limit = 10) =>
  http.get('/api/ai/work/batch-review', { limit }, { timeout: 150000, silent: true })
export const aiBatchConfirmApi = (data) =>
  http.post('/api/ai/work/batch-confirm', data, { timeout: 150000, silent: true })
export const aiProcessCommentApi = (processId) =>
  http.post(`/api/ai/work/process/${processId}/comment`, {}, { timeout: 120000, silent: true })
export const aiFreeSlotApi = (data) => http.post('/api/ai/work/free-slot', data, { timeout: 90000, silent: true })
export const aiProcessEfficiencyApi = () => http.get('/api/ai/work/efficiency', {}, { timeout: 150000, silent: true })
export const aiGlobalSearchApi = (keyword, limit = 20) => http.get('/api/ai/work/search', { keyword, limit })
export const aiAnomalyApi = () => http.get('/api/ai/work/anomalies')
export const aiDecisionIngestApi = () => http.post('/api/ai/work/decision/ingest', {}, { timeout: 180000 })
export const aiWorkSummaryDocxApi = (data) =>
  http.post('/api/ai/work/summary/docx', data, { timeout: 120000, silent: true })
