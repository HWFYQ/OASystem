<template>
  <view class="apps-page">
    <!-- 顶部标题 -->
    <view class="head">
      <view class="head-inner">
        <text class="head-title">应用中心</text>
        <text class="head-sub">全部功能一站式入口</text>
      </view>
    </view>

    <!-- 分组网格 -->
    <view
      v-for="(group, index) in groups"
      :key="group.key"
      class="group"
      :class="{ 'group-first': index === 0 }"
    >
      <view class="group-head">
        <view class="group-bar"></view>
        <text class="group-title">{{ group.title }}</text>
      </view>
      <view class="card group-card">
        <view class="grid">
          <view v-for="item in group.items" :key="item.key" class="grid-item" @click="go(item)">
            <view class="grid-icon" :class="'tone-' + item.tone">{{ item.short }}</view>
            <text class="grid-label">{{ item.label }}</text>
          </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
const groups = [
  {
    key: 'process',
    title: '流程审批',
    items: [
      { key: 'todo', label: '待我审批', desc: '待处理流程', short: '审', tone: 'blue', url: '/pages/todo/todo', tab: true },
      { key: 'started', label: '我发起的', desc: '查看申请进度', short: '发', tone: 'green', url: '/pages/process/started' },
      { key: 'approved', label: '我已审批', desc: '审批处理记录', short: '批', tone: 'purple', url: '/pages/process/approved' },
      { key: 'cc', label: '抄送我的', desc: '抄送给我', short: '抄', tone: 'orange', url: '/pages/process/cc' },
      { key: 'apply', label: '发起申请', desc: '新建流程申请', short: '启', tone: 'red', url: '/pages/process/apply' }
    ]
  },
  {
    key: 'office',
    title: '日常办公',
    items: [
      { key: 'attendance', label: '考勤打卡', desc: '上下班打卡', short: '勤', tone: 'blue', url: '/pages/attendance/index' },
      { key: 'schedule', label: '我的日程', desc: '个人日程安排', short: '程', tone: 'green', url: '/pages/schedule/index' },
      { key: 'task', label: '我的任务', desc: '任务进度跟踪', short: '务', tone: 'purple', url: '/pages/task/index' },
      { key: 'notice', label: '通知公告', desc: '公司最新公告', short: '告', tone: 'orange', url: '/pages/notice/list' },
      { key: 'discuss', label: '讨论区', desc: '交流与投票', short: '论', tone: 'blue', url: '/pages/discuss/list' },
      { key: 'salary', label: '薪资', desc: '查看工资条', short: '薪', tone: 'green', url: '/pages/salary/list' },
      { key: 'contract', label: '合同', desc: '我的相关合同', short: '约', tone: 'cyan', url: '/pages/contract/list' },
      { key: 'contacts', label: '通讯录', desc: '同事联系方式', short: '录', tone: 'cyan', url: '/pages/contacts/index' },
      { key: 'im', label: '即时通讯', desc: '同事在线聊天', short: '聊', tone: 'purple', url: '/pages/im/list' },
      { key: 'mail', label: '邮件', desc: '收发内部邮件', short: '邮', tone: 'blue', url: '/pages/mail/list' }
    ]
  },
  {
    key: 'smart',
    title: '智能与会议',
    items: [
      { key: 'meeting', label: '会议', desc: '会议安排与预约', short: '会', tone: 'blue', url: '/pages/meeting/list' },
      { key: 'ai', label: 'AI助手', desc: '智能问答与生成', short: 'AI', tone: 'green', url: '/pages/ai/assistant' }
    ]
  }
]

function go(item) {
  if (item.tab) {
    uni.switchTab({ url: item.url })
    return
  }
  uni.navigateTo({ url: item.url })
}
</script>

<style scoped>
.apps-page {
  min-height: 100vh;
  padding-bottom: 60rpx;
}

/* ===== 顶部标题 ===== */
.head {
  padding: calc(var(--status-bar-height, 0px) + 36rpx) 40rpx 88rpx;
  background: linear-gradient(160deg, #d9e9ff 0%, #e9f2ff 58%, #f4f9ff 100%);
  border-bottom-left-radius: 40rpx;
  border-bottom-right-radius: 40rpx;
}

.head-inner {
  display: flex;
  flex-direction: column;
}

.head-title {
  font-size: 40rpx;
  font-weight: 700;
  color: #12325e;
  line-height: 1.4;
}

.head-sub {
  margin-top: 10rpx;
  font-size: 24rpx;
  color: #4a678f;
}

/* ===== 分组 ===== */
.group {
  margin-top: 32rpx;
}

.group-first {
  margin-top: -48rpx;
}

.group-head {
  margin: 0 40rpx 16rpx;
  display: flex;
  align-items: center;
}

.group-bar {
  width: 6rpx;
  height: 26rpx;
  margin-right: 12rpx;
  border-radius: 6rpx;
  background: #2f6bff;
}

.group-title {
  font-size: 29rpx;
  font-weight: 600;
  color: #1f2937;
}

.group-card {
  padding: 20rpx 8rpx 4rpx;
}

.grid {
  display: flex;
  flex-wrap: wrap;
}

.grid-item {
  width: 25%;
  padding: 12rpx 4rpx 28rpx;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.grid-item:active {
  opacity: 0.75;
}

.grid-icon {
  width: 80rpx;
  height: 80rpx;
  border-radius: 50%;
  color: #ffffff;
  font-size: 28rpx;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 8rpx 18rpx rgba(47, 107, 255, 0.18);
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

.tone-cyan {
  background: linear-gradient(135deg, #38bdf8, #0ea5e9);
}

.grid-label {
  margin-top: 14rpx;
  font-size: 24rpx;
  color: #1f2937;
  text-align: center;
}
</style>
