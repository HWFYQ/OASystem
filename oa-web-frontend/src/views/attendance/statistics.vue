<template>
  <div class="page-container attendance-statistics-page">
    <div class="page-header">
      <div>
        <h2>打卡统计</h2>
        <p>按人汇总考勤数据，快速发现异常考勤</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" circle title="刷新" @click="loadAll" />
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
          <el-input v-model="deptKeyword" prefix-icon="Search" clearable placeholder="请输入部门名称" class="tree-search" />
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
        <div class="overview-row">
          <div v-for="(c, i) in cards" :key="i" class="overview-card card-box">
            <div class="card-label">{{ c.label }}</div>
            <div class="card-value" :style="{ color: c.color }">{{ overview[c.key] ?? 0 }}</div>
          </div>
        </div>

        <div class="filter-panel card-box">
          <el-form :inline="true" :model="filters" @submit.prevent="loadPage">
            <el-form-item label="用户姓名">
              <el-input v-model="filters.userName" clearable placeholder="请输入用户姓名" @keyup.enter="loadPage" />
            </el-form-item>
            <el-form-item label="打卡日期">
              <el-date-picker v-model="dateRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" @change="onDateChange" />
            </el-form-item>
            <el-form-item label="仅看异常">
              <el-select v-model="filters.onlyAbnormal" placeholder="全部" style="width:120px" @change="loadPage">
                <el-option label="全部" :value="false" />
                <el-option label="仅异常" :value="true" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button @click="resetFilters">重置</el-button>
              <el-button type="primary" :icon="Search" @click="loadPage">查询</el-button>
            </el-form-item>
          </el-form>
        </div>

        <div class="toolbar card-box">
          <div class="toolbar-left">
            <el-button v-if="can('attendance:statistics:export')" :icon="Download" @click="exportFile">导出</el-button>
          </div>
          <span class="result-count">
            共 {{ total }} 人
            <template v-if="selectedNodeName">· 已筛选：{{ selectedNodeName }}</template>
          </span>
        </div>

        <div class="table-panel card-box">
          <el-table v-loading="loading" :data="rows" border stripe>
            <el-table-column prop="userRealname" label="员工" width="120" />
            <el-table-column prop="deptName" label="部门" min-width="120" show-overflow-tooltip />
            <el-table-column prop="expectedWorkdays" label="应出勤天" width="100" align="center" />
            <el-table-column prop="attendDays" label="出勤天" width="90" align="center" />
            <el-table-column prop="absentDays" label="缺勤天" width="90" align="center" />
            <el-table-column prop="lateCount" label="迟到" width="80" align="center" />
            <el-table-column prop="earlyLeaveCount" label="早退" width="80" align="center" />
            <el-table-column prop="missingCardCount" label="缺卡" width="80" align="center" />
            <el-table-column prop="abnormalTotal" label="异常合计" width="100" align="center" />
            <el-table-column label="异常摘要" min-width="160" show-overflow-tooltip>
              <template #default="{ row }">
                <el-tag v-if="row.abnormalSummary === '正常'" type="success" size="small">正常</el-tag>
                <span v-else>{{ row.abnormalSummary }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="120" fixed="right" align="center">
              <template #default="{ row }">
                <el-button link type="primary" :icon="View" @click="viewDetail(row)">查看明细</el-button>
              </template>
            </el-table-column>
            <template #empty><el-empty description="暂无统计数据" /></template>
          </el-table>
          <div class="pagination">
            <el-pagination v-model:current-page="page.current" v-model:page-size="page.size" layout="total, sizes, prev, pager, next" :total="total" :page-sizes="[10,20,50,100]" @current-change="loadPage" @size-change="loadPage" />
          </div>
        </div>
      </div>
    </div>

    <el-dialog v-model="detail.visible" title="个人考勤明细" width="900px" destroy-on-close>
      <div class="detail-header">
        <span><b>{{ detail.userName }}</b>（{{ detail.deptName }}）</span>
        <span class="detail-range">{{ filters.startDate }} 至 {{ filters.endDate }}</span>
      </div>
      <el-table :data="detail.rows" border stripe max-height="400">
        <el-table-column prop="attendDate" label="打卡日期" width="120" />
        <el-table-column prop="weekOfday" label="星期" width="90" align="center" />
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
        <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip />
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, watch, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Search, Download, Refresh, FullScreen, View, OfficeBuilding, UserFilled, Connection } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { employeeStructureApi } from '@/api/system'
import {
  attendanceStatisticsOverviewApi,
  attendanceStatisticsPageApi,
  attendanceStatisticsExportApi,
  attendanceStatisticsDetailApi
} from '@/api/attendance'

const userStore = useUserStore()
const can = code => userStore.hasPermission(code)

const deptTree = ref([])
const deptKeyword = ref('')
const deptTreeRef = ref()
const rows = ref([])
const total = ref(0)
const loading = ref(false)
const overview = ref({})
const dateRange = ref([])
const filters = reactive({ userName: '', startDate: '', endDate: '', onlyAbnormal: false, deptId: null, userId: null })
const selectedNodeName = ref('')
const page = reactive({ current: 1, size: 20 })

const detail = reactive({ visible: false, userName: '', deptName: '', rows: [] })

const cards = [
  { label: '统计人数', key: 'statUsers', color: '#409EFF' },
  { label: '异常人数', key: 'abnormalUsers', color: '#F56C6C' },
  { label: '迟到次数', key: 'lateCount', color: '#E6A23C' },
  { label: '早退次数', key: 'earlyLeaveCount', color: '#67C23A' },
  { label: '缺卡次数', key: 'missingCardCount', color: '#909399' },
  { label: '记录条数', key: 'recordCount', color: '#409EFF' }
]

watch(deptKeyword, (val) => deptTreeRef.value?.filter(val))

async function loadAll () {
  await loadOverview()
  await loadPage()
}

async function loadOverview () {
  try {
    overview.value = await attendanceStatisticsOverviewApi(cleanParams({ ...filters })) || {}
  } catch (e) { overview.value = {} }
}

async function loadPage () {
  loading.value = true
  try {
    const data = await attendanceStatisticsPageApi({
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
  loadAll()
}

function onDateChange (val) {
  filters.startDate = val?.[0] || ''
  filters.endDate = val?.[1] || ''
}

function resetFilters () {
  Object.assign(filters, { userName: '', startDate: '', endDate: '', onlyAbnormal: false, deptId: null, userId: null })
  selectedNodeName.value = ''
  dateRange.value = []
  deptTreeRef.value?.setCurrentKey(null)
  page.current = 1
  loadAll()
}

async function exportFile () {
  try {
    await attendanceStatisticsExportApi(cleanParams({ ...filters }))
    ElMessage.success('导出成功')
  } catch (e) { ElMessage.error(e.message || '导出失败') }
}

async function viewDetail (row) {
  if (!filters.startDate || !filters.endDate) {
    ElMessage.warning('请先选择打卡日期范围')
    return
  }
  const userId = row.userId ?? row.user_id
  if (!userId) {
    ElMessage.warning('缺少员工ID，无法查看明细')
    return
  }
  try {
    detail.rows = await attendanceStatisticsDetailApi({
      userId,
      startDate: filters.startDate,
      endDate: filters.endDate
    })
    detail.userName = row.userRealname
    detail.deptName = row.deptName
    detail.visible = true
  } catch (e) {
    ElMessage.error(e.message || '查询明细失败')
  }
}

function statusType (key) {
  if (key == null) return 'info'
  if (key === 10) return 'success'
  if (key === 11) return 'warning'
  if (key === 12) return 'danger'
  return 'info'
}

function fullscreen () {
  document.querySelector('.attendance-statistics-page')?.requestFullscreen?.()
}

onMounted(() => {
  const now = new Date()
  const start = new Date(now.getFullYear(), now.getMonth(), 1)
  const end = new Date()
  filters.startDate = formatDate(start)
  filters.endDate = formatDate(end)
  dateRange.value = [filters.startDate, filters.endDate]
  loadDepts()
  loadAll()
})

function formatDate (d) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function cleanParams (obj) {
  return Object.fromEntries(Object.entries(obj).filter(([_, v]) => v !== null && v !== undefined && v !== ''))
}
</script>

<style scoped>
.attendance-statistics-page { min-height: 100%; }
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
.overview-row { display: grid; grid-template-columns: repeat(6, 1fr); gap: 14px; margin-bottom: 14px; }
.overview-card { padding: 14px 12px; }
.card-label { color: var(--oa-muted); font-size: 13px; margin-bottom: 6px; }
.card-value { font-size: 22px; font-weight: 600; }
.filter-panel { padding: 15px 16px 2px; margin-bottom: 14px; }
.filter-panel :deep(.el-form-item) { margin-bottom: 13px; }
.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; padding: 10px 12px; }
.toolbar-left { display: flex; align-items: center; gap: 8px; }
.result-count { color: var(--oa-muted); font-size: 13px; }
.table-panel { padding: 0 12px 12px; }
.table-panel :deep(.el-table) { border-left: 0; border-right: 0; }
.table-panel :deep(.el-table th.el-table__cell) { background: var(--oa-surface-muted); color: var(--oa-muted); }
.table-panel :deep(.el-table td.el-table__cell) { color: var(--oa-text); }
.pagination { display: flex; justify-content: flex-end; padding-top: 12px; }
.detail-header { display: flex; justify-content: space-between; margin-bottom: 12px; color: var(--oa-text); }
.detail-range { color: var(--oa-muted); }
</style>
