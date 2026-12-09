<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-input v-model="query.keyword" placeholder="缺陷编号 / 标题" clearable style="width: 200px" @keyup.enter="loadList" />
      <el-select v-model="query.projectId" placeholder="所属项目" clearable filterable style="width: 200px" @change="loadList">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 130px" @change="loadList">
        <el-option label="新建" value="NEW" /><el-option label="已指派" value="ASSIGNED" />
        <el-option label="已修复" value="FIXED" /><el-option label="已验证" value="VERIFIED" />
        <el-option label="已关闭" value="CLOSED" /><el-option label="已拒绝" value="REJECTED" />
      </el-select>
      <el-select v-model="query.severity" placeholder="严重等级" clearable style="width: 130px" @change="loadList">
        <el-option label="致命" value="BLOCKER" /><el-option label="严重" value="MAJOR" />
        <el-option label="一般" value="MINOR" /><el-option label="轻微" value="TRIVIAL" />
      </el-select>
      <el-button type="primary" @click="loadList">搜索</el-button>
      <el-button @click="resetQuery">重置</el-button>
    </div>

    <div class="card">
      <div class="card-head">
        <h3 class="card-title">缺陷管理</h3>
        <div>
          <el-button v-if="canWrite" type="primary" :icon="Plus" @click="openCreate">登记缺陷</el-button>
          <el-button circle :icon="Refresh" @click="loadList" />
        </div>
      </div>

      <el-table :data="pagedRows" border stripe v-loading="loading">
        <el-table-column prop="bug_code" label="缺陷编号" width="140" />
        <el-table-column prop="title" label="缺陷标题" min-width="140" show-overflow-tooltip />
        <el-table-column prop="project_name" label="所属项目" width="150" show-overflow-tooltip />
        <el-table-column prop="module_name" label="模块" width="110" />
        <el-table-column label="关联任务" width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.task_name">{{ row.task_name }}</span>
            <span v-else style="color:#c0c4cc">—</span>
          </template>
        </el-table-column>
        <el-table-column label="严重等级" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="sevType(row.severity)" effect="light">{{ sevLabel(row.severity) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="found_name" label="发现人" width="90" />
        <el-table-column prop="assignee_name" label="处理人" width="90" />
        <el-table-column prop="found_date" label="发现日期" width="110" />
        <el-table-column prop="due_date" label="要求解决" width="110" />
        <el-table-column label="操作" width="210" fixed="right" class-name="op-col">
          <template #default="{ row }">
            <template v-if="canWrite">
              <el-tooltip v-if="row.status === 'NEW'" content="指派" placement="top"><el-button link type="primary" :icon="User" @click="openAssign(row)" /></el-tooltip>
              <el-tooltip v-if="['NEW','ASSIGNED'].includes(row.status)" content="标记修复" placement="top"><el-button link type="warning" :icon="Tools" @click="flow(row, 'FIXED')" /></el-tooltip>
              <el-tooltip v-if="row.status === 'NEW'" content="拒绝" placement="top"><el-button link type="danger" :icon="CircleClose" @click="flow(row, 'REJECTED')" /></el-tooltip>
              <el-tooltip content="编辑" placement="top"><el-button link type="primary" :icon="Edit" @click="openEdit(row)" /></el-tooltip>
              <el-tooltip content="关联提交" placement="top"><el-button link type="primary" :icon="Connection" @click="openCommits(row)" /></el-tooltip>
              <el-tooltip content="删除" placement="top"><el-button link type="danger" :icon="Delete" @click="removeRow(row)" /></el-tooltip>
            </template>
            <template v-if="canClose">
              <el-tooltip v-if="row.status === 'FIXED'" content="验证通过" placement="top"><el-button link type="primary" :icon="CircleCheck" @click="flow(row, 'VERIFIED')" /></el-tooltip>
              <el-tooltip v-if="['VERIFIED','FIXED'].includes(row.status)" content="关闭" placement="top"><el-button link type="success" :icon="Lock" @click="flow(row, 'CLOSED')" /></el-tooltip>
            </template>
          </template>
        </el-table-column>
      </el-table>

      <!-- 分页：与考核台账同一套，改筛选条件都回到第一页 -->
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

    <el-dialog v-model="commitDialog" title="关联提交（修复证据）" width="720px">
      <el-alert v-if="!commitRows.length" type="info" :closable="false"
        title="暂无关联提交" description="研发提交代码时写 fix: #BUG-编号，系统每 5 分钟自动同步：提交会出现在这里，缺陷状态自动置为「已修复」" />
      <el-table v-else :data="commitRows" border size="small">
        <el-table-column label="提交" width="90">
          <template #default="{ row }"><el-tag size="small">{{ String(row.sha).slice(0, 7) }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="author_name" label="作者" width="90" />
        <el-table-column prop="message" label="提交说明" min-width="260" show-overflow-tooltip />
        <el-table-column prop="repo_name" label="仓库" width="130" show-overflow-tooltip />
        <el-table-column prop="commit_time" label="时间" width="160" />
        <el-table-column label="动作" width="110">
          <template #default="{ row }">
            <el-tag v-if="row.auto_action" size="small" type="success" effect="light">已自动置为已修复</el-tag>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="commitDialog = false">关闭</el-button>
        <el-button type="primary" :loading="syncing" @click="manualSync">立即同步</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="dialog" :title="form.bugId ? '编辑缺陷' : '登记缺陷'" width="620px">
      <el-form :model="form" label-width="100px">
        <el-form-item label="所属项目" required>
          <el-select v-model="form.projectId" filterable style="width: 100%">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="缺陷标题" required><el-input v-model="form.title" /></el-form-item>
        <el-form-item label="所属模块"><el-input v-model="form.moduleName" placeholder="如：登录模块" /></el-form-item>
        <el-form-item label="关联任务">
          <el-select v-model="form.taskId" filterable clearable style="width: 100%" placeholder="选了任务，任务详情里就能看到这个缺陷">
            <el-option v-for="t in taskOptions" :key="t.task_id" :label="t.task_name" :value="t.task_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="严重等级">
          <el-radio-group v-model="form.severity">
            <el-radio value="BLOCKER">致命</el-radio><el-radio value="MAJOR">严重</el-radio>
            <el-radio value="MINOR">一般</el-radio><el-radio value="TRIVIAL">轻微</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="处理人">
          <el-select v-model="form.assigneeId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="要求解决"><el-date-picker v-model="form.dueDate" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="缺陷描述"><el-input v-model="form.description" type="textarea" :rows="3" /></el-form-item>
        <el-form-item label="处理方案"><el-input v-model="form.solution" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, User, Tools, CircleCheck, CircleClose, Lock, Edit, Connection, Delete } from '@element-plus/icons-vue'
import {
  rdmBugsApi, rdmBugAddApi, rdmBugUpdateApi, rdmBugDeleteApi,
  pmsProjectListApi, rdmCommitLinksApi, rdmCommitSyncApi, pmsTaskBoardListApi
} from '@/api/rdm'
import { userOptionsApi } from '@/api/system'
import { useUserStore } from '@/stores/user'

const rows = ref([])
const projects = ref([])
const users = ref([])
const loading = ref(false)
const commitDialog = ref(false)
const commitRows = ref([])
const syncing = ref(false)
const commitRow = ref(null)

function openCommits(row) {
  commitRow.value = row
  rdmCommitLinksApi({ refType: 'BUG', refId: row.bug_id }).then(list => { commitRows.value = list || [] })
  commitDialog.value = true
}
async function manualSync() {
  syncing.value = true
  try {
    await rdmCommitSyncApi()
    const list = await rdmCommitLinksApi({ refType: 'BUG', refId: commitRow.value.bug_id })
    commitRows.value = list || []
    ElMessage.success(commitRows.value.length ? `已同步，找到 ${commitRows.value.length} 条关联提交` : '同步完成，暂无关联提交')
  } finally { syncing.value = false }
}
const dialog = ref(false)
const query = reactive({ keyword: '', projectId: null, status: '', severity: '' })
const form = reactive({ bugId: null, projectId: null, title: '', moduleName: '', severity: 'MAJOR', assigneeId: null, dueDate: '', description: '', solution: '', taskId: null })
/* 关联任务：这个缺陷是哪个任务干出来的，任务详情里能看到它 */
const taskOptions = ref([])
watch(() => form.projectId, async (pid) => {
  form.taskId = null
  taskOptions.value = pid
    ? await pmsTaskBoardListApi({ projectId: pid, tab: 'ALL' }).catch(() => []) || []
    : []
})

const page = ref(1)
const size = ref(10)
const pagedRows = computed(() => rows.value.slice((page.value - 1) * size.value, page.value * size.value))
watch([rows, size], () => {
  const maxPage = Math.max(1, Math.ceil(rows.value.length / size.value))
  if (page.value > maxPage) page.value = maxPage
})

/* 按钮显隐与后端 PermissionGuard 同源：
   bug:write → 登记/指派/标记修复/拒绝/编辑/删除（开发、测试、管理岗都有）；
   bug:close → 置「已验证/已关闭」，测试组的缺陷闭环权，开发持 write 也走不到 */
const userStore = useUserStore()
const canWrite = computed(() => userStore.hasPermission('rdm:bug:write'))
const canClose = computed(() => userStore.hasPermission('rdm:bug:close'))

const statusLabel = (v) => ({ NEW: '新建', ASSIGNED: '已指派', FIXED: '已修复', VERIFIED: '已验证', CLOSED: '已关闭', REJECTED: '已拒绝' }[v] || v)
const statusType = (v) => ({ NEW: 'danger', ASSIGNED: 'warning', FIXED: 'primary', VERIFIED: 'primary', CLOSED: 'success', REJECTED: 'info' }[v] || 'info')
const sevLabel = (v) => ({ BLOCKER: '致命', MAJOR: '严重', MINOR: '一般', TRIVIAL: '轻微' }[v] || v)
const sevType = (v) => ({ BLOCKER: 'danger', MAJOR: 'warning', MINOR: 'primary', TRIVIAL: 'info' }[v] || 'info')

async function loadList() {
  loading.value = true
  try { rows.value = await rdmBugsApi(query) || [] } finally { loading.value = false }
  page.value = 1
}
function resetQuery() {
  Object.assign(query, { keyword: '', projectId: null, status: '', severity: '' })
  loadList()
}
function openCreate() {
  Object.assign(form, { bugId: null, projectId: query.projectId, title: '', moduleName: '', severity: 'MAJOR', assigneeId: null, dueDate: '', description: '', solution: '', taskId: null })
  dialog.value = true
}
async function openEdit(row) {
  Object.assign(form, {
    bugId: row.bug_id, projectId: row.project_id, title: row.title, moduleName: row.module_name || '',
    severity: row.severity, assigneeId: row.assignee_id, dueDate: row.due_date,
    description: row.description || '', solution: row.solution || '', taskId: row.task_id ?? null
  })
  /* 项目没变时 watch 不会触发，这里直接补一次任务下拉 */
  taskOptions.value = row.project_id
    ? await pmsTaskBoardListApi({ projectId: row.project_id, tab: 'ALL' }).catch(() => []) || []
    : []
  dialog.value = true
}
function openAssign(row) {
  openEdit(row)
}
async function submit() {
  if (!form.projectId) return ElMessage.warning('请选择所属项目')
  if (!form.title || !form.title.trim()) return ElMessage.warning('请填写缺陷标题')
  const payload = { ...form }
  if (form.bugId) await rdmBugUpdateApi(form.bugId, payload)
  else await rdmBugAddApi(payload)
  ElMessage.success('已保存')
  dialog.value = false
  loadList()
}
async function flow(row, status) {
  await rdmBugUpdateApi(row.bug_id, { status })
  ElMessage.success(`已置为「${statusLabel(status)}」`)
  loadList()
}
async function removeRow(row) {
  await ElMessageBox.confirm(`确认删除缺陷 ${row.bug_code}？`, '删除', { type: 'warning' })
  await rdmBugDeleteApi(row.bug_id)
  ElMessage.success('已删除')
  loadList()
}

onMounted(async () => {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  users.value = await userOptionsApi().catch(() => []) || []
  loadList()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.pager { display: flex; justify-content: flex-end; padding: 12px 2px 2px; }
.rdm-toolbar { display: flex; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }
.card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 8px 12px 12px; }
.card-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; }
.card-title { margin: 6px 0; font-size: 15px; font-weight: 600; color: #303133; }
/* 操作列图标按钮收紧间距并禁止换行 */
:deep(.op-col .cell) { white-space: nowrap; }
:deep(.op-col .el-button + .el-button) { margin-left: 6px; }
</style>
