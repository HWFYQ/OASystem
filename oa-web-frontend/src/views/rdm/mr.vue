<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="query.projectId" placeholder="所属项目" clearable filterable style="width: 220px" @change="loadList">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 120px" @change="loadList">
        <el-option label="待合并" value="OPEN" />
        <el-option label="已合并" value="MERGED" />
        <el-option label="已关闭" value="CLOSED" />
      </el-select>
      <el-input v-model="query.keyword" placeholder="编号 / 标题 / 分支" clearable style="width: 190px" @keyup.enter="loadList" />
      <el-button type="primary" @click="loadList">搜索</el-button>
      <el-button @click="resetQuery">重置</el-button>
    </div>

    <div class="card">
      <div class="card-head">
        <div class="head-left">
          <h3 class="card-title">合并请求</h3>
          <span class="head-total">{{ total }} 个</span>
        </div>
        <div class="head-actions">
          <el-button type="primary" :icon="Plus" @click="openCreate">登记 MR</el-button>
          <el-button circle :icon="Refresh" @click="loadList" />
        </div>
      </div>

      <el-table :data="rows" border stripe v-loading="loading">
        <el-table-column prop="mr_no" label="编号" width="110" />
        <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip />
        <el-table-column label="分支" min-width="180">
          <template #default="{ row }">
            <span class="mr-branch">{{ row.source_branch }}</span>
            <span class="mr-arrow">→</span>
            <span class="mr-branch">{{ row.target_branch }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="repo_name" label="仓库" width="140" show-overflow-tooltip />
        <el-table-column label="改动" width="130" align="center">
          <template #default="{ row }">
            <span class="mr-add">+{{ row.additions }}</span>
            <span class="mr-del">-{{ row.deletions }}</span>
            <span class="mr-files">{{ row.files_changed }} 文件</span>
          </template>
        </el-table-column>
        <el-table-column label="评审结论" width="110" align="center">
          <template #default="{ row }">
            <span class="ds-tag" :class="'ds-tag-' + row.reviewKey">{{ row.reviewText }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <span class="ds-tag" :class="'ds-tag-' + row.statusKey">{{ row.statusText }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">打开</el-button>
            <el-button v-if="row.canReview" link type="success" @click="doReview(row)">发起评审</el-button>
            <el-button v-if="row.canMerge" link type="success" @click="doMerge(row)">合并</el-button>
            <el-button v-if="row.canClose" link type="warning" @click="doClose(row)">关闭</el-button>
            <el-button v-if="row.canRemove" link type="danger" @click="removeRow(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="formVisible" :title="form.mrId ? '编辑 MR' : '登记 MR'" width="560">
      <el-form :model="form" label-width="96px">
        <el-form-item label="所属项目" required>
          <el-select v-model="form.projectId" filterable :disabled="!!form.mrId" style="width: 100%" @change="onProjectChange">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="标题" required>
          <el-input v-model="form.title" placeholder="如：新增导出功能" />
        </el-form-item>
        <el-form-item label="仓库">
          <el-select v-model="form.repoId" clearable style="width: 100%">
            <el-option v-for="r in repos" :key="r.repo_id" :label="r.repo_name" :value="r.repo_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="源 → 目标">
          <el-input v-model="form.sourceBranch" placeholder="feature/xxx" style="width: 47%" />
          <span class="mr-arrow-form">→</span>
          <el-input v-model="form.targetBranch" placeholder="master" style="width: 47%" />
        </el-form-item>
        <el-form-item label="提交人">
          <el-select v-model="form.authorId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="评审人">
          <el-select v-model="form.reviewerIds" multiple filterable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="改动量">
          <el-input-number v-model="form.commitCount" :min="0" controls-position="right" style="width: 100px" />
          <el-input-number v-model="form.filesChanged" :min="0" controls-position="right" style="width: 100px; margin-left: 6px" />
          <el-input-number v-model="form.additions" :min="0" controls-position="right" style="width: 100px; margin-left: 6px" />
          <el-input-number v-model="form.deletions" :min="0" controls-position="right" style="width: 100px; margin-left: 6px" />
        </el-form-item>
        <el-form-item label="说明"><el-input v-model="form.description" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  pmsProjectListApi, rdmGitReposApi,
  rdmMrListApi, rdmMrAddApi, rdmMrUpdateApi, rdmMrDeleteApi,
  rdmMrStartReviewApi, rdmMrMergeApi, rdmMrCloseApi
} from '@/api/rdm'
import { userOptionsApi } from '@/api/system'

const router = useRouter()

const rows = ref([])
const total = ref(0)
const loading = ref(false)
const projects = ref([])
const users = ref([])
const repos = ref([])
const formVisible = ref(false)

const query = reactive({ projectId: null, status: '', keyword: '' })
const form = reactive({
  mrId: null, projectId: null, title: '', repoId: null,
  sourceBranch: '', targetBranch: 'master', authorId: null, reviewerIds: [],
  commitCount: 0, filesChanged: 0, additions: 0, deletions: 0, description: ''
})

async function loadList () {
  loading.value = true
  try {
    const res = await rdmMrListApi({ ...query })
    rows.value = res?.rows || []
    total.value = res?.total || 0
  } finally {
    loading.value = false
  }
}

function resetQuery () {
  query.projectId = null
  query.status = ''
  query.keyword = ''
  loadList()
}

async function onProjectChange (pid) {
  repos.value = pid ? (await rdmGitReposApi(pid).catch(() => []) || []) : []
  form.repoId = null
}

function openCreate () {
  form.mrId = null
  form.projectId = query.projectId || null
  form.title = ''
  form.repoId = null
  form.sourceBranch = ''
  form.targetBranch = 'master'
  form.authorId = null
  form.reviewerIds = []
  form.commitCount = 0
  form.filesChanged = 0
  form.additions = 0
  form.deletions = 0
  form.description = ''
  if (form.projectId) onProjectChange(form.projectId)
  formVisible.value = true
}

function openEdit (row) {
  form.mrId = row.mr_id
  form.projectId = row.project_id
  form.title = row.title
  form.repoId = row.repo_id
  form.sourceBranch = row.source_branch
  form.targetBranch = row.target_branch
  form.authorId = row.author_id
  form.reviewerIds = row.reviewer_ids ? String(row.reviewer_ids).split(',').map(Number).filter(Boolean) : []
  form.commitCount = row.commit_count || 0
  form.filesChanged = row.files_changed || 0
  form.additions = row.additions || 0
  form.deletions = row.deletions || 0
  form.description = row.description || ''
  if (form.projectId) onProjectChange(form.projectId)
  formVisible.value = true
}

async function submitForm () {
  if (!form.projectId) return ElMessage.warning('请选择所属项目')
  if (!form.title.trim()) return ElMessage.warning('请填写 MR 标题')
  if (!form.sourceBranch.trim()) return ElMessage.warning('请填写源分支')
  const data = {
    projectId: form.projectId, title: form.title, repoId: form.repoId,
    sourceBranch: form.sourceBranch, targetBranch: form.targetBranch || 'master',
    authorId: form.authorId, reviewerIds: form.reviewerIds.join(','),
    commitCount: form.commitCount, filesChanged: form.filesChanged,
    additions: form.additions, deletions: form.deletions, description: form.description
  }
  if (form.mrId) await rdmMrUpdateApi(form.mrId, data)
  else await rdmMrAddApi(data)
  ElMessage.success('已保存')
  formVisible.value = false
  loadList()
}

function openDetail (row) { router.push(`/rdm/mr-detail?id=${row.mr_id}`) }

async function doReview (row) {
  await rdmMrStartReviewApi(row.mr_id, {})
  ElMessage.success('代码评审已发起，请在 MR 详情里登记评审问题')
  loadList()
}

async function doMerge (row) {
  await ElMessageBox.confirm(`确认合并「${row.title}」？合并后不能再修改。`, '合并 MR', { type: 'warning' })
  await rdmMrMergeApi(row.mr_id)
  ElMessage.success('已合并')
  loadList()
}

async function doClose (row) {
  const { value } = await ElMessageBox.prompt('关闭原因（必填）：', '关闭 MR', {
    inputPattern: /\S+/, inputErrorMessage: '必须填写关闭原因'
  })
  await rdmMrCloseApi(row.mr_id, { reason: value })
  ElMessage.success('已关闭')
  loadList()
}

async function removeRow (row) {
  await ElMessageBox.confirm(`删除 MR「${row.title}」？`, '删除 MR', { type: 'warning' })
  await rdmMrDeleteApi(row.mr_id)
  ElMessage.success('已删除')
  loadList()
}

onMounted(async () => {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  users.value = await userOptionsApi().catch(() => []) || []
  loadList()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.rdm-toolbar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }
.card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 12px 14px 14px; }
.card-head { display: flex; align-items: center; margin-bottom: 10px; flex-wrap: wrap; }
.head-left { display: flex; align-items: baseline; gap: 8px; }
.head-actions { margin-left: auto; display: flex; gap: 6px; }
.card-title { margin: 0; font-size: 15px; font-weight: 600; color: #303133; }
.head-total { color: #909399; font-size: 12px; }

.mr-branch { font-family: Consolas, Monaco, monospace; font-size: 12px; color: #303133; }
.mr-arrow { color: #c0c4cc; margin: 0 6px; }
.mr-arrow-form { color: #c0c4cc; margin: 0 6px; }
.mr-add { color: #67c23a; font-size: 12px; }
.mr-del { color: #f56c6c; font-size: 12px; margin-left: 6px; }
.mr-files { color: #909399; font-size: 12px; margin-left: 6px; }

.ds-tag { display: inline-block; padding: 1px 6px; border-radius: 4px; font-size: 11px; line-height: 16px; border: 1px solid transparent; white-space: nowrap; }
.ds-tag-pass { color: #67c23a; background: #f0f9eb; border-color: #b3e19d; }
.ds-tag-doing { color: #409eff; background: #ecf5ff; border-color: #b3d8ff; }
.ds-tag-warn { color: #e6a23c; background: #fdf6ec; border-color: #f5dab1; }
.ds-tag-block { color: #f56c6c; background: #fef0f0; border-color: #fbc4c4; }
.ds-tag-todo { color: #909399; background: #f4f4f5; border-color: #e9e9eb; }
.ds-tag-skip { color: #c0c4cc; background: #fafafa; border-color: #ebeef5; }
</style>
