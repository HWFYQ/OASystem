<template>
  <view class="page">
    <view class="head">
      <view class="head-main">
        <view class="head-title">考勤打卡</view>
        <view class="head-sub">{{ todayText }} · {{ weekText }}</view>
      </view>
      <view class="head-link" @click="goPatch">补卡申请</view>
    </view>

    <!-- 打卡卡 -->
    <view class="card punch-card">
      <view class="clock-row">
        <text class="clock">{{ nowTime }}</text>
        <text class="day-status" :class="{ done: !!todayOff, active: !!todayOn }">{{ statusText }}</text>
      </view>

      <view class="punch-status">
        <view class="punch-item">
          <text class="punch-label">上班打卡</text>
          <text class="punch-time" :class="{ muted: !todayOn }">{{ todayOn || '未打卡' }}</text>
          <text v-if="todayOnStatus" class="punch-note">{{ todayOnStatus }}</text>
        </view>
        <view class="punch-divider"></view>
        <view class="punch-item">
          <text class="punch-label">下班打卡</text>
          <text class="punch-time" :class="{ muted: !todayOff }">{{ todayOff || '未打卡' }}</text>
          <text v-if="todayOffStatus" class="punch-note">{{ todayOffStatus }}</text>
        </view>
      </view>

      <view class="punch-actions">
        <view
          class="punch-btn on"
          :class="{ disabled: !!todayOn || punching === 8 }"
          @click="handlePunch(8)"
        >
          {{ punching === 8 ? '打卡中...' : todayOn ? '已上班打卡' : '上班打卡' }}
        </view>
        <view
          class="punch-btn off"
          :class="{ disabled: !!todayOff || !todayOn || punching === 9 }"
          @click="handlePunch(9)"
        >
          {{ punching === 9 ? '打卡中...' : todayOff ? '已下班打卡' : '下班打卡' }}
        </view>
      </view>

      <view class="punch-tip">打卡前将获取定位，定位失败仍可继续打卡</view>
    </view>

    <!-- 本月统计 -->
    <view class="section-head">
      <text class="section-title">本月统计</text>
      <text class="section-sub">{{ monthLabel }}</text>
    </view>
    <view class="card stats-card">
      <view class="stat-item">
        <text class="stat-num">{{ stats.normalCount }}</text>
        <text class="stat-label">正常</text>
      </view>
      <view class="stat-item">
        <text class="stat-num warn">{{ stats.lateCount }}</text>
        <text class="stat-label">迟到</text>
      </view>
      <view class="stat-item">
        <text class="stat-num warn">{{ stats.earlyLeaveCount }}</text>
        <text class="stat-label">早退</text>
      </view>
      <view class="stat-item">
        <text class="stat-num danger">{{ stats.missingCount }}</text>
        <text class="stat-label">缺勤</text>
      </view>
      <view class="stat-item">
        <text class="stat-num">{{ stats.leaveDays }}</text>
        <text class="stat-label">请假(天)</text>
      </view>
    </view>

    <!-- 本月记录 -->
    <view class="section-head">
      <text class="section-title">本月记录</text>
      <text class="section-sub">共 {{ records.length }} 天</text>
    </view>
    <view class="card record-card">
      <view v-for="item in records" :key="item.key" class="record-item">
        <view class="record-top">
          <text class="record-date">{{ item.dateText }}</text>
          <text class="record-week">{{ item.weekOfday }}</text>
        </view>
        <view class="record-line">
          <text class="record-label">上班</text>
          <text class="record-time" :class="{ muted: !item.amTime }">{{ item.amTime || '未打卡' }}</text>
          <text v-if="item.amStatus" class="record-status">{{ item.amStatus }}</text>
        </view>
        <view class="record-line">
          <text class="record-label">下班</text>
          <text class="record-time" :class="{ muted: !item.pmTime }">{{ item.pmTime || '未打卡' }}</text>
          <text v-if="item.pmStatus" class="record-status">{{ item.pmStatus }}</text>
        </view>
        <view v-if="item.remark" class="record-remark">{{ item.remark }}</view>
      </view>
      <view v-if="!loading && records.length === 0" class="empty">本月暂无考勤记录</view>
      <view v-if="loading" class="loading">加载中...</view>
    </view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onShow, onHide, onUnload, onPullDownRefresh } from '@dcloudio/uni-app'
import { attendApi, monthAttendsApi, monthAttendStatsApi } from '@/api/attendance'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()

const now = new Date()
const year = now.getFullYear()
const month = now.getMonth() + 1
const todayStr = formatDate(now)
const monthLabel = `${year}年${month}月`

const nowTime = ref(formatClock(now))
const records = ref([])
const stats = ref({
  normalCount: 0,
  lateCount: 0,
  earlyLeaveCount: 0,
  missingCount: 0,
  leaveDays: 0
})
const loading = ref(false)
const punching = ref(null)

let timer = null

const todayText = formatDateText(now)
const weekText = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][now.getDay()]

const todayRecord = computed(() => records.value.find((item) => item.date === todayStr) || null)
const todayOn = computed(() => todayRecord.value?.amTime || '')
const todayOff = computed(() => todayRecord.value?.pmTime || '')
const todayOnStatus = computed(() => todayRecord.value?.amStatus || '')
const todayOffStatus = computed(() => todayRecord.value?.pmStatus || '')
const statusText = computed(() => {
  if (todayOff.value) return '今日已完成'
  if (todayOn.value) return '工作进行中'
  return '尚未打卡'
})

function pad(n) {
  return String(n).padStart(2, '0')
}

function formatDate(date) {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

function formatDateText(date) {
  return `${date.getMonth() + 1}月${date.getDate()}日`
}

function formatClock(date) {
  return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

/** 兼容后端返回的完整时间戳 / HH:mm:ss，统一展示为 HH:mm */
function timeOnly(value) {
  if (!value) return ''
  const text = String(value).replace('T', ' ')
  if (text.includes(' ')) return text.slice(11, 16)
  return text.length >= 5 ? text.slice(0, 5) : text
}

function dateOnly(value) {
  if (!value) return ''
  return String(value).replace('T', ' ').slice(0, 10)
}

function normalizeRecord(row, index) {
  const date = dateOnly(row?.attend_date ?? row?.attendDate ?? row?.date)
  return {
    key: row?.attendsId ?? row?.id ?? `${date}-${index}`,
    date,
    dateText: date ? date.slice(5) : '-',
    weekOfday: row?.weekOfday ?? row?.week_ofday ?? '',
    amTime: timeOnly(row?.amTime ?? row?.am_time),
    pmTime: timeOnly(row?.pmTime ?? row?.pm_time),
    amStatus: row?.amStatusName ?? row?.am_status_name ?? '',
    pmStatus: row?.pmStatusName ?? row?.pm_status_name ?? '',
    remark: row?.remark ?? ''
  }
}

async function loadMonth() {
  const userId = userStore.userInfo?.userId
  if (!userId) return
  loading.value = true
  try {
    const res = await monthAttendsApi(userId, year, month)
    const rows = Array.isArray(res) ? res : res?.records || []
    records.value = rows
      .map(normalizeRecord)
      .filter((item) => item.date)
      .sort((a, b) => String(b.date).localeCompare(String(a.date)))
  } catch (error) {
    records.value = []
  } finally {
    loading.value = false
  }
}

async function loadStats() {
  const userId = userStore.userInfo?.userId
  if (!userId) return
  try {
    const res = (await monthAttendStatsApi(userId, year, month)) || {}
    stats.value = {
      normalCount: Number(res.normalCount ?? 0),
      lateCount: Number(res.lateCount ?? 0),
      earlyLeaveCount: Number(res.earlyLeaveCount ?? 0),
      missingCount: Number(res.missingCount ?? 0),
      leaveDays: Number(res.leaveDays ?? 0)
    }
  } catch (error) {
    stats.value = { normalCount: 0, lateCount: 0, earlyLeaveCount: 0, missingCount: 0, leaveDays: 0 }
  }
}

async function loadAll() {
  await Promise.allSettled([loadMonth(), loadStats()])
}

/** 获取定位；失败时不阻断打卡，返回 null 让请求不带坐标 */
function getLocation() {
  return new Promise((resolve) => {
    uni.getLocation({
      type: 'wgs84',
      success: (res) => resolve({ latitude: res.latitude, longitude: res.longitude }),
      fail: () => {
        uni.showToast({ title: '定位失败，将不带位置打卡', icon: 'none' })
        resolve(null)
      }
    })
  })
}

async function handlePunch(typeId) {
  if (punching.value) return
  if (typeId === 8 && todayOn.value) {
    uni.showToast({ title: '今日已完成上班打卡', icon: 'none' })
    return
  }
  if (typeId === 9) {
    if (!todayOn.value) {
      uni.showToast({ title: '请先完成上班打卡', icon: 'none' })
      return
    }
    if (todayOff.value) {
      uni.showToast({ title: '今日已完成下班打卡', icon: 'none' })
      return
    }
  }
  const userId = userStore.userInfo?.userId
  if (!userId) {
    uni.showToast({ title: '登录信息已失效', icon: 'none' })
    return
  }

  punching.value = typeId
  const location = await getLocation()
  const payload = { userId, typeId }
  if (location) {
    payload.latitude = location.latitude
    payload.longitude = location.longitude
  }

  try {
    const res = (await attendApi(payload)) || {}
    await loadAll()
    if (res.repeat) {
      uni.showToast({ title: res.message || '今日已打卡', icon: 'none' })
    } else if (res.locationEnabled && res.locationVerified === false) {
      uni.showToast({ title: '打卡成功，定位未校验', icon: 'none' })
    } else {
      uni.showToast({ title: typeId === 8 ? '上班打卡成功' : '下班打卡成功', icon: 'success' })
    }
  } catch (error) {
    await loadAll()
  } finally {
    punching.value = null
  }
}

function goPatch() {
  uni.navigateTo({ url: '/pages/process/form?type=attendance-patch' })
}

onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  nowTime.value = formatClock(new Date())
  if (timer) clearInterval(timer)
  timer = setInterval(() => {
    nowTime.value = formatClock(new Date())
  }, 1000)
  loadAll()
})

onHide(() => {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
})

onUnload(() => {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
})

onPullDownRefresh(async () => {
  await loadAll()
  uni.stopPullDownRefresh()
})
</script>

<style scoped>
.page {
  min-height: 100vh;
  padding-bottom: 40rpx;
}

.head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  padding: 36rpx 32rpx 44rpx;
  background: linear-gradient(160deg, #d9e9ff 0%, #e9f2ff 58%, #f4f9ff 100%);
  border-bottom-left-radius: 40rpx;
  border-bottom-right-radius: 40rpx;
}

.head-title {
  font-size: 40rpx;
  font-weight: 700;
  color: #12325e;
}

.head-sub {
  margin-top: 8rpx;
  font-size: 24rpx;
  color: #4a678f;
}

.head-link {
  padding: 10rpx 24rpx;
  border-radius: 999rpx;
  background: #ffffff;
  color: #2f6bff;
  font-size: 24rpx;
  box-shadow: 0 6rpx 16rpx rgba(25, 55, 110, 0.08);
}

.head-link:active {
  opacity: 0.75;
}

.punch-card {
  padding: 30rpx 28rpx;
}

.clock-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.clock {
  font-size: 56rpx;
  font-weight: 700;
  color: #1f2937;
  letter-spacing: 2rpx;
}

.day-status {
  padding: 6rpx 18rpx;
  border-radius: 999rpx;
  background: #f1f3f9;
  color: #8a94a6;
  font-size: 22rpx;
}

.day-status.active {
  background: #e7f7ee;
  color: #16a34a;
}

.day-status.done {
  background: #e8f0ff;
  color: #2f6bff;
}

.punch-status {
  display: flex;
  align-items: center;
  margin-top: 26rpx;
  padding: 26rpx 8rpx;
  border-radius: 20rpx;
  background: #f7f9ff;
}

.punch-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.punch-divider {
  width: 1rpx;
  height: 70rpx;
  background: #e5ebf5;
}

.punch-label {
  font-size: 23rpx;
  color: #8a94a6;
}

.punch-time {
  margin-top: 10rpx;
  font-size: 38rpx;
  font-weight: 700;
  color: #2f6bff;
}

.punch-time.muted {
  color: #b6bfcc;
  font-weight: 500;
  font-size: 30rpx;
}

.punch-note {
  margin-top: 8rpx;
  font-size: 21rpx;
  color: #9aa3b2;
}

.punch-actions {
  display: flex;
  margin-top: 28rpx;
}

.punch-btn {
  flex: 1;
  height: 88rpx;
  line-height: 88rpx;
  text-align: center;
  border-radius: 44rpx;
  font-size: 30rpx;
  font-weight: 600;
}

.punch-btn.on {
  margin-right: 20rpx;
  background: linear-gradient(135deg, #3b7bff, #2f6bff);
  color: #ffffff;
}

.punch-btn.off {
  background: #eef3ff;
  color: #2f6bff;
}

.punch-btn.disabled {
  opacity: 0.5;
}

.punch-btn:active {
  opacity: 0.8;
}

.punch-tip {
  margin-top: 20rpx;
  font-size: 21rpx;
  color: #9aa3b2;
  text-align: center;
}

.section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin: 8rpx 40rpx 16rpx;
}

.section-title {
  font-size: 30rpx;
  font-weight: 600;
  color: #1f2937;
}

.section-sub {
  font-size: 22rpx;
  color: #8a94a6;
}

.stats-card {
  display: flex;
  padding: 26rpx 8rpx;
}

.stat-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.stat-num {
  font-size: 36rpx;
  font-weight: 700;
  color: #1f2937;
  line-height: 1.2;
}

.stat-num.warn {
  color: #d97706;
}

.stat-num.danger {
  color: #dc2626;
}

.stat-label {
  margin-top: 10rpx;
  font-size: 21rpx;
  color: #8a94a6;
}

.record-card {
  padding: 6rpx 28rpx;
}

.record-item {
  padding: 24rpx 0;
  border-bottom: 1rpx solid #f2f4f9;
}

.record-item:last-child {
  border-bottom: none;
}

.record-top {
  display: flex;
  align-items: center;
  margin-bottom: 12rpx;
}

.record-date {
  font-size: 28rpx;
  font-weight: 600;
  color: #1f2937;
}

.record-week {
  margin-left: 12rpx;
  font-size: 22rpx;
  color: #9aa3b2;
}

.record-line {
  display: flex;
  align-items: center;
  margin-top: 6rpx;
}

.record-label {
  width: 70rpx;
  font-size: 23rpx;
  color: #8a94a6;
}

.record-time {
  font-size: 26rpx;
  color: #1f2937;
}

.record-time.muted {
  color: #b6bfcc;
}

.record-status {
  margin-left: 16rpx;
  padding: 2rpx 14rpx;
  border-radius: 999rpx;
  background: #f1f3f9;
  color: #6b7280;
  font-size: 20rpx;
}

.record-remark {
  margin-top: 10rpx;
  font-size: 22rpx;
  color: #9aa3b2;
  line-height: 1.5;
}

.loading {
  padding: 30rpx 0;
  text-align: center;
  color: #9aa3b2;
  font-size: 24rpx;
}
</style>
