import { http } from '@/utils/request'

/**
 * 文件 + 笔记服务 API（同属 oa-cloud-file 微服务）
 * 后端：
 *   FileController   @RequestMapping("/api/file")
 *   NoteController   @RequestMapping("/api/note")   (或同一Controller不同子路径)
 *   CatalogController @RequestMapping("/api/catalog") @RequestMapping("/api/file/note/catalog") 双兼容
 * —— 修正：移除错误的重复 /file 路径段；/api/file/note/* 也可用但统一改为 /api/note/*
 */

// ==================== 文件 ====================
/**
 * 双兼容：
 *   旧调用: fileListApi(userId)            → 传单个ID
 *   新调用: fileListApi({userId, ...params}) → 传完整对象
 * 避免页面传 params 对象时，真正的 userId 被嵌在第二层导致后端收不到（报"缺少必要参数userId"）
 */
const _isObj = v => v !== null && typeof v === 'object' && !Array.isArray(v)
export const fileListApi    = (p) => http.get('/api/file/list',  _isObj(p) ? p : { userId: p })
export const filePageApi    = (params) => http.get('/api/file/page',  params)
export const fileDetailApi  = (id)     => http.get(`/api/file/${id}`)
export const fileAddApi     = (data)   => http.post('/api/file', data)
export const fileDeleteApi  = (id)     => http.delete(`/api/file/${id}`)

// 上传 / 下载 （file_path 映射附件）
export const fileUploadApi     = (file, params, onProgress) => http.upload('/api/file/upload', file, onProgress, params)
export const fileDownloadApi   = (id) => http.download(`/api/file/download/${id}`)
export const filePreviewUrl    = (id) => `/api/file/preview/${id}`
export const fileRenameApi     = (id, name) => http.put(`/api/file/${id}/rename`, { name })

// 回收站
export const fileToTrashApi    = (id) => http.put(`/api/file/${id}/trash`)
export const fileRestoreApi    = (id) => http.put(`/api/file/${id}/restore`)
export const fileClearTrashApi = (userId = null) => http.delete('/api/file/trash/clear', { userId: userId == null ? 1 : userId })
export const fileShareApi      = (data) => http.post('/api/file/share', data)
export const fileSharedApi     = (userId) => http.get('/api/file/shared', { userId })
export const fileFavoriteApi   = (id, userId) => http.put(`/api/file/${id}/favorite`, null, { params: { userId } })
export const fileUnfavoriteApi = (id, userId) => http.delete(`/api/file/${id}/favorite`, { userId })
export const fileFavoritesApi  = (userId) => http.get('/api/file/favorites', { userId })
export const filePathListApi   = (userId) => http.get('/api/file/paths', { userId })
export const filePathAddApi    = (data) => http.post('/api/file/path', data)
export const filePathDeleteApi = (id) => http.delete(`/api/file/path/${id}`)
export const filePathRenameApi = (id, name) => http.put(`/api/file/path/${id}/rename`, { name })

// ==================== 笔记 ====================
export const noteListApi   = (p) => http.get('/api/note/list', _isObj(p) ? p : { userId: p })
export const notePageApi   = (params) => http.get('/api/note/page', params)
export const noteDetailApi = (id)     => http.get(`/api/note/${id}`)
// 网关 RewritePath 需要子路径，避免根路径 /api/note 无法被转发。
export const noteAddApi    = (data)   => http.post('/api/note/create', data)
export const noteUpdateApi = (data)   => http.put('/api/note/update', data)
export const noteDeleteApi = (id)     => http.delete(`/api/note/${id}`)

// 笔记目录（双路径兼容：主走标准/api/note/*，备用走/api/catalog/*）
export const noteCatalogListApi  = (userId) =>
  http.get('/api/note/catalogs', userId != null ? { userId } : {}).catch(() => http.get('/api/catalog/list', userId != null ? { userId } : {}))
export const catalogAddApi       = (data)      =>
  http.post('/api/note/catalog', data).catch(() => http.post('/api/catalog', data))
export const catalogUpdateApi    = (data)      =>
  http.put('/api/note/catalog', data).catch(() => http.put('/api/catalog', data))
export const catalogDeleteApi    = (id)        =>
  http.delete(`/api/note/catalog/${id}`).catch(() => http.delete(`/api/catalog/${id}`))
