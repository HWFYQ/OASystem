<!--
  演示功能7 配套页：线上会议管理（管理员视角，台账只读 + 强制关停）
  接口：/api/system/meetings/live/admin/page、/api/system/meetings/{id}/live/end-now
  数据表：aoa_meeting（meeting_mode=ONLINE 的记录）、aoa_meeting_invite
-->
<template>
  <div class="page-container live-admin-page">
    <div class="page-header">
      <div>
        <h2>线上会议管理</h2>
        <p>治理视角：查看全部线上会议台账、录音与纪要；必要时强制结束会议。不参与开会、派发任务等业务操作。</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" circle title="刷新" @click="loadPage" />
      </div>
    </div>

    <div class="filter-panel card-box">
      <el-form :inline="true" :model="filters" @submit.prevent="loadPage">
        <el-form-item label="会议号/主题">
          <el-input v-model="filters.keyword" clearable placeholder="如 OA-2026 或 产品评审" @keyup.enter="loadPage" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="filters.status" clearable placeholder="全部">
            <el-option label="已预定" value="SCHEDULED" />
            <el-option label="进行中" value="ONGOING" />
            <el-option label="已结束" value="ENDED" />
            <el-option label="已取消" value="CANCELLED" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button @click="resetFilters">重置</el-button>
          <el-button type="primary" :icon="Search" @click="loadPage">搜索</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="table-panel card-box">
      <el-table v-loading="loading" :data="rows" border stripe>
        <el-table-column prop="meetingNo" label="会议号" width="180" />
        <el-table-column prop="theme" label="主题" min-width="180" show-overflow-tooltip />
        <el-table-column prop="hostName" label="主持人" width="110" />
        <el-table-column prop="startTime" label="开始时间" width="165" />
        <el-table-column prop="endTime" label="结束时间" width="165" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="归档" width="220">
          <template #default="{ row }">
            <el-tag v-if="row.hasRecord" size="small" type="success" effect="plain">录音</el-tag>
            <el-tag v-if="row.hasTranscript" size="small" type="info" effect="plain">转写</el-tag>
            <el-tag v-if="row.hasMinutes" size="small" type="warning" effect="plain">纪要</el-tag>
            <span v-if="!row.hasRecord && !row.hasTranscript && !row.hasMinutes" class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" :icon="View" @click="openDetail(row)">查看</el-button>
            <el-button
              v-if="canManage && row.status !== 'CANCELLED'" link type="danger" :icon="SwitchButton"
              @click="endNow(row)"
            >结束</el-button>
          </template>
        </el-table-column>
        <template #empty><el-empty description="暂无线上会议" /></template>
      </el-table>
      <div class="pagination">
        <el-pagination
          v-model:current-page="page.current" v-model:page-size="page.size"
          layout="total, sizes, prev, pager, next" :total="total"
          :page-sizes="[10,20,50]" @current-change="loadPage" @size-change="loadPage"
        />
      </div>
    </div>

    <!-- 只读详情：录音/转写/纪要 -->
    <el-dialog v-model="detail.visible" title="会议归档详情" width="720px" destroy-on-close>
      <div v-if="detail.row" class="detail-head">
        <span class="code">{{ detail.row.meetingNo }}</span>
        <strong>{{ detail.row.theme }}</strong>
        <span class="muted">主持：{{ detail.row.hostName || '—' }} · {{ detail.row.startTime }} - {{ detail.row.endTime }}</span>
      </div>
      <el-tabs v-if="detail.data" v-model="detail.tab">
        <el-tab-pane label="录音转写" name="transcript">
          <pre class="pre">{{ detail.data.transcriptText || '（暂无转写）' }}</pre>
        </el-tab-pane>
        <el-tab-pane label="AI 纪要" name="minutes">
          <pre class="pre">{{ detail.data.minutesContent || '（暂无纪要）' }}</pre>
        </el-tab-pane>
        <el-tab-pane label="行动项" name="items">
          <ul v-if="actionItems.length" class="items">
            <li v-for="(it, i) in actionItems" :key="i">{{ it.content }}</li>
          </ul>
          <p v-else class="muted">（暂无行动项）</p>
        </el-tab-pane>
        <el-tab-pane label="录音文件" name="files">
          <ul v-if="recordFiles.length" class="items">
            <li v-for="(f, i) in recordFiles" :key="i">{{ f.path || f.fileUrl || JSON.stringify(f) }}</li>
          </ul>
          <p v-else class="muted">（暂无录音文件）</p>
        </el-tab-pane>
      </el-tabs>
      <p v-else class="muted">加载中…</p>
      <template #footer><el-button @click="detail.visible = false">关闭</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Search, View, SwitchButton } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { meetingLiveAdminPageApi, meetingLiveEndNowApi, meetingDetailApi } from '@/api/system'

const userStore = useUserStore()
// 治理动作单独收口：看台账和强制关停是两个权限点
const canManage = computed(() => userStore.hasPermission('meeting:live:manage'))

const rows = ref([])
const total = ref(0)
const loading = ref(false)
const filters = reactive({ keyword: '', status: '' })
const page = reactive({ current: 1, size: 20 })
const detail = reactive({ visible: false, tab: 'transcript', row: null, data: null })

const actionItems = computed(() => {
  const raw = detail.data?.actionItems
  if (!raw) return []
  if (Array.isArray(raw)) return raw
  try { return JSON.parse(raw) } catch { return [] }
})
const recordFiles = computed(() => {
  const raw = detail.data?.recordFile
  if (!raw) return []
  if (Array.isArray(raw)) return raw
  try { return JSON.parse(raw) } catch { return [] }
})

const STATUS_TEXT = { SCHEDULED: '已预定', ONGOING: '进行中', ENDED: '已结束', CANCELLED: '已取消' }
const STATUS_TYPE = { SCHEDULED: 'info', ONGOING: 'success', ENDED: '', CANCELLED: 'danger' }
const statusText = s => STATUS_TEXT[s] || s || '—'
const statusType = s => STATUS_TYPE[s] || 'info'

async function loadPage () {
  loading.value = true
  try {
    const data = await meetingLiveAdminPageApi({ ...filters, current: page.current, size: page.size })
    rows.value = data.records || []
    total.value = data.total || 0
  } catch (e) {
    ElMessage.error(e?.message || '加载失败')
  } finally {
    loading.value = false
  }
}
function resetFilters () {
  Object.assign(filters, { keyword: '', status: '' })
  page.current = 1
  loadPage()
}

async function openDetail (row) {
  detail.row = row
  detail.data = null
  detail.tab = 'transcript'
  detail.visible = true
  try {
    detail.data = await meetingDetailApi(row.meetingId)
  } catch (e) {
    ElMessage.warning(e?.message || '详情加载失败')
  }
}

/** 强制结束：把结束时间提前到现在，各端「到点自动关会」立刻生效 */
async function endNow (row) {
  try {
    await ElMessageBox.confirm(
      `确认强制结束「${row.theme}」（${row.meetingNo}）吗？会中所有人会被立即移出。`,
      '强制结束会议', { type: 'warning' }
    )
    await meetingLiveEndNowApi(row.meetingId)
    ElMessage.success('已强制结束该会议')
    await loadPage()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e?.message || '操作失败')
  }
}

onMounted(loadPage)
</script>

<style scoped>
.live-admin-page { min-height: 100%; }
.page-header { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 14px; }
.page-header h2 { margin: 0; color: #26344a; font-size: 20px; }
.page-header p { margin: 6px 0 0; color: #8d99aa; font-size: 13px; max-width: 720px; }
.card-box { background: #fff; border: 1px solid #e8edf3; border-radius: 6px; box-shadow: 0 2px 8px rgba(30,50,80,.04); }
.filter-panel { padding: 15px 16px 2px; }
.filter-panel :deep(.el-input), .filter-panel :deep(.el-select) { width: 220px; }
.table-panel { margin-top: 12px; padding: 12px; }
.pagination { display: flex; justify-content: flex-end; padding-top: 12px; }
.muted { color: #98a3b3; }
.detail-head { display: flex; flex-direction: column; gap: 4px; margin-bottom: 10px; font-size: 13px; }
.detail-head .code { color: #2878f0; letter-spacing: .5px; }
.pre { white-space: pre-wrap; word-break: break-word; margin: 0; max-height: 46vh; overflow: auto; font-size: 13px; line-height: 1.7; }
.items { margin: 0; padding-left: 18px; font-size: 13px; line-height: 1.9; }
</style>
