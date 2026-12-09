<!--
  演示功能7：会议助手（新建会议 / 会议列表 / 冲突检测 / AI 纪要）
  新建会议时选择「线上会议」：不占物理会议室、免审批、创建即生效，
  后端自动生成会议号（格式 OA-20261014-K7F2QX）并给参会人写邀请。
  接口：/api/system/meetings（oa-cloud-system）
  数据表：aoa_meeting、aoa_meeting_invite、aoa_meeting_room
-->
<template>
  <div class="page-container meeting-page">
    <div class="page-header">
      <div>
        <h2>会议助手</h2>
        <p>预定会议室并自动检测时间冲突，会后一键生成 AI 会议纪要</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" circle title="刷新" @click="loadPage" />
      </div>
    </div>

    <div class="filter-panel card-box">
      <el-form :inline="true" :model="filters" @submit.prevent="loadPage">
        <el-form-item label="会议主题">
          <el-input v-model="filters.keyword" clearable placeholder="请输入会议主题" @keyup.enter="loadPage" />
        </el-form-item>
        <el-form-item label="会议室">
          <el-select v-model="filters.roomId" clearable placeholder="全部" style="width:180px">
            <el-option v-for="r in rooms" :key="r.meetingRoomId" :label="r.roomName" :value="r.meetingRoomId" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="filters.status" clearable placeholder="全部" style="width:140px">
            <el-option label="待开始" value="PLANNED" />
            <el-option label="进行中" value="ONGOING" />
            <el-option label="已结束" value="DONE" />
            <el-option label="已取消" value="CANCELLED" />
          </el-select>
        </el-form-item>
        <el-form-item label="开始日期">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            style="width:240px"
          />
        </el-form-item>
        <el-form-item>
          <el-button @click="resetFilters">重置</el-button>
          <el-button type="primary" :icon="Search" @click="loadPage">搜索</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="toolbar card-box">
      <div class="toolbar-left">
        <el-button v-if="can('meeting:assistant')" type="primary" :icon="Plus" @click="openCreate">预定会议</el-button>
      </div>
      <span class="result-count">共 {{ total }} 条</span>
    </div>

    <div class="table-panel card-box">
      <el-table v-loading="loading" :data="rows" border stripe>
        <el-table-column prop="theme" label="会议主题" min-width="180" show-overflow-tooltip />
        <el-table-column prop="roomName" label="会议室" width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.roomName || '—' }}</template>
        </el-table-column>
        <el-table-column label="会议时间" min-width="300">
          <template #default="{ row }">{{ row.startTime }} ~ {{ row.endTime }}</template>
        </el-table-column>
        <el-table-column label="主持人" width="120">
          <template #default="{ row }">{{ userName(row.hostUserId) }}</template>
        </el-table-column>
        <el-table-column label="参会人" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="!row.participantIds || !row.participantIds.length">—</span>
            <span v-else>{{ row.participantIds.map(userName).join('、') }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)" size="small">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="纪要" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.minutesContent" type="success" size="small">已生成</el-tag>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :icon="View" @click="openMinutes(row, true)">查看纪要</el-button>
            <el-button v-if="can('meeting:assistant') && row.status !== 'CANCELLED'" link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="can('meeting:assistant') && row.status !== 'CANCELLED'" link type="danger" :icon="Delete" @click="remove(row)">取消</el-button>
          </template>
        </el-table-column>
        <template #empty><el-empty description="暂无会议预定" /></template>
      </el-table>
      <div class="pagination">
        <el-pagination v-model:current-page="page.current" v-model:page-size="page.size" layout="total, sizes, prev, pager, next" :total="total" :page-sizes="[10,20,50]" @current-change="loadPage" @size-change="loadPage" />
      </div>
    </div>

    <!-- 预定 / 编辑会议 -->
    <el-dialog v-model="dialog.visible" :title="dialog.mode === 'create' ? '预定会议' : '编辑会议'" width="720px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="会议主题" prop="theme">
          <el-input v-model="form.theme" maxlength="120" placeholder="请输入会议主题" />
        </el-form-item>
        <el-form-item label="会议室" prop="roomId">
          <el-select v-model="form.roomId" placeholder="请选择会议室" style="width:100%" @change="checkConflict">
            <el-option v-for="r in rooms" :key="r.meetingRoomId" :label="`${r.roomName}（${r.capacity}人）`" :value="r.meetingRoomId" :disabled="!r.allowBooking" />
          </el-select>
        </el-form-item>
        <el-form-item label="会议时间" prop="timeRange">
          <el-date-picker
            v-model="form.timeRange"
            type="datetimerange"
            value-format="YYYY-MM-DD HH:mm:ss"
            start-placeholder="开始时间"
            end-placeholder="结束时间"
            style="width:100%"
            @change="checkConflict"
          />
        </el-form-item>
        <el-alert
          v-if="conflicts.length"
          type="error"
          :closable="false"
          show-icon
          title="该时间段与已有会议冲突"
          style="margin-bottom:18px"
        >
          <ul class="conflict-list">
            <li v-for="c in conflicts" :key="c.meetingId">《{{ c.theme }}》 {{ c.startTime }} ~ {{ c.endTime }}</li>
          </ul>
        </el-alert>
        <el-form-item label="主持人">
          <el-select v-model="form.hostUserId" filterable clearable placeholder="请选择主持人" style="width:100%">
            <el-option v-for="u in users" :key="u.userId" :label="u.realName || u.userName" :value="u.userId" />
          </el-select>
        </el-form-item>
        <el-form-item label="参会人">
          <el-select v-model="form.participantIds" multiple filterable collapse-tags collapse-tags-tooltip placeholder="请选择参会人" style="width:100%">
            <el-option v-for="u in users" :key="u.userId" :label="u.realName || u.userName" :value="u.userId" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.loading" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <!-- AI 会议纪要 -->
    <el-dialog v-model="minutesDialog.visible" title="AI 会议纪要" width="760px" destroy-on-close>
      <el-form label-width="100px">
        <el-form-item label="会议">
          <span>{{ minutesDialog.theme }}</span>
        </el-form-item>
        <el-form-item v-if="!minutesDialog.readonly" label="原始记录">
          <el-input
            v-model="minutesDialog.rawText"
            type="textarea"
            :rows="5"
            placeholder="粘贴会议录音转写或手写记录，留空则根据会议主题与时间生成"
          />
        </el-form-item>
        <el-form-item v-if="!minutesDialog.readonly" label="">
          <el-button type="primary" :loading="minutesDialog.loading" @click="generateMinutes">生成纪要</el-button>
        </el-form-item>
        <el-form-item v-if="minutesDialog.content" label="纪要内容">
          <pre class="minutes-content">{{ minutesDialog.content }}</pre>
        </el-form-item>
        <el-form-item v-if="minutesDialog.items.length" label="待办事项">
          <ul class="action-items">
            <li v-for="(it, i) in minutesDialog.items" :key="i">{{ it.content }}</li>
          </ul>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="minutesDialog.visible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, Edit, Delete, View, Refresh } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  userPageApi,
  userOptionsApi,
  meetingRoomListApi,
  meetingPageApi,
  meetingCreateApi,
  meetingUpdateApi,
  meetingCancelApi,
  meetingConflictsApi,
  meetingGenerateMinutesApi
} from '@/api/system'

const userStore = useUserStore()
const can = code => userStore.hasPermission(code)

const rows = ref([])
const total = ref(0)
const loading = ref(false)
const rooms = ref([])
const users = ref([])
const conflicts = ref([])
const dateRange = ref([])
const filters = reactive({ keyword: '', roomId: null, status: '' })
const page = reactive({ current: 1, size: 20 })

const dialog = reactive({ visible: false, mode: 'create', loading: false, targetId: null })
const formRef = ref()
const emptyForm = () => ({
  theme: '',
  roomId: null,
  timeRange: [],
  hostUserId: null,
  participantIds: []
})
const form = reactive(emptyForm())

const rules = {
  theme: [{ required: true, message: '请输入会议主题', trigger: 'blur' }],
  roomId: [{ required: true, message: '请选择会议室', trigger: 'change' }],
  timeRange: [{ required: true, message: '请选择会议时间', trigger: 'change' }]
}

const minutesDialog = reactive({
  visible: false,
  readonly: false,
  loading: false,
  meetingId: null,
  theme: '',
  rawText: '',
  content: '',
  items: []
})

const userMap = computed(() => {
  const map = {}
  users.value.forEach(u => { map[u.userId] = u.realName || u.userName || `用户${u.userId}` })
  return map
})
const userName = id => (id ? (userMap.value[id] || `用户${id}`) : '—')

const STATUS_MAP = { PLANNED: '待开始', ONGOING: '进行中', DONE: '已结束', CANCELLED: '已取消' }
const statusLabel = s => STATUS_MAP[s] || s || '—'
function statusTagType (s) {
  return { PLANNED: 'primary', ONGOING: 'warning', DONE: 'success', CANCELLED: 'info' }[s] || 'info'
}

async function loadRooms () {
  try {
    rooms.value = await meetingRoomListApi() || []
  } catch (e) { /* 会议室不可用时仅影响下拉 */ }
}

async function loadUsers () {
  try {
    // 免权限的轻量接口：/user/page 需要 system:user:read，普通账号调不了
    users.value = await userOptionsApi() || []
  } catch (e) { /* 忽略：参会人下拉为空不影响主流程 */ }
}

async function loadPage () {
  loading.value = true
  try {
    const params = {
      current: page.current,
      size: page.size,
      keyword: filters.keyword || undefined,
      roomId: filters.roomId || undefined,
      status: filters.status || undefined,
      startDate: dateRange.value?.[0],
      endDate: dateRange.value?.[1]
    }
    const data = await meetingPageApi(params)
    rows.value = data.records || []
    total.value = data.total || 0
  } finally {
    loading.value = false
  }
}

function resetFilters () {
  Object.assign(filters, { keyword: '', roomId: null, status: '' })
  dateRange.value = []
  page.current = 1
  loadPage()
}

async function checkConflict () {
  conflicts.value = []
  if (!form.roomId || !form.timeRange || form.timeRange.length !== 2) return
  try {
    const list = await meetingConflictsApi({
      roomId: form.roomId,
      startTime: form.timeRange[0],
      endTime: form.timeRange[1],
      excludeMeetingId: dialog.mode === 'edit' ? dialog.targetId : undefined
    })
    conflicts.value = list || []
  } catch (e) {
    conflicts.value = []
  }
}

function openCreate () {
  Object.assign(form, emptyForm())
  dialog.targetId = null
  dialog.mode = 'create'
  conflicts.value = []
  dialog.visible = true
}

function openEdit (row) {
  Object.assign(form, {
    theme: row.theme,
    roomId: row.roomId,
    timeRange: [row.startTime, row.endTime],
    hostUserId: row.hostUserId,
    participantIds: row.participantIds || []
  })
  dialog.targetId = row.meetingId
  dialog.mode = 'edit'
  conflicts.value = []
  dialog.visible = true
}

async function submitForm () {
  if (!(await formRef.value?.validate().catch(() => false))) return
  if (conflicts.value.length) {
    ElMessage.error('该时间段存在冲突，请调整会议室或时间')
    return
  }
  dialog.loading = true
  try {
    const payload = {
      theme: form.theme,
      roomId: form.roomId,
      startTime: form.timeRange[0],
      endTime: form.timeRange[1],
      hostUserId: form.hostUserId,
      participantIds: form.participantIds
    }
    if (dialog.mode === 'create') {
      await meetingCreateApi(payload)
      ElMessage.success('预定成功')
    } else {
      await meetingUpdateApi(dialog.targetId, payload)
      ElMessage.success('保存成功')
    }
    dialog.visible = false
    await loadPage()
  } finally {
    dialog.loading = false
  }
}

async function remove (row) {
  try {
    await ElMessageBox.confirm(`确认取消会议「${row.theme}」吗？`, '提示', { type: 'warning' })
    await meetingCancelApi(row.meetingId)
    ElMessage.success('已取消')
    await loadPage()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '操作失败')
  }
}

function openMinutes (row, readonly = false) {
  minutesDialog.meetingId = row.meetingId
  minutesDialog.theme = row.theme
  minutesDialog.readonly = readonly || !!row.minutesContent
  minutesDialog.rawText = ''
  minutesDialog.content = row.minutesContent || ''
  minutesDialog.items = row.actionItems || []
  minutesDialog.visible = true
}

async function generateMinutes () {
  minutesDialog.loading = true
  try {
    const data = await meetingGenerateMinutesApi(minutesDialog.meetingId, { rawText: minutesDialog.rawText })
    minutesDialog.content = data.minutesContent || ''
    minutesDialog.items = data.actionItems || []
    ElMessage.success('纪要已生成')
    await loadPage()
  } catch (e) {
    ElMessage.error(e.message || 'AI 生成纪要失败')
  } finally {
    minutesDialog.loading = false
  }
}

onMounted(async () => {
  await Promise.all([loadRooms(), loadUsers()])
  await loadPage()
})
</script>

<style scoped>
.conflict-list {
  margin: 4px 0 0;
  padding-left: 18px;
}
.minutes-content {
  white-space: pre-wrap;
  word-break: break-word;
  margin: 0;
  max-height: 320px;
  overflow: auto;
  background: #f7f8fa;
  border-radius: 4px;
  padding: 12px;
  font-size: 13px;
  line-height: 1.7;
}
.action-items {
  margin: 0;
  padding-left: 18px;
  line-height: 1.9;
}
</style>
