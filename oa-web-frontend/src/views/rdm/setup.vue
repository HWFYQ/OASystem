<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-input v-model="query.keyword" placeholder="项目编号 / 项目名称" clearable style="width: 200px" @keyup.enter="loadList" />
      <el-select v-model="query.projectType" placeholder="项目类型" clearable style="width: 150px">
        <el-option v-for="t in options.projectTypes || []" :key="t.value" :label="t.label" :value="t.value" />
      </el-select>
      <el-button type="primary" @click="loadList">搜索</el-button>
      <el-button @click="resetQuery">重置</el-button>
    </div>

    <div class="ledger-card">
      <div class="ledger-head">
        <h3 class="ledger-title">项目立项申请</h3>
        <div class="ledger-actions">
          <el-button type="primary" :icon="Plus" @click="goForm()">新建立项申请</el-button>
          <el-button type="primary" plain @click="exportCsv">导出</el-button>
          <el-button @click="syncApproval">同步审批结果</el-button>
          <el-button circle :icon="Refresh" @click="loadList" />
        </div>
      </div>

      <el-table :data="rows" border stripe v-loading="loading" @selection-change="sel = $event">
        <el-table-column type="selection" width="42" />
        <el-table-column label="项目编号" width="140">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="goForm(row.setup_id, 'view')">{{ row.setup_code }}</el-link>
          </template>
        </el-table-column>
        <el-table-column prop="project_name" label="项目名称" min-width="170" show-overflow-tooltip />
        <el-table-column label="项目类型" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="typeTag(row.project_type)" effect="light">{{ typeLabel(row.project_type) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="优先级" width="70" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="{ HIGH: 'danger', MEDIUM: 'warning', LOW: 'info' }[row.priority]" effect="light">
              {{ { HIGH: '高', MEDIUM: '中', LOW: '低' }[row.priority] || '中' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="立项状态" width="105" align="center">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="manager_name" label="项目经理" width="95" />
        <el-table-column prop="team_name" label="所属部门" width="110" />
        <el-table-column prop="partner_name" label="对方单位" min-width="140" show-overflow-tooltip />
        <el-table-column label="预算金额" width="110" align="right">
          <template #default="{ row }">{{ row.budget_amount ? '¥' + money(row.budget_amount) : '-' }}</template>
        </el-table-column>
        <el-table-column label="创建时间" width="160">
          <template #default="{ row }">{{ (row.create_time || '').replace('T', ' ').slice(0, 19) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'DRAFT'" link type="primary" @click="goForm(row.setup_id, 'edit')">编辑</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="danger" @click="removeRow(row)">删除</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="success" @click="submitRow(row)">提交</el-button>
            <el-button link type="primary" @click="goForm(row.setup_id, 'view')">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  pmsSetupListApi, pmsSetupDeleteApi, pmsSetupExportApi, pmsSetupSubmitApi,
  pmsOptionsApi, pmsSyncApprovalApi
} from '@/api/rdm'

const router = useRouter()
const rows = ref([])
const sel = ref([])
const loading = ref(false)
const options = ref({})
const query = reactive({ keyword: '', projectType: '' })

const money = (v) => (v === null || v === undefined) ? '-' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const statusLabel = (v) => ({ DRAFT: '草稿', APPROVING: '立项审批中', APPROVED: '已立项', REJECTED: '立项驳回' }[v] || v)
const statusType = (v) => ({ DRAFT: 'info', APPROVING: 'primary', APPROVED: 'success', REJECTED: 'danger' }[v] || 'info')
const typeLabel = (v) => (options.value.projectTypes || []).find(t => t.value === v)?.label || v
const typeTag = (v) => ({ HOUSE_BUILD: 'success', MUNICIPAL: 'warning', MECHANICAL_ELEC: 'primary', DECORATION: 'danger' }[v] || 'info')

async function loadList() {
  loading.value = true
  try { rows.value = await pmsSetupListApi(query) || [] } finally { loading.value = false }
}

function resetQuery() {
  Object.assign(query, { keyword: '', projectType: '' })
  loadList()
}

function goForm(id, mode) {
  router.push({ path: '/rdm/setup-form', query: id ? { id, mode: mode || 'edit' } : {} })
}

async function submitRow(row) {
  await ElMessageBox.confirm(`确认提交「${row.project_name}」的立项审批？`, '提交', { type: 'info' })
  await pmsSetupSubmitApi(row.setup_id)
  ElMessage.success('已提交审批')
  loadList()
}

async function removeRow(row) {
  await ElMessageBox.confirm(`确认删除立项申请「${row.project_name}」？`, '删除', { type: 'warning' })
  await pmsSetupDeleteApi(row.setup_id)
  ElMessage.success('已删除')
  loadList()
}

async function exportCsv() {
  const csv = await pmsSetupExportApi(query)
  const blob = new Blob(['\uFEFF' + (csv || '')], { type: 'text/csv;charset=utf-8' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = `项目立项申请_${new Date().toISOString().slice(0, 10)}.csv`
  a.click()
  URL.revokeObjectURL(a.href)
}

async function syncApproval() {
  const res = await pmsSyncApprovalApi()
  ElMessage.success(`已同步 ${res?.handled || 0} 条审批结果`)
  loadList()
}

onMounted(async () => {
  options.value = await pmsOptionsApi().catch(() => ({})) || {}
  await loadList()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.rdm-toolbar { display: flex; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }
.ledger-card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 8px 12px 12px; }
.ledger-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; }
.ledger-title { margin: 6px 0; font-size: 15px; color: #303133; }
.ledger-actions { display: flex; gap: 8px; padding: 4px 0 8px; }
</style>
