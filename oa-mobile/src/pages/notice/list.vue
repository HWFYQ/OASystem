<template>
  <view class="notice-page">
    <!-- 顶部概览 -->
    <view class="page-head">
      <view>
        <view class="head-title">通知公告</view>
        <view class="head-sub">共 {{ total }} 条公告</view>
      </view>
      <text class="head-badge">公告</text>
    </view>

    <!-- 公告列表 -->
    <view class="list">
      <view
        v-for="(item, index) in list"
        :key="item.noticeId || item.contentId || item.id || index"
        class="card notice-card"
        @click="openDetail(item)"
      >
        <view class="card-top">
          <view class="card-title-wrap">
            <view v-if="isUnread(item)" class="red-dot"></view>
            <view class="card-title">{{ item.noticeTitle || item.title || '未命名公告' }}</view>
          </view>
          <text v-if="item.typeName" class="tag tag-blue">{{ item.typeName }}</text>
        </view>

        <view v-if="item.contentPreview" class="card-preview">
          {{ item.contentPreview }}
        </view>

        <view class="card-foot">
          <text class="meta-text">{{ item.publisher || '系统' }}</text>
          <text class="meta-dot">·</text>
          <text class="meta-text">{{ shortTime(item.noticeTime || item.createTime) }}</text>
          <text class="arrow">›</text>
        </view>
      </view>

      <!-- 空态 -->
      <view v-if="!loading && list.length === 0" class="empty">暂无通知公告</view>

      <!-- 加载状态 -->
      <view v-if="loading" class="loading">加载中...</view>
      <view v-else-if="list.length > 0 && finished" class="loading">没有更多了</view>
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow, onPullDownRefresh, onReachBottom } from '@dcloudio/uni-app'
import { noticePageApi } from '@/api/notice'
import { useUserStore } from '@/store/user'
import { shortTime } from '@/utils/dict'

const userStore = useUserStore()

const list = ref([])
const total = ref(0)
const current = ref(1)
const size = 10
const loading = ref(false)
const finished = ref(false)

/** 是否未读：兼容布尔与数字两套标记 */
function isUnread(item) {
  return item?.isRead === false || Number(item?.isRead) === 0
}

/** 分页返回兼容 { records,total } / { list,total } / 数组 */
function parsePage(res) {
  const records = Array.isArray(res) ? res : res?.records || res?.list || res?.rows || []
  const rawTotal = Array.isArray(res) ? res.length : res?.total ?? res?.totalCount
  const totalNum = rawTotal === undefined || rawTotal === null ? records.length : Number(rawTotal) || 0
  return { records, total: totalNum }
}

/**
 * 加载公告列表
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
    const res = await noticePageApi({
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
    console.warn('[公告加载失败]', error?.message || error)
  } finally {
    loading.value = false
  }
}

function openDetail(item) {
  const id = item.noticeId || item.contentId || item.id
  if (!id) {
    uni.showToast({ title: '公告信息不完整', icon: 'none' })
    return
  }
  uni.navigateTo({
    url: `/pages/notice/detail?id=${id}`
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
.notice-page {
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
  color: #2f6bff;
  font-size: 24rpx;
  box-shadow: 0 6rpx 16rpx rgba(25, 55, 110, 0.08);
}

.notice-card:active {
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

.card-preview {
  margin-top: 14rpx;
  font-size: 25rpx;
  color: #8a94a6;
  line-height: 1.6;
  overflow: hidden;
  text-overflow: ellipsis;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.card-foot {
  margin-top: 20rpx;
  padding-top: 20rpx;
  border-top: 1rpx solid #eef1f7;
  display: flex;
  align-items: center;
}

.meta-text {
  font-size: 24rpx;
  color: #8a94a6;
}

.meta-dot {
  margin: 0 10rpx;
  color: #c4cad6;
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
