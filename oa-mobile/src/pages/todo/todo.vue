<template>
  <view class="todo-page">
    <!-- 顶部概览 -->
    <view class="hero">
      <view class="hero-greeting">{{ greeting }}，{{ userStore.displayName }}</view>
      <view class="hero-sub">{{ userStore.roleName || '员工' }}</view>
      <view class="hero-count">
        <text class="count-num">{{ total }}</text>
        <text class="count-label">项待你审批</text>
      </view>
    </view>

    <!-- 待办列表 -->
    <view class="list">
      <view
        v-for="item in list"
        :key="item.processId"
        class="card todo-card"
        @click="openDetail(item)"
      >
        <view class="card-top">
          <view class="card-title">{{ item.processName }}</view>
          <text class="tag" :class="statusOf(item.processStatus).cls">
            {{ statusOf(item.processStatus).text }}
          </text>
        </view>

        <view class="card-meta">
          <text class="tag tag-gray">{{ typeText(item.processType) }}</text>
          <text class="meta-text">{{ item.applicant || '-' }}</text>
          <text class="meta-dot">·</text>
          <text class="meta-text">{{ shortTime(item.applyTime) }}</text>
        </view>

        <view class="card-foot">
          <text class="node-label">当前节点</text>
          <text class="node-name">{{ item.curNode || '待分配' }}</text>
          <text class="arrow">›</text>
        </view>
      </view>

      <!-- 空态 -->
      <view v-if="!loading && list.length === 0" class="empty">
        暂无待办，去喝杯咖啡吧 ☕
      </view>

      <!-- 加载状态 -->
      <view v-if="loading" class="loading">加载中...</view>
      <view v-else-if="list.length > 0 && finished" class="loading">没有更多了</view>
    </view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onShow, onPullDownRefresh, onReachBottom } from '@dcloudio/uni-app'
import { myTodoApi } from '@/api/process'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()

const list = ref([])
const total = ref(0)
const current = ref(1)
const size = 10
const loading = ref(false)
const finished = ref(false)

// 流程状态：1 待审 / 2、3 审批中 / 4 已驳回 / 5 已完成（22 为历史驳回值）
const STATUS_MAP = {
  1: { text: '待审批', cls: 'tag-orange' },
  2: { text: '审批中', cls: 'tag-blue' },
  3: { text: '审批中', cls: 'tag-blue' },
  4: { text: '已驳回', cls: 'tag-red' },
  5: { text: '已完成', cls: 'tag-green' },
  22: { text: '已驳回', cls: 'tag-red' }
}

const TYPE_MAP = {
  holiday: '请假',
  bursement: '报销',
  evection: '出差',
  overtime: '加班',
  regular: '转正',
  resign: '离职',
  notepaper: '用章',
  work_report: '工作汇报',
  official_outgoing: '公文发文',
  official_incoming: '公文收文',
  meeting_room: '会议室',
  office_supplies: '办公用品',
  attendance_patch: '补卡'
}

const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '凌晨好'
  if (hour < 12) return '早上好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

function statusOf(status) {
  return STATUS_MAP[status] || { text: '未知', cls: 'tag-gray' }
}

function typeText(type) {
  return TYPE_MAP[type] || type || '流程'
}

function shortTime(time) {
  if (!time) return '-'
  return String(time).replace('T', ' ').slice(5, 16)
}

/**
 * 加载待办列表
 * @param {boolean} reset true=从第一页重新加载（下拉刷新/首次进入），false=追加下一页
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
    const res = await myTodoApi({
      current: current.value,
      size,
      userId: userStore.userInfo?.userId
    })
    const records = res?.records || []
    list.value = reset ? records : [...list.value, ...records]
    total.value = Number(res?.total || 0)
    finished.value = records.length < size
    if (!finished.value) current.value += 1
  } catch (error) {
    // 首次加载失败时清空，避免展示旧数据造成误解
    if (reset) {
      list.value = []
      total.value = 0
    }
    console.warn('[待办加载失败]', error.message)
  } finally {
    loading.value = false
  }
}

function openDetail(item) {
  uni.navigateTo({
    url: `/pages/process/detail?processId=${item.processId}`
  })
}

// 每次回到页面都刷新：从详情页审批完返回时，列表能立刻少一条
onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  loadList(true)
})

// 下拉刷新
onPullDownRefresh(async () => {
  await loadList(true)
  uni.stopPullDownRefresh()
})

// 触底加载更多
onReachBottom(() => {
  loadList(false)
})
</script>

<style scoped>
.todo-page {
  min-height: 100vh;
  padding-bottom: 40rpx;
}

.hero {
  padding: 44rpx 40rpx 112rpx;
  background: linear-gradient(160deg, #d9e9ff 0%, #e9f2ff 58%, #f4f9ff 100%);
  color: #12325e;
  border-bottom-left-radius: 40rpx;
  border-bottom-right-radius: 40rpx;
}

.hero-greeting {
  font-size: 38rpx;
  font-weight: 700;
}

.hero-sub {
  margin-top: 10rpx;
  font-size: 24rpx;
  color: #4a678f;
}

.hero-count {
  margin-top: 32rpx;
  padding: 26rpx 32rpx;
  display: flex;
  align-items: baseline;
  background: #ffffff;
  border-radius: 24rpx;
  box-shadow: 0 8rpx 24rpx rgba(25, 55, 110, 0.08);
}

.count-num {
  font-size: 60rpx;
  font-weight: 700;
  line-height: 1;
  color: #2f6bff;
}

.count-label {
  margin-left: 12rpx;
  font-size: 26rpx;
  color: #5b7290;
}

.list {
  margin-top: -64rpx;
}

.todo-card:active {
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
