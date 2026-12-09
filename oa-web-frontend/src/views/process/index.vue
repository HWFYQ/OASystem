<!--
  流程中心首页（我发起的 / 待我审批 / 我已审批 / 抄送我的 四个 Tab 共用一张表）
  数据：/api/process/statistics 给四个角标与近 7 天序列；四个列表接口按 Tab 切换；
        /api/process/dict 提供类型与状态字典；行内的按钮显隐由后端 canReview/canUrge/canRecall/canTerminate + 前端权限位共同决定。
  交互：详情抽屉、审批弹窗、催办弹窗、撤回/终止确认都在本页完成，不跳路由。
-->
<template>
  <div class="page-container process-page">
    <!-- 页头：标题说明 + 待处理数量提示 + 新建流程入口（无 process:create 权限时不显示） -->
    <section class="process-hero">
      <div class="process-hero-copy">
        <p class="process-kicker">PROCESS CENTER</p>
        <h1>流程中心</h1>
        <p>集中处理审批事项，随时掌握每一项申请的进度。</p>
      </div>
      <div class="process-hero-actions">
        <span class="process-hero-hint"><i></i>{{ statCount.todo }} 项待处理</span>
        <el-button v-if="canCreate" type="primary" class="create-process-button" @click="$router.push('/process/new')">
          <el-icon><Plus /></el-icon>新建流程
        </el-button>
      </div>
    </section>

    <!-- 统计卡片：数值来自后端统计，右侧迷你图用同一份「近 7 天」序列，四个卡形态各不相同 -->
    <el-row :gutter="16" class="process-stats">
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card started" :style="{ '--i': 0 }" @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><EditPen /></el-icon></span>
          <div class="info">
            <div class="num"><CountUpValue :value="statCount.started" /></div>
            <div class="title">我发起的</div>
          </div>
          <div class="stat-viz"><MiniTrendLine :values="trend.started" color="#2f7ff0" /></div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card todo" :style="{ '--i': 1 }" @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><Tickets /></el-icon></span>
          <div class="info">
            <div class="num"><CountUpValue :value="statCount.todo" /></div>
            <div class="title">待我审批</div>
          </div>
          <div class="stat-viz"><MiniGaugeMeter :value="statCount.todo" :peak="todoPeak" color="#e79a24" /></div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card done" :style="{ '--i': 2 }" @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><CircleCheck /></el-icon></span>
          <div class="info">
            <div class="num"><CountUpValue :value="statCount.done" /></div>
            <div class="title">已办审批</div>
          </div>
          <div class="stat-viz"><MiniRadialRings :done="statCount.done" :pending="statCount.todo" color="#12a37f" /></div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="stat-card copy" :style="{ '--i': 3 }" @click="$router.push('/process/myCc')" @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><Coin /></el-icon></span>
          <div class="info">
            <div class="num"><CountUpValue :value="statCount.cc" /></div>
            <div class="title">抄送我的</div>
          </div>
          <div class="stat-viz"><MiniDotMatrix :values="trend.cc" color="#7465d6" /></div>
        </div>
      </el-col>
    </el-row>

    <!-- 筛选栏：名称 / 类型 / 状态 / 申请时间四项，类型与状态选项来自字典，时间用 daterange 一次选区间 -->
    <section class="process-filter-panel">
      <div class="panel-caption">
        <div>
          <h2>筛选流程</h2>
          <p>按名称、类型、状态或申请时间快速定位流程。</p>
        </div>
      </div>
      <el-form class="process-filter" :model="searchForm" @submit.prevent>
        <el-form-item label="流程名称">
          <el-input v-model="searchForm.processName" placeholder="请输入流程名称" clearable />
        </el-form-item>
        <el-form-item label="流程类型">
          <el-select v-model="searchForm.processType" placeholder="全部类型" clearable>
            <el-option
              v-for="opt in typeOptions"
              :key="opt.id"
              :label="opt.name"
              :value="opt.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="流程状态">
          <el-select v-model="searchForm.processStatus" placeholder="全部状态" clearable>
            <el-option
              v-for="opt in statusOptions"
              :key="opt.id"
              :label="opt.name"
              :value="opt.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="申请时间">
          <el-date-picker
            v-model="searchForm.dateRange"
            type="daterange"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            value-format="YYYY-MM-DD"
          />
        </el-form-item>
        <el-form-item class="filter-actions">
          <el-button type="primary" @click="handleSearch">
            <el-icon><Search /></el-icon>搜索
          </el-button>
          <el-button @click="resetSearch">
            <el-icon><Refresh /></el-icon>重置
          </el-button>
        </el-form-item>
      </el-form>
    </section>

    <!-- 主体：Tabs + 表格 -->
    <section class="process-list-panel">
      <div class="list-panel-heading">
        <div>
          <h2>流程列表</h2>
          <p>共 {{ total }} 条流程记录</p>
        </div>
      </div>
      <el-tabs v-model="activeTab" class="process-tabs" @tab-change="handleTabChange">
        <el-tab-pane name="started">
          <template #label><span class="tab-label">我发起的<span v-if="statCount.started" class="tab-badge">{{ statCount.started }}</span></span></template>
        </el-tab-pane>
        <el-tab-pane name="todo">
          <template #label><span class="tab-label">待我审批<span v-if="statCount.todo" class="tab-badge todo">{{ statCount.todo }}</span></span></template>
        </el-tab-pane>
        <el-tab-pane label="已办审批" name="done"></el-tab-pane>
      </el-tabs>

      <el-table :data="pagedList" class="process-table" border stripe style="width:100%">
        <el-table-column prop="processId" label="流程ID" width="90" align="center" />
        <el-table-column prop="processName" label="流程名称" min-width="200">
          <template #default="{ row }">
            <div class="process-name-cell">
              <span class="process-type-icon"><el-icon>
                <component :is="row.typeIcon" />
              </el-icon></span>
              <span>{{ row.processName }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="processType" label="类型" width="120" align="center">
          <template #default="{ row }">
            <el-tag :type="row.typeTag" size="small">{{ row.processType }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="applicant" label="申请人" width="100" />
        <el-table-column prop="applyTime" label="申请时间" width="170" />
        <el-table-column prop="statusText" label="状态" width="130" align="center">
          <template #default="{ row }">
            <el-tag :type="row.statusTag" effect="light" size="small">
              <el-icon style="vertical-align:-2px;margin-right:2px;">
                <component :is="row.statusIcon" />
              </el-icon>
              {{ row.statusText }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="progress" label="审批进度" width="150">
          <template #default="{ row }">
            <el-progress
              :percentage="row.progress || 0"
              :stroke-width="10"
              :color="row.progressColor"
            />
          </template>
        </el-table-column>
        <el-table-column prop="curNode" label="当前节点" width="140" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="node-cell">
              <span>{{ row.curNode || '—' }}</span>
              <span v-if="row.currentApproverName || row.lastApproverName" class="approver">
                审批人：{{ row.currentApproverName || row.lastApproverName }}
              </span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="opinion" label="审批意见" min-width="180" show-overflow-tooltip />
        <!-- 操作列：详情常驻；审批仅在「待我审批」Tab、催办/撤回仅在「我发起的」Tab，且都要过权限与后端 can* 双重判断 -->
        <el-table-column label="操作" width="300" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">
              <el-icon style="margin-right:2px;"><View /></el-icon>详情
            </el-button>
            <el-button
              v-if="activeTab === 'todo' && row.canReview && canReview"
              link type="success" size="small"
              @click="openReview(row)"
            >
              <el-icon style="margin-right:2px;"><Check /></el-icon>审批
            </el-button>
            <el-button
              v-if="activeTab === 'started' && (row.canUrge ?? row.canRecall)"
              link type="danger" size="small"
              @click="openUrge(row)"
            >
              <el-icon style="margin-right:2px;"><Bell /></el-icon>催办
            </el-button>
            <el-button
              v-if="activeTab === 'started' && row.canRecall && canWithdraw"
              link type="warning" size="small"
              @click="handleRecall(row)"
            >
              <el-icon style="margin-right:2px;"><RefreshLeft /></el-icon>撤回
            </el-button>
            <el-button
              v-if="row.canTerminate && canTerminate"
              link type="danger" size="small"
              @click="handleTerminate(row)"
            >
              <el-icon style="margin-right:2px;"><CircleClose /></el-icon>终止
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 分页：后端分页，切页或改每页条数都会重新请求（页码与条数双向绑定在 page 上） -->
      <el-pagination
        class="process-pagination"
        v-model:current-page="page.current"
        v-model:page-size="page.size"
        :page-sizes="[10, 20, 50]"
        :total="total"
        layout="total, sizes, prev, pager, next, jumper"
        background
        @current-change="loadList"
        @size-change="loadList"
      />
    </section>

    <!-- 审批弹窗：上方精简流程信息，下方只有「结果 + 意见」两项；驳回时意见为必填（reviewRules 控制） -->
    <el-dialog v-model="reviewVisible" title="流程审批" width="540px">
      <div v-if="reviewData.processId" class="review-brief mb-16">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="流程名称">{{ reviewData.processName }}</el-descriptions-item>
          <el-descriptions-item label="流程类型">{{ reviewData.processType }}</el-descriptions-item>
          <el-descriptions-item label="申请人">{{ reviewData.applicant }}</el-descriptions-item>
          <el-descriptions-item label="申请时间">{{ reviewData.applyTime }}</el-descriptions-item>
        </el-descriptions>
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

    <!-- 详情抽屉：进度条 + 步骤条 + 基本信息 + 申请内容 + 审批时间轴
         evidenceFiles 这类附件字段特殊渲染成可下载链接，其余字段统一取后端算好的 display -->
    <el-drawer v-model="detailVisible" title="流程详情" size="45%" direction="rtl" class="process-center-detail">
      <div v-if="detailData.processId">
        <div class="detail-progress mb-16">
          <div class="progress-header">
            <span>当前节点：{{ detailData.curNode }}</span>
            <span v-if="detailData.currentApproverName">当前审批人：{{ detailData.currentApproverName }}</span>
          </div>
          <el-progress
            :percentage="detailData.progress || 0"
            :stroke-width="14"
            :color="detailData.progressColor"
          />
        </div>
        <el-steps :active="detailData.currentStep || 0" finish-status="success" align-center class="mb-16">
          <el-step v-for="(s, i) in detailData.timeline || []" :key="i" :title="s.node" :description="s.time" />
        </el-steps>
        <el-descriptions :column="1" border title="基本信息" class="mb-16">
          <el-descriptions-item label="流程ID">{{ detailData.processId }}</el-descriptions-item>
          <el-descriptions-item label="流程名称">{{ detailData.processName }}</el-descriptions-item>
          <el-descriptions-item label="流程类型">
            <el-tag :type="detailData.typeTag">{{ detailData.processType }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="申请人">{{ detailData.applicant }}</el-descriptions-item>
          <el-descriptions-item label="申请时间">{{ detailData.applyTime }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="detailData.statusTag" size="large">{{ detailData.statusText }}</el-tag>
          </el-descriptions-item>
        </el-descriptions>
        <el-descriptions :column="1" border title="申请内容" class="mb-16">
          <template v-if="detailData.formList && detailData.formList.length">
            <el-descriptions-item v-for="item in detailData.formList" :key="item.key" :label="item.label">
              <template v-if="item.key === 'evidenceFiles' && Array.isArray(item.value)">
                <div v-for="file in item.value" :key="file.fileId" class="evidence-file">
                  <el-button link type="primary" @click="downloadEvidenceFile(file)">{{ file.fileName }}</el-button>
                  <span>{{ formatEvidenceSize(file.fileSize) }}</span>
                </div>
              </template>
              <template v-else>{{ item.display }}</template>
            </el-descriptions-item>
          </template>
          <el-descriptions-item v-else label="-">暂无申请内容</el-descriptions-item>
        </el-descriptions>
        <el-timeline>
          <el-timeline-item
            v-for="(h, i) in detailData.timeline || []"
            :key="i"
            :timestamp="h.time"
            :type="h.type || 'primary'"
            placement="top"
          >
            <el-card shadow="never" class="timeline-card">
              <div class="flex-between">
                <strong>{{ h.node }} - {{ h.user }}</strong>
                <el-tag v-if="h.result" :type="h.resultTag" size="small">{{ h.result }}</el-tag>
              </div>
              <p v-if="h.opinion" style="margin:6px 0 0;color:#606266;">{{ h.opinion }}</p>
            </el-card>
          </el-timeline-item>
        </el-timeline>
      </div>
    </el-drawer>

    <!-- 催办弹窗：顶部警示条说明"发给当前所有待审人"，留言选填，最多 200 字 -->
    <el-dialog v-model="urgeVisible" title="催办审批" width="460px">
      <el-alert
        :title="`将向「${urgeData.processName || ''}」当前所有待审人发送催办提醒`"
        type="warning" :closable="false" show-icon class="mb-16"
      />
      <el-form label-width="90px">
        <el-form-item label="催办内容">
          <el-input
            v-model="urgeContent"
            type="textarea" :rows="4"
            placeholder="选填，例如：请尽快审批，该事项较紧急"
            maxlength="200" show-word-limit
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="urgeVisible = false">取消</el-button>
        <el-button type="primary" :loading="urgeSubmitting" @click="submitUrge">发送催办</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { processApprovedApi, processDetailApi, processDictApi, processMyStartedApi, processMyTodoApi, processRecallApi, processReviewApi, processStatisticsApi, processUrgeApi, processTerminateApi, processFlowApi } from '@/api/process'
import { fileDownloadApi } from '@/api/file'
import { useUserStore } from '@/stores/user'
import CountUpValue from '@/components/CountUpValue.vue'
import MiniTrendLine from './components/MiniTrendLine.vue'
import MiniGaugeMeter from './components/MiniGaugeMeter.vue'
import MiniRadialRings from './components/MiniRadialRings.vue'
import MiniDotMatrix from './components/MiniDotMatrix.vue'

const userStore = useUserStore()

// 按权限码控制操作入口显隐（后端 PermissionGuard 仍会二次拦截）
/* 四个权限位：新建 / 审批 / 撤回 / 终止，只控制按钮显隐，真正的拦截在后端 */
const canCreate = computed(() => userStore.hasPermission('process:create'))
const canReview = computed(() => userStore.hasPermission('process:review'))
const canWithdraw = computed(() => userStore.hasPermission('process:withdraw'))
const canTerminate = computed(() => userStore.hasPermission('process:terminate'))

/* 当前 Tab（四个 Tab 共用一张表，切换即换接口）、筛选条件、分页与列表数据 */
const activeTab = ref('started')
const searchForm = reactive({
  processName: '',
  processType: '',
  processStatus: '',
  dateRange: []
})

const page = reactive({ current: 1, size: 10 })
const total = ref(0)
const list = ref([])
const statCount = reactive({ started: 0, todo: 0, done: 0, cc: 0 })
// 近 7 天四类流程的每日入量，与上面的计数同源，由后端一次返回
const trend = reactive({ started: [], todo: [], done: [], cc: [] })
// 表盘量程取近 7 天流入峰值，让「待办压力」有参照物
const todoPeak = computed(() => Math.max(0, ...trend.todo))

// 后端已分页，直接用原始 list
const pagedList = computed(() => list.value)

// 审批弹窗
/* 审批弹窗：开关、表单实例、当前流程行、表单值（result: 1 通过 / 2 驳回） */
const reviewVisible = ref(false)
const reviewFormRef = ref()
const reviewData = ref({})
const reviewForm = reactive({ result: '1', opinion: '' })
const reviewRules = {
  result: [{ required: true, message: '请选择审批结果', trigger: 'change' }],
  opinion: [
    { validator: (r, v, cb) => {
      if (reviewForm.result === '2' && !v?.trim()) cb(new Error('驳回必须填写审批意见'))
      else cb()
    }, trigger: 'blur' }
  ]
}

// 详情 Drawer（内容全部由后端组装，前端只渲染）
/* 详情抽屉：开关与详情数据（含 formList / timeline，均由后端组装） */
const detailVisible = ref(false)
const detailData = ref({})

// 附件大小格式化：≥1MB 用 MB，否则 KB；0 或非法值统一显示 0KB
function formatEvidenceSize(value) {
  const size = Number(value || 0)
  if (!size) return ''
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / 1024 / 1024).toFixed(2)} MB`
}

// 下载报销凭证等附件：接口回二进制流，交给 downloadArtifact 统一落盘并处理错误响应
async function downloadEvidenceFile(file) {
  try {
    const response = await fileDownloadApi(file.fileId)
    const url = URL.createObjectURL(response.data)
    const link = document.createElement('a')
    link.href = url
    link.download = file.fileName || '补卡证明材料'
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(url)
  } catch (error) {
    ElMessage.error(error.message || '证明材料下载失败')
  }
}

// 筛选下拉项：状态/类型字典由后端读 aoa_dict 返回，前端不做映射
const statusOptions = ref([])
const typeOptions = ref([])
// 拉类型与状态字典：两个接口都失败时页面仍能用（筛选下拉为空，表格显示后端给的中文）
async function loadOptions() {
  try {
    statusOptions.value = await processDictApi('process_status') || []
  } catch {
    statusOptions.value = []
  }
  try {
    typeOptions.value = await processDictApi('process_type') || []
  } catch {
    typeOptions.value = []
  }
}

// 加载数据（展示字段全部由后端组装，前端只负责渲染）
/* 按当前 Tab 选接口拉列表：四个 Tab 走不同接口但共用同一套筛选与分页参数，
   日期区间拆成 startDate/endDate 传，空字符串统一转 undefined 避免成为查询条件 */
async function loadList() {
  const api = activeTab.value === 'started'
    ? processMyStartedApi
    : activeTab.value === 'todo'
      ? processMyTodoApi
      : processApprovedApi

  const params = {
    current: page.current,
    size: page.size,
    userId: userStore.userInfo?.userId,
    processName: searchForm.processName,
    processType: searchForm.processType,
    processStatus: searchForm.processStatus
  }
  if (searchForm.dateRange?.length === 2) {
    params.startDate = searchForm.dateRange[0]
    params.endDate = searchForm.dateRange[1]
  }
  try {
    const res = await api(params)
    list.value = res?.records || []
    total.value = res?.total || 0
  } catch (error) {
    list.value = []
    total.value = 0
    console.warn('流程列表加载失败', error)
  }
}

// 统计卡片数量由后端统计后返回（前端不再本地过滤计算）
// 拉四个 Tab 的计数与近 7 天序列：统计失败不影响列表可用，静默降级为 0
async function loadStats() {
  try {
    const res = await processStatisticsApi(userStore.userInfo?.userId)
    statCount.started = res?.startedCount || 0
    statCount.todo = res?.todoCount || 0
    statCount.done = res?.doneCount || 0
    statCount.cc = res?.ccCount || 0
    const trendData = res?.trend || {}
    trend.started = trendData.started || []
    trend.todo = trendData.todo || []
    trend.done = trendData.done || []
    trend.cc = trendData.cc || []
  } catch (error) {
    console.warn('流程统计加载失败', error)
  }
}

/** 卡片表面跟随光标的高光，与首页同一套交互（motion-ref 11.5 Glow Trace） */
// 统计卡光晕跟随鼠标：把指针相对位置写成 CSS 变量，样式层只用 --mx/--my 定位光斑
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

// 切 Tab：回到第一页再拉列表（各 Tab 数据量不同，沿用旧页码容易越界）
function handleTabChange() {
  page.current = 1
  loadList()
}
function handleSearch() {
  page.current = 1
  loadList()
}
function resetSearch() {
  searchForm.processName = ''
  searchForm.processType = ''
  searchForm.processStatus = ''
  searchForm.dateRange = []
  page.current = 1
  loadList()
}

// 操作
// 打开详情：拿流程详情（含表单字段与审批时间轴）后开抽屉，失败不开空抽屉
async function openDetail(row) {
  try {
    detailData.value = await processDetailApi(row.processId, userStore.userInfo?.userId)
    detailVisible.value = true
  } catch (error) {
    ElMessage.error(error.message || '流程详情加载失败')
  }
}

// 打开审批弹窗：记住当前行并把上一次的意见与结果复位（默认"通过"）
function openReview(row) {
  reviewData.value = row
  reviewForm.result = '1'
  reviewForm.opinion = ''
  reviewVisible.value = true
}
// 提交审批：校验通过后调接口，成功关弹窗并同时刷新列表与统计（角标会变）
async function submitReview() {
  await reviewFormRef.value.validate()
  try {
    await processReviewApi(reviewData.value.processId, {
      result: reviewForm.result,
      opinion: reviewForm.opinion
    })
    ElMessage.success('审批提交成功！')
    reviewVisible.value = false
    await loadStats()
    loadList()
  } catch (error) {
    ElMessage.error(error.message || '审批提交失败')
  }
}
// 撤回流程：确认后调接口；撤回只对"还没被任何人审批"的流程可用，是否可撤回由后端 canRecall 判定
async function handleRecall(row) {
  try {
    await ElMessageBox.confirm(`确认撤回流程【${row.processName}】？`, '提示', { type: 'warning' })
  } catch { return }
  try {
    await processRecallApi(row.processId, userStore.userInfo?.userId)
    ElMessage.success('撤回成功！')
    await loadStats()
    loadList()
  } catch (error) {
    ElMessage.error(error.message || '撤回失败')
  }
}

/* ===== 催办 ===== */
/* 催办弹窗：开关、目标流程、留言内容、提交中 */
const urgeVisible = ref(false)
const urgeData = ref({})
const urgeContent = ref('')
const urgeSubmitting = ref(false)

// 打开催办弹窗：记住目标流程并清空上次留言
function openUrge(row) {
  urgeData.value = row
  urgeContent.value = ''
  urgeVisible.value = true
}
// 发送催办：成功后关弹窗并清空留言；失败保留弹窗，方便改了再发
async function submitUrge() {
  urgeSubmitting.value = true
  try {
    await processUrgeApi(urgeData.value.processId, urgeContent.value)
    ElMessage.success('催办已发送')
    urgeVisible.value = false
    loadList()
  } catch (error) {
    ElMessage.error(error.message || '催办失败')
  } finally {
    urgeSubmitting.value = false
  }
}

/* ===== 终止（管理员） ===== */
// 终止流程：不可逆操作，二次确认文案写明"终止后不可恢复"
async function handleTerminate(row) {
  try {
    await ElMessageBox.confirm(
      `确认终止流程【${row.processName}】？终止后流程不可继续审批。`,
      '终止确认', { type: 'warning' }
    )
  } catch { return }
  const { value: reason } = await ElMessageBox.prompt(
    '请填写终止原因（选填）', '终止原因',
    { inputPlaceholder: '例如：材料不齐，退回重报', inputType: 'textarea' }
  ).catch(() => ({ value: null }))
  if (reason === null) return
  try {
    await processTerminateApi(row.processId, reason)
    ElMessage.success('流程已终止')
    await loadStats()
    loadList()
  } catch (error) {
    ElMessage.error(error.message || '终止失败')
  }
}

/* 进页面：先字典（筛选项 + 表格类型映射），再列表与统计；
   统计单独一个请求，失败也不影响列表展示 */
let lastAutoRefresh = 0
function onPageVisible() {
  // 从别的标签页切回来时，流程可能已被其他人审批推进，自动重查列表和统计
  if (document.hidden) return
  const now = Date.now()
  if (now - lastAutoRefresh < 1500) return // 刚加载过就不重复请求
  lastAutoRefresh = now
  loadStats()
  loadList()
}

onMounted(async () => {
  await loadOptions()
  lastAutoRefresh = Date.now()
  loadStats()
  loadList()
  window.addEventListener('focus', onPageVisible)
  document.addEventListener('visibilitychange', onPageVisible)
})
onBeforeUnmount(() => {
  window.removeEventListener('focus', onPageVisible)
  document.removeEventListener('visibilitychange', onPageVisible)
})
</script>

<style scoped lang="scss">
.process-page {
  max-width: 1680px;
  margin: 0 auto;
}
.process-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  min-height: 126px;
  margin-bottom: 0;
  padding: 26px 0 30px;
}
.process-hero-copy {
  min-width: 0;
  h1 { margin: 4px 0 8px; color: #1d2b4d; font-size: 24px; font-weight: 700; line-height: 1.2; }
  > p:last-child { margin: 0; color: var(--oa-muted); font-size: 14px; }
}
.process-kicker,
.panel-caption p,
.list-panel-heading p {
  margin: 0;
  color: #8796ad;
  font-size: 12px;
  line-height: 1.5;
}
.process-kicker { color: var(--oa-primary); font-weight: 700; letter-spacing: 0; }
.process-hero-actions { display: flex; align-items: center; gap: 18px; flex-shrink: 0; }
.process-hero-hint { display: inline-flex; align-items: center; gap: 8px; color: #61718b; font-size: 13px; white-space: nowrap; }
.process-hero-hint i { display: inline-block; width: 8px; height: 8px; border-radius: 50%; background: #f2a33a; }
.create-process-button {
  min-width: 114px;
  height: 38px;
  border-radius: 7px;
  box-shadow: 0 4px 10px rgba(40, 120, 240, .16);
  .el-icon { margin-right: 4px; }
}
/* el-row 的 gutter 会给每列加 8px 内距，负 margin 抵消掉，
   第一列的数字才能和上面的标题落在同一条脊线上（首页 q-stat:first-child 的处理） */
.process-stats { margin: 0 -8px; border-top: 1px solid var(--oa-border); border-bottom: 1px solid var(--oa-border); }
/* 格间竖线由全局短竖线提供（不与下横线相接） */
.process-stats :deep(.el-col:first-child) .stat-card { padding-left: 0; }
.stat-card {
  position: relative;
  display: flex;
  align-items: center;
  gap: 14px;
  min-height: 118px;
  padding: 26px 16px;
  overflow: hidden;
  transition: box-shadow .2s, transform .2s;
  animation: stat-rise .5s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i, 0) * 80ms);
  &:hover { border-color: #c9dcf8; box-shadow: 0 8px 22px rgba(33, 56, 93, .08); transform: translateY(-2px); }
  &.started { --tone: #2878f0; }
  &.todo { --tone: #dc921d; }
  &.done { --tone: #21a881; }
  &.copy { --tone: #7465d6; cursor: pointer; }
}
/* 四张卡按顺序上滑入场，避免整排同时"砸"出来。
   位移走 translate 独立属性：animation 的终态不会再覆盖 hover 的 transform 上浮 */
@keyframes stat-rise {
  from { opacity: 0; translate: 0 14px; }
  to { opacity: 1; translate: 0 0; }
}
/* 常驻柔光：不依赖鼠标，用每张卡自己的色调持续漂移 + 呼吸（motion-ref 11.1 Ambient Glow） */
.stat-glow {
  position: absolute;
  inset: 0;
  border-radius: inherit;
  overflow: hidden;
  pointer-events: none;
}
.stat-glow::before {
  content: '';
  position: absolute;
  left: -20%;
  top: -55%;
  width: 140%;
  height: 210%;
  background: radial-gradient(closest-side, color-mix(in srgb, var(--tone) 11%, transparent), transparent 72%);
  animation: glow-drift 7s ease-in-out infinite;
  /* 四格同相位：不同 delay 会让某一格截在 scale 1.2 / opacity 1 的峰值上，
     看起来比旁边的高一截、亮一截 */
  animation-delay: 0s;
  will-change: transform, opacity;
}
/* 位移幅度相对柔光自身尺寸，光团会在卡内明显游走，不会停在原地 */
@keyframes glow-drift {
  /* 只做位移与明暗呼吸，缩放幅度压到接近 1，
     光团高度恒定，四格看起来一样高 */
  0% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .78; }
  30% { transform: translate3d(13%, -9%, 0) scale(1.06); opacity: .92; }
  62% { transform: translate3d(17%, 5%, 0) scale(1.02); opacity: .8; }
  100% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .78; }
}

/* 悬停时额外叠加一层跟随光标的高光（motion-ref 11.5 Glow Trace）；常驻光由动画自己控制 */
.stat-glow::after {
  content: '';
  position: absolute;
  inset: 0;
  opacity: 0;
  background: radial-gradient(190px circle at var(--mx, 50%) var(--my, 50%), color-mix(in srgb, var(--tone) 16%, transparent), transparent 66%);
  transition: opacity .3s ease;
}
.stat-card:hover .stat-glow::after { opacity: 1; }

@media (prefers-reduced-motion: reduce) {
  .stat-glow::before { animation: none; transform: translate3d(-16%, 7%, 0); opacity: .85; }
}
/* 内容抬到柔光之上，与首页保持一致 */
.info, .stat-viz { position: relative; z-index: 1; }
.stat-icon {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 48px;
  height: 48px;
  flex: 0 0 48px;
  border-radius: 8px;
  background: color-mix(in srgb, var(--tone) 13%, #fff);
  color: var(--tone);
  font-size: 23px;
}
.stat-viz { position: relative; display: grid; place-items: center; flex: 0 0 auto; margin-left: auto; padding-left: 10px; }
.stat-card {
  .info {
    position: relative;
    .num { color: #1d2b4d; font-size: 27px; font-weight: 700; line-height: 1.1; font-variant-numeric: tabular-nums; transition: color .24s ease; }
    .title { margin-top: 7px; color: #71809a; font-size: 13px; }
  }
  &:hover .info .num { color: var(--tone); }
}
@media (max-width: 768px) {
  .stat-viz { display: none; }
}
@media (prefers-reduced-motion: reduce) {
  /* 只关入场与过渡；常驻柔光按上面那块降级为静态保留，颜色不该消失 */
  .stat-card { animation: none !important; }
  .stat-card, .info .num { transition: none !important; }
}
.process-filter-panel { margin-bottom: 0; padding: 32px 0 26px; }
.process-list-panel { padding: 32px 0 8px; }
.panel-caption,
.list-panel-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  h2 { margin: 0 0 5px; color: #31415d; font-size: 15px; font-weight: 650; }
}
.process-filter { display: grid; grid-template-columns: minmax(190px, 1fr) minmax(160px, .8fr) minmax(150px, .7fr) minmax(280px, 1.25fr) auto; gap: 0 14px; margin-top: 16px; }
.process-filter :deep(.el-form-item) { min-width: 0; margin: 0 0 14px; }
.process-filter :deep(.el-form-item__content) { min-width: 0; }
.process-filter :deep(.el-input),
.process-filter :deep(.el-select),
.process-filter :deep(.el-date-editor) { width: 100%; }
.process-filter .filter-actions { display: flex; align-items: center; white-space: nowrap; }
.process-filter .filter-actions :deep(.el-button) { min-width: 72px; margin-left: 0; }
.process-filter .filter-actions :deep(.el-button + .el-button) { margin-left: 10px; }
.process-filter .filter-actions :deep(.el-icon) { margin-right: 4px; }
.process-list-panel { padding: 0 20px 18px; overflow: hidden; }
.list-panel-heading { min-height: 68px; }
.process-tabs {
  margin-bottom: 2px;
  :deep(.el-tabs__item) {
    position: relative;
    height: 44px;
    padding: 0 18px;
    color: #71809a;
    font-size: 14px;
  }
  :deep(.el-tabs__item.is-active) { color: var(--oa-primary); font-weight: 600; }
  :deep(.el-tabs__active-bar) { height: 2px; border-radius: 2px; background: var(--oa-primary); }
  :deep(.el-tabs__nav-wrap::after) { height: 1px; background: #edf1f7; }
  :deep(.el-tabs__content) { display: none; }
  .tab-label { display: inline-flex; align-items: center; gap: 7px; }
  .tab-badge {
    display: inline-flex;
    min-width: 19px;
    height: 19px;
    align-items: center;
    justify-content: center;
    padding: 0 5px;
    border-radius: 10px;
    background: #eaf2ff;
    color: #2878f0;
    font-size: 11px;
    line-height: 1;
    &.todo { background: #fff0f1; color: #e85b6b; }
  }
}
.process-table {
  :deep(.el-table__cell) { height: 54px; }
  :deep(.el-table__header .el-table__cell) { height: 46px; }
  :deep(.el-table__inner-wrapper::before) { display: none; }
}
.process-name-cell { display: flex; align-items: center; min-width: 0; gap: 9px; color: #33445f; font-weight: 500; }
.process-type-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  flex: 0 0 28px;
  border-radius: 7px;
  background: #edf5ff;
  color: #2878f0;
  font-size: 15px;
}
.process-pagination { margin-top: 18px; }
.node-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  .approver {
    color: #8796ad;
    font-size: 12px;
  }
}
.detail-progress {
  padding: 12px 14px;
  background: #f7f9fc;
  border-radius: 8px;
  .progress-header {
    display: flex;
    justify-content: space-between;
    margin-bottom: 8px;
    color: #31415d;
    font-size: 13px;
  }
}
.timeline-card {
  :deep(.el-card__body) { padding: 12px 16px; }
}
@media (max-width: 1280px) {
  .process-filter { grid-template-columns: repeat(2, minmax(220px, 1fr)); }
  .process-filter .filter-actions { justify-self: start; }
}
@media (max-width: 768px) {
  .process-page { padding: 0; }
  .process-hero { align-items: flex-start; flex-direction: column; padding: 22px 20px; }
  .process-hero-actions { width: 100%; justify-content: space-between; }
  .process-stats :deep(.el-col) { margin-bottom: 12px; }
  .process-filter { grid-template-columns: 1fr; }
  .process-filter-panel { padding: 18px 16px 4px; }
  .process-list-panel { padding: 0 12px 16px; }
  .process-tabs :deep(.el-tabs__item) { padding: 0 11px; }
  .process-pagination { overflow-x: auto; }
}
</style>
