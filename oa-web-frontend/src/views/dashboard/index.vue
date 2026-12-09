<!--
  演示开场画面：登录后系统首页（路由 /dashboard，见 src/router/index.js）
  工作台展示欢迎区、快捷入口与统计小组件，数据均由后端接口返回，前端只做渲染。
-->
<template>
  <div class="dashboard-workbench">
    <section class="q-welcome">
      <div class="welcome-copy">
        <p class="eyebrow">OA WORKSPACE</p>
        <h1>{{ greeting }}，{{ displayName }}</h1>
        <p class="welcome-desc">今天是 {{ now }}，工作动态与待办事项已为你汇总。</p>
        <div class="welcome-meta">
          <span><el-icon><Calendar /></el-icon> {{ weekday }}</span>
          <span><el-icon><DataAnalysis /></el-icon> 数据实时更新</span>
        </div>
      </div>
      <div class="welcome-art" aria-hidden="true">
        <div class="orb orb-one"></div><div class="orb orb-two"></div>
        <div class="orbit orbit-one"></div><div class="orbit orbit-two"></div>
        <div class="art-card card-top"><el-icon><TrendCharts /></el-icon></div>
        <div class="art-card card-bottom"><el-icon><UserFilled /></el-icon></div>
        <div class="art-center"><el-icon><OfficeBuilding /></el-icon></div>
      </div>
    </section>

    <section class="metric-grid" aria-label="业务统计">
      <article v-for="(card, index) in cards" :key="card.key" class="q-stat" :class="`metric-card--${card.key}`" :style="{ '--i': index, '--tone': card.color }">
        <div class="metric-info">
          <div class="metric-icon" :class="card.tone"><el-icon><component :is="card.icon" /></el-icon></div>
          <div class="metric-content"><span>{{ card.title }}</span><strong><CountUpValue :value="card.num" /></strong><small>{{ card.note }}</small></div>
        </div>
        <div class="metric-chart">
          <MiniWaveOrb v-if="card.key === 'onDuty'" :ratio="card.data.ratio" :value="card.num" :color="card.color" />
          <MiniCalendarDots v-else-if="card.key === 'attend'" :cells="card.data.cells || []" :color="card.color" />
          <MiniGaugeRing v-else-if="card.key === 'todo'" :ratio="card.data.ratio" :color="card.color" />
          <MiniPulseBars v-else :ratios="card.data.ratios || []" :color="card.color" :active="card.num > 0" />
        </div>
      </article>
    </section>

    <section class="q-panel quick-section">
      <div class="section-heading"><div><p class="section-kicker">COMMON ACTIONS</p><h2>快捷入口</h2></div><span>常用操作</span></div>
      <div class="quick-grid">
        <button v-for="q in quickList" :key="q.route" class="quick-item" type="button" @click="go(q.route)">
          <span class="quick-icon" :style="{ color: q.color, backgroundColor: q.background }"><el-icon><component :is="q.icon" /></el-icon></span><span>{{ q.label }}</span>
        </button>
      </div>
    </section>

    <section class="analytics-grid">
      <article class="q-panel q-trend">
        <div class="section-heading"><div><p class="section-kicker">ATTENDANCE</p><h2>本月考勤趋势</h2></div><span class="chart-caption">按日统计</span></div>
        <v-chart class="trend-chart" :option="attendOption" autoresize />
      </article>
      <article class="q-panel q-structure">
        <div class="section-heading"><div><p class="section-kicker">OVERVIEW</p><h2>考勤结构</h2></div><span class="chart-caption">本月累计</span></div>
        <v-chart class="structure-chart" :option="attendancePieOption" autoresize />
      </article>
    </section>

    <section class="activity-grid">
      <article class="q-panel q-list">
        <el-tabs v-model="activityTab" class="activity-tabs">
          <el-tab-pane label="待办任务" name="tasks">
            <div class="section-heading"><div><p class="section-kicker">MY TASKS</p><h2>待办任务</h2></div><button class="text-action" type="button" @click="go('/task/receive')">全部任务<el-icon><ArrowRight /></el-icon></button></div>
            <div v-if="taskList.length" class="compact-list">
              <button v-for="task in taskList" :key="task.taskId ?? task.id ?? task.taskTitle" class="list-row" type="button" @click="go('/task/receive')">
                <span class="row-mark task-mark"><el-icon><List /></el-icon></span><span class="row-main"><b>{{ task.taskTitle }}</b><small>截止 {{ formatTime(task.taskEndTime) }}</small></span><el-icon class="row-arrow"><ArrowRight /></el-icon>
              </button>
            </div>
            <el-empty v-else description="暂无待办任务" :image-size="72" />
          </el-tab-pane>

          <el-tab-pane v-if="userStore.hasPermission('ai:summary:weekly')" name="weekly">
            <template #label>
              <span class="weekly-tab-label"><el-icon><MagicStick /></el-icon>工作周报</span>
            </template>
            <div class="section-heading">
              <div><p class="section-kicker">AI WEEKLY</p><h2>工作周报</h2></div>
              <span class="chart-caption">取自真实业务数据</span>
            </div>
            <div class="weekly-toolbar">
              <el-radio-group v-model="weeklyPeriod" size="small" @change="loadWeeklySummary">
                <el-radio-button v-for="item in weeklyPeriods" :key="item.periodCode" :value="item.periodCode">{{ item.label }}</el-radio-button>
              </el-radio-group>
              <el-button type="primary" size="small" :loading="weeklyGenerating" @click="generateWeekly">{{ weeklyContent ? '重新生成' : '生成周报' }}</el-button>
              <el-button size="small" :disabled="!weeklyContent" :loading="weeklyExporting" @click="exportWeekly">导出 Word</el-button>
            </div>
            <p v-if="weeklyStats?.range" class="weekly-range">{{ weeklyStats.range }} · 数据实时汇总</p>
            <div v-if="weeklyStats && weeklyCards.length" class="weekly-stats">
              <span v-for="card in weeklyCards" :key="card.key" class="weekly-stat"><b>{{ card.value }}</b>{{ card.label }}</span>
            </div>
            <pre v-if="weeklyContent" class="weekly-paper">{{ weeklyContent }}</pre>
            <p v-else class="weekly-empty">选择周期后点「生成周报」，系统从考勤、任务、审批、会议数据自动汇总正文。</p>
          </el-tab-pane>
        </el-tabs>
      </article>
      <article class="q-panel q-list">
        <div class="section-heading"><div><p class="section-kicker">NOTICES</p><h2>最新通知</h2></div><button class="text-action" type="button" @click="go('/notice/list')">查看全部<el-icon><ArrowRight /></el-icon></button></div>
        <div v-if="noticeList.length" class="compact-list">
          <button v-for="notice in noticeList" :key="notice.noticeId ?? notice.contentId ?? notice.id ?? notice.noticeTitle" class="list-row" type="button" @click="go('/notice/list')">
            <span class="row-mark notice-mark"><el-icon><Bell /></el-icon></span><span class="row-main"><b>{{ notice.noticeTitle }}</b><small>{{ formatTime(notice.noticeTime) }}</small></span><el-icon class="row-arrow"><ArrowRight /></el-icon>
          </button>
        </div>
        <el-empty v-else description="暂无最新通知" :image-size="72" />
      </article>
    </section>

    <!-- AI 智能工作台：四项办公创新集中展示（不新建页面） -->
    <section v-if="userStore.hasPermission('ai:chat')" class="q-panel ai-workbench">
      <div class="section-heading">
        <div><p class="section-kicker">AI AGENT</p><h2>智能工作台</h2></div>
        <span class="chart-caption">从 ChatBot 到 Agent：主动发现 · 经验复用 · 全程可回放</span>
      </div>
      <el-tabs v-model="aiTab">
        <!-- 统一工作编排 -->
        <el-tab-pane name="today">
          <template #label><span class="ai-tab-label"><el-icon><Calendar /></el-icon>今天该做什么</span></template>
          <div class="wb-toolbar">
            <el-button size="small" type="primary" :loading="planLoading" @click="loadTodayPlan(true)">AI 重新编排</el-button>
            <span class="wb-hint">{{ planSummary }}</span>
          </div>
          <div v-if="planItems.length" class="plan-list">
            <button v-for="(item, index) in planItems" :key="index" class="plan-row" type="button" @click="openPlanItem(item)">
              <span class="plan-priority" :class="item.priority">{{ priorityLabel(item.priority) }}</span>
              <span class="plan-source">{{ item.source }}</span>
              <span class="plan-title">{{ item.title }}</span>
              <span class="plan-advice">{{ item.advice }}</span>
            </button>
          </div>
          <el-empty v-else-if="!planLoading" description="暂无待编排事项" :image-size="60" />
        </el-tab-pane>

        <!-- 事件触发主动任务 -->
        <el-tab-pane name="proactive">
          <template #label><span class="ai-tab-label"><el-icon><Bell /></el-icon>主动任务</span></template>
          <div class="wb-toolbar">
            <el-button size="small" type="primary" :loading="proactiveLoading" @click="scanProactive">扫描我名下事件</el-button>
            <span class="wb-hint">AI 主动发现超时审批与研发风险，生成处理意见（不自动写业务数据）</span>
          </div>
          <div v-if="proactiveItems.length" class="plan-list">
            <div v-for="(item, index) in proactiveItems" :key="index" class="plan-row static">
              <span class="plan-source">{{ item.triggerType || item.trigger_type }}</span>
              <span class="plan-title">{{ item.title || item.description || item.summary }}</span>
              <span class="plan-priority" :class="item.status === 'DONE' ? 'low' : 'medium'">{{ item.status || 'PENDING' }}</span>
              <el-button v-if="item.status === 'DONE'" size="small" type="primary" plain @click="handleProactive(item)">一键处理</el-button>
            </div>
          </div>
          <el-empty v-else-if="!proactiveLoading" description="暂无主动分析事件" :image-size="60" />
        </el-tab-pane>

        <!-- 经验快路径 -->
        <el-tab-pane name="playbook">
          <template #label><span class="ai-tab-label"><el-icon><MagicStick /></el-icon>经验库</span></template>
          <div class="wb-toolbar">
            <el-button size="small" :loading="ingesting" @click="ingestDecisions">回灌审批案例</el-button>
            <span class="wb-hint">Agent 成功执行后自动沉淀"意图 → 工具序列"；审批结论可回灌知识库供 RAG 命中</span>
          </div>
          <div v-if="playbookItems.length" class="plan-list">
            <div v-for="item in playbookItems" :key="item.intentKey" class="plan-row static">
              <span class="plan-source">命中 {{ item.hitCount }}</span>
              <span class="plan-title">{{ item.sample || item.intentKey }}</span>
              <span class="plan-advice">{{ (item.toolSequence || []).map(s => s.tool).join(' → ') }}</span>
            </div>
          </div>
          <el-empty v-else-if="!playbookLoading" description="还没有沉淀经验，多用几次 Agent 任务试试" :image-size="60" />
        </el-tab-pane>

        <!-- 执行 Trace 回放 -->
        <el-tab-pane name="trace">
          <template #label><span class="ai-tab-label"><el-icon><VideoCamera /></el-icon>执行回放</span></template>
          <div class="wb-toolbar">
            <span class="wb-hint">每次执行的模型、工具调用、人工确认、产物串成时间轴，点开像看操作录像</span>
          </div>
          <div v-if="traceItems.length" class="plan-list">
            <button v-for="item in traceItems" :key="item.executionId" class="plan-row" type="button" @click="openTrace(item.executionId)">
              <span class="plan-source">{{ item.mode }}</span>
              <span class="plan-title">{{ item.input }}</span>
              <span class="plan-advice">{{ item.traceCount }} 个节点 · {{ formatTime(item.createTime) }}</span>
            </button>
          </div>
          <el-empty v-else-if="!traceLoading" description="暂无可回放的执行记录" :image-size="60" />
        </el-tab-pane>
      </el-tabs>

      <el-dialog v-model="traceVisible" title="执行回放 · 时间轴" width="620px">
        <el-timeline v-if="traceDetail.length">
          <el-timeline-item v-for="node in traceDetail" :key="node.seq" :timestamp="node.createTime || '第 ' + node.seq + ' 步'" placement="top">
            <p class="trace-phase">{{ node.phase }} · {{ node.title }}</p>
            <pre v-if="node.detailObj && Object.keys(node.detailObj).length" class="trace-detail">{{ JSON.stringify(node.detailObj, null, 2) }}</pre>
          </el-timeline-item>
        </el-timeline>
        <el-empty v-else description="该执行暂无 Trace 记录" :image-size="60" />
      </el-dialog>
    </section>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import VChart from 'vue-echarts'
import { useUserStore } from '@/stores/user'
import { useSystemSettingsStore } from '@/stores/settings'
import { homeChartTheme } from '@/styles/chartTheme'
import { workspaceOverviewApi } from '@/api/system'
import { monthAttendsApi } from '@/api/attendance'
import { noticePageApi } from '@/api/notice'
import { taskMyReceivedApi } from '@/api/task'
import {
  aiWorkPeriodsApi, aiWorkSummaryApi, aiWorkSummaryGenerateApi,
  aiWorkSummaryDocxApi, aiArtifactDownloadApi,
  aiTodayPlanApi, aiProactiveScanApi, aiProactiveListApi,
  aiPlaybookListApi, aiExecutionTracesApi, aiExecutionTraceApi, aiDecisionIngestApi
} from '@/api/ai'
import { downloadArtifact } from '@/views/ai/execution'
import MiniWaveOrb from './components/MiniWaveOrb.vue'
import MiniCalendarDots from './components/MiniCalendarDots.vue'
import MiniGaugeRing from './components/MiniGaugeRing.vue'
import MiniPulseBars from './components/MiniPulseBars.vue'
import CountUpValue from '@/components/CountUpValue.vue'

use([CanvasRenderer, BarChart, PieChart, GridComponent, LegendComponent, TooltipComponent])

// 系统开启"减弱动态效果"时，ECharts 的揭示动画一并关闭
const reduceMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false

const router = useRouter()
const userStore = useUserStore()
const settingsStore = useSystemSettingsStore()
const chartPalette = computed(() => settingsStore.theme === 'light' ? null : homeChartTheme(settingsStore.theme))
const uid = computed(() => userStore.userInfo?.userId)
const displayName = computed(() => userStore.userInfo?.userRealname || userStore.userInfo?.userName || '同事')
const todayRaw = new Date()
const now = computed(() => `${todayRaw.getFullYear()}年${String(todayRaw.getMonth() + 1).padStart(2, '0')}月${String(todayRaw.getDate()).padStart(2, '0')}日`)
const weekday = computed(() => `星期${['日', '一', '二', '三', '四', '五', '六'][todayRaw.getDay()]}`)
const greeting = computed(() => todayRaw.getHours() < 12 ? '上午好' : todayRaw.getHours() < 18 ? '下午好' : '晚上好')
const today = `${todayRaw.getFullYear()}-${String(todayRaw.getMonth() + 1).padStart(2, '0')}-${String(todayRaw.getDate()).padStart(2, '0')}`
const year = todayRaw.getFullYear()
const month = todayRaw.getMonth() + 1
const daysInMonth = new Date(year, month, 0).getDate()

// 四张统计卡的数值与迷你图序列全部来自后端 /workspace/overview，前端只负责渲染
const overview = reactive({
  onDuty: { value: 0, total: 0, ratio: 0 },
  attend: { value: 0, cells: [], ratio: 0 },
  todo: { value: 0, overdue: 0, doneToday: 0, ratio: 0 },
  notice: { value: 0, trend: [], ratios: [] }
})
const cards = computed(() => [
  { key: 'onDuty', title: '在岗员工', num: overview.onDuty.value, note: '在岗成员总数', icon: 'UserFilled', tone: 'blue', color: '#2878f0', data: overview.onDuty },
  { key: 'attend', title: '本月打卡', num: overview.attend.value, note: '我的正常打卡天数', icon: 'Calendar', tone: 'mint', color: '#18aa8a', data: overview.attend },
  { key: 'todo', title: '待办流程', num: overview.todo.value, note: '等待你处理', icon: 'Tickets', tone: 'amber', color: '#e79a24', data: overview.todo },
  { key: 'notice', title: '未读通知', num: overview.notice.value, note: '需要及时关注', icon: 'Bell', tone: 'rose', color: '#ec6175', data: overview.notice }
])
const quickList = computed(() => [
  { label: '发起审批', route: '/process/new', icon: 'DocumentAdd', color: '#2878f0', background: '#eaf2ff', permission: 'process:create' },
  { label: '打卡考勤', route: '/attendance/attend', icon: 'AlarmClock', color: '#18aa8a', background: '#e7f8f3' },
  { label: '发布任务', route: '/task/publish', icon: 'List', color: '#e79a24', background: '#fff5e4', permission: 'task:create' },
  { label: '写邮件', route: '/mail/inbox', icon: 'Message', color: '#ec6175', background: '#ffedf0' },
  { label: '新建日程', route: '/attendance/schedule', icon: 'Calendar', color: '#6f7ce9', background: '#eef0ff' },
  { label: '讨论发帖', route: '/discuss/list', icon: 'ChatDotRound', color: '#18aebc', background: '#e8f9fa' },
  { label: '写笔记', route: '/note/list', icon: 'EditPen', color: '#9a70df', background: '#f4edff' },
  { label: '通讯录', route: '/address/list', icon: 'UserFilled', color: '#347ac8', background: '#edf5ff' }
].filter(item => !item.permission || userStore.hasPermission(item.permission)))
const attendance = reactive({ normal: new Array(daysInMonth).fill(0), late: new Array(daysInMonth).fill(0), absent: new Array(daysInMonth).fill(0) })
const attendOption = computed(() => buildAttendOption(attendance, chartPalette.value))
const attendancePieOption = computed(() => buildAttendancePieOption(attendance, chartPalette.value))
const noticeList = ref([])
const taskList = ref([])

// ===== 工作周报：嵌在待办面板的 Tab 里，逻辑与原周报页一致 =====
const activityTab = ref('tasks')
const weeklyPeriods = ref([
  { periodCode: 'THIS_WEEK', label: '本周' },
  { periodCode: 'LAST_WEEK', label: '上周' },
  { periodCode: 'THIS_MONTH', label: '本月' },
  { periodCode: 'LAST_MONTH', label: '上月' }
])
const weeklyPeriod = ref('THIS_WEEK')
const weeklyStats = ref(null)
const weeklyContent = ref('')
const weeklyGenerating = ref(false)
const weeklyExporting = ref(false)
const weeklyLoaded = ref(false)

const weeklyCards = computed(() => {
  const data = weeklyStats.value
  if (!data) return []
  return [
    { key: 'attendance', label: '出勤', value: `${data.attendance?.attendDays ?? 0}天` },
    { key: 'tasks', label: '任务', value: `${data.tasks?.done ?? 0}/${data.tasks?.total ?? 0}` },
    { key: 'process', label: '流程', value: `${data.processes?.total ?? 0}条` },
    { key: 'review', label: '审批', value: `${data.reviews?.handled ?? 0}条` },
    { key: 'meeting', label: '会议', value: `${data.meetings?.count ?? 0}场` }
  ]
})

function shortPeriodLabel(label) {
  const text = String(label || '')
  if (text.includes('本周')) return '本周'
  if (text.includes('上周')) return '上周'
  if (text.includes('本月')) return '本月'
  if (text.includes('上月')) return '上月'
  return text
}

async function loadWeeklyPeriods() {
  try {
    const data = await aiWorkPeriodsApi()
    if (Array.isArray(data) && data.length) {
      weeklyPeriods.value = data.map(item => ({ periodCode: item.periodCode, label: shortPeriodLabel(item.label) }))
    }
  } catch (_) { /* 周期列表拿不到时用本地默认值 */ }
}

async function loadWeeklySummary() {
  weeklyLoaded.value = true
  weeklyContent.value = ''
  try {
    weeklyStats.value = await aiWorkSummaryApi(weeklyPeriod.value)
  } catch (error) {
    ElMessage.error(error?.message || '加载周报统计失败')
  }
}

async function generateWeekly() {
  weeklyGenerating.value = true
  try {
    const data = await aiWorkSummaryGenerateApi(weeklyPeriod.value)
    weeklyStats.value = data
    weeklyContent.value = data.content || ''
    if (data.notice) ElMessage.warning(data.notice)
    else ElMessage.success('周报已生成')
  } catch (error) {
    ElMessage.error(error?.message || '生成周报失败，请检查 AI 配置')
  } finally {
    weeklyGenerating.value = false
  }
}

async function exportWeekly() {
  weeklyExporting.value = true
  try {
    const title = `${weeklyStats.value?.range || ''} 工作周报`.trim()
    const file = await aiWorkSummaryDocxApi({ title, content: weeklyContent.value })
    const response = await aiArtifactDownloadApi(file.artifactId)
    await downloadArtifact(response, `${title}.docx`)
    ElMessage.success('Word 已导出')
  } catch (error) {
    ElMessage.error(error?.message || '导出失败')
  } finally {
    weeklyExporting.value = false
  }
}

// 首次切到周报 Tab 时才拉周期和数据，避免拖慢首页
watch(activityTab, (tab) => {
  if (tab === 'weekly' && !weeklyLoaded.value) {
    void loadWeeklyPeriods().then(loadWeeklySummary)
  }
})

// ===== AI 智能工作台：四项创新能力的展示与交互 =====
const aiTab = ref('today')
const planItems = ref([])
const planSummary = ref('')
const planLoading = ref(false)
const proactiveItems = ref([])
const proactiveLoading = ref(false)
const playbookItems = ref([])
const playbookLoading = ref(false)
const traceItems = ref([])
const traceLoading = ref(false)
const traceVisible = ref(false)
const traceDetail = ref([])
const ingesting = ref(false)

async function ingestDecisions() {
  ingesting.value = true
  try {
    const result = await aiDecisionIngestApi()
    ElMessage.success(`已回灌 ${result?.ingested ?? 0} 条审批案例到知识库`)
  } catch (error) {
    ElMessage.error(error?.message || '回灌失败，请确认有知识库管理权限')
  } finally { ingesting.value = false }
}

function priorityLabel(value) {
  return value === 'high' ? '高' : value === 'medium' ? '中' : '低'
}

function openPlanItem(item) {
  if (!item.route) return
  if (item.refId) router.push({ path: item.route, query: { focus: String(item.refId) } }).catch(() => {})
  else go(item.route)
}

async function loadTodayPlan(refresh = false) {
  planLoading.value = true
  try {
    const data = await aiTodayPlanApi(refresh)
    planItems.value = data?.items || []
    planSummary.value = data?.summary || ''
  } catch (error) {
    planSummary.value = error?.message || '加载失败'
  } finally { planLoading.value = false }
}

async function scanProactive() {
  proactiveLoading.value = true
  try {
    const result = await aiProactiveScanApi()
    ElMessage.success(result?.message || '扫描完成')
    proactiveItems.value = (await aiProactiveListApi(1))?.items || []
  } catch (error) {
    ElMessage.error(error?.message || '扫描失败')
  } finally { proactiveLoading.value = false }
}

function handleProactive(item) {
  let advice = ''
  try {
    const result = typeof item.result === 'string' ? JSON.parse(item.result) : item.result
    advice = result?.answer || ''
  } catch (_) { /* 结果不是 JSON 时只用标题 */ }
  const prompt = `请根据以下 AI 分析结果处理这件事：\n${item.title}\n\nAI 建议：${advice}\n\n请先核实相关业务数据，需要写操作时生成待我确认的动作，不要擅自提交。`
  router.push({ path: '/ai/assistant', query: { prompt } }).catch(() => {})
}

async function openTrace(executionId) {
  traceVisible.value = true
  traceDetail.value = []
  try {
    traceDetail.value = (await aiExecutionTraceApi(executionId))?.items || []
  } catch (error) {
    ElMessage.error(error?.message || '加载回放失败')
  }
}

watch(aiTab, (tab) => {
  if (tab === 'today' && !planItems.value.length) void loadTodayPlan()
  if (tab === 'proactive') void aiProactiveListApi(1).then(d => { proactiveItems.value = d?.items || [] }).catch(() => {})
  if (tab === 'playbook' && !playbookItems.value.length) {
    playbookLoading.value = true
    void aiPlaybookListApi(10).then(d => { playbookItems.value = d?.items || [] })
      .catch(() => {}).finally(() => { playbookLoading.value = false })
  }
  if (tab === 'trace' && !traceItems.value.length) {
    traceLoading.value = true
    void aiExecutionTracesApi(20).then(d => { traceItems.value = d?.items || [] })
      .catch(() => {}).finally(() => { traceLoading.value = false })
  }
})

function buildAttendOption(data, palette) {
  const midnight = settingsStore.theme === 'midnight'
  const techBar = (top, bottom) => ({
    type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
    colorStops: [{ offset: 0, color: top }, { offset: 1, color: bottom }]
  })
  return {
    animation: !reduceMotion,
    color: midnight ? [palette.colors[0], palette.colors[4], palette.colors[3]] : palette ? [palette.colors[0], palette.colors[2], palette.colors[3]] : ['#5b8ff9', '#f6bd16', '#e8684a'],
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow', ...(midnight && { shadowStyle: { color: 'rgba(121,180,255,.08)' } }) }, ...(palette && { backgroundColor: palette.surface, borderColor: palette.line, textStyle: { color: palette.text } }) },
    legend: { top: 0, right: 0, itemWidth: 9, itemHeight: 9, textStyle: { color: palette?.muted || '#71809a', fontSize: 12 } },
    grid: { left: 5, right: 8, top: 46, bottom: 4, containLabel: true },
    xAxis: { type: 'category', data: Array.from({ length: daysInMonth }, (_, i) => `${i + 1}`), axisLine: { lineStyle: { color: palette?.line || '#dce5f2' } }, axisTick: { show: false }, axisLabel: { color: palette?.muted || '#8b98ae', interval: 2 } },
    yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: palette?.line || '#eef2f8', ...(midnight && { type: 'dashed', opacity: .75 }) } }, axisLabel: { color: palette?.muted || '#8b98ae' }, axisLine: { show: false }, axisTick: { show: false } },
    series: [
      { name: '正常', type: 'bar', stack: 'attendance', barMaxWidth: 16, data: data.normal, animationDelay: idx => idx * 26, itemStyle: { borderRadius: [4, 4, 0, 0], ...(midnight && { color: techBar('#a8ccff', '#3977dc') }) } },
      { name: '迟到/早退', type: 'bar', stack: 'attendance', barMaxWidth: 16, data: data.late, animationDelay: idx => idx * 26, itemStyle: { borderRadius: [4, 4, 0, 0], ...(midnight && { color: techBar('#f9d78b', '#af7145') }) } },
      { name: '缺勤', type: 'bar', stack: 'attendance', barMaxWidth: 16, data: data.absent, animationDelay: idx => idx * 26, itemStyle: { borderRadius: [4, 4, 0, 0], ...(midnight && { color: techBar('#ff99b3', '#b6527b') }) } }
    ]
  }
}
function buildAttendancePieOption(data, palette) {
  const values = [{ name: '正常', value: data.normal.reduce((a, b) => a + b, 0) }, { name: '迟到/早退', value: data.late.reduce((a, b) => a + b, 0) }, { name: '缺勤', value: data.absent.reduce((a, b) => a + b, 0) }]
  const total = values.reduce((sum, item) => sum + item.value, 0)
  const midnight = settingsStore.theme === 'midnight'
  return { animation: !reduceMotion, color: midnight ? [palette.colors[0], palette.colors[4], palette.colors[3]] : palette ? [palette.colors[0], palette.colors[2], palette.colors[3]] : ['#5b8ff9', '#f6bd16', '#e8684a'], tooltip: { trigger: 'item', ...(palette && { backgroundColor: palette.surface, borderColor: palette.line, textStyle: { color: palette.text } }) }, legend: { bottom: 0, left: 'center', itemWidth: 9, itemHeight: 9, textStyle: { color: palette?.muted || '#71809a', fontSize: 12 } }, series: [{ type: 'pie', animationType: 'scale', animationEasing: 'cubicOut', animationDuration: 760, animationDelay: idx => idx * 130, radius: ['58%', '78%'], center: ['50%', '43%'], itemStyle: { borderColor: palette?.surface || '#fff', borderWidth: midnight ? 3 : 4, ...(midnight && { shadowBlur: 12, shadowColor: 'rgba(65,119,230,.2)' }) }, label: { show: false }, emphasis: { scale: true, scaleSize: 6 }, data: values }], graphic: [{ type: 'text', left: 'center', top: '34%', style: { text: String(total), fill: midnight ? palette.colors[0] : palette?.text || '#1d2b4d', fontSize: 26, fontWeight: 700, textAlign: 'center' } }, { type: 'text', left: 'center', top: '48%', style: { text: '考勤记录', fill: palette?.muted || '#8b98ae', fontSize: 12, textAlign: 'center' } }] }
}
function normalizeNotice(notice) { return { ...notice, noticeTitle: notice.noticeTitle ?? notice.title ?? notice.content_title ?? notice.contentTitle ?? '无标题', noticeTime: notice.noticeTime ?? notice.time ?? notice.createTime ?? notice.create_time ?? notice.publishTime ?? '' } }
function normalizeTask(task) { return { ...task, taskTitle: task.taskTitle ?? task.title ?? task.task_name ?? task.taskName ?? '未命名任务', taskEndTime: task.taskEndTime ?? task.endTime ?? task.task_endtime ?? task.deadline ?? task.dueTime ?? '' } }
function formatTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '时间待定' }
function go(path) { router.push(path).catch(() => {}) }

onMounted(() => {
  const userId = uid.value
  // 各模块相互独立，并发加载，避免慢接口让后续首页数据排队等待。
  void Promise.allSettled([
    workspaceOverviewApi().then(result => {
      Object.assign(overview.onDuty, result?.onDuty || {})
      Object.assign(overview.attend, result?.attend || {})
      Object.assign(overview.todo, result?.todo || {})
      Object.assign(overview.notice, result?.notice || {})
    }),
    monthAttendsApi(userId, year, month).then(result => {
      const rows = Array.isArray(result) ? result : []
      rows.forEach(record => {
        const statusKey = Number(record.statusKey ?? record.status_key ?? record.statusId ?? 0)
        const date = record.attendDate ?? record.attend_date ?? record.date
        if (!date) return
        const day = Number(String(date).slice(8, 10)) || new Date(date).getDate()
        if (day < 1 || day > daysInMonth) return
        if (statusKey === 10) attendance.normal[day - 1]++
        else if (statusKey === 11 || statusKey === 12) attendance.late[day - 1]++
        else attendance.absent[day - 1]++
      })
    }),
    noticePageApi({ current: 1, size: 4, userId }).then(result => {
      const rows = result?.records ?? result?.list ?? result ?? []
      noticeList.value = Array.isArray(rows) ? rows.map(normalizeNotice).slice(0, 4) : []
    }),
    taskMyReceivedApi(userId).then(result => {
      const rows = result?.records ?? result?.list ?? result ?? []
      taskList.value = Array.isArray(rows) ? rows.map(normalizeTask).slice(0, 4) : []
    })
  ])
})
</script>

<style scoped lang="scss">
/* ────────────────────────────────────────────────────────────────
   与原版唯一的差别：去掉每块的外壳（底色 / 边框 / 圆角 / 投影），
   改用 1px 分隔线 + 加大的纵向留白来分块。间距、字号、配色、
   图标底色、迷你图与图表配置全部保持原样。
   类名避开 .surface / .q-stat：index.scss 里那段深色主题的
   !important 覆盖会把底色强加回来。
   ──────────────────────────────────────────────────────────────── */
.dashboard-workbench { max-width: 1560px; margin: 0 auto; }

.q-welcome { min-height: 188px; position: relative; overflow: hidden; display: flex; align-items: center; justify-content: space-between; padding: 26px 32px; }
/* 深色主题下装饰图显示，但把白卡与描边压暗，避免在深底上过亮 */
:root[data-theme='midnight'] .welcome-art {
  .orb-one { background: rgba(66, 156, 255, .18); }
  .orb-two { background: rgba(35, 190, 170, .2); }
  .orbit-one { border-color: rgba(126, 176, 255, .24); }
  .orbit-two { border-color: rgba(79, 208, 176, .22); }
  .art-card { background: var(--oa-surface); box-shadow: 0 7px 18px rgba(0, 8, 28, .42); }
  .art-center { border-color: rgba(255, 255, 255, .16); }
}
/* glass 主题同样完整显示，配色走 glass 自己的暖橙 + 青绿 */
:root[data-theme='glass'] .welcome-art {
  opacity: 1;
  .orb-one { display: block; background: rgba(255, 175, 124, .17); }
  .orb-two { display: block; background: rgba(167, 217, 152, .19); }
  .orbit-one { display: block; border-color: rgba(255, 175, 124, .24); }
  .orbit-two { display: block; border-color: rgba(167, 217, 152, .26); }
}
.welcome-copy { position: relative; z-index: 1; }
.eyebrow, .section-kicker { margin: 0; color: var(--oa-primary); font-size: 11px; font-weight: 700; letter-spacing: 1.1px; }
.welcome-copy h1 { margin: 8px 0 6px; color: var(--oa-text); font-size: 26px; line-height: 1.25; }
.welcome-desc { margin: 0; color: var(--oa-muted); font-size: 14px; }
.welcome-meta { display: flex; gap: 18px; margin-top: 20px; color: var(--oa-muted); font-size: 12px; }
.welcome-meta span { display: inline-flex; align-items: center; gap: 5px; }
.welcome-art { width: 365px; height: 170px; position: relative; flex: 0 0 auto; }
.orb, .orbit { position: absolute; left: 50%; top: 50%; transform: translate(-50%, -50%); border-radius: 50%; }
.orb-one { width: 140px; height: 140px; background: rgba(66, 156, 255, .13); }
.orb-two { width: 92px; height: 92px; background: rgba(35, 190, 170, .16); }
.orbit { border: 1px solid rgba(77, 145, 235, .25); }
.orbit-one { width: 255px; height: 100px; transform: translate(-50%, -50%) rotate(-18deg); }
.orbit-two { width: 288px; height: 115px; border-color: rgba(35, 190, 170, .25); transform: translate(-50%, -50%) rotate(22deg); }
.art-center { width: 58px; height: 58px; position: absolute; left: 50%; top: 50%; transform: translate(-50%, -50%); display: grid; place-items: center; border: 6px solid rgba(255, 255, 255, .8); border-radius: 18px; background: #2878f0; color: #fff; font-size: 28px; box-shadow: 0 9px 22px rgba(40, 120, 240, .26); }
.art-card { position: absolute; display: grid; place-items: center; width: 38px; height: 38px; border-radius: 12px; background: #fff; color: #2878f0; box-shadow: 0 7px 18px rgba(45, 89, 148, .12); }
.card-top { right: 73px; top: 18px; color: #18aa8a; }
.card-bottom { left: 64px; bottom: 14px; color: #f2a33a; }

.metric-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 0; margin-top: 28px; border-top: 1px solid var(--oa-border); }
.q-stat { position: relative; overflow: hidden; min-height: 118px; display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 22px 24px; }
.q-stat:first-child { padding-left: 0; }
.q-stat + .q-stat { border-left: 1px solid var(--oa-border); }
.metric-info { display: flex; align-items: center; gap: 13px; min-width: 0; }
.metric-chart { flex: 0 0 auto; display: grid; place-items: center; }
.metric-icon { width: 46px; height: 46px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 13px; font-size: 22px; }
.metric-icon.blue { background: #eaf2ff; color: #2878f0; }
.metric-icon.mint { background: #e7f8f3; color: #18aa8a; }
.metric-icon.amber { background: #fff5e4; color: #e79a24; }
.metric-icon.rose { background: #ffedf0; color: #ec6175; }
.metric-content { min-width: 0; display: grid; }
.metric-content > span { color: var(--oa-muted); font-size: 13px; }
.metric-content strong { margin: 2px 0 3px; color: var(--oa-text); font-size: 27px; font-weight: 700; line-height: 1.1; font-variant-numeric: tabular-nums; }
.metric-content small { color: var(--oa-muted); font-size: 11px; }

.q-panel { background: transparent; border: 0; box-shadow: none; }
.quick-section,
.analytics-grid,
.activity-grid { margin-top: 32px; padding-top: 24px; border-top: 1px solid var(--oa-border); }

.section-heading { display: flex; align-items: center; justify-content: space-between; gap: 14px; }
.section-heading h2 { margin: 4px 0 0; color: var(--oa-text); font-size: 17px; }
.section-heading > span, .chart-caption { color: var(--oa-muted); font-size: 12px; }

.quick-grid { display: grid; grid-template-columns: repeat(8, minmax(0, 1fr)); gap: 8px; margin-top: 18px; }
.quick-item { display: grid; justify-items: center; gap: 8px; padding: 7px 4px; border: 0; background: transparent; color: var(--oa-muted); font: inherit; font-size: 12px; cursor: pointer; }
.quick-item:hover { color: var(--oa-primary); }
.quick-icon { display: grid; place-items: center; width: 42px; height: 42px; border-radius: 12px; font-size: 20px; transition: transform .18s ease; }
.quick-item:hover .quick-icon { transform: translateY(-2px); }

.analytics-grid { display: grid; grid-template-columns: minmax(0, 1.78fr) minmax(300px, .82fr); gap: 0; }
.activity-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0; }
.analytics-grid > * + *,
.activity-grid > * + * { border-left: 1px solid var(--oa-border); padding-left: 34px; }
/* 左栏内容与中间那条竖线之间同样留出距离（右侧"全部任务 / 箭头"不贴线） */
.analytics-grid > *:not(:last-child),
.activity-grid > *:not(:last-child) { padding-right: 34px; }
.q-chart { padding-top: 0; padding-bottom: 0; }
.q-list { min-height: 268px; padding-top: 0; padding-bottom: 0; }
.trend-chart, .structure-chart { height: 276px; }

.text-action { display: inline-flex; align-items: center; gap: 2px; padding: 2px; border: 0; background: transparent; color: var(--oa-primary); font: inherit; font-size: 12px; cursor: pointer; }
.compact-list { margin-top: 13px; }
.list-row { width: 100%; display: flex; align-items: center; gap: 12px; padding: 11px 0; border: 0; border-bottom: 1px solid var(--oa-border); background: transparent; color: inherit; text-align: left; cursor: pointer; }
.list-row:last-child { border-bottom: 0; }
.list-row:hover b { color: var(--oa-primary); }
.row-mark { width: 31px; height: 31px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 9px; }
.task-mark { background: #eaf2ff; color: #2878f0; }
.notice-mark { background: #fff5e4; color: #e79a24; }
.row-main { min-width: 0; flex: 1; display: grid; gap: 4px; }
.row-main b { overflow: hidden; color: var(--oa-text); font-size: 13px; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
.row-main small { color: var(--oa-muted); font-size: 11px; }
.row-arrow { color: var(--oa-muted); }

/* AI 智能工作台 */
.ai-workbench { margin-top: 18px; }
.ai-tab-label { display: inline-flex; align-items: center; gap: 4px; }
.wb-toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin: 14px 0 8px; }
.wb-hint { color: var(--oa-muted); font-size: 12px; }
.plan-list { display: grid; gap: 6px; }
.plan-row {
  display: flex; align-items: center; gap: 10px; width: 100%; padding: 8px 10px;
  border: 1px solid var(--oa-border); border-radius: 6px; background: var(--oa-surface-muted, transparent);
  text-align: left; font: inherit; color: var(--oa-text); cursor: pointer;
  &:hover { background: var(--oa-hover); }
  &.static { cursor: default; }
}
.plan-priority {
  flex: 0 0 auto; padding: 1px 7px; border-radius: 3px; font-size: 11px;
  &.high { background: #fef0f0; color: #f56c6c; }
  &.medium { background: #fdf6ec; color: #e6a23c; }
  &.low { background: #f0f9eb; color: #67c23a; }
}
.plan-source {
  flex: 0 0 auto; padding: 1px 6px; border-radius: 3px;
  background: var(--oa-primary-soft, #eaf2ff); color: var(--oa-primary, #409eff); font-size: 11px;
}
.plan-title { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 13px; }
.plan-advice { flex: 0 0 auto; max-width: 35%; color: var(--oa-muted); font-size: 11px; }
.trace-phase { margin: 0 0 4px; font-size: 13px; color: var(--oa-text); }
.trace-detail {
  margin: 0; padding: 8px 10px; border: 1px solid var(--oa-border); border-radius: 5px;
  background: var(--oa-surface-muted, transparent); font: inherit; font-size: 11px; line-height: 1.6;
  max-height: 240px; overflow: auto;
}

/* 工作周报 Tab：嵌在待办面板内，延续无外壳的分隔线风格 */
.activity-tabs :deep(.el-tabs__header) { margin-bottom: 16px; }
.activity-tabs :deep(.el-tabs__item) { height: 34px; line-height: 34px; font-size: 13px; }
.weekly-tab-label { display: inline-flex; align-items: center; gap: 4px; }
.weekly-toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; margin-top: 14px; }
.weekly-range { margin: 10px 0 0; color: var(--oa-muted); font-size: 12px; }
.weekly-stats { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 10px; }
.weekly-stat {
  padding: 5px 10px; border: 1px solid var(--oa-border); border-radius: 5px;
  background: var(--oa-surface-muted, transparent); color: var(--oa-muted); font-size: 11px;
  b { margin-right: 4px; color: var(--oa-text); font-size: 13px; }
}
.weekly-paper {
  max-height: 210px; overflow-y: auto; margin: 12px 0 0; padding: 12px 14px;
  border: 1px solid var(--oa-border); border-radius: 6px; background: var(--oa-surface-muted, transparent);
  color: var(--oa-text); font: inherit; font-size: 13px; line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere;
}
.weekly-empty { margin: 16px 0 0; color: var(--oa-muted); font-size: 13px; line-height: 1.7; }

@media (max-width: 1200px) {
  .quick-grid { grid-template-columns: repeat(4, 1fr); row-gap: 16px; }
  .welcome-art { width: 290px; }
  .analytics-grid { grid-template-columns: minmax(0, 1.5fr) minmax(280px, .9fr); }
}
@media (max-width: 920px) {
  .welcome-art { display: none; }
  .metric-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .q-stat { padding: 20px 20px 20px 0; }
  .q-stat + .q-stat { border-left: 0; }
  .q-stat:nth-child(2n) { border-left: 1px solid var(--oa-border); padding-right: 0; padding-left: 20px; }
  .q-stat:nth-child(n+3) { border-top: 1px solid var(--oa-border); }
  .analytics-grid, .activity-grid { grid-template-columns: 1fr; }
  .analytics-grid > *, .activity-grid > * { padding-right: 0; }
  .analytics-grid > * + *, .activity-grid > * + * { border-left: 0; padding-left: 0; border-top: 1px solid var(--oa-border); padding-top: 24px; margin-top: 24px; }
}
@media (max-width: 580px) {
  .q-welcome { min-height: 168px; padding: 20px 0 24px; }
  .welcome-copy h1 { font-size: 22px; }
  .welcome-meta { gap: 10px; flex-wrap: wrap; }
  .metric-grid { grid-template-columns: 1fr; }
  .q-stat, .q-stat:nth-child(2n) { padding: 16px 0; border-left: 0; }
  .q-stat + .q-stat, .q-stat:nth-child(n+3) { border-top: 1px solid var(--oa-border); }
  .metric-chart { display: none; }
  .metric-icon { width: 40px; height: 40px; }
  .metric-content strong { font-size: 22px; }
  .quick-grid { grid-template-columns: repeat(4, 1fr); }
  .trend-chart, .structure-chart { height: 238px; }
}

/* 卡片常驻柔光：去掉外壳后仍保留这一层氛围（原参数不变） */
.q-stat::before {
  content: '';
  position: absolute;
  left: -20%;
  top: -55%;
  width: 140%;
  height: 210%;
  background: radial-gradient(closest-side, color-mix(in srgb, var(--tone, #2878f0) 11%, transparent), transparent 72%); /* taste-skill-ignore gradient — 原版卡片常驻柔光，按用户要求保留 */
  animation: glow-drift 7s ease-in-out infinite;
  animation-delay: calc(var(--i, 0) * 900ms);
  will-change: transform, opacity;
  pointer-events: none;
}
@keyframes glow-drift {
  0% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
  30% { transform: translate3d(13%, -9%, 0) scale(1.2); opacity: 1; }
  62% { transform: translate3d(17%, 5%, 0) scale(1.05); opacity: .74; }
  100% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
}
.metric-info, .metric-chart { position: relative; z-index: 1; }

/* 序列入场：与原版同一套节奏 */
@keyframes panel-rise {
  from { opacity: 0; translate: 0 16px; }
  to { opacity: 1; translate: 0 0; }
}
@keyframes item-rise {
  from { opacity: 0; translate: 0 10px; scale: .96; }
  to { opacity: 1; translate: 0 0; scale: 1; }
}
.q-welcome { animation: panel-rise .62s cubic-bezier(.22, .68, .36, 1) both; }
.quick-section { animation: panel-rise .62s cubic-bezier(.22, .68, .36, 1) both; animation-delay: .1s; }
.q-stat { animation: panel-rise .56s cubic-bezier(.22, .68, .36, 1) both; animation-delay: calc(var(--i, 0) * 90ms + .06s); }
.q-chart, .q-list { animation: panel-rise .6s cubic-bezier(.22, .68, .36, 1) both; }
.q-chart:nth-child(1) { animation-delay: .2s; }
.q-chart:nth-child(2) { animation-delay: .28s; }
.q-list:nth-child(1) { animation-delay: .34s; }
.q-list:nth-child(2) { animation-delay: .42s; }
@for $i from 1 through 8 {
  .quick-item:nth-child(#{$i}) { animation: item-rise .5s cubic-bezier(.34, 1.2, .64, 1) both; animation-delay: #{0.18 + $i * 0.035}s; }
}
@for $i from 1 through 4 {
  .list-row:nth-child(#{$i}) { animation: item-rise .52s cubic-bezier(.22, .68, .36, 1) both; animation-delay: #{0.4 + $i * 0.07}s; }
}

/* 欢迎区环境光 */
.orb-one { animation: orb-drift-a 17s ease-in-out infinite; }
.orb-two { animation: orb-drift-b 21s ease-in-out infinite; }
@keyframes orb-drift-a {
  0%, 100% { translate: 0 0; scale: 1; opacity: 1; }
  50% { translate: 16px -12px; scale: 1.1; opacity: .8; }
}
@keyframes orb-drift-b {
  0%, 100% { translate: 0 0; scale: 1; }
  50% { translate: -14px 10px; scale: 1.13; }
}
.orbit-one { animation: orbit-sway-a 19s ease-in-out infinite; }
.orbit-two { animation: orbit-sway-b 23s ease-in-out infinite; }
@keyframes orbit-sway-a { 0%, 100% { rotate: 0deg; } 50% { rotate: 4deg; } }
@keyframes orbit-sway-b { 0%, 100% { rotate: 0deg; } 50% { rotate: -5deg; } }
.art-center { animation: art-breathe 4.6s ease-in-out infinite; }
@keyframes art-breathe {
  0%, 100% { translate: 0 0; box-shadow: 0 9px 22px rgba(40, 120, 240, .26); }
  50% { translate: 0 -3px; box-shadow: 0 14px 30px rgba(40, 120, 240, .34); }
}
.art-card { animation: art-float 6.4s ease-in-out infinite; }
.card-bottom { animation-delay: -3.2s; }
@keyframes art-float {
  0%, 100% { translate: 0 0; }
  50% { translate: 0 -6px; }
}
.welcome-meta span:last-child .el-icon { animation: live-pulse 2.4s ease-in-out infinite; }
@keyframes live-pulse {
  0%, 100% { opacity: .5; }
  50% { opacity: 1; }
}

@media (prefers-reduced-motion: reduce) {
  .q-welcome, .q-stat, .quick-section, .quick-item, .q-chart, .q-list, .list-row,
  .orb, .orbit, .art-center, .art-card, .welcome-meta span:last-child .el-icon {
    animation: none !important;
    opacity: 1;
    translate: none;
    rotate: none;
    scale: none;
  }
  .q-stat::before { animation: none; transform: translate3d(-16%, 7%, 0); opacity: .85; }
}
</style>
