<template>
  <view class="mine-page">
    <!-- 渐变头部 -->
    <view class="hero">
      <view class="hero-top">
        <view class="avatar">
          <image v-if="avatarUrl" class="avatar-img" :src="avatarUrl" mode="aspectFill" />
          <text v-else class="avatar-text">{{ initial }}</text>
        </view>
        <view class="profile">
          <view class="profile-name">{{ displayName }}</view>
          <view class="profile-role">{{ roleText }}</view>
          <view class="profile-dept">{{ deptName || '未设置部门' }}</view>
        </view>
      </view>
    </view>

    <!-- 统计行 -->
    <view class="stats card">
      <view class="stat-item" @click="goTodo">
        <text class="stat-num">{{ stats.todo }}</text>
        <text class="stat-label">待办</text>
      </view>
      <view class="stat-line"></view>
      <view class="stat-item" @click="goDone">
        <text class="stat-num">{{ stats.done }}</text>
        <text class="stat-label">已办</text>
      </view>
      <view class="stat-line"></view>
      <view class="stat-item" @click="goStarted">
        <text class="stat-num">{{ stats.started }}</text>
        <text class="stat-label">我发起</text>
      </view>
    </view>

    <!-- 系统管理员提示 -->
    <view v-if="userStore.isSystemAdmin" class="admin-tip">
      系统管理功能请使用 PC 管理端
    </view>

    <!-- 功能菜单 -->
    <view class="card menu">
      <view v-for="item in menus" :key="item.key" class="menu-item" @click="goMenu(item)">
        <view class="menu-icon" :class="'tone-' + item.tone">{{ item.short }}</view>
        <view class="menu-info">
          <text class="menu-label">{{ item.label }}</text>
          <text class="menu-desc">{{ item.desc }}</text>
        </view>
        <text class="menu-arrow">›</text>
      </view>
      <view class="menu-item menu-danger" @click="handleLogout">
        <view class="menu-icon tone-red">退</view>
        <view class="menu-info">
          <text class="menu-label">退出登录</text>
          <text class="menu-desc">退出当前登录账号</text>
        </view>
        <text class="menu-arrow">›</text>
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { processStatisticsApi } from '@/api/process'
import { useUserStore } from '@/store/user'
import { stopMessageWatcher } from '@/utils/messageCenter'

const userStore = useUserStore()

const stats = ref({ todo: 0, done: 0, started: 0 })

const displayName = computed(() => userStore.displayName)
const roleText = computed(() => userStore.roleName || '员工')
const deptName = computed(() => userStore.userInfo?.deptName || '')
const avatarUrl = computed(() => userStore.userInfo?.userImage || '')
const initial = computed(() => {
  const name = userStore.displayName
  return name && name !== '未登录' ? name.slice(0, 1) : 'OA'
})

const menus = [
  { key: 'started', label: '我的申请', desc: '查看我发起的流程', short: '申', tone: 'blue', url: '/pages/process/started' },
  { key: 'cc', label: '抄送我的', desc: '抄送流程消息', short: '抄', tone: 'orange', url: '/pages/process/cc' },
  { key: 'notice', label: '通知公告', desc: '公司最新公告', short: '告', tone: 'green', url: '/pages/notice/list' },
  { key: 'attendance', label: '考勤打卡', desc: '上下班打卡记录', short: '勤', tone: 'purple', url: '/pages/attendance/index' }
]

/** 后端字段名不一致时按优先级兜底，缺失按 0 处理 */
function pickNumber(source, keys) {
  if (!source) return 0
  for (let i = 0; i < keys.length; i += 1) {
    const value = source[keys[i]]
    if (value !== undefined && value !== null && value !== '') {
      const num = Number(value)
      return Number.isFinite(num) ? num : 0
    }
  }
  return 0
}

async function loadStats() {
  try {
    const res = await processStatisticsApi(userStore.userInfo?.userId)
    const data = res || {}
    stats.value = {
      todo: pickNumber(data, ['todoCount', 'todo', 'todoNum']),
      done: pickNumber(data, ['doneCount', 'approvedCount', 'done', 'doneNum']),
      started: pickNumber(data, ['startedCount', 'started', 'startedNum'])
    }
  } catch (error) {
    console.warn('[统计加载失败]', error?.message || error)
  }
}

function goMenu(item) {
  uni.navigateTo({ url: item.url })
}

function goTodo() {
  uni.switchTab({ url: '/pages/todo/todo' })
}

function goDone() {
  uni.navigateTo({ url: '/pages/process/approved' })
}

function goStarted() {
  uni.navigateTo({ url: '/pages/process/started' })
}

function handleLogout() {
  uni.showModal({
    title: '退出登录',
    content: '确定要退出当前账号吗？',
    success(res) {
      if (!res.confirm) return
      stopMessageWatcher()
      userStore.logout()
      uni.reLaunch({ url: '/pages/login/login' })
    }
  })
}

onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  loadStats()
})
</script>

<style scoped>
.mine-page {
  min-height: 100vh;
  padding-bottom: 60rpx;
}

/* ===== 渐变头部 ===== */
.hero {
  padding: calc(var(--status-bar-height, 0px) + 44rpx) 40rpx 104rpx;
  background: linear-gradient(160deg, #d9e9ff 0%, #e9f2ff 58%, #f4f9ff 100%);
  border-bottom-left-radius: 40rpx;
  border-bottom-right-radius: 40rpx;
}

.hero-top {
  display: flex;
  align-items: center;
}

.avatar {
  flex-shrink: 0;
  width: 128rpx;
  height: 128rpx;
  border-radius: 50%;
  overflow: hidden;
  background: #ffffff;
  border: 2rpx solid #ffffff;
  box-shadow: 0 10rpx 24rpx rgba(25, 55, 110, 0.12);
  display: flex;
  align-items: center;
  justify-content: center;
}

.avatar-img {
  width: 100%;
  height: 100%;
}

.avatar-text {
  font-size: 46rpx;
  font-weight: 700;
  color: #2f6bff;
}

.profile {
  flex: 1;
  min-width: 0;
  margin-left: 28rpx;
  color: #12325e;
}

.profile-name {
  font-size: 38rpx;
  font-weight: 700;
  line-height: 1.4;
}

.profile-role {
  margin-top: 10rpx;
  font-size: 25rpx;
  color: #4a678f;
}

.profile-dept {
  margin-top: 6rpx;
  font-size: 23rpx;
  color: #64748b;
}

/* ===== 统计行 ===== */
.stats {
  display: flex;
  align-items: center;
  margin: -64rpx 24rpx 24rpx;
  padding: 30rpx 8rpx;
}

.stat-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.stat-num {
  font-size: 42rpx;
  font-weight: 700;
  color: #1f2937;
  line-height: 1.2;
}

.stat-label {
  margin-top: 10rpx;
  font-size: 23rpx;
  color: #8a94a6;
}

.stat-line {
  width: 1rpx;
  height: 56rpx;
  background: #eef1f7;
}

/* ===== 管理员提示 ===== */
.admin-tip {
  margin: 0 24rpx 24rpx;
  padding: 20rpx 24rpx;
  border-radius: 16rpx;
  background: #fff8e8;
  color: #b45309;
  font-size: 24rpx;
  line-height: 1.6;
}

/* ===== 菜单 ===== */
.menu {
  padding: 0 28rpx;
}

.menu-item {
  display: flex;
  align-items: center;
  padding: 26rpx 0;
  border-bottom: 1rpx solid #f2f4f9;
}

.menu-item:last-child {
  border-bottom: none;
}

.menu-item:active {
  opacity: 0.75;
}

.menu-icon {
  flex-shrink: 0;
  width: 72rpx;
  height: 72rpx;
  border-radius: 20rpx;
  color: #ffffff;
  font-size: 26rpx;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}

.tone-blue {
  background: linear-gradient(135deg, #4b82ff, #2f6bff);
}

.tone-green {
  background: linear-gradient(135deg, #34d399, #10b981);
}

.tone-orange {
  background: linear-gradient(135deg, #fbbf24, #f59e0b);
}

.tone-purple {
  background: linear-gradient(135deg, #a78bfa, #7c5cf5);
}

.tone-red {
  background: linear-gradient(135deg, #fb7185, #ef4444);
}

.menu-info {
  flex: 1;
  min-width: 0;
  margin-left: 22rpx;
  display: flex;
  flex-direction: column;
}

.menu-label {
  font-size: 29rpx;
  color: #1f2937;
}

.menu-desc {
  margin-top: 6rpx;
  font-size: 22rpx;
  color: #9aa3b2;
}

.menu-arrow {
  flex-shrink: 0;
  margin-left: 16rpx;
  font-size: 38rpx;
  color: #c4cad6;
  line-height: 1;
}

.menu-danger .menu-label {
  color: #dc2626;
}
</style>
