<template>
  <div class="recv-page">
    <el-row :gutter="12" class="stat-row">
      <el-col :span="6">
        <BizStatCard title="应收总额" :value="wan(ov.totalAmount)" unit=" 万" :decimals="2" tone="is-teal" :icon="Tickets" :index="0"
                     :hint="`${ov.receivableCount || 0} 张应收单 · 合同 ${money(ov.contractAmount)}`"
                     :viz="MiniStackBlocks" :viz-props="{ ratio: ov.contractAmount ? Math.min(Number(ov.totalAmount || 0) / Number(ov.contractAmount || 1), 1) : 0, segments: 5, color: '#12a37f' }" />
      </el-col>
      <el-col :span="6">
        <BizStatCard title="已核销回款" :value="wan(ov.receivedAmount)" unit=" 万" :decimals="2" tone="is-green" :icon="Money" :index="1"
                     :hint="`回款率 ${pct(ov.receiptRatio)} · 已开票 ${money(ov.invoicedAmount)}`"
                     :viz="MiniGaugeRing" :viz-props="{ ratio: Math.min(Number(ov.receiptRatio || 0), 1), color: '#21a881' }" />
      </el-col>
      <el-col :span="6">
        <BizStatCard title="逾期未收" :value="wan(ov.overdueAmount)" unit=" 万" :decimals="2" tone="is-red" :icon="Timer" :index="2"
                     :num-class="ov.overdueAmount > 0 ? 'danger' : ''"
                     :hint="`${ov.overdueCount || 0} 张逾期 · 占比 ${pct(ov.overdueRatio)}`"
                     :viz="MiniPingRings" :viz-props="{ ratio: Math.min(Number(ov.overdueRatio || 0), 1), color: '#e0455f' }" />
      </el-col>
      <el-col :span="6">
        <BizStatCard title="坏账准备" :value="wan(ov.badDebtProvision)" unit=" 万" :decimals="2" tone="is-amber" :icon="Coin" :index="3"
                     :hint="`按账龄分档计提 · 未收 ${money(ov.outstanding)}`"
                     :viz="MiniDropStreaks" :viz-props="{ ratio: 1, active: Number(ov.outstanding || 0) > 0, color: '#e79a24' }" />
      </el-col>
    </el-row>

    <el-card shadow="never">
      <el-tabs v-model="tab">
        <!-- 应收台账 -->
        <el-tab-pane label="应收台账" name="list">
          <div class="aging-bar" v-if="aging.buckets && aging.buckets.length">
            <div v-for="b in aging.buckets" :key="b.bucketName" class="aging-seg"
                 :class="'seg-' + segClass(b.bucketName)"
                 :style="{ width: Math.max(Number(b.ratio) * 100, 0) + '%' }"
                 :title="b.bucketName + '：' + money(b.amount)">
              <span v-if="Number(b.ratio) > 0.08">{{ b.bucketName }} {{ money(b.amount) }}</span>
            </div>
          </div>
          <div class="aging-legend">
            <span v-for="b in aging.buckets" :key="'l' + b.bucketName" class="legend-item">
              <i :class="'dot seg-' + segClass(b.bucketName)"></i>
              {{ b.bucketName }} 计提 {{ pct(b.provisionRate) }}
            </span>
          </div>

          <div class="toolbar">
            <div class="tl">
              <el-select v-model="filter.projectId" placeholder="全部项目" clearable style="width: 180px" @change="loadList">
                <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
              </el-select>
              <el-select v-model="filter.status" placeholder="全部状态" clearable style="width: 140px" @change="loadList">
                <el-option label="未收款" value="OPEN" />
                <el-option label="部分收款" value="PARTIAL" />
                <el-option label="已结清" value="SETTLED" />
              </el-select>
              <el-checkbox v-model="filter.overdueOnly" @change="loadList">只看逾期</el-checkbox>
            </div>
            <div class="tr">
              <el-button v-if="canManage" :icon="Plus" @click="openRecvForm">新增应收</el-button>
              <el-button v-if="canManage" :icon="Refresh" @click="doGenerate">按计划生成</el-button>
              <el-button v-if="canManage" type="primary" :icon="Document" @click="openInvoice">开票</el-button>
            </div>
          </div>

          <el-table :data="rows" v-loading="loading" stripe @row-dblclick="showWriteoffs">
            <el-table-column label="应收单" min-width="180">
              <template #default="{ row }">
                <div class="proj-name">{{ row.receivable_code }}</div>
                <div class="proj-sub">{{ row.project_name }} · {{ row.typeText }}</div>
              </template>
            </el-table-column>
            <el-table-column label="含税" width="110" align="right">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
            <el-table-column label="不含税" width="110" align="right">
              <template #default="{ row }">{{ money(row.amount_excl_tax) }}</template>
            </el-table-column>
            <el-table-column label="已开票" width="105" align="right">
              <template #default="{ row }">{{ money(row.invoiced_amount) }}</template>
            </el-table-column>
            <el-table-column label="已收" width="105" align="right">
              <template #default="{ row }">{{ money(row.received_amount) }}</template>
            </el-table-column>
            <el-table-column label="未收" width="105" align="right">
              <template #default="{ row }">
                <span :class="Number(row.outstanding) > 0 ? 'danger' : ''">{{ money(row.outstanding) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="到期日" width="105">
              <template #default="{ row }">{{ row.due_date }}</template>
            </el-table-column>
            <el-table-column label="账龄" width="150">
              <template #default="{ row }">
                <span :class="'risk-' + row.riskLevel">{{ row.statusText }}</span>
                <span class="proj-sub" style="display: block">{{ row.agingBucket }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="130" align="center">
              <template #default="{ row }">
                <el-button v-if="canManage && row.canInvoice" link type="primary" @click="openInvoice(row)">开票</el-button>
                <el-button link type="primary" @click="showWriteoffs(row)">核销明细</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 发票 -->
        <el-tab-pane label="销项发票" name="invoice">
          <el-table :data="invoices" v-loading="loading">
            <el-table-column prop="invoice_no" label="发票号" width="140" />
            <el-table-column prop="project_name" label="项目" min-width="180" />
            <el-table-column prop="typeText" label="类型" width="100" />
            <el-table-column label="价税合计" width="120" align="right">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
            <el-table-column label="税额" width="110" align="right">
              <template #default="{ row }">{{ money(row.tax_amount) }}</template>
            </el-table-column>
            <el-table-column prop="invoice_date" label="开票日" width="110" />
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === 'ISSUED' ? 'success' : 'info'" effect="plain">
                  {{ row.statusText }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="80">
              <template #default="{ row }">
                <el-button v-if="canManage && row.status === 'ISSUED'" link type="danger" @click="voidInvoice(row)">作废</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 回款核销 -->
        <el-tab-pane label="回款核销" name="writeoff">
          <el-alert type="info" :closable="false" show-icon class="tip"
                    title="到账≠回款：只有冲了应收的钱才算回款，冲不掉的部分挂预收。核销后才计入项目回款率，进而影响提成可发金额。" />
          <el-table :data="pendingFunds" v-loading="loading">
            <el-table-column label="回款单" min-width="200">
              <template #default="{ row }">
                <div class="proj-name">{{ row.fund_code }}</div>
                <div class="proj-sub">{{ row.project_name }} · {{ row.typeText }}</div>
              </template>
            </el-table-column>
            <el-table-column label="到账金额" width="120" align="right">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
            <el-table-column label="已核销" width="120" align="right">
              <template #default="{ row }">{{ money(row.written_off) }}</template>
            </el-table-column>
            <el-table-column label="待核销" width="120" align="right">
              <template #default="{ row }">
                <span class="danger">{{ money(row.pending_amount) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="actual_date" label="到账日" width="110" />
            <el-table-column label="操作" width="130">
              <template #default="{ row }">
                <el-button v-if="canManage" link type="primary" @click="autoWriteoff(row)">自动核销</el-button>
                <el-button v-if="canManage" link type="primary" @click="openManualWriteoff(row)">手工核销</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-if="!loading && !pendingFunds.length" description="所有回款都已核销完毕" :image-size="70" />
        </el-tab-pane>

        <!-- 催收 / 预测 -->
        <el-tab-pane label="催收与预测" name="dunning">
          <div class="toolbar">
            <span class="section-tip">按「逾期天数 × 未收金额」排序，先追金额大又拖得久的。</span>
          </div>
          <el-table :data="dunningList" v-loading="loading">
            <el-table-column label="应收单" min-width="200">
              <template #default="{ row }">
                <div class="proj-name">{{ row.receivable_code }}</div>
                <div class="proj-sub">{{ row.project_name }} · {{ row.typeText }}</div>
              </template>
            </el-table-column>
            <el-table-column label="未收金额" width="120" align="right">
              <template #default="{ row }">{{ money(row.outstanding) }}</template>
            </el-table-column>
            <el-table-column label="逾期" width="100">
              <template #default="{ row }">
                <span class="danger">{{ row.overdue_days }} 天</span>
              </template>
            </el-table-column>
            <el-table-column label="优先级" width="90">
              <template #default="{ row }">
                <el-tag size="small" effect="plain" :type="row.priority === 'HIGH' ? 'danger' : row.priority === 'MEDIUM' ? 'warning' : 'info'">
                  {{ row.priorityText }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="action" label="建议动作" min-width="180" />
            <el-table-column prop="due_date" label="到期日" width="110" />
          </el-table>

          <div class="forecast-title">未来 8 周回款预测</div>
          <div class="forecast">
            <div v-for="b in forecast.buckets" :key="b.label" class="fc-col">
              <div class="fc-bar-wrap">
                <div class="fc-bar" :style="{ height: barHeight(b.amount) }"></div>
              </div>
              <div class="fc-amount">{{ money(b.amount) }}</div>
              <div class="fc-label">{{ b.label }}</div>
              <div class="fc-count">{{ b.count }} 笔</div>
            </div>
          </div>
          <div class="section-tip" style="margin-top: 8px">
            已逾期的应收计入本周；合计 {{ money(forecast.total) }}
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 新增应收 -->
    <el-dialog v-model="recvDialog" title="新增应收单" width="520px">
      <el-form :model="recvForm" label-width="90px">
        <el-form-item label="项目" required>
          <el-select v-model="recvForm.projectId" filterable style="width: 100%" @change="onProjectChange">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="款项类型">
          <el-select v-model="recvForm.receivableType" style="width: 100%">
            <el-option label="预付款" value="ADVANCE" />
            <el-option label="进度款" value="MILESTONE" />
            <el-option label="结算款" value="SETTLE" />
            <el-option label="尾款" value="FINAL" />
            <el-option label="质保金" value="RETENTION" />
          </el-select>
        </el-form-item>
        <el-form-item label="含税金额" required>
          <el-input-number v-model="recvForm.amount" :min="0" :controls="false" style="width: 100%" />
        </el-form-item>
        <el-form-item label="税率">
          <el-input-number v-model="recvForm.taxRatePct" :min="0" :max="100" :controls="false" style="width: 100px" />
          <span class="unit">%</span>
        </el-form-item>
        <el-form-item label="到期日" required>
          <el-date-picker v-model="recvForm.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="recvForm.remark" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="recvDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveRecv">保存</el-button>
      </template>
    </el-dialog>

    <!-- 开票 -->
    <el-dialog v-model="invoiceDialog" title="开具发票" width="720px">
      <el-form inline>
        <el-form-item label="项目">
          <el-select v-model="invForm.projectId" filterable placeholder="全部" style="width: 220px" @change="loadInvoiceCandidates">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="invForm.invoiceType" style="width: 120px">
            <el-option label="专用发票" value="SPECIAL" />
            <el-option label="普通发票" value="NORMAL" />
          </el-select>
        </el-form-item>
        <el-form-item label="购方">
          <el-input v-model="invForm.buyerName" style="width: 200px" />
        </el-form-item>
      </el-form>

      <el-table :data="invCandidates" size="small" border max-height="340" @selection-change="onInvSelect">
        <el-table-column type="selection" width="42" />
        <el-table-column label="应收单" min-width="170">
          <template #default="{ row }">
            <div>{{ row.receivable_code }}</div>
            <div class="proj-sub">{{ row.project_name }} · {{ row.typeText }}</div>
          </template>
        </el-table-column>
        <el-table-column label="含税金额" width="110" align="right">
          <template #default="{ row }">{{ money(row.amount) }}</template>
        </el-table-column>
        <el-table-column label="可开票" width="110" align="right">
          <template #default="{ row }">{{ money(row.invoiceable) }}</template>
        </el-table-column>
        <el-table-column label="本次开票" width="150">
          <template #default="{ row }">
            <el-input-number v-model="row._invoiceAmount" :min="0" :max="Number(row.invoiceable)"
                             :controls="false" size="small" style="width: 100%" />
          </template>
        </el-table-column>
      </el-table>

      <div class="invoice-sum">
        本次开票合计 <b>{{ money(invoiceTotal) }}</b>
        <span class="section-tip" style="margin-left: 10px">税额 {{ money(invoiceTax) }}（价税分离 6%）</span>
      </div>

      <template #footer>
        <el-button @click="invoiceDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitInvoice">确认开票</el-button>
      </template>
    </el-dialog>

    <!-- 手工核销 -->
    <el-dialog v-model="woDialog" title="回款核销" width="720px">
      <div class="wo-head">
        回款单 <b>{{ woForm.fundCode }}</b> · 待核销 <b class="danger">{{ money(woForm.pending) }}</b>
      </div>
      <el-table :data="woCandidates" size="small" border max-height="340" @selection-change="onWoSelect">
        <el-table-column type="selection" width="42" />
        <el-table-column label="应收单" min-width="170">
          <template #default="{ row }">
            <div>{{ row.receivable_code }}</div>
            <div class="proj-sub">{{ row.typeText }} · 到期 {{ row.due_date }}</div>
          </template>
        </el-table-column>
        <el-table-column label="未收" width="110" align="right">
          <template #default="{ row }">{{ money(row.outstanding) }}</template>
        </el-table-column>
        <el-table-column label="本次核销" width="150">
          <template #default="{ row }">
            <el-input-number v-model="row._woAmount" :min="0" :max="Number(row.outstanding)"
                             :controls="false" size="small" style="width: 100%" />
          </template>
        </el-table-column>
      </el-table>
      <div class="invoice-sum">
        核销合计 <b>{{ money(woTotal) }}</b>
        <span class="section-tip" style="margin-left: 10px">冲不完的部分留作预收</span>
      </div>
      <template #footer>
        <el-button @click="woDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitWriteoff">确认核销</el-button>
      </template>
    </el-dialog>

    <!-- 核销明细 -->
    <el-dialog v-model="detailDialog" title="核销明细" width="560px">
      <el-table :data="writeoffRows" size="small" border>
        <el-table-column prop="fund_code" label="回款单" width="130" />
        <el-table-column label="金额" width="110" align="right">
          <template #default="{ row }">{{ money(row.amount) }}</template>
        </el-table-column>
        <el-table-column prop="writeoff_date" label="核销日" width="110" />
        <el-table-column prop="operator" label="操作人" width="90" />
        <el-table-column prop="remark" label="方式" />
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Document, Tickets, Money, Timer, Coin } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import BizStatCard from './components/BizStatCard.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import MiniGaugeRing from '@/views/dashboard/components/MiniGaugeRing.vue'
import MiniPingRings from '@/views/attendance/components/MiniPingRings.vue'
import MiniDropStreaks from '@/views/attendance/components/MiniDropStreaks.vue'
import {
  recvOverviewApi, recvListApi, recvGenerateApi, recvAddApi, recvInvoiceApi, recvInvoiceVoidApi,
  recvInvoicesApi, recvPendingFundsApi, recvAutoWriteoffApi, recvWriteoffApi, recvWriteoffsApi,
  recvAgingApi, recvDunningApi, recvForecastApi, pmsProjectListApi
} from '@/api/rdm'

const userStore = useUserStore()
const canManage = computed(() => userStore.hasPermission('rdm:receivable:manage'))

const tab = ref('list')
const loading = ref(false)
const saving = ref(false)
const projects = ref([])
const rows = ref([])
const invoices = ref([])
const pendingFunds = ref([])
const dunningList = ref([])
const aging = reactive({ buckets: [], provisionTotal: 0 })
const forecast = reactive({ buckets: [], total: 0 })
const ov = reactive({})

const filter = reactive({ projectId: null, status: null, overdueOnly: false })

const money = (v) => {
  const n = Number(v || 0)
  if (Math.abs(n) >= 10000) return (n / 10000).toFixed(1) + ' 万'
  return n.toFixed(2)
}
const pct = (v) => (Number(v || 0) * 100).toFixed(1) + '%'
const wan = (v) => Number((Number(v || 0) / 10000).toFixed(2))
const segClass = (name) => {
  if (name === '未到期') return 'ok'
  if (name === '1-30天') return 'warn'
  if (name === '31-60天') return 'orange'
  return 'bad'
}

const maxForecast = computed(() => Math.max(...forecast.buckets.map(b => Number(b.amount || 0)), 1))
const barHeight = (v) => Math.max((Number(v || 0) / maxForecast.value) * 100, 2) + '%'

async function loadOverview() {
  Object.assign(ov, await recvOverviewApi() || {})
}

async function loadList() {
  loading.value = true
  try {
    rows.value = await recvListApi({
      projectId: filter.projectId || undefined,
      status: filter.status || undefined,
      overdueOnly: filter.overdueOnly || undefined
    }) || []
  } finally {
    loading.value = false
  }
}

async function loadAging() {
  const d = await recvAgingApi() || {}
  aging.buckets = d.buckets || []
  aging.provisionTotal = d.provisionTotal || 0
}

async function loadInvoices() {
  invoices.value = await recvInvoicesApi({}) || []
}

async function loadPending() {
  pendingFunds.value = await recvPendingFundsApi() || []
}

async function loadDunning() {
  dunningList.value = await recvDunningApi() || []
}

async function loadForecast() {
  const d = await recvForecastApi(8) || {}
  forecast.buckets = d.buckets || []
  forecast.total = d.total || 0
}

/* ---------- 生成 / 新增应收 ---------- */
async function doGenerate() {
  const r = await recvGenerateApi(filter.projectId || undefined)
  ElMessage.success(`扫描 ${r.scanned} 条计划，新增 ${r.created} 张应收` + (r.autoSettled ? `，自动核销 ${r.autoSettled} 笔` : ''))
  await refreshAll()
}

const recvDialog = ref(false)
const recvForm = reactive({ projectId: null, receivableType: 'MILESTONE', amount: 0, taxRatePct: 6, dueDate: '', remark: '' })

function openRecvForm() {
  Object.assign(recvForm, { projectId: null, receivableType: 'MILESTONE', amount: 0, taxRatePct: 6, dueDate: '', remark: '' })
  recvDialog.value = true
}

function onProjectChange() {}

async function saveRecv() {
  if (!recvForm.projectId) return ElMessage.warning('请选择项目')
  if (!recvForm.dueDate) return ElMessage.warning('请选择到期日')
  saving.value = true
  try {
    await recvAddApi({
      projectId: recvForm.projectId,
      receivableType: recvForm.receivableType,
      amount: recvForm.amount,
      taxRate: Number(recvForm.taxRatePct) / 100,
      dueDate: recvForm.dueDate,
      remark: recvForm.remark
    })
    ElMessage.success('应收单已创建')
    recvDialog.value = false
    await refreshAll()
  } finally {
    saving.value = false
  }
}

/* ---------- 开票 ---------- */
const invoiceDialog = ref(false)
const invCandidates = ref([])
const invSelected = ref([])
const invForm = reactive({ projectId: null, invoiceType: 'SPECIAL', buyerName: '' })

async function openInvoice(row) {
  invForm.projectId = row?.project_id || filter.projectId || null
  invForm.invoiceType = 'SPECIAL'
  invForm.buyerName = row?.project_name ? row.project_name + '（业主）' : ''
  await loadInvoiceCandidates(row)
  invoiceDialog.value = true
}

async function loadInvoiceCandidates(preset) {
  const list = await recvListApi({ projectId: invForm.projectId || undefined }) || []
  invCandidates.value = list
      .filter(r => r.canInvoice)
      .map(r => ({ ...r, _invoiceAmount: preset && preset.receivable_id === r.receivable_id
          ? Number(preset.invoiceable) : 0 }))
}

const invoiceTotal = computed(() =>
    invSelected.value.reduce((s, r) => s + Number(r._invoiceAmount || 0), 0))
const invoiceTax = computed(() => invoiceTotal.value - invoiceTotal.value / 1.06)

function onInvSelect(sel) {
  invSelected.value = sel
  sel.forEach(r => {
    if (!Number(r._invoiceAmount)) r._invoiceAmount = Number(r.invoiceable)
  })
}

async function submitInvoice() {
  const items = invSelected.value
      .filter(r => Number(r._invoiceAmount) > 0)
      .map(r => ({ receivableId: r.receivable_id, amount: Number(r._invoiceAmount) }))
  if (!items.length) return ElMessage.warning('请选择要开票的应收并填写金额')
  saving.value = true
  try {
    const r = await recvInvoiceApi({
      projectId: invForm.projectId || undefined,
      invoiceType: invForm.invoiceType,
      buyerName: invForm.buyerName,
      items
    })
    ElMessage.success(`发票 ${r.invoiceNo} 已开具，合计 ${money(r.amount)}`)
    invoiceDialog.value = false
    await refreshAll()
  } finally {
    saving.value = false
  }
}

async function voidInvoice(row) {
  const { value } = await ElMessageBox.prompt('作废原因（已收款的发票不允许直接作废）', '作废发票', {
    inputPattern: /\S+/,
    inputErrorMessage: '必须填写原因'
  })
  await recvInvoiceVoidApi(row.invoice_id, value)
  ElMessage.success('发票已作废，已开票额度已回退')
  await refreshAll()
}

/* ---------- 核销 ---------- */
async function autoWriteoff(row) {
  const r = await recvAutoWriteoffApi(row.fund_id)
  if (r.writeoffCount === 0) {
    ElMessage.warning('没有匹配到可核销的应收，该笔款项保持挂账')
  } else {
    ElMessage.success(`已核销 ${r.writeoffCount} 张应收，合计 ${money(r.writtenOff)}` +
        (Number(r.unapplied) > 0 ? `；剩余 ${money(r.unapplied)} 挂预收` : ''))
  }
  await refreshAll()
}

const woDialog = ref(false)
const woCandidates = ref([])
const woSelected = ref([])
const woForm = reactive({ fundId: null, fundCode: '', pending: 0, projectId: null })

async function openManualWriteoff(row) {
  woForm.fundId = row.fund_id
  woForm.fundCode = row.fund_code
  woForm.pending = row.pending_amount
  woForm.projectId = row.project_id
  const list = await recvListApi({ projectId: row.project_id }) || []
  woCandidates.value = list
      .filter(r => Number(r.outstanding) > 0)
      .map(r => ({ ...r, _woAmount: 0 }))
  woDialog.value = true
}

const woTotal = computed(() => woSelected.value.reduce((s, r) => s + Number(r._woAmount || 0), 0))

function onWoSelect(sel) {
  woSelected.value = sel
  sel.forEach(r => {
    if (!Number(r._woAmount)) r._woAmount = Math.min(Number(r.outstanding), Number(woForm.pending))
  })
}

async function submitWriteoff() {
  const items = woSelected.value
      .filter(r => Number(r._woAmount) > 0)
      .map(r => ({ receivableId: r.receivable_id, amount: Number(r._woAmount) }))
  if (!items.length) return ElMessage.warning('请选择应收并填写核销金额')
  saving.value = true
  try {
    const r = await recvWriteoffApi({ fundId: woForm.fundId, items })
    ElMessage.success(`已核销 ${money(r.writtenOff)}` + (Number(r.unapplied) > 0 ? `，剩余 ${money(r.unapplied)} 未核销` : ''))
    woDialog.value = false
    await refreshAll()
  } finally {
    saving.value = false
  }
}

const detailDialog = ref(false)
const writeoffRows = ref([])

async function showWriteoffs(row) {
  writeoffRows.value = await recvWriteoffsApi(row.receivable_id) || []
  detailDialog.value = true
}

async function refreshAll() {
  await Promise.all([loadOverview(), loadList(), loadAging(), loadInvoices(), loadPending(), loadDunning(), loadForecast()])
}

watch(tab, (v) => {
  if (v === 'invoice') loadInvoices()
  if (v === 'writeoff') loadPending()
  if (v === 'dunning') { loadDunning(); loadForecast() }
})

onMounted(async () => {
  projects.value = await pmsProjectListApi({}) || []
  await refreshAll()
})
</script>

<style scoped>
.recv-page { padding: 4px; }
.stat-row { margin-bottom: 12px; }
.stat-card { border-radius: 8px; }
.stat-label { font-size: 13px; color: #909399; }
.stat-value { font-size: 24px; font-weight: 600; margin: 6px 0 2px; color: #303133; }
.stat-value.ok { color: #67c23a; }
.stat-value.warn { color: #e6a23c; }
.stat-value.danger { color: #f56c6c; }
.stat-hint { font-size: 12px; color: #b1b3b8; }

.aging-bar { display: flex; height: 26px; border-radius: 6px; overflow: hidden; margin-bottom: 8px; }
.aging-seg { display: flex; align-items: center; justify-content: center; font-size: 12px; color: #fff; min-width: 2px; transition: width .3s; }
.seg-ok { background: #67c23a; }
.seg-warn { background: #e6a23c; }
.seg-orange { background: #f09048; }
.seg-bad { background: #f56c6c; }
.aging-legend { display: flex; flex-wrap: wrap; gap: 14px; font-size: 12px; color: #606266; margin-bottom: 12px; }
.legend-item { display: flex; align-items: center; gap: 4px; }
.dot { width: 8px; height: 8px; border-radius: 2px; display: inline-block; }

.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.toolbar .tl { display: flex; gap: 8px; align-items: center; }
.section-tip { font-size: 12px; color: #909399; }
.tip { margin-bottom: 12px; }
.proj-name { font-weight: 500; }
.proj-sub { font-size: 12px; color: #909399; margin-top: 2px; }
.danger { color: #f56c6c; }
.risk-pass { color: #67c23a; }
.risk-warn { color: #e6a23c; }
.risk-block { color: #f56c6c; }
.risk-todo { color: #909399; }
.unit { margin-left: 6px; color: #606266; font-size: 13px; }

.forecast-title { margin: 20px 0 10px; font-weight: 600; font-size: 14px; }
.forecast { display: flex; gap: 10px; align-items: flex-end; height: 190px; padding: 0 4px; }
.fc-col { flex: 1; display: flex; flex-direction: column; align-items: center; height: 100%; }
.fc-bar-wrap { flex: 1; width: 100%; display: flex; align-items: flex-end; }
.fc-bar { width: 100%; background: #409eff; border-radius: 4px 4px 0 0; transition: height .3s; }
.fc-amount { font-size: 12px; color: #303133; margin-top: 6px; }
.fc-label { font-size: 12px; color: #909399; }
.fc-count { font-size: 11px; color: #b1b3b8; }

.invoice-sum { margin-top: 12px; font-size: 14px; }
.wo-head { margin-bottom: 10px; font-size: 14px; }
</style>
