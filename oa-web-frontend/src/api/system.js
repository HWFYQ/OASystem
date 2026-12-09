import { http } from '@/utils/request'

/** 系统服务 API */

// --- 用户登录 & 信息 ---
export const loginApi = (data) => http.post('/api/system/user/login', data)
export const registerApi = (data) => http.post('/api/system/user/register', data)
export const captchaApi = () => http.get('/api/system/user/captcha')
export const getUserInfoApi = (userName) => http.get('/api/system/user/byName', { userName })
export const getUserMenusApi = (userId) => http.get(`/api/system/user/${userId}/menus`, undefined, { silent: true })
export const changePwdApi = (id, oldPwd, newPwd) => http.put(`/api/system/user/${id}/password`, null, { params: { oldPwd, newPwd } })

// --- 用户管理 ---
export const userPageApi = (params) => http.get('/api/system/user/page', params)
export const userDetailApi = (id) => http.get(`/api/system/user/${id}`)
export const userAddApi = (data) => http.post('/api/system/user', data)
export const userUpdateApi = (data) => http.put('/api/system/user', data)
export const userDeleteApi = (id) => http.delete(`/api/system/user/${id}`)
export const userResetPasswordApi = (id, password) => http.put(`/api/system/user/${id}/reset-password`, { password })
export const userByDeptApi = (deptId) => http.get('/api/system/user/byDept', { deptId })
export const userOptionsApi = () => http.get('/api/system/user/options')
export const registrationPageApi = (params) => http.get('/api/system/user/registration/page', params)
export const registrationReviewApi = (id, data) => http.put(`/api/system/user/registration/${id}/review`, data)
// 待审核注册申请数：侧栏「注册审批」徽标，与顶栏消息中心共用同一份轮询数据
export const registrationPendingCountApi = () => http.get('/api/system/user/registration/pending-count', undefined, { silent: true })
export const userRolesApi = (id) => http.get(`/api/system/user/${id}/roles`)
export const userSaveRolesApi = (id, roleIds) => http.put(`/api/system/user/${id}/roles`, roleIds)

// --- 员工信息上传与审核 ---
export const employeePageApi = (params) => http.get('/api/system/employee/page', params)
export const employeeStructureApi = (params) => http.get('/api/system/employee/structure', params)
// 顶部统计卡片（在册员工 / 覆盖部门 / 待审核），口径全部由后端计算
export const employeeOverviewApi = () => http.get('/api/system/employee/overview')
export const employeeImportApi = (file, onProgress) => http.upload('/api/system/employee/import', file, onProgress)
export const employeeReviewApi = (id, data) => http.put(`/api/system/employee/${id}/review`, data)
export const employeeWithdrawApi = (id) => http.put(`/api/system/employee/${id}/withdraw`)
export const employeeDeleteApi = (id) => http.delete(`/api/system/employee/${id}`)
export const employeeTemplateApi = () => http.download('/api/system/employee/template')

// --- 部门 ---
export const deptListApi = () => http.get('/api/system/dept/list')
export const deptDetailApi = (id) => http.get(`/api/system/dept/${id}`)
export const deptManagerListApi = () => http.get('/api/system/dept/managers')
export const deptAddApi = (data) => http.post('/api/system/dept', data)
export const deptUpdateApi = (data) => http.put('/api/system/dept', data)
export const deptDeleteApi = (id) => http.delete(`/api/system/dept/${id}`)

// --- 跨部门协作授权 ---
export const collabListApi = () => http.get('/api/system/dept-collaboration/list')
export const collabAddApi = (data) => http.post('/api/system/dept-collaboration', data)
export const collabUpdateApi = (data) => http.put('/api/system/dept-collaboration', data)
export const collabStatusApi = (id, status) => http.put(`/api/system/dept-collaboration/${id}/status`, { status })
export const collabDeleteApi = (id) => http.delete(`/api/system/dept-collaboration/${id}`)

// --- 角色 ---
export const roleListApi = () => http.get('/api/system/role/list')
export const roleDetailApi = (id) => http.get(`/api/system/role/${id}`)
export const roleAddApi = (data) => http.post('/api/system/role', data)
export const roleUpdateApi = (data) => http.put('/api/system/role', data)
export const roleDeleteApi = (id) => http.delete(`/api/system/role/${id}`)
export const rolePowersApi = (id) => http.get(`/api/system/role/${id}/powers`)
export const roleSavePowersApi = (id, data) => http.post(`/api/system/role/${id}/powers`, data)
export const permissionListApi = () => http.get('/api/system/permission/list')
export const rolePermissionsApi = (id) => http.get(`/api/system/permission/role/${id}`)
export const roleSavePermissionsApi = (id, codes) => http.put(`/api/system/permission/role/${id}`, codes)
export const permissionTestOverviewApi = () => http.get('/api/system/permission/test/overview')
export const permissionTestCatalogApi = () => http.get('/api/system/permission/test/catalog')
export const permissionTestCheckApi = (permissionCode) => http.get('/api/system/permission/test/check', { permissionCode })
export const permissionTestRoleCheckApi = (roleId, permissionCode) => http.get('/api/system/permission/test/role-check', { roleId, permissionCode })
export const permissionTestRunApi = (data) => http.post('/api/system/permission/test/run', data)
export const permissionTestActionApi = (action) => http.post(`/api/system/permission/test/action/${action}`)

// --- 职位 ---
export const positionListApi = () => http.get('/api/system/position/list')
export const positionByDeptApi = (deptId) => http.get('/api/system/position/byDept', { deptId })

// --- 菜单 ---
export const menuListApi = () => http.get('/api/system/menu/list')
export const menuAddApi = (data) => http.post('/api/system/menu', data)
export const menuUpdateApi = (data) => http.put('/api/system/menu', data)
export const menuDeleteApi = (id) => http.delete(`/api/system/menu/${id}`)

// --- 系统状态 / 类型 ---
export const statusAllApi = () => http.get('/api/system/sys/status/all')
export const statusByModelApi = (model) => http.get('/api/system/sys/status', { model })
export const typeAllApi = () => http.get('/api/system/sys/type/all')
export const typeByModelApi = (model) => http.get('/api/system/sys/type', { model })

// --- 系统参数与界面个性化（平台治理） ---
export const settingListApi = (group) => http.get('/api/system/setting/list', { group })
export const settingMapApi = (group) => http.get('/api/system/setting/map', { group })
export const settingSaveApi = (values) => http.put('/api/system/setting', values)
export const settingPublicApi = () => http.get('/api/system/setting/public', undefined, { silent: true })
export const settingApplyPresetApi = (preset) => http.put(`/api/system/setting/preset/${preset}`)

// --- 审计日志（平台治理） ---
export const auditPageApi = (params) => http.get('/api/system/audit/page', params)
export const auditOverviewApi = (params) => http.get('/api/system/audit/overview', params)
export const auditDetailApi = (id) => http.get(`/api/system/audit/${id}`)
export const auditOptionsApi = () => http.get('/api/system/audit/options')
export const auditExportApi = (params) => http.download('/api/system/audit/export', params)

// --- 工作台统计（所有登录角色可用，不含治理权限校验） ---
export const workspaceSummaryApi = () => http.get('/api/system/workspace/summary')
// 首页概览：四张统计卡片的数值 + 迷你图序列，聚合口径全部在后端
export const workspaceOverviewApi = () => http.get('/api/system/workspace/overview')
export const workspaceUsersApi = () => http.get('/api/system/workspace/users')
export const platformDashboardApi = (days = 7) => http.get('/api/system/workspace/platform', { days })
// silent：后台静默刷新权限码，失败不弹全局提示
export const workspacePermissionsApi = () => http.get('/api/system/workspace/permissions', undefined, { silent: true })

// --- 用户主题偏好（本地兜底，兼容 settings.js 导入） ---
// 主题偏好持久化在 aoa_user.user_theme，后端是唯一来源，换账号/重新登录后跟随账号
export const userThemeApi = () => http.get('/api/system/user/theme')
export const userThemeSaveApi = (theme) => http.put('/api/system/user/theme', { theme })

// --- 办公用品类别（仅行政专员） ---
export const officeSupplyCategoriesApi = () => http.get('/api/system/office-supplies/categories')
export const officeSupplyPageApi = (params) => http.get('/api/system/office-supplies/page', params)
export const officeSupplyCreateApi = (data) => http.post('/api/system/office-supplies', data)
export const officeSupplyUpdateApi = (id, data) => http.put(`/api/system/office-supplies/${id}`, data)
export const officeSupplyDeleteApi = (id) => http.delete(`/api/system/office-supplies/${id}`)
export const officeSupplyBatchDeleteApi = (ids) => http.post('/api/system/office-supplies/batch-delete', ids)
export const officeSupplyStockInApi = (id, data) => http.post(`/api/system/office-supplies/${id}/stock-in`, data)
export const officeSupplyImportApi = (file, onProgress) => http.upload('/api/system/office-supplies/import', file, onProgress)
export const officeSupplyExportApi = (params) => http.download('/api/system/office-supplies/export', params)

// --- 会议室信息 ---
export const meetingRoomListApi = () => http.get('/api/system/meeting-rooms/list')
export const meetingRoomPageApi = (params) => http.get('/api/system/meeting-rooms/page', params)
export const meetingRoomCreateApi = (data) => http.post('/api/system/meeting-rooms', data)
export const meetingRoomUpdateApi = (id, data) => http.put(`/api/system/meeting-rooms/${id}`, data)
export const meetingRoomDeleteApi = (id) => http.delete(`/api/system/meeting-rooms/${id}`)
export const meetingRoomBatchDeleteApi = (ids) => http.post('/api/system/meeting-rooms/batch-delete', ids)
export const meetingRoomExportApi = (params) => http.download('/api/system/meeting-rooms/export', params)
export const meetingRoomDevicesApi = (roomId) => http.get(`/api/system/meeting-rooms/${roomId}/devices`)
export const meetingRoomDevicesSaveApi = (roomId, data) => http.put(`/api/system/meeting-rooms/${roomId}/devices`, data)
export const meetingDeviceSummaryApi = () => http.get('/api/system/meeting-rooms/devices')

// --- 会议助手（会议预定 / 冲突检测 / AI 纪要）---
// 演示功能7：后端 oa-cloud-system，数据表 aoa_meeting / aoa_meeting_invite / aoa_meeting_room
// 线上会议：live/invites 我的邀请、live/resolve 按会议号解析入会、live/end-now 管理员强制关停
export const meetingPageApi = (params) => http.get('/api/system/meetings/page', params)
export const meetingDetailApi = (id) => http.get(`/api/system/meetings/${id}`)
export const meetingCreateApi = (data) => http.post('/api/system/meetings', data)
export const meetingUpdateApi = (id, data) => http.put(`/api/system/meetings/${id}`, data)
export const meetingCancelApi = (id) => http.delete(`/api/system/meetings/${id}`)
export const meetingConflictsApi = (params) => http.get('/api/system/meetings/conflicts', params)
export const meetingGenerateMinutesApi = (id, data) => http.post(`/api/system/meetings/${id}/generate-minutes`, data)
export const meetingTimelineApi = (date) => http.get('/api/system/meetings/timeline', { date })
export const meetingConflictPairsApi = (date) => http.get('/api/system/meetings/conflict-pairs', { date })
export const meetingUpcomingApi = () => http.get('/api/system/meetings/upcoming')
// 线上会议邀请：侧栏徽标计数 + 「线上参会」页的邀请列表
export const meetingLiveInvitesApi = () => http.get('/api/system/meetings/live/invites')
export const meetingLiveInviteCountApi = () => http.get('/api/system/meetings/live/invite-count', undefined, { silent: true })
// 未结束的线上会议数：会议管理父菜单 / 线上会议页签角标，会议结束自动归零
export const meetingLiveActiveCountApi = () => http.get('/api/system/meetings/live/active-count', undefined, { silent: true })
export const meetingInviteReadApi = (meetingId) => http.post(`/api/system/meetings/${meetingId}/invite/read`)
export const meetingLiveResolveApi = (no) => http.get('/api/system/meetings/live/resolve', { no })
// 管理员治理：线上会议台账（只读）与强制关停
export const meetingLiveAdminPageApi = (params) => http.get('/api/system/meetings/live/admin/page', params)
export const meetingLiveEndNowApi = (id) => http.post(`/api/system/meetings/${id}/live/end-now`)

// --- 自动化规则（可视化 IFTTT）---
export const automationRuleOptionsApi = () => http.get('/api/system/automation-rules/options')
export const automationRulePageApi = (params) => http.get('/api/system/automation-rules/page', params)
export const automationRuleCreateApi = (data) => http.post('/api/system/automation-rules', data)
export const automationRuleUpdateApi = (id, data) => http.put(`/api/system/automation-rules/${id}`, data)
export const automationRuleDeleteApi = (id) => http.delete(`/api/system/automation-rules/${id}`)
export const automationRuleToggleApi = (id, enabled) => http.put(`/api/system/automation-rules/${id}/enabled`, null, { params: { enabled } })
export const automationRuleRunApi = (id) => http.post(`/api/system/automation-rules/${id}/run`)
export const automationRuleLogsApi = (id, limit) => http.get(`/api/system/automation-rules/${id}/logs`, { limit })
