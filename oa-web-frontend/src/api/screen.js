import { http } from '@/utils/request'

/**
 * 数据大屏：视图配置 + 五个大聚合接口 + 实时流水。
 *
 * <p>所有接口都支持 <code>range</code>：取值由后端 <code>/profile</code> 的 ranges 下发
 * （realtime/today/week/month/year），窗口边界与趋势粒度由后端计算，前端不传时后端走默认值。</p>
 */

/** 视图配置：view(ORG/DEPT/SELF) + 抬头 + 当前用户 + 可见屏列表 + 可选时间维度，后端按角色数据范围下发 */
export const screenProfileApi = () => http.get('/api/screen/profile')

export const screenOverviewApi = (range) => http.get('/api/screen/overview', { range })
export const screenApprovalApi = (range) => http.get('/api/screen/approval', { range })
export const screenAttendanceApi = (range) => http.get('/api/screen/attendance', { range })
export const screenAiApi = (range) => http.get('/api/screen/ai', { range })
/** 系统治理屏：仅全公司数据范围返回数据，其余返回 allowed=false */
export const screenGovernanceApi = (range) => http.get('/api/screen/governance', { range })
export const screenStreamApi = (limit = 20) => http.get('/api/screen/stream', { limit })
