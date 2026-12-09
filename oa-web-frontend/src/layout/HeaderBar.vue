<template>
  <div class="header-bar">
    <!-- 左：折叠按钮 -->
    <div class="left">
      <el-icon class="toggle-btn" :size="30" @click="$emit('toggle')">
        <Fold v-if="!collapse" /><Expand v-else />
      </el-icon>
      <!-- 面包屑 (简化) -->
      <el-breadcrumb separator="/">
        <el-breadcrumb-item :to="{ path: homePath }">{{ homeTitle }}</el-breadcrumb-item>
        <el-breadcrumb-item v-if="route.meta?.title && route.path !== homePath">
          {{ route.meta.title }}
        </el-breadcrumb-item>
      </el-breadcrumb>

    </div>

    <!-- 中：全站搜索 -->
    <div class="center">
      <el-popover
        v-if="userStore.hasPermission('ai:chat')"
        v-model:visible="searchVisible"
        placement="bottom"
        :width="460"
        trigger="click"
        popper-class="global-search-popover"
      >
        <template #reference>
          <el-input
            v-model="searchKeyword"
            class="global-search"
            placeholder="搜索流程、任务、公告、知识库…"
            clearable
            :prefix-icon="Search"
            @keyup.enter="runSearch"
            @clear="resetSearch"
          />
        </template>
        <div class="gs-panel" v-loading="searchLoading">
          <template v-if="!searchSearched">
            <p class="gs-tip">输入关键词后回车，可搜索流程、任务、公告、会议、文件、笔记与知识库</p>
          </template>
          <template v-else>
            <div class="gs-summary">
              <span>「{{ searchLastKeyword }}」命中 {{ searchTotal }} 条</span>
              <button v-if="searchModuleTabs.length > 1" class="gs-filter" type="button" @click="cycleModule">
                模块：{{ searchActiveModule === 'ALL' ? '全部' : searchActiveModule }} ▾
              </button>
            </div>
            <div v-for="item in searchVisibleResults" :key="item.module + item.refId" class="gs-item" @click="jumpSearch(item)">
              <span class="gs-module">{{ item.moduleName }}</span>
              <div class="gs-item-body">
                <b>{{ item.title }}</b>
                <span v-if="item.snippet" class="gs-snippet">{{ item.snippet }}</span>
              </div>
            </div>
            <p v-if="!searchVisibleResults.length && !searchLoading" class="gs-tip">没有找到相关内容，换个关键词试试</p>
          </template>
        </div>
      </el-popover>
    </div>

    <!-- 右：大屏入口 & 通知 & 用户 -->
    <div class="right">
      <el-tooltip content="数据大屏" placement="bottom" :show-after="300">
        <el-icon class="screen-entry" :size="18" @click="openScreen"><DataAnalysis /></el-icon>
      </el-tooltip>
      <el-popover
        v-model:visible="panelVisible"
        placement="bottom-end"
        :width="380"
        trigger="click"
        @show="onPanelShow"
      >
        <template #reference>
          <el-badge
            :value="badgeText"
            :hidden="!notifTotal"
            :max="99"
            class="mr-16 notif-badge"
          >
            <el-icon :size="18" style="cursor:pointer"><Bell /></el-icon>
          </el-badge>
        </template>
        <NotificationPanel ref="panelRef" @close="panelVisible = false" @refresh="loadCounts" />
      </el-popover>
      <el-dropdown trigger="click" @command="onCommand">
        <div class="user-info">
          <el-avatar :size="32" :src="avatar">
            <el-icon><User /></el-icon>
          </el-avatar>
          <span class="name">{{ user.userRealname || user.userName || '未登录' }}</span>
          <el-icon><CaretBottom /></el-icon>
        </div>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="profile">
              <el-icon><User /></el-icon> 个人中心
            </el-dropdown-item>
            <el-dropdown-item command="password">
              <el-icon><Lock /></el-icon> 修改密码
            </el-dropdown-item>
            <el-dropdown-item command="settings">
              <el-icon><Setting /></el-icon> 系统设置
            </el-dropdown-item>
            <el-dropdown-item divided command="logout">
              <el-icon><SwitchButton /></el-icon> 退出登录
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </div>
  </div>

  <!-- 修改密码对话框 -->
  <el-dialog v-model="pwdVisible" title="修改密码" width="420px">
    <el-form :model="pwdForm" label-width="80px" ref="pwdFormRef" :rules="pwdRules">
      <el-form-item label="原密码" prop="old">
        <el-input v-model="pwdForm.old" type="password" show-password placeholder="请输入原密码" />
      </el-form-item>
      <el-form-item label="新密码" prop="pwd">
        <el-input v-model="pwdForm.pwd" type="password" show-password placeholder="至少6位" />
      </el-form-item>
      <el-form-item label="确认密码" prop="pwd2">
        <el-input v-model="pwdForm.pwd2" type="password" show-password placeholder="再次输入新密码" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="pwdVisible = false">取消</el-button>
      <el-button type="primary" :loading="pwdLoading" @click="submitPwd">确定</el-button>
    </template>
  </el-dialog>

  <ThemeSettings v-model="settingsVisible" />
</template>

<script setup>
import { computed, reactive, ref, onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import { changePwdApi } from '@/api/system'
import { aiGlobalSearchApi } from '@/api/ai'
import NotificationPanel from './NotificationPanel.vue'
import ThemeSettings from './ThemeSettings.vue'

const props = defineProps({
  collapse: Boolean,
  user: Object,
  tags: Array
})
const emit = defineEmits(['toggle', 'remove-tag', 'clear-other', 'clear-all', 'logout'])

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const notifStore = useNotificationStore()

const avatar = computed(() => props.user?.userImage || '')
const homePath = computed(() => userStore.isSystemAdmin ? '/system/home' : '/dashboard')
const homeTitle = computed(() => userStore.isSystemAdmin ? '平台工作台' : '首页')

// ===== 消息中心徽标：通知未读 + 邮件未读 + 待我审批 =====
const notifTotal = computed(() => notifStore.total)
const badgeText = computed(() => notifTotal.value > 99 ? '99+' : notifTotal.value)

const panelVisible = ref(false)
const panelRef = ref()

const loadCounts = () => notifStore.refresh(userStore.userInfo?.userId)

// 10s 轮询 + 页面重新可见 + 路由切换时刷新，保证审批/邮件处理后徽标及时减少
let pollTimer = null
onMounted(() => {
  loadCounts()
  pollTimer = setInterval(loadCounts, 10000)
  document.addEventListener('visibilitychange', onVisibilityChange)
})
onUnmounted(() => {
  if (pollTimer) clearInterval(pollTimer)
  document.removeEventListener('visibilitychange', onVisibilityChange)
})
watch(() => route.path, () => loadCounts())

function onVisibilityChange() {
  if (!document.hidden) loadCounts()
}

// 面板打开时刷新当前 Tab 列表和计数
const onPanelShow = () => panelRef.value?.reload()

// 修改密码
const pwdVisible = ref(false)
const settingsVisible = ref(false)
const pwdLoading = ref(false)
const pwdForm = reactive({ old: '', pwd: '', pwd2: '' })
const pwdFormRef = ref()
const pwdRules = {
  old: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  pwd: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, message: '至少6位', trigger: 'blur' }
  ],
  pwd2: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (_, v, cb) => v === pwdForm.pwd ? cb() : cb(new Error('两次输入不一致')),
      trigger: 'blur'
    }
  ]
}

// ===== 全站搜索：沿用原 /ai/search 的接口与结果结构，只是收进顶栏 =====
const SEARCH_ROUTES = {
  process: '/process/myTodo',
  task: '/task/received',
  notice: '/notice/list',
  knowledge: '/ai/knowledge',
  file: '/file/list',
  note: '/ai/knowledge'
}
const searchVisible = ref(false)
const searchKeyword = ref('')
const searchLastKeyword = ref('')
const searchLoading = ref(false)
const searchSearched = ref(false)
const searchTotal = ref(0)
const searchResults = ref([])
const searchByModule = ref({})
const searchActiveModule = ref('ALL')

const searchModuleTabs = computed(() => {
  const entries = Object.entries(searchByModule.value || {})
  return [{ module: 'ALL', label: '全部', count: entries.length }, ...entries.map(([label, count]) => ({ module: label, label, count }))]
})
const searchVisibleResults = computed(() => searchActiveModule.value === 'ALL'
  ? searchResults.value
  : searchResults.value.filter(item => item.moduleName === searchActiveModule.value))

async function runSearch() {
  const word = searchKeyword.value.trim()
  if (!word) { ElMessage.warning('请输入关键词'); return }
  searchLoading.value = true
  try {
    const data = await aiGlobalSearchApi(word, 20)
    searchLastKeyword.value = word
    searchTotal.value = data?.total || 0
    searchResults.value = data?.items || []
    searchByModule.value = data?.byModule || {}
    searchActiveModule.value = 'ALL'
    searchSearched.value = true
  } catch (error) {
    ElMessage.error(error?.message || '搜索失败，请稍后重试')
  } finally {
    searchLoading.value = false
  }
}

function resetSearch() {
  searchSearched.value = false
  searchResults.value = []
  searchByModule.value = {}
  searchTotal.value = 0
  searchActiveModule.value = 'ALL'
}

function cycleModule() {
  const tabs = ['ALL', ...Object.keys(searchByModule.value || {})]
  const index = tabs.indexOf(searchActiveModule.value)
  searchActiveModule.value = tabs[(index + 1) % tabs.length]
}

function jumpSearch(item) {
  const path = SEARCH_ROUTES[item.module]
  if (!path) return
  searchVisible.value = false
  // 带上命中的真实编号，业务页据此高亮/定位到那条记录，而不是只到列表页
  const refId = item.refId || item.taskId || item.processId || item.docId || item.contentId || item.meetingId || item.fileId
  router.push(refId ? { path, query: { focus: String(refId) } } : path).catch(() => {})
}

// 数据大屏：独立的全屏路由（不套 Layout），从顶栏直达
const openScreen = () => router.push('/screen')

const onCommand = (cmd) => {
  if (cmd === 'profile') router.push('/system/user')
  else if (cmd === 'password') { pwdVisible.value = true; pwdForm.old = pwdForm.pwd = pwdForm.pwd2 = '' }
  else if (cmd === 'settings') settingsVisible.value = true
  else if (cmd === 'logout') emit('logout')
}

const submitPwd = async () => {
  await pwdFormRef.value?.validate()
  pwdLoading.value = true
  try {
    await changePwdApi(userStore.userInfo.userId, pwdForm.old, pwdForm.pwd)
    ElMessage.success('密码修改成功，请重新登录')
    pwdVisible.value = false
    userStore.logout()
    router.push('/login')
  } finally {
    pwdLoading.value = false
  }
}
</script>

<style scoped lang="scss">
.header-bar {
  width: 100%;
  padding: 0 22px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  .left { display: flex; align-items: center; gap: 18px; }
  .toggle-btn { cursor: pointer; padding: 9px; border-radius: 9px; color: #52627d;
    &:hover { background: var(--oa-hover); color: var(--oa-primary); } }
  .screen-entry { margin-right: 16px; cursor: pointer; color: var(--oa-muted); transition: color .2s ease;
    &:hover { color: var(--oa-primary); } }
  .center { flex: 1; min-width: 0; display: flex; justify-content: center; }
  .right { display: flex; align-items: center; }
  .mr-16 { margin-right: 16px; }
  .user-info { display: flex; align-items: center; gap: 7px; cursor: pointer; padding: 5px 8px; border-radius: 7px;
    &:hover { background: var(--oa-hover); }
    .name { max-width: 120px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 14px; }
  }
}
.global-search {
  width: 340px;
  max-width: 100%;
  :deep(.el-input__wrapper) {
    background: #fff;
    border-radius: 999px;
    box-shadow: none !important;
    padding-left: 6px;
  }
}
.gs-panel {
  max-height: 420px;
  overflow-y: auto;
  min-height: 80px;
}
.gs-tip { margin: 0; padding: 16px 8px; color: #909399; font-size: 13px; line-height: 1.6; }
.gs-summary {
  display: flex; align-items: center; justify-content: space-between; gap: 8px;
  padding: 4px 4px 10px; border-bottom: 1px solid var(--oa-border, #eef2f8);
  font-size: 12px; color: #606266;
}
.gs-filter { border: 0; background: transparent; color: var(--oa-primary, #409eff); font: inherit; font-size: 12px; cursor: pointer; }
.gs-item {
  display: flex; align-items: flex-start; gap: 8px;
  padding: 10px 4px; border-bottom: 1px solid var(--oa-border, #eef2f8); cursor: pointer;
  &:last-child { border-bottom: 0; }
  &:hover { background: var(--oa-hover, #f3f7ff); }
}
.gs-module {
  flex: 0 0 auto; padding: 1px 7px; border-radius: 4px;
  background: var(--oa-primary-soft, #eaf2ff); color: var(--oa-primary, #409eff); font-size: 11px;
}
.gs-item-body { min-width: 0; display: grid; gap: 3px;
  b { font-size: 13px; color: #303133; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-weight: 600; }
}
.gs-snippet { font-size: 12px; color: #909399; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
</style>
