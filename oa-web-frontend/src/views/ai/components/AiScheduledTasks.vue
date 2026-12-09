<!--
  演示功能4：定时任务面板组件（由 assistant.vue 侧栏「定时任务」入口挂载）
  展示任务列表、启用/暂停、执行计划（北京时间）、手动执行与执行记录。
  接口：/api/ai/scheduled-tasks（oa-cloud-ai）
  数据表：aoa_ai_scheduled_task（任务定义）、aoa_ai_scheduled_run（执行记录），
         邮件投递结果在 aoa_mail_scheduled_delivery。
-->
<template>
  <section class="tasks-workspace">
    <!-- 工具栏：标题 + 时区提示（执行时间统一按北京时间）+ 刷新/新建按钮（无权限时新建禁用） -->
    <div class="tasks-toolbar">
      <div><h2>定时任务</h2><span class="timezone">北京时间 · Asia/Shanghai</span></div>
      <div class="toolbar-actions">
        <el-button :icon="Refresh" circle :loading="loading" title="刷新任务" aria-label="刷新任务" @click="refresh()" />
        <el-button type="primary" :icon="Plus" :disabled="!canManage" @click="edit()">新建任务</el-button>
      </div>
    </div>
    <!-- 一句话创建：描述需求 → 后端解析成完整任务 → 确认后创建，无需逐项填表 -->
    <div class="quick-create">
      <div class="quick-create-input">
        <el-input v-model="quickText" :disabled="!canManage || quickParsing" maxlength="500" show-word-limit
          placeholder="一句话描述，例如：每个工作日上午9点帮我汇总待办审批，整理出今天的工作优先级"
          aria-label="一句话描述定时任务" @keydown.enter.prevent="parseQuick" />
        <el-button type="primary" :loading="quickParsing" :disabled="!canManage || !quickText.trim()" @click="parseQuick">智能创建</el-button>
      </div>
      <p class="quick-create-hint">支持「每天 / 工作日 / 每周几 / 某天某时」；涉及邮件投递或时间不明确时会提示你补全后再保存。</p>
      <div v-if="quickResult" class="quick-result">
        <div class="quick-result-head">
          <b>识别结果</b>
          <span :class="['quick-state', quickResult.needForm ? 'need-form' : '']">{{ quickResult.needForm ? '需补全' : '可创建' }}</span>
        </div>
        <p class="quick-message">{{ quickResult.message }}</p>
        <dl class="quick-fields">
          <template v-for="item in quickResult.display" :key="item.label">
            <dt>{{ item.label }}</dt><dd>{{ item.value }}</dd>
          </template>
        </dl>
        <div class="quick-actions">
          <el-button :disabled="quickSaving" @click="clearQuick">取消</el-button>
          <el-button :disabled="quickSaving" @click="openQuickDraft">用表单补全</el-button>
          <el-button type="primary" :loading="quickSaving" :disabled="quickResult.needForm" @click="confirmQuick">确认创建</el-button>
        </div>
      </div>
    </div>
    <!-- 筛选区：名称搜索 + 全部/已启用/已暂停三档，任一变化都回第一页重查 -->
    <div class="tasks-filters">
      <el-input v-model="search" :prefix-icon="Search" clearable placeholder="搜索任务" aria-label="搜索任务" @input="onFilterChange" />
      <el-radio-group v-model="filter" size="small" aria-label="任务状态" @change="onFilterChange">
        <el-radio-button value="all" label="all">全部 {{ total }}</el-radio-button>
        <el-radio-button value="enabled" label="enabled">已启用</el-radio-button>
        <el-radio-button value="paused" label="paused">已暂停</el-radio-button>
      </el-radio-group>
    </div>
    <el-alert v-if="loadError" :title="loadError" type="error" :closable="false" show-icon />
    <el-alert v-if="!canManage" title="当前账号没有 AI 助手使用权限" type="warning" :closable="false" show-icon />
    <div v-loading="loading" class="tasks-body">
      <el-empty v-if="!loading && !loadError && !tasks.length" :description="search || filter !== 'all' ? '没有符合条件的任务' : '暂无定时任务'" :image-size="72" />
      <!-- 任务行：左侧信息（名称/状态/内容/计划/流程预览/执行统计），右侧操作（启停/立即执行/记录/编辑/删除） -->
      <article v-for="task in tasks" :key="task.taskId" class="task-row">
        <div class="task-main">
          <div class="task-heading">
            <h3>{{ task.name }}</h3>
            <el-tag size="small" :type="statusType(task)">{{ statusLabel(task) }}</el-tag>
          </div>
          <p class="task-prompt">{{ task.prompt }}</p>
          <div class="task-meta">
            <span><el-icon><Clock /></el-icon>{{ scheduleLabel(task) }}</span>
            <span>{{ modeLabel(task.mode) }}</span>
            <span>下次执行：{{ dateLabel(task.nextRunTime) }}</span>
          </div>
          <div class="flow-preview">
            <span class="flow-node">定时触发</span>
            <span class="flow-arrow">→</span>
            <span class="flow-node">{{ task.mode === 'REPORT_PPT' ? '生成PPT' : '生成内容' }}</span>
            <template v-if="task.options?.deliveryAction && task.options.deliveryAction !== 'NONE'">
              <span class="flow-arrow">→</span>
              <span class="flow-node">{{ task.options.deliveryAction === 'SEND' ? '自动发邮件' : '存邮件草稿' }}</span>
            </template>
          </div>
          <div class="task-meta last-run"><span>最近执行：{{ dateLabel(task.lastRunTime) }}</span><span>累计 {{ task.runCount }} 次</span></div>
        </div>
        <div class="task-actions">
          <el-switch :model-value="Boolean(task.enabled)" :loading="busyId === task.taskId" :disabled="Boolean(task.runningRunId) || busyId === task.taskId" :aria-label="`${task.name}启用状态`" @change="toggle(task, $event)" />
          <el-tooltip content="立即执行" placement="top"><el-button :icon="VideoPlay" circle aria-label="立即执行" :disabled="!configured || Boolean(task.runningRunId) || busyId === task.taskId" @click="run(task)" /></el-tooltip>
          <el-tooltip content="执行记录" placement="top"><el-button :icon="List" circle aria-label="执行记录" @click="showRuns(task)" /></el-tooltip>
          <el-tooltip content="编辑任务" placement="top"><el-button :icon="EditPen" circle aria-label="编辑任务" :disabled="Boolean(task.runningRunId) || busyId === task.taskId" @click="edit(task)" /></el-tooltip>
          <el-tooltip content="删除任务" placement="top"><el-button :icon="Delete" circle aria-label="删除任务" :disabled="Boolean(task.runningRunId) || busyId === task.taskId" @click="remove(task)" /></el-tooltip>
        </div>
      </article>
      <div v-if="total > 0" class="tasks-pagination">
        <el-pagination v-model:current-page="page.current" v-model:page-size="page.size"
          :page-sizes="[10, 20, 50]" :total="total" layout="total, sizes, prev, pager, next, jumper" background
          @size-change="onPageChange" @current-change="refresh()" />
      </div>
    </div>

    <el-dialog v-model="editorOpen" :title="editingId ? '编辑定时任务' : '新建定时任务'" width="620px" style="max-width: calc(100vw - 24px)" :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" append-to-body>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent="save">
        <el-form-item label="任务名称" prop="name"><el-input v-model="form.name" maxlength="100" show-word-limit /></el-form-item>
        <el-form-item label="任务内容" prop="prompt"><el-input v-model="form.prompt" type="textarea" :rows="5" maxlength="12000" show-word-limit placeholder="例如：查询我的待办审批和协作任务，整理今天的工作优先级" @input="revokeConsent" /></el-form-item>
        <div class="form-columns">
          <el-form-item label="工作模式" prop="mode"><el-select v-model="form.mode" @change="revokeConsent"><el-option v-for="item in modes" :key="item.value" :label="item.label" :value="item.value" :disabled="!item.enabled" /></el-select></el-form-item>
          <el-form-item label="执行频率" prop="frequency"><el-select v-model="form.frequency" @change="revokeConsent"><el-option v-for="item in frequencies" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
        </div>
        <el-form-item v-if="form.frequency === 'ONCE'" label="执行日期与时间（北京时间）" prop="runAt">
          <el-date-picker v-model="form.runAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" format="YYYY-MM-DD HH:mm" placeholder="选择未来的时间" style="width: 100%" @change="revokeConsent" />
        </el-form-item>
        <div v-else class="form-columns">
          <el-form-item label="执行时间（北京时间）" prop="time"><el-time-picker v-model="form.time" value-format="HH:mm" format="HH:mm" placeholder="选择时间" style="width: 100%" @change="revokeConsent" /></el-form-item>
          <el-form-item v-if="form.frequency === 'WEEKLY'" label="星期" prop="weekday"><el-select v-model="form.weekday" @change="revokeConsent"><el-option v-for="(day, index) in weekdays" :key="day" :label="day" :value="index + 1" /></el-select></el-form-item>
        </div>
        <el-form-item label="启用任务"><el-switch v-model="form.enabled" /></el-form-item>
        <div v-if="form.options" class="task-options">
          <div class="form-columns">
            <el-form-item label="完成或失败后站内通知"><el-switch v-model="form.options.notifyInApp" /></el-form-item>
            <el-form-item label="参考历史执行结果"><el-switch v-model="form.options.memoryEnabled" /></el-form-item>
          </div>
          <el-form-item v-if="form.options.memoryEnabled" label="历史记忆条数"><el-input-number v-model="form.options.memoryCount" :min="1" :max="20" /></el-form-item>
          <el-collapse v-model="extraAction" accordion class="extra-actions">
            <el-collapse-item title="附加操作（可选）" name="mail">
              <el-form-item label="生成邮件"><el-switch :model-value="mailEnabled" aria-label="生成邮件" @change="toggleMail" /></el-form-item>
              <template v-if="mailEnabled">
                <el-form-item label="处理方式">
                  <el-select v-model="form.options.deliveryAction" style="width:100%" @change="deliveryChanged">
                    <el-option label="保存为邮件草稿" value="DRAFT" /><el-option label="自动发送邮件" value="SEND" />
                  </el-select>
                </el-form-item>
                <div v-if="accountsError" class="accounts-error" role="alert">
                  <el-alert :title="accountsError" type="error" :closable="false" />
                  <el-button :icon="Refresh" :loading="accountsLoading" @click="loadAccounts">重新加载账号</el-button>
                </div>
                <el-form-item label="发件账号" prop="options.mailAccountId" :rules="[required('请选择发件账号')]">
                  <el-select v-model="form.options.mailAccountId" :loading="accountsLoading" style="width:100%" @change="revokeConsent">
                    <el-option v-for="account in accounts" :key="account.id" :value="account.id" :label="`${account.address}${account.smtpReady ? ' · SMTP已配置' : ''}`" />
                  </el-select>
                </el-form-item>
                <el-form-item label="收件邮箱" prop="options.mailTo" :rules="form.options.deliveryAction === 'SEND' ? [required('请输入收件邮箱')] : []">
                  <el-select v-model="form.options.mailTo" multiple filterable remote :allow-create="canCreateRecipient" default-first-option :reserve-keyword="false" :multiple-limit="20"
                    :remote-method="searchRecipients" :debounce="0" :loading="recipientsLoading" :no-data-text="recipientEmptyText" loading-text="正在搜索邮箱"
                    placeholder="输入邮箱前缀搜索，或输入完整邮箱按回车添加" style="width:100%" @change="recipientsChanged">
                    <el-option v-for="recipient in recipients" :key="recipient.address" :value="recipient.address" :label="recipient.address">
                      <div class="recipient-option"><span class="recipient-address">{{ recipient.address }}</span><span v-if="recipient.name" class="recipient-name">{{ recipient.name }}</span></div>
                    </el-option>
                  </el-select>
                  <div v-if="recipientsError" class="recipient-error" role="alert"><span>{{ recipientsError }}</span><el-button link type="primary" @click="searchRecipients(recipientQuery)">重试</el-button></div>
                  <p v-else-if="recipients.length >= 50" class="recipient-hint">仅显示前50项，请继续输入以缩小范围</p>
                </el-form-item>
                <el-form-item label="固定邮件主题" prop="options.mailSubject" :rules="[{ required: true, whitespace: true, message: '请输入邮件主题', trigger: 'blur' }]">
                  <el-input v-model="form.options.mailSubject" maxlength="150" @input="revokeConsent" />
                </el-form-item>
                <el-form-item v-if="form.options.deliveryAction === 'SEND'" prop="options.sendAuthorized" :rules="[{ validator: consentValidator, trigger: 'change' }]">
                  <el-checkbox v-model="form.options.sendAuthorized">我授权此任务每次执行后，用上述账号向指定收件人真实发送邮件</el-checkbox>
                </el-form-item>
              </template>
            </el-collapse-item>
          </el-collapse>
        </div>
      </el-form>
      <template #footer><el-button :disabled="saving" @click="editorOpen = false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存任务</el-button></template>
    </el-dialog>

    <el-drawer v-model="runsOpen" :title="`${selectedTask?.name || ''} · 执行记录`" size="min(720px, 100vw)" append-to-body @closed="closeRuns">
      <div class="runs-toolbar"><span>共 {{ runsTotal }} 条记录</span><el-button :icon="Refresh" circle :loading="runsLoading" title="刷新执行记录" aria-label="刷新执行记录" @click="loadRuns()" /></div>
      <el-alert v-if="runsError" :title="runsError" type="error" :closable="false" />
      <div v-loading="runsLoading" class="runs-list">
        <el-empty v-if="!runsLoading && !runsError && !runs.length" description="暂无执行记录" :image-size="64" />
        <article v-for="item in runs" :key="item.runId" class="run-item">
          <div class="run-heading"><el-tag :type="runStatusType(item.status)" size="small">{{ runStatusLabel(item.status) }}</el-tag><span>{{ item.triggerType === 'MANUAL' ? '手动执行' : '定时执行' }}</span><small>#{{ item.runId }}</small></div>
          <p class="run-time">{{ dateLabel(item.startedAt) }}<template v-if="item.finishedAt"> 至 {{ dateLabel(item.finishedAt) }}</template></p>
          <details><summary>任务内容 · {{ modeLabel(item.mode) }}</summary><p class="run-result">{{ item.prompt }}</p></details>
          <p v-if="item.errorMessage" class="run-error">{{ item.errorMessage }}</p>
          <p v-if="item.result" class="run-result">{{ item.result }}</p>
          <p v-if="item.status === 'RUNNING'" class="run-time">正在执行</p>
          <p v-if="item.delivery?.status" class="run-time">邮件：{{ deliveryLabel(item.delivery.status) }}<template v-if="item.delivery.mailId"> · 邮件编号 {{ item.delivery.mailId }}</template></p>
          <el-button v-if="item.conversationId" link type="primary" @click="openConversation(item)">查看会话</el-button>
        </article>
      </div>
      <el-pagination v-if="runsTotal > 10" v-model:current-page="runsPage" layout="prev, pager, next" :page-size="10" :total="runsTotal" :pager-count="5" @current-change="loadRuns()" />
    </el-drawer>
  </section>
</template>

<script setup>
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Clock, Delete, EditPen, List, Plus, Refresh, Search, VideoPlay } from '@element-plus/icons-vue'
import { aiScheduledTasksApi, aiScheduledTaskDetailApi, aiSaveScheduledTaskApi, aiEnableScheduledTaskApi, aiDeleteScheduledTaskApi, aiRunScheduledTaskApi, aiScheduledTaskRunsApi, aiScheduledMailAccountsApi, aiScheduledMailRecipientsApi, aiParseScheduledTaskApi } from '@/api/ai'

// modes 由父组件传入（可用的工作模式，带 enabled 标记）；configured 表示 AI 是否已配置；canManage 决定能否编辑
const props = defineProps({ modes: { type: Array, required: true }, configured: Boolean, canManage: Boolean })
// 打开某次执行对应的会话，交给父组件跳转
const emit = defineEmits(['open-conversation'])
/* 列表状态：数据、搜索词、筛选档、分页、总数、loading、加载错误、正在单条操作的 taskId */
const tasks = ref([])
const search = ref('')
const filter = ref('all')
const page = reactive({ current: 1, size: 10 })
const total = ref(0)
const loading = ref(false)
const loadError = ref('')
const busyId = ref(null)
/* 编辑弹窗状态：开关、正在编辑的任务ID（空=新建）、保存中、表单实例 */
const editorOpen = ref(false)
const editingId = ref(null)
const saving = ref(false)
const formRef = ref()
const form = reactive({})
/* 发件账号下拉：列表 + loading + 错误文案（没配 SMTP 时给出引导） */
const accounts = ref([])
const accountsLoading = ref(false)
const accountsError = ref('')
/* 收件人远程搜索：结果、loading、错误、当前搜索词 */
const recipients = ref([])
const recipientsLoading = ref(false)
const recipientsError = ref('')
const recipientQuery = ref('')
/* 一句话创建：输入文本、解析中、创建中、解析结果 */
const quickText = ref('')
const quickParsing = ref(false)
const quickSaving = ref(false)
const quickResult = ref(null)
// 输入的是完整邮箱（且不超长）才允许直接新建收件人，避免把半截前缀存成邮箱
const canCreateRecipient = computed(() => recipientQuery.value.length <= 254 && /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(recipientQuery.value))
// 收件人下拉空态文案分三种：搜索失败 / 无匹配 / 还没输入
const recipientEmptyText = computed(() => recipientsError.value ? '邮箱搜索失败，可重试或填写完整邮箱' : recipientQuery.value ? '未找到匹配邮箱，可填写完整邮箱后按回车添加' : '输入邮箱前缀搜索企业通讯录')
// 附加操作折叠面板当前展开项（只有 'mail' 一项）
const extraAction = ref('')
// 是否启用邮件投递：deliveryAction 不是 NONE 就算开启
const mailEnabled = computed(() => Boolean(form.options && form.options.deliveryAction !== 'NONE'))
/* 执行记录抽屉：开关、当前任务、记录列表、总数、页码、loading、错误 */
const runsOpen = ref(false)
const selectedTask = ref(null)
const runs = ref([])
const runsTotal = ref(0)
const runsPage = ref(1)
const runsLoading = ref(false)
const runsError = ref('')
/* 几个并发防护变量：
   disposed 组件卸载后丢弃回包；*Request 是请求版本号（旧请求回来直接丢）；
   refreshing 防止连点刷新叠加请求；recipientsTimer 做搜索防抖 */
let timer
let disposed = false
let runsRequest = 0
let refreshing = false
let accountsRequest = 0
let recipientsRequest = 0
let recipientsTimer
// 任务默认选项：站内通知开、参考历史开（10 条）、不生成邮件；每次新建都拿一份新对象避免共享引用
const defaultOptions = () => ({ notifyInApp: true, memoryEnabled: true, memoryCount: 10, deliveryAction: 'NONE', mailAccountId: null, mailTo: [], mailSubject: '', sendAuthorized: false })
// 自动发信必须显式勾选授权，未勾选时表单校验直接拦下（合规要求）
const consentValidator = (_rule, value, callback) => callback(value === true ? undefined : new Error('请明确授权自动发信'))
// 星期与频率选项：value 与后端枚举一致，label 直接给用户看
const weekdays = ['星期一', '星期二', '星期三', '星期四', '星期五', '星期六', '星期日']
const frequencies = [{ value: 'ONCE', label: '仅执行一次' }, { value: 'DAILY', label: '每天' }, { value: 'WEEKDAYS', label: '工作日（周一至周五）' }, { value: 'WEEKLY', label: '每周' }]
// 生成一条「必填」规则的小工具，避免十行重复对象字面量
const required = (message) => ({ required: true, message, trigger: 'change' })
// 表单基础校验规则；邮件相关规则写在模板上（条件必填）
const rules = {
  name: [{ required: true, whitespace: true, message: '请输入任务名称', trigger: 'blur' }],
  prompt: [{ required: true, whitespace: true, message: '请输入任务内容', trigger: 'blur' }],
  mode: [required('请选择工作模式')], frequency: [required('请选择执行频率')],
  runAt: [required('请选择执行日期与时间')], time: [required('请选择执行时间')], weekday: [required('请选择星期')]
}
// 展示层格式化工具：模式名、时间（T 换空格并截到分钟）、执行状态、投递状态、任务状态
const modeLabel = value => props.modes.find(item => item.value === value)?.label || value
const dateLabel = value => value ? String(value).replace('T', ' ').slice(0, 16) : '—'
const runStatusLabel = value => ({ RUNNING: '执行中', DELIVERING: '邮件投递确认中', SUCCESS: '成功', FAILED: '失败' }[value] || '待执行')
const runStatusType = value => ({ RUNNING: 'primary', DELIVERING: 'warning', SUCCESS: 'success', FAILED: 'danger' }[value] || 'info')
const deliveryLabel = value => ({ DRAFT: '已保存草稿', SENT: '已提交发送', PENDING: '等待投递回执', PARTIAL: '部分发送，任务已暂停', UNKNOWN: '发送状态不确定，请核实后再启用', NOT_FOUND: '尚未确认接收' }[value] || value)
// 任务状态按优先级推导：正在执行 > 上次失败 > 已启用 > 单次任务已完成 / 已暂停
const statusLabel = task => task.runningRunId ? '执行中' : task.lastStatus === 'FAILED' ? (task.enabled ? '执行失败' : '已暂停 · 失败') : task.enabled ? '已启用' : task.frequency === 'ONCE' && task.lastStatus === 'SUCCESS' ? '已完成' : '已暂停'
const statusType = task => task.runningRunId ? 'primary' : task.lastStatus === 'FAILED' ? 'danger' : task.enabled ? 'success' : 'info'
// 执行计划文案：单次显示日期时间，其余按「每天 / 周一至周五 / 每周几 + 时刻」拼
function scheduleLabel(task) {
  if (task.frequency === 'ONCE') return `单次 · ${dateLabel(task.runAt)}`
  const day = task.frequency === 'WEEKLY' ? weekdays[task.weekday - 1] : task.frequency === 'WEEKDAYS' ? '周一至周五' : '每天'
  return `${day} ${task.time}`
}
// 拉取任务列表：silent=true 时不显示骨架 loading（轮询/翻页用），失败只记错误文案不清空旧数据
async function refresh(silent = false) {
  if (!props.canManage || refreshing) return
  refreshing = true
  loading.value = !silent
  try {
    const result = await aiScheduledTasksApi({
      current: page.current, size: page.size, search: search.value.trim(), filter: filter.value
    }, silent)
    if (!disposed) {
      tasks.value = (result?.records || []).map(item => ({ ...item, enabled: item.enabled === true || item.enabled === 1 }))
      total.value = Number(result?.total || 0)
      // 删除/筛选后当前页可能空了：退回上一页并重算页码，不递归调用（refreshing 标志会拦截）
      if (tasks.value.length === 0 && page.current > 1) {
        page.current -= 1
        const back = await aiScheduledTasksApi({
          current: page.current, size: page.size, search: search.value.trim(), filter: filter.value
        }, silent)
        tasks.value = (back?.records || []).map(item => ({ ...item, enabled: item.enabled === true || item.enabled === 1 }))
        total.value = Number(back?.total || 0)
      }
      loadError.value = ''
    }
  } catch (error) { if (!disposed) loadError.value = error.message || '任务加载失败，请刷新重试' }
  finally { refreshing = false; if (!disposed) loading.value = false }
}
// 筛选条件变化要先回第一页，否则会停在越界页码上显示空列表
function onFilterChange() { page.current = 1; refresh() }
// 每页条数变化：current 已由 v-model 处理，直接重拉
function onPageChange() { refresh() }
/**
 * 打开编辑弹窗（task 为空即新建）：
 * 用「默认值 + 任务值」合并表单；options 单独深拷一层（mailTo 也要新数组），
 * 避免把列表里的对象引用直接塞进表单，改着改着把列表数据也改了。
 */
function edit(task) {
  clearAccounts()
  clearRecipients()
  editingId.value = task?.taskId || null
  Object.assign(form, { name: '', prompt: '', mode: props.modes.find(item => item.enabled)?.value || 'CHAT', frequency: 'DAILY', time: '09:00', weekday: 1, runAt: null, enabled: true }, task || {})
  form.options = { ...defaultOptions(), ...(task?.options || {}), mailTo: [...(task?.options?.mailTo || [])] }
  // 没开邮件投递就把邮件相关字段清空，防止残留脏值被一起提交
  if (!mailEnabled.value) clearMailOptions()
  extraAction.value = mailEnabled.value ? 'mail' : ''
  editorOpen.value = true
  nextTick(() => formRef.value?.clearValidate())
  if (form.options.deliveryAction !== 'NONE') loadAccounts()
}
// 任何影响「发什么、发给谁、什么时候发」的字段改动，都要重新勾选发送授权
function revokeConsent() { form.options.sendAuthorized = false }
// 清空账号下拉并让在途请求作废（版本号 +1，旧回包回来会被识别为过期）
function clearAccounts() {
  accountsRequest++
  accounts.value = []
  accountsError.value = ''
  accountsLoading.value = false
}
// 清空收件人搜索：取消防抖定时器、作废旧请求、清空关键词与结果
function clearRecipients() {
  clearTimeout(recipientsTimer)
  recipientsRequest++
  recipientQuery.value = ''
  recipients.value = []
  recipientsError.value = ''
  recipientsLoading.value = false
}
// 收件人远程搜索：输入防抖 250ms，每个请求带版本号，只有最新那次的结果才允许写回
function searchRecipients(value) {
  clearRecipients()
  if (!mailEnabled.value || !editorOpen.value || disposed) return
  recipientQuery.value = String(value || '').trim()
  if (!recipientQuery.value) return
  if (recipientQuery.value.length > 254) {
    recipientsError.value = '邮箱前缀不能超过254个字符'
    return
  }
  const version = recipientsRequest
  const prefix = recipientQuery.value
  recipientsLoading.value = true
  recipientsTimer = setTimeout(async () => {
    if (version !== recipientsRequest || disposed || !editorOpen.value || !mailEnabled.value) return
    try {
      const result = await aiScheduledMailRecipientsApi(prefix)
      if (version !== recipientsRequest || disposed || !editorOpen.value || !mailEnabled.value) return
      recipients.value = result || []
    } catch (error) {
      if (version !== recipientsRequest || disposed || !editorOpen.value || !mailEnabled.value) return
      recipientsError.value = error.message || '收件邮箱搜索失败'
    } finally { if (version === recipientsRequest && !disposed) recipientsLoading.value = false }
  }, 250)
}
// 收件人变更：去空格、转小写、去重（后端按小写比对，避免大小写导致重复投递）
function recipientsChanged(values) {
  form.options.mailTo = [...new Set(values.map(value => value.trim().toLowerCase()))]
  revokeConsent()
  clearRecipients()
}
// 关掉邮件投递时把四个邮件字段一次性复位，表单校验也跟着失效
function clearMailOptions() {
  Object.assign(form.options, { deliveryAction: 'NONE', mailAccountId: null, mailTo: [], mailSubject: '', sendAuthorized: false })
}
// 邮件开关：打开默认「存草稿」（比直接发送安全），并预拉发件账号；关闭则连带清空账号与收件人缓存
function toggleMail(enabled) {
  revokeConsent()
  if (enabled) {
    form.options.deliveryAction = 'DRAFT'
    loadAccounts()
  } else {
    clearMailOptions()
    clearAccounts()
    clearRecipients()
  }
  nextTick(() => formRef.value?.clearValidate())
}
// 切换草稿/发送：两种模式的必填项不同（发送多一个收件人与授权），要重跑校验
function deliveryChanged() {
  revokeConsent()
  nextTick(() => formRef.value?.clearValidate())
}
// 拉发件账号：同样用版本号防止旧回包覆盖；没账号时给出「先去邮件管理配置」的引导
async function loadAccounts() {
  if (accountsLoading.value || !mailEnabled.value || !editorOpen.value || disposed) return
  const version = ++accountsRequest
  accountsLoading.value = true
  accountsError.value = ''
  try {
    const result = await aiScheduledMailAccountsApi()
    if (version !== accountsRequest || disposed) return
    accounts.value = result || []
    if (!accounts.value.length) accountsError.value = '暂无发件账号，请先在邮件管理中配置邮箱'
  } catch (error) {
    if (version !== accountsRequest || disposed) return
    accounts.value = []
    accountsError.value = error.message || '发件账号加载失败'
  } finally { if (version === accountsRequest && !disposed) accountsLoading.value = false }
}
// 弹窗关闭时清掉账号/收件人缓存（flush: 'sync' 保证关闭动作立即生效，不等到下一轮渲染）
watch(editorOpen, open => { if (!open) { clearAccounts(); clearRecipients() } }, { flush: 'sync' })
// 用一份「草稿」直接打开表单：taskId 置空表示新建，授权一律重置（草稿不继承上一条的发送授权）
function openDraft(value) {
  edit({ ...value, taskId: null, time: value.time || null, weekday: value.weekday || null, options: { ...defaultOptions(), ...value.options, sendAuthorized: false } })
}
// 一句话创建：解析只读取、不落库；确认创建与表单补全都复用既有的保存/编辑链路
async function parseQuick() {
  if (quickParsing.value || !quickText.value.trim()) return
  quickParsing.value = true
  quickResult.value = null
  try {
    quickResult.value = await aiParseScheduledTaskApi(quickText.value.trim())
  } catch (error) {
    ElMessage.error(error.message || '未能识别，请换一种说法或在表单中新建')
  } finally { quickParsing.value = false }
}
// 收起识别结果卡
function clearQuick() { quickResult.value = null }
// 识别结果需要补全时，把半成品塞进表单让用户改（比让用户从头填快）
function openQuickDraft() {
  if (!quickResult.value?.task) return
  openDraft(quickResult.value.task)
  clearQuick()
}
// 确认创建：needForm=true（缺信息）时按钮本来就是禁用的，这里再挡一次；成功后刷新列表并清空输入
async function confirmQuick() {
  const task = quickResult.value?.task
  if (!task || quickSaving.value || quickResult.value?.needForm) return
  quickSaving.value = true
  try {
    await aiSaveScheduledTaskApi(null, task)
    ElMessage.success('任务已创建')
    clearQuick()
    quickText.value = ''
    await refresh()
  } catch (error) { ElMessage.error(error.message || '创建失败') }
  finally { quickSaving.value = false }
}
// 供父组件按任务ID直接跳到执行记录（对话里点「查看定时任务」会用到）
async function openTask(taskId) {
  const task = await aiScheduledTaskDetailApi(taskId)
  if (task?.taskId) await showRuns(task)
  else ElMessage.warning('任务不存在或已被删除')
}
// 暴露给父组件的方法：用草稿建任务、按 ID 打开执行记录
defineExpose({ openDraft, openTask })
/**
 * 保存任务：表单校验通过才提交。
 * 频率相关的冗余字段在这里统一收敛——单次任务只留 runAt，周期任务只留 time/weekday，
 * 避免把上一次表单残留的值一起写库；发信授权只在「自动发送」模式下才算有效。
 */
async function save() {
  if (saving.value || !await formRef.value.validate().catch(() => false)) return
  saving.value = true
  try {
    await aiSaveScheduledTaskApi(editingId.value, { name: form.name.trim(), prompt: form.prompt.trim(), mode: form.mode, frequency: form.frequency, time: form.frequency === 'ONCE' ? null : form.time, weekday: form.frequency === 'WEEKLY' ? form.weekday : null, runAt: form.frequency === 'ONCE' ? form.runAt : null, enabled: form.enabled, options: { ...form.options, mailTo: form.options.mailTo.map(value => value.trim()), sendAuthorized: form.options.deliveryAction === 'SEND' && form.options.sendAuthorized } })
    ElMessage.success('任务已保存')
    editorOpen.value = false
    await refresh()
  } catch (_) { /* The shared request handler displays the server's validation error. */ }
  finally { saving.value = false }
}
// 启用/暂停：busyId 锁住该行所有按钮，防止连点产生并发写
async function toggle(task, enabled) {
  busyId.value = task.taskId
  try { await aiEnableScheduledTaskApi(task.taskId, enabled); ElMessage.success(enabled ? '任务已启用' : '任务已暂停'); await refresh() }
  catch (_) {}
  finally { busyId.value = null }
}
// 立即执行：会真实发邮件的任务先弹确认（列出收件人），避免误点造成对外发信
async function run(task) {
  if (task.options?.deliveryAction === 'SEND') {
    try { await ElMessageBox.confirm(`将立即生成内容并真实发送至 ${task.options.mailTo.join('、')}，是否继续？`, '确认立即发送', { type: 'warning', confirmButtonText: '执行并发送', cancelButtonText: '取消' }) }
    catch (_) { return }
  }
  busyId.value = task.taskId
  try {
    await aiRunScheduledTaskApi(task.taskId)
    ElMessage.success('任务已开始执行')
    await refresh()
    await showRuns(task)
  } catch (_) {}
  finally { busyId.value = null }
}
// 删除任务（连带执行记录）：二次确认后调接口，失败不弹错是因为全局请求拦截器已提示
async function remove(task) {
  try { await ElMessageBox.confirm(`删除「${task.name}」及其执行记录？`, '删除任务', { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' }) }
  catch (_) { return }
  busyId.value = task.taskId
  try { await aiDeleteScheduledTaskApi(task.taskId); ElMessage.success('任务已删除'); await refresh() }
  catch (_) {}
  finally { busyId.value = null }
}
// 打开执行记录抽屉：先复位页码与旧数据，再拉第一页，避免看到上一个任务的记录
async function showRuns(task) {
  selectedTask.value = task
  runsPage.value = 1
  runs.value = []
  runsTotal.value = 0
  runsOpen.value = true
  await loadRuns()
}
// 拉执行记录：silent=true 用于轮询刷新（不闪 loading）；版本号保证翻页时旧结果不会覆盖新页
async function loadRuns(silent = false) {
  if (!selectedTask.value) return
  const version = ++runsRequest
  if (!silent) runsLoading.value = true
  try {
    const result = await aiScheduledTaskRunsApi(selectedTask.value.taskId, runsPage.value, silent)
    if (version !== runsRequest || disposed) return
    runs.value = result.items || []
    runsTotal.value = result.total || 0
    runsError.value = ''
  } catch (error) { if (version === runsRequest && !disposed) runsError.value = error.message || '执行记录加载失败' }
  finally { if (version === runsRequest && !disposed) runsLoading.value = false }
}
// 抽屉关闭：请求版本号 +1 让在途记录请求作废，并清掉当前任务
function closeRuns() { runsRequest++; selectedTask.value = null; runsLoading.value = false }
// 点「查看会话」：先关抽屉，再把会话信息抛给父组件去打开对话
function openConversation(item) { runsOpen.value = false; emit('open-conversation', { conversationId: item.conversationId, mode: item.mode }) }
/* 进页面先拉一次列表，然后每 5 秒静默刷新一次（标签页隐藏时跳过，省得后台白跑）：
   任务可能在别处被定时触发，轮询能让「执行中」状态及时反映出来 */
onMounted(() => {
  refresh()
  timer = setInterval(() => {
    if (document.hidden) return
    refresh(true)
    if (runsOpen.value && !runsLoading.value) loadRuns(true)
  }, 5000)
})
/* 卸载：标记 disposed 丢弃所有在途回包、停掉轮询、作废记录请求、清掉下拉缓存 */
onUnmounted(() => { disposed = true; clearInterval(timer); runsRequest++; clearAccounts(); clearRecipients() })
</script>

<style scoped lang="scss">
.tasks-workspace { position: relative; display: flex; flex: 1; flex-direction: column; min-height: 0; min-width: 0; padding: 24px 28px; color: var(--ai-text); overflow: auto; letter-spacing: 0; }
.tasks-toolbar, .toolbar-actions, .tasks-filters, .task-heading, .task-meta, .task-actions, .runs-toolbar, .run-heading { display: flex; align-items: center; gap: 12px; }
.tasks-toolbar { justify-content: space-between; flex-wrap: wrap; margin-bottom: 22px; }
h2 { font-size: 20px; line-height: 1.4; margin: 0 0 4px; }
.timezone { color: var(--ai-muted); font-size: 12px; }
.toolbar-actions { flex-shrink: 0; gap: 8px; }
.toolbar-actions :deep(.el-button + .el-button), .task-actions :deep(.el-button + .el-button) { margin-left: 0; }
.tasks-filters { flex-wrap: wrap; margin-bottom: 16px; justify-content: space-between; }
.tasks-filters > .el-input { width: 240px; max-width: 100%; }
.quick-create { margin-bottom: 18px; padding: 14px 16px; border: 1px solid var(--ai-border); border-radius: 6px; background: var(--ai-panel); }
.quick-create-input { display: flex; gap: 8px; align-items: flex-start; }
.quick-create-input .el-input { flex: 1; min-width: 0; }
.quick-create-hint { margin: 8px 0 0; font-size: 12px; line-height: 1.6; color: var(--ai-muted); }
.quick-result { margin-top: 14px; padding: 14px; border: 1px solid var(--ai-border); border-radius: 6px; background: var(--ai-bg); }
.quick-result-head { display: flex; align-items: center; gap: 8px; font-size: 13px; }
.quick-state { padding: 1px 8px; border: 1px solid var(--oa-success); border-radius: 4px; font-size: 12px; color: var(--oa-success); }
.quick-state.need-form { border-color: var(--oa-warning); color: var(--oa-warning); }
.quick-message { margin: 10px 0; font-size: 12px; line-height: 1.6; color: var(--ai-muted); }
.quick-fields { display: grid; grid-template-columns: 88px minmax(0, 1fr); gap: 6px 12px; margin: 0 0 14px; font-size: 13px; }
.quick-fields dt { color: var(--ai-muted); }
.quick-fields dd { margin: 0; overflow-wrap: anywhere; white-space: pre-wrap; }
.quick-actions { display: flex; justify-content: flex-end; flex-wrap: wrap; gap: 8px; }
.quick-actions :deep(.el-button + .el-button) { margin-left: 0; }
.tasks-body { flex: 1 1 auto; min-height: 160px; }
.tasks-pagination { clear: both; margin-top: 12px; padding: 10px 0 4px; border-top: 1px solid var(--ai-border); }
.task-row { display: flex; align-items: center; gap: 20px; padding: 20px 0; border-bottom: 1px solid var(--ai-border); }
.task-main { min-width: 0; flex: 1; }
.task-heading { flex-wrap: wrap; gap: 8px; }
h3 { font-size: 15px; line-height: 1.5; margin: 0; overflow-wrap: anywhere; }
.task-prompt { margin: 8px 0; font-size: 13px; line-height: 1.7; color: var(--ai-muted); white-space: pre-wrap; overflow-wrap: anywhere; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.task-meta { flex-wrap: wrap; gap: 6px 16px; font-size: 12px; line-height: 1.8; color: var(--ai-muted); }
.task-meta span { display: inline-flex; align-items: center; gap: 5px; }
.last-run { margin-top: 4px; }
.flow-preview { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
.flow-node { padding: 2px 8px; border: 1px solid var(--ai-border); border-radius: 4px; color: var(--ai-muted); font-size: 11px; line-height: 1.6; }
.flow-arrow { color: var(--ai-muted); font-size: 11px; }
.task-actions { gap: 7px; flex-shrink: 0; }
.form-columns { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; }
.form-columns :deep(.el-select) { width: 100%; }
.task-options { border-top: 1px solid var(--oa-border); padding-top: 18px; }
.extra-actions { margin-top: 4px; }
.accounts-error { display: flex; align-items: flex-start; gap: 8px; margin-bottom: 18px; }
.accounts-error .el-alert { flex: 1; min-width: 0; }
.accounts-error .el-button { flex-shrink: 0; }
.recipient-option { display: flex; align-items: center; gap: 12px; min-width: 0; }
.recipient-address { min-width: 0; overflow: hidden; text-overflow: ellipsis; }
.recipient-name { margin-left: auto; flex-shrink: 0; font-size: 12px; color: var(--oa-muted); max-width: 100px; overflow: hidden; text-overflow: ellipsis; }
.recipient-error { display: flex; align-items: center; gap: 8px; width: 100%; color: var(--oa-danger); font-size: 12px; line-height: 1.6; }
.recipient-hint { margin: 4px 0 0; color: var(--oa-muted); font-size: 12px; line-height: 1.6; }
.task-options :deep(.el-checkbox) { height: auto; white-space: normal; align-items: flex-start; line-height: 1.6; }
.task-options :deep(.el-checkbox__label) { white-space: normal; overflow-wrap: anywhere; }
.runs-toolbar { justify-content: space-between; margin-bottom: 16px; font-size: 13px; }
.runs-list { min-height: 120px; }
.run-item { padding: 18px 0; border-bottom: 1px solid var(--oa-border); }
.run-heading { flex-wrap: wrap; gap: 10px; font-size: 13px; }
.run-heading small { margin-left: auto; color: var(--oa-muted); }
.run-time { font-size: 12px; color: var(--oa-muted); line-height: 1.8; }
.run-result { font-size: 14px; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; }
.run-error { color: var(--oa-danger); font-size: 13px; line-height: 1.8; overflow-wrap: anywhere; }
details { font-size: 13px; line-height: 1.7; color: var(--oa-muted); }
summary { cursor: pointer; }
.el-pagination { margin-top: 20px; justify-content: center; }
@media (max-width: 1100px) { .task-row { align-items: flex-start; flex-direction: column; gap: 10px; }.task-actions { align-self: flex-end; } }
@media (max-width: 600px) { .tasks-workspace { padding: 18px 14px; }.tasks-toolbar { gap: 14px; }.tasks-filters { align-items: flex-start; gap: 12px; }.tasks-filters > .el-input { width: 100%; }.task-actions { gap: 5px; }.form-columns { grid-template-columns: 1fr; gap: 0; } }
</style>
