import { http } from '@/utils/request'

/**
 * 合同模块（仿 RuoYi）：合同模板库 + 合同台账/起草
 * 后端 oa-cloud-rdm: /api/rdm/ct
 */

/* ==================== 合同模板 ==================== */
export const ctTemplatesApi     = (params) => http.get('/api/rdm/ct/templates', params)
export const ctTemplateApi      = (id) => http.get(`/api/rdm/ct/templates/${id}`)
export const ctTemplateAddApi   = (data) => http.post('/api/rdm/ct/templates', data)
export const ctTemplateUpdateApi = (data) => http.put('/api/rdm/ct/templates', data)
export const ctTemplateDeleteApi = (id) => http.delete(`/api/rdm/ct/templates/${id}`)

/* ==================== 合同台账/起草 ==================== */
export const ctDocsApi          = (params) => http.get('/api/rdm/ct/docs', params)
export const ctDocApi           = (id) => http.get(`/api/rdm/ct/docs/${id}`)
export const ctDocAddApi        = (data) => http.post('/api/rdm/ct/docs', data)
export const ctDocUpdateApi     = (id, data) => http.put(`/api/rdm/ct/docs/${id}`, data)
export const ctDocSubmitApi     = (id) => http.post(`/api/rdm/ct/docs/${id}/submit`)
export const ctDocProgressApi   = (id, data) => http.post(`/api/rdm/ct/docs/${id}/progress`, data)
export const ctDocStatusApi     = (id, data) => http.post(`/api/rdm/ct/docs/${id}/status`, data)
export const ctRenderApi        = (data) => http.post('/api/rdm/ct/render', data)

/* 签署扫描件：文件先经文件服务上传拿到 fileId，再挂到合同上 */
export const ctDocScanSetApi    = (id, data) => http.post(`/api/rdm/ct/docs/${id}/scan`, data)
export const ctDocScanDelApi    = (id) => http.delete(`/api/rdm/ct/docs/${id}/scan`)

/* ==================== 字典 ==================== */
export const CONTRACT_TYPES = [
  { value: 'SALE', label: '销售合同', tag: 'primary' },
  { value: 'EQUIP', label: '设备采购', tag: 'success' },
  { value: 'LEASE', label: '租赁合同', tag: 'primary' },
  { value: 'FRAME', label: '框架协议', tag: 'warning' },
  { value: 'SOFTWARE', label: '软件销售', tag: 'primary' },
  { value: 'LABOR', label: '劳动合同', tag: 'info' }
]

export const CONTRACT_STATUS = [
  { value: 'DRAFT', label: '起草中', tag: 'warning' },
  { value: 'SIGNING', label: '签署中', tag: 'warning' },
  { value: 'EFFECT', label: '已生效', tag: 'primary' },
  { value: 'PERFORMING', label: '履约中', tag: 'primary' },
  { value: 'DONE', label: '已完成', tag: 'success' },
  { value: 'TERMINATED', label: '已终止', tag: 'danger' },
  { value: 'ARCHIVED', label: '已归档', tag: 'info' },
  { value: 'VOIDED', label: '已归销', tag: 'info' }
]

export const typeLabel = (v) => (CONTRACT_TYPES.find(t => t.value === v) || {}).label || v
export const typeTag = (v) => (CONTRACT_TYPES.find(t => t.value === v) || {}).tag || 'info'
export const statusLabel = (v) => (CONTRACT_STATUS.find(t => t.value === v) || {}).label || v
export const statusTag = (v) => (CONTRACT_STATUS.find(t => t.value === v) || {}).tag || 'info'
