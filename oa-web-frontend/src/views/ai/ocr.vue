<!--
  演示功能6：AI 图像识别（票据/发票/截图 → 文本）+ 文档解析（PDF/Word/Excel → 文本）
  两个入口共用一个页面，靠「或解析文档」分隔：
    ①图片识别：前端把图片读成 base64 直接发给 /api/ai/vision/recognize（图片不落服务器）；
    ②文档解析：把文件读成 base64 发给 /api/ai/document/parse，文本型文档直接抽字，
      扫描件后端会退回视觉模型识别；解析结果拿到 documentId 后可带进 AI 助手继续处理。
  右侧配置面板只有具备视觉模型管理权限的人（capabilities.visionManage）才可见。
-->
<template>
  <div class="ocr-page">
    <!-- 页头：标题 + 视觉模型状态标签（未配置显示警告，已配置显示模型名） -->
    <header class="page-head">
      <div class="page-title">
        <h1>AI 图像识别</h1>
        <p>上传票据、发票、单据或文字截图，识别成可复制的文本</p>
      </div>
      <el-tag v-if="!config.ready" type="warning" size="small">视觉模型未配置</el-tag>
      <el-tag v-else type="success" size="small">{{ config.model }}</el-tag>
    </header>

    <div class="ocr-body">
      <!-- 左栏：图片识别 + 文档解析两个工作区 -->
      <section class="work-panel">
        <!-- 图片投放区：整块可点，选中后把预览图替换掉空态；hidden 的 input 才是真正的文件选择器 -->
        <div class="drop-area" :class="{ filled: preview }" @click="triggerPick">
          <img v-if="preview" :src="preview" alt="预览" class="preview" />
          <div v-else class="empty">
            <el-icon><Picture /></el-icon>
            <p>点击选择图片</p>
            <small>支持 JPG / PNG，最大 {{ config.maxImageMb || 5 }}MB</small>
          </div>
          <input ref="fileInput" type="file" accept="image/*" hidden @change="onFileChange" />
        </div>

        <!-- 已选图时给一个移除入口，方便换图；没选图时不占位 -->
        <div v-if="preview" class="image-actions">
          <el-button link type="danger" size="small" @click="clearImage">移除</el-button>
        </div>

        <!-- 识别要求：可留空走默认提示（票据类会按「字段：值」列出），限 1000 字 -->
        <el-input v-model="prompt" type="textarea" resize="none" :autosize="{ minRows: 2, maxRows: 4 }"
          :maxlength="1000" placeholder="识别要求（可留空：默认识别全部内容，票据类按「字段：值」列出）" />

        <!-- 运行行：左侧隐私说明（图片只用于本次识别），右侧识别按钮，未选图时禁用 -->
        <div class="run-row">
          <span class="tip">图片不会保存到服务器，仅用于本次识别</span>
          <el-button type="primary" :icon="MagicStick" :loading="recognizing" :disabled="!preview" @click="recognize">开始识别</el-button>
        </div>

        <!-- 识别中的等待提示（视觉模型是同步请求，几秒到十几秒） -->
        <div v-if="recognizing" class="running-tip"><span class="spinner" />正在识别，请稍候…</div>

        <!-- 识别结果：头部带模型名/耗时/复制按钮，正文原样保留换行 -->
        <article v-if="result" class="result-card">
          <div class="result-head">
            <b>识别结果</b>
            <small>{{ result.model }} · {{ (result.durationMs / 1000).toFixed(1) }}s</small>
            <el-button link size="small" :icon="CopyDocument" @click="copyResult">复制</el-button>
          </div>
          <pre class="result-text">{{ result.content }}</pre>
        </article>

        <!-- 分隔线：下面是文档解析入口，和图片识别互不影响 -->
        <div class="doc-divider"><span>或解析文档</span></div>
        <!-- 文档投放区：选中后显示文件名，未选时显示支持的格式与解析策略说明 -->
        <div class="doc-area" :class="{ filled: docFile }" @click="triggerDocPick">
          <div v-if="docFile" class="doc-file">
            <el-icon><Document /></el-icon>
            <span>{{ docFile.name }}</span>
          </div>
          <div v-else class="empty">
            <el-icon><Document /></el-icon>
            <p>点击选择 PDF / Word / Excel 文档</p>
            <small>文本型文档直接提取文字，扫描件走视觉模型识别</small>
          </div>
          <input ref="docInput" type="file" accept=".pdf,.docx,.xlsx" hidden @change="onDocChange" />
        </div>
        <!-- 解析运行行：说明结果可拿 documentId 去 AI 助手继续处理，右侧「开始解析」 -->
        <div v-if="docFile" class="run-row">
          <span class="tip">解析结果可在 AI 助手对话中引用 documentId 继续处理</span>
          <el-button type="primary" :icon="MagicStick" :loading="parsing" @click="parseDoc">开始解析</el-button>
        </div>
        <!-- 文档解析结果：展示文件类型、抽取方式（文本提取/视觉识别）、字数，并给「用于AI对话」快捷入口 -->
        <article v-if="docResult" class="result-card">
          <div class="result-head">
            <b>文档解析结果</b>
            <small>{{ docResult.fileType }} · {{ docResult.extractMode === 'TEXT' ? '文本提取' : '视觉识别' }} · {{ docResult.charCount }}字</small>
            <el-button link size="small" type="success" @click="useDocInChat">用于AI对话</el-button>
            <el-button link size="small" :icon="CopyDocument" @click="copyDocResult">复制</el-button>
          </div>
          <pre class="result-text">{{ docResult.text }}</pre>
        </article>
      </section>

      <!-- 右栏：仅管理员可见的视觉模型配置 + 模型档位说明 -->
      <aside v-if="canManage" class="side-panel">
        <div class="panel-block">
          <h2>视觉模型配置</h2>
          <!-- 明确区分「文本模型」与「视觉模型」，避免用户以为改这里会影响对话 -->
          <p class="hint">对话与工具调用走文本模型（如 glm-4-flash）；只有图片识别走这里配置的视觉模型，两者互不影响。</p>
          <!-- 接口地址 / 模型名 / 密钥 / 图片上限四项配置，密钥留空表示不修改 -->
          <label><span>接口地址</span>
            <el-input v-model="visionConfig.baseUrl" size="small" placeholder="https://open.bigmodel.cn/api/paas/v4" /></label>
          <label><span>模型名称</span>
            <el-input v-model="visionConfig.model" size="small" placeholder="glm-5.3-flash" /></label>
          <label><span>API Key</span>
            <el-input v-model="visionApiKey" size="small" type="password" show-password
              :placeholder="config.apiKeyHint ? '已配置 ' + config.apiKeyHint + '，留空保持不变' : '视觉模型 API Key'" /></label>
          <label><span>图片上限</span>
            <el-input-number v-model="visionConfig.maxImageMb" :min="1" :max="20" size="small" /></label>
          <!-- 三个操作：清除密钥（危险操作放最左）、连接测试、保存 -->
          <div class="config-actions">
            <el-button link size="small" type="danger" @click="clearKey">清除密钥</el-button>
            <el-button size="small" :loading="testing" @click="testConnection">连接测试</el-button>
            <el-button type="primary" size="small" :loading="saving" @click="saveConfig">保存</el-button>
          </div>
          <!-- 连接测试结果：成功绿、失败红，附带耗时 -->
          <p v-if="testResult" class="test-result" :class="testResult.ok ? 'ok' : 'fail'">
            {{ testResult.message }}<span>（{{ testResult.durationMs }}ms）</span>
          </p>
        </div>
        <div class="panel-block">
          <h2>推荐档位</h2>
          <!-- 档位说明纯文案，价格以官网为准，避免用户按这里的数字做预算 -->
          <ul class="rule-list">
            <li><code>glm-5.3-flash</code> 0.8 / 2.8 元，支持浏览器本地图片直接识别，当前推荐</li>
            <li><code>glm-4.6v-flash</code> 免费档，但高峰期常返回「访问量过大」</li>
            <li><code>glm-ocr</code> 更便宜（0.2 元），但只接受图片 URL，不支持本地上传</li>
            <li>价格以智谱官网为准，随时可能调整</li>
          </ul>
        </div>
      </aside>
    </div>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { CopyDocument, Document, MagicStick, Picture } from '@element-plus/icons-vue'
// 视觉识别、文档解析、能力查询、配置读写五类接口统一走 @/api/ai
import {
  aiCapabilitiesApi, aiVisionConfigApi, aiVisionRecognizeApi, aiVisionSaveConfigApi, aiVisionTestApi, aiDocumentParseApi
} from '@/api/ai'
import { useRouter } from 'vue-router'

const router = useRouter()

/* ---------- 文档解析状态：选中的文件、解析中、解析结果 ---------- */
const fileInput = ref(null)
const docInput = ref(null)
const docFile = ref(null)
const parsing = ref(false)
const docResult = ref(null)
/* ---------- 图片识别状态：预览图、base64 原文、识别要求、识别中、识别结果 ---------- */
const preview = ref('')
const imageData = ref('')
const prompt = ref('')
const recognizing = ref(false)
const result = ref(null)
/* ---------- 右侧配置状态：是否有管理权限、当前配置、编辑中的配置、待保存的密钥与两个 loading ---------- */
const canManage = ref(false)
const config = ref({ ready: false, maxImageMb: 5, model: '', apiKeyHint: '' })
const visionConfig = reactive({ baseUrl: '', model: '', maxImageMb: 5 })
const visionApiKey = ref('')
const saving = ref(false)
const testing = ref(false)
const testResult = ref(null)

/* 触发隐藏的图片选择器（投放区点击时调） */
function triggerPick() { fileInput.value?.click() }

/* 选图回调：先按配置的上限校验体积，再读成 base64 同时用于预览与提交；读完清空 input 以便重复选同一张图 */
function onFileChange(event) {
  const file = event.target.files?.[0]
  if (!file) return
  // 上限来自后端配置（默认 5MB），换算成字节比较
  const limit = (config.value.maxImageMb || 5) * 1024 * 1024
  if (file.size > limit) {
    ElMessage.error(`图片超过 ${config.value.maxImageMb || 5}MB，请压缩后重试`)
    return
  }
  // FileReader 异步读取，读完后同时灌给预览与提交用的 imageData
  const reader = new FileReader()
  reader.onload = () => {
    imageData.value = reader.result
    preview.value = reader.result
    // 换图后旧的识别结果作废，避免看着新图读旧结果
    result.value = null
  }
  reader.readAsDataURL(file)
  // 清空 input 的 value，否则再次选同一张图不会触发 change
  event.target.value = ''
}

/* 移除已选图片：预览、base64、结果一起清掉，回到空态 */
function clearImage() {
  preview.value = ''
  imageData.value = ''
  result.value = null
}

/* 开始识别：没图或正在识别时直接返回；请求失败只提示，不改变已有状态 */
async function recognize() {
  if (!imageData.value || recognizing.value) return
  recognizing.value = true
  result.value = null
  try {
    // prompt 允许为空，后端会用默认提示词
    result.value = await aiVisionRecognizeApi({
      image: imageData.value,
      prompt: prompt.value.trim()
    })
  } catch (error) {
    ElMessage.error(error.message || '识别失败')
  } finally { recognizing.value = false }
}

/* 复制识别结果：浏览器禁止剪贴板时退化为提示用户手动选中复制 */
async function copyResult() {
  try {
    await navigator.clipboard.writeText(result.value?.content || '')
    ElMessage.success('已复制')
  } catch { ElMessage.warning('复制失败，请手动选中复制') }
}

/* 触发隐藏的文档选择器 */
function triggerDocPick() { docInput.value?.click() }

/* 选文档回调：前端先卡 10MB 体积上限（后端另有解析能力校验），选中后清空上一次结果 */
function onDocChange(event) {
  const file = event.target.files?.[0]
  if (!file) return
  // 文档比图片大得多，这里放宽到 10MB
  if (file.size > 10 * 1024 * 1024) {
    ElMessage.error('文档超过 10MB，请压缩后重试')
    event.target.value = ''
    return
  }
  docFile.value = file
  docResult.value = null
  event.target.value = ''
}

/* 解析文档：先本地读成 base64（用 Promise 包一层方便 try/catch），再连文件名一起提交给后端 */
async function parseDoc() {
  if (!docFile.value || parsing.value) return
  parsing.value = true
  docResult.value = null
  try {
    const content = await new Promise((resolve, reject) => {
      const reader = new FileReader()
      reader.onload = () => resolve(reader.result)
      reader.onerror = () => reject(new Error('读取文件失败'))
      reader.readAsDataURL(docFile.value)
    })
    // 后端按后缀决定抽取方式（文本型直接抽字，扫描件转视觉模型）
    docResult.value = await aiDocumentParseApi({ fileName: docFile.value.name, content })
  } catch (error) {
    ElMessage.error(error.message || '文档解析失败')
  } finally { parsing.value = false }
}

/* 复制解析出的正文 */
async function copyDocResult() {
  try {
    await navigator.clipboard.writeText(docResult.value?.text || '')
    ElMessage.success('已复制')
  } catch { ElMessage.warning('复制失败，请手动选中复制') }
}

/* 带着文档去对话：把 documentId 拼成一句提示词复制到剪贴板，再跳到 AI 助手，用户粘贴即可继续 */
async function useDocInChat() {
  if (!docResult.value) return
  // 提示词里明确让模型调 parseDocument，避免它以为要重新上传文件
  const text = `我上传了文档「${docResult.value.fileName}」（documentId: ${docResult.value.documentId}），请用 parseDocument 读取内容并帮我：\n`
  try { await navigator.clipboard.writeText(text) } catch { /* 剪贴板不可用时仍跳转 */ }
  ElMessage.success('提示词已复制，粘贴到 AI 助手即可继续处理')
  router.push('/ai/assistant')
}

/* 读取视觉模型配置：回填表单三项（密钥不回传，只回 apiKeyHint 提示已有值） */
async function loadConfig() {
  config.value = await aiVisionConfigApi()
  visionConfig.baseUrl = config.value.baseUrl || ''
  visionConfig.model = config.value.model || ''
  visionConfig.maxImageMb = config.value.maxImageMb || 5
}

/* 保存配置：clearKey 为 true 时只提交清除标记；密钥留空表示不修改，避免把掩码写回库 */
async function saveConfig(clearKey = false) {
  saving.value = true
  try {
    const payload = {
      baseUrl: visionConfig.baseUrl,
      model: visionConfig.model,
      maxImageMb: visionConfig.maxImageMb
    }
    if (clearKey) payload.clearApiKey = true
    else if (visionApiKey.value.trim()) payload.apiKey = visionApiKey.value.trim()
    await aiVisionSaveConfigApi(payload)
    // 保存成功后清空输入框里的明文密钥，并重新拉配置刷新提示
    visionApiKey.value = ''
    ElMessage.success('配置已保存')
    await loadConfig()
  } catch (error) {
    ElMessage.error(error.message || '保存配置失败')
  } finally { saving.value = false }
}

/* 清除密钥：先本地清空提示，再走带 clearApiKey 的保存，让后端把库里密钥删掉 */
function clearKey() {
  visionApiKey.value = ''
  config.value.apiKeyHint = ''
  saveConfig(true)
}

/* 连接测试：用当前表单值（含未保存的密钥）打一次探测请求，失败也转成统一结构展示 */
async function testConnection() {
  testing.value = true
  testResult.value = null
  try {
    const payload = { baseUrl: visionConfig.baseUrl, model: visionConfig.model, maxImageMb: visionConfig.maxImageMb }
    if (visionApiKey.value.trim()) payload.apiKey = visionApiKey.value.trim()
    testResult.value = await aiVisionTestApi(payload)
  } catch (error) {
    testResult.value = { ok: false, message: error.message || '连接失败', durationMs: 0 }
  } finally { testing.value = false }
}

/* 进页面：先查能力（没有视觉模型管理权限就不显示右侧配置），再拉配置；
   两件事互不阻塞，任一失败都不影响图片识别主流程 */
onMounted(async () => {
  try {
    const caps = await aiCapabilitiesApi()
    canManage.value = Boolean(caps.visionManage)
  } catch { canManage.value = false }
  try { await loadConfig() } catch { /* 配置读取失败不阻断页面 */ }
})
</script>

<style scoped lang="scss">
/* 页面骨架：整页纵向 flex，上固定页头、下自适应左右两栏 */
.ocr-page { display: flex; flex-direction: column; height: calc(100vh - var(--oa-header-height) - 40px); min-height: 620px; overflow: hidden; border: 0; border-radius: 0; background: transparent; }
.page-head { display: flex; align-items: center; gap: 10px; padding: 16px 24px; border-bottom: 1px solid var(--oa-border); }
.page-title { flex: 1; }
.page-title h1 { margin: 0; color: var(--oa-text); font-size: 18px; }
.page-title p { margin: 4px 0 0; color: var(--oa-muted); font-size: 14px; }
.ocr-body { flex: 1; min-height: 0; display: grid; grid-template-columns: minmax(0, 1fr) 320px; }
.work-panel { min-width: 0; padding: 20px 24px; overflow-y: auto; }
/* 图片投放区：虚线框 + 整块可点，hover 时描边和底色向主色靠；filled 表示已选图改成实线 */
.drop-area { display: flex; align-items: center; justify-content: center; min-height: 190px; padding: 10px; border: 1px dashed color-mix(in srgb, var(--oa-primary) 18%, var(--oa-border)); border-radius: 8px; background: var(--oa-surface-muted); cursor: pointer; }
.drop-area:hover { border-color: color-mix(in srgb, var(--oa-primary) 55%, var(--oa-border)); background: color-mix(in srgb, var(--oa-primary) 6%, var(--oa-surface)); }
.drop-area.filled { border-style: solid; }
.preview { max-width: 100%; max-height: 320px; border-radius: 4px; }
.empty { text-align: center; color: var(--oa-muted); }
.empty .el-icon { font-size: 30px; }
.empty p { margin: 7px 0 3px; font-size: 13px; }
.empty small { font-size: 12px; }
.image-actions { margin: 7px 0; text-align: right; }
.work-panel :deep(.el-textarea__inner) { margin-top: 12px; color: var(--oa-text); line-height: 1.6; }
/* 运行行与等待提示：提示文案靠左、按钮靠右 */
.run-row { display: flex; align-items: center; gap: 12px; margin-top: 12px; }
.tip { color: var(--oa-muted); font-size: 12px; }
.run-row .el-button { margin-left: auto; }
.running-tip { display: flex; align-items: center; gap: 8px; margin-top: 12px; padding: 9px 12px; border: 1px solid color-mix(in srgb, var(--oa-primary) 30%, var(--oa-border)); border-radius: 6px; background: color-mix(in srgb, var(--oa-primary) 6%, var(--oa-surface)); color: color-mix(in srgb, var(--oa-primary) 70%, var(--oa-text)); font-size: 14px; }
.spinner { width: 12px; height: 12px; border: 2px solid color-mix(in srgb, var(--oa-primary) 30%, var(--oa-border)); border-top-color: var(--oa-primary); border-radius: 50%; animation: spin .7s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
/* 文档区与结果卡：文档区比图片区矮，结果正文限高滚动并保留换行 */
.doc-divider { display: flex; align-items: center; gap: 10px; margin: 18px 0 12px; color: var(--oa-muted); font-size: 13px; }
.doc-divider::before, .doc-divider::after { content: ''; flex: 1; height: 1px; background: var(--oa-border); }
.doc-area { display: flex; align-items: center; justify-content: center; min-height: 110px; padding: 10px; border: 1px dashed color-mix(in srgb, var(--oa-primary) 18%, var(--oa-border)); border-radius: 8px; background: var(--oa-surface-muted); cursor: pointer; }
.doc-area:hover { border-color: color-mix(in srgb, var(--oa-primary) 55%, var(--oa-border)); }
.doc-area.filled { border-style: solid; }
.doc-file { display: flex; align-items: center; gap: 8px; color: var(--oa-text); font-size: 14px; }
.doc-file .el-icon { font-size: 22px; color: var(--oa-primary); }
.result-card { margin-top: 14px; border: 1px solid var(--oa-border); border-radius: 7px; overflow: hidden; }
.result-head { display: flex; align-items: center; gap: 10px; padding: 9px 13px; border-bottom: 1px solid var(--oa-border); background: var(--oa-surface-muted); }
.result-head b { color: var(--oa-text); font-size: 14px; }
.result-head small { color: var(--oa-muted); font-size: 12px; }
.result-head .el-button { margin-left: auto; }
.result-text { margin: 0; padding: 13px; max-height: 320px; overflow: auto; color: var(--oa-text); font-family: inherit; font-size: 14px; line-height: 1.85; white-space: pre-wrap; overflow-wrap: anywhere; }
/* 右侧配置栏：灰底、可滚动，块与块之间留白 */
.side-panel { min-width: 0; padding: 20px; border-left: 1px solid var(--oa-border); background: var(--oa-surface-muted); overflow-y: auto; }
.panel-block { margin-bottom: 16px; padding: 14px; border: 1px solid var(--oa-border); border-radius: 7px; background: var(--oa-surface); }
.panel-block h2 { margin: 0 0 8px; color: var(--oa-text); font-size: 16px; }
.hint { margin: 0 0 10px; color: var(--oa-muted); font-size: 13px; line-height: 1.7; }
.side-panel label { display: block; margin-bottom: 9px; }
.side-panel label span { display: block; margin-bottom: 4px; color: var(--oa-muted); font-size: 13px; }
.config-actions { display: flex; align-items: center; gap: 6px; margin-top: 4px; }
/* 测试结果：成功绿底、失败红底，耗时半透明 */
.test-result { margin: 10px 0 0; padding: 7px 9px; border-radius: 5px; font-size: 13px; line-height: 1.6; overflow-wrap: anywhere; }
.test-result.ok { background: color-mix(in srgb, var(--oa-success) 12%, var(--oa-surface)); color: var(--oa-success); }
.test-result.fail { background: color-mix(in srgb, var(--oa-danger) 12%, var(--oa-surface)); color: var(--oa-danger); }
.test-result span { opacity: .75; }
.rule-list { margin: 0; padding-left: 16px; color: var(--oa-muted); font-size: 14px; line-height: 1.85; }
.rule-list code { padding: 0 4px; border-radius: 3px; background: var(--oa-hover); color: var(--oa-text); font-size: 13px; }
/* 窄屏：右栏折到下方，避免两列挤成一团 */
@media (max-width: 900px) { .ocr-body { grid-template-columns: 1fr; } .side-panel { border-left: 0; border-top: 1px solid var(--oa-border); } }
</style>
