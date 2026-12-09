<template>
  <div class="im-page">
    <!-- 左侧会话列表 -->
    <div class="im-sidebar">
      <div class="sidebar-header">
        <div class="sidebar-title">
          <span class="title-text">聊天</span>
          <el-tag v-if="wsConnected" type="success" size="small" effect="light">在线</el-tag>
          <el-tag v-else type="info" size="small" effect="light">离线</el-tag>
        </div>
        <div class="sidebar-summary">{{ summaryText }}</div>
      </div>

      <div class="sidebar-search">
        <el-input v-model="searchKey" placeholder="搜索会话" :prefix-icon="Search" clearable />
      </div>

      <div class="sidebar-actions">
        <el-button type="primary" :icon="User" @click="openPrivateDialog">发起单聊</el-button>
        <el-button :icon="Plus" @click="openGroupDialog">创建群聊</el-button>
      </div>

      <div class="conversation-list" v-loading="loadingConversations">
        <div
          v-for="item in filteredConversations"
          :key="item.conversationId"
          :class="['conversation-item', { active: currentConversation?.conversationId === item.conversationId }]"
          @click="selectConversation(item)"
        >
          <div class="conversation-avatar-wrap">
            <el-avatar :size="46" :src="item.avatar || defaultAvatar" class="conversation-avatar">
              {{ (item.name || '?').charAt(0) }}
            </el-avatar>
            <span
              v-if="item.type === 1 && item.targetUserId"
              :class="['online-dot', { online: isUserOnline(item.targetUserId) }]"
            />
          </div>
          <div class="conversation-body">
            <div class="conversation-row">
              <span class="conversation-name">{{ item.name }}</span>
              <span class="conversation-time">{{ formatTime(item.lastMessageTime) }}</span>
            </div>
            <div class="conversation-row">
              <span class="conversation-preview">{{ previewText(item) }}</span>
              <div class="conversation-badges">
                <el-tag v-if="item.type === 2" size="small" class="group-tag">群聊</el-tag>
                <el-badge v-if="item.unreadCount > 0" :value="item.unreadCount" />
              </div>
            </div>
          </div>
        </div>
        <el-empty v-if="!filteredConversations.length" description="暂无会话" />
      </div>
    </div>

    <!-- 右侧聊天区 -->
    <div class="im-main">
      <div v-if="!currentConversation" class="empty-chat">
        <el-empty description="选择一个会话开始聊天" />
      </div>

      <template v-else>
        <div class="chat-header">
          <div class="chat-header-left">
            <el-avatar :size="36" :src="currentAvatar" class="chat-header-avatar">
              {{ (currentConversation.name || '?').charAt(0) }}
            </el-avatar>
            <div class="chat-header-info">
              <div class="chat-header-name">{{ currentConversation.name }}</div>
              <div class="chat-header-sub">{{ currentSubText }}</div>
            </div>
          </div>
          <div class="chat-header-actions">
            <el-tooltip content="查看群成员" placement="bottom" v-if="currentConversation.type === 2">
              <el-button text :icon="UserFilled" circle @click="openMembersDialog" />
            </el-tooltip>
            <el-tooltip :content="currentConversation.isPinned ? '取消置顶' : '置顶会话'" placement="bottom">
              <el-button text :icon="currentConversation.isPinned ? Top : Upload" circle @click="togglePin" />
            </el-tooltip>
            <el-tooltip :content="currentConversation.isNotificationEnabled ? '关闭提醒' : '恢复提醒'" placement="bottom">
              <el-button text :icon="currentConversation.isNotificationEnabled ? Bell : BellFilled" circle @click="toggleNotify" />
            </el-tooltip>
            <el-tag :type="wsConnected ? 'success' : 'danger'" size="small" effect="light" class="ws-status-tag">
              {{ wsConnected ? '消息实时同步中' : '连接中断' }}
            </el-tag>
          </div>
        </div>

        <div class="chat-body" ref="chatBodyRef" v-loading="loadingMessages">
          <div
            v-for="msg in messageList"
            :key="msg.messageId"
            :class="['message-item', msg.self ? 'message-self' : 'message-other']"
          >
            <template v-if="!msg.self">
              <el-avatar :size="36" :src="msg.senderAvatar || defaultAvatar" class="message-avatar">
                {{ (msg.senderName || '?').charAt(0) }}
              </el-avatar>
              <div class="message-content-wrap">
                <div class="message-sender">{{ msg.senderName }}</div>
                <div class="message-bubble">
                  <div v-if="msg.messageType === 1" class="message-text">{{ msg.content }}</div>
                  <div v-else-if="msg.messageType === 2" class="message-image">
                    <el-image :src="fileUrl(msg.content)" fit="cover" :preview-src-list="[fileUrl(msg.content)]" />
                  </div>
                  <div v-else class="message-file">
                    <a :href="fileUrl(msg.content)" target="_blank" download>
                      <el-icon><Document /></el-icon>
                      <span>{{ msg.fileName }}</span>
                    </a>
                  </div>
                </div>
                <div class="message-time">{{ formatTime(msg.sendTime) }}</div>
              </div>
            </template>
            <template v-else>
              <div class="message-content-wrap">
                <div class="message-bubble self">
                  <div v-if="msg.messageType === 1" class="message-text">{{ msg.content }}</div>
                  <div v-else-if="msg.messageType === 2" class="message-image">
                    <el-image :src="fileUrl(msg.content)" fit="cover" :preview-src-list="[fileUrl(msg.content)]" />
                  </div>
                  <div v-else class="message-file">
                    <a :href="fileUrl(msg.content)" target="_blank" download>
                      <el-icon><Document /></el-icon>
                      <span>{{ msg.fileName }}</span>
                    </a>
                  </div>
                </div>
                <div class="message-time self">{{ formatTime(msg.sendTime) }}</div>
              </div>
              <el-avatar :size="36" :src="userStore.userInfo?.userImg || defaultAvatar" class="message-avatar">
                {{ (userStore.userInfo?.userRealname || '?').charAt(0) }}
              </el-avatar>
            </template>
          </div>
        </div>

        <div class="chat-footer">
          <div class="input-tip">Enter 发送，Shift + Enter 换行，支持粘贴图片和上传文件</div>
          <div class="input-box-wrap">
            <el-input
              v-model="inputText"
  type="textarea"
              :rows="2"
              resize="none"
              placeholder="输入消息，支持粘贴图片发送..."
              @keydown="handleKeydown"
              @paste="handlePaste"
            />
          </div>
          <div class="input-actions">
            <div class="action-left">
              <el-tooltip content="发送图片" placement="top">
                <el-button text :icon="Picture" circle @click="chooseImage" />
              </el-tooltip>
              <input ref="imageInputRef" type="file" accept="image/*" style="display: none" @change="handleImageChange" />
              <el-tooltip content="发送文件" placement="top">
                <el-button text :icon="Paperclip" circle @click="chooseFile" />
              </el-tooltip>
              <input ref="fileInputRef" type="file" style="display: none" @change="handleFileChange" />
              <el-tag :type="wsConnected ? 'success' : 'danger'" size="small" effect="plain" class="connect-tag">
                {{ wsConnected ? '连接正常' : '连接中断' }}
              </el-tag>
            </div>
            <el-button type="primary" :disabled="!inputText.trim()" @click="sendTextMessage">发送</el-button>
          </div>
        </div>
      </template>
    </div>

    <!-- 选人弹窗：单聊/群聊通用 -->
    <el-dialog
      v-model="selectorVisible"
      :title="selectorTitle"
      width="820px"
      destroy-on-close
      class="contact-selector-dialog"
      :close-on-click-modal="false"
    >
      <div class="selector-body">
        <!-- 左侧：组织架构 -->
        <div class="selector-side selector-tree-wrap">
          <div class="selector-side-title">组织架构</div>
          <div class="selector-side-subtitle">按部门筛选同事</div>
          <el-input
            v-model="deptFilterText"
            placeholder="搜索部门"
            :prefix-icon="Search"
            size="small"
            clearable
            class="selector-search"
          />
          <el-tree
            ref="deptTreeRef"
            :data="deptTreeData"
            node-key="deptId"
            :props="{ label: 'deptName', children: 'children' }"
            :filter-node-method="filterDeptNode"
            :default-expanded-keys="[0]"
            highlight-current
            @node-click="handleDeptClick"
          />
        </div>

        <!-- 中间：选择聊天对象 -->
        <div class="selector-main">
          <div class="selector-main-header">
            <div>
              <div class="selector-side-title">选择聊天对象</div>
              <div class="selector-side-subtitle">{{ selectorSubtitle }}</div>
            </div>
            <div class="selector-total">共 {{ filteredCandidates.length }} 位</div>
          </div>
          <el-input
            v-model="candidateSearch"
            placeholder="搜索姓名 / 账号 / 手机号"
            :prefix-icon="Search"
            size="small"
            clearable
            class="selector-search"
          />
          <div class="candidate-grid">
            <div
              v-for="c in filteredCandidates"
              :key="c.userId"
              :class="['candidate-card', { selected: isSelected(c) }]"
              @click="toggleSelect(c)"
            >
              <div class="candidate-check">
                <el-radio v-if="selectorMode === 'private'" :model-value="selectedUserId" :label="c.userId">
                  {{ '' }}
                </el-radio>
                <el-checkbox v-else :model-value="isSelected(c)" size="large" />
              </div>
              <el-avatar :size="44" :src="c.avatar || defaultAvatar" class="candidate-avatar">
                {{ (c.realName || c.userName || '?').charAt(0) }}
              </el-avatar>
              <div class="candidate-info">
                <div class="candidate-name">{{ c.realName || c.userName }}</div>
                <div class="candidate-meta">
                  <span class="candidate-account">{{ c.userName }}</span>
                  <span v-if="c.userTel || c.userMobile" class="candidate-phone">{{ c.userTel || c.userMobile }}</span>
                </div>
                <div class="candidate-dept">{{ c.deptName || '未分配部门' }}</div>
              </div>
            </div>
          </div>
        </div>

        <!-- 右侧：已选成员 -->
        <div class="selector-side selector-selected-wrap">
          <div class="selector-side-title">
            已选成员 <span class="selected-count">{{ selectedList.length }}</span>
          </div>
          <div class="selector-side-subtitle">{{ selectedEmptyText }}</div>
          <div class="selected-list">
            <div v-for="s in selectedList" :key="s.userId" class="selected-item">
              <el-avatar :size="28" :src="s.avatar || defaultAvatar" class="selected-avatar">
                {{ (s.realName || s.userName || '?').charAt(0) }}
              </el-avatar>
              <span class="selected-name">{{ s.realName || s.userName }}</span>
              <el-icon class="selected-remove" @click.stop="removeSelected(s)"><Close /></el-icon>
            </div>
          </div>
        </div>
      </div>

      <div v-if="selectorMode === 'group'" class="group-name-row">
        <span class="group-name-label">群名称</span>
        <el-input v-model="groupForm.name" placeholder="请输入群名称" clearable />
      </div>

      <template #footer>
        <el-button @click="selectorVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!canConfirm" @click="confirmSelector">
          {{ selectorMode === 'private' ? '发起会话' : '创建群聊' }}
        </el-button>
      </template>
    </el-dialog>

    <!-- 群成员弹窗 -->
    <el-dialog v-model="membersDialogVisible" title="群成员" width="360px">
      <div class="member-list">
        <div v-for="m in memberList" :key="m.memberId" class="member-item">
          <el-avatar :size="32" :src="m.avatar || defaultAvatar">{{ (m.realName || m.userName || '?').charAt(0) }}</el-avatar>
          <span class="member-name">{{ m.realName || m.userName }}</span>
          <el-tag v-if="m.role === 1" size="small" type="warning">群主</el-tag>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick, watch } from 'vue'
import { useUserStore } from '@/stores/user'
import { useImStore } from '@/stores/im'
import { useNotificationStore } from '@/stores/notification'
import {
  imConversationsApi, imCreatePrivateApi, imCreateGroupApi, imMessagesApi,
  imSendMessageApi, imMarkReadApi, imMembersApi, imUpdateSettingApi,
  imContactsApi, imUploadApi, imDeptsApi, imOnlineApi
} from '@/api/im'
import {
  Search, User, Plus, UserFilled, Top, Upload, Bell, BellFilled,
  Picture, Paperclip, Document, Close
} from '@element-plus/icons-vue'
import dayjs from 'dayjs'

const userStore = useUserStore()
const defaultAvatar = ''

// 会话列表
const conversations = ref([])
const loadingConversations = ref(false)
const searchKey = ref('')

const filteredConversations = computed(() => {
  if (!searchKey.value.trim()) return conversations.value
  const key = searchKey.value.trim().toLowerCase()
  return conversations.value.filter(c => (c.name || '').toLowerCase().includes(key))
})

// 当前会话
const currentConversation = ref(null)
const currentAvatar = computed(() => currentConversation.value?.avatar || '')
const onlineStatusMap = ref(new Map())
const groupMemberCount = ref(0)
const currentSubText = computed(() => {
  if (!currentConversation.value) return ''
  if (currentConversation.value.type === 2) {
    const count = groupMemberCount.value
    return count > 0 ? `群聊 · ${count}人` : '群聊'
  }
  const targetId = currentConversation.value.targetUserId
  if (targetId && onlineStatusMap.value.has(targetId)) {
    return onlineStatusMap.value.get(targetId) ? '在线' : '离线'
  }
  return ''
})

function isUserOnline(userId) {
  return userId ? onlineStatusMap.value.get(userId) === true : false
}

// 消息
const messageList = ref([])
const loadingMessages = ref(false)
const chatBodyRef = ref(null)
const inputText = ref('')

// WebSocket：复用 App 建立的全局长连接，本页只订阅推送，不再单独建链
const imStore = useImStore()
const notifStore = useNotificationStore()
const wsConnected = computed(() => imStore.connected)
let unsubscribeWs = null

// 联系人
const contacts = ref([])

// 弹窗
const membersDialogVisible = ref(false)
const memberList = ref([])
const summaryText = ref('0 个会话，0 条未读')

// 组织架构选人弹窗
const selectorVisible = ref(false)
const selectorMode = ref('private') // 'private' | 'group'
const selectorTitle = computed(() => selectorMode.value === 'private' ? '发起单聊' : '创建群聊')
const selectorSubtitle = computed(() => selectorMode.value === 'private'
  ? '单选一个成员发起会话'
  : '至少选择两个成员创建群聊')
const selectedEmptyText = computed(() => selectorMode.value === 'private'
  ? '暂未选择成员'
  : '暂未选择成员')
const depts = ref([])
const deptTreeRef = ref(null)
const deptFilterText = ref('')
const currentDeptId = ref(null)
const candidateSearch = ref('')
const selectedMap = ref(new Map())
const selectedList = computed(() => Array.from(selectedMap.value.values()))
const selectedUserId = computed(() => {
  if (selectorMode.value === 'private' && selectedList.value.length) {
    return selectedList.value[0].userId
  }
  return null
})
const groupForm = ref({ name: '', userIds: [] })

const deptTreeData = computed(() => buildDeptTree(depts.value))

const filteredCandidates = computed(() => {
  let list = contacts.value || []
  if (currentDeptId.value) {
    list = list.filter(c => c.deptId === currentDeptId.value || isDeptDescendant(c.deptId, currentDeptId.value))
  }
  if (candidateSearch.value.trim()) {
    const key = candidateSearch.value.trim().toLowerCase()
    list = list.filter(c =>
      (c.realName || c.userName || '').toLowerCase().includes(key) ||
      (c.userName || '').toLowerCase().includes(key) ||
      (c.userTel || c.userMobile || '').includes(key)
    )
  }
  return list
})

const canConfirm = computed(() => {
  if (selectorMode.value === 'private') return selectedList.value.length === 1
  return groupForm.value.name.trim() && selectedList.value.length >= 2
})

const imageInputRef = ref(null)
const fileInputRef = ref(null)

onMounted(() => {
  loadContacts()
  loadConversations()
  // 确保全局连接已建立（正常情况下 App 登录时已连上，这里兜底）
  const userId = userStore.userInfo?.userId
  if (userId) imStore.connect(userId)
  unsubscribeWs = imStore.subscribe(handleWsPayload)
})

onUnmounted(() => {
  if (unsubscribeWs) {
    unsubscribeWs()
    unsubscribeWs = null
  }
})

/** 全局连接推送过来的新消息 */
function handleWsPayload(payload) {
  handleIncomingMessage(payload.data, payload.conversationId)
}

function handleIncomingMessage(data, conversationId) {
  // 如果当前正在该会话，追加消息
  if (currentConversation.value && currentConversation.value.conversationId === conversationId) {
    const exists = messageList.value.some(m => m.messageId === data.messageId)
    if (!exists) {
      messageList.value.push(data)
      scrollToBottom()
      imMarkReadApi(conversationId)
    }
  }
  // 刷新会话列表
  updateConversationPreview(conversationId, data)
}

function updateConversationPreview(conversationId, data) {
  const idx = conversations.value.findIndex(c => c.conversationId === conversationId)
  if (idx >= 0) {
    const c = conversations.value[idx]
    c.lastMessageId = data.messageId
    c.lastMessageContent = previewTextFromData(data)
    c.lastMessageTime = data.sendTime
    if (!currentConversation.value || currentConversation.value.conversationId !== conversationId) {
      c.unreadCount = (c.unreadCount || 0) + 1
    }
    // 置顶排序
    conversations.value.sort((a, b) => (b.isPinned || 0) - (a.isPinned || 0) || new Date(b.lastMessageTime || 0) - new Date(a.lastMessageTime || 0))
    updateSummary()
  } else {
    loadConversations()
  }
}

function previewTextFromData(data) {
  if (data.messageType === 2) return '[图片]'
  if (data.messageType === 3) return '[文件] ' + (data.fileName || '')
  return data.content || ''
}

function previewText(item) {
  if (!item.lastMessageContent) return '暂无消息'
  return item.lastMessageContent
}

async function loadConversations() {
  loadingConversations.value = true
  try {
    const res = await imConversationsApi()
    conversations.value = res || []
    updateSummary()
    refreshAllOnlineStatus()
  } finally {
    loadingConversations.value = false
  }
}

async function refreshAllOnlineStatus() {
  const targetIds = conversations.value
    .filter(c => c.type === 1 && c.targetUserId)
    .map(c => c.targetUserId)
  await Promise.all(targetIds.map(id => checkOnline(id)))
}

async function checkOnline(userId) {
  if (!userId) return
  try {
    const online = await imOnlineApi(userId)
    onlineStatusMap.value.set(userId, online)
  } catch (_) {}
}

function updateSummary() {
  const total = conversations.value.reduce((sum, c) => sum + (c.unreadCount || 0), 0)
  summaryText.value = `${conversations.value.length} 个会话，${total} 条未读`
  // 与导航徽标保持一致（后端 totalUnread 同样是各会话未读之和）
  notifStore.imUnread = total
}

async function selectConversation(item) {
  currentConversation.value = item
  groupMemberCount.value = 0
  loadingMessages.value = true
  try {
    const page = await imMessagesApi(item.conversationId, { current: 1, size: 50 })
    messageList.value = (page.records || []).sort((a, b) => new Date(a.sendTime) - new Date(b.sendTime))
    await nextTick(scrollToBottom)
    if (item.unreadCount > 0) {
      const readCount = item.unreadCount
      await imMarkReadApi(item.conversationId)
      item.unreadCount = 0
      // 已读后立刻减掉导航徽标，不用等 30s 轮询
      imStore.decreaseUnread(readCount)
      updateSummary()
    }
    await refreshConversationStatus()
  } finally {
    loadingMessages.value = false
  }
}

async function refreshConversationStatus() {
  if (!currentConversation.value) return
  if (currentConversation.value.type === 2) {
    await loadGroupMemberCount(currentConversation.value.conversationId)
  } else if (currentConversation.value.targetUserId) {
    await checkOnline(currentConversation.value.targetUserId)
  }
}

async function loadGroupMemberCount(conversationId) {
  if (!conversationId) return
  try {
    const members = await imMembersApi(conversationId)
    groupMemberCount.value = members?.length || 0
  } catch (_) {}
}

async function loadContacts() {
  try {
    contacts.value = await imContactsApi() || []
  } catch (_) {}
}

function handleKeydown(e) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    sendTextMessage()
  }
}

async function sendTextMessage() {
  const text = inputText.value.trim()
  if (!text || !currentConversation.value) return
  await sendMessage({ messageType: 1, content: text })
  inputText.value = ''
}

async function sendMessage({ messageType, content, fileName, fileSize }) {
  if (!currentConversation.value) return
  const req = {
    conversationId: currentConversation.value.conversationId,
    messageType,
    content,
    fileName,
    fileSize
  }
  try {
    await imSendMessageApi(req)
  } catch (_) {}
}

async function handlePaste(e) {
  const items = e.clipboardData?.items
  if (!items) return
  for (const item of items) {
    if (item.type.startsWith('image/')) {
      const file = item.getAsFile()
      if (file) await uploadFile(file, 2)
    }
  }
}

function chooseImage() { imageInputRef.value?.click() }
function chooseFile() { fileInputRef.value?.click() }

async function handleImageChange(e) {
  const file = e.target.files[0]
  if (file) await uploadFile(file, 2)
  e.target.value = ''
}

async function handleFileChange(e) {
  const file = e.target.files[0]
  if (file) await uploadFile(file, 3)
  e.target.value = ''
}

async function uploadFile(file, messageType) {
  const form = new FormData()
  form.append('file', file)
  try {
    const res = await imUploadApi(form)
    await sendMessage({
      messageType,
      content: res.url,
      fileName: res.fileName,
      fileSize: res.fileSize
    })
  } catch (_) {}
}

function scrollToBottom() {
  const el = chatBodyRef.value
  if (el) el.scrollTop = el.scrollHeight
}

function buildDeptTree(list) {
  if (!list || !list.length) return []
  const map = new Map()
  list.forEach(d => {
    map.set(d.deptId, { ...d, children: [] })
  })
  const roots = []
  map.forEach(d => {
    if (!d.parentId || Number(d.parentId) === 0) {
      roots.push(d)
    } else {
      const parent = map.get(Number(d.parentId))
      if (parent) parent.children.push(d)
      else roots.push(d)
    }
  })
  return [{ deptId: 0, deptName: '全部部门', children: roots }]
}

function isDeptDescendant(childDeptId, ancestorDeptId) {
  if (!childDeptId || !ancestorDeptId) return false
  const map = new Map(depts.value.map(d => [d.deptId, d]))
  let cur = map.get(childDeptId)
  while (cur && cur.parentId) {
    if (Number(cur.parentId) === Number(ancestorDeptId)) return true
    cur = map.get(Number(cur.parentId))
  }
  return false
}

function filterDeptNode(value, data) {
  if (!value) return true
  return (data.deptName || '').toLowerCase().includes(value.toLowerCase())
}

watch(deptFilterText, (val) => {
  deptTreeRef.value?.filter(val)
})

function handleDeptClick(data) {
  currentDeptId.value = (data.deptId === 0 || data.deptId == null) ? null : data.deptId
}

function isSelected(c) {
  return selectedMap.value.has(c.userId)
}

function toggleSelect(c) {
  if (selectorMode.value === 'private') {
    selectedMap.value = new Map([[c.userId, c]])
  } else {
    const next = new Map(selectedMap.value)
    if (next.has(c.userId)) next.delete(c.userId)
    else next.set(c.userId, c)
    selectedMap.value = next
  }
}

function removeSelected(s) {
  const next = new Map(selectedMap.value)
  next.delete(s.userId)
  selectedMap.value = next
}

async function openPrivateDialog() {
  await prepareSelector('private')
}

async function openGroupDialog() {
  await prepareSelector('group')
}

async function prepareSelector(mode) {
  selectorMode.value = mode
  selectedMap.value = new Map()
  groupForm.value = { name: '', userIds: [] }
  candidateSearch.value = ''
  deptFilterText.value = ''
  currentDeptId.value = null
  selectorVisible.value = true
  if (!depts.value.length) {
    try {
      depts.value = await imDeptsApi() || []
    } catch (_) {}
  }
  nextTick(() => {
    deptTreeRef.value?.setCurrentKey(0)
  })
}

async function confirmSelector() {
  if (selectorMode.value === 'private') {
    const target = selectedList.value[0]
    if (!target) return
    selectorVisible.value = false
    await startPrivate(target.userId)
  } else {
    if (!groupForm.value.name.trim() || selectedList.value.length < 2) return
    selectorVisible.value = false
    await createGroup({ name: groupForm.value.name, userIds: Array.from(selectedMap.value.keys()) })
  }
}

async function startPrivate(targetUserId) {
  try {
    const conversation = await imCreatePrivateApi(targetUserId)
    await loadConversations()
    await selectConversation(conversation)
  } catch (_) {}
}

async function createGroup({ name, userIds }) {
  if (!name.trim() || userIds.length < 2) return
  try {
    const conversation = await imCreateGroupApi({ name, userIds })
    await loadConversations()
    await selectConversation(conversation)
  } catch (_) {}
}

async function openMembersDialog() {
  if (!currentConversation.value) return
  try {
    memberList.value = await imMembersApi(currentConversation.value.conversationId) || []
    membersDialogVisible.value = true
  } catch (_) {}
}

async function togglePin() {
  if (!currentConversation.value) return
  const val = currentConversation.value.isPinned ? 0 : 1
  await imUpdateSettingApi(currentConversation.value.conversationId, { isPinned: val })
  currentConversation.value.isPinned = val
  await loadConversations()
}

async function toggleNotify() {
  if (!currentConversation.value) return
  const val = currentConversation.value.isNotificationEnabled ? 0 : 1
  await imUpdateSettingApi(currentConversation.value.conversationId, { isNotificationEnabled: val })
  currentConversation.value.isNotificationEnabled = val
}

function fileUrl(path) {
  if (!path) return ''
  if (path.startsWith('http')) return path
  const base = import.meta.env.VITE_IM_BASE || 'http://localhost:8091'
  return base.replace(/\/$/, '') + path
}

function formatTime(t) {
  if (!t) return ''
  const d = dayjs(t)
  if (d.isSame(dayjs(), 'day')) return d.format('HH:mm')
  if (d.isSame(dayjs().subtract(1, 'day'), 'day')) return '昨天'
  return d.format('MM-DD')
}
</script>

<style scoped lang="scss">
.im-page {
  position: absolute;
  top: 20px;
  right: 20px;
  bottom: 20px;
  left: 20px;
  display: flex;
  background: var(--oa-surface);
  border-radius: 8px;
  overflow: hidden;
  box-shadow: 0 1px 3px rgba(0,0,0,0.06);
}

.im-sidebar {
  width: 320px;
  border-right: 1px solid var(--oa-border);
  display: flex;
  flex-direction: column;
  background: var(--oa-surface-muted);
}

.sidebar-header {
  padding: 16px 16px 8px;
}

.sidebar-title {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 18px;
  font-weight: 600;
  color: var(--oa-text);
}

.sidebar-summary {
  margin-top: 6px;
  font-size: 12px;
  color: var(--oa-muted);
}

.sidebar-search {
  padding: 8px 16px;
}

.sidebar-actions {
  padding: 0 16px 12px;
  display: flex;
  gap: 10px;
}

.conversation-list {
  flex: 1;
  overflow-y: auto;
  padding: 0 12px 12px;
}

.conversation-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.2s;
}
.conversation-item:hover,
.conversation-item.active {
  background: var(--oa-primary-soft);
}

.conversation-avatar-wrap {
  position: relative;
  flex-shrink: 0;
}

.conversation-avatar {
  background: var(--oa-border);
  color: #fff;
  font-weight: 500;
}

.online-dot {
  position: absolute;
  bottom: 2px;
  right: 2px;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: var(--oa-muted);
  border: 2px solid var(--oa-surface-muted);
}

.online-dot.online {
  background: #67c23a;
}

.conversation-body {
  flex: 1;
  min-width: 0;
}

.conversation-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}

.conversation-name {
  font-size: 14px;
  font-weight: 500;
  color: var(--oa-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conversation-time {
  font-size: 12px;
  color: var(--oa-muted);
  flex-shrink: 0;
}

.conversation-preview {
  font-size: 12px;
  color: var(--oa-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  flex: 1;
}

.conversation-badges {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.group-tag {
  transform: scale(0.85);
  transform-origin: right center;
}

.im-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.empty-chat {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.chat-header {
  height: 60px;
  border-bottom: 1px solid var(--oa-border);
  padding: 0 20px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.chat-header-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.chat-header-avatar {
  background: var(--oa-border);
  color: #fff;
}

.chat-header-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--oa-text);
}

.chat-header-sub {
  font-size: 12px;
  color: var(--oa-muted);
}

.chat-header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ws-status-tag {
  margin-left: 6px;
}

.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
  background: var(--oa-bg);
}

.message-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  margin-bottom: 18px;
}

/* 自己消息靠右，对方消息靠左 */
.message-self {
  justify-content: flex-end;
}

.message-other {
  justify-content: flex-start;
}

.message-avatar {
  flex-shrink: 0;
  background: var(--oa-border);
  color: #fff;
}

.message-content-wrap {
  max-width: 60%;
  display: flex;
  flex-direction: column;
}

/* 气泡靠向各自一侧 */
.message-other .message-content-wrap {
  align-items: flex-start;
}

.message-self .message-content-wrap {
  align-items: flex-end;
}

/* 对方消息：气泡左对齐 */
.message-other .message-bubble {
  border-top-left-radius: 2px;
}

/* 自己消息：气泡右对齐 */
.message-self .message-bubble {
  border-top-right-radius: 2px;
}

.message-sender {
  font-size: 12px;
  color: var(--oa-muted);
  margin-bottom: 4px;
}

.message-bubble {
  padding: 10px 14px;
  border-radius: 8px;
  background: var(--oa-surface);
  color: var(--oa-text);
  word-break: break-word;
  box-shadow: 0 1px 2px rgba(0,0,0,0.06);
}

.message-bubble.self {
  background: var(--oa-primary);
  color: #fff;
}

.message-bubble.self .message-file a {
  color: #fff;
}

.message-text {
  line-height: 1.5;
  white-space: pre-wrap;
}

.message-image {
  max-width: 200px;
}
.message-image img {
  max-width: 100%;
  border-radius: 6px;
}

.message-file a {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--oa-primary);
  text-decoration: none;
}

.message-time {
  font-size: 11px;
  color: var(--oa-muted);
  margin-top: 4px;
}

.message-other .message-time {
  align-self: flex-start;
}

.message-self .message-time {
  align-self: flex-end;
}

.chat-footer {
  border-top: 1px solid var(--oa-border);
  padding: 8px 16px 10px;
  background: var(--oa-surface);
  flex-shrink: 0;
}

.input-tip {
  font-size: 11px;
  color: var(--oa-muted);
  margin-bottom: 4px;
}

.input-box-wrap {
  margin-bottom: 6px;
}

.input-box-wrap :deep(.el-textarea__inner) {
  min-height: 56px !important;
  padding: 8px 10px;
}

.input-actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.action-left {
  display: flex;
  align-items: center;
  gap: 8px;
}

.connect-tag {
  margin-left: 6px;
}

.member-list {
  max-height: 360px;
  overflow-y: auto;
}

.member-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px;
  border-radius: 6px;
}

.member-name {
  flex: 1;
  font-size: 14px;
}

/* ========== 组织架构选人弹窗 ========== */
.contact-selector-dialog .el-dialog__body {
  padding: 16px 20px 0;
}

.selector-body {
  display: flex;
  height: 440px;
  border: 1px solid var(--oa-border);
  border-radius: 8px;
  overflow: hidden;
  background: var(--oa-surface);
}

.selector-side {
  width: 220px;
  display: flex;
  flex-direction: column;
  background: var(--oa-surface-muted);
  padding: 14px;
}

.selector-tree-wrap {
  border-right: 1px solid var(--oa-border);
}

.selector-selected-wrap {
  border-left: 1px solid var(--oa-border);
}

.selector-side-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--oa-text);
  margin-bottom: 4px;
}

.selector-side-subtitle {
  font-size: 12px;
  color: var(--oa-muted);
  margin-bottom: 10px;
}

.selector-search {
  margin-bottom: 10px;
}

.selector-search :deep(.el-input__wrapper) {
  box-shadow: 0 0 0 1px var(--el-border-color) inset;
}

.selector-tree-wrap .el-tree {
  background: transparent;
  flex: 1;
  overflow-y: auto;
}

.selector-tree-wrap :deep(.el-tree-node__content) {
  height: 32px;
  border-radius: 4px;
}

.selector-tree-wrap :deep(.el-tree-node__content:hover) {
  background: var(--oa-primary-soft);
}

.selector-tree-wrap :deep(.el-tree-node.is-current > .el-tree-node__content) {
  background: var(--oa-primary-soft);
  color: var(--oa-primary);
}

.selector-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  padding: 14px;
  min-width: 0;
}

.selector-main-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 10px;
}

.selector-total {
  font-size: 12px;
  color: var(--oa-muted);
  background: var(--oa-hover);
  padding: 2px 8px;
  border-radius: 10px;
}

.candidate-grid {
  flex: 1;
  overflow-y: auto;
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 10px;
  padding-top: 4px;
}

.candidate-card {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--oa-border);
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.2s;
  background: var(--oa-surface);
}

.candidate-card:hover {
  border-color: var(--oa-primary);
  background: var(--oa-hover);
}

.candidate-card.selected {
  border-color: var(--oa-primary);
  background: var(--oa-primary-soft);
}

.candidate-check {
  flex-shrink: 0;
  display: flex;
  align-items: center;
}

.candidate-check :deep(.el-radio) {
  margin-right: 0;
  height: auto;
}

.candidate-check :deep(.el-radio__label) {
  display: none;
}

.candidate-avatar {
  flex-shrink: 0;
  background: var(--oa-border);
  color: #fff;
  font-size: 16px;
}

.candidate-info {
  flex: 1;
  min-width: 0;
}

.candidate-name {
  font-size: 14px;
  font-weight: 500;
  color: var(--oa-text);
  margin-bottom: 4px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.candidate-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--oa-muted);
  margin-bottom: 4px;
  flex-wrap: wrap;
}

.candidate-account {
  color: var(--oa-primary);
}

.candidate-phone {
  color: var(--oa-muted);
}

.candidate-dept {
  font-size: 12px;
  color: var(--oa-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.selected-count {
  font-size: 12px;
  color: var(--oa-primary);
  font-weight: 500;
}

.selected-list {
  flex: 1;
  overflow-y: auto;
}

.selected-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px;
  border-radius: 6px;
  cursor: default;
}

.selected-item:hover {
  background: var(--oa-primary-soft);
}

.selected-avatar {
  flex-shrink: 0;
  background: var(--oa-border);
  color: #fff;
  font-size: 12px;
}

.selected-name {
  flex: 1;
  font-size: 13px;
  color: var(--oa-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.selected-remove {
  font-size: 14px;
  color: var(--oa-muted);
  cursor: pointer;
}

.selected-remove:hover {
  color: #f56c6c;
}

.group-name-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 0 4px;
}

.group-name-label {
  font-size: 14px;
  color: var(--oa-text);
  font-weight: 500;
  white-space: nowrap;
}

.group-name-row .el-input {
  flex: 1;
}
</style>
