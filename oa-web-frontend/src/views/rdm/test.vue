<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="projectId" placeholder="所属项目" clearable filterable style="width: 220px" @change="reload">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-button circle :icon="Refresh" @click="reload" />
    </div>

    <section class="metric-grid">
      <article class="stat-card cases" :style="{ '--i': 0 }" @mousemove="trackGlow" @mouseleave="resetGlow">
        <span class="stat-glow" aria-hidden="true"></span>
        <span class="stat-icon"><el-icon><Files /></el-icon></span>
        <div class="info">
          <div class="num"><CountUpValue :value="Number(summary.caseTotal) || 0" /></div>
          <div class="title">用例总数</div>
          <p class="note">覆盖 {{ (summary.byModule || []).length }} 个模块</p>
        </div>
        <div class="stat-viz"><MiniHexComb :active="Number(summary.caseTotal) > 0" color="#6366f1" /></div>
      </article>

      <article class="stat-card plan" :style="{ '--i': 1 }" @mousemove="trackGlow" @mouseleave="resetGlow">
        <span class="stat-glow" aria-hidden="true"></span>
        <span class="stat-icon"><el-icon><Timer /></el-icon></span>
        <div class="info">
          <div class="num"><CountUpValue :value="Number(summary.planRunning) || 0" /></div>
          <div class="title">执行中计划</div>
          <p class="note">占全部计划 {{ Math.round(planRatio * 100) }}%</p>
        </div>
        <div class="stat-viz"><MiniRunnerTrack :ratio="planRatio" color="#06b6d4" /></div>
      </article>

      <article class="stat-card pass" :style="{ '--i': 2 }" @mousemove="trackGlow" @mouseleave="resetGlow">
        <span class="stat-glow" aria-hidden="true"></span>
        <span class="stat-icon"><el-icon><CircleCheck /></el-icon></span>
        <div class="info">
          <div class="num"><CountUpValue :value="passCnt" /></div>
          <div class="title">通过</div>
          <p class="note">累计执行 {{ summary.execTotal ?? 0 }} 次 · 通过率 {{ Math.round(passRate * 100) }}%</p>
        </div>
        <div class="stat-viz"><MiniRiseArc :ratio="passRate" color="#10b981" /></div>
      </article>

      <article class="stat-card fail" :style="{ '--i': 3 }" @mousemove="trackGlow" @mouseleave="resetGlow">
        <span class="stat-glow" aria-hidden="true"></span>
        <span class="stat-icon"><el-icon><Warning /></el-icon></span>
        <div class="info">
          <div class="num"><CountUpValue :value="failCnt" /></div>
          <div class="title">失败 / 阻塞</div>
          <p class="note">阻塞 {{ blockedCnt }} 个 · 需跟进的问题</p>
        </div>
        <div class="stat-viz"><MiniRippleSplit :active="failCnt + blockedCnt > 0" color="#f43f5e" /></div>
      </article>
    </section>

    <el-tabs v-model="tab" class="card" @tab-change="onTabChange">
      <!-- 用例库 -->
      <el-tab-pane label="用例库" name="cases">
        <div class="rdm-toolbar">
          <el-input v-model="caseQuery.keyword" placeholder="用例编号 / 标题 / 模块" clearable style="width: 220px" @keyup.enter="loadCases" />
          <el-select v-model="caseQuery.priority" placeholder="优先级" clearable style="width: 120px" @change="loadCases">
            <el-option label="P0 阻塞" value="P0" /><el-option label="P1 高" value="P1" />
            <el-option label="P2 中" value="P2" /><el-option label="P3 低" value="P3" />
          </el-select>
          <el-select v-model="caseQuery.moduleName" placeholder="模块" clearable style="width: 160px" @change="loadCases">
            <el-option v-for="m in modules" :key="m" :label="m" :value="m" />
          </el-select>
          <el-button type="primary" @click="loadCases">搜索</el-button>
          <el-button @click="() => { caseQuery.keyword = ''; caseQuery.priority = null; caseQuery.moduleName = null; loadCases() }">重置</el-button>
          <el-button type="primary" :icon="Plus" style="margin-left: auto" @click="openCaseDialog()">新建用例</el-button>
        </div>

        <el-table :data="pagedCases" border stripe v-loading="loading">
          <el-table-column prop="case_code" label="编号" width="120" />
          <el-table-column prop="title" label="用例标题" min-width="180" show-overflow-tooltip />
          <el-table-column prop="module_name" label="模块" width="120" />
          <el-table-column label="类型" width="90">
            <template #default="{ row }"><el-tag size="small" effect="light">{{ typeLabel(row.case_type) }}</el-tag></template>
          </el-table-column>
          <el-table-column label="优先级" width="80" align="center">
            <template #default="{ row }">
              <el-tag size="small" effect="light" :type="row.priority === 'P0' ? 'danger' : (row.priority === 'P1' ? 'warning' : 'info')">{{ row.priority }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="project_name" label="所属项目" width="160" show-overflow-tooltip />
          <el-table-column label="最近执行" width="100" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.last_result" size="small" effect="light" :type="resultType(row.last_result)">{{ resultLabel(row.last_result) }}</el-tag>
              <span v-else style="color:#c0c4cc">未执行</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120" fixed="right">
            <template #default="{ row }">
              <el-tooltip content="编辑" placement="top"><el-button link type="primary" :icon="Edit" @click="openCaseDialog(row)" /></el-tooltip>
              <el-tooltip content="加入计划" placement="top"><el-button link type="primary" :icon="Connection" @click="openLink(row)" /></el-tooltip>
              <el-tooltip content="删除" placement="top"><el-button link type="danger" :icon="Delete" @click="removeCase(row)" /></el-tooltip>
            </template>
          </el-table-column>
        </el-table>

        <!-- 分页：与考核台账同一套，改筛选条件都回到第一页 -->
        <div class="pager">
          <el-pagination
            v-model:current-page="casePage"
            v-model:page-size="caseSize"
            :total="cases.length"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next, jumper"
            background />
        </div>
      </el-tab-pane>

      <!-- 测试计划与执行 -->
      <el-tab-pane label="测试计划与执行" name="plans">
        <div class="rdm-toolbar">
          <el-select v-model="planId" placeholder="选择测试计划" style="width: 260px" @change="loadPlanCases">
            <el-option v-for="p in plans" :key="p.plan_id" :label="`${p.plan_name}（${p.project_name || '-'}）`" :value="p.plan_id" />
          </el-select>
          <el-button v-if="planId" type="primary" @click="openAddCase">添加用例</el-button>
          <el-button circle :icon="Refresh" @click="loadPlans" />
          <el-button type="primary" :icon="Plus" style="margin-left: auto" @click="openPlanDialog()">新建计划</el-button>
        </div>

        <div v-if="currentPlan" class="plan-meta">
          <span>负责人：{{ currentPlan.owner_name || '未指派' }}</span>
          <span>周期：{{ currentPlan.start_date || '?' }} ~ {{ currentPlan.end_date || '?' }}</span>
          <span>进度：{{ planCases.filter(c => c.result).length }} / {{ planCases.length }}</span>
          <span>通过：<b style="color:#22a06b">{{ planCases.filter(c => c.result === 'PASS').length }}</b></span>
          <span>失败：<b style="color:#d64550">{{ planCases.filter(c => c.result === 'FAIL').length }}</b></span>
          <span>阻塞：<b style="color:#eda63d">{{ planCases.filter(c => c.result === 'BLOCKED').length }}</b></span>
        </div>

        <el-table :data="pagedPlanCases" border stripe v-loading="loadingPlan">
          <el-table-column prop="case_code" label="编号" width="120" />
          <el-table-column prop="title" label="用例标题" min-width="170" show-overflow-tooltip />
          <el-table-column prop="module_name" label="模块" width="110" />
          <el-table-column label="优先级" width="80" align="center">
            <template #default="{ row }"><el-tag size="small" effect="light">{{ row.priority }}</el-tag></template>
          </el-table-column>
          <el-table-column label="执行结果" width="110" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.result" size="small" effect="light" :type="resultType(row.result)">{{ resultLabel(row.result) }}</el-tag>
              <span v-else style="color:#c0c4cc">未执行</span>
            </template>
          </el-table-column>
          <el-table-column prop="actual" label="实际结果" min-width="160" show-overflow-tooltip />
          <el-table-column label="关联缺陷" width="100">
            <template #default="{ row }">
              <el-tag v-if="row.bug_id" size="small" type="danger" effect="light">BUG-{{ row.bug_id }}</el-tag>
              <span v-else style="color:#c0c4cc">—</span>
            </template>
          </el-table-column>
          <el-table-column prop="executor_name" label="执行人" width="100" />
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-tooltip content="通过" placement="top"><el-button link type="success" :icon="CircleCheck" @click="record(row, 'PASS')" /></el-tooltip>
              <el-tooltip content="失败" placement="top"><el-button link type="danger" :icon="CircleClose" @click="openFail(row)" /></el-tooltip>
              <el-tooltip content="阻塞" placement="top"><el-button link type="warning" :icon="Lock" @click="record(row, 'BLOCKED')" /></el-tooltip>
              <el-tooltip content="移出" placement="top"><el-button link type="danger" :icon="Remove" @click="removePlanCase(row)" /></el-tooltip>
            </template>
          </el-table-column>
        </el-table>

        <!-- 分页：与考核台账同一套，切换计划都回到第一页 -->
        <div class="pager">
          <el-pagination
            v-model:current-page="planPage"
            v-model:page-size="planSize"
            :total="planCases.length"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next, jumper"
            background />
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 用例编辑 -->
    <el-dialog v-model="caseDialog" :title="caseForm.case_id ? '编辑用例' : '新建用例'" width="620px">
      <el-form :model="caseForm" label-width="90px">
        <el-form-item label="所属项目"><el-select v-model="caseForm.projectId" filterable style="width: 100%"><el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" /></el-select></el-form-item>
        <el-form-item label="模块"><el-input v-model="caseForm.moduleName" placeholder="如：登录认证" /></el-form-item>
        <el-form-item label="标题"><el-input v-model="caseForm.title" placeholder="用例标题" /></el-form-item>
        <el-form-item label="类型">
          <el-select v-model="caseForm.caseType" style="width: 160px">
            <el-option label="功能" value="FUNC" /><el-option label="接口" value="API" />
            <el-option label="性能" value="PERF" /><el-option label="安全" value="SEC" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-select v-model="caseForm.priority" style="width: 160px">
            <el-option label="P0 阻塞" value="P0" /><el-option label="P1 高" value="P1" />
            <el-option label="P2 中" value="P2" /><el-option label="P3 低" value="P3" />
          </el-select>
        </el-form-item>
        <el-form-item label="前置条件"><el-input v-model="caseForm.precondition" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="操作步骤"><el-input v-model="caseForm.steps" type="textarea" :rows="4" placeholder="每行一个步骤" /></el-form-item>
        <el-form-item label="预期结果"><el-input v-model="caseForm.expected" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="caseDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveCase">保存</el-button>
      </template>
    </el-dialog>

    <!-- 计划编辑 -->
    <el-dialog v-model="planDialog" :title="planForm.plan_id ? '编辑计划' : '新建测试计划'" width="520px">
      <el-form :model="planForm" label-width="90px">
        <el-form-item label="计划名称"><el-input v-model="planForm.planName" placeholder="如：V3.0 上线回归测试" /></el-form-item>
        <el-form-item label="所属项目"><el-select v-model="planForm.projectId" filterable style="width: 100%"><el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" /></el-select></el-form-item>
        <el-form-item label="负责人">
          <el-select v-model="planForm.ownerId" filterable clearable placeholder="按部门选择负责人" style="width: 100%">
            <el-option-group v-for="g in groupedUsers" :key="g.dept" :label="g.dept">
              <el-option v-for="u in g.users" :key="u.id" :label="u.name" :value="u.id">
                <span>{{ u.name }}</span><span class="opt-dept">{{ u.dept }}</span>
              </el-option>
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item label="周期">
          <el-date-picker v-model="planForm.daterange" type="daterange" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="planForm.status" style="width: 160px">
            <el-option label="计划中" value="PLANNING" /><el-option label="执行中" value="RUNNING" /><el-option label="已完成" value="DONE" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="planForm.remark" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="planDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="savePlan">保存</el-button>
      </template>
    </el-dialog>

    <!-- 加入计划 -->
    <el-dialog v-model="linkDialog" title="加入测试计划" width="420px">
      <el-select v-model="linkPlanId" style="width: 100%">
        <el-option v-for="p in plans" :key="p.plan_id" :label="`${p.plan_name}（${p.project_name || '-'}）`" :value="p.plan_id" />
      </el-select>
      <template #footer>
        <el-button @click="linkDialog = false">取消</el-button>
        <el-button type="primary" @click="confirmLink">确定</el-button>
      </template>
    </el-dialog>

    <!-- 添加用例到计划 -->
    <el-dialog v-model="addCaseDialog" title="从用例库添加" width="560px">
      <el-table :data="cases" border max-height="320" @selection-change="onCaseSelect">
        <el-table-column type="selection" width="45" />
        <el-table-column prop="case_code" label="编号" width="110" />
        <el-table-column prop="title" label="标题" show-overflow-tooltip />
        <el-table-column prop="module_name" label="模块" width="110" />
      </el-table>
      <template #footer>
        <el-button @click="addCaseDialog = false">取消</el-button>
        <el-button type="primary" @click="confirmAddCases">添加</el-button>
      </template>
    </el-dialog>

    <!-- 记录失败 -->
    <el-dialog v-model="failDialog" title="记录失败结果" width="520px">
      <el-form label-width="90px">
        <el-form-item label="用例">{{ failRow?.title }}</el-form-item>
        <el-form-item label="实际结果"><el-input v-model="failActual" type="textarea" :rows="3" placeholder="描述失败现象" /></el-form-item>
        <el-form-item label=""><el-checkbox v-model="failCreateBug">同时创建缺陷（自动带入用例与现象）</el-checkbox></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="failDialog = false">取消</el-button>
        <el-button type="danger" @click="confirmFail">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Edit, Delete, Connection, CircleCheck, CircleClose, Lock, Remove, Files, Timer, Warning } from '@element-plus/icons-vue'
import CountUpValue from '@/components/CountUpValue.vue'
import MiniHexComb from '@/views/rdm/components/MiniHexComb.vue'
import MiniRunnerTrack from '@/views/rdm/components/MiniRunnerTrack.vue'
import MiniRiseArc from '@/views/rdm/components/MiniRiseArc.vue'
import MiniRippleSplit from '@/views/rdm/components/MiniRippleSplit.vue'
import {
  pmsProjectListApi, rdmTestCasesApi, rdmTestCaseAddApi, rdmTestCaseUpdateApi, rdmTestCaseDeleteApi,
  rdmTestPlansApi, rdmTestPlanAddApi, rdmTestPlanUpdateApi, rdmTestPlanDeleteApi,
  rdmTestPlanLinkApi, rdmTestPlanCaseRemoveApi, rdmTestPlanCasesApi, rdmTestExecuteApi, rdmTestSummaryApi
} from '@/api/rdm'
import { workspaceUsersApi } from '@/api/system'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId || null)

const projects = ref([])
const users = ref([])
const projectId = ref(null)
const tab = ref('cases')
const loading = ref(false)
const loadingPlan = ref(false)
const saving = ref(false)
const cases = ref([])
const plans = ref([])
const planId = ref(null)
const planCases = ref([])
const summary = ref({})
const caseQuery = reactive({ keyword: '', priority: null, moduleName: null })

const typeLabel = (t) => ({ FUNC: '功能', API: '接口', PERF: '性能', SEC: '安全' }[t] || t || '—')
const resultLabel = (r) => ({ PASS: '通过', FAIL: '失败', BLOCKED: '阻塞', SKIP: '跳过' }[r] || r)
const resultType = (r) => ({ PASS: 'success', FAIL: 'danger', BLOCKED: 'warning', SKIP: 'info' }[r] || 'info')

const modules = computed(() => [...new Set(cases.value.map(c => c.module_name).filter(Boolean))])
/* 人员按部门分组（与文件管理分享弹窗一致） */
const groupedUsers = computed(() => {
  const map = new Map()
  users.value.forEach(item => {
    const key = item.dept || '未分配部门'
    if (!map.has(key)) map.set(key, [])
    map.get(key).push(item)
  })
  return [...map.entries()].sort((a, b) => a[0].localeCompare(b[0], 'zh'))
    .map(([dept, list]) => ({ dept, users: [...list].sort((a, b) => a.name.localeCompare(b.name, 'zh')) }))
})
const currentPlan = computed(() => plans.value.find(p => p.plan_id === planId.value) || null)
const byResult = computed(() => summary.value.byResult || [])
const passCnt = computed(() => byResult.value.find(r => r.result === 'PASS')?.cnt || 0)
const failCnt = computed(() => byResult.value.find(r => r.result === 'FAIL')?.cnt || 0)
const blockedCnt = computed(() => byResult.value.find(r => r.result === 'BLOCKED')?.cnt || 0)
/** 通过率 = 通过 / 累计执行；执行中计划占全部计划比例 */
const passRate = computed(() => (Number(summary.value.execTotal) || 0) ? passCnt.value / Number(summary.value.execTotal) : 0)
const planRatio = computed(() => (plans.value.length || 0) ? (Number(summary.value.planRunning) || 0) / plans.value.length : 0)

/** 卡片表面跟随光标的高光，与流程中心/研发看板同一套交互 */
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

/* 分页：用例库与计划执行各一套，切页签/改筛选都回到第一页 */
const casePage = ref(1)
const caseSize = ref(10)
const planPage = ref(1)
const planSize = ref(10)
const pagedCases = computed(() => cases.value.slice((casePage.value - 1) * caseSize.value, casePage.value * caseSize.value))
const pagedPlanCases = computed(() => planCases.value.slice((planPage.value - 1) * planSize.value, planPage.value * planSize.value))
watch([cases, caseSize], () => {
  const maxPage = Math.max(1, Math.ceil(cases.value.length / caseSize.value))
  if (casePage.value > maxPage) casePage.value = maxPage
})
watch([planCases, planSize], () => {
  const maxPage = Math.max(1, Math.ceil(planCases.value.length / planSize.value))
  if (planPage.value > maxPage) planPage.value = maxPage
})
function onTabChange() { casePage.value = 1; planPage.value = 1 }

async function loadCases() {
  loading.value = true
  cases.value = await rdmTestCasesApi({
    projectId: projectId.value, keyword: caseQuery.keyword || undefined,
    priority: caseQuery.priority || undefined, moduleName: caseQuery.moduleName || undefined
  }).catch(() => []) || []
  loading.value = false
  casePage.value = 1
}
async function loadPlans() {
  plans.value = await rdmTestPlansApi({ projectId: projectId.value }).catch(() => []) || []
  if (!planId.value && plans.value.length) planId.value = plans.value[0].plan_id
  await loadPlanCases()
}
async function loadPlanCases() {
  if (!planId.value) { planCases.value = []; return }
  loadingPlan.value = true
  planCases.value = await rdmTestPlanCasesApi(planId.value).catch(() => []) || []
  loadingPlan.value = false
  planPage.value = 1
}
async function loadSummary() {
  summary.value = await rdmTestSummaryApi({ projectId: projectId.value }).catch(() => ({})) || {}
}
async function reload() { await Promise.all([loadSummary(), loadCases(), loadPlans()]) }

/* 用例 */
const caseDialog = ref(false)
const caseForm = reactive({ case_id: null, projectId: null, moduleName: '', title: '', caseType: 'FUNC', priority: 'P1', precondition: '', steps: '', expected: '' })
function openCaseDialog(row) {
  Object.assign(caseForm, { case_id: row?.case_id || null, projectId: row?.project_id || projectId.value || null,
    moduleName: row?.module_name || '', title: row?.title || '', caseType: row?.case_type || 'FUNC',
    priority: row?.priority || 'P1', precondition: row?.precondition || '', steps: row?.steps || '', expected: row?.expected || '' })
  caseDialog.value = true
}
async function saveCase() {
  if (!caseForm.title || !caseForm.projectId) return ElMessage.warning('请填写标题与所属项目')
  saving.value = true
  try {
    const payload = { projectId: caseForm.projectId, moduleName: caseForm.moduleName, title: caseForm.title,
      caseType: caseForm.caseType, priority: caseForm.priority, precondition: caseForm.precondition,
      steps: caseForm.steps, expected: caseForm.expected }
    if (caseForm.case_id) await rdmTestCaseUpdateApi(caseForm.case_id, payload)
    else await rdmTestCaseAddApi(payload)
    ElMessage.success('已保存'); caseDialog.value = false; await reload()
  } finally { saving.value = false }
}
async function removeCase(row) {
  await ElMessageBox.confirm(`确认删除用例「${row.title}」？关联的执行记录会一并清除`, '删除用例', { type: 'warning' })
  await rdmTestCaseDeleteApi(row.case_id); ElMessage.success('已删除'); await reload()
}

/* 计划 */
const planDialog = ref(false)
const planForm = reactive({ plan_id: null, planName: '', projectId: null, ownerId: null, daterange: null, status: 'RUNNING', remark: '' })
function openPlanDialog(row) {
  Object.assign(planForm, { plan_id: row?.plan_id || null, planName: row?.plan_name || '', projectId: row?.project_id || projectId.value || null,
    ownerId: row?.owner_id || (row ? null : currentUserId.value), daterange: row?.start_date && row?.end_date ? [row.start_date, row.end_date] : null,
    status: row?.status || 'RUNNING', remark: row?.remark || '' })
  planDialog.value = true
}
async function savePlan() {
  if (!planForm.planName || !planForm.projectId) return ElMessage.warning('请填写计划名称与所属项目')
  saving.value = true
  try {
    const payload = { planName: planForm.planName, projectId: planForm.projectId, ownerId: planForm.ownerId,
      startDate: planForm.daterange?.[0], endDate: planForm.daterange?.[1], status: planForm.status, remark: planForm.remark }
    if (planForm.plan_id) await rdmTestPlanUpdateApi(planForm.plan_id, payload)
    else await rdmTestPlanAddApi(payload)
    ElMessage.success('已保存'); planDialog.value = false; await loadPlans()
  } finally { saving.value = false }
}

/* 关联计划 */
const linkDialog = ref(false)
const linkPlanId = ref(null)
const linkCaseId = ref(null)
function openLink(row) { linkCaseId.value = row.case_id; linkPlanId.value = planId.value; linkDialog.value = true }
async function confirmLink() {
  if (!linkPlanId.value) return ElMessage.warning('请选择计划')
  await rdmTestPlanLinkApi(linkPlanId.value, { caseIds: [linkCaseId.value] })
  ElMessage.success('已加入计划'); linkDialog.value = false; await loadPlans()
}

/* 添加用例 */
const addCaseDialog = ref(false)
const pickedCases = ref([])
function openAddCase() { if (!planId.value) return ElMessage.warning('请先选择计划'); addCaseDialog.value = true }
function onCaseSelect(rows) { pickedCases.value = rows }
async function confirmAddCases() {
  if (!pickedCases.value.length) return ElMessage.warning('请勾选用例')
  await rdmTestPlanLinkApi(planId.value, { caseIds: pickedCases.value.map(c => c.case_id) })
  ElMessage.success('已添加'); addCaseDialog.value = false; await loadPlanCases()
}
async function removePlanCase(row) {
  await rdmTestPlanCaseRemoveApi(planId.value, row.case_id); ElMessage.success('已移出'); await loadPlanCases()
}

/* 执行 */
async function record(row, result) {
  await rdmTestExecuteApi(planId.value, { caseId: row.case_id, result })
  ElMessage.success(result === 'PASS' ? '已标记通过' : '已标记阻塞'); await loadPlanCases()
}
const failDialog = ref(false)
const failRow = ref(null)
const failActual = ref('')
const failCreateBug = ref(true)
function openFail(row) { failRow.value = row; failActual.value = row.actual || ''; failCreateBug.value = true; failDialog.value = true }
async function confirmFail() {
  const res = await rdmTestExecuteApi(planId.value, { caseId: failRow.value.case_id, result: 'FAIL', actual: failActual.value, createBug: failCreateBug.value })
  const bugId = res?.bugId || 0
  ElMessage.success(bugId ? `已记录失败并转为缺陷 BUG-${bugId}` : '已记录失败')
  failDialog.value = false; await Promise.all([loadPlanCases(), loadCases(), loadSummary()])
}

async function loadUsers() {
  const res = await workspaceUsersApi().catch(() => null)
  const rows = Array.isArray(res?.members) ? res.members : (Array.isArray(res) ? res : [])
  users.value = rows.map(item => ({
    id: Number(item.userId ?? item.user_id ?? item.id),
    name: item.userRealname ?? item.realName ?? item.userName ?? item.username,
    dept: item.deptName ?? item.dept_name ?? '未分配部门'
  })).filter(item => Number.isFinite(item.id) && item.name)
}

onMounted(async () => {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  await Promise.all([reload(), loadUsers()])
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.pager { display: flex; justify-content: flex-end; padding: 12px 2px 2px; }
.rdm-toolbar { display: flex; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; align-items: center; }
.card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 8px 12px 12px; }
/* ===== 与流程中心/研发看板同一套统计卡：入场滑升 + 常驻柔光漂移 + 光标跟随高光 ===== */
.metric-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 12px; }
@media (max-width: 992px) { .metric-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
.stat-card {
  position: relative;
  display: flex;
  align-items: center;
  gap: 14px;
  min-height: 112px;
  padding: 14px 16px;
  overflow: hidden;
  background: #fff;
  border: 1px solid #e8edf3;
  border-radius: 14px;
  box-shadow: 0 1px 2px rgba(16, 42, 83, .04);
  transition: border-color .2s, box-shadow .2s, transform .2s;
  animation: stat-rise .5s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i, 0) * 80ms);
}
.stat-card:hover { border-color: #c9dcf8; box-shadow: 0 8px 22px rgba(33, 56, 93, .08); transform: translateY(-2px); }
.stat-card.cases { --tone: #6366f1; }
.stat-card.plan { --tone: #06b6d4; }
.stat-card.pass { --tone: #10b981; }
.stat-card.fail { --tone: #f43f5e; }
@keyframes stat-rise {
  from { opacity: 0; translate: 0 14px; }
  to { opacity: 1; translate: 0 0; }
}
.stat-glow { position: absolute; inset: 0; border-radius: inherit; overflow: hidden; pointer-events: none; }
.stat-glow::before {
  content: '';
  position: absolute;
  left: -20%;
  top: -55%;
  width: 140%;
  height: 210%;
  background: radial-gradient(closest-side, color-mix(in srgb, var(--tone) 11%, transparent), transparent 72%);
  animation: glow-drift 7s ease-in-out infinite;
  animation-delay: calc(var(--i) * 900ms);
  will-change: transform, opacity;
}
@keyframes glow-drift {
  0% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
  30% { transform: translate3d(13%, -9%, 0) scale(1.2); opacity: 1; }
  62% { transform: translate3d(17%, 5%, 0) scale(1.05); opacity: .74; }
  100% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
}
.stat-glow::after {
  content: '';
  position: absolute;
  inset: 0;
  opacity: 0;
  background: radial-gradient(190px circle at var(--mx, 50%) var(--my, 50%), color-mix(in srgb, var(--tone) 16%, transparent), transparent 66%);
  transition: opacity .3s ease;
}
.stat-card:hover .stat-glow::after { opacity: 1; }
.info, .stat-viz { position: relative; z-index: 1; }
.stat-icon {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 46px;
  height: 46px;
  flex: 0 0 46px;
  border-radius: 8px;
  background: color-mix(in srgb, var(--tone) 13%, #fff);
  color: var(--tone);
  font-size: 22px;
}
.stat-viz { position: relative; display: grid; place-items: center; flex: 0 0 auto; margin-left: auto; padding-left: 8px; }
.info .num { color: #1d2b4d; font-size: 26px; font-weight: 700; line-height: 1.1; font-variant-numeric: tabular-nums; transition: color .24s ease; }
.info .title { margin-top: 6px; color: #71809a; font-size: 13px; }
.info .note { margin: 3px 0 0; font-size: 11px; color: #93a0b5; }
.stat-card:hover .info .num { color: var(--tone); }
@media (max-width: 768px) { .stat-viz { display: none; } }
@media (prefers-reduced-motion: reduce) {
  .stat-card { animation: none !important; }
  .stat-card, .info .num { transition: none !important; }
  .stat-glow::before { animation: none; transform: translate3d(-16%, 7%, 0); opacity: .85; }
}
.plan-meta { display: flex; gap: 20px; flex-wrap: wrap; color: #606266; font-size: 13px; margin-bottom: 12px; }
.opt-dept { float: right; color: #98a2b3; font-size: 12px; margin-left: 12px; }
:deep(.el-tabs__item) { font-size: 14px; }
</style>
