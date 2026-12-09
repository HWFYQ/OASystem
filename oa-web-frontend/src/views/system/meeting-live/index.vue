<!--
  演示功能7：线上参会（参会人视角，如成毅账号）
  「线上参会」列表展示收到的会议邀请，凭会议号调用 /api/system/meetings/live/resolve 进入线上会议室，
  页面顶部显示会议号、连接状态、主持人/参会人角色与倒计时。
  数据表：aoa_meeting（meeting_no / meeting_mode）、aoa_meeting_invite
-->
<template>
  <div ref="rootRef" class="meeting-live page-container">
    <!-- 顶部条：会议号 + 连接状态 -->
    <div class="live-topbar card-box">
      <div class="topbar-left">
        <span class="live-dot" :class="joined && livePhase !== 'before' ? 'on' : 'off'" />
        <strong>{{ joined ? (livePhase === 'before' ? '会议未开始，等候中' : '线上会议进行中') : '未加入会议' }}</strong>
        <span class="code-tag" v-if="joined">会议号 {{ roomCode }}</span>
        <span class="code-tag countdown" v-if="joined && phaseText">{{ phaseText }}</span>
      </div>
      <div class="topbar-right">
        <el-tag v-if="joined" :type="isHost ? 'warning' : 'info'" size="small">
          {{ isHost ? '主持人' : '参会人' }}
        </el-tag>
        <span class="stat-text">参会 {{ participants.length + (joined ? 1 : 0) }} 人 · 连接 {{ calls.size }} 路</span>
        <el-button v-if="joined" size="small" :icon="CopyDocument" @click="inviteDialog = true">邀请</el-button>
      </div>
    </div>

    <!-- 未加入：加入表单 + 设备自检 -->
    <div v-if="!joined" class="join-box card-box">
      <h3 class="join-title">加入线上会议</h3>
      <div v-if="invites.length" class="invite-box">
        <div class="invite-title">
          邀请我参加的会议
          <el-tag v-if="invites.some(i => i.inviteStatus === 'PENDING')" size="small" type="danger" effect="dark">新</el-tag>
        </div>
        <button v-for="inv in invites" :key="inv.meetingId" type="button" class="invite-item" @click="useInvite(inv)">
          <span class="inv-theme">
            {{ inv.theme }}
            <el-tag v-if="inv.isHost" size="small" type="warning" effect="dark">我主持</el-tag>
            <el-tag v-else size="small" type="info" effect="plain">我参与</el-tag>
          </span>
          <span class="inv-meta">{{ inv.startTime }} · 主持：{{ inv.hostName || '—' }}</span>
          <span class="inv-no">{{ inv.meetingNo }}</span>
        </button>
      </div>
      <el-form label-width="76px" class="join-form">
        <el-form-item label="会议号">
          <el-input v-model="roomCode" placeholder="如 OA-20261014，留空自动生成一个" maxlength="32" />
        </el-form-item>
        <el-form-item label="我的名字">
          <el-input v-model="displayName" maxlength="20" placeholder="显示在画面上的名字" />
        </el-form-item>
        <el-form-item label="入会方式">
          <el-radio-group v-model="joinWithVideo">
            <el-radio-button :value="true">摄像头 + 麦克风</el-radio-button>
            <el-radio-button :value="false">仅麦克风</el-radio-button>
          </el-radio-group>
        </el-form-item>
      </el-form>

      <!-- 会前设备检测：预览画面、试麦、选设备、测扬声器 -->
      <div class="dev-check">
        <div class="dev-video" :class="{ off: !previewStream }">
          <video v-if="previewStream" ref="previewVideoRef" autoplay playsinline muted />
          <span v-else class="dev-off">{{ devHint }}</span>
        </div>
        <div class="dev-side">
          <el-form label-width="64px" size="small" class="dev-form">
            <el-form-item label="摄像头">
              <el-select v-model="selCam" placeholder="默认设备" clearable :disabled="!devices.cams.length">
                <el-option v-for="d in devices.cams" :key="d.deviceId" :label="d.label || '摄像头'" :value="d.deviceId" />
              </el-select>
            </el-form-item>
            <el-form-item label="麦克风">
              <el-select v-model="selMic" placeholder="默认设备" clearable :disabled="!devices.mics.length">
                <el-option v-for="d in devices.mics" :key="d.deviceId" :label="d.label || '麦克风'" :value="d.deviceId" />
              </el-select>
            </el-form-item>
            <el-form-item label="扬声器">
              <el-select v-model="selSpk" placeholder="默认设备" clearable :disabled="!devices.spks.length">
                <el-option v-for="d in devices.spks" :key="d.deviceId" :label="d.label || '扬声器'" :value="d.deviceId" />
              </el-select>
            </el-form-item>
          </el-form>
          <div class="dev-meter-row">
            <span class="dev-meter-label">麦克风电平</span>
            <div class="dev-meter"><div class="dev-meter-fill" :style="{ width: micLevel + '%' }" /></div>
          </div>
          <el-button size="small" :loading="spkTesting" :disabled="!devices.spks.length && !devices.mics.length" @click="testSpeaker">
            播放测试音
          </el-button>
          <el-button size="small" @click="startCheck">{{ previewStream ? '重新检测' : '开启设备检测' }}</el-button>
          <p class="rec-hint muted">选好的设备会用于正式入会；说话时电平条应跳动。</p>
        </div>
      </div>

      <div class="join-actions">
        <el-button
          type="primary" size="large" :icon="VideoCamera"
          :loading="joining" :disabled="livePhase === 'ended'" @click="join"
        >
          {{ livePhase === 'ended' ? '会议已结束' : '加入会议' }}
        </el-button>
      </div>
      <p v-if="meetingInfo" class="env-tip">
        {{ meetingInfo.theme }} · {{ meetingInfo.startTime }} - {{ meetingInfo.endTime }}
        <el-tag v-if="meetingInfo.isHost" size="small" type="warning" effect="dark">我是主持人</el-tag>
      </p>
      <p v-if="meetingInfo" class="env-tip muted">{{ phaseText }}</p>
      <p v-if="blockReason" class="env-tip">{{ blockReason }}</p>

      <!-- 离会后的归档结果：转写和纪要都在这里看 -->
      <div v-if="rec.transcript || rec.minutes" class="invite-box">
        <div class="invite-title">
          上次会议归档
          <el-tag v-if="rec.generating" size="small" type="warning" effect="dark">生成中</el-tag>
        </div>
        <template v-if="rec.minutes">
          <h4>AI 纪要</h4>
          <pre class="transcript">{{ rec.minutes }}</pre>
          <ul v-if="rec.actionItems.length" class="action-items">
            <li v-for="(it, i) in rec.actionItems" :key="i">
              <span>{{ it.content }}</span>
              <el-button v-if="canDispatch" link type="primary" size="small" @click="openDispatch([it])">派发</el-button>
            </li>
          </ul>
        </template>
        <template v-else-if="rec.transcript">
          <h4>录音转写</h4>
          <pre class="transcript">{{ rec.transcript }}</pre>
        </template>
        <p v-if="rec.hint" class="rec-hint">{{ rec.hint }}</p>
      </div>
    </div>

    <!-- 等候室：等主持人放行 -->
    <div v-else-if="waiting" class="join-box card-box">
      <h3 class="join-title">已进入等候室</h3>
      <p class="env-tip">
        主持人会很快放行你，请保持页面打开。
        <template v-if="meetingInfo">（{{ meetingInfo.theme }}）</template>
      </p>
      <div class="join-actions">
        <el-button round :icon="SwitchButton" @click="leave">离开等候</el-button>
      </div>
    </div>

    <!-- 已加入：视频网格 + 侧栏 -->
    <div v-else class="live-body">
      <div class="stage">
        <!-- 画廊视图：按人数自适应列数 -->
        <div v-if="layoutMode === 'gallery'" class="video-grid" :style="{ '--cols': galleryCols }">
          <LiveTile v-for="t in tiles" :key="t.id" :tile="t" @pick="pickTile" />
        </div>

        <!-- 演讲者视图：左侧大屏 + 右侧一列小屏，点小屏即切换焦点 -->
        <div v-else class="speaker-layout">
          <div class="speaker-main">
            <LiveTile v-for="t in mainTiles" :key="t.id" :tile="t" @pick="pickTile" />
          </div>
          <div class="speaker-thumbs">
            <LiveTile v-for="t in thumbTiles" :key="t.id" :tile="t" @pick="pickTile" />
          </div>
        </div>

        <!-- 表情飘屏：谁发了什么表情，从底部浮上去 -->
        <div class="reactions">
          <div v-for="r in reactions" :key="r.key" class="react-fly">
            <span class="emoji">{{ r.emoji }}</span>
            <span class="who">{{ r.name }}</span>
          </div>
        </div>

        <div class="control-bar">
          <el-radio-group v-model="layoutMode" size="small">
            <el-radio-button value="gallery">画廊视图</el-radio-button>
            <el-radio-button value="speaker">演讲者视图</el-radio-button>
          </el-radio-group>
          <span class="layout-hint">
            {{ layoutMode === 'gallery' ? `一行 ${galleryCols} 个，共 ${tiles.length} 个画面` : '点右侧小屏可切换到大屏' }}
          </span>
          <el-checkbox
            v-if="layoutMode === 'speaker'" v-model="followSpeaker"
            size="small" label="跟随发言人"
          />
          <el-button
            circle :icon="FullScreen" :title="isFullscreen ? '退出全屏' : '全屏（隐藏顶栏和侧栏）'"
            @click="toggleFullscreen"
          />
          <el-button :type="handRaised ? 'warning' : 'default'" round @click="toggleHand">
            {{ handRaised ? '✋ 取消举手' : '✋ 举手' }}
          </el-button>
          <el-popover placement="top" trigger="click" width="auto">
            <template #reference>
              <el-button round>😀 表情</el-button>
            </template>
            <div class="react-bar">
              <button v-for="e in REACTIONS" :key="e" type="button" class="react-btn" :title="e" @click="react(e)">
                {{ e }}
              </button>
            </div>
          </el-popover>
          <el-button v-if="isHost" round :type="allMuted ? 'danger' : 'default'" @click="muteAll">
            {{ allMuted ? '解除全体静音' : '全体静音' }}
          </el-button>
          <el-button :type="micOn ? 'default' : 'danger'" circle :icon="micOn ? Microphone : Mute" @click="toggleMic" />
          <el-button
            circle :type="camOn ? 'default' : 'danger'" :loading="camBusy"
            :title="camOn ? '关闭摄像头' : '开启摄像头（会中亦可开启）'" @click="toggleCam"
          >
            <el-icon><VideoCamera /></el-icon>
            <i v-if="!camOn" class="btn-slash" />
          </el-button>
          <el-button :type="sharing ? 'warning' : 'default'" circle :icon="Monitor" @click="toggleShare" />
          <el-button
            :type="rec.on ? 'danger' : 'default'" :icon="Microphone" round
            :loading="rec.transcribing" @click="toggleRecord"
          >
            {{ rec.on ? `录制中 ${fmtDuration(rec.seconds)}` : '会议录制' }}
          </el-button>
          <el-button type="danger" round :icon="SwitchButton" @click="leave">离开会议</el-button>
        </div>
      </div>

      <aside class="side-panel card-box">
        <el-tabs v-model="sideTab" class="side-tabs">
          <el-tab-pane name="people">
            <template #label>
              参会人
              <el-badge v-if="raisedCount" :value="raisedCount" type="warning" class="tab-badge" title="举手人数" />
            </template>
            <ul class="people-list">
              <li>
                <span class="dot me" />
                <span class="name">{{ displayName }}<span v-if="handRaised" class="hand">✋</span></span>
                <span class="role">我{{ isHost ? ' · 主持人' : '' }}</span>
              </li>
              <li v-for="p in participants" :key="p.id">
                <span class="dot" />
                <span class="name">{{ p.name }}<span v-if="p.raised" class="hand">✋</span></span>
                <span class="role">{{ p.isHostPeer ? '主持人' : (p.stream ? '已连通' : '连接中') }}</span>
                <span v-if="isHost && !p.isHostPeer" class="ops">
                  <el-button link size="small" type="warning" @click="muteOne(p)">静音</el-button>
                  <el-button link size="small" type="danger" @click="kick(p)">移除</el-button>
                </span>
              </li>
            </ul>
          </el-tab-pane>
          <el-tab-pane v-if="isHost" name="lobby">
            <template #label>
              等候室
              <el-badge v-if="lobby.length" :value="lobby.length" type="warning" class="tab-badge" />
            </template>
            <div class="lobby-pane">
              <el-checkbox v-model="lobbyOn" size="small" label="启用等候室（新成员需我放行）" />
              <p class="rec-hint muted">关闭后新成员将直接入会。</p>
              <ul v-if="lobby.length" class="people-list">
                <li v-for="w in lobby" :key="w.id">
                  <span class="dot" style="background: #f59e0b" />
                  <span class="name">{{ w.name }}</span>
                  <span class="role">等待 {{ waitedText(w.at) }}</span>
                  <span class="ops" style="opacity: 1">
                    <el-button link size="small" type="success" @click="admit(w.id)">放行</el-button>
                    <el-button link size="small" type="danger" @click="deny(w.id)">拒绝</el-button>
                  </span>
                </li>
              </ul>
              <p v-else class="rec-hint muted">当前没有人等候。</p>
              <el-button v-if="lobby.length" size="small" type="primary" @click="admitAll">全部放行</el-button>
            </div>
          </el-tab-pane>
          <el-tab-pane name="chat">
            <template #label>
              聊天 {{ messages.length ? '(' + messages.length + ')' : '' }}
              <el-badge v-if="mentionUnread" :value="mentionUnread" class="tab-badge" title="有人 @ 我" />
            </template>
            <div class="chat-area">
              <div v-for="(m, i) in messages" :key="i" class="chat-item" :class="{ 'at-me': m.mentionMe }">
                <span class="who">{{ m.name }}</span>
                <span class="txt"><span v-for="(pt, j) in m.parts" :key="j" :class="{ at: pt.at }">{{ pt.text }}</span></span>
              </div>
            </div>
            <div class="chat-input">
              <el-input
                ref="chatInputRef" v-model="chatText" size="small"
                placeholder="说点什么…（@ 可点名）" @keyup.enter="sendChat"
              />
              <el-popover v-model:visible="mentionOpen" placement="top" trigger="click" width="160">
                <template #reference>
                  <el-button size="small" title="@ 某人">@</el-button>
                </template>
                <ul class="mention-list">
                  <li v-for="t in mentionTargets" :key="t.id" @click="insertMention(t.name)">
                    {{ t.name }}{{ t.id === peer?.id ? '（我）' : '' }}
                  </li>
                </ul>
              </el-popover>
              <el-button size="small" type="primary" @click="sendChat">发送</el-button>
            </div>
          </el-tab-pane>
          <el-tab-pane label="纪要" name="minutes">
            <div class="minutes-pane">
              <div class="minutes-head">
                <el-tag v-if="!meetingId" type="info" size="small">独立会议号，不归档</el-tag>
                <el-button
                  v-if="rec.transcript" type="primary" size="small"
                  :loading="rec.generating" @click="generateMinutesFromLive"
                >生成 AI 纪要</el-button>
              </div>
              <el-checkbox v-model="autoMinutes" size="small" label="离会后自动生成纪要并归档" />
              <el-button
                v-if="canDispatch && rec.actionItems.length" type="success" size="small"
                @click="openDispatch(rec.actionItems)"
              >一键派发任务</el-button>
              <p v-if="rec.hint" class="rec-hint">{{ rec.hint }}</p>
              <template v-if="rec.transcript">
                <h4>录音转写</h4>
                <pre class="transcript">{{ rec.transcript }}</pre>
              </template>
              <template v-if="rec.minutes">
                <h4>AI 纪要</h4>
                <pre class="transcript">{{ rec.minutes }}</pre>
              </template>
              <template v-if="rec.actionItems.length">
                <h4>行动项</h4>
                <ul class="action-items">
                  <li v-for="(it, i) in rec.actionItems" :key="i">{{ it.content }}</li>
                </ul>
              </template>
              <p v-if="!rec.transcript && !rec.hint" class="rec-hint muted">
                点击控制条「会议录制」开始，结束后自动转写并生成纪要。
              </p>
            </div>
          </el-tab-pane>
        </el-tabs>
      </aside>
    </div>
  </div>

  <!-- 邀请弹窗：会议号 / 链接 / 邀请文案 -->
  <el-dialog v-model="inviteDialog" title="邀请他人入会" width="480px">
    <div class="invite-row">
      <span class="invite-label">会议号</span>
      <strong class="invite-code">{{ roomCode }}</strong>
      <el-button size="small" :icon="CopyDocument" @click="copyText(roomCode, '会议号已复制')">复制</el-button>
    </div>
    <div class="invite-row">
      <span class="invite-label">入会链接</span>
      <el-input :model-value="inviteLink" size="small" readonly />
      <el-button size="small" :icon="CopyDocument" @click="copyText(inviteLink, '邀请链接已复制')">复制</el-button>
    </div>
    <div class="invite-row">
      <span class="invite-label">邀请文案</span>
      <el-input :model-value="inviteText" type="textarea" :rows="5" readonly />
    </div>
    <template #footer>
      <el-button @click="inviteDialog = false">关闭</el-button>
      <el-button type="primary" @click="copyText(inviteText, '邀请信息已复制，粘贴到微信/邮件即可')">
        复制全部
      </el-button>
    </template>
  </el-dialog>

  <!-- 行动项派发：把 AI 纪要里的待办下发到任务中心 -->
  <el-dialog v-model="dispatch.open" title="行动项派发为任务" width="680px">
    <el-table :data="dispatch.items" size="small">
      <el-table-column label="任务内容" min-width="240">
        <template #default="{ row }">{{ row.content }}</template>
      </el-table-column>
      <el-table-column label="负责人" width="150">
        <template #default="{ row }">
          <el-select v-model="row.receiverId" size="small" placeholder="选择负责人" filterable>
            <el-option
              v-for="u in dispatchUsers" :key="u.userId"
              :label="u.userRealname || u.userName" :value="u.userId"
            />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column label="截止时间" width="200">
        <template #default="{ row }">
          <el-date-picker
            v-model="row.deadline" type="datetime" size="small"
            value-format="YYYY-MM-DD HH:mm:ss" placeholder="截止时间"
          />
        </template>
      </el-table-column>
    </el-table>
    <template #footer>
      <el-button @click="dispatch.open = false">取消</el-button>
      <el-button type="primary" :loading="dispatch.sending" @click="doDispatch">派发任务</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, reactive, computed, watch, onActivated, onBeforeUnmount, onMounted, nextTick } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  Microphone, Mute, VideoCamera, Monitor, SwitchButton, CopyDocument, FullScreen
} from '@element-plus/icons-vue'
import Peer from 'peerjs'
import { pickAudioMimeType, transcribeAudio } from '@/utils/audio-asr'
import { fileUploadApi } from '@/api/file'
import { meetingUpdateApi, meetingGenerateMinutesApi, meetingLiveInvitesApi, meetingInviteReadApi, meetingLiveResolveApi, userOptionsApi } from '@/api/system'
import { taskAddApi } from '@/api/task'
import { useUserStore } from '@/stores/user'
import LiveTile from './LiveTile.vue'
import { useNotificationStore } from '@/stores/notification'

const route = useRoute()
const userStore = useUserStore()
const notifStore = useNotificationStore()

/**
 * ICE：默认用 Google 公共 STUN（免费）。
 * 跨公司网络/对称 NAT 下 P2P 会连不通，此时在这里追加免费 TURN，例如：
 *   { urls: 'turn:openrelay.metered.ca:80', username: 'openrelayproject', credential: 'openrelayproject' }
 * 自建/付费 TURN 同理，填进数组即可。
 */
const ICE_SERVERS = [
  { urls: 'stun:stun.l.google.com:19302' },
  { urls: 'stun:stun1.l.google.com:19302' }
]

/* ---------------- 状态 ---------------- */
const roomCode = ref(route.query?.code ? String(route.query.code) : '')
const displayName = ref(userStore.userRealname || userStore.name || userStore.userName || '参会人')
const joinWithVideo = ref(true)
const joined = ref(false)
const joining = ref(false)
const isHost = ref(false)
const micOn = ref(true)
const camOn = ref(true)
const sharing = ref(false)
const sideTab = ref('people')
const chatText = ref('')
const messages = ref([])
const waiting = ref(false)         // 成员：在等候室等主持人放行
const lobbyOn = ref(true)          // 主持人：是否开启等候室
const lobby = ref([])              // 主持人：等候室队列 { id, name, at }
const inviteDialog = ref(false)    // 邀请弹窗
const autoMinutes = ref(true)      // 离会后自动生成 AI 纪要并归档
const participants = ref([])      // { id, name, stream, audio, video, sharing }
const selfStream = ref(null)      // 自己的画面（摄像头或共享屏幕），由 LiveTile 渲染
const calls = reactive(new Map())  // peerId -> MediaConnection
let peer = null
let hostConn = null               // 成员 → 主持人 的数据通道
let localStream = null
let cameraTrack = null
let screenStream = null
const roster = new Map()          // peerId -> name（主持人用）
const conns = new Map()           // peerId -> DataConnection（主持人用）

/* ---------------- 环境自检 ---------------- */
const blockReason = computed(() => {
  if (!window.isSecureContext) {
    return `浏览器只在 HTTPS 或 localhost 下允许访问摄像头/麦克风，当前是 ${window.location.protocol}//${window.location.host}。请改用 http://localhost:5173 打开`
  }
  if (!navigator.mediaDevices?.getUserMedia) return '当前浏览器不支持摄像头采集，请更换 Chrome / Edge'
  if (!window.RTCPeerConnection) return '当前浏览器不支持 WebRTC'
  return ''
})

/* ---------------- 我受邀的线上会议 ---------------- */
const invites = ref([])

async function loadInvites () {
  try { invites.value = await meetingLiveInvitesApi() || [] } catch { invites.value = [] }
}

/** 进页面即已读：把未读邀请全部置为已读，侧栏红色徽标随之清零 */
async function markInvitesRead () {
  const pending = invites.value.filter(i => i.inviteStatus === 'PENDING')
  if (!pending.length) return
  await Promise.all(pending.map(i => meetingInviteReadApi(i.meetingId).catch(() => {})))
  invites.value = invites.value.map(i => ({ ...i, inviteStatus: 'READ' }))
  notifStore.liveInviteUnread = 0
}

function useInvite (inv) {
  if (inv?.meetingNo) roomCode.value = inv.meetingNo
  resolveMeeting()
}

onMounted(async () => {
  await loadInvites()
  await markInvitesRead()
  if (roomCode.value) resolveMeeting()
  tickTimer = setInterval(() => { nowTick.value = Date.now() }, 1000)
  document.addEventListener('fullscreenchange', onFullscreenChange)
  startCheck()      // 会前自动做一次设备检测，被拒了可以手动再点
})
onBeforeUnmount(() => document.removeEventListener('fullscreenchange', onFullscreenChange))

// keep-alive 缓存复用本页时（如从会议管理带新会议号跳回），onMounted 不会重跑，在这里同步参数
onActivated(() => {
  const code = route.query?.code ? String(route.query.code) : ''
  if (code && code !== roomCode.value) {
    roomCode.value = code
    resolveMeeting()
  }
  if (!tickTimer) tickTimer = setInterval(() => { nowTick.value = Date.now() }, 1000)
})

/* ---------------- 全屏：隐藏顶栏和侧栏，只留画面 ---------------- */
const rootRef = ref(null)
const isFullscreen = ref(false)

async function toggleFullscreen () {
  const el = rootRef.value
  if (!el) return
  try {
    if (document.fullscreenElement) await document.exitFullscreen()
    else await el.requestFullscreen()
  } catch { ElMessage.warning('当前浏览器不允许全屏，可改用 F11') }
}
function onFullscreenChange () { isFullscreen.value = !!document.fullscreenElement }

/* ---------------- 加入 / 离开 ---------------- */
function randomId () {
  return Math.random().toString(36).slice(2, 8)
}
function pid (role) {
  const code = (roomCode.value || '').trim() || genCode()
  roomCode.value = code
  return role === 'host' ? `oa-live-${code}-host` : `oa-live-${code}-${randomId()}`
}
function genCode () {
  const d = new Date()
  const day = `${d.getFullYear()}${String(d.getMonth() + 1).padStart(2, '0')}${String(d.getDate()).padStart(2, '0')}`
  return `OA-${day}-${randomId().toUpperCase()}`
}

/* ---------------- 会议号解析：谁是主持人、何时开始结束 ---------------- */
const meetingInfo = ref(null)     // { meetingId, meetingNo, theme, hostUserId, hostName, startTime, endTime, isHost }
const nowTick = ref(Date.now())
let tickTimer = null
let hostRetryTimer = null

function tsOf (v) { return v ? new Date(String(v).replace(' ', 'T')).getTime() : null }

async function resolveMeeting () {
  const code = (roomCode.value || '').trim()
  if (!code) { meetingInfo.value = null; return }
  try { meetingInfo.value = await meetingLiveResolveApi(code) || null }
  catch { meetingInfo.value = null }   // 自由会议号，解析不到就按临时会议处理
}

const livePhase = computed(() => {
  const info = meetingInfo.value
  if (!info) return 'ad-hoc'
  const now = nowTick.value
  const start = tsOf(info.startTime)
  const end = tsOf(info.endTime)
  if (end && now >= end) return 'ended'
  if (start && now < start) return 'before'
  return 'ongoing'
})

const phaseText = computed(() => {
  switch (livePhase.value) {
    case 'before': return `未开始，${meetingInfo.value?.startTime || ''} 开始，可提前进入等候`
    case 'ongoing': return `距结束 ${countdownText.value}`
    case 'ended': return '已到预定结束时间，会议已关闭'
    default: return ''
  }
})

const countdownText = computed(() => {
  const end = tsOf(meetingInfo.value?.endTime)
  if (!end) return ''
  const s = Math.max(0, Math.floor((end - nowTick.value) / 1000))
  const hh = Math.floor(s / 3600)
  const mm = String(Math.floor((s % 3600) / 60)).padStart(2, '0')
  const ss = String(s % 60).padStart(2, '0')
  return hh > 0 ? `${hh}:${mm}:${ss}` : `${mm}:${ss}`
})

// 到点自动关会：每个端独立计时，结束时间一到所有人自动离场
watch(livePhase, phase => {
  if (phase !== 'ended') return
  stopHostRetry()
  if (joined.value) {
    ElMessage.warning('已到会议预定结束时间，会议自动关闭')
    leave()
  }
})

async function join () {
  if (blockReason.value) { ElMessage.warning({ message: blockReason.value, duration: 6000 }); return }
  joining.value = true
  try {
    await resolveMeeting()
    if (!tickTimer) tickTimer = setInterval(() => { nowTick.value = Date.now() }, 1000)
    if (livePhase.value === 'ended') {
      ElMessage.warning('该会议已到预定结束时间，无法再加入')
      return
    }
    localStream = await navigator.mediaDevices.getUserMedia({
      video: joinWithVideo.value
        ? { ...(selCam.value ? { deviceId: { exact: selCam.value } } : {}), width: 1280, height: 720, facingMode: 'user' }
        : false,
      audio: {
        ...(selMic.value ? { deviceId: { exact: selMic.value } } : {}),
        echoCancellation: true, noiseSuppression: true
      }
    })
    stopPreview()     // 预览流的设备被正式入会接管，别占着摄像头
    cameraTrack = localStream.getVideoTracks()[0] || null
    camOn.value = !!cameraTrack
    selfStream.value = localStream     // LiveTile 自己会监听并挂到 video 上
    // 预约会议：主持人身份由后端说了算（预约时设置的那个人），参会人绝不抢占主持人位；
    // 自由会议号才用「先到先得」选举兜底
    const role = meetingInfo.value
      ? (meetingInfo.value.isHost ? 'host' : 'guest')
      : 'host'
    await connectAs(role)
    startMeters()      // 说话人高亮
    startNetWatch()    // 网络质量角标
  } catch (error) {
    ElMessage.error(describeMediaError(error))
    stopLocal()
  } finally {
    joining.value = false
  }
}

function connectAs (role) {
  return new Promise((resolve, reject) => {
    const id = pid(role)
    peer = new Peer(id, { config: { iceServers: ICE_SERVERS }, debug: 0 })
    const done = err => { try { peer?.destroy() } catch { /* ignore */ } peer = null; reject(err) }
    peer.on('open', () => {
      isHost.value = role === 'host'
      joined.value = true
      if (isHost.value) {
        // 主持人把自己也放进名册广播出去，参会人画面上才能显示主持人的真实姓名
        roster.clear()
        roster.set(peer.id, displayName.value || '主持人')
      } else {
        connectToHost()
      }
      bindPeerEvents()
      resolve()
    })
    // id 被占用 → 说明主持人已存在，自己作为普通成员重连
    peer.on('error', err => {
      if (err?.type === 'unavailable-id' && role === 'host') {
        try { peer.destroy() } catch { /* ignore */ }
        peer = null
        connectAs('guest').then(resolve, reject)
        return
      }
      done(err)
    })
  })
}

function describeMediaError (error) {
  switch (error?.name) {
    case 'NotAllowedError':
    case 'SecurityError':
      return '摄像头/麦克风权限被拒绝，请在地址栏权限设置里允许后重试'
    case 'NotFoundError':
      return '未检测到摄像头或麦克风设备'
    case 'NotReadableError':
      return '设备被其他程序占用（如腾讯会议/钉钉），请关闭后重试'
    default:
      return `无法打开摄像头：${error?.message || '未知错误'}`
  }
}

function bindPeerEvents () {
  peer.on('call', call => {
    // 被叫：回自己的流（同样补齐视频轨道），对端会收到 stream
    call.answer(sendStreamFor())
    call.on('stream', stream => attachRemote(call.peer, stream))
    call.on('close', () => dropRemote(call.peer))
    calls.set(call.peer, call)
  })
  peer.on('connection', conn => {
    // 主持人：接收成员的数据通道
    conn.on('open', () => {
      // 先只登记连接，名册要等对方 hello 之后按「等候室 → 放行」的流程再发
      conns.set(conn.peer, conn)
    })
    conn.on('data', data => onHostData(conn, data))
    conn.on('close', () => {
      conns.delete(conn.peer)
      roster.delete(conn.peer)
      lobby.value = lobby.value.filter(w => w.id !== conn.peer)
      dropRemote(conn.peer)
      broadcastRoster()
    })
  })
}

function connectToHost (isRetry = false) {
  const hostId = `oa-live-${roomCode.value}-host`
  hostConn = peer.connect(hostId, { reliable: true })
  hostConn.on('open', () => {
    stopHostRetry()
    hostConn.send({ t: 'hello', id: peer.id, name: displayName.value })
  })
  hostConn.on('data', data => onGuestData(data))
  hostConn.on('error', () => {
    // 主持人还没进会（提前入会等候）：定时重试，主持人一进来就自动接上
    if (!isRetry) startHostRetry()
  })
}
function startHostRetry () {
  if (hostRetryTimer) return
  ElMessage.info('主持人尚未进入，自动等待中…')
  hostRetryTimer = setInterval(() => {
    if (!joined.value) { stopHostRetry(); return }
    try { hostConn?.close() } catch { /* ignore */ }
    hostConn = null
    connectToHost(true)
  }, 5000)
}
function stopHostRetry () {
  if (hostRetryTimer) { clearInterval(hostRetryTimer); hostRetryTimer = null }
}

/* ---------------- 主持人：成员发现与转发 ---------------- */
function onHostData (conn, data) {
  if (data?.t === 'hello') {
    const name = data.name || '参会人'
    if (lobbyOn.value) {
      // 等候室：先不进名册、不建媒体连接，等主持人点放行
      if (!lobby.value.some(w => w.id === data.id)) {
        lobby.value = [...lobby.value, { id: data.id, name, at: Date.now() }]
      }
      try { conn.send({ t: 'waiting' }) } catch { /* ignore */ }
      ElMessage.info(`${name} 正在等候室，等待你放行`)
    } else {
      admit(data.id)
    }
  } else if (data?.t === 'chat') {
    pushMessage(data.name, data.text)
    // 排除发送者自己：它本地已经追加过这条消息，回发会造成「发一句显示两句」
    broadcast({ t: 'chat', name: data.name, text: data.text }, conn.peer)
  } else if (data?.t === 'meta') {
    applyMeta(data)
    broadcast(data, conn.peer)
  } else if (data?.t === 'hand') {
    setHand(data.id, data.raised)
    broadcast({ t: 'hand', id: data.id, raised: data.raised })
  } else if (data?.t === 'react') {
    pushReaction(data.emoji, data.name)
    broadcast(data)
  }
}
function broadcast (msg, exceptPeerId) {
  // 还在等候室的人不进名册，也不能收到会议内的任何消息（聊天/画面状态/举手等）
  const waitingIds = new Set(lobby.value.map(w => w.id))
  conns.forEach((c, id) => {
    if (id === exceptPeerId || waitingIds.has(id)) return
    try { c.send(msg) } catch { /* ignore */ }
  })
}
function broadcastRoster () {
  const hostId = `oa-live-${roomCode.value}-host`
  broadcast({
    t: 'roster',
    list: [...roster.entries()].map(([id, name]) => ({
      id, name, raised: id === hostId ? handRaised.value : hands.get(id) === true
    }))
  })
}

/* ---------------- 参会人：收到主持人消息后建 P2P mesh ---------------- */
function onGuestData (data) {
  if (data?.t === 'roster') {
    const list = (data.list || []).filter(m => m.id !== peer.id)
    const hostId = `oa-live-${roomCode.value}-host`
    participants.value = list.map(m => {
      const exist = participants.value.find(p => p.id === m.id)
      return {
        id: m.id, name: m.name, isHostPeer: m.id === hostId,
        stream: exist?.stream || null, audio: exist?.audio, raised: m.raised === true
      }
    })
    // 主持人必须始终直连（主持人自己不主动呼叫，只能由成员发起）
    if (!calls.has(hostId)) callPeer(hostId)
    // 成员之间：只对 id 比自己大的一方发起呼叫，保证每对只建一条连接
    list.forEach(m => {
      if (!calls.has(m.id) && peer.id < m.id) callPeer(m.id)
    })
  } else if (data?.t === 'chat') {
    pushMessage(data.name, data.text)
  } else if (data?.t === 'meta') {
    applyMeta(data)
  } else if (data?.t === 'hand') {
    setHand(data.id, data.raised)
  } else if (data?.t === 'react') {
    pushReaction(data.emoji, data.name)
  } else if (data?.t === 'mute-all') {
    if (micOn.value) { setMic(false); ElMessage.warning('主持人已将全体成员静音') }
  } else if (data?.t === 'unmute-all') {
    if (!micOn.value) { setMic(true); ElMessage.success('主持人已解除全体静音，你可以开口了') }
  } else if (data?.t === 'mute-one') {
    if (micOn.value) { setMic(false); ElMessage.warning('主持人已将你静音') }
  } else if (data?.t === 'kick') {
    ElMessage.warning('你已被主持人移出会议')
    leave()
  } else if (data?.t === 'waiting') {
    waiting.value = true      // 进等候室：不建任何媒体连接，等放行
  } else if (data?.t === 'admit') {
    waiting.value = false
    ElMessage.success('主持人已放行，正在接入会议')
  } else if (data?.t === 'deny') {
    ElMessage.warning('主持人拒绝了你的入会请求')
    waiting.value = false
    leave()
  } else if (data?.t === 'left') {
    try { calls.get(data.id)?.close() } catch { /* ignore */ }
    dropRemote(data.id)
  }
}
/**
 * 媒体协商的轨道类型由「主叫的 offer」决定：主叫没有视频轨道时，
 * 被叫就算开着摄像头，其视频也会在协商中被丢弃——成员「仅麦克风」入会
 * 后就看不了主持人的画面，正是这个原因。所以发流前统一补一条静默视频
 * 轨道（黑底画布），保证每条连接都是 audio+video 双通道，画面随 track
 * enabled 实时切换。
 */
let silentVideoTrack = null
function sendStreamFor () {
  if (!localStream || localStream.getVideoTracks().length) return localStream
  if (!silentVideoTrack) {
    const canvas = document.createElement('canvas')
    canvas.width = 640
    canvas.height = 360
    const ctx = canvas.getContext('2d')
    ctx.fillStyle = '#06101f'
    ctx.fillRect(0, 0, canvas.width, canvas.height)
    ctx.fillStyle = '#94a3b8'
    ctx.font = '30px sans-serif'
    ctx.textAlign = 'center'
    ctx.textBaseline = 'middle'
    ctx.fillText('摄像头未开启', canvas.width / 2, canvas.height / 2)
    silentVideoTrack = canvas.captureStream(1).getVideoTracks()[0]
    localStream.addTrack(silentVideoTrack)
  }
  return localStream
}

function callPeer (remoteId) {
  const call = peer.call(remoteId, sendStreamFor())
  if (!call) return
  call.on('stream', stream => attachRemote(remoteId, stream))
  call.on('close', () => dropRemote(remoteId))
  calls.set(remoteId, call)
}

function attachRemote (id, stream) {
  const p = participants.value.find(x => x.id === id)
  if (p) p.stream = stream
  else participants.value = [...participants.value, { id, name: roster.get(id) || '参会人', stream, audio: true }]
  addMixSource(stream)          // 录制中途进来的人，声音也要进混流
}
function dropRemote (id) {
  calls.delete(id)
  participants.value = participants.value.filter(p => p.id !== id)
}
function upsertParticipant (id, name) {
  if (!participants.value.some(p => p.id === id)) {
    participants.value = [...participants.value, { id, name, stream: null, audio: true }]
  }
}
/** 主持人收到成员状态（静音/关摄像头/共享）后更新自己的列表并转发给别人 */
function applyMeta (data) {
  const p = participants.value.find(x => x.id === data.id)
  if (!p) return
  p.audio = data.audio
  p.video = data.video
  p.sharing = data.sharing
}

/* ---------------- 会议录制：混流 → 分片上传 → 转写 → 纪要 ---------------- */
const rec = reactive({
  on: false, seconds: 0, hint: '', uploading: 0,
  transcribing: false, transcript: '', minutes: '', actionItems: [], saving: false, generating: false
})
let mixCtx = null
let mixDest = null
let mediaRec = null
let mixSources = []
let recBlobs = []
let recTimer = null
let pendingBlob = null      // 录制中直接离会时暂存，离开后再补跑转写
const uploadedFiles = []

/**
 * 录音和纪要要归档回会议记录，所以得知道这场线上会议对应哪条 aoa_meeting：
 * 老格式 M{会议ID} 直接解析；新格式（真实会议号）从邀请列表里反查。
 */
const meetingId = computed(() => {
  const code = String(roomCode.value || '').trim()
  const byId = /^M(\d+)$/.exec(code)
  if (byId) return Number(byId[1])
  if (meetingInfo.value?.meetingId) return Number(meetingInfo.value.meetingId)
  const hit = invites.value.find(i => i.meetingNo === code)
  return hit ? Number(hit.meetingId) : null
})

function addMixSource (stream) {
  if (!stream || !mixCtx || !mixDest) return
  try {
    const source = mixCtx.createMediaStreamSource(stream)
    source.connect(mixDest)
    mixSources.push(source)
  } catch { /* 该流没有音轨（纯画面共享），跳过 */ }
}

async function startRecord () {
  try {
    const AudioCtx = window.AudioContext || window.webkitAudioContext
    mixCtx = new AudioCtx()
    mixDest = mixCtx.createMediaStreamDestination()
    mixSources = []
    recBlobs = []
    uploadedFiles.length = 0
    addMixSource(localStream)
    participants.value.forEach(p => addMixSource(p.stream))

    const mimeType = pickAudioMimeType()
    mediaRec = new MediaRecorder(mixDest.stream, mimeType ? { mimeType, audioBitsPerSecond: 32000 } : undefined)
    mediaRec.ondataavailable = event => {
      if (!event.data?.size) return
      recBlobs.push(event.data)
      uploadPart(event.data)      // 边录边传，长会议断网也不会整段丢失
    }
    mediaRec.start(60000)         // 每 60 秒产出一个分片
    rec.on = true
    rec.seconds = 0
    rec.hint = '录制中：本地麦克风 + 所有远端参会人的声音已混合'
    recTimer = setInterval(() => { rec.seconds++ }, 1000)
    ElMessage.info('开始录制会议')
  } catch (error) {
    ElMessage.error(`无法开始录制：${error?.message || ''}`)
    teardownMix()
  }
}

async function uploadPart (blob) {
  const index = uploadedFiles.length + 1
  const file = new File([blob], `meeting-${roomCode.value}-part-${index}.webm`, { type: blob.type || 'audio/webm' })
  rec.uploading++
  try {
    const res = await fileUploadApi(file, { userId: userStore.userId })
    uploadedFiles.push({ fileId: res?.fileId, path: res?.filePath || res?.fileUrl || res?.url || '' })
  } catch (error) {
    ElMessage.warning(`第 ${index} 段录音上传失败：${error?.message || ''}`)
  } finally {
    rec.uploading--
  }
}

function stopRecord () {
  return new Promise(resolve => {
    if (!mediaRec) { resolve(null); return }
    mediaRec.onstop = () => {
      clearInterval(recTimer)
      recTimer = null
      mediaRec = null
      resolve(recBlobs.length ? new Blob(recBlobs, { type: recBlobs[0].type || 'audio/webm' }) : null)
    }
    mediaRec.stop()
    rec.on = false
  })
}

function teardownMix () {
  mixSources.forEach(s => { try { s.disconnect() } catch { /* ignore */ } })
  mixSources = []
  try { mixCtx?.close() } catch { /* ignore */ }
  mixCtx = null
  mixDest = null
}

async function toggleRecord () {
  if (rec.transcribing) return
  if (rec.on) {
    rec.hint = '正在结束录制…'
    const blob = await stopRecord()
    teardownMix()
    if (blob) await runTranscribe(blob)
    else rec.hint = ''
    return
  }
  await startRecord()
}

async function runTranscribe (blob) {
  rec.transcribing = true
  rec.hint = '正在转码录音…'
  try {
    const { text, seconds, chunks } = await transcribeAudio(blob, (done, total) => {
      rec.hint = total > 1 ? `正在转写第 ${done}/${total} 段…（长录音自动分片）` : '正在转写…'
    })
    rec.transcript = text
    rec.hint = `转写完成：${seconds.toFixed(0)} 秒音频${chunks > 1 ? `，分 ${chunks} 段` : ''}`
    sideTab.value = 'minutes'
    await saveRecord(text)
  } catch (error) {
    const message = error?.message || ''
    rec.hint = ''
    ElMessage.error(message.includes('1210') || message.includes('no audio segment')
      ? '没有检测到人声，请确认参会人的麦克风已开启且音量正常'
      : message)
  } finally {
    rec.transcribing = false
  }
}

/** 录音路径 + 转写文本写回该会议（只有从会议管理进入时才有会议 ID） */
async function saveRecord (transcript) {
  const id = meetingId.value
  if (!id) { rec.hint += '（当前会议号不是从会议管理进入，未归档到会议记录）'; return }
  rec.saving = true
  try {
    await meetingUpdateApi(id, {
      recordFile: JSON.stringify(uploadedFiles),
      transcriptText: transcript
    })
    ElMessage.success('录音与转写已归档到该会议')
  } catch (error) {
    ElMessage.warning(`归档失败：${error?.message || ''}`)
  } finally {
    rec.saving = false
  }
}

/**
 * 离会后自动归档：转写文本已随 saveRecord 写回会议，这里再补一份 AI 纪要。
 * 后端 generateMinutes 会直接落库（raw_minutes / minutes_content / action_items），
 * 不需要再调一次 update。
 */
async function autoArchive () {
  const id = meetingId.value
  if (!id || !rec.transcript) return
  if (!autoMinutes.value) { rec.hint += '（可在重新入会后到「纪要」页手动生成）'; return }
  rec.generating = true
  rec.hint = '会议已结束，正在自动生成纪要并归档…'
  try {
    const res = await meetingGenerateMinutesApi(id, { rawText: rec.transcript })
    rec.minutes = res?.minutesContent || ''
    rec.actionItems = res?.actionItems || []
    rec.hint = '纪要已自动生成并归档到该会议'
    ElMessage.success('会议纪要已自动生成并归档')
  } catch (error) {
    rec.hint = `自动生成纪要失败：${error?.message || ''}，可在纪要页重试`
    ElMessage.warning(rec.hint)
  } finally {
    rec.generating = false
  }
}

async function generateMinutesFromLive () {
  const id = meetingId.value
  if (!id) { ElMessage.info('当前会议号不是从会议管理进入的，可直接复制转写文本'); return }
  rec.generating = true
  try {
    const res = await meetingGenerateMinutesApi(id, { rawText: rec.transcript })
    rec.minutes = res?.minutesContent || ''
    rec.actionItems = res?.actionItems || []
    ElMessage.success('AI 纪要已生成')
  } catch (error) {
    ElMessage.error(error.message || 'AI 生成纪要失败')
  } finally {
    rec.generating = false
  }
}

/* ---------------- 设备控制 ---------------- */
function toggleMic () {
  const track = localStream?.getAudioTracks()[0]
  if (!track) return
  track.enabled = !track.enabled
  micOn.value = track.enabled
  sendMeta()
}
const camBusy = ref(false)   // 会中开摄像头的授权等待态
async function toggleCam () {
  // 有真实摄像头：直接开关（只改 enabled，双方都不用重连）
  if (cameraTrack) {
    cameraTrack.enabled = !cameraTrack.enabled
    camOn.value = cameraTrack.enabled
    sendMeta()
    return
  }
  // 入会时选了「仅麦克风」：会中临时授权开启摄像头，热替换到已建立的连接上
  camBusy.value = true
  try {
    const s = await navigator.mediaDevices.getUserMedia({
      video: {
        ...(selCam.value ? { deviceId: { exact: selCam.value } } : {}),
        width: 1280, height: 720, facingMode: 'user'
      }
    })
    const track = s.getVideoTracks()[0]
    if (!track) throw new Error('未取到摄像头轨道')
    if (silentVideoTrack) {
      try { localStream.removeTrack(silentVideoTrack) } catch { /* ignore */ }
      silentVideoTrack.stop()
      silentVideoTrack = null
    }
    cameraTrack = track
    localStream.addTrack(track)
    replaceVideoTrack(track)      // 其他人原地换轨，无需重连
    camOn.value = true
    sendMeta()
    ElMessage.success('摄像头已开启')
  } catch (error) {
    ElMessage.error(describeMediaError(error))
  } finally {
    camBusy.value = false
  }
}
function sendMeta () {
  const msg = { t: 'meta', id: peer?.id, audio: micOn.value, video: camOn.value, sharing: sharing.value }
  if (isHost.value) { applyMeta(msg); broadcast(msg) }
  else hostConn?.send(msg)
}

async function toggleShare () {
  if (sharing.value) { stopShare(); return }
  try {
    screenStream = await navigator.mediaDevices.getDisplayMedia({ video: true, audio: false })
    const screenTrack = screenStream.getVideoTracks()[0]
    replaceVideoTrack(screenTrack)
    sharing.value = true
    sendMeta()                       // 让其他人自动把共享画面切到大屏
    screenTrack.onended = () => stopShare()
  } catch (error) {
    if (error?.name !== 'NotAllowedError') ElMessage.error(`共享屏幕失败：${error?.message || ''}`)
  }
}
function stopShare () {
  // 有摄像头就切回摄像头，否则切回静默画布轨道，别把共享画面留在别人屏幕上
  replaceVideoTrack(cameraTrack || silentVideoTrack || null)
  screenStream?.getTracks().forEach(t => t.stop())
  screenStream = null
  sharing.value = false
  selfStream.value = localStream     // 大屏预览切回摄像头
  sendMeta()
}
function replaceVideoTrack (track) {
  // 对每一路 P2P 连接热替换视频轨，其他人无需重连就能看到屏幕
  calls.forEach(call => {
    const sender = call.peerConnection?.getSenders?.().find(s => s.track?.kind === 'video')
    sender?.replaceTrack?.(track)
  })
  selfStream.value = track ? new MediaStream([track]) : localStream
}

function sendChat () {
  const text = chatText.value.trim()
  if (!text) return
  pushMessage(displayName.value, text)
  const msg = { t: 'chat', name: displayName.value, text }
  if (isHost.value) broadcast(msg)
  else hostConn?.send(msg)
  chatText.value = ''
}

/* ---------------- 会前设备检测：预览 / 试麦 / 选设备 ---------------- */
const previewVideoRef = ref(null)
const previewStream = ref(null)
const micLevel = ref(0)
const spkTesting = ref(false)
const devHint = ref('点「开启设备检测」授权摄像头/麦克风')
const devices = reactive({ cams: [], mics: [], spks: [] })
const selCam = ref('')
const selMic = ref('')
const selSpk = ref('')
let previewCtx = null
let previewTimer = null

function stopPreview () {
  if (previewTimer) { clearInterval(previewTimer); previewTimer = null }
  try { previewCtx?.close() } catch { /* ignore */ }
  previewCtx = null
  previewStream.value?.getTracks().forEach(t => t.stop())
  previewStream.value = null
  micLevel.value = 0
}

/** 授权并打开预览：先全量要权限，被拒就退一步只要麦克风 */
async function startCheck () {
  stopPreview()
  let stream = null
  try {
    stream = await navigator.mediaDevices.getUserMedia({ video: true, audio: true })
  } catch {
    try { stream = await navigator.mediaDevices.getUserMedia({ audio: true }) } catch { /* ignore */ }
  }
  if (!stream) { devHint.value = '未授权摄像头/麦克风，请在浏览器权限设置里允许后重试'; return }
  devHint.value = '检测中…'
  listDevices()
  openPreview(stream)
  devHint.value = '检测完成，说话时下方电平条应跳动'
}
function listDevices () {
  navigator.mediaDevices.enumerateDevices().then(list => {
    devices.cams = list.filter(d => d.kind === 'videoinput')
    devices.mics = list.filter(d => d.kind === 'audioinput')
    devices.spks = list.filter(d => d.kind === 'audiooutput')
  }).catch(() => { /* ignore */ })
}
function openPreview (stream) {
  previewStream.value = stream
  nextTick(() => {
    if (previewVideoRef.value) previewVideoRef.value.srcObject = stream
    applySink()
  })
  // 麦克风电平：独立的小分析器，正式入会后由 startMeters 接管
  try {
    const AC = window.AudioContext || window.webkitAudioContext
    previewCtx = new AC()
    const src = previewCtx.createMediaStreamSource(stream)
    const analyser = previewCtx.createAnalyser()
    analyser.fftSize = 512
    src.connect(analyser)
    const buf = new Uint8Array(analyser.frequencyBinCount)
    previewTimer = setInterval(() => {
      analyser.getByteFrequencyData(buf)
      let sum = 0
      for (let i = 0; i < buf.length; i++) sum += buf[i]
      micLevel.value = Math.min(100, Math.round(sum / buf.length * 2.2))
    }, 200)
  } catch { /* ignore */ }
}
/** 切换摄像头/麦克风后重新打开预览 */
async function reopenPreview () {
  if (!previewStream.value) return
  const hadVideo = !!previewStream.value.getVideoTracks().length
  stopPreview()
  try {
    const stream = await navigator.mediaDevices.getUserMedia({
      video: selCam.value ? { deviceId: { exact: selCam.value } } : hadVideo,
      audio: selMic.value ? { deviceId: { exact: selMic.value } } : true
    })
    openPreview(stream)
  } catch { devHint.value = '设备打开失败，请换一个设备试试' }
}
async function applySink () {
  const el = previewVideoRef.value
  if (el && selSpk.value && typeof el.setSinkId === 'function') {
    try { await el.setSinkId(selSpk.value) } catch { /* 浏览器不支持时用默认输出 */ }
  }
}
watch([selCam, selMic], reopenPreview)
watch(selSpk, applySink)
/** 扬声器测试音：振荡器发 1.2 秒 660Hz 提示音，不需要音频素材 */
function testSpeaker () {
  try {
    const AC = window.AudioContext || window.webkitAudioContext
    const ctx = new AC()
    spkTesting.value = true
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.frequency.value = 660
    gain.gain.value = 0.12
    osc.connect(gain).connect(ctx.destination)
    osc.start()
    setTimeout(() => {
      try { osc.stop(); ctx.close() } catch { /* ignore */ }
      spkTesting.value = false
    }, 1200)
  } catch { spkTesting.value = false }
}

/* ---------------- 举手 / 主持人管控 / 表情互动 ---------------- */
const REACTIONS = ['👏', '👍', '❤️', '😂', '🎉']
const handRaised = ref(false)
const hands = reactive(new Map())   // 主持人侧：peerId -> 是否举手
const reactions = ref([])           // 飘屏表情
const mentionUnread = ref(0)        // 未读的「@我」
const mentionOpen = ref(false)
const chatInputRef = ref(null)

/** 统一开关麦克风，主持人远程静音也走这里 */
function setMic (on) {
  const track = localStream?.getAudioTracks()[0]
  if (track) track.enabled = on
  micOn.value = on
  sendMeta()
}

function toggleHand () {
  handRaised.value = !handRaised.value
  const msg = { t: 'hand', id: peer.id, name: displayName.value, raised: handRaised.value }
  if (isHost.value) { setHand(peer.id, handRaised.value); broadcast(msg) }
  else hostConn?.send(msg)
  ElMessage.success(handRaised.value ? '已举手，等主持人点名' : '已放下手')
}
function setHand (id, raised) {
  hands.set(id, raised)
  const p = participants.value.find(x => x.id === id)
  if (p) p.raised = raised
}
const raisedCount = computed(
  () => (handRaised.value ? 1 : 0) + participants.value.filter(p => p.raised).length
)

/** 主持人：全体静音 / 解除全体静音（自己不受影响，方便继续讲话） */
const allMuted = ref(false)   // 当前是否处于「已全体静音」状态
function muteAll () {
  allMuted.value = !allMuted.value
  broadcast({ t: allMuted.value ? 'mute-all' : 'unmute-all' })
  ElMessage.success(allMuted.value ? '已将全体成员静音' : '已解除全体静音，成员可自行开麦')
}
/** 主持人：单独静音某人 */
function muteOne (p) {
  try { conns.get(p.id)?.send({ t: 'mute-one' }) } catch { /* ignore */ }
  ElMessage.success(`已将 ${p.name} 静音`)
}
/** 主持人：移除某人（断开数据通道和媒体连接，并让其他人摘掉画面） */
function kick (p) {
  try { conns.get(p.id)?.send({ t: 'kick', name: displayName.value }) } catch { /* ignore */ }
  try { conns.get(p.id)?.close() } catch { /* ignore */ }
  try { calls.get(p.id)?.close() } catch { /* ignore */ }
  conns.delete(p.id)
  hands.delete(p.id)
  dropRemote(p.id)
  broadcast({ t: 'left', id: p.id })
  broadcastRoster()
  ElMessage.success(`已将 ${p.name} 移出会议`)
}

function react (emoji) {
  pushReaction(emoji, displayName.value)
  const msg = { t: 'react', name: displayName.value, emoji }
  if (isHost.value) broadcast(msg)
  else hostConn?.send(msg)
}
/** 表情从底部飘上去，2.6 秒后消失 */
function pushReaction (emoji, name) {
  const key = `${Date.now()}-${Math.random()}`
  reactions.value = [...reactions.value, { key, emoji, name }]
  setTimeout(() => { reactions.value = reactions.value.filter(r => r.key !== key) }, 2600)
}

/** 把聊天文本切成普通段和 @ 段，用于高亮 */
function splitMention (text) {
  const parts = []
  const re = /(@[^\s@]+)/g
  let last = 0
  let m
  while ((m = re.exec(text))) {
    if (m.index > last) parts.push({ text: text.slice(last, m.index), at: false })
    parts.push({ text: m[1], at: true })
    last = m.index + m[1].length
  }
  if (last < text.length) parts.push({ text: text.slice(last), at: false })
  return parts
}
function pushMessage (name, text) {
  const mentionMe = text.includes(`@${displayName.value}`)
  messages.value = [...messages.value, { name, text, parts: splitMention(text), mentionMe }]
  if (mentionMe && sideTab.value !== 'chat') mentionUnread.value++
}
const mentionTargets = computed(() => [
  { id: peer?.id, name: displayName.value },
  ...participants.value.map(p => ({ id: p.id, name: p.name }))
])
function insertMention (name) {
  chatText.value = (chatText.value ? chatText.value.replace(/\s*$/, ' ') : '') + `@${name} `
  mentionOpen.value = false
  chatInputRef.value?.focus()
}
watch(sideTab, tab => { if (tab === 'chat') mentionUnread.value = 0 })

/* ---------------- 行动项一键派发到任务中心 ---------------- */
const dispatch = reactive({ open: false, items: [], sending: false })
// 派发任务是业务操作，系统管理员没有 task:create，按钮直接不出现（后端也拦一道）
const canDispatch = computed(() => userStore.hasPermission('task:create'))
const dispatchUsers = ref([])
let dispatchUsersLoaded = false

/** 从纪要页签或归档卡片打开，items 为空就带全部行动项 */
function openDispatch (items) {
  dispatch.items = (items && items.length ? items : rec.actionItems).map(it => ({
    content: it.content,
    receiverId: it.ownerUserId || '',
    deadline: defaultDeadline()
  }))
  dispatch.open = true
  if (!dispatchUsersLoaded) {
    dispatchUsersLoaded = true
    userOptionsApi().then(list => { dispatchUsers.value = list || [] }).catch(() => { dispatchUsersLoaded = false })
  }
}
/** 默认截止时间：会议结束后 3 天的 18:00，可改 */
function defaultDeadline () {
  const base = meetingInfo.value?.endTime
    ? new Date(String(meetingInfo.value.endTime).replace(/-/g, '/'))
    : new Date()
  base.setDate(base.getDate() + 3)
  const p = n => String(n).padStart(2, '0')
  return `${base.getFullYear()}-${p(base.getMonth() + 1)}-${p(base.getDate())} 18:00:00`
}
function taskTitle (text) {
  const clean = String(text).replace(/^待办[:：]?\s*/, '').trim()
  return clean.length > 40 ? `${clean.slice(0, 40)}…` : clean
}
async function doDispatch () {
  const list = dispatch.items.filter(i => i.receiverId && i.deadline)
  if (!list.length) { ElMessage.warning('请先为任务选择负责人和截止时间'); return }
  dispatch.sending = true
  let ok = 0
  const ctx = meetingInfo.value?.theme || `会议 ${roomCode.value}`
  for (const it of list) {
    try {
      await taskAddApi({
        taskTitle: taskTitle(it.content),
        taskDescribe: `${it.content}\n—— 来自会议纪要：${ctx}`,
        taskEndTime: it.deadline,
        receiverIds: [Number(it.receiverId)]
      })
      ok++
    } catch (error) {
      ElMessage.warning(`「${taskTitle(it.content)}」派发失败：${error?.message || ''}`)
    }
  }
  dispatch.sending = false
  ElMessage.success(`已派发 ${ok}/${list.length} 条任务到任务中心`)
  if (ok && ok === list.length) dispatch.open = false
}

/* ---------------- 邀请分享 ---------------- */
const inviteLink = computed(
  () => `${location.origin}/system/meeting-live?code=${encodeURIComponent(roomCode.value)}`
)
/** 直接能贴到微信/邮件里的一整段邀请信息 */
const inviteText = computed(() => {
  const lines = [`会议号：${roomCode.value}`]
  if (meetingInfo.value) {
    lines.unshift(`【${meetingInfo.value.theme}】`)
    lines.push(`时间：${meetingInfo.value.startTime} - ${meetingInfo.value.endTime}`)
    if (meetingInfo.value.hostName) lines.push(`主持：${meetingInfo.value.hostName}`)
  } else {
    lines.unshift('【线上会议】')
  }
  lines.push(`入会链接：${inviteLink.value}`)
  return lines.join('\n')
})
/** 复制到剪贴板，浏览器不支持时退回 execCommand，全失败就把内容弹出来让用户手抄 */
async function copyText (text, tip) {
  const value = String(text ?? '')
  if (!value) return
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(value)
    } else {
      const ta = document.createElement('textarea')
      ta.value = value
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.select()
      document.execCommand('copy')
      ta.remove()
    }
    ElMessage.success(tip)
  } catch {
    ElMessage({ message: value, duration: 8000, showClose: true })
  }
}

/* ---------------- 等候室：主持人逐个放行 ---------------- */
function waitedText (at) {
  const s = Math.max(0, Math.floor((Date.now() - at) / 1000))
  return s < 60 ? `${s} 秒` : `${Math.floor(s / 60)} 分钟`
}
function admit (id, name) {
  const item = lobby.value.find(w => w.id === id)
  const who = name || item?.name || '参会人'
  lobby.value = lobby.value.filter(w => w.id !== id)
  roster.set(id, who)
  upsertParticipant(id, who)
  try { conns.get(id)?.send({ t: 'admit' }) } catch { /* ignore */ }
  if (allMuted.value) try { conns.get(id)?.send({ t: 'mute-one' }) } catch { /* ignore */ }
  broadcastRoster()          // 进了名册才会被拉进 P2P mesh
  ElMessage.success(`已放行 ${who}`)
}
function deny (id) {
  const item = lobby.value.find(w => w.id === id)
  lobby.value = lobby.value.filter(w => w.id !== id)
  try {
    conns.get(id)?.send({ t: 'deny' })
    conns.get(id)?.close()
  } catch { /* ignore */ }
  conns.delete(id)
  ElMessage.info(`已拒绝 ${item?.name || '该成员'}`)
}
function admitAll () { [...lobby.value].forEach(w => admit(w.id)) }
// 关掉等候室时把排队的人一次性放进来
watch(lobbyOn, on => { if (!on) admitAll() })

async function leave () {
  stopHostRetry()
  stopMeters()
  stopNetWatch()
  if (document.fullscreenElement) document.exitFullscreen().catch(() => {})
  if (tickTimer) { clearInterval(tickTimer); tickTimer = null }
  // 录制中离开：先把已录部分保存并转写，避免录音随页面关闭一起丢掉
  if (rec.on) {
    const blob = await stopRecord()
    teardownMix()
    pendingBlob = blob
  }
  stopShare()
  calls.forEach(c => { try { c.close() } catch { /* ignore */ } })
  calls.clear()
  conns.forEach(c => { try { c.close() } catch { /* ignore */ } })
  conns.clear()
  hostConn?.close()
  hostConn = null
  try { peer?.destroy() } catch { /* ignore */ }
  peer = null
  stopLocal()
  stopPreview()
  selfStream.value = null
  participants.value = []
  messages.value = []
  lobby.value = []
  waiting.value = false
  roster.clear()
  hands.clear()
  handRaised.value = false
  joined.value = false
  isHost.value = false
  ElMessage.info('已离开会议')
  if (pendingBlob) {
    const blob = pendingBlob
    pendingBlob = null
    await runTranscribe(blob)
    await autoArchive()          // 转写完接着自动出纪要，不用再回会议点一次
  } else if (rec.transcript && !rec.minutes) {
    // 提前手动停止录制的情况：转写已完成，离会时补上纪要
    await autoArchive()
  }
}
function stopLocal () {
  localStream?.getTracks().forEach(t => t.stop())
  localStream = null
  cameraTrack = null
  silentVideoTrack = null
}
onBeforeUnmount(leave)

function fmtDuration (seconds) {
  const s = Math.max(0, Math.floor(seconds))
  return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`
}

/* ---------------- 说话人检测：谁在说话就高亮谁 ---------------- */
const SPEAK_LEVEL = 14                 // 音量阈值（0-255 频域均值），调大=更迟钝
const followSpeaker = ref(true)        // 演讲者视图下自动把大屏切给发言人
const levels = reactive(new Map())     // id -> 当前音量
let audioCtx = null
const analysers = new Map()            // id -> { src, analyser, buf }
let meterTimer = null
let holdId = null                      // 待切换的发言人（需持续说话 1.2 秒才切，避免来回跳）
let holdSince = 0

function ensureAudioCtx () {
  if (!audioCtx) {
    const AC = window.AudioContext || window.webkitAudioContext
    if (AC) audioCtx = new AC()
  }
  if (audioCtx?.state === 'suspended') audioCtx.resume()
  return audioCtx
}
function attachAnalyser (id, stream) {
  if (analysers.has(id)) return
  const ctx = ensureAudioCtx()
  if (!ctx) return
  try {
    const src = ctx.createMediaStreamSource(stream)
    const analyser = ctx.createAnalyser()
    analyser.fftSize = 512
    analyser.smoothingTimeConstant = 0.6
    src.connect(analyser)              // 不连 destination，避免本地回声
    analysers.set(id, { src, analyser, buf: new Uint8Array(analyser.frequencyBinCount) })
  } catch { /* 音频上下文不可用时跳过 */ }
}
function detachAnalyser (id) {
  const a = analysers.get(id)
  if (a) { try { a.src.disconnect() } catch { /* ignore */ } analysers.delete(id) }
  levels.delete(id)
}
/** 补挂新进来的人、清理已离开的人 */
function syncAnalysers () {
  if (selfStream.value) attachAnalyser(SELF_ID, selfStream.value)
  participants.value.forEach(p => { if (p.stream) attachAnalyser(p.id, p.stream) })
  const alive = new Set([SELF_ID, ...participants.value.map(p => p.id)])
  ;[...analysers.keys()].forEach(id => { if (!alive.has(id)) detachAnalyser(id) })
}
function sampleLevels () {
  analysers.forEach((a, id) => {
    a.analyser.getByteFrequencyData(a.buf)
    let sum = 0
    for (let i = 0; i < a.buf.length; i++) sum += a.buf[i]
    levels.set(id, sum / a.buf.length)
  })
}
function autoFollow () {
  if (!followSpeaker.value || layoutMode.value !== 'speaker') return
  const cur = levels.get(focusId.value) || 0
  let best = null
  let bestLevel = 0
  levels.forEach((lv, id) => {
    if (id === SELF_ID || id === focusId.value) return   // 不自动切回自己，免得来回跳
    if (lv < SPEAK_LEVEL + 4 || lv < cur * 1.6) return   // 要明显比当前焦点更响
    if (lv > bestLevel) { bestLevel = lv; best = id }
  })
  if (!best) { holdId = null; return }
  const now = Date.now()
  if (holdId !== best) { holdId = best; holdSince = now; return }
  if (now - holdSince > 1200) { focusId.value = best; holdId = null }
}
function startMeters () {
  stopMeters()
  meterTimer = setInterval(() => { syncAnalysers(); sampleLevels(); autoFollow() }, 400)
}
function stopMeters () {
  if (meterTimer) { clearInterval(meterTimer); meterTimer = null }
  ;[...analysers.keys()].forEach(detachAnalyser)
  levels.clear()
}

/* ---------------- 网络质量：每路连接的丢包/延迟 → 三格信号 ---------------- */
const netStats = reactive(new Map())   // id -> { quality 0-3, kbps, loss% }
const netPrev = new Map()              // statId -> 上一次采样，用于算增量
let netTimer = null

async function sampleNetwork () {
  const now = Date.now()
  const qualities = []
  for (const [peerId, call] of calls) {
    const pc = call.peerConnection
    if (!pc) continue
    let lossRate = 0
    let kbps = 0
    let rtt = 0
    try {
      const stats = await pc.getStats()
      stats.forEach(r => {
        if (r.type === 'inbound-rtp') {
          const prev = netPrev.get(r.id)
          const bytes = r.bytesReceived || 0
          const lost = r.packetsLost || 0
          const packets = r.packetsReceived || 0
          if (prev) {
            const dt = (now - prev.t) / 1000
            if (dt > 0) kbps += (bytes - prev.bytes) * 8 / dt / 1000
            const total = packets - prev.packets + (lost - prev.lost)
            if (total > 0) lossRate = Math.max(lossRate, (lost - prev.lost) / total)
          }
          netPrev.set(r.id, { bytes, lost, packets, t: now })
        }
        if (r.type === 'candidate-pair' && r.state === 'succeeded' && r.currentRoundTripTime != null) {
          rtt = Math.max(rtt, r.currentRoundTripTime)
        }
      })
    } catch { continue }
    const quality = lossRate < 0.02 && rtt < 0.15 ? 3
      : lossRate < 0.05 && rtt < 0.3 ? 2
        : lossRate < 0.15 ? 1 : 0
    netStats.set(peerId, { quality, kbps: Math.round(kbps), loss: Math.round(lossRate * 100) })
    qualities.push(quality)
  }
  // 自己的画面用所有链路里最差的一条代表上行质量
  if (qualities.length) netStats.set(SELF_ID, { quality: Math.min(...qualities), kbps: 0, loss: 0 })
}
function startNetWatch () {
  stopNetWatch()
  sampleNetwork()
  netTimer = setInterval(sampleNetwork, 3000)
}
function stopNetWatch () {
  if (netTimer) { clearInterval(netTimer); netTimer = null }
  netStats.clear()
  netPrev.clear()
}

/* ---------------- 画面布局：画廊 / 演讲者 ---------------- */
/** 自己的画面在瓦片列表里的固定 id */
const SELF_ID = '__self__'
const layoutMode = ref('gallery')   // gallery = 网格自适应；speaker = 大屏 + 右侧小屏
const focusId = ref(SELF_ID)        // 演讲者视图里占大屏的那个画面

/** 统一成瓦片数据，画廊和演讲者两种布局共用同一渲染组件 */
const tiles = computed(() => [
  {
    id: SELF_ID, isSelf: true, name: displayName.value,
    stream: selfStream.value, muted: !micOn.value, camOff: !camOn.value, sharing: sharing.value,
    speaking: micOn.value && (levels.get(SELF_ID) || 0) > SPEAK_LEVEL,
    quality: netStats.get(SELF_ID)?.quality ?? null, netText: '我的上行：' + netText(netStats.get(SELF_ID))
  },
  ...participants.value.map(p => {
    const net = netStats.get(p.id)
    return {
      id: p.id, name: p.name, isHostPeer: p.isHostPeer, stream: p.stream || null,
      muted: p.audio === false, camOff: p.video === false, sharing: p.sharing === true,
      speaking: p.audio !== false && (levels.get(p.id) || 0) > SPEAK_LEVEL,
      quality: net?.quality ?? null, netText: netText(net)
    }
  })
])

/** 悬浮提示：把码率和丢包说清楚 */
function netText (net) {
  if (!net) return '网络质量未知'
  const label = ['差', '一般', '良好', '优秀'][net.quality]
  return net.kbps ? `${label} · ${net.kbps} kbps · 丢包 ${net.loss}%` : `${label}`
}

/** 自适应列数：1 人满屏，2-4 人一行 2，5-9 人一行 3，10-16 人一行 4，再多一行 5 */
const galleryCols = computed(() => {
  const n = tiles.value.length
  if (n <= 1) return 1
  if (n <= 4) return 2
  if (n <= 9) return 3
  if (n <= 16) return 4
  return 5
})

const focusTile = computed(() => tiles.value.find(t => t.id === focusId.value) || tiles.value[0])
const mainTiles = computed(() =>
  layoutMode.value === 'speaker' ? (focusTile.value ? [{ ...focusTile.value, focus: true }] : []) : tiles.value)
const thumbTiles = computed(() =>
  layoutMode.value === 'speaker' ? tiles.value.filter(t => t.id !== focusTile.value?.id) : [])

/** 点画面：画廊里点了就进演讲者视图并把它放大屏；演讲者视图里点了就交换焦点 */
function pickTile (tile) {
  if (layoutMode.value === 'speaker' && tile.id === focusTile.value?.id) return
  focusId.value = tile.id
  layoutMode.value = 'speaker'
}

// 有人共享屏幕时自动切到演讲者视图，并把共享画面放大屏
watch(() => tiles.value.find(t => t.sharing), sharer => {
  if (!sharer) return
  focusId.value = sharer.id
  layoutMode.value = 'speaker'
})
</script>

<style scoped lang="scss">
.meeting-live { display: flex; flex-direction: column; gap: 14px; }
/* 全屏时只留画面：顶栏和侧栏收起来，画面撑满 */
.meeting-live:fullscreen {
  padding: 12px; gap: 10px; background: var(--oa-bg); overflow: auto;
  .live-topbar { display: none; }
  .live-body { align-items: stretch; }
  .side-panel { display: none; }
  .speaker-thumbs { max-height: 78vh; }
}

.live-topbar {
  display: flex; align-items: center; justify-content: space-between; gap: 12px;
  padding: 10px 14px;
}
.topbar-left { display: flex; align-items: center; gap: 10px; font-size: 14px; }
.live-dot { width: 9px; height: 9px; border-radius: 50%; }
.live-dot.on { background: #22c55e; box-shadow: 0 0 0 4px rgba(34, 197, 94, .18); }
.live-dot.off { background: var(--oa-muted); }
.code-tag {
  padding: 2px 8px; border-radius: 4px; font-size: 12px;
  background: var(--oa-primary-soft); color: var(--oa-text);
}
.code-tag.countdown { background: rgba(239, 68, 68, .15); color: #f87171; }
.topbar-right { display: flex; align-items: center; gap: 10px; }
.stat-text { font-size: 12px; color: var(--oa-muted); }

.join-box { padding: 22px 24px; max-width: 560px; }
.join-title { margin: 0 0 12px; font-size: 16px; }
.invite-box {
  margin-bottom: 14px; padding: 10px 12px; border-radius: 8px;
  border: 1px dashed var(--oa-border); background: var(--oa-surface-muted);
}
.invite-title { display: flex; align-items: center; gap: 6px; margin-bottom: 8px; font-size: 12px; color: var(--oa-muted); }
.invite-item {
  display: flex; align-items: center; gap: 10px; width: 100%;
  padding: 7px 8px; margin-top: 6px; border: 1px solid var(--oa-border); border-radius: 6px;
  background: var(--oa-surface); cursor: pointer; text-align: left;
  transition: border-color .15s, background .15s;
}
.invite-item:hover { border-color: var(--oa-primary); background: var(--oa-primary-soft); }
.inv-theme { flex: 1; font-size: 13px; color: var(--oa-text); }
.inv-meta { font-size: 11px; color: var(--oa-muted); }
.inv-no { font-family: Consolas, Monaco, monospace; font-size: 11px; font-weight: 600; color: var(--oa-primary); }
.join-form { margin-bottom: 6px; }
.join-actions { margin-top: 6px; }
.env-tip { margin: 10px 0 0; font-size: 12px; line-height: 1.7; color: #d97706; }
.env-tip.muted { color: var(--oa-muted); }

.live-body { display: flex; gap: 14px; align-items: flex-start; }
.stage { flex: 1; min-width: 0; position: relative; }
/* 表情飘屏 */
.reactions {
  position: absolute; left: 50%; bottom: 74px; transform: translateX(-50%);
  display: flex; flex-direction: column-reverse; align-items: center; gap: 4px;
  pointer-events: none; z-index: 5;
}
.react-fly {
  display: flex; align-items: center; gap: 6px; padding: 3px 10px; border-radius: 16px;
  background: rgba(15, 23, 42, .62); animation: react-fly 2.6s ease-out forwards;
}
.react-fly .emoji { font-size: 18px; }
.react-fly .who { font-size: 12px; color: #fff; }
@keyframes react-fly {
  0% { opacity: 0; transform: translateY(12px) scale(.85); }
  15% { opacity: 1; transform: translateY(0) scale(1); }
  75% { opacity: 1; transform: translateY(-14px); }
  100% { opacity: 0; transform: translateY(-30px); }
}
.react-bar { display: flex; gap: 6px; }
.react-btn {
  border: none; background: transparent; font-size: 22px; cursor: pointer;
  padding: 2px 6px; border-radius: 8px; line-height: 1;
}
.react-btn:hover { background: var(--oa-hover, rgba(0, 0, 0, .06)); transform: scale(1.15); }
/* 画廊视图：列数由 JS 按人数算好，CSS 只负责铺开 */
.video-grid {
  display: grid; gap: 12px;
  grid-template-columns: repeat(var(--cols, 2), minmax(0, 1fr));
}

/* 演讲者视图：左侧大屏 + 右侧一列小屏 */
.speaker-layout { display: flex; gap: 12px; align-items: flex-start; }
.speaker-main { flex: 1; min-width: 0; }
.speaker-main :deep(.tile) { aspect-ratio: 16 / 9; }
.speaker-thumbs {
  width: 200px; flex: none; display: flex; flex-direction: column; gap: 8px;
  max-height: 62vh; overflow-y: auto; padding-right: 2px;
}
.speaker-thumbs :deep(.tile) { aspect-ratio: 16 / 9; border-radius: 8px; }
.speaker-thumbs :deep(.tile-name) { font-size: 11px; padding: 1px 6px; }

.layout-hint { font-size: 12px; color: var(--oa-muted); }

.control-bar {
  display: flex; align-items: center; justify-content: center; gap: 12px;
  margin-top: 14px; padding: 12px; border-radius: 10px;
  border: 1px solid var(--oa-border); background: var(--oa-surface-muted);
}

.side-panel { width: 280px; flex: none; padding: 10px 12px; }
.side-tabs { min-height: 320px; }
.people-list { list-style: none; margin: 0; padding: 0; }
.people-list li { display: flex; align-items: center; gap: 8px; padding: 7px 2px; font-size: 13px; }
/* 关闭状态按钮上的斜线：跟麦克风关闭图标一个观感 */
.control-bar :deep(.el-button) { position: relative; }
.btn-slash {
  position: absolute; left: 50%; top: 50%; width: 24px; height: 2px;
  background: #fff; border-radius: 1px; transform: translate(-50%, -50%) rotate(-45deg);
  pointer-events: none;
}
.people-list .dot { width: 8px; height: 8px; border-radius: 50%; background: #22c55e; }
.people-list .hand { margin-left: 4px; }
.people-list .ops { margin-left: auto; display: flex; gap: 2px; opacity: 0; transition: opacity .15s; }
.people-list li:hover .ops { opacity: 1; }
.tab-badge { margin-left: 4px; }
/* 会前设备检测 */
.dev-check { display: flex; gap: 14px; margin-top: 14px; align-items: flex-start; }
.dev-video {
  width: 320px; height: 180px; flex: none; border-radius: 10px; overflow: hidden;
  background: #0f172a; position: relative; display: flex; align-items: center; justify-content: center;
}
.dev-video video { width: 100%; height: 100%; object-fit: cover; transform: scaleX(-1); }
.dev-video.off::after {
  content: ''; position: absolute; inset: 0;
  background: repeating-linear-gradient(45deg, rgba(255,255,255,.04) 0 12px, transparent 12px 24px);
}
.dev-off { font-size: 12px; color: rgba(255, 255, 255, .55); padding: 0 14px; text-align: center; }
.dev-side { flex: 1; min-width: 0; }
.dev-form .el-select { width: 100%; }
.dev-meter-row { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; }
.dev-meter-label { font-size: 12px; color: var(--oa-muted); flex: none; }
.dev-meter { flex: 1; height: 8px; border-radius: 4px; background: rgba(0, 0, 0, .08); overflow: hidden; }
.dev-meter-fill { height: 100%; width: 0; border-radius: 4px; background: #4ade80; transition: width .2s; }
.action-items li { display: flex; align-items: center; gap: 8px; justify-content: space-between; }
.lobby-pane .people-list { margin: 8px 0; }
.lobby-pane .el-button { margin-top: 4px; }
/* 邀请弹窗 */
.invite-row { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; }
.invite-label { width: 64px; flex: none; font-size: 13px; color: var(--oa-muted); }
.invite-code { font-size: 16px; letter-spacing: 1px; }
.mention-list { list-style: none; margin: 0; padding: 0; max-height: 220px; overflow: auto; }
.mention-list li { padding: 6px 8px; font-size: 13px; cursor: pointer; border-radius: 6px; }
.mention-list li:hover { background: var(--oa-hover, rgba(0, 0, 0, .06)); }
.chat-item.at-me { background: rgba(250, 204, 21, .14); border-radius: 6px; }
.chat-item .at { color: var(--oa-primary); font-weight: 600; }
.people-list .dot.me { background: var(--oa-primary); }
.people-list .name { flex: 1; }
.people-list .role { font-size: 11px; color: var(--oa-muted); }
.chat-area { height: 260px; overflow-y: auto; display: flex; flex-direction: column; gap: 8px; }
.chat-item { font-size: 13px; line-height: 1.5; }
.chat-item .who { display: block; font-size: 11px; color: var(--oa-muted); }
.chat-input { display: flex; gap: 6px; margin-top: 8px; }

.minutes-pane { font-size: 13px; }
.minutes-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 8px; }
.minutes-pane h4 { margin: 12px 0 6px; font-size: 13px; }
.rec-hint { margin: 6px 0; font-size: 12px; line-height: 1.6; color: var(--oa-primary); }
.rec-hint.muted { color: var(--oa-muted); }
.transcript {
  max-height: 220px; overflow-y: auto; margin: 0; padding: 8px;
  white-space: pre-wrap; word-break: break-all; line-height: 1.7; font-size: 12px;
  border: 1px solid var(--oa-border); border-radius: 6px; background: var(--oa-surface-muted);
}
.action-items { margin: 0; padding-left: 18px; line-height: 1.8; }

@media (max-width: 1100px) {
  .live-body { flex-direction: column; }
  .side-panel { width: 100%; }
}
</style>
