<template>
  <div class="page-container">
    <!-- 页面标题 -->
    <div class="page-header mb-16">
      <h2 style="margin:0;">部门管理</h2>
    </div>

    <div class="dept-workspace">
      <aside class="structure-panel" aria-label="部门结构图">
        <div class="structure-panel__head">
          <span class="structure-panel__icon"><el-icon><Connection /></el-icon></span>
          <h3>部门结构</h3>
        </div>
        <el-scrollbar class="structure-panel__body">
          <el-tree
            :data="structureTree"
            :props="treeProps"
            node-key="id"
            default-expand-all
            highlight-current
            :current-node-key="selectedDeptId"
            :expand-on-click-node="false"
            :empty-text="'暂无部门数据'"
            @node-click="handleStructureNodeClick"
          >
            <template #default="{ data }">
              <span class="structure-node">
                <el-icon class="structure-node__icon" :class="{ 'is-root': data.isOrganizationRoot }">
                  <OfficeBuilding v-if="data.isOrganizationRoot" />
                  <Connection v-else />
                </el-icon>
                <span class="structure-node__label">{{ data.name }}</span>
              </span>
            </template>
          </el-tree>
        </el-scrollbar>
      </aside>

      <!-- 表格卡片 -->
      <div class="card-box dept-table-panel">
      <!-- 操作按钮 -->
      <div class="flex-between mb-10">
        <div>
          <el-button type="primary" :icon="Plus" @click="handleAddTop">新增顶级部门</el-button>
        </div>
      </div>

      <!-- 表格 -->
      <el-table
        :data="tableData"
        border
        stripe
        row-key="id"
        :row-class-name="departmentRowClassName"
        :tree-props="{ children: 'children', hasChildren: 'hasChildren' }"
        default-expand-all
        style="width:100%;"
      >
        <el-table-column prop="id" label="ID" width="70" align="center" />
        <el-table-column prop="name" label="部门名称" min-width="180" />
        <el-table-column prop="address" label="地址" min-width="200" show-overflow-tooltip />
        <el-table-column prop="phone" label="电话" width="140" />
        <el-table-column prop="fax" label="传真" width="140" />
        <el-table-column prop="email" label="邮箱" width="180" show-overflow-tooltip />
        <el-table-column prop="managerName" label="部门经理" width="100" />
        <el-table-column prop="startDate" label="成立日期" width="110" />
        <el-table-column label="操作" width="260" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="success" :icon="FolderAdd" @click="handleAddChild(row)">新增子部门</el-button>
            <el-button link type="primary" :icon="Edit" @click="handleEdit(row)">编辑</el-button>
            <el-button link type="danger" :icon="Delete" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      </div>
    </div>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="680px" destroy-on-close>
      <el-form ref="formRef" :model="formData" :rules="formRules" label-width="90px">
        <el-row :gutter="16">
          <el-col :span="12" v-if="formData.parentId !== null">
            <el-form-item label="父部门" prop="parentId">
              <el-tree-select
                v-model="formData.parentId"
                :data="deptTree"
                :props="{ label: 'name', value: 'id', children: 'children' }"
                check-strictly
                clearable
                style="width:100%;"
                placeholder="请选择父部门"
                node-key="id"
                :default-expand-all="true"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="部门名称" prop="name">
              <el-input v-model="formData.name" placeholder="请输入部门名称" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="电话" prop="phone">
              <el-input v-model="formData.phone" placeholder="请输入电话" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="传真" prop="fax">
              <el-input v-model="formData.fax" placeholder="请输入传真" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="邮箱" prop="email">
              <el-input v-model="formData.email" placeholder="请输入邮箱" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="部门经理" prop="managerId">
              <el-select
                v-model="formData.managerId"
                placeholder="请选择部门经理"
                filterable
                clearable
                :loading="managerLoading"
                style="width:100%;"
              >
                <el-option
                  v-for="u in managerList"
                  :key="u.id"
                  :label="managerLabel(u)"
                  :value="u.id"
                />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="成立时间" prop="startDate">
              <el-date-picker v-model="formData.startDate" type="date" value-format="YYYY-MM-DD" placeholder="请选择日期" style="width:100%;" />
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
  </div>
</template>

<script setup>
import { computed, ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, FolderAdd, Edit, Delete, Connection, OfficeBuilding } from '@element-plus/icons-vue'
import {
  deptListApi,
  deptAddApi,
  deptUpdateApi,
  deptDeleteApi,
  deptManagerListApi
} from '@/api/system'

// 表格数据
const tableData = ref([])
const deptTree = ref([])
const selectedDeptId = ref(null)
const treeProps = { label: 'name', children: 'children' }
const structureTree = computed(() => [{
  id: 'organization-root',
  name: '组织架构',
  isOrganizationRoot: true,
  children: tableData.value
}])

// 弹窗相关
const dialogVisible = ref(false)
const dialogTitle = ref('新增顶级部门')
const submitLoading = ref(false)
const formRef = ref(null)

// 表单数据
const formData = reactive({
  id: null,
  name: '',
  parentId: null,
  address: '',
  phone: '',
  fax: '',
  email: '',
  managerId: null,
  startDate: ''
})

// 表单校验
const formRules = {
  name: [{ required: true, message: '请输入部门名称', trigger: 'blur' }],
  email: [
    { type: 'email', message: '请输入正确的邮箱地址', trigger: 'blur' }
  ]
}

// 部门经理候选项由后端按角色和账号状态筛选。
const managerList = ref([])
const managerLoading = ref(false)

// 把扁平列表转为树
const buildTree = (list, parentId = null) => {
  return list
    .filter(item => item.parentId === parentId || (parentId === null && !item.parentId))
    .map(item => {
      const children = buildTree(list, item.id)
      return {
        ...item,
        children: children.length ? children : undefined
      }
    })
}

function normalizeDeptRows(list) {
  if (!Array.isArray(list)) return []
  return list.map(r => {
    const row = { ...r }
    row.deptId = row.deptId ?? row.id ?? row.dept_id
    row.id = row.deptId
    row.name = row.name ?? row.deptName ?? row.dept_name ?? ''
    const parentId = row.parentId ?? row.parent_id ?? null
    row.parentId = parentId === 0 || parentId === '0' ? null : parentId
    row.address = row.address ?? row.deptFloor ?? row.dept_floor ?? ''
    row.phone = row.phone ?? row.deptTel ?? row.dept_tel ?? row.tel ?? ''
    row.fax = row.fax ?? ''
    row.email = row.email ?? row.deptEmail ?? row.dept_email ?? ''
    row.managerId = row.managerId ?? row.manager_id
    row.managerName = row.managerName ?? row.manager_name ?? ''
    row.startDate = row.startDate ?? row.deptStart ?? row.dept_start ?? ''
    row.deptFloor = row.deptFloor ?? row.dept_floor ?? ''
    return row
  })
}

function normalizeUserRows(list) {
  if (!Array.isArray(list)) return []
  return list.map(r => {
    const row = { ...r }
    row.id = row.id ?? row.userId ?? row.user_id
    row.realName = row.realName ?? row.userRealname ?? row.user_realname ?? row.real_name ?? row.nickname ?? ''
    row.username = row.username ?? row.userName ?? row.user_name ?? ''
    row.deptName = row.deptName ?? row.dept_name ?? ''
    return row
  })
}

function toDeptPayload(data) {
  return {
    deptId: data.id || null,
    deptName: data.name?.trim(),
    parentId: data.parentId || 0,
    deptFloor: data.address?.trim() || null,
    deptTel: data.phone?.trim() || null,
    deptEmail: data.email?.trim() || null,
    managerId: data.managerId || null,
    deptStart: data.startDate || null
  }
}

// 加载部门列表
const loadData = async () => {
  try {
    const res = await deptListApi()
    let list = []
    if (Array.isArray(res)) list = res
    else if (res && Array.isArray(res.records)) list = res.records
    const normalized = normalizeDeptRows(list)
    tableData.value = buildTree(normalized)
    deptTree.value = [{ id: null, name: '顶级部门', children: buildTree(normalized) }]
    if (selectedDeptId.value && !normalized.some(dept => dept.id === selectedDeptId.value)) {
      selectedDeptId.value = null
    }
  } catch (e) {
    tableData.value = []
    deptTree.value = [{ id: null, name: '顶级部门', children: [] }]
  }
}

function handleStructureNodeClick(data) {
  selectedDeptId.value = data.isOrganizationRoot ? null : data.id
}

function departmentRowClassName({ row }) {
  return row.id === selectedDeptId.value ? 'is-selected-department' : ''
}

const managerLabel = manager => {
  const name = manager.realName || manager.username
  const account = manager.username ? `（${manager.username}）` : ''
  const dept = manager.deptName ? ` - ${manager.deptName}` : ''
  return `${name}${account}${dept}`
}

const loadDepartmentManagers = async () => {
  managerLoading.value = true
  try {
    const res = await deptManagerListApi()
    const rows = Array.isArray(res) ? res : res?.records
    managerList.value = normalizeUserRows(rows)
  } catch (e) {
    managerList.value = []
  } finally {
    managerLoading.value = false
  }
}

// 重置表单
const resetForm = () => {
  Object.assign(formData, {
    id: null,
    name: '',
    parentId: null,
    address: '',
    phone: '',
    fax: '',
    email: '',
    managerId: null,
    startDate: ''
  })
}

// 新增顶级部门
const handleAddTop = () => {
  resetForm()
  dialogTitle.value = '新增顶级部门'
  formData.parentId = null
  dialogVisible.value = true
}

// 新增子部门
const handleAddChild = (row) => {
  resetForm()
  dialogTitle.value = `在「${row.name}」下新增子部门`
  formData.parentId = row.id
  dialogVisible.value = true
}

// 编辑
const handleEdit = (row) => {
  resetForm()
  dialogTitle.value = '编辑部门'
  Object.assign(formData, row)
  dialogVisible.value = true
}

// 提交
const handleSubmit = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitLoading.value = true
  try {
    const payload = toDeptPayload(formData)
    if (payload.deptId) {
      await deptUpdateApi(payload)
      ElMessage.success('编辑成功')
    } else {
      await deptAddApi(payload)
      ElMessage.success('新增成功')
    }
    dialogVisible.value = false
    await loadData()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  } finally {
    submitLoading.value = false
  }
}

// 删除
const handleDelete = (row) => {
  ElMessageBox.confirm(`确定要删除部门「${row.name}」吗？子部门也将一并删除。`, '提示', {
    type: 'warning',
    confirmButtonText: '确定',
    cancelButtonText: '取消'
  }).then(async () => {
    try {
      await deptDeleteApi(row.id)
      ElMessage.success('删除成功')
      await loadData()
    } catch (e) {
      ElMessage.error('删除失败')
    }
  }).catch(() => {})
}

onMounted(() => {
  loadData()
  loadDepartmentManagers()
})
</script>

<style scoped lang="scss">
.page-header {
  padding: 4px 0;
  h2 {
    font-size: 18px;
    color: var(--oa-text);
    font-weight: 600;
  }
}
.dept-workspace {
  display: grid;
  grid-template-columns: 276px minmax(0, 1fr);
  gap: 16px;
  align-items: stretch;
}
.structure-panel {
  min-height: 560px;
  background: var(--oa-surface);
  border: 1px solid var(--oa-border);
  border-radius: 8px;
  overflow: hidden;
}
.structure-panel__head {
  height: 58px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 16px;
  border-bottom: 1px solid var(--oa-border);
  h3 { margin: 0; color: var(--oa-text); font-size: 15px; font-weight: 600; }
}
.structure-panel__icon {
  width: 28px;
  height: 28px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--oa-primary);
  background: var(--oa-primary-soft);
  border-radius: 6px;
}
.structure-panel__body { height: calc(100vh - 218px); min-height: 460px; padding: 12px 10px; }
.structure-node { min-width: 0; display: inline-flex; align-items: center; gap: 8px; }
.structure-node__icon { color: var(--oa-primary); font-size: 16px; }
.structure-node__icon.is-root { color: var(--oa-primary); }
.structure-node__label { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.dept-table-panel { min-width: 0; }
:deep(.structure-panel .el-tree) { --el-tree-node-hover-bg-color: var(--oa-hover); background: transparent; color: var(--oa-text); }
:deep(.structure-panel .el-tree-node__content) { height: 36px; border-radius: 5px; }
:deep(.structure-panel .el-tree-node.is-current > .el-tree-node__content) { background: var(--oa-primary-soft); color: var(--oa-primary); font-weight: 600; }
:deep(.dept-table-panel .el-table .is-selected-department > td) { background: var(--oa-primary-soft) !important; }
@media (max-width: 1080px) {
  .dept-workspace { grid-template-columns: 1fr; }
  .structure-panel { min-height: 250px; }
  .structure-panel__body { height: 230px; min-height: 0; }
}
</style>
