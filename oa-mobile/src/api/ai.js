import { get, post, API_BASE } from '@/utils/request'

/** AI 助手（oa-cloud-ai，前缀 /api/ai） */
export const capabilitiesApi = () => get('/api/ai/capabilities')
export const conversationsApi = () => get('/api/ai/conversations')
export const messagesApi = (conversationId) => get(`/api/ai/conversations/${conversationId}/messages`)
export const chatApi = (data) => post('/api/ai/chat', data, { silent: true })
export const executionApi = (id) => get(`/api/ai/executions/${id}`, {}, { silent: true })
export const stopExecutionApi = (id) => post(`/api/ai/executions/${id}/stop`, {}, { silent: true })
export const decideActionApi = (id, actionId, approved) =>
  post(`/api/ai/executions/${id}/actions/${actionId}`, { approved }, { silent: true })

/**
 * 文档解析（只解析不入库）：multipart 字段名 file，最大 10MB。
 * 后端：AiKnowledgeController @PostMapping("/parse")，返回 { fileName, content }
 * 用于聊天附件：把 PDF/Word 正文提取出来，随消息一起发给 AI。
 */
export function aiKnowledgeParseApi(filePath) {
  return new Promise((resolve, reject) => {
    const raw = uni.getStorageSync('oa_mobile_user') || {}
    if (!raw.userId) {
      reject(new Error('登录已失效，请重新登录'))
      return
    }
    uni.uploadFile({
      url: `${API_BASE}/api/ai/knowledge/parse`,
      filePath,
      name: 'file',
      header: { 'X-User-Id': String(raw.userId) },
      success(res) {
        let body = res.data
        try {
          body = JSON.parse(res.data)
        } catch (error) {
          // 非 JSON 响应交给下面统一报错
        }
        if (res.statusCode === 200 && Number(body?.code) === 200) {
          resolve(body.data || {})
          return
        }
        reject(new Error(body?.msg || `文档解析失败（HTTP ${res.statusCode}）`))
      },
      fail(error) {
        reject(new Error(error.errMsg || '文档解析失败'))
      }
    })
  })
}

/**
 * SSE 流式订阅：H5 用 fetch + ReadableStream；小程序没有 fetch，页面里会退化为轮询 executionApi。
 * 这里只在 H5 分支被调用。
 */
export async function executionStreamApi(id, { onToken, onStage, onDone, signal } = {}) {
  const raw = uni.getStorageSync('oa_mobile_user') || {}
  const headers = { Accept: 'text/event-stream' }
  if (raw.userId) {
    headers['X-User-Id'] = String(raw.userId)
    headers['X-User-Name'] = encodeURIComponent(raw.userName || raw.userRealname || '')
  }
  const base = import.meta.env.VITE_API_BASE || ''
  const response = await fetch(`${base}/api/ai/executions/${id}/stream`, { headers, signal })
  if (!response.ok || !response.body) throw new Error(`订阅失败（HTTP ${response.status}）`)
  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let eventName = 'message'
  const dispatch = (line) => {
    if (line === '') {
      eventName = 'message'
      return
    }
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim()
      return
    }
    if (!line.startsWith('data:')) return
    const rawData = line.slice(5).trim()
    if (!rawData) return
    let data = null
    try {
      data = JSON.parse(rawData)
    } catch (e) {
      return
    }
    if (eventName === 'token' && onToken) onToken(data.t || '')
    else if (eventName === 'stage' && onStage) onStage(data)
    else if (eventName === 'done' && onDone) onDone(data)
  }
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    let index
    while ((index = buffer.indexOf('\n')) >= 0) {
      dispatch(buffer.slice(0, index).replace(/\r$/, ''))
      buffer = buffer.slice(index + 1)
    }
  }
  if (buffer) dispatch(buffer.replace(/\r$/, ''))
}
