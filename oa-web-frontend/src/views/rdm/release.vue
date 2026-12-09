<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="query.projectId" placeholder="所属项目" clearable filterable style="width: 240px" @change="loadList">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-button type="primary" @click="loadList">搜索</el-button>
      <el-button type="success" @click="openSync">从代码仓库同步 Tag</el-button>
      <el-button type="primary" :icon="Plus" @click="openCreate">登记发布</el-button>
      <el-button circle :icon="Refresh" @click="loadList" />
    </div>

    <div class="card">
      <div class="card-head"><h3 class="card-title">版本发布</h3></div>
      <el-table :data="pagedRows" border stripe v-loading="loading">
        <el-table-column prop="version_no" label="版本号" width="120">
          <template #default="{ row }"><el-tag effect="dark" type="primary">{{ row.version_no }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="title" label="发布标题" min-width="200" show-overflow-tooltip />
        <el-table-column prop="project_name" label="所属项目" width="170" show-overflow-tooltip />
        <el-table-column label="环境" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.env === 'PROD' ? 'danger' : (row.env === 'TEST' ? 'warning' : 'info')" effect="light">
              {{ row.env === 'PROD' ? '生产' : (row.env === 'TEST' ? '测试' : '开发') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="release_date" label="发布日期" width="120" />
        <el-table-column prop="publisher_name" label="发布人" width="90" />
        <el-table-column prop="content" label="发布说明" min-width="220" show-overflow-tooltip />
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-tooltip content="详情" placement="top"><el-button link type="primary" :icon="View" @click="openDetail(row)" /></el-tooltip>
            <el-tooltip v-if="row.status === 'PLANNING'" content="进入测试" placement="top"><el-button link type="warning" :icon="VideoPlay" @click="flow(row, 'TESTING')" /></el-tooltip>
            <el-tooltip v-if="['PLANNING','TESTING'].includes(row.status)" content="发布上线" placement="top"><el-button link type="success" :icon="Upload" @click="flow(row, 'RELEASED')" /></el-tooltip>
            <el-tooltip v-if="row.status === 'RELEASED'" content="回滚" placement="top"><el-button link type="danger" :icon="RefreshLeft" @click="flow(row, 'ROLLBACK')" /></el-tooltip>
            <el-tooltip content="编辑" placement="top"><el-button link type="primary" :icon="Edit" @click="openEdit(row)" /></el-tooltip>
            <el-tooltip content="删除" placement="top"><el-button link type="danger" :icon="Delete" @click="removeRow(row)" /></el-tooltip>
          </template>
        </el-table-column>
      </el-table>

      <!-- 分页：与考核台账同一套，改筛选条件都回到第一页 -->
      <div class="pager">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="rows.length"
          :page-sizes="[10, 20, 50, 100]"
          layout="total, sizes, prev, pager, next, jumper"
          background />
      </div>
    </div>

    <el-dialog v-model="dialog" :title="form.releaseId ? '编辑发布' : '登记发布'" width="620px">
      <el-form :model="form" label-width="100px">
        <el-form-item label="所属项目" required>
          <el-select v-model="form.projectId" filterable style="width: 100%">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="版本号" required><el-input v-model="form.versionNo" placeholder="如 v1.2.0" /></el-form-item>
        <el-form-item label="发布标题"><el-input v-model="form.title" /></el-form-item>
        <el-form-item label="发布环境">
          <el-radio-group v-model="form.env">
            <el-radio value="DEV">开发</el-radio><el-radio value="TEST">测试</el-radio><el-radio value="PROD">生产</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="发布日期"><el-date-picker v-model="form.releaseDate" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="发布人">
          <el-select v-model="form.publisherId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="发布说明"><el-input v-model="form.content" type="textarea" :rows="4" placeholder="本次发布的功能、修复与注意事项" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" @click="submit">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="syncDialog" title="从代码仓库同步发布" width="760px">
      <el-form label-width="100px">
        <el-form-item label="代码仓库" required>
          <el-select v-model="syncForm.repoId" filterable placeholder="选择已配置的仓库" style="width: 100%" @change="loadTags">
            <el-option v-for="r in repos" :key="r.repo_id" :label="`${r.repo_name}（${r.repo_key}）`" :value="r.repo_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="本次 Tag" required>
          <el-select v-model="syncForm.tag" filterable placeholder="选择要发布的 Tag" style="width: 60%" @change="preview">
            <el-option v-for="t in tags" :key="t.name" :label="t.name" :value="t.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="上个 Tag">
          <el-select v-model="syncForm.previousTag" filterable clearable placeholder="可选：变更清单从上个 Tag 之后开始" style="width: 60%" @change="preview">
            <el-option v-for="t in tags" :key="t.name" :label="t.name" :value="t.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="发布标题"><el-input v-model="syncForm.title" placeholder="默认「发布 + Tag 名」" /></el-form-item>
        <el-form-item label="发布环境">
          <el-radio-group v-model="syncForm.env">
            <el-radio value="DEV">开发</el-radio><el-radio value="TEST">测试</el-radio><el-radio value="PROD">生产</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>

      <div v-if="noteCommits.length" class="note-box">
        <div class="note-head">将自动生成变更清单（{{ noteCommits.length }} 个提交）</div>
        <div v-for="c in noteCommits" :key="c.sha" class="note-item">
          <el-tag size="small">{{ String(c.sha).slice(0, 7) }}</el-tag>
          <span class="note-author">{{ c.author }}</span>
          <span class="note-msg">{{ String(c.message).split('\n')[0] }}</span>
        </div>
      </div>
      <el-alert v-else-if="syncForm.tag" type="info" :closable="false" title="未取到提交（该 Tag 可能还没有提交或仓库不可达）" />

      <template #footer>
        <el-button @click="syncDialog = false">取消</el-button>
        <el-button type="success" :loading="syncing" :disabled="!syncForm.tag" @click="doSync">生成发布记录</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, View, VideoPlay, Upload, RefreshLeft, Edit, Delete } from '@element-plus/icons-vue'
import { rdmReleasesApi, rdmReleaseAddApi, rdmReleaseUpdateApi, rdmReleaseDeleteApi, pmsProjectListApi,
  rdmGitReposApi, rdmGitTagsApi, rdmReleaseNotePreview, rdmReleaseSyncApi } from '@/api/rdm'
import { userOptionsApi } from '@/api/system'

const router = useRouter()
const rows = ref([])
const projects = ref([])
const users = ref([])
const loading = ref(false)
const dialog = ref(false)
const query = reactive({ projectId: null })
const form = reactive({ releaseId: null, projectId: null, versionNo: '', title: '', env: 'PROD', releaseDate: '', publisherId: null, content: '' })

const page = ref(1)
const size = ref(10)
const pagedRows = computed(() => rows.value.slice((page.value - 1) * size.value, page.value * size.value))
watch([rows, size], () => {
  const maxPage = Math.max(1, Math.ceil(rows.value.length / size.value))
  if (page.value > maxPage) page.value = maxPage
})

const statusLabel = (v) => ({ PLANNING: '计划中', TESTING: '测试中', RELEASED: '已发布', ROLLBACK: '已回滚' }[v] || v)
const statusType = (v) => ({ PLANNING: 'info', TESTING: 'warning', RELEASED: 'success', ROLLBACK: 'danger' }[v] || 'info')

async function loadList() {
  loading.value = true
  try { rows.value = await rdmReleasesApi(query.projectId ? { projectId: query.projectId } : {}) || [] } finally { loading.value = false }
  page.value = 1
}
function openCreate() {
  Object.assign(form, { releaseId: null, projectId: query.projectId, versionNo: '', title: '', env: 'PROD', releaseDate: new Date().toISOString().slice(0, 10), publisherId: null, content: '' })
  dialog.value = true
}
function openDetail(row) { router.push(`/rdm/release-detail?id=${row.release_id}`) }
function openEdit(row) {
  Object.assign(form, {
    releaseId: row.release_id, projectId: row.project_id, versionNo: row.version_no, title: row.title || '',
    env: row.env, releaseDate: row.release_date, publisherId: row.publisher_id, content: row.content || ''
  })
  dialog.value = true
}
async function submit() {
  if (!form.projectId) return ElMessage.warning('请选择所属项目')
  if (!form.versionNo || !form.versionNo.trim()) return ElMessage.warning('请填写版本号')
  const payload = { ...form }
  if (form.releaseId) await rdmReleaseUpdateApi(form.releaseId, payload)
  else await rdmReleaseAddApi(payload)
  ElMessage.success('已保存')
  dialog.value = false
  loadList()
}
async function flow(row, status) {
  await rdmReleaseUpdateApi(row.release_id, { status })
  ElMessage.success(`已置为「${statusLabel(status)}」`)
  loadList()
}
async function removeRow(row) {
  await ElMessageBox.confirm(`确认删除版本 ${row.version_no}？`, '删除', { type: 'warning' })
  await rdmReleaseDeleteApi(row.release_id)
  ElMessage.success('已删除')
  loadList()
}

/* 从 Tag 同步发布 */
const syncDialog = ref(false)
const syncForm = reactive({ repoId: null, tag: '', previousTag: '', title: '', env: 'PROD' })
const repos = ref([])
const tags = ref([])
const noteCommits = ref([])
const syncing = ref(false)

async function openSync() {
  Object.assign(syncForm, { repoId: null, tag: '', previousTag: '', title: '', env: 'PROD' })
  tags.value = []
  noteCommits.value = []
  repos.value = await rdmGitReposApi().catch(() => []) || []
  syncDialog.value = true
}
async function loadTags() {
  tags.value = []
  syncForm.tag = ''
  syncForm.previousTag = ''
  noteCommits.value = []
  if (!syncForm.repoId) return
  tags.value = await rdmGitTagsApi(syncForm.repoId).catch(() => []) || []
}
async function preview() {
  noteCommits.value = []
  if (!syncForm.repoId || !syncForm.tag) return
  noteCommits.value = await rdmReleaseNotePreview({
    repoId: syncForm.repoId, tag: syncForm.tag,
    previousTag: syncForm.previousTag || undefined
  }).catch(() => []) || []
}
async function doSync() {
  syncing.value = true
  try {
    const res = await rdmReleaseSyncApi({ ...syncForm })
    ElMessage.success('已从 Tag 生成发布记录（含自动变更清单），可在列表中查看')
    syncDialog.value = false
    await loadList()
    return res
  } finally { syncing.value = false }
}

onMounted(async () => {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  users.value = await userOptionsApi().catch(() => []) || []
  loadList()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.pager { display: flex; justify-content: flex-end; padding: 12px 2px 2px; }
.rdm-toolbar { display: flex; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }
.card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 8px 12px 12px; }
.card-head { margin-bottom: 8px; }
.card-title { margin: 6px 0; font-size: 15px; font-weight: 600; color: #303133; }
.note-box { max-height: 260px; overflow: auto; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 6px; padding: 10px 12px; background: #fafafa; }
.note-head { font-size: 13px; color: #606266; margin-bottom: 8px; }
.note-item { display: flex; align-items: center; gap: 8px; padding: 3px 0; font-size: 13px; }
.note-author { color: #909399; width: 70px; flex-shrink: 0; }
.note-msg { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
</style>
