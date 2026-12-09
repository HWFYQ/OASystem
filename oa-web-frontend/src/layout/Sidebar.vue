<template>
  <div class="sidebar-wrap">
    <!-- Logo -->
    <div class="logo-box">
      <el-icon :size="26"><OfficeBuilding /></el-icon>
      <span v-show="!collapse" class="logo-text">{{ systemName }}</span>
    </div>
    <el-scrollbar class="menu-scroll">
      <el-menu
        :default-active="route.path"
        :collapse="collapse"
        :collapse-transition="false"
        :unique-opened="true"
        background-color="var(--oa-sidebar-bg)"
        text-color="var(--oa-sidebar-text)"
        active-text-color="#409EFF"
        popper-effect="light"
        router
      >
        <!-- 动态菜单 -->
        <template v-for="m in displayMenus" :key="(m.menu_id ?? m.menuId ?? m.menu_id ?? 0) + '-' + (m.path ?? m.resourceUrl ?? m.menu_url ?? m.menuUrl ?? m.name)">
          <el-sub-menu v-if="m.children && m.children.length" :index="String(m.path ?? m.resourceUrl ?? m.menu_url ?? m.menuUrl ?? m.name ?? m.menu_name ?? m.menuName ?? 'sub')" class="parent-menu">
            <template #title>
              <el-icon v-if="resolveIcon(m.icon ?? m.resourceIcon ?? m.menu_icon ?? m.menuIcon)"><component :is="resolveIcon(m.icon ?? m.resourceIcon ?? m.menu_icon ?? m.menuIcon)" /></el-icon>
              <el-icon v-else><Folder /></el-icon>
              <span class="menu-title-wrap">
                <span class="menu-title-text">{{ m.name ?? m.parentName ?? m.resourceName ?? m.menu_name ?? m.menuName ?? '未命名' }}</span>
                <el-badge
                  v-if="!collapse && hasTodoChild(m) && todoBadge"
                  :value="todoBadge"
                  class="parent-todo-badge"
                />
                <el-badge
                  v-else-if="!collapse && hasMailInboxChild(m) && mailBadge"
                  :value="mailBadge"
                  class="parent-todo-badge"
                />
                <el-badge
                  v-else-if="!collapse && hasImChild(m) && imBadge"
                  :value="imBadge"
                  class="parent-todo-badge"
                />
                <el-badge
                  v-else-if="!collapse && hasRegistrationChild(m) && registrationBadge"
                  :value="registrationBadge"
                  class="parent-todo-badge"
                />
                <el-badge
                  v-else-if="!collapse && hasLiveChild(m) && liveMeetingBadge"
                  :value="liveMeetingBadge"
                  class="parent-todo-badge"
                />
              </span>
            </template>
            <!-- 二级: 可能是叶子菜单项, 也可能是三级目录(如 研发项目管理->合同管理->台账/起草/模板) -->
            <template v-for="c in m.children" :key="menuPath(c)">
              <el-sub-menu v-if="c.children && c.children.length" :index="menuPath(c)" class="parent-menu level3">
                <template #title>
                  <el-icon v-if="resolveIcon(c.icon ?? c.resourceIcon ?? c.menu_icon ?? c.menuIcon)"><component :is="resolveIcon(c.icon ?? c.resourceIcon ?? c.menu_icon ?? c.menuIcon)" /></el-icon>
                  <el-icon v-else><Folder /></el-icon>
                  <span class="menu-title-wrap">
                    <span class="menu-title-text">{{ menuTitle(c) }}</span>
                  </span>
                </template>
                <el-menu-item
                  v-for="g in c.children"
                  :key="menuPath(g)"
                  :index="menuPath(g)"
                >
                  <el-icon v-if="resolveIcon(g.icon ?? g.resourceIcon ?? g.menu_icon ?? g.menuIcon)"><component :is="resolveIcon(g.icon ?? g.resourceIcon ?? g.menu_icon ?? g.menuIcon)" /></el-icon>
                  <el-icon v-else><Document /></el-icon>
                  <template #title>
                    <span class="menu-title-wrap">
                      <span class="menu-title-text">{{ menuTitle(g) }}</span>
                    </span>
                  </template>
                </el-menu-item>
              </el-sub-menu>
              <el-menu-item v-else :index="menuPath(c)">
                <el-icon v-if="resolveIcon(c.icon ?? c.resourceIcon ?? c.menu_icon ?? c.menuIcon)"><component :is="resolveIcon(c.icon ?? c.resourceIcon ?? c.menu_icon ?? c.menuIcon)" /></el-icon>
                <el-icon v-else><Document /></el-icon>
                <template #title>
                  <span class="menu-title-wrap">
                    <span class="menu-title-text">{{ menuTitle(c) }}</span>
                    <el-badge
                      v-if="!collapse && isTodoMenu(c) && todoBadge"
                      :value="todoBadge"
                      class="menu-todo-badge"
                    />
                    <el-badge
                      v-else-if="!collapse && isMailInboxMenu(c) && mailBadge"
                      :value="mailBadge"
                      class="menu-todo-badge"
                    />
                    <el-badge
                      v-else-if="!collapse && isImMenu(c) && imBadge"
                      :value="imBadge"
                      class="menu-todo-badge"
                    />
                    <el-badge
                      v-else-if="!collapse && isRegistrationMenu(c) && registrationBadge"
                      :value="registrationBadge"
                      class="menu-todo-badge"
                    />
                    <el-badge
                      v-else-if="!collapse && isMeetingRoomMenu(c) && liveMeetingBadge"
                      :value="liveMeetingBadge"
                      class="menu-todo-badge"
                    />
                  </span>
                </template>
              </el-menu-item>
            </template>
          </el-sub-menu>
          <el-menu-item v-else :index="'/' + String(m.path ?? m.resourceUrl ?? m.menu_url ?? m.menuUrl ?? '').replace(/^\/+/, '')">
            <el-icon v-if="resolveIcon(m.icon ?? m.resourceIcon ?? m.menu_icon ?? m.menuIcon)"><component :is="resolveIcon(m.icon ?? m.resourceIcon ?? m.menu_icon ?? m.menuIcon)" /></el-icon>
            <el-icon v-else><Menu /></el-icon>
            <template #title>
              <span class="menu-title-wrap">
                <span class="menu-title-text">{{ m.name ?? m.resourceName ?? m.menu_name ?? m.menuName ?? '未命名' }}</span>
                <el-badge
                  v-if="!collapse && isTodoMenu(m) && todoBadge"
                  :value="todoBadge"
                  class="menu-todo-badge"
                />
                <el-badge
                  v-else-if="!collapse && isMailInboxMenu(m) && mailBadge"
                  :value="mailBadge"
                  class="menu-todo-badge"
                />
                <el-badge
                  v-else-if="!collapse && isImMenu(m) && imBadge"
                  :value="imBadge"
                  class="menu-todo-badge"
                />
                <el-badge
                  v-else-if="!collapse && isLiveMenu(m) && liveBadge"
                  :value="liveBadge"
                  class="menu-todo-badge"
                />
                <el-badge
                  v-else-if="!collapse && isRegistrationMenu(m) && registrationBadge"
                  :value="registrationBadge"
                  class="menu-todo-badge"
                />
                <el-badge
                  v-else-if="!collapse && isMeetingRoomMenu(m) && liveMeetingBadge"
                  :value="liveMeetingBadge"
                  class="menu-todo-badge"
                />
              </span>
            </template>
          </el-menu-item>
        </template>
      </el-menu>
    </el-scrollbar>
  </div>
</template>

<script setup>
import { computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { useSystemSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import * as ElementPlusIcons from '@element-plus/icons-vue'
import { Folder, Document, Menu } from '@element-plus/icons-vue'

/**
 * 后端 aoa_sys_menu.icon 存的是字符串（如"Folder"/"Document"/"Setting"），
 * Element Plus 图标没有全局注册，直接 `<component :is="字符串">` 会渲染失败，
 * 导致整个 el-menu-item 绑定出错、点击不跳转（看起来像"点击没反应"）。
 * 这里统一用 ElementPlusIcons 全局对象做字符串→实际组件的查表映射。
 */
function resolveIcon(name) {
  if (!name) return null
  if (typeof name !== 'string') return name // 已传入组件对象直接返回
  const camel = name.replace(/[-_]([a-z])/g, (_, c) => c.toUpperCase())
  const firstUp = camel.charAt(0).toUpperCase() + camel.slice(1)
  return ElementPlusIcons[name] || ElementPlusIcons[camel] || ElementPlusIcons[firstUp] || null
}

function menuPath(menu) {
  const path = String(menu.path ?? menu.resourceUrl ?? menu.menu_url ?? menu.menuUrl ?? '').replace(/^\/+/, '')
  return path === 'discuss/new' ? '/discuss/mine' : '/' + path
}

function menuTitle(menu) {
  const path = String(menu.path ?? menu.resourceUrl ?? menu.menu_url ?? menu.menuUrl ?? '').replace(/^\/+/, '')
  return path === 'discuss/new' ? '我的帖子' : (menu.name ?? menu.resourceName ?? menu.menu_name ?? menu.menuName ?? '未命名')
}

const props = defineProps({
  menus: { type: Array, default: () => [] },
  collapse: { type: Boolean, default: false }
})
const route = useRoute()
const systemSettingsStore = useSystemSettingsStore()
const systemName = computed(() => systemSettingsStore.systemName)

// ===== "待我审批" 菜单徽标：与顶栏消息中心共用同一份计数 =====
const userStore = useUserStore()
const notifStore = useNotificationStore()
const todoBadge = computed(() => {
  const n = notifStore.todoCount
  return n > 99 ? '99+' : n
})
function isTodoMenu(menu) {
  const path = String(menu?.path ?? menu?.resourceUrl ?? menu?.menu_url ?? menu?.menuUrl ?? '')
  return path.replace(/^\/+/, '') === 'process/myTodo'
}
function hasTodoChild(menu) {
  return menu?.children?.some(c => isTodoMenu(c))
}

// ===== 收件箱菜单徽标：未读邮件数，与顶栏消息中心共用同一份计数 =====
const mailBadge = computed(() => {
  const n = notifStore.mailUnread
  return n > 99 ? '99+' : n
})
function isMailInboxMenu(menu) {
  const path = String(menu?.path ?? menu?.resourceUrl ?? menu?.menu_url ?? menu?.menuUrl ?? '').replace(/^\/+/, '')
  return path === 'mail' || path === 'mail/inbox' || path === 'mail/index'
}
function hasMailInboxChild(menu) {
  return menu?.children?.some(c => isMailInboxMenu(c))
}

// ===== 即时通讯菜单徽标：未读消息数，与顶栏消息中心共用同一份计数 =====
const imBadge = computed(() => {
  const n = notifStore.imUnread
  return n > 99 ? '99+' : n
})
function isImMenu(menu) {
  const path = String(menu?.path ?? menu?.resourceUrl ?? menu?.menu_url ?? menu?.menuUrl ?? '').replace(/^\/+/, '')
  return path === 'im' || path === 'im/index'
}
function hasImChild(menu) {
  return menu?.children?.some(c => isImMenu(c))
}

// ===== 注册审批菜单徽标：待审核的自注册账号数，与顶栏消息中心共用同一份计数 =====
const registrationBadge = computed(() => {
  const n = notifStore.registrationPending
  return n > 99 ? '99+' : n
})
function isRegistrationMenu(menu) {
  const path = String(menu?.path ?? menu?.resourceUrl ?? menu?.menu_url ?? menu?.menuUrl ?? '').replace(/^\/+/, '')
  return path === 'system/registration' || path === 'registration'
}
function hasRegistrationChild(menu) {
  return menu?.children?.some(c => isRegistrationMenu(c))
}

// ===== 线上参会菜单徽标：受邀但还没看的线上会议数 =====
const liveBadge = computed(() => {
  const n = notifStore.liveInviteUnread
  return n > 99 ? '99+' : n
})
// ===== 会议管理父菜单徽标：我未结束的线上会议数，会议结束由后端实时归零 =====
const liveMeetingBadge = computed(() => {
  const n = notifStore.liveMeetingCount
  return n > 99 ? '99+' : n
})
function isLiveMenu(menu) {
  const path = String(menu?.path ?? menu?.resourceUrl ?? menu?.menu_url ?? menu?.menuUrl ?? '').replace(/^\/+/, '')
  return path === 'system/meeting-live'
}
function isMeetingRoomMenu(menu) {
  const path = String(menu?.path ?? menu?.resourceUrl ?? menu?.menu_url ?? menu?.menuUrl ?? '').replace(/^\/+/, '')
  return path === 'system/meeting-rooms'
}
function hasLiveChild(menu) {
  return menu?.children?.some(c => isLiveMenu(c) || isMeetingRoomMenu(c))
}
onMounted(() => notifStore.refresh(userStore.userInfo?.userId))

// 系统管理目录只承担分组作用，展示时将其子菜单提升为一级入口。
const displayMenus = computed(() => props.menus.flatMap(menu => {
  const path = String(menu.path ?? menu.resourceUrl ?? menu.menu_url ?? menu.menuUrl ?? '').replace(/^\/+/, '')
  return path === 'system' && menu.children?.length ? menu.children : [menu]
}))
</script>

<style scoped lang="scss">
.sidebar-wrap { height: 100%; display: flex; flex-direction: column; }
.logo-box {
  height: var(--oa-header-height);
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #fff;
  background: var(--oa-logo-bg, var(--oa-primary));
  border-bottom: 1px solid var(--oa-border);
  box-shadow: var(--oa-logo-shadow, none);
  text-shadow: 0 1px 3px rgba(80, 60, 120, .25);
  .logo-text { max-width: 160px; overflow: hidden; font-size: 16px; font-weight: 700; letter-spacing: 0; text-overflow: ellipsis; white-space: nowrap; }
}
.menu-scroll { flex: 1; }
:deep(.el-menu) {
  border-right: none;
  padding: 14px 10px;
}
:deep(.el-menu-item), :deep(.el-sub-menu__title) {
  height: 46px;
  line-height: 46px;
  margin: 3px 0;
  border-radius: 7px;
  font-size: 15px;
  color: var(--oa-sidebar-text) !important;
}
:deep(.el-menu-item:hover),
:deep(.el-sub-menu__title:hover) {
  background: var(--oa-hover) !important;
  color: var(--oa-primary) !important;
}
:deep(.el-menu-item.is-active) {
  background: var(--oa-primary-soft) !important;
  color: var(--oa-primary) !important;
  font-weight: 600;
}

// 菜单标题包装：给徽标提供相对定位宿主，使其出现在文字右上角
.menu-title-wrap {
  position: relative;
  display: inline-flex;
  align-items: center;
  vertical-align: middle;
}
.menu-title-text {
  display: inline-block;
}

// 待我审批菜单徽标：显示在文字右上角
.menu-todo-badge {
  margin-left: 6px;
  :deep(.el-badge__content) {
    position: absolute;
    top: -8px;
    right: -10px;
    transform: translate(50%, -50%);
  }
}
:deep(.el-sub-menu .el-menu-item) { min-width: 0; }

// 父菜单（流程中心）徽标：同样显示在文字右上角，避免与折叠箭头重叠
.parent-menu {
  :deep(.el-sub-menu__title) { position: relative; }
}
.parent-todo-badge {
  margin-left: 6px;
  :deep(.el-badge__content) {
    position: absolute;
    top: -8px;
    right: -10px;
    transform: translate(50%, -50%);
  }
}
</style>
