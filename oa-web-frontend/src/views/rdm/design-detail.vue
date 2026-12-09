<template>
  <div class="rdm-page">
    <div class="detail-head">
      <el-button link :icon="ArrowLeft" @click="goBack">返回</el-button>
      <span class="detail-title">{{ d.title || '-' }}</span>
      <span class="ds-tag ds-tag-type">{{ d.designTypeName }}</span>
      <span class="ds-tag" :class="'ds-tag-' + d.statusKey">{{ d.statusText }}</span>
      <span v-if="d.review && d.review.conclusionText" class="ds-tag" :class="'ds-tag-' + d.review.conclusionKey">
        评审{{ d.review.conclusionText }}
      </span>
      <div class="detail-actions">
        <el-button v-if="d.canReview" size="small" type="primary" @click="doStartReview">发起评审</el-button>
        <el-button size="small" circle :icon="Refresh" @click="load" />
      </div>
    </div>

    <el-descriptions :column="4" border class="detail-card">
      <el-descriptions-item label="设计编号">{{ d.design_code || '-' }}</el-descriptions-item>
      <el-descriptions-item label="当前版本">{{ d.version || '-' }}</el-descriptions-item>
      <el-descriptions-item label="所属项目">{{ d.project_name || '-' }}</el-descriptions-item>
      <el-descriptions-item label="设计负责人">{{ d.owner_name || '-' }}</el-descriptions-item>
    </el-descriptions>

    <el-tabs v-model="tab" class="detail-tabs">
      <el-tab-pane label="设计正文" name="content">
        <div class="file-bar">
          <el-upload :show-file-list="false" :http-request="uploadFile" accept="*/*">
            <el-button size="small">上传正文附件</el-button>
          </el-upload>
          <span v-if="d.file_id" class="ds-file">
            <el-button link type="primary" @click="previewFile(d.file_id)">查看附件</el-button>
          </span>
          <span v-else class="ds-none">未上传附件（正文可直接写在下面）</span>
        </div>
        <div v-if="!editContent" class="mt8">
          <!-- eslint-disable-next-line vue/no-v-html -->
          <div v-if="d.content" class="rich-text" v-html="d.content"></div>
          <div v-else class="ds-none">尚未填写设计正文</div>
          <el-button v-if="d.canEdit" size="small" type="primary" class="mt8" @click="startEditContent">编辑正文</el-button>
        </div>
        <div v-else>
          <rich-text v-model="draft" placeholder="设计内容：架构选型、模块划分、接口约定、数据模型等" />
          <div class="mt8">
            <el-button type="primary" size="small" @click="saveContent">保存</el-button>
            <el-button size="small" @click="editContent = false">取消</el-button>
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane :label="`关联需求 (${requirements.length})`" name="req">
        <div class="exec-bar">
          <span class="ds-tip">设计必须覆盖需求，未被任何设计覆盖的需求会卡住设计阶段门禁</span>
          <el-button size="small" type="primary" @click="openLink">关联需求</el-button>
        </div>
        <el-table :data="requirements" border size="small">
          <el-table-column prop="req_code" label="需求编号" width="150" />
          <el-table-column prop="title" label="需求标题" min-width="220" show-overflow-tooltip />
          <el-table-column prop="status" label="需求状态" width="110" />
          <el-table-column label="操作" width="90" fixed="right">
            <template #default="{ row }">
              <el-button link type="danger" @click="unlinkReq(row)">取消关联</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div v-if="!requirements.length" class="ds-empty">尚未关联需求</div>
      </el-tab-pane>

      <el-tab-pane :label="`评审 (${items.length})`" name="review">
        <div v-if="!curReview.review_id" class="ds-empty">该设计尚未发起评审</div>
        <template v-else>
          <div class="rv-head">
            <span class="rv-title">第 {{ curReview.round }} 轮评审</span>
            <span class="ds-tag" :class="curReview.status === 'OPEN' ? 'ds-tag-doing' : 'ds-tag-' + curReview.conclusionKey">
              {{ curReview.status === 'OPEN' ? '评审中' : '已结束 · ' + curReview.conclusionText }}
            </span>
            <span class="rv-reviewers">评审人：{{ curReview.reviewer_names || '不限' }}</span>
            <div class="rv-actions">
              <el-select v-if="reviewList.length > 1" v-model="curReviewId" size="small" style="width: 120px" @change="loadReview">
                <el-option v-for="r in reviewList" :key="r.review_id" :label="'第 ' + r.round + ' 轮'" :value="r.review_id" />
              </el-select>
              <el-button v-if="curReview.canAddItem" size="small" type="primary" @click="itemVisible = true">提出问题</el-button>
              <el-button v-if="curReview.canAddItem" size="small" type="success" :disabled="!curReview.canConclude" @click="doConclude">
                结束评审
              </el-button>
            </div>
          </div>

          <div class="rv-stats">
            <span class="rv-stat"><b>{{ curReview.stats?.BLOCKER || 0 }}</b> 阻塞</span>
            <span class="rv-stat"><b>{{ curReview.stats?.MAJOR || 0 }}</b> 重要</span>
            <span class="rv-stat"><b>{{ curReview.stats?.MINOR || 0 }}</b> 一般</span>
            <span class="rv-stat"><b>{{ curReview.stats?.SUGGEST || 0 }}</b> 建议</span>
            <span class="rv-block" v-if="curReview.stats?.openBlocker">
              还有 {{ curReview.stats.openBlocker }} 项阻塞问题未闭环，不能结束评审
            </span>
            <span class="rv-ok" v-else-if="curReview.status === 'OPEN'">阻塞项已清零，可以结束评审</span>
          </div>

          <el-table :data="items" border size="small">
            <el-table-column label="严重程度" width="90" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.severityKey">{{ row.severityText }}</span></template>
            </el-table-column>
            <el-table-column prop="content" label="问题内容" min-width="220" show-overflow-tooltip />
            <el-table-column prop="raise_name" label="提出人" width="90" />
            <el-table-column prop="handler_name" label="处理人" width="90" />
            <el-table-column prop="due_date" label="要求日期" width="110" />
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.statusKey">{{ row.statusText }}</span></template>
            </el-table-column>
            <el-table-column prop="handle_note" label="处理说明" min-width="160" show-overflow-tooltip />
            <el-table-column label="操作" width="210" fixed="right">
              <template #default="{ row }">
                <el-button v-if="row.canResolve" link type="primary" @click="doResolve(row)">已处理</el-button>
                <el-button v-if="row.canClose" link type="success" @click="doClose(row)">关闭</el-button>
                <el-button v-if="row.canWave" link type="warning" @click="doWave(row)">豁免</el-button>
                <el-button link type="danger" @click="doRemoveItem(row)">撤回</el-button>
              </template>
            </el-table-column>
          </el-table>

          <div class="rv-logs">
            <div class="rv-sub">评审留痕</div>
            <div v-for="l in curReview.logs || []" :key="l.log_id" class="rv-log">
              <span class="rv-log-time">{{ l.create_time }}</span>
              <span class="rv-log-name">{{ l.operator_name || '系统' }}</span>
              <span class="rv-log-remark">{{ l.remark }}</span>
            </div>
          </div>
        </template>
      </el-tab-pane>

      <el-tab-pane :label="`版本历史 (${versions.length})`" name="version">
        <el-table :data="versions" border size="small">
          <el-table-column prop="version" label="版本" width="90" />
          <el-table-column prop="change_note" label="变更说明" min-width="220" show-overflow-tooltip />
          <el-table-column prop="create_name" label="保存人" width="100" />
          <el-table-column prop="create_time" label="保存时间" width="170" />
        </el-table>
        <div v-if="!versions.length" class="ds-empty">暂无历史版本</div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="itemVisible" title="提出评审问题" width="540">
      <el-form :model="itemForm" label-width="90px">
        <el-form-item label="问题内容" required>
          <el-input v-model="itemForm.content" type="textarea" :rows="3" placeholder="如：接口未定义幂等策略，并发下会重复扣款" />
        </el-form-item>
        <el-form-item label="严重程度">
          <el-select v-model="itemForm.severity" style="width: 100%">
            <el-option label="阻塞（不解决不能通过）" value="BLOCKER" />
            <el-option label="重要" value="MAJOR" />
            <el-option label="一般" value="MINOR" />
            <el-option label="建议" value="SUGGEST" />
          </el-select>
        </el-form-item>
        <el-form-item label="处理人">
          <el-select v-model="itemForm.handlerId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="要求日期"><el-date-picker v-model="itemForm.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="itemVisible = false">取消</el-button>
        <el-button type="primary" @click="addItem">提交</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="linkVisible" title="关联需求" width="560">
      <el-select v-model="linkReqId" filterable style="width: 100%" placeholder="选择要被本设计覆盖的需求">
        <el-option v-for="r in linkable" :key="r.requirement_id" :label="r.req_code + ' ' + r.title" :value="r.requirement_id" />
      </el-select>
      <template #footer>
        <el-button @click="linkVisible = false">取消</el-button>
        <el-button type="primary" @click="doLinkReq">关联</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, Refresh } from '@element-plus/icons-vue'
import {
  rdmDesignDetailApi, rdmDesignUpdateApi, rdmDesignStartReviewApi,
  rdmDesignLinkableApi, rdmDesignLinkReqApi, rdmDesignUnlinkReqApi,
  rdmReviewListApi, rdmReviewDetailApi, rdmReviewAddItemApi, rdmReviewResolveApi,
  rdmReviewCloseApi, rdmReviewWaveApi, rdmReviewRemoveItemApi, rdmReviewConcludeApi
} from '@/api/rdm'
import { userOptionsApi } from '@/api/system'
import { fileUploadApi, filePreviewUrl } from '@/api/file'
import RichText from './rich-text.vue'

const route = useRoute()
const router = useRouter()
const designId = ref(route.query.id)

const d = ref({})
const requirements = ref([])
const versions = ref([])
const items = ref([])
const reviewList = ref([])
const curReview = ref({})
const curReviewId = ref(null)
const users = ref([])
const linkable = ref([])
const tab = ref('content')
const editContent = ref(false)
const draft = ref('')
const itemVisible = ref(false)
const linkVisible = ref(false)
const linkReqId = ref(null)
const itemForm = reactive({ content: '', severity: 'MAJOR', handlerId: null, dueDate: '' })

async function load () {
  d.value = await rdmDesignDetailApi(designId.value)
  requirements.value = d.value.requirements || []
  versions.value = d.value.versions || []
  reviewList.value = await rdmReviewListApi('DESIGN', designId.value).catch(() => []) || []
  curReviewId.value = d.value.review?.review_id || null
  if (curReviewId.value) await loadReview()
  else curReview.value = {}
}

async function loadReview () {
  curReview.value = await rdmReviewDetailApi(curReviewId.value)
  items.value = curReview.value.items || []
}

function goBack () { router.push('/rdm/design') }

/* ---- 正文 ---- */
function startEditContent () { draft.value = d.value.content || ''; editContent.value = true }

async function saveContent () {
  await rdmDesignUpdateApi(designId.value, {
    title: d.value.title, designType: d.value.design_type, content: draft.value, version: d.value.version
  })
  ElMessage.success('正文已保存')
  editContent.value = false
  await load()
}

async function uploadFile ({ file }) {
  const res = await fileUploadApi(file)
  const id = res?.file_id ?? res?.id ?? res?.data?.file_id ?? res?.data?.id
  if (!id) return ElMessage.error('上传失败：未返回文件ID')
  await rdmDesignUpdateApi(designId.value, {
    title: d.value.title, designType: d.value.design_type, fileId: id, version: d.value.version
  })
  ElMessage.success('附件已上传')
  await load()
}

function previewFile (fileId) { window.open(filePreviewUrl(fileId), '_blank') }

/* ---- 需求关联 ---- */
async function openLink () {
  linkable.value = await rdmDesignLinkableApi(designId.value).catch(() => []) || []
  linkReqId.value = linkable.value.length ? linkable.value[0].requirement_id : null
  linkVisible.value = true
}

async function doLinkReq () {
  if (!linkReqId.value) return ElMessage.warning('请选择需求')
  await rdmDesignLinkReqApi(designId.value, { requirementId: linkReqId.value })
  ElMessage.success('已关联')
  linkVisible.value = false
  await load()
}

async function unlinkReq (row) {
  await ElMessageBox.confirm(`取消与需求「${row.title}」的关联？`, '取消关联', { type: 'warning' })
  await rdmDesignUnlinkReqApi(designId.value, row.requirement_id)
  ElMessage.success('已取消')
  await load()
}

/* ---- 评审 ---- */
async function doStartReview () {
  await rdmDesignStartReviewApi(designId.value, { reviewerIds: '' })
  ElMessage.success('评审已发起')
  tab.value = 'review'
  await load()
}

async function addItem () {
  if (!itemForm.content.trim()) return ElMessage.warning('请填写问题内容')
  await rdmReviewAddItemApi(curReviewId.value, {
    content: itemForm.content, severity: itemForm.severity,
    handlerId: itemForm.handlerId, dueDate: itemForm.dueDate
  })
  ElMessage.success('问题已登记')
  itemVisible.value = false
  itemForm.content = ''
  await loadReview()
}

async function doResolve (row) {
  const { value } = await ElMessageBox.prompt('处理说明：', '标记已处理', { inputPlaceholder: '如：已补充幂等设计' })
  await rdmReviewResolveApi(row.item_id, { note: value || '' })
  ElMessage.success('已标记处理')
  await loadReview()
}

async function doClose (row) {
  await rdmReviewCloseApi(row.item_id)
  ElMessage.success('已关闭')
  await loadReview()
}

async function doWave (row) {
  const { value } = await ElMessageBox.prompt('豁免理由（必填）：', '豁免问题', {
    inputPattern: /\S+/, inputErrorMessage: '必须填写豁免理由'
  })
  await rdmReviewWaveApi(row.item_id, { reason: value })
  ElMessage.success('已豁免')
  await loadReview()
}

async function doRemoveItem (row) {
  await ElMessageBox.confirm(`撤回该问题项？`, '撤回', { type: 'warning' })
  await rdmReviewRemoveItemApi(row.item_id)
  ElMessage.success('已撤回')
  await loadReview()
}

async function doConclude () {
  await ElMessageBox.confirm('结束后评审进入终态，不能再提问题。确定结束？', '结束评审', { type: 'warning' })
  const res = await rdmReviewConcludeApi(curReviewId.value, { conclusion: 'PASS' })
  ElMessage.success('评审结论：' + (res?.conclusion === 'PASS_WITH_ISSUE' ? '带条件通过' : res?.conclusion === 'PASS' ? '通过' : '不通过'))
  await load()
}

onMounted(async () => {
  users.value = await userOptionsApi().catch(() => []) || []
  await load()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.detail-head { display: flex; align-items: center; gap: 10px; margin-bottom: 12px; flex-wrap: wrap; }
.detail-title { font-size: 17px; font-weight: 600; color: #303133; }
.detail-actions { margin-left: auto; display: flex; gap: 6px; }
.detail-card { margin-bottom: 12px; }
.detail-tabs { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 8px 12px 12px; }
.file-bar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.mt8 { margin-top: 8px; }
.rich-text { color: #303133; line-height: 1.7; }
.exec-bar { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap; }
.exec-bar .el-button { margin-left: auto; }

.ds-tag { display: inline-block; padding: 1px 6px; border-radius: 4px; font-size: 11px; line-height: 16px; border: 1px solid transparent; white-space: nowrap; }
.ds-tag-pass { color: #67c23a; background: #f0f9eb; border-color: #b3e19d; }
.ds-tag-doing { color: #409eff; background: #ecf5ff; border-color: #b3d8ff; }
.ds-tag-warn { color: #e6a23c; background: #fdf6ec; border-color: #f5dab1; }
.ds-tag-block { color: #f56c6c; background: #fef0f0; border-color: #fbc4c4; }
.ds-tag-todo { color: #909399; background: #f4f4f5; border-color: #e9e9eb; }
.ds-tag-skip { color: #c0c4cc; background: #fafafa; border-color: #ebeef5; }
.ds-tag-type { color: #606266; background: #f4f4f5; border-color: #e9e9eb; }
.ds-none { color: #c0c4cc; font-size: 12px; }
.ds-file { margin-left: 4px; font-size: 12px; }
.ds-empty { color: #909399; font-size: 12px; padding: 12px 0; }
.ds-tip { color: #909399; font-size: 12px; }

.rv-head { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap; }
.rv-title { font-size: 14px; font-weight: 600; color: #303133; }
.rv-reviewers { color: #909399; font-size: 12px; }
.rv-actions { margin-left: auto; display: flex; gap: 6px; }
.rv-stats { display: flex; align-items: center; gap: 14px; margin-bottom: 10px; flex-wrap: wrap; }
.rv-stat { color: #606266; font-size: 12px; }
.rv-stat b { color: #303133; font-size: 14px; }
.rv-block { color: #f56c6c; font-size: 12px; }
.rv-ok { color: #67c23a; font-size: 12px; }
.rv-logs { margin-top: 12px; }
.rv-sub { font-size: 13px; font-weight: 600; color: #303133; margin-bottom: 6px; }
.rv-log { display: flex; gap: 10px; font-size: 12px; color: #606266; padding: 2px 0; }
.rv-log-time { color: #909399; width: 150px; flex: none; }
.rv-log-name { color: #303133; width: 90px; flex: none; }
</style>
