<template>
  <view class="contract-detail-page">
    <view v-if="loading" class="empty">加载中...</view>

    <template v-else-if="detail">
      <!-- 标题 -->
      <view class="card head-card">
        <view class="head-top">
          <text class="head-title">{{ detail.contract_name || '未命名合同' }}</text>
          <text class="tag" :class="status.cls">{{ status.label }}</text>
        </view>
        <view class="head-sub">
          <text class="tag tag-blue">{{ typeLabel(detail.contract_type) }}</text>
          <text class="code">{{ detail.contract_code || '-' }}</text>
        </view>
      </view>

      <!-- 基本信息 -->
      <view class="card">
        <view class="section-title">基本信息</view>
        <view class="info-row">
          <text class="info-label">合同编号</text>
          <text class="info-value">{{ detail.contract_code || '-' }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">合同类型</text>
          <text class="info-value">{{ typeLabel(detail.contract_type) }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">合同状态</text>
          <text class="info-value">{{ status.label }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">合同金额</text>
          <text class="info-value amount">{{ detail.amount != null ? '¥' + money(detail.amount) : '-' }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">签订日期</text>
          <text class="info-value">{{ detail.sign_date ? dateOnly(detail.sign_date) : '-' }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">起止日期</text>
          <text class="info-value">{{ periodText }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">相对方</text>
          <text class="info-value">{{ detail.partner_name || '-' }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">我方主体</text>
          <text class="info-value">{{ detail.our_party || '-' }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">负责人</text>
          <text class="info-value">{{ detail.owner_name || '-' }}</text>
        </view>
        <view class="info-row">
          <text class="info-label">履约进度</text>
          <text class="info-value">{{ Number(detail.progress || 0) }}%</text>
        </view>
      </view>

      <!-- 正文 -->
      <view v-if="body" class="card">
        <view class="section-title">合同正文</view>
        <rich-text class="body-text" :nodes="body"></rich-text>
      </view>

      <!-- 备注 -->
      <view v-if="detail.remark" class="card">
        <view class="section-title">备注</view>
        <text class="remark-text">{{ detail.remark }}</text>
      </view>
    </template>

    <view v-else class="empty">合同不存在或已删除</view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { ctDocApi, typeLabel, statusInfo } from '@/api/contract'
import { useUserStore } from '@/store/user'
import { dateOnly } from '@/utils/dict'

const userStore = useUserStore()

const contractId = ref(null)
const loading = ref(true)
const detail = ref(null)

const status = computed(() => statusInfo(detail.value?.status))

const periodText = computed(() => {
  const start = detail.value?.start_date ? dateOnly(detail.value.start_date) : '-'
  const end = detail.value?.end_date ? dateOnly(detail.value.end_date) : '-'
  return `${start} 至 ${end}`
})

const body = computed(() => {
  const raw = detail.value?.content || ''
  if (!raw) return ''
  const text = String(raw)
  return text.includes('<') ? text : text.replace(/\n/g, '<br/>')
})

function money(value) {
  const num = Number(value)
  return Number.isFinite(num) ? num.toFixed(2) : '0.00'
}

async function loadDetail() {
  loading.value = true
  try {
    detail.value = (await ctDocApi(contractId.value)) || null
  } catch (error) {
    detail.value = null
    console.warn('[合同详情加载失败]', error?.message || error)
  } finally {
    loading.value = false
  }
}

onLoad((options) => {
  contractId.value = options?.id || options?.contractId
  if (!contractId.value) {
    loading.value = false
    uni.showToast({ title: '缺少合同ID', icon: 'none' })
    return
  }
  loadDetail()
})
</script>

<style scoped>
.contract-detail-page {
  min-height: 100vh;
  padding: 24rpx 0 40rpx;
}

.head-card {
  padding-bottom: 24rpx;
}

.head-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.head-title {
  flex: 1;
  margin-right: 16rpx;
  font-size: 34rpx;
  font-weight: 700;
  color: #1f2937;
  line-height: 1.45;
}

.head-sub {
  margin-top: 14rpx;
  display: flex;
  align-items: center;
}

.code {
  margin-left: 12rpx;
  font-size: 23rpx;
  color: #8a94a6;
}

.section-title {
  padding-left: 16rpx;
  margin-bottom: 12rpx;
  border-left: 6rpx solid #2f6bff;
  font-size: 28rpx;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.4;
}

.info-row {
  padding: 14rpx 0;
  display: flex;
  align-items: flex-start;
  border-bottom: 1rpx solid #f1f4f9;
}

.info-row:last-child {
  border-bottom: none;
}

.info-label {
  width: 150rpx;
  font-size: 25rpx;
  color: #8a94a6;
  flex-shrink: 0;
}

.info-value {
  flex: 1;
  font-size: 26rpx;
  color: #374151;
  line-height: 1.5;
  word-break: break-word;
}

.info-value.amount {
  color: #dc2626;
  font-weight: 600;
}

.body-text {
  font-size: 27rpx;
  color: #374151;
  line-height: 1.85;
  word-break: break-word;
}

.remark-text {
  font-size: 26rpx;
  color: #4b5563;
  line-height: 1.7;
  word-break: break-word;
}
</style>
