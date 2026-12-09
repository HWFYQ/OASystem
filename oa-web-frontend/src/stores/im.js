import { defineStore } from 'pinia'
import { imUnreadSummaryApi } from '@/api/im'
import { useNotificationStore } from '@/stores/notification'

/**
 * 全局 IM WebSocket：登录后常驻一条连接，任何页面收到新消息都能秒级更新未读徽标。
 * IM 聊天页通过 subscribe() 复用同一条连接，不再单独建链（避免两条连接重复收消息）。
 *
 * 说明：ws / 定时器 / 订阅者放在模块作用域，不进 Pinia state，
 * 避免被 Vue 响应式代理包装导致 WebSocket 实例行为异常。
 */
let ws = null
let retryTimer = null
let heartbeatTimer = null
const listeners = new Set()

const WS_BASE = () => (import.meta.env.VITE_IM_BASE || 'http://localhost:8091').replace(/^http/, 'ws')

export const useImStore = defineStore('im', {
  state: () => ({
    connected: false,
    userId: null
  }),
  actions: {
    connect(userId) {
      if (!userId) return
      // 同一用户且连接已打开时不重复建链
      if (this.userId === userId && ws && ws.readyState === WebSocket.OPEN) return
      this.disconnect()
      this.userId = userId
      try {
        ws = new WebSocket(`${WS_BASE()}/im/ws/${userId}`)
      } catch (_) {
        this.scheduleRetry()
        return
      }
      ws.onopen = () => {
        this.connected = true
        this.startHeartbeat()
      }
      ws.onclose = () => {
        this.connected = false
        this.scheduleRetry()
      }
      ws.onerror = () => { this.connected = false }
      ws.onmessage = (event) => {
        let payload
        try {
          payload = JSON.parse(event.data)
        } catch (_) {
          return
        }
        if (payload && payload.type === 'message') {
          this.onPushMessage(payload)
        }
      }
    },

    /** 收到服务端推送的新消息 */
    onPushMessage(payload) {
      const data = payload.data || {}
      // 自己发出的消息不计入未读（后端广播给所有在线连接，含发送者本人）
      if (!data.self) {
        const notifStore = useNotificationStore()
        // 先本地 +1，保证徽标零延迟出现
        notifStore.imUnread = (notifStore.imUnread || 0) + 1
        // 再异步校准一次，防止与后端实际未读数漂移
        imUnreadSummaryApi({ silent: true })
          .then(res => {
            notifStore.imUnread = Number(res?.totalUnread ?? 0) || 0
          })
          .catch(() => {})
      }
      // 广播给订阅者（IM 聊天页据此刷新会话与消息列表）
      listeners.forEach(fn => {
        try {
          fn(payload)
        } catch (_) {}
      })
    },

    scheduleRetry() {
      if (retryTimer) return
      retryTimer = setTimeout(() => {
        retryTimer = null
        if (this.userId) this.connect(this.userId)
      }, 3000)
    },

    startHeartbeat() {
      if (heartbeatTimer) clearInterval(heartbeatTimer)
      heartbeatTimer = setInterval(() => {
        if (ws && ws.readyState === WebSocket.OPEN) {
          try {
            ws.send('ping')
          } catch (_) {}
        }
      }, 30000)
    },

    disconnect() {
      if (retryTimer) {
        clearTimeout(retryTimer)
        retryTimer = null
      }
      if (heartbeatTimer) {
        clearInterval(heartbeatTimer)
        heartbeatTimer = null
      }
      if (ws) {
        ws.onclose = null
        ws.onerror = null
        ws.onmessage = null
        try {
          ws.close()
        } catch (_) {}
        ws = null
      }
      this.connected = false
      this.userId = null
    },

    /** 订阅推送消息，返回取消订阅函数 */
    subscribe(fn) {
      if (typeof fn !== 'function') return () => {}
      listeners.add(fn)
      return () => listeners.delete(fn)
    },

    /** 标记已读后同步减少徽标（避免等 30s 轮询） */
    decreaseUnread(count) {
      const n = Number(count) || 0
      if (n <= 0) return
      const notifStore = useNotificationStore()
      notifStore.imUnread = Math.max(0, (notifStore.imUnread || 0) - n)
    },

    /** 主动拉取真实未读数覆盖本地值 */
    async syncUnread() {
      try {
        const res = await imUnreadSummaryApi({ silent: true })
        useNotificationStore().imUnread = Number(res?.totalUnread ?? 0) || 0
      } catch (_) {}
    }
  }
})

export default useImStore
