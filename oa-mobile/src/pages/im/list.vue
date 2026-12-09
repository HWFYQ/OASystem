<template>
  <view class="page">
    <!-- 搜索与未读汇总 -->
    <view class="toolbar">
      <input
        v-model="keyword"
        class="search"
        placeholder="搜索会话"
        confirm-type="search"
      />
      <text class="summary">{{ totalUnread }} 条未读</text>
    </view>

    <view v-if="loading && list.length === 0" class="empty">加载中...</view>
    <view v-else-if="filteredList.length === 0" class="empty">暂无会话</view>

    <view v-else class="list">
      <view
        v-for="item in filteredList"
        :key="item.conversationId"
        class="conversation"
        @click="openChat(item)"
      >
        <view class="avatar">
          {{ (item.name || '?').slice(0, 1) }}
          <view v-if="item.type === 1 && item.online" class="online-dot" />
        </view>
        <view class="body">
          <view class="row">
            <text class="name">{{ item.name || '未命名会话' }}</text>
            <text class="time">{{ formatTime(item.lastMessageTime) }}</text>
          </view>
          <view class="row">
            <text class="preview">{{ preview(item) }}</text>
            <view class="badges">
              <text v-if="item.type === 2" class="group-tag">群</text>
              <text v-if="item.unreadCount > 0" class="badge">{{ item.unreadCount > 99 ? '99+' : item.unreadCount }}</text>
            </view>
          </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onPullDownRefresh, onShow } from '@dcloudio/uni-app'
import { imConversationsApi } from '@/api/im'
import { shortTime } from '@/utils/dict'

const keyword = ref('')
const list = ref([])
const loading = ref(false)

const filteredList = computed(() => {
  const text = keyword.value.trim().toLowerCase()
  if (!text) return list.value
  return list.value.filter((item) => String(item.name || '').toLowerCase().includes(text))
})

const totalUnread = computed(() =>
  list.value.reduce((sum, item) => sum + (Number(item.unreadCount) || 0), 0)
)

function preview(item) {
  if (!item.lastMessageContent) return '暂无消息'
  return item.lastMessageContent
}

function formatTime(value) {
  if (!value) return ''
  return shortTime(value)
}

async function loadConversations() {
  loading.value = true
  try {
    const data = await imConversationsApi()
    list.value = Array.isArray(data) ? data : data?.records || []
  } catch (error) {
    console.warn('[会话加载失败]', error.message)
  } finally {
    loading.value = false
  }
}

function openChat(item) {
  uni.navigateTo({
    url: `/pages/im/chat?conversationId=${item.conversationId}&name=${encodeURIComponent(item.name || '')}`
  })
}

onShow(loadConversations)
onPullDownRefresh(async () => {
  await loadConversations()
  uni.stopPullDownRefresh()
})
</script>

<style scoped>
.page {
  min-height: 100vh;
  background: #f4f6fb;
  padding: 20rpx 24rpx 40rpx;
}

.toolbar {
  display: flex;
  align-items: center;
  margin-bottom: 20rpx;
}

.search {
  flex: 1;
  height: 72rpx;
  padding: 0 24rpx;
  background: #ffffff;
  border-radius: 36rpx;
  font-size: 26rpx;
}

.summary {
  margin-left: 20rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.list {
  background: #ffffff;
  border-radius: 24rpx;
  overflow: hidden;
}

.conversation {
  display: flex;
  align-items: center;
  padding: 24rpx;
}

.conversation + .conversation {
  border-top: 1rpx solid #f0f2f7;
}

.avatar {
  position: relative;
  width: 84rpx;
  height: 84rpx;
  line-height: 84rpx;
  border-radius: 42rpx;
  background: #e8efff;
  color: #2f6bff;
  text-align: center;
  font-size: 30rpx;
  font-weight: 600;
  flex-shrink: 0;
}

.online-dot {
  position: absolute;
  right: 0;
  bottom: 2rpx;
  width: 18rpx;
  height: 18rpx;
  border-radius: 50%;
  background: #22c55e;
  border: 3rpx solid #ffffff;
}

.body {
  flex: 1;
  margin-left: 20rpx;
  min-width: 0;
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.name {
  font-size: 30rpx;
  color: #1f2937;
  font-weight: 600;
  max-width: 420rpx;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.time {
  font-size: 22rpx;
  color: #9aa3b2;
}

.preview {
  margin-top: 8rpx;
  font-size: 25rpx;
  color: #8a94a6;
  max-width: 430rpx;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.badges {
  display: flex;
  align-items: center;
}

.group-tag {
  font-size: 20rpx;
  color: #2f6bff;
  background: #eaf1ff;
  border-radius: 8rpx;
  padding: 2rpx 10rpx;
  margin-right: 10rpx;
}

.badge {
  min-width: 34rpx;
  height: 34rpx;
  line-height: 34rpx;
  padding: 0 8rpx;
  border-radius: 17rpx;
  background: #ef4444;
  color: #ffffff;
  font-size: 20rpx;
  text-align: center;
}

.empty {
  padding: 120rpx 0;
  text-align: center;
  color: #9aa3b2;
  font-size: 26rpx;
}
</style>
