import { createApp } from 'vue'
import { createPinia } from 'pinia'
import piniaPluginPersistedstate from 'pinia-plugin-persistedstate'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/dist/locale/zh-cn.mjs'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import 'element-plus/dist/index.css'
import dayjs from 'dayjs'
import 'nprogress/nprogress.css'

import App from './App.vue'
import router from './router'
import './styles/index.scss'
import { useSystemSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'

const app = createApp(App)

// Pinia 持久化
const pinia = createPinia()
pinia.use(piniaPluginPersistedstate)
app.use(pinia)

// 先应用本地快照避免主题闪烁，再以后端配置覆盖。
const systemSettingsStore = useSystemSettingsStore(pinia)
const userStore = useUserStore(pinia)
if (userStore.isLogin) {
  const userId = userStore.userInfo.userId
  systemSettingsStore.activateAppearanceTheme(userId, userStore.userInfo.userTheme)
  systemSettingsStore.loadAppearanceTheme(userId).then(theme => {
    if (theme !== undefined && userStore.userInfo?.userId === userId) {
      userStore.userInfo = { ...userStore.userInfo, userTheme: theme }
    }
  }).catch(() => {})
}
systemSettingsStore.applyToDocument()
systemSettingsStore.loadPublic().catch(() => {})

// Router
app.use(router)

// Element Plus 中文
app.use(ElementPlus, { locale: zhCn })

// 全部图标
for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}

// 全局属性
app.config.globalProperties.$dayjs = dayjs

app.mount('#app')
