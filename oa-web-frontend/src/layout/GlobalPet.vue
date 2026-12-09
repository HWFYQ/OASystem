<template>
  <div v-if="petStore.visible" class="gp-root" :class="{ 'gp-open': expanded }">
    <!-- 对话小窗 -->
    <transition name="gp-pop">
      <section v-if="expanded" class="gp-panel" :style="panelPos">
        <header class="gp-head" @mousedown.prevent="startDrag">
          <div class="gp-head-left">
            <span class="gp-head-avatar">
              <video v-if="isDsh" :key="petVideo" :src="petVideo" autoplay loop muted playsinline />
              <img v-else :key="petVideo" :src="petVideo" alt="桌宠" />
            </span>
            <div class="gp-head-title">
              <b>{{ displayName }}</b>
              <small>{{ stateText }}</small>
            </div>
          </div>
          <div class="gp-head-actions">
            <el-tooltip content="语音朗读" placement="top">
              <button class="gp-icon-btn" :class="{ on: soundOn }" @click.stop="toggleSound">
                <el-icon><Headset /></el-icon>
              </button>
            </el-tooltip>
            <el-tooltip :content="sleepBtnText" placement="top">
              <button class="gp-icon-btn" :class="{ on: isSleeping }" @click.stop="sleepToggle">
                <el-icon><Moon /></el-icon>
              </button>
            </el-tooltip>
            <el-tooltip content="设置" placement="top">
              <button class="gp-icon-btn" @click.stop="openSettings">
                <el-icon><Setting /></el-icon>
              </button>
            </el-tooltip>
            <button class="gp-icon-btn" @click.stop="expanded = false"><el-icon><Close /></el-icon></button>
          </div>
        </header>

        <!-- 头顶待办清单 -->
        <div v-if="todos.length" class="gp-todo-strip">
          <div class="gp-strip-title">
            <span>待办 {{ home.todoCount }}</span>
            <el-button link type="primary" size="small" @click="go('/process/myTodo')">全部</el-button>
          </div>
          <div class="gp-strip-list">
            <button v-for="t in sortedTodos.slice(0, 3)" :key="t.type + t.id" class="gp-strip-item" :class="{ urged: urgeOfTodo(t.id) }" @click="go(t.link)">
              <span class="gp-strip-dot" :class="{ hot: Number(t.urgeCount || 0) > 0 }"></span>
              <span class="gp-strip-name">{{ t.name }}</span>
              <span v-if="urgeOfTodo(t.id)" class="gp-strip-urge" :class="['urge-' + urgeOfTodo(t.id).level]">催×{{ urgeOfTodo(t.id).urgeCount }}</span>
              <span class="gp-strip-tag">{{ t.type === 'PROCESS' ? '审批' : '研发' }}</span>
            </button>
          </div>
        </div>

        <!-- 消息流 -->
        <div ref="msgBox" class="gp-messages">
          <div v-for="(m, i) in messages" :key="i" class="gp-msg" :class="m.role">
            <div class="gp-msg-bubble" :class="{ 'gp-thinking': m.loading }">
              <template v-if="m.loading">
                <span class="gp-thinking-dots"><i></i><i></i><i></i></span>
                <span class="gp-thinking-text">小鲸正在思考...</span>
              </template>
              <template v-else>{{ m.text }}</template>
            </div>
            <!-- 规则快路径动作确认卡片 -->
            <div v-if="m.action && !m.action.done" class="gp-action-card">
              <div class="gp-action-title">{{ m.action.display }}</div>
              <div class="gp-action-btns">
                <el-button size="small" type="primary" @click="confirmAction(m, true)">确认</el-button>
                <el-button size="small" @click="confirmAction(m, false)">取消</el-button>
              </div>
            </div>
            <div v-if="m.action && m.action.done" class="gp-action-done">{{ m.action.result }}</div>

            <!-- AI 工具链提议的待确认操作（复用 AI 模块确认闸门） -->
            <div v-for="(a, ai) in (m.actions || [])" :key="ai" class="gp-action-card">
              <div class="gp-action-title">{{ actionTitle(a) }}</div>
              <div v-if="a.args && Object.keys(a.args).length" class="gp-action-args">
                {{ Object.entries(a.args).map(([k, v]) => `${k}: ${v}`).join('，') }}
              </div>
              <div v-if="a.status === 'PENDING'" class="gp-action-btns">
                <el-button size="small" type="primary" :loading="a.busy" @click="decideAction(m, a, true)">确认执行</el-button>
                <el-button size="small" :disabled="a.busy" @click="decideAction(m, a, false)">取消</el-button>
              </div>
              <div v-else class="gp-action-done">{{ a.status === 'CANCELLED' ? '已取消' : a.status === 'EXECUTING' ? '执行中' : a.status }}</div>
              <div v-if="a.error" class="gp-action-done">{{ a.error }}</div>
            </div>
          </div>
        </div>

        <!-- 底部快捷入口 -->
        <div class="gp-shortcuts">
          <button @click="openDaymap"><el-icon><Calendar /></el-icon>日程</button>
          <button @click="go('/process/myTodo')"><el-icon><List /></el-icon>待办</button>
          <button @click="go('/notice/list')"><el-icon><Bell /></el-icon>通知</button>
          <button @click="quickAsk('我有哪些待办')"><el-icon><QuestionFilled /></el-icon>问答</button>
        </div>

        <!-- 输入区 -->
        <div class="gp-input-row">
          <el-input
            v-model="input"
            size="small"
            placeholder="问我任何事，或说「催办 1097」"
            :disabled="answering"
            @keyup.enter="send"
          />
          <el-tooltip content="语音输入" placement="top">
            <button class="gp-mic" :class="{ recording }" :disabled="answering" @click="toggleRecognition">
              <el-icon><Microphone /></el-icon>
            </button>
          </el-tooltip>
          <el-button size="small" type="primary" :loading="answering" @click="send">发送</el-button>
        </div>
      </section>
    </transition>

    <!-- 折叠态：右下角宠物 + 红点角标 -->
    <div
      v-show="!expanded"
      ref="petBtn"
      class="gp-pet"
      :class="{ 'gp-dragging': dragging }"
      :style="petPos"
      @mousedown.prevent="startPetDrag"
      @click="onPetClick"
      @contextmenu.prevent="onContextMenu"
    >
      <video v-if="isDsh" :key="petVideo" :src="petVideo" autoplay loop muted playsinline class="gp-pet-video"></video>
      <img v-else :key="petVideo" :src="petVideo" class="gp-pet-video gp-pet-img" alt="桌宠" />
      <div
        v-if="showBubble && !snoozed"
        class="gp-bubble"
        :class="['gp-bubble-' + (urgentLevel || 'normal')]"
        @click="urgentLevel ? go(urgentCurrent.link) : undefined"
        :style="urgentLevel ? { cursor: 'pointer' } : {}"
      >
        <span>{{ showBubble }}</span>
        <span v-if="urgentLevel" class="gp-bubble-go">点击办理 →</span>
      </div>
      <!-- 围绕桌宠的催办小气泡：同时显示，精练可爱，点击直达 -->
      <button
        v-for="(u, i) in orbitUrges"
        :key="u.processId"
        class="gp-orbit-urge"
        :class="['orbit-' + u.level, 'tail-' + (ORBIT_SLOTS[i]?.tail || 'right')]"
        :style="ORBIT_SLOTS[i] || {}"
        :title="u.bubble"
        @click.stop="go(u.link)"
      >
        {{ u.short }}
      </button>
    </div>

    <!-- 右键菜单 -->
    <div v-if="ctxVisible" class="gp-context" :style="ctxPos" @mouseleave="ctxVisible = false">
      <button @click="ctxAction('click')">摸摸头</button>
      <button @click="ctxAction('dance')">跳个舞</button>
      <button @click="ctxAction('eat')">吃饭 / 喝水</button>
      <button @click="ctxAction('sleep')">{{ isSleeping ? '起床 / 醒来' : '睡觉 / 免打扰' }}</button>
      <button @click="ctxAction('daymap')">可视化日程</button>
      <button @click="ctxAction('todo')">我的待办</button>
      <button @click="ctxAction('notice')">通知中心</button>
      <button @click="ctxAction('mute')">{{ soundOn ? '关闭朗读' : '开启朗读' }}</button>
      <button @click="ctxAction('hide')">暂时隐藏</button>
    </div>

    <!-- 设置弹窗 -->
    <el-dialog v-model="settingsVisible" title="桌宠设置" width="420px" append-to-body>
      <el-form label-width="90px" size="small">
        <el-form-item label="宠物昵称"><el-input v-model="profile.petName" /></el-form-item>
        <el-form-item label="语音朗读"><el-switch v-model="soundOn" /></el-form-item>
        <el-form-item label="免打扰">
          <el-time-picker v-model="quietRange" is-range format="HH:mm" placeholder="选择时段" />
        </el-form-item>
        <el-form-item label="启用桌宠"><el-switch v-model="profile.enabled" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="settingsVisible = false">取消</el-button>
        <el-button type="primary" @click="saveSettings">保存</el-button>
      </template>
    </el-dialog>

    <!-- 可视化日程弹窗（环形时间线，布局参考 pub-local-jarvis） -->
    <el-dialog v-model="daymapVisible" title="可视化日程" width="860px" append-to-body class="gp-daymap-dialog">
      <div v-if="daymapLoading" class="gp-daymap-loading">正在整理今天的活动...</div>
      <template v-else>
        <div v-if="ringNodes.length" class="gp-ring-wrap">
          <div class="gp-ring-title">
            <b>今天也很充实的一天！</b>
            <span>日期：{{ daymap.date }}</span>
          </div>
          <div class="gp-ring-stage">
            <!-- 环形轨迹 -->
            <svg class="gp-ring-svg" viewBox="0 0 800 520" preserveAspectRatio="xMidYMid meet">
              <ellipse cx="400" cy="260" rx="330" ry="210" fill="none" stroke="var(--oa-primary, #409eff)" stroke-width="1.5" stroke-dasharray="6 5" opacity="0.45" />
              <ellipse cx="400" cy="260" rx="250" ry="160" fill="none" stroke="var(--oa-primary, #409eff)" stroke-width="1" opacity="0.18" />
            </svg>
            <!-- 中心：角色立绘 + 今日小结 -->
            <div class="gp-ring-center">
              <img src="/pet/character.png" alt="桌宠" class="gp-ring-character" />
              <div class="gp-ring-summary">
                <div class="gp-ring-summary-title">今日小结</div>
                <div v-for="(c, i) in daymapCounts" :key="i" class="gp-ring-summary-row">
                  <span class="gp-ring-dot" :class="c.type"></span>{{ c.label }}<b>{{ c.count }}</b>
                </div>
              </div>
              <div class="gp-ring-cheer">{{ daymap.summary }}</div>
            </div>
            <!-- 外圈时段节点 -->
            <button
              v-for="(n, i) in ringNodes" :key="i"
              class="gp-ring-node"
              :class="n.type.toLowerCase()"
              :style="{ left: n.x + 'px', top: n.y + 'px' }"
              @click="go(n.link)"
            >
              <span class="gp-ring-node-time">{{ n.time }}</span>
              <span class="gp-ring-node-title">{{ n.title }}</span>
              <span class="gp-ring-node-status">{{ n.status }}</span>
            </button>
          </div>
          <div class="gp-ring-legend">
            <span><i class="gp-ring-dot process"></i>流程审批</span>
            <span><i class="gp-ring-dot task"></i>协作任务</span>
            <span><i class="gp-ring-dot attend"></i>考勤记录</span>
          </div>
        </div>
        <el-empty v-else description="今天还没有记录，先去处理几件事吧" :image-size="60" />
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount, watch, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Headset, Moon, Setting, Close, Calendar, List, Bell, QuestionFilled, Microphone } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { usePetStore } from '@/stores/pet'
import {
  petHomeApi, petDaymapApi, petIntentApi, petActionApi,
  petProfileApi, petSaveProfileApi, petDismissApi
} from '@/api/pet'
// 复用 AI 模块完整链路：问答 / 工具调用 / 人工确认 / 高频操作
import { aiChatApi, aiExecutionApi, aiExecutionStreamApi, aiDecideActionApi } from '@/api/ai'
import { requestKey, needsPolling, actionLabels } from '@/views/ai/execution'

const router = useRouter()
const userStore = useUserStore()
const petStore = usePetStore()

const expanded = ref(false)
const answering = ref(false)
const input = ref('')
const messages = ref([])
const home = reactive({ todoCount: 0, processTodoCount: 0, rdmTodoCount: 0, unreadNotice: 0, todos: [], notices: [], urgent: null })
const profile = reactive({ petName: '小鲸', skin: 'dsh', enabled: true, soundOn: false })
const soundOn = ref(false)
const quietRange = ref([]) // 默认不启用免打扰，用户可在设置里选时段
const settingsVisible = ref(false)
const daymapVisible = ref(false)
const daymapLoading = ref(false)
const daymap = reactive({ segments: [], summary: '' })
const snoozed = ref(false)
const bubble = ref('')
const state = ref('idle')
const recording = ref(false)
const ctxVisible = ref(false)
const ctxPos = reactive({ left: '0px', top: '0px' })
const msgBox = ref(null)
const petBtn = ref(null)
const dragging = ref(false)

// 可选形象（dsh = 原小鲸，其余来自 crosspet，CC BY-NC-SA 4.0）
const skins = [
  { id: 'dsh', name: '小鲸', thumb: '/pet/character.png' },
  { id: 'claude', name: 'Claude', thumb: '/pet/crosspet/claude/avatar.webp' },
  { id: 'gpt', name: 'GPT', thumb: '/pet/crosspet/gpt/avatar.webp' },
  { id: 'gemini', name: 'Gemini', thumb: '/pet/crosspet/gemini/avatar.webp' },
  { id: 'glm', name: 'GLM', thumb: '/pet/crosspet/glm/avatar.webp' }
]
const isDsh = computed(() => !profile.skin || profile.skin === 'dsh')
// 昵称跟随形象：若昵称是旧形象名或未改过，自动显示当前形象名；用户自定义昵称保留
const DEFAULT_NAMES = ['小鲸', 'Claude', 'GPT', 'Gemini', 'GLM']
const displayName = computed(() => {
  const skinName = skins.find(s => s.id === profile.skin)?.name || '小鲸'
  return DEFAULT_NAMES.includes(profile.petName) ? skinName : (profile.petName || skinName)
})

// 原小鲸动画（dsh-pet 透明 WebM，CC BY-NC-SA 4.0，见 README 署名）
const ANIM_DSH = {
  idle: '/pet/idle.webm', thinking: '/pet/thinking.webm', working: '/pet/working.webm',
  remind: '/pet/murmur.webm', sleep: '/pet/sleep.webm', celebrate: '/pet/celebrate.webm',
  click: '/pet/click.webm', wave: '/pet/wave.webm',
  archive: '/pet/archive.webm', angry: '/pet/angry.webm', drink: '/pet/drink.webm',
  eat: '/pet/eat.webm', hello: '/pet/hello.webm', shy: '/pet/shy.webm',
  'sleep-start': '/pet/sleep-start.webm', 'sleep-end': '/pet/sleep-end.webm'
}
const petVideo = computed(() => {
  const st = state.value
  if (isDsh.value) return ANIM_DSH[st] || ANIM_DSH.idle
  return `/pet/crosspet/${profile.skin}/${st}.webp`
})
const stateText = computed(() => ({
  idle: '待机中', thinking: '思考中', working: '整理中', remind: '有待办提醒', sleep: '免打扰中',
  celebrate: '完成啦', click: '你好呀', wave: '跳舞中', archive: '整理归档中',
  angry: '哼，不理你', drink: '喝水中', eat: '吃饭中', hello: '开心跃动',
  shy: '害羞啦', 'sleep-start': '准备睡觉', 'sleep-end': '刚睡醒'
}[state.value] || '待机中'))
// 睡觉覆盖：null=跟随后端时段规则，true=手动睡觉，false=手动唤醒（本会话内不再被轮询覆盖）
const sleepOverride = ref(null)
// 后端同时下发"当前状态"和"不受免打扰影响的唤醒状态"及各自气泡，手动唤醒时只切换视角，文案仍由后端给
let awakeState = 'idle'
let lastAwakeBubble = ''
let lastSleepBubble = ''
// 权威状态：临时动画结束后必须回到它，不能按"有待办就 remind"猜，否则会把后端的 sleep 覆盖掉
const baseState = ref('idle')
// 临时动画（click/celebrate 等）只改 state 不改 baseState，月亮必须按 baseState 判断，否则点开睡觉中的桌宠会短暂不亮
const isSleeping = computed(() => baseState.value === 'sleep' || state.value === 'sleep' || state.value === 'sleep-start')
const sleepBtnText = computed(() => isSleeping.value ? '起床 / 结束免打扰' : '睡觉 / 免打扰')
// 普通气泡：催办已由围绕桌宠的小气泡展示，这里不再重复显示大催办气泡
const showBubble = computed(() => bubble.value)
const urgentLevel = computed(() => '')
// 围绕桌宠的小气泡：最多 5 条，P0 优先；精练文案由后端 short 字段给出
const orbitUrges = computed(() => (home.urgent?.items || []).slice(0, 4))
// 桌宠周围 4 个气泡：左右各两个，尾巴紧贴角色（参考图布局）
// 桌宠容器 150x150，角色实际在容器中偏下，气泡贴着容器边缘即可
const ORBIT_SLOTS = [
  { right: '146px', top: '2px',  tail: 'right' },  // 左一（头部左侧）
  { right: '146px', top: '58px', tail: 'right' },  // 左二（身体左侧）
  { left: '146px',  top: '2px',  tail: 'left' },   // 右一（头部右侧）
  { left: '146px',  top: '58px', tail: 'left' }    // 右二（身体右侧）
]
// 待办条：所有被催办的流程按 P0>新催办 置顶
function urgeOfTodo(todoId) {
  const items = home.urgent?.items
  if (!items) return null
  return items.find(i => String(i.processId) === String(todoId)) || null
}
const sortedTodos = computed(() => {
  if (!home.urgent?.items?.length) return home.todos
  const rank = (t) => {
    const u = urgeOfTodo(t.id)
    if (!u) return 99
    return u.level === 'P0' ? 0 : (u.level === 'P1' ? 1 : 2)
  }
  return [...home.todos].sort((a, b) => rank(a) - rank(b))
})

// 临时播放某个动画，结束后恢复常态（不落库、纯展示）
let tempTimer = null
function playTemp(anim, ms = 1800, restore = null) {
  if (tempTimer) clearTimeout(tempTimer)
  state.value = anim
  tempTimer = setTimeout(() => {
    state.value = restore || baseState.value
  }, ms)
}
const todos = computed(() => home.todos || [])
// 角标只显示全量待办数；未读通知由顶部小铃铛显示，避免两处数字口径不一致
const badge = computed(() => Number(home.todoCount || 0))

// 可视化日程：把时段按椭圆轨迹分布到外圈（800×520 舞台）
const ringNodes = computed(() => {
  const segs = daymap.segments || []
  if (!segs.length) return []
  const n = Math.min(segs.length, 12)
  const cx = 400, cy = 260, rx = 330, ry = 205
  return segs.slice(0, 12).map((s, i) => {
    // 从顶部开始顺时针
    const angle = -Math.PI / 2 + (i * 2 * Math.PI / n)
    return {
      time: shortTime(s.time),
      title: s.title,
      status: s.status || typeText(s.type),
      type: s.type,
      link: s.link,
      x: Math.round(cx + rx * Math.cos(angle) - 66),
      y: Math.round(cy + ry * Math.sin(angle) - 26)
    }
  })
})
const daymapCounts = computed(() => {
  const segs = daymap.segments || []
  return [
    { type: 'process', label: '流程审批', count: segs.filter(s => s.type === 'PROCESS').length },
    { type: 'task', label: '协作任务', count: segs.filter(s => s.type === 'TASK').length },
    { type: 'attend', label: '考勤记录', count: segs.filter(s => s.type === 'ATTEND').length }
  ]
})

// 位置：折叠态靠右下但往左留出一圈气泡的空间，可拖拽
const petPos = reactive({ right: '170px', bottom: '18px', left: '', top: '' })
const panelPos = reactive({ right: '18px', bottom: '84px' })
let petOffset = { x: 0, y: 0 }
let panelOffset = { x: 0, y: 0 }

// 切回标签页/窗口时立即同步，避免离开期间待办和催办已经变化
function onPageVisible() {
  if (!document.hidden) loadHome()
}

onMounted(async () => {
  petStore.syncUser(userStore.userInfo?.userId)
  await loadHome()
  // 15 秒轮询：只取聚合数据，不落地待办业务
  const timer = setInterval(loadHome, 15000)
  // 审批等业务页面操作成功后发 oa-pet-refresh，桌宠立即重算催办气泡
  window.addEventListener('oa-pet-refresh', loadHome)
  window.addEventListener('focus', onPageVisible)
  document.addEventListener('visibilitychange', onPageVisible)
  onBeforeUnmount(() => {
    clearInterval(timer)
    window.removeEventListener('oa-pet-refresh', loadHome)
    window.removeEventListener('focus', onPageVisible)
    document.removeEventListener('visibilitychange', onPageVisible)
  })
})

// 根据手动覆盖选最终状态；文案只取后端返回的对应视图，不在前端拼业务文案
function resolvePetState(data) {
  if (sleepOverride.value === true) return 'sleep'
  if (sleepOverride.value === false) {
    // 后端老版本没有 awakeState 时，按"当前待办/未读"兜底，保证手动唤醒仍生效
    awakeState = data.awakeState || (data.quiet ? (data.todos?.length ? 'remind' : 'idle') : (data.state || 'idle'))
    return awakeState
  }
  awakeState = data.awakeState || data.state || 'idle'
  return data.state || 'idle'
}

function resolvePetBubble(data, finalState) {
  // 两套文案都先缓存，手动点击睡觉/起床时也能立刻拿到后端给的对应文案
  lastSleepBubble = data.bubble || lastSleepBubble
  lastAwakeBubble = data.awakeBubble || (data.quiet ? '' : data.bubble) || lastAwakeBubble
  if (finalState === 'sleep') return lastSleepBubble
  // P0 催办只负责切 angry 动画和彩色小气泡，不抢占白色常规气泡
  return lastAwakeBubble
}

async function loadHome() {
  // 请求发出时的用户：响应回来时若已切换账号，丢弃这次结果，避免把 A 的皮肤写到 B 名下
  const reqUid = String(userStore.userInfo?.userId || '')
  try {
    const data = await petHomeApi()
    if (!data) return
    if (String(userStore.userInfo?.userId || '') !== reqUid) return
    Object.assign(home, {
      todoCount: data.todoCount || 0,
      processTodoCount: data.processTodoCount || 0,
      rdmTodoCount: data.rdmTodoCount || 0,
      unreadNotice: data.unreadNotice || 0,
      urgent: data.urgent || null,
      todos: data.todos || [],
      notices: data.notices || []
    })
    if (data.profile) {
      // 后端 JdbcTemplate 返回下划线字段，这里映射成前端驼峰
      profile.petName = data.profile.pet_name || data.profile.petName || '小鲸'
      profile.skin = data.profile.skin || 'dsh'
      petStore.setSkin(reqUid, profile.skin)
      profile.enabled = Number(data.profile.enabled ?? 1) === 1
      const qb = data.profile.quiet_begin, qe = data.profile.quiet_end
      if (qb && qe) quietRange.value = [new Date(`2026-01-01T${qb}:00`), new Date(`2026-01-01T${qe}:00`)]
    }
    // 先按手动覆盖选状态，再让 P0 催办覆盖非睡眠状态；气泡必须取同一状态的后端文案
    let finalState = resolvePetState(data)
    if (data.urgent?.level === 'P0' && finalState !== 'sleep') finalState = 'angry'
    baseState.value = finalState
    state.value = finalState
    bubble.value = resolvePetBubble(data, finalState)
    soundOn.value = Number(data.profile?.sound_on ?? data.profile?.soundOn ?? 0) === 1
    // 首次进入放一句碎碎念
    if (!messages.value.length && data.murmur) {
      messages.value.push({ role: 'pet', text: data.murmur })
    }
    // 有新待办时弹出系统通知（浏览器通知，不打扰）
    if (badge.value > 0 && 'Notification' in window && Notification.permission === 'granted') {
      // 只在角标变化时提示，避免 60 秒一次骚扰
      if (lastBadge !== null && badge.value > lastBadge) {
        new Notification('OA 桌宠提醒', { body: `你有 ${badge.value} 件待办/通知待处理` })
      }
    }
    lastBadge = badge.value
  } catch (_) { /* 静默失败，不影响页面 */ }
}
let lastBadge = null

function onPetClick() {
  if (dragging.value) return
  expanded.value = true
  playTemp('click', 1200)
  nextTick(scrollBottom)
}

// 摸摸头：随机卖个萌
function patHead() {
  const pool = ['hello', 'shy', 'angry']
  playTemp(pool[Math.floor(Math.random() * pool.length)], 1800)
}

function scrollBottom() {
  if (msgBox.value) msgBox.value.scrollTop = msgBox.value.scrollHeight
}

async function send() {
  const text = input.value.trim()
  if (!text || answering.value) return
  input.value = ''
  messages.value.push({ role: 'me', text })
  messages.value.push({ role: 'pet', text: '', loading: true })
  scrollBottom()
  // 直接走 AI 模块完整链路（问答 + 工具调用 + 人工确认 + 高频操作），与 AI 办公页同一套能力
  await askAI(text)
}

async function quickAsk(q) {
  expanded.value = true
  input.value = q
  await send()
}

// 复用 AI 模块完整执行链路：/chat 提交 → SSE 打字流 → 待确认动作 → 轮询兜底
async function askAI(text) {
  answering.value = true
  state.value = 'thinking'
  const last = messages.value[messages.value.length - 1]
  try {
    const res = await aiChatApi({
      conversationId: null,
      mode: 'CHAT',
      // 必须原样发送用户问题：AI 模块的 system prompt 有完整工具调用规范，
      // 加桌宠人设前缀会把模型带偏成"闲聊模式"，导致不调用工具、敷衍回复
      content: text,
      requestKey: requestKey()
    })
    const executionId = res?.executionId
    if (!executionId) throw new Error(res?.msg || '未获得执行编号')
    last.executionId = executionId
    // 保持思考动效，直到 SSE 吐出第一个字（提交执行单很快，过早关闭会变成空白气泡）
    await streamExecution(executionId, last)
  } catch (e) {
    last.loading = false
    last.text = '抱歉，这边暂时连不上 AI 服务：' + (e?.message || '请稍后再试')
  } finally {
    answering.value = false
    scrollBottom()
  }
}

// SSE 打字流，结束用执行详情收敛；异常静默，交给轮询兜底
async function streamExecution(executionId, msg) {
  try {
    await aiExecutionStreamApi(executionId, {
      onToken: (t) => {
        // 工具调用阶段 SSE 会推空 token，必须忽略，否则动效关了但文字还没来 → 空蓝块
        if (!t) return
        if (msg.loading) msg.loading = false
        msg.text += t
        scrollBottom()
      },
      onDone: async () => {
        const detail = await aiExecutionApi(executionId)
        applyExecution(detail, msg)
        speak(msg.text)
        playTemp('celebrate', 2000)
      }
    })
  } catch (_) {
    // 轮询兜底
    pollExecution(executionId, msg)
  }
}

// 把执行详情的字段/applied actions 合并到消息，渲染确认卡片
function applyExecution(detail, msg) {
  if (!detail) return
  if (detail.content) {
    msg.text = detail.content
    msg.loading = false
  } else if (detail.status && !needsPolling(detail)) {
    // 执行已结束但没有正文（如纯工具操作），也不能一直转圈
    msg.loading = false
    if (!msg.text) msg.text = '操作已完成。'
  }
  msg.status = detail.status
  msg.actions = detail.actions || []
  msg.executionId = detail.executionId || msg.executionId
}

// SSE 断了或慢时轮询执行状态（最多 20 次，约 30 秒）
async function pollExecution(executionId, msg, times = 20) {
  for (let i = 0; i < times; i++) {
    await new Promise(r => setTimeout(r, 1500))
    try {
      const detail = await aiExecutionApi(executionId)
      applyExecution(detail, msg)
      if (!needsPolling(detail)) {
        speak(msg.text)
        playTemp('celebrate', 2000)
        return
      }
    } catch (_) { /* 继续重试 */ }
  }
}

// AI 提议的写操作：必须用户点确认才执行（复用 AI 模块的确认闸门）
async function decideAction(msg, action, approved) {
  action.busy = true
  try {
    const detail = await aiDecideActionApi(msg.executionId, action.actionId, approved)
    applyExecution(detail, msg)
    await loadHome()
  } catch (e) {
    action.busy = false
    action.error = e?.message || '操作失败'
  }
}

function actionTitle(action) {
  return actionLabels[action.tool] || action.display || action.tool || '待确认操作'
}

async function confirmAction(msg, yes) {
  const res = await petActionApi(msg.action.intent, msg.action.params, yes)
  msg.action.done = true
  msg.action.result = res?.message || (yes ? '已执行' : '已取消')
  if (yes && res?.success) state.value = 'celebrate'
  await loadHome()
}

function speak(text) {
  if (!soundOn.value || !('speechSynthesis' in window)) return
  try {
    const u = new SpeechSynthesisUtterance(text.replace(/<[^>]+>/g, '').slice(0, 200))
    u.lang = 'zh-CN'
    u.rate = 1.05
    speechSynthesis.cancel()
    speechSynthesis.speak(u)
  } catch (_) {}
}

function toggleSound() {
  soundOn.value = !soundOn.value
  // 关闭时立即掐断正在播报的语音，否则当前这句会继续读完
  if (!soundOn.value && 'speechSynthesis' in window) {
    try { speechSynthesis.cancel() } catch (_) {}
  }
  petSaveProfileApi({ soundOn: soundOn.value ? 1 : 0 }).catch(() => {})
  ElMessage.success(soundOn.value ? '语音朗读已开启' : '语音朗读已关闭')
}

// 组件卸载时也停止播报，避免离开页面后还在响
onBeforeUnmount(() => {
  if ('speechSynthesis' in window) {
    try { speechSynthesis.cancel() } catch (_) {}
  }
})

async function sleepToggle() {
  if (isSleeping.value) {
    // 起床：标记手动唤醒，动画结束后回到后端给的"唤醒视图"状态与文案
    sleepOverride.value = false
    baseState.value = awakeState || (home.todos?.length ? 'remind' : 'idle')
    playTemp('sleep-end', 1600, baseState.value)
    bubble.value = lastAwakeBubble
  } else {
    // 睡觉：手动覆盖时段规则，气泡同步取后端给的睡眠文案
    sleepOverride.value = true
    baseState.value = 'sleep'
    playTemp('sleep-start', 1500, 'sleep')
    bubble.value = lastSleepBubble
  }
}

function toggleRecognition() {
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition
  if (!SR) { ElMessage.warning('当前浏览器不支持语音输入，请用 Chrome/Edge'); return }
  if (recording.value) return
  const rec = new SR()
  rec.lang = 'zh-CN'
  rec.interimResults = false
  recording.value = true
  rec.onresult = (e) => { input.value = e.results[0][0].transcript; send() }
  rec.onerror = () => { recording.value = false }
  rec.onend = () => { recording.value = false }
  rec.start()
}

async function openDaymap() {
  daymapVisible.value = true
  daymapLoading.value = true
  try {
    const data = await petDaymapApi()
    Object.assign(daymap, { segments: data?.segments || [], summary: data?.summary || '' })
  } catch (_) { daymap.segments = [] }
  finally { daymapLoading.value = false }
}

// 带 query 的深链（催办气泡 → 流程详情等）每次都换一个一次性参数再跳：
// 地址与上次完全相同时 vue-router 视为重复导航直接忽略，页面既不重新挂载、也读不到 query，
// 详情就再也弹不出来；命中 keep-alive 里的旧实例时同样会沿用旧状态，所以这里强制一次全新进入
let goSeq = 0
function go(path) {
  if (!path) return
  expanded.value = false
  if (path.includes('?')) {
    router.push(`${path}&_t=${++goSeq}`).catch(() => {})
    return
  }
  router.push(path).catch(() => {})
}

function typeText(t) {
  return { PROCESS: '审批', TASK: '任务', ATTEND: '考勤' }[t] || t
}
function shortTime(t) {
  if (!t) return ''
  return String(t).replace('T', ' ').slice(5, 16)
}

// 打开设置时：把昵称输入框同步为当前显示名（跟随形象的 displayName），
// 否则数据库里存的是默认"小鲸"，而标题显示"GLM"，用户改名时看到的是错的初始值
function openSettings() {
  profile.petName = displayName.value
  settingsVisible.value = true
}

function saveSettings() {
  const [b, e] = quietRange.value || []
  const fmt = d => d instanceof Date ? `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}` : ''
  petSaveProfileApi({
    petName: profile.petName, skin: profile.skin, enabled: profile.enabled ? 1 : 0,
    soundOn: soundOn.value ? 1 : 0,
    quietBegin: fmt(b), quietEnd: fmt(e)
  }).then(() => { settingsVisible.value = false; ElMessage.success('已保存'); loadHome() })
}

// 折叠态拖拽
function startPetDrag(e) {
  if (expanded.value) return
  const r = petBtn.value.getBoundingClientRect()
  petOffset = { x: e.clientX - r.left, y: e.clientY - r.top }
  dragging.value = false
  const move = (ev) => {
    dragging.value = true
    petPos.left = `${ev.clientX - petOffset.x}px`
    petPos.top = `${ev.clientY - petOffset.y}px`
    petPos.right = ''
    petPos.bottom = ''
  }
  const up = () => { document.removeEventListener('mousemove', move); document.removeEventListener('mouseup', up) }
  document.addEventListener('mousemove', move)
  document.addEventListener('mouseup', up)
}

// 小窗拖动（只拖标题栏）
function startDrag(e) {
  const panel = document.querySelector('.gp-panel')
  if (!panel) return
  const r = panel.getBoundingClientRect()
  panelOffset = { x: e.clientX - r.left, y: e.clientY - r.top }
  const move = (ev) => {
    panelPos.right = ''
    panelPos.bottom = ''
    panelPos.left = `${ev.clientX - panelOffset.x}px`
    panelPos.top = `${ev.clientY - panelOffset.y}px`
  }
  const up = () => { document.removeEventListener('mousemove', move); document.removeEventListener('mouseup', up) }
  document.addEventListener('mousemove', move)
  document.addEventListener('mouseup', up)
}

function onContextMenu(e) {
  ctxPos.left = `${Math.min(e.clientX, window.innerWidth - 160)}px`
  ctxPos.top = `${Math.min(e.clientY, window.innerHeight - 320)}px`
  ctxVisible.value = true
}

function ctxAction(action) {
  ctxVisible.value = false
  if (action === 'click') patHead()
  else if (action === 'sleep') sleepToggle()
  else if (action === 'daymap') { playTemp('archive', 1500); openDaymap() }
  else if (action === 'todo') { playTemp('archive', 1200); go('/process/myTodo') }
  else if (action === 'notice') go('/notice/list')
  else if (action === 'eat') playTemp(Math.random() > 0.5 ? 'eat' : 'drink', 2600)
  else if (action === 'dance') playTemp('wave', 2200)
  else if (action === 'mute') toggleSound()
  else if (action === 'hide') {
    expanded.value = false
    petDismissApi(10)
    petStore.setVisible(userStore.userInfo?.userId, false)
    ElMessage({ message: '桌宠已隐藏，可在「系统设置 → 桌宠助手」重新开启', type: 'info', duration: 4000 })
  }
}

watch(() => userStore.userInfo?.userId, (uid) => {
  messages.value = []
  sleepOverride.value = null
  petStore.syncUser(uid)
  loadHome()
})

// 系统设置里切换形象后即时生效（store 按用户存 localStorage）
watch(() => petStore.skin, (skin) => {
  profile.skin = skin || 'dsh'
})

// 系统设置宠物页的工具按钮：摸摸头 / 语音朗读
function onPetActionEvent(e) {
  const action = e?.detail?.action
  if (action === 'pat') patHead()
  else if (action === 'sound') toggleSound()
}
onMounted(() => window.addEventListener('oa-pet-action', onPetActionEvent))
onBeforeUnmount(() => window.removeEventListener('oa-pet-action', onPetActionEvent))
</script>

<style scoped lang="scss">
.gp-root { position: fixed; inset: 0; pointer-events: none; z-index: 2100; }
.gp-root > * { pointer-events: auto; }

/* 折叠态宠物 */
.gp-pet {
  position: fixed; width: 150px; height: 150px; right: 12px; bottom: 12px;
  cursor: grab; user-select: none; transition: transform .15s;
  &:hover { transform: scale(1.05); }
  &.gp-dragging { cursor: grabbing; }
}
/* 原素材四周留白多，放大视频内容本身而不是容器，避免占太多屏幕 */
.gp-pet-video {
  width: 100%; height: 100%; object-fit: contain; pointer-events: none;
  transform: scale(1.75); transform-origin: center 68%;
}
/* crosspet animated WebP：本身就是完整立绘，不需要放大 */
img.gp-pet-video { transform: none; }
/* 简约思考气泡：白色圆角矩形 + 下方两个思考小圆点（参考 Codex/Claude 桌宠风格） */
.gp-bubble {
  position: absolute; bottom: 172px; left: 50%; transform: translateX(-50%);
  width: max-content; min-width: 96px; max-width: 200px;
  padding: 8px 13px; border-radius: 8px;
  background: #fff; color: #303133;
  box-shadow: 0 4px 14px rgba(0,0,0,.2);
  font-size: 12px; font-weight: 600; line-height: 1.4; text-align: center;
  z-index: 3;
  span { display: block; word-break: break-all; }
  /* 两个小圆点：大圆贴近气泡，小圆在左下，均上移到宠物头顶之上避免被遮住 */
  &::before, &::after {
    content: ''; position: absolute; left: 50%; border-radius: 50%; background: #fff;
    box-shadow: 0 2px 6px rgba(0,0,0,.14);
  }
  &::before { width: 8px; height: 8px; bottom: -15px; margin-left: -6px; }
  &::after { width: 5px; height: 5px; bottom: -27px; margin-left: -17px; }
}
/* 催办分级气泡：颜色与当前主题混合，浅/深色主题都清晰 */
.gp-bubble-P0 {
  max-width: 260px;
  background: color-mix(in srgb, #f56c6c 16%, var(--oa-surface, #fff));
  color: color-mix(in srgb, #f56c6c 78%, var(--oa-text, #303133));
  border: 1px solid color-mix(in srgb, #f56c6c 55%, var(--oa-border, #eef2f8));
  box-shadow: 0 4px 18px color-mix(in srgb, #f56c6c 26%, transparent);
  animation: gp-urge-pulse 1.6s ease-in-out infinite;
  &::before, &::after { background: color-mix(in srgb, #f56c6c 16%, var(--oa-surface, #fff)); }
  .gp-bubble-go { font-size: 10px; margin-top: 4px; color: inherit; font-weight: 700; }
}
.gp-bubble-count {
  display: inline-block; margin-left: 6px; padding: 0 4px; border-radius: 3px;
  background: color-mix(in srgb, currentColor 18%, transparent); font-style: normal; font-size: 10px;
}
.gp-bubble-P1 {
  max-width: 250px;
  background: color-mix(in srgb, #e6a23c 16%, var(--oa-surface, #fff));
  color: color-mix(in srgb, #e6a23c 72%, var(--oa-text, #303133));
  border: 1px solid color-mix(in srgb, #e6a23c 50%, var(--oa-border, #eef2f8));
  &::before, &::after { background: color-mix(in srgb, #e6a23c 16%, var(--oa-surface, #fff)); }
  .gp-bubble-go { font-size: 10px; margin-top: 4px; color: inherit; font-weight: 700; }
}
.gp-bubble-P2 {
  max-width: 240px;
  background: color-mix(in srgb, #67c23a 14%, var(--oa-surface, #fff));
  color: color-mix(in srgb, #67c23a 65%, var(--oa-text, #303133));
  border: 1px solid color-mix(in srgb, #67c23a 45%, var(--oa-border, #eef2f8));
  &::before, &::after { background: color-mix(in srgb, #67c23a 14%, var(--oa-surface, #fff)); }
  .gp-bubble-go { font-size: 10px; margin-top: 4px; color: inherit; font-weight: 700; }
}
@keyframes gp-urge-pulse {
  0%, 100% { box-shadow: 0 4px 18px color-mix(in srgb, #f56c6c 26%, transparent); }
  50% { box-shadow: 0 4px 26px color-mix(in srgb, #f56c6c 50%, transparent); }
}

/* 围绕桌宠的催办气泡：左右各二，尾巴指向角色；三种颜色对应 P0/P1/P2 级别 */
.gp-orbit-urge {
  position: absolute; z-index: 4;
  width: max-content; padding: 5px 10px;
  border: 1px solid var(--oa-border, #eef2f8); border-radius: 9px;
  background: var(--oa-surface, #fff); color: var(--oa-text, #303133);
  box-shadow: 0 2px 8px rgba(0,0,0,.14);
  font-size: 11px; font-weight: 700; white-space: nowrap; cursor: pointer;
  text-shadow: 0 1px 2px var(--oa-surface, #fff), 0 0 3px var(--oa-surface, #fff);
  pointer-events: auto; transition: filter .16s;
  &:hover { filter: brightness(1.06); }
  /* 三色分级：红=P0 紧急，橙=P1 催促，绿=P2 普通 */
  &.orbit-P0 { --urge-bg: #f56c6c2e; --urge-border: #f56c6c88; border-color: #f56c6c88; background: #f56c6c2e; color: #f56c6c; }
  &.orbit-P1 { --urge-bg: #e6a23c2e; --urge-border: #e6a23c88; border-color: #e6a23c88; background: #e6a23c2e; color: #d48806; }
  &.orbit-P2 { --urge-bg: #67c23a2e; --urge-border: #67c23a88; border-color: #67c23a88; background: #67c23a2e; color: #389e0d; }
  /* 指向桌宠的小三角尾巴：大三角描边 + 小三角填充，颜色跟级别一致 */
  &::before, &::after {
    content: ''; position: absolute; width: 0; height: 0;
    border-style: solid; border-color: transparent;
  }
  &.tail-right::before { right: -13px; top: 50%; margin-top: -6px; border-width: 6px 0 6px 6px; border-left-color: var(--urge-border, var(--oa-border, #eef2f8)); }
  &.tail-right::after  { right: -11px; top: 50%; margin-top: -5px; border-width: 5px 0 5px 5px; border-left-color: var(--urge-bg, var(--oa-surface, #fff)); }
  &.tail-left::before  { left: -13px; top: 50%; margin-top: -6px; border-width: 6px 6px 6px 0; border-right-color: var(--urge-border, var(--oa-border, #eef2f8)); }
  &.tail-left::after   { left: -11px; top: 50%; margin-top: -5px; border-width: 5px 5px 5px 0; border-right-color: var(--urge-bg, var(--oa-surface, #fff)); }
  &.tail-bottom::before { bottom: -13px; left: 50%; margin-left: -6px; border-width: 6px 6px 0; border-top-color: var(--urge-border, var(--oa-border, #eef2f8)); }
  &.tail-bottom::after  { bottom: -11px; left: 50%; margin-left: -5px; border-width: 5px 5px 0; border-top-color: var(--urge-bg, var(--oa-surface, #fff)); }
}

/* 对话小窗 */
.gp-panel {
  position: fixed; width: 340px; height: 460px; display: flex; flex-direction: column;
  background: var(--oa-surface, #fff); border: 1px solid var(--oa-border, #eef2f8);
  border-radius: 8px; box-shadow: 0 12px 40px rgba(0,0,0,.22); overflow: hidden;
}
.gp-pop-enter-active, .gp-pop-leave-active { transition: opacity .18s, transform .18s; }
.gp-pop-enter-from, .gp-pop-leave-to { opacity: 0; transform: translateY(12px) scale(.97); }

.gp-head {
  display: flex; align-items: center; justify-content: space-between;
  padding: 8px 10px; border-bottom: 1px solid var(--oa-border, #eef2f8); cursor: move;
}
.gp-head-left { display: flex; align-items: center; gap: 8px; }
.gp-head-avatar {
  display: inline-flex; align-items: center; justify-content: center;
  width: 52px; height: 52px; border-radius: 6px; overflow: hidden;
  background: var(--oa-hover, #f3f7ff);
  video { width: 100%; height: 100%; object-fit: contain; transform: scale(1.7); }
  img { width: 100%; height: 100%; object-fit: contain; }
}
.gp-head-title { display: flex; flex-direction: column; line-height: 1.25; }
.gp-head-title b { font-size: 13px; color: var(--oa-text, #303133); }
.gp-head-title small { font-size: 11px; color: var(--oa-muted, #909399); }
.gp-head-actions { display: flex; gap: 2px; }
.gp-icon-btn {
  width: 26px; height: 26px; border: none; background: transparent; cursor: pointer;
  color: var(--oa-muted, #909399); border-radius: 4px; display: flex; align-items: center; justify-content: center;
  &:hover { background: var(--oa-hover, #f3f7ff); }
  &.on { color: var(--oa-primary, #409eff); }
}

/* 头顶待办条 */
.gp-todo-strip {
  padding: 6px 10px 8px; border-bottom: 1px solid var(--oa-border, #eef2f8);
  background: var(--oa-hover, #f3f7ff);
}
.gp-strip-title {
  display: flex; justify-content: space-between; align-items: center;
  font-size: 11px; color: var(--oa-muted, #909399); margin-bottom: 4px;
}
.gp-strip-list { display: flex; flex-direction: column; gap: 3px; }
.gp-strip-item {
  display: flex; align-items: center; gap: 6px; width: 100%; text-align: left;
  border: 1px solid transparent; background: var(--oa-surface, #fff); border-radius: 4px;
  padding: 4px 6px; cursor: pointer; font-size: 12px; color: var(--oa-text, #303133);
  &:hover { border-color: var(--oa-primary, #409eff); }
}
.gp-strip-dot { width: 6px; height: 6px; border-radius: 50%; background: var(--oa-primary, #409eff); flex-shrink: 0;
  &.hot { background: #f56c6c; } }
.gp-strip-name { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.gp-strip-item.urged {
  border-color: color-mix(in srgb, #f56c6c 55%, var(--oa-border, #eef2f8));
  background: color-mix(in srgb, #f56c6c 14%, var(--oa-surface, #fff));
  .gp-strip-name { color: color-mix(in srgb, #f56c6c 80%, var(--oa-text, #303133)); font-weight: 600; }
}
.gp-strip-urge { flex-shrink: 0; padding: 0 4px; border-radius: 3px; color: #fff; font-size: 10px; font-weight: 700; background: #67c23a; }
.gp-strip-urge.urge-P1 { background: #e6a23c; }
.gp-strip-urge.urge-P0 { background: #f56c6c; }
.gp-strip-tag { font-size: 10px; color: var(--oa-muted, #909399); }

/* 消息流 */
.gp-messages { flex: 1; overflow-y: auto; padding: 10px; scrollbar-width: thin; }
.gp-msg { margin-bottom: 10px; display: flex; flex-direction: column; align-items: flex-start; }
.gp-msg.me { align-items: flex-end; }
.gp-msg-bubble {
  max-width: 86%; padding: 7px 10px; border-radius: 6px; font-size: 12px; line-height: 1.6;
  background: var(--oa-hover, #f3f7ff); color: var(--oa-text, #303133); word-break: break-word;
}
.gp-msg.me .gp-msg-bubble { background: var(--oa-primary, #409eff); color: #fff; }
/* 思考中动态效果：跳点 + 呼吸文案，让等待过程明确可见 */
.gp-msg-bubble.gp-thinking {
  display: inline-flex; align-items: center; gap: 8px;
  animation: gp-think-breathe 1.8s ease-in-out infinite;
}
.gp-thinking-dots { display: inline-flex; gap: 4px; align-items: center;
  i { width: 6px; height: 6px; border-radius: 50%; background: var(--oa-primary, #409eff); animation: gp-think-bounce 1.1s ease-in-out infinite;
    &:nth-child(2) { animation-delay: .15s; }
    &:nth-child(3) { animation-delay: .3s; } }
}
.gp-thinking-text { font-size: 11px; color: var(--oa-muted, #909399); }
@keyframes gp-think-bounce { 0%,60%,100% { transform: translateY(0); opacity: .45; } 30% { transform: translateY(-5px); opacity: 1; } }
@keyframes gp-think-breathe { 0%,100% { box-shadow: 0 0 0 0 rgba(64,158,255,0); } 50% { box-shadow: 0 0 0 4px rgba(64,158,255,.12); } }
@keyframes gp-blink { 0%,100% { opacity: .3; } 50% { opacity: 1; } }
.gp-action-card {
  margin-top: 6px; padding: 8px; border: 1px solid var(--oa-primary, #409eff); border-radius: 6px;
  background: var(--oa-surface, #fff); max-width: 92%;
}
.gp-action-title { font-size: 12px; color: var(--oa-text, #303133); margin-bottom: 6px; }
.gp-action-args { font-size: 10px; color: var(--oa-muted, #909399); line-height: 1.5; margin-bottom: 6px; word-break: break-all; }
.gp-action-btns { display: flex; gap: 6px; }
.gp-action-done { margin-top: 4px; font-size: 11px; color: var(--oa-muted, #909399); }

/* 快捷入口 + 输入 */
.gp-shortcuts {
  display: flex; gap: 4px; padding: 6px 10px; border-top: 1px solid var(--oa-border, #eef2f8);
  button {
    flex: 1; display: flex; flex-direction: column; align-items: center; gap: 2px;
    border: none; background: transparent; color: var(--oa-muted, #909399); cursor: pointer;
    font-size: 10px; border-radius: 4px; padding: 4px 0;
    &:hover { background: var(--oa-hover, #f3f7ff); color: var(--oa-primary, #409eff); }
  }
}
.gp-input-row { display: flex; align-items: center; gap: 6px; padding: 8px 10px 10px; border-top: 1px solid var(--oa-border, #eef2f8); }
.gp-mic {
  width: 30px; height: 30px; border: 1px solid var(--oa-border, #eef2f8); background: transparent;
  color: var(--oa-muted, #909399); border-radius: 4px; cursor: pointer; flex-shrink: 0;
  display: flex; align-items: center; justify-content: center;
  &.recording { color: #f56c6c; border-color: #f56c6c; animation: gp-blink 1s infinite; }
}

/* 右键菜单 */
.gp-context {
  position: fixed; width: 150px; padding: 4px; z-index: 2200;
  background: var(--oa-surface, #fff); border: 1px solid var(--oa-border, #eef2f8);
  border-radius: 6px; box-shadow: 0 8px 24px rgba(0,0,0,.18);
  button {
    display: block; width: 100%; text-align: left; border: none; background: transparent;
    padding: 6px 8px; font-size: 12px; color: var(--oa-text, #303133); border-radius: 4px; cursor: pointer;
    &:hover { background: var(--oa-hover, #f3f7ff); }
  }
}

/* 可视化日程：环形时间线 */
.gp-daymap-loading { padding: 60px 0; text-align: center; color: var(--oa-muted, #909399); font-size: 13px; }
.gp-ring-wrap { padding: 4px 6px 8px; }
.gp-ring-title {
  display: flex; justify-content: space-between; align-items: baseline; padding: 0 8px 8px;
  b { font-size: 16px; color: var(--oa-text, #303133); }
  span { font-size: 12px; color: var(--oa-muted, #909399); }
}
.gp-ring-stage {
  position: relative; width: 100%; max-width: 800px; height: 520px; margin: 0 auto;
  background: radial-gradient(circle at 50% 48%, var(--oa-primary-soft, #eaf2ff) 0%, transparent 62%);
  border-radius: 8px;
}
.gp-ring-svg { position: absolute; inset: 0; width: 100%; height: 100%; pointer-events: none; }
.gp-ring-center {
  position: absolute; left: 50%; top: 50%; transform: translate(-50%, -50%);
  width: 260px; height: 260px; border-radius: 50%;
  background: var(--oa-surface, #fff); border: 2px solid var(--oa-primary, #409eff);
  box-shadow: 0 0 0 8px var(--oa-primary-soft, #eaf2ff), 0 8px 30px rgba(0,0,0,.15);
  display: flex; flex-direction: column; align-items: center; justify-content: center; padding: 10px;
}
.gp-ring-character { width: 104px; height: 104px; object-fit: contain; border-radius: 8px; }
.gp-ring-summary {
  width: 100%; margin-top: 6px; padding: 4px 10px;
  font-size: 11px; color: var(--oa-text, #303133);
}
.gp-ring-summary-title { font-weight: 600; margin-bottom: 3px; text-align: center; }
.gp-ring-summary-row { display: flex; align-items: center; gap: 5px; line-height: 1.7;
  b { margin-left: auto; color: var(--oa-primary, #409eff); } }
.gp-ring-cheer {
  margin-top: 6px; font-size: 10px; color: var(--oa-muted, #909399); text-align: center;
  max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
/* 节点只用细线下划线区分，不做彩色卡片填充 */
.gp-ring-node {
  position: absolute; width: 132px; min-height: 48px; padding: 4px 6px; text-align: left;
  border: none; border-bottom: 1px solid var(--oa-border, #eef2f8);
  background: transparent; cursor: pointer;
  display: flex; flex-direction: column; gap: 1px;
  transition: opacity .15s;
  &:hover { opacity: .75; }
  &.task, &.attend { border-bottom-color: var(--oa-border, #eef2f8); }
}
.gp-ring-node-time { font-size: 10px; color: var(--oa-muted, #909399); }
.gp-ring-node-title {
  font-size: 11px; font-weight: 600; color: var(--oa-text, #303133);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 118px;
}
.gp-ring-node-status { font-size: 10px; color: var(--oa-muted, #909399); }
.gp-ring-dot {
  display: inline-block; width: 8px; height: 8px; border-radius: 50%; flex-shrink: 0;
  background: var(--oa-primary, #409eff);
  &.process { background: var(--oa-primary, #409eff); }
  &.task { background: #2e9e5b; }
  &.attend { background: #d98c00; }
}
.gp-ring-legend {
  display: flex; justify-content: center; gap: 20px; padding-top: 8px;
  font-size: 11px; color: var(--oa-muted, #909399);
  span { display: inline-flex; align-items: center; gap: 5px; }
}
</style>
