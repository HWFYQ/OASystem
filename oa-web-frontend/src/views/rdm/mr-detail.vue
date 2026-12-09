<template>
  <div class="rdm-page">
    <div class="detail-head">
      <el-button link :icon="ArrowLeft" @click="goBack">返回</el-button>
      <span class="detail-title">{{ d.title || '-' }}</span>
      <span class="ds-tag" :class="'ds-tag-' + d.statusKey">{{ d.statusText }}</span>
      <span v-if="d.review && d.review.conclusionText" class="ds-tag" :class="'ds-tag-' + d.review.conclusionKey">
        评审{{ d.review.conclusionText }}
      </span>
      <div class="detail-actions">
        <el-button v-if="d.canReview" size="small" type="primary" @click="doStartReview">发起评审</el-button>
        <el-button v-if="d.canMerge" size="small" type="success" @click="doMerge">合并</el-button>
        <el-button v-if="d.canClose" size="small" type="warning" @click="doClose">关闭</el-button>
        <el-button size="small" circle :icon="Refresh" @click="load" />
      </div>
    </div>

    <el-descriptions :column="4" border class="detail-card">
      <el-descriptions-item label="MR 编号">{{ d.mr_no || '-' }}</el-descriptions-item>
      <el-descriptions-item label="分支">
        <span class="mr-branch">{{ d.source_branch }}</span>
        <span class="mr-arrow">→</span>
        <span class="mr-branch">{{ d.target_branch }}</span>
      </el-descriptions-item>
      <el-descriptions-item label="仓库">{{ d.repo_name || '-' }}</el-descriptions-item>
      <el-descriptions-item label="提交人">{{ d.author_name || '-' }}</el-descriptions-item>
      <el-descriptions-item label="改动量">
        <span class="mr-add">+{{ d.additions || 0 }}</span>
        <span class="mr-del">-{{ d.deletions || 0 }}</span>
        <span class="mr-files">{{ d.files_changed || 0 }} 文件 / {{ d.commit_count || 0 }} 提交</span>
      </el-descriptions-item>
      <el-descriptions-item label="合并时间">{{ d.merge_at || '-' }}</el-descriptions-item>
      <el-descriptions-item label="外部地址">
        <el-link v-if="d.external_url" type="primary" :underline="false" :href="d.external_url" target="_blank">查看</el-link>
        <span v-else class="ds-none">无</span>
      </el-descriptions-item>
      <el-descriptions-item label="评审人">{{ d.reviewer_names || '-' }}</el-descriptions-item>
    </el-descriptions>

    <el-tabs v-model="tab" class="detail-tabs">
      <el-tab-pane :label="`代码评审 (${items.length})`" name="review">
        <div v-if="!curReview.review_id" class="ds-empty">该 MR 尚未发起评审，评审没过不允许合并</div>
        <template v-else>
          <div class="rv-head">
            <span class="rv-title">第 {{ curReview.round }} 轮评审</span>
            <span class="ds-tag" :class="curReview.status === 'OPEN' ? 'ds-tag-doing' : 'ds-tag-' + curReview.conclusionKey">
              {{ curReview.status === 'OPEN' ? '评审中' : '已结束 · ' + curReview.conclusionText }}
            </span>
            <div class="rv-actions">
              <el-select v-if="(d.reviews || []).length > 1" v-model="curReviewId" size="small" style="width: 120px" @change="loadReview">
                <el-option v-for="r in d.reviews" :key="r.review_id" :label="'第 ' + r.round + ' 轮'" :value="r.review_id" />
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
                <el-button v-if="row.canClose" link type="success" @click="doCloseItem(row)">关闭</el-button>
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

      <el-tab-pane :label="`关联需求 (${requirements.length})`" name="req">
        <div class="exec-bar">
          <span class="ds-tip">MR 与需求建立追溯关系，编码阶段才知道改的是哪条需求</span>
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

      <el-tab-pane :label="`评审历史 (${(d.reviews || []).length})`" name="history">
        <el-table :data="d.reviews || []" border size="small">
          <el-table-column label="轮次" width="80" align="center">
            <template #default="{ row }">第 {{ row.round }} 轮</template>
          </el-table-column>
          <el-table-column prop="title" label="评审主题" min-width="180" show-overflow-tooltip />
          <el-table-column prop="item_count" label="问题项" width="90" align="center" />
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">{{ row.statusText }}</template>
          </el-table-column>
          <el-table-column label="结论" width="110" align="center">
            <template #default="{ row }">
              <span class="ds-tag" :class="'ds-tag-' + row.conclusionKey">{{ row.conclusionText || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="90" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="switchReview(row)">查看</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div v-if="!(d.reviews || []).length" class="ds-empty">尚无评审记录</div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="itemVisible" title="提出评审问题" width="540">
      <el-form :model="itemForm" label-width="90px">
        <el-form-item label="问题内容" required>
          <el-input v-model="itemForm.content" type="textarea" :rows="3" placeholder="如：这段查询在大数据量下会全表扫描" />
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
      <el-select v-model="linkReqId" filterable style="width: 100%" placeholder="选择本 MR 实现的需求">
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
  rdmMrDetailApi, rdmMrStartReviewApi, rdmMrMergeApi, rdmMrCloseApi,
  rdmMrLinkReqApi, rdmMrUnlinkReqApi,
  rdmReviewDetailApi, rdmReviewAddItemApi, rdmReviewResolveApi,
  rdmReviewCloseApi, rdmReviewWaveApi, rdmReviewRemoveItemApi, rdmReviewConcludeApi
} from '@/api/rdm'
import { userOptionsApi } from '@/api/system'

const route = useRoute()
const router = useRouter()
const mrId = ref(route.query.id)

const d = ref({})
const requirements = ref([])
const items = ref([])
const curReview = ref({})
const curReviewId = ref(null)
const users = ref([])
const linkable = ref([])
const tab = ref('review')
const itemVisible = ref(false)
const linkVisible = ref(false)
const linkReqId = ref(null)
const itemForm = reactive({ content: '', severity: 'MAJOR', handlerId: null, dueDate: '' })

async function load () {
  d.value = await rdmMrDetailApi(mrId.value)
  requirements.value = d.value.requirements || []
  linkable.value = d.value.linkable || []
  curReviewId.value = d.value.review?.review_id || null
  if (curReviewId.value) await loadReview()
  else { curReview.value = {}; items.value = [] }
}

async function loadReview () {
  curReview.value = await rdmReviewDetailApi(curReviewId.value)
  items.value = curReview.value.items || []
}

async function switchReview (row) {
  curReviewId.value = row.review_id
  await loadReview()
  tab.value = 'review'
}

function goBack () { router.push('/rdm/mr') }

/* ---- 评审 ---- */
async function doStartReview () {
  await rdmMrStartReviewApi(mrId.value, {})
  ElMessage.success('代码评审已发起')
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
  const { value } = await ElMessageBox.prompt('处理说明：', '标记已处理', { inputPlaceholder: '如：已改为按索引查询' })
  await rdmReviewResolveApi(row.item_id, { note: value || '' })
  ElMessage.success('已标记处理')
  await loadReview()
}

async function doCloseItem (row) {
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
  await ElMessageBox.confirm('撤回该问题项？', '撤回', { type: 'warning' })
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

/* ---- 合并与关闭 ---- */
async function doMerge () {
  await ElMessageBox.confirm('确认合并？合并后不能再修改。', '合并 MR', { type: 'warning' })
  await rdmMrMergeApi(mrId.value)
  ElMessage.success('已合并')
  await load()
}

async function doClose () {
  const { value } = await ElMessageBox.prompt('关闭原因（必填）：', '关闭 MR', {
    inputPattern: /\S+/, inputErrorMessage: '必须填写关闭原因'
  })
  await rdmMrCloseApi(mrId.value, { reason: value })
  ElMessage.success('已关闭')
  await load()
}

/* ---- 需求关联 ---- */
async function openLink () {
  linkable.value = await rdmMrDetailApi(mrId.value).then(r => r.linkable || []).catch(() => [])
  linkReqId.value = linkable.value.length ? linkable.value[0].requirement_id : null
  linkVisible.value = true
}

async function doLinkReq () {
  if (!linkReqId.value) return ElMessage.warning('请选择需求')
  await rdmMrLinkReqApi(mrId.value, { requirementId: linkReqId.value })
  ElMessage.success('已关联')
  linkVisible.value = false
  await load()
}

async function unlinkReq (row) {
  await ElMessageBox.confirm(`取消与需求「${row.title}」的关联？`, '取消关联', { type: 'warning' })
  await rdmMrUnlinkReqApi(mrId.value, row.requirement_id)
  ElMessage.success('已取消')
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
.exec-bar { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap; }
.exec-bar .el-button { margin-left: auto; }

.mr-branch { font-family: Consolas, Monaco, monospace; font-size: 12px; }
.mr-arrow { color: #c0c4cc; margin: 0 6px; }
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
.ds-none { color: #c0c4cc; font-size: 12px; }
.ds-empty { color: #909399; font-size: 12px; padding: 12px 0; }
.ds-tip { color: #909399; font-size: 12px; }

.rv-head { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap; }
.rv-title { font-size: 14px; font-weight: 600; color: #303133; }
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
