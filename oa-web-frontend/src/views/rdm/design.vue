<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="query.projectId" placeholder="所属项目" clearable filterable style="width: 220px" @change="loadList">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-select v-model="query.designType" placeholder="设计类型" clearable style="width: 130px" @change="loadList">
        <el-option v-for="t in types" :key="t.code" :label="t.name" :value="t.code" />
      </el-select>
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 120px" @change="loadList">
        <el-option label="草稿" value="DRAFT" />
        <el-option label="评审中" value="REVIEWING" />
        <el-option label="已审批" value="APPROVED" />
        <el-option label="已驳回" value="REJECTED" />
        <el-option label="已作废" value="OBSOLETE" />
      </el-select>
      <el-input v-model="query.keyword" placeholder="编号 / 标题" clearable style="width: 190px" @keyup.enter="loadList" />
      <el-button type="primary" @click="loadList">搜索</el-button>
      <el-button @click="resetQuery">重置</el-button>
    </div>

    <div class="card">
      <div class="card-head">
        <div class="head-left">
          <h3 class="card-title">设计文档</h3>
          <span class="head-total">{{ total }} 份</span>
        </div>
        <div class="head-actions">
          <el-button type="primary" :icon="Plus" @click="openCreate">新建设计</el-button>
          <el-button circle :icon="Refresh" @click="loadList" />
        </div>
      </div>

      <el-table :data="rows" border stripe v-loading="loading">
        <el-table-column prop="design_code" label="编号" width="120" />
        <el-table-column prop="title" label="设计标题" min-width="220" show-overflow-tooltip />
        <el-table-column label="类型" width="90" align="center">
          <template #default="{ row }"><span class="ds-tag ds-tag-type">{{ row.designTypeName }}</span></template>
        </el-table-column>
        <el-table-column prop="project_name" label="所属项目" width="170" show-overflow-tooltip />
        <el-table-column prop="owner_name" label="设计负责人" width="100" />
        <el-table-column prop="version" label="版本" width="70" align="center" />
        <el-table-column label="覆盖需求" width="90" align="center">
          <template #default="{ row }">
            <span :class="row.req_count ? '' : 'ds-none'">{{ row.req_count || 0 }} 条</span>
          </template>
        </el-table-column>
        <el-table-column label="评审结论" width="120" align="center">
          <template #default="{ row }">
            <span class="ds-tag" :class="'ds-tag-' + row.reviewKey">{{ row.reviewText }}</span>
          </template>
        </el-table-column>
        <el-table-column label="文档状态" width="90" align="center">
          <template #default="{ row }">
            <span class="ds-tag" :class="'ds-tag-' + row.statusKey">{{ row.statusText }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="270" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">打开</el-button>
            <el-button v-if="row.canReview" link type="success" @click="openReview(row)">发起评审</el-button>
            <el-button v-if="row.canEdit" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="row.canObsolete" link type="warning" @click="obsoleteRow(row)">作废</el-button>
            <el-button v-if="row.canRemove" link type="danger" @click="removeRow(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="formVisible" :title="form.designId ? '编辑设计' : '新建设计'" width="560">
      <el-form :model="form" label-width="96px">
        <el-form-item label="所属项目" required>
          <el-select v-model="form.projectId" filterable :disabled="!!form.designId" style="width: 100%">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="设计标题" required>
          <el-input v-model="form.title" placeholder="如：协同办公平台架构设计" />
        </el-form-item>
        <el-form-item label="设计类型">
          <el-select v-model="form.designType" style="width: 100%">
            <el-option v-for="t in types" :key="t.code" :label="t.name" :value="t.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="设计负责人">
          <el-select v-model="form.ownerId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="附件">
          <el-upload :show-file-list="false" :http-request="uploadFile" accept="*/*">
            <el-button size="small">选择文件</el-button>
          </el-upload>
          <span v-if="form.fileName" class="ds-file">
            {{ form.fileName }}
            <el-button link type="danger" size="small" @click="clearFile">移除</el-button>
          </span>
          <span v-else class="ds-none">未选择（设计正文可直接写在系统里）</span>
        </el-form-item>
        <el-form-item v-if="form.designId" label="版本号">
          <el-input v-model="form.version" placeholder="如 V1.1，改版后旧版自动存为快照" style="width: 160px" />
        </el-form-item>
        <el-form-item label="说明"><el-input v-model="form.remark" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reviewVisible" title="发起设计评审" width="520">
      <el-form label-width="96px">
        <el-form-item label="评审人">
          <el-select v-model="reviewForm.reviewerIds" multiple filterable style="width: 100%" placeholder="可多选，留空表示不限">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
      </el-form>
      <div class="ds-tip">评审发起后，评审人登记的问题项必须全部闭环，评审才能结束并给出结论</div>
      <template #footer>
        <el-button @click="reviewVisible = false">取消</el-button>
        <el-button type="primary" @click="submitReview">发起</el-button>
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
  pmsProjectListApi,
  rdmDesignTypesApi, rdmDesignListApi, rdmDesignAddApi, rdmDesignUpdateApi,
  rdmDesignDeleteApi, rdmDesignObsoleteApi, rdmDesignStartReviewApi
} from '@/api/rdm'
import { userOptionsApi } from '@/api/system'
import { fileUploadApi } from '@/api/file'

const router = useRouter()

const rows = ref([])
const total = ref(0)
const loading = ref(false)
const projects = ref([])
const users = ref([])
const types = ref([])
const formVisible = ref(false)
const reviewVisible = ref(false)

const query = reactive({ projectId: null, designType: '', status: '', keyword: '' })
const form = reactive({
  designId: null, projectId: null, title: '', designType: 'ARCH',
  ownerId: null, fileId: null, fileName: '', version: 'V1.0', remark: ''
})
const reviewForm = reactive({ designId: null, reviewerIds: [] })

async function loadList () {
  loading.value = true
  try {
    const res = await rdmDesignListApi({ ...query })
    rows.value = res?.rows || []
    total.value = res?.total || 0
  } finally {
    loading.value = false
  }
}

function resetQuery () {
  query.projectId = null
  query.designType = ''
  query.status = ''
  query.keyword = ''
  loadList()
}

function openCreate () {
  form.designId = null
  form.projectId = query.projectId || null
  form.title = ''
  form.designType = 'ARCH'
  form.ownerId = null
  form.fileId = null
  form.fileName = ''
  form.version = 'V1.0'
  form.remark = ''
  formVisible.value = true
}

function openEdit (row) {
  form.designId = row.design_id
  form.projectId = row.project_id
  form.title = row.title
  form.designType = row.design_type
  form.ownerId = row.owner_id
  form.fileId = row.file_id
  form.fileName = row.file_name || ''
  form.version = row.version
  form.remark = row.remark || ''
  formVisible.value = true
}

async function submitForm () {
  if (!form.projectId) return ElMessage.warning('请选择所属项目')
  if (!form.title.trim()) return ElMessage.warning('请填写设计标题')
  const data = {
    projectId: form.projectId,
    title: form.title,
    designType: form.designType,
    ownerId: form.ownerId,
    fileId: form.fileId,
    version: form.version,
    remark: form.remark
  }
  if (form.designId) await rdmDesignUpdateApi(form.designId, data)
  else await rdmDesignAddApi(data)
  ElMessage.success('已保存')
  formVisible.value = false
  loadList()
}

async function uploadFile ({ file }) {
  const res = await fileUploadApi(file)
  const id = res?.file_id ?? res?.id ?? res?.data?.file_id ?? res?.data?.id
  if (!id) return ElMessage.error('上传失败：未返回文件ID')
  form.fileId = id
  form.fileName = file.name
}

function clearFile () {
  form.fileId = null
  form.fileName = ''
}

function openDetail (row) {
  router.push(`/rdm/design-detail?id=${row.design_id}`)
}

function openReview (row) {
  reviewForm.designId = row.design_id
  reviewForm.reviewerIds = []
  reviewVisible.value = true
}

async function submitReview () {
  await rdmDesignStartReviewApi(reviewForm.designId, { reviewerIds: reviewForm.reviewerIds.join(',') })
  ElMessage.success('评审已发起，请在设计详情里登记评审问题')
  reviewVisible.value = false
  loadList()
}

async function removeRow (row) {
  await ElMessageBox.confirm(`删除设计「${row.title}」？`, '删除设计', { type: 'warning' })
  await rdmDesignDeleteApi(row.design_id)
  ElMessage.success('已删除')
  loadList()
}

async function obsoleteRow (row) {
  const { value } = await ElMessageBox.prompt('作废原因（必填）：', '作废设计', {
    inputPattern: /\S+/,
    inputErrorMessage: '必须填写作废原因'
  })
  await rdmDesignObsoleteApi(row.design_id, { reason: value })
  ElMessage.success('已作废，门禁立即生效')
  loadList()
}

onMounted(async () => {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  users.value = await userOptionsApi().catch(() => []) || []
  types.value = await rdmDesignTypesApi().catch(() => []) || []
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

/* 状态标签一律小圆角方块，不用胶囊 */
.ds-tag { display: inline-block; padding: 1px 6px; border-radius: 4px; font-size: 11px; line-height: 16px; border: 1px solid transparent; white-space: nowrap; }
.ds-tag-pass { color: #67c23a; background: #f0f9eb; border-color: #b3e19d; }
.ds-tag-doing { color: #409eff; background: #ecf5ff; border-color: #b3d8ff; }
.ds-tag-warn { color: #e6a23c; background: #fdf6ec; border-color: #f5dab1; }
.ds-tag-block { color: #f56c6c; background: #fef0f0; border-color: #fbc4c4; }
.ds-tag-todo { color: #909399; background: #f4f4f5; border-color: #e9e9eb; }
.ds-tag-skip { color: #c0c4cc; background: #fafafa; border-color: #ebeef5; }
.ds-tag-type { color: #606266; background: #f4f4f5; border-color: #e9e9eb; }
.ds-none { color: #c0c4cc; font-size: 12px; }
.ds-file { margin-left: 10px; color: #606266; font-size: 12px; }
.ds-tip { color: #909399; font-size: 12px; padding: 0 0 0 96px; }
</style>
