<template>
  <view class="workbench">
    <!-- 顶部渐变头 -->
    <view class="hero">
      <view class="hero-top">
        <view class="hero-info">
          <view class="hero-greeting">{{ greetingText }}，{{ displayName }}</view>
          <view class="hero-meta">
            {{ roleText }}<text v-if="deptName"> · {{ deptName }}</text>
          </view>
        </view>
      </view>
    </view>

    <!-- 四项统计 -->
    <view class="stats card">
      <view v-for="item in statList" :key="item.key" class="stat-item" @click="goStat(item)">
        <text class="stat-num">{{ item.value }}</text>
        <text class="stat-label">{{ item.label }}</text>
      </view>
    </view>

    <!-- 快捷入口 -->
    <view class="section">
      <view class="section-head">
        <text class="section-title">快捷入口</text>
      </view>
      <view class="card grid-card">
        <view class="grid">
          <view v-for="item in quickEntries" :key="item.key" class="grid-item" @click="goQuick(item)">
            <view class="grid-icon" :class="'tone-' + item.tone">{{ item.short }}</view>
            <text class="grid-label">{{ item.label }}</text>
          </view>
        </view>
      </view>
    </view>

    <!-- 今日考勤 -->
    <view class="section">
      <view class="section-head">
        <text class="section-title">今日考勤</text>
        <text class="section-link" @click="goAttendance">考勤详情 ›</text>
      </view>
      <view class="card attend-card">
        <view v-if="todayRecord" class="attend-row">
          <view class="attend-block">
            <text class="attend-label">上班打卡</text>
            <text class="attend-time">{{ amText }}</text>
          </view>
          <view class="attend-line"></view>
          <view class="attend-block">
            <text class="attend-label">下班打卡</text>
            <text class="attend-time">{{ pmText }}</text>
          </view>
        </view>
        <view v-else class="attend-empty">
          <text class="attend-empty-title">今日未打卡</text>
          <text class="attend-empty-tip">记得上下班按时打卡</text>
        </view>
        <view class="attend-btn" @click="goAttendance">去打卡</view>
      </view>
    </view>

    <!-- 最新通知 -->
    <view class="section">
      <view class="section-head">
        <text class="section-title">最新通知</text>
        <view class="section-right" @click="goNoticeList">
          <text v-if="unreadCount > 0" class="unread-badge">{{ unreadCount }} 未读</text>
          <text class="section-link">全部 ›</text>
        </view>
      </view>
      <view class="card notice-card">
        <view
          v-for="(item, index) in noticeList"
          :key="item.id || index"
          class="notice-item"
          @click="openNotice(item)"
        >
          <view class="notice-dot"></view>
          <view class="notice-body">
            <text class="notice-title">{{ item.title }}</text>
            <text class="notice-time">{{ item.time }}</text>
          </view>
        </view>
        <view v-if="noticeList.length === 0" class="empty">暂无通知</view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onShow, onPullDownRefresh } from '@dcloudio/uni-app'
import { processStatisticsApi } from '@/api/process'
import { noticePageApi, noticeUnreadCountApi } from '@/api/notice'
import { monthAttendsApi } from '@/api/attendance'
import { useUserStore } from '@/store/user'
import { greeting, shortTime } from '@/utils/dict'
import { requestNotifyPermission, startMessageWatcher } from '@/utils/messageCenter'

const userStore = useUserStore()

const stats = ref({ todo: 0, started: 0, done: 0, cc: 0 })
const todayRecord = ref(null)
const noticeList = ref([])
const unreadCount = ref(0)

const greetingText = computed(() => greeting())
const displayName = computed(() => userStore.displayName)
const roleText = computed(() => userStore.roleName || '员工')
const deptName = computed(() => userStore.userInfo?.deptName || '')

const statList = computed(() => [
  { key: 'todo', label: '待我审批', value: stats.value.todo, url: '/pages/todo/todo', tab: true },
  { key: 'started', label: '我发起的', value: stats.value.started, url: '/pages/process/started' },
  { key: 'done', label: '我已审批', value: stats.value.done, url: '/pages/process/approved' },
  { key: 'cc', label: '抄送我的', value: stats.value.cc, url: '/pages/process/cc' }
])

const amText = computed(() => clockText(todayRecord.value?.amTime ?? todayRecord.value?.am_time))
const pmText = computed(() => clockText(todayRecord.value?.pmTime ?? todayRecord.value?.pm_time))

const quickEntries = [
  { key: 'holiday', label: '请假', short: '假', tone: 'blue', url: '/pages/process/form?type=holiday' },
  { key: 'bursement', label: '报销', short: '报', tone: 'green', url: '/pages/process/form?type=bursement' },
  { key: 'evection', label: '出差', short: '差', tone: 'orange', url: '/pages/process/form?type=evection' },
  { key: 'overtime', label: '加班', short: '加', tone: 'purple', url: '/pages/process/form?type=overtime' },
  { key: 'patch', label: '补卡', short: '卡', tone: 'red', url: '/pages/process/form?type=attendance-patch' },
  { key: 'attendance', label: '考勤打卡', short: '勤', tone: 'cyan', url: '/pages/attendance/index' },
  { key: 'notice', label: '通知公告', short: '告', tone: 'blue', url: '/pages/notice/list' },
  { key: 'meeting', label: '会议', short: '会', tone: 'purple', url: '/pages/meeting/list' },
  { key: 'ai', label: 'AI助手', short: 'AI', tone: 'green', url: '/pages/ai/assistant' }
]

function pad(n) {
  return String(n).padStart(2, '0')
}

function formatDate(date) {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

function clockText(value) {
  if (!value) return '未打卡'
  const text = String(value)
  return text.length >= 5 ? text.slice(0, 5) : text
}

/** 后端字段可能缺失或改名，按优先级取第一个有效数字 */
function pickNumber(source, keys) {
  if (!source) return 0
  for (let i = 0; i < keys.length; i += 1) {
    const value = source[keys[i]]
    if (value !== undefined && value !== null && value !== '') {
      const num = Number(value)
      return Number.isFinite(num) ? num : 0
    }
  }
  return 0
}

function normalizeNotice(row) {
  const id = row?.noticeId ?? row?.contentId ?? row?.id ?? ''
  const title = row?.noticeTitle ?? row?.title ?? '无标题'
  const time = row?.noticeTime ?? row?.createTime ?? row?.publishTime ?? row?.updateTime ?? ''
  return { id, title, time: time ? shortTime(time) : '-' }
}

async function loadStats() {
  try {
    const res = await processStatisticsApi(userStore.userInfo?.userId)
    const data = res || {}
    stats.value = {
      todo: pickNumber(data, ['todoCount', 'todo', 'todoNum']),
      started: pickNumber(data, ['startedCount', 'started', 'startedNum']),
      done: pickNumber(data, ['doneCount', 'approvedCount', 'done', 'doneNum']),
      cc: pickNumber(data, ['ccCount', 'cc', 'ccNum', 'copyCount'])
    }
  } catch (error) {
    console.warn('[统计加载失败]', error?.message || error)
  }
}

async function loadAttendance() {
  try {
    const now = new Date()
    const res = await monthAttendsApi(
      userStore.userInfo?.userId,
      now.getFullYear(),
      now.getMonth() + 1
    )
    const rows = Array.isArray(res) ? res : res?.records || res?.list || []
    const today = formatDate(now)
    todayRecord.value =
      rows.find((row) => {
        const date = row?.attendDate ?? row?.attend_date ?? row?.date ?? ''
        return String(date).slice(0, 10) === today
      }) || null
  } catch (error) {
    todayRecord.value = null
    console.warn('[考勤加载失败]', error?.message || error)
  }
}

async function loadNotices() {
  try {
    const res = await noticePageApi({
      current: 1,
      size: 3,
      userId: userStore.userInfo?.userId
    })
    const rows = Array.isArray(res) ? res : res?.records || res?.list || []
    noticeList.value = rows.slice(0, 3).map(normalizeNotice)
  } catch (error) {
    noticeList.value = []
    console.warn('[通知加载失败]', error?.message || error)
  }
}

async function loadUnread() {
  try {
    const res = await noticeUnreadCountApi(userStore.userInfo?.userId)
    unreadCount.value =
      typeof res === 'number' ? res : Number(res?.count ?? res?.unreadCount ?? 0) || 0
  } catch (error) {
    unreadCount.value = 0
  }
}

async function loadAll() {
  await Promise.allSettled([loadStats(), loadAttendance(), loadNotices(), loadUnread()])
}

function goStat(item) {
  if (item.tab) {
    uni.switchTab({ url: item.url })
    return
  }
  uni.navigateTo({ url: item.url })
}

function goQuick(item) {
  uni.navigateTo({ url: item.url })
}

function goAttendance() {
  uni.navigateTo({ url: '/pages/attendance/index' })
}

function goNoticeList() {
  uni.navigateTo({ url: '/pages/notice/list' })
}

function openNotice(item) {
  if (!item.id) {
    goNoticeList()
    return
  }
  uni.navigateTo({ url: `/pages/notice/detail?id=${item.id}` })
}

onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  loadAll()
  // 启动未读轮询（TabBar 角标 + H5 浏览器通知）
  startMessageWatcher()
  requestNotifyPermission()
})

onPullDownRefresh(async () => {
  await loadAll()
  uni.stopPullDownRefresh()
})
</script>

<style scoped>
.workbench {
  min-height: 100vh;
  padding-bottom: 40rpx;
}

/* ===== 顶部渐变头（模板同款浅蓝，深色文字保证清晰） ===== */
.hero {
  padding: calc(var(--status-bar-height, 0px) + 40rpx) 32rpx 104rpx;
  background: linear-gradient(160deg, #d9e9ff 0%, #e9f2ff 58%, #f4f9ff 100%);
  border-bottom-left-radius: 40rpx;
  border-bottom-right-radius: 40rpx;
}

.hero-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.hero-info {
  flex: 1;
  min-width: 0;
  color: #12325e;
}

.hero-greeting {
  font-size: 38rpx;
  font-weight: 700;
  line-height: 1.4;
}

.hero-meta {
  margin-top: 10rpx;
  font-size: 24rpx;
  color: #4a678f;
}

/* ===== 统计卡 ===== */
.stats {
  display: flex;
  margin: -64rpx 24rpx 24rpx;
  padding: 32rpx 8rpx;
  border-radius: 28rpx;
}

.stat-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.stat-num {
  font-size: 42rpx;
  font-weight: 700;
  color: #1f2937;
  line-height: 1.2;
}

.stat-item:nth-child(1) .stat-num {
  color: #2f6bff;
}

.stat-item:nth-child(2) .stat-num {
  color: #f59e0b;
}

.stat-item:nth-child(3) .stat-num {
  color: #16a34a;
}

.stat-item:nth-child(4) .stat-num {
  color: #7c5cf5;
}

.stat-label {
  margin-top: 10rpx;
  font-size: 23rpx;
  color: #8a94a6;
}

/* ===== 通用区块 ===== */
.section {
  margin-top: 8rpx;
}

.section-head {
  margin: 0 40rpx 16rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.section-title {
  padding-left: 18rpx;
  border-left: 6rpx solid #2f6bff;
  border-radius: 3rpx;
  font-size: 30rpx;
  font-weight: 700;
  line-height: 1.2;
  color: #1a2b4a;
}

.section-right {
  display: flex;
  align-items: center;
}

.section-link {
  font-size: 24rpx;
  color: #2f6bff;
}

.unread-badge {
  margin-right: 14rpx;
  padding: 2rpx 12rpx;
  border-radius: 999rpx;
  background: #feecec;
  color: #dc2626;
  font-size: 20rpx;
}

/* ===== 九宫格 ===== */
.grid-card {
  padding: 20rpx 8rpx 8rpx;
}

.grid {
  display: flex;
  flex-wrap: wrap;
}

.grid-item {
  width: 33.333%;
  padding: 16rpx 0 24rpx;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.grid-item:active {
  opacity: 0.75;
}

.grid-icon {
  width: 88rpx;
  height: 88rpx;
  border-radius: 50%;
  color: #ffffff;
  font-size: 30rpx;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 8rpx 18rpx rgba(47, 107, 255, 0.18);
}

.tone-blue {
  background: linear-gradient(135deg, #4b82ff, #2f6bff);
}

.tone-green {
  background: linear-gradient(135deg, #34d399, #10b981);
}

.tone-orange {
  background: linear-gradient(135deg, #fbbf24, #f59e0b);
}

.tone-purple {
  background: linear-gradient(135deg, #a78bfa, #7c5cf5);
}

.tone-red {
  background: linear-gradient(135deg, #fb7185, #ef4444);
}

.tone-cyan {
  background: linear-gradient(135deg, #38bdf8, #0ea5e9);
}

.grid-label {
  margin-top: 14rpx;
  font-size: 24rpx;
  color: #4b5563;
}

/* ===== 今日考勤 ===== */
.attend-card {
  padding: 30rpx 28rpx;
}

.attend-row {
  display: flex;
  align-items: center;
}

.attend-block {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.attend-line {
  width: 1rpx;
  height: 64rpx;
  background: #eef1f7;
}

.attend-label {
  font-size: 23rpx;
  color: #8a94a6;
}

.attend-time {
  margin-top: 12rpx;
  font-size: 36rpx;
  font-weight: 700;
  color: #2f6bff;
}

.attend-empty {
  padding: 12rpx 0 6rpx;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.attend-empty-title {
  font-size: 30rpx;
  font-weight: 600;
  color: #4b5563;
}

.attend-empty-tip {
  margin-top: 10rpx;
  font-size: 23rpx;
  color: #9aa3b2;
}

.attend-btn {
  margin-top: 24rpx;
  height: 72rpx;
  line-height: 72rpx;
  text-align: center;
  border-radius: 36rpx;
  background: #eef3ff;
  color: #2f6bff;
  font-size: 27rpx;
  font-weight: 500;
}

.attend-btn:active {
  background: #e2ebff;
}

/* ===== 通知 ===== */
.notice-card {
  padding: 6rpx 28rpx;
}

.notice-item {
  display: flex;
  align-items: flex-start;
  padding: 24rpx 0;
  border-bottom: 1rpx solid #f2f4f9;
}

.notice-item:last-child {
  border-bottom: none;
}

.notice-item:active {
  opacity: 0.75;
}

.notice-dot {
  flex-shrink: 0;
  width: 12rpx;
  height: 12rpx;
  margin: 14rpx 16rpx 0 0;
  border-radius: 50%;
  background: #2f6bff;
}

.notice-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.notice-title {
  font-size: 27rpx;
  color: #1f2937;
  line-height: 1.5;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.notice-time {
  margin-top: 8rpx;
  font-size: 22rpx;
  color: #9aa3b2;
}
</style>
