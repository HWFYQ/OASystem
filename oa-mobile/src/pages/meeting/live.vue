<template>
  <view class="live-page">
    <!-- 小程序端：WebRTC 不可用 -->
    <!-- #ifdef MP-WEIXIN -->
    <view class="unsupported">
      <view class="unsupported-title">当前端不支持视频会议</view>
      <view class="unsupported-desc">微信小程序无法使用 WebRTC，请使用手机浏览器（H5）或 PC 端加入会议。</view>
    </view>
    <!-- #endif -->

    <!-- #ifndef MP-WEIXIN -->
    <view class="topbar">
      <view class="meeting-name">{{ meetingName }}</view>
      <view class="status">{{ statusText }}</view>
    </view>

    <view class="video-grid">
      <view
        v-for="item in participants"
        :id="'tile-' + item.id"
        :key="item.id"
        class="video-tile"
      >
        <view class="tile-placeholder">{{ (item.name || '?').slice(0, 1) }}</view>
        <view class="tile-name">{{ item.name }}{{ item.self ? '（我）' : '' }}</view>
      </view>
    </view>

    <view v-if="errorText" class="error-box">
      <text>{{ errorText }}</text>
      <view class="retry-btn" @click="restart">重新进入</view>
    </view>

    <view class="controls">
      <view class="control" :class="{ off: !micOn }" @click="toggleMic">
        {{ micOn ? '静音' : '取消静音' }}
      </view>
      <view class="control" :class="{ off: !camOn }" @click="toggleCam">
        {{ camOn ? '关闭摄像头' : '开启摄像头' }}
      </view>
      <view class="control leave" @click="leave(true)">离开</view>
    </view>
    <!-- #endif -->
  </view>
</template>

<script setup>
import { nextTick, ref } from 'vue'
import { onLoad, onUnload } from '@dcloudio/uni-app'
import { meetingLiveResolveApi } from '@/api/meeting'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()
const roomCode = ref('')
const meetingName = ref('视频会议')
const participants = ref([])
const micOn = ref(true)
const camOn = ref(true)
const statusText = ref('正在准备...')
const errorText = ref('')

// #ifndef MP-WEIXIN
let peer = null
let PeerCtor = null
let localStream = null
let myPeerId = ''
let hostConn = null
let retryTimer = null
let isHost = false
const calls = new Map()
const conns = new Map()
const roster = new Map()

const ICE_SERVERS = [
  { urls: 'stun:stun.l.google.com:19302' },
  { urls: 'stun:stun1.l.google.com:19302' }
]

function displayName() {
  return userStore.userInfo?.userRealname || userStore.userInfo?.userName || '参会人'
}

function hostPeerId() {
  return `oa-live-${roomCode.value}-host`
}

/** 在瓦片容器里插入原生 video（uni 的 video 组件不支持 srcObject） */
function attachStream(id, stream) {
  setTimeout(() => {
    const tile = document.getElementById(`tile-${id}`)
    if (!tile) {
      attachStream(id, stream)
      return
    }
    let video = tile.querySelector('video')
    if (!video) {
      video = document.createElement('video')
      video.autoplay = true
      video.playsInline = true
      video.muted = id === myPeerId
      video.style.position = 'absolute'
      video.style.left = '0'
      video.style.top = '0'
      video.style.width = '100%'
      video.style.height = '100%'
      video.style.objectFit = 'cover'
      video.style.transform = id === myPeerId ? 'scaleX(-1)' : 'none'
      tile.appendChild(video)
    }
    video.srcObject = stream
    video.play().catch(() => {})
  }, 120)
}

function upsertParticipant(id, name, self = false) {
  if (!participants.value.some((item) => item.id === id)) {
    participants.value = [...participants.value, { id, name, self }]
  }
}

function dropRemote(id) {
  participants.value = participants.value.filter((item) => item.id !== id || item.self)
}

function callPeer(remoteId) {
  if (!peer || calls.has(remoteId) || remoteId === myPeerId) return
  const call = peer.call(remoteId, localStream)
  if (!call) return
  calls.set(remoteId, call)
  call.on('stream', (stream) => {
    upsertParticipant(remoteId, roster.get(remoteId) || '参会人')
    attachStream(remoteId, stream)
  })
  call.on('close', () => {
    calls.delete(remoteId)
    dropRemote(remoteId)
  })
}

function broadcastRoster() {
  const list = [...roster.entries()].map(([id, name]) => ({ id, name }))
  conns.forEach((conn) => {
    try {
      conn.send({ t: 'roster', list })
    } catch (error) {
      // 单个连接断开不影响其他人
    }
  })
}

function bindHostEvents() {
  peer.on('connection', (conn) => {
    conns.set(conn.peer, conn)
    conn.on('data', (data) => {
      if (data?.t === 'hello') {
        roster.set(conn.peer, data.name || '参会人')
        upsertParticipant(conn.peer, data.name || '参会人')
        broadcastRoster()
        callPeer(conn.peer)
      }
    })
    conn.on('close', () => {
      conns.delete(conn.peer)
      roster.delete(conn.peer)
      calls.get(conn.peer)?.close()
      calls.delete(conn.peer)
      dropRemote(conn.peer)
      broadcastRoster()
    })
  })
}

function bindGuestEvents() {
  peer.on('error', (error) => {
    if (error?.type === 'peer-unavailable') {
      startHostRetry()
    }
  })
}

function connectToHost(isRetry = false) {
  if (!peer) return
  try {
    hostConn?.close()
  } catch (error) {
    // ignore
  }
  hostConn = peer.connect(hostPeerId(), { reliable: true })
  hostConn.on('open', () => {
    stopHostRetry()
    statusText.value = '已连接主持人'
    hostConn.send({ t: 'hello', id: myPeerId, name: displayName() })
  })
  hostConn.on('data', (data) => {
    if (data?.t === 'roster') {
      const list = (data.list || []).filter((item) => item.id !== myPeerId)
      roster.clear()
      list.forEach((item) => roster.set(item.id, item.name))
      participants.value = [
        { id: myPeerId, name: displayName(), self: true },
        ...list.map((item) => ({
          id: item.id,
          name: item.name,
          self: false,
          exists: participants.value.some((p) => p.id === item.id)
        }))
      ]
      if (!calls.has(hostPeerId())) callPeer(hostPeerId())
      list.forEach((item) => {
        if (item.id !== myPeerId && !calls.has(item.id) && myPeerId < item.id) {
          callPeer(item.id)
        }
      })
    }
  })
  hostConn.on('close', () => {
    if (!isRetry) statusText.value = '与主持人断开，正在重连...'
    startHostRetry()
  })
}

function startHostRetry() {
  if (retryTimer) return
  statusText.value = '主持人尚未进入，自动等待中...'
  retryTimer = setInterval(() => {
    connectToHost(true)
  }, 5000)
}

function stopHostRetry() {
  if (retryTimer) {
    clearInterval(retryTimer)
    retryTimer = null
  }
}

async function initMedia() {
  localStream = await navigator.mediaDevices.getUserMedia({
    audio: true,
    video: { width: 640, height: 360, facingMode: 'user' }
  })
}

function createPeer() {
  const suffix = Math.random().toString(36).slice(2, 8)
  if (isHost) {
    myPeerId = hostPeerId()
  } else {
    myPeerId = `oa-live-${roomCode.value}-u${userStore.userInfo?.userId || 0}-${suffix}`
  }
  return new Promise((resolve, reject) => {
    peer = new PeerCtor(myPeerId, { config: { iceServers: ICE_SERVERS }, debug: 0 })
    peer.on('open', () => resolve())
    peer.on('error', (error) => {
      if (error?.type === 'unavailable-id' && isHost) {
        // 主持人 id 被占用（例如另一个主持人已在线），降级为普通参会人
        isHost = false
        try {
          peer.destroy()
        } catch (e) {
          // ignore
        }
        createPeer().then(resolve).catch(reject)
        return
      }
      if (error?.type === 'peer-unavailable') {
        startHostRetry()
        return
      }
      reject(error)
    })
  })
}

async function start() {
  errorText.value = ''
  statusText.value = '正在获取摄像头/麦克风...'
  try {
    // 解析会议（失败也允许以会议号直接入会）
    try {
      const info = await meetingLiveResolveApi(roomCode.value)
      if (info) {
        isHost = Boolean(info.isHost)
        meetingName.value = info.theme || info.meetingName || meetingName.value
      }
    } catch (error) {
      // 自由会议：按普通参会人处理
    }

    await initMedia()
    statusText.value = '正在连接会议服务...'

    // #ifdef H5
    const module = await import('peerjs')
    PeerCtor = module.default || module
    // #endif

    await createPeer()
    upsertParticipant(myPeerId, displayName(), true)
    attachStream(myPeerId, localStream)

    if (isHost) {
      roster.set(myPeerId, displayName())
      bindHostEvents()
      broadcastRoster()
      statusText.value = '会议已开始，等待成员加入'
    } else {
      bindGuestEvents()
      connectToHost()
    }
  } catch (error) {
    statusText.value = '入会失败'
    if (String(error?.name || '').includes('NotAllowed')) {
      errorText.value = '摄像头或麦克风权限被拒绝，请在浏览器地址栏允许后重试。'
    } else {
      errorText.value = error?.message || '无法建立视频连接，请检查网络后重试。'
    }
  }
}

function restart() {
  cleanup()
  participants.value = []
  micOn.value = true
  camOn.value = true
  start()
}

function cleanup() {
  stopHostRetry()
  calls.forEach((call) => {
    try {
      call.close()
    } catch (error) {
      // ignore
    }
  })
  calls.clear()
  conns.forEach((conn) => {
    try {
      conn.close()
    } catch (error) {
      // ignore
    }
  })
  conns.clear()
  try {
    hostConn?.close()
  } catch (error) {
    // ignore
  }
  hostConn = null
  if (peer) {
    try {
      peer.destroy()
    } catch (error) {
      // ignore
    }
    peer = null
  }
  if (localStream) {
    localStream.getTracks().forEach((track) => track.stop())
    localStream = null
  }
}

function toggleMic() {
  if (!localStream) return
  micOn.value = !micOn.value
  localStream.getAudioTracks().forEach((track) => {
    track.enabled = micOn.value
  })
}

function toggleCam() {
  if (!localStream) return
  camOn.value = !camOn.value
  localStream.getVideoTracks().forEach((track) => {
    track.enabled = camOn.value
  })
}

function leave(back) {
  cleanup()
  uni.showToast({ title: '已离开会议', icon: 'none' })
  if (back) setTimeout(() => uni.navigateBack(), 300)
}

onLoad((options) => {
  roomCode.value = options?.no || options?.roomCode || ''
  meetingName.value = options?.name ? decodeURIComponent(options.name) : '视频会议'
  uni.setNavigationBarTitle({ title: '视频会议' })
  // #ifndef MP-WEIXIN
  if (!roomCode.value) {
    errorText.value = '缺少会议号，无法入会'
    return
  }
  start()
  // #endif
})

onUnload(() => {
  // #ifndef MP-WEIXIN
  cleanup()
  // #endif
})
// #endif
</script>

<style scoped>
.live-page {
  min-height: 100vh;
  background: #0b1220;
  padding: 24rpx 20rpx 180rpx;
  box-sizing: border-box;
}

.topbar {
  padding: 12rpx 8rpx 24rpx;
}

.meeting-name {
  font-size: 34rpx;
  font-weight: 700;
  color: #ffffff;
}

.status {
  margin-top: 8rpx;
  font-size: 24rpx;
  color: #94a3b8;
}

.video-grid {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
}

.video-tile {
  position: relative;
  width: 48.5%;
  height: 300rpx;
  margin-bottom: 18rpx;
  border-radius: 20rpx;
  overflow: hidden;
  background: #111c2f;
}

.tile-placeholder {
  position: absolute;
  left: 0;
  top: 0;
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 60rpx;
  color: #334155;
}

.tile-name {
  position: absolute;
  left: 12rpx;
  bottom: 12rpx;
  padding: 4rpx 12rpx;
  border-radius: 8rpx;
  background: rgba(2, 6, 23, 0.6);
  color: #e2e8f0;
  font-size: 22rpx;
}

.controls {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  padding: 20rpx 24rpx calc(20rpx + env(safe-area-inset-bottom));
  background: #0f1a2c;
}

.control {
  flex: 1;
  height: 84rpx;
  line-height: 84rpx;
  margin: 0 8rpx;
  border-radius: 42rpx;
  background: #1e2c44;
  color: #e2e8f0;
  font-size: 26rpx;
  text-align: center;
}

.control.off {
  background: #3b2a12;
  color: #fbbf24;
}

.control.leave {
  background: #dc2626;
  color: #ffffff;
}

.error-box {
  margin: 20rpx 0;
  padding: 24rpx;
  border-radius: 16rpx;
  background: #2a1620;
  color: #fca5a5;
  font-size: 25rpx;
}

.retry-btn {
  margin-top: 16rpx;
  height: 72rpx;
  line-height: 72rpx;
  border-radius: 36rpx;
  background: #2f6bff;
  color: #ffffff;
  text-align: center;
  font-size: 26rpx;
}

.unsupported {
  padding: 160rpx 40rpx;
  text-align: center;
}

.unsupported-title {
  font-size: 34rpx;
  font-weight: 700;
  color: #ffffff;
}

.unsupported-desc {
  margin-top: 20rpx;
  font-size: 26rpx;
  line-height: 1.7;
  color: #94a3b8;
}
</style>
