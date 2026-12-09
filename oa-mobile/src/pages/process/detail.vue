<template>
  <view class="detail-page">
    <view v-if="loading" class="empty">加载中...</view>

    <template v-else>
      <!-- 流程概览 -->
      <view class="card head-card">
        <view class="head-top">
          <view class="head-title">{{ detail.processName || '流程详情' }}</view>
          <text class="tag" :class="statusInfo.cls">{{ statusInfo.text }}</text>
        </view>
        <view class="head-meta">
          <text class="meta">申请人：{{ detail.applicant || '-' }}</text>
          <text class="meta">申请时间：{{ shortTime(detail.applyTime) }}</text>
          <text class="meta">当前节点：{{ detail.curNode || currentStepName || '-' }}</text>
        </view>
      </view>

      <!-- 发起人操作：催办 / 撤回（仅流程进行中可用，后端会再次校验权限） -->
      <view v-if="isInitiator && isRunning" class="card op-card">
        <view class="section-title">流程操作</view>
        <view class="op-row">
          <view class="op-btn" @click="openUrge">催办</view>
          <view class="op-btn danger" @click="doRecall">撤回申请</view>
        </view>
      </view>

      <!-- 申请内容：后端 formList 已按节点权限过滤，前端只渲染 -->
      <view class="card">
        <view class="section-title">申请内容</view>
        <view v-if="formList.length === 0" class="empty-small">暂无表单数据</view>
        <view v-for="field in formList" :key="field.key" class="form-row">
          <text class="form-label">{{ field.label }}</text>
          <view class="form-value">{{ field.display || field.value || '-' }}</view>
        </view>
      </view>

      <!-- 审批进度：后端 timeline 已组装好节点顺序与状态 -->
      <view class="card">
        <view class="section-title">审批进度</view>
        <view v-if="timeline.length === 0" class="empty-small">暂无审批记录</view>
        <view v-for="(item, index) in timeline" :key="index" class="timeline-item">
          <view class="timeline-axis">
            <view class="dot" :class="item.state"></view>
            <view v-if="index < timeline.length - 1" class="line"></view>
          </view>
          <view class="timeline-body">
            <view class="timeline-top">
              <text class="timeline-node">{{ item.node }}</text>
              <text class="timeline-result" :class="item.state">{{ item.result }}</text>
            </view>
            <view class="timeline-meta">{{ item.user || '' }} {{ item.time || '' }}</view>
            <view v-if="item.opinion" class="timeline-opinion">{{ item.opinion }}</view>
          </view>
        </view>
      </view>

      <!-- 审批链：会签/加签节点会显示多个审批人 -->
      <view v-if="flowNodes.length" class="card">
        <view class="section-title">审批链</view>
        <view v-for="node in flowNodes" :key="node.nodeCode" class="flow-row">
          <view class="flow-node">
            <text class="flow-name">{{ node.nodeName }}</text>
            <text class="flow-mode">{{ modeText(node.multiMode) }}</text>
          </view>
          <view class="flow-assignees">
            <text
              v-for="person in node.assignees"
              :key="person.userId"
              class="assignee"
              :class="assigneeCls(person.status)"
            >
              {{ person.userName }} · {{ assigneeText(person.status) }}
            </text>
            <text v-if="!node.assignees || node.assignees.length === 0" class="assignee pending">
              待分配
            </text>
          </view>
        </view>
      </view>

      <!-- 底部审批操作：只有当前待审人能看到 -->
      <view v-if="canReview" class="action-bar">
        <view class="btn-transfer" @click="openTransfer">转办</view>
        <view class="btn-reject" @click="openReview('2')">驳回</view>
        <view class="btn-primary btn-approve" @click="openReview('1')">同意</view>
      </view>

      <!-- 审批弹层 -->
      <view v-if="reviewVisible" class="mask" @click="closeReview">
        <view class="sheet" @click.stop>
          <view class="sheet-title">{{ reviewForm.result === '1' ? '同意审批' : '驳回申请' }}</view>
          <textarea
            v-model="reviewForm.opinion"
            class="sheet-input"
            :placeholder="reviewForm.result === '1' ? '审批意见（选填）' : '请填写驳回原因（必填）'"
            maxlength="200"
          />
          <view class="sheet-actions">
            <view class="btn-cancel" @click="closeReview">取消</view>
            <view
              class="btn-primary sheet-submit"
              :class="{ disabled: submitting }"
              @click="submitReview"
            >
              {{ submitting ? '提交中...' : '确认提交' }}
            </view>
          </view>
        </view>
      </view>
      <!-- 催办弹层 -->
      <view v-if="urgeVisible" class="mask" @click="urgeVisible = false">
        <view class="sheet" @click.stop>
          <view class="sheet-title">催办提醒</view>
          <textarea
            v-model="urgeText"
            class="sheet-input"
            placeholder="请输入催办内容，例如：请尽快审批，谢谢"
            maxlength="100"
          />
          <view class="sheet-actions">
            <view class="btn-cancel" @click="urgeVisible = false">取消</view>
            <view class="btn-primary sheet-submit" :class="{ disabled: operating }" @click="submitUrge">
              {{ operating ? '提交中...' : '发送催办' }}
            </view>
          </view>
        </view>
      </view>

      <!-- 转办弹层 -->
      <view v-if="transferVisible" class="mask" @click="transferVisible = false">
        <view class="sheet" @click.stop>
          <view class="sheet-title">转办给他人</view>
          <picker
            mode="selector"
            :range="transferUsers"
            range-key="name"
            :value="transferIndex"
            @change="onTransferUser"
          >
            <view class="sheet-picker">
              {{ transferUsers[transferIndex]?.name || '选择接收人' }}
            </view>
          </picker>
          <textarea
            v-model="transferRemark"
            class="sheet-input"
            placeholder="转办说明（选填）"
            maxlength="200"
          />
          <view class="sheet-actions">
            <view class="btn-cancel" @click="transferVisible = false">取消</view>
            <view class="btn-primary sheet-submit" :class="{ disabled: operating }" @click="submitTransfer">
              {{ operating ? '提交中...' : '确认转办' }}
            </view>
          </view>
        </view>
      </view>
    </template>
  </view>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { processDetailApi, processFlowApi, reviewApi, recallApi, urgeApi, transferApi } from '@/api/process'
import { workspaceUsersApi } from '@/api/system'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()

const processId = ref(null)
const loading = ref(true)
const detail = ref({})
const flowNodes = ref([])
const timeline = ref([])
const formList = ref([])

const reviewVisible = ref(false)
const submitting = ref(false)
const reviewForm = reactive({
  result: '1',
  opinion: ''
})

// 发起人操作 & 转办
const urgeVisible = ref(false)
const urgeText = ref('请尽快审批，谢谢')
const transferVisible = ref(false)
const transferUsers = ref([])
const transferIndex = ref(0)
const transferRemark = ref('')
const operating = ref(false)

const STATUS_MAP = {
  1: { text: '待审批', cls: 'tag-orange' },
  2: { text: '审批中', cls: 'tag-blue' },
  3: { text: '审批中', cls: 'tag-blue' },
  4: { text: '已驳回', cls: 'tag-red' },
  5: { text: '已完成', cls: 'tag-green' },
  22: { text: '已驳回', cls: 'tag-red' }
}

const statusInfo = computed(
  () => STATUS_MAP[detail.value.processStatus] || { text: '未知', cls: 'tag-gray' }
)

const currentStepName = computed(() => detail.value.currentStep || '')

/** 当前登录人是否为发起人 */
const isInitiator = computed(
  () => Number(detail.value.userId) === Number(userStore.userInfo?.userId)
)

/** 流程是否还在进行中（1 待审 / 2、3 审批中） */
const isRunning = computed(() => [1, 2, 3].includes(Number(detail.value.processStatus)))

/** 当前登录人是否有待审任务（会签/或签可能有多条任务，任一匹配即可） */
const canReview = computed(() => {
  const uid = Number(userStore.userInfo?.userId)
  if (!uid) return false
  return flowNodes.value.some((node) =>
    (node.assignees || []).some(
      (person) => Number(person.userId) === uid && person.status === 'PENDING'
    )
  )
})

function shortTime(time) {
  if (!time) return '-'
  return String(time).replace('T', ' ').slice(0, 16)
}

function modeText(mode) {
  return {
    SINGLE: '单人审批',
    ALL: '会签（需全部通过）',
    ANY: '或签（任一通过即可）',
    SEQUENTIAL: '依次审批'
  }[mode] || ''
}

function assigneeText(status) {
  return {
    PENDING: '待审',
    PASSED: '已通过',
    REJECTED: '已驳回',
    TRANSFERRED: '已转办',
    CANCELLED: '已作废'
  }[status] || status
}

function assigneeCls(status) {
  if (status === 'PASSED') return 'passed'
  if (status === 'REJECTED') return 'rejected'
  if (status === 'PENDING') return 'pending'
  return 'done'
}

/** 加载详情 + 审批链：审批链失败不影响详情展示 */
async function loadDetail() {
  loading.value = true
  try {
    const uid = userStore.userInfo?.userId
    const data = await processDetailApi(processId.value, uid)
    detail.value = data || {}
    formList.value = data?.formList || []
    timeline.value = data?.timeline || []
    if (data?.processName) {
      uni.setNavigationBarTitle({ title: data.processName })
    }
    try {
      flowNodes.value = (await processFlowApi(processId.value)) || []
    } catch (error) {
      flowNodes.value = []
    }
  } catch (error) {
    uni.showToast({ title: '详情加载失败', icon: 'none' })
  } finally {
    loading.value = false
  }
}

function openReview(result) {
  reviewForm.result = result
  reviewForm.opinion = ''
  reviewVisible.value = true
}

function closeReview() {
  reviewVisible.value = false
}

/**
 * 提交审批
 * result: '1' 同意 / '2' 驳回；驳回必须填意见。
 * 节点推进、下一审批人定位、状态回写全部由后端流程引擎完成，移动端不参与计算。
 */
async function submitReview() {
  if (submitting.value) return
  if (reviewForm.result === '2' && !reviewForm.opinion.trim()) {
    uni.showToast({ title: '驳回必须填写原因', icon: 'none' })
    return
  }

  submitting.value = true
  try {
    await reviewApi(processId.value, {
      result: reviewForm.result,
      opinion: reviewForm.opinion.trim()
    })
    reviewVisible.value = false
    uni.showToast({ title: '审批已提交', icon: 'success' })
    // 返回列表页，列表 onShow 会自动刷新
    setTimeout(() => {
      uni.navigateBack()
    }, 600)
  } catch (error) {
    console.warn('[审批提交失败]', error.message)
  } finally {
    submitting.value = false
  }
}

/** 打开催办弹层 */
function openUrge() {
  urgeText.value = '请尽快审批，谢谢'
  urgeVisible.value = true
}

/** 发送催办：仅发起人可用，后端会校验当前节点是否有待办 */
async function submitUrge() {
  if (operating.value) return
  const content = urgeText.value.trim()
  if (!content) {
    uni.showToast({ title: '请输入催办内容', icon: 'none' })
    return
  }
  operating.value = true
  try {
    await urgeApi(processId.value, content)
    urgeVisible.value = false
    uni.showToast({ title: '催办已发送', icon: 'success' })
  } catch (error) {
    console.warn('[催办失败]', error.message)
  } finally {
    operating.value = false
  }
}

/** 撤回申请：二次确认后终止流程 */
function doRecall() {
  uni.showModal({
    title: '撤回申请',
    content: '撤回后该流程将终止，确定要撤回吗？',
    confirmColor: '#dc2626',
    success: async (res) => {
      if (!res.confirm || operating.value) return
      operating.value = true
      try {
        await recallApi(processId.value, userStore.userInfo?.userId)
        uni.showToast({ title: '已撤回', icon: 'success' })
        setTimeout(() => uni.navigateBack(), 600)
      } catch (error) {
        console.warn('[撤回失败]', error.message)
      } finally {
        operating.value = false
      }
    }
  })
}

/** 打开转办弹层：拉取可转办的用户列表 */
async function openTransfer() {
  transferRemark.value = ''
  transferIndex.value = 0
  if (transferUsers.value.length === 0) {
    try {
      const list = (await workspaceUsersApi()) || []
      transferUsers.value = list.map((user) => ({
        id: user.id ?? user.userId,
        name: user.userName || user.name || user.userRealname || `用户${user.id ?? user.userId}`
      }))
    } catch (error) {
      transferUsers.value = []
    }
  }
  if (transferUsers.value.length === 0) {
    uni.showToast({ title: '暂无可转办人员', icon: 'none' })
    return
  }
  transferVisible.value = true
}

function onTransferUser(event) {
  transferIndex.value = Number(event.detail.value)
}

/** 提交转办：把当前审批任务交给他人，原任务标记为已转办 */
async function submitTransfer() {
  if (operating.value) return
  const target = transferUsers.value[transferIndex.value]
  if (!target || !target.id) {
    uni.showToast({ title: '请选择接收人', icon: 'none' })
    return
  }
  operating.value = true
  try {
    await transferApi(processId.value, target.id, transferRemark.value.trim())
    transferVisible.value = false
    uni.showToast({ title: '转办成功', icon: 'success' })
    loadDetail()
  } catch (error) {
    console.warn('[转办失败]', error.message)
  } finally {
    operating.value = false
  }
}

onLoad((options) => {
  processId.value = options?.processId
  if (!processId.value) {
    uni.showToast({ title: '缺少流程ID', icon: 'none' })
    return
  }
  loadDetail()
})
</script>

<style scoped>
.detail-page {
  min-height: 100vh;
  padding-top: 24rpx;
  padding-bottom: 180rpx;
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
  line-height: 1.4;
}

.head-meta {
  margin-top: 20rpx;
}

.meta {
  display: block;
  margin-top: 8rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.section-title {
  margin-bottom: 20rpx;
  font-size: 30rpx;
  font-weight: 600;
  color: #1f2937;
}

.empty-small {
  padding: 32rpx 0;
  text-align: center;
  font-size: 24rpx;
  color: #9aa3b2;
}

.form-row {
  display: flex;
  justify-content: space-between;
  padding: 18rpx 0;
  border-bottom: 1rpx solid #f2f4f9;
}

.form-row:last-child {
  border-bottom: none;
}

.form-label {
  width: 200rpx;
  flex-shrink: 0;
  font-size: 26rpx;
  color: #8a94a6;
}

.form-value {
  flex: 1;
  text-align: right;
  font-size: 26rpx;
  color: #1f2937;
  word-break: break-all;
}

/* 时间线 */
.timeline-item {
  display: flex;
}

.timeline-axis {
  width: 40rpx;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.dot {
  width: 18rpx;
  height: 18rpx;
  margin-top: 10rpx;
  border-radius: 50%;
  background: #d5dae5;
}

.dot.done {
  background: #16a34a;
}

.dot.current {
  background: #2f6bff;
  box-shadow: 0 0 0 6rpx rgba(47, 107, 255, 0.15);
}

.dot.rejected {
  background: #dc2626;
}

.line {
  flex: 1;
  width: 2rpx;
  margin: 8rpx 0;
  background: #eef1f7;
}

.timeline-body {
  flex: 1;
  padding-bottom: 28rpx;
}

.timeline-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.timeline-node {
  font-size: 28rpx;
  font-weight: 500;
  color: #1f2937;
}

.timeline-result {
  font-size: 22rpx;
  color: #8a94a6;
}

.timeline-result.done {
  color: #16a34a;
}

.timeline-result.current {
  color: #2f6bff;
}

.timeline-result.rejected {
  color: #dc2626;
}

.timeline-meta {
  margin-top: 6rpx;
  font-size: 22rpx;
  color: #9aa3b2;
}

.timeline-opinion {
  margin-top: 10rpx;
  padding: 14rpx 18rpx;
  background: #f7f9fd;
  border-radius: 12rpx;
  font-size: 24rpx;
  color: #4b5563;
  line-height: 1.6;
}

/* 审批链 */
.flow-row {
  padding: 16rpx 0;
  border-bottom: 1rpx solid #f2f4f9;
}

.flow-row:last-child {
  border-bottom: none;
}

.flow-node {
  display: flex;
  align-items: center;
}

.flow-name {
  font-size: 27rpx;
  color: #1f2937;
  font-weight: 500;
}

.flow-mode {
  margin-left: 12rpx;
  font-size: 22rpx;
  color: #9aa3b2;
}

.flow-assignees {
  margin-top: 10rpx;
  display: flex;
  flex-wrap: wrap;
}

.assignee {
  margin: 0 12rpx 8rpx 0;
  padding: 4rpx 14rpx;
  border-radius: 999rpx;
  font-size: 22rpx;
  background: #f1f3f9;
  color: #6b7280;
}

.assignee.pending {
  background: #fff4e5;
  color: #d97706;
}

.assignee.passed {
  background: #e7f7ee;
  color: #16a34a;
}

.assignee.rejected {
  background: #feecec;
  color: #dc2626;
}

/* 底部操作栏 */
.action-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  padding: 20rpx 24rpx calc(20rpx + env(safe-area-inset-bottom));
  background: #ffffff;
  box-shadow: 0 -6rpx 20rpx rgba(31, 41, 55, 0.06);
}

.btn-reject {
  width: 220rpx;
  height: 88rpx;
  line-height: 88rpx;
  margin-right: 20rpx;
  text-align: center;
  border-radius: 44rpx;
  border: 2rpx solid #f0b4b4;
  color: #dc2626;
  font-size: 30rpx;
}

.btn-reject:active {
  background: #fff5f5;
}

.btn-approve {
  flex: 1;
}

/* 审批弹层 */
.mask {
  position: fixed;
  left: 0;
  right: 0;
  top: 0;
  bottom: 0;
  z-index: 100;
  display: flex;
  align-items: flex-end;
  background: rgba(15, 23, 42, 0.45);
}

.sheet {
  width: 100%;
  padding: 36rpx 32rpx calc(32rpx + env(safe-area-inset-bottom));
  background: #ffffff;
  border-top-left-radius: 32rpx;
  border-top-right-radius: 32rpx;
}

.sheet-title {
  font-size: 32rpx;
  font-weight: 600;
  text-align: center;
  color: #1f2937;
}

.sheet-input {
  width: 100%;
  height: 200rpx;
  margin-top: 28rpx;
  padding: 20rpx;
  background: #f4f6fb;
  border-radius: 16rpx;
  font-size: 26rpx;
  color: #1f2937;
}

.sheet-actions {
  margin-top: 28rpx;
  display: flex;
  align-items: center;
}

.btn-cancel {
  width: 200rpx;
  height: 88rpx;
  line-height: 88rpx;
  margin-right: 20rpx;
  text-align: center;
  border-radius: 44rpx;
  background: #f1f3f9;
  color: #6b7280;
  font-size: 30rpx;
}

.sheet-submit {
  flex: 1;
}

/* 发起人操作 */
.op-row {
  display: flex;
}

.op-btn {
  flex: 1;
  height: 80rpx;
  line-height: 80rpx;
  text-align: center;
  border-radius: 40rpx;
  background: #f1f5ff;
  color: #2f6bff;
  font-size: 28rpx;
}

.op-btn + .op-btn {
  margin-left: 20rpx;
}

.op-btn.danger {
  background: #fff5f5;
  color: #dc2626;
}

/* 转办按钮 */
.btn-transfer {
  width: 150rpx;
  height: 88rpx;
  line-height: 88rpx;
  margin-right: 16rpx;
  text-align: center;
  border-radius: 44rpx;
  background: #f1f3f9;
  color: #4b5563;
  font-size: 28rpx;
}

/* 转办人员选择 */
.sheet-picker {
  height: 88rpx;
  line-height: 88rpx;
  margin-top: 24rpx;
  padding: 0 24rpx;
  background: #f4f6fb;
  border-radius: 16rpx;
  font-size: 28rpx;
  color: #1f2937;
}
</style>
