<template>
  <view class="page">
    <scroll-view
      class="chat-body"
      scroll-y
      :scroll-into-view="scrollTarget"
      :scroll-with-animation="true"
    >
      <view class="chat-inner">
        <view v-if="loading && messages.length === 0" class="tip">加载中...</view>
        <view v-else-if="messages.length === 0" class="tip">还没有消息，打个招呼吧</view>

        <view
          v-for="msg in messages"
          :key="msg.messageId"
          :class="['msg', msg.self ? 'msg-self' : 'msg-other']"
        >
          <view v-if="!msg.self" class="avatar">{{ (msg.senderName || '?').slice(0, 1) }}</view>
          <view class="msg-main">
            <text v-if="!msg.self" class="sender">{{ msg.senderName || '同事' }}</text>
            <view :class="['bubble', msg.self ? 'bubble-self' : 'bubble-other']">
              <text v-if="msg.messageType === 1" class="text">{{ msg.content }}</text>
              <text v-else-if="msg.messageType === 2" class="text">[图片]</text>
              <text v-else class="text">[文件] {{ msg.fileName || '' }}</text>
            </view>
            <text class="time">{{ shortTime(msg.sendTime) }}</text>
          </view>
        </view>
        <view id="msg-bottom" class="bottom-anchor" />
      </view>
    </scroll-view>

    <view class="input-bar">
      <input
        v-model="draft"
        class="input"
        placeholder="输入消息"
        confirm-type="send"
        :adjust-position="true"
        @confirm="send"
      />
      <view class="send-btn" :class="{ disabled: sending || !draft.trim() }" @click="send">发送</view>
    </view>
  </view>
</template>

<script setup>
import { nextTick, ref } from 'vue'
import { onHide, onLoad, onShow, onUnload } from '@dcloudio/uni-app'
import { imMarkReadApi, imMessagesApi, imSendMessageApi } from '@/api/im'
import { shortTime } from '@/utils/dict'

const conversationId = ref('')
const messages = ref([])
const loading = ref(false)
const sending = ref(false)
const draft = ref('')
const scrollTarget = ref('')

let pollTimer = null

function normalizeMessages(records) {
  return [...records].sort(
    (a, b) => new Date(String(a.sendTime).replace(/-/g, '/')) - new Date(String(b.sendTime).replace(/-/g, '/'))
  )
}

async function loadMessages(silent = false) {
  if (!conversationId.value) return
  if (!silent) loading.value = true
  try {
    const page = await imMessagesApi(conversationId.value, { current: 1, size: 50 })
    const records = Array.isArray(page) ? page : page?.records || []
    messages.value = normalizeMessages(records)
    await nextTick()
    scrollTarget.value = ''
    setTimeout(() => {
      scrollTarget.value = 'msg-bottom'
    }, 60)
  } catch (error) {
    if (!silent) console.warn('[消息加载失败]', error.message)
  } finally {
    if (!silent) loading.value = false
  }
}

async function markRead() {
  if (!conversationId.value) return
  try {
    await imMarkReadApi(conversationId.value)
  } catch (error) {
    // 已读失败不打扰用户
  }
}

async function send() {
  const content = draft.value.trim()
  if (!content || sending.value) return
  sending.value = true
  try {
    await imSendMessageApi({
      conversationId: conversationId.value,
      messageType: 1,
      content
    })
    draft.value = ''
    await loadMessages(true)
  } catch (error) {
    uni.showToast({ title: error.message || '发送失败', icon: 'none' })
  } finally {
    sending.value = false
  }
}

function startPolling() {
  stopPolling()
  pollTimer = setInterval(() => {
    loadMessages(true)
  }, 3000)
}

function stopPolling() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

onLoad((options) => {
  conversationId.value = options?.conversationId || ''
  const name = options?.name ? decodeURIComponent(options.name) : '聊天'
  uni.setNavigationBarTitle({ title: name })
  loadMessages()
  markRead()
})

onShow(() => {
  startPolling()
})

onHide(stopPolling)
onUnload(stopPolling)
</script>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  height: 100vh;
  background: #f4f6fb;
}

.chat-body {
  flex: 1;
  overflow: hidden;
}

.chat-inner {
  padding: 24rpx 24rpx 12rpx;
}

.tip {
  padding: 80rpx 0;
  text-align: center;
  color: #9aa3b2;
  font-size: 26rpx;
}

.msg {
  display: flex;
  margin-bottom: 28rpx;
  align-items: flex-start;
}

.msg-self {
  flex-direction: row-reverse;
}

.avatar {
  width: 72rpx;
  height: 72rpx;
  line-height: 72rpx;
  border-radius: 36rpx;
  background: #e8efff;
  color: #2f6bff;
  text-align: center;
  font-size: 26rpx;
  flex-shrink: 0;
}

.msg-main {
  display: flex;
  flex-direction: column;
  max-width: 520rpx;
  margin: 0 16rpx;
}

.msg-self .msg-main {
  align-items: flex-end;
}

.sender {
  font-size: 22rpx;
  color: #8a94a6;
  margin-bottom: 8rpx;
}

.bubble {
  padding: 18rpx 22rpx;
  border-radius: 18rpx;
  font-size: 29rpx;
  line-height: 1.5;
  word-break: break-all;
}

.bubble-other {
  background: #ffffff;
  color: #1f2937;
  border-top-left-radius: 6rpx;
}

.bubble-self {
  background: #2f6bff;
  color: #ffffff;
  border-top-right-radius: 6rpx;
}

.text {
  font-size: 29rpx;
}

.time {
  margin-top: 8rpx;
  font-size: 20rpx;
  color: #a8b0bd;
}

.bottom-anchor {
  height: 2rpx;
}

.input-bar {
  display: flex;
  align-items: center;
  padding: 16rpx 24rpx calc(16rpx + env(safe-area-inset-bottom));
  background: #ffffff;
  border-top: 1rpx solid #eef1f6;
}

.input {
  flex: 1;
  height: 76rpx;
  padding: 0 24rpx;
  background: #f4f6fb;
  border-radius: 38rpx;
  font-size: 28rpx;
}

.send-btn {
  width: 130rpx;
  height: 76rpx;
  line-height: 76rpx;
  margin-left: 16rpx;
  border-radius: 38rpx;
  background: #2f6bff;
  color: #ffffff;
  font-size: 28rpx;
  text-align: center;
}

.send-btn.disabled {
  opacity: 0.5;
}
</style>
