<template>
  <div class="dl-page">
    <div class="dl-head">
      <span class="dl-title">交付物审批</span>
      <el-radio-group v-model="tab" size="small" @change="load">
        <el-radio-button value="mine">我的交付物</el-radio-button>
        <el-radio-button v-if="canApprove" value="pending">待我审批</el-radio-button>
        <!-- 待办批完就消失是正常的，但得留个地方回看批过什么 -->
        <el-radio-button v-if="canApprove" value="reviewed">我审批的</el-radio-button>
      </el-radio-group>
      <el-button circle :icon="Refresh" @click="load" />
    </div>

    <el-table :data="pagedRows" v-loading="loading" border stripe size="small">
      <el-table-column prop="project_name" label="项目" min-width="140" show-overflow-tooltip />
      <el-table-column prop="stage_name" label="阶段" width="110" />
      <!-- 从任务交上来的要能看出是哪个任务，否则审批人不知道这份东西对应哪块活 -->
      <el-table-column label="来源任务" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-if="row.task_name">{{ row.task_name }}</span>
          <span v-else style="color:#c0c4cc">直接登记</span>
        </template>
      </el-table-column>
      <el-table-column label="产出物" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <!-- 名称就是入口：只显示文字等于什么都看不了，点开才能看到提交说明和附件 -->
          <el-link type="primary" :underline="false" @click="openDetail(row)">{{ row.name }}</el-link>
        </template>
      </el-table-column>
      <el-table-column prop="deliverable_type" label="类型" width="100" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="statusType(row.status)">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="版本" width="64" align="center">
        <template #default="{ row }">V{{ row.version || 1 }}</template>
      </el-table-column>
      <el-table-column :label="tab === 'mine' ? '审批人' : '提交人'" width="100">
        <template #default="{ row }">
          {{ tab === 'mine' ? (row.approve_name || '—') : (row.submit_name || '—') }}
        </template>
      </el-table-column>
      <el-table-column label="审批意见" min-width="160" show-overflow-tooltip>
        <template #default="{ row }">
          <span v-if="row.approve_remark" class="dl-advice">{{ row.approve_remark }}</span>
          <span v-else class="dl-mute">—</span>
        </template>
      </el-table-column>
      <!-- 操作列改用图标：一行最多四个动作，文字按钮会把列撑满还挤到换行 -->
      <el-table-column label="操作" :width="tab === 'pending' ? 148 : 104" fixed="right">
        <template #default="{ row }">
          <el-tooltip v-if="canSubmit(row)" content="提交（打回后可重传，版本递增）" placement="top">
            <el-button link type="primary" :icon="Upload" @click="submitOne(row)" />
          </el-tooltip>
          <template v-if="tab === 'pending'">
            <el-tooltip content="通过" placement="top">
              <el-button link type="success" :icon="CircleCheck" @click="approveOne(row, true)" />
            </el-tooltip>
            <el-tooltip content="打回（需填写原因）" placement="top">
              <el-button link type="danger" :icon="CircleClose" @click="approveOne(row, false)" />
            </el-tooltip>
          </template>
          <el-tooltip content="版本留档" placement="top">
            <el-button link :icon="Clock" @click="openVersions(row)" />
          </el-tooltip>
          <el-tooltip v-if="row.file_ids" content="附件" placement="top">
            <el-button link :icon="Paperclip" @click="openFiles(row)" />
          </el-tooltip>
        </template>
      </el-table-column>
      <template #empty><el-empty description="没有记录" /></template>
    </el-table>

    <!-- 分页：与考核台账同一套，切页签或刷新都回到第一页 -->
    <div class="pager">
      <el-pagination
        v-model:current-page="page"
        v-model:page-size="size"
        :total="rows.length"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next, jumper"
        background />
    </div>

    <!-- 版本留档：重传后能对比"这一版改了什么" -->
    <el-drawer v-model="verDrawer" size="560px">
      <template #header><b>{{ curRow?.name || '版本留档' }}</b></template>
      <el-timeline v-if="versions.length">
        <el-timeline-item v-for="v in versions" :key="v.version_id" :type="verType(v.status)">
          <div class="ver-head">
            <b>V{{ v.version }}</b>
            <el-tag size="small" effect="plain">{{ statusLabel(v.status) }}</el-tag>
            <span class="ver-time">{{ String(v.submit_at || '').slice(0, 16) }}</span>
          </div>
          <div class="ver-meta">
            {{ v.submit_name || '—' }} 提交
            <span v-if="v.approve_name"> · {{ v.approve_name }} 审批</span>
          </div>
          <div v-if="v.remark" class="ver-remark">提交说明：{{ v.remark }}</div>
          <div v-if="v.approve_remark" class="ver-remark is-reject">审批意见：{{ v.approve_remark }}</div>
        </el-timeline-item>
      </el-timeline>
      <el-empty v-else description="还没有版本记录" />
    </el-drawer>

    <!-- 产出物详情：名称点开后的落地页，提交说明与附件都在这里 -->
    <el-drawer v-model="detailDrawer" size="520px" :title="detailRow?.name || '产出物详情'">
      <el-descriptions :column="1" border size="small">
        <el-descriptions-item label="项目">{{ detailRow?.project_name || '—' }}</el-descriptions-item>
        <el-descriptions-item label="阶段">{{ detailRow?.stage_name || '—' }}</el-descriptions-item>
        <el-descriptions-item label="类型">{{ detailRow?.deliverable_type || '—' }}</el-descriptions-item>
        <el-descriptions-item label="版本">V{{ detailRow?.version || 1 }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag size="small" :type="statusType(detailRow?.status)">{{ statusLabel(detailRow?.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="提交说明">{{ detailRow?.remark || '—' }}</el-descriptions-item>
        <el-descriptions-item label="审批意见">{{ detailRow?.approve_remark || '—' }}</el-descriptions-item>
      </el-descriptions>

      <div class="dl-sec">
        <span>附件</span>
        <!-- 打回重传时换不了文件，等于把同一份东西原样再交一遍 -->
        <el-upload v-if="canEditFiles" :show-file-list="false" :http-request="uploadDeliverableFile">
          <el-button size="small" type="primary" :icon="Upload">上传 / 替换</el-button>
        </el-upload>
      </div>
      <el-alert v-if="!canEditFiles && filesLockedReason" type="info" :closable="false" show-icon
                :title="filesLockedReason" class="dl-tip" />
      <div v-if="detailFiles.length">
        <div v-for="f in detailFiles" :key="f.id" class="dl-file">
          <el-link type="primary" :underline="false" @click="previewFile(f.id)">
            {{ f.name || ('文件 #' + f.id) }}
          </el-link>
          <el-button v-if="canEditFiles" link type="danger" :icon="Delete"
                     @click="removeDeliverableFile(f)" />
        </div>
      </div>
      <el-empty v-else description="这条产出物没有上传附件" :image-size="60" />
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Upload, Delete, CircleCheck, CircleClose, Clock, Paperclip } from '@element-plus/icons-vue'
import {
  rdmDeliverableMineApi, rdmDeliverablePendingApi, rdmDeliverableReviewedApi,
  rdmDeliverableVersionsApi, rdmDeliverableSubmitApi, rdmDeliverableApproveApi,
  rdmDeliverableAddFileApi, rdmDeliverableRemoveFileApi
} from '@/api/rdm'
import { filePreviewUrl, fileUploadApi } from '@/api/file'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()
/** 审批权只给项目经理/总监；没有的人连"待我审批"这个页签都不出现 */
const canApprove = computed(() => userStore.hasPermission('rdm:deliverable:approve'))

const tab = ref('mine')
const rows = ref([])
const loading = ref(false)

const verDrawer = ref(false)
const curRow = ref(null)
const versions = ref([])

/* 详情抽屉：点产出物名称打开的落地页 */
const detailDrawer = ref(false)
const detailRow = ref(null)
const detailFiles = ref([])

/** 只有自己名下、且还没进审批的产出物能换附件（后端还会再校验一遍） */
const canEditFiles = computed(() => {
  const r = detailRow.value
  if (!r || tab.value !== 'mine') return false
  return r.status === 'DRAFT' || r.status === 'REJECTED'
})

/** 不能换的时候讲清楚原因，按钮凭空消失会被当成 bug */
const filesLockedReason = computed(() => {
  const r = detailRow.value
  if (!r) return ''
  if (r.status === 'APPROVING' || r.status === 'APPROVED') {
    return '审批中或已归档的产出物不能更换附件，审批人看的就是这一份'
  }
  return tab.value !== 'mine' ? '只有产出物的负责人或提交人能更换附件' : ''
})

const STATUS = { DRAFT: '草稿', APPROVING: '审批中', APPROVED: '已通过', REJECTED: '已打回' }
function statusLabel (s) { return STATUS[s] || s || '—' }
function statusType (s) {
  if (s === 'APPROVED') return 'success'
  if (s === 'REJECTED') return 'danger'
  if (s === 'APPROVING') return 'warning'
  return 'info'
}
function verType (s) {
  if (s === 'APPROVED') return 'success'
  if (s === 'REJECTED') return 'danger'
  return 'primary'
}

/** 三个页签各对应一个查询，以后加页签只需在这里补一行 */
const LOADERS = {
  mine: rdmDeliverableMineApi,
  pending: rdmDeliverablePendingApi,
  reviewed: rdmDeliverableReviewedApi
}

const page = ref(1)
const size = ref(10)
const pagedRows = computed(() => rows.value.slice((page.value - 1) * size.value, page.value * size.value))
watch([rows, size], () => {
  const maxPage = Math.max(1, Math.ceil(rows.value.length / size.value))
  if (page.value > maxPage) page.value = maxPage
})

async function load () {
  loading.value = true
  try {
    rows.value = (await (LOADERS[tab.value] || rdmDeliverableMineApi)().catch(() => [])) || []
  } finally {
    loading.value = false
  }
  page.value = 1
}

function canSubmit (row) {
  return tab.value === 'mine' && (row.status === 'DRAFT' || row.status === 'REJECTED')
}

async function submitOne (row) {
  try {
    const res = await rdmDeliverableSubmitApi(row.deliverable_id)
    ElMessage.success(`已提交送审（V${res?.version ?? '?'}）`)
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '提交失败')
  }
}

async function approveOne (row, pass) {
  let advice = ''
  if (!pass) {
    try {
      const { value } = await ElMessageBox.prompt('请填写打回原因，会一并通知提交人', '打回产出物', {
        inputType: 'textarea',
        inputPlaceholder: '例如：测试报告缺少边界用例的执行结果',
        inputValidator: v => (String(v || '').trim() ? true : '请填写打回原因')
      })
      advice = String(value || '').trim()
    } catch { return }
  }
  try {
    await rdmDeliverableApproveApi(row.deliverable_id, { result: pass ? 'pass' : 'reject', advice })
    ElMessage.success(pass ? '已通过' : '已打回')
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '审批失败')
  }
}

async function openVersions (row) {
  curRow.value = row
  versions.value = (await rdmDeliverableVersionsApi(row.deliverable_id).catch(() => [])) || []
  verDrawer.value = true
}

/** file_ids 可能是 JSON 数组也可能是逗号分隔，统一成 ID 列表 */
function parseFileIds (raw) {
  let ids = raw
  try { if (typeof ids === 'string' && ids.trim().startsWith('[')) ids = JSON.parse(ids) } catch { /* 保持原样 */ }
  const list = Array.isArray(ids) ? ids : String(ids || '').split(',')
  return list.map(x => Number(x)).filter(n => n > 0)
}

function previewFile (fileId) {
  window.open(filePreviewUrl(fileId), '_blank')
}

/** 后端返回的是 JSON 字符串数组，顺序与 file_ids 一致 */
function parseFileNames (raw) {
  if (!raw) return []
  try {
    const v = JSON.parse(raw)
    return Array.isArray(v) ? v : []
  } catch { return [] }
}

/** 点名称看详情：提交说明、附件都在这儿，比只看一个标题有用 */
function openDetail (row) {
  detailRow.value = row
  const ids = parseFileIds(row.file_ids)
  const names = parseFileNames(row.file_names)
  detailFiles.value = ids.map((id, i) => ({ id, name: names[i] || '' }))
  detailDrawer.value = true
}

/* 先传文件中心拿 ID、再挂到产出物上，和任务附件的做法保持一致 */
async function uploadDeliverableFile (opt) {
  const row = detailRow.value
  if (!row) return
  try {
    const res = await fileUploadApi(opt.file)
    if (!res?.fileId) {
      ElMessage.error('上传失败：没拿到文件 ID')
      return
    }
    await rdmDeliverableAddFileApi(row.deliverable_id, res.fileId)
    detailFiles.value = detailFiles.value.concat([{ id: res.fileId, name: res.fileName || '' }])
    ElMessage.success('附件已上传')
    load()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '上传失败')
  }
}

async function removeDeliverableFile (f) {
  const row = detailRow.value
  if (!row) return
  try {
    await rdmDeliverableRemoveFileApi(row.deliverable_id, f.id)
    detailFiles.value = detailFiles.value.filter(x => x.id !== f.id)
    ElMessage.success('已移除附件（文件中心的文件保留）')
    load()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '移除失败')
  }
}

function openFiles (row) {
  const list = parseFileIds(row.file_ids)
  if (list.length) previewFile(list[0])
  else ElMessage.warning('该产出物没有可预览的文件')
}

onMounted(() => {
  if (!canApprove.value) tab.value = 'mine'
  load()
})
</script>

<style scoped>
.dl-page { display: flex; flex-direction: column; gap: 10px; padding: 16px 0; height: 100%; }
.pager { display: flex; justify-content: flex-end; padding: 12px 2px 2px; }
.dl-head { display: flex; align-items: center; gap: 12px; }
.dl-title { font-size: 16px; font-weight: 600; color: var(--oa-text, #303133); }
.dl-advice { font-size: 12px; color: var(--el-color-danger); }
.dl-mute { color: var(--oa-muted, #909399); }
.dl-sec { display: flex; align-items: center; justify-content: space-between; margin: 18px 0 8px; font-size: 13px; font-weight: 600; color: var(--oa-text, #303133); }
.dl-file { display: flex; align-items: center; justify-content: space-between; padding: 5px 0; }
.dl-tip { margin-bottom: 10px; }
.ver-head { display: flex; align-items: center; gap: 8px; }
.ver-time { font-size: 12px; color: var(--oa-muted, #909399); }
.ver-meta { margin-top: 2px; font-size: 12px; color: var(--oa-muted, #909399); }
.ver-remark { margin-top: 4px; font-size: 13px; color: var(--oa-text, #303133); line-height: 1.5; }
.ver-remark.is-reject { color: var(--el-color-danger); }
</style>
