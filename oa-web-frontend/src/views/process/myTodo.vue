<!--
  演示功能2：待办审批 + 流程详情（部门经理 / 人事专员 / 公司领导三级审批在此操作）
  列表接口：GET /api/process/myTodo（oa-cloud-process）
  审批接口：POST /api/process/{id}/review（同意/驳回，驳回必填意见）
  审批链详情：GET /api/process/{id}/flow —— 节点、审批人、意见、处理时间由后端组装，
             前端的 el-timeline 只负责渲染，不做任何状态推算。
  数据表：aoa_process、aoa_process_task、aoa_process_node
-->
<template>
  <div class="page-container">
    <!-- 搜索栏 -->
    <div class="search-bar">
      <el-form :inline="true" :model="searchForm" @submit.prevent>
        <el-form-item label="流程名称">
          <el-input v-model="searchForm.processName" placeholder="请输入流程名称" clearable style="width:200px;" />
        </el-form-item>
        <el-form-item label="流程类型">
          <el-select v-model="searchForm.processType" placeholder="全部" clearable style="width:180px;">
            <el-option v-for="opt in typeOptions" :key="opt.id" :label="opt.name" :value="opt.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">
            <el-icon style="margin-right:4px;"><Search /></el-icon>搜索
          </el-button>
          <el-button @click="resetSearch">
            <el-icon style="margin-right:4px;"><Refresh /></el-icon>重置
          </el-button>
        </el-form-item>
      </el-form>
    </div>

    <!-- 表格 -->
    <div class="card-box">
      <div class="flex-between mb-16">
        <h3 style="margin:0;">待我审批</h3>
        <el-tag v-if="total" type="danger" effect="dark" round>{{ total }} 条待审批</el-tag>
      </div>

      <el-table :data="pagedList" border stripe style="width:100%">
        <el-table-column prop="processId" label="流程ID" width="90" align="center" />
        <el-table-column prop="processName" label="流程名称" min-width="200">
          <template #default="{ row }">
            <div>
              <el-icon style="vertical-align:-2px;margin-right:4px;color:#409EFF;">
                <component :is="row.typeIcon" />
              </el-icon>
              <span>{{ row.processName }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="processType" label="类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.typeTag" size="small">{{ row.processType }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="applicant" label="申请人" width="100" />
        <el-table-column prop="applyTime" label="申请时间" width="170" />
        <el-table-column prop="curNode" label="当前节点" width="130" show-overflow-tooltip />
        <el-table-column label="操作" width="250" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">
              <el-icon style="margin-right:2px;"><View /></el-icon>详情
            </el-button>
            <el-button v-if="row.canReview && canReview" link type="success" size="small" @click="openReview(row)">
              <el-icon style="margin-right:2px;"><Check /></el-icon>审批
            </el-button>
            <el-dropdown v-if="row.canReview && (canTransfer || canAddSign)" trigger="click" @command="cmd => handleCommand(cmd, row)">
              <el-button link type="info" size="small">
                更多<el-icon style="margin-left:2px;"><ArrowDown /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item v-if="canTransfer" command="transfer">转办</el-dropdown-item>
                  <el-dropdown-item v-if="canAddSign" command="addSign">加签</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="mt-16"
        v-model:current-page="page.current"
        v-model:page-size="page.size"
        :page-sizes="[10, 20, 50]"
        :total="total"
        layout="total, sizes, prev, pager, next, jumper"
        background
        @current-change="loadList"
        @size-change="loadList"
      />
    </div>

    <!-- 审批弹窗 -->
    <el-dialog v-model="reviewVisible" title="流程审批" width="620px">
      <div v-if="reviewData.processId" class="review-brief mb-16">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="流程名称">{{ reviewData.processName }}</el-descriptions-item>
          <el-descriptions-item label="流程类型">{{ reviewData.processType }}</el-descriptions-item>
          <el-descriptions-item label="申请人">{{ reviewData.applicant }}</el-descriptions-item>
          <el-descriptions-item label="申请时间">{{ reviewData.applyTime }}</el-descriptions-item>
        </el-descriptions>
      </div>

      <!-- AI 审批摘要 / 风险预警 -->
      <div class="mb-16">
        <div style="display:flex;align-items:center;gap:8px;">
          <el-button
            size="small" type="primary" plain :loading="aiSummaryLoading"
            @click="loadAiSummary"
          >
            AI 审批摘要
          </el-button>
          <el-button
            size="small" type="warning" plain :loading="aiRiskLoading"
            @click="loadAiRisk"
          >
            风险预警
          </el-button>
        </div>

        <el-alert
          v-if="aiSummary.summary"
          class="mt-8" type="info" :closable="true"
          :title="aiSummary.summary"
        >
          <div v-if="aiSummary.keyPoints?.length" style="margin-top:6px;">
            <div v-for="(p, i) in aiSummary.keyPoints" :key="i" style="font-size:12px;">· {{ p }}</div>
          </div>
          <div v-if="aiSummary.suggestionReason" style="margin-top:6px;font-size:12px;">
            建议：
            <el-tag :type="aiSuggestionType" size="small">{{ aiSuggestionText }}</el-tag>
            {{ aiSummary.suggestionReason }}
          </div>
        </el-alert>

        <div v-if="aiRisk.risks?.length" class="mt-8">
          <div style="font-size:12px;color:var(--oa-muted);margin-bottom:6px;">
            识别到 {{ aiRisk.riskCount }} 项风险，风险分 {{ aiRisk.riskScore }}
            <el-tag :type="aiRiskLevelType" size="small" style="margin-left:6px;">
              {{ aiRiskLevelText }}
            </el-tag>
          </div>
          <el-alert
            v-for="(r, i) in aiRisk.risks" :key="i"
            :type="r.level === 'high' ? 'error' : (r.level === 'medium' ? 'warning' : 'info')"
            :closable="false" show-icon style="margin-bottom:6px;"
            :title="r.title"
          >
            <div style="font-size:12px;">{{ r.detail }}</div>
            <div v-if="r.suggestion" style="font-size:12px;color:var(--oa-muted);">
              建议：{{ r.suggestion }}
            </div>
          </el-alert>
        </div>
        <div v-else-if="aiRiskLoaded" style="font-size:12px;color:var(--oa-muted);margin-top:6px;">
          未识别到明显风险
        </div>
      </div>

      <!-- 申请内容：按当前节点字段级权限渲染，edit 可改、read 只读、hide 不显示 -->
      <div v-if="reviewFormList.length" class="mb-16">
        <div style="font-size:13px;font-weight:600;margin-bottom:8px;">
          申请内容
          <el-tag v-if="reviewEditable" size="small" type="warning" effect="light" style="margin-left:6px;">
            可修改 {{ editableFieldCount }} 项
          </el-tag>
          <el-tag v-else size="small" type="info" effect="light" style="margin-left:6px;">只读</el-tag>
        </div>
        <el-form :model="reviewFormValues" label-width="110px">
          <el-form-item v-for="item in reviewFormList" :key="item.key" :label="item.label">
            <el-input
              v-if="item.permission === 'edit'"
              v-model="reviewFormValues[item.key]"
              :type="isLongField(item) ? 'textarea' : 'text'"
              :rows="isLongField(item) ? 3 : 1"
            />
            <div v-else-if="item.key === 'documentBody'" class="rich-view" v-html="renderRich(item.display)"></div>
            <span v-else>{{ item.display }}</span>
          </el-form-item>
        </el-form>
      </div>

      <el-form :model="reviewForm" :rules="reviewRules" ref="reviewFormRef" label-width="90px">
        <el-form-item label="审批结果" prop="result">
          <el-radio-group v-model="reviewForm.result">
            <el-radio value="1" border>
              <el-icon style="margin-right:4px;vertical-align:-2px;color:#67C23A;"><CircleCheck /></el-icon>通过
            </el-radio>
            <el-radio value="2" border>
              <el-icon style="margin-right:4px;vertical-align:-2px;color:#F56C6C;"><CircleClose /></el-icon>驳回
            </el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="reviewForm.result === '2'" label="退回节点">
          <el-select v-model="reviewForm.rejectToNode" placeholder="不选择则直接驳回结案" clearable style="width:100%;">
            <el-option
              v-for="n in rejectableNodes"
              :key="n.nodeCode"
              :label="n.nodeName"
              :value="n.nodeCode"
            />
          </el-select>
          <div style="font-size:12px;color:var(--oa-muted);margin-top:4px;">
            选择后流程将退回到该节点重新审批；不选则直接驳回结案
          </div>
        </el-form-item>
        <el-form-item label="审批意见" prop="opinion">
          <el-input v-model="reviewForm.opinion" type="textarea" :rows="5" placeholder="请输入审批意见（驳回必填）" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reviewVisible = false">取消</el-button>
        <el-button type="primary" @click="submitReview">
          <el-icon style="margin-right:4px;"><Check /></el-icon>提交审批
        </el-button>
      </template>
    </el-dialog>

    <!-- 转办弹窗 -->
    <el-dialog v-model="transferVisible" title="转办流程" width="480px">
      <el-alert
        :title="`将「${transferData.processName || ''}」的审批任务转交给他人处理`"
        type="info" :closable="false" show-icon class="mb-16"
      />
      <el-form :model="transferForm" label-width="90px">
        <el-form-item label="转办给" required>
          <el-select
            v-model="transferForm.toUserId"
            placeholder="请选择转办人"
            filterable
            style="width:100%;"
          >
            <el-option
              v-for="u in userOptions"
              :key="u.value"
              :label="u.label"
              :value="u.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="transferForm.remark" type="textarea" :rows="3" placeholder="选填，会记录到审批流" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="transferVisible = false">取消</el-button>
        <el-button type="primary" :loading="transferSubmitting" @click="submitTransfer">确定转办</el-button>
      </template>
    </el-dialog>

    <!-- 加签弹窗 -->
    <el-dialog v-model="addSignVisible" title="加签" width="480px">
      <el-alert
        :title="`为「${addSignData.processName || ''}」当前节点增加审批人，加签后本节点按会签处理（需全部通过）`"
        type="info" :closable="false" show-icon class="mb-16"
      />
      <el-form :model="addSignForm" label-width="90px">
        <el-form-item label="加签人" required>
          <el-select
            v-model="addSignForm.userIds"
            multiple
            filterable
            placeholder="可多选"
            style="width:100%;"
          >
            <el-option
              v-for="u in userOptions"
              :key="u.value"
              :label="u.label"
              :value="u.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="addSignForm.remark" type="textarea" :rows="3" placeholder="选填，会记录到审批流" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="addSignVisible = false">取消</el-button>
        <el-button type="primary" :loading="addSignSubmitting" @click="submitAddSign">确定加签</el-button>
      </template>
    </el-dialog>

    <!-- 详情 Drawer -->
    <el-drawer v-model="detailVisible" title="流程详情" size="45%" direction="rtl">
      <div v-if="detailData.processId">
        <el-descriptions :column="1" border title="基本信息" class="mb-16">
          <el-descriptions-item label="流程ID">{{ detailData.processId }}</el-descriptions-item>
          <el-descriptions-item label="流程名称">{{ detailData.processName }}</el-descriptions-item>
          <el-descriptions-item label="流程类型">
            <el-tag :type="detailData.typeTag">{{ detailData.processType }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="申请人">{{ detailData.applicant }}</el-descriptions-item>
          <el-descriptions-item label="申请时间">{{ detailData.applyTime }}</el-descriptions-item>
          <el-descriptions-item label="当前节点">{{ detailData.curNode }}</el-descriptions-item>
        </el-descriptions>

        <!-- 审批链（可配置流程：节点 + 多审批人状态） -->
        <div class="mb-16">
          <h4 style="margin:0 0 8px;">审批链</h4>
          <el-skeleton v-if="flowLoading" :rows="3" animated />
          <el-timeline v-else-if="flowList.length">
            <el-timeline-item
              v-for="(n, i) in flowList"
              :key="i"
              :type="nodeTimelineType(n)"
              :hollow="!n.finished"
              :timestamp="nodeTimestamp(n)"
              placement="top"
            >
              <div style="font-weight:600;">{{ n.nodeName }}</div>
              <div style="font-size:12px;color:var(--oa-muted);margin:2px 0 4px;">
                {{ multiModeText(n.multiMode) }}
              </div>
              <div v-if="n.assignees?.length">
                <el-tag
                  v-for="a in n.assignees"
                  :key="a.userId"
                  size="small"
                  :type="assigneeTagType(a.status)"
                  style="margin:0 6px 4px 0;"
                >
                  {{ a.userName }} · {{ taskStatusText(a.status) }}
                  <el-tag v-if="a.isAddSign === 1" size="small" type="warning" style="margin-left:4px;">加签</el-tag>
                </el-tag>
              </div>
              <div v-else style="font-size:12px;color:var(--oa-muted);">未开始</div>
            </el-timeline-item>
          </el-timeline>
          <el-empty v-else description="暂无审批链数据" :image-size="60" />
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  processDetailApi, processDictApi, processMyTodoApi, processReviewApi,
  processFlowApi, processTransferApi, processAddSignApi, processFormApi,
  aiProcessSummaryApi, aiProcessRiskApi
} from '@/api/process'
import { workspaceUsersApi } from '@/api/system'
import { useUserStore } from '@/stores/user'
import { sanitizeRichText as renderRich } from '@/utils/richText'
import { useNotificationStore } from '@/stores/notification'

const userStore = useUserStore()
const notifStore = useNotificationStore()
const route = useRoute()

// 审批入口需要 process:review（部门经理、人事/财务/行政专员、公司领导）
const canReview = computed(() => userStore.hasPermission('process:review'))
const canTransfer = computed(() => userStore.hasPermission('process:transfer'))
const canAddSign = computed(() => userStore.hasPermission('process:add_sign'))

// 筛选条件（名称模糊 + 流程类型字典值）、分页、总数与当前页数据
const searchForm = reactive({ processName: '', processType: '' })
const page = reactive({ current: 1, size: 10 })
const total = ref(0)
const list = ref([])

// 后端已分页，直接用原始 list
const pagedList = computed(() => list.value)

// 审批弹窗
const reviewVisible = ref(false)
const reviewFormRef = ref()
const reviewData = ref({})
const reviewForm = reactive({ result: '1', opinion: '', rejectToNode: '' })

// 申请内容：带当前节点字段级权限（read 只读 / edit 可改 / hide 不返回）
const reviewFormList = ref([])
const reviewFormValues = reactive({})
const reviewEditable = ref(false)
const editableFieldCount = computed(() =>
  reviewFormList.value.filter(i => i.permission === 'edit').length
)

// AI 审批摘要 / 风险预警
// 两个入口各自独立 loading，互不影响；aiRiskLoaded 用于避免同一次审批重复拉风险
const aiSummaryLoading = ref(false)
const aiRiskLoading = ref(false)
const aiRiskLoaded = ref(false)
const aiSummary = ref({})
const aiRisk = ref({})

// 后端给的是英文枚举（pass/reject/need_more_info、high/medium/low），中文与颜色只在这里映射一次
const aiSuggestionText = computed(() => ({
  pass: '建议通过', reject: '建议驳回', need_more_info: '建议补充材料'
}[aiSummary.value.suggestion] || '待定'))
const aiSuggestionType = computed(() => ({
  pass: 'success', reject: 'danger', need_more_info: 'warning'
}[aiSummary.value.suggestion] || 'info'))
const aiRiskLevelText = computed(() => ({
  high: '高风险', medium: '中风险', low: '低风险'
}[aiRisk.value.level] || '—'))
const aiRiskLevelType = computed(() => ({
  high: 'danger', medium: 'warning', low: 'success'
}[aiRisk.value.level] || 'info'))

// 拉 AI 审批摘要：按当前流程ID请求，结果只用于展示，不影响真实审批动作
async function loadAiSummary() {
  aiSummaryLoading.value = true
  try {
    aiSummary.value = await aiProcessSummaryApi(reviewData.value.processId)
  } catch (error) {
    ElMessage.error(error.message || 'AI 摘要生成失败')
  } finally {
    aiSummaryLoading.value = false
  }
}
// 拉风险预警：结论同样是"参考信息"，最终是否通过仍由审批人决定
async function loadAiRisk() {
  aiRiskLoading.value = true
  aiRiskLoaded.value = false
  try {
    aiRisk.value = await aiProcessRiskApi(reviewData.value.processId)
    aiRiskLoaded.value = true
  } catch (error) {
    ElMessage.error(error.message || '风险预警失败')
  } finally {
    aiRiskLoading.value = false
  }
}

function isLongField(item) {
  const label = String(item.label || '')
  const longLabels = ['原因', '说明', '内容', '摘要', '意见', '备注', '正文', '计划', '详情']
  if (longLabels.some(l => label.includes(l))) return true
  return String(item.display || '').length > 40
}

/* 拉审批用的申请内容：后端按「当前节点 + 审批人」返回字段级权限（read/edit/hide），
   可编辑字段数决定弹窗里是否出现编辑区；hide 的字段根本不会返回，前端无从渲染 */
async function loadReviewForm(processId) {
  reviewFormList.value = []
  reviewEditable.value = false
  Object.keys(reviewFormValues).forEach(k => delete reviewFormValues[k])
  try {
    const res = await processFormApi(processId, userStore.userInfo?.userId)
    reviewFormList.value = res?.formList || []
    reviewEditable.value = !!res?.editable
    // edit 字段预填当前值，供审批人修改后回传
    for (const item of reviewFormList.value) {
      if (item.permission === 'edit') {
        reviewFormValues[item.key] = item.value == null ? '' : String(item.value)
      }
    }
  } catch {
    reviewFormList.value = []
  }
}

// 可退回的已执行节点（驳回至指定节点）
const flowNodes = ref([])
const rejectableNodes = computed(() =>
  flowNodes.value.filter(n => n.finished && n.nodeCode !== reviewData.value.currentNodeCode)
)

// 转办
const transferVisible = ref(false)
const transferData = ref({})
const transferSubmitting = ref(false)
const transferForm = reactive({ toUserId: null, remark: '' })

// 加签
const addSignVisible = ref(false)
const addSignData = ref({})
const addSignSubmitting = ref(false)
const addSignForm = reactive({ userIds: [], remark: '' })

// 人员下拉（转办 / 加签复用）
const userOptions = ref([])
const reviewRules = {
  result: [{ required: true, message: '请选择审批结果', trigger: 'change' }],
  opinion: [
    { validator: (r, v, cb) => {
      if (reviewForm.result === '2' && !v?.trim()) cb(new Error('驳回必须填写审批意见'))
      else cb()
    }, trigger: 'blur' }
  ]
}

// 详情 Drawer
const detailVisible = ref(false)
const detailData = ref({})
// 审批链
const flowList = ref([])
const flowLoading = ref(false)

// 筛选下拉项：类型字典由后端读 aoa_dict 返回，前端不做映射
const typeOptions = ref([])
async function loadOptions() {
  try {
    typeOptions.value = await processDictApi('process_type') || []
  } catch {
    typeOptions.value = []
  }
}

// 加载数据（展示字段全部由后端组装，前端只负责渲染）
// 拉待办列表：空字符串筛选值转 undefined，避免被当成查询条件；失败只提示不清空已有数据
async function loadList() {
  try {
    const res = await processMyTodoApi({
      current: page.current,
      size: page.size,
      userId: userStore.userInfo?.userId,
      processName: searchForm.processName,
      processType: searchForm.processType
    })
    list.value = res?.records || []
    total.value = res?.total || 0
  } catch (error) {
    list.value = []
    total.value = 0
    console.warn('待我审批列表加载失败', error)
  }
}

function handleSearch() {
  page.current = 1
  loadList()
}
function resetSearch() {
  searchForm.processName = ''
  searchForm.processType = ''
  page.current = 1
  loadList()
}
async function openDetail(row) {
  return openDetailById(row.processId)
}

// 按流程ID直接开详情：桌宠气泡/外部入口带 detail 参数跳进来时，不必依赖它是否在当前页列表里
async function openDetailById(processId) {
  try {
    detailData.value = await processDetailApi(processId, userStore.userInfo?.userId)
    detailVisible.value = true
    loadFlow(processId)
  } catch (error) {
    ElMessage.error(error.message || '流程详情加载失败')
  }
}

// 审批链由后端按流程定义 + 任务实例组装，前端只渲染
// 拉审批链：节点、审批人、意见、处理时间都由图接口组装好，前端只按顺序渲染时间轴
async function loadFlow(processId) {
  flowLoading.value = true
  flowList.value = []
  try {
    flowList.value = await processFlowApi(processId) || []
  } catch {
    flowList.value = []
  } finally {
    flowLoading.value = false
  }
}

function nodeTimelineType(n) {
  if (n.finished) return 'success'
  const doing = n.assignees?.some(a => a.status === 'PENDING')
  return doing ? 'primary' : 'info'
}
function nodeTimestamp(n) {
  const done = (n.assignees || []).filter(a => a.finishTime).map(a => a.finishTime)
  if (!done.length) return ''
  return done.sort().pop()
}
function multiModeText(mode) {
  return { SINGLE: '单人审批', ALL: '会签（需全部通过）', ANY: '或签（任一通过即可）', SEQUENTIAL: '依次审批' }[mode] || ''
}
function taskStatusText(status) {
  return { PENDING: '待审', PASSED: '已通过', REJECTED: '已驳回', TRANSFERRED: '已转办', CANCELLED: '已作废' }[status] || status
}
function assigneeTagType(status) {
  return { PENDING: 'warning', PASSED: 'success', REJECTED: 'danger', TRANSFERRED: 'info', CANCELLED: 'info' }[status] || 'info'
}

/* 打开审批弹窗：把行数据带进弹窗，重置表单与 AI 结果，并并行准备
   可驳回节点（审批链里已完成的节点）与字段级权限内容 */
async function openReview(row) {
  reviewData.value = row
  reviewForm.result = '1'
  reviewForm.opinion = ''
  reviewForm.rejectToNode = ''
  // 拉取审批链，用于「驳回至指定节点」的可选节点
  try {
    flowNodes.value = await processFlowApi(row.processId) || []
  } catch {
    flowNodes.value = []
  }
  // 拉取带节点权限的申请内容
  await loadReviewForm(row.processId)
  reviewVisible.value = true
}
// 【演示功能2·审批】提交审批结论（result=1 同意 / 2 驳回，驳回必填意见），
// 调 POST /api/process/{id}/review；节点推进、下一审批人定位、状态回写全部由后端流程引擎完成。
/* 提交审批：表单校验（驳回必须填意见）通过才发请求；成功后关弹窗、刷新列表与通知角标。
   转办/加签/驳回退回节点这些附加动作用同一份表单字段带过去，避免多个接口各传一套 */
async function submitReview() {
  await reviewFormRef.value.validate()
  try {
    // reviewForm: { result: '1'通过 | '2'驳回, opinion, rejectToNode }
    await processReviewApi(reviewData.value.processId, {
      result: reviewForm.result,
      opinion: reviewForm.opinion,
      // 审批人改过的字段随审批一起回传，后端按节点权限校验后写回 form_json
      ...(editableFieldCount.value > 0 ? { formPatch: { ...reviewFormValues } } : {}),
      ...(reviewForm.result === '2' && reviewForm.rejectToNode
        ? { rejectToNode: reviewForm.rejectToNode }
        : {})
    })
    ElMessage.success('审批提交成功！')
  } catch (error) {
    ElMessage.error(error.message || '审批提交失败')
    return
  }
  reviewVisible.value = false
  loadList()
  // 刷新顶栏/侧边栏待审批徽标
  notifStore.refresh(userStore.userInfo?.userId)
  // 通知全局桌宠立即重算催办气泡：审批通过后旧催办要从桌宠上消失，不等轮询
  window.dispatchEvent(new CustomEvent('oa-pet-refresh'))
}

/* ===== 更多操作：转办 / 加签 ===== */

// 转办/加签要选人：用户列表懒加载，已拉过就直接复用，避免每次点都请求一遍
async function ensureUserOptions() {
  if (userOptions.value.length) return
  try {
    const res = await workspaceUsersApi()
    const raw = res?.members || res?.records || res || []
    const rows = Array.isArray(raw) ? raw : (Array.isArray(res?.data?.members) ? res.data.members : [])
    userOptions.value = rows.map(u => ({
      label: `${u.userRealname || u.userName}（${u.userName}）`,
      value: u.userId
    }))
  } catch {
    userOptions.value = []
  }
}

// 「更多」下拉分发：转办与加签走不同弹窗，各自独立提交
function handleCommand(cmd, row) {
  if (cmd === 'transfer') openTransfer(row)
  else if (cmd === 'addSign') openAddSign(row)
}

// 打开转办弹窗：先确保用户列表就绪，再复位目标人与备注
async function openTransfer(row) {
  await ensureUserOptions()
  transferData.value = row
  transferForm.toUserId = null
  transferForm.remark = ''
  transferVisible.value = true
}
async function submitTransfer() {
  if (!transferForm.toUserId) {
    ElMessage.warning('请选择转办人')
    return
  }
  transferSubmitting.value = true
  try {
    await processTransferApi(transferData.value.processId, transferForm.toUserId, transferForm.remark)
    ElMessage.success('已转办')
    transferVisible.value = false
    loadList()
    notifStore.refresh(userStore.userInfo?.userId)
  } catch (error) {
    ElMessage.error(error.message || '转办失败')
  } finally {
    transferSubmitting.value = false
  }
}

// 打开加签弹窗：可多选加签人，原因选填
async function openAddSign(row) {
  await ensureUserOptions()
  addSignData.value = row
  addSignForm.userIds = []
  addSignForm.remark = ''
  addSignVisible.value = true
}
async function submitAddSign() {
  if (!addSignForm.userIds.length) {
    ElMessage.warning('请选择加签人')
    return
  }
  addSignSubmitting.value = true
  try {
    await processAddSignApi(addSignData.value.processId, addSignForm.userIds, addSignForm.remark)
    ElMessage.success('已加签，本节点将按会签处理')
    addSignVisible.value = false
    loadList()
    notifStore.refresh(userStore.userInfo?.userId)
  } catch (error) {
    ElMessage.error(error.message || '加签失败')
  } finally {
    addSignSubmitting.value = false
  }
}

/* 进页面：先拿流程类型字典（列表里要按字典翻译类型名），再拉待办列表；
   最后处理带 detail 参数的跳转（直接按ID开详情，不在列表里也能打开） */
onMounted(async () => {
  await loadOptions()
  await loadList()
  // 桌宠催办气泡跳转：/process/myTodo?detail=1097 自动打开该流程详情
  const detailId = route.query.detail
  if (detailId) openDetailById(detailId)
})
</script>

<style scoped lang="scss">
.mb-16 { margin-bottom: 16px; }
.mt-16 { margin-top: 16px; }
.mt-8  { margin-top: 8px; }

/* 公文正文富文本回显 */
.rich-view { line-height: 1.6; overflow-wrap: anywhere; }
.rich-view :deep(p), .rich-view :deep(div) { margin: 0 0 .4em; }
</style>
