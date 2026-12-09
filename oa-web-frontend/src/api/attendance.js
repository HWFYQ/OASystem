import { http } from '@/utils/request'

/** 考勤日程服务 API */

// 打卡
export const attendApi = (data, config) => http.post('/api/attendance/attend', data, config)
export const monthAttendsApi = (userId, year, month) => http.get('/api/attendance/attend/month', { userId, year, month })
export const monthAttendStatsApi = (userId, year, month) => http.get('/api/attendance/attend/month/stats', { userId, year, month })
export const attendPageApi = (params) => http.get('/api/attendance/attend/page', params)
export const attendanceSettingApi = () => http.get('/api/attendance/attend/setting')
export const updateAttendanceSettingApi = (data) => http.put('/api/attendance/attend/setting', data)
export const attendanceAdminOverviewApi = (days = 7) => http.get('/api/attendance/attend/setting/overview', { days })

// --- 旷工判定与人事预警（系统管理员） ---
export const attendanceAbsentScanApi = (date) => http.post('/api/attendance/attend/absent/scan', null, date ? { params: { date } } : {})
export const attendanceAbsentWarningCheckApi = () => http.post('/api/attendance/attend/absent/warnings/check')
export const attendanceAbsentWarningsApi = (days = 30) => http.get('/api/attendance/attend/absent/warnings', { days })

// --- 人事专员考勤管理 ---
export const attendanceRecordPageApi = (params) => http.get('/api/attendance/manage/records/page', params)
export const attendanceRecordCreateApi = (data) => http.post('/api/attendance/manage/records', data)
export const attendanceRecordUpdateApi = (id, data) => http.put(`/api/attendance/manage/records/${id}`, data)
export const attendanceRecordDeleteApi = (id) => http.delete(`/api/attendance/manage/records/${id}`)
export const attendanceRecordBatchDeleteApi = (ids) => http.post('/api/attendance/manage/records/batch-delete', ids)
export const attendanceRecordExportApi = (params) => http.download('/api/attendance/manage/records/export', params)
export const attendanceRecordImportApi = (formData) => http.post('/api/attendance/manage/records/import', formData, { headers: { 'Content-Type': 'multipart/form-data' } })
export const attendanceStatisticsOverviewApi = (params) => http.get('/api/attendance/manage/statistics/overview', params)
export const attendanceStatisticsPageApi = (params) => http.get('/api/attendance/manage/statistics/page', params)
export const attendanceStatisticsExportApi = (params) => http.download('/api/attendance/manage/statistics/export', params)
export const attendanceStatisticsDetailApi = (params) => http.get('/api/attendance/manage/statistics/detail', params)

// --- 定位未校验核验（人事专员核验，系统管理员只读） ---
export const attendanceVerifyPageApi = (params) => http.get('/api/attendance/manage/verify/page', params)
export const attendanceVerifyStatsApi = () => http.get('/api/attendance/manage/verify/stats')
export const attendanceVerifyHandleApi = (data) => http.post('/api/attendance/manage/verify/handle', data)

// --- 人脸打卡：底库录入/查询/删除（浏览器端提特征，后端只存向量） ---
export const faceStatusApi = () => http.get('/api/attendance/face/status')
export const faceEnrollApi = (data, config) => http.post('/api/attendance/face/enroll', data, config)
export const faceDeleteApi = (userId) => http.delete(`/api/attendance/face/${userId}`)

// --- 人脸管理（人事经理 / 人事专员，系统管理员兜底） ---
export const faceManageSummaryApi = () => http.get('/api/attendance/face/manage/summary')
export const faceManageListApi = (params) => http.get('/api/attendance/face/manage/list', params)
export const faceManageLogsApi = (params) => http.get('/api/attendance/face/manage/logs', params)
export const faceManageRemindApi = (data) => http.post('/api/attendance/face/manage/remind', data)
export const faceManageResetApi = (data) => http.post('/api/attendance/face/manage/reset', data)
export const faceManageRemoveApi = (data) => http.post('/api/attendance/face/manage/remove', data)

// 日程
export const scheduleUserApi = (userId) => http.get(`/api/attendance/schedule/user/${userId}`)
export const schedulePageApi = (params) => http.get('/api/attendance/schedule/page', params)
export const scheduleDetailApi = (id) => http.get(`/api/attendance/schedule/${id}`)
export const scheduleAddApi = (data) => http.post('/api/attendance/schedule', data)
export const scheduleUpdateApi = (data) => http.put('/api/attendance/schedule', data)
export const scheduleDeleteApi = (id) => http.delete(`/api/attendance/schedule/${id}`)

// 工作计划
export const planPageApi = (params) => http.get('/api/attendance/plan/page', params)
export const planUserApi = (userId) => http.get(`/api/attendance/plan/user/${userId}`)
export const planDetailApi = (id) => http.get(`/api/attendance/plan/${id}`)
export const planAddApi = (data) => http.post('/api/attendance/plan', data)
export const planUpdateApi = (data) => http.put('/api/attendance/plan', data)
export const planDeleteApi = (id) => http.delete(`/api/attendance/plan/${id}`)
export const planCommentApi = (id, comment) => http.post(`/api/attendance/plan/${id}/comment`, { comment })
