<template>
  <div class="dev-board">
    <header class="board-head">
      <div>
        <p class="kicker">R&amp;D OVERVIEW</p>
        <h1>研发看板</h1>
      </div>
      <div class="head-tools">
        <el-select v-model="projectId" placeholder="全部项目" clearable filterable style="width: 220px" @change="loadAll">
          <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
        </el-select>
        <el-button :icon="Refresh" circle @click="loadAll" />
      </div>
    </header>

    <section class="metric-grid">
      <article class="stat-card req" :style="{ '--i': 0 }" @mousemove="trackGlow" @mouseleave="resetGlow">
        <span class="stat-glow" aria-hidden="true"></span>
        <span class="stat-icon"><el-icon><Document /></el-icon></span>
        <div class="info">
          <div class="num"><CountUpValue :value="Number(s.reqTotal) || 0" /></div>
          <div class="title">需求总数</div>
          <p class="note">已完成 {{ s.reqDone ?? 0 }} · 进行中 {{ s.reqDoing ?? 0 }}</p>
        </div>
        <div class="stat-viz"><MiniGaugeRing :ratio="doneRate" color="#6366f1" /></div>
      </article>

      <article class="stat-card bug" :style="{ '--i': 1 }" @mousemove="trackGlow" @mouseleave="resetGlow">
        <span class="stat-glow" aria-hidden="true"></span>
        <span class="stat-icon"><el-icon><Warning /></el-icon></span>
        <div class="info">
          <div class="num"><CountUpValue :value="Number(s.bugOpen) || 0" /></div>
          <div class="title">未关闭缺陷</div>
          <p class="note">其中阻断级 {{ s.bugBlocker ?? 0 }} 个 · 累计 {{ s.bugTotal ?? 0 }}</p>
        </div>
        <div class="stat-viz"><MiniPulseBars :ratios="bugRatios" color="#f43f5e" :active="Number(s.bugOpen) > 0" /></div>
      </article>

      <article class="stat-card iter" :style="{ '--i': 2 }" @mousemove="trackGlow" @mouseleave="resetGlow">
        <span class="stat-glow" aria-hidden="true"></span>
        <span class="stat-icon"><el-icon><Timer /></el-icon></span>
        <div class="info">
          <div class="num"><CountUpValue :value="Number(s.iterActive) || 0" /></div>
          <div class="title">进行中迭代</div>
          <p class="note">按迭代节奏推进交付</p>
        </div>
        <div class="stat-viz"><MiniPingRings :ratio="iterPulse" color="#10b981" /></div>
      </article>

      <article class="stat-card rel" :style="{ '--i': 3 }" @mousemove="trackGlow" @mouseleave="resetGlow">
        <span class="stat-glow" aria-hidden="true"></span>
        <span class="stat-icon"><el-icon><Upload /></el-icon></span>
        <div class="info">
          <div class="num"><CountUpValue :value="Number(s.releaseTotal) || 0" /></div>
          <div class="title">累计发布</div>
          <p class="note">版本全程可追溯</p>
        </div>
        <div class="stat-viz"><MiniStackBlocks :ratio="releasedRatio" :segments="6" color="#8b5cf6" /></div>
      </article>
    </section>

    <section class="chart-grid">
      <article class="surface chart-card">
        <div class="card-head">
          <div><p class="kicker">BURNDOWN</p><h2>迭代燃尽图</h2></div>
          <el-select v-model="burnIterationId" size="small" style="width: 180px" @change="loadBurndown">
            <el-option v-for="it in allIterations" :key="it.iteration_id" :label="it.iter_name" :value="it.iteration_id" />
          </el-select>
        </div>
        <v-chart v-if="burnSeries.length" class="chart" :option="burnOption" autoresize />
        <el-empty v-else description="暂无快照数据（每日 00:10 自动采集）" :image-size="70" />
        <div v-if="burnSeries.length" class="burn-foot">
          <span>剩余 <b>{{ burn.remaining }}</b> / 共 {{ burn.total }}</span>
          <span>日均燃尽 <b>{{ burn.burnRate }}</b> 项</span>
          <span v-if="burn.forecastDate">预测完成 <b :class="{ warn: !burn.onTrack }">{{ burn.forecastDate }}</b></span>
          <span v-if="burn.stalledDays >= 3" class="warn">已停滞 {{ burn.stalledDays }} 天未推进</span>
          <span v-if="burn.overdue" class="warn">已超出迭代结束日</span>
          <el-button link type="primary" size="small" style="margin-left:auto" @click="manualSnapshot">补录今日快照</el-button>
        </div>
      </article>

      <article class="surface chart-card">
        <div class="card-head"><div><p class="kicker">VELOCITY</p><h2>迭代速率</h2></div><span class="caption">交付条目 / 周均</span></div>
        <v-chart v-if="velocityRows.length" class="chart" :option="velOption" autoresize />
        <el-empty v-else description="暂无迭代数据" :image-size="70" />
      </article>
    </section>

    <section class="chart-grid">
      <article class="surface chart-card span-2">
        <div class="card-head">
          <div><p class="kicker">DEFECT CONVERGENCE</p><h2>缺陷收敛趋势</h2></div>
          <span class="caption">近 30 天</span>
        </div>
        <v-chart v-if="convPoints.length" class="chart" :option="convOption" autoresize />
        <el-empty v-else description="暂无缺陷数据" :image-size="70" />
        <div v-if="convPoints.length" class="burn-foot">
          <span>未关闭 <b :class="{ warn: conv.openNow > 0 }">{{ conv.openNow }}</b></span>
          <span>近 7 天日均关闭 <b>{{ conv.closeRate }}</b> 个</span>
          <span v-if="conv.forecastDate">预测收敛 <b :class="{ warn: !conv.converged }">{{ conv.forecastDate }}</b></span>
          <span v-else-if="conv.converged" class="ok">已全部收敛</span>
          <span v-if="conv.worsening" class="warn">近 7 天零关闭，存量正在堆积</span>
        </div>
      </article>

      <article class="surface chart-card">
        <div class="card-head"><div><p class="kicker">REQUIREMENTS</p><h2>需求状态分布</h2></div><span class="caption">全部状态</span></div>
        <v-chart v-if="reqOption.series" class="chart" :option="reqOption" autoresize />
        <el-empty v-else description="暂无需求数据" :image-size="70" />
      </article>
      <article class="surface chart-card">
        <div class="card-head"><div><p class="kicker">DEFECTS</p><h2>缺陷严重度构成</h2></div><span class="caption">未关闭 {{ bugOpenTotal }} 个</span></div>
        <v-chart v-if="bugOpenTotal" class="chart" :option="bugOption" autoresize />
        <el-empty v-else description="没有未关闭缺陷" :image-size="70" />
      </article>
    </section>

    <section class="chart-grid">
      <article class="surface chart-card">
        <div class="card-head">
          <div><p class="kicker">CODE ACTIVITY</p><h2>提交活跃度</h2></div>
          <span class="caption">近 30 天 · {{ code.overview?.totalCommits ?? 0 }} 次提交 / {{ code.overview?.authors ?? 0 }} 人</span>
        </div>
        <v-chart v-if="code.activity?.length" class="chart" :option="activityOption" autoresize />
        <el-empty v-else description="暂无提交数据（代码仓库同步后可见）" :image-size="70" />
        <div v-if="code.activity?.length" class="burn-foot">
          <span>新增 <b class="ok">+{{ code.overview?.additions ?? 0 }}</b> 行</span>
          <span>删除 <b class="warn">-{{ code.overview?.deletions ?? 0 }}</b> 行</span>
          <span>改动文件 <b>{{ code.overview?.changedFiles ?? 0 }}</b></span>
          <el-button link type="primary" size="small" style="margin-left:auto" @click="enrichCode">补齐改动明细</el-button>
        </div>
      </article>

      <article class="surface chart-card">
        <div class="card-head"><div><p class="kicker">CONTRIBUTORS</p><h2>作者贡献</h2></div><span class="caption">提交数 / 净增行</span></div>
        <v-chart v-if="code.authors?.length" class="chart" :option="authorOption" autoresize />
        <el-empty v-else description="暂无提交数据" :image-size="70" />
      </article>
    </section>

    <section class="chart-grid">
      <article class="surface chart-card">
        <div class="card-head"><div><p class="kicker">HOTSPOT</p><h2>模块改动热点</h2></div><span class="caption">改动量 TOP 10</span></div>
        <v-chart v-if="code.hotspot?.length" class="chart" :option="hotspotOption" autoresize />
        <el-empty v-else description="暂无文件级改动明细，点「补齐改动明细」采集" :image-size="70" />
      </article>

      <article class="surface chart-card">
        <div class="card-head">
          <div><p class="kicker">DELIVERY CYCLE</p><h2>需求交付周期</h2></div>
          <span class="caption">端到端均值 {{ cycle?.avgTotalDays ?? 0 }} 天</span>
        </div>
        <v-chart v-if="cycle?.stages?.length" class="chart" :option="cycleOption" autoresize />
        <el-empty v-else description="暂无状态流转数据" :image-size="70" />
        <div v-if="cycle?.bottleneck" class="burn-foot">
          <span>卡点环节：<b class="warn">{{ cycle.bottleneck }}</b>（均 {{ cycle.bottleneckDays }} 天）</span>
        </div>
      </article>
    </section>

    <section class="list-grid">
      <article class="surface list-card">
        <div class="card-head"><div><p class="kicker">SPRINTS</p><h2>迭代进展</h2></div><span class="caption">最近 4 个</span></div>
        <ul v-if="iterations.length" class="row-list">
          <li v-for="it in iterations" :key="it.iteration_id" class="row">
            <div class="row-head">
              <b>{{ it.iter_name }}</b>
              <span class="tag" :class="'tag-' + (it.status || '').toLowerCase()">{{ iterLabel(it.status) }}</span>
            </div>
            <p class="row-desc">{{ it.goal || '未填写迭代目标' }}</p>
            <div class="progress-line">
              <span class="progress-track"><i :style="{ width: (it.progress || 0) + '%' }"></i></span>
              <em>{{ it.progress || 0 }}%</em>
            </div>
          </li>
        </ul>
        <el-empty v-else description="暂无迭代" :image-size="70" />
      </article>

      <article class="surface list-card">
        <div class="card-head"><div><p class="kicker">RELEASES</p><h2>最近发布</h2></div><span class="caption">最近 5 个</span></div>
        <ul v-if="releases.length" class="row-list">
          <li v-for="r in releases" :key="r.release_id" class="row">
            <div class="row-head">
              <b class="ver">{{ r.version_no }}</b>
              <span>{{ r.title || '未命名版本' }}</span>
              <span class="tag" :class="'tag-' + (r.status || '').toLowerCase()">{{ releaseLabel(r.status) }}</span>
            </div>
            <p class="row-desc">{{ r.release_date || '未定档' }} · {{ envLabel(r.env) }} · {{ r.content || '—' }}</p>
          </li>
        </ul>
        <el-empty v-else description="暂无发布记录" :image-size="70" />
      </article>
    </section>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { Refresh, Document, Warning, Timer, Upload } from '@element-plus/icons-vue'
import CountUpValue from '@/components/CountUpValue.vue'
import MiniGaugeRing from '@/views/dashboard/components/MiniGaugeRing.vue'
import MiniPulseBars from '@/views/dashboard/components/MiniPulseBars.vue'
import MiniPingRings from '@/views/attendance/components/MiniPingRings.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart, PieChart, LineChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import VChart from 'vue-echarts'
import { pmsProjectListApi, rdmDevSummaryApi, rdmIterationsApi, rdmReleasesApi,
  rdmBurndownApi, rdmVelocityApi, rdmSnapshotApi, rdmConvergenceApi,
  rdmCycleApi, rdmCodeOverviewApi, rdmCodeAuthorsApi, rdmCodeHotspotApi, rdmCodeActivityApi, rdmCodeEnrichApi
} from '@/api/rdm'
import { ElMessage } from 'element-plus'
import { chartTheme } from '@/styles/chartTheme'
import { useSystemSettingsStore } from '@/stores/settings'

use([CanvasRenderer, BarChart, PieChart, LineChart, GridComponent, LegendComponent, TooltipComponent])

// 图表配色跟着主题走：深色主题下网格线、坐标轴文字、环形图描边都不再用浅色写死值
const settingsStore = useSystemSettingsStore()
const ct = computed(() => chartTheme(settingsStore.theme))

const projects = ref([])
const projectId = ref(null)
const s = ref({})
const iterations = ref([])
const allIterations = ref([])
const releases = ref([])
const allReleases = ref([])
const burn = ref({})
const burnIterationId = ref(null)
const velocityRows = ref([])
const conv = ref({})
const cycle = ref({})
const code = ref({ overview: {}, authors: [], hotspot: [], activity: [] })

/* 现代化图表配色：靛蓝/青/翠绿/琥珀/玫红 */
const C = { blue: '#6366f1', blueSoft: '#818cf8', cyan: '#06b6d4', green: '#10b981', amber: '#f59e0b', rose: '#f43f5e', violet: '#8b5cf6', slate: '#94a3b8', slateSoft: '#cbd5e1' }
/** 竖向渐变（折线面积） */
const fadeV = (rgb, from = .22, to = 0) => ({ type: 'linear', x: 0, y: 0, x2: 0, y2: 1, colorStops: [{ offset: 0, color: `rgba(${rgb},${from})` }, { offset: 1, color: `rgba(${rgb},${to})` }] })
/** 横向渐变（水平条形） */
const fadeH = (from, to) => ({ type: 'linear', x: 0, y: 0, x2: 1, y2: 0, colorStops: [{ offset: 0, color: from }, { offset: 1, color: to }] })
/** 条形图轨道底 */
const barTrack = { showBackground: true, backgroundStyle: { color: 'rgba(148,163,184,.14)', borderRadius: 7 } }

const REQ_COLORS = { DRAFT: '#cbd5e1', REVIEWING: '#a5b4fc', APPROVED: '#818cf8', DEV: '#6366f1', TESTING: '#06b6d4', DONE: '#10b981', REJECTED: '#f43f5e' }
const BUG_COLORS = { BLOCKER: '#f43f5e', CRITICAL: '#fb923c', MAJOR: '#fbbf24', MINOR: '#94a3b8', TRIVIAL: '#cbd5e1' }
const reqStatusLabel = (st) => ({ DRAFT: '草稿', REVIEWING: '评审中', APPROVED: '已批准', DEV: '开发中', TESTING: '测试中', DONE: '已完成', REJECTED: '已拒绝' }[st] || st)
const severityLabel = (sev) => ({ BLOCKER: '阻断', CRITICAL: '严重', MAJOR: '一般', MINOR: '轻微', TRIVIAL: '细微' }[sev] || sev)
const iterLabel = (st) => ({ PLANNING: '计划中', ACTIVE: '进行中', DONE: '已完成', CANCELED: '已取消' }[st] || st || '—')
const releaseLabel = (st) => ({ PLANNING: '计划中', RELEASED: '已发布', ROLLBACK: '已回滚' }[st] || st || '—')
const envLabel = (env) => ({ PROD: '生产', UAT: '预发', TEST: '测试', DEV: '开发' }[env] || env || '—')

const doneRate = computed(() => (s.value.reqTotal ? (s.value.reqDone || 0) / s.value.reqTotal : 0))

/* 卡片右侧迷你图数据：缺陷严重度构成 / 迭代脉冲节奏 / 已发布版本占比 */
const bugRatios = computed(() => {
  const order = ['BLOCKER', 'CRITICAL', 'MAJOR', 'MINOR', 'TRIVIAL']
  const map = new Map((s.value.bugBySeverity || []).map(r => [r.severity, Number(r.cnt || 0)]))
  const vals = order.map(k => map.get(k) || 0)
  const max = Math.max(...vals, 1)
  return vals.map(v => v / max)
})
const iterPulse = computed(() => Math.min(1, (Number(s.value.iterActive) || 0) / 3))
const releasedRatio = computed(() => {
  const total = Number(s.value.releaseTotal) || 0
  if (!total) return 0
  const done = (allReleases.value || []).filter(r => r.status === 'RELEASED').length
  return Math.min(1, done / total)
})

/** 卡片表面跟随光标的高光，与流程中心/首页同一套交互 */
function trackGlow(event) {
  const target = event.currentTarget
  if (!target) return
  const rect = target.getBoundingClientRect()
  target.style.setProperty('--mx', `${event.clientX - rect.left}px`)
  target.style.setProperty('--my', `${event.clientY - rect.top}px`)
}
function resetGlow(event) {
  const target = event.currentTarget
  target?.style.removeProperty('--mx')
  target?.style.removeProperty('--my')
}

const reqOption = computed(() => {
  const rows = (s.value.reqByStatus || []).filter(r => Number(r.cnt) > 0)
  if (!rows.length) return {}
  rows.sort((a, b) => b.cnt - a.cnt)
  return {
    grid: { left: 8, right: 34, top: 6, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    xAxis: { type: 'value', minInterval: 1, axisLabel: { color: ct.value.muted }, splitLine: { lineStyle: { color: ct.value.line } } },
    yAxis: { type: 'category', data: rows.map(r => reqStatusLabel(r.status)), axisLabel: { color: ct.value.text }, axisLine: { show: false }, axisTick: { show: false } },
    series: [{
      type: 'bar', barWidth: 14, ...barTrack,
      data: rows.map(r => ({ value: r.cnt, itemStyle: { color: REQ_COLORS[r.status] || C.blue, borderRadius: [0, 7, 7, 0] } })),
      label: { show: true, position: 'right', color: ct.value.text }
    }]
  }
})

const bugOpenTotal = computed(() => (s.value.bugBySeverity || []).filter(r => !['CLOSED', 'REJECTED'].includes(r.severity)).reduce((sum, r) => sum + Number(r.cnt || 0), 0))
const bugOption = computed(() => {
  const rows = (s.value.bugBySeverity || []).filter(r => !['CLOSED', 'REJECTED'].includes(r.severity) && Number(r.cnt) > 0)
  if (!rows.length) return {}
  return {
    tooltip: { trigger: 'item' },
    legend: { bottom: 0, icon: 'circle', itemWidth: 9, itemHeight: 9, textStyle: { color: ct.value.text } },
    series: [{
      type: 'pie', radius: ['56%', '78%'], center: ['50%', '44%'], padAngle: 3,
      itemStyle: { borderColor: ct.value.surface, borderWidth: 2, borderRadius: 8 },
      label: { show: false },
      emphasis: { scaleSize: 6 },
      data: rows.map(r => ({ name: severityLabel(r.severity), value: r.cnt, itemStyle: { color: BUG_COLORS[r.severity] || C.slate } }))
    }]
  }
})

async function loadBurndown() {
  if (!burnIterationId.value) return
  burn.value = await rdmBurndownApi(burnIterationId.value).catch(() => ({})) || {}
}
async function manualSnapshot() {
  await rdmSnapshotApi()
  ElMessage.success('已补录今日快照')
  await loadBurndown()
}

const burnSeries = computed(() => burn.value?.snapshots || [])
const burnOption = computed(() => {
  const snaps = burnSeries.value
  if (!snaps.length) return {}
  const actualDates = snaps.map(r => String(r.snapshot_date).slice(0, 10))
  const ideal = burn.value?.ideal || []
  const dates = [...new Set([...actualDates, ...ideal.map(r => r.date)])].sort()
  const actualMap = new Map(snaps.map(r => [String(r.snapshot_date).slice(0, 10), r.remaining_items]))
  const idealMap = new Map(ideal.map(r => [r.date, r.value]))
  return {
    grid: { left: 8, right: 16, top: 26, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis' },
    legend: { top: 0, itemWidth: 12, itemHeight: 8, textStyle: { color: ct.value.text, fontSize: 12 } },
    xAxis: { type: 'category', data: dates, boundaryGap: false,
      axisLabel: { color: ct.value.muted, fontSize: 11, formatter: (v) => v.slice(5) },
      axisLine: { lineStyle: { color: ct.value.line } }, axisTick: { show: false } },
    yAxis: { type: 'value', minInterval: 1, axisLabel: { color: ct.value.muted, fontSize: 11 }, splitLine: { lineStyle: { color: ct.value.line } } },
    series: [
      { name: '实际剩余', type: 'line', smooth: true, symbol: 'circle', symbolSize: 5,
        data: dates.map(d => actualMap.has(d) ? actualMap.get(d) : null),
        itemStyle: { color: C.blue }, lineStyle: { width: 3 }, areaStyle: { color: fadeV('99,102,241') } },
      { name: '理想剩余', type: 'line', smooth: false, symbol: 'none',
        data: dates.map(d => idealMap.has(d) ? idealMap.get(d) : null),
        lineStyle: { color: C.slate, type: 'dashed', width: 2 } }
    ]
  }
})

const velOption = computed(() => {
  const rows = [...velocityRows.value].reverse()
  if (!rows.length) return {}
  return {
    grid: { left: 8, right: 16, top: 26, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: { top: 0, itemWidth: 12, itemHeight: 8, textStyle: { color: ct.value.text, fontSize: 12 } },
    xAxis: { type: 'category', data: rows.map(r => r.iter_name),
      axisLabel: { color: ct.value.muted, fontSize: 11 }, axisTick: { show: false }, axisLine: { lineStyle: { color: ct.value.line } } },
    yAxis: { type: 'value', minInterval: 1, axisLabel: { color: ct.value.muted, fontSize: 11 }, splitLine: { lineStyle: { color: ct.value.line } } },
    series: [
      { name: '交付条目', type: 'bar', barWidth: 22, data: rows.map(r => r.delivered),
        itemStyle: { color: fadeH(C.blueSoft, C.blue), borderRadius: [6, 6, 0, 0] }, label: { show: true, position: 'top', color: ct.value.text, fontSize: 12 } },
      { name: '周均速率', type: 'line', smooth: true, symbol: 'circle', symbolSize: 5, data: rows.map(r => r.perWeek),
        itemStyle: { color: C.green }, lineStyle: { width: 3 } }
    ]
  }
})

const convPoints = computed(() => conv.value?.points || [])
const convOption = computed(() => {
  const pts = convPoints.value
  if (!pts.length) return {}
  return {
    grid: { left: 8, right: 16, top: 26, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis' },
    legend: { top: 0, itemWidth: 12, itemHeight: 8, textStyle: { color: ct.value.text, fontSize: 12 } },
    xAxis: { type: 'category', data: pts.map(p => p.date), boundaryGap: false,
      axisLabel: { color: ct.value.muted, fontSize: 11, formatter: (v) => v.slice(5) },
      axisLine: { lineStyle: { color: ct.value.line } }, axisTick: { show: false } },
    yAxis: { type: 'value', minInterval: 1, axisLabel: { color: ct.value.muted, fontSize: 11 }, splitLine: { lineStyle: { color: ct.value.line } } },
    series: [
      { name: '累计新增', type: 'line', smooth: true, symbol: 'none', data: pts.map(p => p.cumNew),
        itemStyle: { color: C.rose }, lineStyle: { width: 3 }, areaStyle: { color: fadeV('244,63,94', .16) } },
      { name: '累计关闭', type: 'line', smooth: true, symbol: 'none', data: pts.map(p => p.cumClosed),
        itemStyle: { color: C.green }, lineStyle: { width: 3 }, areaStyle: { color: fadeV('16,185,129', .16) } },
      { name: '未关闭存量', type: 'bar', barWidth: 8, data: pts.map(p => p.open),
        itemStyle: { color: 'rgba(245,158,11,.45)', borderRadius: [4, 4, 0, 0] } }
    ]
  }
})

const activityOption = computed(() => {
  const pts = code.value.activity || []
  if (!pts.length) return {}
  return {
    grid: { left: 8, right: 16, top: 26, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis' },
    legend: { top: 0, itemWidth: 12, itemHeight: 8, textStyle: { color: ct.value.text, fontSize: 12 } },
    xAxis: { type: 'category', data: pts.map(p => p.date), boundaryGap: false,
      axisLabel: { color: ct.value.muted, fontSize: 11, formatter: (v) => v.slice(5) },
      axisLine: { lineStyle: { color: ct.value.line } }, axisTick: { show: false } },
    yAxis: [
      { type: 'value', minInterval: 1, axisLabel: { color: ct.value.muted, fontSize: 11 }, splitLine: { lineStyle: { color: ct.value.line } } },
      { type: 'value', axisLabel: { color: ct.value.muted, fontSize: 11 }, splitLine: { show: false } }
    ],
    series: [
      { name: '提交数', type: 'bar', barWidth: 8, data: pts.map(p => p.commits), itemStyle: { color: fadeH(C.blueSoft, C.blue), borderRadius: [4, 4, 0, 0] } },
      { name: '改动行数', type: 'line', smooth: true, symbol: 'none', yAxisIndex: 1,
        data: pts.map(p => p.churn), itemStyle: { color: C.cyan }, lineStyle: { width: 3 }, areaStyle: { color: fadeV('6,182,212', .16) } }
    ]
  }
})

const authorOption = computed(() => {
  const rows = code.value.authors || []
  if (!rows.length) return {}
  return {
    grid: { left: 8, right: 40, top: 6, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' },
      formatter: (p) => `${p[0].name}<br/>提交 ${p[0].value} 次<br/>净增行 ${rows[p[0].dataIndex]?.netLines ?? 0}` },
    xAxis: { type: 'value', minInterval: 1, axisLabel: { color: ct.value.muted, fontSize: 11 }, splitLine: { lineStyle: { color: ct.value.line } } },
    yAxis: { type: 'category', inverse: true, data: rows.map(r => r.author),
      axisLabel: { color: ct.value.text, fontSize: 11 }, axisLine: { show: false }, axisTick: { show: false } },
    series: [{
      type: 'bar', barWidth: 12, ...barTrack, data: rows.map(r => r.commits),
      itemStyle: { color: fadeH(C.blueSoft, C.blue), borderRadius: [0, 6, 6, 0] },
      label: { show: true, position: 'right', color: ct.value.text, fontSize: 11 }
    }]
  }
})

const hotspotOption = computed(() => {
  const rows = [...(code.value.hotspot || [])].reverse()
  if (!rows.length) return {}
  return {
    grid: { left: 8, right: 34, top: 6, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' },
      formatter: (p) => `${p[0].name}<br/>改动量 ${p[0].value} 行<br/>改动 ${rows[p[0].dataIndex]?.changes ?? 0} 次` },
    xAxis: { type: 'value', axisLabel: { color: ct.value.muted, fontSize: 11 }, splitLine: { lineStyle: { color: ct.value.line } } },
    yAxis: { type: 'category', data: rows.map(r => r.module),
      axisLabel: { color: ct.value.text, fontSize: 11, formatter: (v) => String(v).length > 16 ? String(v).slice(0, 16) + '…' : v },
      axisLine: { show: false }, axisTick: { show: false } },
    series: [{
      type: 'bar', barWidth: 12, ...barTrack, data: rows.map(r => r.churn),
      itemStyle: { color: (p) => [C.rose, C.amber, '#fbbf24', C.blue][Math.min(p.dataIndex, 3)], borderRadius: [0, 6, 6, 0] },
      label: { show: true, position: 'right', color: ct.value.text, fontSize: 11 }
    }]
  }
})

const cycleOption = computed(() => {
  const rows = [...(cycle.value?.stages || [])].reverse()
  if (!rows.length) return {}
  return {
    grid: { left: 8, right: 34, top: 6, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' },
      formatter: (p) => `${p[0].name}<br/>平均 ${p[0].value} 天<br/>样本 ${rows[p[0].dataIndex]?.samples ?? 0} 条` },
    xAxis: { type: 'value', axisLabel: { color: ct.value.muted, fontSize: 11 }, splitLine: { lineStyle: { color: ct.value.line } } },
    yAxis: { type: 'category', data: rows.map(r => r.label),
      axisLabel: { color: ct.value.text, fontSize: 11 }, axisLine: { show: false }, axisTick: { show: false } },
    series: [{
      type: 'bar', barWidth: 14, ...barTrack, data: rows.map(r => r.avgDays),
      itemStyle: { color: (p) => p.dataIndex === rows.length - 1 ? C.rose : fadeH(C.blueSoft, C.blue), borderRadius: [0, 7, 7, 0] },
      label: { show: true, position: 'right', color: ct.value.text, fontSize: 11, formatter: '{c} 天' }
    }]
  }
})

async function enrichCode() {
  const r = await rdmCodeEnrichApi()
  ElMessage.success(`已补齐 ${r?.enriched ?? 0} 条提交的改动明细`)
  await loadCode()
}

async function loadCode() {
  const params = projectId.value ? { projectId: projectId.value } : {}
  const [ov, au, hs, ac] = await Promise.all([
    rdmCodeOverviewApi(params).catch(() => ({})),
    rdmCodeAuthorsApi(params).catch(() => []),
    rdmCodeHotspotApi(params).catch(() => []),
    rdmCodeActivityApi(params).catch(() => [])
  ])
  code.value = { overview: ov || {}, authors: au || [], hotspot: hs || [], activity: ac || [] }
}

async function loadAll() {
  const params = projectId.value ? { projectId: projectId.value } : {}
  const [summary, iters, rels, vel, convergence, cyc] = await Promise.all([
    rdmDevSummaryApi(params).catch(() => ({})),
    rdmIterationsApi(params).catch(() => []),
    rdmReleasesApi(params).catch(() => []),
    rdmVelocityApi(params).catch(() => []),
    rdmConvergenceApi(params).catch(() => ({})),
    rdmCycleApi(params).catch(() => ({}))
  ])
  conv.value = convergence || {}
  cycle.value = cyc || {}
  s.value = summary || {}
  const iters2 = Array.isArray(iters) ? iters : (iters?.records || [])
  const sorted = [...iters2].sort((a, b) => String(b.start_date || '').localeCompare(String(a.start_date || '')))
  allIterations.value = sorted
  iterations.value = sorted.slice(0, 4)
  const rels2 = Array.isArray(rels) ? rels : (rels?.records || [])
  allReleases.value = rels2
  releases.value = rels2.sort((a, b) => String(b.release_date || '').localeCompare(String(a.release_date || ''))).slice(0, 5)
  velocityRows.value = Array.isArray(vel) ? vel.slice(0, 6) : []

  if (!sorted.some(it => it.iteration_id === burnIterationId.value)) {
    burnIterationId.value = sorted[0]?.iteration_id || null
  }
  await Promise.all([loadBurndown(), loadCode()])
}

onMounted(async () => {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  await loadAll()
})
</script>

<style scoped>
.dev-board { display: flex; flex-direction: column; gap: 16px; }
.board-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 12px; }
.kicker { margin: 0 0 4px; font-size: 11px; font-weight: 700; letter-spacing: 1.1px; color: #93a0b5; }
.board-head h1 { margin: 0; font-size: 26px; font-weight: 700; color: #223047; }
.head-tools { display: flex; align-items: center; gap: 10px; }

.surface { background: #fff; border: 1px solid #e8edf3; border-radius: 14px; box-shadow: 0 1px 2px rgba(16, 42, 83, .04); }

.metric-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 14px; }
/* 与流程中心同一套统计卡：入场滑升 + 常驻柔光漂移 + 光标跟随高光 */
.stat-card {
  position: relative;
  display: flex;
  align-items: center;
  gap: 14px;
  min-height: 118px;
  padding: 16px 18px;
  overflow: hidden;
  background: #fff;
  border: 1px solid #e8edf3;
  border-radius: 14px;
  box-shadow: 0 1px 2px rgba(16, 42, 83, .04);
  transition: border-color .2s, box-shadow .2s, transform .2s;
  animation: stat-rise .5s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i, 0) * 80ms);
}
.stat-card:hover { border-color: #c9dcf8; box-shadow: 0 8px 22px rgba(33, 56, 93, .08); transform: translateY(-2px); }
.stat-card.req { --tone: #6366f1; }
.stat-card.bug { --tone: #f43f5e; }
.stat-card.iter { --tone: #10b981; }
.stat-card.rel { --tone: #8b5cf6; }
@keyframes stat-rise {
  from { opacity: 0; translate: 0 14px; }
  to { opacity: 1; translate: 0 0; }
}
.stat-glow { position: absolute; inset: 0; border-radius: inherit; overflow: hidden; pointer-events: none; }
.stat-glow::before {
  content: '';
  position: absolute;
  left: -20%;
  top: -55%;
  width: 140%;
  height: 210%;
  background: radial-gradient(closest-side, color-mix(in srgb, var(--tone) 11%, transparent), transparent 72%);
  animation: glow-drift 7s ease-in-out infinite;
  animation-delay: calc(var(--i) * 900ms);
  will-change: transform, opacity;
}
@keyframes glow-drift {
  0% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
  30% { transform: translate3d(13%, -9%, 0) scale(1.2); opacity: 1; }
  62% { transform: translate3d(17%, 5%, 0) scale(1.05); opacity: .74; }
  100% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
}
.stat-glow::after {
  content: '';
  position: absolute;
  inset: 0;
  opacity: 0;
  background: radial-gradient(190px circle at var(--mx, 50%) var(--my, 50%), color-mix(in srgb, var(--tone) 16%, transparent), transparent 66%);
  transition: opacity .3s ease;
}
.stat-card:hover .stat-glow::after { opacity: 1; }
.info, .stat-viz { position: relative; z-index: 1; }
.stat-icon {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 48px;
  height: 48px;
  flex: 0 0 48px;
  border-radius: 8px;
  background: color-mix(in srgb, var(--tone) 13%, #fff);
  color: var(--tone);
  font-size: 23px;
}
.stat-viz { position: relative; display: grid; place-items: center; flex: 0 0 auto; margin-left: auto; padding-left: 10px; }
.info .num { color: #1d2b4d; font-size: 27px; font-weight: 700; line-height: 1.1; font-variant-numeric: tabular-nums; transition: color .24s ease; }
.info .title { margin-top: 7px; color: #71809a; font-size: 13px; }
.info .note { margin: 4px 0 0; font-size: 11px; color: #93a0b5; }
.stat-card:hover .info .num { color: var(--tone); }
@media (max-width: 768px) { .stat-viz { display: none; } }
@media (prefers-reduced-motion: reduce) {
  .stat-card { animation: none !important; }
  .stat-card, .info .num { transition: none !important; }
  .stat-glow::before { animation: none; transform: translate3d(-16%, 7%, 0); opacity: .85; }
}

.chart-grid, .list-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
/* 首页同款：底线画在整个板块容器上（见 index.scss 的 dev-board 规则，特异性需压过 no-shell），
   左右两栏共享同一条贯穿横线；栏间竖线画在 gap 正中，上下留空隙（span-2 整行卡不画竖线） */
.chart-grid > .surface, .list-grid > .surface { position: relative; }
.chart-grid > .surface + .surface::before, .list-grid > .surface + .surface::before {
  content: ''; position: absolute; left: -7px; top: 0; bottom: 14px; width: 1px;
  background: var(--oa-border); pointer-events: none;
}
.chart-card, .list-card { padding: 16px 18px; }
.card-head { display: flex; align-items: flex-end; justify-content: space-between; margin-bottom: 12px; }
.card-head h2 { margin: 0; font-size: 15px; font-weight: 600; color: #223047; }
.caption { font-size: 12px; color: #93a0b5; }
.chart { height: 250px; }
.burn-foot { display: flex; align-items: center; gap: 14px; flex-wrap: wrap; margin-top: 8px; font-size: 12px; color: #6b7789; }
.burn-foot b { color: #223047; }
.burn-foot .warn, .burn-foot b.warn { color: #f43f5e; }
.burn-foot .ok { color: #10b981; }
.span-2 { grid-column: 1 / -1; }

.row-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 4px; }
.row { padding: 10px 0; border-bottom: 1px solid #f1f4f9; }
.row:last-child { border-bottom: 0; }
.row-head { display: flex; align-items: center; gap: 8px; }
.row-head b { font-size: 14px; color: #223047; }
.row-head span:not(.tag) { font-size: 13px; color: #6b7789; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.ver { font-family: Consolas, monospace; }
.row-desc { margin: 4px 0 0; font-size: 12px; color: #93a0b5; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.progress-line { display: flex; align-items: center; gap: 10px; margin-top: 8px; }
.progress-track { flex: 1; height: 6px; border-radius: 3px; background: #eef1f6; overflow: hidden; }
.progress-track i { display: block; height: 100%; border-radius: 3px; background: linear-gradient(90deg, #6366f1, #06b6d4); }
.progress-line em { font-style: normal; font-size: 12px; color: #4b5568; min-width: 34px; text-align: right; }

.tag { flex-shrink: 0; margin-left: auto; padding: 1px 8px; border-radius: 10px; font-size: 11px; line-height: 18px; background: #eef1f6; color: #6b7789; }
.tag-active, .tag-released { background: #e4f5ec; color: #188653; }
.tag-done { background: #e7f0fb; color: #2f7de1; }
.tag-rollback { background: #fdeaea; color: #c53b46; }
.tag-blocker { background: #fdeaea; color: #c53b46; }

@media (max-width: 1100px) {
  .metric-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .chart-grid, .list-grid { grid-template-columns: 1fr; }
  /* 单列堆叠时竖线隐藏，各卡间距拉开 */
  .chart-grid > .surface + .surface::before, .list-grid > .surface + .surface::before { display: none; }
  .chart-grid > .surface + .surface, .list-grid > .surface + .surface { margin-top: 24px; }
}
</style>
