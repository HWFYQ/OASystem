<template>
  <div class="ledger-page">
    <!-- Hero -->
    <section class="ledger-hero">
      <div class="hero-copy">
        <p class="hero-kicker">OVERDUE LEDGER</p>
        <h1>逾期台账</h1>
        <p>逾期本身不是问题，没人处置才是。这里的每个数字都指向一件还没做的事。</p>
      </div>
      <div class="hero-actions">
        <span class="hero-hint"><i></i>{{ insight.noActionCnt ?? 0 }} 项未登记处置</span>
        <el-button :icon="Bell" @click="scan">扫描预警</el-button>
        <el-button type="primary" :icon="Download" @click="exportCsv">导出台账</el-button>
      </div>
    </section>

    <!-- 统计卡片：数值与比率全部来自后端 insight，右侧迷你图八种形态各不相同 -->
    <el-row :gutter="16" class="ledger-stats overdue-stats">
      <el-col v-for="(card, index) in cards" :key="card.key" :xs="24" :sm="12" :lg="6">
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

    <!-- 排行：最久逾期与部门加权，给台账一个「先看谁」的入口 -->
    <el-row :gutter="16" class="ledger-rank">
      <el-col :xs="24" :lg="12">
        <section class="panel">
          <div class="panel-caption">
            <div>
              <h2>挂得最久的五项</h2>
              <p>逾期天数 Top5，点进去直接处置</p>
            </div>
          </div>
          <div v-for="t in insight.topTasks || []" :key="t.task_id" class="rank-item" @click="openActions('TASK', t)">
            <span class="rank-name">
              <el-tag size="small" effect="light" :type="levelType(t.level)">{{ t.level }}</el-tag>
              {{ t.task_name }}
            </span>
            <span class="rank-bar"><i :style="{ width: taskBarWidth(t.overdue_days) }" /></span>
            <span class="rank-val">{{ t.overdue_days }} 天</span>
          </div>
          <el-empty v-if="!(insight.topTasks || []).length" description="没有逾期任务" :image-size="60" />
        </section>
      </el-col>
      <el-col :xs="24" :lg="12">
        <section class="panel">
          <div class="panel-caption">
            <div>
              <h2>部门加权天数</h2>
              <p>红档×3、橙档×2、黄档×1，避免一堆小逾期盖过一条红档</p>
            </div>
          </div>
          <div v-for="d in insight.deptRank || []" :key="d.dept_name" class="rank-item is-static">
            <span class="rank-name">{{ d.dept_name }}</span>
            <span class="rank-bar"><i :style="{ width: deptBarWidth(d.weighted_days) }" /></span>
            <span class="rank-val">{{ d.weighted_days }} · {{ d.cnt }} 项</span>
          </div>
          <el-empty v-if="!(insight.deptRank || []).length" description="暂无数据" :image-size="60" />
        </section>
      </el-col>
    </el-row>

    <!-- 明细 -->
    <section class="list-card">
      <div class="tbl-head">
        <span class="tbl-title">{{ TAB_TITLE[tab] }}</span>
        <span class="tbl-icons">
          <el-button :icon="Refresh" circle size="small" @click="load" />
        </span>
      </div>

      <div class="status-tabs is-inner">
        <span class="stab" :class="{ active: tab === 'task' }" @click="switchTab('task')">
          任务逾期<em v-if="insight.taskCnt" class="stab-num">{{ insight.taskCnt }}</em>
        </span>
        <span class="stab" :class="{ active: tab === 'project' }" @click="switchTab('project')">
          项目逾期<em v-if="insight.projCnt" class="stab-num">{{ insight.projCnt }}</em>
        </span>
        <span class="stab" :class="{ active: tab === 'alert' }" @click="switchTab('alert')">预警</span>
      </div>

      <!-- 筛选：数据一多就得能收窄，不然台账没人看 -->
      <div class="filter-row">
        <el-select v-model="filter.projectId" placeholder="全部项目" clearable style="width: 180px">
          <el-option v-for="p in projectOptions" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
        </el-select>
        <el-select v-model="filter.level" placeholder="全部档位" clearable style="width: 130px">
          <el-option label="红档" value="红" />
          <el-option label="橙档" value="橙" />
          <el-option label="黄档" value="黄" />
        </el-select>
        <el-input v-model="filter.keyword" placeholder="任务 / 负责人" clearable style="width: 180px" />
        <template v-if="tab === 'alert'">
          <el-select v-model="alertStatus" placeholder="预警状态" clearable style="width: 140px" @change="load">
            <el-option label="未处理" value="FIRING" />
            <el-option label="已认领" value="ACK" />
          </el-select>
          <el-button :disabled="!multipleSelection.length" size="small" type="primary" plain @click="ackBatch">
            批量认领{{ multipleSelection.length ? `（${multipleSelection.length}）` : '' }}
          </el-button>
        </template>
        <el-button size="small" @click="resetFilter">重置</el-button>
        <span class="text-mute">共 {{ currentRows.length }} 条</span>
      </div>

      <!-- 任务逾期 -->
      <el-table v-if="tab === 'task'" :data="pagedTasks" v-loading="loading" border :header-cell-style="HEADER">
        <el-table-column prop="task_name" label="任务" min-width="200" show-overflow-tooltip />
        <el-table-column label="项目" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="gotoProject(row.project_id)">{{ row.project_name }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="负责人" width="100">
          <template #default="{ row }">{{ row.owner_name || '—' }}</template>
        </el-table-column>
        <el-table-column prop="plan_end" label="计划完成" width="110" />
        <el-table-column label="逾期" width="90" align="right">
          <template #default="{ row }"><span class="num-danger">{{ row.overdue_days }} 天</span></template>
        </el-table-column>
        <el-table-column label="档位" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="light" :type="levelType(row.level)">{{ row.level }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="进度" width="90" align="right">
          <template #default="{ row }">{{ Math.round(row.progress || 0) }}%</template>
        </el-table-column>
        <!-- 改期次数比逾期天数更能说明问题：一次是调度，三次就是估时能力问题 -->
        <el-table-column label="改期" width="90" align="center">
          <template #default="{ row }">
            <el-link v-if="row.reschedule_cnt > 0" type="warning" :underline="false" @click="openLog(row)">
              {{ row.reschedule_cnt }} 次
            </el-link>
            <span v-else class="text-mute">—</span>
          </template>
        </el-table-column>
        <el-table-column label="处置" width="100" align="center">
          <template #default="{ row }">
            <el-link :type="row.open_action_cnt > 0 ? 'success' : (row.last_action_at ? 'info' : 'danger')"
                     :underline="false" @click="openActions('TASK', row)">
              {{ row.open_action_cnt > 0 ? '处置中' : (row.last_action_at ? '已处置' : '未处置') }}
            </el-link>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openActionForm('TASK', row)">处置</el-button>
            <el-button link type="primary" size="small" @click="openReschedule(row)">改期</el-button>
            <el-button link type="info" size="small" @click="gotoAssessment(row)">考核</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="当前筛选下没有逾期任务" :image-size="80" />
        </template>
      </el-table>

      <!-- 项目逾期：按基线判，改期洗不掉 -->
      <el-table v-else-if="tab === 'project'" :data="pagedProjects" v-loading="loading" border :header-cell-style="HEADER">
        <el-table-column label="项目" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="gotoProject(row.project_id)">{{ row.project_name }}</el-link>
          </template>
        </el-table-column>
        <el-table-column label="项目经理" width="110">
          <template #default="{ row }">{{ row.manager_name || '—' }}</template>
        </el-table-column>
        <el-table-column label="基线承诺" width="110">
          <template #default="{ row }">{{ row.baseline_end || row.current_end }}</template>
        </el-table-column>
        <el-table-column label="当前计划" width="110">
          <template #default="{ row }">
            <span :class="{ 'num-changed': row.plan_changed }">{{ row.current_end }}</span>
          </template>
        </el-table-column>
        <el-table-column label="逾期" width="90" align="right">
          <template #default="{ row }"><span class="num-danger">{{ row.overdue_days }} 天</span></template>
        </el-table-column>
        <el-table-column label="档位" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="light" :type="levelType(row.level)">{{ row.level }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="计划变更" width="100" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.plan_changed" size="small" type="warning" effect="light">已改期</el-tag>
            <span v-else class="text-mute">—</span>
          </template>
        </el-table-column>
        <el-table-column label="处置" width="100" align="center">
          <template #default="{ row }">
            <el-link :type="row.open_action_cnt > 0 ? 'success' : (row.last_action_at ? 'info' : 'danger')"
                     :underline="false" @click="openActions('PROJECT', row)">
              {{ row.open_action_cnt > 0 ? '处置中' : (row.last_action_at ? '已处置' : '未处置') }}
            </el-link>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openActionForm('PROJECT', row)">处置</el-button>
            <el-button link type="primary" size="small" @click="gotoDelay(row)">延期申请</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="当前筛选下没有逾期项目" :image-size="80" />
        </template>
      </el-table>

      <!-- 预警 -->
      <el-table v-else ref="alertTableRef" :data="pagedAlerts" v-loading="loading" border :header-cell-style="HEADER"
                @selection-change="multipleSelection = $event">
        <el-table-column type="selection" width="46" />
        <el-table-column prop="project_name" label="项目" min-width="160" show-overflow-tooltip />
        <el-table-column label="级别" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="light" :type="alertType(row.level)">{{ alertLabel(row.level) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip />
        <el-table-column prop="content" label="内容" min-width="240" show-overflow-tooltip />
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="light" :type="row.status === 'ACK' ? 'info' : 'danger'">
              {{ row.status === 'ACK' ? '已认领' : '未处理' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="fire_at" label="触发时间" width="160" />
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status !== 'ACK'" link type="primary" size="small" @click="ackOne(row)">认领</el-button>
            <span v-else class="text-mute">—</span>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="还没有预警，点右上角扫描一次" :image-size="80" />
        </template>
      </el-table>

      <!-- 分页：与任务管理同一套，切页签或改筛选都回到第一页 -->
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

    <!-- 处置登记：分级只是「该谁管」的约定，真正要留的是「谁用什么方案处置了」 -->
    <el-dialog v-model="actionDlg" :title="`登记处置 · ${actionTarget?.name || ''}`" width="520px">
      <el-form label-width="96px">
        <el-form-item label="当前档位">
          <el-tag size="small" effect="light" :type="levelType(actionTarget?.level)">{{ actionTarget?.level }}</el-tag>
          <span class="text-mute" style="margin-left: 8px">逾期 {{ actionTarget?.overdue_days }} 天</span>
        </el-form-item>
        <el-form-item label="处置方案" required>
          <el-select v-model="actionForm.actionType" placeholder="选择方案" style="width: 100%">
            <el-option v-for="o in ACTION_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="方案说明" required>
          <el-input v-model="actionForm.plan" type="textarea" :rows="3"
                    placeholder="例如：从测试组借调 1 人，优先保证扫码登录接口本周联调完成" />
        </el-form-item>
        <el-form-item label="预计解决">
          <el-date-picker v-model="actionForm.expectDate" type="date" value-format="YYYY-MM-DD"
                          placeholder="选填" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="actionDlg = false">取消</el-button>
        <el-button type="primary" @click="submitAction">确定</el-button>
      </template>
    </el-dialog>

    <!-- 处置记录 -->
    <el-drawer v-model="actionDrawer" size="880px" :title="`处置记录 · ${actionTarget?.name || ''}`">
      <div class="drawer-bar">
        <el-button type="primary" size="small" :icon="Flag" @click="openActionForm(actionBizType, actionTarget)">登记新处置</el-button>
        <span class="text-mute">处置不是一次性动作，措施无效就再登记一条</span>
      </div>
      <el-table :data="actionList" border size="small" :header-cell-style="HEADER">
        <el-table-column prop="level" label="档位" width="70" align="center" />
        <el-table-column label="逾期" width="80" align="right">
          <template #default="{ row }">{{ row.overdue_days }} 天</template>
        </el-table-column>
        <el-table-column label="方案" width="100">
          <template #default="{ row }">{{ actionLabel(row.action_type) }}</template>
        </el-table-column>
        <el-table-column prop="plan" label="说明" min-width="200" show-overflow-tooltip />
        <el-table-column label="预计解决" width="110">
          <template #default="{ row }">{{ row.expect_date || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.status === 'OPEN'" size="small" type="warning" effect="light">进行中</el-tag>
            <el-tooltip v-else :content="row.resolve_note || '已关闭'" placement="top">
              <el-tag size="small" type="success" effect="light">已关闭</el-tag>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="登记" width="150">
          <template #default="{ row }">
            <div>{{ row.create_by_name || '—' }}</div>
            <div class="text-mute">{{ (row.create_time || '').slice(0, 16) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'OPEN'" link type="primary" size="small" @click="resolveAction(row)">关闭</el-button>
            <span v-else class="text-mute">—</span>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="还没有登记过处置" :image-size="70" />
        </template>
      </el-table>
    </el-drawer>

    <!-- 改期：项目经理直接确认，但必须写原因 -->
    <el-dialog v-model="rsDlg" title="任务改期" width="480px">
      <el-form label-width="96px">
        <el-form-item label="任务">{{ rsRow?.task_name }}</el-form-item>
        <el-form-item label="原计划">{{ rsRow?.plan_end || '未设置' }}</el-form-item>
        <el-form-item label="新计划完成" required>
          <el-date-picker v-model="rsForm.planEnd" type="date" value-format="YYYY-MM-DD"
                          placeholder="选择日期" style="width: 100%" />
        </el-form-item>
        <el-form-item label="改期原因" required>
          <el-input v-model="rsForm.reason" type="textarea" :rows="3" placeholder="例如：等待第三方接口联调环境" />
        </el-form-item>
        <!-- 改期的当下原因说得最清楚，顺手认定根因，避免事后凭记忆补填 -->
        <el-form-item label="根因">
          <el-select v-model="rsForm.cause" clearable style="width: 100%"
                     placeholder="选填，将作为逾期根因认定的初始依据">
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
      </el-form>
      <template #footer>
        <el-button @click="rsDlg = false">取消</el-button>
        <el-button type="primary" @click="submitReschedule">确认改期</el-button>
      </template>
    </el-dialog>

    <!-- 改期留痕 -->
    <el-drawer v-model="logDrawer" size="520px" :title="`改期记录 · ${logRow?.task_name || ''}`">
      <el-timeline v-if="logs.length">
        <el-timeline-item v-for="l in logs" :key="l.log_id" :timestamp="l.create_time" placement="top">
          <div>{{ l.content }}</div>
          <div class="text-mute">{{ l.operator_name || '系统' }}</div>
        </el-timeline-item>
      </el-timeline>
      <el-empty v-else description="这个任务还没有改过期" :image-size="60" />
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Refresh, Bell, Flag, Download, Timer, WarningFilled, Sunny, MostlyCloudy,
  Files, SuccessFilled, Histogram
} from '@element-plus/icons-vue'
import {
  rdmOverdueLedgerApi, rdmOverdueInsightApi, rdmTaskRescheduleApi, rdmTaskRescheduleLogApi,
  rdmOverdueScanApi, rdmOverdueAlertsApi, rdmOverdueAckApi,
  rdmOverdueActionAddApi, rdmOverdueActionsApi, rdmOverdueResolveApi
} from '@/api/rdm'
import CountUpValue from '@/components/CountUpValue.vue'
import MiniTrendLine from '@/views/process/components/MiniTrendLine.vue'
import MiniRadialRings from '@/views/process/components/MiniRadialRings.vue'
import MiniGaugeMeter from '@/views/process/components/MiniGaugeMeter.vue'
import MiniRunnerTrack from './components/MiniRunnerTrack.vue'
import MiniRiseArc from './components/MiniRiseArc.vue'
import MiniRippleSplit from './components/MiniRippleSplit.vue'
import MiniHexComb from './components/MiniHexComb.vue'
import MiniCoverageTicks from '@/views/attendance/components/MiniCoverageTicks.vue'

const router = useRouter()

/* 表头统一走系统台账样式，深色主题下由全局样式接管 */
const HEADER = { background: '#f7f8fa', color: '#333', fontWeight: 600 }
const TAB_TITLE = { task: '任务逾期明细', project: '项目逾期明细', alert: '预警记录' }

const tab = ref('task')
const loading = ref(false)
const tasks = ref([])
const projects = ref([])
const alerts = ref([])
const alertStatus = ref('')
const insight = ref({})
const multipleSelection = ref([])
const alertTableRef = ref(null)

const filter = reactive({ projectId: '', level: '', keyword: '' })

/* 分级处置留痕 */
const actionDlg = ref(false)
const actionDrawer = ref(false)
const actionBizType = ref('TASK')
const actionTarget = ref(null)
const actionList = ref([])
const actionForm = ref({ actionType: '', plan: '', expectDate: '' })

const ACTION_OPTIONS = [
  { value: 'PROCESS', label: '追赶（加资源 / 调优先级）' },
  { value: 'WAIVE', label: '改期（调整计划）' },
  { value: 'CUT_SCOPE', label: '砍范围（保核心先上线）' },
  { value: 'SUSPEND', label: '挂起（暂停投入）' },
  { value: 'TERMINATE', label: '终止（止损）' }
]
const ACTION_TEXT = { PROCESS: '追赶', WAIVE: '改期', CUT_SCOPE: '砍范围', SUSPEND: '挂起', TERMINATE: '终止' }

/* 改期 */
const rsDlg = ref(false)
const rsRow = ref(null)
const rsForm = ref({ planEnd: '', reason: '', cause: '' })

/* 改期留痕 */
const logDrawer = ref(false)
const logRow = ref(null)
const logs = ref([])

/* ==================== 数据与衍生 ==================== */

async function load () {
  loading.value = true
  try {
    insight.value = (await rdmOverdueInsightApi().catch(() => ({}))) || {}
    if (tab.value === 'alert') {
      alerts.value = (await rdmOverdueAlertsApi(alertStatus.value).catch(() => [])) || []
      return
    }
    const d = await rdmOverdueLedgerApi(null).catch(() => null)
    tasks.value = d?.tasks || []
    projects.value = d?.projects || []
  } finally {
    loading.value = false
  }
}

const projectOptions = computed(() => {
  const seen = new Map()
  for (const r of [...tasks.value, ...projects.value]) {
    if (r.project_id && !seen.has(r.project_id)) {
      seen.set(r.project_id, { project_id: r.project_id, project_name: r.project_name })
    }
  }
  return [...seen.values()]
})

/** 筛选只在展示层收窄，档位与天数一律取后端算好的值 */
function matchRow (row) {
  if (filter.projectId && row.project_id !== filter.projectId) return false
  if (filter.level && row.level !== filter.level) return false
  if (filter.keyword) {
    const kw = filter.keyword.toLowerCase()
    const text = `${row.task_name || row.project_name || ''}${row.owner_name || ''}${row.manager_name || ''}`.toLowerCase()
    if (!text.includes(kw)) return false
  }
  return true
}

const filteredTasks = computed(() => tasks.value.filter(matchRow))
const filteredProjects = computed(() => projects.value.filter(matchRow))
const currentRows = computed(() =>
  tab.value === 'task' ? filteredTasks.value : tab.value === 'project' ? filteredProjects.value : alerts.value)

/* 分页：数据本来就整批在前端，切片即可，不必为翻页再打一次接口。
   但页码要跟着筛选取舍——改了筛选还停在第三页，常常就翻到一张空表。 */
const page = ref(1)
const size = ref(20)

function slicePage (rows) {
  const start = (page.value - 1) * size.value
  return rows.slice(start, start + size.value)
}

const pagedTasks = computed(() => slicePage(filteredTasks.value))
const pagedProjects = computed(() => slicePage(filteredProjects.value))
const pagedAlerts = computed(() => slicePage(alerts.value))

/* 筛选项、页签、每页条数有变，一律回到第一页 */
watch(
  [tab, alertStatus, () => filter.projectId, () => filter.level, () => filter.keyword, size],
  () => { page.value = 1 }
)

/* 数据变少后页码可能越界（比如刷新后只剩 1 页），收紧到最后一页 */
watch(() => currentRows.value.length, () => {
  const max = Math.max(1, Math.ceil(currentRows.value.length / size.value))
  if (page.value > max) page.value = max
})

/**
 * 八张卡：数值来自 insight，迷你图八种形态各不相同。
 * 每张卡的颜色由前面的语义 class 决定，光晕跟着这个颜色走。
 */
const cards = computed(() => {
  const s = insight.value
  const total = Number(s.taskCnt) || 0
  const handled = Number(s.handledCnt) || 0
  return [
    {
      key: 'task', tone: 'is-total', icon: Timer, title: '逾期任务', value: total, unit: ' 项',
      viz: { comp: MiniTrendLine, props: { values: s.overdueTrend || [], color: '#2878f0' } }
    },
    {
      key: 'red', tone: 'is-red', icon: WarningFilled, title: '红档 · 超过 14 天', value: Number(s.redCnt) || 0,
      viz: { comp: MiniRadialRings, props: { done: Number(s.redCnt) || 0, pending: Math.max(0, total - (Number(s.redCnt) || 0)), color: '#e34d59', pendingColor: '#f2c037' } }
    },
    {
      key: 'orange', tone: 'is-orange', icon: MostlyCloudy, title: '橙档 · 4~14 天', value: Number(s.orangeCnt) || 0,
      viz: { comp: MiniHexComb, props: { active: (Number(s.orangeCnt) || 0) > 0, color: '#e8681a' } }
    },
    {
      key: 'yellow', tone: 'is-yellow', icon: Sunny, title: '黄档 · 3 天内', value: Number(s.yellowCnt) || 0,
      viz: { comp: MiniRunnerTrack, props: { ratio: total ? (Number(s.yellowCnt) || 0) / total : 0, color: '#c9a227' } }
    },
    {
      key: 'project', tone: 'is-project', icon: Files, title: '项目逾期', value: Number(s.projCnt) || 0, unit: ' 个',
      viz: { comp: MiniRiseArc, props: { ratio: total ? (Number(s.projCnt) || 0) / total : 0, color: '#7465d6' } }
    },
    {
      key: 'rate', tone: 'is-action', icon: SuccessFilled, title: '处置覆盖率', value: Math.round((Number(s.actionRate) || 0) * 100), unit: '%',
      viz: { comp: MiniGaugeMeter, props: { value: handled, peak: Math.max(total, 1), color: '#21a881' } }
    },
    {
      key: 'noAction', tone: 'is-warn', icon: Flag, title: '未登记处置', value: Number(s.noActionCnt) || 0, unit: ' 项',
      viz: { comp: MiniRippleSplit, props: { active: (Number(s.noActionCnt) || 0) > 0, color: '#f56c6c' } }
    },
    {
      key: 'avg', tone: 'is-avg', icon: Histogram, title: '平均逾期', value: Number(s.avgDays) || 0, unit: ' 天', decimals: 1,
      viz: { comp: MiniCoverageTicks, props: { ratio: (Number(s.avgDays) || 0) / Math.max(Number(s.maxDays) || 1, 1), color: '#0e8f9e' } }
    }
  ]
})

/* 两个面板的度量不同：天数与加权天数不能共用一个量程，否则一边全是满格 */
function taskBarWidth (days) {
  const max = Math.max(1, ...(insight.value.topTasks || []).map(t => Number(t.overdue_days) || 0))
  return `${Math.min(100, Math.round((Number(days) || 0) / max * 100))}%`
}
function deptBarWidth (value) {
  const max = Math.max(1, ...(insight.value.deptRank || []).map(d => Number(d.weighted_days) || 0))
  return `${Math.min(100, Math.round((Number(value) || 0) / max * 100))}%`
}

function levelType (lv) {
  return lv === '红' ? 'danger' : lv === '橙' ? 'warning' : 'info'
}

function alertType (lv) {
  return lv === 'CRITICAL' ? 'danger' : lv === 'MAJOR' ? 'warning' : 'info'
}

function alertLabel (lv) {
  return lv === 'CRITICAL' ? '严重' : lv === 'MAJOR' ? '重要' : '提示'
}

/* ==================== 页面跳转：台账要能连到别的模块 ==================== */

function gotoProject (projectId) {
  if (projectId) router.push({ path: '/rdm/project-detail', query: { id: projectId } })
}

/** 处置完要看这个人整体情况，直接带着项目跳过去，不用再找一遍 */
function gotoAssessment (row) {
  router.push({ path: '/rdm/perf-ledger', query: { ownerId: row.owner_id || '', projectId: row.project_id || '' } })
}

function gotoDelay (row) {
  gotoProject(row.project_id)
}

function switchTab (v) {
  tab.value = v
  load()
}

function resetFilter () {
  filter.projectId = ''
  filter.level = ''
  filter.keyword = ''
}

/* 卡片跟随光标的高光，与流程中心同一套交互 */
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

/** 导出当前视图：台账经常要发给不作为的领导看 */
function exportCsv () {
  const rows = currentRows.value
  if (!rows.length) return ElMessage.warning('当前没有可导出的数据')
  const cols = tab.value === 'task'
    ? [['任务', 'task_name'], ['项目', 'project_name'], ['负责人', 'owner_name'], ['计划完成', 'plan_end'],
       ['逾期天数', 'overdue_days'], ['档位', 'level'], ['进度', 'progress'], ['改期次数', 'reschedule_cnt']]
    : tab.value === 'project'
      ? [['项目', 'project_name'], ['项目经理', 'manager_name'], ['基线承诺', 'baseline_end'],
         ['当前计划', 'current_end'], ['逾期天数', 'overdue_days'], ['档位', 'level']]
      : [['项目', 'project_name'], ['级别', 'level'], ['标题', 'title'], ['内容', 'content'], ['触发时间', 'fire_at']]
  const head = cols.map(c => c[0]).join(',')
  const body = rows.map(r => cols.map(([, k]) => JSON.stringify(r[k] ?? '')).join(',')).join('\n')
  const blob = new Blob(['\ufeff' + head + '\n' + body], { type: 'text/csv;charset=utf-8' })
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = `逾期台账_${TAB_TITLE[tab.value]}.csv`
  link.click()
  URL.revokeObjectURL(link.href)
}

/* ==================== 分级处置 ==================== */

function actionLabel (code) {
  return ACTION_TEXT[code] || code
}

function openActionForm (bizType, row) {
  if (!row) return
  actionBizType.value = bizType
  actionTarget.value = { ...row, name: bizType === 'TASK' ? row.task_name : row.project_name }
  actionForm.value = { actionType: '', plan: '', expectDate: '' }
  actionDlg.value = true
}

async function openActions (bizType, row) {
  actionBizType.value = bizType
  actionTarget.value = { ...row, name: bizType === 'TASK' ? row.task_name : row.project_name }
  const bizId = bizType === 'TASK' ? row.task_id : row.project_id
  actionList.value = (await rdmOverdueActionsApi(bizType, bizId).catch(() => [])) || []
  actionDrawer.value = true
}

async function submitAction () {
  if (!actionForm.value.actionType) return ElMessage.warning('请选择处置方案')
  if (!actionForm.value.plan?.trim()) return ElMessage.warning('请写清处置方案')
  const bizId = actionBizType.value === 'TASK' ? actionTarget.value.task_id : actionTarget.value.project_id
  try {
    await rdmOverdueActionAddApi({
      bizType: actionBizType.value,
      bizId,
      actionType: actionForm.value.actionType,
      plan: actionForm.value.plan.trim(),
      expectDate: actionForm.value.expectDate || null
    })
    ElMessage.success('已登记处置')
    actionDlg.value = false
    await load()
    /* 抽屉开着就顺手刷新，不用关掉重开 */
    if (actionDrawer.value) {
      actionList.value = (await rdmOverdueActionsApi(actionBizType.value, bizId).catch(() => [])) || []
    }
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  }
}

async function resolveAction (row) {
  let note = ''
  try {
    const res = await ElMessageBox.prompt('关闭原因（选填，例如：接口已联调通过）', '关闭处置', {
      inputPlaceholder: '选填'
    })
    note = res.value
  } catch {
    return /* 用户取消 */
  }
  const bizId = actionBizType.value === 'TASK' ? actionTarget.value.task_id : actionTarget.value.project_id
  try {
    await rdmOverdueResolveApi(row.action_id, { note: note || null })
    ElMessage.success('已关闭')
    actionList.value = (await rdmOverdueActionsApi(actionBizType.value, bizId).catch(() => [])) || []
    load()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '关闭失败')
  }
}

function openReschedule (row) {
  rsRow.value = row
  /* 认定过根因的带出来，不用重新认一遍 */
  rsForm.value = { planEnd: '', reason: '', cause: row.root_cause || '' }
  rsDlg.value = true
}

async function submitReschedule () {
  if (!rsForm.value.planEnd) return ElMessage.warning('请选择新的计划完成日期')
  if (!rsForm.value.reason?.trim()) return ElMessage.warning('请填写改期原因')
  try {
    await rdmTaskRescheduleApi(rsRow.value.task_id, {
      planEnd: rsForm.value.planEnd,
      reason: rsForm.value.reason.trim(),
      cause: rsForm.value.cause || null
    })
    ElMessage.success('已改期并留痕')
    rsDlg.value = false
    load()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '改期失败')
  }
}

async function openLog (row) {
  logRow.value = row
  logs.value = (await rdmTaskRescheduleLogApi(row.task_id).catch(() => [])) || []
  logDrawer.value = true
}

async function scan () {
  try {
    const r = await rdmOverdueScanApi()
    ElMessage.success(`扫描完成，新增/更新 ${r?.affected ?? 0} 条预警`)
    load()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '扫描失败')
  }
}

async function ackOne (row) {
  try {
    await rdmOverdueAckApi(row.alert_id)
    ElMessage.success('已认领')
    load()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '认领失败')
  }
}

/** 批量认领：预警多的时候一条条点没人愿意用，但认领不等于消除 */
async function ackBatch () {
  const rows = multipleSelection.value.filter(r => r.status !== 'ACK')
  if (!rows.length) return ElMessage.warning('请先勾选未处理的预警')
  try {
    await Promise.all(rows.map(r => rdmOverdueAckApi(r.alert_id)))
    ElMessage.success(`已认领 ${rows.length} 条`)
    multipleSelection.value = []
    load()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '批量认领失败')
  }
}

onMounted(load)
</script>

<style scoped lang="scss">
.ledger-page { max-width: 1680px; margin: 0 auto; padding: 0 0 16px; }

/* ---- Hero：与流程中心同一套版式 ---- */
.ledger-hero {
  display: flex; align-items: center; justify-content: space-between; gap: 24px;
  min-height: 126px; margin-bottom: 16px; padding: 26px 28px;
  background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 10px;
  box-shadow: 0 5px 18px rgba(33, 56, 93, .035);
}
.hero-copy {
  min-width: 0;
  h1 { margin: 4px 0 8px; color: #1d2b4d; font-size: 24px; font-weight: 700; line-height: 1.2; }
  p { margin: 0; color: var(--oa-muted, #8796ad); font-size: 14px; }
}
.hero-kicker { color: var(--oa-primary, #2878f0); font-size: 12px; font-weight: 700; }
.hero-actions { display: flex; align-items: center; gap: 12px; flex-shrink: 0; }
.hero-hint { display: inline-flex; align-items: center; gap: 8px; color: #61718b; font-size: 13px; white-space: nowrap; }
.hero-hint i { display: inline-block; width: 8px; height: 8px; border-radius: 50%; background: #f56c6c; }

.ledger-stats { margin-bottom: 16px; }

/* ---- 统计卡：柔光漂移 + 光标追随，与流程中心一致 ---- */
.stat-card {
  position: relative; display: flex; align-items: center; gap: 14px;
  min-height: 118px; margin-bottom: 16px; padding: 18px 20px; overflow: hidden;
  background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 10px;
  box-shadow: 0 5px 18px rgba(33, 56, 93, .035);
  transition: border-color .2s, box-shadow .2s, transform .2s;
  animation: stat-rise .5s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i, 0) * 80ms);
  &:hover { border-color: #c9dcf8; box-shadow: 0 8px 22px rgba(33, 56, 93, .08); transform: translateY(-2px); }
  /* 每张卡一个色调，柔光和图标底色都从这儿取 */
  &.is-total { --tone: #2878f0; }
  &.is-red { --tone: #e34d59; }
  &.is-orange { --tone: #e8681a; }
  &.is-yellow { --tone: #c9a227; }
  &.is-project { --tone: #7465d6; }
  &.is-action { --tone: #21a881; }
  &.is-warn { --tone: #f56c6c; }
  &.is-avg { --tone: #0e8f9e; }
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

/* ---- 排行面板 ---- */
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
/* 两栏排行榜之间的竖向分隔线：画在栏间 gutter 正中，上下留空隙
   （与统计带、首页分栏竖线同一套语言）；右栏内容左移量见 index.scss 的
   .ledger-rank 规则（全局去卡片规则清了 .panel 的 padding，需在那边覆盖） */
.ledger-rank > .el-col + .el-col { position: relative; }
.ledger-rank > .el-col + .el-col::before {
  content: ''; position: absolute; left: 0; top: 4px; bottom: 14px; width: 1px;
  background: var(--oa-border, #ebeef5); pointer-events: none;
}
.rank-item {
  display: flex; align-items: center; gap: 10px; padding: 7px 0; border-bottom: 1px dashed #eef1f6;
  cursor: pointer; font-size: 13px; color: #52627d;
  &:last-child { border-bottom: none; }
  &.is-static { cursor: default; }
}
.rank-name { flex: 0 0 210px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #303133; }
.rank-bar { flex: 1; height: 8px; border-radius: 5px; background: #f0f3f8; overflow: hidden; }
.rank-bar i {
  display: block; height: 100%; border-radius: 5px;
  background: linear-gradient(90deg, color-mix(in srgb, #2878f0 55%, transparent), #f56c6c);
  animation: rank-grow .8s cubic-bezier(.22, .68, .36, 1) both;
}
@keyframes rank-grow { from { width: 0 !important; } }
.rank-val { flex: 0 0 auto; font-weight: 600; color: #f56c6c; font-variant-numeric: tabular-nums; }

/* ---- 明细区 ---- */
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
.stab-num {
  display: inline-block; min-width: 18px; height: 18px; line-height: 18px; padding: 0 5px;
  margin-left: 6px; border-radius: 5px; background: #f0f2f5;
  font-size: 12px; font-style: normal; text-align: center; color: #606266;
}
.stab.active .stab-num { background: var(--el-color-primary-light-9); color: var(--el-color-primary); }

.filter-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
/* 分页器与表格右对齐，不额外加底色，跟任务管理页保持一致 */
.pager { display: flex; justify-content: flex-end; padding: 12px 2px 2px; }
.text-mute { color: #909399; font-size: 13px; }
.num-danger { font-weight: 600; color: #f56c6c; font-variant-numeric: tabular-nums; }
.num-changed { font-weight: 600; color: #e6a23c; }
.drawer-bar { display: flex; align-items: center; gap: 12px; margin-bottom: 12px; }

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
