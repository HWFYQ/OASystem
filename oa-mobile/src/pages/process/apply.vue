<template>
  <view class="apply-page">
    <view class="hero card">
      <view class="hero-title">发起申请</view>
      <view class="hero-sub">选择需要发起的流程类型</view>
    </view>

    <view class="type-grid">
      <view
        v-for="item in typeList"
        :key="item.code"
        class="type-card"
        @click="openForm(item)"
      >
        <view class="type-badge" :style="{ background: item.color }">{{ item.letter }}</view>
        <view class="type-info">
          <view class="type-name">{{ item.label }}</view>
          <view class="type-desc">{{ item.desc }}</view>
        </view>
        <text class="type-arrow">›</text>
      </view>
    </view>

    <view class="group-title">更多申请</view>

    <view class="type-grid">
      <view
        v-for="item in EXTRA_TYPES"
        :key="item.code"
        class="type-card"
        @click="openExtra(item)"
      >
        <view class="type-badge" :style="{ background: item.color }">{{ item.letter }}</view>
        <view class="type-info">
          <view class="type-name">{{ item.label }}</view>
          <view class="type-desc">{{ item.desc }}</view>
        </view>
        <text class="type-arrow">›</text>
      </view>
    </view>

    <view v-if="loading" class="loading">加载中...</view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { processTypesApi } from '@/api/process'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()
const remoteTypes = ref([])
const loading = ref(false)

/**
 * 移动端支持的 7 类流程（与 PC 端 new.vue 的专用提交接口一一对应）
 * code 使用 PC 端类型码，补卡在路由参数中统一用 attendance-patch
 */
const SUPPORTED_TYPES = [
  { code: 'holiday', route: 'holiday', label: '请假', desc: '事假 / 病假 / 年假等', color: '#5b8cff' },
  { code: 'bursement', route: 'bursement', label: '报销', desc: '费用明细与发票', color: '#2fbf71' },
  { code: 'evection', route: 'evection', label: '出差', desc: '行程与费用预算', color: '#14b8a6' },
  { code: 'overtime', route: 'overtime', label: '加班', desc: '加班时长与补偿', color: '#8a63d2' },
  { code: 'attendance_patch', route: 'attendance-patch', label: '补卡', desc: '考勤异常补登记', color: '#ff8a3d' },
  { code: 'regular', route: 'regular', label: '转正', desc: '试用期转正申请', color: '#0ea5e9' },
  { code: 'resign', route: 'resign', label: '离职', desc: '离职与工作交接', color: '#e0657a' }
]

/**
 * 扩展流程：固定展示，不受后端类型列表影响
 * 统一跳转 /pages/process/form-extra，由 processType 分发
 */
const EXTRA_TYPES = [
  { code: 'official_outgoing', label: '公文发文', desc: '红头文件与发文审批', color: '#8a63d2', letter: '文' },
  { code: 'official_incoming', label: '公文收文', desc: '收文登记与办理', color: '#7c5cd6', letter: '收' },
  { code: 'work_report', label: '工作汇报', desc: '日报 / 周报 / 月报', color: '#0ea5e9', letter: '报' },
  { code: 'office_supplies', label: '用品领用', desc: '办公用品领用申请', color: '#14b8a6', letter: '领' },
  { code: 'meeting_room', label: '会议预定', desc: '会议室与参会安排', color: '#ff8a3d', letter: '会' }
]

/** 后端类型码可能是下划线或短横线，统一归一化 */
function normalizeCode(code) {
  const value = String(code || '').toLowerCase()
  if (value === 'attendance-patch' || value === 'attendancepatch') return 'attendance_patch'
  return value
}

const typeList = computed(() => {
  const fromApi = []
  const seen = new Set()
  const source = Array.isArray(remoteTypes.value) ? remoteTypes.value : []
  source.forEach((item) => {
    const code = normalizeCode(item.code || item.value)
    if (!SUPPORTED_TYPES.some((t) => t.code === code) || EXTRA_TYPES.some((t) => t.code === code) || seen.has(code)) return
    seen.add(code)
    const meta = SUPPORTED_TYPES.find((t) => t.code === code)
    const label = item.label || meta.label
    fromApi.push({
      code,
      route: meta.route,
      label,
      desc: meta.desc,
      color: item.color || meta.color,
      letter: String(label).slice(0, 1)
    })
  })
  if (fromApi.length) return fromApi
  return SUPPORTED_TYPES.map((item) => ({
    ...item,
    letter: item.label.slice(0, 1)
  }))
})

async function loadTypes() {
  loading.value = true
  try {
    remoteTypes.value = (await processTypesApi()) || []
  } catch (error) {
    remoteTypes.value = []
  } finally {
    loading.value = false
  }
}

function openForm(item) {
  uni.navigateTo({
    url: `/pages/process/form?type=${encodeURIComponent(item.route)}`
  })
}

function openExtra(item) {
  uni.navigateTo({
    url: `/pages/process/form-extra?type=${encodeURIComponent(item.code)}`
  })
}

onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  loadTypes()
})
</script>

<style scoped>
.apply-page {
  min-height: 100vh;
  padding-top: 24rpx;
  padding-bottom: 40rpx;
}

.hero {
  padding: 34rpx 32rpx;
}

.hero-title {
  font-size: 38rpx;
  font-weight: 700;
  color: #1f2937;
}

.hero-sub {
  margin-top: 10rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.type-grid {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  padding: 0 24rpx;
}

.type-card {
  width: calc(50% - 10rpx);
  margin-bottom: 20rpx;
  padding: 26rpx 22rpx;
  display: flex;
  align-items: center;
  background: #ffffff;
  border-radius: 24rpx;
  box-shadow: 0 8rpx 24rpx rgba(31, 41, 55, 0.05);
}

.type-card:active {
  background: #fafbff;
}

.type-badge {
  width: 76rpx;
  height: 76rpx;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 22rpx;
  color: #ffffff;
  font-size: 34rpx;
  font-weight: 700;
}

.type-info {
  flex: 1;
  min-width: 0;
  margin-left: 18rpx;
}

.type-name {
  font-size: 30rpx;
  font-weight: 600;
  color: #1f2937;
}

.type-desc {
  margin-top: 6rpx;
  font-size: 22rpx;
  color: #9aa3b2;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.type-arrow {
  margin-left: 6rpx;
  font-size: 36rpx;
  line-height: 1;
  color: #c4cad6;
}

.group-title {
  margin: 10rpx 24rpx 22rpx;
  font-size: 30rpx;
  font-weight: 600;
  color: #1f2937;
}

.loading {
  padding: 20rpx 0;
  text-align: center;
  font-size: 24rpx;
  color: #9aa3b2;
}
</style>
