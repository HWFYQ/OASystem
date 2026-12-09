<template>
  <view class="page">
    <view class="head">
      <view class="head-main">
        <view class="head-title">我的日程</view>
        <view class="head-sub">共 {{ list.length }} 项日程</view>
      </view>
      <view class="head-link" @click="openForm">新增</view>
    </view>

    <view class="list">
      <view v-for="item in list" :key="item.id" class="card schedule-card">
        <view class="card-top">
          <text class="card-title">{{ item.title }}</text>
          <text class="delete-link" @click.stop="removeItem(item)">删除</text>
        </view>
        <view class="time-row">
          <text class="time-dot"></text>
          <text class="time-text">{{ timeRange(item) }}</text>
        </view>
        <view v-if="item.location" class="meta-row">地点：{{ item.location }}</view>
        <view v-if="item.remark" class="remark">{{ item.remark }}</view>
      </view>

      <view v-if="!loading && list.length === 0" class="empty">暂无日程，点击右上角新增</view>
      <view v-if="loading" class="loading">加载中...</view>
    </view>

    <!-- 新增弹层 -->
    <view v-if="formVisible" class="mask" @click="closeForm">
      <view class="sheet" @click.stop>
        <view class="sheet-head">
          <text class="sheet-title">新增日程</text>
          <text class="sheet-close" @click="closeForm">关闭</text>
        </view>

        <view class="field">
          <text class="field-label">标题</text>
          <input v-model="form.title" class="field-input" placeholder="请输入日程标题" />
        </view>

        <view class="field">
          <text class="field-label">开始时间</text>
          <view class="field-row">
            <picker mode="date" :value="form.startDate" @change="onStartDate">
              <view class="picker-value">{{ form.startDate }}</view>
            </picker>
            <picker mode="time" :value="form.startClock" @change="onStartClock">
              <view class="picker-value">{{ form.startClock }}</view>
            </picker>
          </view>
        </view>

        <view class="field">
          <text class="field-label">结束时间</text>
          <view class="field-row">
            <picker mode="date" :value="form.endDate" @change="onEndDate">
              <view class="picker-value">{{ form.endDate }}</view>
            </picker>
            <picker mode="time" :value="form.endClock" @change="onEndClock">
              <view class="picker-value">{{ form.endClock }}</view>
            </picker>
          </view>
        </view>

        <view class="field">
          <text class="field-label">地点</text>
          <input v-model="form.location" class="field-input" placeholder="可选，如会议室" />
        </view>

        <view class="field">
          <text class="field-label">备注</text>
          <textarea v-model="form.remark" class="field-textarea" placeholder="可选，日程说明" maxlength="200" />
        </view>

        <view class="submit-btn" :class="{ disabled: submitting }" @click="submitForm">
          {{ submitting ? '提交中...' : '保存日程' }}
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow, onPullDownRefresh } from '@dcloudio/uni-app'
import { scheduleUserApi, scheduleAddApi, scheduleDeleteApi } from '@/api/attendance'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()

const list = ref([])
const loading = ref(false)
const formVisible = ref(false)
const submitting = ref(false)

function pad(n) {
  return String(n).padStart(2, '0')
}

function todayStr() {
  const now = new Date()
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

const form = ref({
  title: '',
  startDate: todayStr(),
  startClock: '09:00',
  endDate: todayStr(),
  endClock: '10:00',
  location: '',
  remark: ''
})

function textOf(...values) {
  for (let i = 0; i < values.length; i += 1) {
    const value = values[i]
    if (value !== undefined && value !== null && value !== '') return String(value)
  }
  return ''
}

function normalizeItem(row, index) {
  const id = row?.scheduleId ?? row?.schedule_id ?? row?.contentId ?? row?.id ?? `schedule-${index}`
  return {
    id,
    title: textOf(row?.title, row?.subject) || '未命名日程',
    startTime: textOf(row?.startTime, row?.start_time, row?.beginTime, row?.scheduleTime),
    endTime: textOf(row?.endTime, row?.end_time, row?.finishTime),
    location: textOf(row?.location, row?.place, row?.address),
    remark: textOf(row?.content, row?.description, row?.scheduleDescribe, row?.miaoshu)
  }
}

function parseTime(value) {
  if (!value) return 0
  const time = new Date(String(value).replace('T', ' ').replace(/-/g, '/')).getTime()
  return Number.isFinite(time) ? time : 0
}

function formatTime(value) {
  if (!value) return ''
  const text = String(value).replace('T', ' ')
  return text.length >= 16 ? text.slice(0, 16) : text
}

function timeRange(item) {
  const start = formatTime(item.startTime)
  const end = formatTime(item.endTime)
  if (start && end) {
    if (start.slice(0, 10) === end.slice(0, 10)) {
      return `${start.slice(5)} - ${end.slice(11, 16)}`
    }
    return `${start} - ${end}`
  }
  return start || end || '未设置时间'
}

async function loadList() {
  const userId = userStore.userInfo?.userId
  if (!userId) return
  loading.value = true
  try {
    const res = await scheduleUserApi(userId)
    const rows = Array.isArray(res) ? res : res?.records || []
    list.value = rows
      .map(normalizeItem)
      .sort((a, b) => {
        const at = parseTime(a.startTime)
        const bt = parseTime(b.startTime)
        if (!at && !bt) return 0
        if (!at) return 1
        if (!bt) return -1
        return at - bt
      })
  } catch (error) {
    list.value = []
  } finally {
    loading.value = false
  }
}

function openForm() {
  const today = todayStr()
  form.value = {
    title: '',
    startDate: today,
    startClock: '09:00',
    endDate: today,
    endClock: '10:00',
    location: '',
    remark: ''
  }
  formVisible.value = true
}

function closeForm() {
  formVisible.value = false
}

function onStartDate(event) {
  form.value.startDate = event.detail.value
}

function onStartClock(event) {
  form.value.startClock = event.detail.value
}

function onEndDate(event) {
  form.value.endDate = event.detail.value
}

function onEndClock(event) {
  form.value.endClock = event.detail.value
}

async function submitForm() {
  if (submitting.value) return
  const userId = userStore.userInfo?.userId
  if (!userId) {
    uni.showToast({ title: '登录信息已失效', icon: 'none' })
    return
  }
  const title = form.value.title.trim()
  if (!title) {
    uni.showToast({ title: '请输入日程标题', icon: 'none' })
    return
  }
  const startTime = `${form.value.startDate} ${form.value.startClock}:00`
  const endTime = `${form.value.endDate} ${form.value.endClock}:00`
  const start = parseTime(startTime)
  const end = parseTime(endTime)
  if (!start || !end) {
    uni.showToast({ title: '请选择有效的时间', icon: 'none' })
    return
  }
  if (end < start) {
    uni.showToast({ title: '结束时间不能早于开始时间', icon: 'none' })
    return
  }

  submitting.value = true
  try {
    const info = userStore.userInfo || {}
    await scheduleAddApi({
      userId: Number(userId),
      deptId: info.deptId === undefined || info.deptId === null || info.deptId === '' ? null : Number(info.deptId),
      title,
      content: form.value.remark.trim(),
      startTime,
      endTime,
      location: form.value.location.trim(),
      statusId: 0
    })
    uni.showToast({ title: '创建成功', icon: 'success' })
    formVisible.value = false
    await loadList()
  } catch (error) {
    // 统一请求封装已给出错误提示
  } finally {
    submitting.value = false
  }
}

function removeItem(item) {
  uni.showModal({
    title: '删除日程',
    content: `确认删除「${item.title}」？`,
    success: async (res) => {
      if (!res.confirm) return
      try {
        await scheduleDeleteApi(item.id)
        uni.showToast({ title: '删除成功', icon: 'success' })
        await loadList()
      } catch (error) {
        // 统一请求封装已给出错误提示
      }
    }
  })
}

onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  loadList()
})

onPullDownRefresh(async () => {
  await loadList()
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
  padding: 10rpx 30rpx;
  border-radius: 999rpx;
  background: #ffffff;
  color: #2f6bff;
  font-size: 24rpx;
  box-shadow: 0 6rpx 16rpx rgba(25, 55, 110, 0.08);
}

.head-link:active {
  opacity: 0.8;
}

.list {
  padding-top: 4rpx;
}

.schedule-card {
  padding: 28rpx;
}

.card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.card-title {
  flex: 1;
  min-width: 0;
  font-size: 30rpx;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.45;
}

.delete-link {
  flex-shrink: 0;
  margin-left: 20rpx;
  font-size: 23rpx;
  color: #dc2626;
}

.delete-link:active {
  opacity: 0.7;
}

.time-row {
  display: flex;
  align-items: center;
  margin-top: 16rpx;
}

.time-dot {
  width: 10rpx;
  height: 10rpx;
  margin-right: 12rpx;
  border-radius: 50%;
  background: #2f6bff;
}

.time-text {
  font-size: 25rpx;
  color: #2f6bff;
}

.meta-row {
  margin-top: 12rpx;
  font-size: 24rpx;
  color: #6b7280;
}

.remark {
  margin-top: 12rpx;
  padding-top: 12rpx;
  border-top: 1rpx solid #f2f4f9;
  font-size: 24rpx;
  color: #8a94a6;
  line-height: 1.6;
}

.loading {
  padding: 30rpx 0;
  text-align: center;
  color: #9aa3b2;
  font-size: 24rpx;
}

/* ===== 新增弹层 ===== */
.mask {
  position: fixed;
  left: 0;
  right: 0;
  top: 0;
  bottom: 0;
  z-index: 90;
  background: rgba(17, 24, 39, 0.45);
  display: flex;
  align-items: flex-end;
}

.sheet {
  width: 100%;
  max-height: 86vh;
  overflow-y: auto;
  padding: 32rpx 32rpx calc(40rpx + env(safe-area-inset-bottom));
  border-top-left-radius: 32rpx;
  border-top-right-radius: 32rpx;
  background: #ffffff;
}

.sheet-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12rpx;
}

.sheet-title {
  font-size: 32rpx;
  font-weight: 600;
  color: #1f2937;
}

.sheet-close {
  font-size: 24rpx;
  color: #8a94a6;
}

.field {
  margin-top: 24rpx;
}

.field-label {
  display: block;
  margin-bottom: 12rpx;
  font-size: 24rpx;
  color: #6b7280;
}

.field-input {
  height: 84rpx;
  padding: 0 24rpx;
  border-radius: 16rpx;
  background: #f5f7fb;
  font-size: 27rpx;
  color: #1f2937;
}

.field-row {
  display: flex;
}

.field-row picker {
  flex: 1;
}

.field-row picker:first-child {
  margin-right: 16rpx;
}

.picker-value {
  height: 84rpx;
  line-height: 84rpx;
  padding: 0 24rpx;
  border-radius: 16rpx;
  background: #f5f7fb;
  font-size: 27rpx;
  color: #1f2937;
}

.field-textarea {
  width: 100%;
  height: 140rpx;
  padding: 20rpx 24rpx;
  border-radius: 16rpx;
  background: #f5f7fb;
  font-size: 27rpx;
  color: #1f2937;
}

.submit-btn {
  height: 90rpx;
  line-height: 90rpx;
  margin-top: 36rpx;
  border-radius: 45rpx;
  background: linear-gradient(135deg, #3b7bff, #2f6bff);
  color: #ffffff;
  font-size: 31rpx;
  font-weight: 600;
  text-align: center;
}

.submit-btn.disabled {
  opacity: 0.6;
}

.submit-btn:active {
  opacity: 0.85;
}
</style>
