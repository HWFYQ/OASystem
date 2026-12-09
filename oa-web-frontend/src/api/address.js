import { http } from '@/utils/request'

/**
 * 通讯录 API
 * 后端 Controller @RequestMapping({"/api/address", "/api/address/address"})
 */

export const addressListApi = (userId) => http.get('/api/address/list', { userId })
export const addressPageApi = (params) => http.get('/api/address/page', params)
export const addressDetailApi = (id) => http.get(`/api/address/${id}`)
export const addressAddApi    = (data) => http.post('/api/address', data)
export const addressUpdateApi = (data) => http.put('/api/address',  data)
export const addressDeleteApi = (id)   => http.delete(`/api/address/${id}`)

// 分享 / 取消分享 / 分享记录 / 我分享给谁
// 后端 @RequestParam Long directorId 是必填参数名（不是 id），userId 传分享发起者
export const addressShareApi         = (directorId, shareUserId, userId = null) => http.post('/api/address/share', null, { params: { directorId, userId: userId ?? undefined, shareUserId } })
export const addressSharedToApi      = (userId)         => http.get('/api/address/sharedTo',           { userId })
export const addressShareRecordsApi  = (id)             => http.get(`/api/address/${id}/shareRecords`)
export const addressCancelShareApi   = (id, shareUserId) => http.delete('/api/address/cancelShare', null, { params: { id, shareUserId } })

/**
 * 公司（aoa_company）：联系人通过 company_id 关联，公司含类型/行业
 */
export const companyListApi   = (keyword) => http.get('/api/company/list', keyword ? { keyword } : {})
export const companyAddApi    = (data)    => http.post('/api/company', data)
export const companyUpdateApi = (data)    => http.put('/api/company', data)
export const companyDeleteApi = (id)      => http.delete(`/api/company/${id}`)

/**
 * 独立页【通讯录 → 分享记录】使用的全量分享列表
 * @param {number|null} userId 非空时仅返回该用户(作为owner)发起的分享记录；null = 返回所有用户分享
 */
export const addressShareAllRecordsApi = (userId) => http.get('/api/address/shareAllRecords', userId != null ? { userId } : {})
