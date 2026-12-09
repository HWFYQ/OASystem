import { http } from '@/utils/request'

/**
 * 邮件服务 API
 * 后端：
 *   MailController    @RequestMapping("/api/mail")
 *   AccountController @RequestMapping("/api/mail/account") 或 @RequestMapping("/api/account") 双兼容
 * —— 修正：移除错误的重复 /mail 路径段
 */

const withUser = (userId, params) => ({ userId, ...(params || {}) })

// 邮件列表各文件夹（分页/关键字/筛选均由后端处理）
export const mailInboxApi   = (userId, params) => http.get('/api/mail/inbox',   withUser(userId, params))
export const mailSentApi    = (userId, params) => http.get('/api/mail/sent',    withUser(userId, params))
export const mailStarredApi = (userId, params) => http.get('/api/mail/starred', withUser(userId, params))
export const mailDeletedApi = (userId, params) => http.get('/api/mail/deleted', withUser(userId, params))
export const mailDraftApi   = (userId, params) => http.get('/api/mail/draft',   withUser(userId, params))

// 通用分页（type=文件夹 / keyword / filter=unread|attach / userId）
export const mailPageApi    = (params) => http.get('/api/mail/page', params)

// 详情 / 发送 / 删除
export const mailDetailApi = (id, userId) => http.get(`/api/mail/${id}`, { userId })
export const mailSendApi   = (data) => http.post('/api/mail/send', data)
export const mailDeleteApi = (id, userId) => http.delete(`/api/mail/${id}`, { userId })
export const mailPermanentDeleteApi = (id, userId) => http.delete(`/api/mail/${id}/permanent`, { userId })
export const mailBatchPermanentDeleteApi = (ids, userId) => http.post('/api/mail/batch-permanent-delete', { ids, userId })

// 未读数（config 可传 { silent: true }，供顶栏徽标等后台拉取使用）
// accountEmail 为当前选中的邮箱账号地址，不传表示统计全部账号
export const mailUnreadCountApi = (userId, config, accountEmail) =>
  http.get('/api/mail/unreadCount', { userId, accountEmail }, config)

// 邮件统计（概览页）：各文件夹数量 + 近7天收发趋势，全部由后端计算
export const mailStatsApi = (userId, accountEmail) => http.get('/api/mail/stats', { userId, accountEmail })

// 收件标已读 / 星标切换（reciver/recivers 双拼写 + POST 兼容）
export const mailReadApi  = (pkId)            => http.post(`/api/mail/reciver/${pkId}/read`)
export const mailStarApi  = (pkId, starred)   => http.post(`/api/mail/star`, null, { params: { pkId, starred } })

// 邮箱账号
export const mailAccountListApi     = (userId) => http.get('/api/mail/account/list', { userId })
export const mailAccountAddApi      = (data)   => http.post('/api/mail/account', data)
export const mailAccountUpdateApi   = (data)   => http.put('/api/mail/account',  data)
export const mailAccountDeleteApi   = (id)     => http.delete(`/api/mail/account/${id}`)
export const mailAccountDefaultApi  = (id, userId) => http.put(`/api/mail/account/${id}/default`, null, { params: { userId } })
export const mailAccountTestApi     = (id, userId) => http.post(`/api/mail/account/${id}/test`, null, { params: { userId } })
export const mailAccountTestReceiveApi = (id, userId) => http.post(`/api/mail/account/${id}/testReceive`, null, { params: { userId } })

// 收取外部邮件（IMAP 拉取进收件箱）
export const mailPullApi = (userId, accountId) => http.post('/api/mail/receive/pull', null, { params: { userId, accountId } })

// 邮件联系人（发件/抄送下拉）
export const mailContactsApi = (userId) => http.get('/api/system/user/contacts', { userId })
