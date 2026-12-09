<template>
  <div class="platform-dashboard" v-loading="loading">
    <header class="dashboard-header">
      <div>
        <div class="title-line">
          <h1>平台工作台</h1>
          <span class="live-badge"><i></i>数据库实时数据</span>
        </div>
        <p>{{ greeting }}，{{ displayName }}。这里汇总账号、组织和平台安全运行情况。</p>
      </div>
      <div class="header-actions">
        <el-radio-group v-model="days" size="small" @change="loadDashboard">
          <el-radio-button :value="7">近 7 天</el-radio-button>
          <el-radio-button :value="14">近 14 天</el-radio-button>
          <el-radio-button :value="30">近 30 天</el-radio-button>
        </el-radio-group>
        <el-tooltip content="刷新数据" placement="top">
          <el-button :icon="Refresh" circle :loading="refreshing" @click="loadDashboard" />
        </el-tooltip>
      </div>
    </header>

    <section class="metric-grid" aria-label="平台指标">
      <button v-for="metric in metrics" :key="metric.label" type="button" class="metric-item" @click="go(metric.path)">
        <span class="metric-icon" :class="metric.tone"><el-icon><component :is="metric.icon" /></el-icon></span>
        <span class="metric-copy">
          <small>{{ metric.label }}</small>
          <strong>{{ formatNumber(metric.value) }}</strong>
          <span>{{ metric.note }}</span>
        </span>
        <el-icon class="metric-arrow"><ArrowRight /></el-icon>
      </button>
    </section>

    <section class="chart-grid primary-grid">
      <article class="surface trend-panel">
        <header class="panel-header">
          <div><h2>登录趋势</h2><p>成功与失败登录次数按天聚合</p></div>
          <div class="trend-summary">
            <span>共 {{ formatNumber(data.overview.periodLoginCount) }} 次</span>
            <b>{{ formatPercent(data.overview.loginSuccessRate) }} 成功</b>
          </div>
        </header>
        <v-chart class="login-chart" :option="loginOption" autoresize />
      </article>

      <article class="surface account-panel">
        <header class="panel-header">
          <div><h2>账号状态</h2><p>当前全部系统账号</p></div>
          <el-button link type="primary" @click="go('/system/user')">用户管理</el-button>
        </header>
        <v-chart class="account-chart" :option="accountOption" autoresize />
        <div class="account-legend">
          <div v-for="(item, index) in data.accountDistribution" :key="item.name">
            <i :style="{ background: accountColors[index % accountColors.length] }"></i>
            <span>{{ item.name }}</span><b>{{ formatNumber(item.value) }}</b>
          </div>
        </div>
      </article>
    </section>

    <section class="chart-grid secondary-grid">
      <article class="surface department-panel">
        <header class="panel-header">
          <div><h2>部门人员分布</h2><p>统计各部门当前正常在岗账号</p></div>
          <span class="subtle">{{ data.overview.departmentCount }} 个部门</span>
        </header>
        <v-chart class="department-chart" :option="departmentOption" autoresize />
      </article>

      <article class="surface audit-panel">
        <header class="panel-header">
          <div><h2>最近平台事件</h2><p>最新登录与管理操作</p></div>
          <el-button link type="primary" @click="go('/system/audit')">查看全部</el-button>
        </header>
        <div v-if="data.recentAudits.length" class="audit-list">
          <button v-for="item in data.recentAudits" :key="item.auditId" type="button" @click="go('/system/audit')">
            <span class="event-mark" :class="Number(item.status) === 1 ? 'success' : 'failed'">
              <el-icon><CircleCheckFilled v-if="Number(item.status) === 1" /><WarningFilled v-else /></el-icon>
            </span>
            <span class="event-main">
              <b>{{ item.title || typeName(item.auditType) }}</b>
              <small>{{ item.userName || '未识别用户' }} · {{ item.ip || '未知 IP' }}</small>
            </span>
            <time>{{ formatRelativeTime(item.createTime) }}</time>
          </button>
        </div>
        <el-empty v-else description="暂无平台事件" :image-size="64" />
      </article>
    </section>

    <section class="surface shortcut-panel">
      <header class="panel-header">
        <div><h2>常用管理</h2><p>直接进入平台治理功能</p></div>
        <span class="updated-time">更新于 {{ formatTime(data.generatedAt) }}</span>
      </header>
      <div class="shortcut-grid">
        <button v-for="item in shortcuts" :key="item.path" type="button" @click="go(item.path)">
          <span :class="item.tone"><el-icon><component :is="item.icon" /></el-icon></span>
          <b>{{ item.name }}</b>
          <small>{{ item.desc }}</small>
          <el-icon class="shortcut-arrow"><ArrowRight /></el-icon>
        </button>
      </div>
    </section>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GraphicComponent, GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import VChart from 'vue-echarts'
import {
  ArrowRight, Avatar, CircleCheckFilled, Document, MagicStick, Menu, OfficeBuilding,
  Refresh, Setting, User, UserFilled, WarningFilled
} from '@element-plus/icons-vue'
import { platformDashboardApi } from '@/api/system'
import { useUserStore } from '@/stores/user'
import { useSystemSettingsStore } from '@/stores/settings'
import { homeChartTheme } from '@/styles/chartTheme'

use([CanvasRenderer, BarChart, LineChart, PieChart, GraphicComponent, GridComponent, LegendComponent, TooltipComponent])

const router = useRouter()
const userStore = useUserStore()
const settingsStore = useSystemSettingsStore()
const chartPalette = computed(() => settingsStore.theme === 'light' ? null : homeChartTheme(settingsStore.theme))
const loading = ref(true)
const refreshing = ref(false)
const days = ref(7)
let refreshTimer = null
let requestVersion = 0

const emptyOverview = () => ({
  activeUsers: 0, pendingRegistrations: 0, departmentCount: 0, roleCount: 0,
  menuCount: 0, todayAuditCount: 0, periodLoginCount: 0,
  periodFailedLoginCount: 0, loginSuccessRate: 0
})
const data = reactive({
  generatedAt: null,
  overview: emptyOverview(),
  loginTrend: [],
  accountDistribution: [],
  departmentDistribution: [],
  recentAudits: []
})

const accountColors = computed(() => settingsStore.theme === 'midnight'
  ? ['#79b4ff', '#478fff', '#a8c7ff', '#5077c8', '#7e93d3']
  : ['#2383e2', '#f0a23b', '#e25563', '#7c8799', '#18a986'])
const displayName = computed(() => userStore.userInfo?.userRealname || userStore.userName || '管理员')
const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '凌晨好'
  if (hour < 12) return '上午好'
  if (hour < 14) return '中午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

const metrics = computed(() => [
  { label: '正常在岗账号', value: data.overview.activeUsers, note: '进入用户管理', path: '/system/user', icon: UserFilled, tone: 'blue' },
  { label: '待审批注册', value: data.overview.pendingRegistrations, note: data.overview.pendingRegistrations ? '需要及时处理' : '当前无待办', path: '/system/registration', icon: Document, tone: 'amber' },
  { label: '组织部门', value: data.overview.departmentCount, note: `${data.overview.roleCount} 个系统角色`, path: '/system/dept', icon: OfficeBuilding, tone: 'green' },
  { label: '今日审计事件', value: data.overview.todayAuditCount, note: `${data.overview.periodFailedLoginCount} 次登录失败`, path: '/system/audit', icon: WarningFilled, tone: 'red' }
])

const shortcuts = [
  { name: '用户管理', desc: '维护账号与角色', path: '/system/user', icon: User, tone: 'blue' },
  { name: '角色权限', desc: '配置访问边界', path: '/system/role', icon: Avatar, tone: 'green' },
  { name: '菜单管理', desc: '维护菜单节点', path: '/system/menu', icon: Menu, tone: 'amber' },
  { name: '系统设置', desc: '调整平台参数', path: '/system/setting', icon: Setting, tone: 'gray' },
  { name: 'AI 配置', desc: '管理模型能力', path: '/system/ai-setting', icon: MagicStick, tone: 'red' }
]

const loginOption = computed(() => {
  const rows = data.loginTrend || []
  const palette = chartPalette.value
  const midnight = settingsStore.theme === 'midnight'
  return {
    color: palette ? [palette.colors[0], palette.colors[3]] : ['#2383e2', '#e25563'],
    tooltip: { trigger: 'axis', backgroundColor: palette?.surface || '#fff', borderColor: palette?.line || '#dfe6ef', textStyle: { color: palette?.text || '#26324a' } },
    legend: { top: 0, right: 0, itemWidth: 10, itemHeight: 10, textStyle: { color: palette?.muted || '#65738a' } },
    grid: { left: 12, right: 12, top: 42, bottom: 8, containLabel: true },
    xAxis: { type: 'category', boundaryGap: false, data: rows.map(item => formatChartDate(item.date)), axisLine: { lineStyle: { color: palette?.line || '#dfe6ef' } }, axisTick: { show: false }, axisLabel: { color: palette?.muted || '#8895a8', hideOverlap: true } },
    yAxis: { type: 'value', minInterval: 1, axisLine: { show: false }, axisTick: { show: false }, axisLabel: { color: palette?.muted || '#8895a8' }, splitLine: { lineStyle: { color: palette?.line || '#edf1f6', type: 'dashed' } } },
    series: [
      { name: '登录成功', type: 'line', smooth: true, symbol: 'circle', symbolSize: 7, data: rows.map(item => Number(item.successCount || 0)), lineStyle: { width: 3, ...(midnight && { shadowBlur: 12, shadowColor: 'rgba(121,180,255,.42)' }) }, areaStyle: { color: midnight ? { type: 'linear', x: 0, y: 0, x2: 0, y2: 1, colorStops: [{ offset: 0, color: 'rgba(121,180,255,.28)' }, { offset: 1, color: 'rgba(121,180,255,0)' }] } : palette ? `${palette.colors[0]}20` : 'rgba(35,131,226,.10)' } },
      { name: '登录失败', type: 'line', smooth: true, symbol: 'circle', symbolSize: 7, data: rows.map(item => Number(item.failureCount || 0)), lineStyle: { width: 2, ...(midnight && { type: 'dashed' }) } }
    ]
  }
})

const accountOption = computed(() => {
  const rows = data.accountDistribution || []
  const total = rows.reduce((sum, item) => sum + Number(item.value || 0), 0)
  const palette = chartPalette.value
  const midnight = settingsStore.theme === 'midnight'
  return {
    color: midnight ? accountColors.value : palette?.colors || accountColors.value,
    tooltip: { trigger: 'item', formatter: '{b}<br/>{c} 个（{d}%）', ...(palette && { backgroundColor: palette.surface, borderColor: palette.line, textStyle: { color: palette.text } }) },
    series: [{ type: 'pie', radius: ['62%', '82%'], center: ['50%', '50%'], itemStyle: { borderWidth: 0, ...(midnight && { shadowBlur: 12, shadowColor: 'rgba(65,119,230,.2)' }) }, label: { show: false }, emphasis: { scale: true, scaleSize: 5 }, data: rows.map(item => ({ name: item.name, value: Number(item.value || 0) })) }],
    graphic: [
      { type: 'text', left: 'center', top: '40%', style: { text: String(total), fill: midnight ? palette.colors[0] : palette?.text || '#202c40', fontSize: 28, fontWeight: 700, textAlign: 'center' } },
      { type: 'text', left: 'center', top: '55%', style: { text: '全部账号', fill: palette?.muted || '#8b97a9', fontSize: 14, textAlign: 'center' } }
    ]
  }
})

const departmentOption = computed(() => {
  const rows = [...(data.departmentDistribution || [])].reverse()
  const palette = chartPalette.value
  const midnight = settingsStore.theme === 'midnight'
  return {
    color: [palette?.colors[0] || '#2383e2'],
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, formatter: params => `${params[0]?.name}<br/>在岗账号：${params[0]?.value || 0}`, ...(palette && { backgroundColor: palette.surface, textStyle: { color: palette.text } }) },
    grid: { left: 8, right: 28, top: 8, bottom: 8, containLabel: true },
    xAxis: { type: 'value', minInterval: 1, axisLabel: { color: palette?.muted || '#8895a8' }, axisLine: { show: false }, axisTick: { show: false }, splitLine: { lineStyle: { color: palette?.line || '#edf1f6', type: 'dashed' } } },
    yAxis: { type: 'category', data: rows.map(item => item.name), axisLabel: { color: palette?.muted || '#65738a', width: 90, overflow: 'truncate' }, axisLine: { show: false }, axisTick: { show: false } },
    series: [{ type: 'bar', data: rows.map(item => Number(item.value || 0)), barMaxWidth: 16, showBackground: true, backgroundStyle: { color: midnight ? '#142c4b' : palette?.line || '#f2f5f9', borderRadius: 4 }, itemStyle: { borderRadius: [0, 4, 4, 0], ...(midnight && { color: { type: 'linear', x: 0, y: 0, x2: 1, y2: 0, colorStops: [{ offset: 0, color: '#315caa' }, { offset: 1, color: '#9cc6ff' }] } }) }, label: { show: true, position: 'right', color: palette?.muted || '#65738a' } }]
  }
})

async function loadDashboard() {
  const currentRequest = ++requestVersion
  refreshing.value = !loading.value
  try {
    const result = await platformDashboardApi(days.value)
    if (currentRequest !== requestVersion) return
    data.generatedAt = result?.generatedAt || new Date().toISOString()
    data.overview = { ...emptyOverview(), ...(result?.overview || {}) }
    data.loginTrend = Array.isArray(result?.loginTrend) ? result.loginTrend : []
    data.accountDistribution = Array.isArray(result?.accountDistribution) ? result.accountDistribution : []
    data.departmentDistribution = Array.isArray(result?.departmentDistribution) ? result.departmentDistribution : []
    data.recentAudits = Array.isArray(result?.recentAudits) ? result.recentAudits : []
  } catch (error) {
    if (currentRequest === requestVersion) ElMessage.error(error?.message || '平台数据加载失败')
  } finally {
    if (currentRequest === requestVersion) {
      loading.value = false
      refreshing.value = false
    }
  }
}

function formatNumber(value) { return Number(value || 0).toLocaleString('zh-CN') }
function formatPercent(value) { return `${Number(value || 0).toFixed(1)}%` }
function formatChartDate(value) {
  const parts = String(value || '').split('-')
  return parts.length === 3 ? `${Number(parts[1])}/${Number(parts[2])}` : String(value || '')
}
function formatTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '--' }
function formatRelativeTime(value) {
  if (!value) return '--'
  const timestamp = new Date(value).getTime()
  if (Number.isNaN(timestamp)) return formatTime(value)
  const minutes = Math.max(0, Math.floor((Date.now() - timestamp) / 60000))
  if (minutes < 1) return '刚刚'
  if (minutes < 60) return `${minutes} 分钟前`
  if (minutes < 1440) return `${Math.floor(minutes / 60)} 小时前`
  return formatTime(value).slice(5, 16)
}
function typeName(type) { return type === 'LOGIN' ? '用户登录' : '平台操作' }
function go(path) { router.push(path).catch(() => {}) }
function refreshWhenVisible() { if (!document.hidden) loadDashboard() }

onMounted(() => {
  loadDashboard()
  refreshTimer = window.setInterval(refreshWhenVisible, 60000)
})
onBeforeUnmount(() => {
  if (refreshTimer) window.clearInterval(refreshTimer)
})
</script>

<style scoped>
.platform-dashboard { max-width: 1560px; margin: 0 auto; color: #26324a; }
.dashboard-header { display: flex; align-items: flex-end; justify-content: space-between; gap: 24px; margin-bottom: 18px; }
.title-line { display: flex; align-items: center; gap: 12px; }
.dashboard-header h1 { margin: 0; font-size: 24px; line-height: 1.3; letter-spacing: 0; }
.dashboard-header p { margin: 7px 0 0; color: #7d899d; font-size: 14px; }
.live-badge { display: inline-flex; align-items: center; gap: 6px; padding: 4px 8px; color: #25816d; background: #e8f7f2; border-radius: 5px; font-size: 12px; }
.live-badge i { width: 6px; height: 6px; border-radius: 50%; background: #18a986; box-shadow: 0 0 0 3px rgba(24,169,134,.13); }
.header-actions { display: flex; align-items: center; gap: 10px; }
.metric-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 14px; }
.metric-item { min-width: 0; min-height: 112px; display: flex; align-items: center; gap: 13px; padding: 18px; color: inherit; text-align: left; background: #fff; border: 1px solid #e4e9f0; border-radius: 7px; cursor: pointer; transition: border-color .18s, box-shadow .18s, transform .18s; }
.metric-item:hover { transform: translateY(-1px); border-color: #cbd8e8; box-shadow: 0 7px 18px rgba(34,51,78,.07); }
.metric-icon { width: 43px; height: 43px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 7px; font-size: 21px; }
.metric-icon.blue, .shortcut-grid span.blue { color: #2383e2; background: #eaf3fc; }
.metric-icon.green, .shortcut-grid span.green { color: #16987d; background: #e8f7f2; }
.metric-icon.amber, .shortcut-grid span.amber { color: #d98a20; background: #fff4e3; }
.metric-icon.red, .shortcut-grid span.red { color: #df5362; background: #fdecef; }
.shortcut-grid span.gray { color: #66758b; background: #eef1f5; }
.metric-copy { min-width: 0; display: grid; flex: 1; }
.metric-copy small { color: #778399; font-size: 14px; }
.metric-copy strong { margin: 3px 0; color: #202c40; font-size: 25px; line-height: 1.1; letter-spacing: 0; }
.metric-copy > span { overflow: hidden; color: #9aa4b4; font-size: 13px; text-overflow: ellipsis; white-space: nowrap; }
.metric-arrow { color: #b4becc; }
.chart-grid { display: grid; gap: 14px; margin-top: 14px; }
.primary-grid { grid-template-columns: minmax(0, 1.75fr) minmax(310px, .75fr); }
.secondary-grid { grid-template-columns: minmax(0, 1.25fr) minmax(390px, .95fr); }
.surface { background: #fff; border: 1px solid #e4e9f0; border-radius: 7px; }
.trend-panel, .account-panel, .department-panel, .audit-panel, .shortcut-panel { padding: 19px 21px; }
.panel-header { min-height: 42px; display: flex; align-items: flex-start; justify-content: space-between; gap: 15px; }
.panel-header h2 { margin: 0; color: #26324a; font-size: 16px; letter-spacing: 0; }
.panel-header p { margin: 5px 0 0; color: #929daf; font-size: 14px; }
.trend-summary { display: flex; align-items: center; gap: 12px; color: #8692a5; font-size: 14px; }
.trend-summary b { color: #188f77; font-size: 14px; }
.login-chart { height: 286px; margin-top: 5px; }
.account-chart { height: 208px; margin-top: 4px; }
.account-legend { display: grid; gap: 7px; margin-top: 2px; }
.account-legend div { display: flex; align-items: center; gap: 7px; color: #6e7b90; font-size: 14px; }
.account-legend i { width: 7px; height: 7px; border-radius: 2px; }
.account-legend b { margin-left: auto; color: #364258; font-size: 14px; }
.department-chart { height: 300px; margin-top: 4px; }
.subtle, .updated-time { color: #929daf; font-size: 14px; }
.audit-list { margin-top: 8px; }
.audit-list button { width: 100%; min-height: 54px; display: flex; align-items: center; gap: 10px; padding: 8px 0; color: inherit; text-align: left; background: transparent; border: 0; border-bottom: 1px solid #edf0f4; cursor: pointer; }
.audit-list button:last-child { border-bottom: 0; }
.audit-list button:hover .event-main b { color: #2383e2; }
.event-mark { width: 29px; height: 29px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 6px; }
.event-mark.success { color: #16987d; background: #e8f7f2; }
.event-mark.failed { color: #df5362; background: #fdecef; }
.event-main { min-width: 0; display: grid; gap: 3px; flex: 1; }
.event-main b, .event-main small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.event-main b { color: #3e4a5f; font-size: 14px; font-weight: 600; }
.event-main small { color: #98a2b2; font-size: 13px; }
.audit-list time { flex: 0 0 auto; color: #9aa4b4; font-size: 13px; }
.shortcut-panel { margin-top: 14px; }
.shortcut-grid { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 9px; margin-top: 14px; }
.shortcut-grid button { min-width: 0; display: grid; grid-template-columns: 34px minmax(0, 1fr) 16px; grid-template-rows: auto auto; column-gap: 9px; padding: 11px; text-align: left; color: inherit; background: #fafbfd; border: 1px solid #edf0f4; border-radius: 6px; cursor: pointer; }
.shortcut-grid button:hover { background: #f5f8fc; border-color: #d7e1ed; }
.shortcut-grid button > span { grid-row: 1 / 3; width: 34px; height: 34px; display: grid; place-items: center; border-radius: 6px; font-size: 17px; }
.shortcut-grid b { overflow: hidden; align-self: end; color: #3d495e; font-size: 14px; text-overflow: ellipsis; white-space: nowrap; }
.shortcut-grid small { overflow: hidden; color: #98a2b2; font-size: 13px; text-overflow: ellipsis; white-space: nowrap; }
.shortcut-grid .shortcut-arrow { grid-column: 3; grid-row: 1 / 3; align-self: center; color: #b7c0cd; }
@media (max-width: 1100px) {
  .metric-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .primary-grid, .secondary-grid { grid-template-columns: 1fr; }
  .shortcut-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
@media (max-width: 680px) {
  .dashboard-header { align-items: flex-start; flex-direction: column; }
  .header-actions { width: 100%; justify-content: space-between; }
  .metric-grid { grid-template-columns: 1fr; gap: 9px; }
  .metric-item { min-height: 94px; padding: 14px; }
  .trend-panel, .account-panel, .department-panel, .audit-panel, .shortcut-panel { padding: 16px; }
  .trend-summary { align-items: flex-end; flex-direction: column; gap: 3px; }
  .login-chart, .department-chart { height: 245px; }
  .shortcut-grid { grid-template-columns: 1fr 1fr; }
  .updated-time { display: none; }
}
</style>
