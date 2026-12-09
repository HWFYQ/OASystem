<template>
  <div class="cockpit">
    <!-- 提醒 -->
    <section class="alert-bar">
      <div v-for="a in alerts" :key="a.code" class="alert-item" :class="'lv-' + a.level" @click="a.route && router.push(a.route)">
        <span class="a-dot"></span>
        <div class="a-body">
          <div class="a-title">{{ a.title }}</div>
          <div class="a-msg">{{ a.message }}</div>
        </div>
        <span v-if="a.route" class="a-go">去处理</span>
      </div>
    </section>

    <!-- 核心指标 -->
    <section class="metric-grid">
      <article class="m-card">
        <div class="m-label">在手合同</div>
        <div class="m-value">{{ money(ov.contractTotal) }}</div>
        <div class="m-sub">原值 {{ money(ov.contractBase) }} · 变更 {{ money(ov.changeTotal) }}</div>
      </article>
      <article class="m-card">
        <div class="m-label">已确认收入</div>
        <div class="m-value">{{ money(ov.receivableTotal) }}</div>
        <div class="m-sub" :class="{ danger: Number(ov.unbilled) > 0 }">
          未建应收 {{ money(ov.unbilled) }}
        </div>
      </article>
      <article class="m-card">
        <div class="m-label">已回款</div>
        <div class="m-value ok">{{ money(ov.receivedTotal) }}</div>
        <div class="m-sub">回款率 {{ pct(ov.receiveRate) }}</div>
      </article>
      <article class="m-card">
        <div class="m-label">已发生成本</div>
        <div class="m-value">{{ money(ov.costTotal) }}</div>
        <div class="m-sub">
          预算执行 {{ pct(ov.budgetUsage) }}
          <span v-if="Number(ov.budgetUsage) > 1" class="danger">（已超预算）</span>
        </div>
      </article>
      <article class="m-card">
        <div class="m-label">合同毛利</div>
        <div class="m-value" :class="Number(ov.grossProfit) >= 0 ? 'good' : 'danger'">
          {{ money(ov.grossProfit) }}
        </div>
        <div class="m-sub">毛利率 {{ pct(ov.grossRate) }}</div>
      </article>
      <article class="m-card">
        <div class="m-label">提成负债</div>
        <div class="m-value warn">{{ money(ov.commissionLiability) }}</div>
        <div class="m-sub">已批准未发放</div>
      </article>
    </section>

    <!-- 图表 -->
    <section class="chart-row">
      <el-card shadow="never" class="chart-card">
        <div class="card-head">
          <span class="card-title">成本 / 回款 / 新增应收</span>
          <el-radio-group v-model="months" size="small" @change="loadTrend">
            <el-radio-button :value="6">近 6 月</el-radio-button>
            <el-radio-button :value="12">近 12 月</el-radio-button>
          </el-radio-group>
        </div>
        <div class="card-hint">
          成本先发生、收入按里程碑确认、回款再滞后一步。成本线长期压在收入线上，说明项目在垫钱做。
        </div>
        <v-chart class="chart" :option="trendOption" autoresize />
      </el-card>

      <el-card shadow="never" class="chart-card">
        <div class="card-head">
          <span class="card-title">质保金到期日历</span>
          <span class="card-extra">未来 6 个月应收质保 {{ money(retention.totalReceivable) }}</span>
        </div>
        <div class="card-hint">质保金到期才谈得上要钱，压在账上越久越难收。</div>
        <v-chart class="chart" :option="retentionOption" autoresize />
      </el-card>
    </section>

    <!-- 项目健康度 -->
    <el-card shadow="never" class="table-card">
      <div class="card-head">
        <span class="card-title">项目健康度</span>
        <span class="card-extra">分数越低越该管；扣分原因在标签里，不是一个看不懂的数字</span>
      </div>
      <el-table :data="projects" v-loading="loading" stripe :row-class-name="rowClass">
        <el-table-column label="项目" min-width="200">
          <template #default="{ row }">
            <div class="p-name">{{ row.projectName }}</div>
            <div class="p-sub">{{ row.projectCode }} · {{ row.statusText }} · {{ row.members }} 人</div>
          </template>
        </el-table-column>
        <el-table-column label="健康分" width="140">
          <template #default="{ row }">
            <div class="score-wrap">
              <span class="score" :class="scoreClass(row.healthScore)">{{ row.healthScore }}</span>
              <el-progress :percentage="row.healthScore" :stroke-width="6" :show-text="false"
                           :color="scoreColor(row.healthScore)" class="score-bar" />
            </div>
          </template>
        </el-table-column>
        <el-table-column label="收入" width="110" align="right">
          <template #default="{ row }">{{ money(row.revenue) }}</template>
        </el-table-column>
        <el-table-column label="成本" width="110" align="right">
          <template #default="{ row }">{{ money(row.cost) }}</template>
        </el-table-column>
        <el-table-column label="毛利" width="120" align="right">
          <template #default="{ row }">
            <div :class="Number(row.grossProfit) >= 0 ? 'ok' : 'danger'">{{ money(row.grossProfit) }}</div>
            <div class="p-sub">{{ pct(row.grossRate) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="回款" width="120" align="right">
          <template #default="{ row }">
            <div>{{ money(row.received) }}</div>
            <div class="p-sub" :class="{ danger: Number(row.receiveRate) < 0.3 }">{{ pct(row.receiveRate) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="逾期" width="105" align="right">
          <template #default="{ row }">
            <span :class="Number(row.overdue) > 0 ? 'danger' : 'proj-sub'">
              {{ Number(row.overdue) > 0 ? money(row.overdue) : '无' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="人均产值" width="110" align="right">
          <template #default="{ row }">{{ money(row.perCapita) }}</template>
        </el-table-column>
        <el-table-column label="风险" min-width="240">
          <template #default="{ row }">
            <span v-for="t in row.tags" :key="t.code" class="tag" :class="'tag-' + t.level">{{ t.text }}</span>
            <span v-if="!row.tags.length" class="proj-sub">正常</span>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 往来与效率 -->
    <section class="foot-grid">
      <div class="f-card">
        <div class="f-label">分包应付余额</div>
        <div class="f-value warn">{{ money(ov.payableBalance) }}</div>
        <div class="f-sub">合同 {{ money(ov.payableTotal) }}，已付 {{ money(ov.paidTotal) }}</div>
      </div>
      <div class="f-card">
        <div class="f-label">应收质保</div>
        <div class="f-value">{{ money(ov.retentionReceivable) }}</div>
        <div class="f-sub">业主压着，到期才能要</div>
      </div>
      <div class="f-card">
        <div class="f-label">应付质保</div>
        <div class="f-value">{{ money(ov.retentionPayable) }}</div>
        <div class="f-sub">压着供应商，别提前放</div>
      </div>
      <div class="f-card">
        <div class="f-label">逾期未收</div>
        <div class="f-value danger">{{ money(ov.overdueAmount) }}</div>
        <div class="f-sub">占已确认收入 {{ pct(ov.overdueRate) }}</div>
      </div>
      <div class="f-card">
        <div class="f-label">人均产值</div>
        <div class="f-value">{{ money(ov.perCapitaRevenue) }}</div>
        <div class="f-sub">按 {{ ov.memberCount || 0 }} 名项目成员摊</div>
      </div>
      <div class="f-card">
        <div class="f-label">已确认毛利</div>
        <div class="f-value">{{ money(ov.recognizedGross) }}</div>
        <div class="f-sub">只拿已确认收入配比成本</div>
      </div>
    </section>

    <!-- 人员贡献 -->
    <el-card shadow="never" class="people-card">
      <div class="card-head">
        <span class="card-title">人员毛利贡献</span>
        <el-radio-group v-model="peopleSort" size="small">
          <el-radio-button value="alloc">按执行贡献</el-radio-button>
          <el-radio-button value="managed">按管理贡献</el-radio-button>
        </el-radio-group>
      </div>
      <div class="card-hint">
        执行贡献 = 项目毛利 × 本人工时 ÷ 项目总工时（与提成分摊同口径）；管理贡献 = 他担任项目经理的项目毛利之和。
        只看执行，PM 会因为少记工时显得没价值；只看管理，挂名的人会白拿荣誉。两个并排看才分得清。
      </div>
      <el-table :data="sortedPeople" size="small" stripe>
        <el-table-column label="人员" min-width="160">
          <template #default="{ row }">
            <div class="p-name">{{ row.userName }}</div>
            <div class="p-sub">{{ row.roleName }}</div>
          </template>
        </el-table-column>
        <el-table-column label="投入工时" width="100" align="right">
          <template #default="{ row }">{{ Number(row.hours || 0).toFixed(1) }} h</template>
        </el-table-column>
        <el-table-column prop="projectCount" label="参与项目" width="95" align="center" />
        <el-table-column label="分摊收入" width="115" align="right">
          <template #default="{ row }">{{ money(row.allocRevenue) }}</template>
        </el-table-column>
        <el-table-column label="分摊毛利" width="125" align="right">
          <template #default="{ row }">
            <div :class="Number(row.allocGross) >= 0 ? 'ok' : 'danger'">{{ money(row.allocGross) }}</div>
            <div class="p-sub">{{ pct(row.allocGrossRate) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="毛利占比" width="150">
          <template #default="{ row }">
            <el-progress :percentage="Math.min(Number(row.grossShare || 0) * 100, 100)"
                         :stroke-width="6" :show-text="false" />
            <span class="p-sub">{{ pct(row.grossShare) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="工时毛利" width="110" align="right">
          <template #default="{ row }">{{ money(row.hourlyGross) }}/h</template>
        </el-table-column>
        <el-table-column label="管理贡献" min-width="200" align="right">
          <template #default="{ row }">
            <div v-if="Number(row.managedGross) > 0">
              <span class="ok">{{ money(row.managedGross) }}</span>
              <span class="p-sub"> · 管 {{ row.managedCount }} 个项目</span>
            </div>
            <span v-else class="proj-sub">非项目经理</span>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!people.length" description="暂无工时数据，人员贡献按工时占比分摊" :image-size="60" />
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart, LineChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import VChart from 'vue-echarts'
import {
  cockpitOverviewApi, cockpitProjectsApi, cockpitTrendApi, cockpitRetentionApi,
  cockpitAlertsApi, cockpitPeopleApi
} from '@/api/rdm'

use([CanvasRenderer, BarChart, LineChart, GridComponent, LegendComponent, TooltipComponent])

const router = useRouter()
const loading = ref(false)
const months = ref(6)
const ov = reactive({})
const projects = ref([])
const alerts = ref([])
const trend = reactive({ labels: [], cost: [], received: [], revenue: [] })
const retention = reactive({ labels: [], receivable: [], payable: [], totalReceivable: 0 })
const people = ref([])
const peopleSort = ref('alloc')

const sortedPeople = computed(() => {
  const arr = [...people.value]
  arr.sort((a, b) => (peopleSort.value === 'managed'
    ? Number(b.managedGross || 0) - Number(a.managedGross || 0)
    : Number(b.allocGross || 0) - Number(a.allocGross || 0)))
  return arr
})

const money = (v) => {
  const n = Number(v || 0)
  if (Math.abs(n) >= 10000) return (n / 10000).toFixed(1) + ' 万'
  return n.toFixed(2)
}
const pct = (v) => (Number(v || 0) * 100).toFixed(1) + '%'
const scoreColor = (s) => (s >= 80 ? '#67c23a' : s >= 60 ? '#e6a23c' : '#f56c6c')
const scoreClass = (s) => (s >= 80 ? 'ok' : s >= 60 ? 'warn' : 'danger')
const rowClass = ({ row }) => (row.healthScore < 60 ? 'row-risk' : '')

const trendOption = computed(() => ({
  tooltip: { trigger: 'axis' },
  legend: { data: ['成本', '回款', '新增应收'], bottom: 0, itemWidth: 10, itemHeight: 10 },
  grid: { left: 8, right: 12, top: 18, bottom: 34, containLabel: true },
  xAxis: {
    type: 'category',
    data: trend.labels,
    axisLine: { lineStyle: { color: '#dcdfe6' } },
    axisLabel: { color: '#909399', fontSize: 11 }
  },
  yAxis: {
    type: 'value',
    splitLine: { lineStyle: { color: '#f2f3f5' } },
    axisLabel: {
      color: '#909399', fontSize: 11,
      formatter: (v) => (v >= 10000 ? (v / 10000).toFixed(0) + '万' : v)
    }
  },
  series: [
    {
      name: '成本', type: 'bar', barWidth: 14, itemStyle: { color: '#f0a020', borderRadius: [2, 2, 0, 0] },
      data: trend.cost
    },
    {
      name: '回款', type: 'bar', barWidth: 14, itemStyle: { color: '#67c23a', borderRadius: [2, 2, 0, 0] },
      data: trend.received
    },
    {
      name: '新增应收', type: 'line', smooth: true, symbolSize: 5,
      lineStyle: { width: 2, color: '#409eff' }, itemStyle: { color: '#409eff' },
      data: trend.revenue
    }
  ]
}))

const retentionOption = computed(() => ({
  tooltip: { trigger: 'axis' },
  grid: { left: 8, right: 12, top: 18, bottom: 24, containLabel: true },
  xAxis: {
    type: 'category',
    data: retention.labels,
    axisLine: { lineStyle: { color: '#dcdfe6' } },
    axisLabel: { color: '#909399', fontSize: 11, formatter: (v) => v.slice(5) + '月' }
  },
  yAxis: {
    type: 'value',
    splitLine: { lineStyle: { color: '#f2f3f5' } },
    axisLabel: {
      color: '#909399', fontSize: 11,
      formatter: (v) => (v >= 10000 ? (v / 10000).toFixed(0) + '万' : v)
    }
  },
  series: [{
    name: '应收质保', type: 'bar', barWidth: 22,
    itemStyle: { color: '#409eff', borderRadius: [2, 2, 0, 0] },
    data: retention.receivable
  }]
}))

async function loadTrend() {
  const t = await cockpitTrendApi(months.value)
  Object.assign(trend, t || {})
}

onMounted(async () => {
  loading.value = true
  try {
    const [o, p, a, r, pp] = await Promise.all([
      cockpitOverviewApi(), cockpitProjectsApi(), cockpitAlertsApi(), cockpitRetentionApi(6),
      cockpitPeopleApi()
    ])
    Object.assign(ov, o || {})
    projects.value = p || []
    alerts.value = a || []
    Object.assign(retention, r || {})
    people.value = (pp && pp.people) || []
    await loadTrend()
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.cockpit { padding: 4px; }

.alert-bar { display: flex; flex-direction: column; gap: 6px; margin-bottom: 12px; }
.alert-item { display: flex; align-items: center; gap: 10px; padding: 9px 12px; border-radius: 6px;
  border: 1px solid #ebeef5; background: #fff; cursor: default; }
.alert-item[class*='lv-block'] { background: #fef6f6; border-color: #fde2e2; }
.alert-item[class*='lv-warn'] { background: #fdfaf3; border-color: #faecd8; }
.alert-item[class*='lv-pass'] { background: #f6fbf3; border-color: #e1f3d8; }
.a-dot { width: 6px; height: 6px; border-radius: 50%; flex: none; }
.lv-block .a-dot { background: #f56c6c; }
.lv-warn .a-dot { background: #e6a23c; }
.lv-pass .a-dot { background: #67c23a; }
.a-body { flex: 1; min-width: 0; }
.a-title { font-size: 13px; font-weight: 600; color: #303133; }
.a-msg { font-size: 12px; color: #606266; margin-top: 1px; }
.a-go { font-size: 12px; color: #409eff; white-space: nowrap; }
.alert-item[class*='lv-block'] .a-go, .alert-item[class*='lv-warn'] .a-go { cursor: pointer; }

.metric-grid { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 10px; margin-bottom: 12px; }
.m-card { background: #fff; border: 1px solid #ebeef5; border-radius: 8px; padding: 12px 14px; }
.m-label { font-size: 12px; color: #909399; }
.m-value { font-size: 22px; font-weight: 600; color: #303133; margin: 5px 0 3px; letter-spacing: -0.5px; }
.m-value.ok, .m-value.good { color: #67c23a; }
.m-value.warn { color: #e6a23c; }
.m-value.danger { color: #f56c6c; }
.m-sub { font-size: 11px; color: #a8abb2; line-height: 1.4; }

.chart-row { display: grid; grid-template-columns: 1.35fr 1fr; gap: 12px; margin-bottom: 12px; }
.chart-card { border-radius: 8px; }
.card-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 4px; }
.card-title { font-size: 14px; font-weight: 600; color: #303133; }
.card-extra { font-size: 12px; color: #909399; }
.card-hint { font-size: 11px; color: #b1b3b8; margin-bottom: 6px; line-height: 1.5; }
.chart { height: 240px; }

.table-card { border-radius: 8px; margin-bottom: 12px; }
.people-card { border-radius: 8px; margin-top: 12px; }
.table-card :deep(.row-risk) { background: #fffafa; }
.p-name { font-weight: 500; font-size: 13px; }
.p-sub { font-size: 11px; color: #909399; margin-top: 2px; }
.score-wrap { display: flex; align-items: center; gap: 8px; }
.score { font-size: 15px; font-weight: 600; width: 26px; }
.score-bar { flex: 1; }
.tag { display: inline-block; font-size: 11px; padding: 1px 6px; border-radius: 3px; margin: 2px 4px 2px 0; line-height: 1.6; }
.tag-block { color: #f56c6c; background: #fef0f0; }
.tag-warn { color: #e6a23c; background: #fdf6ec; }

.foot-grid { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 10px; }
.f-card { background: #fafbfc; border: 1px solid #ebeef5; border-radius: 8px; padding: 10px 12px; }
.f-label { font-size: 12px; color: #909399; }
.f-value { font-size: 17px; font-weight: 600; color: #303133; margin: 4px 0 2px; }
.f-value.warn { color: #e6a23c; }
.f-value.danger { color: #f56c6c; }
.f-sub { font-size: 11px; color: #a8abb2; }

.ok { color: #67c23a; }
.warn { color: #e6a23c; }
.danger { color: #f56c6c; }
.proj-sub { font-size: 11px; color: #909399; }

@media (max-width: 1400px) {
  .metric-grid, .foot-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .chart-row { grid-template-columns: 1fr; }
}
</style>
