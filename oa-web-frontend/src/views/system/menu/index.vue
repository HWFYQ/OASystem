<template>
  <div class="page-container">
    <!-- 页面标题 -->
    <div class="page-header mb-16">
      <h2 style="margin:0;">菜单管理</h2>
    </div>

    <!-- 表格卡片 -->
    <div class="card-box">
      <!-- 操作按钮 -->
      <div class="flex-between mb-10">
        <div>
          <el-button type="primary" :icon="Plus" @click="handleAddTop">新增顶级菜单</el-button>
        </div>
      </div>

      <!-- 表格：树形 -->
      <el-table
        :data="tableData"
        border
        stripe
        row-key="id"
        :tree-props="{ children: 'children' }"
        default-expand-all
        style="width:100%;"
      >
        <el-table-column prop="id" label="ID" width="70" align="center" />
        <el-table-column label="图标" width="80" align="center">
          <template #default="{ row }">
            <el-icon v-if="row.icon" :size="20" color="#409EFF">
              <component :is="row.icon" />
            </el-icon>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="name" label="菜单名称" min-width="180" />
        <el-table-column prop="path" label="路径" min-width="220" show-overflow-tooltip />
        <el-table-column prop="parentId" label="父级ID" width="80" align="center">
          <template #default="{ row }">
            <span>{{ row.parentId || 0 }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="sortNum" label="排序" width="80" align="center" />
        <el-table-column prop="level" label="层级" width="70" align="center" />
        <el-table-column label="类型" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="typeTagType(row.type)">{{ typeText(row.type) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="是否显示" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.visible === 0 || !row.visible ? 'info' : 'success'">
              {{ row.visible === 0 || !row.visible ? '隐藏' : '显示' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="success" :icon="FolderAdd" @click="handleAddChild(row)">新增子菜单</el-button>
            <el-button link type="primary" :icon="Edit" @click="handleEdit(row)">编辑</el-button>
            <el-button link type="danger" :icon="Delete" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="640px" destroy-on-close>
      <el-form ref="formRef" :model="formData" :rules="formRules" label-width="90px">
        <el-row :gutter="16">
          <el-col :span="12" v-if="formData.parentId !== null">
            <el-form-item label="父菜单" prop="parentId">
              <el-tree-select
                v-model="formData.parentId"
                :data="menuTree"
                :props="{ label: 'name', value: 'id', children: 'children' }"
                check-strictly
                clearable
                style="width:100%;"
                placeholder="请选择父菜单（空=顶级）"
                node-key="id"
                :default-expand-all="true"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="菜单名称" prop="name">
              <el-input v-model="formData.name" placeholder="请输入菜单名称" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="图标" prop="icon">
              <el-popover placement="bottom" :width="420" trigger="click">
                <template #reference>
                  <el-input v-model="formData.icon" placeholder="点击选择图标或手动输入">
                    <template #prefix>
                      <el-icon v-if="resolveIcon(formData.icon)" :size="16">
                        <component :is="resolveIcon(formData.icon)" />
                      </el-icon>
                    </template>
                  </el-input>
                </template>
                <div class="icon-picker">
                  <div
                    v-for="ic in iconList"
                    :key="ic"
                    class="icon-item"
                    :class="{ active: formData.icon === ic }"
                    @click="formData.icon = ic"
                  >
                    <el-icon :size="20"><component :is="resolveIcon(ic)" /></el-icon>
                    <span class="icon-name">{{ ic }}</span>
                  </div>
                </div>
              </el-popover>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="路由路径" prop="path">
              <el-input v-model="formData.path" placeholder="如：/system/user" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="排序号" prop="sortNum">
              <el-input-number v-model="formData.sortNum" :min="0" :max="9999" style="width:100%;" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="层级" prop="level">
              <el-input-number v-model="formData.level" :min="0" :max="10" style="width:100%;" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="是否显示" prop="visible">
              <el-switch v-model="formData.visible" :active-value="1" :inactive-value="0" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="类型" prop="type">
              <el-radio-group v-model="formData.type">
                <el-radio :label="0">目录</el-radio>
                <el-radio :label="1">菜单</el-radio>
                <el-radio :label="2">按钮</el-radio>
              </el-radio-group>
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
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import * as ElementPlusIcons from '@element-plus/icons-vue'
/**
 * 【只导入 template 中直接 <Tag /> 形式使用的 4 个图标】
 * 其余 20+ 候选图标（Menu / Setting / Calendar / Bell 等）全部通过
 * ElementPlusIcons 全局对象查表使用，不命名导入，避免"记错图标名导致
 * Vite SyntaxError → 整个页面组件加载失败 → 路由导航回滚"的问题。
 */
import { Plus, FolderAdd, Edit, Delete } from '@element-plus/icons-vue'

/**
 * 图标选择器和弹窗里的 icon 名都存字符串（如 "Menu"、"Setting"）。
 * Element Plus 图标未全局注册，直接 <component :is="字符串"> 渲染失败，
 * 统一走 ElementPlusIcons 全量对象查表（兼容 3 种命名变体），找不到时返回 null。
 */
function resolveIcon(name) {
  if (!name) return null
  if (typeof name !== 'string') return name
  const camel = name.replace(/[-_]([a-z])/g, (_, c) => c.toUpperCase())
  const firstUp = camel.charAt(0).toUpperCase() + camel.slice(1)
  return ElementPlusIcons[name] || ElementPlusIcons[camel] || ElementPlusIcons[firstUp] || null
}

import {
  menuListApi,
  menuAddApi,
  menuUpdateApi,
  menuDeleteApi
} from '@/api/system'

// 表格数据
const tableData = ref([])
const menuTree = ref([])

// 弹窗
const dialogVisible = ref(false)
const dialogTitle = ref('新增顶级菜单')
const submitLoading = ref(false)
const formRef = ref(null)

// 表单
const formData = reactive({
  id: null,
  name: '',
  icon: '',
  path: '',
  parentId: null,
  sortNum: 0,
  level: 0,
  type: 1,
  visible: 1
})

const formRules = {
  name: [{ required: true, message: '请输入菜单名称', trigger: 'blur' }],
  type: [{ required: true, message: '请选择类型', trigger: 'change' }]
}

// 图标选择器候选列表
const iconList = [
  'Menu', 'Setting', 'User', 'HomeFilled',
  'Document', 'Bell', 'Tickets', 'Calendar',
  'Message', 'List', 'EditPen',
  'Files', 'UserFilled', 'ChatDotRound',
  'Schedule', 'AlarmClock', 'Promotion',
  'Management', 'OfficeBuilding', 'Lock',
  'Key', 'Avatar', 'Grid'
]

// 类型辅助
const typeText = (t) => {
  if (t === 0 || t === '0' || t === 'C') return '目录'
  if (t === 1 || t === '1' || t === 'M') return '菜单'
  if (t === 2 || t === '2' || t === 'B') return '按钮'
  return '-'
}
const typeTagType = (t) => {
  if (t === 0 || t === '0' || t === 'C') return 'success'
  if (t === 1 || t === '1' || t === 'M') return 'primary'
  if (t === 2 || t === '2' || t === 'B') return 'warning'
  return 'info'
}

// 列表转树
const buildTree = (list, parentId = null) => {
  return list
    .filter(item => item.parentId === parentId || (parentId === null && (!item.parentId || item.parentId === 0)))
    .sort((a, b) => (a.sortNum || 0) - (b.sortNum || 0))
    .map(item => {
      const children = buildTree(list, item.id)
      return {
        ...item,
        children: children.length ? children : undefined
      }
    })
}

function normalizeMenuRows(list) {
  if (!Array.isArray(list)) return []
  return list.map(r => {
    const row = { ...r }
    row.id = row.id ?? row.menuId ?? row.menu_id
    row.name = row.name ?? row.menuName ?? row.menu_name ?? ''
    const parentId = row.parentId ?? row.parent_id ?? null
    row.parentId = parentId === 0 || parentId === '0' ? null : parentId
    row.path = row.path ?? row.menuUrl ?? row.menu_url ?? ''
    row.icon = row.icon ?? row.menuIcon ?? row.menu_icon ?? ''
    const type = row.type ?? row.menuType ?? row.menu_type ?? 'M'
    row.type = type === 'C' ? 0 : type === 'B' ? 2 : Number(type) === 0 ? 0 : Number(type) === 2 ? 2 : 1
    row.level = Number(row.level ?? row.menuGrade ?? row.menu_grade ?? 1)
    row.sortNum = Number(row.sortNum ?? row.sort_num ?? 0)
    const visible = row.visible ?? row.isShow ?? row.is_show ?? true
    row.visible = visible === false || visible === 0 || visible === '0' || visible === 'false' ? 0 : 1
    return row
  })
}

// 加载数据
const loadData = async () => {
  try {
    const res = await menuListApi()
    let list = []
    if (Array.isArray(res)) list = res
    else if (res && Array.isArray(res.records)) list = res.records
    const normalized = normalizeMenuRows(list)
    tableData.value = buildTree(normalized)
    menuTree.value = [{ id: null, name: '顶级菜单', children: buildTree(normalized) }]
  } catch (e) {
    tableData.value = []
    menuTree.value = [{ id: null, name: '顶级菜单', children: [] }]
  }
}

// 重置表单
const resetForm = () => {
  Object.assign(formData, {
    id: null,
    name: '',
    icon: '',
    path: '',
    parentId: null,
    sortNum: 0,
    level: 1,
    type: 1,
    visible: 1
  })
}

// 新增顶级菜单
const handleAddTop = () => {
  resetForm()
  dialogTitle.value = '新增顶级菜单'
  formData.parentId = null
  formData.level = 1
  formData.type = 0
  dialogVisible.value = true
}

// 新增子菜单
const handleAddChild = (row) => {
  resetForm()
  dialogTitle.value = `在「${row.name}」下新增子菜单`
  formData.parentId = row.id
  formData.level = (row.level || 1) + 1
  formData.type = 1
  dialogVisible.value = true
}

// 编辑
const handleEdit = (row) => {
  resetForm()
  dialogTitle.value = '编辑菜单'
  Object.assign(formData, {
    id: row.id,
    name: row.name,
    icon: row.icon || '',
    path: row.path || '',
    parentId: row.parentId ?? null,
    sortNum: row.sortNum ?? 0,
    level: row.level ?? 0,
    type: row.type ?? 1,
    visible: row.visible ?? 1
  })
  dialogVisible.value = true
}

// 提交
const handleSubmit = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitLoading.value = true
  try {
    const payload = toMenuPayload(formData)
    if (payload.menuId) {
      await menuUpdateApi(payload)
      ElMessage.success('编辑成功')
    } else {
      await menuAddApi(payload)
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

function toMenuPayload(data) {
  return {
    menuId: data.id || null,
    menuName: data.name?.trim(),
    menuIcon: data.icon?.trim() || null,
    menuUrl: data.path?.trim() || null,
    parentId: data.parentId || 0,
    sortId: data.sortNum ?? 0,
    menuGrade: data.level ?? 1,
    menuType: ['C', 'M', 'B'][data.type] || 'M',
    isShow: data.visible === 0 ? 'false' : 'true'
  }
}

// 删除
const handleDelete = (row) => {
  ElMessageBox.confirm(`确定要删除菜单「${row.name}」吗？子菜单也将一并删除。`, '提示', {
    type: 'warning',
    confirmButtonText: '确定',
    cancelButtonText: '取消'
  }).then(async () => {
    try {
      await menuDeleteApi(row.id)
      ElMessage.success('删除成功')
      loadData()
    } catch (e) {
      ElMessage.error('删除失败')
    }
  }).catch(() => {})
}

onMounted(() => {
  loadData()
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
.icon-picker {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 8px;
  max-height: 300px;
  overflow-y: auto;
  .icon-item {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 4px;
    padding: 10px 4px;
    border: 1px solid #ebeef5;
    border-radius: 6px;
    cursor: pointer;
    transition: all .2s;
    color: #606266;
    &:hover {
      border-color: #409EFF;
      color: #409EFF;
      background: #ecf5ff;
    }
    &.active {
      border-color: #409EFF;
      background: #409EFF;
      color: #fff;
    }
    .icon-name {
      font-size: 11px;
      max-width: 100%;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
  }
}
</style>
