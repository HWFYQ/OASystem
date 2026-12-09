<template>
  <div class="page-container">
    <div class="page-header mb-16">
      <h2 style="margin:0;">薪酬档案</h2>
    </div>

    <!-- 缴费口径 -->
    <div class="config-bar mb-16">
      <div class="config-item" v-for="p in configParams" :key="p.paramCode">
        <span class="label">{{ p.paramName }}</span>
        <b>{{ formatRate(p) }}</b>
      </div>
      <el-button link type="primary" :icon="View" @click="taxDialogVisible = true">个税税率表</el-button>
    </div>

    <!-- 列表 -->
    <div class="card-box">
      <div class="flex-between mb-10">
        <div>
          <el-input v-model="keyword" placeholder="搜索姓名/工号" clearable style="width:220px;" @keyup.enter="handleSearch" @clear="handleSearch" />
          <el-button type="primary" :icon="Search" style="margin-left:10px;" @click="handleSearch">查询</el-button>
        </div>
        <el-button type="primary" :icon="Plus" @click="handleEdit()">登记/调整薪酬</el-button>
      </div>

      <el-table :data="tableData" border stripe style="width:100%;">
        <el-table-column prop="employeeNo" label="工号" width="120" />
        <el-table-column prop="realName" label="员工姓名" width="110" />
        <el-table-column prop="basicSalary" label="基本工资" width="110" align="right">
          <template #default="{ row }">{{ row.hasProfile ? row.basicSalary : '-' }}</template>
        </el-table-column>
        <el-table-column prop="postSalary" label="岗位工资" width="110" align="right">
          <template #default="{ row }">{{ row.hasProfile ? row.postSalary : '-' }}</template>
        </el-table-column>
        <el-table-column prop="socialBase" label="社保基数" width="110" align="right">
          <template #default="{ row }">{{ row.hasProfile ? row.socialBase : '-' }}</template>
        </el-table-column>
        <el-table-column prop="fundBase" label="公积金基数" width="110" align="right">
          <template #default="{ row }">{{ row.hasProfile ? row.fundBase : '-' }}</template>
        </el-table-column>
        <el-table-column prop="specialDeduction" label="专项附加扣除" width="120" align="right">
          <template #default="{ row }">{{ row.hasProfile ? row.specialDeduction : '-' }}</template>
        </el-table-column>
        <el-table-column prop="effectiveFrom" label="生效日期" width="120" />
        <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
        <el-table-column label="操作" width="100" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :icon="Edit" @click="handleEdit(row)">调整</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="flex-center mt-16">
        <el-pagination
          v-model:current-page="page.current"
          v-model:page-size="page.size"
          :page-sizes="[10, 20, 50, 100]"
          :total="page.total"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @size-change="handleSearch"
          @current-change="loadData"
        />
      </div>
    </div>

    <!-- 登记/调整弹窗 -->
    <el-dialog v-model="dialogVisible" :title="form.userId ? '调整薪酬（保留历史版本）' : '登记薪酬'" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="110px">
        <el-form-item label="员工" prop="userId">
          <el-select v-model="form.userId" placeholder="请选择员工" filterable style="width:100%;" :disabled="!!editingUser">
            <el-option v-for="e in employeeOptions" :key="e.value" :label="e.label" :value="e.value" />
          </el-select>
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="基本工资" prop="basicSalary">
              <el-input-number v-model="form.basicSalary" :min="0" :precision="2" :controls="false" style="width:100%;" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="岗位工资" prop="postSalary">
              <el-input-number v-model="form.postSalary" :min="0" :precision="2" :controls="false" style="width:100%;" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="社保基数" prop="socialBase">
              <el-input-number v-model="form.socialBase" :min="0" :precision="2" :controls="false" style="width:100%;" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="公积金基数" prop="fundBase">
              <el-input-number v-model="form.fundBase" :min="0" :precision="2" :controls="false" style="width:100%;" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="专项附加扣除" prop="specialDeduction">
              <el-input-number v-model="form.specialDeduction" :min="0" :precision="2" :controls="false" style="width:100%;" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="生效日期" prop="effectiveFrom">
              <el-date-picker v-model="form.effectiveFrom" type="date" value-format="YYYY-MM-DD" style="width:100%;" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.remark" placeholder="如调薪原因" maxlength="200" />
        </el-form-item>
      </el-form>
      <el-alert type="info" :closable="false"
        title="保存即生成一条新档案版本；工资条结算时取“生效日期 ≤ 结算月月末”的最新版本，因此本月调薪可设下月生效。" />
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 个税税率表弹窗 -->
    <el-dialog v-model="taxDialogVisible" title="个税税率表（月度，超额累进）" width="520px">
      <el-table :data="taxBrackets" border size="small" style="width:100%;">
        <el-table-column type="index" label="档" width="50" align="center" />
        <el-table-column label="应纳税所得额区间" min-width="180">
          <template #default="{ row }">
            {{ formatRange(row) }}
          </template>
        </el-table-column>
        <el-table-column prop="rate" label="税率" width="100" align="right">
          <template #default="{ row }">{{ (Number(row.rate) * 100).toFixed(1) }}%</template>
        </el-table-column>
        <el-table-column prop="quickDeduction" label="速算扣除数" width="120" align="right" />
      </el-table>
      <template #footer>
        <el-button @click="taxDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Search, RefreshLeft, Plus, Delete, Edit, Promotion, Upload, Download, MagicStick, View } from '@element-plus/icons-vue'
import { salaryProfileListApi, salaryProfileSaveApi, salaryConfigApi, payslipEmployeesApi } from '@/api/salary'

const keyword = ref('')
const tableData = ref([])
const page = reactive({ current: 1, size: 10, total: 0 })

// 缴费口径
const configParams = ref([])
const taxBrackets = ref([])
const taxDialogVisible = ref(false)
const formatRate = (p) => {
  if (p.paramCode === 'TAX_THRESHOLD') return `${Number(p.paramValue)} 元/月`
  // 金额类口径（元）不能按百分比展示；比例类才乘 100
  if (['FULL_ATTENDANCE_BONUS', 'LATE_DEDUCT_PER_TIME', 'ABSENT_DEDUCT_PER_DAY'].includes(p.paramCode)) {
    return `${Number(p.paramValue)} 元`
  }
  return `${(Number(p.paramValue) * 100).toFixed(1)}%`
}
const formatRange = (row) => {
  const min = Number(row.minAmount)
  const max = row.maxAmount === null || row.maxAmount === undefined ? '以上' : `≤ ${Number(row.maxAmount)}`
  return `> ${min} 且 ${max}`
}

const loadData = async () => {
  try {
    const res = await salaryProfileListApi({
      keyword: keyword.value || undefined,
      current: page.current,
      size: page.size
    })
    const data = res.data || res.result || res || {}
    tableData.value = data.records || data.list || []
    page.total = Number(data.total || 0)
  } catch (e) {
    ElMessage.error('加载薪酬档案失败')
  }
}
const handleSearch = () => { page.current = 1; loadData() }
const loadConfig = async () => {
  try {
    const res = await salaryConfigApi()
    const data = res.data || res.result || res || {}
    configParams.value = data.params || []
    taxBrackets.value = data.brackets || []
  } catch (e) {}
}

// 登记/调整弹窗
const dialogVisible = ref(false)
const formRef = ref(null)
const editingUser = ref(null)
const employeeOptions = ref([])
const form = reactive({
  userId: null, basicSalary: 0, postSalary: 0, socialBase: 0, fundBase: 0,
  specialDeduction: 0, effectiveFrom: null, remark: ''
})
const formRules = {
  userId: [{ required: true, message: '请选择员工', trigger: 'change' }],
  effectiveFrom: [{ required: true, message: '请选择生效日期', trigger: 'change' }]
}

const handleEdit = (row) => {
  editingUser.value = row || null
  form.userId = row ? row.userId : null
  form.basicSalary = row?.hasProfile ? Number(row.basicSalary) : 0
  form.postSalary = row?.hasProfile ? Number(row.postSalary) : 0
  form.socialBase = row?.hasProfile ? Number(row.socialBase) : 0
  form.fundBase = row?.hasProfile ? Number(row.fundBase) : 0
  form.specialDeduction = row?.hasProfile ? Number(row.specialDeduction) : 0
  form.effectiveFrom = null
  form.remark = ''
  dialogVisible.value = true
}

const handleSubmit = async () => {
  await formRef.value.validate()
  try {
    await salaryProfileSaveApi({ ...form })
    ElMessage.success('保存成功，已生成新档案版本')
    dialogVisible.value = false
    handleSearch()
  } catch (e) {
    ElMessage.error(e?.message || '保存失败')
  }
}

const loadEmployees = async () => {
  try {
    const res = await payslipEmployeesApi()
    const list = res.data || res.result || res || []
    employeeOptions.value = list.map(u => ({
      value: u.userId,
      label: `${u.realName || u.userName}${u.employeeNo ? `（${u.employeeNo}）` : ''}`
    }))
  } catch (e) {}
}

onMounted(() => { loadData(); loadConfig(); loadEmployees() })
</script>

<style scoped lang="scss">
.page-container { padding: 0; }
.page-header { margin: 20px 0 24px; }
.card-box { background: transparent; padding: 0; border-radius: 0; }
.config-bar {
  display: flex; align-items: center; gap: 24px; padding: 12px 16px;
  background: var(--oa-surface-muted, #f5f7fa); border-left: 3px solid var(--oa-primary, #409eff);
  font-size: 14px; color: var(--oa-muted, #606266);
  .config-item .label { margin-right: 8px; }
  b { color: var(--oa-text, #303133); }
}
.flex-between { display: flex; justify-content: space-between; align-items: center; }
.flex-center { display: flex; justify-content: center; }
.mb-10 { margin-bottom: 10px; }
.mb-16 { margin-bottom: 16px; }
.mt-16 { margin-top: 16px; }
</style>
