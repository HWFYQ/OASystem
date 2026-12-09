<template>
  <div class="page-container">
    <div class="page-header">
      <span class="hero-blob hero-blob--1" aria-hidden="true"></span>
      <span class="hero-blob hero-blob--2" aria-hidden="true"></span>
      <span class="hero-blob hero-blob--3" aria-hidden="true"></span>
      <div class="hero-main">
        <div class="hero-title">
          <span class="hero-icon"><el-icon><UserFilled /></el-icon></span>
          <div>
            <h2>员工信息</h2>
            <p>{{ isHr ? '上传后可跟踪管理员审核结果，并查看正式员工信息。' : '查看已确认的正式员工信息。' }}</p>
          </div>
        </div>
        <div class="hero-stats">
          <div class="stat-tile" style="--stagger: 0">
            <span class="stat-tile__icon blue"><el-icon><UserFilled /></el-icon></span>
            <b>{{ displayStats.employees }}</b>
            <span class="stat-tile__label">在册员工</span>
          </div>
          <div class="stat-tile" style="--stagger: 1">
            <span class="stat-tile__icon green"><el-icon><OfficeBuilding /></el-icon></span>
            <b>{{ displayStats.departments }}</b>
            <span class="stat-tile__label">覆盖部门</span>
          </div>
          <div v-if="isHr || isAdmin" class="stat-tile" :class="{ 'stat-tile--action': isHr }" style="--stagger: 2"
            @click="jumpPending">
            <span class="stat-tile__icon amber"><el-icon><Clock /></el-icon></span>
            <b>{{ displayStats.pending }}</b>
            <span class="stat-tile__label">待审核</span>
            <el-icon v-if="isHr || isAdmin" class="stat-tile__arrow"><ArrowRight /></el-icon>
          </div>
        </div>
      </div>
      <div class="header-actions">
        <el-button v-if="isHr" :icon="Download" @click="downloadTemplate">下载模板</el-button>
        <el-button v-if="isHr" type="primary" :icon="Upload" @click="uploadVisible = true">上传员工信息</el-button>
      </div>
    </div>

    <div class="toolbar-band" :class="{ 'toolbar-admin': isAdmin }">
      <el-radio-group v-if="isHr || isAdmin" v-model="filters.status" @change="handleStatusChange">
        <el-radio-button value="PENDING">待管理员审核</el-radio-button>
        <el-radio-button value="REJECTED">已驳回</el-radio-button>
        <el-radio-button value="APPROVED">员工信息列表</el-radio-button>
      </el-radio-group>
      <div class="search-inline">
        <el-input v-model.trim="filters.keyword" clearable placeholder="搜索用户名、工号或姓名" :prefix-icon="Search" @keyup.enter="handleSearch" />
        <el-button :icon="RefreshLeft" title="刷新" @click="loadData" />
      </div>
    </div>

    <div class="employee-workspace">
      <aside v-loading="structureLoading" class="structure-panel" aria-label="员工组织结构图">
        <div class="structure-panel__head">
          <span class="structure-panel__icon"><el-icon><Connection /></el-icon></span>
          <h3>员工结构</h3>
        </div>
        <el-scrollbar class="structure-panel__body">
          <el-tree
            :data="structureTree"
            :props="treeProps"
            node-key="id"
            default-expand-all
            highlight-current
            :current-node-key="selectedEmployeeId ? `employee-${selectedEmployeeId}` : null"
            :expand-on-click-node="false"
            empty-text="暂无员工信息"
            @node-click="handleStructureNodeClick"
          >
            <template #default="{ data }">
              <span class="structure-node">
                <el-icon class="structure-node__icon" :class="{ 'is-member': data.nodeType === 'EMPLOYEE' }">
                  <OfficeBuilding v-if="data.nodeType === 'DEPT'" />
                  <UserFilled v-else />
                </el-icon>
                <span class="structure-node__content">
                  <span class="structure-node__label">{{ data.name }}</span>
                  <small v-if="data.nodeType === 'EMPLOYEE'" class="structure-node__meta">{{ memberMeta(data) }}</small>
                </span>
                <span v-if="data.nodeType === 'DEPT'" class="structure-node__count" :title="`直属 ${data.directEmployeeCount || 0} 人，含下级共 ${data.employeeCount || 0} 人`">
                  {{ data.employeeCount || 0 }}
                </span>
                <el-tooltip v-if="canDeleteEmployee && data.nodeType === 'EMPLOYEE'" content="删除员工档案" placement="top">
                  <el-button class="structure-node__delete" link type="danger" :icon="Delete" aria-label="删除员工档案" @click.stop="removeEmployee(data)" />
                </el-tooltip>
              </span>
            </template>
          </el-tree>
        </el-scrollbar>
      </aside>

      <div class="card-box employee-table-panel">
      <el-table v-loading="loading" :data="rows" border stripe empty-text="暂无员工信息" :row-class-name="employeeRowClassName">
        <el-table-column prop="username" label="用户名" min-width="110" />
        <el-table-column prop="employeeNo" label="工号" min-width="110" />
        <el-table-column prop="realName" label="姓名" min-width="95" />
        <el-table-column prop="gender" label="性别" width="70" align="center" />
        <el-table-column prop="birthDate" label="出生日期" min-width="110" />
        <el-table-column prop="mobile" label="手机号" min-width="125" />
        <el-table-column prop="companyEmail" label="公司邮箱" min-width="190" show-overflow-tooltip />
        <el-table-column prop="personalMail" label="个人邮箱" min-width="190" show-overflow-tooltip />
        <el-table-column prop="homeAddress" label="家庭住址" min-width="180" show-overflow-tooltip />
        <el-table-column prop="idCard" label="身份证号" min-width="170" show-overflow-tooltip />
        <el-table-column prop="deptName" label="部门" min-width="110" />
        <el-table-column prop="positionName" label="职位" min-width="130" />
        <el-table-column prop="hireDate" label="入职日期" min-width="110" />
        <el-table-column label="用工类型" min-width="100" align="center">
          <template #default="{ row }"><el-tag :type="employmentMeta(row.employmentType).type">{{ employmentMeta(row.employmentType).label }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="employmentEnd" label="合同到期时间" min-width="130" />
        <el-table-column label="来源" min-width="130">
          <template #default="{ row }">
            <span>{{ sourceLabel(row.source) }}</span>
            <small v-if="row.submitterName" class="source-user">{{ row.submitterName }}</small>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }"><el-tag :type="statusMeta(row.status).type">{{ statusMeta(row.status).label }}</el-tag></template>
        </el-table-column>
        <el-table-column v-if="filters.status === 'REJECTED'" prop="reviewRemark" label="驳回原因" min-width="180" show-overflow-tooltip />
        <el-table-column v-if="filters.status === 'PENDING' || canDeleteEmployee" label="操作" width="180" fixed="right" align="center">
          <template #default="{ row }">
            <template v-if="isAdmin && filters.status === 'PENDING'">
              <el-button link type="success" :icon="CircleCheck" @click="approve(row)">确认</el-button>
              <el-button link type="danger" :icon="CircleClose" @click="openReject(row)">驳回</el-button>
            </template>
            <el-button v-else-if="isHr && filters.status === 'PENDING'" link type="warning" :icon="RefreshLeft" @click="withdraw(row)">撤销</el-button>
            <el-tooltip v-if="canDeleteEmployee && filters.status !== 'PENDING'" content="删除员工档案" placement="top">
              <el-button link type="danger" :icon="Delete" aria-label="删除员工档案" @click="removeEmployee(row)" />
            </el-tooltip>
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination-wrap">
        <el-pagination v-model:current-page="page.current" v-model:page-size="page.size" :total="page.total"
          :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next" background
          @size-change="loadData" @current-change="loadData" />
      </div>
      </div>
    </div>

    <el-dialog v-model="uploadVisible" title="上传员工信息" width="520px" destroy-on-close @closed="clearFile">
      <el-upload ref="uploadRef" drag :auto-upload="false" :limit="1" accept=".xlsx,.xls" :on-change="onFileChange" :on-remove="clearFile">
        <el-icon class="upload-icon"><UploadFilled /></el-icon>
        <div class="el-upload__text">拖放 Excel 文件到此处，或<em>点击选择</em></div>
        <template #tip><div class="el-upload__tip">请使用系统模板填写，支持 .xlsx 和 .xls，单次上传会整体校验。</div></template>
      </el-upload>
      <el-progress v-if="uploading" :percentage="uploadProgress" class="upload-progress" />
      <template #footer>
        <el-button @click="uploadVisible = false">取消</el-button>
        <el-button type="primary" :loading="uploading" :disabled="!selectedFile" @click="submitUpload">上传并推送</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="rejectVisible" title="驳回员工信息" width="460px" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="审核意见" required>
          <el-input v-model.trim="rejectRemark" type="textarea" :rows="4" maxlength="255" show-word-limit placeholder="请说明需要人事修改的内容" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="reviewLoading" @click="submitReject">确认驳回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowRight, CircleCheck, CircleClose, Clock, Connection, Delete, Download, OfficeBuilding, RefreshLeft, Search, Upload, UploadFilled, UserFilled } from '@element-plus/icons-vue'
import { employeeDeleteApi, employeeImportApi, employeeOverviewApi, employeePageApi, employeeReviewApi, employeeStructureApi, employeeTemplateApi, employeeWithdrawApi } from '@/api/system'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()
const isAdmin = computed(() => userStore.hasRole(1))
const isHr = computed(() => userStore.hasRole(4))
const canDeleteEmployee = computed(() => userStore.hasPermission('system:employee:delete'))
const filters = reactive({ status: 'APPROVED', keyword: '' })
const page = reactive({ current: 1, size: 10, total: 0 })
const rows = ref([])
const loading = ref(false)
const structureLoading = ref(false)
const structureTree = ref([])
const selectedEmployeeId = ref(null)
const treeProps = { label: 'name', children: 'children' }
const uploadVisible = ref(false)
const uploading = ref(false)
const uploadProgress = ref(0)
const selectedFile = ref(null)
const uploadRef = ref()
const rejectVisible = ref(false)
const rejectRemark = ref('')
const reviewLoading = ref(false)
const selected = ref(null)

// ===== 页头统计：真实数据 + 数字滚动动画 =====
const displayStats = reactive({ employees: 0, departments: 0, pending: 0 })
const tweenTimers = {}
function tweenStat(key, to) {
  cancelAnimationFrame(tweenTimers[key])
  const from = displayStats[key] || 0
  if (from === to) { displayStats[key] = to; return }
  const start = performance.now()
  const duration = 650
  const step = now => {
    const p = Math.min(1, (now - start) / duration)
    displayStats[key] = Math.round(from + (to - from) * (1 - Math.pow(1 - p, 3)))
    if (p < 1) tweenTimers[key] = requestAnimationFrame(step)
  }
  tweenTimers[key] = requestAnimationFrame(step)
}
function jumpPending() {
  if (!isHr.value && !isAdmin.value) return
  filters.status = 'PENDING'
  handleStatusChange()
}

const statusMeta = status => ({
  PENDING: { label: '待审核', type: 'warning' },
  APPROVED: { label: '已确认', type: 'success' },
  REJECTED: { label: '已驳回', type: 'danger' }
}[status] || { label: status || '未知', type: 'info' })
const sourceLabel = source => ({
  HR_IMPORT: '人事上传',
  SELF_REGISTER: '注册审批',
  ACCOUNT_SYNC: '账号同步'
}[source] || '系统同步')
const employmentMeta = value => ({
  INTERN: { label: '实习生', type: 'warning' }, PROBATION: { label: '试用', type: 'primary' },
  REGULAR: { label: '正式', type: 'success' }, OUTSOURCED: { label: '外包', type: 'info' }
}[value] || { label: value || '-', type: 'info' })

async function loadData() {
  loading.value = true
  structureLoading.value = true
  try {
    const [data, structure, overview] = await Promise.all([
      employeePageApi({ ...filters, current: page.current, size: page.size }),
      employeeStructureApi({ status: filters.status }),
      employeeOverviewApi()
    ])
    rows.value = data?.records || []
    page.total = Number(data?.total || 0)
    structureTree.value = Array.isArray(structure) ? structure : []
    if (selectedEmployeeId.value && !structureTree.value.some(node => containsEmployee(node, selectedEmployeeId.value))) {
      selectedEmployeeId.value = null
    }
    tweenStat('employees', Number(overview?.employeeTotal || 0))
    tweenStat('departments', Number(overview?.departmentTotal || 0))
    tweenStat('pending', Number(overview?.pendingTotal || 0))
  } finally {
    loading.value = false
    structureLoading.value = false
  }
}

function handleSearch() { page.current = 1; loadData() }
function handleStatusChange() { page.current = 1; loadData() }
function handleStructureNodeClick(data) {
  selectedEmployeeId.value = data.nodeType === 'EMPLOYEE' ? data.employeeId : null
}
function containsEmployee(node, employeeId) {
  if (Number(node.employeeId) === Number(employeeId)) return true
  return Array.isArray(node.children) && node.children.some(child => containsEmployee(child, employeeId))
}
function employeeRowClassName({ row }) {
  return Number(row.employeeId) === Number(selectedEmployeeId.value) ? 'is-selected-employee' : ''
}
function memberMeta(member) {
  return [member.employeeNo, member.positionName].filter(Boolean).join(' | ')
}
function onFileChange(file) { selectedFile.value = file.raw || null }
function clearFile() { selectedFile.value = null; uploadProgress.value = 0; uploadRef.value?.clearFiles() }

async function submitUpload() {
  if (!selectedFile.value) return
  uploading.value = true
  try {
    const count = await employeeImportApi(selectedFile.value, value => { uploadProgress.value = value })
    ElMessage.success(`已上传 ${count} 条员工信息并推送给管理员`)
    uploadVisible.value = false
    filters.status = 'PENDING'
    handleStatusChange()
  } finally { uploading.value = false }
}

async function downloadTemplate() {
  const response = await employeeTemplateApi()
  const url = URL.createObjectURL(response.data)
  const link = document.createElement('a')
  link.href = url
  link.download = '员工信息导入模板.xlsx'
  link.click()
  URL.revokeObjectURL(url)
}

function approve(row) {
  ElMessageBox.confirm(`确认「${row.realName}（${row.employeeNo}）」的信息无误并加入员工信息列表？`, '员工信息审核', {
    type: 'warning', confirmButtonText: '确认入库', cancelButtonText: '取消'
  }).then(async () => {
    await employeeReviewApi(row.employeeId, { approved: true, remark: '信息确认无误' })
    ElMessage.success('已确认并保存至员工信息列表')
    loadData()
  }).catch(() => {})
}

function openReject(row) { selected.value = row; rejectRemark.value = ''; rejectVisible.value = true }
async function submitReject() {
  if (!rejectRemark.value) return ElMessage.warning('请填写驳回原因')
  reviewLoading.value = true
  try {
    await employeeReviewApi(selected.value.employeeId, { approved: false, remark: rejectRemark.value })
    ElMessage.success('员工信息已驳回')
    rejectVisible.value = false
    loadData()
  } finally { reviewLoading.value = false }
}

function removeEmployee(employee) {
  const id = employee.employeeId
  const name = employee.realName || employee.name || '该员工'
  const employeeNo = employee.employeeNo ? `（${employee.employeeNo}）` : ''
  ElMessageBox.confirm(`确定删除「${name}${employeeNo}」的员工档案吗？已关联登录账号的档案不能直接删除。`, '删除员工档案', {
    type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消'
  }).then(async () => {
    await employeeDeleteApi(id)
    ElMessage.success('员工档案已删除')
    if (Number(selectedEmployeeId.value) === Number(id)) selectedEmployeeId.value = null
    await loadData()
  }).catch(() => {})
}

function withdraw(row) {
  ElMessageBox.confirm(`确定撤销「${row.realName}（${row.employeeNo}）」的这条待审核信息吗？撤销后管理员将不再看到该记录。`, '撤销上传', {
    type: 'warning', confirmButtonText: '撤销', cancelButtonText: '取消'
  }).then(async () => {
    await employeeWithdrawApi(row.employeeId)
    ElMessage.success('已撤销该条员工信息')
    loadData()
  }).catch(() => {})
}

onMounted(async () => {
  await userStore.refreshPermissions()
  await loadData()
})
</script>

<style scoped lang="scss">
.page-header {
  position: relative; overflow: hidden;
  display: flex; align-items: center; justify-content: space-between; gap: 20px;
  padding: 20px 24px; margin-bottom: 16px;
  background: linear-gradient(120deg, var(--oa-primary-soft), transparent 46%), var(--oa-surface);
  border: 1px solid var(--oa-border); border-radius: 10px;
}
.page-header h2 { margin: 0; color: var(--oa-text); font-size: 20px; }
.page-header p { margin: 5px 0 0; color: var(--oa-muted); font-size: 13px; }
.hero-blob { position: absolute; border-radius: 50%; filter: blur(46px); opacity: .55; pointer-events: none; }
.hero-blob--1 { top: -70px; right: 8%; width: 240px; height: 240px; background: color-mix(in srgb, var(--oa-primary) 16%, transparent); animation: hero-float 9s ease-in-out infinite alternate; }
.hero-blob--2 { bottom: -90px; right: 26%; width: 200px; height: 200px; background: color-mix(in srgb, var(--oa-success) 13%, transparent); animation: hero-float 11s ease-in-out -3s infinite alternate-reverse; }
.hero-blob--3 { top: -40px; left: 34%; width: 150px; height: 150px; background: color-mix(in srgb, var(--oa-warning) 12%, transparent); animation: hero-float 13s ease-in-out -6s infinite alternate; }
.hero-main { position: relative; min-width: 0; }
.hero-title { display: flex; align-items: center; gap: 12px; }
.hero-icon { width: 44px; height: 44px; flex: 0 0 auto; display: inline-flex; align-items: center; justify-content: center; color: var(--oa-primary); background: var(--oa-primary-soft); border-radius: 10px; font-size: 22px; animation: hero-pop .5s cubic-bezier(.34, 1.56, .64, 1) both; }
.hero-stats { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 14px; }
.stat-tile {
  position: relative; display: inline-flex; align-items: center; gap: 8px;
  padding: 8px 13px; background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 8px;
  animation: hero-rise .55s ease both; animation-delay: calc(var(--stagger) * 90ms + 120ms);
  transition: transform .18s, box-shadow .18s, border-color .18s;
}
.stat-tile:hover { transform: translateY(-2px); border-color: color-mix(in srgb, var(--oa-primary) 35%, var(--oa-border)); box-shadow: 0 8px 18px var(--oa-shadow); }
.stat-tile b { color: var(--oa-text); font-size: 16px; font-variant-numeric: tabular-nums; }
.stat-tile__label { color: var(--oa-muted); font-size: 13px; }
.stat-tile__icon { width: 24px; height: 24px; flex: 0 0 auto; display: inline-flex; align-items: center; justify-content: center; border-radius: 7px; font-size: 14px; }
.stat-tile__icon.blue { color: var(--oa-primary); background: var(--oa-primary-soft); }
.stat-tile__icon.green { color: var(--oa-success); background: color-mix(in srgb, var(--oa-success) 11%, transparent); }
.stat-tile__icon.amber { color: var(--oa-warning); background: color-mix(in srgb, var(--oa-warning) 12%, transparent); }
.stat-tile--action { cursor: pointer; }
.stat-tile__arrow { color: var(--oa-muted); font-size: 13px; transition: transform .18s, color .18s; }
.stat-tile--action:hover .stat-tile__arrow { transform: translateX(3px); color: var(--oa-primary); }
@keyframes hero-float { from { transform: translate3d(0, 0, 0) scale(1); } to { transform: translate3d(26px, 18px, 0) scale(1.08); } }
@keyframes hero-rise { from { opacity: 0; transform: translateY(10px); } to { opacity: 1; transform: translateY(0); } }
@keyframes hero-pop { from { opacity: 0; transform: scale(.6); } to { opacity: 1; transform: scale(1); } }
@media (prefers-reduced-motion: reduce) {
  .hero-blob, .stat-tile, .hero-icon { animation: none; }
}
.header-actions, .search-inline, .toolbar-band { display: flex; align-items: center; gap: 10px; }
.toolbar-band { justify-content: space-between; margin-bottom: 16px; }
.search-inline .el-input { width: 240px; }
.employee-workspace { display: grid; grid-template-columns: 276px minmax(0, 1fr); gap: 16px; align-items: stretch; }
.structure-panel { min-height: 560px; background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 8px; overflow: hidden; }
.structure-panel__head { height: 58px; display: flex; align-items: center; gap: 10px; padding: 0 16px; border-bottom: 1px solid var(--oa-border); }
.structure-panel__head h3 { margin: 0; color: var(--oa-text); font-size: 15px; font-weight: 600; }
.structure-panel__icon { width: 28px; height: 28px; display: inline-flex; align-items: center; justify-content: center; color: var(--oa-primary); background: var(--oa-primary-soft); border-radius: 6px; }
.structure-panel__body { height: calc(100vh - 248px); min-height: 460px; padding: 12px 10px; }
.structure-node { width: 100%; min-width: 0; display: inline-flex; align-items: center; gap: 8px; padding-right: 2px; }
.structure-node__icon { flex: 0 0 auto; color: var(--oa-primary); font-size: 16px; }
.structure-node__icon.is-member { color: var(--oa-success); }
.structure-node__content { min-width: 0; flex: 1; display: flex; flex-direction: column; line-height: 17px; }
.structure-node__label, .structure-node__meta { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.structure-node__meta { color: var(--oa-muted); font-size: 11px; }
.structure-node__count {
  flex: 0 0 auto; min-width: 24px; height: 18px; padding: 0 5px;
  display: inline-flex; align-items: center; justify-content: center;
  color: var(--oa-muted); font-size: 11px; font-variant-numeric: tabular-nums;
  background: var(--oa-surface-muted); border: 1px solid var(--oa-border); border-radius: 4px;
}
.structure-node__delete { flex: 0 0 auto; width: 26px; height: 26px; padding: 0; opacity: 0; }
.structure-node:hover .structure-node__delete { opacity: 1; }
.employee-table-panel { min-width: 0; }
.pagination-wrap { display: flex; justify-content: center; margin-top: 18px; }
.upload-icon { margin-bottom: 12px; color: #409eff; font-size: 54px; }
.upload-progress { margin-top: 18px; }
.source-user { display: block; margin-top: 2px; color: #8a94a8; }
:deep(.structure-panel .el-tree) { --el-tree-node-hover-bg-color: var(--oa-hover); background: transparent; color: var(--oa-text); }
:deep(.structure-panel .el-tree-node__content) { height: 42px; border-radius: 5px; }
:deep(.structure-panel .el-tree-node__content:hover),
:deep(.structure-panel .el-tree-node:focus > .el-tree-node__content) { background: var(--oa-hover); color: var(--oa-text); }
:deep(.structure-panel .el-tree-node.is-current > .el-tree-node__content) { background: var(--oa-primary-soft); color: var(--oa-primary); font-weight: 600; }
:deep(.employee-table-panel .el-table .is-selected-employee > td) { background: var(--oa-primary-soft) !important; }
@media (max-width: 760px) {
  .page-header, .toolbar-band { align-items: stretch; flex-direction: column; }
  .header-actions, .search-inline, .search-inline .el-input { width: 100%; }
}
@media (max-width: 1080px) {
  .employee-workspace { grid-template-columns: 1fr; }
  .structure-panel { min-height: 250px; }
  .structure-panel__body { height: 230px; min-height: 0; }
}
</style>
