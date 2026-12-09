<template>
  <view class="contract-page">
    <!-- 顶部概览 -->
    <view class="page-head">
      <view>
        <view class="head-title">合同</view>
        <view class="head-sub">共 {{ total }} 份合同</view>
      </view>
      <text class="head-badge">台账</text>
    </view>

    <!-- 合同列表 -->
    <view class="list">
      <view
        v-for="(item, index) in list"
        :key="item.contract_id || item.contractId || index"
        class="card contract-card"
        @click="openDetail(item)"
      >
        <view class="card-top">
          <text class="card-title">{{ item.contract_name || '未命名合同' }}</text>
          <text class="tag" :class="statusInfo(item.status).cls">{{ statusInfo(item.status).label }}</text>
        </view>

        <view class="code-row">
          <text class="code">{{ item.contract_code || '-' }}</text>
          <text class="tag tag-blue">{{ typeLabel(item.contract_type) }}</text>
        </view>

        <view class="info-row">
          <text class="info-label">相对方</text>
          <text class="info-value">{{ item.partner_name || '-' }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">合同金额</text>
          <text class="info-value amount">{{ item.amount != null ? '¥' + money(item.amount) : '-' }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">合同期限</text>
          <text class="info-value">{{ periodText(item) }}</text>
        </view>

        <view class="card-foot">
          <text class="foot-text">负责人 {{ item.owner_name || '-' }}</text>
          <text class="arrow">›</text>
        </view>
      </view>

      <view v-if="!loading && list.length === 0" class="empty">暂无合同</view>
      <view v-if="loading" class="loading">加载中...</view>
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow, onPullDownRefresh } from '@dcloudio/uni-app'
import { ctDocsApi, typeLabel, statusInfo } from '@/api/contract'
import { useUserStore } from '@/store/user'
import { dateOnly } from '@/utils/dict'

const userStore = useUserStore()

const list = ref([])
const total = ref(0)
const loading = ref(false)

function money(value) {
  const num = Number(value)
  return Number.isFinite(num) ? num.toFixed(2) : '0.00'
}

function periodText(item) {
  const start = item.start_date ? dateOnly(item.start_date) : '-'
  const end = item.end_date ? dateOnly(item.end_date) : '-'
  return `${start} 至 ${end}`
}

async function loadList() {
  if (loading.value) return
  loading.value = true
  try {
    const res = await ctDocsApi({})
    list.value = Array.isArray(res) ? res : res?.list || res?.records || []
    total.value = Number(res?.stats?.total ?? list.value.length) || 0
  } catch (error) {
    list.value = []
    total.value = 0
    console.warn('[合同列表加载失败]', error?.message || error)
  } finally {
    loading.value = false
  }
}

function openDetail(item) {
  const id = item.contract_id || item.contractId || item.id
  if (!id) {
    uni.showToast({ title: '合同信息不完整', icon: 'none' })
    return
  }
  uni.navigateTo({ url: `/pages/contract/detail?id=${id}` })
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
.contract-page {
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

.contract-card:active {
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
  font-size: 31rpx;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.45;
}

.code-row {
  margin-top: 12rpx;
  display: flex;
  align-items: center;
}

.code {
  margin-right: 12rpx;
  font-size: 23rpx;
  color: #8a94a6;
}

.info-row {
  margin-top: 14rpx;
  display: flex;
  align-items: flex-start;
}

.info-label {
  width: 130rpx;
  font-size: 24rpx;
  color: #8a94a6;
  flex-shrink: 0;
}

.info-value {
  flex: 1;
  font-size: 25rpx;
  color: #374151;
  line-height: 1.5;
}

.info-value.amount {
  color: #dc2626;
  font-weight: 600;
}

.card-foot {
  margin-top: 20rpx;
  padding-top: 18rpx;
  border-top: 1rpx solid #eef1f7;
  display: flex;
  align-items: center;
}

.foot-text {
  font-size: 23rpx;
  color: #8a94a6;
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
