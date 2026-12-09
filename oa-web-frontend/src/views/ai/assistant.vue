<!--
  演示功能4/5/6：AI 智能助手主页面（oa-cloud-ai 微服务，接口前缀 /api/ai）
  ④ 定时任务：对话里输入「每天早上9点给客户发邮件…」，AI 生成任务草稿，
     「核对并创建定时任务」后落 aoa_ai_scheduled_task，到点由后端调度并通过 SMTP 发信；
     侧栏「定时任务」面板展示执行计划与执行记录。
  ⑤ 办公问答：可调用系统内部工具（查待办审批、制度知识库检索、考勤查询），
     页面上的工具调用轨迹来自 aoa_ai_execution_action，回答基于真实业务数据。
  ⑥ 草稿模式：通知草稿 / 邮件草稿 / 工作汇报 / 文本摘要，产物存 aoa_ai_artifact 可下载。
  说明：所有意图识别、工具调用、数据汇总都在后端，前端只渲染会话与执行轨迹。
-->
<template>
  <div class="ai-page">
    <!-- 左侧栏：品牌头 + 新建对话 + 三个视图入口（对话/定时任务/记忆）+ 历史会话列表
         窄屏时靠 mobileHistoryOpen 控制抽屉式展开 -->
    <aside class="conversation-panel" :class="{ open: mobileHistoryOpen }">
      <div class="sidebar-brand">
        <div class="brand-mark"><span></span><span></span><span></span></div>
        <div>
          <strong>OA 办公助手</strong>
          <small>让工作更简单</small>
        </div>
        <el-button class="sidebar-collapse" :icon="Clock" circle text title="历史会话" @click="mobileHistoryOpen = !mobileHistoryOpen" />
      </div>

      <!-- 新建对话：清空消息、提高视图版本号，并切回对话视图 -->
      <button class="new-conversation-button" type="button" @click="newConversation">
        <el-icon><Plus /></el-icon><span>新建对话</span>
      </button>

      <!-- 视图切换：AI 助手 / 定时任务 / AI 记忆，active 只影响高亮 -->
      <nav class="sidebar-nav" aria-label="助手导航">
        <button class="sidebar-nav-item" :class="{ active: activeView === 'chat' }" type="button" @click="activeView = 'chat'; mobileHistoryOpen = false">
          <el-icon><Message /></el-icon><span>AI 助手</span>
        </button>
        <button class="sidebar-nav-item" :class="{ active: activeView === 'tasks' }" type="button" @click="activeView = 'tasks'; mobileHistoryOpen = false">
          <el-icon><Clock /></el-icon><span>定时任务</span>
        </button>
        <button class="sidebar-nav-item" :class="{ active: activeView === 'memories' }" type="button" @click="openMemories">
          <el-icon><Star /></el-icon><span>AI 记忆</span>
        </button>
      </nav>

      <div class="history-heading">
        <span>最近对话</span>
        <span v-if="conversations.length">{{ conversations.length }}</span>
      </div>
      <el-scrollbar class="conversation-list">
        <button
          v-for="item in conversations"
          :key="item.conversationId"
          class="conversation-item"
          :class="{ active: item.conversationId === activeConversationId }"
          type="button"
          @click="openConversation(item)"
        >
          <span class="conversation-item-icon"><el-icon><ChatLineRound /></el-icon></span>
          <span class="conversation-copy">
            <b>{{ item.title }}</b>
            <small>{{ modeName(item.mode) }} · {{ formatTime(item.updateTime) }}</small>
          </span>
          <el-button :icon="Delete" link title="删除会话" @click.stop="removeConversation(item)" />
        </button>
        <el-empty v-if="!historyLoading && !conversations.length" description="还没有历史对话" :image-size="54" />
      </el-scrollbar>

      <div class="sidebar-bottom">
        <div class="account-card">
          <span class="account-avatar">OA</span>
          <span><b>当前账号</b><small>安全工作空间</small></span>
          <el-icon><ArrowRight /></el-icon>
        </div>
      </div>
    </aside>

    <!-- 右侧主区：页头（面包屑 + 模型名 + 服务状态）→ 未配置提示 → 三种视图之一 -->
    <main class="assistant-panel">
      <header class="assistant-head">
        <div class="head-left">
          <el-button class="mobile-history" :icon="Clock" circle text title="历史会话" @click="mobileHistoryOpen = !mobileHistoryOpen" />
          <div class="head-breadcrumb"><span>AI 助手</span><i>/</i><b>{{ activeView === 'tasks' ? '定时任务' : currentMode.label }}</b></div>
        </div>
        <div class="assistant-head-actions">
          <span class="model-label"><el-icon><Cpu /></el-icon>{{ capabilities.model || '未配置模型' }}</span>
          <span class="service-status" :class="{ ready: capabilities.configured }"><i></i>{{ capabilities.configured ? '服务可用' : '等待配置' }}</span>
        </div>
      </header>

      <!-- 服务未配置时顶部常驻提示，同时发送按钮也会被 canSend 挡掉 -->
      <div v-if="!capabilities.configured" class="config-alert">
        <el-icon><Warning /></el-icon>
        <span>AI 服务尚未启用或配置不完整，管理员完成配置后即可发送消息。</span>
      </div>

      <!-- 视图一：AI 记忆（跨对话记住的偏好，可逐条删除） -->
      <div v-if="activeView === 'memories'" class="memory-view">
        <el-scrollbar class="memory-scroll">
          <div class="memory-content">
            <div class="memory-head">
              <h2>AI 记忆</h2>
              <p>AI 跨对话记住的你的偏好与习惯，仅供回答参考。你可以删除任何一条，或直接对 AI 说「忘掉第X条」。</p>
            </div>
            <el-empty v-if="!memoriesLoading && !memories.length" description="还没有记忆。对 AI 说「记住：我的报销单都走张总审批」试试" :image-size="70" />
            <ul v-else class="memory-list">
              <li v-for="(item, index) in memories" :key="item.memoryId" class="memory-item">
                <span class="memory-index">{{ index + 1 }}</span>
                <div class="memory-copy">
                  <p>{{ item.content }}</p>
                  <small>{{ formatTime(item.createTime) }}</small>
                </div>
                <el-button :icon="Delete" link title="删除这条记忆" @click="removeMemory(item)" />
              </li>
            </ul>
          </div>
        </el-scrollbar>
      </div>
      <!-- 视图二：定时任务面板（子组件自己管列表与弹窗，这里只注入模式与权限） -->
      <AiScheduledTasks
        v-else-if="activeView === 'tasks'"
        ref="scheduledTasks"
        :modes="availableModes"
        :configured="capabilities.configured"
        :can-manage="capabilities.chat"
        @open-conversation="openTaskConversation"
      />
      <!-- 视图三：对话主区（消息滚动容器，ref 用于新消息自动滚到底） -->
      <el-scrollbar v-else ref="messageScroll" class="message-scroll">
        <div class="message-content" :class="{ 'is-empty': !messages.length }">
          <!-- 空态：欢迎语 + 模式切换 + 当前模式的推荐提示词（点了只填输入框，不自动发送） -->
          <section v-if="!messages.length" class="empty-state">
            <div class="welcome-orb"><span></span><el-icon><MagicStick /></el-icon></div>
            <h1>今天有什么工作想完成？</h1>

            <div class="mode-switcher" role="tablist" aria-label="工作模式">
              <button
                v-for="item in chatModes"
                :key="item.value"
                type="button"
                :class="{ active: item.value === mode, disabled: !item.enabled }"
                :disabled="!item.enabled"
                @click="mode = item.value; newConversation()"
              >
                <el-icon><component :is="item.icon" /></el-icon>{{ item.label }}
              </button>
            </div>

            <div class="recommendations">
              <span class="recommendation-label">为你推荐</span>
              <div class="prompt-list">
                <button v-for="(prompt, index) in currentMode.prompts" :key="prompt" class="prompt-chip" type="button" @click="applyPrompt(prompt)">
                  <span class="prompt-chip-icon"><el-icon><component :is="[Document, EditPen, Operation][index]" /></el-icon></span>
                  <span class="prompt-chip-copy">{{ prompt }}</span>
                  <el-icon class="prompt-arrow"><ArrowRight /></el-icon>
                </button>
              </div>
            </div>
          </section>

          <!-- 消息流：用户/AI 两种角色，AI 侧可能带工具调用轨迹、附件、执行结果与版本切换 -->
          <article v-for="message in visibleMessages" :key="message.localId || message.messageId" class="message" :class="message.role">
            <span class="message-avatar"><el-icon><User v-if="message.role === 'user'" /><MagicStick v-else /></el-icon></span>
            <div class="message-body">
              <div class="message-meta"><b>{{ message.role === 'user' ? '我' : 'AI 助手' }}</b><small>{{ formatTime(message.createTime) }}</small></div>
              <div v-if="message.toolCalls?.length" class="tool-trace">
                <button type="button" class="tool-trace-head" @click="toggleTrace(message)">
                  <el-icon><Operation /></el-icon>
                  <span>执行了 {{ message.toolCalls.length }} 次工具调用</span>
                  <small>{{ message.toolCalls.map(item => item.label).join(' · ') }}</small>
                  <el-icon class="caret" :class="{ open: message.traceOpen }"><ArrowDown /></el-icon>
                </button>
                <ul v-show="message.traceOpen" class="tool-trace-list">
                  <li v-for="(call, index) in message.toolCalls" :key="index">
                    <span class="dot" :class="call.success ? 'ok' : 'fail'" />
                    <b>{{ call.label }}</b><small>{{ call.durationMs }}ms</small><p>{{ call.summary }}</p>
                  </li>
                </ul>
              </div>
              <div v-if="messageAttachments(message).length" class="message-attachments">
                <div v-for="(item, index) in messageAttachments(message)" :key="index" class="attachment-chip">
                  <span class="attachment-badge" :class="item.ext">{{ item.ext === 'pdf' ? 'P' : 'W' }}</span>
                  <span class="attachment-copy">
                    <b>{{ item.name }}</b>
                    <small v-if="message.attachments?.length">{{ item.ext.toUpperCase() }} · {{ formatSize(item.size) }}</small>
                    <small v-else>{{ item.ext.toUpperCase() }} 附件</small>
                  </span>
                </div>
              </div>
              <!-- 正文：用户消息纯文本，AI 回答走 Markdown；图表与数据来源紧随其后 -->
              <div v-if="message.role !== 'assistant' && messageInstruction(message)" class="message-text">{{ messageInstruction(message) }}</div>
              <AiMarkdown v-else-if="message.role === 'assistant' && messageInstruction(message)" :content="messageInstruction(message)" />
              <AiChart v-for="(chart, index) in message.charts || []" :key="index" :chart="chart" />
              <!-- 数据来源：业务系统来源 + 引用的制度文档，用 chip 展示便于核对出处 -->
              <div v-if="message.sources?.length" class="answer-sources">
                <span class="answer-sources-label"><el-icon><Link /></el-icon> 数据来源</span>
                <template v-for="(source, index) in message.sources" :key="index">
                  <span class="source-chip" :title="source.label">
                    {{ source.desc }}<small v-if="source.at"> · {{ source.at }}</small>
                  </span>
                  <span v-for="(doc, docIndex) in source.docs || []" :key="index + '-' + docIndex" class="source-chip doc" :title="'引用制度文档：' + doc">
                    <el-icon><Document /></el-icon>{{ doc }}
                  </span>
                </template>
              </div>
              <!-- 工具调用轨迹与待确认操作：由子组件渲染，事件回传到这里统一处理 -->
              <AiExecutionResult v-if="message.executionId" :message="message" @decide="decideAction" @download="downloadFile" @preview="previewFile" @refresh="refreshExecution" />
              <!-- 提交失败：提示用原请求编号重试，保证幂等不重复执行 -->
              <div v-if="message.submitError" class="submission-error">
                <p>{{ message.submitError }}</p>
                <el-button link type="primary" :loading="sending" @click="retrySubmission(message)">使用原请求编号重试</el-button>
              </div>
              <el-button v-if="message.scheduleDraft" link type="primary" @click="confirmSchedule(message.scheduleDraft)">核对并创建定时任务</el-button>
              <!-- 回答底部操作条：复制、停止/重新生成、多版本切换（冷门但必要的操作都收在这一行） -->
              <div v-if="message.role === 'assistant'" class="answer-actions">
                <el-button v-if="message.content" :icon="CopyDocument" link title="复制内容" aria-label="复制内容" @click="copyText(message.content)" />
                <template v-if="message.executionId">
                  <el-button v-if="isGenerating(message)" :icon="VideoPause" link type="danger" :loading="message.stopping" :disabled="transitionBusy" @click="stopGeneration(message)">停止生成</el-button>
                  <el-button v-else-if="canRegenerate(message)" :icon="Refresh" link :loading="message.regenerating" :disabled="generationBusy" @click="regenerateAnswer(message)">
                    {{ message.regenerateRequest ? '重试重新生成' : '重新生成' }}
                  </el-button>
                  <div v-if="answerVersions(message).length > 1" class="answer-versions" aria-label="回答版本">
                    <el-button :icon="ArrowLeft" link :disabled="versionIndex(message) === 0" title="上个版本" aria-label="上个版本" @click="switchVersion(message, -1)" />
                    <span>{{ versionIndex(message) + 1 }} / {{ answerVersions(message).length }}</span>
                    <el-button :icon="ArrowRight" link :disabled="versionIndex(message) === answerVersions(message).length - 1" title="下个版本" aria-label="下个版本" @click="switchVersion(message, 1)" />
                  </div>
                </template>
              </div>
              <p v-if="message.controlError" class="submission-error">{{ message.controlError }}</p>
              <p v-if="message.regenerateError" class="submission-error">{{ message.regenerateError }}</p>
            </div>
          </article>

          <!-- 提交中的占位气泡：三个跳动的点 + 文案，避免用户以为没反应 -->
          <article v-if="sending" class="message assistant">
            <span class="message-avatar"><el-icon><MagicStick /></el-icon></span>
            <div class="message-body typing"><i></i><i></i><i></i><span>正在提交任务…</span></div>
          </article>
        </div>
      </el-scrollbar>

      <!-- 输入区：附件条（含快捷提示词）+ 多行输入框 + 工具行（上传/写作/录音）+ 发送或停止 -->
      <footer v-if="activeView === 'chat'" class="composer">
        <div class="composer-shell">
          <div class="composer-box" :class="{ disabled: !currentMode.enabled }">
            <!-- 已选附件：可逐个移除；下方快捷提示词点一下直接带着附件发送 -->
            <div v-if="attachments.length" class="attachment-strip">
              <div v-for="(item, index) in attachments" :key="index" class="attachment-chip">
                <span class="attachment-badge" :class="item.ext">{{ item.ext === 'pdf' ? 'P' : 'W' }}</span>
                <span class="attachment-copy">
                  <b>{{ item.name }}</b>
                  <small>{{ item.ext.toUpperCase() }} · {{ formatSize(item.size) }}</small>
                </span>
                <el-button :icon="Delete" link size="small" title="移除附件" @click="attachments.splice(index, 1)" />
              </div>
              <div class="attachment-prompts">
                <button v-for="prompt in attachmentPrompts" :key="prompt" type="button" class="prompt-chip" @click="draft = prompt; sendMessage()">
                  {{ prompt }} <el-icon class="prompt-arrow"><ArrowRight /></el-icon>
                </button>
              </div>
            </div>
            <el-input
              v-model="draft"
              type="textarea"
              resize="none"
              :autosize="{ minRows: 1, maxRows: 4 }"
              :maxlength="12000"
              :placeholder="currentMode.placeholder"
              :disabled="sending"
              @keydown.enter.exact.prevent="sendMessage"
              @keydown.ctrl.enter.prevent="sendMessage"
            />
            <!-- 工具行：左侧上传/写作/录音，右侧在有生成任务时变成「停止」按钮，否则是语音+发送 -->
            <div class="composer-actions">
              <div class="composer-tools">
                <button class="tool-button" type="button" title="上传文本文件" @click="pickAttachment">
                  <el-icon><Plus /></el-icon>上传文件
                </button>
                <input ref="fileInput" class="file-input" type="file" accept=".txt,.md,.csv,.json,.log,.docx,.pdf" @change="readAttachment" />
                <button class="tool-button" type="button" :class="{ active: currentMode.capability === 'draft' }" title="切换到写作模式" @click="pickWriting">
                  <el-icon><EditPen /></el-icon>帮我写作
                </button>
                <button class="tool-button" type="button" :class="{ active: voiceOn }" title="录音并转写为文字" @click="startVoice">
                  <el-icon><Microphone /></el-icon>录音转写
                </button>
              </div>
              <div class="composer-submit">
                <el-button v-if="activeExecution" class="send-button stop-button" :loading="activeExecution.stopping" :disabled="transitionBusy" title="停止生成" aria-label="停止生成" @click="stopGeneration(activeExecution)">
                  <el-icon><VideoPause /></el-icon>
                </el-button>
                <template v-else>
                  <button class="voice-button" :class="{ on: voiceOn }" type="button" title="语音输入" aria-label="语音输入" @click="startVoice">
                    <el-icon><Microphone /></el-icon>
                  </button>
                  <el-button class="send-button" :class="{ 'is-empty': !draft.trim() }" :type="canSend ? 'primary' : 'default'" :loading="sending" :disabled="!canSend" title="发送消息" aria-label="发送消息" @click="sendMessage">
                    <el-icon><Promotion /></el-icon>
                  </el-button>
                </template>
              </div>
            </div>
          </div>
        </div>
      </footer>
    </main>
    <!-- 窄屏遮罩：点一下收起左侧历史抽屉 -->
    <div v-if="mobileHistoryOpen" class="mobile-mask" @click="mobileHistoryOpen = false"></div>
  </div>
</template>
<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ArrowDown, ArrowLeft, ArrowRight, ChatLineRound, Clock, CopyDocument, Cpu, Delete, Document, EditPen,
  Link, MagicStick, Message, Microphone, Operation, Plus, Promotion, Refresh, Star, Tickets, User, VideoPause, View, Warning
} from '@element-plus/icons-vue'
import { aiCapabilitiesApi, aiChatApi, aiConversationsApi, aiDeleteConversationApi, aiMessagesApi,
  aiExecutionApi, aiDecideActionApi, aiArtifactDownloadApi, aiStopExecutionApi, aiRegenerateExecutionApi,
  aiExecutionStreamApi, aiMemoriesApi, aiDeleteMemoryApi, aiKnowledgeParseApi } from '@/api/ai'
import AiScheduledTasks from './components/AiScheduledTasks.vue'
import AiExecutionResult from './components/AiExecutionResult.vue'
import AiChart from './components/AiChart.vue'
import AiMarkdown from './components/AiMarkdown.vue'
import { actionLabels, canConfirm, canRegenerate, downloadArtifact, isGenerating, needsPolling, requestKey } from './execution'

/* 当前视图：chat 对话 / tasks 定时任务 / memories AI 记忆 */
const activeView = ref('chat')
/* AI 记忆列表与加载态（跨对话的偏好记忆） */
const memories = ref([])
const memoriesLoading = ref(false)
const route = useRoute()
/* 定时任务子组件实例，用于从对话直接打开某个任务的执行记录 */
const scheduledTasks = ref()
/* 当前助手模式（CHAT / SUMMARIZE / NOTICE / MAIL / REPORT）与输入框内容 */
const mode = ref('CHAT')
const draft = ref('')
/* 附件（文档摘要用）：已选文件 + 预置的附件快捷提示词 */
const attachments = ref([])
const attachmentPrompts = ['详细总结文档内容', '提炼文档要点和待办', '从文档中找出风险与截止时间']
/* 会话消息流与左侧历史会话列表、当前会话ID */
const messages = ref([])
const conversations = ref([])
const activeConversationId = ref(null)
/* 后端能力位：是否已配置、模型名、各模式是否可用（决定模式是否可切换） */
const capabilities = ref({ configured: false, model: '', chat: false, summarize: false, draft: false })
/* 三条互斥的忙碌标记：发送中 / 加载历史消息中 / 视图切换中，任一为真都要锁输入 */
const sending = ref(false)
const messageLoading = ref(false)
const transitionBusy = ref(false)
/* 多版本回答：每个版本根节点记住当前选中的 executionId */
const selectedVersions = ref({})
/* 执行轮次表：同一 executionId 的刷新可能乱序回来，用 epoch 丢弃过期结果 */
const executionEpochs = new Map()
/* 视图版本号：切换会话/新建对话就 +1，旧请求回来发现版本不一致直接丢弃 */
let viewVersion = 0
let disposed = false
let pollTimer
const statusRequests = new Map()
/* 历史会话加载态；lastMasked 标记上一条是否被打码（脱敏） */
const historyLoading = ref(false)
const lastMasked = ref(false)
const messageScroll = ref()
const mobileHistoryOpen = ref(false)

// 【演示功能5/6】助手模式定义：办公问答 CHAT（可调用工具）、文本摘要 SUMMARIZE、
// 通知草稿 NOTICE / 邮件草稿 MAIL / 工作汇报 REPORT（后三种为 capability:'draft'）。
// 每种模式自带标题、描述、输入占位符与示例提示词；是否可用由后端 /api/ai/capabilities 决定。
const modeDefinitions = [
  { value: 'CHAT', label: '办公问答', icon: ChatLineRound, capability: 'chat', title: '今天需要处理什么？', description: '围绕日常办公问题获取清晰、可执行的建议。', placeholder: '输入办公问题，例如：帮我整理今天的工作优先级', prompts: ['整理一份本周工作优先级', '帮我优化会议议程', '分析这段工作安排是否合理'] },
  { value: 'SUMMARIZE', label: '文本摘要', icon: Document, capability: 'summarize', title: '提炼关键信息', description: '从长文本中提取结论、待办与重要事实。', placeholder: '粘贴需要摘要的文本', prompts: ['提炼以下会议记录的结论和待办', '将以下材料压缩成三点摘要', '从以下内容中找出风险与截止时间'] },
  { value: 'NOTICE', label: '通知草稿', icon: Tickets, capability: 'draft', title: '起草内部通知', description: '生成结构完整、措辞正式的企业通知草稿。', placeholder: '说明通知主题、对象和关键信息', prompts: ['起草一份部门会议通知', '起草一份系统维护通知', '起草一份节假日值班安排通知'] },
  { value: 'MAIL', label: '邮件草稿', icon: Message, capability: 'draft', title: '撰写办公邮件', description: '根据沟通对象与目标生成专业邮件草稿。', placeholder: '说明收件人、沟通目的和必要信息', prompts: ['写一封项目进度同步邮件', '写一封会议改期邮件', '写一封请求跨部门协作的邮件'] },
  { value: 'REPORT', label: '工作汇报', icon: EditPen, capability: 'draft', title: '整理工作汇报', description: '将进展、问题和计划整理为清晰的汇报。', placeholder: '输入已完成事项、问题和下一步计划', prompts: ['整理一份周报', '将以下内容改成项目进展汇报', '生成今日工作总结'] },
  // 仅限定时任务使用：定时生成 PPT 汇报，不在主对话模式切换里出现
  { value: 'REPORT_PPT', label: '生成PPT汇报', icon: Cpu, capability: 'draft', scheduleOnly: true, title: '定时生成演示文稿', description: '按计划自动生成 PPT 汇报并投递。', placeholder: '输入汇报主题与要点', prompts: [] }
]

/* 模式可用性：后端给了对应能力位才算启用（未配置的模式在界面上置灰） */
const availableModes = computed(() => modeDefinitions.map(item => ({ ...item, enabled: Boolean(capabilities.value[item.capability]) })))
/* 主对话只展示非「定时任务专用」的模式（REPORT_PPT 只在定时任务里出现） */
const chatModes = computed(() => availableModes.value.filter(item => !item.scheduleOnly))
/* 当前模式对象；mode 为空或不可用时兜底成第一个可用模式 */
const currentMode = computed(() => chatModes.value.find(item => item.value === mode.value) || chatModes.value[0])
/* 正在生成的那条消息（有且最多一条），用于滚动、停止按钮与输入禁用 */
const activeExecution = computed(() => messages.value.find(isGenerating))
/* 全页忙碌判定：发送中、切换中、加载历史中、有消息在生成、或有待确认/提交失败/重新生成中的动作，都算忙 */
const generationBusy = computed(() => sending.value || transitionBusy.value || messageLoading.value || Boolean(activeExecution.value)
  || messages.value.some(message => message.submitError || message.regenerateRequest || (message.actions || []).some(action => action.busy)))
/* 能否发送：有内容（文字或附件）+ 服务已配置 + 当前模式可用 + 不忙 */
const canSend = computed(() => Boolean((draft.value.trim() || attachments.value.length) && capabilities.value.configured && currentMode.value?.enabled
  && !generationBusy.value))
/* 渲染用的消息列表：同一「版本根」的多条回答只保留当前选中的那一条（默认最新版），
   否则重新生成后会同时显示多个答案；没有 executionId 的普通消息原样保留 */
const visibleMessages = computed(() => {
  const seen = new Set()
  return messages.value.flatMap(message => {
    if (!message.executionId) return [message]
    const root = message.versionRootId || message.executionId
    if (seen.has(root)) return []
    seen.add(root)
    const versions = answerVersions(message)
    return [versions.find(version => version.executionId === selectedVersions.value[root]) || versions[versions.length - 1]]
  })
})

/* 同一问题的所有回答版本（按 versionNumber 升序），用于「上一版/下一版」切换 */
function answerVersions(message) {
  const root = message.versionRootId || message.executionId
  return messages.value.filter(item => item.executionId && (item.versionRootId || item.executionId) === root)
    .sort((left, right) => (left.versionNumber || 1) - (right.versionNumber || 1))
}
/* 当前消息在版本序列里的下标，切版本时用它加减 */
function versionIndex(message) { return answerVersions(message).findIndex(item => item.executionId === message.executionId) }
/* 切换到上一版/下一版；越界时 target 为空，什么都不做 */
function switchVersion(message, direction) {
  const target = answerVersions(message)[versionIndex(message) + direction]
  if (target) selectedVersions.value[message.versionRootId || message.executionId] = target.executionId
}

// 模式英文值 -> 中文名；未知值兜底成「办公问答」
function modeName(value) { return modeDefinitions.find(item => item.value === value)?.label || '办公问答' }
// 展开/收起某条消息的工具调用轨迹
function toggleTrace(message) { message.traceOpen = !message.traceOpen }
// 时间显示：把后端 ISO 串里的 T 换成空格并截到分钟
function formatTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '' }
// 点示例提示词：直接填进输入框，不自动发送，留给用户改
function applyPrompt(value) { draft.value = value }
// 停止轮询定时器（切换会话、新建对话、卸载时都要调，避免野定时器继续发请求）
function stopPolling() { clearTimeout(pollTimer); pollTimer = undefined }
// 判断某次异步结果是否还属于当前视图：组件已卸载或视图版本变了就当作过期结果丢弃
function current(version) { return !disposed && version === viewVersion }
/* 新建对话：版本号 +1 让所有在途请求作废，停轮询，并把消息、草稿、选中版本、忙碌标记全部复位 */
function newConversation() {
  viewVersion++
  stopPolling()
  activeView.value = 'chat'; activeConversationId.value = null; messages.value = []
  draft.value = ''; messageLoading.value = false; lastMasked.value = false; mobileHistoryOpen.value = false
  selectedVersions.value = {}; transitionBusy.value = false
}

// 打开 AI 记忆视图：切视图 + 拉记忆列表，失败只提示不清空已有数据
async function openMemories() {
  activeView.value = 'memories'; mobileHistoryOpen.value = false
  memoriesLoading.value = true
  try {
    const data = await aiMemoriesApi()
    memories.value = data.items || []
  } catch (error) {
    ElMessage.error(error.message || '记忆加载失败')
  } finally {
    memoriesLoading.value = false
  }
}

// 删除一条记忆：确认后调接口，成功才从本地列表移除（不乐观更新，避免删失败却已消失）
async function removeMemory(item) {
  await ElMessageBox.confirm(`确定忘掉「${item.content}」吗？`, '删除记忆', { type: 'warning', confirmButtonText: '忘掉', cancelButtonText: '保留' })
  await aiDeleteMemoryApi(item.memoryId)
  memories.value = memories.value.filter(m => m.memoryId !== item.memoryId)
  ElMessage.success('已忘掉')
}

/* 拉能力位：失败时保留默认能力（页面照常打开，只是提示未配置），
   如果当前模式没被启用则自动切到第一个可用模式 */
async function loadCapabilities() {
  try {
    capabilities.value = { ...capabilities.value, ...(await aiCapabilitiesApi()) }
  } catch (_) {
    // 能力接口异常时保留默认能力，避免阻断会话列表和页面初始化。
  }
  if (!currentMode.value?.enabled) mode.value = chatModes.value.find(item => item.enabled)?.value || 'CHAT'
}
// 拉历史会话列表：失败当空列表处理（侧栏显示"还没有历史对话"而不是报错）
async function loadConversations() {
  historyLoading.value = true
  try { conversations.value = (await aiConversationsApi()) || [] } catch (_) { conversations.value = [] }
  finally { historyLoading.value = false }
}
/* 打开某个历史会话：版本号 +1 作废旧请求，清空当前消息与版本选择后重新拉消息，
   回来时用 current(version) 判断是否还属于这次点击，避免快速切换会话串数据 */
async function openConversation(item) {
  const version = ++viewVersion
  stopPolling()
  activeView.value = 'chat'
  activeConversationId.value = item.conversationId
  mode.value = item.mode || 'CHAT'
  mobileHistoryOpen.value = false
  messages.value = []
  selectedVersions.value = {}
  transitionBusy.value = false
  draft.value = ''
  messageLoading.value = true
  try {
    const history = (await aiMessagesApi(item.conversationId)) || []
    if (!current(version)) return
    messages.value = history
    schedulePolling(version)
    scrollToBottom()
  } catch (error) { if (current(version)) ElMessage.error(error.message || '会话加载失败') }
  finally { if (current(version)) messageLoading.value = false }
}
// 从定时任务面板跳回对话：先刷新会话列表（可能刚生成新会话），再打开该会话
async function openTaskConversation(item) {
  await loadConversations()
  await openConversation(item)
}
// 删除会话：删的正好是当前会话就顺便新建一个空会话，避免停在已删除的会话上
async function removeConversation(item) {
  try {
    await ElMessageBox.confirm(`确定删除会话「${item.title}」？`, '删除会话', { type: 'warning' })
    await aiDeleteConversationApi(item.conversationId)
    if (activeConversationId.value === item.conversationId) newConversation()
    await loadConversations()
  } catch (_) {}
}
// 【演示功能5】发送一条对话：把附件正文与用户指令拼成 payload 交给后端 /api/ai/chat，
// 后端负责意图识别、工具调用（查待办/知识库检索/考勤查询）、SSE 流式返回与执行轨迹；
// 前端只做发送、轮询执行状态与渲染，回答内容不在这里生成。
async function sendMessage() {
  if (!canSend.value) return
  // 气泡里只显示用户写的指令；发给后端的则是「附件全文 + 指令」，两者分开拼
  let display = draft.value.trim()          // 气泡里显示的：只有指令
  let payload = display                      // 发给后端的：附件全文 + 指令
  const metas = []
  if (attachments.value.length) {
    // 附件元信息（名字+后缀）只用于气泡上的小标签，正文才拼进 payload
    metas.push(...attachments.value.map(item => ({ name: item.name, ext: item.ext })))
    const docs = attachments.value.map((item, index) => `【附件${index + 1}：${item.name}】\n${item.text}`).join('\n\n')
    // 只传附件不给指令时，默认让模型总结文档
    const instruction = display || '请总结以上文档内容'
    payload = `${docs}\n\n用户指令：${instruction}`
    display = instruction
    // 附件用完即清，避免下一条消息重复带上同一份文档
    attachments.value = []
  }
  if (!payload) return
  // requestKey 用于后端幂等：重试同一条消息不会重复扣费/重复执行
  const key = requestKey()
  const message = { localId: `user-${key}`, role: 'user', content: display, createTime: new Date().toISOString(), attachments: metas,
    submitRequest: { conversationId: activeConversationId.value, mode: mode.value, content: payload, requestKey: key } }
  messages.value.push(message)
  draft.value = ''
  // 传视图版本号，回来时判断是否还属于当前会话
  await submitMessage(messages.value[messages.value.length - 1], viewVersion)
}
// 提交失败后重试：复用消息上留存的 submitRequest（含同一个 requestKey，保证幂等）
async function retrySubmission(message) {
  if (sending.value || !message.submitRequest) return
  await submitMessage(message, viewVersion)
}
/* 真正提交：调 /api/ai/chat 拿首个结果。三种回包分别处理——
   ①定时任务草稿：追加一条助理消息并弹确认框；②普通回答：合并执行记录并订阅流；
   ③失败：把错误写回该条消息，并提示用原请求编号重试（避免重复发起） */
async function submitMessage(message, version) {
  sending.value = true
  message.submitError = ''
  lastMasked.value = false
  scrollToBottom()
  try {
    const result = await aiChatApi(message.submitRequest)
    // 视图已切换：只刷新会话列表，不再往当前会话里写数据
    if (!current(version)) { await loadConversations(); return }
    if (result.type === 'scheduled-task-draft' && result.scheduleDraft) {
      messages.value.push({ localId: `schedule-${Date.now()}`, role: 'assistant', content: result.content, scheduleDraft: result.scheduleDraft })
      await confirmSchedule(result.scheduleDraft)
      return
    }
    activeConversationId.value = result.conversationId
    lastMasked.value = Boolean(result.masked)
    mergeExecution(result)
    // 流式优先：订阅 SSE 打字流；失败自动回退轮询
    if (result.executionId && needsPolling(result)) {
      await subscribeExecutionStream(result.executionId, version)
    }
    schedulePolling(version)
    await loadConversations()
  } catch (error) {
    if (current(version)) {
      const target = messages.value.find(item => item.localId === message.localId)
      if (target) target.submitError = `${error.message || '请求失败'}。提交结果未确认，请使用原请求编号重试或查看历史会话，避免重复发起。`
    }
  } finally { sending.value = false; scrollToBottom() }
}

/* 把后端返回的执行记录合并进消息列表：已有同 executionId 就地更新，没有则新增一条助理消息。
   两个细节：①迟到的 GET 不能把已结束的回答改回「生成中」；②逐条保留前端自己的 busy 标记，
   否则用户正在点的「确认执行」会被下一次轮询刷掉 */
function mergeExecution(result) {
  const previous = messages.value.find(message => message.executionId === result.executionId)
  if (previous) {
    // A delayed GET must not turn a settled answer back into an active one.
    if (!isGenerating(previous) && isGenerating(result)) return
    const busy = new Map((previous.actions || []).map(action => [action.actionId, action.busy]))
    Object.assign(previous, result, { pollError: '', pollFailures: 0 })
    for (const action of previous.actions || []) action.busy = busy.get(action.actionId) || false
  } else messages.value.push({ localId: result.executionId, role: 'assistant', content: '', traceOpen: false, ...result })
}

/* SSE 流式订阅：token 追加到对应消息实现打字机效果，stage 刷新工具轨迹，done 用最终结果收敛。
   任何异常都静默返回，让轮询兜底 */
async function subscribeExecutionStream(executionId, version) {
  const target = () => messages.value.find(message => message.executionId === executionId)
  try {
    await aiExecutionStreamApi(executionId, {
      onToken(text) {
        if (!current(version)) return
        const message = target()
        if (!message || message.content === text) return
        message.content = text
        scrollToBottom()
      },
      onStage(stage) {
        if (!current(version)) return
        const message = target()
        if (message && stage) Object.assign(message, stage)
      },
      onDone(detail) {
        if (!current(version)) return
        mergeExecution(detail)
        loadConversations()
        scrollToBottom()
      }
    })
  } catch (_) { /* 流断了也没关系：轮询还在跑 */ }
}

/* 同一 executionId 的执行状态请求去重：SSE 与轮询可能同时要这份数据，
   复用同一个 Promise，请求结束后从表里删掉，后续再请求就是新的一次 */
function getExecution(id) {
  const existing = statusRequests.get(id)
  if (existing) return existing

  const request = Promise.resolve()
    .then(() => aiExecutionApi(id))
    .finally(() => {
      if (statusRequests.get(id) === request) statusRequests.delete(id)
    })
  statusRequests.set(id, request)
  return request
}

/* 轮询调度：先把上一个定时器停掉（保证同一时刻只有一个），
   只有当列表里还有「需要轮询且没被判失败」的执行时才继续排下一次，避免空转 */
function schedulePolling(version = viewVersion, delay = 1800) {
  stopPolling()
  if (!current(version) || !messages.value.some(message => message.executionId && needsPolling(message) && !message.pollError)) return
  pollTimer = setTimeout(async () => {
    if (!current(version)) return
    // 一次批量刷新所有进行中的执行，刷新完再排下一轮
    const targets = messages.value.filter(message => message.executionId && needsPolling(message) && !message.pollError)
    await Promise.all(targets.map(message => refreshExecution(message, version, false)))
    if (current(version)) schedulePolling(version)
  }, delay)
}

/* 刷新单条执行状态：进入前记下 epoch，回包后校验 epoch 是否被 invalidate 过（例如用户已点停止），
   连续失败 3 次或主动调用时才在界面上报错，避免网络抖动就弹"状态获取失败" */
async function refreshExecution(message, version = viewVersion, schedule = true) {
  const epoch = executionEpochs.get(message.executionId) || 0
  try {
    const result = await getExecution(message.executionId)
    if (!current(version) || epoch !== (executionEpochs.get(message.executionId) || 0)) return
    const wasActive = needsPolling(message)
    mergeExecution(result)
    if (wasActive && !needsPolling(result)) await loadConversations()
  } catch (error) {
    if (!current(version) || epoch !== (executionEpochs.get(message.executionId) || 0)) return
    message.pollFailures = (message.pollFailures || 0) + 1
    if (schedule || message.pollFailures >= 3) message.pollError = error.message || '状态获取失败'
  } finally { if (schedule && current(version)) schedulePolling(version) }
}

// 作废某次执行的所有在途请求：epoch +1 让回包全部失效，同时清掉去重表里的 Promise
function invalidateExecution(id) {
  executionEpochs.set(id, (executionEpochs.get(id) || 0) + 1)
  statusRequests.delete(id)
}

/* 停止生成：先作废在途轮询，再通知后端停止；停止请求本身失败时（网络抖动），
   不装作成功——把错误写进 controlError 并立刻拉一次最新状态核对后台是否真的停了 */
async function stopGeneration(message) {
  if (!isGenerating(message) || message.stopping || transitionBusy.value) return
  const version = viewVersion
  transitionBusy.value = true
  message.stopping = true
  message.controlError = ''
  invalidateExecution(message.executionId)
  try {
    const result = await aiStopExecutionApi(message.executionId)
    if (current(version)) { invalidateExecution(message.executionId); mergeExecution(result) }
  } catch (error) {
    if (current(version)) {
      message.controlError = `${error.message || '停止请求响应异常'}。停止结果未确认，正在核对后台状态。`
      invalidateExecution(message.executionId)
      await refreshExecution(message, version, false)
    }
  } finally {
    message.stopping = false
    if (current(version)) { transitionBusy.value = false; schedulePolling(version) }
  }
}

/* 重新生成：全局同一时刻只允许一个重新生成（有别的生成/确认在跑就直接返回）。
   旧版本的待确认动作会被置为已取消并写明原因，避免用户对着新答案去点旧操作 */
async function regenerateAnswer(message) {
  if (!canRegenerate(message) || sending.value || transitionBusy.value || activeExecution.value || messageLoading.value) return
  if (messages.value.some(item => item !== message && item.regenerateRequest || (item.actions || []).some(action => action.busy))) return
  const version = viewVersion
  // Retain this key after a timeout; retrying must not create another version.
  message.regenerateRequest ||= { executionId: message.executionId, requestKey: requestKey() }
  const request = message.regenerateRequest
  transitionBusy.value = true
  message.regenerating = true
  message.regenerateError = ''
  try {
    const result = await aiRegenerateExecutionApi(request.executionId, request.requestKey)
    if (!current(version)) { await loadConversations(); return }
    for (const old of answerVersions(message)) {
      invalidateExecution(old.executionId)
      if (old.status === 'WAITING_CONFIRMATION') old.status = 'SUCCEEDED'
      for (const action of old.actions || []) if (action.status === 'PENDING') {
        action.status = 'CANCELLED'; action.result = '回答已重新生成，此操作已失效且未执行'
      }
    }
    message.regenerateRequest = null
    mergeExecution(result)
    selectedVersions.value[result.versionRootId || result.executionId] = result.executionId
    schedulePolling(version)
    await loadConversations()
    scrollToBottom()
  } catch (error) {
    if (current(version)) message.regenerateError = `${error.message || '请求失败'}。重新生成结果未确认，请点击重试并沿用原请求编号，或重新打开历史会话核对。`
  } finally {
    message.regenerating = false
    if (current(version)) transitionBusy.value = false
  }
}

/* 确认/取消一个待执行动作（写操作的唯一闸门）：同意前必须二次弹窗列明要执行什么；
   请求异常时不盲目重试，而是先拉最新状态让用户核对，避免重复执行写操作 */
async function decideAction(message, action, approved) {
  if (!canConfirm(message, action) || action.busy) return
  const version = viewVersion
  action.busy = true
  action.error = ''
  invalidateExecution(message.executionId)
  try {
    if (approved) {
      try { await ElMessageBox.confirm(`确认${actionLabels[action.toolName] || '执行此操作'}？将按面板中展示的参数执行。`, '确认操作', { type: 'warning', confirmButtonText: '确认执行', cancelButtonText: '返回核对' }) }
      catch (_) { return }
      if (!current(version)) return
    }
    const result = await aiDecideActionApi(message.executionId, action.actionId, approved)
    if (current(version)) { invalidateExecution(message.executionId); mergeExecution(result); schedulePolling(version); await loadConversations() }
  } catch (error) {
    if (current(version)) {
      action.error = `${error.message || '操作响应异常'}。请先获取最新状态并核对业务记录，不要重复发起任务。`
      await refreshExecution(message, version)
    }
  } finally {
    action.busy = false
    const latest = messages.value.find(item => item.executionId === message.executionId)?.actions?.find(item => item.actionId === action.actionId)
    if (current(version) && latest) latest.busy = false
  }
}

// 预览产物：新标签页打开独立预览页，与回答文字里的链接跳转保持一致
function previewFile(file) {
  // 新标签页打开独立预览页，与回答文字里的链接跳转保持一致
  window.open('/ai/artifact/' + file.artifactId, '_blank', 'noopener,noreferrer')
}
// 下载产物：按产物粒度锁 loading（同一时刻可下载多个不同文件，但同一个不重复点）
async function downloadFile(file) {
  if (!file?.artifactId) return
  if (file.downloading) return
  file.downloading = true
  try { await downloadArtifact(await aiArtifactDownloadApi(file.artifactId), file.fileName) }
  catch (error) { ElMessage.error(error.message || '文件下载失败') }
  finally { file.downloading = false }
}
// 复制文本到剪贴板（回答全文/单条意见等）
async function copyText(value) { await navigator.clipboard.writeText(value); ElMessage.success('已复制') }
// 【演示功能4】「核对并创建定时任务」：切到定时任务面板，
// 把 AI 解析出的任务草稿（执行时间/提示词/收件邮箱/邮件正文）填入新建任务表单供用户核对，
// 用户确认后才真正调 /api/ai/scheduled-tasks 创建任务。
/* 「核对并创建定时任务」：切到定时任务面板，等子组件渲染完再把草稿灌进新建表单，
   真正创建仍要用户在表单里点保存 */
async function confirmSchedule(value) {
  activeView.value = 'tasks'
  mobileHistoryOpen.value = false
  // 等 v-else-if 分支渲染出子组件，否则 scheduledTasks 还是空的
  await nextTick()
  scheduledTasks.value?.openDraft(value)
}
/* 处理外部跳转参数（通知点进来）：taskId→打开任务执行记录；conversationId→打开会话；
   view=tasks→切到定时任务；prompt→把结论预填进输入框（不自动发送，仍要用户确认） */
async function openNotificationTarget() {
  if (!capabilities.value.chat) return
  if (route.query.taskId) {
    activeView.value = 'tasks'
    await nextTick()
    await scheduledTasks.value?.openTask(route.query.taskId)
  } else if (route.query.conversationId) await openTaskConversation({ conversationId: route.query.conversationId })
  else if (route.query.view === 'tasks') activeView.value = 'tasks'
  // 主动任务"一键处理"：把 AI 分析结论预填到输入框，用户确认后由助手走确认闸门执行
  if (route.query.prompt) {
    draft.value = String(route.query.prompt)
    activeView.value = 'chat'
  }
}
// 滚到底部：等 DOM 更新完再取 scrollbar 的 wrapRef，直接置 scrollTop 比 smooth 更稳（流式追加时不抖）
async function scrollToBottom() {
  await nextTick()
  const wrap = messageScroll.value?.wrapRef
  if (wrap) wrap.scrollTop = wrap.scrollHeight
}
// 路由 query 变化（通知二次跳转）就重新解析一次，支持停留在本页时再次点通知
watch(() => route.fullPath, () => openNotificationTarget())
// 进页面：能力 → 会话列表 → 处理跳转参数，三步有先后依赖
onMounted(async () => { await loadCapabilities(); if (capabilities.value.chat) await loadConversations(); await openNotificationTarget() })
// 卸载：标记 disposed、版本号 +1（丢弃所有在途回包）、停轮询与录音识别
onUnmounted(() => { disposed = true; viewVersion++; stopPolling(); stopVoice() })

/* ── 输入框工具行（仿豆包）：上传文件 / 帮我写作 / 录音转写 ── */
const fileInput = ref(null)
const voiceOn = ref(false)
let recognition = null
function pickAttachment() { fileInput.value?.click() }
async function readAttachment(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  const name = file.name.toLowerCase()
  const ext = name.split('.').pop() || 'txt'
  const binary = ext === 'docx' || ext === 'pdf'
  if (file.size > (binary ? 10 : 2) * 1024 * 1024) { ElMessage.warning(`文件过大，请选择 ${binary ? 10 : 2}MB 以内的文件`); return }
  try {
    // docx/pdf 是二进制，前端读出来是乱码——走后端解析端点提取正文；纯文本仍本地直读
    const text = binary ? (await aiKnowledgeParseApi(file)).content : await file.text()
    attachments.value.push({ name: file.name, size: file.size, ext, text })
    if (capabilities.value.summarize) mode.value = 'SUMMARIZE'
    ElMessage.success(`已添加附件 ${file.name}，输入指令后发送`)
  } catch (error) {
    ElMessage.error(error.message || '文件读取失败，请选择文本文件')
  }
}
// 附件大小展示：≥1MB 用 MB 保留一位小数，否则 KB 且最小显示 1KB
function formatSize(size) {
  if (size >= 1024 * 1024) return (size / 1024 / 1024).toFixed(1) + 'MB'
  return Math.max(1, Math.round(size / 1024)) + 'KB'
}
/* 附件消息渲染：本次会话用 message.attachments 元数据；历史消息从存库文本解析出附件名与指令 */
function messageAttachments(message) {
  if (message.attachments?.length) return message.attachments
  const names = [...String(message.content || '').matchAll(/【附件\d+：(.+?)】/g)].map(match => {
    const name = match[1]
    return { name, ext: (name.split('.').pop() || 'doc').toLowerCase() }
  })
  return names
}
// 从消息正文里截出「用户指令：」之后的部分展示，避免历史消息把附件全文铺满气泡
function messageInstruction(message) {
  const content = String(message.content || '')
  const index = content.indexOf('用户指令：')
  return index >= 0 && messageAttachments(message).length ? content.slice(index + 5) : content
}
// 「帮我写作」：挑一个已启用的草稿类模式并新开对话，没有可用写作能力就提示去配置
function pickWriting() {
  const writing = availableModes.value.find(item => item.capability === 'draft' && item.enabled)
  if (!writing) { ElMessage.warning('写作能力未开启，请在系统管理的 AI 配置中启用'); return }
  mode.value = writing.value
  newConversation()
}
/* 录音转写 / 右侧话筒共用 Web Speech 实时识别，文字追加进输入框 */
// 语音输入开关：不支持 Web Speech 的浏览器直接提示；已在录音时再点一次即停止
function startVoice() {
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition
  if (!SR) { ElMessage.warning('当前浏览器不支持语音识别，请使用 Edge 或 Chrome'); return }
  if (voiceOn.value) { recognition?.stop(); return }
  recognition = new SR()
  recognition.lang = 'zh-CN'
  recognition.continuous = true
  recognition.interimResults = false
  recognition.onresult = event => {
    let text = ''
    for (let i = event.resultIndex; i < event.results.length; i++) {
      if (event.results[i].isFinal) text += event.results[i][0].transcript
    }
    if (text.trim()) draft.value = draft.value ? `${draft.value} ${text.trim()}` : text.trim()
  }
  recognition.onend = () => { voiceOn.value = false }
  recognition.onerror = event => {
    voiceOn.value = false
    if (event.error === 'not-allowed' || event.error === 'service-not-allowed') ElMessage.warning('麦克风权限被拒绝，请在浏览器设置中允许')
  }
  recognition.start()
  voiceOn.value = true
}
// 停止录音：识别器可能已自行结束，stop 抛异常也无所谓（卸载路径不能被它打断）
function stopVoice() { try { recognition?.stop() } catch { /* ignore */ } }
</script>
<style scoped lang="scss">
/* 页面只消费全局主题令牌：主题切换时，AI 工作台会自动跟随，不覆盖其它页面。 */
.ai-page {
  --ai-bg: var(--oa-bg);
  --ai-panel: var(--oa-surface);
  --ai-panel-muted: var(--oa-surface-muted);
  --ai-text: var(--oa-text);
  --ai-muted: var(--oa-muted);
  --ai-primary: var(--oa-primary);
  --ai-border: var(--oa-border);
  --ai-hover: var(--oa-hover);
  --ai-shadow: var(--oa-shadow);
  --ai-subtle: color-mix(in srgb, var(--oa-surface) 84%, var(--oa-bg));
  --ai-raised: color-mix(in srgb, var(--oa-surface) 94%, var(--oa-text));
  --ai-primary-soft: color-mix(in srgb, var(--oa-primary) 18%, var(--oa-surface));
  height: calc(100vh - var(--oa-header-height) - 58px);
  min-height: 640px;
  margin-bottom: 0;
  display: grid;
  grid-template-columns: 236px minmax(0, 1fr);
  overflow: hidden;
  border: 0;
  border-radius: 0;
  background: transparent;
  box-shadow: none;
  color: var(--ai-text);
}

.conversation-panel { min-width: 0; min-height: 0; display: flex; flex-direction: column; padding: 18px 12px 12px; border-right: 1px solid var(--ai-border); background: var(--oa-sidebar-bg); color: var(--oa-sidebar-text); }
.sidebar-brand { display: flex; align-items: center; gap: 10px; padding: 2px 8px 20px; }
.sidebar-brand strong { display: block; color: var(--ai-text); font-size: 14px; letter-spacing: -.02em; }
.sidebar-brand small { display: block; margin-top: 3px; color: var(--ai-muted); font-size: 10px; }
.brand-mark { display: grid; grid-template-columns: repeat(2, 9px); gap: 3px; width: 24px; }
.brand-mark span { display: block; height: 9px; border-radius: 3px; background: color-mix(in srgb, var(--ai-primary) 88%, var(--ai-text)); }
.brand-mark span:nth-child(2) { background: color-mix(in srgb, var(--ai-primary) 62%, var(--ai-text)); }
.brand-mark span:nth-child(3) { grid-column: 1 / span 2; width: 13px; background: color-mix(in srgb, var(--oa-success) 76%, var(--ai-surface)); }
.sidebar-collapse { display: none; margin-left: auto; color: var(--ai-muted); }.new-conversation-button { display: flex; align-items: center; justify-content: center; gap: 8px; width: 100%; min-height: 38px; margin: 0 0 14px; padding: 0 12px; border: 1px solid color-mix(in srgb, var(--ai-primary) 38%, var(--ai-border)); border-radius: 10px; background: var(--ai-primary-soft); color: var(--ai-text); font: inherit; font-size: 13px; font-weight: 650; cursor: pointer; transition: background .18s ease, border-color .18s ease, color .18s ease; }
.new-conversation-button:hover { border-color: var(--ai-primary); background: color-mix(in srgb, var(--ai-primary) 25%, var(--ai-panel)); color: var(--ai-primary); }
.new-conversation-button .el-icon { font-size: 16px; }
.sidebar-nav { display: grid; gap: 3px; margin: 14px 0 18px; }
.sidebar-nav-item { display: flex; align-items: center; gap: 10px; min-height: 35px; padding: 0 10px; border: 0; border-radius: 9px; background: transparent; color: var(--oa-sidebar-text); font: inherit; font-size: 12px; text-align: left; cursor: pointer; }
.sidebar-nav-item:hover, .sidebar-nav-item.active { background: var(--ai-hover); color: var(--ai-primary); }
.sidebar-nav-item .el-icon { font-size: 15px; }
.history-heading { display: flex; align-items: center; justify-content: space-between; padding: 0 10px 8px; color: var(--ai-muted); font-size: 10px; font-weight: 650; letter-spacing: .04em; }
.conversation-list { flex: 1; min-height: 0; }
.conversation-item { display: flex; align-items: center; gap: 8px; width: 100%; min-height: 48px; padding: 7px 8px; border: 0; border-radius: 10px; background: transparent; color: inherit; text-align: left; cursor: pointer; }
.conversation-item:hover, .conversation-item.active { background: var(--ai-hover); box-shadow: 0 4px 13px var(--ai-shadow); }
.conversation-item-icon { display: inline-flex; align-items: center; justify-content: center; width: 26px; height: 26px; flex: 0 0 26px; border-radius: 8px; background: var(--ai-panel-muted); color: var(--ai-muted); font-size: 13px; }
.conversation-item.active .conversation-item-icon { background: var(--ai-primary-soft); color: var(--ai-primary); }
.conversation-copy { min-width: 0; flex: 1; }
.conversation-copy b, .conversation-copy small { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.conversation-copy b { color: var(--ai-text); font-size: 11px; font-weight: 600; }
.conversation-copy small { margin-top: 3px; color: var(--ai-muted); font-size: 9px; }
.conversation-item :deep(.el-button) { padding: 3px; color: var(--ai-muted); opacity: 0; }
.conversation-item:hover :deep(.el-button), .conversation-item.active :deep(.el-button) { opacity: 1; }
.sidebar-bottom { margin-top: 12px; padding-top: 10px; border-top: 1px solid var(--ai-border); }
.account-card { display: flex; align-items: center; gap: 8px; margin-top: 7px; padding: 8px 7px; border-radius: 10px; background: var(--ai-panel-muted); }
.account-avatar { display: inline-flex; align-items: center; justify-content: center; width: 26px; height: 26px; border-radius: 9px; background: var(--oa-logo-bg); color: var(--ai-primary); font-size: 9px; font-weight: 800; }
.account-card span:nth-child(2) { min-width: 0; flex: 1; }.account-card b, .account-card small { display: block; }.account-card b { color: var(--ai-text); font-size: 10px; }.account-card small { margin-top: 2px; color: var(--ai-muted); font-size: 9px; }.account-card > .el-icon { color: var(--ai-muted); font-size: 12px; }

.assistant-panel { position: relative; min-width: 0; min-height: 0; display: flex; flex-direction: column; overflow: hidden; background: var(--oa-app-background, var(--ai-bg)); }
.assistant-panel::before { position: absolute; top: -180px; right: -110px; width: 440px; height: 440px; border-radius: 50%; background: color-mix(in srgb, var(--ai-primary) 12%, transparent); opacity: .34; filter: blur(30px); pointer-events: none; content: ''; }
.assistant-head { position: relative; z-index: 1; display: flex; align-items: center; justify-content: space-between; min-height: 58px; padding: 0 28px; border-bottom: 1px solid var(--ai-border); background: color-mix(in srgb, var(--ai-bg) 78%, transparent); }
.head-left, .assistant-head-actions { display: flex; align-items: center; gap: 12px; }.mobile-history { display: none; color: var(--ai-muted); }
.head-breadcrumb { display: flex; align-items: center; gap: 8px; color: var(--ai-muted); font-size: 12px; }.head-breadcrumb i { color: var(--ai-border); font-style: normal; }.head-breadcrumb b { color: var(--ai-text); font-weight: 650; }
.model-label, .service-status { display: inline-flex; align-items: center; gap: 5px; color: var(--ai-muted); font-size: 10px; }.model-label .el-icon { color: var(--ai-muted); font-size: 13px; }.service-status i { width: 6px; height: 6px; border-radius: 50%; background: var(--oa-warning); box-shadow: 0 0 0 3px color-mix(in srgb, var(--oa-warning) 18%, transparent); }.service-status.ready i { background: var(--oa-success); box-shadow: 0 0 0 3px color-mix(in srgb, var(--oa-success) 18%, transparent); }.config-alert { position: relative; z-index: 1; display: flex; align-items: center; gap: 7px; margin: 12px auto 0; padding: 7px 11px; border: 1px solid color-mix(in srgb, var(--oa-warning) 35%, var(--ai-border)); border-radius: 8px; background: color-mix(in srgb, var(--oa-warning) 10%, var(--ai-panel)); color: var(--oa-warning); font-size: 10px; }
.message-scroll { position: relative; z-index: 1; flex: 1; min-height: 0; }.message-content { width: min(860px, calc(100% - 56px)); min-height: 100%; margin: 0 auto; padding: 38px 0 24px; }
.empty-state { display: flex; flex-direction: column; align-items: center; padding: 54px 0 12px; text-align: center; }.message-content.is-empty { display: flex; flex-direction: column; height: 100%; min-height: 100%; box-sizing: border-box; }.message-content.is-empty .empty-state { flex: 1 1 auto; min-height: 0; justify-content: flex-end; padding-bottom: 0; }.welcome-orb { position: relative; display: flex; align-items: center; justify-content: center; width: 64px; height: 64px; margin-bottom: 17px; border: 1px solid color-mix(in srgb, var(--ai-primary) 30%, var(--ai-border)); border-radius: 23px; background: var(--ai-primary-soft); box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--ai-primary) 12%, transparent), 0 12px 30px var(--ai-shadow); color: var(--ai-primary); font-size: 28px; }
.welcome-orb::before, .welcome-orb::after { position: absolute; border-radius: 50%; background: var(--ai-primary); content: ''; }.welcome-orb::before { top: 9px; right: 10px; width: 6px; height: 6px; opacity: .8; }.welcome-orb::after { bottom: 12px; left: 10px; width: 4px; height: 4px; background: var(--oa-success); }.welcome-orb span { display: none; }
.empty-state h1 { margin: 9px 0 0; color: var(--ai-text); font-size: clamp(27px, 3.2vw, 38px); font-weight: 720; letter-spacing: -.055em; }
.mode-switcher { display: flex; align-items: center; gap: 4px; margin-top: 28px; padding: 4px; border: 1px solid var(--ai-border); border-radius: 13px; background: var(--ai-panel-muted); box-shadow: 0 5px 18px var(--ai-shadow); }.mode-switcher button { display: inline-flex; align-items: center; gap: 5px; height: 30px; padding: 0 12px; border: 0; border-radius: 9px; background: transparent; color: var(--ai-muted); font: inherit; font-size: 11px; cursor: pointer; }.mode-switcher button:hover, .mode-switcher button.active { background: var(--ai-panel); color: var(--ai-primary); box-shadow: 0 4px 12px var(--ai-shadow); }.mode-switcher button.disabled { cursor: not-allowed; opacity: .45; }
.recommendations { width: 100%; margin-top: 60px; text-align: left; }.recommendation-label { display: block; margin: 0 0 10px 2px; color: var(--ai-muted); font-size: 12px; }.prompt-list { display: flex; flex-direction: column; align-items: flex-start; gap: 9px; }.prompt-chip { display: inline-flex; align-items: center; gap: 8px; max-width: 100%; min-height: 40px; padding: 0 12px; border: 1px solid var(--ai-border); border-radius: 13px; background: transparent; color: var(--ai-text); font: inherit; font-size: 13px; text-align: left; cursor: pointer; transition: border-color .18s ease, background .18s ease, color .18s ease; }.prompt-chip:hover { border-color: color-mix(in srgb, var(--ai-primary) 64%, var(--ai-border)); background: var(--ai-hover); color: var(--ai-text); }.prompt-chip-icon { display: inline-flex; align-items: center; justify-content: center; width: 18px; color: var(--ai-primary); }.prompt-chip-copy { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }.prompt-arrow { margin-left: 2px; color: var(--ai-muted); font-size: 12px; }

.message { display: flex; align-items: flex-start; gap: 11px; max-width: 82%; margin: 0 0 22px; }.message.user { margin-left: auto; flex-direction: row-reverse; }.message-avatar { display: inline-flex; align-items: center; justify-content: center; width: 30px; height: 30px; flex: 0 0 30px; border-radius: 11px; background: var(--ai-primary-soft); color: var(--ai-primary); }.message.user .message-avatar { background: var(--ai-panel-muted); color: var(--ai-muted); }.message-body { position: relative; min-width: 0; }.message-meta { display: flex; align-items: center; gap: 7px; margin: 1px 0 6px; }.message-meta b { color: var(--ai-text); font-size: 11px; }.message-meta small { color: var(--ai-muted); font-size: 9px; }.message.user .message-meta { justify-content: flex-end; }.message-text { padding: 12px 14px; border: 1px solid var(--ai-border); border-radius: 5px 14px 14px 14px; background: color-mix(in srgb, var(--ai-panel) 90%, transparent); color: var(--ai-text); font-size: 13px; line-height: 1.75; white-space: pre-wrap; overflow-wrap: anywhere; box-shadow: 0 5px 15px var(--ai-shadow); }.message.user .message-text { border-color: color-mix(in srgb, var(--ai-primary) 45%, var(--ai-border)); border-radius: 14px 5px 14px 14px; background: var(--ai-primary-soft); color: var(--ai-text); }.copy-button { position: absolute; right: 3px; bottom: -25px; color: var(--ai-muted); }.typing { display: flex; align-items: center; gap: 4px; padding: 12px 13px; color: var(--ai-muted); font-size: 11px; }.typing i { width: 5px; height: 5px; border-radius: 50%; background: var(--ai-primary); animation: typing 1.2s infinite; }.typing i:nth-child(2) { animation-delay: .15s; }.typing i:nth-child(3) { animation-delay: .3s; }.typing span { margin-left: 5px; }

.composer { position: relative; z-index: 2; padding: 0 28px 17px; }.composer-shell { width: min(860px, 100%); margin: 0 auto; }.composer-box { padding: 9px 18px 7px; border: 1px solid color-mix(in srgb, var(--ai-primary) 42%, var(--ai-border)); border-radius: 24px; background: color-mix(in srgb, var(--ai-panel) 98%, transparent); box-shadow: 0 14px 36px var(--ai-shadow), 0 0 0 4px color-mix(in srgb, var(--ai-primary) 7%, transparent); transition: border-color .18s ease, box-shadow .18s ease; }.composer-box:focus-within { border-color: var(--ai-primary); box-shadow: 0 16px 40px var(--ai-shadow), 0 0 0 4px color-mix(in srgb, var(--ai-primary) 13%, transparent); }.composer-box.disabled { opacity: .78; }.composer-box :deep(.el-textarea) { border: 0; background: transparent; box-shadow: none; } .composer-box :deep(.el-textarea__inner) { min-height: 30px !important; max-height: 112px; padding: 1px 10px 0; border: 0; box-shadow: none; background: transparent; color: var(--ai-text); line-height: 1.6; font-size: 15px; }.composer-box :deep(.el-textarea__inner::placeholder) { color: var(--ai-muted); opacity: .82; }.composer-actions { display: flex; align-items: center; justify-content: space-between; gap: 14px; margin-top: 2px; }.composer-tools { display: inline-flex; align-items: center; gap: 4px; min-width: 0; }.file-input { display: none; }.tool-button { display: inline-flex; align-items: center; gap: 6px; height: 29px; padding: 0 9px; border: 0; border-radius: 10px; background: transparent; color: var(--ai-muted); font: inherit; font-size: 13px; white-space: nowrap; cursor: pointer; }.tool-button:hover, .tool-button.active { background: var(--ai-hover); color: var(--ai-primary); }.voice-button { width: 34px; height: 34px; flex-shrink: 0; display: inline-flex; align-items: center; justify-content: center; padding: 0; border: 1px solid var(--ai-border); border-radius: 50%; background: transparent; color: var(--ai-muted); font-size: 16px; cursor: pointer; transition: color .18s ease, border-color .18s ease, background .18s ease; }.voice-button:hover { color: var(--ai-primary); border-color: var(--ai-primary); }.voice-button.on { background: var(--ai-primary); border-color: var(--ai-primary); color: #fff; animation: voice-pulse 1.4s ease-out infinite; }@keyframes voice-pulse { 0% { box-shadow: 0 0 0 0 color-mix(in srgb, var(--ai-primary) 42%, transparent); } 70% { box-shadow: 0 0 0 9px transparent; } 100% { box-shadow: 0 0 0 0 transparent; } }.plus-button { width: 32px; justify-content: center; padding: 0; border: 0; border-radius: 50%; color: var(--ai-text); font-size: 25px; }.plus-button:hover { background: transparent; color: var(--ai-primary); }.composer-submit { display: flex; align-items: center; gap: 12px; flex-shrink: 0; }.composer-mode { display: inline-flex; align-items: center; gap: 5px; padding: 0; border: 0; background: transparent; color: var(--ai-text); font: inherit; font-size: 15px !important; cursor: pointer; }.composer-mode-level { color: var(--ai-muted); }.composer-mode .el-icon { color: var(--ai-muted); font-size: 16px; transform: rotate(90deg); }.send-button { width: 42px; min-width: 42px; height: 42px; padding: 0; border: 0; border-radius: 50%; box-shadow: 0 7px 16px color-mix(in srgb, var(--ai-primary) 24%, transparent); font-size: 18px; }.send-button.is-empty { background: var(--ai-hover); color: var(--ai-text) !important; box-shadow: none; }.send-button.is-empty :deep(.el-icon), .send-button.is-empty :deep(svg) { color: var(--ai-text) !important; fill: currentColor; opacity: 1; }.send-button :deep(.el-icon) { display: inline-flex; align-items: center; justify-content: center; }.send-button :deep(svg) { width: 20px; height: 20px; }.send-button.is-empty:hover { background: var(--ai-border); color: var(--ai-text); }
.tool-trace { margin: 0 0 8px; border: 1px solid var(--ai-border); border-radius: 9px; background: var(--ai-panel-muted); overflow: hidden; }.tool-trace-head { width: 100%; display: flex; align-items: center; gap: 7px; padding: 8px 10px; border: 0; background: transparent; color: var(--ai-text); font: inherit; font-size: 11px; text-align: left; cursor: pointer; }.tool-trace-head:hover { background: var(--ai-hover); }.tool-trace-head > span { color: var(--ai-primary); font-weight: 650; }.tool-trace-head small { overflow: hidden; color: var(--ai-muted); font-size: 9px; text-overflow: ellipsis; white-space: nowrap; }.tool-trace-head .caret { margin-left: auto; transition: transform .2s ease; }.tool-trace-head .caret.open { transform: rotate(180deg); }.tool-trace-list { margin: 0; padding: 0 10px 9px; list-style: none; }.tool-trace-list li { display: grid; grid-template-columns: 7px auto 1fr; align-items: center; gap: 6px; padding: 4px 0; }.tool-trace-list b { color: var(--ai-text); font-size: 11px; }.tool-trace-list small, .tool-trace-list p { color: var(--ai-muted); }.tool-trace-list small { font-size: 9px; }.tool-trace-list p { grid-column: 2 / -1; margin: 2px 0 0; font-size: 10px; line-height: 1.6; overflow-wrap: anywhere; }.tool-trace-list .dot { width: 6px; height: 6px; border-radius: 50%; }.tool-trace-list .dot.ok { background: var(--oa-success); }.tool-trace-list .dot.fail { background: var(--oa-danger); }
.mobile-mask { display: none; }
.submission-error { margin: 8px 0; color: var(--oa-danger); font-size: 13px; line-height: 1.6; overflow-wrap: anywhere; }
.answer-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-top: 8px; min-height: 28px; color: var(--ai-muted); }
.answer-actions :deep(.el-button + .el-button) { margin-left: 0; }
.answer-versions { display: inline-flex; align-items: center; gap: 6px; font-size: 12px; font-variant-numeric: tabular-nums; }
.answer-versions span { min-width: 42px; text-align: center; }
.answer-versions :deep(.el-button) { width: 26px; height: 26px; padding: 0; }
.stop-button { background: var(--ai-panel-muted); color: var(--oa-danger); box-shadow: none; border: 1px solid var(--ai-border); }
@keyframes typing { 0%, 60%, 100% { transform: translateY(0); opacity: .45; } 30% { transform: translateY(-3px); opacity: 1; } }
@media (max-width: 1080px) { .model-label { display: none; }.prompt-chip { max-width: 100%; } }
@media (max-width: 860px) { .ai-page { height: calc(100vh - var(--oa-header-height) - 88px); min-height: 560px; margin-bottom: 0; grid-template-columns: 1fr; position: relative; border-radius: 15px; }.conversation-panel { width: 286px; position: absolute; inset: 0 auto 0 0; z-index: 20; transform: translateX(-100%); transition: transform .2s ease; box-shadow: 14px 0 32px var(--ai-shadow); }.conversation-panel.open { transform: translateX(0); }.sidebar-collapse { display: inline-flex; }.mobile-history { display: inline-flex; }.mobile-mask { display: block; position: absolute; inset: 0; z-index: 10; background: color-mix(in srgb, var(--oa-bg) 76%, transparent); }.assistant-head { padding: 0 15px; }.head-breadcrumb { font-size: 11px; }.config-alert { margin-right: 15px; margin-left: 15px; }.message-content { width: calc(100% - 30px); padding-top: 23px; }.empty-state { padding-top: 25px; }.empty-state h1 { font-size: 28px; }.mode-switcher { max-width: 100%; overflow-x: auto; }.mode-switcher button { flex: 0 0 auto; }.composer { padding: 0 15px 12px; }.composer-tools { max-width: 58%; overflow: hidden; }.composer-submit > span { display: none; }.composer-mode { display: inline-flex !important; }.message { max-width: 94%; }.message-body { max-width: calc(100% - 41px); } }
@media (max-width: 520px) { .message-content { width: calc(100% - 22px); }.empty-state h1 { font-size: 24px; }.recommendations { margin-top: 19px; }.composer-box { padding: 13px 12px 9px; border-radius: 18px; }.service-status { display: none; } }


/* 字体与项目保持一致；AI 页面不单独引入字体，只提升局部过小的字号。 */
.ai-page {
  font-family: inherit;
  font-size: 14px;
}
.ai-page :deep(.el-button),
.ai-page :deep(.el-input),
.ai-page :deep(.el-textarea__inner),
.ai-page :deep(.el-empty__description) { font-family: inherit; }
.sidebar-brand strong { font-size: 15px; }
.sidebar-brand small { font-size: 12px; }
.sidebar-nav-item { font-size: 14px; }
.history-heading { font-size: 12px; }
.conversation-item-icon { font-size: 15px; }
.conversation-copy b { font-size: 13px; }
.conversation-copy small { font-size: 11px; }
.account-avatar { font-size: 11px; }
.account-card b { font-size: 12px; }
.account-card small { font-size: 11px; }
.account-card > .el-icon { font-size: 14px; }
.head-breadcrumb { font-size: 14px; }
.model-label, .service-status { font-size: 12px; }
.config-alert { font-size: 12px; }
.mode-switcher button { font-size: 13px; }
.recommendation-label { font-size: 14px; }
.prompt-chip { font-size: 14px; }
.prompt-copy b { font-size: 13px; }
.prompt-copy small { font-size: 11px; }
.message-meta b { font-size: 13px; }
.message-meta small { font-size: 11px; }
.message-text { font-size: 15px; }
.typing { font-size: 13px; }
.composer-box :deep(.el-textarea__inner) { font-size: 15px; }
.composer-submit > span { font-size: 11px; }
.composer-mode { font-size: 13px !important; }
.tool-trace-head { font-size: 13px; }
.tool-trace-head small { font-size: 11px; }
.tool-trace-list b { font-size: 13px; }
.tool-trace-list small { font-size: 11px; }
.tool-trace-list p { font-size: 12px; }

/* 附件卡片条：位于对话框容器内部、输入区上方 */
.attachment-strip { display: flex; flex-direction: column; gap: 7px; margin: 2px 2px 6px; }
.attachment-chip { display: flex; align-items: center; gap: 10px; padding: 7px 11px; border: 1px solid var(--ai-border); border-radius: 10px; background: var(--ai-panel-muted); max-width: 460px; }
.attachment-badge { flex: none; width: 30px; height: 30px; border-radius: 8px; display: flex; align-items: center; justify-content: center; font-weight: 700; font-size: 12px; color: #fff; background: #2b579a; }
.attachment-badge.pdf { background: #b30b00; }
.attachment-copy { flex: 1; min-width: 0; display: flex; flex-direction: column; }
.attachment-copy b { font-size: 13px; color: var(--ai-text); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.attachment-copy small { font-size: 11px; color: var(--ai-muted); }
.attachment-prompts { display: flex; flex-wrap: wrap; gap: 6px; }
.attachment-prompts .prompt-chip { font-size: 12px; }
/* 用户消息气泡内的附件卡片（发送后） */
.message-attachments { display: flex; flex-direction: column; gap: 7px; margin-bottom: 8px; }
/* 答案溯源：标明本条回答数据来自哪个业务系统 */
.answer-sources { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin-top: 8px; }
.answer-sources-label { display: inline-flex; align-items: center; gap: 4px; font-size: 11px; color: var(--ai-muted); }
.source-chip { display: inline-flex; align-items: center; gap: 4px; font-size: 11px; line-height: 1.6; padding: 2px 8px; border-radius: 4px; border: 1px solid var(--ai-border); color: var(--ai-muted); background: var(--ai-panel-muted); }
.source-chip small { opacity: .75; }
.source-chip.doc { color: var(--ai-text); }
.source-chip.doc .el-icon { color: var(--ai-primary); font-size: 12px; }
/* AI 记忆视图：只消费 --ai-* 主题令牌，跟随全局主题切换 */
.memory-view { flex: 1; min-height: 0; }
.memory-scroll { height: 100%; }
.memory-content { max-width: 720px; margin: 0 auto; padding: 28px 20px 48px; }
.memory-head h2 { margin: 0 0 6px; font-size: 18px; color: var(--ai-text); }
.memory-head p { margin: 0 0 20px; font-size: 13px; color: var(--ai-muted); }
.memory-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 10px; }
.memory-item { display: flex; align-items: flex-start; gap: 12px; padding: 12px 14px; border: 1px solid var(--ai-border); border-radius: 10px; background: var(--ai-panel); }
.memory-item:hover { border-color: color-mix(in srgb, var(--ai-primary) 45%, var(--ai-border)); }
.memory-index { flex: none; width: 22px; height: 22px; border-radius: 50%; background: var(--ai-primary-soft); color: var(--ai-primary); font-size: 12px; display: flex; align-items: center; justify-content: center; }
.memory-copy { flex: 1; min-width: 0; }
.memory-copy p { margin: 0; font-size: 14px; line-height: 1.6; color: var(--ai-text); }
.memory-copy small { color: var(--ai-muted); font-size: 12px; }
</style>







