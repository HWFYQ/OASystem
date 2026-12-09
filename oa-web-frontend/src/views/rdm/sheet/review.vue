<template>
  <div class="review-page">
    <div class="bar">
      <el-select v-model="projectId" size="small" style="width: 260px" placeholder="选择项目" @change="loadAll">
        <el-option v-for="p in projects" :key="p.projectId" :label="p.projectName" :value="p.projectId" />
      </el-select>
      <el-radio-group v-model="reviewMode" size="small">
        <el-radio-button value="AI">AI 版</el-radio-button>
        <el-radio-button value="RULE">规则版</el-radio-button>
      </el-radio-group>
      <el-tag v-if="reviewMode === 'RULE'" size="small" type="info">规则版 · 不消耗 AI 额度</el-tag>
      <el-tag v-else size="small" type="success">AI 版 · 消耗额度，不可用时自动降级</el-tag>
      <el-button size="small" type="primary" :loading="reviewing" @click="runReview">开始体检</el-button>
      <el-button size="small" :icon="Refresh" @click="loadAll">刷新</el-button>
      <span class="muted" v-if="dashboard.lastReview">
        上次体检：{{ dashboard.lastReview.create_time }} · {{ dashboard.lastReview.score }} 分（{{ dashboard.lastReview.grade }}）
      </span>
    </div>

    <el-tabs v-model="tab">
      <!-- ---------- 体检报告 ---------- -->
      <el-tab-pane label="体检报告" name="report">
        <div v-if="!report" class="empty">
          <el-empty description="还没有体检记录，点「开始体检」生成一份" />
        </div>
        <template v-else>
          <div class="score-card">
            <div class="score" :class="'g-' + report.grade">
              <span class="num">{{ report.score }}</span>
              <span class="unit">分 · {{ report.grade }}</span>
            </div>
            <div class="score-meta">
              <div class="summary">{{ report.summary }}</div>
              <div class="counts">
                <span class="cnt danger">阻塞 {{ report.blockerCount }}</span>
                <span class="cnt warning">严重 {{ report.majorCount }}</span>
                <span class="cnt info">提示 {{ report.minorCount }}</span>
                <span class="muted">报告 #{{ report.reportId }} · {{ report.mode === 'RULE' ? '规则版' : 'AI 版' }}</span>
              </div>
            </div>
            <div class="score-op">
              <el-button size="small" :icon="Download" :loading="exporting" @click="exportReport">
                导出 Excel
              </el-button>
            </div>
          </div>

          <!-- AI 诊断：只给判断与建议，不参与评分 -->
          <div v-if="aiBlock" class="ai-card">
            <div class="ai-head">
              <el-tag size="small" type="success">AI 诊断</el-tag>
              <span class="ai-summary">{{ aiBlock.summary }}</span>
              <span class="muted">{{ aiBlock.model }} · {{ aiBlock.cached ? '命中缓存' : '本次生成' }}</span>
              <div class="ai-head-actions">
                <el-button size="small" text :icon="Refresh" @click="refreshReport">刷新状态</el-button>
                <template v-if="canTodo">
                  <el-tag v-if="pendingTodoCount === 0" size="small" type="info">建议与风险已全部转成待办</el-tag>
                  <el-button v-else size="small" type="primary" :icon="Tickets" @click="openTodoDialog()">
                    全部转待办（{{ pendingTodoCount }}）
                  </el-button>
                </template>
              </div>
            </div>
            <div class="ai-note">
              AI 只提供根因判断与行动建议，不参与评分（评分只由确定性规则计算，同一份计划分数恒定）。
            </div>

            <el-alert v-if="aiTruncated" type="warning" :closable="false" show-icon class="ai-alert"
                      title="计划规模超出 AI 输入上限：模型只看到前 40 条未完成任务，没提到的部分不代表没问题" />

            <!-- 整改落地：待办状态是实时的，没有写进报告（报告是历史快照，分数不该被后来的进度改写） -->
            <div v-if="todoProgress.turned" class="ai-progress">
              <span class="ai-progress-label">整改落地</span>
              <el-progress :percentage="todoProgress.rate ?? 0" :stroke-width="8" :show-text="false"
                           :status="todoProgress.rate === 100 ? 'success' : ''" class="ai-progress-bar" />
              <span class="ai-progress-text">
                已转 {{ todoProgress.turned }} / {{ suggestTotal }} 条 · 已完成 {{ todoProgress.done }}
                <template v-if="todoProgress.doing"> · 进行中 {{ todoProgress.doing }}</template>
                <template v-if="todoProgress.overdue"> · 逾期 {{ todoProgress.overdue }}</template>
                <template v-if="todoProgress.cancelled"> · 已取消 {{ todoProgress.cancelled }}</template>
                <template v-if="todoProgress.missing"> · 待办已删 {{ todoProgress.missing }}</template>
                <b v-if="todoProgress.rate !== null">（{{ todoProgress.rate }}%）</b>
                <span v-else class="muted">（暂无可算基数）</span>
              </span>
              <!-- 完成时效：按期完成率的分母只含"已完成且有完成时间"的待办 -->
              <span v-if="todoProgress.done" class="ai-progress-text ai-timing">
                完成时效：按期 {{ todoProgress.onTime }}
                <template v-if="todoProgress.late"> · 逾期完成 {{ todoProgress.late }}</template>
                <template v-if="todoProgress.unknownTime"> · 完成时间未知 {{ todoProgress.unknownTime }}</template>
                <template v-if="todoProgress.noDue"> · 无截止日 {{ todoProgress.noDue }}</template>
                <b v-if="todoProgress.onTimeRate !== null">按期率 {{ todoProgress.onTimeRate }}%</b>
                <span v-else class="muted">（暂无可算基数）</span>
              </span>
              <!-- 失效映射占着幂等键，不清理这条建议就永远转不了 -->
              <span v-if="todoProgress.missing && canTodo" class="ai-progress-text">
                <el-button link type="danger" size="small" @click="cleanStale">
                  清理 {{ todoProgress.missing }} 条失效映射
                </el-button>
              </span>
            </div>

            <div v-if="aiBlock.rootCauses && aiBlock.rootCauses.length" class="ai-sec">
              <div class="ai-sec-title">根因</div>
              <div v-for="(r, i) in aiBlock.rootCauses" :key="'rc' + i" class="ai-item">
                <el-tag size="small" :type="sevType(r.severity)">{{ sevLabel(r.severity) }}</el-tag>
                <b>{{ r.title }}</b>
                <span class="muted">{{ r.evidence }}</span>
              </div>
            </div>

            <div v-if="aiBlock.actions && aiBlock.actions.length" class="ai-sec">
              <div class="ai-sec-title">建议动作</div>
              <el-table :data="aiBlock.actions" border size="small">
                <el-table-column prop="priority" label="优先级" width="82" />
                <el-table-column prop="action" label="动作" min-width="260" show-overflow-tooltip />
                <el-table-column prop="target" label="对象" width="180" show-overflow-tooltip />
                <el-table-column prop="dueHint" label="建议时限" width="140" show-overflow-tooltip />
                <el-table-column label="待办" width="160" align="center">
                  <template #default="{ $index }">
                    <el-tooltip v-if="todoOf('ACTION', $index)" placement="top"
                                :content="todoTip(todoOf('ACTION', $index))">
                      <el-tag size="small" :type="stateMeta(todoOf('ACTION', $index).state).type">
                        #{{ todoOf('ACTION', $index).taskId }} {{ stateMeta(todoOf('ACTION', $index).state).label }}
                      </el-tag>
                    </el-tooltip>
                    <el-button v-else-if="canTodo" link type="primary" size="small"
                               @click="openTodoDialog('ACTION', $index)">转待办</el-button>
                    <span v-else class="muted">—</span>
                  </template>
                </el-table-column>
              </el-table>
            </div>

            <div v-if="aiBlock.hiddenRisks && aiBlock.hiddenRisks.length" class="ai-sec">
              <div class="ai-sec-title">规则没覆盖的风险</div>
              <div v-for="(r, i) in aiBlock.hiddenRisks" :key="'hr' + i" class="ai-item">
                <el-tag size="small" :type="sevType(r.severity)">{{ sevLabel(r.severity) }}</el-tag>
                <b>{{ r.title }}</b>
                <span class="muted">{{ r.detail }}{{ r.suggestion ? ' → ' + r.suggestion : '' }}</span>
                <span v-if="canTodo" class="ai-item-op">
                  <el-tooltip v-if="todoOf('RISK', i)" placement="top"
                              :content="todoTip(todoOf('RISK', i))">
                    <el-tag size="small" :type="stateMeta(todoOf('RISK', i).state).type">
                      #{{ todoOf('RISK', i).taskId }} {{ stateMeta(todoOf('RISK', i).state).label }}
                    </el-tag>
                  </el-tooltip>
                  <el-button v-else link type="primary" size="small"
                             @click="openTodoDialog('RISK', i)">转待办</el-button>
                </span>
              </div>
            </div>
          </div>

          <el-alert v-if="aiReason" :title="aiReason" type="info" :closable="false" show-icon class="ai-alert" />

          <el-collapse v-model="openChecks">
            <el-collapse-item v-for="c in report.checks" :key="c.checkType" :name="c.checkType">
              <template #title>
                <span class="check-title">
                  <el-tag size="small" :type="sevType(c.severity)">{{ sevLabel(c.severity) }}</el-tag>
                  {{ c.label }}
                  <span class="muted">{{ c.count }} 项</span>
                </span>
              </template>
              <el-table :data="c.items" border size="small">
                <el-table-column prop="objectName" label="对象" width="220" show-overflow-tooltip />
                <el-table-column prop="detail" label="问题" min-width="300" show-overflow-tooltip />
                <el-table-column prop="suggestion" label="建议" min-width="280" show-overflow-tooltip />
                <el-table-column prop="severity" label="等级" width="90">
                  <template #default="{ row }">
                    <el-tag size="small" :type="sevType(row.severity)">{{ sevLabel(row.severity) }}</el-tag>
                  </template>
                </el-table-column>
              </el-table>
            </el-collapse-item>
          </el-collapse>

          <!-- 分数趋势：每次体检都留痕，这条曲线是计划健康度的真实历史 -->
          <template v-if="trend.length > 1">
            <div class="sub-title">分数趋势（最近 {{ trend.length }} 次）</div>
            <VChart class="trend-chart" :option="trendOption" autoresize />
          </template>

          <div class="sub-title">
            历史体检
            <span class="sub-hint">点击任意一行，回看该次体检的完整报告</span>
          </div>
          <el-table :data="history" border size="small" class="history-table"
                    :row-class-name="historyRowClass" @row-click="r => loadReport(r.report_id)">
            <el-table-column prop="report_id" label="#" width="70" />
            <el-table-column label="版本" width="80">
              <template #default="{ row }">
                <!-- 降级原因已落库，翻历史也能看到当时为什么没有 AI -->
                <el-tooltip :disabled="!row.ai_reason" :content="row.ai_reason" placement="top">
                  <el-tag size="small" :type="row.mode === 'AI' ? 'success' : 'info'">
                    {{ row.mode === 'AI' ? 'AI 版' : '规则版' }}
                  </el-tag>
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column prop="score" label="得分" width="80" align="right" />
            <el-table-column prop="grade" label="等级" width="70" />
            <el-table-column prop="issue_count" label="问题" width="70" align="right" />
            <el-table-column label="整改" width="120" align="center">
              <template #default="{ row }">
                <span v-if="row.todoProgress && row.todoProgress.turned">
                  {{ row.todoProgress.done }}/{{ row.todoProgress.effective }}
                  <span class="muted" v-if="row.todoProgress.rate !== null">（{{ row.todoProgress.rate }}%）</span>
                </span>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column prop="summary" label="摘要" min-width="360" show-overflow-tooltip />
            <el-table-column prop="create_time" label="时间" width="170" />
          </el-table>
        </template>
      </el-tab-pane>

      <!-- ---------- 仪表盘 ---------- -->
      <el-tab-pane label="仪表盘" name="dash">
        <div class="metrics">
          <div class="metric">
            <div class="m-label">任务</div>
            <div class="m-value">{{ dashboard.taskTotal ?? '-' }}</div>
            <div class="m-sub">在办 {{ dashboard.taskOpen ?? 0 }}</div>
          </div>
          <div class="metric">
            <div class="m-label">逾期</div>
            <div class="m-value danger">{{ dashboard.overdueCount ?? 0 }}</div>
            <div class="m-sub">未完成且已过计划日</div>
          </div>
          <div class="metric">
            <div class="m-label">门禁未通过阶段</div>
            <div class="m-value danger">{{ dashboard.gateBlocked ?? 0 }}</div>
            <div class="m-sub">状态沿用研发门禁判定</div>
          </div>
          <div class="metric">
            <div class="m-label">时间进度</div>
            <div class="m-value">{{ fmt(dashboard.timeProgress) }}%</div>
            <div class="m-sub">按项目计划区间</div>
          </div>
          <div class="metric">
            <div class="m-label">完成进度</div>
            <div class="m-value">{{ fmt(dashboard.doneProgress) }}%</div>
            <div class="m-sub">按预估工时加权</div>
          </div>
          <div class="metric">
            <div class="m-label">进度缺口</div>
            <div class="m-value" :class="gapClass">{{ fmt(dashboard.gap) }}</div>
            <div class="m-sub">完成 − 时间</div>
          </div>
        </div>

        <div class="charts">
          <div class="chart-box">
            <div class="chart-title">任务状态分布</div>
            <v-chart v-if="statusOption" :option="statusOption" autoresize class="chart" />
          </div>
          <div class="chart-box">
            <div class="chart-title">在办任务 · 人员负载</div>
            <v-chart v-if="workloadOption" :option="workloadOption" autoresize class="chart" />
          </div>
        </div>

        <div class="two-col">
          <div>
            <div class="sub-title">逾期 Top 5</div>
            <el-table :data="dashboard.overdueTop || []" border size="small">
              <el-table-column prop="taskName" label="任务" min-width="200" show-overflow-tooltip />
              <el-table-column prop="ownerName" label="负责人" width="110" />
              <el-table-column prop="planEnd" label="计划完成" width="120" />
              <el-table-column prop="overdueDays" label="逾期天数" width="100" align="right" />
            </el-table>
          </div>
          <div>
            <div class="sub-title">阶段门禁</div>
            <div class="stage-list">
              <div v-for="s in dashboard.stageGates || []" :key="s.stageId" class="stage-row">
                <span class="stage-name">{{ s.stageName }}</span>
                <el-tag size="small" :type="tokenType(s.colorToken)">{{ s.label }}</el-tag>
              </div>
              <div v-if="!(dashboard.stageGates || []).length" class="muted">暂无阶段数据</div>
            </div>
          </div>
        </div>
      </el-tab-pane>

      <!-- ---------- WBS 模板 ---------- -->
      <el-tab-pane label="WBS 模板" name="wbs">
        <div class="tpl-list">
          <div v-for="t in templates" :key="t.template_code" class="tpl-card">
            <div class="tpl-head">
              <b>{{ t.template_name }}</b>
              <span class="muted">{{ t.item_count }} 项 · 约 {{ t.total_days }} 天</span>
            </div>
            <div class="tpl-scene">{{ t.scene }}</div>
            <div class="tpl-desc">{{ t.description }}</div>
            <div class="tpl-actions">
              <el-button size="small" @click="showTemplate(t.template_code)">查看明细</el-button>
              <el-button size="small" type="primary" @click="openApply(t)">应用到项目</el-button>
            </div>
          </div>
        </div>
      </el-tab-pane>

      <!-- ---------- 公式模板 ---------- -->
      <el-tab-pane label="公式模板" name="formula">
        <el-table :data="formulas" border size="small">
          <el-table-column prop="field_name" label="字段" width="140" />
          <el-table-column prop="field_key" label="key" width="160" />
          <el-table-column prop="category" label="类别" width="100" />
          <el-table-column prop="result_type" label="结果" width="90" />
          <el-table-column prop="expression" label="表达式（受控 SQL，白名单校验）" min-width="360" show-overflow-tooltip />
          <el-table-column prop="description" label="说明" min-width="240" show-overflow-tooltip />
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- 模板明细 -->
    <el-drawer v-model="tplVisible" :title="tplDetail.template_name || '模板明细'" size="46%">
      <el-table :data="tplDetail.items || []" border size="small">
        <el-table-column prop="item_code" label="编码" width="120" />
        <el-table-column prop="item_name" label="名称" min-width="180" />
        <el-table-column prop="stage_code" label="阶段" width="110" />
        <el-table-column prop="task_type" label="类型" width="100" />
        <el-table-column prop="duration_days" label="工期" width="70" align="right" />
        <el-table-column prop="parent_code" label="父项" width="110" />
      </el-table>
    </el-drawer>

    <!-- 应用模板 -->
    <el-dialog v-model="applyVisible" title="应用 WBS 模板" width="420px">
      <div class="apply-form">
        <div class="apply-row">
          <span class="apply-label">模板</span>
          <span>{{ applying.template_name }}</span>
        </div>
        <div class="apply-row">
          <span class="apply-label">目标项目</span>
          <span>{{ currentProjectName }}</span>
        </div>
        <div class="apply-row">
          <span class="apply-label">起始日期</span>
          <el-date-picker v-model="applyStart" type="date" value-format="YYYY-MM-DD" size="small" />
        </div>
        <div class="muted">生成后可在任务视图里看到；日期按模板工期顺序顺延（自然日）。</div>
      </div>
      <template #footer>
        <el-button size="small" @click="applyVisible = false">取消</el-button>
        <el-button size="small" type="primary" :loading="applying.loading" @click="doApply">生成任务包</el-button>
      </template>
    </el-dialog>

    <!-- AI 建议转研发待办 -->
    <el-dialog v-model="todoDialog" title="转成研发待办" width="470px" append-to-body>
      <el-form label-width="84px" size="small">
        <el-form-item label="范围">
          <span v-if="todoScope">{{ todoScope.label }}</span>
          <span v-else>全部未转的 {{ pendingTodoCount }} 条（建议动作 + 隐藏风险）</span>
        </el-form-item>
        <el-form-item label="负责人">
          <el-select v-model="todoForm.assigneeId" filterable style="width: 100%" placeholder="选择负责人">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="到期日">
          <el-date-picker v-model="todoForm.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="todoForm.taskType" style="width: 100%">
            <el-option v-for="t in TASK_TYPES" :key="t.key" :label="t.label" :value="t.key" />
          </el-select>
        </el-form-item>
        <el-form-item label="说明">
          <span class="muted">
            同一条建议只会生成一个待办：重复点会跳过并返回已有待办号，不会重复建。
          </span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button size="small" @click="todoDialog = false">取消</el-button>
        <el-button size="small" type="primary" :loading="todoSaving" @click="submitTodo">创建待办</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Download, Refresh, Tickets } from '@element-plus/icons-vue'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, MarkLineComponent, TooltipComponent } from 'echarts/components'
import VChart from 'vue-echarts'
import {
  sheetPlanProjectsApi, sheetPlanDashboardApi, sheetPlanReviewApi, sheetPlanAiReviewApi, sheetPlanHistoryApi,
  sheetPlanReportApi, sheetPlanTrendApi, sheetPlanExportApi,
  sheetWbsTemplatesApi, sheetWbsTemplateApi, sheetWbsApplyApi, sheetFormulaTemplatesApi,
  sheetReviewTodoApi, sheetReviewTodoCleanApi
} from '@/api/sheet'
import { userOptionsApi } from '@/api/system'
import { useUserStore } from '@/stores/user'

use([CanvasRenderer, BarChart, LineChart, PieChart, GridComponent, TooltipComponent, LegendComponent, MarkLineComponent])

const projects = ref([])
const projectId = ref(null)
const tab = ref('report')
const dashboard = ref({})
const report = ref(null)
const history = ref([])
/* 当前正在查看的报告 id：历史表格用它标出"你看的是哪一次" */
const currentReportId = ref(null)
/* 分数趋势：后端已按时间升序，前端不排序 */
const trend = ref([])
const exporting = ref(false)
const templates = ref([])
const formulas = ref([])
const reviewing = ref(false)
const openChecks = ref([])
const reviewMode = ref('AI')
/* 本次体检的原始返回：AI 降级原因只在"刚跑完这一次"里有效，翻历史时清掉 */
const lastRun = ref(null)

const tplVisible = ref(false)
const tplDetail = ref({})
const applyVisible = ref(false)
const applying = ref({})
const applyStart = ref(todayStr())

/** 本地日期（toISOString 是 UTC，早上 8 点前会差一天） */
function todayStr() {
  const d = new Date()
  const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

const currentProjectName = computed(
  () => projects.value.find(p => p.projectId === projectId.value)?.projectName || ''
)
/* AI 诊断块存在报告 metrics.ai 里，历史报告也能看到 */
const aiBlock = computed(() => report.value?.metrics?.ai || null)
/* 降级原因已落库（sheet_plan_review.ai_reason），所以翻历史也看得到；
   lastRun 只是刚跑完那一下的兜底（防止报告未及时重载） */
const aiReason = computed(() => report.value?.aiReason || lastRun.value?.aiReason || '')
/* 计划太大时 prompt 会省略任务，模型没提到的部分不等于没问题 */
const aiTruncated = computed(() => !!report.value?.metrics?.ai?.taskTruncated)

/* ---------- AI 建议转待办 ---------- */
const userStore = useUserStore()
const users = ref([])
const todoDialog = ref(false)
const todoScope = ref(null)
const todoForm = ref({ assigneeId: null, dueDate: '', taskType: '305' })
const todoSaving = ref(false)
/* 与 aoa_dict task_type 真实编码对齐 */
const TASK_TYPES = [
  { key: '301', label: '开发任务' },
  { key: '302', label: '测试任务' },
  { key: '303', label: '运维任务' },
  { key: '304', label: '会议任务' },
  { key: '305', label: '临时任务' }
]

const canTodo = computed(() => userStore.hasPermission('sheet:review:todo'))
const todoMap = computed(() => {
  const map = {}
  for (const t of (report.value?.todos || [])) map[`${t.itemType}:${t.itemIndex}`] = t
  return map
})
const todoOf = (type, index) => todoMap.value[`${type}:${index}`]
const pendingTodoCount = computed(() => {
  const actions = aiBlock.value?.actions || []
  const risks = aiBlock.value?.hiddenRisks || []
  return actions.filter((_, i) => !todoMap.value[`ACTION:${i}`]).length
    + risks.filter((_, i) => !todoMap.value[`RISK:${i}`]).length
})
const suggestTotal = computed(() => (aiBlock.value?.actions?.length || 0)
  + (aiBlock.value?.hiddenRisks?.length || 0))

/* 与后端 ReviewTodoRepository 的 state 取值一一对应，改一处要改两处 */
const STATE_META = {
  DONE: { label: '已完成', type: 'success' },
  DOING: { label: '进行中', type: 'primary' },
  TODO: { label: '未开始', type: 'info' },
  PAUSED: { label: '已暂停', type: 'warning' },
  OVERDUE: { label: '已逾期', type: 'danger' },
  CANCELLED: { label: '已取消', type: 'info' },
  MISSING: { label: '待办已删', type: 'danger' }
}
const stateMeta = state => STATE_META[state] || STATE_META.TODO

/**
 * 整改完成率：从 todos 数组本地算，不直接用 report.todoProgress。
 * 这样刚转完一条，进度条立刻动，不用重载报告（重载会刷掉这次的 AI 降级提示）。
 * 口径与后端一致：分母剔除已取消和待办已删除的——取消掉的事不该永远算没做完。
 */
const todoProgress = computed(() => {
  const todos = report.value?.todos || []
  const count = s => todos.filter(t => t.state === s).length
  const doneList = todos.filter(t => t.state === 'DONE')
  const timing = s => doneList.filter(t => t.finishTiming === s).length
  const done = doneList.length
  const cancelled = count('CANCELLED')
  const missing = count('MISSING')
  const effective = todos.length - cancelled - missing
  const onTime = timing('ON_TIME')
  const late = timing('LATE')
  const timed = onTime + late
  return {
    turned: todos.length,
    done,
    doing: count('DOING'),
    todo: count('TODO'),
    overdue: count('OVERDUE'),
    cancelled,
    missing,
    effective: Math.max(0, effective),
    rate: effective <= 0 ? null : Math.round(done * 100 / effective),
    onTime,
    late,
    unknownTime: timing('UNKNOWN'),
    noDue: timing('NO_DUE'),
    // 分母只含有完成时间的已完成待办：无时间/无截止日算不了，塞进去就是把数算错
    onTimeRate: timed <= 0 ? null : Math.round(onTime * 100 / timed)
  }
})

const fmtTime = v => {
  if (!v) return '—'
  const d = new Date(v)
  if (Number.isNaN(d.getTime())) return String(v)
  const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

/** 已转标签的悬浮说明：状态 + 按期/逾期 + 截止与完成时间 */
function todoTip(t) {
  if (!t) return ''
  const parts = [stateMeta(t.state).label]
  if (t.state === 'DONE') {
    parts.push(t.finishTiming === 'ON_TIME' ? '按期完成'
      : t.finishTiming === 'LATE' ? '逾期完成'
      : t.finishTiming === 'NO_DUE' ? '无截止日' : '完成时间未知')
  }
  parts.push(`截止 ${fmtTime(t.taskEndTime)}`)
  if (t.taskFinishTime) parts.push(`完成 ${fmtTime(t.taskFinishTime)}`)
  if (t.taskTitle) parts.push(t.taskTitle)
  return parts.join(' · ')
}

onMounted(async () => {
  projects.value = await sheetPlanProjectsApi()
  if (projects.value.length) {
    projectId.value = projects.value[0].projectId
    await loadAll()
  }
})

async function loadAll() {
  if (!projectId.value) return
  await Promise.all([loadDashboard(), loadHistory(), loadTrend(), loadTemplates(), loadFormula()])
}

async function loadDashboard() {
  dashboard.value = await sheetPlanDashboardApi(projectId.value)
}

/**
 * @param skipReport true = 只刷新列表，不重载报告
 *        （刚跑完体检时用：报告已经在手上，重载会把这次的降级原因 aiReason 清掉）
 */
async function loadHistory(skipReport = false) {
  history.value = await sheetPlanHistoryApi(projectId.value)
  if (skipReport) return
  if (history.value.length) await loadReport(history.value[0].report_id)
  else report.value = null
}

/** 分数趋势与历史同源（都来自 sheet_plan_review 的留痕），一起刷新 */
async function loadTrend() {
  trend.value = await sheetPlanTrendApi(projectId.value, 20)
}

/* 趋势图：横轴是报告号而不是日期——同一天跑三次体检时日期会重叠，看不出先后 */
const trendOption = computed(() => {
  const rows = trend.value || []
  return {
    grid: { left: 40, right: 20, top: 26, bottom: 26 },
    tooltip: {
      trigger: 'axis',
      formatter: (ps) => {
        const p = ps && ps[0]
        const row = p ? rows[p.dataIndex] : null
        if (!row) return ''
        return `#${row.reportId} · ${row.createTime}<br/>`
          + `分数 <b>${row.score}</b>（${row.grade} 级）· ${row.mode === 'AI' ? 'AI 版' : '规则版'}<br/>`
          + `阻塞 ${row.blockerCount} / 严重 ${row.majorCount} / 提示 ${row.minorCount}`
      }
    },
    xAxis: {
      type: 'category',
      data: rows.map(r => '#' + r.reportId),
      axisLabel: { fontSize: 10, color: '#909399' },
      axisLine: { lineStyle: { color: '#dcdfe6' } }
    },
    yAxis: {
      type: 'value', min: 0, max: 100,
      splitLine: { lineStyle: { type: 'dashed', color: '#ebeef5' } },
      axisLabel: { fontSize: 10, color: '#909399' }
    },
    series: [{
      type: 'line', smooth: true, symbolSize: 6,
      data: rows.map(r => r.score),
      lineStyle: { width: 2, color: '#409eff' },
      itemStyle: { color: '#409eff' },
      areaStyle: { color: 'rgba(64,158,255,.12)' },
      markLine: {
        silent: true, symbol: 'none',
        lineStyle: { type: 'dashed', color: '#e6a23c' },
        label: { formatter: 'B 级线 75', fontSize: 10, color: '#e6a23c' },
        data: [{ yAxis: 75 }]
      }
    }]
  }
})

/** 导出当前报告：三张 sheet（概览 / 问题清单 / 整改待办），口径与页面完全一致 */
async function exportReport() {
  if (!report.value?.reportId || exporting.value) return
  exporting.value = true
  try {
    const res = await sheetPlanExportApi(report.value.reportId)
    const blob = new Blob([res.data], {
      type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
    })
    const link = document.createElement('a')
    link.href = URL.createObjectURL(blob)
    link.download = `计划体检报告_#${report.value.reportId}.xlsx`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(link.href)
    ElMessage.success('报告已导出')
  } finally {
    exporting.value = false
  }
}

async function loadReport(reportId) {
  report.value = await sheetPlanReportApi(reportId)
  currentReportId.value = reportId
  openChecks.value = (report.value.checks || []).map(c => c.checkType)
  lastRun.value = null
  // 点历史行时如果停在别的 tab，报告加载了却看不见，会像"点了没反应"
  tab.value = 'report'
}

/** 高亮历史表格里当前正在查看的那次体检 */
function historyRowClass({ row }) {
  return row.report_id === currentReportId.value ? 'history-current' : ''
}

async function runReview() {
  if (!projectId.value) return
  reviewing.value = true
  try {
    const res = reviewMode.value === 'AI'
      ? await sheetPlanAiReviewApi(projectId.value, 'AI')
      : await sheetPlanReviewApi(projectId.value)
    lastRun.value = res
    report.value = res
    openChecks.value = (res.checks || []).map(c => c.checkType)
    tab.value = 'report'
    if (res.aiMode === 'AI') ElMessage.success(`体检完成：${res.score} 分（${res.grade}），已附 AI 诊断`)
    else ElMessage.success(`体检完成：${res.score} 分（${res.grade}）${res.aiReason ? '，已按规则版执行' : ''}`)
    // skipReport：报告已是本次结果，重载会把 aiReason（降级原因）清掉
    await Promise.all([loadHistory(true), loadTrend(), loadDashboard()])
  } finally {
    reviewing.value = false
  }
}

/* ---------- AI 建议转待办 ---------- */

async function openTodoDialog(itemType, itemIndex) {
  let label = ''
  if (itemType) {
    const item = itemType === 'ACTION'
      ? (aiBlock.value?.actions || [])[itemIndex]
      : (aiBlock.value?.hiddenRisks || [])[itemIndex]
    label = item?.action || item?.title || ''
  }
  todoScope.value = itemType ? { itemType, itemIndex, label } : null
  const due = new Date()
  due.setDate(due.getDate() + 7)
  todoForm.value = {
    assigneeId: userStore.userInfo?.userId || null,
    taskType: todoForm.value.taskType || '305',
    // 用本地日期拼，不用 toISOString（UTC 会差一天）
    dueDate: `${due.getFullYear()}-${String(due.getMonth() + 1).padStart(2, '0')}-${String(due.getDate()).padStart(2, '0')}`
  }
  todoDialog.value = true
  if (!users.value.length) users.value = (await userOptionsApi().catch(() => [])) || []
}

async function submitTodo() {
  if (!todoForm.value.assigneeId) {
    ElMessage.warning('请选择负责人')
    return
  }
  todoSaving.value = true
  try {
    const body = {
      reportId: report.value.reportId,
      assigneeId: todoForm.value.assigneeId,
      dueDate: todoForm.value.dueDate || undefined,
      taskType: todoForm.value.taskType
    }
    if (todoScope.value) {
      body.items = [{ itemType: todoScope.value.itemType, itemIndex: todoScope.value.itemIndex }]
    }
    const res = await sheetReviewTodoApi(body)
    if (res.createdCount) {
      ElMessage.success(`已创建 ${res.createdCount} 条待办`
        + (res.skippedCount ? `，${res.skippedCount} 条之前转过已跳过` : ''))
    } else {
      ElMessage.info(`这 ${res.skippedCount} 条之前已经转过，本次未重复创建`)
    }
    todoDialog.value = false
    // 本地补"已转"标记：不整份重载，免得把这次的 AI 诊断/降级提示刷掉
    if (!report.value.todos) report.value.todos = []
    for (const c of res.created) {
      report.value.todos.push({
        itemType: c.itemType, itemIndex: c.itemIndex, taskId: c.taskId,
        assigneeId: res.assigneeId, dueDate: res.dueDate,
        state: c.state || 'TODO', statusLabel: c.statusLabel || '未开始', taskTitle: c.taskTitle
      })
    }
  } finally {
    todoSaving.value = false
  }
}

/** 待办状态是别人在待办模块里改的，页面不会自己变，给个手动刷新 */
async function refreshReport() {
  if (!report.value?.reportId) return
  await loadReport(report.value.reportId)
  ElMessage.success('已刷新待办与整改状态')
}

/**
 * 清理失效映射。
 * 待办被物理删除后，映射还占着幂等键：不清理的话这条建议永远"已转过"，
 * 但待办列表里根本找不到，用户会以为点了没反应。
 */
async function cleanStale() {
  if (!report.value?.reportId) return
  const res = await sheetReviewTodoCleanApi({ reportId: report.value.reportId })
  ElMessage.success(res.removed ? `已清理 ${res.removed} 条失效映射，可重新转待办` : '没有需要清理的失效映射')
  await loadReport(report.value.reportId)
}

async function loadTemplates() {
  templates.value = await sheetWbsTemplatesApi()
}

async function loadFormula() {
  formulas.value = await sheetFormulaTemplatesApi()
}

async function showTemplate(code) {
  tplDetail.value = await sheetWbsTemplateApi(code)
  tplVisible.value = true
}

function openApply(tpl) {
  applying.value = { ...tpl, loading: false }
  applyVisible.value = true
}

async function doApply() {
  applying.value.loading = true
  try {
    const res = await sheetWbsApplyApi(applying.value.template_code, {
      projectId: projectId.value, startDate: applyStart.value
    })
    ElMessage.success(`已生成 ${res.created} 个任务`)
    applyVisible.value = false
  } finally {
    applying.value.loading = false
  }
}

/* ---------- 图表（数据全部来自后端，前端只组装坐标轴） ---------- */
const PALETTE = { success: '#67c23a', primary: '#409eff', warning: '#e6a23c', danger: '#f56c6c', info: '#909399', default: '#c0c4cc' }

const statusOption = computed(() => {
  const list = dashboard.value.statusDist || []
  if (!list.length) return null
  return {
    tooltip: { trigger: 'item' },
    legend: { bottom: 0, itemWidth: 10, itemHeight: 10 },
    series: [{
      type: 'pie', radius: ['48%', '70%'], center: ['50%', '44%'],
      itemStyle: { borderRadius: 4, borderColor: '#fff', borderWidth: 2 },
      label: { formatter: '{b} {c}' },
      data: list.map(d => ({ name: d.label, value: d.count, itemStyle: { color: PALETTE[d.colorToken] || PALETTE.default } }))
    }]
  }
})

const workloadOption = computed(() => {
  const list = dashboard.value.workload || []
  if (!list.length) return null
  return {
    grid: { left: 8, right: 24, top: 16, bottom: 8, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    xAxis: { type: 'value', splitLine: { lineStyle: { type: 'dashed' } } },
    yAxis: { type: 'category', data: list.map(d => d.ownerName).reverse() },
    series: [{
      type: 'bar', barWidth: 12,
      itemStyle: { color: '#409eff', borderRadius: [0, 3, 3, 0] },
      data: list.map(d => d.openCount).reverse()
    }]
  }
})

/* ---------- 展示辅助（只做字典映射，不算业务数值） ---------- */
const sevType = s => ({ BLOCKER: 'danger', MAJOR: 'warning', MINOR: 'info' }[s] || 'info')
const sevLabel = s => ({ BLOCKER: '阻塞', MAJOR: '严重', MINOR: '提示' }[s] || s)
const tokenType = t => ({ success: 'success', danger: 'danger', warning: 'warning', primary: 'primary' }[t] || 'info')
const fmt = v => (v == null ? '-' : Number(v).toFixed(1))
const gapClass = computed(() => {
  const g = dashboard.value.gap
  if (g == null) return ''
  if (g <= -30) return 'danger'
  if (g <= -15) return 'warning'
  return 'success'
})
</script>

<style scoped>
.review-page { padding: 16px; }
.bar { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.danger { color: var(--el-color-danger); }
.warning { color: var(--el-color-warning); }
.success { color: var(--el-color-success); }

.score-card {
  display: flex; align-items: center; gap: 24px; padding: 16px 20px; margin-bottom: 12px;
  border: 1px solid var(--el-border-color-light); border-radius: 6px; background: var(--el-fill-color-blank);
}
.score { display: flex; align-items: baseline; gap: 6px; }
.score-op { margin-left: auto; }
.trend-chart { width: 100%; height: 170px; }
.score .num { font-size: 40px; font-weight: 700; line-height: 1; }
.score .unit { font-size: 13px; color: var(--el-text-color-secondary); }
.g-A .num { color: var(--el-color-success); }
.g-B .num { color: var(--el-color-primary); }
.g-C .num { color: var(--el-color-warning); }
.g-D .num { color: var(--el-color-danger); }
.score-meta { flex: 1; min-width: 0; }
.summary { font-size: 14px; line-height: 1.6; margin-bottom: 8px; }
.counts { display: flex; align-items: center; gap: 14px; font-size: 12px; }
.cnt { padding: 2px 8px; border-radius: 4px; background: var(--el-fill-color-light); }

/* AI 诊断区块：与规则区块视觉分离，避免把模型判断当成确定性结论 */
.ai-card {
  border: 1px solid var(--el-border-color-light); border-left: 3px solid var(--el-color-success);
  border-radius: 6px; padding: 12px 16px; margin-bottom: 12px;
  background: var(--el-fill-color-blank);
}
.ai-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.ai-head-actions { margin-left: auto; }
.ai-summary { font-size: 14px; font-weight: 600; }
.ai-note {
  margin-top: 6px; font-size: 12px; line-height: 1.6; color: var(--el-text-color-secondary);
}
.ai-sec { margin-top: 12px; }
.ai-sec-title { font-size: 13px; font-weight: 600; margin-bottom: 6px; }
.ai-item {
  display: flex; align-items: baseline; gap: 8px; font-size: 13px; line-height: 1.9;
  padding: 4px 0; border-bottom: 1px dashed var(--el-border-color-lighter);
}
.ai-item:last-child { border-bottom: none; }
.ai-item-op { margin-left: auto; white-space: nowrap; }
.ai-alert { margin-bottom: 12px; }

/* 整改落地进度 */
.ai-progress {
  display: flex; align-items: center; gap: 10px; flex-wrap: wrap;
  margin-top: 10px; padding-top: 10px; border-top: 1px dashed var(--el-border-color-lighter);
}
.ai-progress-label { font-size: 12px; font-weight: 600; }
.ai-progress-bar { width: 160px; }
.ai-progress-text { font-size: 12px; color: var(--el-text-color-secondary); }
.ai-progress-text b { color: var(--el-text-color-primary); margin-left: 2px; }
/* 时效单独占一行，别和整改进度挤在一起 */
.ai-timing { flex-basis: 100%; padding-left: 2px; }

.check-title { display: flex; align-items: center; gap: 8px; font-size: 13px; }
.sub-title { font-size: 14px; font-weight: 600; margin: 16px 0 8px; }
.sub-hint { margin-left: 8px; font-size: 12px; font-weight: 400; color: var(--el-text-color-secondary); }
/* 历史体检整行可点，光标和高亮要能看出来，否则用户不知道能翻旧报告 */
.history-table :deep(.el-table__row) { cursor: pointer; }
.history-table :deep(.history-current) { --el-table-tr-bg-color: var(--el-color-primary-light-9); }

.metrics { display: grid; grid-template-columns: repeat(6, 1fr); gap: 12px; }
.metric { padding: 12px 14px; border: 1px solid var(--el-border-color-light); border-radius: 6px; }
.m-label { font-size: 12px; color: var(--el-text-color-secondary); }
.m-value { font-size: 24px; font-weight: 700; line-height: 1.3; }
.m-sub { font-size: 11px; color: var(--el-text-color-placeholder); }

.charts { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; margin-top: 12px; }
.chart-box { border: 1px solid var(--el-border-color-light); border-radius: 6px; padding: 8px; }
.chart-title { font-size: 13px; font-weight: 600; margin: 4px 6px 8px; }
.chart { height: 260px; }

.two-col { display: grid; grid-template-columns: 3fr 2fr; gap: 16px; }
.stage-list { display: flex; flex-direction: column; gap: 6px; }
.stage-row {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  padding: 7px 10px; border: 1px solid var(--el-border-color-lighter); border-radius: 4px; font-size: 13px;
}
.stage-name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.tpl-list { display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: 12px; }
.tpl-card { border: 1px solid var(--el-border-color-light); border-radius: 6px; padding: 14px; display: flex; flex-direction: column; gap: 6px; }
.tpl-head { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; }
.tpl-scene { font-size: 12px; color: var(--el-color-primary); }
.tpl-desc { font-size: 12px; color: var(--el-text-color-secondary); line-height: 1.6; min-height: 38px; }
.tpl-actions { display: flex; gap: 8px; margin-top: 4px; }

.apply-form { display: flex; flex-direction: column; gap: 10px; font-size: 13px; }
.apply-row { display: flex; align-items: center; gap: 12px; }
.apply-label { width: 70px; color: var(--el-text-color-secondary); }
</style>
