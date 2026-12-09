<template>
  <view class="salary-page">
    <!-- 顶部概览 -->
    <view class="page-head">
      <view>
        <view class="head-title">我的薪资</view>
        <view class="head-sub">共 {{ list.length }} 份工资条</view>
      </view>
      <text class="head-badge">工资条</text>
    </view>

    <!-- 工资条列表 -->
    <view class="list">
      <view
        v-for="(item, index) in list"
        :key="item.payslipId || item.id || index"
        class="card salary-card"
        @click="openDetail(item)"
      >
        <view class="card-top">
          <view class="month-wrap">
            <text class="month">{{ item.year }}年{{ padMonth(item.month) }}月</text>
            <text class="title">{{ item.title || '工资条' }}</text>
          </view>
          <text class="tag" :class="statusClass(item)">{{ statusText(item) }}</text>
        </view>

        <view class="amount-row">
          <view class="amount-item">
            <text class="amount-label">应发</text>
            <text class="amount-value">{{ money(item.grossAmount) }}</text>
          </view>
          <view class="amount-item">
            <text class="amount-label">实发</text>
            <text class="amount-value net">{{ money(item.netAmount) }}</text>
          </view>
          <text class="arrow">›</text>
        </view>
      </view>

      <view v-if="!loading && list.length === 0" class="empty">暂无工资条</view>
      <view v-if="loading" class="loading">加载中...</view>
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow, onPullDownRefresh } from '@dcloudio/uni-app'
import { payslipMyApi } from '@/api/salary'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()

const list = ref([])
const loading = ref(false)

function padMonth(month) {
  return String(month || '').padStart(2, '0')
}

function money(value) {
  const num = Number(value)
  return Number.isFinite(num) ? num.toFixed(2) : '0.00'
}

function statusText(item) {
  if (Number(item.published) === 0) return '未发布'
  return Number(item.readFlag) === 1 ? '已读' : '已发布'
}

function statusClass(item) {
  if (Number(item.published) === 0) return 'tag-gray'
  return Number(item.readFlag) === 1 ? 'tag-green' : 'tag-blue'
}

async function loadList() {
  if (loading.value) return
  loading.value = true
  try {
    const res = await payslipMyApi()
    list.value = Array.isArray(res) ? res : res?.records || res?.list || []
  } catch (error) {
    list.value = []
    console.warn('[工资条加载失败]', error?.message || error)
  } finally {
    loading.value = false
  }
}

function openDetail(item) {
  const id = item.payslipId || item.id
  if (!id) {
    uni.showToast({ title: '工资条信息不完整', icon: 'none' })
    return
  }
  // 详情接口需要管理端权限，先缓存列表数据供员工端详情兜底展示
  try {
    uni.setStorageSync(`oa_salary_detail_${id}`, item)
  } catch (error) {
    console.warn('[工资条缓存失败]', error?.message || error)
  }
  uni.navigateTo({ url: `/pages/salary/detail?id=${id}` })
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
.salary-page {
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

.salary-card:active {
  background: #fafbff;
}

.card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.month-wrap {
  display: flex;
  flex-direction: column;
}

.month {
  font-size: 32rpx;
  font-weight: 700;
  color: #1f2937;
}

.title {
  margin-top: 8rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.amount-row {
  margin-top: 24rpx;
  padding-top: 22rpx;
  border-top: 1rpx solid #eef1f7;
  display: flex;
  align-items: center;
}

.amount-item {
  flex: 1;
  display: flex;
  flex-direction: column;
}

.amount-label {
  font-size: 23rpx;
  color: #8a94a6;
}

.amount-value {
  margin-top: 8rpx;
  font-size: 32rpx;
  font-weight: 700;
  color: #1f2937;
}

.amount-value.net {
  color: #dc2626;
}

.arrow {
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
