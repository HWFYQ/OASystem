<template>
  <view class="salary-detail-page">
    <view v-if="loading" class="empty">加载中...</view>

    <template v-else-if="payslip">
      <!-- 标题 -->
      <view class="card head-card">
        <view class="head-top">
          <view class="head-left">
            <text class="head-title">{{ payslip.title || (payslip.year + '年' + padMonth(payslip.month) + '月工资条') }}</text>
            <text class="head-sub">{{ payslip.employeeName || '' }}<text v-if="payslip.employeeNo"> · 工号 {{ payslip.employeeNo }}</text></text>
          </view>
          <text class="tag" :class="statusClass">{{ statusText }}</text>
        </view>
      </view>

      <!-- 合计 -->
      <view class="card summary-card">
        <view class="summary-item">
          <text class="summary-label">应发合计</text>
          <text class="summary-value">{{ money(summary.gross) }}</text>
        </view>
        <view class="summary-item">
          <text class="summary-label">扣款合计</text>
          <text class="summary-value">{{ money(summary.deduction) }}</text>
        </view>
        <view class="summary-item">
          <text class="summary-label">实发合计</text>
          <text class="summary-value net">{{ money(summary.net) }}</text>
        </view>
      </view>

      <!-- 明细 -->
      <view class="card">
        <view class="section-title">薪酬明细</view>
        <view v-if="items.length" class="item-list">
          <view v-for="(item, index) in items" :key="item.itemId || item.id || index" class="item-row">
            <view class="item-left">
              <view class="item-name-wrap">
                <text class="item-name">{{ itemName(item) }}</text>
                <text class="tag" :class="itemTypeClass(item)">{{ itemTypeText(item) }}</text>
              </view>
              <text v-if="item.remark" class="item-remark">{{ item.remark }}</text>
            </view>
            <text class="item-amount" :class="{ deduct: isDeduct(item) }">{{ money(itemAmount(item)) }}</text>
          </view>
        </view>
        <view v-else class="empty-small">暂无薪酬明细</view>
      </view>
    </template>

    <view v-else class="empty">工资条不存在或已删除</view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { payslipDetailApi, payslipMyApi } from '@/api/salary'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()

const payslipId = ref(null)
const loading = ref(true)
const payslip = ref(null)
const items = ref([])

function padMonth(month) {
  return String(month || '').padStart(2, '0')
}

function money(value) {
  const num = Number(value)
  return Number.isFinite(num) ? num.toFixed(2) : '0.00'
}

function itemName(item) {
  return item?.itemName || item?.name || item?.item || '薪酬项目'
}

function itemType(item) {
  return String(item?.itemType || item?.type || 'EARN').toUpperCase()
}

function isDeduct(item) {
  return itemType(item) === 'DEDUCT'
}

function itemTypeText(item) {
  return isDeduct(item) ? '应扣' : '应发'
}

function itemTypeClass(item) {
  return isDeduct(item) ? 'tag-red' : 'tag-green'
}

function itemAmount(item) {
  const value = item?.amount ?? item?.money ?? item?.value
  return Number(value) || 0
}

const statusText = computed(() => {
  if (Number(payslip.value?.published) === 0) return '未发布'
  return Number(payslip.value?.readFlag) === 1 ? '已读' : '已发布'
})

const statusClass = computed(() => {
  if (Number(payslip.value?.published) === 0) return 'tag-gray'
  return Number(payslip.value?.readFlag) === 1 ? 'tag-green' : 'tag-blue'
})

/** 合计优先取后端字段，缺失时按明细汇总 */
const summary = computed(() => {
  const source = payslip.value || {}
  let gross = source.grossAmount ?? source.gross ?? source.totalGross
  let deduction = source.deductionAmount ?? source.deduction ?? source.totalDeduction
  let net = source.netAmount ?? source.net ?? source.totalNet

  if (gross === undefined || gross === null || deduction === undefined || deduction === null) {
    let earnSum = 0
    let deductSum = 0
    items.value.forEach((item) => {
      if (isDeduct(item)) deductSum += itemAmount(item)
      else earnSum += itemAmount(item)
    })
    if (gross === undefined || gross === null) gross = earnSum
    if (deduction === undefined || deduction === null) deduction = deductSum
  }
  if (net === undefined || net === null) net = (Number(gross) || 0) - (Number(deduction) || 0)

  return {
    gross: Number(gross) || 0,
    deduction: Number(deduction) || 0,
    net: Number(net) || 0
  }
})

function useResult(payload) {
  const p = payload?.payslip || payload || {}
  payslip.value = p
  items.value = payload?.items || p.items || []
}

async function loadDetail() {
  loading.value = true
  let payload = null

  // 1) 管理端同款详情接口（员工无 salary:payslip:read 权限时静默失败）
  try {
    const res = await payslipDetailApi(payslipId.value)
    if (res) payload = { payslip: res.payslip || res, items: res.items || res.payslip?.items || [] }
  } catch (error) {
    console.warn('[工资条详情接口不可用]', error?.message || error)
  }

  // 2) 列表页缓存兜底
  if (!payload) {
    try {
      const cached = uni.getStorageSync(`oa_salary_detail_${payslipId.value}`)
      if (cached) payload = { payslip: cached, items: cached.items || [] }
    } catch (error) {
      console.warn('[工资条缓存读取失败]', error?.message || error)
    }
  }

  // 3) 员工自助接口兜底：自己已发布的工资条（含明细）
  if (!payload) {
    try {
      const res = await payslipMyApi()
      const list = Array.isArray(res) ? res : res?.records || res?.list || []
      const found = list.find((item) => String(item.payslipId || item.id) === String(payslipId.value))
      if (found) payload = { payslip: found, items: found.items || [] }
    } catch (error) {
      console.warn('[我的工资条加载失败]', error?.message || error)
    }
  }

  if (payload) useResult(payload)
  loading.value = false
}

onLoad((options) => {
  payslipId.value = options?.id || options?.payslipId
  if (!payslipId.value) {
    loading.value = false
    uni.showToast({ title: '缺少工资条ID', icon: 'none' })
    return
  }
  loadDetail()
})
</script>

<style scoped>
.salary-detail-page {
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

.head-left {
  flex: 1;
  margin-right: 16rpx;
  display: flex;
  flex-direction: column;
}

.head-title {
  font-size: 34rpx;
  font-weight: 700;
  color: #1f2937;
  line-height: 1.4;
}

.head-sub {
  margin-top: 10rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.summary-card {
  display: flex;
  align-items: center;
  padding: 28rpx 16rpx;
}

.summary-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.summary-label {
  font-size: 23rpx;
  color: #8a94a6;
}

.summary-value {
  margin-top: 10rpx;
  font-size: 32rpx;
  font-weight: 700;
  color: #1f2937;
}

.summary-value.net {
  color: #dc2626;
}

.section-title {
  padding-left: 16rpx;
  margin-bottom: 10rpx;
  border-left: 6rpx solid #2f6bff;
  font-size: 28rpx;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.4;
}

.item-row {
  padding: 20rpx 0;
  border-bottom: 1rpx solid #eef1f7;
  display: flex;
  align-items: center;
}

.item-row:last-child {
  border-bottom: none;
}

.item-left {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.item-name-wrap {
  display: flex;
  align-items: center;
}

.item-name {
  font-size: 27rpx;
  color: #374151;
}

.item-name-wrap .tag {
  margin-left: 10rpx;
}

.item-remark {
  margin-top: 6rpx;
  font-size: 22rpx;
  color: #9aa3b2;
}

.item-amount {
  margin-left: 16rpx;
  font-size: 28rpx;
  font-weight: 600;
  color: #16a34a;
  flex-shrink: 0;
}

.item-amount.deduct {
  color: #dc2626;
}

.empty-small {
  padding: 50rpx 0;
  text-align: center;
  font-size: 25rpx;
  color: #9aa3b2;
}
</style>
