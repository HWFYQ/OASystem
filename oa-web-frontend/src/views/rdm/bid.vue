<template>
  <div class="rdm-page bid-page">
    <!-- 统计卡：动效与流程中心一致（错峰入场 + 常驻柔光漂移 + 光标追随高光），
         四张卡各配一种形态的动效图，颜色从 --tone 派生 -->
    <el-row :gutter="16" class="bid-stats">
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
      <el-input v-model="query.keyword" placeholder="项目 / 业主" clearable style="width: 220px" @keyup.enter="loadList" />
      <el-select v-model="query.result" placeholder="投标结果" clearable style="width: 130px" @change="loadList">
        <el-option label="待开标" value="PENDING" />
        <el-option label="已中标" value="WON" />
        <el-option label="未中标" value="LOST" />
      </el-select>
      <el-button type="primary" @click="loadList">查询</el-button>
      <el-button type="success" @click="openCreate">登记投标</el-button>
    </div>

    <el-table :data="rows" border stripe v-loading="loading">
      <el-table-column prop="bid_code" label="投标编号" width="130" />
      <el-table-column prop="project_name" label="投标项目" min-width="180" show-overflow-tooltip />
      <el-table-column prop="owner_name" label="业主单位" min-width="160" show-overflow-tooltip />
      <el-table-column label="投标报价(元)" width="140" align="right">
        <template #default="{ row }">{{ money(row.bid_amount) }}</template>
      </el-table-column>
      <el-table-column label="中标金额(元)" width="140" align="right">
        <template #default="{ row }">{{ money(row.win_amount) }}</template>
      </el-table-column>
      <el-table-column prop="bid_date" label="开标日期" width="110" />
      <el-table-column label="保证金(元)" width="130" align="right">
        <template #default="{ row }">{{ money(row.bond_amount) }}</template>
      </el-table-column>
      <el-table-column label="保证金状态" width="110">
        <template #default="{ row }">
          <el-tag :type="row.bond_status === 'RETURNED' ? 'success' : (row.bond_status === 'PAID' ? 'warning' : 'info')" effect="light">
            {{ bondStatusLabel(row.bond_status) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="距到期天数" width="110" align="right">
        <template #default="{ row }">{{ row.bond_due_days ?? '-' }}</template>
      </el-table-column>
      <el-table-column label="投标结果" width="110">
        <template #default="{ row }">
          <el-tag :type="row.result === 'WON' ? 'success' : (row.result === 'LOST' ? 'danger' : 'info')" effect="light">
            {{ resultLabel(row.result) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
      <el-table-column label="操作" width="170" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openResult(row)">登记结果</el-button>
          <el-button link type="warning" :disabled="row.bond_status !== 'PAID'" @click="returnBond(row)">保证金退回</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="createVisible" title="登记投标" width="560px">
      <el-form :model="form" label-width="120px">
        <el-form-item label="投标项目"><el-input v-model="form.projectName" /></el-form-item>
        <el-form-item label="业主单位"><el-input v-model="form.ownerName" /></el-form-item>
        <el-form-item label="投标报价"><el-input-number v-model="form.bidAmount" :min="0" :step="100000" style="width: 100%" /></el-form-item>
        <el-form-item label="开标日期"><el-date-picker v-model="form.bidDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="保证金"><el-input-number v-model="form.bondAmount" :min="0" :step="10000" style="width: 100%" /></el-form-item>
        <el-form-item label="保证金状态">
          <el-select v-model="form.bondStatus" style="width: 100%">
            <el-option label="无保证金" value="NONE" />
            <el-option label="已支付" value="PAID" />
            <el-option label="已退回" value="RETURNED" />
          </el-select>
        </el-form-item>
        <el-form-item label="保证金支付日"><el-date-picker v-model="form.bondPaidDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="应退日期"><el-date-picker v-model="form.bondDueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="form.remark" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreate">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="resultVisible" title="登记投标结果" width="480px">
      <el-form :model="resultForm" label-width="120px">
        <el-form-item label="投标项目"><el-input v-model="resultForm.projectName" disabled /></el-form-item>
        <el-form-item label="投标结果">
          <el-select v-model="resultForm.result" style="width: 100%">
            <el-option label="待开标" value="PENDING" />
            <el-option label="已中标" value="WON" />
            <el-option label="未中标" value="LOST" />
          </el-select>
        </el-form-item>
        <el-form-item label="中标金额"><el-input-number v-model="resultForm.winAmount" :min="0" :step="100000" style="width: 100%" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="resultForm.remark" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resultVisible = false">取消</el-button>
        <el-button type="primary" @click="submitResult">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Money, CircleCheck, Coin, Timer } from '@element-plus/icons-vue'
import CountUpValue from '@/components/CountUpValue.vue'
import MiniHexComb from '@/views/rdm/components/MiniHexComb.vue'
import MiniRadialRings from '@/views/process/components/MiniRadialRings.vue'
import MiniRunnerTrack from '@/views/rdm/components/MiniRunnerTrack.vue'
import MiniRippleSplit from '@/views/rdm/components/MiniRippleSplit.vue'
import { pmsBidsApi, pmsBidAddApi, pmsBidUpdateApi, pmsBondSummaryApi } from '@/api/rdm'

const rows = ref([])
const loading = ref(false)
const summary = ref({})
const query = reactive({ keyword: '', result: '' })
const createVisible = ref(false)
const resultVisible = ref(false)
const form = reactive({
  projectName: '', ownerName: '', bidAmount: 0, bondAmount: 0, bondStatus: 'NONE',
  bondPaidDate: '', bondDueDate: '', bidDate: '', remark: ''
})
const resultForm = reactive({ bidId: null, projectName: '', result: 'PENDING', winAmount: 0, remark: '' })

const money = (v) => (v === null || v === undefined) ? '-' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const wan = (v) => (v === null || v === undefined) ? '-' : (Number(v) / 10000).toFixed(2) + ' 万'
/* 卡片数字要滚动计数，取纯数值；表格里带单位的展示仍用上面的 wan */
const wanNum = (v) => Number(((Number(v) || 0) / 10000).toFixed(2))
const resultLabel = (v) => ({ PENDING: '待开标', WON: '已中标', LOST: '未中标' }[v] || v)
const bondStatusLabel = (v) => ({ NONE: '无保证金', PAID: '已支付', RETURNED: '已退回' }[v] || v)

/**
 * 四张卡：后端口径是「已付未退」和「已退」两个存量金额，
 * 两者相加才是累计支付过多少；在押部分就是没收回来的风险敞口。
 */
const cards = computed(() => {
  const s = summary.value
  const paid = Number(s.paidAmount) || 0
  const returned = Number(s.returnedAmount) || 0
  const total = paid + returned
  const dueSoon = Number(s.dueSoonCount) || 0
  return [
    {
      key: 'paid', tone: 'is-paid', icon: Money, title: '在押保证金',
      value: wanNum(paid), unit: ' 万元', hint: '待对方退回',
      viz: { comp: MiniRunnerTrack, props: { ratio: total ? paid / total : 0, color: '#2878f0' } }
    },
    {
      key: 'returned', tone: 'is-returned', icon: CircleCheck, title: '已退保证金',
      value: wanNum(returned), unit: ' 万元', hint: total ? `占累计 ${Math.round(returned / total * 100)}%` : '暂无',
      viz: { comp: MiniRadialRings, props: { done: returned, pending: paid, color: '#21a881', pendingColor: '#2878f0' } }
    },
    {
      key: 'total', tone: 'is-total', icon: Coin, title: '累计支付',
      value: wanNum(total), unit: ' 万元', hint: `含在押 ${wanNum(paid)} 万`,
      viz: { comp: MiniHexComb, props: { active: total > 0, color: '#7465d6' } }
    },
    {
      key: 'dueSoon', tone: 'is-due', icon: Timer, title: '30天内到期',
      value: dueSoon, unit: ' 笔', hint: `统计日期 ${s.asOfDate || '-'}`,
      viz: { comp: MiniRippleSplit, props: { active: dueSoon > 0, color: '#f56c6c' } }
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
    rows.value = await pmsBidsApi(query) || []
    summary.value = await pmsBondSummaryApi() || {}
  } finally { loading.value = false }
}

function openCreate() { createVisible.value = true }

async function submitCreate() {
  await pmsBidAddApi(form)
  ElMessage.success('投标已登记')
  createVisible.value = false
  loadList()
}

function openResult(row) {
  resultForm.bidId = row.bid_id
  resultForm.projectName = row.project_name
  resultForm.result = row.result
  resultForm.winAmount = row.win_amount || 0
  resultForm.remark = row.remark || ''
  resultVisible.value = true
}

async function submitResult() {
  await pmsBidUpdateApi(resultForm)
  ElMessage.success('投标结果已更新')
  resultVisible.value = false
  loadList()
}

async function returnBond(row) {
  await pmsBidUpdateApi({ bidId: row.bid_id, bondStatus: 'RETURNED' })
  ElMessage.success('保证金已登记退回')
  loadList()
}

onMounted(loadList)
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
.stat-card.is-paid { --tone: #2878f0; }
.stat-card.is-returned { --tone: #21a881; }
.stat-card.is-total { --tone: #7465d6; }
.stat-card.is-due { --tone: #f56c6c; }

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
/* 迷你图内部写死了深色描边，暗色主题下会在深底上消失，这里统一换成主题色 */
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
