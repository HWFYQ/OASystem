/**
 * 移动端通用字典与格式化工具
 * 流程状态/类型直接沿用 PC 端约定（aoa_dict 的 process_status / process_type）
 */

export const STATUS_MAP = {
  1: { text: '待审批', cls: 'tag-orange' },
  2: { text: '审批中', cls: 'tag-blue' },
  3: { text: '审批中', cls: 'tag-blue' },
  4: { text: '已驳回', cls: 'tag-red' },
  5: { text: '已完成', cls: 'tag-green' },
  22: { text: '已驳回', cls: 'tag-red' }
}

export const TYPE_MAP = {
  holiday: '请假',
  bursement: '报销',
  evection: '出差',
  overtime: '加班',
  regular: '转正',
  resign: '离职',
  'attendance-patch': '补卡',
  notepaper: '便签'
}

export function statusInfo(code) {
  return STATUS_MAP[Number(code)] || { text: '未知', cls: 'tag-gray' }
}

export function typeText(code) {
  return TYPE_MAP[code] || code || '其他'
}

/** 后端时间可能是 ISO 字符串或时间戳，统一格式化为 MM-DD HH:mm */
export function shortTime(value) {
  if (!value) return '-'
  const date = typeof value === 'number' ? new Date(value) : new Date(String(value).replace(/-/g, '/'))
  if (Number.isNaN(date.getTime())) return String(value).slice(0, 16)
  const pad = (n) => String(n).padStart(2, '0')
  return `${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

/** 只取日期部分 YYYY-MM-DD */
export function dateOnly(value) {
  if (!value) return '-'
  const text = String(value)
  return text.length >= 10 ? text.slice(0, 10) : text
}

export function greeting() {
  const hour = new Date().getHours()
  if (hour < 6) return '凌晨好'
  if (hour < 9) return '早上好'
  if (hour < 12) return '上午好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
}

/** 判断是否有权限使用某功能（当前仅用于按角色隐藏管理员入口） */
export function isAdmin(userInfo) {
  return userInfo?.roleCode === 'SYS_ADMIN' || Number(userInfo?.roleId) === 1
}
