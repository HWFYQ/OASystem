import { http } from '@/utils/request'

/**
 * 工程项目业务 API
 * 后端 oa-cloud-pms: @RequestMapping 前缀 /api/rdm
 * 约定：页面只渲染后端返回的字段，所有汇总口径（毛利/进度/账龄）均由后端计算下发。
 */

/* ==================== 主数据 ==================== */
export const pmsOptionsApi      = () => http.get('/api/rdm/master/options')
export const pmsPartnersApi     = (params) => http.get('/api/rdm/master/partners', params)
export const pmsPartnerAddApi   = (data) => http.post('/api/rdm/master/partners', data)
export const pmsPartnerUpdateApi= (id, data) => http.put(`/api/rdm/master/partners/${id}`, data)
export const pmsMaterialsApi    = (params) => http.get('/api/rdm/master/materials', params)
export const pmsMaterialAddApi  = (data) => http.post('/api/rdm/master/materials', data)
export const pmsSubjectsApi     = () => http.get('/api/rdm/master/subjects')

/* ==================== 项目台账 ==================== */
export const pmsProjectListApi    = (params) => http.get('/api/rdm/project', params)
export const pmsProjectDetailApi  = (id) => http.get(`/api/rdm/project/${id}`)
export const pmsProjectAddApi     = (data) => http.post('/api/rdm/project', data)
export const pmsProjectUpdateApi  = (id, data) => http.put(`/api/rdm/project/${id}`, data)
export const pmsProjectStatusApi  = (id, status) => http.post(`/api/rdm/project/${id}/status`, { status })
export const pmsProjectMembersApi = (id) => http.get(`/api/rdm/project/${id}/members`)
export const pmsMemberAddApi      = (id, data) => http.post(`/api/rdm/project/${id}/members`, data)
export const pmsMemberRemoveApi   = (id, memberId) => http.delete(`/api/rdm/project/${id}/members/${memberId}`)
export const pmsProjectExportApi  = (params) => http.get('/api/rdm/project/export', params)
export const pmsProjectBatchStatusApi = (data) => http.post('/api/rdm/project/batch-status', data)
export const pmsTasksApi          = (id, stageId) => http.get(`/api/rdm/project/${id}/tasks`, stageId ? { stageId } : undefined)
export const pmsTaskAddApi        = (id, data) => http.post(`/api/rdm/project/${id}/tasks`, data)
export const pmsTaskUpdateApi     = (id, taskId, data) => http.put(`/api/rdm/project/${id}/tasks/${taskId}`, data)
export const pmsTaskDeleteApi     = (id, taskId) => http.delete(`/api/rdm/project/${id}/tasks/${taskId}`)
export const pmsMilestonesApi     = (id) => http.get(`/api/rdm/project/${id}/milestones`)
export const pmsLogsApi           = (id) => http.get(`/api/rdm/project/${id}/logs`)
export const pmsWorklogsApi       = (id) => http.get(`/api/rdm/project/${id}/worklogs`)
export const pmsWorklogAddApi     = (id, data) => http.post(`/api/rdm/project/${id}/worklogs`, data)
export const pmsWorklogDeleteApi  = (id, logId) => http.delete(`/api/rdm/project/${id}/worklogs/${logId}`)
export const pmsWorkloadApi       = (id) => http.get(`/api/rdm/project/${id}/workload`)
export const pmsIssuesApi         = (id) => http.get(`/api/rdm/project/${id}/issues`)
export const pmsIssueAddApi       = (id, data) => http.post(`/api/rdm/project/${id}/issues`, data)
export const pmsIssueUpdateApi    = (id, issueId, data) => http.put(`/api/rdm/project/${id}/issues/${issueId}`, data)
export const pmsIssueDeleteApi    = (id, issueId) => http.delete(`/api/rdm/project/${id}/issues/${issueId}`)
export const pmsDocsApi           = (id) => http.get(`/api/rdm/project/${id}/docs`)
export const pmsDocAddApi         = (id, data) => http.post(`/api/rdm/project/${id}/docs`, data)
export const pmsDocDeleteApi      = (id, docId) => http.delete(`/api/rdm/project/${id}/docs/${docId}`)
export const pmsProjAcceptancesApi    = (id) => http.get(`/api/rdm/project/${id}/acceptances`)
export const pmsProjAcceptanceAddApi  = (id, data) => http.post(`/api/rdm/project/${id}/acceptances`, data)
export const pmsProjAcceptanceUpdateApi = (id, aid, data) => http.put(`/api/rdm/project/${id}/acceptances/${aid}`, data)
export const pmsProjAcceptanceDeleteApi = (id, aid) => http.delete(`/api/rdm/project/${id}/acceptances/${aid}`)
export const pmsReviewApi         = (id) => http.get(`/api/rdm/project/${id}/review`)
export const pmsReviewSaveApi     = (id, data) => http.post(`/api/rdm/project/${id}/review`, data)
export const pmsBudgetApi         = (id) => http.get(`/api/rdm/project/${id}/budget`)
export const pmsBudgetSaveApi     = (id, items, changeReason) => http.post(`/api/rdm/project/${id}/budget`, { items, changeReason })
export const pmsLedgerApi         = (id, params) => http.get(`/api/rdm/project/${id}/ledger`, params)

/* ==================== 成本核算 ==================== */
export const costOverviewApi      = () => http.get('/api/rdm/cost/overview')
export const costAnalysisApi      = (projectId) => http.get(`/api/rdm/cost/analysis/${projectId}`)
export const costRateListApi      = () => http.get('/api/rdm/cost/rate')
export const costRateSaveApi      = (data) => http.post('/api/rdm/cost/rate', data)
export const costRateDeleteApi    = (id) => http.delete(`/api/rdm/cost/rate/${id}`)
export const costAccrueApi        = (params) => http.post('/api/rdm/cost/accrue', null, { params })
export const costLedgerApi        = (params) => http.get('/api/rdm/cost/ledger', params)
export const costLedgerAddApi     = (projectId, data) => http.post('/api/rdm/cost/ledger', data, { params: { projectId } })
export const costLedgerReverseApi = (id, reason) => http.post(`/api/rdm/cost/ledger/${id}/reverse`, null, { params: { reason } })
export const costPoolListApi      = (params) => http.get('/api/rdm/cost/pool', params)
export const costPoolSaveApi      = (data) => http.post('/api/rdm/cost/pool', data)
export const costPoolAllocateApi  = (id) => http.post(`/api/rdm/cost/pool/${id}/allocate`)
export const costPoolAllocApi     = (id) => http.get(`/api/rdm/cost/pool/${id}/allocations`)

/* ==================== 项目提成 ==================== */
export const commissionRulesApi   = () => http.get('/api/rdm/commission/rule')
export const commissionRuleSaveApi = (data) => http.post('/api/rdm/commission/rule', data)
export const commissionPoolsApi   = (params) => http.get('/api/rdm/commission/pool', params)
export const commissionCalcApi    = (params) => http.post('/api/rdm/commission/pool/calc', null, { params })
export const commissionAllocApi   = (poolId) => http.get(`/api/rdm/commission/pool/${poolId}/allocations`)
export const commissionSubmitApi  = (poolId) => http.post(`/api/rdm/commission/pool/${poolId}/submit`)
export const commissionApproveApi = (poolId) => http.post(`/api/rdm/commission/pool/${poolId}/approve`)
export const commissionCancelApi  = (poolId) => http.post(`/api/rdm/commission/pool/${poolId}/cancel`)
export const commissionPayoutApi  = (poolId, payPeriod) => http.post(`/api/rdm/commission/pool/${poolId}/payout`, null, { params: { payPeriod } })
export const commissionMyApi      = (params) => http.get('/api/rdm/commission/my', params)
export const commissionBoardApi   = () => http.get('/api/rdm/commission/dashboard')

/* ==================== 应收台账 ==================== */
export const recvOverviewApi   = () => http.get('/api/rdm/receivable/overview')
export const recvListApi       = (params) => http.get('/api/rdm/receivable/list', params)
export const recvGenerateApi   = (projectId) => http.post('/api/rdm/receivable/generate', null, { params: { projectId } })
export const recvAddApi        = (data) => http.post('/api/rdm/receivable', data)
export const recvInvoiceApi    = (data) => http.post('/api/rdm/receivable/invoice', data)
export const recvInvoiceVoidApi = (id, reason) => http.post(`/api/rdm/receivable/invoice/${id}/void`, null, { params: { reason } })
export const recvInvoicesApi   = (params) => http.get('/api/rdm/receivable/invoices', params)
export const recvInvoiceItemsApi = (id) => http.get(`/api/rdm/receivable/invoice/${id}/items`)
export const recvPendingFundsApi = () => http.get('/api/rdm/receivable/pending-funds')
export const recvAutoWriteoffApi = (fundId) => http.post('/api/rdm/receivable/writeoff/auto', null, { params: { fundId } })
export const recvWriteoffApi   = (data) => http.post('/api/rdm/receivable/writeoff', data)
export const recvWriteoffsApi  = (id) => http.get(`/api/rdm/receivable/${id}/writeoffs`)
export const recvAgingApi      = () => http.get('/api/rdm/receivable/aging')
export const recvDunningApi    = () => http.get('/api/rdm/receivable/dunning')
export const recvForecastApi   = (weeks) => http.get('/api/rdm/receivable/forecast', { weeks })

/* ==================== 合同履约（变更 / 分包付款） ==================== */
export const perfOverviewApi      = () => http.get('/api/rdm/perf/overview')
export const perfChangesApi       = (params) => http.get('/api/rdm/perf/changes', params)
export const perfChangeAddApi     = (data) => http.post('/api/rdm/perf/changes', data)
export const perfChangeSubmitApi  = (id) => http.post(`/api/rdm/perf/changes/${id}/submit`)
export const perfChangeApproveApi = (id) => http.post(`/api/rdm/perf/changes/${id}/approve`)
export const perfChangeRejectApi  = (id, reason) => http.post(`/api/rdm/perf/changes/${id}/reject`, null, { params: { reason } })
export const perfChangePreviewApi = (contractId, amount) => http.get('/api/rdm/perf/changes/preview', { contractId, amount })
export const perfSubcontractsApi  = (projectId) => http.get('/api/rdm/perf/subcontracts', { projectId })
export const perfPaymentsApi      = (params) => http.get('/api/rdm/perf/payments', params)
export const perfPaymentAddApi    = (data) => http.post('/api/rdm/perf/payments', data)
export const perfPaymentSubmitApi = (id) => http.post(`/api/rdm/perf/payments/${id}/submit`)
export const perfPaymentApproveApi = (id, approveAmount) => http.post(`/api/rdm/perf/payments/${id}/approve`, null, { params: { approveAmount } })
export const perfPaymentPayApi    = (id) => http.post(`/api/rdm/perf/payments/${id}/pay`)
export const perfPaymentReverseApi = (id, reason) => http.post(`/api/rdm/perf/payments/${id}/reverse`, null, { params: { reason } })
export const perfPaymentRejectApi = (id, reason) => http.post(`/api/rdm/perf/payments/${id}/reject`, null, { params: { reason } })
export const perfPaymentSummaryApi = (contractId) => http.get('/api/rdm/perf/payments/summary', { contractId })

/* ==================== 经营驾驶舱 ==================== */
export const cockpitOverviewApi  = () => http.get('/api/rdm/cockpit/overview')
export const cockpitProjectsApi  = () => http.get('/api/rdm/cockpit/projects')
export const cockpitTrendApi     = (months) => http.get('/api/rdm/cockpit/trend', { months })
export const cockpitRetentionApi = (months) => http.get('/api/rdm/cockpit/retention-calendar', { months })
export const cockpitAlertsApi    = () => http.get('/api/rdm/cockpit/alerts')
export const cockpitPeopleApi    = () => http.get('/api/rdm/cockpit/people')

/* ==================== 经营预警 ==================== */
export const alertGenerateApi = () => http.post('/api/rdm/alert/generate')
export const alertMyApi       = (status) => http.get('/api/rdm/alert/my', { status })
export const alertListApi     = (params) => http.get('/api/rdm/alert/list', params)
export const alertSummaryApi  = () => http.get('/api/rdm/alert/summary')
export const alertHandleApi   = (id, status, remark) => http.post(`/api/rdm/alert/${id}/handle`, null, { params: { status, remark } })

/* ==================== 项目决算 ==================== */
export const settleListApi       = (params) => http.get('/api/rdm/settlement/list', params)
export const settleDetailApi     = (id) => http.get(`/api/rdm/settlement/${id}`)
export const settlePrecheckApi   = (projectId) => http.get('/api/rdm/settlement/precheck', { projectId })
export const settlePreviewApi    = (projectId) => http.get('/api/rdm/settlement/preview', { projectId })
export const settleCreateApi     = (projectId, remark) => http.post('/api/rdm/settlement', null, { params: { projectId, remark } })
export const settleRecalcApi     = (id) => http.post(`/api/rdm/settlement/${id}/recalc`)
export const settleSubmitApi     = (id) => http.post(`/api/rdm/settlement/${id}/submit`)
export const settleApproveApi    = (id) => http.post(`/api/rdm/settlement/${id}/approve`)
export const settleRejectApi     = (id, reason) => http.post(`/api/rdm/settlement/${id}/reject`, null, { params: { reason } })
export const settleRevokeApi     = (id, reason) => http.post(`/api/rdm/settlement/${id}/revoke`, null, { params: { reason } })
export const settleRetentionsApi = (settlementId) => http.get('/api/rdm/settlement/retentions', { settlementId })
export const settleReleaseRetentionApi = (id, releaseDate, remark) =>
  http.post(`/api/rdm/settlement/retentions/${id}/release`, null, { params: { releaseDate, remark } })

/* ==================== 立项 ==================== */
export const pmsSetupListApi   = (params) => http.get('/api/rdm/setup', params)
export const pmsSetupDetailApi = (id) => http.get(`/api/rdm/setup/${id}`)
export const pmsSetupUpdateApi = (id, data) => http.put(`/api/rdm/setup/${id}`, data)
export const pmsSetupDeleteApi = (id) => http.delete(`/api/rdm/setup/${id}`)
export const pmsSetupExportApi = (params) => http.get('/api/rdm/setup/export', params)
export const pmsSetupAddApi    = (data) => http.post('/api/rdm/setup', data)
export const pmsSetupSubmitApi = (id) => http.post(`/api/rdm/setup/${id}/submit`)
export const pmsSetupSyncApi   = (id) => http.post(`/api/rdm/setup/${id}/sync`)

/* ==================== 经营开发 ==================== */
export const pmsLeadsApi       = (params) => http.get('/api/rdm/business/leads', params)
export const pmsLeadAddApi     = (data) => http.post('/api/rdm/business/leads', data)
export const pmsLeadUpdateApi  = (data) => http.put('/api/rdm/business/leads', data)
export const pmsLeadToBidApi   = (id, data) => http.post(`/api/rdm/business/leads/${id}/to-bid`, data || {})
export const pmsLeadStatsApi   = () => http.get('/api/rdm/business/leads/stats')
export const pmsLeadDetailApi  = (id) => http.get(`/api/rdm/business/leads/${id}`)
export const pmsLeadFollowApi  = (id, data) => http.post(`/api/rdm/business/leads/${id}/follow`, data)
export const pmsBidsApi        = (params) => http.get('/api/rdm/business/bids', params)
export const pmsBidAddApi      = (data) => http.post('/api/rdm/business/bids', data)
export const pmsBidUpdateApi   = (data) => http.put('/api/rdm/business/bids', data)
export const pmsBondSummaryApi = () => http.get('/api/rdm/business/bond-summary')

/* ==================== 合同 / 资金 ==================== */
export const pmsContractsApi       = (params) => http.get('/api/rdm/contracts', params)
export const pmsContractAddApi    = (data) => http.post('/api/rdm/contracts', data)
export const pmsContractUpdateApi = (data) => http.put('/api/rdm/contracts', data)
export const pmsContractSubmitApi = (id) => http.post(`/api/rdm/contracts/${id}/submit`)

// 签证变更/计量报量/计量结算 三个工程模块已下线（2026-10-21）：
// 三张表与研发功能重复（需求变更、迭代进度、资金里程碑），页面、路由与接口均已移除

export const pmsFundsApi       = (params) => http.get('/api/rdm/funds', params)
export const pmsFundAddApi     = (data) => http.post('/api/rdm/funds', data)
export const pmsFundSubmitApi  = (id) => http.post(`/api/rdm/funds/${id}/submit`)
export const pmsFundSettleApi  = (id) => http.post(`/api/rdm/funds/${id}/settle`)
export const pmsFundSummaryApi = (params) => http.get('/api/rdm/fund-summary', params)
export const pmsRemindersApi   = () => http.get('/api/rdm/reminders')

/* ==================== 研发过程：需求 / 缺陷 / 迭代 / 发布 ==================== */
export const rdmRequirementsApi = (params) => http.get('/api/rdm/dev/requirements', params)
export const rdmRequirementAddApi = (data) => http.post('/api/rdm/dev/requirements', data)
export const rdmRequirementUpdateApi = (id, data) => http.put(`/api/rdm/dev/requirements/${id}`, data)
export const rdmRequirementDeleteApi = (id) => http.delete(`/api/rdm/dev/requirements/${id}`)

// 需求状态机：评审 / 提测 / 测试结果 / 验收 / 关闭 / 附件 / 日志
export const rdmRequirementPageApi   = (params) => http.get('/api/rdm/requirements', params)
export const rdmRequirementDetailApi = (id) => http.get(`/api/rdm/requirements/${id}/detail`)
export const rdmRequirementTodoApi   = () => http.get('/api/rdm/requirements/todo')
export const rdmReqSubmitReviewApi  = (id) => http.post(`/api/rdm/requirements/${id}/submit-review`)
export const rdmReqReviewApi        = (id, data) => http.post(`/api/rdm/requirements/${id}/review`, data)
export const rdmReqStartDevApi      = (id) => http.post(`/api/rdm/requirements/${id}/start-dev`)
export const rdmReqSubmitTestApi    = (id, data) => http.post(`/api/rdm/requirements/${id}/submit-test`, data)
export const rdmReqTestResultApi    = (id, data) => http.post(`/api/rdm/requirements/${id}/test-result`, data)
export const rdmReqAcceptApi        = (id, data) => http.post(`/api/rdm/requirements/${id}/accept`, data)
export const rdmReqCloseApi         = (id, data) => http.post(`/api/rdm/requirements/${id}/close`, data)
export const rdmReqFilesApi         = (id) => http.get(`/api/rdm/requirements/${id}/files`)
export const rdmReqFileAddApi       = (id, data) => http.post(`/api/rdm/requirements/${id}/files`, data)
export const rdmReqFileRemoveApi    = (id, fileId) => http.delete(`/api/rdm/requirements/${id}/files/${fileId}`)
export const rdmReqLogsApi          = (id, limit) => http.get(`/api/rdm/requirements/${id}/logs`, { limit: limit || 50 })

// 看板 / 父子需求拆分 / 导入导出
export const rdmRequirementBoardApi   = (params) => http.get('/api/rdm/requirements/board', params)
export const rdmReqChildrenApi        = (id) => http.get(`/api/rdm/requirements/${id}/children`)
export const rdmReqChildAddApi        = (id, data) => http.post(`/api/rdm/requirements/${id}/children`, data)
export const rdmRequirementExportApi  = (params) => http.download('/api/rdm/requirements/export', params)
export const rdmRequirementTemplateApi = () => http.download('/api/rdm/requirements/template')
export const rdmRequirementImportApi  = (file, projectId) => {
  const fd = new FormData()
  fd.append('file', file)
  if (projectId != null) fd.append('projectId', projectId)
  return http.post('/api/rdm/requirements/import', fd, { headers: { 'Content-Type': 'multipart/form-data' } })
}

// 需求变更单
export const rdmReqChangeListApi    = (params) => http.get('/api/rdm/requirement-changes', params)
export const rdmReqChangeAddApi     = (requirementId, data) => http.post(`/api/rdm/requirement-changes?requirementId=${requirementId}`, data)
export const rdmReqChangeSubmitApi  = (id) => http.post(`/api/rdm/requirement-changes/${id}/submit`)
export const rdmReqChangeReviewApi  = (id, data) => http.post(`/api/rdm/requirement-changes/${id}/review`, data)
export const rdmReqChangeCancelApi  = (id) => http.post(`/api/rdm/requirement-changes/${id}/cancel`)

// 闭环看板（需求-任务-用例-缺陷一条链）
export const rdmRequirementClosureApi = (params) => http.get('/api/rdm/requirements/closure', params)

// 批量操作（指派/优先级/提交评审/开始开发/提测）
export const rdmRequirementBatchApi = (data) => http.post('/api/rdm/requirements/batch', data)

// 需求评论
export const rdmReqCommentsApi    = (id) => http.get(`/api/rdm/requirements/${id}/comments`)
export const rdmReqCommentAddApi  = (id, data) => http.post(`/api/rdm/requirements/${id}/comments`, data)

// 需求基线
export const rdmBaselineListApi    = (projectId) => http.get('/api/rdm/requirement-baselines', { projectId })
export const rdmBaselineCreateApi  = (data) => http.post('/api/rdm/requirement-baselines', data)
export const rdmBaselineDetailApi  = (id) => http.get(`/api/rdm/requirement-baselines/${id}`)
export const rdmBaselineCompareApi = (id) => http.get(`/api/rdm/requirement-baselines/${id}/compare`)

// 需求模板库
export const rdmTemplateListApi   = (params) => http.get('/api/rdm/requirement-templates', params)
export const rdmTemplateCreateApi = (data) => http.post('/api/rdm/requirement-templates', data)
export const rdmTemplateApplyApi  = (id) => http.post(`/api/rdm/requirement-templates/${id}/apply`)
export const rdmTemplateDeleteApi = (id) => http.delete(`/api/rdm/requirement-templates/${id}`)

export const rdmBugsApi = (params) => http.get('/api/rdm/dev/bugs', params)
export const rdmBugAddApi = (data) => http.post('/api/rdm/dev/bugs', data)
export const rdmBugUpdateApi = (id, data) => http.put(`/api/rdm/dev/bugs/${id}`, data)
export const rdmBugDeleteApi = (id) => http.delete(`/api/rdm/dev/bugs/${id}`)

export const rdmIterationsApi = (params) => http.get('/api/rdm/dev/iterations', params)
export const rdmIterationAddApi = (data) => http.post('/api/rdm/dev/iterations', data)
export const rdmIterationUpdateApi = (id, data) => http.put(`/api/rdm/dev/iterations/${id}`, data)
export const rdmIterationDeleteApi = (id) => http.delete(`/api/rdm/dev/iterations/${id}`)
export const rdmIterationCockpitApi = (id) => http.get(`/api/rdm/dev/iterations/${id}/cockpit`)

export const rdmReleasesApi = (params) => http.get('/api/rdm/dev/releases', params)
export const rdmReleaseAddApi = (data) => http.post('/api/rdm/dev/releases', data)
export const rdmReleaseUpdateApi = (id, data) => http.put(`/api/rdm/dev/releases/${id}`, data)
export const rdmReleaseDeleteApi = (id) => http.delete(`/api/rdm/dev/releases/${id}`)

export const rdmDevSummaryApi = (params) => http.get('/api/rdm/dev/summary', params)

/* ==================== 代码仓库（只读浏览 + 源码归档进文件管理） ==================== */
export const rdmGitReposApi       = (projectId) => http.get('/api/rdm/dev/git/repos', { projectId })
export const rdmGitRepoSaveApi    = (data) => http.post('/api/rdm/dev/git/repos', data)
export const rdmGitRepoDeleteApi  = (id) => http.delete(`/api/rdm/dev/git/repos/${id}`)
export const rdmGitRepoTestApi    = (id) => http.post(`/api/rdm/dev/git/repos/${id}/test`)
export const rdmGitRefsApi        = (id) => http.get(`/api/rdm/dev/git/repos/${id}/refs`)
export const rdmGitCommitsApi     = (id, ref, limit = 30) => http.get(`/api/rdm/dev/git/repos/${id}/commits`, { ref, limit })
export const rdmGitTreeApi        = (id, ref, path) => http.get(`/api/rdm/dev/git/repos/${id}/tree`, { ref, path })
export const rdmGitBlobApi        = (id, ref, path) => http.get(`/api/rdm/dev/git/repos/${id}/blob`, { ref, path })
export const rdmGitArchiveApi     = (id, data) => http.post(`/api/rdm/dev/git/repos/${id}/archive`, data)
export const rdmGitArchivesApi    = (params) => http.get('/api/rdm/dev/git/archives', params)
/* 提交分页与详情：读同步进库的 rdm_commit / rdm_commit_file，不依赖 Git 实时接口 */
export const rdmCommitPageApi      = (id, params) => http.get(`/api/rdm/dev/git/repos/${id}/commits/page`, params)
export const rdmCommitDetailApi    = (id, sha) => http.get(`/api/rdm/dev/git/repos/${id}/commits/${sha}`)

/* ==================== 提交联动 + 发布自动同步 ==================== */
export const rdmCommitLinksApi      = (params) => http.get('/api/rdm/git/commit-links', params)
export const rdmCommitSyncApi       = (repoId) => http.post('/api/rdm/git/commits/sync', null, { params: { repoId } })
export const rdmGitTagsApi          = (repoId) => http.get(`/api/rdm/git/repos/${repoId}/tags`)
export const rdmReleaseNotePreview  = (params) => http.get('/api/rdm/git/release-note/preview', params)
export const rdmReleaseSyncApi      = (data) => http.post('/api/rdm/dev/releases/sync', data)

/* ==================== 效能度量（燃尽图 / 速率 / 快照） ==================== */
export const rdmBurndownApi         = (iterationId) => http.get('/api/rdm/metrics/burndown', { iterationId })
export const rdmVelocityApi         = (params) => http.get('/api/rdm/metrics/velocity', params)
export const rdmConvergenceApi      = (params) => http.get('/api/rdm/metrics/convergence', params)
export const rdmCycleApi            = (params) => http.get('/api/rdm/metrics/cycle', params)
export const rdmCodeOverviewApi     = (params) => http.get('/api/rdm/metrics/code/overview', params)
export const rdmCodeAuthorsApi      = (params) => http.get('/api/rdm/metrics/code/authors', params)
export const rdmCodeHotspotApi      = (params) => http.get('/api/rdm/metrics/code/hotspot', params)
export const rdmCodeActivityApi     = (params) => http.get('/api/rdm/metrics/code/activity', params)
export const rdmCodeTypesApi        = (params) => http.get('/api/rdm/metrics/code/types', params)
export const rdmCodeEnrichApi       = () => http.post('/api/rdm/metrics/code/enrich')
export const rdmSnapshotApi         = () => http.post('/api/rdm/metrics/snapshot')

/* ==================== 项目任务看板 (任务管理 -> 项目任务) ==================== */
export const pmsTaskBoardProjectsApi   = () => http.get('/api/rdm/task-board/projects')
export const pmsTaskBoardListApi       = (params) => http.get('/api/rdm/task-board/list', params)
export const pmsTaskBoardDetailApi     = (taskId) => http.get(`/api/rdm/task-board/${taskId}`)
/* 任务关联全景：需求来源 / 关联缺陷 / 产出物 / 所属阶段，一屏看清这个活的来龙去脉 */
export const pmsTaskRelationsApi       = (taskId) => http.get(`/api/rdm/task-board/${taskId}/relations`)
export const pmsTaskSetStageApi        = (taskId, data) => http.put(`/api/rdm/task-board/${taskId}/stage`, data)
export const pmsTaskBatchStageApi      = (data) => http.post('/api/rdm/task-board/batch-stage', data)
export const pmsTaskProgressApi        = (taskId, data) => http.post(`/api/rdm/task-board/${taskId}/progress`, data)
export const pmsTaskHistoryApi         = (taskId) => http.get(`/api/rdm/task-board/${taskId}/history`)
export const pmsTaskBatchArchiveApi    = (data) => http.post('/api/rdm/task-board/batch-archive', data)
export const pmsTaskBatchAssignApi     = (data) => http.post('/api/rdm/task-board/batch-assign', data)
/* 任务附件：先调 fileUploadApi 拿 fileId，再挂到任务上；移除只解绑不删文件中心的文件 */
export const pmsTaskFilesApi           = (taskId) => http.get(`/api/rdm/task-board/${taskId}/files`)
export const pmsTaskAddFileApi         = (taskId, fileId, category = 'DOC') =>
  http.post(`/api/rdm/task-board/${taskId}/files`, { fileId, category })
export const pmsTaskRemoveFileApi      = (taskId, fileId) => http.delete(`/api/rdm/task-board/${taskId}/files/${fileId}`)

/* ==================== 测试管理（用例库 / 测试计划 / 执行） ==================== */
export const rdmTestCasesApi         = (params) => http.get('/api/rdm/test/cases', params)
export const rdmTestCaseAddApi       = (data) => http.post('/api/rdm/test/cases', data)
export const rdmTestCaseUpdateApi    = (id, data) => http.put(`/api/rdm/test/cases/${id}`, data)
export const rdmTestCaseDeleteApi    = (id) => http.delete(`/api/rdm/test/cases/${id}`)
export const rdmTestPlansApi         = (params) => http.get('/api/rdm/test/plans', params)
export const rdmTestPlanAddApi       = (data) => http.post('/api/rdm/test/plans', data)
export const rdmTestPlanUpdateApi    = (id, data) => http.put(`/api/rdm/test/plans/${id}`, data)
export const rdmTestPlanDeleteApi    = (id) => http.delete(`/api/rdm/test/plans/${id}`)
export const rdmTestPlanLinkApi      = (id, data) => http.post(`/api/rdm/test/plans/${id}/cases`, data)
export const rdmTestPlanCaseRemoveApi= (id, caseId) => http.delete(`/api/rdm/test/plans/${id}/cases/${caseId}`)
export const rdmTestPlanCasesApi     = (id) => http.get(`/api/rdm/test/plans/${id}/cases`)
export const rdmTestExecuteApi       = (planId, data) => http.post(`/api/rdm/test/plans/${planId}/executions`, data)
export const rdmTestSummaryApi       = (params) => http.get('/api/rdm/test/summary', params)

/* ==================== 看板与审批 ==================== */
export const pmsOverviewApi      = () => http.get('/api/rdm/dashboard/overview')
export const pmsRankingApi       = () => http.get('/api/rdm/dashboard/ranking')
export const pmsProjectCardApi   = (id) => http.get(`/api/rdm/dashboard/project/${id}`)
export const pmsRequirementStructureApi = () => http.get('/api/rdm/dashboard/requirement-structure')
export const pmsSyncApprovalApi  = () => http.post('/api/rdm/dashboard/sync-approval')
export const pmsApprovalStartApi = (bizType, data) => http.post(`/api/rdm/approval/start/${bizType}`, data)
export const pmsApprovalMetaApi  = () => http.get('/api/rdm/approval/meta')

/* ==================== 项目生命周期（阶段 / 门禁 / 产出物 / 追溯链） ==================== */
export const rdmStageTimelineApi     = (projectId) => http.get(`/api/rdm/project/${projectId}/stages`)
export const rdmStageInitApi         = (projectId, template) => http.post(`/api/rdm/project/${projectId}/stages/init`, null, { params: { template } })
export const rdmStageRecheckApi      = (projectId) => http.post(`/api/rdm/project/${projectId}/stages/recheck`)
export const rdmStageDetailApi       = (stageId) => http.get(`/api/rdm/stages/${stageId}`)
export const rdmStageObjectsApi      = (stageId) => http.get(`/api/rdm/stages/${stageId}/objects`)
export const rdmDeliverableAddApi    = (stageId, data) => http.post(`/api/rdm/stages/${stageId}/deliverables`, data)
/* 从任务登记产出物：阶段归属由任务带出，员工不用先去找阶段 */
export const rdmTaskDeliverableAddApi = (taskId, data) => http.post(`/api/rdm/tasks/${taskId}/deliverables`, data)
export const rdmDeliverableSubmitApi = (id) => http.post(`/api/rdm/deliverables/${id}/submit`)
export const rdmDeliverableApproveApi= (id, data) => http.post(`/api/rdm/deliverables/${id}/approve`, data)
export const rdmDeliverableDeleteApi = (id) => http.delete(`/api/rdm/deliverables/${id}`)
/* 我的交付物（我提交/负责的，被打回的排最前） / 待我审批（我是项目经理的项目） / 版本留档 */
export const rdmDeliverableMineApi     = () => http.get('/api/rdm/deliverables/mine')
export const rdmDeliverablePendingApi  = () => http.get('/api/rdm/deliverables/pending')
export const rdmDeliverableReviewedApi = () => http.get('/api/rdm/deliverables/reviewed')
/* 换附件：草稿/被打回时可更换，审批中或已归档后端会拒绝；解绑只解除关联，不删文件中心的文件 */
export const rdmDeliverableAddFileApi    = (id, fileId) => http.post(`/api/rdm/deliverables/${id}/files`, { fileId })
export const rdmDeliverableRemoveFileApi = (id, fileId) => http.delete(`/api/rdm/deliverables/${id}/files/${fileId}`)
export const rdmDeliverableVersionsApi = (id) => http.get(`/api/rdm/deliverables/${id}/versions`)
/* 逾期处置：台账（项目层按基线、任务层按当前计划）、改期留痕、预警扫描与认领 */
export const rdmOverdueLedgerApi     = (projectId) => http.get('/api/rdm/overdue/ledger', { params: { projectId } })
export const rdmTaskRescheduleApi    = (id, data) => http.post(`/api/rdm/tasks/${id}/reschedule`, data)
export const rdmTaskRescheduleLogApi = (id) => http.get(`/api/rdm/tasks/${id}/reschedule-log`)
export const rdmOverdueScanApi       = () => http.post('/api/rdm/overdue/scan')
export const rdmOverdueAlertsApi     = (status) => http.get('/api/rdm/overdue/alerts', { params: { status } })
export const rdmOverdueAckApi        = (id) => http.post(`/api/rdm/overdue/alerts/${id}/ack`)
/* 挂起四要素：原因/恢复条件/责任人/搁置成本，挂起是处置不是不管了 */
export const rdmProjectSuspendApi  = (id, data) => http.put(`/api/rdm/project/${id}/suspend`, data)
/* 延期申请：改基线必须走审批，通过才改计划并冻结新基线 */
export const rdmDelayApplyApi      = (id, data) => http.post(`/api/rdm/project/${id}/delay-request`, data)
export const rdmDelayListApi       = (id) => http.get(`/api/rdm/project/${id}/delay-request`)
export const rdmDelayApproveApi    = (reqId, data) => http.post(`/api/rdm/project/delay-request/${reqId}/approve`, data)
export const rdmDelayRejectApi     = (reqId, data) => http.post(`/api/rdm/project/delay-request/${reqId}/reject`, data)
/* 台账洞察：卡片的趋势、比率、排行全由后端算好，前端只渲染 */
export const rdmOverdueInsightApi   = () => http.get('/api/rdm/overdue/insight')
export const rdmPerfInsightApi      = () => http.get('/api/rdm/perf/insight')
/* 分级处置留痕：追赶/改期/砍范围/挂起/终止，记录的是「谁在什么时候用什么方案处置」 */
export const rdmOverdueActionAddApi  = (data) => http.post('/api/rdm/overdue/actions', data)
export const rdmOverdueActionsApi    = (bizType, bizId) => http.get('/api/rdm/overdue/actions', { params: { bizType, bizId } })
export const rdmOverdueResolveApi    = (id, data) => http.post(`/api/rdm/overdue/actions/${id}/resolve`, data)
/* 考核台账：只出数据不算分，供管理层人工评议 */
export const rdmPerfOwnerApi         = () => http.get('/api/rdm/perf/owner')
export const rdmPerfDeptApi          = () => http.get('/api/rdm/perf/dept')
export const rdmPerfDetailApi        = (ownerId) => http.get('/api/rdm/perf/detail', { params: { ownerId } })
/* 逾期根因认定：豁免的唯一依据 */
export const rdmTaskRootCauseApi     = (id, data) => http.post(`/api/rdm/tasks/${id}/root-cause`, data)
/* 阶段计划调整：改完后端自动冻结新基线 */
export const rdmStagePlanApi         = (id, data) => http.put(`/api/rdm/stages/${id}/plan`, data)

export const rdmTraceLinkApi         = (projectId, data) => http.post(`/api/rdm/project/${projectId}/trace/link`, data)
export const rdmTraceUnlinkApi       = (projectId, data) => http.post(`/api/rdm/project/${projectId}/trace/unlink`, data)
export const rdmTraceMatrixApi       = (projectId) => http.get(`/api/rdm/project/${projectId}/trace/matrix`)

/* ==================== 设计文档 + 统一评审 ==================== */
export const rdmDesignTypesApi        = () => http.get('/api/rdm/design/types')
export const rdmDesignListApi         = (params) => http.get('/api/rdm/design', params)
export const rdmDesignDetailApi       = (id) => http.get(`/api/rdm/design/${id}`)
export const rdmDesignAddApi          = (data) => http.post('/api/rdm/design', data)
export const rdmDesignUpdateApi       = (id, data) => http.put(`/api/rdm/design/${id}`, data)
export const rdmDesignObsoleteApi     = (id, data) => http.post(`/api/rdm/design/${id}/obsolete`, data)
export const rdmDesignDeleteApi       = (id) => http.delete(`/api/rdm/design/${id}`)
export const rdmDesignLinkableApi     = (id) => http.get(`/api/rdm/design/${id}/linkable-requirements`)
export const rdmDesignLinkReqApi      = (id, data) => http.post(`/api/rdm/design/${id}/requirement`, data)
export const rdmDesignUnlinkReqApi    = (id, reqId) => http.delete(`/api/rdm/design/${id}/requirement/${reqId}`)
export const rdmDesignStartReviewApi  = (id, data) => http.post(`/api/rdm/design/${id}/review`, data)

export const rdmReviewDetailApi       = (id) => http.get(`/api/rdm/review/${id}`)
export const rdmReviewListApi         = (targetType, targetId) => http.get(`/api/rdm/review/target/${targetType}/${targetId}`)
export const rdmReviewAddItemApi      = (id, data) => http.post(`/api/rdm/review/${id}/items`, data)
export const rdmReviewResolveApi      = (itemId, data) => http.post(`/api/rdm/review/items/${itemId}/resolve`, data)
export const rdmReviewCloseApi        = (itemId) => http.post(`/api/rdm/review/items/${itemId}/close`)
export const rdmReviewWaveApi         = (itemId, data) => http.post(`/api/rdm/review/items/${itemId}/wave`, data)
export const rdmReviewRemoveItemApi   = (itemId) => http.delete(`/api/rdm/review/items/${itemId}`)
export const rdmReviewConcludeApi     = (id, data) => http.post(`/api/rdm/review/${id}/conclude`, data)

/* ==================== 合并请求 + 代码评审 ==================== */
export const rdmMrListApi          = (params) => http.get('/api/rdm/mr', params)
export const rdmMrDetailApi        = (id) => http.get(`/api/rdm/mr/${id}`)
export const rdmMrAddApi           = (data) => http.post('/api/rdm/mr', data)
export const rdmMrUpdateApi        = (id, data) => http.put(`/api/rdm/mr/${id}`, data)
export const rdmMrStartReviewApi   = (id, data) => http.post(`/api/rdm/mr/${id}/review`, data)
export const rdmMrMergeApi         = (id) => http.post(`/api/rdm/mr/${id}/merge`)
export const rdmMrCloseApi         = (id, data) => http.post(`/api/rdm/mr/${id}/close`, data)
export const rdmMrDeleteApi        = (id) => http.delete(`/api/rdm/mr/${id}`)
export const rdmMrLinkReqApi       = (id, data) => http.post(`/api/rdm/mr/${id}/requirement`, data)
export const rdmMrUnlinkReqApi     = (id, reqId) => http.delete(`/api/rdm/mr/${id}/requirement/${reqId}`)

/* ==================== 部署运维（环境 / 部署 / 外部事件） ==================== */
export const rdmEnvListApi         = (projectId) => http.get('/api/rdm/deploy/env', { projectId })
export const rdmEnvAddApi          = (data) => http.post('/api/rdm/deploy/env', data)
export const rdmEnvUpdateApi       = (id, data) => http.put(`/api/rdm/deploy/env/${id}`, data)
export const rdmEnvDeleteApi       = (id) => http.delete(`/api/rdm/deploy/env/${id}`)
export const rdmDeployListApi      = (params) => http.get('/api/rdm/deploy', params)
export const rdmDeployAddApi       = (data) => http.post('/api/rdm/deploy', data)
export const rdmDeployFinishApi    = (id, data) => http.post(`/api/rdm/deploy/${id}/finish`, data)
export const rdmDeployRollbackApi  = (id, data) => http.post(`/api/rdm/deploy/${id}/rollback`, data)
export const rdmDeployDeleteApi    = (id) => http.delete(`/api/rdm/deploy/${id}`)
export const rdmEventListApi       = (params) => http.get('/api/rdm/deploy/events', params)

/* ==================== 运维闭环（故障 / 工单 / 告警） ==================== */
export const rdmIncidentListApi        = (params) => http.get('/api/rdm/ops/incidents', params)
export const rdmIncidentDetailApi      = (id) => http.get(`/api/rdm/ops/incidents/${id}`)
export const rdmIncidentAddApi         = (data) => http.post('/api/rdm/ops/incidents', data)
export const rdmIncidentUpdateApi      = (id, data) => http.put(`/api/rdm/ops/incidents/${id}`, data)
export const rdmIncidentMitigateApi    = (id, data) => http.post(`/api/rdm/ops/incidents/${id}/mitigate`, data)
export const rdmIncidentRecoverApi     = (id, data) => http.post(`/api/rdm/ops/incidents/${id}/recover`, data)
export const rdmIncidentCloseApi       = (id, data) => http.post(`/api/rdm/ops/incidents/${id}/close`, data)
export const rdmIncidentDeleteApi      = (id) => http.delete(`/api/rdm/ops/incidents/${id}`)

export const rdmTicketListApi          = (params) => http.get('/api/rdm/ops/tickets', params)
export const rdmTicketDetailApi        = (id) => http.get(`/api/rdm/ops/tickets/${id}`)
export const rdmTicketAddApi           = (data) => http.post('/api/rdm/ops/tickets', data)
export const rdmTicketUpdateApi        = (id, data) => http.put(`/api/rdm/ops/tickets/${id}`, data)
export const rdmTicketStartApi         = (id) => http.post(`/api/rdm/ops/tickets/${id}/start`)
export const rdmTicketResolveApi       = (id, data) => http.post(`/api/rdm/ops/tickets/${id}/resolve`, data)
export const rdmTicketCloseApi         = (id) => http.post(`/api/rdm/ops/tickets/${id}/close`)
export const rdmTicketDeleteApi        = (id) => http.delete(`/api/rdm/ops/tickets/${id}`)
export const rdmTicketFromAlertApi     = (alertId, data) => http.post(`/api/rdm/ops/tickets/from-alert/${alertId}`, data)

export const rdmAlertListApi           = (params) => http.get('/api/rdm/ops/alerts', params)
export const rdmAlertAddApi            = (data) => http.post('/api/rdm/ops/alerts', data)
export const rdmAlertAckApi            = (id) => http.post(`/api/rdm/ops/alerts/${id}/ack`)
export const rdmAlertResolveApi        = (id) => http.post(`/api/rdm/ops/alerts/${id}/resolve`)
export const rdmAlertDeleteApi         = (id) => http.delete(`/api/rdm/ops/alerts/${id}`)

/* ==================== 结项归档 ==================== */
export const rdmClosureDetailApi       = (projectId) => http.get('/api/rdm/closure', { projectId })
export const rdmClosureSaveApi         = (data) => http.post('/api/rdm/closure', data)
export const rdmClosureReviewApi       = (data) => http.post('/api/rdm/closure/review', data)
export const rdmClosureArchiveApi      = (data) => http.post('/api/rdm/closure/archive', data)

/* ==================== 发布评审 ==================== */
export const rdmReleaseDetailApi       = (id) => http.get(`/api/rdm/dev/releases/${id}/detail`)
export const rdmReleaseReviewApi       = (id, data) => http.post(`/api/rdm/dev/releases/${id}/review`, data)

/* ==================== 我的待办 ==================== */
export const rdmMyWorkApi             = () => http.get('/api/rdm/my/work')
