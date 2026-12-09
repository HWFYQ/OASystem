<template>
  <div class="page-container attendance-record-page">
    <div class="page-header">
      <div>
        <h2>打卡记录</h2>
        <p>人事专员可查看、新增、编辑、导入和导出员工考勤打卡记录</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" circle title="刷新" @click="loadPage" />
        <el-button :icon="FullScreen" circle title="全屏" @click="fullscreen" />
      </div>
    </div>

    <div class="main-layout">
      <aside class="structure-panel" aria-label="员工组织结构图">
        <div class="structure-panel__head">
          <span class="structure-panel__icon"><el-icon><Connection /></el-icon></span>
          <h3>员工结构</h3>
        </div>
        <el-scrollbar class="structure-panel__body">
          <el-input v-model="deptKeyword" prefix-icon="Search" clearable placeholder="请输入部门或员工名称" class="tree-search" />
          <el-tree
            ref="deptTreeRef"
            :data="deptTree"
            :props="{ label: 'name', children: 'children' }"
            :filter-node-method="filterDept"
            node-key="id"
            default-expand-all
            highlight-current
            :expand-on-click-node="false"
            @node-click="handleNodeClick"
          >
            <template #default="{ data }">
              <span class="structure-node">
                <el-icon class="structure-node__icon" :class="{ 'is-member': data.nodeType === 'EMPLOYEE' }">
                  <OfficeBuilding v-if="data.nodeType === 'DEPT'" />
                  <UserFilled v-else />
                </el-icon>
                <span class="structure-node__content">
                  <span class="structure-node__label">{{ data.name }}</span>
                  <small v-if="data.nodeType === 'EMPLOYEE'" class="structure-node__meta">{{ nodeMeta(data) }}</small>
                </span>
              </span>
            </template>
          </el-tree>
        </el-scrollbar>
      </aside>
      <div class="right-panel">
        <div class="filter-panel card-box">
          <el-form :inline="true" :model="filters" @submit.prevent="loadPage">
            <el-form-item label="用户姓名">
              <el-input v-model="filters.userName" clearable placeholder="请输入用户姓名" @keyup.enter="loadPage" />
            </el-form-item>
            <el-form-item label="打卡日期">
              <el-date-picker v-model="dateRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" @change="onDateChange" />
            </el-form-item>
            <el-form-item label="签到状态">
              <el-select v-model="filters.amStatus" clearable placeholder="全部" style="width:120px">
                <el-option label="正常" value="10" />
                <el-option label="迟到" value="11" />
                <el-option label="缺卡" value="13" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button @click="resetFilters">重置</el-button>
              <el-button type="primary" :icon="Search" @click="loadPage">搜索</el-button>
            </el-form-item>
          </el-form>
        </div>

        <div class="toolbar card-box">
          <div class="toolbar-left">
            <el-button v-if="can('attendance:record:create')" type="primary" :icon="Plus" @click="openCreate">新增</el-button>
            <el-button v-if="can('attendance:record:export')" :icon="Download" @click="exportFile">导出</el-button>
            <el-upload
              v-if="can('attendance:record:import')"
              class="inline-upload"
              action="#"
              :show-file-list="false"
              :http-request="importFile"
              accept=".csv,.xlsx,.xls"
            >
              <el-button :icon="Upload">导入外部考勤数据</el-button>
            </el-upload>
            <el-button v-if="can('attendance:record:delete')" :disabled="!selected.length" :icon="Delete" @click="batchDelete">批量删除</el-button>
          </div>
          <span class="result-count">
            共 {{ total }} 条
            <template v-if="selectedNodeName">· 已筛选：{{ selectedNodeName }}</template>
          </span>
        </div>

        <div class="table-panel card-box">
          <el-table v-loading="loading" :data="rows" border stripe @selection-change="selected = $event">
            <el-table-column v-if="can('attendance:record:delete')" type="selection" width="48" />
            <el-table-column prop="userRealname" label="用户姓名" width="110" />
            <el-table-column prop="userName" label="登录账号" width="140" />
            <el-table-column prop="attendDate" label="打卡日期" width="120" />
            <el-table-column prop="weekOfday" label="星期" width="90" align="center" />
            <el-table-column label="年度周" width="120" align="center">
              <template #default="{ row }">{{ yearWeek(row.attendDate) }}</template>
            </el-table-column>
            <el-table-column prop="amTime" label="签到时间" width="110" align="center" />
            <el-table-column label="签到状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag :type="statusType(row.amStatusKey)" size="small">{{ row.amStatusText }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="pmTime" label="签退时间" width="110" align="center" />
            <el-table-column label="签退状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag :type="statusType(row.pmStatusKey)" size="small">{{ row.pmStatusText }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="deptName" label="部门" min-width="120" show-overflow-tooltip />
            <el-table-column label="操作" width="160" fixed="right" align="center">
              <template #default="{ row }">
                <el-button v-if="can('attendance:record:update')" link type="primary" :icon="Edit" @click="openEdit(row)">修改</el-button>
                <el-button v-if="can('attendance:record:delete')" link type="danger" :icon="Delete" @click="remove(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty><el-empty description="暂无打卡记录" /></template>
          </el-table>
          <div class="pagination">
            <el-pagination v-model:current-page="page.current" v-model:page-size="page.size" layout="total, sizes, prev, pager, next" :total="total" :page-sizes="[10,20,50,100]" @current-change="loadPage" @size-change="loadPage" />
          </div>
        </div>
      </div>
    </div>

    <el-dialog v-model="dialog.visible" :title="dialog.mode === 'create' ? '新增打卡记录' : '编辑打卡记录'" width="560px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="员工" prop="userId">
          <el-select v-if="dialog.visible" v-model="form.userId" filterable clearable placeholder="请选择员工" style="width:100%">
            <el-option v-for="opt in userOptions" :key="opt.value" :label="opt.label" :value="opt.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="打卡日期" prop="attendDate">
          <el-date-picker v-model="form.attendDate" type="date" value-format="YYYY-MM-DD" placeholder="请选择打卡日期" style="width:100%" />
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="签到时间">
              <el-time-picker v-model="form.amTime" value-format="HH:mm:ss" placeholder="签到时间" style="width:100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="签到状态">
              <el-select v-model="form.amStatus" placeholder="请选择" style="width:100%">
                <el-option label="正常" value="10" />
                <el-option label="迟到" value="11" />
                <el-option label="缺卡" value="13" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="签退时间">
              <el-time-picker v-model="form.pmTime" value-format="HH:mm:ss" placeholder="签退时间" style="width:100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="签退状态">
              <el-select v-model="form.pmStatus" placeholder="请选择" style="width:100%">
                <el-option label="正常" value="10" />
                <el-option label="早退" value="12" />
                <el-option label="缺卡" value="13" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="255" placeholder="请输入备注" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.loading" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, Edit, Delete, Download, Upload, Refresh, FullScreen, OfficeBuilding, UserFilled, Connection } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { employeeStructureApi } from '@/api/system'
import { workspaceUsersApi } from '@/api/system'
import {
  attendanceRecordPageApi,
  attendanceRecordCreateApi,
  attendanceRecordUpdateApi,
  attendanceRecordDeleteApi,
  attendanceRecordBatchDeleteApi,
  attendanceRecordExportApi,
  attendanceRecordImportApi
} from '@/api/attendance'

const userStore = useUserStore()
const can = code => userStore.hasPermission(code)

const rows = ref([])
const selected = ref([])
const total = ref(0)
const loading = ref(false)
const deptTree = ref([])
const deptKeyword = ref('')
const deptTreeRef = ref()
const userOptions = ref([])
const dateRange = ref([])
const filters = reactive({ userName: '', startDate: '', endDate: '', amStatus: '', deptId: null, userId: null })
const selectedNodeName = ref('')
const page = reactive({ current: 1, size: 20 })

const dialog = reactive({ visible: false, mode: 'create', loading: false, targetId: null })
const formRef = ref()
const form = reactive({ userId: null, attendDate: '', amTime: '', pmTime: '', amStatus: '10', pmStatus: '10', remark: '' })
const rules = {
  userId: [{ required: true, message: '请选择员工', trigger: 'change' }],
  attendDate: [{ required: true, message: '请选择打卡日期', trigger: 'change' }]
}

watch(deptKeyword, (val) => deptTreeRef.value?.filter(val))

function cleanParams (obj) {
  return Object.fromEntries(Object.entries(obj).filter(([_, v]) => v !== null && v !== undefined && v !== ''))
}

async function loadPage () {
  loading.value = true
  try {
    const data = await attendanceRecordPageApi({
      ...cleanParams({ ...filters }),
      current: page.current,
      size: page.size
    })
    rows.value = data.records || []
    total.value = data.total || 0
  } finally {
    loading.value = false
  }
}

async function loadDepts () {
  try {
    const res = await employeeStructureApi({ status: 'APPROVED' })
    deptTree.value = Array.isArray(res) ? res : []
  } catch (e) { deptTree.value = [] }
}

async function loadUsers () {
  try {
    const res = await workspaceUsersApi()
    const raw = res?.members || res?.records || res || []
    const list = Array.isArray(raw) ? raw : (Array.isArray(res?.data?.members) ? res.data.members : [])
    userOptions.value = list.map(u => ({ label: `${u.userRealname || u.userName}（${u.userName}）`, value: u.userId }))
  } catch (e) { userOptions.value = [] }
}

function filterDept (value, data) {
  if (!value) return true
  return data.name?.includes(value)
}

function nodeMeta (data) {
  return [data.employeeNo, data.positionName].filter(Boolean).join(' | ')
}

function handleNodeClick (data) {
  if (data.nodeType === 'EMPLOYEE') {
    filters.userId = data.userId ?? null
    filters.deptId = null
  } else {
    filters.deptId = data.deptId ?? null
    filters.userId = null
  }
  selectedNodeName.value = data.name || ''
  page.current = 1
  loadPage()
}

function onDateChange (val) {
  filters.startDate = val?.[0] || ''
  filters.endDate = val?.[1] || ''
}

function resetFilters () {
  Object.assign(filters, { userName: '', startDate: '', endDate: '', amStatus: '', deptId: null, userId: null })
  selectedNodeName.value = ''
  dateRange.value = []
  deptTreeRef.value?.setCurrentKey(null)
  page.current = 1
  loadPage()
}

function openCreate () {
  dialog.targetId = null
  Object.assign(form, { userId: null, attendDate: '', amTime: '', pmTime: '', amStatus: '10', pmStatus: '10', remark: '' })
  dialog.mode = 'create'
  dialog.visible = true
}

function openEdit (row) {
  dialog.targetId = row.attendId
  Object.assign(form, {
    userId: row.userId,
    attendDate: row.attendDate,
    amTime: row.amTime || '',
    pmTime: row.pmTime || '',
    amStatus: String(row.amStatusKey ?? '13'),
    pmStatus: String(row.pmStatusKey ?? '13'),
    remark: row.remark || ''
  })
  dialog.mode = 'edit'
  dialog.visible = true
}

async function submitForm () {
  if (!(await formRef.value?.validate().catch(() => false))) return
  dialog.loading = true
  try {
    const payload = {
      userId: form.userId,
      attendDate: form.attendDate,
      amTime: form.amTime || null,
      pmTime: form.pmTime || null,
      amStatus: form.amStatus || null,
      pmStatus: form.pmStatus || null,
      remark: form.remark
    }
    if (dialog.mode === 'create') {
      await attendanceRecordCreateApi(payload)
      ElMessage.success('新增成功')
    } else {
      await attendanceRecordUpdateApi(dialog.targetId, payload)
      ElMessage.success('保存成功')
    }
    dialog.visible = false
    await loadPage()
  } finally {
    dialog.loading = false
  }
}

async function remove (row) {
  try {
    await ElMessageBox.confirm(`确认删除「${row.userRealname}」${row.attendDate} 的打卡记录吗？`, '提示', { type: 'warning' })
    await attendanceRecordDeleteApi(row.attendId)
    ElMessage.success('删除成功')
    await loadPage()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '删除失败')
  }
}

async function batchDelete () {
  try {
    await ElMessageBox.confirm(`确认删除选中的 ${selected.value.length} 项吗？`, '提示', { type: 'warning' })
    await attendanceRecordBatchDeleteApi(selected.value.map(r => r.attendId))
    selected.value = []
    ElMessage.success('删除成功')
    await loadPage()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '删除失败')
  }
}

async function exportFile () {
  try {
    await attendanceRecordExportApi(cleanParams({ ...filters }))
    ElMessage.success('导出成功')
  } catch (e) { ElMessage.error(e.message || '导出失败') }
}

async function importFile (options) {
  try {
    const fd = new FormData()
    fd.append('file', options.file)
    const res = await attendanceRecordImportApi(fd)
    ElMessage.success(`导入成功 ${res.imported || 0}/${res.total || 0} 条`)
    await loadPage()
  } catch (e) { ElMessage.error(e.message || '导入失败') }
}

function statusType (key) {
  if (key == null) return 'info'
  if (key === 10) return 'success'
  if (key === 11) return 'warning'
  if (key === 12) return 'danger'
  return 'info'
}

function yearWeek (dateStr) {
  if (!dateStr) return ''
  const d = new Date(dateStr)
  if (isNaN(d.getTime())) return ''
  d.setHours(0, 0, 0, 0)
  d.setDate(d.getDate() + 4 - (d.getDay() || 7))
  const yearStart = new Date(d.getFullYear(), 0, 1)
  const weekNo = Math.ceil((((d - yearStart) / 86400000) + 1) / 7)
  return `${d.getFullYear()}年第${weekNo}周`
}

function fullscreen () {
  document.querySelector('.attendance-record-page')?.requestFullscreen?.()
}

onMounted(() => {
  loadDepts()
  loadUsers()
  loadPage()
})
</script>

<style scoped>
.attendance-record-page { min-height: 100%; }
.page-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; }
.page-header h2 { margin: 0; color: var(--oa-text); font-size: 20px; }
.page-header p { margin: 6px 0 0; color: var(--oa-muted); font-size: 13px; }
.header-actions { display: flex; gap: 8px; }
.main-layout { display: grid; grid-template-columns: 276px minmax(0, 1fr); gap: 16px; align-items: stretch; }
.structure-panel { min-height: 560px; background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 8px; overflow: hidden; }
.structure-panel__head { height: 58px; display: flex; align-items: center; gap: 10px; padding: 0 16px; border-bottom: 1px solid var(--oa-border); }
.structure-panel__head h3 { margin: 0; color: var(--oa-text); font-size: 15px; font-weight: 600; }
.structure-panel__icon { width: 28px; height: 28px; display: inline-flex; align-items: center; justify-content: center; color: var(--oa-primary); background: var(--oa-primary-soft); border-radius: 6px; }
.structure-panel__body { height: calc(100vh - 248px); min-height: 460px; padding: 12px 10px; }
.structure-panel__body .tree-search { margin-bottom: 10px; }
.structure-node { width: 100%; min-width: 0; display: inline-flex; align-items: center; gap: 8px; padding-right: 2px; }
.structure-node__icon { flex: 0 0 auto; color: var(--oa-primary); font-size: 16px; }
.structure-node__icon.is-member { color: var(--oa-success); }
.structure-node__content { min-width: 0; flex: 1; display: flex; flex-direction: column; line-height: 17px; }
.structure-node__label, .structure-node__meta { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.structure-node__meta { color: var(--oa-muted); font-size: 11px; }
:deep(.structure-panel .el-tree) { --el-tree-node-hover-bg-color: var(--oa-hover); background: transparent; color: var(--oa-text); }
:deep(.structure-panel .el-tree-node__content) { height: 42px; border-radius: 5px; }
:deep(.structure-panel .el-tree-node.is-current > .el-tree-node__content) { background: var(--oa-primary-soft); color: var(--oa-primary); font-weight: 600; }
.right-panel { flex: 1; min-width: 0; }
.card-box { background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 6px; box-shadow: 0 2px 8px var(--oa-shadow); }
.filter-panel { padding: 15px 16px 2px; margin-bottom: 14px; }
.filter-panel :deep(.el-form-item) { margin-bottom: 13px; }
.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; padding: 10px 12px; }
.toolbar-left { display: flex; align-items: center; gap: 8px; }
.inline-upload { display: inline-block; }
.result-count { color: var(--oa-muted); font-size: 13px; }
.table-panel { padding: 0 12px 12px; }
.table-panel :deep(.el-table) { border-left: 0; border-right: 0; }
.table-panel :deep(.el-table th.el-table__cell) { background: var(--oa-surface-muted); color: var(--oa-muted); }
.table-panel :deep(.el-table td.el-table__cell) { color: var(--oa-text); }
.pagination { display: flex; justify-content: flex-end; padding-top: 12px; }
</style>
