<template>
  <view class="cc-page">
    <!-- 顶部筛选 -->
    <view class="page-head">
      <view class="tabs">
        <view class="tab" :class="{ active: tab === 'all' }" @click="switchTab('all')">
          全部
        </view>
        <view class="tab" :class="{ active: tab === 'unread' }" @click="switchTab('unread')">
          未读
          <text v-if="unreadCount > 0" class="tab-badge">{{ unreadCount > 99 ? '99+' : unreadCount }}</text>
        </view>
      </view>
      <view class="read-all" :class="{ disabled: reading }" @click="readAll">
        {{ reading ? '处理中' : '全部已读' }}
      </view>
    </view>

    <!-- 抄送列表 -->
    <view class="list">
      <view
        v-for="(item, index) in list"
        :key="item.ccId || item.processId || index"
        class="card cc-card"
        @click="openDetail(item)"
      >
        <view class="card-top">
          <view class="card-title-wrap">
            <view v-if="isUnread(item)" class="red-dot"></view>
            <view class="card-title">{{ item.processName || '未命名流程' }}</view>
          </view>
          <text class="tag" :class="statusOf(item).cls">{{ statusOf(item).text }}</text>
        </view>

        <view class="card-meta">
          <text class="tag tag-gray">{{ typeText(item.processType) }}</text>
          <text class="meta-text">{{ item.applicant || '-' }}</text>
          <text class="meta-dot">·</text>
          <text class="meta-text">{{ shortTime(item.applyTime || item.ccTime) }}</text>
        </view>

        <view class="card-foot">
          <text class="node-label">当前节点</text>
          <text class="node-name">{{ item.curNode || item.nodeCode || '待处理' }}</text>
          <text class="arrow">›</text>
        </view>
      </view>

      <!-- 空态 -->
      <view v-if="!loading && list.length === 0" class="empty">
        {{ tab === 'unread' ? '没有未读抄送' : '暂无抄送记录' }}
      </view>

      <!-- 加载状态 -->
      <view v-if="loading" class="loading">加载中...</view>
      <view v-else-if="list.length > 0 && finished" class="loading">没有更多了</view>
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow, onPullDownRefresh, onReachBottom } from '@dcloudio/uni-app'
import { ccMineApi, ccReadApi, ccReadAllApi } from '@/api/process'
import { useUserStore } from '@/store/user'
import { statusInfo, typeText, shortTime } from '@/utils/dict'

const userStore = useUserStore()

const tab = ref('all')
const list = ref([])
const unreadCount = ref(0)
const current = ref(1)
const size = 10
const loading = ref(false)
const finished = ref(false)
const reading = ref(false)

/** 是否未读：兼容 isRead 为 0 / false 的情况 */
function isUnread(item) {
  return Number(item?.isRead) === 0
}

/** 流程状态：抄送接口返回 statusKey，这里一并兼容 */
function statusOf(item) {
  return statusInfo(item.processStatus ?? item.statusKey)
}

/** 分页返回兼容 { records,total } / { list,total } / 数组 */
function parsePage(res) {
  const records = Array.isArray(res) ? res : res?.records || res?.list || res?.rows || []
  const rawTotal = Array.isArray(res) ? res.length : res?.total ?? res?.totalCount
  const totalNum = rawTotal === undefined || rawTotal === null ? records.length : Number(rawTotal) || 0
  return { records, total: totalNum }
}

/**
 * 加载抄送列表
 * @param {boolean} reset true=从第一页重新加载，false=追加下一页
 */
async function loadList(reset = false) {
  if (loading.value) return
  if (!reset && finished.value) return

  if (reset) {
    current.value = 1
    finished.value = false
  }

  loading.value = true
  try {
    const params = {
      current: current.value,
      size,
      userId: userStore.userInfo?.userId
    }
    if (tab.value === 'unread') params.isRead = 0

    const res = await ccMineApi(params)
    const page = parsePage(res)
    list.value = reset ? page.records : [...list.value, ...page.records]
    if (res && res.unread !== undefined && res.unread !== null) {
      unreadCount.value = Number(res.unread) || 0
    }
    finished.value = page.records.length < size
    if (!finished.value) current.value += 1
  } catch (error) {
    if (reset) {
      list.value = []
    }
    console.warn('[抄送加载失败]', error?.message || error)
  } finally {
    loading.value = false
  }
}

function switchTab(value) {
  if (tab.value === value) return
  tab.value = value
  list.value = []
  loadList(true)
}

/** 全部标记已读 */
async function readAll() {
  if (reading.value) return
  reading.value = true
  try {
    await ccReadAllApi()
    uni.showToast({ title: '已全部标记已读', icon: 'none' })
    unreadCount.value = 0
    await loadList(true)
  } catch (error) {
    console.warn('[全部已读失败]', error?.message || error)
  } finally {
    reading.value = false
  }
}

/** 点击先标记单条已读（失败不阻断），再跳详情 */
async function openDetail(item) {
  const ccId = item.ccId || item.id
  const wasUnread = isUnread(item)
  if (ccId) {
    try {
      await ccReadApi(ccId)
      item.isRead = 1
      if (wasUnread) unreadCount.value = Math.max(0, unreadCount.value - 1)
    } catch (error) {
      console.warn('[标记抄送已读失败]', error?.message || error)
    }
  }

  const id = item.processId || item.id
  if (!id) {
    uni.showToast({ title: '流程信息不完整', icon: 'none' })
    return
  }
  uni.navigateTo({
    url: `/pages/process/detail?id=${id}&processId=${id}`
  })
}

onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  loadList(true)
})

onPullDownRefresh(async () => {
  await loadList(true)
  uni.stopPullDownRefresh()
})

onReachBottom(() => {
  loadList(false)
})
</script>

<style scoped>
.cc-page {
  min-height: 100vh;
  padding-bottom: 40rpx;
}

.page-head {
  margin: 24rpx 24rpx 20rpx;
  padding: 20rpx 24rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #ffffff;
  border-radius: 24rpx;
  box-shadow: 0 8rpx 24rpx rgba(31, 41, 55, 0.05);
}

.tabs {
  display: flex;
  align-items: center;
}

.tab {
  position: relative;
  padding: 12rpx 26rpx;
  margin-right: 8rpx;
  border-radius: 999rpx;
  font-size: 26rpx;
  color: #8a94a6;
}

.tab.active {
  background: #e8f0ff;
  color: #2f6bff;
  font-weight: 600;
}

.tab-badge {
  display: inline-block;
  margin-left: 8rpx;
  padding: 0 10rpx;
  border-radius: 999rpx;
  background: #dc2626;
  color: #ffffff;
  font-size: 20rpx;
  line-height: 1.7;
}

.read-all {
  padding: 8rpx 16rpx;
  font-size: 24rpx;
  color: #2f6bff;
}

.read-all.disabled {
  color: #b7c0d0;
}

.cc-card:active {
  background: #fafbff;
}

.card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.card-title-wrap {
  flex: 1;
  margin-right: 16rpx;
  display: flex;
  align-items: flex-start;
}

.red-dot {
  width: 14rpx;
  height: 14rpx;
  margin-top: 12rpx;
  margin-right: 12rpx;
  border-radius: 50%;
  background: #dc2626;
  flex-shrink: 0;
}

.card-title {
  flex: 1;
  font-size: 32rpx;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.45;
}

.card-meta {
  margin-top: 18rpx;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
}

.meta-text {
  font-size: 24rpx;
  color: #8a94a6;
  margin-left: 12rpx;
}

.meta-dot {
  margin-left: 12rpx;
  color: #c4cad6;
}

.card-foot {
  margin-top: 22rpx;
  padding-top: 20rpx;
  border-top: 1rpx solid #eef1f7;
  display: flex;
  align-items: center;
}

.node-label {
  font-size: 24rpx;
  color: #9aa3b2;
}

.node-name {
  margin-left: 12rpx;
  font-size: 26rpx;
  color: #2f6bff;
  font-weight: 500;
}

.arrow {
  margin-left: auto;
  font-size: 40rpx;
  color: #c4cad6;
  line-height: 1;
}

.loading {
  padding: 28rpx 0;
  text-align: center;
  font-size: 24rpx;
  color: #9aa3b2;
}
</style>
