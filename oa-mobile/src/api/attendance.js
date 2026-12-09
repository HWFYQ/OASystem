import { get, post, del } from '@/utils/request'

/** 考勤与日程（oa-cloud-attendance） */
export const attendApi = (data) => post('/api/attendance/attend', data)
export const monthAttendsApi = (userId, year, month) =>
  get('/api/attendance/attend/month', { userId, year, month })
export const monthAttendStatsApi = (userId, year, month) =>
  get('/api/attendance/attend/month/stats', { userId, year, month })
export const attendanceSettingApi = () => get('/api/attendance/attend/setting')

// 日程
export const scheduleUserApi = (userId) => get(`/api/attendance/schedule/user/${userId}`)
export const scheduleAddApi = (data) => post('/api/attendance/schedule', data)
export const scheduleDeleteApi = (id) => del(`/api/attendance/schedule/${id}`)
