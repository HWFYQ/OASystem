<template>
  <div ref="pageRef" class="rdm-page">
    <div class="ledger-card">
      <div class="ledger-head">
        <div class="ledger-left">
          <span class="ledger-title">项目台账</span>
          <el-tabs v-model="view" class="ledger-tabs" @tab-change="loadList">
            <el-tab-pane label="全部" name="ALL" />
            <el-tab-pane label="我负责的" name="MINE" />
            <el-tab-pane label="我参与的" name="PART" />
            <el-tab-pane label="进行中" name="ACTIVE" />
            <el-tab-pane label="已逾期" name="OVERDUE" />
          </el-tabs>
        </div>
        <div class="ledger-actions">
          <el-button v-if="canManageAll" :disabled="!selected.length" text type="primary" @click="batch('ARCHIVE')">批量归档</el-button>
          <el-button v-if="canManageAll" :disabled="!selected.length" text type="danger" @click="batch('TERMINATE')">批量终止</el-button>
          <el-button v-if="canManageAll" text @click="syncApproval">同步审批</el-button>
          <el-button type="primary" @click="exportCsv">导出</el-button>
          <el-button circle :type="showFilter ? 'primary' : ''" :icon="Search" @click="showFilter = !showFilter" />
          <el-button circle :icon="Refresh" @click="loadList" />
          <el-button circle :icon="FullScreen" @click="toggleFull" />
        </div>
      </div>

      <div v-show="showFilter" class="rdm-toolbar">
        <el-input v-model="query.keyword" placeholder="项目编号 / 项目名称" clearable style="width: 200px" @keyup.enter="loadList" />
        <el-select v-model="query.projectType" placeholder="项目类型" clearable style="width: 150px">
          <el-option v-for="t in options.projectTypes || []" :key="t.value" :label="t.label" :value="t.value" />
        </el-select>
        <el-select v-model="query.priority" placeholder="优先级" clearable style="width: 120px">
          <el-option label="高" value="HIGH" /><el-option label="中" value="MEDIUM" /><el-option label="低" value="LOW" />
        </el-select>
        <el-button type="primary" @click="loadList">搜索</el-button>
        <el-button @click="resetQuery">重置</el-button>
      </div>

      <el-table :data="pagedRows" stripe v-loading="loading" row-key="project_id" class="ledger-table" @selection-change="onSelect">
        <!-- reserve-selection：翻页后仍保留之前勾中的项目，批量操作不受分页影响 -->
        <!-- 只有能操作的项目才允许勾选，避免批量动作带上别人的项目 -->
        <el-table-column type="selection" width="42" reserve-selection :selectable="canSelectRow" />
        <el-table-column prop="project_code" label="项目编号" width="140">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="openDetail(row)">{{ row.project_code }}</el-link>
          </template>
        </el-table-column>
        <el-table-column prop="project_name" label="项目名称" min-width="180" show-overflow-tooltip />
        <el-table-column label="项目类型" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="typeTag(row.project_type)" effect="light">{{ typeLabel(row.project_type) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="优先级" width="80" align="center">
          <template #default="{ row }">
            <span class="priority-cell" :class="'p-' + (row.priority || 'MEDIUM').toLowerCase()">
              <i class="p-dot" />{{ PRI_LABELS[row.priority] || '中' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="项目状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="进度" width="80" align="center">
          <template #default="{ row }">{{ Number(row.progressPercent || 0) }}%</template>
        </el-table-column>
        <el-table-column prop="manager_name" label="项目经理" width="90" />
        <el-table-column prop="team_name" label="所属部门" width="110" />
        <el-table-column prop="owner_name" label="对方单位" min-width="150" show-overflow-tooltip />
        <el-table-column prop="plan_start_date" label="计划开始" width="105" />
        <el-table-column label="计划结束" width="110">
          <template #default="{ row }">
            <span :class="{ 'rdm-danger': row.overdue }">{{ row.plan_end_date || '-' }}</span>
            <el-tag v-if="row.overdue" type="danger" size="small" effect="light" style="margin-left: 4px">逾期</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-tooltip content="详情" placement="top"><el-button link type="primary" :icon="View" @click="openDetail(row)" /></el-tooltip>
            <template v-if="row.canOperate">
              <el-tooltip v-if="row.status === 'ACTIVE'" content="暂停" placement="top"><el-button link type="warning" :icon="VideoPause" @click="changeStatus(row, 'SUSPENDED', '暂停')" /></el-tooltip>
              <el-tooltip v-if="row.status === 'ACTIVE'" content="完成" placement="top"><el-button link type="success" :icon="CircleCheck" @click="changeStatus(row, 'DONE', '完成')" /></el-tooltip>
              <el-tooltip v-if="['ACTIVE','SUSPENDED'].includes(row.status)" content="终止" placement="top"><el-button link type="danger" :icon="CircleClose" @click="changeStatus(row, 'CLOSED', '终止')" /></el-tooltip>
              <el-tooltip v-if="['DONE','SUSPENDED','SETTLING','LOST'].includes(row.status)" content="归档" placement="top"><el-button link type="info" :icon="Box" @click="changeStatus(row, 'ARCHIVED', '归档')" /></el-tooltip>
            </template>
            <el-tooltip v-else content="只有项目负责人或研发部经理可操作" placement="top">
              <span class="readonly-tip">只读</span>
            </el-tooltip>
          </template>
        </el-table-column>
      </el-table>

      <!-- 分页：与考核台账同一套，切页签或改筛选都回到第一页 -->
      <div class="pager">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="rows.length"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next, jumper"
          background />
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Search, FullScreen, View, VideoPause, CircleCheck, CircleClose, Box } from '@element-plus/icons-vue'
import {
  pmsOptionsApi,
  pmsProjectListApi, pmsProjectStatusApi, pmsProjectBatchStatusApi,
  pmsProjectExportApi, pmsSyncApprovalApi
} from '@/api/rdm'

const router = useRouter()
const rows = ref([])
const loading = ref(false)
const options = ref({})
const selected = ref([])
const view = ref('ALL')
const showFilter = ref(true)
const pageRef = ref(null)
const query = reactive({ keyword: '', status: '', projectType: '', priority: '' })

const PRI_LABELS = { HIGH: '高', MEDIUM: '中', LOW: '低' }
const STATUS_LABELS = {
  LEAD: '需求线索', BIDDING: '方案评估', WON: '已立项未启动', SIGNED: '已排期', ACTIVE: '开发中',
  SUSPENDED: '已暂停', DONE: '已交付', SETTLING: '验收中', CLOSED: '已结项', ARCHIVED: '已归档'
}
const TYPE_LABELS = {
  PRODUCT: '产品研发', WEB: 'Web系统', APP: '移动APP', AI: 'AI平台', DATA: '数据中台', EMBEDDED: '嵌入式'
}

const statusLabel = (v) => (options.value.projectStatus || []).find(s => s.value === v)?.label || STATUS_LABELS[v] || v
const statusType = (v) => ({
  ACTIVE: 'success', DONE: 'success', SIGNED: 'primary', WON: 'primary',
  SUSPENDED: 'warning', BIDDING: 'warning', SETTLING: 'warning',
  LEAD: 'info', ARCHIVED: 'info', LOST: 'danger', CLOSED: 'danger'
}[v] || 'primary')
const typeLabel = (v) => (options.value.projectTypes || []).find(t => t.value === v)?.label || TYPE_LABELS[v] || v
const typeTag = (v) => ({ PRODUCT: 'primary', WEB: 'success', APP: 'warning', AI: 'danger', DATA: 'primary', EMBEDDED: 'info' }[v] || 'info')

const page = ref(1)
const size = ref(10)
const pagedRows = computed(() => rows.value.slice((page.value - 1) * size.value, page.value * size.value))
/* 权限标记全部由后端下发：研发部经理 canManageAll=true，其余人按是否项目负责人给 canOperate */
const canManageAll = computed(() => rows.value.some(r => r.canManageAll === true))
const canSelectRow = (row) => row.canOperate === true
watch([rows, size], () => {
  const maxPage = Math.max(1, Math.ceil(rows.value.length / size.value))
  if (page.value > maxPage) page.value = maxPage
})

async function loadList() {
  loading.value = true
  try {
    rows.value = await pmsProjectListApi({ ...query, view: view.value }) || []
  } catch (_) {
    rows.value = rows.value || []
  } finally {
    loading.value = false
  }
  page.value = 1
}

function resetQuery() {
  Object.assign(query, { keyword: '', status: '', projectType: '', priority: '' })
  view.value = 'ALL'
  loadList()
}

function onSelect(sel) { selected.value = sel }

function toggleFull() {
  if (!document.fullscreenElement) pageRef.value?.requestFullscreen?.()
  else document.exitFullscreen?.()
}

async function syncApproval() {
  const res = await pmsSyncApprovalApi()
  ElMessage.success(`已同步 ${res?.handled || 0} 条审批结果`)
  loadList()
}

async function batch(action) {
  const names = { ARCHIVE: '归档', TERMINATE: '终止' }
  await ElMessageBox.confirm(`确认${names[action]}选中的 ${selected.value.length} 个项目？`, '批量操作', { type: 'warning' })
  const res = await pmsProjectBatchStatusApi({ projectIds: selected.value.map(r => r.project_id), action })
  ElMessage.success(`已${names[action]} ${res?.updated || 0} 个项目`)
  loadList()
}

async function changeStatus(row, status, name) {
  await ElMessageBox.confirm(`确认${name}项目「${row.project_name}」？`, name, { type: status === 'CLOSED' ? 'warning' : 'info' })
  await pmsProjectStatusApi(row.project_id, status)
  ElMessage.success(`已${name}`)
  loadList()
}

async function exportCsv() {
  const csv = await pmsProjectExportApi({ ...query, view: view.value })
  const blob = new Blob(['\uFEFF' + (csv || '')], { type: 'text/csv;charset=utf-8' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = `项目台账_${new Date().toISOString().slice(0, 10)}.csv`
  a.click()
  URL.revokeObjectURL(a.href)
}

async function loadOptions() {
  options.value = await pmsOptionsApi() || {}
}

function openDetail(row) {
  router.push({ path: '/rdm/project-detail', query: { id: row.project_id } })
}

onMounted(() => {
  loadOptions().catch(() => {})
  loadList()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.pager { display: flex; justify-content: flex-end; padding: 12px 2px 2px; }
.rdm-page:fullscreen { background: #f0f2f5; overflow: auto; padding: 12px; }
.ledger-card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 4px 12px 12px; }
.ledger-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; padding-top: 4px; }
.ledger-left { display: flex; align-items: center; flex: 1; min-width: 420px; }
.ledger-title { font-size: 15px; font-weight: 600; margin-right: 16px; white-space: nowrap; }
.ledger-tabs { flex: 1; }
.ledger-tabs :deep(.el-tabs__header) { margin-bottom: 0; }
.ledger-tabs :deep(.el-tabs__nav-wrap::after) { display: none; }
.ledger-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 2px; }
.rdm-toolbar { display: flex; gap: 8px; margin: 10px 0; flex-wrap: wrap; }
.ledger-table { width: 100%; }
.ledger-table :deep(th.el-table__cell) { background: #f7f8fa; color: #333; font-weight: 600; }
.priority-cell { display: inline-flex; align-items: center; }
.p-dot { display: inline-block; width: 8px; height: 8px; border-radius: 2px; margin-right: 6px; }
.p-high .p-dot { background: #f56c6c; }
.p-medium .p-dot { background: #e6a23c; }
.p-low .p-dot { background: #909399; }
.rdm-danger { color: #f56c6c; font-weight: 600; }
.readonly-tip { color: #c0c4cc; font-size: 12px; }
</style>
