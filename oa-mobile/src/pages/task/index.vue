<template>
  <view class="page">
    <view class="head">
      <view class="head-main">
        <view class="head-title">我的任务</view>
        <view class="head-sub">接收到的任务与处理进度</view>
      </view>
    </view>

    <!-- 页签 -->
    <view class="tabs">
      <view
        v-for="tab in tabs"
        :key="tab.key"
        class="tab"
        :class="{ active: activeTab === tab.key }"
        @click="switchTab(tab.key)"
      >
        <text class="tab-text">{{ tab.label }}</text>
        <text v-if="tabCount(tab.key) > 0" class="tab-badge">{{ tabCount(tab.key) }}</text>
      </view>
    </view>

    <view class="list">
      <view v-for="item in list" :key="item.id" class="card task-card" @click="openDetail(item)">
        <view class="card-top">
          <text class="card-title">{{ item.title }}</text>
          <text class="tag" :class="statusClass(item)">{{ item.statusName || '未知' }}</text>
        </view>

        <view class="meta-row">
          <text class="meta-label">截止时间</text>
          <text class="meta-value" :class="{ danger: item.isOverdue }">{{ item.endTime || '未设置' }}</text>
        </view>
        <view class="meta-row">
          <text class="meta-label">类型</text>
          <text class="meta-value">{{ item.typeName || '未分类' }}</text>
        </view>
        <view class="meta-row">
          <text class="meta-label">优先级</text>
          <text class="meta-value" :class="{ danger: item.isOverdue }">{{ priorityOf(item) }}</text>
        </view>
        <view class="meta-row">
          <text class="meta-label">发布人</text>
          <text class="meta-value">{{ item.publisherName || '-' }}</text>
        </view>

        <view class="progress-row">
          <view class="progress-bar">
            <view class="progress-inner" :style="{ width: item.completePercent + '%' }"></view>
          </view>
          <text class="progress-text">{{ item.completePercent }}%</text>
        </view>
      </view>

      <view v-if="!loading && list.length === 0" class="empty">暂无相关任务</view>
      <view v-if="loading" class="loading">加载中...</view>
    </view>

    <!-- 任务详情弹层 -->
    <view v-if="detailVisible" class="mask" @click="closeDetail">
      <view class="sheet" @click.stop>
        <view class="sheet-head">
          <text class="sheet-title">任务详情</text>
          <text class="sheet-close" @click="closeDetail">关闭</text>
        </view>

        <view v-if="detailLoading" class="loading">加载中...</view>

        <template v-else-if="detail">
          <text class="detail-title">{{ detail.title }}</text>
          <view class="detail-tags">
            <text v-if="detail.typeName" class="tag tag-blue">{{ detail.typeName }}</text>
            <text class="tag" :class="statusClass(detail)">{{ detail.statusName || '未知' }}</text>
          </view>

          <view class="detail-row">
            <text class="detail-label">发布人</text>
            <text class="detail-value">{{ detail.publisherName || '-' }}</text>
          </view>
          <view class="detail-row">
            <text class="detail-label">发布时间</text>
            <text class="detail-value">{{ detail.publishTime || '-' }}</text>
          </view>
          <view class="detail-row">
            <text class="detail-label">截止时间</text>
            <text class="detail-value" :class="{ danger: detail.isOverdue }">{{ detail.endTime || '-' }}</text>
          </view>
          <view class="detail-row">
            <text class="detail-label">完成进度</text>
            <text class="detail-value">{{ detail.completePercent }}%</text>
          </view>

          <view class="detail-desc-title">任务描述</view>
          <view class="detail-desc">{{ detail.taskDesc || '暂无描述' }}</view>

          <view
            v-if="!isDone(detail)"
            class="complete-btn"
            :class="{ disabled: completing }"
            @click="markDone(detail)"
          >
            {{ completing ? '提交中...' : '标记完成' }}
          </view>
          <view v-else class="done-tip">该任务已完成</view>
        </template>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow, onPullDownRefresh } from '@dcloudio/uni-app'
import {
  myReceivedApi,
  receivedTabCountsApi,
  taskDetailApi,
  updateTaskStatusApi
} from '@/api/task'
import { useUserStore } from '@/store/user'

const DONE_STATUS_ID = 32

const userStore = useUserStore()

const tabs = [
  { key: 'pending', label: '待接收' },
  { key: 'progress', label: '进行中' },
  { key: 'done', label: '已完成' }
]

const activeTab = ref('pending')
const list = ref([])
const counts = ref({ pending: 0, progress: 0, done: 0, overdue: 0, total: 0 })
const progressAll = ref([])
const loading = ref(false)

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref(null)
const completing = ref(false)

function shortTime(value) {
  if (!value) return ''
  const text = String(value).replace('T', ' ')
  return text.length >= 16 ? text.slice(0, 16) : text
}

function statusClass(task) {
  if (!task) return 'tag-gray'
  if (isDone(task)) return 'tag-green'
  if (task.statusType === 'success') return 'tag-green'
  if (task.statusType === 'warning') return 'tag-orange'
  if (task.statusType === 'danger') return 'tag-red'
  if (task.statusType === 'primary') return 'tag-blue'
  if (task.isOverdue) return 'tag-red'
  return 'tag-blue'
}

function isDone(task) {
  return Number(task?.statusId) === DONE_STATUS_ID
}

/** 后端未下发独立优先级字段时，按逾期情况给出兜底展示 */
function priorityOf(task) {
  const name = String(task?.priorityName ?? task?.priority ?? task?.taskPriority ?? '').trim()
  if (name) return name
  return task?.isOverdue ? '紧急' : '普通'
}

/** 后端 progress 分组同时包含未开始与进行中，这里按状态拆出"待接收" */
function isPending(task) {
  const statusId = Number(task?.statusId)
  const statusName = String(task?.statusName || '')
  return statusId === 30 || statusName.includes('未开始') || statusName.includes('待接收')
}

function normalizeTask(row, index) {
  const id = row?.taskId ?? row?.id ?? `task-${index}`
  return {
    ...row,
    id,
    title: row?.taskTitle || row?.title || '未命名任务',
    endTime: shortTime(row?.endTime ?? row?.taskEndTime),
    publishTime: shortTime(row?.publishTime ?? row?.taskPublishTime),
    statusName: row?.statusName || '',
    statusId: row?.statusId ?? null,
    statusType: row?.statusType || '',
    typeName: row?.typeName || '',
    publisherName: row?.publisherName || '',
    completePercent: Number(row?.completePercent ?? 0) || 0,
    isOverdue: !!row?.isOverdue,
    taskDesc: row?.taskDesc ?? row?.taskDescribe ?? row?.description ?? ''
  }
}

function tabCount(key) {
  return Number(counts.value[key] ?? 0) || 0
}

function pickCount(source, keys) {
  if (!source) return null
  for (let i = 0; i < keys.length; i += 1) {
    const value = source[keys[i]]
    if (value !== undefined && value !== null && value !== '') {
      const num = Number(value)
      return Number.isFinite(num) ? num : 0
    }
  }
  return null
}

async function loadCounts() {
  const userId = userStore.userInfo?.userId
  if (!userId) return
  let res = null
  try {
    res = await receivedTabCountsApi(userId)
  } catch (error) {
    res = null
  }
  const pendingLocal = progressAll.value.filter(isPending).length
  const pendingRemote = pickCount(res, ['pending', 'todo', 'waiting'])
  counts.value = {
    pending: pendingRemote === null ? pendingLocal : pendingRemote,
    progress: pickCount(res, ['progress', 'ongoing']) ?? 0,
    done: pickCount(res, ['done', 'finished']) ?? 0,
    overdue: pickCount(res, ['overdue']) ?? 0,
    total: pickCount(res, ['total', 'all']) ?? 0
  }
}

async function loadList() {
  const userId = userStore.userInfo?.userId
  if (!userId) return
  loading.value = true
  const requestTab = activeTab.value === 'done' ? 'done' : 'progress'
  try {
    const res = await myReceivedApi(userId, requestTab)
    const rows = Array.isArray(res) ? res : res?.records || []
    if (requestTab === 'progress') progressAll.value = rows

    let filtered = rows
    if (activeTab.value === 'pending') filtered = rows.filter(isPending)
    if (activeTab.value === 'progress') filtered = rows.filter((item) => !isPending(item))

    list.value = filtered.map(normalizeTask)
  } catch (error) {
    list.value = []
  } finally {
    loading.value = false
  }
  await loadCounts()
}

function switchTab(key) {
  if (activeTab.value === key) return
  activeTab.value = key
  loadList()
}

async function openDetail(item) {
  detail.value = item
  detailVisible.value = true
  detailLoading.value = true
  try {
    const res = await taskDetailApi(item.id)
    if (res) {
      detail.value = normalizeTask({ ...item, ...res, id: item.id })
    }
  } catch (error) {
    // 详情接口失败时保留列表数据展示
  } finally {
    detailLoading.value = false
  }
}

function closeDetail() {
  detailVisible.value = false
  detail.value = null
}

async function markDone(task) {
  if (completing.value || !task) return
  const userId = userStore.userInfo?.userId
  if (!userId) {
    uni.showToast({ title: '登录信息已失效', icon: 'none' })
    return
  }
  completing.value = true
  try {
    await updateTaskStatusApi(task.id, DONE_STATUS_ID, userId)
    uni.showToast({ title: '已标记完成', icon: 'success' })
    closeDetail()
    await loadList()
  } catch (error) {
    // 统一请求封装已给出错误提示
  } finally {
    completing.value = false
  }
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
  padding: 36rpx 32rpx 40rpx;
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

.tabs {
  display: flex;
  margin: 20rpx 24rpx 24rpx;
  padding: 8rpx;
  border-radius: 20rpx;
  background: #ffffff;
  box-shadow: 0 8rpx 24rpx rgba(31, 41, 55, 0.05);
}

.tab {
  flex: 1;
  height: 68rpx;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 14rpx;
}

.tab.active {
  background: #eef3ff;
}

.tab-text {
  font-size: 26rpx;
  color: #8a94a6;
}

.tab.active .tab-text {
  color: #2f6bff;
  font-weight: 600;
}

.tab-badge {
  margin-left: 8rpx;
  padding: 0 10rpx;
  border-radius: 999rpx;
  background: #2f6bff;
  color: #ffffff;
  font-size: 19rpx;
  line-height: 30rpx;
}

.task-card {
  padding: 28rpx;
}

.task-card:active {
  opacity: 0.85;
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

.card-top .tag {
  flex-shrink: 0;
  margin-left: 18rpx;
}

.meta-row {
  display: flex;
  align-items: center;
  margin-top: 12rpx;
}

.meta-label {
  width: 120rpx;
  font-size: 23rpx;
  color: #9aa3b2;
}

.meta-value {
  flex: 1;
  font-size: 24rpx;
  color: #4b5563;
}

.meta-value.danger {
  color: #dc2626;
}

.progress-row {
  display: flex;
  align-items: center;
  margin-top: 20rpx;
}

.progress-bar {
  flex: 1;
  height: 10rpx;
  border-radius: 999rpx;
  background: #eef1f7;
  overflow: hidden;
}

.progress-inner {
  height: 100%;
  border-radius: 999rpx;
  background: linear-gradient(90deg, #5b8dff, #2f6bff);
}

.progress-text {
  margin-left: 16rpx;
  font-size: 22rpx;
  color: #2f6bff;
}

.loading {
  padding: 30rpx 0;
  text-align: center;
  color: #9aa3b2;
  font-size: 24rpx;
}

/* ===== 详情弹层 ===== */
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
  max-height: 84vh;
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
  margin-bottom: 20rpx;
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

.detail-title {
  display: block;
  font-size: 32rpx;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.5;
}

.detail-tags {
  display: flex;
  margin-top: 16rpx;
}

.detail-tags .tag {
  margin-right: 12rpx;
}

.detail-row {
  display: flex;
  align-items: center;
  margin-top: 16rpx;
}

.detail-label {
  width: 150rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.detail-value {
  flex: 1;
  font-size: 25rpx;
  color: #1f2937;
}

.detail-value.danger {
  color: #dc2626;
}

.detail-desc-title {
  margin-top: 28rpx;
  font-size: 26rpx;
  font-weight: 600;
  color: #1f2937;
}

.detail-desc {
  margin-top: 12rpx;
  padding: 20rpx 24rpx;
  border-radius: 16rpx;
  background: #f7f9ff;
  font-size: 25rpx;
  color: #4b5563;
  line-height: 1.7;
  word-break: break-all;
}

.complete-btn {
  height: 90rpx;
  line-height: 90rpx;
  margin-top: 32rpx;
  border-radius: 45rpx;
  background: linear-gradient(135deg, #3b7bff, #2f6bff);
  color: #ffffff;
  font-size: 31rpx;
  font-weight: 600;
  text-align: center;
}

.complete-btn.disabled {
  opacity: 0.6;
}

.complete-btn:active {
  opacity: 0.85;
}

.done-tip {
  margin-top: 32rpx;
  padding: 20rpx 0;
  border-radius: 16rpx;
  background: #e7f7ee;
  color: #16a34a;
  font-size: 26rpx;
  text-align: center;
}
</style>
