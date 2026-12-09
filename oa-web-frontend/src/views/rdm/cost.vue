<template>
  <div class="cost-page">
    <el-row :gutter="12" class="stat-row">
      <el-col :span="6" v-for="(s, i) in stats" :key="s.title">
        <BizStatCard v-bind="s" :index="i" />
      </el-col>
    </el-row>

    <el-card shadow="never" class="main-card">
      <div class="toolbar">
        <div class="tl">
          <span class="title">项目成本与毛利</span>
          <el-tag size="small" type="info" effect="plain">
            成本 = 工时 × 费率 + 手工登记 + 间接费分摊
          </el-tag>
        </div>
        <div class="tr">
          <el-date-picker v-model="accrueMonth" type="month" value-format="YYYY-MM"
                          placeholder="归集月份" style="width: 140px" />
          <el-button v-if="canWrite" :loading="accruing" @click="doAccrue">归集工时</el-button>
          <el-button v-if="canWrite" @click="openPools">间接费池</el-button>
          <el-button :icon="Refresh" circle @click="load" />
        </div>
      </div>

      <el-table :data="rows" v-loading="loading" stripe class="cost-table" @row-click="openAnalysis">
        <el-table-column label="项目" min-width="220">
          <template #default="{ row }">
            <div class="proj-name">{{ row.project_name }}</div>
            <div class="proj-sub">{{ row.project_code }} · {{ row.team_name || '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="合同额" width="120" align="right">
          <template #default="{ row }">{{ money(row.revenue) }}</template>
        </el-table-column>
        <el-table-column label="预算" width="120" align="right">
          <template #default="{ row }">{{ money(row.budget_total) }}</template>
        </el-table-column>
        <el-table-column label="实际成本" width="120" align="right">
          <template #default="{ row }">{{ money(row.actual_cost) }}</template>
        </el-table-column>
        <el-table-column label="预算执行率" width="180">
          <template #default="{ row }">
            <el-progress :percentage="Math.min(Number(row.budgetUsage || 0), 100)"
                         :status="progressStatus(row.alertLevel)"
                         :stroke-width="10" :format="() => (row.budgetUsage || 0) + '%'" />
          </template>
        </el-table-column>
        <el-table-column label="毛利" width="120" align="right">
          <template #default="{ row }">
            <span :class="{ loss: Number(row.grossProfit) < 0 }">{{ money(row.grossProfit) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="毛利率" width="90" align="right">
          <template #default="{ row }">
            <span :class="{ loss: Number(row.grossMarginRate) < 0 }">{{ row.grossMarginRate }}%</span>
          </template>
        </el-table-column>
        <el-table-column label="进度" width="80" align="right">
          <template #default="{ row }">{{ row.progress }}%</template>
        </el-table-column>
        <el-table-column label="操作" width="90" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click.stop="openAnalysis(row)">分析</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 单项目成本分析 -->
    <el-drawer v-model="drawer" :title="current ? current.project_name + ' · 成本分析' : '成本分析'" size="760px">
      <div v-if="analysis" class="analysis">
        <el-row :gutter="10" class="mini-stats">
          <el-col :span="6" v-for="m in miniStats" :key="m.label">
            <div class="mini-card">
              <div class="mini-label">{{ m.label }}</div>
              <div class="mini-value" :class="m.cls">{{ m.value }}</div>
            </div>
          </el-col>
        </el-row>

        <el-alert v-if="analysis.summary.overBudget" type="error" :closable="false" show-icon
                  title="实际成本已超出预算"
                  :description="`按当前 CPI ${analysis.summary.cpi} 推算，完工将比预算多花 ${money(analysis.summary.forecastOverrun)}`" />

        <div class="section-title">科目执行明细</div>
        <el-table :data="analysis.subjects" size="small" border>
          <el-table-column prop="subjectName" label="成本科目" min-width="140">
            <template #default="{ row }">
              <span :class="{ 'lv1': row.level === 1 }">{{ row.subjectName }}</span>
            </template>
          </el-table-column>
          <el-table-column label="预算" width="110" align="right">
            <template #default="{ row }">{{ money(row.budget) }}</template>
          </el-table-column>
          <el-table-column label="实际" width="110" align="right">
            <template #default="{ row }">{{ money(row.actual) }}</template>
          </el-table-column>
          <el-table-column label="偏差" width="110" align="right">
            <template #default="{ row }">
              <span :class="{ loss: Number(row.variance) < 0 }">{{ money(row.variance) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="执行率" width="90" align="right">
            <template #default="{ row }">
              <span :class="{ loss: Number(row.usageRate) > 100 }">{{ row.usageRate }}%</span>
            </template>
          </el-table-column>
        </el-table>

        <div class="section-title">成本流水</div>
        <el-table :data="ledgerRows" size="small" border max-height="260">
          <el-table-column prop="occur_date" label="发生日期" width="100" />
          <el-table-column prop="subject_name" label="科目" width="120" />
          <el-table-column label="金额" width="110" align="right">
            <template #default="{ row }">
              <span :class="{ loss: Number(row.amount) < 0 }">{{ money(row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="source_type" label="来源" width="100" />
          <el-table-column prop="remark" label="说明" min-width="140" show-overflow-tooltip />
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status === 'REVERSED' ? 'info' : 'success'">
                {{ row.status === 'REVERSED' ? '已红冲' : '正常' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="70">
            <template #default="{ row }">
              <el-button v-if="canWrite && row.status === 'NORMAL' && row.source_type !== 'REVERSE'"
                         link type="danger" @click="doReverse(row)">红冲</el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </el-drawer>

    <!-- 间接费池 -->
    <el-dialog v-model="poolVisible" title="间接费池与分摊" width="780px">
      <div class="pool-form">
        <el-date-picker v-model="poolForm.period" type="month" value-format="YYYY-MM" placeholder="期间" style="width: 130px" />
        <el-select v-model="poolForm.subjectId" placeholder="间接费科目" style="width: 180px">
          <el-option v-for="s in subjects" :key="s.subject_id" :label="s.subject_name" :value="s.subject_id" />
        </el-select>
        <el-input-number v-model="poolForm.totalAmount" :min="1" :controls="false" placeholder="池金额" style="width: 140px" />
        <el-button type="primary" @click="savePool">登记</el-button>
      </div>
      <el-table :data="pools" size="small" border max-height="320">
        <el-table-column prop="period" label="期间" width="100" />
        <el-table-column prop="subject_name" label="科目" width="140" />
        <el-table-column label="池金额" width="120" align="right">
          <template #default="{ row }">{{ money(row.total_amount) }}</template>
        </el-table-column>
        <el-table-column prop="project_count" label="已分摊项目" width="100" align="center" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'ALLOCATED' ? 'success' : 'warning'">
              {{ row.status === 'ALLOCATED' ? '已分摊' : '待分摊' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button v-if="row.status !== 'ALLOCATED'" link type="primary" @click="doAllocate(row)">按工时分摊</el-button>
            <el-button v-else link @click="showAlloc(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pool-tip">
        分摊规则：按各项目本期人工工时占比。没有工时的期间不分摊，池子保持待分摊状态。
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Tickets, Wallet, Coin, TrendCharts } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import BizStatCard from './components/BizStatCard.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import MiniGaugeRing from '@/views/dashboard/components/MiniGaugeRing.vue'
import MiniRunnerTrack from './components/MiniRunnerTrack.vue'
import MiniRiseArc from './components/MiniRiseArc.vue'
import {
  costOverviewApi, costAnalysisApi, costAccrueApi, costLedgerApi, costLedgerReverseApi,
  costPoolListApi, costPoolSaveApi, costPoolAllocateApi, costPoolAllocApi, pmsSubjectsApi
} from '@/api/rdm'

const userStore = useUserStore()
const canWrite = computed(() => userStore.hasPermission('rdm:cost:write'))

const loading = ref(false)
const rows = ref([])
const accrueMonth = ref('')
const accruing = ref(false)
const subjects = ref([])

const drawer = ref(false)
const current = ref(null)
const analysis = ref(null)
const ledgerRows = ref([])

const poolVisible = ref(false)
const pools = ref([])
const poolForm = reactive({ period: '', subjectId: null, totalAmount: null })

const money = (v) => {
  const n = Number(v || 0)
  if (Math.abs(n) >= 10000) return (n / 10000).toFixed(1) + ' 万'
  return n.toFixed(2)
}

const stats = computed(() => {
  const sum = (k) => rows.value.reduce((a, r) => a + Number(r[k] || 0), 0)
  const revenue = sum('revenue')
  const budget = sum('budget_total')
  const actual = sum('actual_cost')
  const profit = sum('grossProfit')
  const rate = revenue > 0 ? (profit / revenue * 100).toFixed(1) : '0.0'
  const wan = (v) => Number((Number(v || 0) / 10000).toFixed(2))
  return [
    { title: '合同总额', value: wan(revenue), unit: ' 万', decimals: 2, hint: '含已确认变更',
      tone: 'is-blue', icon: Tickets,
      viz: MiniStackBlocks, vizProps: { ratio: revenue > 0 ? Math.max(profit / revenue, 0) : 0, segments: 5, color: '#2878f0' } },
    { title: '预算总额', value: wan(budget), unit: ' 万', decimals: 2, hint: '目标成本版本合计',
      tone: 'is-cyan', icon: Wallet,
      viz: MiniGaugeRing, vizProps: { ratio: budget > 0 ? Math.min(actual / budget, 1) : 0, color: '#0ca5c4' } },
    { title: '实际成本', value: wan(actual), unit: ' 万', decimals: 2,
      hint: budget > 0 ? `预算执行 ${(actual / budget * 100).toFixed(1)}%` : '尚未编制预算',
      numClass: actual > budget ? 'danger' : '', tone: 'is-orange', icon: Coin,
      viz: MiniRunnerTrack, vizProps: { ratio: budget > 0 ? Math.min(actual / budget, 1) : 0, color: '#e8681a' } },
    { title: '预计毛利', value: wan(profit), unit: ' 万', decimals: 2, hint: `综合毛利率 ${rate}%`,
      numClass: profit < 0 ? 'danger' : '', tone: profit < 0 ? 'is-red' : 'is-green', icon: TrendCharts,
      viz: MiniRiseArc, vizProps: { ratio: revenue > 0 ? Math.max(profit / revenue, 0) : 0, color: profit < 0 ? '#f56c6c' : '#21a881' } }
  ]
})

const miniStats = computed(() => {
  if (!analysis.value) return []
  const s = analysis.value.summary
  return [
    { label: '完工预算 BAC', value: money(s.bac) },
    { label: '实际成本 AC', value: money(s.ac) },
    { label: '挣值 EV', value: money(s.ev) },
    { label: '完工估算 EAC', value: money(s.eac), cls: Number(s.forecastOverrun) > 0 ? 'danger' : '' }
  ]
})

const progressStatus = (level) => level === 'RED' ? 'exception' : level === 'YELLOW' ? 'warning' : 'success'

async function load() {
  loading.value = true
  try {
    rows.value = await costOverviewApi() || []
  } finally {
    loading.value = false
  }
}

async function openAnalysis(row) {
  current.value = row
  drawer.value = true
  analysis.value = null
  ledgerRows.value = []
  const [a, l] = await Promise.all([
    costAnalysisApi(row.project_id),
    costLedgerApi({ projectId: row.project_id })
  ])
  analysis.value = a
  ledgerRows.value = l || []
}

async function doAccrue() {
  accruing.value = true
  try {
    const params = {}
    if (accrueMonth.value) {
      const [y, m] = accrueMonth.value.split('-')
      const last = new Date(Number(y), Number(m), 0).getDate()
      params.from = `${accrueMonth.value}-01`
      params.to = `${accrueMonth.value}-${String(last).padStart(2, '0')}`
    }
    const r = await costAccrueApi(params)
    const skipped = r.skipped?.length || 0
    ElMessage.success(`扫描 ${r.scanned} 条工时，归集 ${r.accrued} 条，金额 ${money(r.amount)}` +
      (skipped ? `；${skipped} 条因未配置费率跳过` : ''))
    if (skipped) {
      ElMessageBox.alert(
        r.skipped.slice(0, 10).map(s => `${s.user} ${s.date} ${s.hours}h`).join('<br>') +
        (skipped > 10 ? `<br>... 共 ${skipped} 条` : ''),
        '以下工时没有匹配到费率，未被计入成本',
        { dangerouslyUseHTMLString: true }
      )
    }
    await load()
  } finally {
    accruing.value = false
  }
}

async function doReverse(row) {
  const { value } = await ElMessageBox.prompt('红冲后原流水作废并生成反向流水，原记录保留可追溯。请填写原因：', '红冲成本流水', {
    inputPlaceholder: '如：重复登记 / 科目选错'
  })
  await costLedgerReverseApi(row.ledger_id, value || '')
  ElMessage.success('已红冲')
  await openAnalysis(current.value)
  await load()
}

async function openPools() {
  poolVisible.value = true
  if (!subjects.value.length) subjects.value = await pmsSubjectsApi() || []
  pools.value = await costPoolListApi() || []
}

async function savePool() {
  if (!poolForm.period || !poolForm.subjectId || !poolForm.totalAmount) {
    return ElMessage.warning('期间、科目、金额都要填')
  }
  await costPoolSaveApi(poolForm)
  ElMessage.success('已登记')
  pools.value = await costPoolListApi() || []
}

async function doAllocate(row) {
  await ElMessageBox.confirm('按当期各项目人工工时占比分摊，分摊后不可重复执行。确认？', '间接费分摊', { type: 'warning' })
  const r = await costPoolAllocateApi(row.pool_id)
  ElMessage.success(`已分摊到 ${r.projects?.length || 0} 个项目，合计 ${money(r.totalAmount)}`)
  pools.value = await costPoolListApi() || []
  await load()
}

async function showAlloc(row) {
  const list = await costPoolAllocApi(row.pool_id) || []
  ElMessageBox.alert(
    list.map(a => `${a.project_name}：${a.hours}h → ${money(a.amount)}`).join('<br>'),
    `${row.period} 分摊明细`,
    { dangerouslyUseHTMLString: true }
  )
}

onMounted(load)
</script>

<style scoped>
.cost-page { padding: 4px; }
.stat-row { margin-bottom: 12px; }
.stat-card { border-radius: 10px; }
.stat-label { font-size: 13px; color: #909399; }
.stat-value { font-size: 24px; font-weight: 600; margin: 6px 0 2px; color: #303133; }
.stat-value.ok { color: #67c23a; }
.stat-value.danger { color: #f56c6c; }
.stat-hint { font-size: 12px; color: #b1b3b8; }
.main-card { border-radius: 10px; }
.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.toolbar .tl { display: flex; align-items: center; gap: 10px; }
.toolbar .title { font-size: 16px; font-weight: 600; }
.toolbar .tr { display: flex; gap: 8px; align-items: center; }
.cost-table :deep(.el-table__row) { cursor: pointer; }
.proj-name { font-weight: 500; }
.proj-sub { font-size: 12px; color: #909399; margin-top: 2px; }
.loss { color: #f56c6c; }
.mini-stats { margin-bottom: 12px; }
.mini-card { background: #f7f8fa; border-radius: 8px; padding: 10px 12px; }
.mini-label { font-size: 12px; color: #909399; }
.mini-value { font-size: 18px; font-weight: 600; margin-top: 4px; }
.mini-value.danger { color: #f56c6c; }
.section-title { font-size: 14px; font-weight: 600; margin: 16px 0 8px; }
.lv1 { font-weight: 600; }
.pool-form { display: flex; gap: 8px; margin-bottom: 12px; }
.pool-tip { margin-top: 10px; font-size: 12px; color: #909399; }
</style>
