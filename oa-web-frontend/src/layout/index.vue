<template>
  <el-container class="layout-container">
    <!-- 侧边栏 -->
    <el-aside :width="collapse ? '64px' : sidebarWidth" class="sidebar">
      <Sidebar :menus="menus" :collapse="collapse" />
    </el-aside>

    <el-container>
      <!-- 顶部栏 -->
      <el-header class="header">
        <HeaderBar
            :collapse="collapse"
            :user="userInfo"
            :tags="tagsList"
            @toggle="toggleSidebar"
            @remove-tag="removeTag"
            @clear-other="clearOtherTags"
            @clear-all="clearAllTags"
            @logout="handleLogout"
        />
      </el-header>

      <!-- 标签栏 -->
      <div class="tags-bar">
        <el-scrollbar>
          <div class="tags-inner">
            <el-tag
                v-for="t in tagsList"
                :key="t.path"
                :type="route.path === t.path ? '' : 'info'"
                :closable="t.closable !== false"
                :effect="route.path === t.path ? 'dark' : 'plain'"
                class="tag-item"
                @click="goTag(t)"
                @close="removeTag(t.path)"
            >
              <el-icon v-if="t.icon" class="mr-5"><component :is="t.icon" /></el-icon>
              {{ t.title }}
            </el-tag>
          </div>
        </el-scrollbar>
      </div>

      <!-- 主内容 -->
      <el-main class="main-content" :class="{ 'no-shell': route.name !== 'Dashboard' }">
        <router-view v-slot="{ Component }">
          <transition name="fade" mode="out-in">
            <keep-alive>
              <component :is="Component" :key="route.fullPath" />
            </keep-alive>
          </transition>
        </router-view>
      </el-main>
    </el-container>

    <!-- 全局桌宠：右下角常驻，不套页面路由 -->
    <GlobalPet />
  </el-container>
</template>

<script setup>
import { computed, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Sidebar from './Sidebar.vue'
import HeaderBar from './HeaderBar.vue'
import GlobalPet from './GlobalPet.vue'
import { useUserStore } from '@/stores/user'
import { useAppStore } from '@/stores/app'
import { useSystemSettingsStore } from '@/stores/settings'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const appStore = useAppStore()
const systemSettingsStore = useSystemSettingsStore()

const sidebarWidth = computed(() => `${systemSettingsStore.sidebarWidth}px`)
const collapse = computed(() => appStore.collapse)
const menus = computed(() => userStore.menus)
const userInfo = computed(() => userStore.userInfo || {})
const tagsList = computed(() => appStore.tagsList)
const homePath = computed(() => userStore.isSystemAdmin ? '/system/home' : '/dashboard')

const toggleSidebar = () => appStore.toggleSidebar()
const removeTag = (path) => {
  if (route.path === path) {
    // 关闭当前正在浏览的标签：还有其它标签则跳相邻标签，否则回首页
    if (tagsList.value.length > 1) {
      const idx = tagsList.value.findIndex(t => t.path === path)
      const next = tagsList.value[idx + 1] || tagsList.value[idx - 1]
      if (next && next.path) router.push(next.path).catch(() => {})
    } else {
      router.push(userStore.isSystemAdmin ? '/system/home' : '/dashboard').catch(() => {})
    }
  }
  appStore.removeTag(path)
}
const clearOtherTags = (path) => {
  appStore.clearOtherTags(path)
  if (route.path !== path && path) router.push(path).catch(() => {})
}
const clearAllTags = () => {
  appStore.clearAllTags()
  const first = tagsList.value[0]
  if (first && first.path) router.push(first.path).catch(() => {})
  else router.push(userStore.isSystemAdmin ? '/system/home' : '/dashboard').catch(() => {})
}
const goTag = (t) => {
  if (t && t.path && route.path !== t.path) router.push(t.path).catch(() => {})
}

// 自动加标签
watch(
    () => route.fullPath,
    () => {
      if (route.meta && !route.meta.hidden) {
        appStore.addTag({
          path: route.path,
          title: route.meta?.title || route.name,
          icon: route.meta?.icon,
          closable: route.path !== homePath.value
        })
      }
    },
    { immediate: true }
)

// Layout 挂载时若路径异常(例如 /undefined /'') 强制跳到首页, 避免登录后立即 404
// 系统管理员 → 平台工作台; 业务角色 → 业务首页
onMounted(() => {
  const p = route.path
  if (!p || p === '/' || p === '/undefined' || p.startsWith('/404')) {
    router.replace(userStore.isSystemAdmin ? '/system/home' : '/dashboard').catch(() => {})
  }
})

const handleLogout = () => {
  ElMessageBox.confirm('确定要退出登录吗？', '提示', {
    type: 'warning'
  }).then(() => {
    userStore.logout()
    router.push('/login')
    ElMessage.success('已退出登录')
  }).catch(() => {})
}
</script>

<style scoped lang="scss">
.layout-container { position: relative; height: 100vh; background: var(--oa-app-background, var(--oa-bg)); }
.sidebar {
  background: var(--oa-sidebar-bg);
  transition: width 0.25s;
  overflow: hidden;
  border-right: 1px solid var(--oa-border);
}
.header {
  height: var(--oa-header-height) !important;
  background: var(--oa-surface);
  border-bottom: 1px solid var(--oa-border);
  padding: 0;
  display: flex;
  align-items: center;
  box-shadow: 0 2px 12px rgba(33, 56, 93, .03);
  backdrop-filter: var(--oa-backdrop, none);
}
.tags-bar {
  background: var(--oa-surface);
  border-bottom: 1px solid var(--oa-border);
  padding: 7px 20px;
  backdrop-filter: var(--oa-backdrop, none);
  :deep(.tags-inner) { display: flex; flex-wrap: nowrap; }
  :deep(.tag-item) { margin-right: 8px; cursor: pointer; flex-shrink: 0;
    border-radius: 5px;
    .mr-5 { margin-right: 4px; font-size: 12px; }
  }
}
.main-content {
  background: transparent;
  padding: 20px;
  overflow: auto;
  position: relative;
}
.fade-enter-active, .fade-leave-active { transition: opacity .2s; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
</style>