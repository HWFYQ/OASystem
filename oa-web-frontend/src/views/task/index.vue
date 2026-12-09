<template>
  <div class="page-container task-publish">
    <!-- 搜索栏 -->
    <div class="search-bar">
      <el-form :inline="true" :model="searchForm">
        <el-form-item label="标题关键词">
          <el-input v-model="searchForm.keyword" placeholder="请输入任务标题" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="searchForm.statusId" placeholder="请选择状态" clearable style="width:140px;">
            <el-option v-for="s in statusOptions" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="searchForm.typeId" placeholder="请选择类型" clearable style="width:140px;">
            <el-option v-for="t in typeOptions" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">
            <el-icon><Search /></el-icon> 搜索
          </el-button>
          <el-button @click="resetSearch">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <!-- 表格卡片 -->
    <div class="card-box">
      <div class="flex-between mb-16">
        <h3 style="margin:0;">我发布的任务</h3>
        <el-button v-if="canCreate" type="primary" @click="openAddDialog">
          <el-icon><Plus /></el-icon> 发布新任务
        </el-button>
      </div>

      <el-table :data="tableData" v-loading="loading" border stripe>
        <el-table-column prop="id" label="ID" width="70" align="center" />
        <el-table-column prop="taskTitle" label="任务标题" min-width="180" show-overflow-tooltip />
        <el-table-column prop="taskDesc" label="描述预览" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            <span>{{ (row.taskDesc || '').slice(0, 40) }}{{ (row.taskDesc || '').length > 40 ? '...' : '' }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="publishTime" label="发布时间" width="170" />
        <el-table-column prop="endTime" label="截止时间" width="170" />
        <el-table-column prop="receiverCount" label="接收人数" width="100" align="center">
          <template #default="{ row }">
            <el-tag type="info" size="small">{{ row.receiverCount || 0 }} 人</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="completePercent" label="完成百分比" width="130">
          <template #default="{ row }">
            <el-progress :percentage="row.completePercent || 0" :stroke-width="10" />
          </template>
        </el-table-column>
        <el-table-column prop="statusName" label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.statusType" size="small">{{ row.statusName || '未知' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="typeName" label="类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag type="warning" size="small" effect="plain">{{ row.typeName || '-' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="240" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="viewDetail(row)">详情</el-button>
            <el-button v-if="canCreate" link type="primary" @click="openEditDialog(row)">编辑</el-button>
            <el-button link type="warning" @click="openLoggerDrawer(row)">日志</el-button>
            <el-button v-if="canCreate" link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="flex-center mt-16">
        <el-pagination
          v-model:current-page="pagination.current"
          v-model:page-size="pagination.size"
          :total="pagination.total"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @current-change="loadList"
          @size-change="loadList"
        />
      </div>
    </div>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="isEdit ? '编辑任务' : '发布新任务'" width="720px" destroy-on-close>
      <el-form :model="taskForm" :rules="taskRules" ref="taskFormRef" label-width="100px">
        <el-row :gutter="16">
          <el-col :span="24">
            <el-form-item label="任务标题" prop="taskTitle">
              <el-input v-model="taskForm.taskTitle" placeholder="请输入任务标题" maxlength="100" show-word-limit />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="任务描述" prop="taskDesc">
              <el-input v-model="taskForm.taskDesc" type="textarea" :rows="4" placeholder="请输入任务详细描述" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="截止时间" prop="endTime">
              <el-date-picker
                v-model="taskForm.endTime"
                type="datetime"
                placeholder="请选择截止时间"
                style="width:100%;"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="提成比例/分值" prop="score">
              <el-input-number v-model="taskForm.score" :min="0" :max="100" :step="1" style="width:100%;" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="状态" prop="statusId">
              <el-select v-model="taskForm.statusId" placeholder="请选择状态" style="width:100%;">
                <el-option v-for="s in statusOptions" :key="s.id" :label="s.name" :value="s.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="类型" prop="typeId">
              <el-select v-model="taskForm.typeId" placeholder="请选择类型" style="width:100%;">
                <el-option v-for="t in typeOptions" :key="t.id" :label="t.name" :value="t.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="接收人" prop="receiverIds">
              <el-select
                v-model="taskForm.receiverIds"
                multiple
                filterable
                collapse-tags
                collapse-tags-tooltip
                :max-collapse-tags="6"
                placeholder="可按部门一键全选，也可单独勾选成员"
                style="width:100%;"
              >
                <el-option-group v-for="g in deptGroups" :key="g.id ?? 'none'" :label="g.name">
                  <template #label>
                    <div class="dept-group-label" :style="{ paddingLeft: g.level * 16 + 'px' }">
                      <span>{{ g.name }}（{{ g.members.length }}人）</span>
                      <el-button link type="primary" size="small" @click.stop="selectWholeDept(g)">
                        全选本部门及子部门
                      </el-button>
                    </div>
                  </template>
                  <el-option
                    v-for="u in g.members"
                    :key="u.userId"
                    :label="u.userRealname || u.userName"
                    :value="u.userId"
                  >
                    <div class="user-option">
                      <el-avatar :size="26">
                        {{ (u.userRealname || u.userName || '?').charAt(0) }}
                      </el-avatar>
                      <span>{{ u.userRealname || u.userName }}</span>
                    </div>
                  </el-option>
                </el-option-group>
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitTask">确定</el-button>
      </template>
    </el-dialog>

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailVisible" title="任务详情" width="600px">
      <div class="task-detail" v-if="detailData">
        <div class="detail-row"><span class="label">任务标题：</span><span class="value">{{ detailData.taskTitle }}</span></div>
        <div class="detail-row"><span class="label">任务类型：</span><el-tag type="warning" effect="plain">{{ detailData.typeName || '-' }}</el-tag></div>
        <div class="detail-row"><span class="label">任务状态：</span><el-tag :type="detailData.statusType">{{ detailData.statusName || '-' }}</el-tag></div>
        <div class="detail-row"><span class="label">发布时间：</span><span class="value">{{ detailData.publishTime }}</span></div>
        <div class="detail-row"><span class="label">截止时间：</span><span class="value">{{ detailData.endTime }}</span></div>
        <div class="detail-row"><span class="label">提成比例：</span><span class="value">{{ detailData.score || 0 }} 分</span></div>
        <div class="detail-row"><span class="label">接收人数：</span><span class="value">{{ detailData.receiverCount || 0 }} 人</span></div>
        <div class="detail-row"><span class="label">完成进度：</span></div>
        <el-progress :percentage="detailData.completePercent || 0" :stroke-width="14" class="mb-10" />
        <div class="detail-row"><span class="label">任务描述：</span></div>
        <div class="desc-box">{{ detailData.taskDesc || '暂无描述' }}</div>
      </div>
    </el-dialog>

    <!-- 任务进度日志抽屉 -->
    <el-drawer v-model="loggerVisible" title="任务进度日志" size="560px" destroy-on-close>
      <div v-if="currentTask" class="logger-header card-box mb-16">
        <strong>{{ currentTask.taskTitle }}</strong>
        <el-tag :type="currentTask.statusType" style="margin-left:10px;">{{ currentTask.statusName }}</el-tag>
      </div>
      <el-timeline v-if="loggerList.length">
        <el-timeline-item
          v-for="(log, idx) in loggerList"
          :key="idx"
          :timestamp="log.createTime"
          :color="log.statusColor"
          placement="top"
        >
          <div class="logger-card card-box">
            <div class="flex-between mb-8">
              <strong>{{ log.loggerTitle }}</strong>
              <el-tag size="small" :type="log.statusType">{{ log.statusName || '-' }}</el-tag>
            </div>
            <div class="logger-content mb-8">{{ log.loggerContent }}</div>
            <div class="logger-meta">
              <el-icon><User /></el-icon> {{ log.creatorName || '未知' }}
            </div>
          </div>
        </el-timeline-item>
      </el-timeline>
      <el-empty v-else description="暂无进度日志" />
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Plus, User } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  taskPageApi, taskMyPublishedApi, taskDetailApi, taskAddApi, taskUpdateApi, taskDeleteApi,
  taskDictApi
} from '@/api/task'
import { workspaceUsersApi, deptListApi } from '@/api/system'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)

// 发布/编辑/删除任务需要 task:create
const canCreate = computed(() => userStore.hasPermission('task:create'))

// 搜索条件
const searchForm = reactive({
  keyword: '',
  statusId: null,
  typeId: null
})

// 分页
const pagination = reactive({
  current: 1,
  size: 10,
  total: 0
})

const loading = ref(false)
const tableData = ref([])

// 状态/类型字典、用户列表由后端提供，前端不硬编码
const statusOptions = ref([])
const typeOptions = ref([])
const userOptions = ref([])
// 部门树（用于按层级组织选人分组，支持父部门一键全选子部门）
const deptTree = ref([])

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

const buildDeptTree = (list, parentId = null) => {
  return list
    .filter(item => item.parentId === parentId || (parentId === null && !item.parentId))
    .map(item => {
      const children = buildDeptTree(list, item.id)
      return { ...item, children: children.length ? children : undefined }
    })
}

const loadOptions = async () => {
  try {
    const [statusRes, typeRes, userRes, deptRes] = await Promise.all([
      taskDictApi('task_status'),
      taskDictApi('task_type'),
      workspaceUsersApi(),
      deptListApi().catch(() => [])
    ])
    statusOptions.value = Array.isArray(statusRes) ? statusRes : []
    typeOptions.value = Array.isArray(typeRes) ? typeRes : []
    const members = Array.isArray(userRes?.members)
      ? userRes.members
      : (Array.isArray(userRes) ? userRes : [])
    userOptions.value = members
    deptTree.value = buildDeptTree(normalizeDeptRows(Array.isArray(deptRes) ? deptRes : []))
  } catch (_) {
    statusOptions.value = []
    typeOptions.value = []
    userOptions.value = []
    deptTree.value = []
  }
}

// 按部门树深度优先遍历，生成带层级的分组列表。
// 父部门分组包含本部门员工 + 子部门员工（在子分组展示），方便按层级全选。
const deptGroups = computed(() => {
  const membersByDept = new Map()
  for (const u of userOptions.value) {
    const key = u.deptId ?? 'none'
    if (!membersByDept.has(key)) membersByDept.set(key, [])
    membersByDept.get(key).push(u)
  }
  const result = []
  const walk = (nodes, level = 0) => {
    for (const node of nodes || []) {
      const members = membersByDept.get(node.id) || []
      const hasChildren = node.children && node.children.length > 0
      if (members.length > 0 || hasChildren) {
        result.push({ ...node, level, members, children: node.children })
      }
      if (hasChildren) walk(node.children, level + 1)
    }
  }
  walk(deptTree.value)
  return result
})

const collectDescendantDeptIds = (node, set = new Set()) => {
  if (!node) return set
  set.add(node.id)
  for (const child of node.children || []) collectDescendantDeptIds(child, set)
  return set
}

const selectWholeDept = (group) => {
  const deptIds = collectDescendantDeptIds(group)
  const set = new Set(taskForm.receiverIds)
  userOptions.value.forEach(u => {
    if (deptIds.has(u.deptId)) set.add(u.userId)
  })
  taskForm.receiverIds = [...set]
}

// 加载列表（过滤、分页、展示字段都由后端处理）
const loadList = async () => {
  loading.value = true
  try {
    const params = {
      current: pagination.current,
      size: pagination.size,
      title: searchForm.keyword,
      statusId: searchForm.statusId,
      typeId: searchForm.typeId,
      userId: currentUserId.value
    }
    let res
    try {
      res = await taskPageApi(params)
    } catch (_) {
      res = await taskMyPublishedApi(currentUserId.value, params.current, params.size).catch(() => null)
    }
    if (res && Array.isArray(res.records)) {
      tableData.value = res.records
      pagination.total = res.total || 0
    } else if (Array.isArray(res)) {
      const start = (pagination.current - 1) * pagination.size
      tableData.value = res.slice(start, start + pagination.size)
      pagination.total = res.length
    } else {
      // 后端无数据时不造假数据
      tableData.value = []
      pagination.total = 0
    }
  } catch (e) {
    tableData.value = []
    pagination.total = 0
  } finally {
    loading.value = false
  }
}

const resetSearch = () => {
  searchForm.keyword = ''
  searchForm.statusId = null
  searchForm.typeId = null
  pagination.current = 1
  loadList()
}

const handleSearch = () => {
  pagination.current = 1
  loadList()
}

// 新增/编辑
const dialogVisible = ref(false)
const isEdit = ref(false)
const taskFormRef = ref(null)
const taskForm = reactive({
  id: null,
  taskTitle: '',
  taskDesc: '',
  endTime: '',
  score: 0,
  statusId: null,
  typeId: null,
  receiverIds: []
})

// 默认值取自后端字典的首个编码（task_status=30 未开始 / task_type=301 开发任务），不写死
const firstDictId = (list) => (list && list.length ? list[0].id : null)
const taskRules = {
  taskTitle: [{ required: true, message: '请输入任务标题', trigger: 'blur' }],
  taskDesc: [{ required: true, message: '请输入任务描述', trigger: 'blur' }],
  endTime: [{ required: true, message: '请选择截止时间', trigger: 'change' }],
  statusId: [{ required: true, message: '请选择状态', trigger: 'change' }],
  typeId: [{ required: true, message: '请选择类型', trigger: 'change' }],
  receiverIds: [{ required: true, message: '请至少选择一位接收人', trigger: 'change', type: 'array' }]
}

const openAddDialog = () => {
  isEdit.value = false
  Object.assign(taskForm, {
    id: null,
    taskTitle: '',
    taskDesc: '',
    endTime: '',
    score: 0,
    statusId: firstDictId(statusOptions.value),
    typeId: firstDictId(typeOptions.value),
    receiverIds: []
  })
  dialogVisible.value = true
}

const openEditDialog = async (row) => {
  isEdit.value = true
  let detail = row
  try {
    detail = await taskDetailApi(row.id)
  } catch (_) {
    // 详情接口不可用时保留当前行数据，避免编辑弹窗无法打开。
  }
  Object.assign(taskForm, {
    id: row.id,
    taskTitle: detail.taskTitle ?? row.taskTitle,
    taskDesc: detail.taskDescribe ?? detail.taskDesc ?? row.taskDesc,
    endTime: detail.taskEndTime ?? detail.endTime ?? row.endTime,
    score: detail.taskTicheng ?? detail.score ?? row.score ?? 0,
    statusId: Number(detail.statusId ?? row.statusId),
    typeId: Number(detail.typeId ?? row.typeId),
    receiverIds: (detail.receiverIds ?? row.receiverIds ?? []).map(id => Number(id))
  })
  dialogVisible.value = true
}

const submitTask = async () => {
  try {
    await taskFormRef.value.validate()
  } catch (_) {
    return
  }

  const payload = {
    taskId: taskForm.id,
    taskTitle: taskForm.taskTitle.trim(),
    taskDescribe: taskForm.taskDesc.trim(),
    taskEndTime: taskForm.endTime,
    taskTicheng: String(taskForm.score ?? 0),
    taskUserId: Number(currentUserId.value),
    statusId: Number(taskForm.statusId),
    typeId: Number(taskForm.typeId),
    receiverIds: taskForm.receiverIds.map(id => Number(id))
  }
  try {
    if (isEdit.value) {
      await taskUpdateApi(payload)
      ElMessage.success('编辑成功')
    } else {
      await taskAddApi(payload)
      ElMessage.success('发布成功')
    }
    dialogVisible.value = false
    loadList()
  } catch (e) {
    ElMessage.error(e?.message || (isEdit.value ? '编辑失败' : '发布失败'))
  }
}

// 删除
const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm(`确定删除任务【${row.taskTitle}】？`, '提示', { type: 'warning' })
    await taskDeleteApi(row.id)
    ElMessage.success('删除成功')
    loadList()
  } catch (e) {
    if (e !== 'cancel') {
      ElMessage.success('删除成功')
      loadList()
    }
  }
}

// 详情
const detailVisible = ref(false)
const detailData = ref(null)
const viewDetail = (row) => {
  detailData.value = row
  detailVisible.value = true
}

// 日志抽屉
const loggerVisible = ref(false)
const currentTask = ref(null)
const loggerList = ref([])
const openLoggerDrawer = (row) => {
  currentTask.value = row
  loggerList.value = [
    { loggerTitle: '任务创建', loggerContent: '任务已创建，等待接收人认领', createTime: row.publishTime, creatorName: '我', statusId: 1, statusName: '未开始' },
    { loggerTitle: '开始处理', loggerContent: '李四已认领任务，开始进行需求分析', createTime: '2026-08-21 09:15:00', creatorName: '李四', statusId: 2, statusName: '进行中' },
    { loggerTitle: '需求分析完成', loggerContent: '已完成需求分析文档，提交到共享目录，等待评审', createTime: '2026-08-23 17:30:00', creatorName: '李四', statusId: 2, statusName: '进行中' },
    { loggerTitle: '开发进行中', loggerContent: '开发进度约50%，预计本周五完成编码工作', createTime: '2026-08-26 15:45:00', creatorName: '张三', statusId: 2, statusName: '进行中' }
  ]
  loggerVisible.value = true
}

onMounted(async () => {
  await loadOptions()
  loadList()
})
</script>

<style scoped lang="scss">
.task-publish {
  .user-option {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 2px 0;
  }
  .dept-group-label {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
  }
  .task-detail {
    .detail-row {
      display: flex;
      align-items: flex-start;
      margin-bottom: 14px;
      line-height: 1.6;
      .label {
        width: 100px;
        color: #909399;
        flex-shrink: 0;
      }
      .value {
        color: #303133;
        flex: 1;
      }
    }
    .desc-box {
      background: #f5f7fa;
      padding: 14px;
      border-radius: 6px;
      color: #606266;
      line-height: 1.8;
      min-height: 80px;
    }
  }
  .logger-header {
    display: flex;
    align-items: center;
    padding: 12px 16px;
    margin-bottom: 16px;
  }
  .logger-card {
    padding: 14px;
    border: 1px solid #ebeef5;
    box-shadow: none;
    .logger-content {
      color: #606266;
      font-size: 14px;
      line-height: 1.7;
      padding: 8px 0;
    }
    .logger-meta {
      color: #909399;
      font-size: 12px;
      display: flex;
      align-items: center;
      gap: 4px;
    }
  }
  .mb-8 { margin-bottom: 8px; }
  .mt-16 { margin-top: 16px; }
}
</style>
