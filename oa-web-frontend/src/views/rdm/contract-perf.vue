<template>
  <div class="perf-page">
    <el-row :gutter="12" class="stat-row">
      <el-col :span="6">
        <BizStatCard title="合同收入（含变更）" :value="wan(ov.revenueTotal)" unit=" 万" :decimals="2"
                     tone="is-blue" :icon="Tickets" :index="0"
                     :hint="`原始 ${money(ov.contractTotal)} · 变更 ${money(ov.changeTotal)}`"
                     :viz="MiniStackBlocks" :viz-props="{ ratio: ov.revenueTotal ? Math.min(Number(ov.contractTotal || 0) / Number(ov.revenueTotal || 1), 1) : 0, segments: 5, color: '#2878f0' }" />
      </el-col>
      <el-col :span="6">
        <BizStatCard title="已生效变更" :value="wan(ov.changeTotal)" unit=" 万" :decimals="2"
                     tone="is-teal" :icon="Document" :index="1"
                     :hint="`待审批 ${ov.pendingChangeCount || 0} 单，未生效不影响账面`"
                     :viz="MiniDotMatrix" :viz-props="{ values: [ov.pendingChangeCount || 0], color: '#12a37f' }" />
      </el-col>
      <el-col :span="6">
        <BizStatCard title="分包/采购已付" :value="wan(ov.paidTotal)" unit=" 万" :decimals="2"
                     tone="is-amber" :icon="Coin" :index="2"
                     :hint="`合同额 ${money(ov.subcontractTotal)} · 质保留存 ${money(ov.retentionAmount)}`"
                     :viz="MiniRunnerTrack" :viz-props="{ ratio: ov.subcontractTotal ? Math.min(Number(ov.paidTotal || 0) / Number(ov.subcontractTotal || 1), 1) : 0, color: '#e79a24' }" />
      </el-col>
      <el-col :span="6">
        <BizStatCard title="可付余额" :value="wan(ov.payableRemaining)" unit=" 万" :decimals="2"
                     tone="is-green" :icon="Wallet" :index="3"
                     :hint="`付款进度 ${pct(ov.payProgress)} · 待处理 ${ov.pendingPaymentCount || 0} 单`"
                     :viz="MiniGaugeRing" :viz-props="{ ratio: Math.min(Number(ov.payProgress || 0), 1), color: '#21a881' }" />
      </el-col>
    </el-row>

    <el-card shadow="never">
      <el-tabs v-model="tab">
        <!-- 变更单 -->
        <el-tab-pane label="合同变更" name="change">
          <div class="toolbar">
            <div class="tl">
              <el-select v-model="chFilter.projectId" placeholder="全部项目" clearable style="width: 180px" @change="loadChanges">
                <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
              </el-select>
              <el-select v-model="chFilter.status" placeholder="全部状态" clearable style="width: 140px" @change="loadChanges">
                <el-option label="草稿" value="DRAFT" />
                <el-option label="审批中" value="APPROVING" />
                <el-option label="已生效" value="APPROVED" />
                <el-option label="已驳回" value="REJECTED" />
              </el-select>
            </div>
            <el-button type="primary" :icon="Plus" @click="openChangeForm">发起变更</el-button>
          </div>

          <el-alert type="info" :closable="false" show-icon class="tip"
                    title="变更只有审批通过才改合同额。审批前账面一行不动，审批通过后合同额、项目收入、提成基数同时更新，并提示还有多少变更收入没建应收。" />

          <el-table :data="changes" v-loading="loading" stripe>
            <el-table-column label="变更单" min-width="190">
              <template #default="{ row }">
                <div class="proj-name">{{ row.change_code }}</div>
                <div class="proj-sub">{{ row.project_name }} · {{ row.contract_code }}</div>
              </template>
            </el-table-column>
            <el-table-column prop="typeText" label="类型" width="100" />
            <el-table-column label="变更金额" width="130" align="right">
              <template #default="{ row }">
                <span :class="Number(row.amount) >= 0 ? 'plus' : 'minus'">
                  {{ Number(row.amount) >= 0 ? '+' : '' }}{{ money(row.amount) }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="reason" label="变更原因" min-width="240" show-overflow-tooltip />
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag size="small" effect="plain"
                        :type="row.status === 'APPROVED' ? 'success' : row.status === 'APPROVING' ? 'warning' : row.status === 'REJECTED' ? 'danger' : 'info'">
                  {{ row.statusText }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="申请/审批" width="150">
              <template #default="{ row }">
                <div class="proj-sub">{{ row.apply_time || '-' }}</div>
                <div class="proj-sub">{{ row.approve_time || '待审批' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="150" align="center">
              <template #default="{ row }">
                <el-button v-if="row.status === 'DRAFT'" link type="primary" @click="submitChange(row)">提交</el-button>
                <template v-if="row.status === 'APPROVING' && canApproveChange">
                  <el-button link type="success" @click="approveChange(row)">批准</el-button>
                  <el-button link type="danger" @click="rejectChange(row)">驳回</el-button>
                </template>
                <el-button v-if="row.status === 'REJECTED'" link @click="showReject(row)">原因</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 分包付款 -->
        <el-tab-pane label="分包付款" name="payment">
          <div class="toolbar">
            <div class="tl">
              <el-select v-model="payFilter.projectId" placeholder="全部项目" clearable style="width: 180px" @change="loadPayments">
                <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
              </el-select>
              <el-select v-model="payFilter.status" placeholder="全部状态" clearable style="width: 150px" @change="loadPayments">
                <el-option label="草稿" value="DRAFT" />
                <el-option label="审批中" value="APPROVING" />
                <el-option label="已核准待付" value="APPROVED" />
                <el-option label="已付款" value="PAID" />
                <el-option label="已红冲" value="REVERSED" />
              </el-select>
            </div>
            <el-button type="primary" :icon="Plus" @click="openPayForm">发起付款</el-button>
          </div>

          <div class="sub-cards">
            <div v-for="s in subcontracts" :key="s.contract_id" class="sub-card">
              <div class="sub-head">
                <span class="sub-name">{{ s.contract_name }}</span>
                <el-tag size="small" effect="plain">{{ s.typeText }}</el-tag>
              </div>
              <div class="sub-meta">{{ s.partner_name }} · {{ s.project_name }}</div>
              <div class="sub-amounts">
                <span>合同额 <b>{{ money(s.amount) }}</b></span>
                <span>已付 <b class="warn">{{ money(s.paid_amount) }}</b></span>
              </div>
              <el-progress :percentage="Math.min(Number(s.payProgress || 0) * 100, 100)"
                           :stroke-width="8" :show-text="false" class="sub-bar" />
              <div class="sub-foot">
                <span>可付余额 <b class="ok">{{ money(s.remaining) }}</b></span>
                <span class="proj-sub">质保留存 {{ money(s.retentionAmount) }}</span>
              </div>
            </div>
            <el-empty v-if="!subcontracts.length" description="暂无分包/采购合同" :image-size="60" />
          </div>

          <el-table :data="payments" v-loading="loading" stripe>
            <el-table-column label="付款单" min-width="190">
              <template #default="{ row }">
                <div class="proj-name">{{ row.payment_code }}</div>
                <div class="proj-sub">{{ row.contract_name }} · {{ row.partner_name }}</div>
              </template>
            </el-table-column>
            <el-table-column label="金额" width="120" align="right">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
            <el-table-column prop="subject_name" label="成本科目" width="110" />
            <el-table-column prop="invoice_no" label="发票号" width="140">
              <template #default="{ row }">
                <span :class="{ 'minus': !row.invoice_no }">{{ row.invoice_no || '无票' }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="pay_date" label="付款日" width="105">
              <template #default="{ row }">{{ row.pay_date || '-' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <span :class="'risk-' + row.riskLevel">{{ row.statusText }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="180" align="center">
              <template #default="{ row }">
                <el-button v-if="row.status === 'DRAFT'" link type="primary" @click="submitPay(row)">提交</el-button>
                <template v-if="row.status === 'APPROVING' && canApprovePayment">
                  <el-button link type="success" @click="approvePay(row)">核准</el-button>
                  <el-button link type="danger" @click="rejectPay(row)">驳回</el-button>
                </template>
                <el-button v-if="row.status === 'APPROVED' && canApprovePayment" link type="warning" @click="doPay(row)">确认付款</el-button>
                <el-button v-if="row.status === 'PAID' && canApprovePayment" link type="danger" @click="reversePay(row)">红冲</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 发起变更 -->
    <el-dialog v-model="chDialog" title="发起合同变更" width="620px">
      <el-form :model="chForm" label-width="100px">
        <el-form-item label="合同" required>
          <el-select v-model="chForm.contractId" filterable style="width: 100%" @change="onContractChange">
            <el-option v-for="c in revenueContracts" :key="c.contract_id"
                       :label="`${c.contract_code} ${c.contract_name}（${money(c.amount)}）`" :value="c.contract_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="变更类型">
          <el-select v-model="chForm.changeType" style="width: 160px">
            <el-option label="增补" value="ADD" />
            <el-option label="核减" value="DEDUCT" />
            <el-option label="范围调整" value="SCOPE" />
            <el-option label="工期顺延" value="TIME" />
          </el-select>
        </el-form-item>
        <el-form-item label="变更金额" required>
          <el-input-number v-model="chForm.amount" :controls="false" style="width: 180px" />
          <span class="unit">元（核减填负数）</span>
        </el-form-item>
        <el-form-item label="变更原因" required>
          <el-input v-model="chForm.reason" type="textarea" :rows="3"
                    placeholder="写清楚新增了什么、为什么不是原合同范围" />
        </el-form-item>
        <el-form-item label="影响预览">
          <el-button size="small" :loading="previewing" @click="doPreview">测算对毛利与提成的影响</el-button>
        </el-form-item>
      </el-form>

      <el-table v-if="preview" :data="previewRows" size="small" border>
        <el-table-column prop="label" label="指标" width="160" />
        <el-table-column label="变更前" align="right">
          <template #default="{ row }">{{ money(row.before) }}</template>
        </el-table-column>
        <el-table-column label="变更后" align="right">
          <template #default="{ row }">
            <b>{{ money(row.after) }}</b>
          </template>
        </el-table-column>
        <el-table-column label="差额" align="right" width="120">
          <template #default="{ row }">
            <span :class="row.after - row.before >= 0 ? 'plus' : 'minus'">
              {{ row.after - row.before >= 0 ? '+' : '' }}{{ money(row.after - row.before) }}
            </span>
          </template>
        </el-table-column>
      </el-table>

      <template #footer>
        <el-button @click="chDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveChange">提交草稿</el-button>
      </template>
    </el-dialog>

    <!-- 发起付款 -->
    <el-dialog v-model="payDialog" title="发起付款申请" width="600px">
      <el-form :model="payForm" label-width="100px">
        <el-form-item label="分包合同" required>
          <el-select v-model="payForm.contractId" filterable style="width: 100%" @change="onPayContractChange">
            <el-option v-for="c in subContracts" :key="c.contract_id"
                       :label="`${c.contract_code} ${c.contract_name}`" :value="c.contract_id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="paySummary" label="可付余额">
          <b class="ok">{{ money(paySummary.remaining) }}</b>
          <span class="unit">合同额 {{ money(paySummary.contractAmount) }}，质保留存 {{ money(paySummary.retentionAmount) }}</span>
        </el-form-item>
        <el-form-item label="付款金额" required>
          <el-input-number v-model="payForm.applyAmount" :controls="false" style="width: 180px" />
          <span class="unit">元</span>
        </el-form-item>
        <el-form-item label="成本科目">
          <el-select v-model="payForm.subjectId" clearable style="width: 220px" placeholder="按合同类型自动映射">
            <el-option v-for="s in subjects" :key="s.subject_id" :label="s.subject_name" :value="s.subject_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="发票号">
          <el-input v-model="payForm.invoiceNo" placeholder="无票付款可留空，列表会标红" style="width: 220px" />
        </el-form-item>
        <el-form-item label="计划付款日">
          <el-date-picker v-model="payForm.payDate" type="date" value-format="YYYY-MM-DD" style="width: 180px" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="payForm.remark" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="payDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="savePay">提交草稿</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Tickets, Document, Coin, Wallet } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import BizStatCard from './components/BizStatCard.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import MiniDotMatrix from '@/views/process/components/MiniDotMatrix.vue'
import MiniRunnerTrack from './components/MiniRunnerTrack.vue'
import MiniGaugeRing from '@/views/dashboard/components/MiniGaugeRing.vue'
import {
  perfOverviewApi, perfChangesApi, perfChangeAddApi, perfChangeSubmitApi, perfChangeApproveApi,
  perfChangeRejectApi, perfChangePreviewApi, perfSubcontractsApi, perfPaymentsApi, perfPaymentAddApi,
  perfPaymentSubmitApi, perfPaymentApproveApi, perfPaymentPayApi, perfPaymentReverseApi,
  perfPaymentRejectApi, perfPaymentSummaryApi, pmsContractsApi, pmsSubjectsApi, pmsProjectListApi
} from '@/api/rdm'

const userStore = useUserStore()
const canApproveChange = computed(() => userStore.hasPermission('rdm:change:approve'))
const canApprovePayment = computed(() => userStore.hasPermission('rdm:payment:approve'))

const tab = ref('change')
const loading = ref(false)
const saving = ref(false)
const previewing = ref(false)
const projects = ref([])
const contracts = ref([])
const subjects = ref([])
const changes = ref([])
const payments = ref([])
const subcontracts = ref([])
const ov = reactive({})

const chFilter = reactive({ projectId: null, status: null })
const payFilter = reactive({ projectId: null, status: null })

const money = (v) => {
  const n = Number(v || 0)
  if (Math.abs(n) >= 10000) return (n / 10000).toFixed(1) + ' 万'
  return n.toFixed(2)
}
const pct = (v) => (Number(v || 0) * 100).toFixed(1) + '%'
const wan = (v) => Number((Number(v || 0) / 10000).toFixed(2))

const revenueContracts = computed(() =>
  contracts.value.filter(c => ['SOFTWARE', 'OWNER'].includes(c.contract_type)))
const subContracts = computed(() =>
  contracts.value.filter(c => ['SUBCONTRACT', 'PURCHASE', 'LEASE'].includes(c.contract_type)))

async function loadOverview() {
  Object.assign(ov, await perfOverviewApi() || {})
}

async function loadChanges() {
  loading.value = true
  try {
    changes.value = await perfChangesApi({
      projectId: chFilter.projectId || undefined,
      status: chFilter.status || undefined
    }) || []
  } finally {
    loading.value = false
  }
}

async function loadPayments() {
  loading.value = true
  try {
    payments.value = await perfPaymentsApi({
      projectId: payFilter.projectId || undefined,
      status: payFilter.status || undefined
    }) || []
    subcontracts.value = await perfSubcontractsApi(payFilter.projectId || undefined) || []
  } finally {
    loading.value = false
  }
}

/* ---------- 变更 ---------- */
const chDialog = ref(false)
const chForm = reactive({ contractId: null, changeType: 'ADD', amount: 0, reason: '' })
const preview = ref(null)
const previewRows = computed(() => {
  if (!preview.value) return []
  const p = preview.value
  return [
    { label: '项目收入', before: p.revenueBefore, after: p.revenueAfter },
    { label: '毛利', before: p.grossBefore, after: p.grossAfter },
    { label: '提成池预估', before: p.commissionBefore, after: p.commissionAfter },
    { label: '未建应收', before: p.unbilledBefore, after: p.unbilledAfter }
  ]
})

function openChangeForm() {
  Object.assign(chForm, { contractId: null, changeType: 'ADD', amount: 0, reason: '' })
  preview.value = null
  chDialog.value = true
}

function onContractChange() {
  preview.value = null
}

async function doPreview() {
  if (!chForm.contractId) return ElMessage.warning('请先选择合同')
  if (!Number(chForm.amount)) return ElMessage.warning('请填写变更金额')
  previewing.value = true
  try {
    preview.value = await perfChangePreviewApi(chForm.contractId, Number(chForm.amount))
  } finally {
    previewing.value = false
  }
}

async function saveChange() {
  if (!chForm.contractId) return ElMessage.warning('请选择合同')
  if (!chForm.reason.trim()) return ElMessage.warning('变更原因必填')
  saving.value = true
  try {
    await perfChangeAddApi({
      contractId: chForm.contractId,
      changeType: chForm.changeType,
      amount: Number(chForm.amount),
      reason: chForm.reason
    })
    ElMessage.success('变更单已创建，提交后进入审批')
    chDialog.value = false
    await Promise.all([loadChanges(), loadOverview()])
  } finally {
    saving.value = false
  }
}

async function submitChange(row) {
  await perfChangeSubmitApi(row.change_id)
  ElMessage.success('已提交审批')
  await Promise.all([loadChanges(), loadOverview()])
}

async function approveChange(row) {
  await ElMessageBox.confirm(
    `批准后合同额将立即调整，收入、毛利与提成基数同步变化。确认批准 ${row.change_code}？`,
    '变更审批', { type: 'warning' })
  const r = await perfChangeApproveApi(row.change_id)
  const parts = []
  if (r.revenue) parts.push(`项目收入 ${money(r.revenue)}`)
  if (r.grossProfit) parts.push(`毛利 ${money(r.grossProfit)}`)
  if (r.commissionEstimate) parts.push(`提成池预估 ${money(r.commissionEstimate)}`)
  ElMessage.success('变更已生效' + (parts.length ? '：' + parts.join('，') : ''))
  if (Number(r.unbilled) > 0) {
    ElMessageBox.alert(`该项目还有 ${money(r.unbilled)} 变更收入没有建应收，记得去应收台账补一张，否则回款率会被高估。`,
      '别忘了补应收', { type: 'warning' })
  }
  await Promise.all([loadChanges(), loadOverview()])
}

async function rejectChange(row) {
  const { value } = await ElMessageBox.prompt('驳回原因', '驳回变更', {
    inputPattern: /\S+/, inputErrorMessage: '必须填写原因'
  })
  await perfChangeRejectApi(row.change_id, value)
  ElMessage.success('已驳回')
  await Promise.all([loadChanges(), loadOverview()])
}

function showReject(row) {
  ElMessageBox.alert(row.reject_reason || '未填写原因', '驳回原因')
}

/* ---------- 付款 ---------- */
const payDialog = ref(false)
const payForm = reactive({ contractId: null, applyAmount: 0, subjectId: null, invoiceNo: '', payDate: '', remark: '' })
const paySummary = ref(null)

function openPayForm() {
  Object.assign(payForm, { contractId: null, applyAmount: 0, subjectId: null, invoiceNo: '', payDate: '', remark: '' })
  paySummary.value = null
  payDialog.value = true
}

async function onPayContractChange() {
  if (!payForm.contractId) return
  paySummary.value = await perfPaymentSummaryApi(payForm.contractId)
}

async function savePay() {
  if (!payForm.contractId) return ElMessage.warning('请选择分包合同')
  if (!Number(payForm.applyAmount)) return ElMessage.warning('请填写付款金额')
  saving.value = true
  try {
    await perfPaymentAddApi({
      contractId: payForm.contractId,
      applyAmount: Number(payForm.applyAmount),
      subjectId: payForm.subjectId || undefined,
      invoiceNo: payForm.invoiceNo || undefined,
      payDate: payForm.payDate || undefined,
      remark: payForm.remark
    })
    ElMessage.success('付款单已创建')
    payDialog.value = false
    await Promise.all([loadPayments(), loadOverview()])
  } finally {
    saving.value = false
  }
}

async function submitPay(row) {
  await perfPaymentSubmitApi(row.payment_id)
  ElMessage.success('已提交审批')
  await Promise.all([loadPayments(), loadOverview()])
}

async function approvePay(row) {
  const { value } = await ElMessageBox.prompt(
    `核准金额（申请 ${money(row.apply_amount)}），核准后锁定且不计成本：`, '核准付款',
    { inputValue: String(row.apply_amount), inputPattern: /^\d+(\.\d{1,2})?$/, inputErrorMessage: '请输入合法金额' })
  await perfPaymentApproveApi(row.payment_id, value)
  ElMessage.success('已核准，待执行付款')
  await Promise.all([loadPayments(), loadOverview()])
}

async function doPay(row) {
  await ElMessageBox.confirm(
    `确认付款 ${money(row.amount)}？执行后立刻计入项目成本，毛利和提成基数都会变。`,
    '确认付款', { type: 'warning' })
  const r = await perfPaymentPayApi(row.payment_id)
  ElMessage.success(`已付款 ${money(r.amount)}，成本已入账` +
    (r.impact ? `；项目毛利 ${money(r.impact.grossProfit)}` : ''))
  await Promise.all([loadPayments(), loadOverview()])
}

async function reversePay(row) {
  const { value } = await ElMessageBox.prompt('红冲原因（会记一笔负数流水，账面留痕）', '红冲付款', {
    inputPattern: /\S+/, inputErrorMessage: '必须填写原因'
  })
  await perfPaymentReverseApi(row.payment_id, value)
  ElMessage.success('已红冲')
  await Promise.all([loadPayments(), loadOverview()])
}

async function rejectPay(row) {
  const { value } = await ElMessageBox.prompt('驳回原因', '驳回付款', {
    inputPattern: /\S+/, inputErrorMessage: '必须填写原因'
  })
  await perfPaymentRejectApi(row.payment_id, value)
  ElMessage.success('已驳回')
  await Promise.all([loadPayments(), loadOverview()])
}

watch(tab, (v) => {
  if (v === 'payment') loadPayments()
})

onMounted(async () => {
  const [proj, ctr, subj] = await Promise.all([
    pmsProjectListApi({}), pmsContractsApi({}), pmsSubjectsApi()
  ])
  projects.value = proj || []
  contracts.value = ctr || []
  subjects.value = (subj || []).filter(s => !s.parent_id)
  await Promise.all([loadOverview(), loadChanges()])
})
</script>

<style scoped>
.perf-page { padding: 4px; }
.stat-row { margin-bottom: 12px; }
.stat-card { border-radius: 8px; }
.stat-label { font-size: 13px; color: #909399; }
.stat-value { font-size: 24px; font-weight: 600; margin: 6px 0 2px; color: #303133; }
.stat-value.ok { color: #67c23a; }
.stat-value.warn { color: #e6a23c; }
.stat-hint { font-size: 12px; color: #b1b3b8; }
.stat-bar { margin-top: 4px; }

.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.toolbar .tl { display: flex; gap: 8px; align-items: center; }
.tip { margin-bottom: 12px; }
.proj-name { font-weight: 500; }
.proj-sub { font-size: 12px; color: #909399; margin-top: 2px; }
.plus { color: #67c23a; }
.minus { color: #f56c6c; }
.ok { color: #67c23a; }
.warn { color: #e6a23c; }
.risk-pass { color: #67c23a; }
.risk-warn { color: #e6a23c; }
.risk-block { color: #f56c6c; }
.risk-todo { color: #909399; }
.unit { margin-left: 6px; color: #606266; font-size: 13px; }

.sub-cards { display: flex; gap: 12px; flex-wrap: wrap; margin-bottom: 14px; }
.sub-card { flex: 1; min-width: 260px; border: 1px solid #ebeef5; border-radius: 8px; padding: 12px 14px; }
.sub-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.sub-name { font-weight: 600; font-size: 14px; color: #303133; }
.sub-meta { font-size: 12px; color: #909399; margin: 4px 0 8px; }
.sub-amounts { display: flex; justify-content: space-between; font-size: 12px; color: #606266; }
.sub-bar { margin: 6px 0; }
.sub-foot { display: flex; justify-content: space-between; font-size: 12px; }
</style>
