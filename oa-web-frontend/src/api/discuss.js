import { http } from '@/utils/request'

/**
 * 讨论区 API（同属 oa-cloud-discuss 微服务）
 * 后端：
 *   DiscussController @RequestMapping("/api/discuss")  主题帖
 *   ReplyController   @RequestMapping("/api/reply")    回帖/回复（原 /discuss/reply/* 也双兼容）
 *   VoteController    @RequestMapping("/api/vote")     投票（原 /discuss/vote/* 也双兼容）
 * —— 修正：移除错误的重复 /discuss 路径段；reply/vote 提至 /api/reply/* /api/vote/* 同时保留旧URL兜底
 */

// ==================== 讨论主题帖 ====================
export const discussListApi   = ()       => http.get('/api/discuss/list')
export const discussPageApi   = (params) => http.get('/api/discuss/page', params)
export const discussDetailApi = (id, userId) => http.get(`/api/discuss/${id}`, { userId })
// 字典（discuss_type 等）由后端从 aoa_dict 读取，前端不硬编码
export const discussDictApi = (model) => http.get(`/api/discuss/dict/${model}`)
// 网关 RewritePath 需要子路径，避免根路径 /api/discuss 无法被转发。
export const discussAddApi    = (data)   => http.post('/api/discuss/create', data)
export const discussUpdateApi = (data)   => http.put('/api/discuss/update', data)
export const discussDeleteApi = (id)     => http.delete(`/api/discuss/${id}`)

// 置顶 / 点赞：后端 @PutMapping 置顶 + @PostMapping 点赞需带 userId
export const discussTopApi  = (id, top, userId) => http.put(`/api/discuss/${id}/top`, null, { params: { top: top ?? 1, userId } })
export const discussLoveApi = (id, userId)      => http.post(`/api/discuss/${id}/love`, null, { params: { userId } })
export const discussLoveCountApi = (id)         => http.get(`/api/discuss/${id}/loveCount`)

// ==================== 回复 / 评论 ====================
export const replyListApi     = (discussId, currentUserId) => http.get('/api/reply/list', { discussId, currentUserId })
// 后端 ReplyController 用 @RequestParam，优先用 /json 版走 JSON body（更通用）；保留原版兼容
export const replyAddApi      = (data)      => http.post('/api/reply/json', data)
export const replyDeleteApi   = (id)        => http.delete(`/api/reply/${id}`)
export const commentAddApi    = (data)      => http.post('/api/reply/comment/json', data)
export const commentDeleteApi = (id)        => http.delete(`/api/reply/comment/${id}`)
export const replyLoveApi     = (replyId)   => http.post(`/api/reply/${replyId}/love`)

// 旧URL双兼容备用导出（前端优先用上方标准路径；如果后端还没改，可在页面临时换用）
export const replyListApiOld     = (discussId) => http.get('/api/discuss/reply/list', { discussId })
export const replyAddApiOld      = (data)      => http.post('/api/discuss/reply', data)
export const replyDeleteApiOld   = (id)        => http.delete(`/api/discuss/reply/${id}`)
export const commentAddApiOld    = (data)      => http.post('/api/discuss/reply/comment', data)
export const commentDeleteApiOld = (id)        => http.delete(`/api/discuss/reply/comment/${id}`)

// ==================== 投票 ====================
// 后端 VoteController: GET /api/vote/discuss/{discussId} (主) + GET /api/vote/get?discussId= (兼容)
export const voteGetApi       = (discussId) =>
  http.get(`/api/vote/discuss/${discussId}`).catch(() => http.get('/api/vote/get', { discussId }))
// 展示结构（标题/是否多选/总票数/我投过的选项）由后端组装
export const voteViewApi      = (discussId, userId) => http.get(`/api/vote/view/${discussId}`, { userId })
// 优先走JSON body版（submit/json），字段optionIds/voteIds后端都兼容；fallback走@RequestParam版query参数
export const voteSubmitApi    = (data) =>
  http.post('/api/vote/submit/json', data).catch(() =>
    http.post('/api/vote/submit', null, { params: { userId: data.userId, discussId: data.discussId, voteIds: data.optionIds || data.voteIds } }))
export const voteRecordsApi   = (titleId) => http.get('/api/vote/records', { titleId })

// 旧URL双兼容备用
export const voteGetApiOld     = (discussId) => http.get('/api/discuss/vote/get',     { discussId })
export const voteSubmitApiOld  = (data)      => http.post('/api/discuss/vote/submit', data)
export const voteRecordsApiOld = (titleId)   => http.get('/api/discuss/vote/records', { titleId })
