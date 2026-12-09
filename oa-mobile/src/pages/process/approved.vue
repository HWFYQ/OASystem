<template>
  <view class="approved-page">
    <!-- 顶部概览 -->
    <view class="page-head">
      <view>
        <view class="head-title">我已审批</view>
        <view class="head-sub">共 {{ total }} 条记录</view>
      </view>
      <text class="head-badge">已办</text>
    </view>

    <!-- 流程列表 -->
    <view class="list">
      <view
        v-for="(item, index) in list"
        :key="item.processId || index"
        class="card process-card"
        @click="openDetail(item)"
      >
        <view class="card-top">
          <view class="card-title">{{ item.processName || '未命名流程' }}</view>
          <text class="tag" :class="statusOf(item).cls">{{ statusOf(item).text }}</text>
        </view>

        <view class="card-meta">
          <text class="tag tag-gray">{{ typeText(item.processType) }}</text>
          <text class="meta-text">{{ item.applicant || '-' }}</text>
          <text class="meta-dot">·</text>
          <text class="meta-text">{{ shortTime(item.applyTime) }}</text>
        </view>

        <view class="card-foot">
          <text class="node-label">当前节点</text>
          <text class="node-name">{{ item.curNode || item.nodeCode || '已结束' }}</text>
          <text class="arrow">›</text>
        </view>
      </view>

      <!-- 空态 -->
      <view v-if="!loading && list.length === 0" class="empty">还没有审批过流程</view>

      <!-- 加载状态 -->
      <view v-if="loading" class="loading">加载中...</view>
      <view v-else-if="list.length > 0 && finished" class="loading">没有更多了</view>
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow, onPullDownRefresh, onReachBottom } from '@dcloudio/uni-app'
import { approvedApi } from '@/api/process'
import { useUserStore } from '@/store/user'
import { statusInfo, typeText, shortTime } from '@/utils/dict'

const userStore = useUserStore()

const list = ref([])
const total = ref(0)
const current = ref(1)
const size = 10
const loading = ref(false)
const finished = ref(false)

/** 流程状态：兼容 processStatus / statusKey 两种字段 */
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
 * 加载我已审批的流程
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
    const res = await approvedApi({
      current: current.value,
      size,
      userId: userStore.userInfo?.userId
    })
    const page = parsePage(res)
    list.value = reset ? page.records : [...list.value, ...page.records]
    total.value = page.total
    finished.value = page.records.length < size
    if (!finished.value) current.value += 1
  } catch (error) {
    if (reset) {
      list.value = []
      total.value = 0
    }
    console.warn('[我已审批加载失败]', error?.message || error)
  } finally {
    loading.value = false
  }
}

function openDetail(item) {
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
.approved-page {
  min-height: 100vh;
  padding-bottom: 40rpx;
}

.page-head {
  margin: 0 0 20rpx;
  padding: 36rpx 32rpx 40rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: linear-gradient(160deg, #d9e9ff 0%, #e9f2ff 58%, #f4f9ff 100%);
  border-bottom-left-radius: 40rpx;
  border-bottom-right-radius: 40rpx;
}

.head-title {
  font-size: 34rpx;
  font-weight: 700;
  color: #12325e;
}

.head-sub {
  margin-top: 8rpx;
  font-size: 24rpx;
  color: #4a678f;
}

.head-badge {
  padding: 6rpx 20rpx;
  border-radius: 999rpx;
  background: #ffffff;
  color: #16a34a;
  font-size: 24rpx;
  box-shadow: 0 6rpx 16rpx rgba(25, 55, 110, 0.08);
}

.process-card:active {
  background: #fafbff;
}

.card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.card-title {
  flex: 1;
  margin-right: 16rpx;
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
