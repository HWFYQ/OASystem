<template>
  <div class="page-container">
    <div class="page-header mb-16">
      <h2 style="margin:0;">工资条管理</h2>
    </div>

    <!-- 搜索栏：以月为口径查看 -->
    <div class="search-bar">
      <el-form :inline="true" :model="searchForm" @submit.prevent>
        <el-form-item label="工资月份">
          <el-date-picker v-model="searchForm.period" type="month" placeholder="选择年月" value-format="YYYY-MM" clearable style="width:160px;" @change="handleSearch" />
        </el-form-item>
        <el-form-item label="员工姓名">
          <el-input v-model="searchForm.employeeName" placeholder="请输入员工姓名" clearable style="width:160px;" @keyup.enter="handleSearch" @clear="handleSearch" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="RefreshLeft" @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <!-- 月份汇总 -->
    <div class="month-summary mb-16">
      <span class="period">{{ queriedPeriod ? `${queriedPeriod} 汇总` : '全部汇总' }}</span>
      <span>工资条：<b>{{ summaryData.totalCount }}</b> 条</span>
      <span>已发布：<b>{{ summaryData.publishedCount }}</b> 条</span>
      <span>应发合计：<b>{{ summaryData.grossAmount }}</b></span>
      <span>应扣合计：<b>{{ summaryData.deductionAmount }}</b></span>
      <span>实发合计：<b class="net">{{ summaryData.netAmount }}</b></span>
    </div>

    <!-- 表格卡片 -->
    <div class="card-box">
      <div class="flex-between mb-10">
        <div>
          <el-button type="primary" :icon="Plus" @click="handleAdd">新增工资条</el-button>
        </div>
        <div>
          <el-button type="success" :icon="MagicStick" @click="handleSettle">一键结算上月</el-button>
          <el-button type="warning" :icon="Upload" @click="importDialogVisible = true">批量导入</el-button>
          <el-button type="info" :icon="Download" @click="downloadTemplate">下载模板</el-button>
          <el-button type="success" :icon="Promotion" :disabled="selectedIds.length === 0" @click="handleBatchSend">批量发送</el-button>
          <el-button type="danger" :icon="Delete" :disabled="selectedIds.length === 0" @click="handleBatchDelete">批量删除</el-button>
        </div>
      </div>

      <el-table :data="tableData" border stripe @selection-change="handleSelectionChange" style="width:100%;">
        <el-table-column type="selection" width="50" align="center" />
        <el-table-column prop="title" label="工资条标题" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">
            <el-button link type="primary" @click="handleView(row)">{{ row.title }}</el-button>
          </template>
        </el-table-column>
        <el-table-column prop="employeeNo" label="工号" width="120" />
        <el-table-column prop="employeeName" label="员工姓名" width="100" />
        <el-table-column prop="year" label="年份" width="80" align="center" />
        <el-table-column prop="month" label="月份" width="80" align="center" />
        <el-table-column prop="grossAmount" label="应发" width="100" align="right" />
        <el-table-column prop="deductionAmount" label="应扣" width="100" align="right" />
        <el-table-column prop="netAmount" label="实发" width="110" align="right">
          <template #default="{ row }">
            <span style="color:#f56c6c;font-weight:600;">{{ row.netAmount }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="publishedText" label="已发布" width="80" align="center" />
        <el-table-column prop="readText" label="已读" width="70" align="center" />
        <el-table-column prop="readTime" label="已读时间" width="160" />
        <el-table-column prop="createTime" label="创建时间" width="160" />
        <el-table-column label="操作" width="110" fixed="right" align="center">
          <template #default="{ row }">
            <el-tooltip content="编辑" placement="top">
              <el-button link type="primary" :icon="Edit" @click="handleEdit(row)" />
            </el-tooltip>
            <el-tooltip v-if="row.published !== 1" content="发布" placement="top">
              <el-button link type="success" :icon="Promotion" @click="handlePublish(row)" />
            </el-tooltip>
            <el-tooltip content="删除" placement="top">
              <el-button link type="danger" :icon="Delete" @click="handleDelete(row)" />
            </el-tooltip>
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
          @size-change="loadData"
          @current-change="loadData"
        />
      </div>
    </div>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑工资条' : '新增工资条'" width="760px" destroy-on-close>
      <el-form ref="formRef" :model="formData" :rules="formRules" label-width="90px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="员工" prop="userId">
              <el-select-v2 v-model="formData.userId" :options="employeeOptions" placeholder="请选择员工" filterable clearable style="width:100%;" :disabled="isEdit" />
            </el-form-item>
          </el-col>
          <el-col :span="6">
            <el-form-item label="年份" prop="year">
              <el-date-picker v-model="formData.year" type="year" placeholder="年" value-format="YYYY" style="width:100%;" />
            </el-form-item>
          </el-col>
          <el-col :span="6">
            <el-form-item label="月份" prop="month">
              <el-input-number v-model="formData.month" :min="1" :max="12" placeholder="月" style="width:100%;" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>

      <div class="flex-between mb-10">
        <span class="sub-title">薪酬项目明细</span>
        <el-button type="primary" :icon="Plus" size="small" @click="addItem">添加项目</el-button>
      </div>
      <el-table :data="formData.items" border size="small" style="width:100%;">
        <el-table-column type="index" width="50" align="center" />
        <el-table-column label="项目名称" min-width="120">
          <template #default="{ row, $index }">
            <el-input v-model="row.itemName" placeholder="如基本工资" />
          </template>
        </el-table-column>
        <el-table-column label="编码" width="130">
          <template #default="{ row }">
            <el-input v-model="row.itemCode" placeholder="如 BASIC_SALARY" />
          </template>
        </el-table-column>
        <el-table-column label="类型" width="110">
          <template #default="{ row }">
            <el-select v-model="row.itemType" placeholder="类型" style="width:100%;">
              <el-option label="应发" value="EARN" />
              <el-option label="应扣" value="DEDUCT" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="金额" width="130">
          <template #default="{ row }">
            <el-input-number v-model="row.amount" :precision="2" :min="0" style="width:100%;" />
          </template>
        </el-table-column>
        <el-table-column label="说明" min-width="140">
          <template #default="{ row }">
            <el-input v-model="row.remark" placeholder="取数配置或备注" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="70" align="center">
          <template #default="{ $index }">
            <el-button link type="danger" :icon="Delete" @click="removeItem($index)" />
          </template>
        </el-table-column>
      </el-table>

      <div class="summary-bar mt-16">
        <span>应发合计：<b>{{ summary.gross }}</b></span>
        <span>应扣合计：<b>{{ summary.deduct }}</b></span>
        <span>实发合计：<b class="net">{{ summary.net }}</b></span>
      </div>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailVisible" :title="detailTitle" width="700px" destroy-on-close>
      <el-descriptions :column="3" border>
        <el-descriptions-item label="工号">{{ detail.employeeNo }}</el-descriptions-item>
        <el-descriptions-item label="员工">{{ detail.employeeName }}</el-descriptions-item>
        <el-descriptions-item label="期间">{{ detail.year }}年{{ detail.month }}月</el-descriptions-item>
        <el-descriptions-item label="应发">{{ detail.grossAmount }}</el-descriptions-item>
        <el-descriptions-item label="应扣">{{ detail.deductionAmount }}</el-descriptions-item>
        <el-descriptions-item label="实发"><span style="color:#f56c6c;font-weight:600;">{{ detail.netAmount }}</span></el-descriptions-item>
        <el-descriptions-item label="发布">{{ detail.publishedText }}</el-descriptions-item>
        <el-descriptions-item label="已读">{{ detail.readText }}</el-descriptions-item>
        <el-descriptions-item label="已读时间">{{ detail.readTime || '-' }}</el-descriptions-item>
      </el-descriptions>

      <div class="sub-title mt-16 mb-10">薪酬项目明细</div>
      <el-table :data="detailItems" border size="small" style="width:100%;">
        <el-table-column type="index" width="50" align="center" />
        <el-table-column prop="itemName" label="项目" min-width="120" />
        <el-table-column prop="itemCode" label="编码" min-width="120" />
        <el-table-column prop="itemType" label="类型" width="90">
          <template #default="{ row }">{{ row.itemType === 'DEDUCT' ? '应扣' : '应发' }}</template>
        </el-table-column>
        <el-table-column prop="amount" label="金额" width="110" align="right" />
        <el-table-column prop="remark" label="说明" min-width="180" show-overflow-tooltip />
      </el-table>

      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
        <el-button type="primary" :icon="Promotion" @click="sendSingle(detail.payslipId)">发送给员工</el-button>
      </template>
    </el-dialog>

    <!-- 一键结算报告弹窗 -->
    <el-dialog v-model="settleDialogVisible" :title="`结算报告 - ${settleReport.year}年${settleReport.month}月`" width="560px" destroy-on-close>
      <el-descriptions :column="2" border>
        <el-descriptions-item label="结算成功">{{ settleReport.successCount ?? 0 }} 人</el-descriptions-item>
        <el-descriptions-item label="已发布跳过">{{ settleReport.lockedCount ?? 0 }} 人</el-descriptions-item>
        <el-descriptions-item label="跳过（无档案）">{{ settleReport.skippedCount ?? 0 }} 人</el-descriptions-item>
        <el-descriptions-item label="在职员工">{{ settleReport.totalUsers ?? 0 }} 人</el-descriptions-item>
        <el-descriptions-item label="应发合计">{{ settleReport.grossTotal ?? '0.00' }}</el-descriptions-item>
        <el-descriptions-item label="应扣合计">{{ settleReport.deductTotal ?? '0.00' }}</el-descriptions-item>
        <el-descriptions-item label="实发合计" :span="2">
          <span style="color:#f56c6c;font-weight:600;">{{ settleReport.netTotal ?? '0.00' }}</span>
        </el-descriptions-item>
      </el-descriptions>

      <template v-if="settleReport.skipped && settleReport.skipped.length">
        <div class="sub-title mt-16 mb-10">跳过名单</div>
        <el-table :data="settleReport.skipped" border size="small" style="width:100%;" max-height="220">
          <el-table-column prop="employeeName" label="员工" width="100" />
          <el-table-column prop="employeeNo" label="工号" width="110" />
          <el-table-column prop="reason" label="原因" min-width="200" />
        </el-table>
      </template>

      <el-alert type="info" :closable="false" class="mt-16"
        title="结算只生成/刷新草稿工资条：固定项取薪酬档案，社保、公积金按基数×比例计算，个税按税率表计算；提成与人工添加的项目保留，已发布的工资条不会改动。" />

      <template #footer>
        <el-button @click="settleDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 批量发送结果弹窗 -->
    <el-dialog v-model="sendResultVisible" title="发送结果" width="560px" destroy-on-close>
      <el-descriptions :column="2" border>
        <el-descriptions-item label="发送成功">{{ sendResult.success ?? 0 }} 条</el-descriptions-item>
        <el-descriptions-item label="发送失败">{{ sendResult.fail ?? 0 }} 条</el-descriptions-item>
      </el-descriptions>
      <template v-if="sendResult.errors && sendResult.errors.length">
        <div class="sub-title mt-16 mb-10">失败明细</div>
        <el-alert v-for="(msg, i) in sendResult.errors" :key="i" type="error" :title="msg" :closable="false" class="mb-8" />
      </template>
      <el-alert v-else type="success" :closable="false" title="全部发送成功，员工将在 OA 收件箱与公司邮箱中收到工资条。" />
      <template #footer>
        <el-button @click="sendResultVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 批量导入弹窗 -->
    <el-dialog v-model="importDialogVisible" title="批量导入工资条" width="520px" destroy-on-close>
      <el-alert type="info" :closable="false" class="mb-12">
        <template #default>
          请使用
          <el-link type="primary" :underline="false" @click="downloadTemplate">工资条导入模板</el-link>
          填写数据后上传。同一员工同一月份的薪酬项目可填写多行，系统会自动汇总。
        </template>
      </el-alert>

      <el-upload
        ref="uploadRef"
        v-model:file-list="importFileList"
        action="#"
        :auto-upload="false"
        :limit="1"
        accept=".xlsx,.xls"
        :on-change="onImportFileChange"
        :on-remove="() => importFile = null"
        drag
      >
        <el-icon class="el-icon--upload" :size="48"><Upload /></el-icon>
        <div class="el-upload__text">
          将文件拖到此处，或 <em>点击上传</em>
        </div>
        <template #tip>
          <div class="el-upload__tip">仅支持 .xlsx / .xls，每行一个薪酬项目</div>
        </template>
      </el-upload>

      <div v-if="importResult" class="import-result">
        <el-divider />
        <p>成功：<b style="color:#67c23a;">{{ importResult.success }}</b> 条</p>
        <p>失败：<b style="color:#f56c6c;">{{ importResult.fail }}</b> 条</p>
        <div v-if="importResult.errors && importResult.errors.length" class="import-errors">
          <div v-for="(err, idx) in importResult.errors" :key="idx" class="import-error-item">{{ err }}</div>
        </div>
      </div>

      <template #footer>
        <el-button @click="importDialogVisible = false">关闭</el-button>
        <el-button type="primary" :icon="Upload" :disabled="!importFile" :loading="importLoading" @click="handleImport">开始导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, RefreshLeft, Plus, Delete, Edit, Promotion, Upload, Download, MagicStick } from '@element-plus/icons-vue'
import {
  payslipPageApi, payslipGetApi, payslipSaveApi,
  payslipDeleteApi, payslipPublishApi, payslipBatchSendApi,
  payslipImportApi, payslipTemplateApi, payslipSummaryApi, payslipEmployeesApi,
  payslipSettleApi
} from '@/api/salary'

const currentPeriod = () => {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
}
const searchForm = reactive({ employeeName: '', period: currentPeriod() })
const page = reactive({ current: 1, size: 10, total: 0 })
const tableData = ref([])
const selectedIds = ref([])
const summaryData = reactive({ totalCount: 0, publishedCount: 0, grossAmount: '0.00', deductionAmount: '0.00', netAmount: '0.00' })
const queriedPeriod = ref(currentPeriod())

// 批量导入
const importDialogVisible = ref(false)
const importLoading = ref(false)
const importFile = ref(null)
const importFileList = ref([])
const importResult = ref(null)
const uploadRef = ref(null)

// 一键结算上月
const settleDialogVisible = ref(false)
const settleLoading = ref(false)
const settleReport = reactive({})

const handleSettle = () => {
  const now = new Date()
  const d = new Date(now.getFullYear(), now.getMonth() - 1, 1)
  const year = d.getFullYear()
  const month = d.getMonth() + 1
  ElMessageBox.confirm(
    `将自动生成 ${year} 年 ${month} 月所有人的工资条草稿（固定项取薪酬档案、社保公积金按基数×比例、个税按税率表），已发布的不动。确认结算？`,
    '一键结算上月', { type: 'info', confirmButtonText: '开始结算' }
  ).then(async () => {
    settleLoading.value = true
    try {
      const res = await payslipSettleApi({ year, month })
      const data = res.data || res.result || res || {}
      Object.assign(settleReport, data)
      settleDialogVisible.value = true
      page.current = 1
      searchForm.period = `${year}-${String(month).padStart(2, '0')}`
      loadData()
    } catch (e) {
      ElMessage.error(e?.message || '结算失败')
    } finally {
      settleLoading.value = false
    }
  }).catch(() => {})
}

const loadData = async () => {
  try {
    const [year, month] = (searchForm.period || '').split('-')
    const res = await payslipPageApi({
      current: page.current,
      size: page.size,
      employeeName: searchForm.employeeName || undefined,
      year: year || undefined,
      month: month || undefined
    })
    const data = res.data || res.result || res || {}
    tableData.value = data.records || data.list || []
    page.total = data.total || 0
    queriedPeriod.value = searchForm.period || ''
    loadSummary()
  } catch (e) {
    ElMessage.error('加载工资条失败')
  }
}
const loadSummary = async () => {
  try {
    const [year, month] = (searchForm.period || '').split('-')
    const res = await payslipSummaryApi({ year: year || undefined, month: month || undefined })
    const data = res.data || res.result || res || {}
    Object.assign(summaryData, {
      totalCount: data.totalCount ?? 0,
      publishedCount: data.publishedCount ?? 0,
      grossAmount: data.grossAmount ?? '0.00',
      deductionAmount: data.deductionAmount ?? '0.00',
      netAmount: data.netAmount ?? '0.00'
    })
  } catch (e) {}
}
const handleSearch = () => { page.current = 1; loadData() }
const handleReset = () => {
  searchForm.employeeName = ''
  searchForm.period = currentPeriod()
  handleSearch()
}
const handleSelectionChange = (rows) => { selectedIds.value = rows.map(r => r.payslipId) }

// 员工下拉（走工资条模块自己的接口，不依赖 system:user:read 权限）
const employeeOptions = ref([])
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

// 弹窗表单
const dialogVisible = ref(false)
const isEdit = ref(false)
const formRef = ref(null)
const formData = reactive({ payslipId: null, userId: null, year: new Date().getFullYear(), month: new Date().getMonth() + 1, items: [] })
const formRules = {
  userId: [{ required: true, message: '请选择员工', trigger: 'change' }],
  year: [{ required: true, message: '请选择年份', trigger: 'change' }],
  month: [{ required: true, message: '请选择月份', trigger: 'change' }]
}
const summary = computed(() => {
  let gross = 0, deduct = 0
  ;(formData.items || []).forEach(item => {
    const val = Number(item.amount) || 0
    if (item.itemType === 'DEDUCT') deduct += val
    else gross += val
  })
  return { gross: gross.toFixed(2), deduct: deduct.toFixed(2), net: (gross - deduct).toFixed(2) }
})

const handleAdd = () => {
  isEdit.value = false
  formData.payslipId = null
  formData.userId = null
  formData.year = new Date().getFullYear()
  formData.month = new Date().getMonth() + 1
  formData.items = [
    { itemName: '基本工资', itemCode: 'BASIC_SALARY', itemType: 'EARN', amount: 0, remark: '' },
    { itemName: '岗位工资', itemCode: 'POST_SALARY', itemType: 'EARN', amount: 0, remark: '' },
    { itemName: '绩效工资', itemCode: 'PERFORMANCE_SALARY', itemType: 'EARN', amount: 0, remark: '' },
    { itemName: '社保个人', itemCode: 'SOCIAL_PERSONAL', itemType: 'DEDUCT', amount: 0, remark: '' },
    { itemName: '公积金个人', itemCode: 'FUND_PERSONAL', itemType: 'DEDUCT', amount: 0, remark: '' },
    { itemName: '个税', itemCode: 'TAX', itemType: 'DEDUCT', amount: 0, remark: '' }
  ]
  dialogVisible.value = true
}
const handleEdit = async (row) => {
  isEdit.value = true
  try {
    const res = await payslipGetApi(row.payslipId)
    const data = res.data || res.result || res || {}
    const p = data.payslip || data || {}
    formData.payslipId = p.payslipId || p.id
    formData.userId = p.userId
    formData.year = p.year
    formData.month = p.month
    formData.items = (data.items || []).map(it => ({
      itemId: it.itemId,
      itemName: it.itemName,
      itemCode: it.itemCode,
      itemType: it.itemType,
      amount: Number(it.amount) || 0,
      remark: it.remark,
      sortOrder: it.sortOrder
    }))
    dialogVisible.value = true
  } catch (e) {
    ElMessage.error('获取详情失败')
  }
}
const addItem = () => formData.items.push({ itemName: '', itemCode: '', itemType: 'EARN', amount: 0, remark: '' })
const removeItem = (idx) => formData.items.splice(idx, 1)

const handleSubmit = async () => {
  await formRef.value.validate()
  if (formData.items.length === 0) return ElMessage.warning('请至少添加一条薪酬项目')
  try {
    const payload = {
      payslipId: isEdit.value ? formData.payslipId : undefined,
      userId: formData.userId,
      year: Number(formData.year),
      month: Number(formData.month),
      items: formData.items.map((it, idx) => ({
        itemId: it.itemId,
        itemName: it.itemName,
        itemCode: it.itemCode,
        itemType: it.itemType,
        amount: Number(it.amount),
        remark: it.remark,
        sortOrder: it.sortOrder || idx + 1
      }))
    }
    await payslipSaveApi(payload)
    ElMessage.success('保存成功')
    dialogVisible.value = false
    loadData()
  } catch (e) {
    ElMessage.error(e?.message || '保存失败')
  }
}

const handleDelete = (row) => {
  ElMessageBox.confirm('确定删除该工资条吗？', '提示', { type: 'warning' })
    .then(async () => {
      await payslipDeleteApi(row.payslipId)
      ElMessage.success('删除成功')
      loadData()
    })
    .catch(() => {})
}
const handleBatchDelete = () => {
  ElMessageBox.confirm(`确定删除选中的 ${selectedIds.value.length} 条工资条吗？`, '提示', { type: 'warning' })
    .then(async () => {
      await Promise.all(selectedIds.value.map(id => payslipDeleteApi(id)))
      ElMessage.success('删除成功')
      selectedIds.value = []
      loadData()
    })
    .catch(() => {})
}

const handlePublish = async (row) => {
  try {
    const res = await payslipPublishApi(row.payslipId)
    // 响应拦截器在 code===200 时已解包，res 即 {mailSent, mailError}
    const data = res?.data || res?.result || res || {}
    if (data.mailSent === false) {
      ElMessage.warning(`已发布，但邮件未发出：${data.mailError || '未知原因'}`)
    } else {
      ElMessage.success('发布成功，工资条已发送到员工收件箱')
    }
    loadData()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '发布失败')
  }
}

// 批量发送结果
const sendResultVisible = ref(false)
const sendResult = reactive({ success: 0, fail: 0, errors: [] })
const showSendResult = (res) => {
  // 响应拦截器在 code===200 时已解包，res 即 {success, fail, errors}
  const data = res?.data || res?.result || res || {}
  Object.assign(sendResult, {
    success: data.success ?? 0,
    fail: data.fail ?? 0,
    errors: data.errors || []
  })
  sendResultVisible.value = true
}

const handleBatchSend = async () => {
  try {
    const res = await payslipBatchSendApi(selectedIds.value)
    showSendResult(res)
    selectedIds.value = []
    loadData()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '发送失败')
  }
}

// 详情
const detailVisible = ref(false)
const detail = reactive({})
const detailItems = ref([])
const detailTitle = computed(() => detail.title ? `${detail.title} - ${detail.employeeName}` : '工资条详情')
const handleView = async (row) => {
  try {
    const res = await payslipGetApi(row.payslipId)
    const data = res.data || res.result || res || {}
    const p = data.payslip || data || {}
    Object.assign(detail, p, {
      publishedText: p.published === 1 ? '已发布' : '未发布',
      readText: p.readFlag === 1 ? '已读' : '未读'
    })
    detailItems.value = data.items || []
    detailVisible.value = true
  } catch (e) {
    ElMessage.error('获取详情失败')
  }
}
const sendSingle = async (id) => {
  try {
    await payslipBatchSendApi([id])
    ElMessage.success('发送成功')
  } catch (e) {
    ElMessage.error('发送失败')
  }
}

const downloadTemplate = async () => {
  try {
    const res = await payslipTemplateApi()
    const blob = new Blob([res.data], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' })
    const link = document.createElement('a')
    link.href = URL.createObjectURL(blob)
    link.download = '工资条导入模板.xlsx'
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(link.href)
  } catch (e) {
    ElMessage.error('模板下载失败')
  }
}
const onImportFileChange = (file) => {
  importFile.value = file.raw
  importResult.value = null
}
const handleImport = async () => {
  if (!importFile.value) return ElMessage.warning('请选择要导入的文件')
  importLoading.value = true
  importResult.value = null
  try {
    const res = await payslipImportApi(importFile.value)
    const data = res.data || res.result || res || {}
    importResult.value = {
      success: data.success || 0,
      fail: data.fail || 0,
      errors: data.errors || []
    }
    ElMessage.success(`导入完成，成功 ${importResult.value.success} 条`)
    loadData()
  } catch (e) {
    ElMessage.error(e?.message || '导入失败')
  } finally {
    importLoading.value = false
  }
}

onMounted(() => { loadData(); loadEmployees() })
</script>

<style scoped lang="scss">
.page-container { padding: 0; }
.page-header { margin: 20px 0 24px; }
.search-bar { background: transparent; padding: 0; border-radius: 0; margin-bottom: 16px; }
.month-summary {
  display: flex; align-items: center; gap: 24px; padding: 12px 16px;
  background: var(--oa-surface-muted, #f5f7fa); border-left: 3px solid var(--oa-primary, #409eff);
  font-size: 14px; color: var(--oa-muted, #606266);
  .period { font-weight: 600; color: var(--oa-text, #303133); }
  b { color: var(--oa-text, #303133); font-size: 15px; }
  .net { color: #f56c6c; }
}
.card-box { background: transparent; padding: 0; border-radius: 0; }
.sub-title { font-size: 15px; font-weight: 600; color: var(--oa-text, #303133); }
.summary-bar {
  display: flex; justify-content: flex-end; gap: 24px; font-size: 14px; color: var(--oa-muted, #606266);
  b { color: var(--oa-text, #303133); font-size: 16px; }
  .net { color: #f56c6c; }
}
.flex-between { display: flex; justify-content: space-between; align-items: center; }
.flex-center { display: flex; justify-content: center; align-items: center; }
.mb-10 { margin-bottom: 10px; }
.mb-12 { margin-bottom: 12px; }
.mb-16 { margin-bottom: 16px; }
.mt-16 { margin-top: 16px; }
.import-result {
  p { margin: 6px 0; font-size: 14px; color: #606266; }
}
.import-errors {
  margin-top: 10px; padding: 10px 12px; background: #fef0f0; border-radius: 4px; max-height: 180px; overflow: auto;
  .import-error-item { font-size: 13px; color: #f56c6c; line-height: 1.6; }
}
</style>
