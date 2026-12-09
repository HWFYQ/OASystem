<template>
  <div class="outgoing-document incoming-document application-document" v-loading="loading">
    <main class="outgoing-editor">
      <header class="outgoing-header">
        <h2>项目立项</h2>
        <el-tag effect="plain" type="info" v-if="mode === 'view'">{{ statusLabel(head.status) }}</el-tag>
        <el-tag effect="plain" type="warning" v-else-if="mode === 'edit'">编辑中</el-tag>
        <el-tag effect="plain" type="info" v-else>未提交</el-tag>
      </header>
      <div class="outgoing-meta application-meta">
        <span><small>单据编号</small><strong>{{ head.setup_code || '系统自动生成' }}</strong></span>
        <span><small>申请人</small><strong>{{ head.create_name || me }}</strong></span>
        <span><small>申请日期</small><strong>{{ (head.create_time || today).slice(0, 10) }}</strong></span>
        <span><small>所属单位</small><strong>{{ company || '-' }}</strong></span>
        <span><small>所属部门</small><strong>{{ head.team_name || deptName || '-' }}</strong></span>
      </div>

      <section class="outgoing-section">
        <h3>单据信息</h3>
        <div class="section-caption">基本信息</div>
        <el-form :model="form" label-width="88px" label-position="right" :disabled="mode === 'view'" class="outgoing-form">
          <el-row :gutter="24">
            <el-col :span="6"><el-form-item label="项目编号"><el-input v-model="head.setup_code" disabled placeholder="提交后自动生成" /></el-form-item></el-col>
            <el-col :span="6"><el-form-item label="项目名称" required><el-input v-model="form.projectName" placeholder="请输入项目名称" maxlength="100" /></el-form-item></el-col>
            <el-col :span="6">
              <el-form-item label="项目类型" required>
                <el-select v-model="form.projectType" style="width:100%;" placeholder="请选择项目类型">
                  <el-option v-for="t in options.projectTypes || []" :key="t.value" :label="t.label" :value="t.value" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="6">
              <el-form-item label="优先级">
                <el-select v-model="form.priority" style="width:100%;">
                  <el-option label="高" value="HIGH" /><el-option label="中" value="MEDIUM" /><el-option label="低" value="LOW" />
                </el-select>
              </el-form-item>
            </el-col>

            <el-col :span="6">
              <el-form-item label="项目分类">
                <el-select v-model="form.projectCategory" placeholder="请选择项目分类" clearable style="width:100%;">
                  <el-option v-for="c in options.projectCategories || []" :key="c.value" :label="c.label" :value="c.value" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="6">
              <el-form-item label="所属项目集">
                <el-select v-model="form.portfolioId" placeholder="请选择所属项目集" clearable style="width:100%;">
                  <el-option v-for="p in options.portfolios || []" :key="p.value" :label="p.label" :value="p.value" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="6"><el-form-item label="计划开始"><el-date-picker v-model="form.planStartDate" type="date" value-format="YYYY-MM-DD" style="width:100%;" /></el-form-item></el-col>
            <el-col :span="6"><el-form-item label="计划结束"><el-date-picker v-model="form.planEndDate" type="date" value-format="YYYY-MM-DD" style="width:100%;" /></el-form-item></el-col>

            <el-col :span="6">
              <el-form-item label="关联合同">
                <el-select v-model="form.contractId" placeholder="请选择关联合同（可选）" clearable filterable style="width:100%;" @change="onContractChange">
                  <el-option v-for="c in contracts" :key="c.contract_id" :label="`${c.contract_code} ${c.contract_name}`" :value="c.contract_id" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="6"><el-form-item label="合同编号"><el-input v-model="contractNo" disabled placeholder="选择合同后自动带出" /></el-form-item></el-col>
            <el-col :span="6"><el-form-item label="合同名称"><el-input v-model="contractName" disabled placeholder="选择合同后自动带出" /></el-form-item></el-col>
            <el-col :span="6"><el-form-item label="预算金额"><el-input-number v-model="form.budgetAmount" :min="0" :step="10000" style="width:100%;" placeholder="请输入预算金额（可与预算基线合计）" /></el-form-item></el-col>

            <el-col :span="6">
              <el-form-item label="项目经理">
                <el-select v-model="form.managerUserId" filterable style="width:100%;" placeholder="选择项目经理">
                  <el-option v-for="u in users" :key="u.user_id" :label="`${u.user_realname} (${u.user_name})`" :value="u.user_id" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="6">
              <el-form-item label="对方类型">
                <el-radio-group v-model="partnerKind" @change="onPartnerKindChange">
                  <el-radio-button value="CUSTOMER">客户</el-radio-button>
                  <el-radio-button value="SUPPLIER">供应商</el-radio-button>
                </el-radio-group>
              </el-form-item>
            </el-col>
            <el-col :span="6">
              <el-form-item label="对方单位">
                <el-select v-model="form.ownerPartnerId" filterable style="width:100%;" placeholder="请选择主数据信息">
                  <el-option v-for="p in partners" :key="p.partner_id" :label="p.partner_name" :value="p.partner_id" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="6"><el-form-item label="对方联系人"><el-input v-model="form.contactPerson" placeholder="请输入对方联系人" maxlength="50" /></el-form-item></el-col>

            <el-col :span="6"><el-form-item label="对方电话"><el-input v-model="form.contactPhone" placeholder="请输入对方联系电话" maxlength="20" /></el-form-item></el-col>

            <el-col :span="24"><el-form-item label="项目描述"><el-input v-model="form.description" type="textarea" :rows="4" placeholder="请输入项目描述" maxlength="1000" show-word-limit /></el-form-item></el-col>
            <el-col :span="24"><el-form-item label="备注"><el-input v-model="form.remark" type="textarea" :rows="3" placeholder="请输入备注" maxlength="500" show-word-limit /></el-form-item></el-col>
          </el-row>
        </el-form>
      </section>

      <section class="outgoing-section">
        <div class="section-caption">项目计划包</div>
        <div class="tpl-row">
          <span class="tpl-label">选择项目模板：</span>
          <el-select v-model="tpl" placeholder="请选择项目模板" :disabled="mode === 'view'" clearable style="width: 240px">
            <el-option v-for="(t, k) in templates" :key="k" :label="t.label" :value="k" />
          </el-select>
          <el-button type="primary" plain :disabled="mode === 'view' || !tpl" @click="initTemplate">初始化</el-button>
          <span class="tpl-tip">选择模板后点击「初始化」，将自动生成下方 WBS / 甘特图等计划内容</span>
        </div>

        <el-tabs v-model="tab" class="plan-tabs">
          <!-- 计划与WBS -->
          <el-tab-pane label="计划与WBS" name="wbs">
            <div class="wbs-title">任务计划 (WBS)</div>
            <div class="tab-toolbar" v-if="mode !== 'view' && form.wbsItems.length">
              <el-button size="small" type="primary" @click="addWbs('STAGE')">新增阶段</el-button>
              <el-button size="small" type="primary" plain @click="addWbs('TASK')">新增任务</el-button>
              <el-button size="small" type="primary" plain @click="addWbs('MILESTONE')">新增里程碑</el-button>
            </div>
            <el-table v-if="form.wbsItems.length" :data="wbsTree" row-key="idx" :tree-props="{ children: 'children' }" size="small" border>
              <el-table-column label="任务名称" min-width="220">
                <template #default="{ row }">
                  <span :class="{ 'wbs-stage': row.type === 'STAGE' }">{{ row.name || '（未命名）' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="类型" width="95" align="center">
                <template #default="{ row }">
                  <el-tag size="small" :type="{ STAGE: 'primary', TASK: 'info', MILESTONE: 'success' }[row.type]" effect="light">
                    {{ { STAGE: '阶段', TASK: '普通任务', MILESTONE: '里程碑任务' }[row.type] }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="负责人" width="150">
                <template #default="{ row }">
                  <el-select v-model="row.ownerId" size="small" filterable clearable :disabled="mode === 'view'" placeholder="负责人">
                    <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="开始" width="150">
                <template #default="{ row }"><el-date-picker v-model="row.start" size="small" value-format="YYYY-MM-DD" :disabled="mode === 'view'" style="width: 100%" /></template>
              </el-table-column>
              <el-table-column label="结束" width="150">
                <template #default="{ row }"><el-date-picker v-model="row.end" size="small" value-format="YYYY-MM-DD" :disabled="mode === 'view'" style="width: 100%" /></template>
              </el-table-column>
              <el-table-column label="操作" width="130" fixed="right">
                <template #default="{ row }">
                  <el-button v-if="row.type === 'STAGE' && mode !== 'view'" link type="primary" size="small" @click="addWbs('TASK', row.idx)">子任务</el-button>
                  <el-button v-if="mode !== 'view'" link type="danger" size="small" @click="delWbs(row)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-empty v-else description="请先保存立项基本信息后再编制任务计划" :image-size="70" />
          </el-tab-pane>

          <!-- 甘特图 -->
          <el-tab-pane label="甘特图" name="gantt">
            <div class="gantt" v-if="wbsDated.length">
              <div class="gantt-axis">
                <span v-for="m in ganttTicks" :key="m.label" class="tick" :style="{ left: m.pct + '%' }">{{ m.label }}</span>
              </div>
              <div v-for="row in wbsDated" :key="row.idx" class="gantt-row">
                <div class="gantt-name">{{ row.name }}</div>
                <div class="gantt-track">
                  <div v-if="row.type === 'MILESTONE'" class="gantt-milestone" :style="ganttStyle(row)" />
                  <div v-else class="gantt-bar" :class="{ stage: row.type === 'STAGE' }" :style="ganttStyle(row)" />
                </div>
              </div>
            </div>
            <el-empty v-else description="填写任务计划日期后自动生成甘特图" :image-size="70" />
          </el-tab-pane>

          <!-- 预算基线 -->
          <el-tab-pane label="预算基线" name="budget">
            <div class="tab-toolbar" v-if="mode !== 'view'">
              <el-button size="small" type="primary" @click="form.budgetItems.push({ subjectId: null, amount: 0 })">新增科目</el-button>
              <span class="tab-tip">合计：<b>¥{{ money(budgetTotal) }}</b>（审批通过后写入项目预算）</span>
            </div>
            <el-table :data="form.budgetItems" border size="small">
              <el-table-column label="成本科目" min-width="220">
                <template #default="{ row }">
                  <el-select v-model="row.subjectId" size="small" :disabled="mode === 'view'" placeholder="选择科目">
                    <el-option v-for="s in subjects" :key="s.subject_id" :label="s.subject_name" :value="s.subject_id" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="金额(元)" width="200">
                <template #default="{ row }"><el-input-number v-model="row.amount" size="small" :min="0" :step="1000" :disabled="mode === 'view'" style="width: 100%" /></template>
              </el-table-column>
              <el-table-column label="操作" width="90">
                <template #default="{ $index }">
                  <el-button v-if="mode !== 'view'" link type="danger" size="small" @click="form.budgetItems.splice($index, 1)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <!-- 里程碑 -->
          <el-tab-pane label="里程碑" name="milestone">
            <div class="tab-toolbar" v-if="mode !== 'view'">
              <el-button size="small" type="primary" @click="addWbs('MILESTONE')">新增里程碑</el-button>
              <span class="tab-tip">里程碑随 WBS 一并提交，审批通过后写入项目计划</span>
            </div>
            <el-table v-if="milestones.length" :data="milestones" border size="small">
              <el-table-column label="里程碑名称" min-width="220">
                <template #default="{ row }"><el-input v-model="row.name" size="small" :disabled="mode === 'view'" placeholder="里程碑名称" /></template>
              </el-table-column>
              <el-table-column label="计划完成日期" width="180">
                <template #default="{ row }"><el-date-picker v-model="row.end" size="small" value-format="YYYY-MM-DD" :disabled="mode === 'view'" style="width: 100%" /></template>
              </el-table-column>
              <el-table-column label="交付物/说明" min-width="240">
                <template #default="{ row }"><el-input v-model="row.description" size="small" :disabled="mode === 'view'" placeholder="交付物或说明" /></template>
              </el-table-column>
              <el-table-column label="操作" width="90">
                <template #default="{ row }">
                  <el-button v-if="mode !== 'view'" link type="danger" size="small" @click="delWbs(row)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
            <el-empty v-else description="暂无里程碑，可点击「新增里程碑」添加" :image-size="70" />
          </el-tab-pane>

          <!-- 附件 -->
          <el-tab-pane label="附件" name="files">
            <el-empty description="附件上传功能待接入文件服务" :image-size="70" />
          </el-tab-pane>
        </el-tabs>
      </section>
    </main>

    <footer class="outgoing-actions">
      <template v-if="mode !== 'view'">
        <el-button type="primary" @click="save(true)">提 交</el-button>
        <el-button @click="save(false)">保 存</el-button>
      </template>
      <el-button @click="close">关 闭</el-button>
    </footer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  pmsSetupDetailApi, pmsSetupAddApi, pmsSetupUpdateApi, pmsSetupSubmitApi,
  pmsOptionsApi, pmsPartnersApi, pmsContractsApi, pmsSubjectsApi
} from '@/api/rdm'
import { userOptionsApi, deptListApi } from '@/api/system'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const setupId = ref(route.query.id ? Number(route.query.id) : null)
const mode = ref(route.query.mode === 'view' ? 'view' : route.query.id && route.query.mode !== 'create' ? 'edit' : 'create')

const loading = ref(false)
const tab = ref('wbs')
const options = ref({})
const users = ref([])
const teams = ref([])
const partners = ref([])
const contracts = ref([])
const subjects = ref([])
const partnerKind = ref('CUSTOMER')
const tpl = ref('')
const contractNo = ref('')
const contractName = ref('')
const head = reactive({ setup_code: '', status: '', create_name: '', create_time: '', team_name: '' })
const me = ref(userStore.userInfo?.userRealname || userStore.userInfo?.userName || '')
const deptName = computed(() => userStore.userInfo?.deptName || '')
const today = new Date().toISOString().slice(0, 10)

const form = reactive({
  projectName: '', projectType: '', priority: 'MEDIUM', projectCategory: '', portfolioId: '', contractId: null,
  teamId: null,
  planStartDate: '', planEndDate: '', budgetAmount: 0, managerUserId: null,
  ownerPartnerId: null, contactPerson: '', contactPhone: '',
  description: '', remark: '', wbsItems: [], budgetItems: []
})

/* 项目模板：初始化后自动生成 WBS / 甘特图计划内容 */
const templates = {
  software: {
    label: '软件研发标准模板',
    stages: [
      { name: '需求分析阶段', tasks: ['需求调研与分析', '需求规格说明书编写', '需求评审'] },
      { name: '系统设计阶段', tasks: ['总体架构设计', '数据库与接口设计'] },
      { name: '开发实现阶段', tasks: ['前端开发', '后端开发', '前后端联调'] },
      { name: '测试与上线阶段', tasks: ['系统测试', '上线部署', '验收支持'] }
    ]
  },
  delivery: {
    label: '定制项目交付模板',
    stages: [
      { name: '项目启动阶段', tasks: ['项目启动会', '实施方案确认'] },
      { name: '实施阶段', tasks: ['系统配置与开发', '数据初始化', '用户培训'] },
      { name: '验收阶段', tasks: ['试运行', '正式验收'] }
    ]
  },
  research: {
    label: '预研课题模板',
    stages: [
      { name: '调研阶段', tasks: ['技术调研', '可行性分析'] },
      { name: '攻关阶段', tasks: ['原型验证', '关键技术攻关'] },
      { name: '结题阶段', tasks: ['成果整理', '结题评审'] }
    ]
  }
}

function initTemplate() {
  const t = templates[tpl.value]
  if (!t) return
  const doInit = () => {
    wbsIdx = 0
    form.wbsItems = []
    t.stages.forEach(s => {
      const stageIdx = wbsIdx++
      form.wbsItems.push({ idx: stageIdx, type: 'STAGE', name: s.name, ownerId: null, start: '', end: '', description: '', parentIdx: null })
      s.tasks.forEach(n => form.wbsItems.push({ idx: wbsIdx++, type: 'TASK', name: n, ownerId: null, start: '', end: '', description: '', parentIdx: stageIdx }))
    })
    ElMessage.success('已按模板生成任务计划，可继续调整')
  }
  if (form.wbsItems.length) {
    ElMessageBox.confirm('当前已有任务计划内容，初始化将覆盖，是否继续？', '提示', { type: 'warning' })
      .then(doInit).catch(() => {})
  } else {
    doInit()
  }
}

const money = (v) => Number(v || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const statusLabel = (v) => ({ DRAFT: '草稿', APPROVING: '立项审批中', APPROVED: '已立项', REJECTED: '立项驳回' }[v] || v)
const budgetTotal = computed(() => form.budgetItems.reduce((s, i) => s + Number(i.amount || 0), 0))

/* WBS 树（阶段挂子任务） */
let wbsIdx = 0
function addWbs(type, parentIdx) {
  form.wbsItems.push({ idx: wbsIdx++, type, name: '', ownerId: null, start: '', end: '', description: '', parentIdx: parentIdx ?? null })
}
function delWbs(row) {
  form.wbsItems = form.wbsItems.filter(w => w.idx !== row.idx && w.parentIdx !== row.idx)
}
const wbsTree = computed(() => form.wbsItems
  .filter(w => w.parentIdx == null)
  .map(s => ({ ...s, children: form.wbsItems.filter(w => w.parentIdx === s.idx) })))

/* 里程碑页签：编辑 wbsItems 中的 MILESTONE 行 */
const milestones = computed(() => form.wbsItems.filter(w => w.type === 'MILESTONE'))

/* 关联合同：带出编号/名称 */
function onContractChange(id) {
  const c = contracts.value.find(x => x.contract_id === id)
  contractNo.value = c?.contract_code || ''
  contractName.value = c?.contract_name || ''
}

/* 对方类型切换：重载对应主数据 */
async function onPartnerKindChange() {
  form.ownerPartnerId = null
  partners.value = await pmsPartnersApi({ type: partnerKind.value }).catch(() => []) || []
}

/* 甘特图 */
const wbsDated = computed(() => form.wbsItems.filter(w => w.start && w.end))
const ganttRange = computed(() => {
  const dates = wbsDated.value.flatMap(w => [new Date(w.start).getTime(), new Date(w.end).getTime()])
  if (!dates.length) return { min: 0, max: 0 }
  return { min: Math.min(...dates), max: Math.max(...dates) }
})
const ganttTicks = computed(() => {
  const { min, max } = ganttRange.value
  if (!min) return []
  const span = max - min || 1
  const ticks = []
  let cur = new Date(new Date(min).getFullYear(), new Date(min).getMonth() + 1, 1)
  while (cur.getTime() < max) {
    ticks.push({ label: `${cur.getMonth() + 1}月`, pct: Math.round((cur.getTime() - min) / span * 100) })
    cur = new Date(cur.getFullYear(), cur.getMonth() + 1, 1)
  }
  ticks.push({ label: '结束', pct: 100 })
  return ticks
})
function ganttStyle(row) {
  const { min, max } = ganttRange.value
  const span = max - min || 1
  const s = new Date(row.start).getTime(), e = new Date(row.end).getTime()
  const left = Math.max(0, (s - min) / span * 100)
  const width = Math.max(1.5, (e - s) / span * 100)
  return { left: left + '%', width: Math.min(width, 100 - left) + '%' }
}

function payload() {
  return {
    projectName: form.projectName, projectType: form.projectType, priority: form.priority,
    projectCategory: form.projectCategory || null, portfolioId: form.portfolioId || null,
    contractId: form.contractId || null,
    teamId: form.teamId, planStartDate: form.planStartDate || null, planEndDate: form.planEndDate || null,
    budgetAmount: form.budgetAmount, managerUserId: form.managerUserId,
    ownerPartnerId: form.ownerPartnerId, contactPerson: form.contactPerson, contactPhone: form.contactPhone,
    description: form.description, remark: form.remark,
    budgetItems: form.budgetItems.filter(i => i.subjectId && Number(i.amount) > 0),
    wbsItems: form.wbsItems.map(w => ({ type: w.type, name: w.name, ownerId: w.ownerId, start: w.start || null, end: w.end || null, description: w.description, parentIdx: w.parentIdx }))
  }
}

function validate() {
  if (!form.projectName) return '请填写项目名称'
  if (!form.projectType) return '请选择项目类型'
  if (form.planStartDate && form.planEndDate && form.planStartDate > form.planEndDate) return '计划结束不能早于计划开始'
  return null
}

async function save(submit) {
  const err = validate()
  if (err) return ElMessage.warning(err)
  loading.value = true
  try {
    let id = setupId.value
    if (id && mode.value === 'edit') {
      await pmsSetupUpdateApi(id, payload())
    } else if (id) {
      // view 模式不可保存
      return
    } else {
      const res = await pmsSetupAddApi(payload())
      id = res?.setupId
      setupId.value = id
      mode.value = 'edit'
    }
    if (submit) {
      await pmsSetupSubmitApi(id)
      ElMessage.success('已提交立项审批')
      router.push('/rdm/setup')
    } else {
      ElMessage.success('已保存草稿')
      router.push('/rdm/setup')
    }
  } finally {
    loading.value = false
  }
}

function close() { router.push('/rdm/setup') }

function flatDepts(list, out = []) {
  ;(list || []).forEach(d => { out.push(d); if (d.children?.length) flatDepts(d.children, out) })
  return out
}

const company = computed(() => {
  const arr = Array.isArray(teams.value) ? teams.value : []
  return arr.length ? arr[0].dept_name : ''
})

async function loadAll() {
  loading.value = true
  try {
    options.value = await pmsOptionsApi().catch(() => ({})) || {}
    users.value = await userOptionsApi().catch(() => []) || []
    partners.value = await pmsPartnersApi({ type: partnerKind.value }).catch(() => []) || []
    contracts.value = await pmsContractsApi().catch(() => []) || []
    subjects.value = await pmsSubjectsApi().catch(() => []) || []
    const all = await deptListApi().catch(() => []) || []
    const flat = Array.isArray(all) ? all : flatDepts(all?.records || all?.data || [])
    teams.value = flat
    if (!setupId.value) {
      // 新建单据: 承担小组默认申请人所在部门
      form.teamId = userStore.userInfo?.deptId ?? null
    }
    if (setupId.value) {
      const d = await pmsSetupDetailApi(setupId.value) || {}
      Object.assign(head, {
        setup_code: d.setup_code, status: d.status, create_name: d.create_name || '',
        create_time: d.create_time || '', team_name: d.team_name || ''
      })
      contractNo.value = d.contract_code || ''
      contractName.value = d.contract_name || ''
      Object.assign(form, {
        projectName: d.project_name || '', projectType: d.project_type || '', priority: d.priority || 'MEDIUM',
        projectCategory: d.project_category || '', portfolioId: d.portfolio_id || '', contractId: d.contract_id || null,
        teamId: d.team_id, planStartDate: d.plan_start_date || '', planEndDate: d.plan_end_date || '',
        budgetAmount: Number(d.budget_amount || 0), managerUserId: d.manager_user_id,
        ownerPartnerId: d.owner_partner_id, contactPerson: d.contact_person || '', contactPhone: d.contact_phone || '',
        description: d.description || '', remark: d.remark || '',
        budgetItems: (d.budgetItems || []).map(i => ({ subjectId: i.subjectId, amount: Number(i.amount || 0) })),
        wbsItems: (d.wbsItems || []).map((w, i) => ({
          idx: wbsIdx++, type: w.type || 'TASK', name: w.name || '', ownerId: w.ownerId,
          start: w.start || '', end: w.end || '', description: w.description || '', parentIdx: w.parentIdx ?? null, _src: i
        }))
      })
      if (mode.value === 'create') mode.value = 'edit'
    }
  } finally {
    loading.value = false
  }
}

onMounted(loadAll)
</script>

<style scoped>
/* ===== 与 process/new.vue 请假申请单同一套单据样式 ===== */
.outgoing-document {
  min-height: calc(100vh - 160px);
  background: #fff;
  border: 1px solid #e5eaf2;
  color: #334155;
}
.outgoing-editor {
  box-sizing: border-box;
  width: 100%;
  max-width: 1280px;
  margin: 0 auto;
  padding: 32px 48px 56px;
}
.outgoing-header {
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
  min-height: 34px;
}
.outgoing-header h2 { margin: 0; font-size: 20px; font-weight: 600; color: #26364b; }
.outgoing-header .el-tag { position: absolute; right: 0; }
.outgoing-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 42px;
  margin: 18px 0 26px;
  font-size: 13px;
  color: #465568;
}
.outgoing-meta span { display: inline-flex; min-width: 0; align-items: center; }
.outgoing-meta small { color: #465568; font-size: 13px; line-height: 20px; }
.outgoing-meta small::after { content: '：'; }
.outgoing-meta strong { overflow: hidden; color: #465568; font-size: 13px; font-weight: 400; line-height: 20px; text-overflow: ellipsis; white-space: nowrap; }
.outgoing-section { position: relative; padding: 0 0 12px; }
.outgoing-section h3 {
  margin: 0 0 24px;
  padding: 0 0 13px;
  border-bottom: 2px solid #bbd9ff;
  color: #3b4a5d;
  font-size: 15px;
}
.section-caption {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0 auto 24px;
  color: #1677d9;
  font-size: 15px;
  font-weight: 600;
}
.section-caption::before {
  width: 4px;
  height: 15px;
  border-radius: 2px;
  background: #1677d9;
  content: '';
}
.outgoing-form {
  max-width: 1080px;
  margin: 0 auto;
  padding: 0;
}
.outgoing-form :deep(.el-row) { row-gap: 2px; }
.outgoing-form :deep(.el-form-item) { margin-bottom: 26px; }
.outgoing-form :deep(.el-form-item__label) { padding-right: 14px; color: #4b5b70; font-weight: 500; }
.outgoing-form :deep(.el-input__wrapper),
.outgoing-form :deep(.el-select__wrapper),
.outgoing-form :deep(.el-input-number .el-input__wrapper) { min-height: 40px; }
.outgoing-form :deep(.el-form-item__content > .el-input-number) {
  width: auto !important;
  min-width: 0;
  flex: 1;
}
.outgoing-form :deep(.el-textarea__inner) { padding: 12px 14px; line-height: 1.7; }

/* 计划包 */
.tpl-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin: 0 auto 12px; max-width: 1080px; }
.tpl-label { color: #4b5b70; font-size: 13px; }
.tpl-tip { color: #909399; font-size: 12px; }
.plan-tabs { max-width: 1080px; margin: 0 auto; }
.wbs-title { font-size: 13px; font-weight: 600; color: #3b4a5d; margin-bottom: 8px; }
.tab-toolbar { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; }
.tab-tip { color: #909399; font-size: 12px; }
.wbs-stage { font-weight: 600; color: #303133; }
.gantt { min-width: 640px; }
.gantt-axis { position: relative; height: 24px; margin-left: 200px; border-bottom: 1px solid #ebeef5; }
.gantt-axis .tick { position: absolute; font-size: 11px; color: #909399; transform: translateX(-50%); }
.gantt-row { display: flex; align-items: center; height: 30px; border-bottom: 1px solid #f5f7fa; }
.gantt-name { width: 200px; flex: none; font-size: 13px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.gantt-track { position: relative; flex: 1; height: 18px; }
.gantt-bar { position: absolute; top: 3px; height: 12px; border-radius: 6px; background: #a0cfff; min-width: 8px; }
.gantt-bar.stage { background: #79bbff; }
.gantt-milestone { position: absolute; top: 2px; width: 13px; height: 13px; background: #f56c6c; transform: translateX(-7px) rotate(45deg); border-radius: 2px; }

/* 底部操作条: 与请假单一致 */
.outgoing-actions {
  position: sticky;
  bottom: 0;
  z-index: 2;
  display: flex;
  justify-content: center;
  gap: 10px;
  padding: 12px;
  border-top: 1px solid #e4eaf1;
  background: rgba(255, 255, 255, .96);
  box-shadow: 0 -3px 12px rgba(30, 55, 80, .06);
}
.outgoing-actions .el-button { min-width: 72px; }
@media (max-width: 720px) {
  .outgoing-editor { padding: 16px 12px 26px; }
  .outgoing-meta { gap: 8px 16px; }
}
</style>
