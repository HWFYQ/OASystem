<template>
  <div class="page-container attendance-verify-page">
    <div class="page-header">
      <div>
        <h2>定位核验</h2>
        <p>员工打卡未通过位置校验时自动生成核验单，由人事专员核验；系统管理员仅可查看，不做业务操作</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" circle title="刷新" @click="loadAll" />
      </div>
    </div>

    <div class="stats-row">
      <div class="stat-card">
        <span class="stat-label">待核验</span>
        <b class="stat-num">{{ stats.pendingCount ?? 0 }}</b>
      </div>
      <div class="stat-card" :class="{ 'is-warn': (stats.overdueCount ?? 0) > 0 }">
        <span class="stat-label">超期未核验</span>
        <b class="stat-num">{{ stats.overdueCount ?? 0 }}</b>
      </div>
      <div class="stat-card">
        <span class="stat-label">核验通过</span>
        <b class="stat-num">{{ stats.passedCount ?? 0 }}</b>
      </div>
      <div class="stat-card">
        <span class="stat-label">核验未通过</span>
        <b class="stat-num">{{ stats.rejectedCount ?? 0 }}</b>
      </div>
    </div>

    <el-alert
      v-if="(stats.overdueCount ?? 0) > 0"
      type="warning"
      show-icon
      :closable="false"
      class="overdue-alert"
    >
      <template #title>
        有 {{ stats.overdueCount }} 条核验单挂起超过 {{ stats.overdueDays }} 天仍未处理，请尽快核验
      </template>
    </el-alert>

    <div v-if="!canHandle" class="readonly-tip-bar">
      <el-icon><InfoFilled /></el-icon>
      <span>当前账号为只读权限，可查看核验单但无法执行核验操作</span>
    </div>

    <div class="filter-panel card-box">
      <el-form :inline="true" :model="filters" @submit.prevent="loadPage">
        <el-form-item label="员工姓名">
          <el-input v-model="filters.userName" clearable placeholder="姓名或账号" @keyup.enter="loadPage" />
        </el-form-item>
        <el-form-item label="打卡日期">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            @change="onDateChange"
          />
        </el-form-item>
        <el-form-item label="核验状态">
          <el-select v-model="filters.status" clearable placeholder="全部" style="width:140px">
            <el-option label="待核验" value="PENDING" />
            <el-option label="核验通过" value="PASSED" />
            <el-option label="核验未通过" value="REJECTED" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button @click="resetFilters">重置</el-button>
          <el-button type="primary" :icon="Search" @click="loadPage">搜索</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="table-panel card-box">
      <el-table v-loading="loading" :data="rows" border stripe :row-class-name="rowClass">
        <el-table-column prop="userRealname" label="员工" width="100" />
        <el-table-column prop="deptName" label="部门" width="140" show-overflow-tooltip />
        <el-table-column prop="attendDate" label="打卡日期" width="120" />
        <el-table-column label="班次" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.punchType === 'PM' ? 'warning' : 'success'">{{ row.punchTypeName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="punchTime" label="打卡时间" width="100" align="center">
          <template #default="{ row }">{{ row.punchTime || '—' }}</template>
        </el-table-column>
        <el-table-column label="未校验原因" min-width="210" show-overflow-tooltip>
          <template #default="{ row }">{{ row.reason || '—' }}</template>
        </el-table-column>
        <el-table-column label="距离" width="90" align="right">
          <template #default="{ row }">{{ row.distanceMeters == null ? '—' : row.distanceMeters + 'm' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)">{{ row.statusName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="挂起" width="90" align="center">
          <template #default="{ row }">
            <span v-if="row.status === 'PENDING'" :class="{ 'overdue-text': row.overdueDays > 0 }">
              {{ row.pendingDays }}天
            </span>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column prop="hrUserName" label="核验人" width="100" />
        <el-table-column prop="hrTime" label="核验时间" width="160" />
        <el-table-column prop="hrOpinion" label="核验意见" min-width="170" show-overflow-tooltip />
        <el-table-column label="操作" width="150" fixed="right" align="center">
          <template #default="{ row }">
            <template v-if="canHandle && row.status === 'PENDING'">
              <el-button link type="success" :icon="Select" @click="openHandle(row, 'PASS')">通过</el-button>
              <el-button link type="danger" :icon="CloseBold" @click="openHandle(row, 'REJECT')">不通过</el-button>
            </template>
            <span v-else class="cell-muted">—</span>
          </template>
        </el-table-column>
        <template #empty><el-empty description="暂无核验单" /></template>
      </el-table>
      <div class="pagination">
        <el-pagination
          v-model:current-page="page.current"
          v-model:page-size="page.size"
          layout="total, sizes, prev, pager, next"
          :total="total"
          :page-sizes="[10, 20, 50, 100]"
          @current-change="loadPage"
          @size-change="loadPage"
        />
      </div>
    </div>

    <el-dialog
      v-model="dialog.visible"
      :title="dialog.result === 'PASS' ? '核验通过' : '核验不通过'"
      width="520px"
      destroy-on-close
    >
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="员工">
          {{ dialog.row?.userRealname }}（{{ dialog.row?.userName }}）· {{ dialog.row?.deptName || '—' }}
        </el-descriptions-item>
        <el-descriptions-item label="打卡">
          {{ dialog.row?.attendDate }} {{ dialog.row?.punchTypeName }} {{ dialog.row?.punchTime || '' }}
        </el-descriptions-item>
        <el-descriptions-item label="未校验原因">{{ dialog.row?.reason || '—' }}</el-descriptions-item>
      </el-descriptions>
      <p v-if="dialog.result === 'REJECT'" class="reject-hint">
        核验不通过后，该次打卡将计为缺卡并通知员工本人走补卡流程。
      </p>
      <el-form label-position="top" class="opinion-form">
        <el-form-item :label="dialog.result === 'PASS' ? '核验意见（可选）' : '核验意见（必填，会同步给员工本人）'">
          <el-input
            v-model="dialog.opinion"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="例如：已核对当日门禁记录，确认在校办公"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button
          :type="dialog.result === 'PASS' ? 'success' : 'danger'"
          :loading="dialog.loading"
          @click="submitHandle"
        >
          确认{{ dialog.result === 'PASS' ? '通过' : '不通过' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh, Select, CloseBold, InfoFilled } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  attendanceVerifyPageApi,
  attendanceVerifyStatsApi,
  attendanceVerifyHandleApi
} from '@/api/attendance'

const userStore = useUserStore()
const can = code => userStore.hasPermission(code)
// 系统管理员只有 read 权限，按钮不出现；接口侧同样会拒绝
const canHandle = computed(() => can('attendance:verify:handle'))

const rows = ref([])
const total = ref(0)
const loading = ref(false)
const stats = ref({})
const dateRange = ref([])
const filters = reactive({ userName: '', startDate: '', endDate: '', status: '' })
const page = reactive({ current: 1, size: 20 })

const dialog = reactive({ visible: false, result: 'PASS', loading: false, opinion: '', row: null })

function cleanParams (obj) {
  return Object.fromEntries(Object.entries(obj).filter(([_, v]) => v !== null && v !== undefined && v !== ''))
}

function onDateChange (val) {
  filters.startDate = val?.[0] || ''
  filters.endDate = val?.[1] || ''
}

function resetFilters () {
  filters.userName = ''
  filters.status = ''
  filters.startDate = ''
  filters.endDate = ''
  dateRange.value = []
  page.current = 1
  loadPage()
}

function statusType (status) {
  return { PENDING: 'warning', PASSED: 'success', REJECTED: 'danger' }[status] || 'info'
}

function rowClass ({ row }) {
  return row.status === 'PENDING' && row.overdueDays > 0 ? 'overdue-row' : ''
}

async function loadPage () {
  loading.value = true
  try {
    const data = await attendanceVerifyPageApi({
      ...cleanParams({ ...filters }),
      current: page.current,
      size: page.size
    })
    rows.value = data.records || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error(e?.message || '核验单加载失败')
  } finally {
    loading.value = false
  }
}

async function loadStats () {
  try {
    stats.value = await attendanceVerifyStatsApi() || {}
  } catch (e) {
    stats.value = {}
  }
}

function loadAll () {
  loadStats()
  loadPage()
}

function openHandle (row, result) {
  dialog.row = row
  dialog.result = result
  dialog.opinion = ''
  dialog.visible = true
}

async function submitHandle () {
  if (dialog.result === 'REJECT' && !dialog.opinion.trim()) {
    ElMessage.warning('核验不通过时必须填写意见')
    return
  }
  if (dialog.result === 'REJECT') {
    try {
      await ElMessageBox.confirm(
        '确认后该次打卡将计为缺卡，并通知员工本人走补卡流程，此操作不可撤销。',
        '核验不通过确认',
        { type: 'warning', confirmButtonText: '确认不通过', cancelButtonText: '再看看' }
      )
    } catch {
      return
    }
  }
  dialog.loading = true
  try {
    const res = await attendanceVerifyHandleApi({
      verifyId: dialog.row.verifyId,
      result: dialog.result,
      opinion: dialog.opinion.trim() || null
    })
    ElMessage.success(
      dialog.result === 'PASS'
        ? '已核验通过'
        : (res?.noticeSent ? '已核验不通过，员工通知已下发' : '已核验不通过，但通知下发失败，请手动告知员工')
    )
    dialog.visible = false
    loadAll()
  } catch (e) {
    ElMessage.error(e?.message || '核验失败')
  } finally {
    dialog.loading = false
  }
}

onMounted(loadAll)
</script>

<style scoped>
.stats-row {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
  margin-bottom: 16px;
}
.stat-card {
  background: transparent;
  border: 0;
  border-radius: 0;
  padding: 16px 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.stat-card.is-warn {
  border-color: var(--el-color-warning-light-5);
  background: var(--el-color-warning-light-9);
}
.stat-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.stat-num {
  font-size: 26px;
  font-weight: 700;
  line-height: 1.1;
  font-variant-numeric: tabular-nums;
}
.overdue-alert {
  margin-bottom: 16px;
}
.readonly-tip-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 16px;
  padding: 10px 14px;
  border-radius: 8px;
  font-size: 13px;
  color: var(--el-color-info);
  background: var(--el-color-info-light-9);
}
.filter-panel {
  padding: 18px 18px 0;
  margin-bottom: 16px;
}
.table-panel {
  padding: 16px;
}
.pagination {
  margin-top: 14px;
  display: flex;
  justify-content: flex-end;
}
.opinion-form {
  margin-top: 16px;
}
.reject-hint {
  margin: 14px 0 0;
  padding: 10px 12px;
  border-radius: 6px;
  font-size: 13px;
  color: var(--el-color-danger);
  background: var(--el-color-danger-light-9);
}
.cell-muted {
  color: var(--el-text-color-placeholder);
}
.overdue-text {
  color: var(--el-color-danger);
  font-weight: 600;
}
:deep(.overdue-row) {
  background: var(--el-color-danger-light-9);
}
@media (max-width: 1200px) {
  .stats-row {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
