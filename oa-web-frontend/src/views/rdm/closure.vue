<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="projectId" placeholder="选择项目" filterable clearable style="width: 240px" @change="load">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-tag v-if="d.statusText" :type="statusTagType(d.statusKey)" effect="light">{{ d.statusText }}</el-tag>
      <div class="toolbar-actions">
        <el-button v-if="d.canReview" type="primary" :icon="Promotion" @click="doStartReview">发起结项评审</el-button>
        <el-button v-if="d.canArchive" type="success" :icon="FolderChecked" @click="doArchive">归档</el-button>
        <el-button circle :icon="Refresh" @click="load" />
      </div>
    </div>

    <el-alert v-if="!projectId" type="info" :closable="false" show-icon title="请先选择一个项目" />

    <template v-else>
      <div class="card">
        <div class="card-head">
          <div class="head-left">
            <h3 class="card-title">结项报告</h3>
            <span class="head-no">{{ d.closureNo || '尚未创建' }}</span>
          </div>
          <div class="head-actions">
            <el-button v-if="d.canEdit" size="small" :type="editing ? 'success' : 'primary'" @click="toggleEdit">
              {{ editing ? '保存报告' : (d.closureId ? '编辑报告' : '填写报告') }}
            </el-button>
          </div>
        </div>

        <el-descriptions v-if="!editing" :column="3" border>
          <el-descriptions-item label="结项日期">{{ d.closureDate || '-' }}</el-descriptions-item>
          <el-descriptions-item label="归档时间">{{ d.archiveAt || '-' }}</el-descriptions-item>
          <el-descriptions-item label="产出物归档">{{ d.deliverableDone }} / {{ (d.deliverables || []).length }}</el-descriptions-item>
          <el-descriptions-item label="项目总结" :span="3">
            <div class="report-text">{{ d.summary || '尚未填写' }}</div>
          </el-descriptions-item>
          <el-descriptions-item label="经验" :span="3">
            <div class="report-text">{{ d.gain || '尚未填写' }}</div>
          </el-descriptions-item>
          <el-descriptions-item label="教训" :span="3">
            <div class="report-text">{{ d.loss || '尚未填写' }}</div>
          </el-descriptions-item>
          <el-descriptions-item label="遗留问题" :span="3">
            <div class="report-text">{{ d.leftover || '尚未填写' }}</div>
          </el-descriptions-item>
        </el-descriptions>

        <el-form v-else :model="form" label-width="92px">
          <el-form-item label="标题"><el-input v-model="form.title" placeholder="如：XX 系统 v3.0 结项报告" /></el-form-item>
          <el-form-item label="项目总结"><el-input v-model="form.summary" type="textarea" :rows="4" /></el-form-item>
          <el-form-item label="经验"><el-input v-model="form.gain" type="textarea" :rows="2" /></el-form-item>
          <el-form-item label="教训"><el-input v-model="form.loss" type="textarea" :rows="2" /></el-form-item>
          <el-form-item label="遗留问题"><el-input v-model="form.leftover" type="textarea" :rows="2" /></el-form-item>
        </el-form>
      </div>

      <div class="card" style="margin-top: 12px">
        <el-tabs v-model="tab">
          <el-tab-pane :label="`结项评审 (${items.length})`" name="review">
            <div v-if="!curReview.review_id" class="ds-empty">尚未发起结项评审；评审没过，归档按钮不会出现</div>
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
                <el-table-column label="操作" width="200" fixed="right">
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
            <div v-if="!(d.reviews || []).length" class="ds-empty">尚无结项评审记录</div>
          </el-tab-pane>

          <el-tab-pane :label="`产出物归档 (${d.deliverableDone}/${(d.deliverables || []).length})`" name="dlv">
            <div class="ds-tip" style="margin-bottom: 8px">
              归档会把已审批的产出物一并落为「已归档」，项目才算收好摊子
            </div>
            <el-table :data="d.deliverables || []" border size="small">
              <el-table-column prop="stage_name" label="所属阶段" width="110" />
              <el-table-column prop="name" label="产出物" min-width="200" show-overflow-tooltip />
              <el-table-column prop="deliverable_type" label="类型" width="130" />
              <el-table-column label="状态" width="90" align="center">
                <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.statusKey">{{ row.statusText }}</span></template>
              </el-table-column>
            </el-table>
            <div v-if="!(d.deliverables || []).length" class="ds-empty">该项目尚未登记产出物</div>
          </el-tab-pane>
        </el-tabs>
      </div>
    </template>

    <el-dialog v-model="itemVisible" title="提出评审问题" width="540">
      <el-form :model="itemForm" label-width="90px">
        <el-form-item label="问题内容" required>
          <el-input v-model="itemForm.content" type="textarea" :rows="3" placeholder="如：遗留问题没有明确责任人与时间" />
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
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Promotion, FolderChecked, Refresh } from '@element-plus/icons-vue'
import {
  pmsProjectListApi,
  rdmClosureDetailApi, rdmClosureSaveApi, rdmClosureReviewApi, rdmClosureArchiveApi,
  rdmReviewDetailApi, rdmReviewAddItemApi, rdmReviewResolveApi,
  rdmReviewCloseApi, rdmReviewWaveApi, rdmReviewRemoveItemApi, rdmReviewConcludeApi
} from '@/api/rdm'
import { userOptionsApi } from '@/api/system'

const projects = ref([])
const users = ref([])
const d = ref({ deliverables: [], reviews: [] })
const items = ref([])
const curReview = ref({})
const curReviewId = ref(null)
const projectId = ref(null)
const editing = ref(false)
const tab = ref('review')
const itemVisible = ref(false)
const form = reactive({ title: '', summary: '', gain: '', loss: '', leftover: '' })
const itemForm = reactive({ content: '', severity: 'MAJOR', handlerId: null, dueDate: '' })

async function load () {
  if (!projectId.value) { d.value = { deliverables: [], reviews: [] }; return }
  d.value = await rdmClosureDetailApi(projectId.value)
  curReviewId.value = d.value.review?.review_id || null
  if (curReviewId.value) await loadReview()
  else { curReview.value = {}; items.value = [] }
  editing.value = false
}

async function loadReview () {
  curReview.value = await rdmReviewDetailApi(curReviewId.value)
  items.value = curReview.value.items || []
}

function statusTagType (key) {
  const m = { pass: 'success', doing: 'primary', warn: 'warning', block: 'danger' }
  return m[key] || 'info'
}

function toggleEdit () {
  if (editing.value) { saveReport(); return }
  form.title = d.value.title || ''
  form.summary = d.value.summary || ''
  form.gain = d.value.gain || ''
  form.loss = d.value.loss || ''
  form.leftover = d.value.leftover || ''
  editing.value = true
}

async function saveReport () {
  await rdmClosureSaveApi({ projectId: projectId.value, ...form })
  ElMessage.success('结项报告已保存')
  editing.value = false
  await load()
}

async function doStartReview () {
  await rdmClosureReviewApi({ projectId: projectId.value, title: form.title || '结项评审' })
  ElMessage.success('结项评审已发起，请在评审页登记问题')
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
  const { value } = await ElMessageBox.prompt('处理说明：', '标记已处理', { inputPlaceholder: '如：已明确责任人与时间' })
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

async function doArchive () {
  await ElMessageBox.confirm('归档后项目收摊，产出物一并落为已归档。确定归档？', '结项归档', { type: 'warning' })
  await rdmClosureArchiveApi({ projectId: projectId.value })
  ElMessage.success('项目已归档')
  await load()
}

function switchReview (row) {
  curReviewId.value = row.review_id
  loadReview()
  tab.value = 'review'
}

onMounted(async () => {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  users.value = await userOptionsApi().catch(() => []) || []
  /* 默认选中权限下的第一个项目，免得每次进来都空着手选 */
  if (!projectId.value && projects.value.length) {
    projectId.value = projects.value[0].project_id
    await load()
  }
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.rdm-toolbar { display: flex; align-items: center; gap: 10px; margin-bottom: 12px; flex-wrap: wrap; }
.toolbar-actions { margin-left: auto; display: flex; gap: 6px; }
.card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 12px 14px 14px; }
.card-head { display: flex; align-items: center; margin-bottom: 10px; flex-wrap: wrap; }
.head-left { display: flex; align-items: baseline; gap: 8px; }
.head-actions { margin-left: auto; }
.card-title { margin: 0; font-size: 15px; font-weight: 600; color: #303133; }
.head-no { color: #909399; font-size: 12px; }
.report-text { white-space: pre-wrap; color: #606266; font-size: 13px; }

.ds-tag { display: inline-block; padding: 1px 6px; border-radius: 4px; font-size: 11px; line-height: 16px; border: 1px solid transparent; white-space: nowrap; }
.ds-tag-pass { color: #67c23a; background: #f0f9eb; border-color: #b3e19d; }
.ds-tag-doing { color: #409eff; background: #ecf5ff; border-color: #b3d8ff; }
.ds-tag-warn { color: #e6a23c; background: #fdf6ec; border-color: #f5dab1; }
.ds-tag-block { color: #f56c6c; background: #fef0f0; border-color: #fbc4c4; }
.ds-tag-todo { color: #909399; background: #f4f4f5; border-color: #e9e9eb; }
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
