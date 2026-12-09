<template>
  <view class="page">
    <!-- 文件夹切换 + 写邮件 -->
    <view class="topbar">
      <view class="tabs">
        <view
          v-for="tab in tabs"
          :key="tab.key"
          :class="['tab', activeTab === tab.key ? 'active' : '']"
          @click="switchTab(tab.key)"
        >
          {{ tab.label }}
        </view>
      </view>
      <view class="compose-btn" @click="goCompose">写邮件</view>
    </view>

    <view v-if="loading && list.length === 0" class="empty">加载中...</view>
    <view v-else-if="list.length === 0" class="empty">暂无邮件</view>

    <view v-else class="list">
      <view v-for="item in list" :key="item.id" class="mail" @click="openDetail(item)">
        <view class="row">
          <text :class="['sender', item.hasRead ? '' : 'unread']">
            {{ item.senderName || item.senderEmail || '未知发件人' }}
          </text>
          <text class="time">{{ shortTime(item.sendTime) }}</text>
        </view>
        <view class="row">
          <text :class="['subject', item.hasRead ? '' : 'unread']">{{ item.subject || '(无主题)' }}</text>
          <text v-if="!item.hasRead" class="dot" />
        </view>
        <text class="preview">{{ item.preview || '' }}</text>
      </view>
    </view>

    <view v-if="hasMore" class="more" @click="loadMore">加载更多</view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onPullDownRefresh, onReachBottom, onShow } from '@dcloudio/uni-app'
import { mailInboxApi, mailSentApi, mailStarredApi } from '@/api/mail'
import { useUserStore } from '@/store/user'
import { shortTime } from '@/utils/dict'

const userStore = useUserStore()
const tabs = [
  { key: 'inbox', label: '收件箱' },
  { key: 'sent', label: '已发送' },
  { key: 'starred', label: '星标' }
]
const activeTab = ref('inbox')
const list = ref([])
const current = ref(1)
const total = ref(0)
const loading = ref(false)
const hasMore = ref(false)
const PAGE_SIZE = 10

function apiByTab() {
  if (activeTab.value === 'sent') return mailSentApi
  if (activeTab.value === 'starred') return mailStarredApi
  return mailInboxApi
}

async function load(reset = false) {
  if (loading.value) return
  if (reset) {
    current.value = 1
    list.value = []
  }
  loading.value = true
  try {
    const api = apiByTab()
    const data = await api(userStore.userInfo?.userId, { current: current.value, size: PAGE_SIZE })
    const records = Array.isArray(data) ? data : data?.records || []
    list.value = reset ? records : [...list.value, ...records]
    total.value = Number(data?.total ?? list.value.length)
    hasMore.value = list.value.length < total.value
  } catch (error) {
    console.warn('[邮件加载失败]', error.message)
  } finally {
    loading.value = false
  }
}

function switchTab(key) {
  if (activeTab.value === key) return
  activeTab.value = key
  load(true)
}

function loadMore() {
  if (!hasMore.value || loading.value) return
  current.value += 1
  load(false)
}

function openDetail(item) {
  uni.navigateTo({ url: `/pages/mail/detail?id=${item.id}` })
}

function goCompose() {
  uni.navigateTo({ url: '/pages/mail/compose' })
}

onShow(() => load(true))
onPullDownRefresh(async () => {
  await load(true)
  uni.stopPullDownRefresh()
})
onReachBottom(loadMore)
</script>

<style scoped>
.page {
  min-height: 100vh;
  background: #f4f6fb;
  padding: 20rpx 24rpx 60rpx;
}

.topbar {
  display: flex;
  align-items: center;
  margin-bottom: 20rpx;
}

.tabs {
  flex: 1;
  display: flex;
  background: #ffffff;
  border-radius: 36rpx;
  padding: 6rpx;
}

.tab {
  flex: 1;
  height: 64rpx;
  line-height: 64rpx;
  text-align: center;
  font-size: 26rpx;
  color: #6b7280;
  border-radius: 32rpx;
}

.tab.active {
  background: #2f6bff;
  color: #ffffff;
}

.compose-btn {
  margin-left: 16rpx;
  height: 76rpx;
  line-height: 76rpx;
  padding: 0 28rpx;
  border-radius: 38rpx;
  background: #2f6bff;
  color: #ffffff;
  font-size: 26rpx;
}

.list {
  background: #ffffff;
  border-radius: 24rpx;
  overflow: hidden;
}

.mail {
  padding: 24rpx;
}

.mail + .mail {
  border-top: 1rpx solid #f0f2f7;
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.sender {
  font-size: 28rpx;
  color: #4b5563;
}

.subject {
  flex: 1;
  margin-top: 8rpx;
  font-size: 29rpx;
  color: #1f2937;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.unread {
  font-weight: 700;
  color: #111827;
}

.time {
  font-size: 22rpx;
  color: #9aa3b2;
}

.dot {
  width: 14rpx;
  height: 14rpx;
  border-radius: 50%;
  background: #ef4444;
  margin-left: 12rpx;
}

.preview {
  display: block;
  margin-top: 8rpx;
  font-size: 24rpx;
  color: #9aa3b2;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.more,
.empty {
  padding: 40rpx 0;
  text-align: center;
  color: #9aa3b2;
  font-size: 25rpx;
}
</style>
