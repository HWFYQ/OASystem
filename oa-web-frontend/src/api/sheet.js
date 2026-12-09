import { http } from '@/utils/request'

/**
 * 智能表格 API
 * 后端：研发服务内的表格内核（已并入 oa-cloud-rdm），@RequestMapping 前缀 /api/rdm/sheet
 * 约定：页面只渲染后端返回的展示结构（value/label/colorToken/segments/groups），
 *      不做状态映射、不做跨表取数、不做条件翻译、不算分组计数。
 */

export const sheetTablesApi = () => http.get('/api/rdm/sheet/tables')
export const sheetFieldsApi = (code) => http.get(`/api/rdm/sheet/tables/${code}/fields`)
export const sheetViewsApi = (code) => http.get(`/api/rdm/sheet/tables/${code}/views`)
export const sheetRecordsApi = (viewId, body) => http.post(`/api/rdm/sheet/views/${viewId}/records`, body)
export const sheetUpdateApi = (id, body) => http.patch(`/api/rdm/sheet/records/${id}`, body)
export const sheetBatchApi = (body) => http.post('/api/rdm/sheet/records/batch', body)
export const sheetViewSaveApi = (viewId, body) => http.patch(`/api/rdm/sheet/views/${viewId}`, body)

/* 自动化（P2）：规则 = DAG 节点链，运行留痕在 aoa_automation_run / node_run */
export const sheetAutoRulesApi = () => http.get('/api/rdm/sheet/automation/rules')
export const sheetAutoNodesApi = (ruleId) => http.get(`/api/rdm/sheet/automation/rules/${ruleId}/nodes`)
export const sheetAutoRunRuleApi = (ruleId) => http.post(`/api/rdm/sheet/automation/rules/${ruleId}/run`)
export const sheetAutoRunsApi = (ruleId, limit = 50) =>
  http.get('/api/rdm/sheet/automation/runs', ruleId ? { ruleId, limit } : { limit })
export const sheetAutoRunNodesApi = (runId) => http.get(`/api/rdm/sheet/automation/runs/${runId}/nodes`)
/* 清空运行记录：连同节点留痕一起删，不可恢复 */
export const sheetAutoClearRunsApi = () => http.delete('/api/rdm/sheet/automation/runs')

/* 计划体检 + 仪表盘 + WBS/公式模板（P3a 规则版，免费档） */
export const sheetPlanProjectsApi = () => http.get('/api/rdm/sheet/plan/projects')
export const sheetPlanDashboardApi = (projectId) =>
  http.get('/api/rdm/sheet/plan/dashboard', projectId ? { projectId } : {})
export const sheetPlanReviewApi = (projectId) => http.post('/api/rdm/sheet/plan/review', { projectId })
/* AI 版体检：规则体检 + AI 诊断；AI 不可用时后端自动降级为规则版并返回 aiReason */
export const sheetPlanAiReviewApi = (projectId, mode) =>
  http.post('/api/rdm/sheet/ai/plan-review', { projectId, mode: mode || 'AI' })
/* AI 建议转研发待办：items 为空 = 全部未转的；后端按 (报告, 类型, 下标) 幂等 */
export const sheetReviewTodoApi = (body) => http.post('/api/rdm/sheet/ai/plan-review/todo', body)
/* 清理失效映射：待办被删后映射会占着幂等键，导致同一条建议无法重转 */
export const sheetReviewTodoCleanApi = (body) => http.post('/api/rdm/sheet/ai/plan-review/todo/cleanup', body)
export const sheetPlanHistoryApi = (projectId) =>
  http.get('/api/rdm/sheet/plan/review/history', projectId ? { projectId } : {})
export const sheetPlanReportApi = (reportId) => http.get(`/api/rdm/sheet/plan/review/reports/${reportId}`)
/* 分数趋势：后端按时间升序返回，前端直接画折线 */
export const sheetPlanTrendApi = (projectId, limit) =>
  http.get('/api/rdm/sheet/plan/review/trend', { projectId, limit })
/* 导出体检报告 xlsx（概览 + 问题清单 + 整改待办），返回 blob */
export const sheetPlanExportApi = (reportId) =>
  http.download(`/api/rdm/sheet/plan/review/reports/${reportId}/export`)
export const sheetWbsTemplatesApi = () => http.get('/api/rdm/sheet/wbs/templates')
export const sheetWbsTemplateApi = (code) => http.get(`/api/rdm/sheet/wbs/templates/${code}`)
export const sheetWbsApplyApi = (code, body) => http.post(`/api/rdm/sheet/wbs/templates/${code}/apply`, body)
export const sheetFormulaTemplatesApi = () => http.get('/api/rdm/sheet/formula-templates')

/* 字段配置（P4a：字段 CRUD / 可选业务列 / 排序） */
export const sheetFieldConsoleApi = (code) => http.get(`/api/rdm/sheet/field-config/${code}`)
export const sheetFieldColumnsApi = (code) => http.get(`/api/rdm/sheet/field-config/${code}/columns`)
export const sheetFieldCreateApi = (code, body, viewId) =>
  http.post(`/api/rdm/sheet/field-config/${code}`, body, { params: viewId ? { viewId } : {} })
export const sheetFieldUpdateApi = (code, fieldKey, body) =>
  http.put(`/api/rdm/sheet/field-config/${code}/${fieldKey}`, body)
export const sheetFieldDeleteApi = (code, fieldKey) =>
  http.delete(`/api/rdm/sheet/field-config/${code}/${fieldKey}`)
export const sheetFieldSortApi = (code, items) =>
  http.patch(`/api/rdm/sheet/field-config/${code}/sort`, items)

/* AI 插件（P3b：AI 字段 / 生成公式 / 额度） */
export const sheetAiQuotaApi = () => http.get('/api/rdm/sheet/ai/quota')
export const sheetAiFieldsApi = (tableCode) => http.get('/api/rdm/sheet/ai/fields', { tableCode })
export const sheetAiFieldRunApi = (body) => http.post('/api/rdm/sheet/ai/field/run', body)
export const sheetAiFormulaApi = (body) => http.post('/api/rdm/sheet/ai/formula', body)
