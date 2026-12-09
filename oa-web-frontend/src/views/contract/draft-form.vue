<template>
  <div class="outgoing-document incoming-document application-document" v-loading="loading">
    <main class="outgoing-editor">
      <header class="outgoing-header">
        <h2>合同详情</h2>
        <el-tag effect="plain" type="info" v-if="mode === 'view'">{{ statusLabel(head.status) }}</el-tag>
        <el-tag effect="plain" type="warning" v-else-if="mode === 'edit'">编辑中</el-tag>
        <el-tag effect="plain" type="info" v-else>未提交</el-tag>
      </header>
      <div class="outgoing-meta application-meta">
        <span><small>单据编号</small><strong>{{ head.contract_code || '系统自动生成' }}</strong></span>
        <span><small>申请人</small><strong>{{ head.create_name || me }}</strong></span>
        <span><small>申请日期</small><strong>{{ (head.create_time || today).slice(0, 10) }}</strong></span>
        <span><small>所属单位</small><strong>{{ form.ourParty || '江西总公司' }}</strong></span>
        <span><small>所属部门</small><strong>{{ deptName || '-' }}</strong></span>
      </div>

      <section class="outgoing-section">
        <h3>单据信息</h3>
        <div class="section-caption">基本信息</div>
        <el-form :model="form" label-width="88px" label-position="right" :disabled="mode === 'view'" class="outgoing-form">
          <el-row :gutter="24">
            <el-col :span="6"><el-form-item label="合同编号"><el-input v-model="head.contract_code" disabled placeholder="提交后自动生成" /></el-form-item></el-col>
            <el-col :span="6"><el-form-item label="合同名称" required><el-input v-model="form.contractName" placeholder="请输入合同名称" maxlength="100" /></el-form-item></el-col>
            <el-col :span="6">
              <el-form-item label="合同类型" required>
                <el-select v-model="form.contractType" style="width:100%;" placeholder="请选择合同类型">
                  <el-option v-for="t in CONTRACT_TYPES" :key="t.value" :label="t.label" :value="t.value" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="6">
              <el-form-item label="合同性质" required>
                <el-select v-model="form.contractNature" style="width:100%;" placeholder="请选择合同性质">
                  <el-option label="销售" value="销售" /><el-option label="采购" value="采购" />
                  <el-option label="劳动" value="劳动" /><el-option label="租赁" value="租赁" /><el-option label="合作" value="合作" />
                </el-select>
              </el-form-item>
            </el-col>

            <el-col :span="6">
              <el-form-item label="合同分类">
                <el-select v-model="form.category" style="width:100%;" placeholder="请选择合同分类" clearable>
                  <el-option v-for="t in CONTRACT_TYPES" :key="t.value" :label="t.label" :value="t.label" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="6">
              <el-form-item label="我方主体">
                <el-select v-model="form.ourParty" style="width:100%;">
                  <el-option label="江西总公司" value="江西总公司" /><el-option label="江西分公司" value="江西分公司" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="6">
              <el-form-item label="我方角色">
                <el-radio-group v-model="form.ourRole">
                  <el-radio-button value="A">单方</el-radio-button>
                  <el-radio-button value="B">乙方</el-radio-button>
                </el-radio-group>
              </el-form-item>
            </el-col>
            <el-col :span="6">
              <el-form-item label="对方类型">
                <el-select v-model="form.partnerType" style="width:100%;">
                  <el-option label="客户" value="客户" /><el-option label="供应商" value="供应商" />
                </el-select>
              </el-form-item>
            </el-col>

            <el-col :span="6">
              <el-form-item label="对方单位">
                <el-select v-model="form.partnerId" filterable style="width:100%;" placeholder="请选择主数据信息" @change="onPartnerChange">
                  <el-option v-for="p in partners" :key="p.partner_id" :label="p.partner_name" :value="p.partner_id" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="6"><el-form-item label="统一社会信用代码"><el-input v-model="form.creditCode" placeholder="选择资料后自动带出，可手动调整" /></el-form-item></el-col>
            <el-col :span="6"><el-form-item label="对方联系人"><el-input v-model="form.contactPerson" placeholder="请输入对方联系人" /></el-form-item></el-col>
            <el-col :span="6"><el-form-item label="对方电话"><el-input v-model="form.contactPhone" placeholder="请输入对方联系电话" /></el-form-item></el-col>

            <el-col :span="12"><el-form-item label="对方地址"><el-input v-model="form.address" placeholder="选择资料后自动带出，可手动调整" /></el-form-item></el-col>
            <el-col :span="6"><el-form-item label="合同金额"><el-input-number v-model="form.amount" :min="0" :controls="false" style="width:100%;" placeholder="请输入合同总金额" /></el-form-item></el-col>
            <el-col :span="6">
              <el-form-item label="币种">
                <el-select v-model="form.currency" style="width:100%;">
                  <el-option label="人民币（CNY）" value="CNY" /><el-option label="美元（USD）" value="USD" /><el-option label="欧元（EUR）" value="EUR" />
                </el-select>
              </el-form-item>
            </el-col>

            <el-col :span="6"><el-form-item label="签订日期"><el-date-picker v-model="form.signDate" type="date" value-format="YYYY-MM-DD" style="width:100%;" /></el-form-item></el-col>
            <el-col :span="6"><el-form-item label="生效日期"><el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD" style="width:100%;" /></el-form-item></el-col>
            <el-col :span="6"><el-form-item label="截止日期"><el-date-picker v-model="form.endDate" type="date" value-format="YYYY-MM-DD" style="width:100%;" /></el-form-item></el-col>
            <el-col :span="6">
              <el-form-item label="负责人">
                <el-select v-model="form.ownerId" filterable style="width:100%;" placeholder="选择负责人">
                  <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
                </el-select>
              </el-form-item>
            </el-col>

            <el-col :span="24"><el-form-item label="备注"><el-input v-model="form.remark" type="textarea" :rows="3" placeholder="请输入备注" maxlength="500" show-word-limit /></el-form-item></el-col>
          </el-row>
        </el-form>
      </section>

      <section class="outgoing-section">
        <div class="section-caption">合同明细</div>
        <div class="tbl-ops" v-if="mode !== 'view'">
          <el-button type="primary" size="small" @click="form.details.push({ name: '', spec: '', unit: '', qty: 1, price: 0, remark: '' })">添加明细行</el-button>
        </div>
        <el-table :data="form.details" border size="small" empty-text="暂无数据">
          <el-table-column type="index" label="序号" width="60" align="center" />
          <el-table-column label="项目/产品名称" min-width="200">
            <template #default="{ row }"><el-input v-model="row.name" size="small" :disabled="mode === 'view'" placeholder="项目/产品名称" /></template>
          </el-table-column>
          <el-table-column label="规格型号" min-width="120">
            <template #default="{ row }"><el-input v-model="row.spec" size="small" :disabled="mode === 'view'" /></template>
          </el-table-column>
          <el-table-column label="单位" width="90">
            <template #default="{ row }"><el-input v-model="row.unit" size="small" :disabled="mode === 'view'" /></template>
          </el-table-column>
          <el-table-column label="数量" width="100">
            <template #default="{ row }"><el-input-number v-model="row.qty" size="small" :min="0" :controls="false" :disabled="mode === 'view'" style="width:100%" /></template>
          </el-table-column>
          <el-table-column label="单价" width="120">
            <template #default="{ row }"><el-input-number v-model="row.price" size="small" :min="0" :controls="false" :disabled="mode === 'view'" style="width:100%" /></template>
          </el-table-column>
          <el-table-column label="金额" width="120" align="right">
            <template #default="{ row }">{{ money((Number(row.qty) || 0) * (Number(row.price) || 0)) }}</template>
          </el-table-column>
          <el-table-column label="备注" min-width="120">
            <template #default="{ row }"><el-input v-model="row.remark" size="small" :disabled="mode === 'view'" /></template>
          </el-table-column>
          <el-table-column label="操作" width="70" fixed="right">
            <template #default="{ $index }">
              <el-button v-if="mode !== 'view'" link type="danger" size="small" @click="form.details.splice($index, 1)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <section class="outgoing-section">
        <div class="section-caption">收付款计划</div>
        <div class="tbl-ops" v-if="mode !== 'view'">
          <el-button type="primary" size="small" @click="form.plans.push({ period: '', planAmount: 0, planDate: '', actualAmount: 0, actualDate: '', status: 'PLANNED', remark: '' })">新增计划</el-button>
        </div>
        <el-table :data="form.plans" border size="small" empty-text="暂无数据">
          <el-table-column type="index" label="序号" width="60" align="center" />
          <el-table-column label="期次" width="110">
            <template #default="{ row }"><el-input v-model="row.period" size="small" :disabled="mode === 'view'" placeholder="如：第一期" /></template>
          </el-table-column>
          <el-table-column label="计划金额" width="140">
            <template #default="{ row }"><el-input-number v-model="row.planAmount" size="small" :min="0" :controls="false" :disabled="mode === 'view'" style="width:100%" /></template>
          </el-table-column>
          <el-table-column label="计划日期" width="150">
            <template #default="{ row }"><el-date-picker v-model="row.planDate" size="small" type="date" value-format="YYYY-MM-DD" :disabled="mode === 'view'" style="width:100%" /></template>
          </el-table-column>
          <el-table-column label="实际金额" width="140">
            <template #default="{ row }"><el-input-number v-model="row.actualAmount" size="small" :min="0" :controls="false" :disabled="mode === 'view'" style="width:100%" /></template>
          </el-table-column>
          <el-table-column label="实际日期" width="150">
            <template #default="{ row }"><el-date-picker v-model="row.actualDate" size="small" type="date" value-format="YYYY-MM-DD" :disabled="mode === 'view'" style="width:100%" /></template>
          </el-table-column>
          <el-table-column label="状态" width="100" align="center">
            <template #default="{ row }">
              <el-select v-model="row.status" size="small" :disabled="mode === 'view'">
                <el-option label="未收付" value="PLANNED" /><el-option label="已完成" value="DONE" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="备注" min-width="120">
            <template #default="{ row }"><el-input v-model="row.remark" size="small" :disabled="mode === 'view'" /></template>
          </el-table-column>
          <el-table-column label="操作" width="70" fixed="right">
            <template #default="{ $index }">
              <el-button v-if="mode !== 'view'" link type="danger" size="small" @click="form.plans.splice($index, 1)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <section class="outgoing-section">
        <div class="section-caption">附件信息</div>
        <div class="tbl-ops" v-if="mode !== 'view'">
          <el-upload :show-file-list="false" :http-request="uploadAttachment" multiple>
            <el-button type="primary" size="small" :icon="Upload">上传附件</el-button>
          </el-upload>
        </div>
        <el-table :data="form.attachments" border size="small" empty-text="暂无数据">
          <el-table-column type="index" label="序号" width="60" align="center" />
          <el-table-column prop="fileName" label="文件名" min-width="220" show-overflow-tooltip />
          <el-table-column label="文件大小" width="110">
            <template #default="{ row }">{{ fileSize(row.fileSize) }}</template>
          </el-table-column>
          <el-table-column label="文件类型" width="110">
            <template #default="{ row }">{{ (row.fileName || '').split('.').pop() || '-' }}</template>
          </el-table-column>
          <el-table-column label="上传时间" width="150">
            <template #default="{ row }">{{ (row.uploadTime || '').replace('T', ' ').slice(0, 16) || '-' }}</template>
          </el-table-column>
          <el-table-column label="备注" min-width="120">
            <template #default="{ row }"><el-input v-model="row.remark" size="small" :disabled="mode === 'view'" /></template>
          </el-table-column>
          <el-table-column label="操作" width="110" fixed="right">
            <template #default="{ row, $index }">
              <el-button link type="primary" size="small" @click="downloadFile(row)">下载</el-button>
              <el-button v-if="mode !== 'view'" link type="danger" size="small" @click="form.attachments.splice($index, 1)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <section class="outgoing-section">
        <div class="section-caption">合同正文</div>
        <div class="outgoing-form">
          <el-form label-width="88px" label-position="right" :disabled="mode === 'view'">
            <el-form-item label="合同文件来源" label-width="100px">
              <div class="src-toggle" :class="{ disabled: mode === 'view' }">
                <button type="button" class="src-btn" :class="{ active: form.source === 'TEMPLATE' }" @click="setSource('TEMPLATE')">模版生成</button>
                <button type="button" class="src-btn" :class="{ active: form.source === 'UPLOAD' }" @click="setSource('UPLOAD')">上传已有合同</button>
              </div>
            </el-form-item>
            <el-form-item v-if="form.source === 'TEMPLATE'" label="合同模板">
              <el-button @click="openPicker" :disabled="mode === 'view'">选择合同模板</el-button>
              <span v-if="tplName" class="tpl-chosen">{{ tplName }}</span>
            </el-form-item>
            <div class="tpl-hint">选择带 Word 源文件的模板，填写可填项后生成高保真正文，再点击「打开合同文件链接」在线编辑</div>
            <el-form-item label="合同文件">
              <el-upload v-if="form.source === 'UPLOAD' && mode !== 'view'" :show-file-list="false" :http-request="uploadContractFile" accept=".doc,.docx,.pdf">
                <el-button type="primary" plain :icon="Upload">上传合同文件</el-button>
              </el-upload>
              <el-link v-if="hasContractFile" type="primary" style="margin-left: 10px" @click="openContractFile">打开合同文件链接</el-link>
              <el-tag v-if="hasContractFile && form.source === 'UPLOAD' && mode !== 'view'" closable style="margin-left: 10px" @close="removeContractFile">{{ contractFileName }}</el-tag>
              <span v-if="!hasContractFile" class="file-empty">请生成或上传合同文件</span>
            </el-form-item>
            <div v-if="form.source === 'TEMPLATE' && form.content" class="content-doc">
              <pre>{{ form.content }}</pre>
            </div>
          </el-form>
        </div>
      </section>
    </main>

    <footer class="outgoing-actions">
      <template v-if="mode !== 'view'">
        <el-button type="primary" @click="save(true)">提 交</el-button>
        <el-button @click="save(false)">保 存</el-button>
      </template>
      <el-button @click="close">关 闭</el-button>
    </footer>

    <!-- 选择合同模板 -->
    <el-dialog v-model="pickerVisible" title="选择合同模板" width="900px" top="6vh" append-to-body>
      <div class="picker-bar">
        <el-input v-model="pk.keyword" placeholder="搜索模板名称" clearable style="width: 200px" @keyup.enter="loadTemplates" />
        <el-select v-model="pk.type" placeholder="合同类型" clearable style="width: 150px" @change="loadTemplates">
          <el-option v-for="t in CONTRACT_TYPES" :key="t.value" :label="t.label" :value="t.value" />
        </el-select>
        <el-button @click="pk.keyword = ''; pk.type = ''; loadTemplates()">重 置</el-button>
        <el-button style="margin-left:auto" :icon="Refresh" @click="loadTemplates">刷 新</el-button>
      </div>
      <div class="picker-tabs">
        <span class="type-tab" :class="{ active: !pk.type }" @click="pk.type = ''; loadTemplates()">全部({{ pk.stats.total || 0 }})</span>
        <span v-for="t in pkTabs" :key="t.type" class="type-tab" :class="{ active: pk.type === t.type }" @click="pk.type = t.type; loadTemplates()">
          {{ t.label }}({{ t.count }})
        </span>
      </div>
      <div class="picker-grid" v-loading="pk.loading">
        <div v-for="t in pk.list" :key="t.tpl_id" class="tpl-card">
          <div class="thumb">
            <span class="thumb-tag">{{ typeLabel(t.contract_type) }}</span>
            <div class="doc-preview">
              <div class="doc-title">{{ t.content ? t.content.split('\n')[0] : t.tpl_name }}</div>
              <div class="doc-lines"><span v-for="n in 5" :key="n" :style="{ width: (88 - n * 9) + '%' }" /></div>
            </div>
          </div>
          <div class="card-body">
            <div class="tpl-name">{{ t.tpl_name }}</div>
            <div class="tpl-meta">{{ t.category || typeLabel(t.contract_type) }} · v{{ t.version }} · 引用 {{ t.ref_count }}</div>
            <div class="tpl-desc">{{ t.description || '暂无说明' }}</div>
          </div>
          <div class="card-ops picker-ops">
            <el-button size="small" @click="previewTpl(t)">预 览</el-button>
            <el-button type="primary" size="small" @click="chooseTpl(t)">选 用</el-button>
          </div>
        </div>
        <el-empty v-if="!pk.list.length && !pk.loading" description="暂无模板" style="grid-column: 1 / -1" />
      </div>
    </el-dialog>

    <!-- 模板预览 -->
    <el-dialog v-model="pkPreviewVisible" :title="`模板预览 - ${pkPreviewRow?.tpl_name || ''}`" width="720px" top="6vh" append-to-body>
      <div class="preview-doc">
        <h3>{{ pkPreviewRow?.tpl_name }}</h3>
        <pre>{{ pkPreviewRow?.content || '（暂无正文内容）' }}</pre>
      </div>
      <template #footer>
        <el-button @click="pkPreviewVisible = false">关 闭</el-button>
        <el-button type="primary" @click="pkPreviewVisible = false; chooseTpl(pkPreviewRow)">选 用</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Upload, Refresh } from '@element-plus/icons-vue'
import {
  ctDocsApi, ctDocApi, ctDocAddApi, ctDocUpdateApi, ctDocSubmitApi, ctRenderApi, ctTemplatesApi,
  CONTRACT_TYPES, statusLabel, typeLabel
} from '@/api/contract'
import { pmsPartnersApi } from '@/api/rdm'
import { userOptionsApi } from '@/api/system'
import { fileUploadApi, fileDownloadApi } from '@/api/file'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const contractId = ref(route.query.id ? Number(route.query.id) : null)
const mode = ref(route.query.mode === 'view' ? 'view' : route.query.id && route.query.mode !== 'create' ? 'edit' : 'create')

const loading = ref(false)
const rendering = ref(false)
const users = ref([])
const partners = ref([])
const me = ref(userStore.userInfo?.userRealname || userStore.userInfo?.userName || '')
const deptName = computed(() => userStore.userInfo?.deptName || '')
const today = new Date().toISOString().slice(0, 10)
const head = reactive({ contract_code: '', status: '', create_name: '', create_time: '' })

const form = reactive({
  contractName: '', contractType: '', contractNature: '', category: '',
  ourParty: '江西总公司', ourRole: 'A', partnerId: null, partnerName: '', partnerType: '客户',
  creditCode: '', contactPerson: '', contactPhone: '', address: '',
  amount: null, currency: 'CNY', signDate: '', startDate: '', endDate: '', ownerId: null,
  remark: '', source: 'TEMPLATE', tplId: null, content: '', contractFileId: null,
  details: [], plans: [], attachments: []
})

/* 模板选择弹窗 */
const tplName = ref('')
const pickerVisible = ref(false)
const pk = reactive({ keyword: '', type: '', list: [], stats: {}, loading: false })
const pkPreviewVisible = ref(false)
const pkPreviewRow = ref(null)
const pkTabs = computed(() => CONTRACT_TYPES
  .map(t => ({ type: t.value, label: t.label, count: pk.stats[t.value] || 0 }))
  .filter(t => t.count > 0))

async function loadTemplates() {
  pk.loading = true
  try {
    const res = await ctTemplatesApi({ keyword: pk.keyword || undefined, type: pk.type || undefined }).catch(e => {
      console.error('加载合同模板失败', e)
      return null
    })
    pk.list = res?.list || []
    pk.stats = res?.stats || {}
  } finally {
    pk.loading = false
  }
}

function openPicker() {
  pickerVisible.value = true
  if (!pk.list.length) loadTemplates()
}

function previewTpl(t) {
  pkPreviewRow.value = t
  pkPreviewVisible.value = true
}

async function chooseTpl(t) {
  form.tplId = t.tpl_id
  tplName.value = t.tpl_name || ''
  pickerVisible.value = false
  pkPreviewVisible.value = false
  await generate()
}

async function generate() {
  if (!form.tplId) return
  rendering.value = true
  try {
    const res = await ctRenderApi({ tplId: form.tplId, ...snapshot() }).catch(() => null)
    if (res?.content) {
      form.content = res.content
      form.source = 'TEMPLATE'
      ElMessage.success(`已按模板「${res.tplName}」生成合同正文`)
    }
  } finally {
    rendering.value = false
  }
}

async function onTplSelect() {
  await generate()
}

function setSource(v) {
  if (form.source === v) return
  form.source = v
  if (v === 'UPLOAD') {
    form.tplId = null
    form.content = ''
  } else if (v === 'TEMPLATE' && form.tplId && !form.content) {
    generate()
  }
}

/* 合同文件（上传已有合同） */
const contractFileName = computed(() => (form.attachments.find(a => a.isContract) || {}).fileName || '')

async function uploadContractFile(opt) {
  const res = await fileUploadApi(opt.file)
  form.contractFileId = res.fileId
  form.attachments = form.attachments.filter(a => !a.isContract)
    .concat([{ fileId: res.fileId, fileName: res.fileName, fileSize: res.fileSize, uploadTime: new Date().toISOString(), isContract: true }])
  form.source = 'UPLOAD'
  ElMessage.success('合同文件已上传')
}

function removeContractFile() {
  form.contractFileId = null
  form.attachments = form.attachments.filter(a => !a.isContract)
}

/* 是否已有合同文件：上传来源看文件，模板来源看已生成正文 */
const hasContractFile = computed(() =>
  form.source === 'UPLOAD' ? !!form.contractFileId : !!form.content)

/* 打开合同文件链接：上传的走文件服务，模板生成的把正文包装成 Word 可打开的文档 */
function openContractFile() {
  if (form.source === 'UPLOAD') {
    if (form.contractFileId) fileDownloadApi(form.contractFileId)
    return
  }
  if (!form.content) return
  const head = form.contractName ? `${form.contractName}\n\n` : ''
  const html = `<html xmlns:o="urn:schemas-microsoft-com:office:office" xmlns:w="urn:schemas-microsoft-com:office:word"><head><meta charset="utf-8"></head><body><pre style="font-family:宋体;font-size:12pt;white-space:pre-wrap">${head}${form.content.replace(/</g, '&lt;')}</pre></body></html>`
  const url = URL.createObjectURL(new Blob(['\ufeff' + html], { type: 'application/msword' }))
  window.open(url, '_blank')
  setTimeout(() => URL.revokeObjectURL(url), 60_000)
}

/* 附件 */
async function uploadAttachment(opt) {
  const res = await fileUploadApi(opt.file)
  form.attachments = form.attachments.concat([{ fileId: res.fileId, fileName: res.fileName, fileSize: res.fileSize, uploadTime: new Date().toISOString() }])
  ElMessage.success('附件已上传')
}

function downloadFile(row) {
  if (row.fileId) fileDownloadApi(row.fileId)
}

function fileSize(v) {
  if (!v) return '-'
  const n = Number(v)
  if (n > 1048576) return (n / 1048576).toFixed(2) + ' MB'
  if (n > 1024) return (n / 1024).toFixed(1) + ' KB'
  return n + ' B'
}

/* 对方单位带出主数据 */
async function onPartnerChange(id) {
  const p = partners.value.find(x => x.partner_id === id)
  form.partnerName = p?.partner_name || ''
  form.creditCode = p?.credit_code || ''
  form.contactPerson = p?.contact || ''
  form.contactPhone = p?.phone || ''
  form.address = p?.address || ''
}

const money = (v) => Number(v || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

function snapshot() {
  return {
    contractName: form.contractName, ourParty: form.ourParty, partnerName: form.partnerName,
    amount: form.amount, startDate: form.startDate, endDate: form.endDate, address: form.address
  }
}

function payload() {
  return {
    contractName: form.contractName, contractType: form.contractType, contractNature: form.contractNature,
    category: form.category || null, ourParty: form.ourParty, ourRole: form.ourRole,
    partnerId: form.partnerId || null, partnerName: form.partnerName || null, partnerType: form.partnerType,
    creditCode: form.creditCode || null, contactPerson: form.contactPerson || null, contactPhone: form.contactPhone || null,
    address: form.address || null, amount: form.amount, currency: form.currency,
    signDate: form.signDate || null, startDate: form.startDate || null, endDate: form.endDate || null,
    ownerId: form.ownerId || null, remark: form.remark || null,
    source: form.source, tplId: form.tplId || null, content: form.source === 'TEMPLATE' ? (form.content || null) : null,
    details: form.details.filter(d => d.name),
    plans: form.plans.filter(p => p.period || Number(p.planAmount) > 0),
    attachments: form.attachments.map(a => ({ fileId: a.fileId, fileName: a.fileName, fileSize: a.fileSize, uploadTime: a.uploadTime, remark: a.remark || '', isContract: !!a.isContract }))
  }
}

function validate() {
  if (!form.contractName) return '请填写合同名称'
  if (!form.contractType) return '请选择合同类型'
  if (!form.contractNature) return '请选择合同性质'
  return null
}

async function save(submit) {
  const err = validate()
  if (err) return ElMessage.warning(err)
  loading.value = true
  try {
    let id = contractId.value
    if (id && mode.value === 'edit') {
      await ctDocUpdateApi(id, payload())
    } else if (id) {
      return
    } else {
      const res = await ctDocAddApi(payload())
      id = res?.contractId ?? res
      contractId.value = id
      mode.value = 'edit'
    }
    if (submit) {
      const res = await ctDocSubmitApi(id)
      const pid = res?.processId
      ElMessage.success(pid ? `合同已提交，进入审批流程（流程号 ${pid}）` : '合同已提交，进入签署中')
    } else {
      ElMessage.success('已保存草稿')
    }
    close()
  } finally {
    loading.value = false
  }
}

function close() { router.push('/contract/list') }

async function loadAll() {
  loading.value = true
  try {
    users.value = await userOptionsApi().catch(() => []) || []
    partners.value = await pmsPartnersApi().catch(() => []) || []
    const tplId = route.query.tplId
    if (contractId.value) {
      const d = await ctDocApi(contractId.value) || {}
      Object.assign(head, {
        contract_code: d.contract_code, status: d.status, create_name: d.create_name || '', create_time: d.create_time || ''
      })
      tplName.value = d.tpl_name || ''
      Object.assign(form, {
        contractName: d.contract_name || '', contractType: d.contract_type || '', contractNature: d.contract_nature || '',
        category: d.category || '', ourParty: d.our_party || '江西总公司', ourRole: d.our_role || 'A',
        partnerId: d.partner_id || null, partnerName: d.partner_name || '', partnerType: d.partner_type || '客户',
        creditCode: d.credit_code || '', contactPerson: d.contact_person || '', contactPhone: d.contact_phone || '',
        address: d.address || '', amount: d.amount != null ? Number(d.amount) : null, currency: d.currency || 'CNY',
        signDate: d.sign_date || '', startDate: d.start_date || '', endDate: d.end_date || '', ownerId: d.owner_id,
        remark: d.remark || '', source: d.source || 'TEMPLATE', tplId: d.tpl_id || null, content: d.content || '',
        details: (d.details || []).map(x => ({ ...x })),
        plans: (d.plans || []).map(x => ({ ...x })),
        attachments: (d.attachments || []).map(x => ({ ...x }))
      })
      if (mode.value === 'create') mode.value = 'edit'
    } else if (tplId) {
      // 从模板库「起草」进入：预选模板并生成正文
      form.ownerId = userStore.userInfo?.userId ?? null
      form.tplId = Number(tplId)
      await generate()
    } else {
      form.ownerId = userStore.userInfo?.userId ?? null
    }
  } finally {
    loading.value = false
  }
}

onMounted(loadAll)
</script>

<style scoped>
/* ===== 与请假申请单同一套单据样式 ===== */
.outgoing-document { min-height: calc(100vh - 160px); background: #fff; border: 1px solid #e5eaf2; color: #334155; }
.outgoing-editor { box-sizing: border-box; width: 100%; max-width: 1280px; margin: 0 auto; padding: 32px 48px 56px; }
.outgoing-header { display: flex; align-items: center; justify-content: center; position: relative; min-height: 34px; }
.outgoing-header h2 { margin: 0; font-size: 20px; font-weight: 600; color: #26364b; }
.outgoing-header .el-tag { position: absolute; right: 0; }
.outgoing-meta { display: flex; flex-wrap: wrap; gap: 12px 42px; margin: 18px 0 26px; font-size: 13px; color: #465568; }
.outgoing-meta span { display: inline-flex; min-width: 0; align-items: center; }
.outgoing-meta small { color: #465568; font-size: 13px; line-height: 20px; }
.outgoing-meta small::after { content: '：'; }
.outgoing-meta strong { overflow: hidden; color: #465568; font-size: 13px; font-weight: 400; line-height: 20px; text-overflow: ellipsis; white-space: nowrap; }
.outgoing-section { position: relative; padding: 0 0 12px; }
.outgoing-section h3 { margin: 0 0 24px; padding: 0 0 13px; border-bottom: 2px solid #bbd9ff; color: #3b4a5d; font-size: 15px; }
.section-caption { display: flex; align-items: center; gap: 8px; margin: 0 auto 18px; color: #1677d9; font-size: 15px; font-weight: 600; }
.section-caption::before { width: 4px; height: 15px; border-radius: 2px; background: #1677d9; content: ''; }
.outgoing-form { max-width: 1080px; margin: 0 auto; padding: 0; }
.outgoing-form :deep(.el-row) { row-gap: 2px; }
.outgoing-form :deep(.el-form-item) { margin-bottom: 22px; }
.outgoing-form :deep(.el-form-item__label) { padding-right: 14px; color: #4b5b70; font-weight: 500; }
.outgoing-form :deep(.el-input__wrapper),
.outgoing-form :deep(.el-select__wrapper),
.outgoing-form :deep(.el-input-number .el-input__wrapper) { min-height: 40px; }
.outgoing-form :deep(.el-form-item__content > .el-input-number) { width: auto !important; min-width: 0; flex: 1; }
.outgoing-form :deep(.el-textarea__inner) { padding: 12px 14px; line-height: 1.7; }

.tbl-ops { display: flex; justify-content: flex-end; margin-bottom: 10px; max-width: 1080px; margin-left: auto; margin-right: auto; }
.outgoing-section :deep(.el-table) { max-width: 1080px; margin: 0 auto; }
.tpl-hint { color: #909399; font-size: 12px; margin: -14px 0 14px 88px; max-width: 992px; }
/* 合同文件来源分段切换（仿截图） */
.src-toggle { display: inline-flex; border-radius: 4px; overflow: hidden; border: 1px solid #dcdfe6; }
.src-btn { border: none; outline: none; cursor: pointer; padding: 0 22px; height: 32px; font-size: 14px; background: #fff; color: #606266; }
.src-btn + .src-btn { border-left: 1px solid #dcdfe6; }
.src-btn.active { background: #1677d9; color: #fff; font-weight: 600; }
.src-toggle.disabled { opacity: .6; pointer-events: none; }
.tpl-chosen { margin-left: 12px; color: #1677d9; font-size: 14px; }
.file-empty { color: #909399; margin-left: 10px; font-size: 14px; }
.content-doc { max-width: 1080px; margin: 0 auto 20px; background: #fafafa; border: 1px solid #e4e7ed; border-radius: 6px; padding: 18px 22px; max-height: 420px; overflow: auto; }
.content-doc pre { white-space: pre-wrap; font-family: inherit; font-size: 13px; color: #4b5b70; line-height: 1.9; margin: 0; }

/* 模板选择弹窗 */
.picker-bar { display: flex; align-items: center; gap: 10px; margin-bottom: 12px; }
.picker-tabs { display: flex; gap: 4px; margin-bottom: 14px; border-bottom: 1px solid #e4e7ed; }
.type-tab { position: relative; padding: 8px 12px; font-size: 13px; color: #606266; cursor: pointer; }
.type-tab.active { color: var(--el-color-primary); font-weight: 600; }
.type-tab.active::after { content: ''; position: absolute; left: 8px; right: 8px; bottom: -1px; height: 2px; background: var(--el-color-primary); }
.picker-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; max-height: 55vh; overflow: auto; }
@media (max-width: 1100px) { .picker-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
.tpl-card { background: transparent; border: 0; border-radius: 0; overflow: hidden; display: flex; flex-direction: column; }
.tpl-card:hover { box-shadow: 0 4px 14px rgba(0, 0, 0, .08); }
.thumb { position: relative; height: 120px; background: #f7f8fa; display: flex; align-items: center; justify-content: center; overflow: hidden; }
.thumb-tag { position: absolute; top: 8px; left: 8px; z-index: 1; font-size: 12px; padding: 1px 8px; border-radius: 3px; background: var(--el-color-primary); color: #fff; }
.doc-preview { width: 130px; background: #fff; border: 1px solid #e4e7ed; box-shadow: 0 2px 8px rgba(0, 0, 0, .06); padding: 10px 9px; margin-top: 12px; }
.doc-title { font-size: 11px; font-weight: 600; color: #303133; text-align: center; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; margin-bottom: 7px; }
.doc-lines span { display: block; height: 4px; background: #eef1f6; border-radius: 2px; margin: 4px auto; }
.card-body { padding: 9px 11px 3px; }
.tpl-name { font-size: 13px; font-weight: 600; color: #303133; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tpl-meta { font-size: 12px; color: #909399; margin-top: 2px; }
.tpl-desc { font-size: 12px; color: #909399; margin-top: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.card-ops { display: flex; justify-content: space-around; padding: 6px 8px 8px; }
.picker-ops { margin-top: auto; }
.preview-doc { max-height: 60vh; overflow: auto; background: #fafafa; border: 1px solid #e4e7ed; border-radius: 6px; padding: 18px 22px; }
.preview-doc h3 { text-align: center; color: #303133; margin: 0 0 12px; }
.preview-doc pre { white-space: pre-wrap; font-family: inherit; font-size: 13px; color: #4b5b70; line-height: 1.9; margin: 0; }

.outgoing-actions { position: sticky; bottom: 0; z-index: 2; display: flex; justify-content: center; gap: 10px; padding: 12px; border-top: 1px solid #e4eaf1; background: rgba(255, 255, 255, .96); box-shadow: 0 -3px 12px rgba(30, 55, 80, .06); }
.outgoing-actions .el-button { min-width: 72px; }
@media (max-width: 720px) { .outgoing-editor { padding: 16px 12px 26px; } .outgoing-meta { gap: 8px 16px; } }
</style>
