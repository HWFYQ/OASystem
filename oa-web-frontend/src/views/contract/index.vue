<template>
  <div class="ct-list-page">
    <!-- 状态页签 -->
    <div class="status-tabs">
      <span v-for="t in tabs" :key="t.value" class="stab" :class="{ active: tab === t.value }" @click="onTab(t.value)">
        {{ t.label }}
      </span>
    </div>

    <!-- 搜索区 -->
    <div class="list-card">
      <div class="search-row" v-show="showSearch">
        <span class="f-label">合同编号</span>
        <el-input v-model="q.code" placeholder="请输入合同编号" clearable style="width: 180px" @keyup.enter="load" />
        <span class="f-label">合同名称</span>
        <el-input v-model="q.keyword" placeholder="请输入合同名称" clearable style="width: 180px" @keyup.enter="load" />
        <span class="f-label">合同类型</span>
        <el-select v-model="q.type" placeholder="全部" clearable style="width: 160px" @change="load">
          <el-option v-for="t in CONTRACT_TYPES" :key="t.value" :label="t.label" :value="t.value" />
        </el-select>
        <el-button @click="reset">重 置</el-button>
        <el-button type="primary" :icon="Search" @click="load">搜索</el-button>
      </div>

      <div class="tbl-head">
        <span class="tbl-title">合同台账</span>
        <span class="tbl-icons">
          <el-button :icon="Search" circle size="small" @click="showSearch = !showSearch" />
          <el-button :icon="Refresh" circle size="small" @click="load" />
        </span>
      </div>

      <el-table :data="list" border style="width: 100%"
                :header-cell-style="{ background: '#f7f8fa', color: '#333', fontWeight: 600 }">
        <el-table-column label="合同编号" width="150">
          <template #default="{ row }">
            <el-link type="primary" :underline="false" @click="viewDoc(row)">{{ row.contract_code }}</el-link>
          </template>
        </el-table-column>
        <el-table-column prop="contract_name" label="合同名称" min-width="140" show-overflow-tooltip />
        <el-table-column label="合同类型" width="110" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="light" :type="typeTag(row.contract_type)">{{ typeLabel(row.contract_type) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="partner_name" label="对方单位" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ row.partner_name || '-' }}</template>
        </el-table-column>
        <el-table-column prop="credit_code" label="统一社会信用代码" width="150" show-overflow-tooltip>
          <template #default="{ row }">{{ row.credit_code || '-' }}</template>
        </el-table-column>
        <el-table-column label="合同金额" width="130" align="right">
          <template #default="{ row }">{{ row.amount != null ? '¥' + money(row.amount) : '-' }}</template>
        </el-table-column>
        <el-table-column label="合同状态" width="95" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="light" :type="statusTag(row.status)">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="履约进度" width="140">
          <template #default="{ row }">
            <div class="prog-cell">
              <el-progress :percentage="Number(row.progress || 0)" :stroke-width="6"
                           :color="Number(row.progress || 0) >= 100 ? '#67c23a' : '#409eff'"
                           :show-text="false" style="flex: 1" />
              <span class="prog-txt">{{ Number(row.progress || 0) }}%</span>
              <el-icon v-if="Number(row.progress || 0) >= 100" color="#67c23a"><CircleCheck /></el-icon>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="owner_name" label="负责人" width="100">
          <template #default="{ row }">{{ row.owner_name || '-' }}</template>
        </el-table-column>
        <el-table-column label="生效日期" width="110">
          <template #default="{ row }">{{ row.start_date || '-' }}</template>
        </el-table-column>
        <el-table-column label="截止日期" width="110">
          <template #default="{ row }">
            <span :class="{ 'ct-danger': row.overdue }">{{ row.end_date || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="380" fixed="right">
          <template #default="{ row }">
            <!-- 查看不看状态。下面这些按钮全是按 status 显隐的，状态值一旦
                 不在枚举里（种子数据就写过 SIGNED），整列会一个都不显示，
                 看着像功能坏了；留一个无条件入口才不会出现点不动的行 -->
            <el-button link type="primary" size="small" @click="viewDoc(row)">查看</el-button>
            <el-button v-if="['SIGNING', 'EFFECT', 'PERFORMING'].includes(row.status)" link type="primary" size="small" @click="openProgress(row)">登记履约</el-button>
            <el-button v-if="['EFFECT', 'PERFORMING'].includes(row.status)" link type="primary" size="small" @click="startChange(row)">发起变更</el-button>
            <el-button v-if="['SIGNING', 'EFFECT', 'PERFORMING'].includes(row.status)" link type="primary" size="small" @click="confirmDone(row)">确认完成</el-button>
            <el-button v-if="['DONE', 'TERMINATED'].includes(row.status)" link type="info" size="small" @click="archive(row)">归档</el-button>
            <el-button v-if="['SIGNING', 'EFFECT', 'PERFORMING'].includes(row.status)" link type="danger" size="small" @click="terminate(row)">终止</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="primary" size="small" @click="editDoc(row)">编辑</el-button>
            <el-upload v-if="canScan(row)" :show-file-list="false" :http-request="(opt) => uploadScan(opt, row)"
                       accept=".pdf,.doc,.docx,.png,.jpg,.jpeg" class="inline-upload">
              <el-button link type="primary" size="small">上传扫描件</el-button>
            </el-upload>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 合同预览：台账上点「查看」直接看签完的这份正文 -->
    <el-drawer v-model="previewVisible" size="820px" :with-header="false" class="ct-preview-drawer">
      <div class="ct-preview" v-loading="previewLoading">
        <div class="preview-bar">
          <span class="paper-code">{{ previewDoc?.contract_code || previewRow?.contract_code || '' }}</span>
          <span class="paper-actions">
            <!-- 传了扫描件就以纸质件为准，排版稿退为对照视图 -->
            <template v-if="scanFile">
              <el-button size="small" :type="previewMode === 'scan' ? 'primary' : 'default'"
                         @click="previewMode = 'scan'">扫描件</el-button>
              <el-button size="small" :type="previewMode === 'text' ? 'primary' : 'default'"
                         @click="previewMode = 'text'">排版稿</el-button>
            </template>
            <el-button size="small" @click="openDetail(previewRow || previewDoc)">查看单据</el-button>
            <el-button size="small" @click="previewVisible = false">关闭</el-button>
          </span>
        </div>

        <div v-if="previewMode === 'scan' && scanFile" class="scan-view">
          <iframe v-if="!scanIsImage" :src="scanUrl" class="scan-frame" title="签署扫描件" />
          <img v-else :src="scanUrl" class="scan-img" :alt="scanFile.fileName" />
          <div class="scan-foot">
            <span class="scan-name">{{ scanFile.fileName }}</span>
            <el-button link type="danger" size="small" @click="removeScan">移除扫描件</el-button>
          </div>
        </div>

        <div v-else class="ct-paper">

        <h1 class="paper-title">{{ previewDoc?.contract_name || previewRow?.contract_name || '合同' }}</h1>

        <div class="paper-meta">
          <p><span>甲方</span><strong>{{ previewDoc?.our_party || '-' }}</strong></p>
          <p><span>乙方</span><strong>{{ previewDoc?.partner_name || '-' }}</strong></p>
          <p><span>信用代码</span><strong>{{ previewDoc?.credit_code || '-' }}</strong></p>
          <p><span>对方联系人</span><strong>{{ previewDoc?.contact_person || '-' }}</strong></p>
          <p><span>合同金额</span><strong>{{ previewDoc?.amount != null ? '¥' + money(previewDoc.amount) : '-' }}</strong></p>
          <p><span>金额大写</span><strong>{{ amountInWords(previewDoc?.amount) || '-' }}</strong></p>
          <p><span>签订日期</span><strong>{{ previewDoc?.sign_date || '-' }}</strong></p>
          <p><span>履行期限</span><strong>{{ previewDoc?.start_date || '-' }} 至 {{ previewDoc?.end_date || '-' }}</strong></p>
        </div>

        <div v-if="previewBody" class="paper-body">{{ previewBody }}</div>
        <el-empty v-else-if="!previewLoading" :image-size="56"
                  description="这份合同还没有正文，可在合同起草里填写，或在模板库套一套条款" />

        <template v-if="previewDoc?.details?.length">
          <h3 class="paper-sub">合同明细</h3>
          <table class="paper-table">
            <thead>
              <tr>
                <th style="width:52px">序号</th><th>项目/产品名称</th><th>规格型号</th>
                <th style="width:64px">单位</th><th style="width:64px">数量</th>
                <th style="width:110px">单价</th><th style="width:120px">金额</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(it, i) in previewDoc.details" :key="i">
                <td>{{ i + 1 }}</td>
                <td class="tal">{{ it.name || '-' }}</td>
                <td class="tal">{{ it.spec || '-' }}</td>
                <td>{{ it.unit || '-' }}</td>
                <td>{{ it.qty }}</td>
                <td class="tar">{{ money(it.price) }}</td>
                <td class="tar">{{ money((Number(it.qty) || 0) * (Number(it.price) || 0)) }}</td>
              </tr>
            </tbody>
          </table>
        </template>

        <template v-if="previewDoc?.plans?.length">
          <h3 class="paper-sub">收付款计划</h3>
          <table class="paper-table">
            <thead>
              <tr><th style="width:120px">期次</th><th>计划金额</th><th style="width:120px">计划日期</th><th style="width:90px">状态</th><th>备注</th></tr>
            </thead>
            <tbody>
              <tr v-for="(p, i) in previewDoc.plans" :key="i">
                <td>{{ p.period || '-' }}</td>
                <td class="tar">{{ money(p.planAmount) }}</td>
                <td>{{ p.planDate || '-' }}</td>
                <td>{{ p.status === 'DONE' ? '已完成' : '未收付' }}</td>
                <td class="tal">{{ p.remark || '-' }}</td>
              </tr>
            </tbody>
          </table>
        </template>

        <!-- 签署栏：有签署依据才盖章，否则明确标「待签署」，
             不能像原来那样无论什么状态都摆一排空下划线 -->
        <div class="paper-sign">
          <div class="sign-col">
            <p class="sign-cap">甲方（盖章）</p>
            <div v-if="isSigned" class="sign-seal">
              <span class="seal-name">{{ sealName(previewDoc?.our_party) }}</span>
              <span class="seal-star">★</span>
              <span class="seal-txt">合同专用章</span>
            </div>
            <div v-else class="sign-seal sign-seal--blank">待签署</div>
            <p class="sign-row"><span>授权代表</span><strong>{{ signerOf('our') }}</strong></p>
            <p class="sign-row"><span>签署日期</span><strong>{{ signDateOf() }}</strong></p>
          </div>

          <div class="sign-col">
            <p class="sign-cap">乙方（盖章）</p>
            <div v-if="isSigned" class="sign-seal">
              <span class="seal-name">{{ sealName(previewDoc?.partner_name) }}</span>
              <span class="seal-star">★</span>
              <span class="seal-txt">合同专用章</span>
            </div>
            <div v-else class="sign-seal sign-seal--blank">待签署</div>
            <p class="sign-row"><span>授权代表</span><strong>{{ signerOf('partner') }}</strong></p>
            <p class="sign-row"><span>签署日期</span><strong>{{ signDateOf() }}</strong></p>
          </div>
        </div>
      </div>
      </div>
    </el-drawer>

    <!-- 登记履约 -->
    <el-dialog v-model="progVisible" title="登记履约" width="420px">
      <el-form label-width="90px">
        <el-form-item label="合同">{{ progRow?.contract_name }}</el-form-item>
        <el-form-item label="当前进度">{{ Number(progRow?.progress || 0) }}%</el-form-item>
        <el-form-item label="本次进度">
          <el-slider v-model="progValue" :min="0" :max="100" :step="5" show-input style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="progVisible = false">取消</el-button>
        <el-button type="primary" @click="saveProgress">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh, CircleCheck } from '@element-plus/icons-vue'
import {
  ctDocsApi, ctDocApi, ctRenderApi, ctDocProgressApi, ctDocStatusApi, ctDocScanSetApi, ctDocScanDelApi,
  CONTRACT_TYPES, CONTRACT_STATUS, typeLabel, typeTag, statusLabel, statusTag
} from '@/api/contract'
import { fileUploadApi, filePreviewUrl } from '@/api/file'

const router = useRouter()
const tab = ref('ALL')
const showSearch = ref(true)
const q = reactive({ code: '', keyword: '', type: '' })
const list = ref([])
const stats = ref({})

const tabs = computed(() => [
  { value: 'ALL', label: `全部(${stats.value.total || 0})` },
  ...CONTRACT_STATUS.map(s => ({ value: s.value, label: `${s.label}(${stats.value[s.value] || 0})` }))
])

const money = (v) => Number(v || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

async function load() {
  const res = await ctDocsApi({
    tab: tab.value === 'ALL' ? undefined : tab.value,
    keyword: q.keyword || q.code || undefined,
    type: q.type || undefined
  }).catch(() => null)
  list.value = res?.list || []
  stats.value = res?.stats || {}
}

function onTab(v) {
  tab.value = v
  load()
}

function reset() {
  Object.assign(q, { code: '', keyword: '', type: '' })
  load()
}

/* ---------- 合同预览 ----------
 * 台账上点「查看」要看到的是签完的这份合同长什么样，
 * 不是把起草表单只读一遍——那是录入界面，甲方乙方挤在输入框里，
 * 条款还得自己去明细/计划页签里翻。这里直接排成一份 A4 文书。
 */
const previewVisible = ref(false)
const previewRow = ref(null)
const previewDoc = ref(null)
const previewBody = ref('')
const previewLoading = ref(false)

/* 扫描件是签署完成后的纸质凭证，优先级高于排版稿：
   传了就默认看扫描件，排版稿退为对照视图 */
const previewMode = ref('text')
const scanFile = computed(() => (previewDoc.value?.attachments || []).find(a => a && a.isScan) || null)
const scanUrl = computed(() => (scanFile.value?.fileId ? filePreviewUrl(scanFile.value.fileId) : ''))
const scanIsImage = computed(() => /\.(png|jpe?g|gif|bmp|webp)$/i.test(scanFile.value?.fileName || ''))

/** 可上传扫描件的状态：签署动作已经完成 */
function canScan(row) {
  return ['EFFECT', 'PERFORMING', 'DONE', 'ARCHIVED'].includes(row?.status)
}

async function uploadScan(opt, row) {
  try {
    const f = await fileUploadApi(opt.file)
    await ctDocScanSetApi(row.contract_id, { fileId: f.fileId, fileName: f.fileName, fileSize: f.fileSize })
    ElMessage.success('签署扫描件已上传')
    if (previewVisible.value && previewRow.value?.contract_id === row.contract_id) {
      await viewDoc(row)
    } else {
      load()
    }
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '上传失败')
  }
}

async function removeScan() {
  const row = previewRow.value || previewDoc.value
  if (!row?.contract_id) return
  try {
    await ElMessageBox.confirm('移除后预览将回到排版稿，确定移除签署扫描件？', '提示', { type: 'warning' })
  } catch {
    return
  }
  try {
    await ctDocScanDelApi(row.contract_id)
    previewMode.value = 'text'
    ElMessage.success('已移除签署扫描件')
    await viewDoc(row)
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '移除失败')
  }
}

/** 人民币大写：成品合同落款和金额栏都要写 */
function amountInWords(v) {
  const n = Math.round(Number(v) || 0)
  if (!n) return ''
  const digits = ['零', '壹', '贰', '叁', '肆', '伍', '陆', '柒', '捌', '玖']
  const units = ['', '拾', '佰', '仟']
  const bigs = ['', '万', '亿', '万亿']
  const str = String(n)
  const groups = []
  for (let i = str.length; i > 0; i -= 4) groups.push(str.slice(Math.max(0, i - 4), i))
  let out = ''
  groups.forEach((g, gi) => {
    let seg = ''
    let zero = false
    for (let i = 0; i < g.length; i++) {
      const d = Number(g[g.length - 1 - i])
      if (!d) {
        if (seg && !zero) { seg = '零' + seg; zero = true }
      } else {
        seg = digits[d] + units[i] + seg
        zero = false
      }
    }
    if (seg) out = seg + bigs[gi] + out
  })
  return out.replace(/零+/g, '零').replace(/^零/, '').replace(/零$/, '') + '元整'
}

/** 签署动作发生在「已生效」及之后的几个状态，起草中/签署中还没盖章 */
const SIGNED_STATES = ['EFFECT', 'PERFORMING', 'DONE', 'TERMINATED', 'ARCHIVED', 'VOIDED']
const isSigned = computed(
  () => SIGNED_STATES.includes(previewDoc.value?.status || previewRow.value?.status || '')
)

/** 圆形印章放不下主体全称，截前 6 字当简称 */
function sealName(v) {
  const s = String(v || '').replace(/\s+/g, '')
  return s.length > 6 ? s.slice(0, 6) : s
}

/** 我方代表取合同负责人，对方取合同上登记的联系人 */
function signerOf(side) {
  if (!isSigned.value) return '—'
  const v = side === 'our' ? previewDoc.value?.owner_name : previewDoc.value?.contact_person
  return v || '—'
}

function signDateOf() {
  return isSigned.value ? (previewDoc.value?.sign_date || '—') : '—'
}

async function viewDoc(row) {
  previewRow.value = row
  previewVisible.value = true
  previewLoading.value = true
  previewDoc.value = null
  previewBody.value = ''
  try {
    const d = await ctDocApi(row.contract_id)
    previewDoc.value = d || row
    previewBody.value = await resolveBody(d || row)
    previewMode.value = scanFile.value ? 'scan' : 'text'
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '加载合同正文失败')
  } finally {
    previewLoading.value = false
  }
}

/**
 * 正文优先级：合同自己存的 content → 套模板渲染 → 空。
 * 模板渲染走后端 /ct/render，把 {{我方主体}} 这类占位符换成实际值。
 */
async function resolveBody(d) {
  if (d?.content) return d.content
  if (!d?.tpl_id) return ''
  const res = await ctRenderApi({
    tplId: d.tpl_id,
    ourParty: d.our_party,
    partnerName: d.partner_name,
    contractName: d.contract_name,
    amount: d.amount == null ? '' : money(d.amount),
    startDate: d.start_date,
    endDate: d.end_date,
    address: d.address
  }).catch(() => null)
  return res?.content || ''
}

/** 仍保留单据视图：流程、附件、收付款计划这些在起草页里更完整 */
function openDetail(row) {
  router.push({ path: '/contract/draft', query: { id: row.contract_id, mode: 'view' } })
}

function editDoc(row) {
  router.push({ path: '/contract/draft', query: { id: row.contract_id, mode: 'edit' } })
}

const progVisible = ref(false)
const progRow = ref(null)
const progValue = ref(0)

function openProgress(row) {
  progRow.value = row
  progValue.value = Number(row.progress || 0)
  progVisible.value = true
}

async function saveProgress() {
  await ctDocProgressApi(progRow.value.contract_id, { progress: progValue.value })
  ElMessage.success('履约进度已登记')
  progVisible.value = false
  load()
}

async function startChange(row) {
  const { value } = await ElMessageBox.prompt('请输入变更原因', `发起变更 - ${row.contract_name}`, {
    inputPlaceholder: '如：金额调整、工期顺延', inputPattern: /\S+/, inputErrorMessage: '请输入变更原因'
  })
  await ctDocStatusApi(row.contract_id, { status: 'SIGNING', changeReason: value })
  ElMessage.success('已发起变更，合同进入签署中')
  load()
}

/** 确认完成：履约完成，进度置满 */
async function confirmDone(row) {
  await ElMessageBox.confirm(`确认合同「${row.contract_name}」已履行完成？`, '确认完成', { type: 'warning' })
  await ctDocStatusApi(row.contract_id, { status: 'DONE' })
  ElMessage.success('合同已完成，履约进度 100%')
  load()
}

/** 归档：已完成/已终止的合同归档留存 */
async function archive(row) {
  await ElMessageBox.confirm(`确认将合同「${row.contract_name}」归档？`, '归档', { type: 'info' })
  await ctDocStatusApi(row.contract_id, { status: 'ARCHIVED' })
  ElMessage.success('合同已归档')
  load()
}

/** 终止：提前终止合同履行 */
async function terminate(row) {
  const { value } = await ElMessageBox.prompt('请输入终止原因', `终止合同 - ${row.contract_name}`, {
    inputPlaceholder: '如：合作中止、对方违约', inputPattern: /\S+/, inputErrorMessage: '请输入终止原因',
    confirmButtonText: '终止合同', cancelButtonText: '取消', type: 'warning'
  })
  await ctDocStatusApi(row.contract_id, { status: 'TERMINATED', changeReason: value })
  ElMessage.success('合同已终止')
  load()
}

onMounted(load)
</script>

<style scoped>
.ct-list-page { padding: 0 0 16px; }
.status-tabs { display: flex; gap: 4px; background: transparent; border-bottom: 1px solid var(--oa-border); padding: 0; }
.stab { position: relative; padding: 12px 16px; font-size: 14px; color: #606266; cursor: pointer; }
.stab.active { color: var(--el-color-primary); font-weight: 600; }
.stab.active::after { content: ''; position: absolute; left: 12px; right: 12px; bottom: 0; height: 2px; background: var(--el-color-primary); }
.list-card { margin: 20px 0 0; background: transparent; border: 0; border-radius: 0; padding: 20px 0; }
.search-row { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; }
.f-label { font-size: 13px; color: #606266; }
.tbl-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px; }
.tbl-title { font-size: 15px; font-weight: 600; color: #303133; }
.tbl-icons { display: flex; gap: 8px; }
.prog-cell { display: flex; align-items: center; gap: 6px; }
.prog-txt { font-size: 12px; color: #606266; width: 34px; text-align: right; }
.ct-danger { color: #f56c6c; }

/* ---------- 合同预览：纸面 ----------
   合同是白纸黑字，不跟着主题走。暗色主题会把 h1/h3/td 的文字刷成近白色，
   在这个固定白底的卡片里就等于看不见（标题、章节名、明细行全部糊成一片）。
   所以这里逐项用 !important 钉死颜色，并把 Element 的相关变量就地重设，
   免得表格边框、空态文案也跟着主题变。 */
.ct-paper {
  background: #fff !important;
  color: #303133 !important;
  min-height: 100%;
  padding: 28px 40px 48px;
  --el-text-color-primary: #303133;
  --el-text-color-regular: #303133;
  --el-text-color-secondary: #909399;
  --el-border-color: #dcdfe6;
  --el-border-color-light: #e4e7ed;
  --el-fill-color-blank: #fff;
}
/* 预览容器：竖排，扫描件区占满剩余高度 */
.ct-preview { display: flex; flex-direction: column; min-height: 100%; }
.preview-bar { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 10px 20px; background: #fff !important; border-bottom: 1px solid #dfe3ea !important; }
/* 操作列里的上传组件：撑成行内块，别把按钮顶到下一行 */
.inline-upload { display: inline-block; vertical-align: middle; margin-left: 2px; }

/* 扫描件：文件服务会把 Office 转成 PDF，图片则原样内联 */
.scan-view { flex: 1; display: flex; flex-direction: column; min-height: 0; }
.scan-frame { flex: 1; width: 100%; min-height: 0; border: 0; background: #fff; }
.scan-img { flex: 1; width: 100%; min-height: 0; object-fit: contain; background: #f7f8fa; }
.scan-foot { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 10px 20px; background: #fff !important; border-top: 1px solid #dfe3ea !important; }
.scan-name { font-size: 13px; color: #303133 !important; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.paper-code { font-size: 12px; color: #909399 !important; letter-spacing: .6px; }
.paper-actions { display: flex; gap: 8px; }
.paper-title { margin: 24px 0 20px; text-align: center; font-size: 22px; font-weight: 700; color: #1f2d3d !important; letter-spacing: 2px; }
.paper-meta { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 24px; margin-bottom: 20px; padding-bottom: 18px; border-bottom: 1px dashed #e4e7ed !important; }
.paper-meta p { display: flex; gap: 10px; margin: 0; font-size: 13px; line-height: 1.7; color: #303133 !important; }
.paper-meta span { width: 76px; flex: none; color: #909399 !important; }
.paper-meta strong { font-weight: 500; color: #303133 !important; word-break: break-all; }
.paper-body { white-space: pre-wrap; font-size: 14px; line-height: 2; color: #303133 !important; text-indent: 2em; }
.paper-sub { margin: 26px 0 10px; padding-left: 8px; font-size: 14px; font-weight: 600; color: #303133 !important; border-left: 3px solid var(--el-color-primary); }
.paper-table { width: 100%; border-collapse: collapse; font-size: 12px; }
.paper-table th, .paper-table td { border: 1px solid #dcdfe6 !important; padding: 6px 8px; text-align: center; color: #303133 !important; }
.paper-table th { background: #f7f8fa !important; font-weight: 600; }
.paper-table td { background: #fff !important; }
.paper-table .tal { text-align: left; }
.paper-table .tar { text-align: right; }
.paper-sign { display: flex; gap: 48px; margin-top: 44px; font-size: 13px; color: #303133 !important; }
.sign-col { flex: 1; }
.sign-cap { margin: 0 0 14px; font-size: 13px; font-weight: 600; color: #303133 !important; }
.sign-seal {
  width: 104px; height: 104px; margin: 0 0 16px 6px;
  display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 2px;
  border: 2px solid #c94a4a; border-radius: 50%; color: #c94a4a !important; transform: rotate(-9deg);
}
.seal-name { padding: 0 10px; font-size: 9px; line-height: 1.15; text-align: center; word-break: break-all; }
.seal-star { font-size: 12px; line-height: 1; }
.seal-txt { font-size: 9px; letter-spacing: 1px; }
.sign-seal--blank {
  border: 1px dashed #d0d3d9; color: #b4b9c2 !important;
  font-size: 12px; letter-spacing: 2px; transform: none;
}
.sign-row { display: flex; gap: 8px; margin: 0 0 10px; font-size: 13px; color: #303133 !important; }
.sign-row span { width: 62px; flex: none; color: #909399 !important; }
.sign-row strong { font-weight: 500; color: #303133 !important; }
/* 空态文案在暗色主题下也是浅色，白底上同样看不见 */
.ct-paper :deep(.el-empty__description p) { color: #909399 !important; }
</style>

<style>
/* 抽屉被 teleport 到 body，scoped 选不中，单独放一段。
   这里的兜底比 scoped 更高一级：暗色主题把 --el-text-color-primary 换成浅色，
   白纸上的标题和表格就全靠继承取到那个值，字直接看不见。 */
.ct-preview-drawer .el-drawer__body { padding: 0 !important; background: #eef1f6 !important; overflow: auto; }
.ct-preview-drawer .ct-paper,
.ct-preview-drawer .ct-paper h1,
.ct-preview-drawer .ct-paper h2,
.ct-preview-drawer .ct-paper h3,
.ct-preview-drawer .ct-paper p,
.ct-preview-drawer .ct-paper strong,
.ct-preview-drawer .ct-paper th,
.ct-preview-drawer .ct-paper td { color: #303133 !important; }
.ct-preview-drawer .ct-paper .paper-code,
.ct-preview-drawer .ct-paper .paper-meta span,
.ct-preview-drawer .ct-paper .el-empty__description p { color: #909399 !important; }
.ct-preview-drawer .ct-paper .paper-table th { background: #f7f8fa !important; }
.ct-preview-drawer .ct-paper .paper-table td { background: #fff !important; }
</style>
