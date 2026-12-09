<template>
  <div class="page-container">
    <!-- 页面标题 -->
    <div class="page-header mb-16">
      <h2 style="margin:0;">角色管理</h2>
    </div>

    <!-- 搜索栏 -->
    <div class="search-bar">
      <el-form :inline="true" :model="searchForm" @submit.prevent>
        <el-form-item label="角色名称">
          <el-input v-model="searchForm.name" placeholder="请输入角色名称" clearable />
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
        </div>
      </div>

      <!-- 表格 -->
      <el-table :data="filteredData" border stripe style="width:100%;">
        <el-table-column prop="id" label="ID" width="70" align="center" />
        <el-table-column prop="name" label="角色名称" width="160" />
        <el-table-column prop="roleCode" label="角色编码" width="160" />
        <el-table-column label="角色类型" width="120" align="center">
          <template #default="{ row }"><el-tag :type="roleTypeTag(row.roleType)">{{ roleTypeName(row.roleType) }}</el-tag></template>
        </el-table-column>
        <el-table-column label="数据范围" width="120" align="center">
          <template #default="{ row }"><el-tag effect="plain">{{ dataScopeName(row.dataScope) }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="roleValue" label="角色数值" width="120" />
        <el-table-column prop="description" label="描述" min-width="260" show-overflow-tooltip />
        <el-table-column prop="createTime" label="创建时间" width="170" />
        <el-table-column label="操作" width="260" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :icon="Setting" @click="handleAssignPowers(row)">分配权限</el-button>
            <el-button link type="primary" :icon="Edit" @click="handleEdit(row)">编辑</el-button>
            <el-button link type="danger" :icon="Delete" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="560px" destroy-on-close>
      <el-form ref="formRef" :model="formData" :rules="formRules" label-width="100px">
        <el-form-item label="角色名称" prop="name">
          <el-input v-model="formData.name" placeholder="请输入角色名称" />
        </el-form-item>
        <el-form-item label="角色编码" prop="roleCode">
          <el-input v-model="formData.roleCode" placeholder="如 DEPT_AUDITOR" :disabled="isEdit && isBuiltInRole(formData)" />
        </el-form-item>
        <el-form-item label="角色类型" prop="roleType">
          <el-select v-model="formData.roleType" style="width:100%;" :disabled="isEdit && isBuiltInRole(formData)">
            <el-option label="核心角色" value="CORE" />
            <el-option label="主管职责" value="FUNCTIONAL" />
            <el-option label="历史兼容" value="LEGACY" />
          </el-select>
        </el-form-item>
        <el-form-item label="数据范围" prop="dataScope">
          <el-select v-model="formData.dataScope" style="width:100%;">
            <el-option label="仅本人" value="SELF" />
            <el-option label="本部门" value="DEPT" />
            <el-option label="本部门及下级" value="DEPT_TREE" />
            <el-option label="全部数据" value="ALL" />
          </el-select>
        </el-form-item>
        <el-form-item label="角色数值" prop="roleValue">
          <el-input-number v-model="formData.roleValue" :min="1" :max="999" controls-position="right" style="width:100%;" />
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input v-model="formData.description" type="textarea" :rows="4" placeholder="请输入角色描述" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="handleSubmit">确定</el-button>
      </template>
    </el-dialog>

    <!-- 分配权限抽屉 -->
    <el-drawer v-model="drawerVisible" :title="`分配权限 - ${currentRole?.name || ''}`" size="70%" direction="rtl">
      <div class="powers-container">
        <!-- 左侧：所有菜单多选树 -->
        <div class="powers-left">
          <div class="panel-header mb-10">
            <h4 style="margin:0;">全部菜单（勾选分配）</h4>
          </div>
          <el-tree
            ref="menuTreeRef"
            :data="menuTree"
            :props="{ label: 'name', children: 'children' }"
            node-key="id"
            show-checkbox
            default-expand-all
            :default-checked-keys="checkedKeys"
            style="border:1px solid #ebeef5; padding:10px; border-radius:6px; max-height:calc(100vh - 200px); overflow:auto;"
          >
            <template #default="{ node, data }">
              <span class="tree-node">
                <el-icon v-if="data.icon" :size="16" style="margin-right:6px; color:#409EFF;">
                  <component :is="data.icon" />
                </el-icon>
                <span>{{ data.name }}</span>
                <el-tag size="small" style="margin-left:8px;" :type="typeTagType(data.type)">
                  {{ typeText(data.type) }}
                </el-tag>
              </span>
            </template>
          </el-tree>
        </div>

        <!-- 右侧：操作权限 -->
        <div class="powers-right">
          <div class="panel-header flex-between mb-10">
            <h4 style="margin:0;">操作权限</h4>
            <el-tag type="info">已选 {{ checkedPermissions.length }} 项</el-tag>
          </div>
          <el-checkbox-group v-model="checkedPermissions" class="permission-groups">
            <section v-for="group in permissionGroups" :key="group.module" class="permission-group">
              <h5>{{ moduleName(group.module) }}</h5>
              <el-checkbox v-for="permission in group.items" :key="permission.permissionCode" :label="permission.permissionCode">
                <span class="permission-name">{{ permission.permissionName }}</span>
                <small>{{ permission.description }}</small>
              </el-checkbox>
            </section>
          </el-checkbox-group>
        </div>
      </div>
      <template #footer>
        <div style="text-align:right;">
          <el-button @click="drawerVisible = false">取消</el-button>
          <el-button type="primary" :loading="submitLoading" @click="handleSavePowers">保存</el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, RefreshLeft, Plus, Edit, Delete, Setting } from '@element-plus/icons-vue'
import {
  roleListApi,
  roleAddApi,
  roleUpdateApi,
  roleDeleteApi,
  rolePowersApi,
  roleSavePowersApi,
  menuListApi,
  permissionListApi,
  rolePermissionsApi,
  roleSavePermissionsApi
} from '@/api/system'

// 搜索
const searchForm = reactive({
  name: ''
})

// 表格数据
const tableData = ref([])
const filteredData = computed(() => {
  if (!searchForm.name) return tableData.value
  const kw = searchForm.name.toLowerCase()
  return tableData.value.filter(r =>
    r.name?.toLowerCase().includes(kw) ||
    r.description?.toLowerCase().includes(kw)
  )
})

// 弹窗相关
const dialogVisible = ref(false)
const dialogTitle = ref('新增角色')
const isEdit = ref(false)
const submitLoading = ref(false)
const formRef = ref(null)

// 表单数据
const formData = reactive({
  id: null,
  name: '',
  roleCode: '',
  roleType: 'FUNCTIONAL',
  dataScope: 'SELF',
  roleValue: null,
  description: ''
})

const formRules = {
  name: [{ required: true, message: '请输入角色名称', trigger: 'blur' }],
  roleCode: [{ required: true, message: '请输入角色编码', trigger: 'blur' }, { pattern: /^[A-Z][A-Z0-9_]{2,79}$/, message: '请使用大写字母、数字和下划线', trigger: 'blur' }],
  roleType: [{ required: true, message: '请选择角色类型', trigger: 'change' }],
  dataScope: [{ required: true, message: '请选择数据范围', trigger: 'change' }]
}

// 分配权限抽屉
const drawerVisible = ref(false)
const currentRole = ref(null)
const menuTreeRef = ref(null)
const menuTree = ref([])
const checkedKeys = ref([])
const existingPowers = ref([])
const permissions = ref([])
const checkedPermissions = ref([])
const permissionGroups = computed(() => {
  const groups = new Map()
  permissions.value.forEach(item => {
    if (!groups.has(item.module)) groups.set(item.module, [])
    groups.get(item.module).push(item)
  })
  return Array.from(groups, ([module, items]) => ({ module, items }))
})
const moduleName = value => ({ system: '系统管理', process: '流程审批', task: '任务管理', notice: '通知公告', file: '文件管理', ai: 'AI智能助手' }[value] || value)
const dataScopeName = value => ({ SELF: '仅本人', DEPT: '本部门', DEPT_TREE: '本部门及下级', ALL: '全部数据' }[value] || value || '仅本人')
const roleTypeName = value => ({ CORE: '核心角色', FUNCTIONAL: '主管职责', LEGACY: '历史兼容' }[value] || value || '主管职责')
const roleTypeTag = value => ({ CORE: 'primary', FUNCTIONAL: 'success', LEGACY: 'info' }[value] || 'info')
const builtInRoleCodes = new Set(['SYS_ADMIN', 'COMPANY_LEADER', 'DEPT_MANAGER', 'EMPLOYEE', 'HR_SPECIALIST', 'FINANCE', 'ADMIN_SPECIALIST', 'INTERN'])
const isBuiltInRole = role => builtInRoleCodes.has(role?.roleCode)

// 工具函数：类型文本/颜色
const typeText = (t) => {
  if (t === 0 || t === '0') return '目录'
  if (t === 1 || t === '1') return '菜单'
  if (t === 2 || t === '2') return '按钮'
  return '-'
}
const typeTagType = (t) => {
  if (t === 0 || t === '0') return 'success'
  if (t === 1 || t === '1') return 'primary'
  if (t === 2 || t === '2') return 'warning'
  return 'info'
}

// 列表转树
const buildTree = (list, parentId = null) => {
  return list
    .filter(item => item.parentId === parentId || (parentId === null && (!item.parentId || item.parentId === 0)))
    .map(item => {
      const children = buildTree(list, item.id)
      return {
        ...item,
        children: children.length ? children : undefined
      }
    })
}

// 收集所有叶子节点ID（含所有子）
const collectIds = (tree, arr = []) => {
  tree.forEach(node => {
    arr.push(node.id)
    if (node.children?.length) collectIds(node.children, arr)
  })
  return arr
}

function normalizeRoleRows(list) {
  if (!Array.isArray(list)) return []
  return list.map(r => {
    const row = { ...r }
    row.roleId = row.roleId ?? row.id ?? row.role_id
    row.id = row.roleId
    row.name = row.name ?? row.roleName ?? row.role_name ?? ''
    row.roleCode = row.roleCode ?? row.role_code ?? ''
    row.roleType = row.roleType ?? row.role_type ?? 'FUNCTIONAL'
    row.dataScope = row.dataScope ?? row.data_scope ?? 'SELF'
    row.roleValue = row.roleValue ?? row.role_value ?? row.value ?? ''
    row.description = row.description ?? row.roleDescribe ?? row.role_describe ?? row.remark ?? row.desc ?? ''
    row.createTime = row.createTime ?? row.create_time ?? ''
    row.menuIds = row.menuIds ?? row.menu_ids ?? []
    return row
  })
}

function normalizeMenuRows(list) {
  if (!Array.isArray(list)) return []
  return list.map(r => {
    const row = { ...r }
    row.id = row.id ?? row.menuId ?? row.menu_id
    row.name = row.name ?? row.menuName ?? row.menu_name ?? ''
    row.parentId = row.parentId ?? row.parent_id ?? (row.parentId === 0 ? null : (row.parentId || null))
    row.path = row.path ?? row.menuUrl ?? row.menu_url ?? ''
    row.icon = row.icon ?? row.menuIcon ?? row.menu_icon ?? ''
    row.type = Number(row.type ?? row.menuType ?? row.menu_type ?? 1)
    row.level = Number(row.level ?? 0)
    row.sortNum = Number(row.sortNum ?? row.sort_num ?? 0)
    row.visible = Number(row.visible ?? row.is_show ?? 1)
    return row
  })
}

// 加载角色列表
const loadData = async () => {
  try {
    const res = await roleListApi()
    let list = []
    if (Array.isArray(res)) list = res
    else if (res && Array.isArray(res.records)) list = res.records
    tableData.value = normalizeRoleRows(list)
  } catch (e) {
    tableData.value = []
  }
}

// 加载菜单树
const loadMenuTree = async () => {
  try {
    const res = await menuListApi()
    let list = []
    if (Array.isArray(res)) list = res
    else if (res && Array.isArray(res.records)) list = res.records
    menuTree.value = buildTree(normalizeMenuRows(list))
  } catch (e) {
    menuTree.value = []
  }
}

const loadPermissions = async () => {
  try { permissions.value = (await permissionListApi()) || [] }
  catch (_) { permissions.value = [] }
}

// 搜索
const handleSearch = () => {}
const handleReset = () => {
  searchForm.name = ''
}

// 重置表单
const resetForm = () => {
  Object.assign(formData, {
    id: null,
    name: '',
    roleCode: '',
    roleType: 'FUNCTIONAL',
    dataScope: 'SELF',
    roleValue: null,
    description: ''
  })
}

// 新增
const handleAdd = () => {
  resetForm()
  isEdit.value = false
  dialogTitle.value = '新增角色'
  dialogVisible.value = true
}

// 编辑
const handleEdit = (row) => {
  resetForm()
  isEdit.value = true
  dialogTitle.value = '编辑角色'
  Object.assign(formData, row)
  dialogVisible.value = true
}

// 提交
const handleSubmit = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitLoading.value = true
  try {
    const payload = {
      roleId: formData.id,
      roleName: formData.name.trim(),
      roleCode: formData.roleCode.trim().toUpperCase(),
      roleType: formData.roleType,
      dataScope: formData.dataScope,
      roleValue: formData.roleValue === '' ? null : Number(formData.roleValue),
      roleDescribe: formData.description?.trim() || null
    }
    if (isEdit.value) {
      await roleUpdateApi(payload)
      ElMessage.success('编辑成功')
    } else {
      await roleAddApi(payload)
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

// 删除
const handleDelete = (row) => {
  ElMessageBox.confirm(`确定要删除角色「${row.name}」吗？`, '提示', {
    type: 'warning',
    confirmButtonText: '确定',
    cancelButtonText: '取消'
  }).then(async () => {
    try {
      await roleDeleteApi(row.id)
      ElMessage.success('删除成功')
      loadData()
    } catch (e) {
      ElMessage.error('删除失败')
    }
  }).catch(() => {})
}

// 分配权限
const handleAssignPowers = async (row) => {
  currentRole.value = row
  checkedKeys.value = []
  existingPowers.value = []
  checkedPermissions.value = []
  drawerVisible.value = true
  try {
    await loadMenuTree()
    const [powers, actionPermissions] = await Promise.all([rolePowersApi(row.id), rolePermissionsApi(row.id)])
    const powerList = Array.isArray(powers) ? powers : []
    checkedKeys.value = powerList.map(Number).filter(Boolean)
    checkedPermissions.value = Array.isArray(actionPermissions) ? actionPermissions : []
  } catch (e) {
    checkedKeys.value = []
    checkedPermissions.value = []
  }
}

// 保存权限
const handleSavePowers = async () => {
  if (!currentRole.value) return
  // 获取所有已勾选（含半选父节点）
  const halfChecked = menuTreeRef.value.getHalfCheckedKeys() || []
  const fullChecked = menuTreeRef.value.getCheckedKeys() || []
  const allIds = [...new Set([...halfChecked, ...fullChecked])]
  submitLoading.value = true
  try {
    await Promise.all([
      roleSavePowersApi(currentRole.value.id, allIds),
      roleSavePermissionsApi(currentRole.value.id, checkedPermissions.value)
    ])
    ElMessage.success('权限保存成功')
    drawerVisible.value = false
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    submitLoading.value = false
  }
}

onMounted(() => {
  loadData()
  loadMenuTree()
  loadPermissions()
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
.powers-container {
  display: flex;
  gap: 16px;
  height: 100%;
  min-height: 500px;
}
.powers-left {
  flex: 1;
  min-width: 0;
}
.powers-right {
  flex: 1;
  min-width: 0;
}
.panel-header {
  padding: 8px 0;
  border-bottom: 1px solid #f0f0f0;
  margin-bottom: 10px;
  h4 {
    font-size: 14px;
    color: #303133;
  }
}
.tree-node {
  display: flex;
  align-items: center;
}
.permission-groups { max-height: calc(100vh - 200px); overflow: auto; padding-right: 6px; }
.permission-group { padding: 12px 14px; border: 1px solid #ebeef5; border-radius: 6px; margin-bottom: 10px; }
.permission-group h5 { margin: 0 0 9px; color: #34435c; font-size: 13px; }
.permission-group :deep(.el-checkbox) { width: 100%; height: auto; display: flex; align-items: flex-start; margin: 0; padding: 7px 0; white-space: normal; }
.permission-group :deep(.el-checkbox__label) { min-width: 0; display: grid; line-height: 1.4; }
.permission-name { color: #46546d; font-size: 13px; }
.permission-group small { margin-top: 2px; color: #98a2b3; font-size: 11px; }
@media (max-width: 900px) { .powers-container { flex-direction: column; }.powers-left, .powers-right { min-height: 360px; } }
</style>
