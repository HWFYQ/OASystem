import { get } from '@/utils/request'

/** 合同台账（oa-cloud-rdm）：PC 端同款 /api/rdm/ct */
export const ctDocsApi = (params) => get('/api/rdm/ct/docs', params)
export const ctDocApi = (id) => get(`/api/rdm/ct/docs/${id}`)

/** 合同类型 / 状态字典（与 PC api/contract.js 保持一致） */
export const CONTRACT_TYPES = [
  { value: 'SALE', label: '销售合同' },
  { value: 'EQUIP', label: '设备采购' },
  { value: 'LEASE', label: '租赁合同' },
  { value: 'FRAME', label: '框架协议' },
  { value: 'SOFTWARE', label: '软件销售' },
  { value: 'LABOR', label: '劳动合同' }
]

export const CONTRACT_STATUS = [
  { value: 'DRAFT', label: '起草中', cls: 'tag-orange' },
  { value: 'SIGNING', label: '签署中', cls: 'tag-orange' },
  { value: 'EFFECT', label: '已生效', cls: 'tag-blue' },
  { value: 'PERFORMING', label: '履约中', cls: 'tag-blue' },
  { value: 'DONE', label: '已完成', cls: 'tag-green' },
  { value: 'TERMINATED', label: '已终止', cls: 'tag-red' },
  { value: 'ARCHIVED', label: '已归档', cls: 'tag-gray' },
  { value: 'VOIDED', label: '已归销', cls: 'tag-gray' }
]

export const typeLabel = (value) =>
  (CONTRACT_TYPES.find((item) => item.value === value) || {}).label || value || '-'

export const statusInfo = (value) =>
  CONTRACT_STATUS.find((item) => item.value === value) || { value, label: value || '-', cls: 'tag-gray' }
