<template>
  <view class="ai-page">
    <!-- 自定义导航：预留状态栏 -->
    <view class="nav">
      <view class="status-bar"></view>
      <view class="nav-bar">
        <view class="back-btn" @click="goBack">
          <text class="back-icon">‹</text>
        </view>
        <text class="nav-title">AI 助手</text>
        <view class="nav-holder"></view>
      </view>
    </view>

    <scroll-view class="chat-scroll" :scroll-y="true" :scroll-into-view="scrollInto" :scroll-with-animation="true">
      <view class="chat-body">
        <view v-if="!messages.length" class="welcome card">
          <view class="welcome-title">你好，我是 AI 助手</view>
          <view class="welcome-desc">可以帮你查待办、查考勤、检索公司制度，也可以直接描述要办理的事情。</view>
        </view>

        <view v-if="!messages.length" class="suggestions">
          <view v-for="item in suggestions" :key="item" class="suggestion" @click="useSuggestion(item)">
            {{ item }}
          </view>
        </view>

        <view v-for="msg in messages" :key="msg.localId" class="msg-row" :class="msg.role">
          <view class="avatar">{{ msg.role === 'user' ? '我' : 'AI' }}</view>
          <view class="bubble" :class="msg.role">
            <text class="bubble-text">{{ msg.content || (msg.streaming ? '正在思考...' : '') }}</text>

            <view v-if="msg.files && msg.files.length" class="bubble-files">
              <text v-for="file in msg.files" :key="file" class="bubble-file">{{ file }}</text>
            </view>

            <view v-if="msg.role === 'assistant' && msg.actions && msg.actions.length" class="action-list">
              <view v-for="action in msg.actions" :key="action.actionId" class="action-row">
                <text class="action-name">{{ actionLabel(action) }}</text>
                <text class="action-status">{{ actionStatusText(action.status) }}</text>
              </view>
            </view>

            <view v-if="msg.error" class="bubble-error">{{ msg.error }}</view>
          </view>
        </view>

        <view id="chat-end" class="chat-end"></view>
      </view>
    </scroll-view>

    <view class="composer">
      <view v-if="generating" class="status-line">AI 正在生成回答，约需 10-30 秒，请稍候...</view>

      <view v-if="attachments.length" class="attach-strip">
        <view v-for="(file, index) in attachments" :key="file.name + index" class="attach-chip">
          <text class="attach-name">{{ file.name }}</text>
          <text class="attach-del" @click="removeAttachment(index)">×</text>
        </view>
      </view>

      <view class="composer-box">
        <view class="attach-btn" :class="{ disabled: sending || parsing }" @click="chooseAttachment">
          {{ parsing ? '解析中' : '＋' }}
        </view>
        <textarea
          v-model="draft"
          class="composer-input"
          :disabled="sending"
          :maxlength="2000"
          auto-height
          placeholder="请输入你的问题，可先添加附件"
          confirm-type="send"
          @confirm="sendMessage"
        />
        <view class="send-btn" :class="{ disabled: !canSend }" @click="sendMessage">发送</view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed, nextTick, ref } from 'vue'
import { onUnload } from '@dcloudio/uni-app'
import { chatApi, executionApi, decideActionApi, aiKnowledgeParseApi } from '@/api/ai'
// #ifdef H5
import { executionStreamApi } from '@/api/ai'
// #endif
import { useUserStore } from '@/store/user'

const userStore = useUserStore()

const suggestions = ['查我的待办', '本月考勤', '公司请假制度']
const ACTION_LABELS = {
  submitHolidayProcess: '提交请假申请',
  submitExpenseProcess: '提交报销申请',
  reviewTodoProcess: '审批流程',
  prepareMail: '邮件操作',
  createMeetingReservation: '预约会议室',
  createOnlineMeeting: '创建线上会议',
  submitLeaveWithNotice: '请假并通知',
  minuteToTasks: '生成会议待办'
}
const ACTION_STATUS = {
  PENDING: '待确认',
  EXECUTING: '执行中',
  DELIVERING: '回执待确认',
  SUCCEEDED: '已完成',
  FAILED: '执行失败',
  CANCELLED: '已取消',
  INTERRUPTED: '需核对结果'
}

const messages = ref([])
const draft = ref('')
const conversationId = ref(null)
const sending = ref(false)
const confirming = ref(false)
const scrollInto = ref('')

// 聊天附件：文本类直接读正文，PDF/Word 走 /api/ai/knowledge/parse 提取文字后拼进对话
const attachments = ref([])
const parsing = ref(false)
const TEXT_EXTS = ['txt', 'md', 'csv', 'json', 'log']
const ALLOWED_EXTS = ['.txt', '.md', '.csv', '.json', '.log', '.docx', '.pdf']

let alive = true

const generating = computed(() => messages.value.some((item) => item.streaming))
const canSend = computed(
  () =>
    (!!draft.value.trim() || attachments.value.length > 0) &&
    !sending.value &&
    !generating.value &&
    !confirming.value &&
    !parsing.value
)

function createRequestKey() {
  const random = Math.random().toString(36).slice(2, 10) + Math.random().toString(36).slice(2, 10)
  return `m${Date.now()}${random}`.replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 60)
}

function actionLabel(action) {
  return ACTION_LABELS[action?.toolName] || action?.toolName || '执行操作'
}

function actionStatusText(status) {
  return ACTION_STATUS[status] || status || ''
}

function scrollToBottom() {
  scrollInto.value = ''
  nextTick(() => {
    scrollInto.value = 'chat-end'
  })
}

function goBack() {
  uni.navigateBack({
    delta: 1,
    fail: () => uni.switchTab({ url: '/pages/index/index' })
  })
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

function needsPolling(msg) {
  if (!msg) return false
  if (!msg.status) return true
  if (['QUEUED', 'RUNNING'].includes(msg.status)) return true
  return (msg.actions || []).some((action) => ['EXECUTING', 'DELIVERING'].includes(action.status))
}

function applyExecution(msg, result) {
  if (!msg || !result) return
  if (result.executionId) msg.executionId = result.executionId
  if (result.status) msg.status = result.status
  if (typeof result.content === 'string' && result.content) msg.content = result.content
  if (Array.isArray(result.actions)) msg.actions = result.actions
  if (Array.isArray(result.toolCalls)) msg.toolCalls = result.toolCalls
  if (['FAILED', 'STOPPED', 'INTERRUPTED'].includes(result.status)) {
    msg.error = result.error || '执行失败，请重新提问'
  } else if (result.error && result.status === 'COMPLETED_WITH_ERRORS') {
    msg.error = result.error
  }
}

async function pollAnswer(msg) {
  let times = 0
  while (alive && times < 60) {
    await sleep(1200)
    if (!alive) return
    times += 1
    try {
      const result = await executionApi(msg.executionId)
      applyExecution(msg, result)
      if (!needsPolling(msg)) break
    } catch (error) {
      if (times >= 60) {
        msg.error = '获取回答超时，请重试'
        break
      }
    }
  }
  if (alive && times >= 60 && needsPolling(msg)) msg.error = '获取回答超时，请重试'
  msg.streaming = false
  if (alive) scrollToBottom()
}

// #ifdef H5
async function streamAnswer(msg) {
  let finished = false
  try {
    await executionStreamApi(msg.executionId, {
      onToken(text) {
        if (!alive || typeof text !== 'string') return
        msg.content = text
        scrollToBottom()
      },
      onStage(stage) {
        if (!alive || !stage) return
        if (Array.isArray(stage.toolCalls)) msg.toolCalls = stage.toolCalls
      },
      onDone(detail) {
        finished = true
        applyExecution(msg, detail)
      }
    })
  } catch (error) {
    finished = false
  }
  if (!alive) return
  if (finished && !needsPolling(msg)) {
    msg.streaming = false
    scrollToBottom()
    return
  }
  // 流断开或没有拿到最终结果时，退化为轮询
  await pollAnswer(msg)
}
// #endif

async function runExecution(msg) {
  if (!needsPolling(msg)) return
  msg.streaming = true
  try {
    // #ifdef H5
    await streamAnswer(msg)
    // #endif
    // #ifndef H5
    await pollAnswer(msg)
    // #endif
  } finally {
    msg.streaming = false
    scrollToBottom()
  }
}

function askConfirm(action) {
  return new Promise((resolve) => {
    uni.showModal({
      title: '需要确认',
      content: `AI 请求执行「${actionLabel(action)}」，是否同意？`,
      confirmText: '同意',
      cancelText: '拒绝',
      success: (res) => resolve(!!res.confirm),
      fail: () => resolve(false)
    })
  })
}

async function confirmPending(msg) {
  const pending = (msg.actions || []).filter((action) => action.status === 'PENDING')
  if (!pending.length) return
  confirming.value = true
  try {
    for (const action of pending) {
      if (!alive) return
      const approved = await askConfirm(action)
      const result = await decideActionApi(msg.executionId, action.actionId, approved)
      applyExecution(msg, result)
      if (needsPolling(msg)) {
        msg.streaming = true
        await pollAnswer(msg)
      }
    }
  } catch (error) {
    uni.showToast({ title: error?.message || '操作确认失败', icon: 'none' })
  } finally {
    confirming.value = false
    scrollToBottom()
  }
}

/* ===== 附件：选择、解析、删除 ===== */
function removeAttachment(index) {
  attachments.value.splice(index, 1)
}

function chooseAttachment() {
  if (sending.value || parsing.value || generating.value) return
  if (attachments.value.length >= 3) {
    uni.showToast({ title: '最多添加 3 个附件', icon: 'none' })
    return
  }
  const success = (res) => {
    const tempFile = res?.tempFiles?.[0]
    const path = tempFile?.path || res?.tempFilePaths?.[0]
    handleChosenFile(tempFile, path)
  }
  // #ifdef H5
  uni.chooseFile({ count: 1, extension: ALLOWED_EXTS, success })
  // #endif
  // #ifndef H5
  uni.chooseMessageFile({ count: 1, type: 'file', extension: ALLOWED_EXTS, success })
  // #endif
}

/** 文本类文件直接读字符串；小程序用 FileSystemManager，H5 用 File.text() */
function readTextFile(tempFile, path) {
  // #ifdef H5
  const file = tempFile?.file || tempFile
  if (file && typeof file.text === 'function') return file.text()
  return fetch(path).then((res) => res.text())
  // #endif
  // #ifndef H5
  return new Promise((resolve, reject) => {
    uni.getFileSystemManager().readFile({
      filePath: path,
      encoding: 'utf-8',
      success: (res) => resolve(res.data),
      fail: () => reject(new Error('文件读取失败'))
    })
  })
  // #endif
}

async function handleChosenFile(tempFile, path) {
  if (!path) return
  let name = tempFile?.name || String(path).split(/[\\/]/).pop() || '未命名文件'
  const size = Number(tempFile?.size || 0)
  const ext = String(name).split('.').pop().toLowerCase()
  if (size > 10 * 1024 * 1024) {
    uni.showToast({ title: '文件不能超过 10MB', icon: 'none' })
    return
  }
  parsing.value = true
  uni.showLoading({ title: '解析附件中...', mask: true })
  try {
    let text = ''
    if (TEXT_EXTS.includes(ext)) {
      text = await readTextFile(tempFile, path)
    } else {
      // docx / pdf：交给后端提取正文
      const data = await aiKnowledgeParseApi(path)
      text = data?.content || ''
      if (data?.fileName) name = data.fileName
    }
    if (!String(text || '').trim()) throw new Error('没有解析到文字内容，请换个文件')
    attachments.value.push({ name, size, ext, text: String(text) })
  } catch (error) {
    uni.showToast({ title: error?.message || '附件处理失败', icon: 'none', duration: 2500 })
  } finally {
    uni.hideLoading()
    parsing.value = false
  }
}

/** 与 PC 端一致：把附件正文拼在用户问题前面发给 AI */
function buildDocsPrompt(files) {
  const parts = files.map((item, index) => `【附件${index + 1}】${item.name}\n${item.text}`)
  return `以下是用户上传的附件资料：\n\n${parts.join('\n\n')}\n\n请结合附件回答用户问题。`
}

function useSuggestion(text) {
  if (sending.value || generating.value || confirming.value) return
  draft.value = text
  sendMessage()
}

async function sendMessage() {
  const text = draft.value.trim()
  if (!canSend.value) return

  const files = attachments.value.slice()
  // 只有附件没写问题时，给一个默认指令
  const question = text || '请阅读附件内容并总结要点'
  const payloadContent = files.length ? `${buildDocsPrompt(files)}\n\n用户问题：${question}` : question

  const userMsg = {
    localId: `u-${Date.now()}`,
    role: 'user',
    content: question,
    files: files.map((file) => file.name)
  }
  messages.value.push(userMsg)
  sending.value = true
  scrollToBottom()

  let result
  try {
    result = await chatApi({
      userId: userStore.userInfo?.userId,
      conversationId: conversationId.value,
      mode: 'CHAT',
      content: payloadContent,
      requestKey: createRequestKey()
    })
  } catch (error) {
    sending.value = false
    messages.value = messages.value.filter((item) => item.localId !== userMsg.localId)
    uni.showToast({ title: error?.message || '发送失败，请重试', icon: 'none', duration: 2500 })
    return
  }

  sending.value = false
  draft.value = ''
  attachments.value = []
  if (result?.conversationId) conversationId.value = result.conversationId

  if (result?.type === 'scheduled-task-draft' && !result.executionId) {
    messages.value.push({
      localId: `a-${Date.now()}`,
      role: 'assistant',
      content: result.content || ''
    })
    scrollToBottom()
    return
  }

  messages.value.push({
    localId: result?.executionId || `a-${Date.now()}`,
    role: 'assistant',
    content: result?.content || '',
    executionId: result?.executionId,
    status: result?.status || '',
    actions: result?.actions || [],
    toolCalls: result?.toolCalls || [],
    streaming: false,
    error: ''
  })
  const aiMsg = messages.value[messages.value.length - 1]
  scrollToBottom()

  if (!aiMsg.executionId) return

  await runExecution(aiMsg)
  await confirmPending(aiMsg)
}

onUnload(() => {
  alive = false
})
</script>

<style scoped>
.ai-page {
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: #f2f6fd;
}

.nav {
  flex: none;
  background: linear-gradient(160deg, #d9e9ff 0%, #e9f2ff 58%, #f4f9ff 100%);
  border-bottom-left-radius: 36rpx;
  border-bottom-right-radius: 36rpx;
}

.status-bar {
  height: var(--status-bar-height);
}

.nav-bar {
  height: 88rpx;
  display: flex;
  align-items: center;
  padding: 0 20rpx;
}

.back-btn {
  width: 64rpx;
  height: 64rpx;
  display: flex;
  align-items: center;
  justify-content: center;
}

.back-icon {
  font-size: 52rpx;
  line-height: 1;
  color: #12325e;
}

.nav-title {
  flex: 1;
  text-align: center;
  font-size: 32rpx;
  font-weight: 700;
  color: #12325e;
}

.nav-holder {
  width: 64rpx;
}

.chat-scroll {
  flex: 1;
  min-height: 0;
  height: 0;
}

.chat-body {
  padding: 24rpx 24rpx 32rpx;
}

.welcome {
  margin: 0 0 24rpx;
}

.welcome-title {
  font-size: 32rpx;
  font-weight: 700;
  color: #1f2937;
}

.welcome-desc {
  margin-top: 12rpx;
  font-size: 25rpx;
  line-height: 1.7;
  color: #6b7280;
}

.suggestions {
  display: flex;
  flex-wrap: wrap;
  margin-bottom: 16rpx;
}

.suggestion {
  margin: 0 16rpx 16rpx 0;
  padding: 16rpx 26rpx;
  background: #ffffff;
  border: 1rpx solid #dbe5ff;
  border-radius: 999rpx;
  color: #2f6bff;
  font-size: 25rpx;
}

.suggestion:active {
  background: #eef4ff;
}

.msg-row {
  display: flex;
  align-items: flex-start;
  margin-bottom: 24rpx;
}

.msg-row.user {
  flex-direction: row-reverse;
}

.avatar {
  width: 64rpx;
  height: 64rpx;
  flex: none;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 24rpx;
  font-weight: 600;
}

.msg-row.assistant .avatar {
  margin-right: 16rpx;
  background: #e8f0ff;
  color: #2f6bff;
}

.msg-row.user .avatar {
  margin-left: 16rpx;
  background: #2f6bff;
  color: #ffffff;
}

.bubble {
  max-width: 520rpx;
  padding: 20rpx 24rpx;
  border-radius: 20rpx;
  box-shadow: 0 6rpx 18rpx rgba(31, 41, 55, 0.05);
}

.bubble.assistant {
  background: #ffffff;
  border-top-left-radius: 6rpx;
}

.bubble.user {
  background: #2f6bff;
  border-top-right-radius: 6rpx;
}

.bubble-text {
  display: block;
  font-size: 27rpx;
  line-height: 1.7;
  color: #1f2937;
  white-space: pre-wrap;
  word-break: break-word;
}

.bubble.user .bubble-text {
  color: #ffffff;
}

.action-list {
  margin-top: 14rpx;
  padding-top: 12rpx;
  border-top: 1rpx solid #eef1f7;
}

.action-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8rpx;
}

.action-name {
  font-size: 24rpx;
  color: #374151;
}

.action-status {
  margin-left: 16rpx;
  font-size: 23rpx;
  color: #8a94a6;
}

.bubble-error {
  margin-top: 10rpx;
  font-size: 23rpx;
  line-height: 1.6;
  color: #dc2626;
}

.chat-end {
  height: 8rpx;
}

.composer {
  flex: none;
  background: #ffffff;
  border-top: 1rpx solid #eef1f7;
  padding: 14rpx 24rpx;
  padding-bottom: calc(14rpx + constant(safe-area-inset-bottom));
  padding-bottom: calc(14rpx + env(safe-area-inset-bottom));
}

.status-line {
  padding-bottom: 10rpx;
  font-size: 22rpx;
  color: #8a94a6;
  text-align: center;
}

/* ===== 聊天附件 ===== */
.attach-strip {
  display: flex;
  flex-wrap: wrap;
  padding-bottom: 12rpx;
}

.attach-chip {
  display: flex;
  align-items: center;
  max-width: 100%;
  margin: 0 12rpx 12rpx 0;
  padding: 8rpx 16rpx;
  border-radius: 12rpx;
  background: #eaf0ff;
}

.attach-name {
  max-width: 380rpx;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  font-size: 22rpx;
  color: #2f6bff;
}

.attach-del {
  margin-left: 10rpx;
  font-size: 28rpx;
  line-height: 1;
  color: #8a94a6;
}

.attach-btn {
  flex: none;
  width: 56rpx;
  height: 56rpx;
  margin-right: 10rpx;
  border-radius: 50%;
  background: #ffffff;
  color: #2f6bff;
  font-size: 32rpx;
  line-height: 54rpx;
  text-align: center;
}

.attach-btn.disabled {
  opacity: 0.45;
}

.bubble-files {
  display: flex;
  flex-direction: column;
  margin-top: 10rpx;
}

.bubble-file {
  margin-top: 4rpx;
  font-size: 22rpx;
  color: #2f6bff;
  word-break: break-all;
}

.bubble.user .bubble-file {
  color: rgba(255, 255, 255, 0.85);
}


.composer-box {
  display: flex;
  align-items: flex-end;
  padding: 12rpx 12rpx 12rpx 24rpx;
  background: #f4f6fb;
  border-radius: 24rpx;
}

.composer-input {
  flex: 1;
  min-height: 48rpx;
  max-height: 200rpx;
  padding: 6rpx 0;
  font-size: 27rpx;
  line-height: 1.6;
  color: #1f2937;
}

.send-btn {
  flex: none;
  margin-left: 12rpx;
  height: 64rpx;
  line-height: 64rpx;
  padding: 0 32rpx;
  border-radius: 32rpx;
  background: #2f6bff;
  color: #ffffff;
  font-size: 26rpx;
  font-weight: 600;
}

.send-btn:active {
  opacity: 0.85;
}

.send-btn.disabled {
  opacity: 0.45;
}
</style>
