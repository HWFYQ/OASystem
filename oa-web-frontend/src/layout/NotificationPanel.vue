<template>
  <div class="np-panel">
    <el-tabs v-model="activeTab" @tab-change="loadActive">
      <!-- 待我审批 -->
      <el-tab-pane name="todo">
        <template #label>
          <span>待审批</span>
          <span v-if="notifStore.todoCount" class="np-tab-count danger">{{ notifStore.todoCount }}</span>
        </template>
        <div v-if="todoLoading" class="np-loading">加载中...</div>
        <template v-else-if="todoList.length">
          <div v-for="item in todoList" :key="item.processId" class="np-item" @click="goPage('/process/myTodo')">
            <div class="np-item-main">
              <div class="np-item-title">
                {{ item.processName }}
                <span v-if="item.urgeCount > 0" class="np-urge-badge">催办 {{ item.urgeCount }} 次</span>
              </div>
              <div class="np-item-sub">{{ item.applicant }} · {{ item.applyTime }}</div>
            </div>
            <el-button size="small" type="primary" plain @click.stop="goPage('/process/myTodo')">去审批</el-button>
          </div>
        </template>
        <el-empty v-else description="暂无待审批流程" :image-size="56" />
      </el-tab-pane>

      <!-- 通知 -->
      <el-tab-pane name="notice">
        <template #label>
          <span>通知</span>
          <span v-if="notifStore.noticeUnread" class="np-tab-count primary">{{ notifStore.noticeUnread }}</span>
        </template>
        <div v-if="noticeLoading" class="np-loading">加载中...</div>
        <template v-else-if="noticeList.length">
          <div v-for="item in noticeList" :key="item.noticeId" class="np-item" @click="openNotice(item)">
            <div class="np-item-main">
              <div class="np-item-title">
                <span class="np-dot" :class="item.isRead ? 'read' : 'unread'"></span>
                {{ item.noticeTitle }}
                <span v-if="item.noticeType === 'URGE'" class="np-urge-badge">催办</span>
              </div>
              <div class="np-item-sub">{{ item.publisher }} · {{ item.noticeTime }}</div>
            </div>
          </div>
        </template>
        <el-empty v-else description="暂无通知" :image-size="56" />
      </el-tab-pane>

      <!-- 邮件 -->
      <el-tab-pane name="mail">
        <template #label>
          <span>邮件</span>
          <span v-if="notifStore.mailUnread" class="np-tab-count warning">{{ notifStore.mailUnread }}</span>
        </template>
        <div v-if="mailLoading" class="np-loading">加载中...</div>
        <template v-else-if="mailList.length">
          <div v-for="item in mailList" :key="item.id" class="np-item" @click="goPage('/mail/inbox')">
            <div class="np-item-main">
              <div class="np-item-title">
                <span class="np-dot" :class="item.hasRead ? 'read' : 'unread'"></span>
                {{ item.subject }}
              </div>
              <div class="np-item-sub">{{ item.senderName }} · {{ item.sendTime }}</div>
            </div>
          </div>
        </template>
        <el-empty v-else description="暂无邮件" :image-size="56" />
      </el-tab-pane>
      <el-tab-pane v-if="userStore.hasPermission('ai:chat')" name="ai">
        <template #label><span>AI任务</span><span v-if="notifStore.aiUnread" class="np-tab-count primary">{{ notifStore.aiUnread }}</span></template>
        <div v-if="aiLoading" class="np-loading">加载中...</div>
        <el-alert v-else-if="aiError" :title="aiError" type="error" :closable="false" />
        <template v-else-if="aiList.length">
          <div class="np-ai-actions"><el-button link type="primary" @click="readAllAi">全部已读</el-button></div>
          <div v-for="item in aiList" :key="item.notificationId" class="np-item" role="button" tabindex="0" @click="openAi(item)" @keydown.enter.prevent="openAi(item)" @keydown.space.prevent="openAi(item)">
            <div class="np-item-main">
              <div class="np-item-title"><span class="np-dot" :class="item.readFlag ? 'read' : 'unread'"></span>{{ item.title }}</div>
              <div class="np-item-sub">{{ item.status === 'SUCCESS' ? '任务已完成' : '任务执行失败，请查看记录' }} · {{ String(item.createTime || '').replace('T', ' ').slice(0, 16) }}</div>
            </div>
          </div>
          <el-pagination v-if="aiTotal > 20" v-model:current-page="aiPage" class="np-ai-pages" small layout="prev, pager, next" :page-size="20" :pager-count="5" :total="aiTotal" @current-change="loadAi" />
        </template>
        <el-empty v-else description="暂无AI任务通知" :image-size="56" />
      </el-tab-pane>

      <!-- 异常扫描：原 /ai/anomalies 页面并入通知中心 -->
      <el-tab-pane v-if="userStore.hasPermission('ai:chat')" name="anomaly">
        <template #label><span>异常</span><span v-if="anomalyList.length" class="np-tab-count danger">{{ anomalyList.length }}</span></template>
        <div v-if="anomalyLoading" class="np-loading">正在扫描...</div>
        <el-alert v-else-if="anomalyError" :title="anomalyError" type="error" :closable="false" />
        <template v-else-if="anomalyList.length">
          <div class="np-anomaly-actions">
            <span>规则扫出 {{ anomalyList.length }} 条异常</span>
            <el-button link type="primary" size="small" @click="loadAnomaly">重新扫描</el-button>
          </div>
          <div class="np-anomaly-scroll">
            <div
              v-for="(item, index) in anomalyList"
              :key="item.type + item.refId + index"
              class="np-anomaly-item"
              :class="item.level"
              @click="goAnomaly(item)"
            >
              <div class="np-anomaly-head">
                <span class="np-level-tag">{{ item.levelLabel }}</span>
                <b>{{ item.type }}</b>
              </div>
              <div class="np-anomaly-detail">{{ item.detail }}</div>
              <div v-if="item.suggestion" class="np-anomaly-tip">建议：{{ item.suggestion }}</div>
            </div>
          </div>
        </template>
        <el-empty v-else description="没有发现异常" :image-size="56" />
      </el-tab-pane>
    </el-tabs>

    <div class="np-footer" @click="goAll">查看全部</div>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import { processMyTodoApi } from '@/api/process'
import { noticePageApi } from '@/api/notice'
import { mailPageApi } from '@/api/mail'
import {
  aiTaskNotificationsApi, aiReadTaskNotificationApi, aiReadAllTaskNotificationsApi, aiTriggerDetailApi,
  aiAnomalyApi
} from '@/api/ai'
import { ElMessageBox } from 'element-plus'

const emit = defineEmits(['close', 'refresh'])

const router = useRouter()
const userStore = useUserStore()
const notifStore = useNotificationStore()

const activeTab = ref('todo')

const todoList = ref([])
const todoLoading = ref(false)
const noticeList = ref([])
const noticeLoading = ref(false)
const mailList = ref([])
const mailLoading = ref(false)
const aiList = ref([])
const aiLoading = ref(false)
const aiError = ref('')
const aiPage = ref(1)
const aiTotal = ref(0)
const anomalyList = ref([])
const anomalyLoading = ref(false)
const anomalyError = ref('')

const uid = () => userStore.userInfo?.userId

/** 异常条目按来源跳到对应业务列表：异常扫描接口只给 refType，不给详情路由 */
const ANOMALY_ROUTES = {
  process: '/process/myTodo',
  task: '/task/received',
  expense: '/process/myStarted',
  attendance: '/attendance/index'
}

function goAnomaly(item) {
  goPage(ANOMALY_ROUTES[item.refType] || '/dashboard')
}

/** 通知点击：催办等系统消息直接跳业务页（流程详情），普通公告去通知列表 */
function openNotice(item) {
  if (item.jumpRoute) goPage(item.jumpRoute)
  else goPage('/notice/list')
}

async function loadTodo() {
  todoLoading.value = true
  try {
    const res = await processMyTodoApi({ current: 1, size: 5 })
    const rows = Array.isArray(res?.records) ? res.records : (Array.isArray(res) ? res : [])
    todoList.value = rows.map(r => ({
      processId: r.processId ?? r.process_id ?? r.id,
      processName: r.processName ?? r.process_name ?? r.name ?? '流程申请',
      applicant: r.applicant ?? r.applyUserName ?? r.userName ?? '',
      applyTime: r.applyTime ?? r.apply_time ?? r.createTime ?? ''
    }))
  } catch (_) {
    todoList.value = []
  } finally {
    todoLoading.value = false
  }
}

async function loadNotice() {
  noticeLoading.value = true
  try {
    const res = await noticePageApi({ current: 1, size: 5, userId: uid(), plainTimeSort: true })
    const rows = Array.isArray(res?.records) ? res.records : (Array.isArray(res) ? res : [])
    noticeList.value = rows.map(r => ({
      noticeId: r.noticeId ?? r.notice_id ?? r.id,
      noticeTitle: r.noticeTitle ?? r.notice_title ?? r.title ?? '通知',
      publisher: r.publisher ?? r.noticePublisher ?? r.notice_publisher ?? '',
      noticeTime: r.noticeTime ?? r.notice_time ?? r.createTime ?? '',
      isRead: !!(r.isRead ?? r.is_read ?? r.read),
      noticeType: r.noticeType ?? '',
      jumpRoute: r.jumpRoute ?? ''
    }))
  } catch (_) {
    noticeList.value = []
  } finally {
    noticeLoading.value = false
  }
}

async function loadMail() {
  mailLoading.value = true
  try {
    const res = await mailPageApi({ current: 1, size: 5, userId: uid() })
    const rows = Array.isArray(res?.records) ? res.records : (Array.isArray(res) ? res : [])
    mailList.value = rows.map(r => ({
      id: r.id ?? r.inMailId ?? r.pkId ?? r.contentId,
      subject: r.subject ?? r.inMailTitle ?? r.in_mail_title ?? r.title ?? '(无主题)',
      senderName: r.senderName ?? r.inMailPushUserName ?? '',
      sendTime: r.sendTime ?? r.inMailCreateTime ?? r.createTime ?? '',
      hasRead: !!(r.hasRead ?? r.read ?? r.isRead)
    }))
  } catch (_) {
    mailList.value = []
  } finally {
    mailLoading.value = false
  }
}

function loadActive(name = activeTab.value) {
  if (name === 'todo') loadTodo()
  else if (name === 'notice') loadNotice()
  else if (name === 'mail') loadMail()
  else if (name === 'ai') loadAi()
  else if (name === 'anomaly') loadAnomaly()
  // 切换 tab 后同步刷新总角标，避免处理完消息回到页面还要等轮询
  emit('refresh')
}

async function loadAnomaly() {
  anomalyLoading.value = true
  anomalyError.value = ''
  try {
    const data = await aiAnomalyApi()
    anomalyList.value = data?.items || []
  } catch (error) {
    anomalyList.value = []
    anomalyError.value = error?.message || '异常扫描失败，请稍后重试'
  } finally {
    anomalyLoading.value = false
  }
}
async function loadAi() {
  aiLoading.value = true
  aiError.value = ''
  try {
    const result = await aiTaskNotificationsApi(aiPage.value)
    aiList.value = result.items || []
    aiTotal.value = Number(result.total) || 0
    notifStore.aiUnread = Number(result.unread) || 0
  } catch (error) { aiError.value = error.message || 'AI任务通知加载失败' }
  finally { aiLoading.value = false }
}
async function readAllAi() {
  await aiReadAllTaskNotificationsApi()
  await loadAi()
}
async function openAi(item) {
  await aiReadTaskNotificationApi(item.notificationId)
  notifStore.aiUnread = Math.max(0, notifStore.aiUnread - (item.readFlag ? 0 : 1))
  item.readFlag = true
  // taskId=0 是事件触发分析通知（如 BLOCK 预警 AI 分析），runId 为负的 triggerId：直接弹详情
  if (!item.taskId) {
    try {
      const detail = await aiTriggerDetailApi(Math.abs(Number(item.runId)))
      const result = typeof detail.result === 'string' ? JSON.parse(detail.result || '{}') : (detail.result || {})
      const statusLabel = detail.status === 'DONE' ? '' : (detail.status === 'FAILED' ? '（分析失败）' : '（分析中）')
      await ElMessageBox.alert(result.answer || result.error || '暂无分析内容', `${detail.title}${statusLabel}`, {
        confirmButtonText: '知道了', customStyle: { maxWidth: '560px' }
      })
    } catch (_) { /* 详情拿不到就静默 */ }
    return
  }
  goPage({ path: '/ai/assistant', query: { taskId: String(item.taskId), notification: String(item.notificationId) } })
}

// 面板打开时由 HeaderBar 调用：刷新当前 tab 列表 + 计数
function reload() {
  loadActive()
}

defineExpose({ reload })

function goPage(path) {
  emit('close')
  if (path) router.push(path).catch(() => {})
}

function goAll() {
  const map = {
    todo: '/process/myTodo',
    notice: '/notice/list',
    mail: '/mail/inbox',
    ai: { path: '/ai/assistant', query: { view: 'tasks' } },
    // 异常没有独立页面，底部按钮直接留在当前面板即可
    anomaly: null
  }
  goPage(map[activeTab.value])
}
</script>

<style scoped lang="scss">
.np-panel {
  :deep(.el-tabs__header) { margin-bottom: 4px; }
  /* 标签超出面板宽度时，Element 会在 nav-wrap 两侧渲染滚动箭头。
     默认箭头定位在 -15px，会被面板裁掉导致点不到；这里给左右各留 24px，
     并把箭头的层级/点击区域放大，让「异常」这类靠后的 Tab 能滚出来。 */
  :deep(.el-tabs__nav-wrap.is-scrollable) { padding: 0 24px; box-sizing: border-box; }
  :deep(.el-tabs__nav-scroll) { padding: 0 2px; }
  :deep(.el-tabs__nav-prev),
  :deep(.el-tabs__nav-next) {
    width: 24px; z-index: 3;
    background: var(--oa-surface, #fff);
  }
  :deep(.el-tabs__nav-prev) { left: 0; }
  :deep(.el-tabs__nav-next) { right: 0; }
  :deep(.el-tabs__item) {
    height: 38px; line-height: 38px;
    padding: 0 10px;
    color: var(--oa-muted, #909399);
    &.is-active { color: var(--oa-primary, #409eff); }
  }
}
.np-tab-count {
  display: inline-block;
  min-width: 16px;
  padding: 0 5px;
  margin-left: 4px;
  border-radius: 8px;
  font-size: 11px;
  line-height: 16px;
  text-align: center;
  color: #fff;
  &.danger  { background: #f56c6c; }
  &.primary { background: #409eff; }
  &.warning { background: #e6a23c; }
}
.np-loading {
  padding: 30px 0;
  text-align: center;
  color: var(--oa-muted, #909399);
  font-size: 13px;
}
.np-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 8px;
  border-radius: 7px;
  cursor: pointer;
  transition: background .15s;
  &:hover { background: var(--oa-hover, #f3f7ff); }
  .np-item-main { flex: 1; min-width: 0; }
  .np-item-title {
    font-size: 14px;
    color: var(--oa-text, #303133);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .np-item-sub {
    margin-top: 3px;
    font-size: 12px;
    color: var(--oa-muted, #909399);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}
.np-dot {
  display: inline-block;
  width: 7px;
  height: 7px;
  margin-right: 6px;
  border-radius: 50%;
  vertical-align: 2px;
  &.unread { background: #f56c6c; }
  &.read   { background: var(--oa-muted, #d3dae3); }
}
.np-urge-badge {
  display: inline-block;
  margin-left: 6px;
  padding: 0 5px;
  border-radius: 3px;
  background: rgb(245 108 108 / .14);
  color: #f56c6c;
  font-size: 10px;
  line-height: 16px;
  vertical-align: 1px;
}
.np-footer {
  padding: 10px 0 4px;
  border-top: 1px solid var(--oa-border, #eef2f8);
  margin-top: 6px;
  text-align: center;
  font-size: 13px;
  color: var(--oa-primary, #409eff);
  cursor: pointer;
  &:hover { opacity: .8; }
}
.np-ai-actions { display: flex; justify-content: flex-end; padding: 4px 8px; }
.np-ai-pages { justify-content: center; margin: 8px 0; }
.np-anomaly-actions {
  display: flex; align-items: center; justify-content: space-between;
  padding: 2px 8px 6px; font-size: 12px; color: var(--oa-muted, #909399);
}
/* 异常列表最多露出约 5 条，其余在面板内滚动，避免把铃铛面板撑得过长 */
.np-anomaly-scroll {
  max-height: 400px;
  overflow-y: auto;
  padding-right: 4px;
  scrollbar-width: thin;
  scrollbar-color: var(--oa-muted, #909399) transparent;
  &::-webkit-scrollbar { width: 6px; }
  &::-webkit-scrollbar-thumb { background: var(--oa-muted, #909399); border-radius: 3px; }
}
.np-anomaly-item {
  padding: 9px 10px; margin-bottom: 6px; border: 1px solid var(--oa-border, #eef2f8);
  border-radius: 6px; cursor: pointer; transition: background .15s;
  &:hover { background: var(--oa-hover, #f3f7ff); }
  &:last-child { margin-bottom: 0; }
}
.np-anomaly-head {
  display: flex; align-items: center; gap: 6px;
  b { font-size: 13px; color: var(--oa-text, #303133); }
}
.np-level-tag {
  padding: 0 6px; border-radius: 3px; font-size: 11px;
  background: var(--oa-primary-soft, #eaf2ff); color: var(--oa-primary, #409eff);
}
.np-anomaly-detail { margin-top: 4px; font-size: 12px; color: var(--oa-text, #606266); line-height: 1.5; }
.np-anomaly-tip { margin-top: 3px; font-size: 11px; color: var(--oa-muted, #909399); }
</style>
