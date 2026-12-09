<template>
  <div class="commission-page">
    <el-row :gutter="12" class="stat-row">
      <el-col :span="6" v-for="(s, i) in stats" :key="s.title">
        <BizStatCard v-bind="s" :index="i" />
      </el-col>
    </el-row>

    <el-card shadow="never">
      <el-tabs v-model="tab">
        <!-- 提成池 -->
        <el-tab-pane label="提成池" name="pool">
          <div class="toolbar">
            <div class="tl">
              <el-date-picker v-model="period" type="month" value-format="YYYY-MM" placeholder="计提期间" style="width: 140px" clearable />
              <el-button :icon="Refresh" circle @click="loadPools" />
            </div>
            <div class="tr">
              <el-button v-if="canManage" type="primary" :icon="Plus" @click="openCalc">计提提成</el-button>
            </div>
          </div>

          <el-alert type="info" :closable="false" show-icon class="tip"
                    title="提成基数 = 合同额 + 变更 - 实际成本；池金额按阶梯算出后，还要按回款率释放，质保部分留存。账面赚钱不等于能发钱。" />

          <el-table :data="pools" v-loading="loading" stripe>
            <el-table-column label="项目" min-width="200">
              <template #default="{ row }">
                <div class="proj-name">{{ row.project_name }}</div>
                <div class="proj-sub">{{ row.project_code }} · {{ row.calc_period }}</div>
              </template>
            </el-table-column>
            <el-table-column label="收入" width="110" align="right">
              <template #default="{ row }">{{ money(row.revenue) }}</template>
            </el-table-column>
            <el-table-column label="实际成本" width="110" align="right">
              <template #default="{ row }">{{ money(row.actual_cost) }}</template>
            </el-table-column>
            <el-table-column label="提成基数" width="110" align="right">
              <template #default="{ row }">
                <span :class="{ loss: Number(row.base_amount) <= 0 }">{{ money(row.base_amount) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="阶梯" width="80" align="right">
              <template #default="{ row }">{{ (Number(row.tier_rate) * 100).toFixed(0) }}%</template>
            </el-table-column>
            <el-table-column label="池金额" width="110" align="right">
              <template #default="{ row }">{{ money(row.pool_amount) }}</template>
            </el-table-column>
            <el-table-column label="回款率" width="90" align="right">
              <template #default="{ row }">{{ (Number(row.receivable_ratio) * 100).toFixed(1) }}%</template>
            </el-table-column>
            <el-table-column label="本次可发" width="110" align="right">
              <template #default="{ row }">{{ money(row.released_amount) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="statusType(row.status)" effect="plain">{{ row.statusText }}</el-tag>
                <el-tag v-if="row.negative_flag == 1" size="small" type="danger" effect="plain" class="ml4">负毛利</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="230" align="center">
              <template #default="{ row }">
                <el-button link type="primary" @click="showAlloc(row)">明细</el-button>
                <template v-if="canManage">
                  <el-button v-if="row.status === 'CALC'" link type="primary" @click="submitPool(row)">提交</el-button>
                  <el-button v-if="['CALC','APPROVING'].includes(row.status)" link type="success" @click="approvePool(row)">批准</el-button>
                  <el-button v-if="row.status === 'APPROVED'" link type="warning" @click="payoutPool(row)">发放</el-button>
                  <el-button v-if="['CALC','APPROVING'].includes(row.status)" link type="danger" @click="cancelPool(row)">作废</el-button>
                </template>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 规则 -->
        <el-tab-pane label="提成规则" name="rule">
          <div class="toolbar">
            <span class="section-tip">规则调整只影响之后的计提，已生成的提成池按当时的阶梯快照锁定。</span>
            <el-button v-if="canManage" type="primary" :icon="Plus" @click="openRule()">新增规则</el-button>
          </div>
          <el-table :data="rules" v-loading="loading">
            <el-table-column prop="rule_name" label="规则名称" min-width="180" />
            <el-table-column prop="tierText" label="阶梯" min-width="220" />
            <el-table-column prop="roleWeightText" label="分配比例" min-width="200" />
            <el-table-column label="质保留存" width="100" align="right">
              <template #default="{ row }">{{ (Number(row.warranty) * 100).toFixed(0) }}%</template>
            </el-table-column>
            <el-table-column label="生效日" width="110">
              <template #default="{ row }">{{ row.effective_from || '-' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === 1 ? 'success' : 'info'" effect="plain">
                  {{ row.status === 1 ? '启用' : '停用' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="90">
              <template #default="{ row }">
                <el-button v-if="canManage" link type="primary" @click="openRule(row)">调整</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 我的提成 -->
        <el-tab-pane label="我的提成" name="my">
          <el-table :data="myRows" v-loading="myLoading">
            <el-table-column prop="project_name" label="项目" min-width="200" />
            <el-table-column prop="calc_period" label="计提期间" width="110" />
            <el-table-column prop="roleLabel" label="角色" width="110" />
            <el-table-column label="应发" width="120" align="right">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
            <el-table-column label="实发（按回款）" width="140" align="right">
              <template #default="{ row }">{{ money(row.released_amount) }}</template>
            </el-table-column>
            <el-table-column prop="pay_period" label="发放期间" width="110" />
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === 'PAID' ? 'success' : 'info'" effect="plain">
                  {{ row.statusText }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-if="!myLoading && !myRows.length" description="暂无提成记录" :image-size="70" />
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 计提 -->
    <el-dialog v-model="calcVisible" title="计提提成" width="760px">
      <el-form inline>
        <el-form-item label="项目">
          <el-select v-model="calcForm.projectId" filterable placeholder="选择项目" style="width: 260px">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="期间">
          <el-date-picker v-model="calcForm.period" type="month" value-format="YYYY-MM" style="width: 140px" />
        </el-form-item>
        <el-form-item label="规则">
          <el-select v-model="calcForm.ruleId" placeholder="默认规则" style="width: 200px" clearable>
            <el-option v-for="r in rules" :key="r.rule_id" :label="r.rule_name" :value="r.rule_id" />
          </el-select>
        </el-form-item>
      </el-form>

      <el-button type="primary" :loading="calculating" @click="doCalc">试算并生成草稿</el-button>

      <template v-if="calcResult">
        <el-alert class="tip" :type="calcResult.negative ? 'error' : 'success'" :closable="false" show-icon
                  :title="calcResult.negative
                    ? `毛利为负（${money(calcResult.baseAmount)}），不产生提成`
                    : `毛利 ${money(calcResult.baseAmount)} × ${(Number(calcResult.tierRate) * 100).toFixed(0)}% = 池 ${money(calcResult.poolAmount)}，回款率 ${(Number(calcResult.receivableRatio) * 100).toFixed(1)}%，本次可发 ${money(calcResult.releasedAmount)}`" />
        <el-table :data="calcResult.allocations" size="small" border max-height="300" class="tip">
          <el-table-column label="成员" min-width="120">
            <template #default="{ row }">{{ row.userName || ('#' + row.userId) }}</template>
          </el-table-column>
          <el-table-column prop="roleLabel" label="角色" width="110" />
          <el-table-column label="工时" width="80" align="right">
            <template #default="{ row }">{{ Number(row.baseHours) > 0 ? row.baseHours : '-' }}</template>
          </el-table-column>
          <el-table-column label="应发" width="120" align="right">
            <template #default="{ row }">{{ money(row.amount) }}</template>
          </el-table-column>
          <el-table-column label="本次可发" width="120" align="right">
            <template #default="{ row }">{{ money(row.releasedAmount) }}</template>
          </el-table-column>
        </el-table>
      </template>

      <template #footer>
        <el-button @click="calcVisible = false">关闭</el-button>
        <el-button type="primary" @click="afterCalc">完成</el-button>
      </template>
    </el-dialog>

    <!-- 分配明细 -->
    <el-dialog v-model="allocVisible" title="提成分配明细" width="720px">
      <el-table :data="allocRows" size="small" border max-height="420">
        <el-table-column label="成员" min-width="120">
          <template #default="{ row }">{{ row.real_name || row.user_name || ('#' + row.user_id) }}</template>
        </el-table-column>
        <el-table-column prop="dept_name" label="部门" width="120" />
        <el-table-column label="角色" width="100">
          <template #default="{ row }">{{ roleLabel(row.role_type) }}</template>
        </el-table-column>
        <el-table-column label="工时" width="80" align="right">
          <template #default="{ row }">{{ Number(row.base_hours) > 0 ? row.base_hours : '-' }}</template>
        </el-table-column>
        <el-table-column label="应发" width="110" align="right">
          <template #default="{ row }">{{ money(row.amount) }}</template>
        </el-table-column>
        <el-table-column label="实发" width="110" align="right">
          <template #default="{ row }">{{ money(row.released_amount) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'PAID' ? 'success' : row.status === 'WAIVED' ? 'info' : 'warning'" effect="plain">
              {{ allocStatus(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <!-- 规则编辑 -->
    <el-dialog v-model="ruleVisible" :title="ruleForm.ruleId ? '调整提成规则' : '新增提成规则'" width="620px">
      <el-form :model="ruleForm" label-width="110px">
        <el-form-item label="规则名称" required>
          <el-input v-model="ruleForm.ruleName" />
        </el-form-item>
        <el-form-item label="提成基数">
          <el-tag effect="plain" size="small">项目毛利（合同额 + 变更 - 实际成本）</el-tag>
        </el-form-item>
        <el-form-item v-for="(t, i) in ruleForm.tiers" :key="i" :label="i === 0 ? '阶梯' : ''">
          <span class="tier-label">{{ t.lte ? '毛利不超过' : '超过上一档' }}</span>
          <el-input-number v-if="t.lte !== null" v-model="t.lteWan" :min="0" :controls="false" style="width: 110px" />
          <span v-if="t.lte !== null" class="unit">万元</span>
          <span class="unit">提成</span>
          <el-input-number v-model="t.ratePct" :min="0" :max="100" :controls="false" style="width: 90px" />
          <span class="unit">%</span>
        </el-form-item>
        <el-form-item label="分配比例">
          <span class="unit">项目经理</span>
          <el-input-number v-model="ruleForm.pmPct" :min="0" :max="100" :controls="false" style="width: 80px" />
          <span class="unit">% 产品</span>
          <el-input-number v-model="ruleForm.productPct" :min="0" :max="100" :controls="false" style="width: 80px" />
          <span class="unit">% 成员</span>
          <el-input-number v-model="ruleForm.memberPct" :min="0" :max="100" :controls="false" style="width: 80px" />
          <span class="unit">%</span>
        </el-form-item>
        <el-form-item label="质保留存">
          <el-input-number v-model="ruleForm.warrantyPct" :min="0" :max="100" :controls="false" style="width: 90px" />
          <span class="unit">%（质保金到账前不发）</span>
        </el-form-item>
        <el-form-item label="成员门槛">
          <el-input-number v-model="ruleForm.minHours" :min="0" :controls="false" style="width: 90px" />
          <span class="unit">小时，或占项目工时</span>
          <el-input-number v-model="ruleForm.minHoursRatioPct" :min="0" :max="100" :controls="false" style="width: 80px" />
          <span class="unit">%（取大）</span>
        </el-form-item>
        <el-form-item label="单人上限">
          <el-input-number v-model="ruleForm.singleCapPct" :min="0" :max="100" :controls="false" style="width: 90px" />
          <span class="unit">%（成员池内单人占比）</span>
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="ruleForm.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ruleVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveRule">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Wallet, Document, Money, Timer } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import BizStatCard from './components/BizStatCard.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import MiniGaugeRing from '@/views/dashboard/components/MiniGaugeRing.vue'
import MiniRunnerTrack from './components/MiniRunnerTrack.vue'
import MiniHexComb from './components/MiniHexComb.vue'
import {
  commissionRulesApi, commissionRuleSaveApi, commissionPoolsApi, commissionCalcApi,
  commissionAllocApi, commissionSubmitApi, commissionApproveApi, commissionCancelApi,
  commissionPayoutApi, commissionMyApi, commissionBoardApi, pmsProjectListApi
} from '@/api/rdm'

const userStore = useUserStore()
const canManage = computed(() => userStore.hasPermission('rdm:commission:manage'))

const tab = ref('pool')
const loading = ref(false)
const myLoading = ref(false)
const period = ref('')
const pools = ref([])
const rules = ref([])
const myRows = ref([])
const projects = ref([])
const board = reactive({ poolTotal: 0, approvedTotal: 0, paidTotal: 0, pendingCount: 0, negativeCount: 0 })

const calcVisible = ref(false)
const calculating = ref(false)
const calcResult = ref(null)
const calcForm = reactive({ projectId: null, period: '', ruleId: null })

const allocVisible = ref(false)
const allocRows = ref([])

const ruleVisible = ref(false)
const saving = ref(false)
const ruleForm = reactive({
  ruleId: null, ruleName: '', enabled: true,
  tiers: [
    { lte: 200000, lteWan: 20, ratePct: 5 },
    { lte: 500000, lteWan: 50, ratePct: 8 },
    { lte: null, lteWan: null, ratePct: 10 }
  ],
  pmPct: 40, productPct: 20, memberPct: 40,
  warrantyPct: 10, minHours: 4, minHoursRatioPct: 5, singleCapPct: 30
})

const money = (v) => {
  const n = Number(v || 0)
  if (Math.abs(n) >= 10000) return (n / 10000).toFixed(1) + ' 万'
  return n.toFixed(2)
}
const statusType = (s) => ({ CALC: 'info', APPROVING: 'warning', APPROVED: 'primary', PAID: 'success', CANCELLED: 'danger' }[s] || 'info')
const roleLabel = (r) => ({ PM: '项目经理', PRODUCT: '产品负责人', MEMBER: '项目成员' }[r] || r)
const allocStatus = (s) => ({ PAID: '已发放', WAIVED: '暂不发放', REVERSED: '已作废', PENDING: '待发放' }[s] || s)

const stats = computed(() => {
  const wan = (v) => Number((Number(v || 0) / 10000).toFixed(2))
  const pool = Number(board.poolTotal || 0)
  return [
    { title: '提成池合计', value: wan(pool), unit: ' 万', decimals: 2, hint: '全部计提项目（不含作废）',
      tone: 'is-indigo', icon: Wallet,
      viz: MiniStackBlocks, vizProps: { ratio: pool ? Math.min(Number(board.approvedTotal || 0) / pool, 1) : 0, segments: 5, color: '#6366f1' } },
    { title: '已批准', value: wan(board.approvedTotal), unit: ' 万', decimals: 2, hint: '审批通过、待发放',
      tone: 'is-sky', icon: Document,
      viz: MiniGaugeRing, vizProps: { ratio: pool ? Math.min(Number(board.approvedTotal || 0) / pool, 1) : 0, color: '#36a3e8' } },
    { title: '已发放', value: wan(board.paidTotal), unit: ' 万', decimals: 2, hint: '已进入工资条',
      tone: 'is-green', icon: Money,
      viz: MiniRunnerTrack, vizProps: { ratio: pool ? Math.min(Number(board.paidTotal || 0) / pool, 1) : 0, color: '#21a881' } },
    { title: '待处理', value: Number(board.pendingCount) || 0, unit: ' 个',
      hint: board.negativeCount ? `${board.negativeCount} 个负毛利项目已置 0` : '待提交或审批中的提成池',
      numClass: board.pendingCount ? 'warn' : '', tone: 'is-amber', icon: Timer,
      viz: MiniHexComb, vizProps: { active: Number(board.pendingCount) > 0, color: '#e79a24' } }
  ]
})

async function loadBoard() {
  const d = await commissionBoardApi() || {}
  Object.assign(board, d)
}

async function loadPools() {
  loading.value = true
  try {
    pools.value = await commissionPoolsApi({ period: period.value }) || []
  } finally {
    loading.value = false
  }
}

async function loadRules() {
  rules.value = await commissionRulesApi() || []
}

async function loadMy() {
  myLoading.value = true
  try {
    myRows.value = await commissionMyApi({}) || []
  } finally {
    myLoading.value = false
  }
}

async function openCalc() {
  calcResult.value = null
  calcForm.projectId = null
  calcForm.period = period.value || new Date().toISOString().slice(0, 7)
  calcForm.ruleId = null
  if (!projects.value.length) projects.value = await pmsProjectListApi({}) || []
  if (!rules.value.length) await loadRules()
  calcVisible.value = true
}

async function doCalc() {
  if (!calcForm.projectId) return ElMessage.warning('请选择项目')
  calculating.value = true
  try {
    calcResult.value = await commissionCalcApi({
      projectId: calcForm.projectId,
      period: calcForm.period,
      ruleId: calcForm.ruleId || undefined
    })
    ElMessage.success('已生成提成池草稿')
  } finally {
    calculating.value = false
  }
}

async function afterCalc() {
  calcVisible.value = false
  await Promise.all([loadPools(), loadBoard()])
}

async function showAlloc(row) {
  allocRows.value = await commissionAllocApi(row.pool_id) || []
  allocVisible.value = true
}

async function submitPool(row) {
  await commissionSubmitApi(row.pool_id)
  ElMessage.success('已提交审批')
  await Promise.all([loadPools(), loadBoard()])
}

async function approvePool(row) {
  await ElMessageBox.confirm('审批通过后即可发放到工资条，确认？', '提成审批', { type: 'warning' })
  await commissionApproveApi(row.pool_id)
  ElMessage.success('已批准')
  await Promise.all([loadPools(), loadBoard()])
}

async function cancelPool(row) {
  await ElMessageBox.confirm('作废后需重新计提，确认？', '作废提成池', { type: 'warning' })
  await commissionCancelApi(row.pool_id)
  ElMessage.success('已作废')
  await Promise.all([loadPools(), loadBoard()])
}

async function payoutPool(row) {
  const { value } = await ElMessageBox.prompt('发放期间（yyyy-MM），将写入该月工资条：', '发放提成', {
    inputValue: new Date().toISOString().slice(0, 7),
    inputPattern: /^\d{4}-\d{2}$/,
    inputErrorMessage: '格式为 yyyy-MM'
  })
  const r = await commissionPayoutApi(row.pool_id, value)
  const parts = [`成功 ${r.successCount} 人，合计 ${money(r.paidTotal)}`]
  if (r.failedCount) parts.push(`失败 ${r.failedCount} 人`)
  if (r.skippedCount) parts.push(`跳过 ${r.skippedCount} 人`)
  ElMessage.success(parts.join('，'))
  if (r.failedCount) {
    const detail = r.failed.map(f => `用户 #${f.userId}：${f.reason}`).join('<br>')
    ElMessageBox.alert(detail, '以下人员发放失败，可修正后重试（幂等，不会重复发钱）', {
      dangerouslyUseHTMLString: true
    })
  }
  await Promise.all([loadPools(), loadBoard()])
}

function openRule(row) {
  if (row) {
    const tiers = (row.tiers || []).map(t => ({
      lte: t.lte,
      lteWan: t.lte === null || t.lte === undefined ? null : Number(t.lte) / 10000,
      ratePct: Number(t.rate) * 100
    }))
    Object.assign(ruleForm, {
      ruleId: row.rule_id,
      ruleName: row.rule_name,
      enabled: row.status === 1,
      tiers: tiers.length ? tiers : ruleForm.tiers,
      pmPct: Number(row.roleWeight?.PM || 0) * 100,
      productPct: Number(row.roleWeight?.PRODUCT || 0) * 100,
      memberPct: Number(row.roleWeight?.MEMBER || 0) * 100,
      warrantyPct: Number(row.warranty || 0) * 100,
      minHours: Number(row.min_hours || 0),
      minHoursRatioPct: Number(row.min_hours_ratio || 0) * 100,
      singleCapPct: Number(row.single_cap || 0) * 100
    })
  } else {
    Object.assign(ruleForm, {
      ruleId: null, ruleName: '研发项目标准提成规则', enabled: true,
      tiers: [
        { lte: 200000, lteWan: 20, ratePct: 5 },
        { lte: 500000, lteWan: 50, ratePct: 8 },
        { lte: null, lteWan: null, ratePct: 10 }
      ],
      pmPct: 40, productPct: 20, memberPct: 40,
      warrantyPct: 10, minHours: 4, minHoursRatioPct: 5, singleCapPct: 30
    })
  }
  ruleVisible.value = true
}

async function saveRule() {
  const total = Number(ruleForm.pmPct) + Number(ruleForm.productPct) + Number(ruleForm.memberPct)
  if (Math.abs(total - 100) > 0.01) return ElMessage.warning('三方分配比例必须合计 100%')
  saving.value = true
  try {
    await commissionRuleSaveApi({
      ruleId: ruleForm.ruleId,
      ruleName: ruleForm.ruleName,
      baseType: 'GROSS_PROFIT',
      tiers: ruleForm.tiers.map(t => ({
        lte: t.lte === null || t.lte === undefined ? null : Number(t.lteWan) * 10000,
        rate: Number(t.ratePct) / 100
      })),
      roleWeight: {
        PM: Number(ruleForm.pmPct) / 100,
        PRODUCT: Number(ruleForm.productPct) / 100,
        MEMBER: Number(ruleForm.memberPct) / 100
      },
      warranty: Number(ruleForm.warrantyPct) / 100,
      minHours: ruleForm.minHours,
      minHoursRatio: Number(ruleForm.minHoursRatioPct) / 100,
      singleCap: Number(ruleForm.singleCapPct) / 100,
      status: ruleForm.enabled ? 1 : 0
    })
    ElMessage.success('规则已保存')
    ruleVisible.value = false
    await loadRules()
  } finally {
    saving.value = false
  }
}

watch(period, loadPools)
watch(tab, (v) => {
  if (v === 'my') loadMy()
  if (v === 'rule') loadRules()
})

onMounted(async () => {
  await Promise.all([loadPools(), loadBoard(), loadRules()])
})
</script>

<style scoped>
.commission-page { padding: 4px; }
.stat-row { margin-bottom: 12px; }
.stat-card { border-radius: 8px; }
.stat-label { font-size: 13px; color: #909399; }
.stat-value { font-size: 24px; font-weight: 600; margin: 6px 0 2px; color: #303133; }
.stat-value.ok { color: #67c23a; }
.stat-value.warn { color: #e6a23c; }
.stat-hint { font-size: 12px; color: #b1b3b8; }
.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.toolbar .tl { display: flex; gap: 8px; align-items: center; }
.section-tip { font-size: 12px; color: #909399; }
.tip { margin-bottom: 12px; }
.proj-name { font-weight: 500; }
.proj-sub { font-size: 12px; color: #909399; margin-top: 2px; }
.loss { color: #f56c6c; }
.ml4 { margin-left: 4px; }
.tier-label { color: #606266; font-size: 13px; margin-right: 6px; }
.unit { margin: 0 6px; color: #606266; font-size: 13px; }
</style>
