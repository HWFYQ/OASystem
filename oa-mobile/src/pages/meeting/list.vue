<template>
  <view class="meeting-page">
    <view class="toolbar">
      <view class="tabs">
        <view
          v-for="item in tabs"
          :key="item.key"
          class="tab"
          :class="{ active: tab === item.key }"
          @click="switchTab(item.key)"
        >
          <text class="tab-text">{{ item.label }}</text>
          <text v-if="item.key === 'live' && unreadCount > 0" class="tab-badge">{{ unreadCount }}</text>
        </view>
      </view>
      <view class="create-btn" @click="openCreate">新建会议</view>
    </view>

    <!-- 我的会议 -->
    <view v-if="tab === 'mine'" class="list">
      <view v-for="item in mineList" :key="item.meetingId" class="card meeting-card" @click="goDetail(item.meetingId)">
        <view class="card-top">
          <text class="card-title">{{ item.theme || '未命名会议' }}</text>
          <text class="tag" :class="statusOf(item).cls">{{ statusOf(item).text }}</text>
        </view>
        <view class="info-line">
          <text class="info-label">时间</text>
          <text class="info-value">{{ shortTime(item.startTime) }} - {{ shortTime(item.endTime) }}</text>
        </view>
        <view class="info-line">
          <text class="info-label">地点</text>
          <view class="info-value place">
            <text class="tag" :class="isOnline(item) ? 'tag-blue' : 'tag-gray'">{{ isOnline(item) ? '线上' : '会议室' }}</text>
            <text class="place-text">{{ isOnline(item) ? (item.meetingNo || '线上会议') : (item.roomName || '会议室待定') }}</text>
          </view>
        </view>
        <view class="card-foot">
          <text class="host-text">发起人 {{ item.hostName || '-' }}</text>
          <text class="arrow">›</text>
        </view>
      </view>

      <view v-if="!mineLoading && mineList.length === 0" class="empty">暂无会议</view>
      <view v-if="mineLoading" class="loading">加载中...</view>
      <view v-else-if="mineList.length > 0 && mineFinished" class="loading">没有更多了</view>
    </view>

    <!-- 线上会议邀请 -->
    <view v-if="tab === 'live'" class="list">
      <view v-for="item in liveList" :key="item.meetingId" class="card meeting-card" @click="openLive(item)">
        <view class="card-top">
          <view class="title-wrap">
            <view v-if="isUnreadInvite(item)" class="red-dot"></view>
            <text class="card-title">{{ item.theme || '未命名会议' }}</text>
          </view>
          <text class="tag" :class="statusOf(item).cls">{{ statusOf(item).text }}</text>
        </view>
        <view class="info-line">
          <text class="info-label">时间</text>
          <text class="info-value">{{ shortTime(item.startTime) }} - {{ shortTime(item.endTime) }}</text>
        </view>
        <view class="info-line">
          <text class="info-label">会议号</text>
          <text class="info-value">{{ item.meetingNo || '-' }}</text>
        </view>
        <view class="card-foot">
          <text class="host-text">{{ item.isHost ? '我主持的会议' : ('发起人 ' + (item.hostName || '-')) }}</text>
          <text v-if="isUnreadInvite(item)" class="new-tag">未读</text>
          <text class="arrow">›</text>
        </view>
      </view>

      <view v-if="!liveLoading && liveList.length === 0" class="empty">暂无线上会议邀请</view>
      <view v-if="liveLoading" class="loading">加载中...</view>
    </view>

    <!-- 即将开始 -->
    <view v-if="tab === 'upcoming'" class="list">
      <view v-for="item in upcomingList" :key="item.meetingId" class="card meeting-card" @click="goDetail(item.meetingId)">
        <view class="card-top">
          <text class="card-title">{{ item.theme || '未命名会议' }}</text>
          <text class="tag" :class="statusOf(item).cls">{{ statusOf(item).text }}</text>
        </view>
        <view class="info-line">
          <text class="info-label">时间</text>
          <text class="info-value">{{ shortTime(item.startTime) }} - {{ shortTime(item.endTime) }}</text>
        </view>
        <view class="info-line">
          <text class="info-label">地点</text>
          <view class="info-value place">
            <text class="tag" :class="isOnline(item) ? 'tag-blue' : 'tag-gray'">{{ isOnline(item) ? '线上' : '会议室' }}</text>
            <text class="place-text">{{ isOnline(item) ? (item.meetingNo || '线上会议') : (item.roomName || '会议室待定') }}</text>
          </view>
        </view>
        <view class="card-foot">
          <text class="upcoming-tip">{{ upcomingTip(item) }}</text>
          <text class="arrow">›</text>
        </view>
      </view>

      <view v-if="!upcomingLoading && upcomingList.length === 0" class="empty">未来 24 小时暂无会议</view>
      <view v-if="upcomingLoading" class="loading">加载中...</view>
    </view>

    <!-- 新建会议弹层 -->
    <view v-if="createVisible" class="modal-mask" @click="closeCreate">
      <view class="modal" @click.stop>
        <view class="modal-title">新建会议</view>

        <view class="form-item">
          <text class="form-label">会议主题</text>
          <input v-model="form.theme" class="form-input" maxlength="120" placeholder="请输入会议主题" />
        </view>

        <view class="form-item">
          <text class="form-label">会议方式</text>
          <view class="mode-switch">
            <view class="mode-item" :class="{ active: form.mode === 'ONLINE' }" @click="form.mode = 'ONLINE'">线上会议</view>
            <view class="mode-item" :class="{ active: form.mode === 'OFFLINE' }" @click="form.mode = 'OFFLINE'">线下会议室</view>
          </view>
        </view>

        <view v-if="form.mode === 'OFFLINE'" class="form-item">
          <text class="form-label">会议室</text>
          <input v-model="form.roomId" class="form-input" type="number" placeholder="请输入会议室ID（数字）" />
        </view>

        <view class="form-item">
          <text class="form-label">开始时间</text>
          <view class="time-row">
            <picker mode="date" :value="form.startDate" @change="onDateChange('startDate', $event)">
              <view class="picker-value">{{ form.startDate }}</view>
            </picker>
            <picker mode="time" :value="form.startTime" @change="onDateChange('startTime', $event)">
              <view class="picker-value">{{ form.startTime }}</view>
            </picker>
          </view>
        </view>

        <view class="form-item">
          <text class="form-label">结束时间</text>
          <view class="time-row">
            <picker mode="date" :value="form.endDate" @change="onDateChange('endDate', $event)">
              <view class="picker-value">{{ form.endDate }}</view>
            </picker>
            <picker mode="time" :value="form.endTime" @change="onDateChange('endTime', $event)">
              <view class="picker-value">{{ form.endTime }}</view>
            </picker>
          </view>
        </view>

        <view class="form-item">
          <text class="form-label">参会人</text>
          <input v-model="form.participants" class="form-input" placeholder="参会人ID，多个用逗号分隔（可留空）" />
        </view>

        <view class="modal-actions">
          <view class="modal-btn ghost" @click="closeCreate">取消</view>
          <view class="modal-btn primary" :class="{ disabled: createLoading }" @click="submitCreate">确认创建</view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { onShow, onPullDownRefresh, onReachBottom } from '@dcloudio/uni-app'
import {
  meetingPageApi,
  meetingCreateApi,
  meetingUpcomingApi,
  meetingLiveInvitesApi,
  meetingInviteReadApi
} from '@/api/meeting'
import { useUserStore } from '@/store/user'
import { shortTime } from '@/utils/dict'

const userStore = useUserStore()

const PAGE_SIZE = 10
const tabs = [
  { key: 'mine', label: '我的会议' },
  { key: 'live', label: '线上会议邀请' },
  { key: 'upcoming', label: '即将开始' }
]

const tab = ref('mine')
const mineList = ref([])
const mineCurrent = ref(1)
const mineLoading = ref(false)
const mineFinished = ref(false)
const liveList = ref([])
const liveLoading = ref(false)
const upcomingList = ref([])
const upcomingLoading = ref(false)
const loaded = reactive({ live: false, upcoming: false })

const unreadCount = computed(() => liveList.value.filter((item) => isUnreadInvite(item)).length)

const createVisible = ref(false)
const createLoading = ref(false)
const form = reactive({
  theme: '',
  mode: 'ONLINE',
  roomId: '',
  participants: '',
  startDate: '',
  startTime: '',
  endDate: '',
  endTime: ''
})

const STATUS_TEXT = { PLANNED: '待开始', ONGOING: '进行中', DONE: '已结束', ENDED: '已结束', CANCELLED: '已取消' }
const STATUS_CLASS = { PLANNED: 'tag-blue', ONGOING: 'tag-orange', DONE: 'tag-green', ENDED: 'tag-gray', CANCELLED: 'tag-red' }

function parsePage(res) {
  const records = Array.isArray(res) ? res : res?.records || res?.list || res?.rows || []
  const rawTotal = Array.isArray(res) ? res.length : res?.total ?? res?.totalCount
  return { records, total: rawTotal == null ? records.length : Number(rawTotal) || 0 }
}

function isOnline(item) {
  return item.meetingMode === 'ONLINE' || (!item.roomName && !!item.meetingNo)
}

function isUnreadInvite(item) {
  return !item.isHost && item.inviteStatus === 'PENDING'
}

function statusOf(item) {
  let status = item.status
  if (!status) status = item.ongoing ? 'ONGOING' : 'PLANNED'
  return { text: STATUS_TEXT[status] || '待开始', cls: STATUS_CLASS[status] || 'tag-gray' }
}

function upcomingTip(item) {
  if (item.ongoing || item.status === 'ONGOING') return '正在进行'
  const minutes = Number(item.minutesToStart)
  if (!Number.isFinite(minutes)) return '即将开始'
  if (minutes <= 0) return '即将开始'
  if (minutes < 60) return `${minutes} 分钟后开始`
  return `${Math.floor(minutes / 60)} 小时后开始`
}

async function loadMine(reset = false) {
  if (mineLoading.value) return
  if (!reset && mineFinished.value) return
  if (reset) {
    mineCurrent.value = 1
    mineFinished.value = false
  }
  mineLoading.value = true
  try {
    const res = await meetingPageApi({
      current: mineCurrent.value,
      size: PAGE_SIZE,
      userId: userStore.userInfo?.userId
    })
    const page = parsePage(res)
    mineList.value = reset ? page.records : mineList.value.concat(page.records)
    mineFinished.value = page.records.length < PAGE_SIZE
    if (!mineFinished.value) mineCurrent.value += 1
  } catch (error) {
    if (reset) mineList.value = []
    console.warn('[会议列表加载失败]', error?.message || error)
  } finally {
    mineLoading.value = false
  }
}

async function loadLive() {
  liveLoading.value = true
  try {
    liveList.value = (await meetingLiveInvitesApi()) || []
    loaded.live = true
  } catch (error) {
    liveList.value = []
    console.warn('[线上会议邀请加载失败]', error?.message || error)
  } finally {
    liveLoading.value = false
  }
}

async function loadUpcoming() {
  upcomingLoading.value = true
  try {
    upcomingList.value = (await meetingUpcomingApi()) || []
    loaded.upcoming = true
  } catch (error) {
    upcomingList.value = []
    console.warn('[即将开始会议加载失败]', error?.message || error)
  } finally {
    upcomingLoading.value = false
  }
}

function switchTab(key) {
  if (tab.value === key) return
  tab.value = key
  if (key === 'mine') loadMine(true)
  else if (key === 'live' && !loaded.live) loadLive()
  else if (key === 'upcoming' && !loaded.upcoming) loadUpcoming()
}

async function refreshCurrent() {
  if (tab.value === 'mine') await loadMine(true)
  else if (tab.value === 'live') await loadLive()
  else await loadUpcoming()
}

function goDetail(id) {
  if (!id) return
  uni.navigateTo({ url: `/pages/meeting/detail?id=${id}` })
}

async function openLive(item) {
  if (!item?.meetingId) return
  if (isUnreadInvite(item)) {
    try {
      await meetingInviteReadApi(item.meetingId)
      item.inviteStatus = 'READ'
    } catch (error) {
      console.warn('[标记邀请已读失败]', error?.message || error)
    }
  }
  goDetail(item.meetingId)
}

function pad(n) {
  return String(n).padStart(2, '0')
}

function formatDate(date) {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

function formatTime(date) {
  return `${pad(date.getHours())}:${pad(date.getMinutes())}`
}

function parseDateTime(dateText, timeText) {
  return new Date(`${dateText} ${timeText}:00`.replace(/-/g, '/'))
}

function openCreate() {
  const start = new Date(Date.now() + 30 * 60 * 1000)
  const end = new Date(start.getTime() + 60 * 60 * 1000)
  form.theme = ''
  form.mode = 'ONLINE'
  form.roomId = ''
  form.participants = ''
  form.startDate = formatDate(start)
  form.startTime = formatTime(start)
  form.endDate = formatDate(end)
  form.endTime = formatTime(end)
  createVisible.value = true
}

function closeCreate() {
  if (createLoading.value) return
  createVisible.value = false
}

function onDateChange(field, event) {
  form[field] = event?.detail?.value || form[field]
}

function parseParticipantIds(text) {
  const ids = String(text || '')
    .split(/[,，、\s]+/)
    .filter((item) => /^\d+$/.test(item))
    .map((item) => Number(item))
  return Array.from(new Set(ids))
}

async function submitCreate() {
  if (createLoading.value) return
  const theme = form.theme.trim()
  if (!theme) {
    uni.showToast({ title: '请输入会议主题', icon: 'none' })
    return
  }
  const start = parseDateTime(form.startDate, form.startTime)
  const end = parseDateTime(form.endDate, form.endTime)
  if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime()) || start.getTime() >= end.getTime()) {
    uni.showToast({ title: '结束时间需晚于开始时间', icon: 'none' })
    return
  }
  let roomId = null
  if (form.mode === 'OFFLINE') {
    if (!/^\d+$/.test(form.roomId.trim())) {
      uni.showToast({ title: '请填写数字会议室ID', icon: 'none' })
      return
    }
    roomId = Number(form.roomId.trim())
  }

  const payload = {
    theme,
    startTime: `${form.startDate} ${form.startTime}:00`,
    endTime: `${form.endDate} ${form.endTime}:00`,
    meetingMode: form.mode,
    hostUserId: userStore.userInfo?.userId,
    participantIds: parseParticipantIds(form.participants)
  }
  if (roomId) payload.roomId = roomId

  createLoading.value = true
  try {
    await meetingCreateApi(payload)
    createVisible.value = false
    uni.showToast({ title: '创建成功', icon: 'none' })
    tab.value = 'mine'
    await loadMine(true)
  } catch (error) {
    // request 层已弹出错误提示
  } finally {
    createLoading.value = false
  }
}

onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  refreshCurrent()
})

onPullDownRefresh(async () => {
  await refreshCurrent()
  uni.stopPullDownRefresh()
})

onReachBottom(() => {
  if (tab.value === 'mine') loadMine(false)
})
</script>

<style scoped>
.meeting-page {
  min-height: 100vh;
  padding-bottom: 40rpx;
}

.toolbar {
  display: flex;
  align-items: center;
  padding: 28rpx 24rpx 40rpx;
  background: linear-gradient(160deg, #d9e9ff 0%, #e9f2ff 58%, #f4f9ff 100%);
  border-bottom-left-radius: 40rpx;
  border-bottom-right-radius: 40rpx;
}

.tabs {
  flex: 1;
  display: flex;
  align-items: center;
  min-width: 0;
}

.tab {
  position: relative;
  padding: 14rpx 10rpx 16rpx;
  margin-right: 12rpx;
  display: flex;
  align-items: center;
  white-space: nowrap;
}

.tab-text {
  font-size: 26rpx;
  color: #6b7280;
}

.tab.active .tab-text {
  color: #2f6bff;
  font-weight: 600;
}

.tab.active::after {
  position: absolute;
  left: 50%;
  bottom: 0;
  width: 44rpx;
  height: 6rpx;
  margin-left: -22rpx;
  border-radius: 6rpx;
  background: #2f6bff;
  content: '';
}

.tab-badge {
  min-width: 28rpx;
  height: 28rpx;
  line-height: 28rpx;
  margin-left: 6rpx;
  padding: 0 8rpx;
  border-radius: 14rpx;
  background: #dc2626;
  color: #ffffff;
  font-size: 20rpx;
  text-align: center;
}

.create-btn {
  flex: none;
  height: 60rpx;
  line-height: 60rpx;
  padding: 0 24rpx;
  border-radius: 30rpx;
  background: linear-gradient(135deg, #3b7bff, #2f6bff);
  color: #ffffff;
  font-size: 24rpx;
  font-weight: 600;
}

.create-btn:active {
  opacity: 0.85;
}

.list {
  padding-top: 12rpx;
}

.meeting-card:active {
  background: #fafbff;
}

.card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.title-wrap {
  flex: 1;
  display: flex;
  align-items: flex-start;
  margin-right: 16rpx;
}

.card-title {
  flex: 1;
  font-size: 30rpx;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.45;
  word-break: break-word;
}

.red-dot {
  width: 14rpx;
  height: 14rpx;
  margin: 12rpx 12rpx 0 0;
  border-radius: 50%;
  background: #dc2626;
  flex-shrink: 0;
}

.info-line {
  display: flex;
  align-items: center;
  margin-top: 16rpx;
}

.info-label {
  width: 80rpx;
  flex: none;
  font-size: 24rpx;
  color: #9aa3b2;
}

.info-value {
  flex: 1;
  font-size: 25rpx;
  color: #374151;
  line-height: 1.5;
  word-break: break-word;
}

.place {
  display: flex;
  align-items: center;
}

.place-text {
  margin-left: 12rpx;
  font-size: 25rpx;
  color: #374151;
}

.card-foot {
  margin-top: 20rpx;
  padding-top: 18rpx;
  border-top: 1rpx solid #eef1f7;
  display: flex;
  align-items: center;
}

.host-text {
  font-size: 24rpx;
  color: #8a94a6;
}

.upcoming-tip {
  font-size: 24rpx;
  color: #2f6bff;
}

.new-tag {
  margin-left: 16rpx;
  padding: 2rpx 12rpx;
  border-radius: 999rpx;
  background: #feecec;
  color: #dc2626;
  font-size: 20rpx;
}

.arrow {
  margin-left: auto;
  font-size: 38rpx;
  color: #c4cad6;
  line-height: 1;
}

.loading {
  padding: 28rpx 0;
  text-align: center;
  font-size: 24rpx;
  color: #9aa3b2;
}

/* 新建会议弹层 */
.modal-mask {
  position: fixed;
  top: 0;
  right: 0;
  bottom: 0;
  left: 0;
  z-index: 99;
  display: flex;
  align-items: flex-end;
  background: rgba(17, 24, 39, 0.45);
}

.modal {
  width: 100%;
  max-height: 88vh;
  overflow-y: auto;
  padding: 32rpx 32rpx calc(32rpx + constant(safe-area-inset-bottom));
  padding-bottom: calc(32rpx + env(safe-area-inset-bottom));
  background: #ffffff;
  border-radius: 28rpx 28rpx 0 0;
}

.modal-title {
  margin-bottom: 24rpx;
  font-size: 32rpx;
  font-weight: 700;
  color: #1f2937;
  text-align: center;
}

.form-item {
  margin-bottom: 24rpx;
}

.form-label {
  display: block;
  margin-bottom: 12rpx;
  font-size: 25rpx;
  color: #4b5563;
}

.form-input {
  width: 100%;
  height: 76rpx;
  padding: 0 20rpx;
  background: #f4f6fb;
  border-radius: 14rpx;
  font-size: 26rpx;
  color: #1f2937;
}

.mode-switch {
  display: flex;
  padding: 6rpx;
  background: #f4f6fb;
  border-radius: 14rpx;
}

.mode-item {
  flex: 1;
  height: 64rpx;
  line-height: 64rpx;
  border-radius: 10rpx;
  text-align: center;
  font-size: 26rpx;
  color: #6b7280;
}

.mode-item.active {
  background: #ffffff;
  color: #2f6bff;
  font-weight: 600;
  box-shadow: 0 4rpx 12rpx rgba(47, 107, 255, 0.12);
}

.time-row {
  display: flex;
}

.time-row picker {
  flex: 1;
}

.time-row picker + picker {
  margin-left: 16rpx;
}

.picker-value {
  height: 76rpx;
  line-height: 76rpx;
  padding: 0 20rpx;
  background: #f4f6fb;
  border-radius: 14rpx;
  font-size: 26rpx;
  color: #1f2937;
  text-align: center;
}

.modal-actions {
  display: flex;
  margin-top: 8rpx;
}

.modal-btn {
  flex: 1;
  height: 84rpx;
  line-height: 84rpx;
  border-radius: 42rpx;
  text-align: center;
  font-size: 29rpx;
  font-weight: 600;
}

.modal-btn.ghost {
  margin-right: 20rpx;
  background: #f1f3f9;
  color: #4b5563;
}

.modal-btn.primary {
  background: linear-gradient(135deg, #3b7bff, #2f6bff);
  color: #ffffff;
}

.modal-btn.primary.disabled {
  opacity: 0.55;
}
</style>
