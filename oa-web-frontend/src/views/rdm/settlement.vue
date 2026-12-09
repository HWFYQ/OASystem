<template>
  <div class="settle-page">
    <el-card shadow="never" class="work-card">
      <div class="work-head">
        <div class="hl">
          <span class="label">结项项目</span>
          <el-select v-model="projectId" filterable placeholder="选择项目" style="width: 280px" @change="loadProject">
            <el-option v-for="p in projects" :key="p.project_id"
                       :label="`${p.project_code || ''} ${p.project_name}`" :value="p.project_id" />
          </el-select>
          <el-tag v-if="preview.projectStatus" size="small" effect="plain" class="status-tag">
            {{ statusText(preview.projectStatus) }}
          </el-tag>
        </div>
        <div class="hr">
          <el-button :icon="Refresh" @click="loadProject">重新体检</el-button>
          <el-button type="primary" :icon="Document" :disabled="!canSettle" @click="createDraft">生成决算草稿</el-button>
        </div>
      </div>

      <el-empty v-if="!projectId" description="选择一个项目开始结项" :image-size="80" />

      <template v-else>
        <el-row :gutter="12" class="stat-row">
          <el-col :span="6">
            <BizStatCard title="终版收入" :value="wan(preview.revenueFinal)" unit=" 万" :decimals="2"
                         tone="is-blue" :icon="Tickets" :index="0"
                         :hint="`合同 ${money(preview.revenueContract)} + 变更 ${money(preview.revenueChange)}`"
                         :viz="MiniStackBlocks" :viz-props="{ ratio: preview.revenueFinal ? Math.min(Number(preview.revenueContract || 0) / Number(preview.revenueFinal || 1), 1) : 0, segments: 5, color: '#2878f0' }" />
          </el-col>
          <el-col :span="6">
            <BizStatCard title="终版成本" :value="wan(preview.costFinal)" unit=" 万" :decimals="2"
                         tone="is-orange" :icon="Coin" :index="1"
                         :hint="`人工 ${money(preview.costLabor)} · 分包 ${money(preview.costSubcontract)} · 其他 ${money(preview.costOther)}`"
                         :viz="MiniRunnerTrack" :viz-props="{ ratio: preview.revenueFinal ? Math.min(Number(preview.costFinal || 0) / Number(preview.revenueFinal || 1), 1) : 0, color: '#e8681a' }" />
          </el-col>
          <el-col :span="6">
            <BizStatCard title="毛利" :value="wan(preview.grossProfit)" unit=" 万" :decimals="2"
                         :tone="Number(preview.grossProfit) >= 0 ? 'is-green' : 'is-red'" :icon="TrendCharts" :index="2"
                         :num-class="Number(preview.grossProfit) >= 0 ? '' : 'danger'"
                         :hint="`毛利率 ${pct(preview.grossRate)}`"
                         :viz="MiniRiseArc" :viz-props="{ ratio: Math.max(Math.min(Number(preview.grossRate || 0), 1), 0), color: Number(preview.grossProfit) >= 0 ? '#21a881' : '#f56c6c' }" />
          </el-col>
          <el-col :span="6">
            <BizStatCard title="提成终版" :value="wan(preview.commissionFinal)" unit=" 万" :decimals="2"
                         tone="is-purple" :icon="Money" :index="3"
                         :hint="`已发 ${money(preview.commissionPaid)}，差额 ${money(preview.commissionDiff)}`"
                         :viz="MiniGaugeRing" :viz-props="{ ratio: preview.commissionFinal ? Math.min(Number(preview.commissionPaid || 0) / Number(preview.commissionFinal || 1), 1) : 0, color: '#7465d6' }" />
          </el-col>
        </el-row>

        <el-row :gutter="12">
          <el-col :span="10">
            <div class="block-title">
              结项体检
              <span class="badge-block" v-if="check.blockCount">{{ check.blockCount }} 项阻断</span>
              <span class="badge-warn" v-if="check.warnCount">{{ check.warnCount }} 项提醒</span>
              <span class="badge-pass" v-if="canSettle">可结项</span>
            </div>
            <ul class="check-list">
              <li v-for="c in check.checks" :key="c.code" :class="'chk-' + c.level">
                <i class="dot"></i>
                <div class="chk-body">
                  <div class="chk-name">
                    {{ c.name }}
                    <span class="chk-level">{{ levelText(c.level) }}</span>
                  </div>
                  <div class="chk-msg">{{ c.message }}</div>
                </div>
              </li>
            </ul>
          </el-col>

          <el-col :span="14">
            <div class="block-title">决算试算</div>
            <table class="calc-table">
              <tbody>
                <tr class="group"><td colspan="2">收入</td></tr>
                <tr><td>合同原值</td><td class="num">{{ money(preview.revenueContract) }}</td></tr>
                <tr><td>已生效变更</td><td class="num">{{ money(preview.revenueChange) }}</td></tr>
                <tr class="total"><td>终版收入</td><td class="num">{{ money(preview.revenueFinal) }}</td></tr>
                <tr class="group"><td colspan="2">成本</td></tr>
                <tr><td>人工</td><td class="num">{{ money(preview.costLabor) }}</td></tr>
                <tr><td>分包 / 采购</td><td class="num">{{ money(preview.costSubcontract) }}</td></tr>
                <tr><td>其他（云、工具、差旅）</td><td class="num">{{ money(preview.costOther) }}</td></tr>
                <tr class="total"><td>终版成本</td><td class="num">{{ money(preview.costFinal) }}</td></tr>
                <tr><td>目标成本</td><td class="num">{{ money(preview.budgetCost) }}</td></tr>
                <tr>
                  <td>成本偏差</td>
                  <td class="num" :class="Number(preview.costVariance) > 0 ? 'danger' : 'ok'">
                    {{ Number(preview.costVariance) > 0 ? '超支 ' : '节约 ' }}{{ money(Math.abs(Number(preview.costVariance || 0))) }}
                  </td>
                </tr>
                <tr class="group"><td colspan="2">往来</td></tr>
                <tr><td>应收余额</td><td class="num danger">{{ money(preview.receivableBalance) }}</td></tr>
                <tr><td>应付余额</td><td class="num warn">{{ money(preview.payableBalance) }}</td></tr>
                <tr><td>应收质保（业主压款）</td><td class="num">{{ money(preview.retentionReceivable) }}</td></tr>
                <tr><td>应付质保（压供应商）</td><td class="num">{{ money(preview.retentionPayable) }}</td></tr>
              </tbody>
            </table>
          </el-col>
        </el-row>

        <div class="block-title" style="margin-top: 16px">批准后将生成的质保金台账</div>
        <el-table :data="preview.retentionPlan || []" size="small" border>
          <el-table-column prop="directionText" label="方向" width="110" />
          <el-table-column prop="source" label="来源单据" min-width="180" />
          <el-table-column label="金额" width="130" align="right">
            <template #default="{ row }">{{ money(row.amount) }}</template>
          </el-table-column>
          <el-table-column prop="dueDate" label="质保到期日" width="130">
            <template #default="{ row }">{{ row.dueDate || '未约定' }}</template>
          </el-table-column>
        </el-table>
      </template>
    </el-card>

    <el-card shadow="never" class="list-card">
      <el-tabs v-model="tab">
        <el-tab-pane label="决算单" name="list">
          <el-table :data="settlements" v-loading="loading" stripe>
            <el-table-column label="决算单" min-width="180">
              <template #default="{ row }">
                <div class="proj-name">{{ row.settlement_code }}</div>
                <div class="proj-sub">{{ row.project_name }}</div>
              </template>
            </el-table-column>
            <el-table-column label="终版收入" width="120" align="right">
              <template #default="{ row }">{{ money(row.revenue_final) }}</template>
            </el-table-column>
            <el-table-column label="终版成本" width="120" align="right">
              <template #default="{ row }">{{ money(row.cost_final) }}</template>
            </el-table-column>
            <el-table-column label="毛利" width="120" align="right">
              <template #default="{ row }">
                <span :class="Number(row.gross_profit) >= 0 ? 'ok' : 'danger'">{{ money(row.gross_profit) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="毛利率" width="90" align="right">
              <template #default="{ row }">{{ pct(row.gross_rate) }}</template>
            </el-table-column>
            <el-table-column label="提成差额" width="115" align="right">
              <template #default="{ row }">{{ money(row.commission_diff) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="95">
              <template #default="{ row }">
                <span :class="'risk-' + row.riskLevel">{{ row.statusText }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="200" align="center">
              <template #default="{ row }">
                <el-button v-if="row.status === 'DRAFT' && canManage" link type="primary" @click="recalc(row)">重算</el-button>
                <el-button v-if="row.status === 'DRAFT' && canManage" link type="primary" @click="submit(row)">提交</el-button>
                <template v-if="row.status === 'APPROVING' && canApprove">
                  <el-button link type="success" @click="approve(row)">批准冻结</el-button>
                  <el-button link type="danger" @click="reject(row)">驳回</el-button>
                </template>
                <el-button v-if="row.status === 'APPROVED' && canApprove" link type="warning" @click="revoke(row)">撤销</el-button>
                <el-button link @click="showDetail(row)">详情</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-if="!loading && !settlements.length" description="还没有决算单" :image-size="70" />
        </el-tab-pane>

        <el-tab-pane label="质保金台账" name="retention">
          <el-table :data="retentions" v-loading="loading">
            <el-table-column label="方向" width="110">
              <template #default="{ row }">
                <el-tag size="small" effect="plain" :type="row.direction === 'RECEIVE' ? 'success' : 'warning'">
                  {{ row.direction === 'RECEIVE' ? '应收质保' : '应付质保' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="partner_name" label="往来单位" min-width="180" />
            <el-table-column label="金额" width="120" align="right">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
            <el-table-column prop="due_date" label="到期日" width="115" />
            <el-table-column label="距到期" width="110">
              <template #default="{ row }">
                <span v-if="row.days_to_due != null"
                      :class="Number(row.days_to_due) > 0 ? 'warn' : 'ok'">
                  {{ Number(row.days_to_due) > 0 ? '还有 ' + row.days_to_due + ' 天' : '已到期' }}
                </span>
                <span v-else class="proj-sub">未约定</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag size="small" effect="plain"
                        :type="row.status === 'RELEASED' ? 'success' : row.status === 'VOID' ? 'info' : 'warning'">
                  {{ row.status === 'HOLD' ? '留存中' : row.status === 'RELEASED' ? '已释放' : '已作废' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="110" align="center">
              <template #default="{ row }">
                <el-button v-if="row.status === 'HOLD' && canManage" link type="primary" @click="release(row)">释放</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-if="!loading && !retentions.length" description="决算批准后自动生成质保金台账" :image-size="70" />
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Document, Tickets, Coin, TrendCharts, Money } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import BizStatCard from './components/BizStatCard.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import MiniRunnerTrack from './components/MiniRunnerTrack.vue'
import MiniRiseArc from './components/MiniRiseArc.vue'
import MiniGaugeRing from '@/views/dashboard/components/MiniGaugeRing.vue'
import {
  settleListApi, settleDetailApi, settlePrecheckApi, settlePreviewApi, settleCreateApi,
  settleRecalcApi, settleSubmitApi, settleApproveApi, settleRejectApi, settleRevokeApi,
  settleRetentionsApi, settleReleaseRetentionApi, pmsProjectListApi
} from '@/api/rdm'

const userStore = useUserStore()
const canManage = computed(() => userStore.hasPermission('rdm:settlement:manage'))
const canApprove = computed(() => userStore.hasPermission('rdm:settlement:approve'))

const tab = ref('list')
const loading = ref(false)
const projects = ref([])
const projectId = ref(null)
const settlements = ref([])
const retentions = ref([])
const preview = reactive({})
const check = reactive({ checks: [], blockCount: 0, warnCount: 0 })

const canSettle = computed(() => check.blockCount === 0)

const money = (v) => {
  const n = Number(v || 0)
  if (Math.abs(n) >= 10000) return (n / 10000).toFixed(1) + ' 万'
  return n.toFixed(2)
}
const pct = (v) => (Number(v || 0) * 100).toFixed(1) + '%'
const wan = (v) => Number((Number(v || 0) / 10000).toFixed(2))
const levelText = (l) => (l === 'block' ? '需处理' : l === 'warn' ? '需知情' : '通过')
const statusText = (s) => ({
  ACTIVE: '进行中', SUSPENDED: '已挂起', SETTLING: '结算中', CLOSED: '已关闭',
  DONE: '已完成', SIGNED: '已签约', WON: '已中标'
}[s] || s)

async function loadList() {
  loading.value = true
  try {
    settlements.value = await settleListApi({}) || []
    retentions.value = await settleRetentionsApi() || []
  } finally {
    loading.value = false
  }
}

async function loadProject() {
  if (!projectId.value) return
  const [pc, pv] = await Promise.all([
    settlePrecheckApi(projectId.value),
    settlePreviewApi(projectId.value)
  ])
  check.checks = pc.checks || []
  check.blockCount = pc.blockCount || 0
  check.warnCount = pc.warnCount || 0
  Object.keys(preview).forEach(k => delete preview[k])
  Object.assign(preview, pv || {})
}

async function createDraft() {
  if (!projectId.value) return
  const { value } = await ElMessageBox.prompt('决算说明（会记入决算单备查）', '生成决算草稿', {
    inputPlaceholder: '例如：项目已交付验收，尾款催收中',
    inputValue: ''
  })
  const id = await settleCreateApi(projectId.value, value || undefined)
  ElMessage.success('决算草稿已生成')
  await loadList()
  return id
}

async function recalc(row) {
  await settleRecalcApi(row.settlement_id)
  ElMessage.success('已按当前账面重算')
  await Promise.all([loadList(), loadProject()])
}

async function submit(row) {
  await settleSubmitApi(row.settlement_id)
  ElMessage.success('已提交审批')
  await loadList()
}

async function approve(row) {
  await ElMessageBox.confirm(
    '批准后该项目账面立即冻结：成本、应收、付款、变更都将无法再写入，项目状态置为已关闭。确认批准？',
    '批准决算', { type: 'warning' })
  const r = await settleApproveApi(row.settlement_id)
  ElMessage.success(`决算已生效，生成质保金 ${r.retentionCount || 0} 笔，项目已冻结`)
  await Promise.all([loadList(), loadProject()])
}

async function reject(row) {
  const { value } = await ElMessageBox.prompt('驳回原因', '驳回决算', {
    inputPattern: /\S+/, inputErrorMessage: '必须填写原因'
  })
  await settleRejectApi(row.settlement_id, value)
  ElMessage.success('已驳回')
  await loadList()
}

async function revoke(row) {
  const { value } = await ElMessageBox.prompt(
    '撤销后项目解冻、质保金台账作废，账面会重新开放。请填写原因：', '撤销决算',
    { inputPattern: /\S+/, inputErrorMessage: '必须填写原因', type: 'warning' })
  await settleRevokeApi(row.settlement_id, value)
  ElMessage.success('已撤销，项目已解冻')
  await Promise.all([loadList(), loadProject()])
}

async function showDetail(row) {
  const d = await settleDetailApi(row.settlement_id)
  const lines = [
    `项目：${d.project_name || ''}`,
    `终版收入：${money(d.revenue_final)}`,
    `终版成本：${money(d.cost_final)}（人工 ${money(d.cost_labor)} / 分包 ${money(d.cost_subcontract)} / 其他 ${money(d.cost_other)}）`,
    `毛利：${money(d.gross_profit)}（${pct(d.gross_rate)}）`,
    `应收余额：${money(d.receivable_balance)}，应付余额：${money(d.payable_balance)}`,
    `质保金：应收 ${money(d.retention_receivable)} / 应付 ${money(d.retention_payable)}`,
    `提成终版：${money(d.commission_final)}，已发 ${money(d.commission_paid)}，差额 ${money(d.commission_diff)}`,
    d.reject_reason ? `驳回/撤销原因：${d.reject_reason}` : ''
  ].filter(Boolean)
  ElMessageBox.alert(lines.join('<br/>'), `决算单 ${d.settlement_code}`, {
    dangerouslyUseHTMLString: true
  })
}

async function release(row) {
  const { value } = await ElMessageBox.prompt(
    `释放质保金 ${money(row.amount)}，到期日 ${row.due_date || '未约定'}。请填写释放说明：`,
    '释放质保金', { inputPattern: /\S+/, inputErrorMessage: '必须填写原因' })
  await settleReleaseRetentionApi(row.retention_id, undefined, value)
  ElMessage.success('已释放')
  await loadList()
}

onMounted(async () => {
  projects.value = await pmsProjectListApi({}) || []
  await loadList()
  /* 默认选中第一个结项项目，免得每次进来都空着手选 */
  if (!projectId.value && projects.value.length) {
    projectId.value = projects.value[0].project_id
    await loadProject()
  }
})
</script>

<style scoped>
.settle-page { padding: 4px; }
.work-card { margin-bottom: 12px; border-radius: 8px; }
.list-card { border-radius: 8px; }
.work-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.work-head .hl { display: flex; align-items: center; gap: 10px; }
.work-head .label { font-size: 13px; color: #606266; }
.status-tag { margin-left: 2px; }

.stat-row { margin-bottom: 16px; }
.mini { border: 1px solid #ebeef5; border-radius: 8px; padding: 10px 12px; }
.mini-label { font-size: 12px; color: #909399; }
.mini-value { font-size: 20px; font-weight: 600; color: #303133; margin: 4px 0 2px; }
.mini-hint { font-size: 11px; color: #b1b3b8; line-height: 1.5; }

.block-title { font-size: 14px; font-weight: 600; color: #303133; margin-bottom: 10px; display: flex; align-items: center; gap: 8px; }
.badge-block { font-size: 11px; font-weight: 400; color: #f56c6c; background: #fef0f0; padding: 1px 6px; border-radius: 3px; }
.badge-warn { font-size: 11px; font-weight: 400; color: #e6a23c; background: #fdf6ec; padding: 1px 6px; border-radius: 3px; }
.badge-pass { font-size: 11px; font-weight: 400; color: #67c23a; background: #f0f9eb; padding: 1px 6px; border-radius: 3px; }

.check-list { list-style: none; padding: 0; margin: 0; }
.check-list li { display: flex; gap: 8px; padding: 8px 10px; border: 1px solid #ebeef5; border-radius: 6px; margin-bottom: 6px; }
.check-list .dot { width: 8px; height: 8px; border-radius: 2px; margin-top: 5px; flex: none; }
.chk-pass .dot { background: #67c23a; }
.chk-warn .dot { background: #e6a23c; }
.chk-block .dot { background: #f56c6c; }
.chk-block { background: #fef0f0; border-color: #fde2e2; }
.chk-warn { background: #fdf6ec; border-color: #faecd8; }
.chk-body { flex: 1; }
.chk-name { font-size: 13px; color: #303133; font-weight: 500; }
.chk-level { font-size: 11px; font-weight: 400; color: #909399; margin-left: 6px; }
.chk-msg { font-size: 12px; color: #606266; margin-top: 2px; line-height: 1.5; }

.calc-table { width: 100%; border-collapse: collapse; font-size: 13px; }
.calc-table td { padding: 6px 10px; border-bottom: 1px solid #f2f3f5; color: #606266; }
.calc-table td.num { text-align: right; font-variant-numeric: tabular-nums; color: #303133; }
.calc-table tr.group td { background: #fafafa; color: #909399; font-size: 12px; }
.calc-table tr.total td { font-weight: 600; color: #303133; border-top: 1px solid #dcdfe6; }

.proj-name { font-weight: 500; }
.proj-sub { font-size: 12px; color: #909399; margin-top: 2px; }
.ok { color: #67c23a; }
.warn { color: #e6a23c; }
.danger { color: #f56c6c; }
.risk-pass { color: #67c23a; }
.risk-warn { color: #e6a23c; }
.risk-block { color: #f56c6c; }
.risk-todo { color: #909399; }
</style>
