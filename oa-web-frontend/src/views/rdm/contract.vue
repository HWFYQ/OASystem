<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="query.type" placeholder="合同类别" clearable style="width: 160px" @change="loadList">
        <el-option v-for="t in options.contractTypes || []" :key="t.value" :label="t.label" :value="t.value" />
      </el-select>
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 130px" @change="loadList">
        <el-option label="草稿" value="DRAFT" />
        <el-option label="审批中" value="APPROVING" />
        <el-option label="生效" value="ACTIVE" />
        <el-option label="履行完毕" value="FINISHED" />
      </el-select>
      <el-select v-model="query.projectId" placeholder="所属项目" clearable filterable style="width: 200px" @change="loadList">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-button type="primary" @click="loadList">查询</el-button>
      <el-button type="success" @click="openCreate">起草合同</el-button>
    </div>

    <el-table :data="rows" border stripe v-loading="loading">
      <el-table-column prop="contract_code" label="合同编号" width="140" />
      <el-table-column prop="contract_name" label="合同名称" min-width="200" show-overflow-tooltip />
      <el-table-column label="类别" width="120">
        <template #default="{ row }">{{ typeLabel(row.contract_type) }}</template>
      </el-table-column>
      <el-table-column prop="project_name" label="项目" min-width="160" show-overflow-tooltip />
      <el-table-column prop="partner_name" label="签约单位" min-width="160" show-overflow-tooltip />
      <el-table-column label="金额(元)" width="140" align="right">
        <template #default="{ row }">{{ money(row.amount) }}</template>
      </el-table-column>
      <el-table-column prop="end_date" label="履行截止" width="110" />
      <el-table-column label="距到期" width="90" align="right">
        <template #default="{ row }">
          <span :class="Number(row.due_days) < 30 ? 'rdm-danger' : ''">{{ row.due_days ?? '-' }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ACTIVE' ? 'success' : (row.status === 'APPROVING' ? 'primary' : 'info')" effect="light">
            {{ statusLabel(row.status) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" :disabled="row.status !== 'DRAFT'" @click="submit(row)">提交审批</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="createVisible" title="起草合同" width="600px">
      <el-form :model="form" label-width="120px">
        <el-form-item label="合同名称"><el-input v-model="form.contractName" /></el-form-item>
        <el-form-item label="合同类别">
          <el-select v-model="form.contractType" style="width: 100%">
            <el-option v-for="t in options.contractTypes || []" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="所属项目">
          <el-select v-model="form.projectId" filterable style="width: 100%">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="签约单位">
          <el-select v-model="form.partnerId" filterable style="width: 100%">
            <el-option v-for="p in partners" :key="p.partner_id" :label="`${p.partner_name}（${partnerTypeLabel(p.partner_type)}）`" :value="p.partner_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="合同金额(元)"><el-input-number v-model="form.amount" :min="0" :step="10000" style="width: 100%" /></el-form-item>
        <el-form-item label="签订日期"><el-date-picker v-model="form.signDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="履行期间">
          <el-date-picker v-model="form.range" type="daterange" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="收付款条款"><el-input v-model="form.paymentTerms" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="form.remark" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreate">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import {
  pmsContractsApi, pmsContractAddApi, pmsContractSubmitApi,
  pmsOptionsApi, pmsPartnersApi, pmsProjectListApi
} from '@/api/rdm'

const rows = ref([])
const projects = ref([])
const partners = ref([])
const options = ref({})
const loading = ref(false)
const query = reactive({ type: '', status: '', projectId: null })
const createVisible = ref(false)
const form = reactive({ contractName: '', contractType: 'SOFTWARE', projectId: null, partnerId: null, amount: 0, signDate: '', range: [], paymentTerms: '', remark: '' })

const money = (v) => (v === null || v === undefined) ? '-' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const typeLabel = (v) => (options.value.contractTypes || []).find(t => t.value === v)?.label || v
const partnerTypeLabel = (v) => (options.value.partnerTypes || []).find(t => t.value === v)?.label || v
const statusLabel = (v) => ({ DRAFT: '草稿', APPROVING: '审批中', ACTIVE: '生效', FINISHED: '履行完毕', TERMINATED: '终止' }[v] || v)

async function loadList() {
  loading.value = true
  try { rows.value = await pmsContractsApi(query) || [] } finally { loading.value = false }
}

async function loadMeta() {
  options.value = await pmsOptionsApi() || {}
  projects.value = await pmsProjectListApi() || []
  partners.value = await pmsPartnersApi() || []
}

function openCreate() { createVisible.value = true }

async function submitCreate() {
  await pmsContractAddApi({
    ...form,
    startDate: form.range?.[0],
    endDate: form.range?.[1]
  })
  ElMessage.success('合同已起草')
  createVisible.value = false
  loadList()
}

async function submit(row) {
  const res = await pmsContractSubmitApi(row.contract_id)
  ElMessage.success(`已提交审批，流程ID ${res?.processId ?? '-'}`)
  loadList()
}

onMounted(async () => { await loadMeta(); await loadList() })
</script>

<style scoped>
.rdm-page { padding: 0; }
.rdm-toolbar { display: flex; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }
.rdm-danger { color: #f56c6c; }
</style>
