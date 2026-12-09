<template>
  <el-config-provider :locale="locale">
    <router-view />
  </el-config-provider>
</template>

<script setup>
import { onBeforeUnmount, onMounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import zhCn from 'element-plus/dist/locale/zh-cn.mjs'
import { useUserStore } from '@/stores/user'
import { useSystemSettingsStore } from '@/stores/settings'
import { useImStore } from '@/stores/im'

const locale = zhCn
const router = useRouter()
const userStore = useUserStore()
const systemSettingsStore = useSystemSettingsStore()
const imStore = useImStore()
const activityEvents = ['pointerdown', 'keydown', 'scroll', 'touchstart']
let sessionTimer
let lastScheduledAt = 0

function scheduleSessionTimeout() {
  if (!userStore.isLogin) return
  const now = Date.now()
  if (now - lastScheduledAt < 1000) return
  lastScheduledAt = now
  window.clearTimeout(sessionTimer)
  sessionTimer = window.setTimeout(() => {
    userStore.logout()
    router.replace({ path: '/login', query: { reason: 'timeout' } }).catch(() => {})
    ElMessage.warning('长时间未操作，已退出登录')
  }, systemSettingsStore.sessionTimeout * 60 * 1000)
}

// IM 全局长连接：登录即建立，保证任意页面都能秒级收到新消息并更新未读徽标
watch(
  () => [userStore.isLogin, userStore.userInfo?.userId],
  ([login, userId]) => {
    if (login && userId) imStore.connect(userId)
    else imStore.disconnect()
  },
  { immediate: true }
)

onMounted(() => activityEvents.forEach(event => window.addEventListener(event, scheduleSessionTimeout, { passive: true })))
onBeforeUnmount(() => {
  activityEvents.forEach(event => window.removeEventListener(event, scheduleSessionTimeout))
  window.clearTimeout(sessionTimer)
  imStore.disconnect()
})
watch(
  () => [userStore.isLogin, systemSettingsStore.sessionTimeout],
  () => {
    lastScheduledAt = 0
    window.clearTimeout(sessionTimer)
    scheduleSessionTimeout()
  },
  { immediate: true }
)
</script>

<style>
html, body, #app {
  height: 100%;
  margin: 0;
  padding: 0;
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif;
}
</style>
