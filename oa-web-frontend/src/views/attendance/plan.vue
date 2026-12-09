<template>
  <div class="page-container">
    <!-- 页头 -->
    <div class="card-box mb-16">
      <div class="flex-between">
        <div>
          <h2 style="margin:0 0 6px;">工作计划</h2>
          <span style="color:#909399;font-size:13px;">制定日/周/月计划，记录执行内容与总结评价</span>
        </div>
        <el-button type="primary" @click="openAddDialog">
          <el-icon style="margin-right:4px;"><Plus /></el-icon>新建计划
        </el-button>
      </div>
    </div>

    <!-- 统计带：照首页 —— 上下横线 + 格间竖线，四格各带图标、常驻柔光与不同的迷你图 -->
    <div class="stat-row">
      <div v-for="(s, i) in statCards" :key="s.label" class="stat-card" :style="{ '--i': i, '--tone': s.color }">
        <span class="stat-glow" aria-hidden="true"></span>
        <div class="stat-icon" :class="s.tone"><el-icon><component :is="s.icon" /></el-icon></div>
        <div class="info">
          <div class="num">{{ s.value }}</div>
          <div class="title">{{ s.label }}</div>
        </div>
        <div class="stat-viz">
          <MiniPulseBars v-if="s.chart === 'bars'" :ratios="s.ratios" :color="s.color" :active="s.value > 0" />
          <MiniGaugeRing v-else-if="s.chart === 'gauge'" :ratio="s.ratio" :color="s.color" />
          <MiniStackBlocks v-else-if="s.chart === 'stack'" :ratio="s.ratio" :segments="6" :color="s.color" />
          <MiniPingRings v-else :ratio="s.ratio" :color="s.color" />
        </div>
      </div>
    </div>

    <!-- 搜索栏 -->
    <div class="search-bar">
      <el-form :inline="true" :model="searchForm" @submit.prevent>
        <el-form-item label="计划标题">
          <el-input v-model="searchForm.title" placeholder="请输入标题" clearable style="width:200px;" />
        </el-form-item>
        <el-form-item label="计划类型">
          <el-select v-model="searchForm.typeKey" placeholder="全部" clearable style="width:140px;">
            <el-option label="日计划" value="801" />
            <el-option label="周计划" value="802" />
            <el-option label="月计划" value="803" />
          </el-select>
        </el-form-item>
        <el-form-item label="计划状态">
          <el-select v-model="searchForm.statusKey" placeholder="全部" clearable style="width:140px;">
            <el-option label="未开始" value="50" />
            <el-option label="进行中" value="51" />
            <el-option label="已完成" value="52" />
            <el-option label="已取消" value="53" />
            <el-option label="已逾期" value="54" />
          </el-select>
        </el-form-item>
        <el-form-item label="开始日期">
          <el-date-picker
            v-model="searchForm.dateRange"
            type="daterange"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            value-format="YYYY-MM-DD"
            style="width:320px;"
          />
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
      <el-table :data="list" border stripe style="width:100%" v-loading="loading">
        <el-table-column prop="planId" label="ID" width="70" align="center" />
        <el-table-column prop="title" label="计划标题" min-width="180" show-overflow-tooltip />
        <el-table-column label="类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="typeTag(row.typeKey)" size="small">{{ typeText(row.typeKey) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="label" label="标签" width="120" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.label">
              <el-tag size="small" type="info" effect="plain">{{ row.label }}</el-tag>
            </span>
            <span v-else style="color:#C0C4CC;">-</span>
          </template>
        </el-table-column>
        <el-table-column label="计划周期" width="300">
          <template #default="{ row }">
            {{ fmtTime(row.startTime) }} ~ {{ fmtTime(row.endTime) }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.statusKey)" size="small">{{ statusText(row.statusKey) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="170" />
        <el-table-column label="操作" width="230" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="info" size="small" @click="openViewDialog(row)">查看</el-button>
            <el-button link type="warning" size="small" @click="openEditDialog(row)">编辑</el-button>
            <el-button link type="success" size="small" @click="openCommentDialog(row)">评价</el-button>
            <el-button link type="danger" size="small" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无工作计划" />
        </template>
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
        @size-change="handleSizeChange"
      />
    </div>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="720px" @close="resetForm">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="90px">
        <el-row :gutter="16">
          <el-col :span="24">
            <el-form-item label="计划标题" prop="title">
              <el-input v-model="form.title" placeholder="请输入计划标题" maxlength="50" show-word-limit />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="计划类型" prop="typeKey">
              <el-select v-model="form.typeKey" style="width:100%;">
                <el-option label="日计划" value="801" />
                <el-option label="周计划" value="802" />
                <el-option label="月计划" value="803" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="计划状态" prop="statusKey">
              <el-select v-model="form.statusKey" style="width:100%;">
                <el-option label="未开始" value="50" />
                <el-option label="进行中" value="51" />
                <el-option label="已完成" value="52" />
                <el-option label="已取消" value="53" />
                <el-option label="已逾期" value="54" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="开始时间" prop="startTime">
              <el-date-picker
                v-model="form.startTime"
                type="datetime"
                placeholder="选择开始时间"
                value-format="YYYY-MM-DD HH:mm:ss"
                style="width:100%;"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="结束时间" prop="endTime">
              <el-date-picker
                v-model="form.endTime"
                type="datetime"
                placeholder="选择结束时间"
                value-format="YYYY-MM-DD HH:mm:ss"
                style="width:100%;"
              />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="计划标签" prop="label">
              <el-input v-model="form.label" placeholder="多个标签用逗号分隔，如：紧急,客户" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="计划内容" prop="planContent">
              <el-input
                v-model="form.planContent"
                type="textarea"
                :rows="4"
                placeholder="请输入计划内容（不少于 20 字）"
                maxlength="2000"
                show-word-limit
              />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="计划总结" prop="planSummary">
              <el-input
                v-model="form.planSummary"
                type="textarea"
                :rows="3"
                placeholder="计划完成后的总结（不少于 20 字）"
                maxlength="800"
                show-word-limit
              />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="handleSubmit">
          <el-icon style="margin-right:4px;"><Check /></el-icon>确认提交
        </el-button>
      </template>
    </el-dialog>

    <!-- 查看详情弹窗 -->
    <el-dialog v-model="viewVisible" title="工作计划详情" width="620px">
      <el-descriptions :column="1" border>
        <el-descriptions-item label="计划标题">{{ viewData.title || '-' }}</el-descriptions-item>
        <el-descriptions-item label="计划类型">
          <el-tag :type="typeTag(viewData.typeKey)" size="small">{{ typeText(viewData.typeKey) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="计划状态">
          <el-tag :type="statusTag(viewData.statusKey)" size="small">{{ statusText(viewData.statusKey) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="计划周期">
          {{ fmtTime(viewData.startTime) }} ~ {{ fmtTime(viewData.endTime) }}
        </el-descriptions-item>
        <el-descriptions-item label="标签">{{ viewData.label || '-' }}</el-descriptions-item>
        <el-descriptions-item label="计划内容">
          <div class="multi-text">{{ viewData.planContent || '-' }}</div>
        </el-descriptions-item>
        <el-descriptions-item label="计划总结">
          <div class="multi-text">{{ viewData.planSummary || '暂无总结' }}</div>
        </el-descriptions-item>
        <el-descriptions-item label="计划评价">
          <div class="multi-text">{{ viewData.planComment || '暂无评价' }}</div>
        </el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ viewData.createTime || '-' }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>

    <!-- 评价弹窗 -->
    <el-dialog v-model="commentVisible" title="计划评价" width="520px">
      <el-input
        v-model="commentText"
        type="textarea"
        :rows="4"
        placeholder="请输入对该计划的评价（提交后追加到历史评价之后）"
        maxlength="500"
        show-word-limit
      />
      <template #footer>
        <el-button @click="commentVisible = false">取消</el-button>
        <el-button type="primary" :loading="commentLoading" @click="submitComment">提交评价</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { planPageApi, planAddApi, planUpdateApi, planDeleteApi, planCommentApi } from '@/api/attendance'
import { useUserStore } from '@/stores/user'
import MiniPulseBars from '@/views/dashboard/components/MiniPulseBars.vue'
import MiniGaugeRing from '@/views/dashboard/components/MiniGaugeRing.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import MiniPingRings from '@/views/attendance/components/MiniPingRings.vue'

const userStore = useUserStore()

const loading = ref(false)
const list = ref([])
const total = ref(0)
const page = reactive({ current: 1, size: 10 })

const searchForm = reactive({
  title: '',
  typeKey: '',
  statusKey: '',
  dateRange: []
})

/* ==================== 字典映射 ==================== */
const TYPE_MAP = {
  '801': { text: '日计划', tag: 'primary' },
  '802': { text: '周计划', tag: 'success' },
  '803': { text: '月计划', tag: 'warning' }
}
const STATUS_MAP = {
  '50': { text: '未开始', tag: 'info', color: '#409EFF' },
  '51': { text: '进行中', tag: 'warning', color: '#E6A23C' },
  '52': { text: '已完成', tag: 'success', color: '#67C23A' },
  '53': { text: '已取消', tag: 'danger', color: '#F56C6C' },
  '54': { text: '已逾期', tag: 'info', color: '#909399' }
}
const typeTag  = (k) => TYPE_MAP[String(k)]?.tag || 'info'
const typeText = (k) => TYPE_MAP[String(k)]?.text || '未知'
const statusTag  = (k) => STATUS_MAP[String(k)]?.tag || 'info'
const statusText = (k) => STATUS_MAP[String(k)]?.text || '未知'

const statCards = computed(() => {
  const doing = list.value.filter(r => String(r.statusKey) === '51').length
  const done  = list.value.filter(r => String(r.statusKey) === '52').length
  const over  = list.value.filter(r => String(r.statusKey) === '54').length
  const base  = Math.max(total.value, doing + done + over, 1)
  const share = (n) => Math.min(1, Math.round((n / base) * 100) / 100)
  return [
    {
      label: '计划总数', value: total.value, color: '#2878f0', tone: 'blue',
      icon: 'Tickets', chart: 'bars',
      ratios: [share(doing), share(done), share(over), share(doing + done), share(done), share(doing + over), share(done + over)]
    },
    { label: '进行中', value: doing, color: '#e79a24', tone: 'amber', icon: 'Timer', chart: 'gauge', ratio: share(doing) },
    { label: '已完成', value: done,  color: '#18aa8a', tone: 'mint',  icon: 'CircleCheck', chart: 'stack', ratio: share(done) },
    { label: '已逾期', value: over,  color: '#ec6175', tone: 'rose',  icon: 'Warning', chart: 'rings', ratio: share(over) }
  ]
})

const fmtTime = (t) => (t ? String(t).replace('T', ' ').slice(0, 16) : '-')

/* ==================== 数据加载 ==================== */
function normalizeRows(rows) {
  if (!Array.isArray(rows)) return []
  return rows.map(r => ({
    planId:     r.planId ?? r.plan_id ?? r.contentId ?? r.content_id ?? r.id,
    title:      r.title ?? '',
    label:      r.label ?? '',
    planContent: r.planContent ?? r.plan_content ?? r.content ?? '',
    planSummary: r.planSummary ?? r.plan_summary ?? '',
    planComment: r.planComment ?? r.plan_comment ?? '',
    typeKey:    String(r.typeKey ?? r.type_key ?? r.typeId ?? r.type_id ?? '801'),
    statusKey:  String(r.statusKey ?? r.status_key ?? r.statusId ?? r.status_id ?? '50'),
    startTime:  r.startTime ?? r.start_time ?? '',
    endTime:    r.endTime ?? r.end_time ?? '',
    createTime: r.createTime ?? r.create_time ?? ''
  }))
}

async function loadList() {
  loading.value = true
  try {
    const params = {
      current: page.current,
      size: page.size,
      userId: userStore.userInfo?.userId,
      title: searchForm.title || undefined,
      typeKey: searchForm.typeKey || undefined,
      statusKey: searchForm.statusKey || undefined
    }
    if (searchForm.dateRange?.length === 2) {
      params.startDate = searchForm.dateRange[0]
      params.endDate = searchForm.dateRange[1]
    }
    const res = await planPageApi(params)
    list.value = normalizeRows(res?.records)
    total.value = res?.total || 0
  } catch (e) {
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  page.current = 1
  loadList()
}
function resetSearch() {
  searchForm.title = ''
  searchForm.typeKey = ''
  searchForm.statusKey = ''
  searchForm.dateRange = []
  page.current = 1
  loadList()
}
function handleSizeChange() {
  page.current = 1
  loadList()
}

/* ==================== 增删改 ==================== */
const dialogVisible = ref(false)
const dialogTitle = ref('新建计划')
const formRef = ref()
const submitLoading = ref(false)
const form = reactive({
  planId: null,
  title: '',
  typeKey: '801',
  statusKey: '50',
  startTime: '',
  endTime: '',
  label: '',
  planContent: '',
  planSummary: ''
})

const rules = {
  title: [
    { required: true, message: '请输入计划标题', trigger: 'blur' },
    { min: 2, max: 50, message: '长度在 2 到 50 个字符', trigger: 'blur' }
  ],
  typeKey: [{ required: true, message: '请选择计划类型', trigger: 'change' }],
  statusKey: [{ required: true, message: '请选择计划状态', trigger: 'change' }],
  startTime: [{ required: true, message: '请选择开始时间', trigger: 'change' }],
  endTime: [
    { required: true, message: '请选择结束时间', trigger: 'change' },
    {
      validator: (_, v, cb) => {
        if (!v || !form.startTime) return cb()
        new Date(v) < new Date(form.startTime) ? cb(new Error('结束时间不能早于开始时间')) : cb()
      },
      trigger: 'change'
    }
  ],
  planContent: [
    { required: true, message: '请输入计划内容', trigger: 'blur' },
    { min: 20, message: '计划内容不少于 20 字', trigger: 'blur' }
  ]
}

function resetForm() {
  form.planId = null
  form.title = ''
  form.typeKey = '801'
  form.statusKey = '50'
  form.startTime = ''
  form.endTime = ''
  form.label = ''
  form.planContent = ''
  form.planSummary = ''
  formRef.value?.resetFields()
}

function openAddDialog() {
  dialogTitle.value = '新建计划'
  resetForm()
  dialogVisible.value = true
}

function openEditDialog(row) {
  dialogTitle.value = '编辑计划'
  Object.assign(form, {
    planId: row.planId,
    title: row.title,
    typeKey: row.typeKey,
    statusKey: row.statusKey,
    startTime: row.startTime,
    endTime: row.endTime,
    label: row.label,
    planContent: row.planContent,
    planSummary: row.planSummary
  })
  dialogVisible.value = true
}

async function handleSubmit() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitLoading.value = true
  try {
    const payload = {
      planId: form.planId,
      title: form.title,
      typeKey: form.typeKey,
      statusKey: form.statusKey,
      startTime: form.startTime,
      endTime: form.endTime,
      label: form.label,
      planContent: form.planContent,
      planSummary: form.planSummary,
      userId: userStore.userInfo?.userId,
      deptId: userStore.userInfo?.deptId
    }
    if (form.planId) {
      await planUpdateApi(payload)
      ElMessage.success('修改成功')
    } else {
      await planAddApi(payload)
      ElMessage.success('新增成功')
    }
    dialogVisible.value = false
    loadList()
  } catch (e) {
    ElMessage.error(e?.message || '提交失败')
  } finally {
    submitLoading.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(`确认删除计划【${row.title}】？`, '提示', { type: 'warning' })
    await planDeleteApi(row.planId)
    ElMessage.success('删除成功')
    loadList()
  } catch (e) {
    if (e === 'cancel') return
    ElMessage.error('删除失败')
  }
}

/* ==================== 查看 / 评价 ==================== */
const viewVisible = ref(false)
const viewData = ref({})
function openViewDialog(row) {
  viewData.value = row
  viewVisible.value = true
}

const commentVisible = ref(false)
const commentText = ref('')
const commentLoading = ref(false)
const commentTarget = ref(null)

function openCommentDialog(row) {
  commentTarget.value = row
  commentText.value = ''
  commentVisible.value = true
}

async function submitComment() {
  if (!commentText.value.trim()) {
    ElMessage.warning('请输入评价内容')
    return
  }
  commentLoading.value = true
  try {
    await planCommentApi(commentTarget.value.planId, commentText.value.trim())
    ElMessage.success('评价成功')
    commentVisible.value = false
    loadList()
  } catch (e) {
    ElMessage.error(e?.message || '评价失败')
  } finally {
    commentLoading.value = false
  }
}

onMounted(loadList)
</script>

<style scoped lang="scss">
.mb-16 { margin-bottom: 16px; }
.mt-16 { margin-top: 16px; }
/* 统计带：照首页的四格结构 —— 上下横线、格间竖线、常驻柔光、右侧迷你图 */
.stat-row {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 0;
  margin: 16px 0;
  border-bottom: 1px solid var(--oa-border);
}
.stat-card {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 14px;
  min-height: 118px;
  padding: 12px 24px 22px;
  overflow: hidden;
  animation: stat-rise .5s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i, 0) * 80ms);
  /* 竖线底部留空，不接到下横线 */
  & + & { border-left: 0; }
  & + &::after {
    content: '';
    position: absolute;
    left: 0;
    top: 0;
    bottom: 0;
    width: 1px;
    background: var(--oa-border);
    pointer-events: none;
  }
  /* 首格贴脊线，后三格内容整体右移，与左侧竖线拉开距离 */
  &:first-child { padding-left: 0; }
  & + & { padding-left: 46px; }
}
/* 常驻柔光：用每格自己的色调持续漂移，鼠标不动也有呼吸感 */
.stat-glow {
  position: absolute;
  inset: 0;
  pointer-events: none;
  &::before {
    content: '';
    position: absolute;
    left: -20%;
    top: -55%;
    width: 140%;
    height: 210%;
    background: radial-gradient(closest-side, color-mix(in srgb, var(--tone, #2878f0) 11%, transparent), transparent 72%);
    animation: glow-drift 7s ease-in-out infinite;
    animation-delay: calc(var(--i, 0) * 900ms);
  }
}
@keyframes stat-rise {
  from { opacity: 0; translate: 0 14px; }
  to { opacity: 1; translate: 0 0; }
}
@keyframes glow-drift {
  0% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
  30% { transform: translate3d(13%, -9%, 0) scale(1.2); opacity: 1; }
  62% { transform: translate3d(17%, 5%, 0) scale(1.05); opacity: .74; }
  100% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
}
.stat-icon {
  position: relative;
  z-index: 1;
  width: 46px;
  height: 46px;
  display: grid;
  place-items: center;
  flex: 0 0 auto;
  border-radius: 13px;
  font-size: 22px;
  &.blue { background: #eaf2ff; color: #2878f0; }
  &.amber { background: #fff5e4; color: #e79a24; }
  &.mint { background: #e7f8f3; color: #18aa8a; }
  &.rose { background: #ffedf0; color: #ec6175; }
}
.stat-card .info { position: relative; z-index: 1; min-width: 0; display: grid; }
.stat-card .num { color: var(--oa-text); font-size: 27px; font-weight: 700; line-height: 1.1; font-variant-numeric: tabular-nums; }
.stat-card .title { margin-top: 3px; color: var(--oa-muted); font-size: 13px; }
.stat-viz { position: relative; z-index: 1; margin-left: auto; margin-right: 20px; display: grid; place-items: center; flex: 0 0 auto; padding-left: 10px; }
@media (max-width: 1200px) {
  .stat-row { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .stat-card:nth-child(2n+1) { border-left: 0; }
  .stat-card:nth-child(n+3) { border-top: 1px solid var(--oa-border); }
}
@media (max-width: 720px) {
  .stat-row { grid-template-columns: 1fr; }
  .stat-card { border-left: 0; padding-left: 0; }
  .stat-card + .stat-card { border-top: 1px solid var(--oa-border); }
  .stat-viz { display: none; }
}
.multi-text {
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 200px;
  overflow-y: auto;
}
</style>
