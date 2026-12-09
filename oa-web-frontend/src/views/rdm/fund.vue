<template>
  <div class="rdm-page">
    <!-- 统计卡：动效与流程中心一致（错峰入场 + 常驻柔光漂移 + 光标追随高光），
         四张卡各配一种形态的动效图，颜色从 --tone 派生 -->
    <el-row :gutter="16" class="fund-stats">
      <el-col v-for="(card, index) in cards" :key="card.key" :xs="24" :sm="12" :lg="6">
        <div class="stat-card" :class="card.tone" :style="{ '--i': index }"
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

    <div class="rdm-toolbar">
      <el-select v-model="query.direction" placeholder="收付方向" clearable style="width: 130px" @change="loadList">
        <el-option label="收款" value="IN" />
        <el-option label="付款" value="OUT" />
      </el-select>
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 130px" @change="loadList">
        <el-option label="计划中" value="PLANNED" />
        <el-option label="审批中" value="APPROVING" />
        <el-option label="已收/已付" value="DONE" />
      </el-select>
      <el-select v-model="query.projectId" placeholder="所属项目" clearable filterable style="width: 220px" @change="loadList">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-button type="primary" @click="loadList">查询</el-button>
      <el-button type="success" @click="openCreate">登记收付款</el-button>
    </div>

    <el-table :data="rows" border stripe v-loading="loading">
      <el-table-column prop="fund_code" label="单据编号" width="140" />
      <el-table-column prop="project_name" label="项目" min-width="160" show-overflow-tooltip />
      <el-table-column label="方向" width="80">
        <template #default="{ row }">
          <el-tag :type="row.direction === 'IN' ? 'success' : 'warning'" effect="light">
            {{ row.direction === 'IN' ? '收' : '付' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="款项类型" width="110">
        <template #default="{ row }">{{ fundTypeLabel(row.fund_type) }}</template>
      </el-table-column>
      <el-table-column prop="payee_name" label="往来单位" min-width="150" show-overflow-tooltip />
      <el-table-column label="金额(元)" width="140" align="right">
        <template #default="{ row }">{{ money(row.amount) }}</template>
      </el-table-column>
      <el-table-column prop="planned_date" label="计划日期" width="110" />
      <el-table-column prop="actual_date" label="实际日期" width="110" />
      <el-table-column prop="status" label="状态" width="110">
        <template #default="{ row }">
          <el-tag :type="['RECEIVED', 'PAID'].includes(row.status) ? 'success' : 'primary'" effect="light">
            {{ statusLabel(row.status) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="180" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" :disabled="row.status !== 'PLANNED'" @click="submit(row)">提交审批</el-button>
          <el-button link type="warning" :disabled="['RECEIVED', 'PAID'].includes(row.status)" @click="settle(row)">收付执行</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="createVisible" title="登记收付款" width="560px">
      <el-form :model="form" label-width="120px">
        <el-form-item label="所属项目">
          <el-select v-model="form.projectId" filterable style="width: 100%">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="收付方向">
          <el-select v-model="form.direction" style="width: 100%">
            <el-option label="收款" value="IN" />
            <el-option label="付款" value="OUT" />
          </el-select>
        </el-form-item>
        <el-form-item label="款项类型">
          <el-select v-model="form.fundType" style="width: 100%">
            <el-option v-for="t in options.fundTypes || []" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="关联合同">
          <el-select v-model="form.contractId" clearable filterable style="width: 100%">
            <el-option v-for="c in contracts" :key="c.contract_id" :label="c.contract_name" :value="c.contract_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="金额(元)"><el-input-number v-model="form.amount" :min="0" :step="10000" style="width: 100%" /></el-form-item>
        <el-form-item label="计划收付日"><el-date-picker v-model="form.plannedDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="form.remark" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreate">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Money, Timer, Wallet, Clock } from '@element-plus/icons-vue'
import CountUpValue from '@/components/CountUpValue.vue'
import MiniRadialRings from '@/views/process/components/MiniRadialRings.vue'
import MiniRiseArc from '@/views/rdm/components/MiniRiseArc.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import MiniRippleSplit from '@/views/rdm/components/MiniRippleSplit.vue'
import {
  pmsFundsApi, pmsFundAddApi, pmsFundSubmitApi, pmsFundSettleApi, pmsFundSummaryApi,
  pmsProjectListApi, pmsContractsApi, pmsOptionsApi
} from '@/api/rdm'

const rows = ref([])
const projects = ref([])
const contracts = ref([])
const options = ref({})
const summary = ref({})
const loading = ref(false)
const query = reactive({ direction: '', status: '', projectId: null })
const createVisible = ref(false)
const form = reactive({ projectId: null, direction: 'IN', fundType: 'PROGRESS', contractId: null, amount: 0, plannedDate: '', remark: '' })

const money = (v) => (v === null || v === undefined) ? '-' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
/* 卡片数字要滚动计数，取纯数值；表格里带单位的展示用 money */
const wanNum = (v) => Number(((Number(v) || 0) / 10000).toFixed(2))
const fundTypeLabel = (v) => (options.value.fundTypes || []).find(t => t.value === v)?.label || v
const statusLabel = (v) => ({ PLANNED: '计划中', APPROVING: '审批中', RECEIVED: '已收款', PAID: '已付款', CANCELLED: '已取消' }[v] || v)

/**
 * 四张卡：收款和付款各自一组，每组用「已完成 + 未完成」的进度关系配图。
 * 这样就不用猜 217 万是多还是少——环上直接给出已收和未收的比例。
 */
const cards = computed(() => {
  const s = summary.value
  const received = Number(s.received) || 0
  const receivable = Number(s.receivable) || 0
  const paid = Number(s.paid) || 0
  const payable = Number(s.payable) || 0
  const inTotal = received + receivable
  const outTotal = paid + payable
  return [
    {
      key: 'received', tone: 'is-received', icon: Money, title: '已收款',
      value: wanNum(received), unit: ' 万元', decimals: 2,
      hint: inTotal ? `回款完成 ${Math.round(received / inTotal * 100)}%` : '暂无收款计划',
      viz: { comp: MiniRadialRings, props: { done: received, pending: receivable, color: '#21a881', pendingColor: '#e8681a' } }
    },
    {
      key: 'receivable', tone: 'is-receivable', icon: Timer, title: '应收未收',
      value: wanNum(receivable), unit: ' 万元', decimals: 2,
      hint: inTotal ? `占应收 ${Math.round(receivable / inTotal * 100)}%` : '暂无应收',
      viz: { comp: MiniRiseArc, props: { ratio: inTotal ? receivable / inTotal : 0, color: '#e8681a' } }
    },
    {
      key: 'paid', tone: 'is-paid', icon: Wallet, title: '已付款',
      value: wanNum(paid), unit: ' 万元', decimals: 2,
      hint: outTotal ? `占付款计划 ${Math.round(paid / outTotal * 100)}%` : '暂无付款计划',
      viz: { comp: MiniStackBlocks, props: { ratio: outTotal ? paid / outTotal : 0, segments: 5, color: '#7465d6' } }
    },
    {
      key: 'payable', tone: 'is-payable', icon: Clock, title: '应付未付',
      value: wanNum(payable), unit: ' 万元', decimals: 2,
      hint: payable ? '待安排资金支付' : '没有待付项',
      viz: { comp: MiniRippleSplit, props: { active: payable > 0, color: '#f56c6c' } }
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

async function loadList() {
  loading.value = true
  try {
    const params = { ...query }
    if (params.status === 'DONE') { params.status = null; params.done = true }
    rows.value = await pmsFundsApi(params) || []
    summary.value = await pmsFundSummaryApi({ projectId: query.projectId }) || {}
  } finally { loading.value = false }
}

function openCreate() { createVisible.value = true }

async function submitCreate() {
  await pmsFundAddApi(form)
  ElMessage.success('资金单已登记')
  createVisible.value = false
  loadList()
}

async function submit(row) {
  const res = await pmsFundSubmitApi(row.fund_id)
  ElMessage.success(`已提交审批，流程ID ${res?.processId ?? '-'}`)
  loadList()
}

async function settle(row) {
  await pmsFundSettleApi(row.fund_id)
  ElMessage.success('已登记收付执行')
  loadList()
}

onMounted(async () => {
  projects.value = await pmsProjectListApi() || []
  contracts.value = await pmsContractsApi() || []
  options.value = await pmsOptionsApi() || {}
  await loadList()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.rdm-toolbar { display: flex; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }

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

/* 每张卡一个色调，柔光、图标底色、数字悬停色都从这儿派生 */
.stat-card.is-received { --tone: #21a881; }
.stat-card.is-receivable { --tone: #e8681a; }
.stat-card.is-paid { --tone: #7465d6; }
.stat-card.is-payable { --tone: #f56c6c; }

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

.info, .stat-viz { position: relative; z-index: 1; }
.stat-icon {
  position: relative; display: inline-flex; align-items: center; justify-content: center;
  width: 48px; height: 48px; flex: 0 0 48px; border-radius: 8px;
  background: color-mix(in srgb, var(--tone) 14%, var(--oa-surface)); color: var(--tone); font-size: 23px;
}
.stat-viz { position: relative; display: grid; place-items: center; flex: 0 0 auto; margin-left: auto; padding-left: 10px; }
/* 迷你图有两种写法：预留了 --mini-* 变量的走变量，写死深色的用 :deep 覆盖。
   否则暗色主题下轨道和指针会陷进深色卡片里看不见。 */
.stat-viz {
  --mini-track: var(--oa-border);
  --mini-cell: var(--oa-border);
  --mini-value: var(--oa-text);
  --mini-value-unit: var(--oa-muted);
  --mini-needle: var(--oa-text);
}
.stat-viz :deep(.pct) { color: var(--oa-text); }
.stat-viz :deep(.pct i) { color: var(--oa-muted); }
.stat-viz :deep(.track) { stroke: var(--oa-border); }
.stat-viz :deep(.needle line) { stroke: var(--oa-text); }
.stat-viz :deep(.hub) { fill: var(--oa-text); }
.stat-viz :deep(.rail) { background: var(--oa-border); }
.stat-viz :deep(.mark.end) { background: var(--oa-border); }
.stat-card .info .num {
  color: var(--oa-text); font-size: 27px; font-weight: 700; line-height: 1.1;
  font-variant-numeric: tabular-nums; transition: color .24s ease;
}
.stat-card .info .num em { margin-left: 2px; font-size: 14px; font-style: normal; font-weight: 600; color: var(--oa-muted); }
.stat-card .info .title { margin-top: 7px; color: var(--oa-muted); font-size: 13px; }
.stat-card .info .hint { margin-top: 3px; color: var(--oa-muted); font-size: 12px; opacity: .85; }
.stat-card:hover .info .num { color: var(--tone); }

@media (max-width: 768px) { .stat-viz { display: none; } }
@media (prefers-reduced-motion: reduce) {
  /* 只关入场与过渡；常驻柔光降级为静态保留，颜色不该消失 */
  .stat-card { animation: none !important; }
  .stat-card, .info .num { transition: none !important; }
  .stat-glow::before { animation: none; transform: translate3d(-16%, 7%, 0); opacity: .85; }
}
</style>
