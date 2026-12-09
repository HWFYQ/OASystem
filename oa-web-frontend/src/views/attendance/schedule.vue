<template>
  <div class="page-container">
    <!-- 页头 -->
    <div class="card-box mb-16">
      <div class="flex-between">
        <div>
          <h2 style="margin:0 0 6px;">日程管理</h2>
          <span style="color:#909399;font-size:13px;">安排您的工作日程，高效管理每日任务</span>
        </div>
        <div>
          <el-radio-group v-model="viewMode" size="default">
            <el-radio-button label="table">
              <el-icon style="margin-right:4px;"><List /></el-icon>列表视图
            </el-radio-button>
            <el-radio-button label="calendar">
              <el-icon style="margin-right:4px;"><Calendar /></el-icon>日历视图
            </el-radio-button>
          </el-radio-group>
          <el-button type="primary" style="margin-left:12px;" @click="openAddDialog">
            <el-icon style="margin-right:4px;"><Plus /></el-icon>新建日程
          </el-button>
        </div>
      </div>
    </div>

    <!-- 列表视图 -->
    <template v-if="viewMode === 'table'">
      <!-- 搜索栏 -->
      <div class="search-bar">
        <el-form :inline="true" :model="searchForm" @submit.prevent>
          <el-form-item label="标题关键词">
            <el-input v-model="searchForm.title" placeholder="请输入标题" clearable style="width:200px;" />
          </el-form-item>
          <el-form-item label="开始日期">
            <el-date-picker
              v-model="searchForm.dateRange"
              type="daterange"
              range-separator="至"
              start-placeholder="开始日期"
              end-placeholder="结束日期"
              value-format="YYYY-MM-DD"
              style="width:320px;"
            />
          </el-form-item>
          <el-form-item label="状态">
            <el-select v-model="searchForm.status" placeholder="全部" clearable style="width:140px;">
              <el-option label="未开始" value="0" />
              <el-option label="进行中" value="1" />
              <el-option label="已完成" value="2" />
              <el-option label="已取消" value="3" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="handleSearch">
              <el-icon style="margin-right:4px;"><Search /></el-icon>搜索
            </el-button>
            <el-button @click="resetSearch">
              <el-icon style="margin-right:4px;"><Refresh /></el-icon>重置
            </el-button>
          </el-form-item>
        </el-form>
      </div>

      <!-- 表格 -->
      <div class="card-box">
        <el-table :data="pagedList" border stripe style="width:100%">
          <el-table-column prop="scheduleId" label="ID" width="70" align="center" />
          <el-table-column prop="title" label="标题" min-width="180">
            <template #default="{ row }">
              <el-tooltip :content="row.title" placement="top">
                <span>{{ row.title }}</span>
              </el-tooltip>
            </template>
          </el-table-column>
          <el-table-column prop="description" label="描述" min-width="200" show-overflow-tooltip />
          <el-table-column prop="startTime" label="开始时间" width="170" />
          <el-table-column prop="endTime" label="结束时间" width="170" />
          <el-table-column prop="location" label="地点" width="140" show-overflow-tooltip />
          <el-table-column prop="participants" label="参与人" width="140" show-overflow-tooltip />
          <el-table-column prop="status" label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="statusTag(row.status)" size="small">{{ statusText(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="type" label="类型" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="typeTag(row.type)" size="small">{{ row.type }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="200" align="center" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openViewDialog(row)">查看</el-button>
              <el-button link type="warning" size="small" @click="openEditDialog(row)">编辑</el-button>
              <el-button link type="danger" size="small" @click="handleDelete(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          class="mt-16"
          v-model:current-page="page.current"
          v-model:page-size="page.size"
          :page-sizes="[10, 20, 50]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          background
          @current-change="loadList"
          @size-change="loadList"
        />
      </div>
    </template>

    <!-- 日历视图 -->
    <template v-else>
      <div class="card-box">
        <el-calendar v-model="selectedDate" ref="calendarRef">
          <template #date-cell="{ data }">
            <div class="calendar-cell">
              <span class="day-num">{{ data.day.split('-').slice(-1)[0] }}</span>
              <div class="schedule-dots">
                <el-tag
                  v-for="s in getDaySchedules(data.day)"
                  :key="s.scheduleId"
                  :type="typeTag(s.type)"
                  size="small"
                  effect="light"
                  class="s-tag"
                  @click.stop="openViewDialog(s)"
                >
                  {{ s.title }}
                </el-tag>
              </div>
            </div>
          </template>
        </el-calendar>
        <!-- 选中日的日程 -->
        <div v-if="selectedDaySchedules.length > 0" class="selected-day-schedules mt-16">
          <h4 style="margin:0 0 12px;">
            <el-icon style="margin-right:4px;vertical-align:-2px;"><Clock /></el-icon>
            {{ selectedDateStr }} 日程 ({{ selectedDaySchedules.length }})
          </h4>
          <el-timeline>
            <el-timeline-item
              v-for="s in selectedDaySchedules"
              :key="s.scheduleId"
              :timestamp="s.startTime + ' - ' + s.endTime"
              :type="typeColor(s.type)"
            >
              <el-card shadow="hover" class="timeline-card" @click="openViewDialog(s)">
                <div class="flex-between">
                  <strong>{{ s.title }}</strong>
                  <el-tag :type="statusTag(s.status)" size="small">{{ statusText(s.status) }}</el-tag>
                </div>
                <p style="color:#606266;margin:6px 0;">{{ s.description || '暂无描述' }}</p>
                <p style="color:#909399;font-size:12px;margin:0;">
                  <el-icon><Location /></el-icon> {{ s.location || '未设置地点' }}
                </p>
              </el-card>
            </el-timeline-item>
          </el-timeline>
        </div>
        <el-empty v-else description="当前日期暂无日程" class="mt-16" />
      </div>
    </template>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="700px" @close="resetForm">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="90px">
        <el-row :gutter="16">
          <el-col :span="24">
            <el-form-item label="日程标题" prop="title">
              <el-input v-model="form.title" placeholder="请输入日程标题" maxlength="100" show-word-limit />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="日程描述" prop="description">
              <el-input v-model="form.description" type="textarea" :rows="3" placeholder="请输入日程描述" maxlength="500" show-word-limit />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="开始时间" prop="startTime">
              <el-date-picker
                v-model="form.startTime"
                type="datetime"
                placeholder="选择开始时间"
                value-format="YYYY-MM-DD HH:mm:ss"
                style="width:100%;"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="结束时间" prop="endTime">
              <el-date-picker
                v-model="form.endTime"
                type="datetime"
                placeholder="选择结束时间"
                value-format="YYYY-MM-DD HH:mm:ss"
                style="width:100%;"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="日程地址" prop="location">
              <el-input v-model="form.location" placeholder="请输入地点/地址" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="日程URI" prop="uri">
              <el-input v-model="form.uri" placeholder="可选，会议链接等" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="日程类型" prop="type">
              <el-select v-model="form.type" style="width:100%;">
                <el-option label="工作会议" value="工作会议" />
                <el-option label="任务提醒" value="任务提醒" />
                <el-option label="个人安排" value="个人安排" />
                <el-option label="客户拜访" value="客户拜访" />
                <el-option label="培训学习" value="培训学习" />
                <el-option label="其他" value="其他" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="日程状态" prop="status">
              <el-select v-model="form.status" style="width:100%;">
                <el-option label="未开始" :value="'0'" />
                <el-option label="进行中" :value="'1'" />
                <el-option label="已完成" :value="'2'" />
                <el-option label="已取消" :value="'3'" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="提醒方式" prop="remind">
              <el-select v-model="form.remind" style="width:100%;">
                <el-option label="不提醒" value="0" />
                <el-option label="提前5分钟" value="5" />
                <el-option label="提前15分钟" value="15" />
                <el-option label="提前30分钟" value="30" />
                <el-option label="提前1小时" value="60" />
                <el-option label="提前1天" value="1440" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="参与人员" prop="userIds">
              <el-select v-model="form.userIds" multiple filterable remote placeholder="搜索并选择用户"
                :remote-method="searchUsers" :loading="userLoading" style="width:100%;"
                @visible-change="handleUserSelectVisible">
                <el-option v-for="u in userOptions" :key="u.userId" :label="u.userRealname ? `${u.userRealname}（${u.userName}）` : u.userName" :value="u.userId" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit">
          <el-icon style="margin-right:4px;"><Check /></el-icon>确认提交
        </el-button>
      </template>
    </el-dialog>

    <!-- 查看详情弹窗 -->
    <el-dialog v-model="viewVisible" title="日程详情" width="560px">
      <el-descriptions :column="1" border>
        <el-descriptions-item label="标题">{{ viewData.title }}</el-descriptions-item>
        <el-descriptions-item label="描述">{{ viewData.description || '-' }}</el-descriptions-item>
        <el-descriptions-item label="时间">
          {{ viewData.startTime }} 至 {{ viewData.endTime }}
        </el-descriptions-item>
        <el-descriptions-item label="地点">{{ viewData.location || '-' }}</el-descriptions-item>
        <el-descriptions-item label="URI">
          <a v-if="viewData.uri" :href="viewData.uri" target="_blank" style="color:#409EFF;">{{ viewData.uri }}</a>
          <span v-else>-</span>
        </el-descriptions-item>
        <el-descriptions-item label="类型">
          <el-tag :type="typeTag(viewData.type)">{{ viewData.type }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="statusTag(viewData.status)">{{ statusText(viewData.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="参与人">{{ viewData.participants || '-' }}</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { schedulePageApi, scheduleAddApi, scheduleUpdateApi, scheduleDeleteApi } from '@/api/attendance'
import { workspaceUsersApi } from '@/api/system'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()

const viewMode = ref('table')
const selectedDate = ref(new Date())
const calendarRef = ref()

// 搜索
const searchForm = reactive({
  title: '',
  dateRange: [],
  status: ''
})

// 分页
const page = reactive({ current: 1, size: 10 })
const total = ref(0)
const list = ref([])
// 后端已分页，直接用 list
const pagedList = computed(() => list.value)

// 弹窗
const dialogVisible = ref(false)
const viewVisible = ref(false)
const dialogTitle = ref('新建日程')
const formRef = ref()
const form = reactive({
  scheduleId: null,
  title: '',
  description: '',
  startTime: '',
  endTime: '',
  location: '',
  uri: '',
  type: '工作会议',
  status: '0',
  remind: '15',
  userIds: []
})
const viewData = ref({})

// 用户搜索
const userLoading = ref(false)
const userOptions = ref([])
const allUsers = ref([])
const usersLoaded = ref(false)

const rules = {
  title: [{ required: true, message: '请输入日程标题', trigger: 'blur' }],
  startTime: [{ required: true, message: '请选择开始时间', trigger: 'change' }],
  endTime: [{ required: true, message: '请选择结束时间', trigger: 'change' }]
}

// 兼容新(20+)/旧(0-3)编码：日程 status
const SCHED_STATUS_MAP = {
  '0':  { text: '未开始', tag: 'info' },
  '1':  { text: '进行中', tag: 'warning' },
  '2':  { text: '已完成', tag: 'success' },
  '3':  { text: '已取消', tag: 'danger' },
  '40': { text: '未开始', tag: 'info' },
  '41': { text: '进行中', tag: 'warning' },
  '42': { text: '已完成', tag: 'success' },
  '43': { text: '已取消', tag: 'danger' }
}
function skey(s){
  if (s == null) return '0'
  const k = String(s)
  return SCHED_STATUS_MAP[k] ? k : (SCHED_STATUS_MAP[Number(k)] ? String(Number(k)) : '0')
}
function statusTag(s) { return SCHED_STATUS_MAP[skey(s)]?.tag || 'info' }
function statusText(s){ return SCHED_STATUS_MAP[skey(s)]?.text || '未知' }

function typeTag(t) {
  const map = {
    '工作会议': 'primary',
    '任务提醒': 'warning',
    '个人安排': 'success',
    '客户拜访': 'danger',
    '培训学习': 'info',
    '其他': 'info'
  }
  return map[t] || 'info'
}
function typeColor(t) {
  const map = {
    '工作会议': 'primary',
    '任务提醒': 'warning',
    '个人安排': 'success',
    '客户拜访': 'danger',
    '培训学习': 'info',
    '其他': 'info'
  }
  return map[t] || 'primary'
}

// 字段兼容：下划线/驼峰 统一归一化
function normalizeRows(rows) {
  if (!Array.isArray(rows)) return []
  return rows.map(r => {
    const st = r.status ?? r.statusKey ?? r.status_key ?? r.scheduleStatus ?? '0'
    const typeId = r.typeId ?? r.type_id ?? r.typeKey ?? r.type_key
    const typeName = { 601: '工作会议', 602: '任务提醒', 603: '客户拜访', 604: '培训学习', 605: '个人安排', 606: '其他' }[String(typeId)]
    return {
      scheduleId:   r.scheduleId   ?? r.schedule_id   ?? r.contentId ?? r.content_id ?? r.id,
      title:        r.title        ?? r.subject       ?? '',
      description:  r.description  ?? r.desc          ?? r.detail     ?? '',
      startTime:    r.startTime    ?? r.start_time    ?? r.beginTime  ?? '',
      endTime:      r.endTime      ?? r.end_time      ?? r.finishTime ?? '',
      location:     r.location     ?? r.address       ?? r.place      ?? '',
      uri:          r.uri          ?? r.url           ?? r.link       ?? '',
      type:         r.type         ?? r.typeName      ?? typeName ?? '工作会议',
      status:       String(st),
      remind:       r.remind       ?? r.remindTime    ?? r.remind_min ?? '15',
      participants: r.participants ?? r.userNames     ?? r.attenders  ?? '',
      userIds:      r.userIds      ?? r.user_ids      ?? r.memberIds  ?? []
    }
  })
}

function normalizeUserRows(rows) {
  if (!Array.isArray(rows)) return []
  return rows.map(row => ({
    userId: row.userId ?? row.user_id ?? row.id,
    userName: row.userName ?? row.user_name ?? row.username ?? '',
    userRealname: row.userRealname ?? row.user_realname ?? row.realName ?? row.real_name ?? ''
  })).filter(row => row.userId != null && (row.userName || row.userRealname))
}

function uniqueUsers(rows) {
  const users = new Map()
  normalizeUserRows(rows).forEach(user => users.set(String(user.userId), user))
  return [...users.values()]
}

async function loadAllUsers() {
  userLoading.value = true
  try {
    const res = await workspaceUsersApi()
    allUsers.value = uniqueUsers(Array.isArray(res) ? res : (res?.records || []))
    userOptions.value = allUsers.value
    usersLoaded.value = true
  } catch (error) {
    userOptions.value = []
    ElMessage.error(error?.message || '用户数据加载失败')
  } finally {
    userLoading.value = false
  }
}

async function handleUserSelectVisible(visible) {
  if (!visible) return
  if (!usersLoaded.value) {
    await loadAllUsers()
  } else {
    // 重新展开下拉时恢复完整目录，避免上一次的搜索结果残留
    userOptions.value = allUsers.value
  }
}

// 搜索用户，同时支持登录账号和真实姓名（目录已一次性加载，本地过滤）
async function searchUsers(query) {
  query = query?.trim() || ''
  if (!query) {
    if (!usersLoaded.value) await loadAllUsers()
    return
  }
  userLoading.value = true
  try {
    if (!usersLoaded.value) await loadAllUsers()
    const keyword = query.toLowerCase()
    userOptions.value = allUsers.value.filter(user =>
      String(user.userName || '').toLowerCase().includes(keyword) ||
      String(user.userRealname || '').toLowerCase().includes(keyword)
    ).slice(0, 20)
  } catch (error) {
    userOptions.value = []
    ElMessage.error(error?.message || '用户数据加载失败')
  } finally {
    userLoading.value = false
  }
}

// 加载列表
async function loadList() {
  try {
    const params = {
      current: page.current,
      size: page.size,
      userId: userStore.userInfo?.userId,
      title: searchForm.title,
      status: searchForm.status
    }
    if (searchForm.dateRange?.length === 2) {
      params.startDate = searchForm.dateRange[0]
      params.endDate = searchForm.dateRange[1]
    }
    const res = await schedulePageApi(params)
    list.value = normalizeRows(res?.records || [])
    total.value = Number(res?.total || 0)
  } catch (error) {
    list.value = []
    total.value = 0
    ElMessage.error(error?.message || '日程数据加载失败，请检查服务器连接')
  }
}

function handleSearch() {
  page.current = 1
  loadList()
}
function resetSearch() {
  searchForm.title = ''
  searchForm.dateRange = []
  searchForm.status = ''
  page.current = 1
  loadList()
}

// 日历：选中日期字符串
const selectedDateStr = computed(() => {
  const d = selectedDate.value
  const p = n => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth()+1)}-${p(d.getDate())}`
})

// 获取某天的日程
function getDaySchedules(dayStr) {
  return list.value.filter(s => s.startTime.startsWith(dayStr))
}
const selectedDaySchedules = computed(() => getDaySchedules(selectedDateStr.value))

// CRUD
function openAddDialog() {
  dialogTitle.value = '新建日程'
  resetForm()
  dialogVisible.value = true
}
function openEditDialog(row) {
  dialogTitle.value = '编辑日程'
  Object.assign(form, row)
  form.userIds = row.userIds || []
  dialogVisible.value = true
}
function openViewDialog(row) {
  viewData.value = row
  viewVisible.value = true
}
function resetForm() {
  form.scheduleId = null
  form.title = ''
  form.description = ''
  form.startTime = ''
  form.endTime = ''
  form.location = ''
  form.uri = ''
  form.type = '工作会议'
  form.status = '0'
  form.remind = '15'
  form.userIds = []
  formRef.value?.resetFields()
}
async function handleSubmit() {
  try {
    await formRef.value.validate()
  } catch (_) {
    return
  }

  // 日程必须有明确的时间范围，避免结束时间早于开始时间导致日历展示异常。
  const start = new Date(form.startTime).getTime()
  const end = new Date(form.endTime).getTime()
  if (!Number.isFinite(start) || !Number.isFinite(end)) {
    ElMessage.error('请选择有效的开始时间和结束时间')
    return
  }
  if (end < start) {
    ElMessage.error('结束时间不能早于开始时间')
    return
  }

  const currentUser = userStore.userInfo || {}
  if (!currentUser.userId) {
    ElMessage.error('登录信息已失效，请重新登录后再创建日程')
    return
  }

  try {
    const payload = {
      ...form,
      content: form.description,
      // 后端以 aoa_content.user_id/dept_id 作为日程归属和查询条件。
      userId: Number(currentUser.userId),
      deptId: currentUser.deptId == null || currentUser.deptId === '' ? null : Number(currentUser.deptId),
      statusId: Number(form.status),
      typeId: typeIdFor(form.type),
      userIds: (form.userIds || []).map(id => Number(id))
    }
    if (form.scheduleId) {
      await scheduleUpdateApi(payload)
      ElMessage.success('修改成功！')
    } else {
      await scheduleAddApi(payload)
      ElMessage.success('创建成功！')
    }
    dialogVisible.value = false
    loadList()
  } catch (error) {
    ElMessage.error(error?.message || '提交失败，请检查服务器连接')
  }
}

function typeIdFor(type) {
  return { '工作会议': 601, '任务提醒': 602, '客户拜访': 603, '培训学习': 604, '个人安排': 605, '其他': 606 }[type] || 601
}
async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(`确认删除日程【${row.title}】？`, '提示', { type: 'warning' })
    await scheduleDeleteApi(row.scheduleId)
    ElMessage.success('删除成功！')
    loadList()
  } catch (e) {
    if (e === 'cancel') return
    ElMessage.error(e?.message || '删除失败，请检查服务器连接')
  }
}

onMounted(loadList)
</script>

<style scoped lang="scss">
.mt-16 { margin-top: 16px; }
.calendar-cell {
  padding: 4px;
  height: 100px;
  overflow-y: auto;
  .day-num {
    display: inline-block;
    margin-bottom: 4px;
    font-weight: 600;
  }
  .schedule-dots {
    display: flex;
    flex-direction: column;
    gap: 3px;
    .s-tag {
      max-width: 100%;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      cursor: pointer;
    }
  }
}
.selected-day-schedules {
  .timeline-card {
    cursor: pointer;
    transition: all .2s;
    &:hover { box-shadow: 0 4px 16px rgba(0,0,0,.08); }
  }
}
</style>
