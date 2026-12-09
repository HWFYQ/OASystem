<!--
  演示功能5 配套页：制度知识库问答（RAG）
  上传/维护公司制度文档（分块向量化），提问时检索真实制度片段并给出带出处的回答，
  避免大模型凭空编造制度条款。
  接口：/api/ai/knowledge（oa-cloud-ai）
  数据表：aoa_ai_knowledge_doc、aoa_ai_knowledge_chunk
-->
<template>
  <div class="knowledge-page">
    <header class="page-head">
      <div class="page-title">
        <h1>制度问答</h1>
        <p>用自然语言提问，AI 依据公司制度文档作答并标注出处，不编造制度</p>
      </div>
      <!-- 顶部元信息：启用状态灯、文档/片段数量、检索模式（向量=绿，关键词=黄） -->
      <div class="head-meta">
        <span class="meta-item">
          <i class="dot" :class="status.enabled ? 'ok' : 'off'" />
          {{ status.enabled ? '已启用' : '已停用' }}
        </span>
        <span class="meta-sep" />
        <span class="meta-item">{{ status.docCount || 0 }} 篇文档</span>
        <span class="meta-item">{{ status.chunkCount || 0 }} 个片段</span>
        <span class="meta-sep" />
        <span class="meta-item" :class="status.mode === 'VECTOR' ? 'text-ok' : 'text-warn'">
          {{ status.mode === 'VECTOR' ? '向量检索' : '关键词检索' }}
        </span>
      </div>
    </header>

    <div class="knowledge-body">
      <!-- 左栏问答区：ref 用于新回答后自动滚到底部 -->
      <section ref="threadPanel" class="ask-panel">
        <!-- 提问框：Ctrl+Enter 快捷提交，右下角显示字数并说明是否可提交 -->
        <div class="ask-box">
          <el-input v-model="question" type="textarea" resize="none" :autosize="{ minRows: 1, maxRows: 5 }"
            :maxlength="500" placeholder="输入制度问题，Ctrl + Enter 提问"
            @keydown.ctrl.enter.prevent="ask" />
          <div class="ask-actions">
            <span class="char-count">{{ question.length }} / 500</span>
            <el-button type="primary" :icon="Promotion" :loading="asking" :disabled="!canAsk" @click="ask">提问</el-button>
          </div>
        </div>

        <!-- 三种前置提示互斥：库停用 / 库里没文档 / 退化为关键词检索（提示可配置 embedding 后重建索引） -->
        <div v-if="!status.enabled" class="notice">知识库已停用，请联系管理员在右侧配置中启用。</div>
        <div v-else-if="!status.docCount" class="notice">知识库还没有文档，管理员上传制度文档后即可问答。</div>
        <div v-else-if="status.mode !== 'VECTOR'" class="notice warn">
          当前为关键词检索（未配置 Embedding 服务）。配置后可在管理面板对历史文档重建索引，召回更准确。
        </div>

        <!-- 空态：给一组可直接点击的示例问题，替代一片空白 -->
        <div v-if="!history.length && !asking" class="starter">
          <h2>试试这样问</h2>
          <div class="starter-grid">
            <button v-for="item in starters" :key="item" type="button" class="starter-item" @click="quickAsk(item)">
              <span>{{ item }}</span>
              <el-icon><ArrowRight /></el-icon>
            </button>
          </div>
          <p class="starter-note">示例基于常见制度场景，实际回答以知识库收录的文档为准。</p>
        </div>

        <!-- 问答线程：多条问答自上而下，像读文档一样回看 -->
        <div v-else class="thread">
          <div v-if="asking" class="pending">正在检索制度文档并生成回答…</div>
          <article v-for="(item, index) in history" :key="index" class="qa">
            <!-- 问题行：Q 标记 + 问题原文 + 提问时间 -->
            <div class="q-line">
              <span class="mark q">Q</span>
              <b>{{ item.question }}</b>
              <small class="q-time">{{ item.at }}</small>
            </div>
            <div class="a-line">
              <span class="mark a">A</span>
              <div class="a-body">
                <!-- 回答走 Markdown 渲染，保留列表/加粗/表格等结构 -->
                <AiMarkdown :content="item.answer.answer" />
                <!-- 回答元信息：检索模式 + 命中的片段数（命中 0 就不再显示"依据 N 个片段"） -->
                <div class="a-meta">
                  <span>{{ modeText(item.answer.mode) }}</span>
                  <template v-if="item.answer.citations?.length">
                    <span class="meta-sep" />
                    <span>依据 {{ item.answer.citations.length }} 个片段</span>
                  </template>
                </div>
                <!-- 出处列表：默认折叠，点开看片段摘录，用于核对 AI 说的条款是否真在文档里 -->
                <div v-if="item.answer.citations?.length" class="citations">
                  <details v-for="cit in item.answer.citations" :key="cit.index" class="citation">
                    <summary>
                      <span class="cit-index">[{{ cit.index }}]</span>
                      <span class="cit-title">{{ cit.title }}</span>
                      <el-icon class="caret"><ArrowDown /></el-icon>
                    </summary>
                    <p class="cit-excerpt">{{ cit.excerpt }}</p>
                  </details>
                </div>
              </div>
            </div>
          </article>
        </div>
      </section>

      <!-- 右栏管理面板：只有具备 knowledgeManage 能力的人可见 -->
      <aside v-if="canManage" class="manage-panel">
        <!-- 文档列表：标题/分类/片段数/是否已向量化，行内提供重建索引与删除 -->
        <div class="panel-block">
          <div class="block-head">
            <h2>制度文档</h2>
            <el-button :icon="Plus" size="small" @click="openDialog">上传文档</el-button>
          </div>
          <el-table :data="docs" size="small" max-height="260">
            <el-table-column prop="title" label="标题" min-width="140" show-overflow-tooltip />
            <el-table-column prop="category" label="分类" width="80" />
            <el-table-column prop="chunkCount" label="片段" width="60" align="center" />
            <el-table-column label="向量" width="68" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.indexed ? 'success' : 'info'">{{ row.indexed ? '已向量' : '关键词' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="118" align="center">
              <template #default="{ row }">
                <el-button :icon="Refresh" link size="small" title="重建索引" @click="reindexDoc(row)" />
                <el-button :icon="Delete" link size="small" type="danger" title="删除" @click="removeDoc(row)" />
              </template>
            </el-table-column>
            <template #empty><span class="empty">暂无文档</span></template>
          </el-table>
        </div>

        <!-- 检索配置：开关、召回条数、分块大小/重叠四项跑在 aoa_ai_knowledge_* 配置上 -->
        <div class="panel-block">
          <div class="block-head"><h2>检索配置</h2></div>
          <div class="config-grid">
            <label><span>启用知识库</span><el-switch v-model="config.enabled" /></label>
            <label><span>召回条数</span><el-input-number v-model="config.topK" :min="1" :max="10" size="small" /></label>
            <label><span>分块大小</span><el-input-number v-model="config.chunkSize" :min="100" :max="2000" :step="50" size="small" /></label>
            <label><span>分块重叠</span><el-input-number v-model="config.chunkOverlap" :min="0" :max="500" :step="10" size="small" /></label>
          </div>
          <p class="hint">对话模型不提供 Embedding 接口。如需向量检索，请另配一个 OpenAI 兼容的 embedding 服务（如智谱 embedding-3）；留空则使用关键词检索。</p>
          <el-input v-model="config.embeddingBaseUrl" size="small" placeholder="Embedding 接口地址，如 https://api.openai.com/v1" />
          <el-input v-model="config.embeddingModel" size="small" placeholder="Embedding 模型，如 text-embedding-3-small" />
          <el-input v-model="embeddingApiKey" size="small" type="password" show-password
            :placeholder="config.embeddingApiKeyHint ? '已配置 ' + config.embeddingApiKeyHint + '，留空保持不变' : 'Embedding API Key'" />
          <div class="config-actions">
            <el-button link size="small" type="danger" @click="clearEmbeddingKey">清除密钥</el-button>
            <el-button type="primary" size="small" :loading="saving" @click="saveConfig">保存配置</el-button>
          </div>
        </div>
      </aside>
    </div>

    <!-- 上传弹窗：文件与正文二选一（有文件用文件，没文件用粘贴正文），标题留空时后端取文件名 -->
    <el-dialog v-model="dialogVisible" title="上传制度文档" width="640px">
      <el-form label-width="72px">
        <el-form-item label="文件">
          <el-upload
            :auto-upload="false"
            :limit="1"
            :on-change="onFileChange"
            :on-remove="() => uploadFile = null"
            accept=".docx,.pdf,.txt,.md"
            drag
          >
            <div class="upload-hint">拖拽或点击选择文件（docx / pdf / txt / md，≤10MB）<br /><small>选了文件就无需填写正文；标题默认取文件名，扫描件 PDF 无法提取文字</small></div>
          </el-upload>
        </el-form-item>
        <el-form-item label="标题"><el-input v-model="form.title" maxlength="200" placeholder="如：员工考勤管理制度（上传文件时留空则用文件名）" /></el-form-item>
        <el-form-item label="分类"><el-input v-model="form.category" maxlength="50" placeholder="如：考勤 / 报销 / 请假 / 人事" /></el-form-item>
        <el-form-item label="正文">
          <el-input v-model="form.content" type="textarea" :rows="10" placeholder="没有文件时直接粘贴制度正文；入库后会按段落自动分块" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="!canSubmit" @click="submitDoc">入库</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown, ArrowRight, Delete, Plus, Promotion, Refresh } from '@element-plus/icons-vue'
import AiMarkdown from './components/AiMarkdown.vue'
import {
  aiCapabilitiesApi, aiKnowledgeAddDocApi, aiKnowledgeAskApi, aiKnowledgeConfigApi,
  aiKnowledgeDeleteDocApi, aiKnowledgeDocsApi, aiKnowledgeReindexApi, aiKnowledgeSaveConfigApi,
  aiKnowledgeStatusApi
} from '@/api/ai'

/* 知识库运行态：是否启用、文档/片段数量、当前检索模式（VECTOR 向量 / KEYWORD 关键词） */
const status = ref({ enabled: false, docCount: 0, chunkCount: 0, mode: 'KEYWORD' })
/* 当前账号能力位：能否提问、能否管理（决定右栏是否显示） */
const capabilities = ref({ knowledgeAsk: false, knowledgeManage: false })
/* 提问区状态：问题文本、提问中 */
const question = ref('')
const asking = ref(false)
/* 保存中标记（上传文档与保存配置共用同一个 loading） */
const saving = ref(false)
/* 管理面板数据：文档列表、上传弹窗开关、待提交的密钥 */
const docs = ref([])
const dialogVisible = ref(false)
const embeddingApiKey = ref('')
/* 上传表单：标题/分类/正文（有文件时正文可空） */
const form = reactive({ title: '', category: '', content: '' })
const uploadFile = ref(null)
/* 检索配置：开关、召回条数、分块大小与重叠、embedding 接口地址/模型/密钥提示 */
const config = reactive({ enabled: true, topK: 4, chunkSize: 500, chunkOverlap: 80, embeddingBaseUrl: '', embeddingModel: '', embeddingApiKeyHint: '' })
// 本次访问内的问答线程：每问一次追加一组，页面可滚动回看（刷新即清空）
const history = ref([])
const threadPanel = ref(null)

// 空态示例问题：覆盖最常见的制度场景，点击即问
const starters = [
  '年假是怎么计算的？',
  '报销超过 5000 需要谁审批？',
  '出差补贴标准是多少？',
  '试用期转正流程是什么？',
  '加班调休怎么申请？',
  '病假期间工资怎么发？'
]

/* 能否管理知识库：能力位由后端按角色下发，前端只读 */
const canManage = computed(() => Boolean(capabilities.value.knowledgeManage))
/* 能否提问：有内容 + 不在请求中 + 知识库已启用，三者同时满足才放行 */
const canAsk = computed(() => Boolean(question.value.trim()) && !asking.value && Boolean(status.value.enabled))
/* 能否入库：有文件，或标题与正文都填了（文件优先，正文可空） */
const canSubmit = computed(() => Boolean(uploadFile.value) || (Boolean(form.title.trim()) && Boolean(form.content.trim())))

/* 检索模式文案：未命中片段是第三种结果（检索没召回到任何片段），单独区分 */
function modeText(mode) {
  if (mode === 'VECTOR') return '向量检索'
  if (mode === 'KEYWORD') return '关键词检索'
  return '未命中片段'
}

/* 线程里每条问答的时间戳，只到分钟，够看顺序就行 */
function nowText() {
  return new Date().toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
}

/* 三个加载器都做静默容错：状态/文档/配置拉失败时保持默认值，页面不白屏、不弹错 */
async function loadStatus() {
  try { status.value = await aiKnowledgeStatusApi() } catch (_) {}
}
async function loadDocs() {
  try { docs.value = (await aiKnowledgeDocsApi()) || [] } catch (_) { docs.value = [] }
}
async function loadConfig() {
  try { Object.assign(config, await aiKnowledgeConfigApi()) } catch (_) {}
}

/* 提问：先把问题锁在局部变量里（清空输入框后仍能用于展示），拿到回答追加进线程，
   等 DOM 更新后把问答区滚到底部，让用户看到最新一条 */
async function ask() {
  if (!canAsk.value) return
  const current = question.value.trim()
  asking.value = true
  try {
    const result = await aiKnowledgeAskApi({ question: current })
    history.value.push({ question: current, answer: result, at: nowText() })
    question.value = ''
    // nextTick 等新节点渲染完，scrollHeight 才是含新回答的高度
    await nextTick()
    threadPanel.value?.scrollTo({ top: threadPanel.value.scrollHeight, behavior: 'smooth' })
  } catch (error) {
    ElMessage.error(error.message || '知识库问答失败')
  } finally { asking.value = false }
}

/* 点示例问题：填入输入框后立即提问，省去再点一次按钮 */
function quickAsk(item) {
  question.value = item
  ask()
}

/* 打开上传弹窗：每次打开都清空上一次的输入，避免带出旧内容误提交 */
function openDialog() {
  form.title = ''; form.category = ''; form.content = ''
  uploadFile.value = null
  dialogVisible.value = true
}
/* el-upload 回调给的是包装对象，取 raw 才是真正的 File */
function onFileChange(file) { uploadFile.value = file?.raw || null }
/* 入库：有文件走 multipart 上传（标题/分类作为可选表单字段），没文件走纯文本新增；
   成功后关弹窗并同时刷新文档列表与顶部统计 */
async function submitDoc() {
  saving.value = true
  try {
    if (uploadFile.value) {
      // 文件上传：标题/分类留空时不传，由后端用文件名兜底
      const fd = new FormData()
      fd.append('file', uploadFile.value)
      if (form.title.trim()) fd.append('title', form.title.trim())
      if (form.category.trim()) fd.append('category', form.category.trim())
      await aiKnowledgeUploadDocApi(fd)
    } else {
      // 纯文本入库：后端按段落自动分块并（在有 embedding 时）向量化
      await aiKnowledgeAddDocApi({ title: form.title.trim(), category: form.category.trim(), content: form.content })
    }
    ElMessage.success('文档已入库')
    dialogVisible.value = false
    await Promise.all([loadDocs(), loadStatus()])
  } catch (error) {
    ElMessage.error(error.message || '文档入库失败')
  } finally { saving.value = false }
}
/* 删除文档：先确认再删；用户点取消（reject）直接 return，不当成错误提示 */
async function removeDoc(row) {
  try { await ElMessageBox.confirm(`确定删除《${row.title}》？`, '删除文档', { type: 'warning' }) }
  catch (_) { return }
  try {
    await aiKnowledgeDeleteDocApi(row.docId)
    ElMessage.success('已删除')
    await Promise.all([loadDocs(), loadStatus()])
  } catch (error) { ElMessage.error(error.message || '删除失败') }
}
/* 重建索引：配置了 embedding 后对历史文档重新分块向量化，刷新后"向量"列会变绿 */
async function reindexDoc(row) {
  try {
    await aiKnowledgeReindexApi(row.docId)
    ElMessage.success('已重建索引')
    await Promise.all([loadDocs(), loadStatus()])
  } catch (error) { ElMessage.error(error.message || '重建索引失败') }
}
/* 清除 embedding 密钥：本地先清掉提示，再带 clearEmbeddingApiKey 标记保存，让后端删库里的值 */
function clearEmbeddingKey() {
  embeddingApiKey.value = ''
  config.embeddingApiKeyHint = ''
  saveConfig(true)
}
/* 保存检索配置：密钥留空表示不修改（避免把掩码回写）；保存后重拉配置与状态，
   因为开启/关闭、切模式都会影响顶部提示与提问按钮可用性 */
async function saveConfig(clearKey = false) {
  saving.value = true
  try {
    const payload = {
      enabled: config.enabled, topK: config.topK, chunkSize: config.chunkSize,
      chunkOverlap: config.chunkOverlap, embeddingBaseUrl: config.embeddingBaseUrl,
      embeddingModel: config.embeddingModel
    }
    if (clearKey) payload.clearEmbeddingApiKey = true
    else if (embeddingApiKey.value.trim()) payload.embeddingApiKey = embeddingApiKey.value.trim()
    await aiKnowledgeSaveConfigApi(payload)
    embeddingApiKey.value = ''
    ElMessage.success('配置已保存')
    await Promise.all([loadConfig(), loadStatus()])
  } catch (error) {
    ElMessage.error(error.message || '保存配置失败')
  } finally { saving.value = false }
}

/* 进页面：先拿能力位（决定右栏），再拉状态；只有管理员才去拉文档列表与配置，少两次请求 */
onMounted(async () => {
  try { capabilities.value = await aiCapabilitiesApi() } catch (_) {}
  await loadStatus()
  if (canManage.value) await Promise.all([loadDocs(), loadConfig()])
})
</script>

<style scoped lang="scss">
/* 视觉基调：细分隔线 + 直角小圆角，无阴影无渐变，信息密度优先 */
.knowledge-page { display: flex; flex-direction: column; height: calc(100vh - var(--oa-header-height) - 40px); min-height: 620px; overflow: hidden; border: 1px solid var(--oa-border); border-radius: 6px; background: var(--oa-surface); }

.page-head { display: flex; align-items: center; justify-content: space-between; gap: 16px; padding: 14px 24px; border-bottom: 1px solid var(--oa-border); }
.page-title h1 { margin: 0; color: var(--oa-text); font-size: 18px; font-weight: 600; }
.page-title p { margin: 3px 0 0; color: var(--oa-muted); font-size: 14px; }
.head-meta { display: flex; align-items: center; gap: 12px; color: var(--oa-muted); font-size: 13px; }
.meta-item { display: inline-flex; align-items: center; gap: 5px; }
.meta-item.text-ok { color: var(--oa-success); }
.meta-item.text-warn { color: var(--oa-warning); }
.meta-sep { width: 1px; height: 12px; background: var(--oa-border); }
.dot { width: 7px; height: 7px; border-radius: 50%; }
.dot.ok { background: var(--oa-success); }
.dot.off { background: var(--oa-danger); }

.knowledge-body { flex: 1; min-height: 0; display: grid; grid-template-columns: minmax(0, 1fr) 380px; }
.ask-panel { min-width: 0; padding: 18px 24px 24px; overflow-y: auto; }

.ask-box { padding: 8px 8px 7px 12px; border: 1px solid var(--oa-border); border-radius: 6px; background: var(--oa-surface); transition: border-color .15s ease; }
.ask-box:focus-within { border-color: color-mix(in srgb, var(--oa-primary) 55%, var(--oa-border)); }
.ask-box :deep(.el-textarea__inner) { padding: 2px 0; border: 0; box-shadow: none; color: var(--oa-text); line-height: 1.6; font-size: 14px; }
.ask-actions { display: flex; align-items: center; justify-content: space-between; margin-top: 6px; }
.char-count { color: var(--oa-muted); font-size: 12px; }

.notice { margin-top: 12px; padding: 8px 0; border-bottom: 1px dashed var(--oa-border); color: var(--oa-muted); font-size: 14px; }
.notice.warn { color: var(--oa-warning); }

/* 空态示例问题：链接式按钮网格，点到即问 */
.starter { margin-top: 26px; }
.starter h2 { margin: 0 0 12px; color: var(--oa-muted); font-size: 13px; font-weight: 600; letter-spacing: .04em; }
.starter-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 1px; border: 1px solid var(--oa-border); border-radius: 6px; background: var(--oa-border); overflow: hidden; }
.starter-item { display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 11px 14px; border: 0; background: var(--oa-surface); color: var(--oa-text); font: inherit; font-size: 14px; text-align: left; cursor: pointer; transition: background .12s ease, color .12s ease; }
.starter-item:hover { background: var(--oa-surface-muted); color: var(--oa-primary); }
.starter-item .el-icon { color: var(--oa-muted); font-size: 12px; transition: transform .12s ease; }
.starter-item:hover .el-icon { transform: translateX(2px); color: var(--oa-primary); }
.starter-note { margin: 10px 2px 0; color: var(--oa-muted); font-size: 12.5px; }

/* 问答线程 */
.thread { margin-top: 18px; }
.pending { padding: 10px 0; color: var(--oa-muted); font-size: 13.5px; }
.qa { padding: 14px 0 16px; border-bottom: 1px solid var(--oa-border); }
.qa:last-child { border-bottom: 0; }
.q-line { display: flex; align-items: baseline; gap: 8px; }
.q-line b { color: var(--oa-text); font-size: 15px; font-weight: 600; line-height: 1.6; }
.q-time { margin-left: auto; flex-shrink: 0; color: var(--oa-muted); font-size: 12px; }
.mark { flex-shrink: 0; display: inline-flex; align-items: center; justify-content: center; width: 20px; height: 20px; border-radius: 4px; font-size: 11.5px; font-weight: 700; }
.mark.q { border: 1px solid var(--oa-border); color: var(--oa-muted); background: var(--oa-surface-muted); }
.mark.a { background: color-mix(in srgb, var(--oa-primary) 14%, var(--oa-surface)); color: var(--oa-primary); }
.a-line { display: flex; gap: 8px; margin-top: 10px; }
.a-body { flex: 1; min-width: 0; }
.a-meta { display: flex; align-items: center; gap: 10px; margin-top: 10px; color: var(--oa-muted); font-size: 12.5px; }
.a-meta .meta-sep { height: 10px; }

.citations { margin-top: 8px; border-top: 1px dashed var(--oa-border); }
.citation { border-bottom: 1px dashed var(--oa-border); }
.citation:last-child { border-bottom: 0; }
.citation summary { display: flex; align-items: center; gap: 7px; padding: 7px 0; list-style: none; color: var(--oa-text); font-size: 13.5px; cursor: pointer; user-select: none; }
.citation summary::-webkit-details-marker { display: none; }
.citation summary:hover .cit-title { color: var(--oa-primary); }
.cit-index { color: var(--oa-primary); font-size: 13px; }
.cit-title { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.citation .caret { margin-left: auto; color: var(--oa-muted); font-size: 11px; transition: transform .15s ease; }
.citation[open] .caret { transform: rotate(180deg); }
.cit-excerpt { margin: 0 0 9px; padding: 8px 10px; border-left: 2px solid var(--oa-border); background: var(--oa-surface-muted); color: var(--oa-muted); font-size: 13.5px; line-height: 1.7; overflow-wrap: anywhere; }
.a-body :deep(.ai-md) { font-size: 14px; }

.manage-panel { min-width: 0; padding: 18px 20px; border-left: 1px solid var(--oa-border); background: transparent; overflow-y: auto; }
.panel-block { margin-bottom: 16px; }
.panel-block:last-child { margin-bottom: 0; }
.block-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 10px; padding-bottom: 8px; border-bottom: 1px solid var(--oa-border); }
.block-head h2 { margin: 0; color: var(--oa-text); font-size: 15px; font-weight: 600; }
.empty { color: var(--oa-muted); font-size: 13.5px; }
.upload-hint { font-size: 13.5px; color: var(--oa-muted); line-height: 1.7; }
.upload-hint small { font-size: 12px; }
.config-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 8px 12px; margin-bottom: 10px; }
.config-grid label { display: flex; align-items: center; justify-content: space-between; gap: 6px; color: var(--oa-muted); font-size: 13.5px; }
.hint { margin: 0 0 9px; color: var(--oa-muted); font-size: 12.5px; line-height: 1.6; }
.panel-block :deep(.el-input) { margin-bottom: 7px; }
.config-actions { display: flex; align-items: center; justify-content: space-between; margin-top: 4px; }
@media (max-width: 900px) { .knowledge-body { grid-template-columns: 1fr; } .manage-panel { border-left: 0; border-top: 1px solid var(--oa-border); } .starter-grid { grid-template-columns: 1fr; } }
</style>
