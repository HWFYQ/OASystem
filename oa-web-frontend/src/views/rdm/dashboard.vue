<template>
  <div class="rdm-page">
    <!-- 经营指标：动效与流程中心一致（错峰入场 + 常驻柔光漂移 + 光标追随高光），
         12 个指标各配一种形态的动效图，颜色从 --tone 派生 -->
    <el-row :gutter="12" class="dash-stats">
      <el-col v-for="(card, index) in cards" :key="card.key" :xs="12" :sm="8" :md="6" :lg="4" :xl="4">
        <div class="stat-card dash-card" :class="card.tone" :style="{ '--i': index }"
             @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><component :is="card.icon" /></el-icon></span>
          <div class="info">
            <div class="num">
              <CountUpValue :value="card.value" :decimals="card.decimals || 0" />
              <em v-if="card.unit">{{ card.unit }}</em>
            </div>
            <div class="title">{{ card.title }}</div>
            <div class="hint">{{ card.hint }}</div>
          </div>
          <div class="stat-viz"><component :is="card.viz.comp" v-bind="card.viz.props" /></div>
        </div>
      </el-col>
    </el-row>

    <el-row :gutter="12" style="margin-top: 12px">
      <el-col :span="14">
        <el-card shadow="never">
          <template #header>项目交付与收款排行</template>
          <el-table :data="ranking" border size="small" height="360">
            <el-table-column prop="projectName" label="项目" min-width="170" show-overflow-tooltip />
            <el-table-column prop="managerName" label="项目经理" width="100" />
            <el-table-column label="进度" width="110">
              <template #default="{ row }">
                <el-progress :percentage="Number(row.progressPercent || 0)" :stroke-width="8" />
              </template>
            </el-table-column>
            <el-table-column label="需求(完成/总数)" width="130" align="center">
              <template #default="{ row }">
                <span class="rdm-success">{{ row.requirementDone ?? 0 }}</span>
                / {{ row.requirementTotal ?? 0 }}
              </template>
            </el-table-column>
            <el-table-column label="未关闭缺陷" width="110" align="center">
              <template #default="{ row }">
                <span :class="Number(row.bugOpen) > 0 ? 'rdm-danger' : ''">{{ row.bugOpen ?? 0 }}</span>
              </template>
            </el-table-column>
            <el-table-column label="已收款(元)" width="130" align="right">
              <template #default="{ row }">{{ money(row.receivedAmount) }}</template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>
      <el-col :span="10">
        <el-card shadow="never">
          <template #header>需求状态分布</template>
          <div ref="pieRef" style="height: 360px"></div>
        </el-card>
      </el-col>
    </el-row>

    <el-card shadow="never" style="margin-top: 12px">
      <template #header>到期提醒（合同到期 / 应收未收，天数由后端计算）</template>
      <el-table :data="reminders" border size="small">
        <el-table-column label="类型" width="120">
          <template #default="{ row }">{{ row.type === 'CONTRACT_DUE' ? '合同到期' : '应收未收' }}</template>
        </el-table-column>
        <el-table-column prop="project_name" label="项目" min-width="180" show-overflow-tooltip />
        <el-table-column prop="title" label="事项" min-width="200" show-overflow-tooltip />
        <el-table-column prop="due_date" label="到期日" width="120" />
        <el-table-column label="剩余天数" width="100" align="right">
          <template #default="{ row }">
            <span :class="Number(row.days_left) < 0 ? 'rdm-danger' : ''">{{ row.days_left }}</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, nextTick, watch } from 'vue'
import * as echarts from 'echarts'
import {
  FolderOpened, Loading, Tickets, Money, Timer, Document, CircleCheck,
  WarningFilled, Stopwatch, Refresh, List, TrendCharts
} from '@element-plus/icons-vue'
import CountUpValue from '@/components/CountUpValue.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import MiniPulseBars from '@/views/dashboard/components/MiniPulseBars.vue'
import MiniGaugeRing from '@/views/dashboard/components/MiniGaugeRing.vue'
import MiniRadialRings from '@/views/process/components/MiniRadialRings.vue'
import MiniRunnerTrack from '@/views/rdm/components/MiniRunnerTrack.vue'
import MiniDotMatrix from '@/views/process/components/MiniDotMatrix.vue'
import MiniTrendLine from '@/views/process/components/MiniTrendLine.vue'
import MiniHexComb from '@/views/rdm/components/MiniHexComb.vue'
import MiniPingRings from '@/views/attendance/components/MiniPingRings.vue'
import MiniDropStreaks from '@/views/attendance/components/MiniDropStreaks.vue'
import MiniRippleSplit from '@/views/rdm/components/MiniRippleSplit.vue'
import MiniGaugeMeter from '@/views/process/components/MiniGaugeMeter.vue'
import {
  pmsOverviewApi,
  pmsRankingApi,
  pmsRequirementStructureApi,
  pmsRemindersApi
} from '@/api/rdm'
import { chartTheme } from '@/styles/chartTheme'
import { useSystemSettingsStore } from '@/stores/settings'

const settingsStore = useSystemSettingsStore()
const ct = computed(() => chartTheme(settingsStore.theme))

const overview = ref({})
const ranking = ref([])
const structure = ref([])
const reminders = ref([])
const pieRef = ref(null)

// 需求状态字典，后端返回的是枚举码
const REQ_STATUS = {
  DRAFT: '草稿',
  REVIEW: '评审中',
  APPROVED: '已批准',
  DEV: '开发中',
  TEST: '测试中',
  DONE: '已完成'
}

const money = (v) => (v === null || v === undefined) ? '-' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const wan = (v) => (v === null || v === undefined) ? '-' : (Number(v) / 10000).toFixed(2) + ' 万'

const num = (v) => Number(v) || 0
const pct = (a, b) => (Number(b) || 0) > 0 ? Math.round((Number(a) || 0) / Number(b) * 100) : 0
/* 卡片数字要滚动计数，金额统一折算成万元的纯数值 */
const wanNum = (v) => Number(((Number(v) || 0) / 10000).toFixed(2))
/* 迷你图多数按「7 份」取数（近 7 天 / 前 7 个），不足补 0，超出截断 */
const take7 = (arr) => Array.from({ length: 7 }, (_, i) => num((arr || [])[i]))

/**
 * 12 个经营指标合成一组卡片：
 * 注意波浪球写死了亮色球体 + 白色浪条，在深蓝主题下会顶出来一个白亮圆，因此这里避开它。
 * 每张卡的图都挑了和指标本身说得通的形态——
 * 合同回款用环、应收占比用跑道、缺陷用蜂巢（有货就亮）、完成率用指针表盘。
 */
const cards = computed(() => {
  const o = overview.value
  const total = num(o.projectCount)
  const active = num(o.activeCount)
  const contract = num(o.contractTotal)
  const received = num(o.receivedTotal)
  const receivable = num(o.receivableTotal)
  const reqTotal = num(o.requirementTotal)
  const reqDone = num(o.requirementDone)
  const bugTotal = num(o.bugTotal)
  const bugOpen = num(o.bugOpen)
  const iteration = num(o.iterationActive)
  const cases = num(o.testCaseTotal)
  const rank = ranking.value || []
  return [
    {
      key: 'project', tone: 'is-blue', icon: FolderOpened, title: '项目总数',
      value: total, hint: `在建 ${active} 个`,
      viz: { comp: MiniStackBlocks, props: { ratio: total ? active / total : 0, segments: 5, color: '#2878f0' } }
    },
    {
      key: 'active', tone: 'is-cyan', icon: Loading, title: '在建项目',
      value: active, hint: total ? `占总项目 ${pct(active, total)}%` : '暂无项目',
      viz: { comp: MiniPulseBars, props: { ratios: take7(rank.map(r => r.progressPercent / 100)), color: '#0ca5c4', active: active > 0 } }
    },
    {
      key: 'contract', tone: 'is-purple', icon: Tickets, title: '合同总额',
      value: wanNum(contract), unit: ' 万元', decimals: 2, hint: `已回款 ${pct(received, contract)}%`,
      viz: { comp: MiniGaugeRing, props: { ratio: contract ? received / contract : 0, color: '#7465d6' } }
    },
    {
      key: 'received', tone: 'is-green', icon: Money, title: '已收款',
      value: wanNum(received), unit: ' 万元', decimals: 2, hint: `占合同额 ${pct(received, contract)}%`,
      viz: { comp: MiniRadialRings, props: { done: received, pending: receivable, color: '#21a881', pendingColor: '#e8681a' } }
    },
    {
      key: 'receivable', tone: 'is-orange', icon: Timer, title: '应收未收',
      value: wanNum(receivable), unit: ' 万元', decimals: 2, hint: receivable ? '待催收' : '暂无应收',
      viz: { comp: MiniRunnerTrack, props: { ratio: (received + receivable) ? receivable / (received + receivable) : 0, color: '#e8681a' } }
    },
    {
      key: 'requirement', tone: 'is-indigo', icon: Document, title: '需求总数',
      value: reqTotal, hint: `完成率 ${pct(reqDone, reqTotal)}%`,
      viz: { comp: MiniDotMatrix, props: { values: take7(rank.map(r => r.requirementTotal)), color: '#6366f1' } }
    },
    {
      key: 'requirementDone', tone: 'is-teal', icon: CircleCheck, title: '已完成需求',
      value: reqDone, hint: `共 ${reqTotal} 条需求`,
      viz: { comp: MiniTrendLine, props: { values: take7(rank.map(r => r.requirementDone)), color: '#12a37f' } }
    },
    {
      key: 'bug', tone: 'is-red', icon: WarningFilled, title: '缺陷总数',
      value: bugTotal, hint: `待解决 ${bugOpen} 个`,
      viz: { comp: MiniHexComb, props: { active: bugTotal > 0, color: '#f56c6c' } }
    },
    {
      key: 'bugOpen', tone: 'is-rose', icon: Stopwatch, title: '待解决缺陷',
      value: bugOpen, hint: bugOpen > 0 ? '待排期处理' : '已全部关闭',
      viz: { comp: MiniPingRings, props: { ratio: bugTotal ? bugOpen / bugTotal : 0, color: '#e0455f' } }
    },
    {
      key: 'iteration', tone: 'is-sky', icon: Refresh, title: '进行中迭代',
      value: iteration, hint: iteration ? '正在推进' : '暂无进行中迭代',
      viz: { comp: MiniDropStreaks, props: { ratio: 1, active: iteration > 0, color: '#36a3e8' } }
    },
    {
      key: 'testCase', tone: 'is-lime', icon: List, title: '测试用例',
      value: cases, hint: '累计用例数',
      viz: { comp: MiniRippleSplit, props: { active: cases > 0, color: '#7cb305' } }
    },
    {
      key: 'doneRate', tone: 'is-amber', icon: TrendCharts, title: '需求完成率',
      value: reqTotal ? Number((reqDone / reqTotal * 100).toFixed(1)) : 0, unit: ' %', decimals: 1,
      hint: `${reqDone} / ${reqTotal}`,
      viz: { comp: MiniGaugeMeter, props: { value: reqDone, peak: reqTotal, color: '#e79a24' } }
    }
  ]
})

/* 光标位置写进 CSS 变量，::after 用它定位高光圆心 */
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

function renderPie() {
  if (!pieRef.value) return
  const chart = echarts.init(pieRef.value)
  chart.setOption({
    color: ct.value.colors,
    tooltip: { trigger: 'item' },
    legend: { bottom: 0, textStyle: { color: ct.value.muted } },
    series: [{
      type: 'pie', radius: ['40%', '68%'],
      label: { formatter: '{b}\n{d}%', color: ct.value.text },
      itemStyle: { borderColor: ct.value.surface, borderWidth: 2 },
      data: structure.value.map(s => ({
        name: REQ_STATUS[s.status] || s.status,
        value: Number(s.total)
      }))
    }]
  })
  pieChart = chart
}
let pieChart = null
// 切换主题时重绘，避免图表停留在上一套配色
watch(() => settingsStore.theme, () => { pieChart?.dispose(); pieChart = null; renderPie() })

onMounted(async () => {
  overview.value = await pmsOverviewApi() || {}
  ranking.value = await pmsRankingApi() || []
  reminders.value = await pmsRemindersApi() || []
  structure.value = await pmsRequirementStructureApi() || []
  await nextTick()
  renderPie()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.rdm-danger { color: #f56c6c; }
.rdm-success { color: #67c23a; }

/* ---- 统计卡：错峰上滑 + 常驻柔光漂移 + 光标追随高光，与流程中心一致 ---- */
.stat-card {
  position: relative; display: flex; align-items: center; gap: 14px;
  min-height: 118px; margin-bottom: 16px; padding: 18px 20px; overflow: hidden;
  background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 10px;
  box-shadow: 0 5px 18px var(--oa-shadow, rgba(33, 56, 93, .035));
  transition: border-color .2s, box-shadow .2s, transform .2s;
  animation: stat-rise .5s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i, 0) * 80ms);
}
.stat-card:hover {
  border-color: color-mix(in srgb, var(--tone) 40%, var(--oa-border));
  box-shadow: 0 8px 22px var(--oa-shadow, rgba(33, 56, 93, .08));
  transform: translateY(-2px);
}
.info, .stat-viz { position: relative; z-index: 1; }

@keyframes stat-rise {
  from { opacity: 0; translate: 0 14px; }
  to { opacity: 1; translate: 0 0; }
}

/* 常驻柔光：不依赖鼠标，用本卡色调持续漂移 + 呼吸 */
.stat-glow { position: absolute; inset: 0; border-radius: inherit; overflow: hidden; pointer-events: none; }
.stat-glow::before {
  content: ''; position: absolute; left: -20%; top: -55%; width: 140%; height: 210%;
  background: radial-gradient(closest-side, color-mix(in srgb, var(--tone) 14%, transparent), transparent 72%);
  animation: glow-drift 7s ease-in-out infinite; animation-delay: calc(var(--i) * 900ms);
  will-change: transform, opacity;
}
@keyframes glow-drift {
  0% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
  30% { transform: translate3d(13%, -9%, 0) scale(1.2); opacity: 1; }
  62% { transform: translate3d(17%, 5%, 0) scale(1.05); opacity: .74; }
  100% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
}
/* 悬停时再叠一层跟随光标的高光，常驻光由动画自己控制 */
.stat-glow::after {
  content: ''; position: absolute; inset: 0; opacity: 0;
  background: radial-gradient(190px circle at var(--mx, 50%) var(--my, 50%),
              color-mix(in srgb, var(--tone) 18%, transparent), transparent 66%);
  transition: opacity .3s ease;
}
.stat-card:hover .stat-glow::after { opacity: 1; }

.stat-icon {
  position: relative; display: inline-flex; align-items: center; justify-content: center;
  width: 48px; height: 48px; flex: 0 0 48px; border-radius: 8px;
  background: color-mix(in srgb, var(--tone) 14%, var(--oa-surface)); color: var(--tone); font-size: 23px;
}
.stat-card .info .num {
  color: var(--oa-text); font-size: 27px; font-weight: 700; line-height: 1.1;
  font-variant-numeric: tabular-nums; transition: color .24s ease;
}
.stat-card .info .num em { margin-left: 2px; font-size: 14px; font-style: normal; font-weight: 600; color: var(--oa-muted); }
.stat-card .info .title { margin-top: 7px; color: var(--oa-muted); font-size: 13px; }
.stat-card .info .hint { margin-top: 3px; color: var(--oa-muted); font-size: 12px; opacity: .85; }
.stat-card:hover .info .num { color: var(--tone); }

/* ---- 看板有 12 个指标，用紧凑版 deque 布局 ----------
   迷你图缩到右上角浮动，不占横向空间，否则一行排不下这么窄的卡 */
.dash-card { min-height: 98px; margin-bottom: 12px; padding: 12px 14px; gap: 10px; border-radius: 8px; }
.dash-card .stat-icon { width: 38px; height: 38px; flex-basis: 38px; border-radius: 7px; font-size: 18px; }
.dash-card .info { min-width: 0; padding-right: 42px; }
.dash-card .info .num { font-size: 20px; }
.dash-card .info .num em { font-size: 12px; }
.dash-card .info .title { margin-top: 4px; font-size: 12px; }
.dash-card .info .hint { margin-top: 2px; font-size: 11px; }
.dash-card .stat-viz {
  position: absolute; right: 10px; top: 10px; margin: 0; padding: 0;
  transform: scale(.56); transform-origin: top right; opacity: .92; pointer-events: none;
}

/* ---- 12 张卡各自的色调 ---- */
.stat-card.is-blue { --tone: #2878f0; }
.stat-card.is-cyan { --tone: #0ca5c4; }
.stat-card.is-purple { --tone: #7465d6; }
.stat-card.is-green { --tone: #21a881; }
.stat-card.is-orange { --tone: #e8681a; }
.stat-card.is-indigo { --tone: #6366f1; }
.stat-card.is-teal { --tone: #12a37f; }
.stat-card.is-red { --tone: #f56c6c; }
.stat-card.is-rose { --tone: #e0455f; }
.stat-card.is-sky { --tone: #36a3e8; }
.stat-card.is-lime { --tone: #7cb305; }
.stat-card.is-amber { --tone: #e79a24; }

/* 迷你图有两种写法：预留了 --mini-* 变量的走变量（只影响未点亮部分，不破坏点亮逻辑），
   写死深色的用 :deep 覆盖。否则暗色主题下轨道和读数会陷进深色卡片里看不见。 */
.stat-viz {
  position: relative; display: grid; place-items: center; flex: 0 0 auto; margin-left: auto; padding-left: 10px;
  --mini-track: var(--oa-border);
  --mini-cell: var(--oa-border);
  --mini-value: var(--oa-text);
  --mini-value-unit: var(--oa-muted);
  --mini-needle: var(--oa-text);
}
.stat-viz :deep(.pct) { color: var(--oa-text); }
.stat-viz :deep(.pct i) { color: var(--oa-muted); }
.stat-viz :deep(.percent) { color: var(--oa-text); }
.stat-viz :deep(.percent i) { color: var(--oa-muted); }
.stat-viz :deep(.track) { stroke: var(--oa-border); }
.stat-viz :deep(.needle line) { stroke: var(--oa-text); }
.stat-viz :deep(.hub) { fill: var(--oa-text); }
.stat-viz :deep(.rail) { background: var(--oa-border); }
.stat-viz :deep(.mark.end) { background: var(--oa-border); }

@media (max-width: 768px) { .stat-viz { display: none; } .dash-card .info { padding-right: 0; } }
@media (prefers-reduced-motion: reduce) {
  /* 只关入场与过渡；常驻柔光降级为静态保留，颜色不该消失 */
  .stat-card { animation: none !important; }
  .stat-card, .info .num { transition: none !important; }
  .stat-glow::before { animation: none; transform: translate3d(-16%, 7%, 0); opacity: .85; }
}
</style>
