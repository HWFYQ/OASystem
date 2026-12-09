<template>
  <view class="detail-page">
    <view v-if="loading" class="empty">加载中...</view>

    <template v-else-if="detail">
      <view class="card head-card">
        <view class="head-top">
          <text class="head-title">{{ detail.theme || '未命名会议' }}</text>
          <text class="tag" :class="statusInfo.cls">{{ statusInfo.text }}</text>
        </view>
        <view class="head-sub">
          <text class="tag" :class="online ? 'tag-blue' : 'tag-gray'">{{ online ? '线上会议' : '线下会议' }}</text>
          <text v-if="online && detail.meetingNo" class="head-no">会议号 {{ detail.meetingNo }}</text>
        </view>
      </view>

      <view class="card">
        <view class="section-title">会议信息</view>
        <view class="info-row">
          <text class="info-label">会议时间</text>
          <text class="info-value">{{ detail.startTime }} - {{ detail.endTime }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">{{ online ? '会议形式' : '会议室' }}</text>
          <text class="info-value">{{ online ? '线上会议' : (detail.roomName || '未分配') }}</text>
        </view>
        <view v-if="online" class="info-row">
          <text class="info-label">会议号</text>
          <view class="info-value with-action">
            <text class="meeting-no">{{ detail.meetingNo || '-' }}</text>
            <view v-if="detail.meetingNo" class="copy-btn" @click="copyMeetingNo">复制会议号</view>
          </view>
        </view>
        <view class="info-row">
          <text class="info-label">发起人</text>
          <text class="info-value">{{ personName(detail.hostUserId) }}</text>
        </view>
      </view>

      <view class="card">
        <view class="section-title">参会人（{{ participantIds.length }}）</view>
        <view v-if="participantIds.length" class="participant-list">
          <text v-for="id in participantIds" :key="id" class="participant-chip">{{ personName(id) }}</text>
        </view>
        <view v-else class="empty-small">暂无参会人</view>
      </view>

      <view class="card">
        <view class="section-title">议程 / 备注</view>
        <view class="paragraph">{{ agendaText }}</view>
      </view>

      <view v-if="online" class="card tip-card">
        <!-- #ifdef MP-WEIXIN -->
        <view class="tip-text">当前小程序端不支持视频会议，请使用 PC 或 H5 端进入。</view>
        <!-- #endif -->
        <!-- #ifndef MP-WEIXIN -->
        <view class="join-live-btn" @click="goLive">进入视频会议</view>
        <view class="tip-text">需要摄像头与麦克风权限，建议使用 Chrome / Edge 浏览器</view>
        <!-- #endif -->
      </view>

      <view v-if="canCancel" class="footer">
        <view class="danger-btn" :class="{ disabled: canceling }" @click="cancelMeeting">取消会议</view>
      </view>
    </template>

    <view v-else class="empty">会议不存在或已删除</view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { meetingDetailApi, meetingCancelApi } from '@/api/meeting'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()

const meetingId = ref(null)
const loading = ref(true)
const detail = ref(null)
const canceling = ref(false)

const online = computed(() => {
  const item = detail.value
  return !!item && (item.meetingMode === 'ONLINE' || (!item.roomName && !!item.meetingNo))
})

const participantIds = computed(() => {
  const ids = detail.value?.participantIds
  return Array.isArray(ids) ? ids : []
})

const hostUserId = computed(() => detail.value?.hostUserId)

const isHost = computed(() => {
  const current = userStore.userInfo?.userId
  return current != null && hostUserId.value != null && String(current) === String(hostUserId.value)
})

const canCancel = computed(() => {
  if (!detail.value || !isHost.value) return false
  return !['CANCELLED', 'ENDED', 'DONE'].includes(detail.value.status)
})

const STATUS_TEXT = { PLANNED: '待开始', ONGOING: '进行中', DONE: '已结束', ENDED: '已结束', CANCELLED: '已取消' }
const STATUS_CLASS = { PLANNED: 'tag-blue', ONGOING: 'tag-orange', DONE: 'tag-green', ENDED: 'tag-gray', CANCELLED: 'tag-red' }

const statusInfo = computed(() => {
  const status = detail.value?.status || 'PLANNED'
  return { text: STATUS_TEXT[status] || status, cls: STATUS_CLASS[status] || 'tag-gray' }
})

const agendaText = computed(() => {
  const item = detail.value || {}
  return item.agenda || item.remark || item.rawMinutes || '暂无议程或备注'
})

function personName(id) {
  if (id == null || id === '') return '-'
  if (String(id) === String(userStore.userInfo?.userId)) return `${userStore.displayName}（我）`
  return `用户${id}`
}

async function loadDetail() {
  loading.value = true
  try {
    detail.value = (await meetingDetailApi(meetingId.value)) || null
  } catch (error) {
    detail.value = null
    console.warn('[会议详情加载失败]', error?.message || error)
  } finally {
    loading.value = false
  }
}

function copyMeetingNo() {
  if (!detail.value?.meetingNo) return
  uni.setClipboardData({
    data: String(detail.value.meetingNo),
    success: () => uni.showToast({ title: '会议号已复制', icon: 'none' })
  })
}

/** H5 端进入 WebRTC 视频会议（小程序端模板已隐藏该入口） */
function goLive() {
  const no = detail.value?.meetingNo
  if (!no) {
    uni.showToast({ title: '缺少会议号', icon: 'none' })
    return
  }
  const name = detail.value?.theme || detail.value?.meetingName || '视频会议'
  uni.navigateTo({
    url: `/pages/meeting/live?no=${encodeURIComponent(no)}&name=${encodeURIComponent(name)}`
  })
}

function cancelMeeting() {
  if (canceling.value) return
  uni.showModal({
    title: '取消会议',
    content: `确认取消「${detail.value?.theme || '该会议'}」吗？`,
    confirmText: '确认取消',
    confirmColor: '#dc2626',
    success: async (res) => {
      if (!res.confirm) return
      canceling.value = true
      try {
        await meetingCancelApi(meetingId.value)
        uni.showToast({ title: '会议已取消', icon: 'none' })
        setTimeout(() => {
          uni.navigateBack({
            delta: 1,
            fail: () => uni.switchTab({ url: '/pages/index/index' })
          })
        }, 500)
      } catch (error) {
        uni.showToast({ title: error?.message || '取消失败', icon: 'none' })
      } finally {
        canceling.value = false
      }
    }
  })
}

onLoad((options) => {
  meetingId.value = options?.id || options?.meetingId
  if (!meetingId.value) {
    loading.value = false
    uni.showToast({ title: '缺少会议ID', icon: 'none' })
    return
  }
  loadDetail()
})
</script>

<style scoped>
.detail-page {
  min-height: 100vh;
  padding: 24rpx 0 40rpx;
}

.head-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.head-title {
  flex: 1;
  margin-right: 16rpx;
  font-size: 36rpx;
  font-weight: 700;
  color: #1f2937;
  line-height: 1.45;
  word-break: break-word;
}

.head-sub {
  margin-top: 18rpx;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
}

.head-no {
  margin-left: 16rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.section-title {
  padding-left: 16rpx;
  margin-bottom: 20rpx;
  border-left: 6rpx solid #2f6bff;
  font-size: 28rpx;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.4;
}

.info-row {
  display: flex;
  align-items: flex-start;
  margin-bottom: 18rpx;
}

.join-live-btn {
  height: 88rpx;
  line-height: 88rpx;
  border-radius: 44rpx;
  background: #2f6bff;
  color: #ffffff;
  font-size: 30rpx;
  text-align: center;
  margin-bottom: 16rpx;
}

.info-row:last-child {
  margin-bottom: 0;
}

.info-label {
  width: 130rpx;
  flex: none;
  font-size: 25rpx;
  color: #9aa3b2;
}

.info-value {
  flex: 1;
  font-size: 26rpx;
  color: #374151;
  line-height: 1.6;
  word-break: break-word;
}

.with-action {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.meeting-no {
  flex: 1;
  margin-right: 16rpx;
  padding: 6rpx 14rpx;
  border-radius: 10rpx;
  background: #e8f0ff;
  color: #2f6bff;
  font-size: 26rpx;
  letter-spacing: 1rpx;
}

.copy-btn {
  flex: none;
  height: 56rpx;
  line-height: 56rpx;
  padding: 0 22rpx;
  border: 1rpx solid #2f6bff;
  border-radius: 28rpx;
  color: #2f6bff;
  font-size: 24rpx;
}

.copy-btn:active {
  opacity: 0.75;
}

.participant-list {
  display: flex;
  flex-wrap: wrap;
}

.participant-chip {
  margin: 0 14rpx 14rpx 0;
  padding: 8rpx 20rpx;
  border-radius: 999rpx;
  background: #f1f3f9;
  color: #4b5563;
  font-size: 24rpx;
}

.paragraph {
  font-size: 27rpx;
  color: #374151;
  line-height: 1.8;
  white-space: pre-wrap;
  word-break: break-word;
}

.empty-small {
  padding: 20rpx 0;
  font-size: 25rpx;
  color: #9aa3b2;
}

.tip-card {
  background: #eef4ff;
  box-shadow: none;
}

.tip-text {
  font-size: 25rpx;
  color: #2f6bff;
  line-height: 1.7;
}

.tip-text + .tip-text {
  margin-top: 8rpx;
}

.footer {
  padding: 8rpx 24rpx 0;
}

.danger-btn {
  height: 88rpx;
  line-height: 88rpx;
  border-radius: 44rpx;
  border: 1rpx solid #dc2626;
  color: #dc2626;
  font-size: 29rpx;
  font-weight: 600;
  text-align: center;
  background: #ffffff;
}

.danger-btn:active {
  opacity: 0.8;
}

.danger-btn.disabled {
  opacity: 0.5;
}
</style>
