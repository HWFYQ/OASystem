<template>
  <div class="page-container">
    <div class="page-header">
      <div>
        <h2>注册审批</h2>
        <p>审核通过后，申请人才可以使用用户名登录系统。</p>
      </div>
      <el-radio-group v-model="filters.status" @change="handleStatusChange">
        <el-radio-button :value="0">待审批</el-radio-button>
        <el-radio-button :value="1">已通过</el-radio-button>
        <el-radio-button :value="2">已驳回</el-radio-button>
      </el-radio-group>
    </div>

    <div class="search-bar">
      <el-form :inline="true" @submit.prevent="handleSearch">
        <el-form-item label="工号">
          <el-input v-model.trim="filters.employeeNo" clearable placeholder="输入工号" />
        </el-form-item>
        <el-form-item label="姓名">
          <el-input v-model.trim="filters.realName" clearable placeholder="输入姓名" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="RefreshLeft" @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="card-box">
      <el-table v-loading="loading" :data="rows" border stripe empty-text="暂无注册申请">
        <el-table-column prop="userName" label="用户名" min-width="120" />
        <el-table-column prop="employeeNo" label="工号" min-width="120" />
        <el-table-column prop="realName" label="姓名" min-width="100" />
        <el-table-column prop="mobile" label="手机号" min-width="130" />
        <el-table-column prop="companyEmail" label="公司邮箱" min-width="190" show-overflow-tooltip />
        <el-table-column prop="personalMail" label="个人邮箱" min-width="190" show-overflow-tooltip />
        <el-table-column prop="applyTime" label="申请时间" min-width="165" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }"><el-tag :type="statusMeta(row.registrationStatus).type">{{ statusMeta(row.registrationStatus).label }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="reviewerName" label="审核人" min-width="100" />
        <el-table-column prop="reviewRemark" label="审核意见" min-width="180" show-overflow-tooltip />
        <el-table-column v-if="filters.status === 0" label="操作" width="150" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="success" :icon="CircleCheck" @click="approve(row)">通过</el-button>
            <el-button link type="danger" :icon="CircleClose" @click="openReject(row)">驳回</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination-wrap">
        <el-pagination v-model:current-page="page.current" v-model:page-size="page.size" :total="page.total"
          :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next" background
          @size-change="loadData" @current-change="loadData" />
      </div>
    </div>

    <el-dialog v-model="rejectVisible" title="驳回注册申请" width="460px" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="审核意见" required>
          <el-input v-model.trim="rejectRemark" type="textarea" :rows="4" maxlength="255" show-word-limit placeholder="请填写驳回原因" />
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
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleCheck, CircleClose, RefreshLeft, Search } from '@element-plus/icons-vue'
import { registrationPageApi, registrationReviewApi } from '@/api/system'

const loading = ref(false)
const reviewLoading = ref(false)
const rows = ref([])
const filters = reactive({ status: 0, employeeNo: '', realName: '' })
const page = reactive({ current: 1, size: 10, total: 0 })
const rejectVisible = ref(false)
const rejectRemark = ref('')
const selected = ref(null)

const statusMeta = status => ({
  0: { label: '待审批', type: 'warning' },
  1: { label: '已通过', type: 'success' },
  2: { label: '已驳回', type: 'danger' }
}[Number(status)] || { label: '未知', type: 'info' })

async function loadData() {
  loading.value = true
  try {
    const data = await registrationPageApi({ ...filters, current: page.current, size: page.size })
    rows.value = data?.records || []
    page.total = Number(data?.total || 0)
  } finally {
    loading.value = false
  }
}

function handleSearch() { page.current = 1; loadData() }
function handleStatusChange() { page.current = 1; loadData() }
function handleReset() { filters.employeeNo = ''; filters.realName = ''; handleSearch() }

function approve(row) {
  ElMessageBox.confirm(`确认通过「${row.realName}（${row.userName} / ${row.employeeNo}）」的注册申请？`, '注册审批', {
    type: 'warning', confirmButtonText: '确认通过', cancelButtonText: '取消'
  }).then(async () => {
    await registrationReviewApi(row.userId, { approved: true, remark: '资料确认无误' })
    ElMessage.success('注册申请已通过')
    loadData()
  }).catch(() => {})
}

function openReject(row) {
  selected.value = row
  rejectRemark.value = ''
  rejectVisible.value = true
}

async function submitReject() {
  if (!rejectRemark.value) return ElMessage.warning('请填写驳回原因')
  reviewLoading.value = true
  try {
    await registrationReviewApi(selected.value.userId, { approved: false, remark: rejectRemark.value })
    ElMessage.success('注册申请已驳回')
    rejectVisible.value = false
    loadData()
  } finally {
    reviewLoading.value = false
  }
}

onMounted(loadData)
</script>

<style scoped lang="scss">
.page-header { display: flex; align-items: flex-end; justify-content: space-between; gap: 20px; margin-bottom: 16px; }
.page-header h2 { margin: 0; color: #26324a; font-size: 20px; }
.page-header p { margin: 6px 0 0; color: #8490a5; font-size: 13px; }
.pagination-wrap { display: flex; justify-content: center; margin-top: 18px; }
@media (max-width: 720px) { .page-header { align-items: flex-start; flex-direction: column; } }
</style>
