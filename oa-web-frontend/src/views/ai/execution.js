// 演示功能5：AI 执行轨迹的纯展示映射（状态文案 / 工具名文案 / 字段中文名 / 动作解析）
// 后端 aoa_ai_execution_action 返回结构化数据，本文件只做「展示用文案」转换，不含业务规则。
export const executionLabels = {
  QUEUED: '排队中', RUNNING: '正在执行', WAITING_CONFIRMATION: '等待操作确认',
  SUCCEEDED: '已完成', COMPLETED_WITH_ERRORS: '已结束，部分操作未成功',
  FAILED: '执行失败', INTERRUPTED: '执行中断，请核对结果', STOPPED: '已停止生成',
  PENDING: '尚未执行', EXECUTING: '正在处理', DELIVERING: '邮件回执待确认', CANCELLED: '已取消'
}

// 工具（动作）英文名 -> 中文展示名，页面上的"这一步做了什么"直接取这里
export const actionLabels = {
  submitHolidayProcess: '提交请假申请', submitExpenseProcess: '提交报销申请',
  reviewTodoProcess: '审批流程', prepareMail: '邮件操作',
  createMeetingReservation: '预约会议室', createOnlineMeeting: '创建线上会议'
}

// 动作参数 key -> 中文标签（只在本文件内部用，未导出）；表里没有的 key 原样显示
const fieldLabels = {
  holidayType: '请假类型', startTime: '开始时间', endTime: '结束时间', days: '天数',
  reason: '事由', processName: '流程名称', subject: '主题', totalMoney: '金额',
  reimbursementDate: '报销日期', processId: '流程编号', approved: '审批结果', opinion: '审批意见',
  accountId: '发件账号编号', recipients: '收件人', content: '正文', action: '操作',
  roomId: '会议室编号', theme: '会议主题', participantIds: '参会人编号', meetingMode: '会议类型'
}

// 把动作参数对象转成 [{key,label,value}] 列表供页面逐行展示：
// 布尔型的 approved 转"同意/驳回"，action 转发送/草稿，数组用顿号连接，null/undefined 兜成空串
export function actionFields(action) {
  return Object.entries(action.args || {}).map(([key, value]) => ({
    key, label: fieldLabels[key] || key,
    value: key === 'approved' ? (value ? '同意' : '驳回') : key === 'action'
      ? ({ SEND: '发送邮件', DRAFT: '仅保存草稿，不发送' }[value] || value)
      : Array.isArray(value) ? value.join('、') : String(value ?? '')
  }))
}

// 是否需要继续轮询：整单在排队/执行中，或其中某个子动作还在执行、发信回执未确认
export const needsPolling = run => ['QUEUED', 'RUNNING'].includes(run.status)
  || (run.actions || []).some(action => ['EXECUTING', 'DELIVERING'].includes(action.status))

// 能否点"确认执行"：整单在等操作确认，且该子动作仍是待执行状态
export const canConfirm = (run, action) => run.status === 'WAITING_CONFIRMATION' && action.status === 'PENDING'
// 是否正在生成回答（排队或执行中都算，此时输入框与按钮要锁）
export const isGenerating = run => ['QUEUED', 'RUNNING'].includes(run?.status)
// 能否"重新生成"：有执行记录、已结束、后端允许、且没有子动作还在跑（否则会撞车）
export const canRegenerate = run => Boolean(run?.executionId && !isGenerating(run)
  && run.canRegenerate !== false && !(run.actions || []).some(action => ['EXECUTING', 'DELIVERING'].includes(action.status)))
// 生成中的动态文案：等执行 / 正在调用某工具（stageLabel 由后端给）/ 正在生成回答
export const generationLabel = run => run.status === 'QUEUED' ? '等待执行'
  : run.stage === 'TOOL' ? `正在${run.stageLabel || '调用工具'}` : '正在生成回答'

// 生成一个请求幂等键：优先用 crypto.randomUUID，老浏览器降级成 16 字节随机数的十六进制串
export function requestKey() {
  if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID()
  const bytes = new Uint8Array(16)
  globalThis.crypto.getRandomValues(bytes)
  return Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('')
}

// 产物下载：后端返回 Blob，这里负责三件事——
// ① content-type 是 json 说明其实是错误响应，取出 msg 抛给调用方；
// ② 文件名优先取响应头 filename*=UTF-8''（中文不乱码），并过滤 Windows 非法字符；
// ③ 用临时 <a download> 触发下载，最后释放 ObjectURL。
export async function downloadArtifact(response, fallbackName) {
  const blob = response.data
  const contentType = response.headers?.['content-type'] || blob.type || ''
  if (/json/i.test(contentType)) {
    let error
    try { error = JSON.parse(await blob.text()).msg } catch (_) { /* Report malformed error responses below. */ }
    throw new Error(error || '文件下载失败')
  }
  if (!blob.size) throw new Error('文件内容为空')
  const disposition = response.headers?.['content-disposition'] || ''
  let name = fallbackName || '办公文件'
  const encoded = disposition.match(/filename\*=UTF-8''([^;]+)/i)
  if (encoded) { try { name = decodeURIComponent(encoded[1]) } catch (_) { /* Use the persisted name. */ } }
  name = name.replace(/[\\/:*?"<>|\x00-\x1f]/g, '_')
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = name
  document.body.appendChild(anchor)
  try { anchor.click() } finally {
    anchor.remove()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  }
}
