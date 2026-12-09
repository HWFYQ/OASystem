import { http } from '@/utils/request'

/**
 * 通知公告 API
 * 后端 Controller @RequestMapping("/api/notice")
 * —— 修正：移除错误的重复 /notice 路径段
 */

export const noticeListApi = (params) => http.get('/api/notice/list', params)
export const noticePageApi = (params) => http.get('/api/notice/page', params)
export const noticeDetailApi = (id, userId) => http.get(`/api/notice/${id}`, { userId })
// 字典（notice_type / notice_status）由后端从 aoa_dict 读取，前端不硬编码
export const noticeDictApi = (model) => http.get(`/api/notice/dict/${model}`)
// 网关的 RewritePath 规则需要至少一个子路径，避免根路径 /api/notice 无法匹配路由。
export const noticeAddApi = (data) => http.post('/api/notice/create', data)
export const noticeUpdateApi = (data) => http.put('/api/notice/update', data)
export const noticeDeleteApi = (id) => http.delete(`/api/notice/${id}`)

// 标为已读 / 全部标已读 / 未读数
export const noticeMarkReadApi   = (id, userId) => http.put(`/api/notice/${id}/read`, null, { params: { userId } })
export const noticeReadAllApi    = (userId) => http.put('/api/notice/readAll', null, { params: { userId } })
// config 可传 { silent: true }：顶栏未读徽标属后台拉取，失败不应弹全局提示
export const noticeUnreadCountApi = (userId, config) => http.get('/api/notice/unreadCount', { userId }, config)
