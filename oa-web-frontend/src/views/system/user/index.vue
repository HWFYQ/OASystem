<template>
  <div class="page-container">
    <!-- 页面标题 -->
    <div class="page-header mb-16">
      <h2 style="margin:0;">用户管理</h2>
    </div>

    <!-- 搜索栏 -->
    <div class="search-bar">
      <el-form :inline="true" :model="searchForm" @submit.prevent>
        <el-form-item label="用户名">
          <el-input v-model="searchForm.userName" placeholder="请输入用户名" clearable />
        </el-form-item>
        <el-form-item label="真实姓名">
          <el-input v-model="searchForm.realName" placeholder="请输入真实姓名" clearable />
        </el-form-item>
        <el-form-item label="部门">
          <el-select v-model="searchForm.deptId" placeholder="请选择部门" clearable style="width:200px;">
            <el-option v-for="d in deptList" :key="d.id" :label="d.name" :value="d.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="员工类型">
          <el-select v-model="searchForm.employmentType" placeholder="全部类型" clearable style="width:140px;">
            <el-option v-for="item in employmentOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="RefreshLeft" @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <!-- 表格卡片 -->
    <div class="card-box">
      <!-- 操作按钮 -->
      <div class="flex-between mb-10">
        <div>
          <el-button type="primary" :icon="Plus" @click="handleAdd">新增</el-button>
          <el-button type="danger" :icon="Delete" :disabled="selectedIds.length === 0" @click="handleBatchDelete">批量删除</el-button>
        </div>
      </div>

      <!-- 表格 -->
      <el-table :data="tableData" border stripe @selection-change="handleSelectionChange" style="width:100%;">
        <el-table-column type="selection" width="50" align="center" />
        <el-table-column prop="id" label="ID" width="70" align="center" />
        <el-table-column prop="username" label="用户名" width="120" />
        <el-table-column prop="realName" label="真实姓名" width="100" />
        <el-table-column prop="gender" label="性别" width="70" align="center">
          <template #default="{ row }">
            <el-tooltip v-if="row.gender === 1" content="男" placement="top">
              <el-icon class="gender-icon gender-icon--male"><Male /></el-icon>
            </el-tooltip>
            <el-tooltip v-else-if="row.gender === 0" content="女" placement="top">
              <el-icon class="gender-icon gender-icon--female"><Female /></el-icon>
            </el-tooltip>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="phone" label="手机号" width="130" />
        <el-table-column prop="companyEmail" label="公司邮箱" width="180" show-overflow-tooltip />
        <el-table-column prop="personalMail" label="个人邮箱" width="180" show-overflow-tooltip />
        <el-table-column prop="deptName" label="部门名称" width="120" />
        <el-table-column label="核心用户类型" width="130" show-overflow-tooltip>
          <template #default="{ row }">{{ row.roleName || '-' }}</template>
        </el-table-column>
        <el-table-column label="主管职责" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.functionalRoleNames?.join('、') || '-' }}</template>
        </el-table-column>
        <el-table-column label="员工类型" width="100" align="center">
          <template #default="{ row }"><el-tag :type="employmentMeta(row.employmentType).type">{{ employmentMeta(row.employmentType).label }}</el-tag></template>
        </el-table-column>
        <el-table-column label="账号状态" width="100" align="center">
          <template #default="{ row }"><el-tag :type="accountMeta(row.accountStatus).type">{{ accountMeta(row.accountStatus).label }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="positionName" label="职位名称" width="120" />
        <el-table-column prop="hireDate" label="入职日期" width="110" />
        <el-table-column prop="lastLoginTime" label="最后登录时间" width="170" />
        <el-table-column prop="status" label="状态" width="80" align="center">
          <template #default="{ row }">
            <el-switch v-model="row.status" :active-value="1" :inactive-value="0" @change="handleStatusChange(row)" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :icon="Edit" @click="handleEdit(row)">编辑</el-button>
            <el-button link type="warning" :icon="Key" @click="handleResetPwd(row)">重置密码</el-button>
            <el-button link type="danger" :icon="Delete" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 分页 -->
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
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="860px" destroy-on-close>
      <el-form ref="formRef" :model="formData" :rules="formRules" label-width="90px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="用户名" prop="username">
              <el-input v-model="formData.username" placeholder="请输入用户名" :disabled="isEdit" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="真实姓名" prop="realName">
              <el-input v-model="formData.realName" placeholder="请输入真实姓名" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="员工工号" prop="employeeNo">
              <el-input v-model="formData.employeeNo" placeholder="请输入员工工号" />
            </el-form-item>
          </el-col>
          <el-col :span="12" v-if="!isEdit">
            <el-form-item label="密码" prop="password">
              <el-input v-model="formData.password" type="password" placeholder="请输入密码" show-password />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="性别" prop="gender">
              <el-radio-group v-model="formData.gender">
                <el-radio :label="1">男</el-radio>
                <el-radio :label="0">女</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="手机号" prop="phone">
              <el-input v-model="formData.phone" placeholder="请输入手机号" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="公司邮箱" prop="companyEmail">
              <el-input v-model="formData.companyEmail" placeholder="请输入公司邮箱" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="个人邮箱" prop="personalMail">
              <el-input v-model="formData.personalMail" placeholder="请输入个人邮箱" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="身份证" prop="idCard">
              <el-input v-model="formData.idCard" placeholder="请输入身份证号" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="部门" prop="deptId">
              <el-select v-model="formData.deptId" placeholder="请选择部门" style="width:100%;" @change="handleDeptChange">
                <el-option v-for="d in deptList" :key="d.id" :label="d.name" :value="d.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="职位" prop="positionId">
              <el-select v-model="formData.positionId" placeholder="请选择职位" style="width:100%;">
                <el-option v-for="p in positionList" :key="p.id" :label="p.name" :value="p.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="核心类型" prop="coreRoleId">
              <el-select v-model="formData.coreRoleId" placeholder="请选择核心用户类型" style="width:100%;">
                <el-option v-for="r in coreRoles" :key="r.id" :label="r.name" :value="r.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="主管职责" prop="functionalRoleIds">
              <el-select v-model="formData.functionalRoleIds" multiple collapse-tags collapse-tags-tooltip clearable placeholder="按职责选择，可不选" style="width:100%;">
                <el-option v-for="r in functionalRoles" :key="r.id" :label="r.name" :value="r.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="员工类型" prop="employmentType">
              <el-select v-model="formData.employmentType" style="width:100%;" @change="handleEmploymentTypeChange">
                <el-option v-for="item in employmentOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="账号状态" prop="accountStatus">
              <el-select v-model="formData.accountStatus" style="width:100%;">
                <el-option v-for="item in accountOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="入职日期" prop="hireDate">
              <el-date-picker v-model="formData.hireDate" type="date" value-format="YYYY-MM-DD" placeholder="请选择日期" style="width:100%;" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="地址" prop="address">
              <el-input v-model="formData.address" type="textarea" :rows="2" placeholder="请输入地址" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="handleSubmit">确定</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码弹窗 -->
    <el-dialog v-model="pwdDialogVisible" title="重置密码" width="450px" destroy-on-close>
      <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="90px">
        <el-form-item label="新密码" prop="password">
          <el-input v-model="pwdForm.password" type="password" placeholder="请输入新密码" show-password />
        </el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword">
          <el-input v-model="pwdForm.confirmPassword" type="password" placeholder="请再次输入新密码" show-password />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="handleSubmitPwd">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, RefreshLeft, Plus, Delete, Edit, Key, Male, Female } from '@element-plus/icons-vue'
import {
  userPageApi,
  userAddApi,
  userUpdateApi,
  userDeleteApi,
  userResetPasswordApi,
  deptListApi,
  roleListApi,
  positionListApi,
  positionByDeptApi
} from '@/api/system'

// 搜索条件
const searchForm = reactive({
  userName: '',
  realName: '',
  deptId: null,
  employmentType: ''
})

const employmentOptions = [
  { label: '实习生', value: 'INTERN' }, { label: '试用员工', value: 'PROBATION' },
  { label: '正式员工', value: 'REGULAR' }, { label: '外包人员', value: 'OUTSOURCED' }
]
const accountOptions = [
  { label: '待生效', value: 'PENDING' }, { label: '正常', value: 'ACTIVE' },
  { label: '已停用', value: 'SUSPENDED' }, { label: '已到期', value: 'EXPIRED' },
  { label: '已离职', value: 'DEPARTED' }
]
const employmentMeta = value => ({ INTERN: { label: '实习生', type: 'warning' }, PROBATION: { label: '试用', type: 'primary' }, REGULAR: { label: '正式', type: 'success' }, OUTSOURCED: { label: '外包', type: 'info' } }[value] || { label: value || '-', type: 'info' })
const accountMeta = value => ({ PENDING: { label: '待生效', type: 'warning' }, ACTIVE: { label: '正常', type: 'success' }, SUSPENDED: { label: '已停用', type: 'danger' }, EXPIRED: { label: '已到期', type: 'info' }, DEPARTED: { label: '已离职', type: 'info' } }[value] || { label: value || '-', type: 'info' })

// 分页
const page = reactive({
  current: 1,
  size: 10,
  total: 0
})

// 表格数据
const tableData = ref([])
const selectedIds = ref([])

// 下拉数据
const deptList = ref([])
const roleList = ref([])
const coreRoles = computed(() => roleList.value.filter(role => role.roleType === 'CORE'))
const functionalRoles = computed(() => roleList.value.filter(role => role.roleType === 'FUNCTIONAL'))
const positionList = ref([])

function normalizeUserRows(list) {
  if (!Array.isArray(list)) return []
  return list.map(r => {
    const row = { ...r }
    row.userId = row.userId ?? row.id ?? row.user_id
    row.id = row.userId
    row.username = row.username ?? row.userName ?? row.user_name ?? ''
    row.realName = row.realName ?? row.userRealname ?? row.user_realname ?? row.real_name ?? row.nickname ?? ''
    row.gender = normalizeGender(row.gender ?? row.userSex ?? row.user_sex ?? row.sex)
    row.phone = row.phone ?? row.userMobile ?? row.user_mobile ?? row.mobile ?? ''
    row.companyEmail = row.companyEmail ?? row.company_email ?? row.email ?? row.userEmail ?? row.user_email ?? ''
    row.personalMail = row.personalMail ?? row.personal_mail ?? row.personalEmail ?? row.personal_email ?? ''
    row.idCard = row.idCard ?? row.userIdcard ?? row.user_idcard ?? row.id_card ?? ''
    row.deptId = row.deptId ?? row.dept_id
    row.positionId = row.positionId ?? row.position_id
    row.roleId = row.roleId ?? row.role_id
    row.roleIds = row.roleIds ?? row.role_ids ?? (row.roleId ? [row.roleId] : [])
    row.deptName = row.deptName ?? row.dept_name ?? ''
    row.roleName = row.roleName ?? row.role_name ?? ''
    row.roleNames = row.roleNames ?? row.role_names ?? (row.roleName ? [row.roleName] : [])
    row.functionalRoleIds = row.functionalRoleIds ?? row.functional_role_ids ?? row.roleIds.filter(id => Number(id) !== Number(row.roleId))
    row.functionalRoleNames = row.functionalRoleNames ?? row.functional_role_names ?? []
    row.positionName = row.positionName ?? row.position_name ?? ''
    row.hireDate = row.hireDate ?? row.userJointime ?? row.user_jointime ?? row.hire_date ?? ''
    row.lastLoginTime = row.lastLoginTime ?? row.userLastlogintime ?? row.user_lastlogintime ?? row.last_login_time ?? ''
    row.status = Number(row.status ?? row.userIsoffice ?? row.user_isoffice ?? row.is_enable ?? 1)
    row.address = row.address ?? row.userAddress ?? row.user_address ?? ''
    row.employeeNo = row.employeeNo ?? row.employee_no ?? ''
    row.employmentType = row.employmentType ?? row.employment_type ?? 'REGULAR'
    row.accountStatus = row.accountStatus ?? row.account_status ?? (row.status === 1 ? 'ACTIVE' : 'SUSPENDED')
    return row
  })
}

function normalizeGender(value) {
  if (value === 0 || value === '0' || value === '女') return 0
  if (value === 1 || value === '1' || value === '男') return 1
  return -1
}

function toUserPayload(data, includePassword = false) {
  const payload = {
    userId: data.userId ?? data.id ?? null,
    userName: data.username?.trim(),
    userRealname: data.realName?.trim(),
    userSex: normalizeGender(data.gender) === 0 ? '女' : '男',
    userMobile: data.phone?.trim() || null,
    companyEmail: data.companyEmail?.trim() || null,
    personalMail: data.personalMail?.trim() || null,
    userIdcard: data.idCard?.trim() || null,
    deptId: data.deptId ?? null,
    positionId: data.positionId ?? null,
    roleId: data.coreRoleId ?? data.roleId ?? null,
    roleIds: [data.coreRoleId ?? data.roleId, ...(data.functionalRoleIds || [])].filter(Boolean),
    employeeNo: data.employeeNo?.trim() || null,
    employmentType: data.employmentType || 'REGULAR',
    accountStatus: data.accountStatus || 'ACTIVE',
    userAddress: data.address?.trim() || null,
    userJointime: data.hireDate || null,
    userIsoffice: (data.accountStatus || 'ACTIVE') === 'ACTIVE' ? 1 : 0
  }
  if (includePassword) payload.password = data.password
  return payload
}

function normalizeDictRows(list) {
  if (!Array.isArray(list)) return []
  return list.map(r => {
    const row = { ...r }
    row.id = row.id ?? row.deptId ?? row.dept_id ?? row.roleId ?? row.role_id ?? row.positionId ?? row.position_id ?? row.value
    row.name = row.name ?? row.deptName ?? row.dept_name ?? row.roleName ?? row.role_name ?? row.positionName ?? row.position_name ?? row.label ?? ''
    row.roleCode = row.roleCode ?? row.role_code ?? ''
    row.roleType = row.roleType ?? row.role_type ?? (['SYS_ADMIN', 'COMPANY_LEADER', 'DEPT_MANAGER', 'EMPLOYEE'].includes(row.roleCode) ? 'CORE' : (['HR_SPECIALIST', 'FINANCE', 'ADMIN_SPECIALIST'].includes(row.roleCode) ? 'FUNCTIONAL' : 'LEGACY'))
    return row
  })
}

function normalizePositionRows(list) {
  if (!Array.isArray(list)) return []
  return list.map(row => ({
    ...row,
    id: row.positionId ?? row.position_id ?? row.id,
    name: row.name ?? row.positionName ?? row.position_name ?? '',
    deptId: row.deptId ?? row.dept_id ?? null
  }))
}

// 弹窗相关
const dialogVisible = ref(false)
const dialogTitle = ref('新增用户')
const isEdit = ref(false)
const submitLoading = ref(false)
const formRef = ref(null)

// 表单数据
const formData = reactive({
  id: null,
  username: '',
  realName: '',
  employeeNo: '',
  password: '',
  gender: 1,
  phone: '',
  companyEmail: '',
  personalMail: '',
  idCard: '',
  deptId: null,
  positionId: null,
  roleId: null,
  roleIds: [],
  coreRoleId: null,
  functionalRoleIds: [],
  employmentType: 'REGULAR',
  accountStatus: 'ACTIVE',
  address: '',
  hireDate: '',
  status: 1
})

// 表单校验
const formRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  realName: [{ required: true, message: '请输入真实姓名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
  gender: [{ required: true, message: '请选择性别', trigger: 'change' }],
  phone: [
    { pattern: /^1[3-9]\d{9}$/, message: '请输入正确的手机号', trigger: 'blur' }
  ],
  companyEmail: [
    { type: 'email', message: '请输入正确的公司邮箱地址', trigger: 'blur' }
  ],
  personalMail: [
    { type: 'email', message: '请输入正确的个人邮箱地址', trigger: 'blur' }
  ],
  deptId: [{ required: true, message: '请选择部门', trigger: 'change' }],
  coreRoleId: [{ required: true, message: '请选择一个核心用户类型', trigger: 'change' }],
  employmentType: [{ required: true, message: '请选择员工类型', trigger: 'change' }],
  accountStatus: [{ required: true, message: '请选择账号状态', trigger: 'change' }],
}

// 重置密码弹窗
const pwdDialogVisible = ref(false)
const pwdFormRef = ref(null)
const pwdForm = reactive({
  userId: null,
  password: '123456',
  confirmPassword: '123456'
})
const pwdRules = {
  password: [{ required: true, message: '请输入新密码', trigger: 'blur' }, { min: 6, message: '密码长度至少6位', trigger: 'blur' }],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (rule, value, callback) => {
        if (value !== pwdForm.password) callback(new Error('两次输入密码不一致'))
        else callback()
      },
      trigger: 'blur'
    }
  ]
}

// 加载列表
const loadData = async () => {
  try {
    const res = await userPageApi({
      current: page.current,
      size: page.size,
      userName: searchForm.userName.trim() || undefined,
      realName: searchForm.realName.trim() || undefined,
      deptId: searchForm.deptId ?? undefined,
      employmentType: searchForm.employmentType || undefined
    })
    if (res && Array.isArray(res.records)) {
      tableData.value = normalizeUserRows(res.records)
      page.total = res.total || 0
    } else if (Array.isArray(res)) {
      tableData.value = normalizeUserRows(res)
      page.total = res.length
    } else {
      tableData.value = []
      page.total = 0
    }
  } catch (e) {
    tableData.value = []
    page.total = 0
  }
}

// 加载部门列表
const loadDeptList = async () => {
  try {
    const res = await deptListApi()
    if (Array.isArray(res)) {
      deptList.value = normalizeDictRows(res)
    } else if (res && Array.isArray(res.records)) {
      deptList.value = normalizeDictRows(res.records)
    } else {
      deptList.value = []
    }
  } catch (e) {
    deptList.value = []
  }
}

// 加载角色列表
const loadRoleList = async () => {
  try {
    const res = await roleListApi()
    if (Array.isArray(res)) {
      roleList.value = normalizeDictRows(res)
    } else if (res && Array.isArray(res.records)) {
      roleList.value = normalizeDictRows(res.records)
    } else {
      roleList.value = []
    }
  } catch (e) {
    roleList.value = []
  }
}

// 加载职位列表
const loadPositionList = async (deptId) => {
  try {
    let res
    if (deptId) {
      res = await positionByDeptApi(deptId)
    } else {
      res = await positionListApi()
    }
    if (Array.isArray(res)) {
      positionList.value = normalizePositionRows(res)
    } else if (res && Array.isArray(res.records)) {
      positionList.value = normalizePositionRows(res.records)
    } else {
      positionList.value = []
    }
  } catch (e) {
    positionList.value = []
  }
}

// 搜索
const handleSearch = () => {
  page.current = 1
  loadData()
}

// 重置
const handleReset = () => {
  searchForm.userName = ''
  searchForm.realName = ''
  searchForm.deptId = null
  searchForm.employmentType = ''
  page.current = 1
  loadData()
}

// 多选
const handleSelectionChange = (rows) => {
  selectedIds.value = rows.map(r => r.id)
}

// 部门变更（联动职位）
const handleDeptChange = (deptId) => {
  formData.positionId = null
  loadPositionList(deptId)
}

// 新增
const handleAdd = () => {
  isEdit.value = false
  dialogTitle.value = '新增用户'
  Object.assign(formData, {
    id: null,
    username: '',
    realName: '',
    employeeNo: '',
    password: '',
    gender: 1,
    phone: '',
    companyEmail: '',
    personalMail: '',
    idCard: '',
    deptId: null,
    positionId: null,
    roleId: null,
    roleIds: [],
    coreRoleId: null,
    functionalRoleIds: [],
    employmentType: 'REGULAR',
    accountStatus: 'ACTIVE',
    address: '',
    hireDate: '',
    status: 1
  })
  loadPositionList()
  dialogVisible.value = true
}

// 编辑
const handleEdit = (row) => {
  isEdit.value = true
  dialogTitle.value = '编辑用户'
  Object.assign(formData, {
    ...row,
    coreRoleId: row.roleId,
    functionalRoleIds: row.functionalRoleIds || [],
    password: ''
  })
  loadPositionList(row.deptId)
  dialogVisible.value = true
}

const handleEmploymentTypeChange = value => {
  if (value === 'INTERN') formData.functionalRoleIds = []
}

// 提交
const handleSubmit = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  if (formData.positionId != null) {
    const selectedPosition = positionList.value.find(item => Number(item.id) === Number(formData.positionId))
    if (!selectedPosition || Number(selectedPosition.deptId) !== Number(formData.deptId)) {
      ElMessage.error('请选择当前部门下的有效职位')
      return
    }
  }
  submitLoading.value = true
  try {
    if (isEdit.value) {
      await userUpdateApi(toUserPayload(formData))
      ElMessage.success('编辑成功')
    } else {
      await userAddApi(toUserPayload(formData, true))
      ElMessage.success('新增成功')
    }
    dialogVisible.value = false
    loadData()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  } finally {
    submitLoading.value = false
  }
}

// 删除单个
const handleDelete = (row) => {
  ElMessageBox.confirm(`确定要删除用户「${row.realName}」吗？`, '提示', {
    type: 'warning',
    confirmButtonText: '确定',
    cancelButtonText: '取消'
  }).then(async () => {
    try {
      const userId = row.userId ?? row.id
      if (!userId) throw new Error('用户ID不存在')
      await userDeleteApi(userId)
      ElMessage.success('删除成功')
      loadData()
    } catch (e) {
      ElMessage.error('删除失败')
    }
  }).catch(() => {})
}

// 批量删除
const handleBatchDelete = () => {
  ElMessageBox.confirm(`确定要删除选中的 ${selectedIds.value.length} 条数据吗？`, '提示', {
    type: 'warning',
    confirmButtonText: '确定',
    cancelButtonText: '取消'
  }).then(async () => {
    try {
      await Promise.all(selectedIds.value.filter(Boolean).map(id => userDeleteApi(id)))
      ElMessage.success('批量删除成功')
      loadData()
    } catch (e) {
      ElMessage.error('批量删除失败')
    }
  }).catch(() => {})
}

// 状态切换
const handleStatusChange = async (row) => {
  try {
    row.accountStatus = Number(row.status) === 1 ? 'ACTIVE' : 'SUSPENDED'
    await userUpdateApi(toUserPayload(row))
    ElMessage.success('用户状态已更新')
  } catch (e) {
    ElMessage.error(e.message || '用户状态更新失败')
    loadData()
  }
}

// 重置密码
const handleResetPwd = (row) => {
  pwdForm.userId = row.id
  pwdForm.password = '123456'
  pwdForm.confirmPassword = '123456'
  pwdDialogVisible.value = true
}

const handleSubmitPwd = async () => {
  const valid = await pwdFormRef.value.validate().catch(() => false)
  if (!valid) return
  submitLoading.value = true
  try {
    await userResetPasswordApi(pwdForm.userId, pwdForm.password)
    ElMessage.success('密码重置成功')
    pwdDialogVisible.value = false
  } catch (e) {
    ElMessage.error(e.message || '密码重置失败')
  } finally {
    submitLoading.value = false
  }
}

onMounted(() => {
  loadData()
  loadDeptList()
  loadRoleList()
  loadPositionList()
})
</script>

<style scoped lang="scss">
.page-header {
  padding: 4px 0;
  h2 {
    font-size: 18px;
    color: #303133;
    font-weight: 600;
  }
}
.mt-16 {
  margin-top: 16px;
}
.gender-icon {
  font-size: 20px;
  vertical-align: middle;

  &--male {
    color: #409eff;
  }

  &--female {
    color: #f56c6c;
  }
}
</style>
