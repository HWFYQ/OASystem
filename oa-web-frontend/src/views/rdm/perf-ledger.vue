<template>
  <div class="ledger-page">
    <!-- Hero -->
    <section class="ledger-hero">
      <div class="hero-copy">
        <p class="hero-kicker">ASSESSMENT LEDGER</p>
        <h1>考核台账</h1>
      </div>
      <div class="hero-actions">
        <span class="hero-hint"><i></i>{{ insight.ownerCnt ?? 0 }} 人 · {{ insight.deptCnt ?? 0 }} 个部门</span>
        <el-button type="primary" :icon="Download" @click="exportCsv">导出台账</el-button>
      </div>
    </section>

    <!-- 统计卡片：六个比率与六个不同的迷你图，数值与比率都由后端算好 -->
    <el-row :gutter="16" class="ledger-stats perf-stats">
      <el-col v-for="(card, index) in cards" :key="card.key" :xs="24" :sm="12" :lg="8">
        <div class="stat-card" :class="card.tone" :style="{ '--i': index }"
             @mousemove="trackGlow" @mouseleave="resetGlow" @click="card.jump && card.jump()">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><component :is="card.icon" /></el-icon></span>
          <div class="info">
            <div class="num">
              <CountUpValue :value="card.value" :decimals="card.decimals || 0" />
              <em v-if="card.unit">{{ card.unit }}</em>
            </div>
            <div class="title">{{ card.title }}</div>
          </div>
          <div class="stat-viz"><component :is="card.viz.comp" v-bind="card.viz.props" /></div>
        </div>
      </el-col>
    </el-row>

    <!-- 排行 + 部门对比 -->
    <el-row :gutter="16" class="ledger-rank">
      <el-col :xs="24" :lg="12">
        <section class="panel">
          <div class="panel-caption">
            <div>
              <h2>计入考核 Top5</h2>
              <p>点进去逐条看豁免与否、为什么豁免</p>
            </div>
          </div>
          <div v-for="o in insight.ownerTop || []" :key="o.owner_id" class="rank-item" @click="openDetail(o)">
            <span class="rank-name">{{ o.owner_name }}<em class="rank-dept">{{ o.dept_name || '未分配' }}</em></span>
            <span class="rank-bar"><i :style="{ width: barWidth(o.counted_cnt, 'ownerTop') }" /></span>
            <span class="rank-val">{{ o.counted_cnt }} 项 · {{ o.weighted_days }} 天</span>
          </div>
          <el-empty v-if="!(insight.ownerTop || []).length" description="暂无数据" :image-size="60" />
        </section>
      </el-col>
      <el-col :xs="24" :lg="12">
        <section class="panel">
          <div class="panel-caption">
            <div>
              <h2>部门对比</h2>
              <p>按加权天数排：红档×3、橙档×2、黄档×1</p>
            </div>
          </div>
          <div v-for="d in insight.deptRank || []" :key="d.dept_id" class="rank-item" @click="focusDept(d)">
            <span class="rank-name">{{ d.dept_name || '未分配' }}<em class="rank-dept">{{ d.owner_cnt }} 人</em></span>
            <span class="rank-bar"><i :style="{ width: barWidth(d.weighted_days, 'deptRank') }" /></span>
            <span class="rank-val">{{ d.weighted_days }} 天 · 计入 {{ d.counted_cnt }}</span>
          </div>
          <el-empty v-if="!(insight.deptRank || []).length" description="暂无数据" :image-size="60" />
        </section>
      </el-col>
    </el-row>

    <section class="list-card">
      <div class="tbl-head">
        <span class="tbl-title">{{ tab === 'owner' ? '个人考核台账' : '部门考核台账' }}</span>
        <span class="tbl-icons">
          <el-button :icon="Refresh" circle size="small" @click="load" />
        </span>
      </div>

      <div class="status-tabs is-inner">
        <span class="stab" :class="{ active: tab === 'owner' }" @click="switchTab('owner')">按个人</span>
        <span class="stab" :class="{ active: tab === 'dept' }" @click="switchTab('dept')">按部门</span>
      </div>

      <div class="filter-row">
        <el-select v-model="filter.deptId" placeholder="全部部门" clearable style="width: 180px">
          <el-option v-for="d in deptOptions" :key="d.dept_id" :label="d.dept_name" :value="d.dept_id" />
        </el-select>
        <el-input v-model="filter.keyword" placeholder="姓名 / 部门" clearable style="width: 180px" />
        <el-button size="small" @click="resetFilter">重置</el-button>
        <span class="text-mute">共 {{ currentRows.length }} 条</span>
      </div>

      <!-- 按个人 -->
      <el-table v-if="tab === 'owner'" :data="pagedOwners" v-loading="loading" border :header-cell-style="HEADER">
        <el-table-column label="执行人" width="120">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="openDetail(row)">{{ row.owner_name }}</el-link>
          </template>
        </el-table-column>
        <el-table-column prop="dept_name" label="部门" min-width="130">
          <template #default="{ row }">{{ row.dept_name || '—' }}</template>
        </el-table-column>
        <el-table-column label="逾期" width="90" align="right">
          <template #default="{ row }"><span class="num">{{ row.overdue_cnt }}</span></template>
        </el-table-column>
        <el-table-column label="红 / 橙 / 黄" width="130" align="center">
          <template #default="{ row }">
            <span class="num-danger">{{ row.red_cnt }}</span><span class="divider">/</span>
            <span class="num-warning">{{ row.orange_cnt }}</span><span class="divider">/</span>
            <span>{{ row.yellow_cnt }}</span>
          </template>
        </el-table-column>
        <el-table-column label="加权天数" width="110" align="right">
          <template #default="{ row }">
            <el-tooltip content="逾期天数按档位加权：黄×1、橙×2、红×3，提前预警减半、到期才说加重 1.5 倍" placement="top">
              <span class="num">{{ row.weighted_days }}</span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="改期" width="100" align="right">
          <template #default="{ row }"><span class="num">{{ row.reschedule_cnt }}</span></template>
        </el-table-column>
        <el-table-column label="豁免" width="90" align="right">
          <template #default="{ row }"><span class="text-mute">{{ row.exempt_cnt }}</span></template>
        </el-table-column>
        <el-table-column label="计入" width="90" align="right">
          <template #default="{ row }"><span class="num">{{ row.counted_cnt }}</span></template>
        </el-table-column>
        <el-table-column label="未认定" width="100" align="right">
          <template #default="{ row }">
            <el-tooltip content="没填根因，一律计入考核——这是管理者欠的认定工作" placement="top">
              <el-tag v-if="row.uncaused_cnt > 0" size="small" type="warning" effect="light">{{ row.uncaused_cnt }}</el-tag>
              <span v-else class="text-mute">0</span>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">明细</el-button>
            <el-button link type="info" size="small" @click="gotoOverdue(row)">逾期台账</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="当前筛选下没有数据" :image-size="80" />
        </template>
      </el-table>

      <!-- 按部门 -->
      <el-table v-else :data="pagedDepts" v-loading="loading" border :header-cell-style="HEADER">
        <el-table-column label="部门" min-width="160">
          <template #default="{ row }">{{ row.dept_name || '未分配' }}</template>
        </el-table-column>
        <el-table-column label="涉及人数" width="110" align="right">
          <template #default="{ row }"><span class="num">{{ row.owner_cnt }}</span></template>
        </el-table-column>
        <el-table-column label="逾期" width="90" align="right">
          <template #default="{ row }"><span class="num">{{ row.overdue_cnt }}</span></template>
        </el-table-column>
        <el-table-column label="红档" width="90" align="right">
          <template #default="{ row }"><span class="num-danger">{{ row.red_cnt }}</span></template>
        </el-table-column>
        <el-table-column label="加权天数" width="110" align="right">
          <template #default="{ row }"><span class="num">{{ row.weighted_days }}</span></template>
        </el-table-column>
        <el-table-column label="改期" width="100" align="right">
          <template #default="{ row }"><span class="num">{{ row.reschedule_cnt }}</span></template>
        </el-table-column>
        <el-table-column label="豁免" width="90" align="right">
          <template #default="{ row }"><span class="text-mute">{{ row.exempt_cnt }}</span></template>
        </el-table-column>
        <el-table-column label="计入" width="90" align="right">
          <template #default="{ row }"><span class="num">{{ row.counted_cnt }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-button link type="info" size="small" @click="gotoOverdue(row)">逾期台账</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="当前筛选下没有数据" :image-size="80" />
        </template>
      </el-table>

      <!-- 分页：与逾期台账同一套，切页签或改筛选都回到第一页 -->
      <div class="pager">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="currentRows.length"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next, jumper"
          background />
      </div>
    </section>

    <!-- 个人明细：逐条列出豁免与否、为什么豁免 -->
    <el-drawer v-model="detailDrawer" size="960px" :title="`逾期明细 · ${detailOwner?.owner_name || ''}`">
      <template v-if="detailOwner">
        <div class="detail-summary">
          <div class="ds-item"><span>逾期</span><b>{{ detailOwner.overdue_cnt }}</b></div>
          <div class="ds-item"><span>豁免</span><b class="num-success">{{ detailOwner.exempt_cnt }}</b></div>
          <div class="ds-item"><span>计入</span><b class="num-danger">{{ detailOwner.counted_cnt }}</b></div>
          <div class="ds-item"><span>加权天数</span><b>{{ detailOwner.weighted_days }}</b></div>
          <div class="ds-item"><span>未认定</span><b class="num-warning">{{ detailOwner.uncaused_cnt }}</b></div>
        </div>
        <el-alert v-if="detailOwner.uncaused_cnt > 0" type="warning" :closable="false" show-icon class="detail-alert"
                  :title="`有 ${detailOwner.uncaused_cnt} 条还没认定根因，按规则一律计入考核`"
                  description="认定根因是管理者的活，不做就默认算个人的。" />
      </template>
      <el-table :data="details" border size="small" :header-cell-style="HEADER">
        <el-table-column prop="task_name" label="任务" min-width="170" show-overflow-tooltip />
        <el-table-column prop="project_name" label="项目" min-width="130" show-overflow-tooltip />
        <el-table-column prop="plan_end" label="计划完成" width="110" />
        <el-table-column label="逾期" width="80" align="right">
          <template #default="{ row }"><span class="num-danger">{{ row.overdue_days }} 天</span></template>
        </el-table-column>
        <el-table-column label="档位" width="70" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="light" :type="levelType(row.level)">{{ row.level }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="根因" width="110">
          <template #default="{ row }">
            <span v-if="row.root_cause">{{ causeLabel(row.root_cause) }}</span>
            <el-tag v-else size="small" type="warning" effect="light">未认定</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="豁免" width="120">
          <template #default="{ row }">
            <el-tag v-if="row.exempt === 1" size="small" type="success" effect="light">{{ row.exempt_reason }}</el-tag>
            <el-tag v-else size="small" type="danger" effect="light">计入考核</el-tag>
          </template>
        </el-table-column>
        <!-- 到期才说做不完，比做不完本身更值得记一笔 -->
        <el-table-column label="披露" width="100">
          <template #default="{ row }">
            <el-tooltip :content="row.disclosure === 'EARLY'
              ? '到期前已有预警，加权天数减半' : '到期前没有任何预警，加权天数加重 1.5 倍'" placement="top">
              <el-tag v-if="row.disclosure === 'EARLY'" size="small" type="success" effect="light">提前预警</el-tag>
              <el-tag v-else size="small" type="warning" effect="light">到期才说</el-tag>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openCause(row)">认定根因</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <!-- 根因认定：豁免的唯一依据 -->
    <el-dialog v-model="causeDlg" title="认定逾期根因" width="460px">
      <el-form label-width="88px">
        <el-form-item label="任务">{{ causeRow?.task_name }}</el-form-item>
        <el-form-item label="根因" required>
          <el-select v-model="causeForm.cause" placeholder="选择根因" style="width: 100%">
            <el-option-group label="计入考核（自身可控）">
              <el-option label="估时失误" value="ESTIMATE" />
              <el-option label="排期不合理" value="PLAN" />
            </el-option-group>
            <el-option-group label="豁免（非执行人可控）">
              <el-option label="资源被抽调" value="RESOURCE" />
              <el-option label="需求变更（已走变更流程）" value="REQUIREMENT" />
              <el-option label="外部依赖延期" value="DEPENDENCY" />
              <el-option label="不可抗力" value="FORCE_MAJEURE" />
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="causeForm.note" type="textarea" :rows="3"
                    placeholder="例如：等待第三方接口联调环境，对方排期推迟两周" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="causeDlg = false">取消</el-button>
        <el-button type="primary" @click="submitCause">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh, Download, Trophy, User, PieChart, DataAnalysis, Files, WarningFilled } from '@element-plus/icons-vue'
import { rdmPerfOwnerApi, rdmPerfDeptApi, rdmPerfDetailApi, rdmPerfInsightApi, rdmTaskRootCauseApi } from '@/api/rdm'
import CountUpValue from '@/components/CountUpValue.vue'
import MiniPulseBars from '@/views/dashboard/components/MiniPulseBars.vue'
import MiniGaugeRing from '@/views/dashboard/components/MiniGaugeRing.vue'
import MiniWaveOrb from '@/views/dashboard/components/MiniWaveOrb.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import MiniPingRings from '@/views/attendance/components/MiniPingRings.vue'
import MiniDropStreaks from '@/views/attendance/components/MiniDropStreaks.vue'

const route = useRoute()
const router = useRouter()

/* 表头统一走系统台账样式，深色主题下由全局样式接管 */
const HEADER = { background: '#f7f8fa', color: '#333', fontWeight: 600 }

const tab = ref('owner')
const loading = ref(false)
const owners = ref([])
const depts = ref([])
const insight = ref({})
const filter = reactive({ deptId: '', keyword: '' })

/* 明细 */
const detailDrawer = ref(false)
const detailOwner = ref(null)
const details = ref([])

/* 根因认定 */
const causeDlg = ref(false)
const causeRow = ref(null)
const causeForm = ref({ cause: '', note: '' })

const CAUSE_TEXT = {
  ESTIMATE: '估时失误', PLAN: '排期不合理', RESOURCE: '资源抽调',
  REQUIREMENT: '需求变更', DEPENDENCY: '外部依赖', FORCE_MAJEURE: '不可抗力'
}

async function load () {
  loading.value = true
  try {
    insight.value = (await rdmPerfInsightApi().catch(() => ({}))) || {}
    if (tab.value === 'owner') {
      owners.value = (await rdmPerfOwnerApi().catch(() => [])) || []
    } else {
      depts.value = (await rdmPerfDeptApi().catch(() => [])) || []
    }
  } finally {
    loading.value = false
  }
}

const deptOptions = computed(() => {
  const seen = new Map()
  for (const d of depts.value) {
    if (d.dept_id != null && !seen.has(d.dept_id)) seen.set(d.dept_id, d)
  }
  for (const o of owners.value) {
    if (o.dept_id != null && !seen.has(o.dept_id)) {
      seen.set(o.dept_id, { dept_id: o.dept_id, dept_name: o.dept_name || '未分配' })
    }
  }
  return [...seen.values()]
})

function matchKey (row) {
  const kw = (filter.keyword || '').toLowerCase()
  return !kw || `${row.owner_name || ''}${row.dept_name || ''}`.toLowerCase().includes(kw)
}

const filteredOwners = computed(() => owners.value.filter(r =>
  (filter.deptId === '' || r.dept_id === filter.deptId) && matchKey(r)))
const filteredDepts = computed(() => depts.value.filter(r =>
  (filter.deptId === '' || r.dept_id === filter.deptId) && matchKey(r)))
const currentRows = computed(() => tab.value === 'owner' ? filteredOwners.value : filteredDepts.value)

/* 分页：与逾期台账同一套，页大小切换或数据变化时收回到合法页 */
const page = ref(1)
const size = ref(10)
const pagedOwners = computed(() => filteredOwners.value.slice((page.value - 1) * size.value, page.value * size.value))
const pagedDepts = computed(() => filteredDepts.value.slice((page.value - 1) * size.value, page.value * size.value))
watch([filteredOwners, filteredDepts, size], () => {
  const total = currentRows.value.length
  const maxPage = Math.max(1, Math.ceil(total / size.value))
  if (page.value > maxPage) page.value = maxPage
})

/**
 * 六张卡：比率全部来自后端 insight。
 * 迷你图刻意选了与逾期台账不同的六种形态，避免两个页面看起来是同一套东西。
 */
const cards = computed(() => {
  const s = insight.value
  const monthly = (s.monthly || []).map(m => Number(m.cnt) || 0)
  const peak = Math.max(1, ...monthly)
  const ownerCnt = Number(s.ownerCnt) || 0
  const overdue = Number(s.overdueCnt) || 0
  return [
    {
      key: 'counted', tone: 'is-total', icon: Trophy, title: '计入考核', value: Number(s.countedCnt) || 0, unit: ' 项',
      viz: { comp: MiniPulseBars, props: { ratios: monthly.map(v => v / peak), active: monthly.some(v => v > 0), color: '#2878f0' } }
    },
    {
      key: 'cause', tone: 'is-cause', icon: PieChart, title: '根因认定率', value: Math.round((Number(s.causeRate) || 0) * 100), unit: '%',
      viz: { comp: MiniGaugeRing, props: { ratio: Number(s.causeRate) || 0, color: '#21a881' } }
    },
    {
      key: 'exempt', tone: 'is-exempt', icon: DataAnalysis, title: '豁免占比', value: Math.round((Number(s.exemptRate) || 0) * 100), unit: '%',
      viz: { comp: MiniStackBlocks, props: { ratio: Number(s.exemptRate) || 0, segments: 5, color: '#e79a24' } }
    },
    {
      key: 'early', tone: 'is-early', icon: WarningFilled, title: '提前预警占比', value: Math.round((Number(s.earlyRate) || 0) * 100), unit: '%',
      viz: { comp: MiniPingRings, props: { ratio: Number(s.earlyRate) || 0, color: '#0e8f9e' } }
    },
    {
      key: 'owner', tone: 'is-owner', icon: User, title: '涉及执行人', value: ownerCnt, unit: ' 人',
      viz: { comp: MiniWaveOrb, props: { ratio: ownerCnt / Math.max(ownerCnt, 10), value: ownerCnt, color: '#7465d6' } }
    },
    {
      key: 'uncaused', tone: 'is-warn', icon: Files, title: '未认定根因', value: Number(s.uncausedCnt) || 0, unit: ' 条',
      viz: { comp: MiniDropStreaks, props: { ratio: overdue ? (Number(s.uncausedCnt) || 0) / overdue : 0, active: (Number(s.uncausedCnt) || 0) > 0, color: '#f56c6c' } }
    }
  ]
})

function barWidth (value, from) {
  const list = from === 'ownerTop'
    ? (insight.value.ownerTop || []).map(o => Number(o.counted_cnt) || 0)
    : (insight.value.deptRank || []).map(d => Number(d.weighted_days) || 0)
  const max = Math.max(1, ...list)
  return `${Math.min(100, Math.round((Number(value) || 0) / max * 100))}%`
}

function levelType (lv) {
  return lv === '红' ? 'danger' : lv === '橙' ? 'warning' : 'info'
}

function causeLabel (code) {
  return CAUSE_TEXT[code] || code
}

function switchTab (v) {
  tab.value = v
  page.value = 1
  load()
}

function resetFilter () {
  filter.deptId = ''
  filter.keyword = ''
  page.value = 1
}

/** 点部门直接切到部门视角并把筛选收窄：部门只是台账的另一个切面 */
function focusDept (row) {
  filter.deptId = row.dept_id ?? ''
  page.value = 1
  switchTab('dept')
}

/** 台账之间互相跳转：看完责任人的数据，接着看他的逾期明细 */
function gotoOverdue (row) {
  router.push({
    path: '/rdm/overdue',
    query: { ownerId: row.owner_id || '', projectId: row.project_id || '' }
  })
}

function trackGlow (event) {
  const target = event.currentTarget
  if (!target) return
  const rect = target.getBoundingClientRect()
  target.style.setProperty('--mx', `${event.clientX - rect.left}px`)
  target.style.setProperty('--my', `${event.clientY - rect.top}px`)
}
function resetGlow (event) {
  const target = event.currentTarget
  target?.style.removeProperty('--mx')
  target?.style.removeProperty('--my')
}

function exportCsv () {
  const rows = currentRows.value
  if (!rows.length) return ElMessage.warning('当前没有可导出的数据')
  const cols = tab.value === 'owner'
    ? [['执行人', 'owner_name'], ['部门', 'dept_name'], ['逾期数', 'overdue_cnt'], ['红档', 'red_cnt'],
       ['橙档', 'orange_cnt'], ['黄档', 'yellow_cnt'], ['加权天数', 'weighted_days'], ['改期', 'reschedule_cnt'],
       ['豁免', 'exempt_cnt'], ['计入', 'counted_cnt'], ['未认定', 'uncaused_cnt']]
    : [['部门', 'dept_name'], ['涉及人数', 'owner_cnt'], ['逾期数', 'overdue_cnt'], ['红档', 'red_cnt'],
       ['加权天数', 'weighted_days'], ['改期', 'reschedule_cnt'], ['豁免', 'exempt_cnt'], ['计入', 'counted_cnt']]
  const head = cols.map(c => c[0]).join(',')
  const body = rows.map(r => cols.map(([, k]) => JSON.stringify(r[k] ?? '')).join(',')).join('\n')
  const blob = new Blob(['\ufeff' + head + '\n' + body], { type: 'text/csv;charset=utf-8' })
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = `考核台账_${tab.value === 'owner' ? '按个人' : '按部门'}.csv`
  link.click()
  URL.revokeObjectURL(link.href)
}

async function openDetail (row) {
  if (!row) return
  detailOwner.value = row
  details.value = (await rdmPerfDetailApi(row.owner_id).catch(() => [])) || []
  detailDrawer.value = true
}

function openCause (row) {
  causeRow.value = row
  causeForm.value = { cause: row.root_cause || '', note: '' }
  causeDlg.value = true
}

async function submitCause () {
  if (!causeForm.value.cause) return ElMessage.warning('请选择根因')
  try {
    await rdmTaskRootCauseApi(causeRow.value.task_id, {
      cause: causeForm.value.cause,
      note: causeForm.value.note?.trim() || null
    })
    ElMessage.success('已认定根因')
    causeDlg.value = false
    /* 根因变了，豁免数和计入数都要重算 */
    const refreshed = (await rdmPerfOwnerApi().catch(() => [])) || []
    owners.value = refreshed
    detailOwner.value = refreshed.find(o => o.owner_id === detailOwner.value?.owner_id) || detailOwner.value
    await openDetail(detailOwner.value)
    await load()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  }
}

onMounted(async () => {
  await load()
  /* 从逾期台账带人过来时，直接把他的明细摊开，不用再找一遍 */
  const ownerId = route.query.ownerId
  if (ownerId) {
    const row = owners.value.find(o => String(o.owner_id) === String(ownerId))
    if (row) await openDetail(row)
  }
})
</script>

<style scoped lang="scss">
.ledger-page { max-width: 1680px; margin: 0 auto; padding: 0 0 16px; }

.ledger-hero {
  display: flex; align-items: center; justify-content: space-between; gap: 24px;
  min-height: 126px; margin-bottom: 16px; padding: 26px 28px;
  background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 10px;
  box-shadow: 0 5px 18px rgba(33, 56, 93, .035);
}
.hero-copy {
  min-width: 0; max-width: 780px;
  h1 { margin: 4px 0 8px; color: #1d2b4d; font-size: 24px; font-weight: 700; line-height: 1.2; }
  p { margin: 0; color: var(--oa-muted, #8796ad); font-size: 14px; line-height: 1.6; }
}
.hero-kicker { color: var(--oa-primary, #2878f0); font-size: 12px; font-weight: 700; }
.hero-actions { display: flex; align-items: center; gap: 12px; flex-shrink: 0; }
.hero-hint { display: inline-flex; align-items: center; gap: 8px; color: #61718b; font-size: 13px; white-space: nowrap; }
.hero-hint i { display: inline-block; width: 8px; height: 8px; border-radius: 50%; background: #f2a33a; }

.ledger-stats { margin-bottom: 16px; }

.stat-card {
  position: relative; display: flex; align-items: center; gap: 14px;
  min-height: 118px; margin-bottom: 16px; padding: 18px 20px; overflow: hidden;
  background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 10px;
  box-shadow: 0 5px 18px rgba(33, 56, 93, .035);
  transition: border-color .2s, box-shadow .2s, transform .2s;
  animation: stat-rise .5s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i, 0) * 80ms);
  &:hover { border-color: #c9dcf8; box-shadow: 0 8px 22px rgba(33, 56, 93, .08); transform: translateY(-2px); }
  &.is-total { --tone: #2878f0; }
  &.is-cause { --tone: #21a881; }
  &.is-exempt { --tone: #e79a24; }
  &.is-early { --tone: #0e8f9e; }
  &.is-owner { --tone: #7465d6; }
  &.is-warn { --tone: #f56c6c; }
}
@keyframes stat-rise {
  from { opacity: 0; translate: 0 14px; }
  to { opacity: 1; translate: 0 0; }
}
.stat-glow { position: absolute; inset: 0; border-radius: inherit; overflow: hidden; pointer-events: none; }
.stat-glow::before {
  content: ''; position: absolute; left: -20%; top: -55%; width: 140%; height: 210%;
  background: radial-gradient(closest-side, color-mix(in srgb, var(--tone) 11%, transparent), transparent 72%);
  animation: glow-drift 7s ease-in-out infinite; animation-delay: calc(var(--i) * 900ms);
}
@keyframes glow-drift {
  0% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
  30% { transform: translate3d(13%, -9%, 0) scale(1.2); opacity: 1; }
  62% { transform: translate3d(17%, 5%, 0) scale(1.05); opacity: .74; }
  100% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
}
.stat-glow::after {
  content: ''; position: absolute; inset: 0; opacity: 0;
  background: radial-gradient(190px circle at var(--mx, 50%) var(--my, 50%),
              color-mix(in srgb, var(--tone) 16%, transparent), transparent 66%);
  transition: opacity .3s ease;
}
.stat-card:hover .stat-glow::after { opacity: 1; }
.info, .stat-viz { position: relative; z-index: 1; }
.stat-icon {
  position: relative; display: inline-flex; align-items: center; justify-content: center;
  width: 48px; height: 48px; flex: 0 0 48px; border-radius: 8px;
  background: color-mix(in srgb, var(--tone) 13%, #fff); color: var(--tone); font-size: 23px;
}
.stat-viz { position: relative; display: grid; place-items: center; flex: 0 0 auto; margin-left: auto; padding-left: 10px; }
.stat-card {
  .info {
    position: relative;
    .num {
      color: #1d2b4d; font-size: 27px; font-weight: 700; line-height: 1.1;
      font-variant-numeric: tabular-nums; transition: color .24s ease;
      em { margin-left: 2px; font-size: 14px; font-style: normal; font-weight: 600; color: #71809a; }
    }
    .title { margin-top: 7px; color: #71809a; font-size: 13px; }
  }
  &:hover .info .num { color: var(--tone); }
}

.panel {
  margin-bottom: 16px; padding: 16px 18px;
  background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 10px;
  box-shadow: 0 5px 18px rgba(33, 56, 93, .035);
}
.panel-caption {
  margin-bottom: 12px;
  h2 { margin: 0; color: #1d2b4d; font-size: 15px; font-weight: 600; }
  p { margin: 4px 0 0; color: #8796ad; font-size: 12px; }
}
.pager { display: flex; justify-content: flex-end; padding: 12px 2px 2px; }
/* 两栏排行榜之间的竖向分隔线：与逾期台账同款——贴第二栏左缘、上下留空隙；
   右栏内容左移量见 index.scss 的 .ledger-rank 规则 */
.ledger-rank > .el-col + .el-col { position: relative; }
.ledger-rank > .el-col + .el-col::before {
  content: ''; position: absolute; left: 0; top: 4px; bottom: 14px; width: 1px;
  background: var(--oa-border, #ebeef5); pointer-events: none;
}
.rank-item {
  display: flex; align-items: center; gap: 10px; padding: 7px 0; border-bottom: 1px dashed #eef1f6;
  cursor: pointer; font-size: 13px; color: #52627d;
  &:last-child { border-bottom: none; }
}
.rank-name {
  flex: 0 0 190px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #303133;
  .rank-dept { margin-left: 6px; color: #909399; font-size: 12px; font-style: normal; }
}
.rank-bar { flex: 1; height: 8px; border-radius: 5px; background: #f0f3f8; overflow: hidden; }
.rank-bar i {
  display: block; height: 100%; border-radius: 5px;
  background: linear-gradient(90deg, #7aa7f5, #7465d6);
  animation: rank-grow .8s cubic-bezier(.22, .68, .36, 1) both;
}
@keyframes rank-grow { from { width: 0 !important; } }
.rank-val { flex: 0 0 auto; font-weight: 600; color: #52627d; font-variant-numeric: tabular-nums; }

.list-card {
  margin-bottom: 16px; padding: 14px 16px;
  background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 10px;
}
.tbl-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px; }
.tbl-title { font-size: 15px; font-weight: 600; color: #303133; }
.tbl-icons { display: flex; align-items: center; gap: 8px; }

.status-tabs.is-inner { border-bottom: 1px solid #e4e7ed; padding: 0; margin-bottom: 12px; }
.status-tabs { display: flex; gap: 4px; }
.stab { position: relative; padding: 10px 16px; font-size: 14px; color: #606266; cursor: pointer; }
.stab:hover { color: var(--el-color-primary); }
.stab.active { color: var(--el-color-primary); font-weight: 600; }
.stab.active::after {
  content: ''; position: absolute; left: 12px; right: 12px; bottom: 0; height: 2px;
  background: var(--el-color-primary);
}

.filter-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.text-mute { color: #909399; font-size: 13px; }
.num { font-weight: 600; color: #303133; font-variant-numeric: tabular-nums; }
.num-danger { font-weight: 600; color: #f56c6c; font-variant-numeric: tabular-nums; }
.num-warning { font-weight: 600; color: #e6a23c; font-variant-numeric: tabular-nums; }
.num-success { font-weight: 600; color: #21a881; font-variant-numeric: tabular-nums; }
.divider { color: #dcdfe6; margin: 0 3px; }

.detail-summary { display: flex; gap: 8px; flex-wrap: wrap; margin-bottom: 12px; }
.ds-item {
  flex: 1; min-width: 96px; padding: 10px 12px;
  background: #fafbfd; border: 1px solid #ebeef5; border-radius: 8px;
  span { display: block; color: #909399; font-size: 12px; }
  b { display: block; margin-top: 4px; color: #1d2b4d; font-size: 20px; font-weight: 700; font-variant-numeric: tabular-nums; }
}
.detail-alert { margin-bottom: 12px; }

@media (max-width: 768px) {
  .stat-viz { display: none; }
  .ledger-hero { flex-direction: column; align-items: flex-start; }
  .rank-name { flex-basis: 140px; }
}
@media (prefers-reduced-motion: reduce) {
  .stat-card { animation: none !important; }
  .stat-card, .info .num { transition: none !important; }
  .stat-glow::before { animation: none; transform: translate3d(-16%, 7%, 0); opacity: .85; }
  .rank-bar i { animation: none; }
}
</style>
