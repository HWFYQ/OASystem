<template>
  <div class="page-container">
    <div class="page-header mb-16">
      <h2 style="margin:0;">跨部门协作授权</h2>
      <p class="page-header__desc">
        配置部门之间的协作可见范围。授权后，该部门经理发布任务时可以选择协作部门的员工；设为双向时两个部门可互相派发。适用于临时项目组等协同场景。
      </p>
    </div>

    <div class="card-box">
      <div class="flex-between mb-10">
        <div>
          <el-button type="primary" :icon="Plus" @click="openAdd">新增授权</el-button>
        </div>
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="授权按有效期生效，到期后自动失效，不会永久放宽数据范围"
          style="flex:1;margin-left:16px;padding:6px 12px;"
        />
      </div>

      <el-table :data="tableData" border stripe style="width:100%;">
        <el-table-column prop="collabId" label="ID" width="70" align="center" />
        <el-table-column prop="fromDeptName" label="授权部门" min-width="130" />
        <el-table-column prop="toDeptName" label="协作目标部门" min-width="130" />
        <el-table-column label="授权方向" width="140" align="center">
          <template #default="{ row }">
            <el-tag :type="row.direction === 'BOTH' ? 'success' : 'info'" size="small">
              {{ row.direction === 'BOTH' ? '双向互派' : '单向' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="说明" min-width="150" show-overflow-tooltip />
        <el-table-column label="有效期" width="210">
          <template #default="{ row }">
            <span v-if="row.startDate || row.endDate">
              {{ row.startDate || '不限' }} ~ {{ row.endDate || '长期' }}
            </span>
            <span v-else>长期有效</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-switch
              v-model="row.status"
              :active-value="1"
              :inactive-value="0"
              @change="(val) => handleStatusChange(row, val)"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" :icon="Delete" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <span>暂无协作授权配置</span>
        </template>
      </el-table>
    </div>

    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="620px" destroy-on-close>
      <el-form ref="formRef" :model="formData" :rules="formRules" label-width="110px">
        <el-form-item label="授权部门" prop="fromDeptId">
          <el-tree-select
            v-model="formData.fromDeptId"
            :data="deptTree"
            :props="{ label: 'name', value: 'id', children: 'children' }"
            node-key="id"
            check-strictly
            :default-expand-all="true"
            clearable
            style="width:100%;"
            placeholder="选择获得授权可见的部门"
          />
        </el-form-item>
        <el-form-item label="协作目标部门" prop="toDeptId">
          <el-tree-select
            v-model="formData.toDeptId"
            :data="deptTree"
            :props="{ label: 'name', value: 'id', children: 'children' }"
            node-key="id"
            check-strictly
            :default-expand-all="true"
            clearable
            style="width:100%;"
            placeholder="选择可被派发任务的部门"
          />
        </el-form-item>
        <el-form-item label="授权方向" prop="direction">
          <el-radio-group v-model="formData.direction">
            <el-radio value="ONE_WAY">单向（仅授权部门可派给目标部门）</el-radio>
            <el-radio value="BOTH">双向（两个部门可互相派发）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="有效期">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            range-separator="至"
            start-placeholder="生效日期"
            end-placeholder="失效日期"
            style="width:100%;"
          />
          <div class="form-tip">不选择表示长期有效，适合常驻协作关系</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="formData.remark" placeholder="如：XX项目组临时协作" maxlength="120" show-word-limit />
        </el-form-item>
        <el-form-item label="启用状态">
          <el-switch v-model="formData.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="handleSubmit">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, Delete } from '@element-plus/icons-vue'
import {
  deptListApi,
  collabListApi,
  collabAddApi,
  collabUpdateApi,
  collabStatusApi,
  collabDeleteApi
} from '@/api/system'

const tableData = ref([])
const deptTree = ref([])
const dialogVisible = ref(false)
const dialogTitle = ref('新增授权')
const submitLoading = ref(false)
const formRef = ref(null)
const isEdit = ref(false)
const dateRange = ref(null)

const formData = reactive({
  collabId: null,
  fromDeptId: null,
  toDeptId: null,
  bizType: 'TASK',
  direction: 'ONE_WAY',
  startDate: null,
  endDate: null,
  status: 1,
  remark: ''
})

const formRules = {
  fromDeptId: [{ required: true, message: '请选择授权部门', trigger: 'change' }],
  toDeptId: [{ required: true, message: '请选择协作目标部门', trigger: 'change' }]
}

const buildTree = (list, parentId = null) => {
  return list
    .filter(item => item.parentId === parentId || (parentId === null && !item.parentId))
    .map(item => {
      const children = buildTree(list, item.id)
      return { ...item, children: children.length ? children : undefined }
    })
}

const normalizeDeptRows = (list) => {
  if (!Array.isArray(list)) return []
  return list.map(r => {
    const row = { ...r }
    row.id = row.deptId ?? row.id ?? row.dept_id
    row.name = row.name ?? row.deptName ?? row.dept_name ?? ''
    const parentId = row.parentId ?? row.parent_id ?? null
    row.parentId = parentId === 0 || parentId === '0' ? null : parentId
    return row
  })
}

const loadDepts = async () => {
  try {
    const res = await deptListApi()
    deptTree.value = buildTree(normalizeDeptRows(res))
  } catch (_) {
    deptTree.value = []
  }
}

const loadList = async () => {
  try {
    const res = await collabListApi()
    tableData.value = Array.isArray(res) ? res : []
  } catch (_) {
    tableData.value = []
  }
}

const openAdd = () => {
  isEdit.value = false
  dialogTitle.value = '新增授权'
  Object.assign(formData, {
    collabId: null,
    fromDeptId: null,
    toDeptId: null,
    bizType: 'TASK',
    direction: 'ONE_WAY',
    startDate: null,
    endDate: null,
    status: 1,
    remark: ''
  })
  dateRange.value = null
  dialogVisible.value = true
}

const openEdit = (row) => {
  isEdit.value = true
  dialogTitle.value = '编辑授权'
  Object.assign(formData, {
    collabId: row.collabId,
    fromDeptId: row.fromDeptId,
    toDeptId: row.toDeptId,
    bizType: row.bizType || 'TASK',
    direction: row.direction || 'ONE_WAY',
    startDate: row.startDate || null,
    endDate: row.endDate || null,
    status: row.status,
    remark: row.remark || ''
  })
  dateRange.value = row.startDate || row.endDate ? [row.startDate || null, row.endDate || null] : null
  dialogVisible.value = true
}

const handleSubmit = async () => {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
  } catch (_) {
    return
  }
  if (formData.fromDeptId === formData.toDeptId) {
    ElMessage.warning('同一部门无需协作授权')
    return
  }
  submitLoading.value = true
  try {
    const payload = {
      ...formData,
      startDate: dateRange.value && dateRange.value[0] ? dateRange.value[0] : null,
      endDate: dateRange.value && dateRange.value[1] ? dateRange.value[1] : null
    }
    if (isEdit.value) await collabUpdateApi(payload)
    else await collabAddApi(payload)
    ElMessage.success(isEdit.value ? '修改成功' : '新增成功')
    dialogVisible.value = false
    loadList()
  } catch (e) {
    ElMessage.error(e?.message || '保存失败')
  } finally {
    submitLoading.value = false
  }
}

const handleStatusChange = async (row, val) => {
  try {
    await collabStatusApi(row.collabId, val)
    ElMessage.success(val === 1 ? '已启用' : '已停用')
  } catch (e) {
    row.status = val === 1 ? 0 : 1
    ElMessage.error(e?.message || '操作失败')
  }
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm('确认删除该协作授权吗？删除后该部门将无法给目标部门派发任务。', '提示', {
      type: 'warning'
    })
  } catch (_) {
    return
  }
  try {
    await collabDeleteApi(row.collabId)
    ElMessage.success('删除成功')
    loadList()
  } catch (e) {
    ElMessage.error(e?.message || '删除失败')
  }
}

onMounted(async () => {
  await loadDepts()
  loadList()
})
</script>

<style scoped>
.page-header__desc {
  margin: 6px 0 0;
  color: #909399;
  font-size: 13px;
  line-height: 1.6;
}
.form-tip {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
  line-height: 1.5;
}
</style>
