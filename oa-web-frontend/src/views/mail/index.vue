<template>
  <div class="page-container mail-inbox">
    <div class="layout-wrap">
      <!-- 左侧边栏 -->
      <div class="side-left card-box">
        <el-button type="primary" class="w-full mb-16" @click="openCompose">
          <el-icon><EditPen /></el-icon> 写邮件
        </el-button>

        <div class="menu-list">
          <div
            v-for="m in menuItems"
            :key="m.key"
            class="menu-item"
            :class="{ active: currentMenu === m.key }"
            @click="switchMenu(m.key)"
          >
            <span class="m-icon">
              <el-icon :size="18"><component :is="m.icon" /></el-icon>
            </span>
            <span class="m-label">{{ m.label }}</span>
            <el-badge v-if="m.badge" :value="m.badge" class="m-badge" :type="m.badgeType" />
          </div>
        </div>

        <el-divider />

        <div class="account-section">
          <div class="section-title">邮箱账号</div>
          <div
            v-for="a in accounts"
            :key="a.id"
            class="account-item"
            :class="{ active: currentAccount === a.id }"
            @click="selectMailAccount(a)"
          >
            <el-avatar :size="34" :style="{ background: a.color }">
              {{ (a.email || '?').charAt(0).toUpperCase() }}
            </el-avatar>
            <div class="acc-info">
              <div class="acc-name">
                <span class="name-text">{{ a.name }}</span>
                <el-tag :type="a.external ? 'success' : 'info'" effect="plain" size="small">
                  {{ a.external ? '外部SMTP' : '仅站内' }}
                </el-tag>
              </div>
              <div class="acc-email">{{ a.email }}</div>
            </div>
            <el-tooltip v-if="a.external && a.receiveEnabled" content="立即收取外部邮件" placement="top">
              <el-icon class="sync-icon" @click.stop="pullAccount(a)"><RefreshRight /></el-icon>
            </el-tooltip>
            <el-icon v-if="a.isDefault" class="default-tag"><StarFilled /></el-icon>
          </div>
        </div>
      </div>

      <!-- 右侧列表 -->
      <div class="side-right card-box">
        <div class="toolbar">
          <div class="tl-left">
            <el-checkbox v-model="checkAll" :indeterminate="indeterminate" @change="toggleCheckAll" />
            <el-button-group size="small" class="ml-10">
              <el-button @click="batchMarkRead" :disabled="!selectedIds.length">
                <el-icon><Reading /></el-icon> 已读
              </el-button>
              <el-button @click="batchMarkStar" :disabled="!selectedIds.length">
                <el-icon><Star /></el-icon> 星标
              </el-button>
              <el-button
                type="danger"
                @click="currentMenu === 'deleted' ? batchPermanentDelete() : batchDelete()"
                :disabled="!selectedIds.length"
              >
                <el-icon><Delete /></el-icon> {{ currentMenu === 'deleted' ? '彻底删除' : '删除' }}
              </el-button>
            </el-button-group>
          </div>
          <div class="tl-right">
            <el-input
              v-model="searchKw"
              placeholder="搜索邮件..."
              clearable
              style="width: 240px;"
              :prefix-icon="Search"
              @keyup.enter="loadMails"
            />
            <el-select v-model="filterType" style="width: 120px; margin-left: 10px;" @change="loadMails">
              <el-option label="全部" value="all" />
              <el-option label="未读" value="unread" />
              <el-option label="带附件" value="attach" />
            </el-select>
          </div>
        </div>

        <el-table
          ref="mailTableRef"
          :data="filteredMails"
          v-loading="loading"
          class="mail-table"
          @selection-change="onSelectionChange"
          @row-click="openMailDetail"
          style="width:100%;"
          row-key="id"
        >
          <el-table-column type="selection" width="46" align="center" @click.stop />
          <el-table-column label="星标" width="50" align="center">
            <template #default="{ row }">
              <el-icon
                class="star-icon"
                :class="{ starred: row.starred }"
                @click.stop="toggleStar(row)"
              >
                <StarFilled v-if="row.starred" />
                <Star v-else />
              </el-icon>
            </template>
          </el-table-column>
          <el-table-column label="附件" width="44" align="center">
            <template #default="{ row }">
              <el-icon v-if="row.hasAttach" color="var(--oa-muted)"><Paperclip /></el-icon>
            </template>
          </el-table-column>
          <el-table-column label="发件人" width="200">
            <template #default="{ row }">
              <div class="sender-cell" :class="{ unread: !row.hasRead }">
                <el-avatar :size="30" :style="{ background: row.senderColor || 'var(--oa-primary)' }">
                  {{ (row.senderName || row.senderEmail || '?').charAt(0) }}
                </el-avatar>
                <div class="sender-info">
                  <div class="sender-name">{{ row.senderName }}</div>
                  <div class="sender-email">{{ row.senderEmail }}</div>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="主题" min-width="260">
            <template #default="{ row }">
              <div class="subject-cell" :class="{ unread: !row.hasRead }">
                <span v-if="!row.hasRead" class="unread-dot" />
                <span class="subject">{{ row.subject }}</span>
                <span class="preview"> - {{ (row.preview || '').slice(0, 60) }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="sendTime" label="时间" width="160" align="right">
            <template #default="{ row }">
              <span :class="{ unread: !row.hasRead }">{{ formatTime(row.sendTime) }}</span>
            </template>
          </el-table-column>
        </el-table>

        <div class="flex-center mt-16">
          <el-pagination
            v-model:current-page="pagination.current"
            v-model:page-size="pagination.size"
            :total="pagination.total"
            :page-sizes="[10, 20, 50]"
            layout="total, sizes, prev, pager, next, jumper"
            background
            @current-change="loadMails"
            @size-change="loadMails"
          />
        </div>
      </div>
    </div>

    <!-- 邮件详情 Drawer -->
    <el-drawer
      v-model="detailVisible"
      :size="isMobile ? '100%' : 900"
      :with-header="false"
      destroy-on-close
      class="mail-detail-drawer"
    >
      <div class="detail-page" v-if="currentMail">
        <!-- 顶部工具栏 -->
        <div class="detail-toolbar">
          <div class="toolbar-left">
            <el-button text @click="detailVisible = false">
              <el-icon><ArrowLeft /></el-icon> 返回
            </el-button>
            <el-divider direction="vertical" />
            <el-button text @click="currentMail.isDeleted ? handlePermanentDelete(currentMail) : handleDelete(currentMail)">
              <el-icon><Delete /></el-icon> {{ currentMail.isDeleted ? '彻底删除' : '删除' }}
            </el-button>
            <el-button text @click="openCompose(currentMail, 'reply')">
              <el-icon><RefreshLeft /></el-icon> 回复
            </el-button>
            <el-button text @click="openCompose(currentMail, 'replyAll')">回复全部</el-button>
            <el-button text @click="openCompose(currentMail, 'forward')">
              <el-icon><Right /></el-icon> 转发
            </el-button>
            <el-dropdown @command="handleMarkCommand" trigger="click">
              <el-button text>
                标记为 <el-icon class="el-icon--right"><ArrowDown /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="read">标记为已读</el-dropdown-item>
                  <el-dropdown-item command="unread">标记为未读</el-dropdown-item>
                  <el-dropdown-item command="star" divided>标为星标</el-dropdown-item>
                  <el-dropdown-item command="unstar">取消星标</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
          <div class="toolbar-right">
            <el-button text @click="goPrevMail" :disabled="!hasPrevMail">
              <el-icon><ArrowUp /></el-icon> 上一封
            </el-button>
            <el-button text @click="goNextMail" :disabled="!hasNextMail">
              <el-icon><ArrowDown /></el-icon> 下一封
            </el-button>
            <el-dropdown trigger="click">
              <el-button text>
                <el-icon><MoreFilled /></el-icon>
              </el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item @click="toggleStar(currentMail)">
                    {{ currentMail.starred ? '取消星标' : '标为星标' }}
                  </el-dropdown-item>
                  <el-dropdown-item @click="handleMoveCommand('deleted')">彻底删除</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </div>

        <!-- 主题 -->
        <div class="detail-subject-line">
          <h2 class="subject-text">{{ currentMail.subject || '(无主题)' }}</h2>
          <el-icon class="star-action" :class="{ starred: currentMail.starred }" @click="toggleStar(currentMail)">
            <StarFilled v-if="currentMail.starred" /><Star v-else />
          </el-icon>
        </div>

        <!-- 发件人/收件人信息 -->
        <div class="detail-meta-layout">
          <el-avatar :size="44" :style="{ background: currentMail.senderColor || 'var(--oa-primary)' }">
            {{ (currentMail.senderName || '?').charAt(0) }}
          </el-avatar>
          <div class="meta-main">
            <div class="meta-title-row">
              <span class="sender-name">{{ currentMail.senderName || '未知发件人' }}</span>
              <span class="sender-email">&lt;{{ currentMail.senderEmail || '' }}&gt;</span>
              <span class="mail-time">{{ currentMail.sendTime }}</span>
            </div>
            <div class="meta-recipient-row">
              <span class="recipient-label">收件人：</span>
              <span class="recipient-text">{{ recipientSummary }}</span>
              <el-button link type="primary" size="small" @click="showMoreInfo = !showMoreInfo">
                {{ showMoreInfo ? '收起' : '详细信息' }}
              </el-button>
            </div>
            <div v-if="showMoreInfo" class="meta-more">
              <div><span class="more-label">收件人：</span>{{ (currentMail.toList || []).join('、') || '我' }}</div>
              <div v-if="currentMail.ccList && currentMail.ccList.length">
                <span class="more-label">抄送：</span>{{ currentMail.ccList.join('、') }}
              </div>
              <div><span class="more-label">时 间：</span>{{ currentMail.sendTime }}</div>
            </div>
          </div>
        </div>

        <!-- 正文 -->
        <div class="mail-content" v-html="currentMail.content"></div>

        <!-- 附件 -->
        <div v-if="currentMail.attachments && currentMail.attachments.length" class="mail-attach">
          <div class="attach-title">
            <el-icon><Paperclip /></el-icon> 附件 ({{ currentMail.attachments.length }})
          </div>
          <div class="attach-grid">
            <div class="attach-card" v-for="(a, i) in currentMail.attachments" :key="i" @click="a.previewable ? previewAttach(a) : downloadAttach(a)">
              <div class="att-icon" :style="{ background: getAttachColor(a.type) }">
                <el-icon :size="26" color="#fff"><component :is="getAttachIcon(a.type)" /></el-icon>
              </div>
              <div class="att-info">
                <div class="att-name" :title="a.name">{{ a.name }}</div>
                <div class="att-size">{{ a.size }}</div>
              </div>
              <div class="att-actions">
                <el-button v-if="a.previewable" link type="primary" class="att-btn" title="预览" @click.stop="previewAttach(a)">
                  <el-icon><View /></el-icon>
                </el-button>
                <el-button link type="primary" class="att-btn" title="下载" @click.stop="downloadAttach(a)">
                  <el-icon><Download /></el-icon>
                </el-button>
              </div>
            </div>
          </div>
        </div>

        <!-- 快捷回复 -->
        <div class="quick-reply-bar">
          <!-- 收起状态 -->
          <div v-if="!replyExpanded" class="quick-reply-collapsed" @click="replyExpanded = true">
            <div class="collapsed-input">
              <el-icon><EditPen /></el-icon>
              <span class="placeholder">快捷回复给 {{ currentMail.senderName || currentMail.senderEmail || '发件人' }}</span>
            </div>
            <div class="collapsed-actions">
              <el-button text size="small" @click.stop="openCompose(currentMail, 'replyAll')">
                <el-icon><Share /></el-icon> 回复全部
              </el-button>
              <el-button text size="small" @click.stop="openCompose(currentMail, 'forward')">
                <el-icon><Right /></el-icon> 转发
              </el-button>
            </div>
          </div>

          <!-- 展开状态 -->
          <div v-else class="quick-reply-expanded">
            <div class="reply-header">
              <div class="reply-title">
                <span>回复</span>
                <el-dropdown trigger="click" @command="(cmd) => { if (cmd === 'replyAll') openCompose(currentMail, 'replyAll') }">
                  <span class="reply-target">
                    {{ currentMail.senderName || currentMail.senderEmail || '发件人' }}
                    <el-icon class="el-icon--right"><ArrowDown /></el-icon>
                  </span>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="replyAll">回复全部</el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
              <el-button link type="primary" size="small" @click="openCompose(currentMail, 'reply')">
                <el-icon><FullScreen /></el-icon> 切换完整写信
              </el-button>
            </div>
            <el-input
              ref="quickReplyRef"
              v-model="quickReplyContent"
              type="textarea"
              :rows="4"
              placeholder="输入正文"
              class="mail-textarea reply-textarea"
            />
            <div class="quick-reply-actions">
              <div class="reply-left-tools">
                <el-dropdown trigger="click" @command="insertEmoji">
                  <el-button text size="small">
                    <el-icon><ChatDotRound /></el-icon> 表情 <el-icon class="el-icon--right"><ArrowDown /></el-icon>
                  </el-button>
                  <template #dropdown>
                    <el-dropdown-menu class="emoji-menu">
                      <el-dropdown-item command="😊">😊</el-dropdown-item>
                      <el-dropdown-item command="👍">👍</el-dropdown-item>
                      <el-dropdown-item command="🙏">🙏</el-dropdown-item>
                      <el-dropdown-item command="🎉">🎉</el-dropdown-item>
                      <el-dropdown-item command="❤️">❤️</el-dropdown-item>
                      <el-dropdown-item command="🤝">🤝</el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
              <div class="reply-right-actions">
                <el-button size="small" @click="cancelQuickReply">取消</el-button>
                <el-button type="primary" size="small" @click="handleQuickReply">
                  <el-icon><Promotion /></el-icon> 发送
                </el-button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </el-drawer>

    <!-- 写邮件弹窗 -->
    <el-dialog v-model="composeVisible" :title="composeTitle" width="760px" top="5vh" destroy-on-close class="compose-dialog">
      <el-form :model="composeForm" :rules="composeRules" ref="composeFormRef" label-width="70px">
        <el-form-item label="发件账号">
          <el-select v-model="currentAccount" style="width:100%;" @change="onAccountChange">
            <el-option v-for="a in accounts" :key="a.id" :label="`${a.name} <${a.email}>`" :value="a.id">
              <span style="display:inline-flex;align-items:center;gap:6px;width:100%;">
                <span>{{ a.name }}</span>
                <span style="color:var(--oa-muted);font-size:12px;">&lt;{{ a.email }}&gt;</span>
                <el-tag :type="a.external ? 'success' : 'info'" effect="plain" size="small" style="margin-left:auto;">
                  {{ a.external ? '外部SMTP' : '仅站内' }}
                </el-tag>
              </span>
            </el-option>
          </el-select>
          <div class="form-tip">当前为{{ selectedAccount?.external ? '外部账号，可发给系统外真实邮箱' : '站内账号，只能发给系统内用户' }}</div>
        </el-form-item>
        <el-form-item label="收件人" prop="toList">
          <el-select
            v-model="composeForm.toList"
            multiple
            filterable
            allow-create
            :placeholder="selectedAccount?.external ? '输入邮箱或选择联系人（支持外部邮箱）' : '输入邮箱或选择联系人（仅系统内用户）'"
            style="width:100%;"
            :filter-method="q => toQuery = q"
            @visible-change="v => { if (!v) toQuery = '' }"
          >
            <el-option-group v-for="g in toGroups" :key="g.deptName" :label="`${g.deptName}（${g.list.length}）`">
              <el-option v-for="c in g.list" :key="c.userId || c.email" :label="`${c.name} <${c.email}>`" :value="c.email">
                <span style="display:flex;align-items:center;gap:10px;">
                  <span>{{ c.name }}</span>
                  <span style="margin-left:auto;color:var(--oa-muted);font-size:12px;">&lt;{{ c.email }}&gt;</span>
                </span>
              </el-option>
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item label="抄送">
          <el-select
            v-model="composeForm.ccList"
            multiple
            filterable
            allow-create
            placeholder="可选，添加抄送"
            style="width:100%;"
            :filter-method="q => ccQuery = q"
            @visible-change="v => { if (!v) ccQuery = '' }"
          >
            <el-option-group v-for="g in ccGroups" :key="g.deptName + '-cc'" :label="`${g.deptName}（${g.list.length}）`">
              <el-option v-for="c in g.list" :key="(c.userId || c.email) + '-cc'" :label="`${c.name} <${c.email}>`" :value="c.email">
                <span style="display:flex;align-items:center;gap:10px;">
                  <span>{{ c.name }}</span>
                  <span style="margin-left:auto;color:var(--oa-muted);font-size:12px;">&lt;{{ c.email }}&gt;</span>
                </span>
              </el-option>
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item label="主题" prop="subject">
          <el-input v-model="composeForm.subject" placeholder="请输入邮件主题" maxlength="200" show-word-limit />
        </el-form-item>
        <el-form-item label="附件">
          <el-upload
            :auto-upload="false"
            :on-change="onUploadFile"
            :on-remove="onRemoveFile"
            :file-list="composeForm.uploadFiles"
            multiple
          >
            <el-button size="small">
              <el-icon><UploadFilled /></el-icon> 选择附件
            </el-button>
          </el-upload>
        </el-form-item>
        <el-form-item label="正文" prop="content">
          <el-input
            v-model="composeForm.content"
            type="textarea"
            :rows="12"
            placeholder="请输入邮件正文..."
            class="mail-textarea"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="flex-between">
          <div>
            <el-button type="warning" plain @click="saveDraft">
              <el-icon><Document /></el-icon> 存草稿
            </el-button>
          </div>
          <div>
            <el-button @click="composeVisible = false">取消</el-button>
            <el-button type="primary" @click="sendMail">
              <el-icon><Promotion /></el-icon> 发送邮件
            </el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  EditPen, Message, StarFilled, Star, Delete, Search, Reading, Paperclip,
  Document, Folder, Share, RefreshLeft, RefreshRight, Right, Download, UploadFilled,
  Promotion, Wallet, DataAnalysis, ArrowLeft, ArrowUp, ArrowDown, MoreFilled,
  FullScreen, ChatDotRound, View
} from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import {
  mailPageApi, mailDetailApi, mailDeleteApi, mailPermanentDeleteApi,
  mailBatchPermanentDeleteApi, mailUnreadCountApi,
  mailReadApi, mailStarApi, mailSendApi, mailAccountListApi, mailAccountDefaultApi, mailPullApi, mailContactsApi
} from '@/api/mail'
import { http } from '@/utils/request'

const userStore = useUserStore()
const notifStore = useNotificationStore()
// 标记已读后刷新侧边栏/顶栏未读徽标
const refreshUnreadBadge = () => notifStore.refresh(userStore.userInfo?.userId)
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)
const currentUserName = computed(() => userStore.userInfo?.userName || userStore.userInfo?.nickname || '我')
const currentUserEmail = computed(() => userStore.userInfo?.companyEmail || userStore.userInfo?.email || '')

const loading = ref(false)
const allMails = ref([])
const searchKw = ref('')
const filterType = ref('all')
const currentMenu = ref('inbox')
const currentAccount = ref(null)
// 未读数由后端统计：/api/mail/unreadCount
const unreadCount = ref(0)

const pagination = reactive({ current: 1, size: 10, total: 0 })
const selectedIds = ref([])
const checkAll = ref(false)
const indeterminate = ref(false)

const menuItems = computed(() => [
  { key: 'inbox', label: '收件箱', icon: Message, badge: unreadCount.value, badgeType: 'danger' },
  { key: 'starred', label: '星标邮件', icon: StarFilled, badge: 0 },
  { key: 'draft', label: '草稿箱', icon: Document, badge: 0 },
  { key: 'sent', label: '已发送', icon: Share, badge: 0 },
  { key: 'deleted', label: '已删除', icon: Delete, badge: 0 }
])

const accountColors = ['var(--oa-primary)', '#F56C6C', 'var(--oa-warning)', '#67C23A', '#A855F7']
const fallbackAccount = () => ({
  id: null,
  name: currentUserName.value || '工作邮箱',
  email: currentUserEmail.value || 'admin@company.com',
  isDefault: true,
  color: accountColors[0]
})
const accounts = ref([fallbackAccount()])
const selectedAccount = computed(() => accounts.value.find(a => a.id === currentAccount.value) || accounts.value[0])
// 当前选中的邮箱账号地址：列表/未读数都按它隔离，切换账号即切换整套视图
const currentAccountEmail = computed(() => selectedAccount.value?.email || '')

const loadMailAccounts = async () => {
  try {
    const res = await mailAccountListApi(currentUserId.value)
    const rows = Array.isArray(res) ? res : (Array.isArray(res?.records) ? res.records : [])
    const configuredAccounts = rows.map((row, index) => ({
      id: row.mailNumberId ?? row.id,
      name: row.mailNumberDes || row.mailNumberType || '邮箱账号',
      email: row.mailNumberAccount || row.email || '',
      isDefault: Number(row.isDefault) === 1 || row.isDefault === true,
      external: Number(row.external) === 1 || row.external === true,
      receiveEnabled: Number(row.receiveEnabled) === 1 || row.receiveEnabled === true,
      smtpHost: row.smtpHost || '',
      smtpPort: Number(row.smtpPort || 465),
      smtpSsl: Number(row.smtpSsl) !== 0,
      color: accountColors[index % accountColors.length]
    })).filter(account => account.id != null && account.email)
    accounts.value = configuredAccounts.length ? configuredAccounts : [fallbackAccount()]
  } catch (_) {
    accounts.value = [fallbackAccount()]
  }
  const defaultAccount = accounts.value.find(account => account.isDefault) || accounts.value[0]
  currentAccount.value = defaultAccount?.id ?? null
}

const selectMailAccount = async (account) => {
  currentAccount.value = account.id
  accounts.value.forEach(item => { item.isDefault = item.id === account.id })
  composeForm.fromEmail = account.email
  if (account.id != null) {
    try {
      await mailAccountDefaultApi(account.id, currentUserId.value)
    } catch (_) {
      ElMessage.warning('已切换当前账号，但默认账号保存失败')
      return
    }
  }
  // 切换账号后整个视图（列表 + 未读数）都随之刷新
  pagination.current = 1
  selectedIds.value = []
  await loadMails()
  ElMessage.success(`已切换邮箱账号：${account.email}`)
}

const pullAccount = async (account) => {
  try {
    const res = await mailPullApi(currentUserId.value, account.id)
    ElMessage.success(res?.message || '收取完成')
    await loadMails()
    await loadUnreadCount()
  } catch (e) {
    ElMessage.error(e?.message || '收取失败')
  }
}

const onAccountChange = async (id) => {
  const account = accounts.value.find(a => a.id === id) || accounts.value[0]
  if (!account) return
  currentAccount.value = account.id
  accounts.value.forEach(item => { item.isDefault = item.id === account.id })
  composeForm.fromEmail = account.email
  if (account.id != null) {
    try { await mailAccountDefaultApi(account.id, currentUserId.value) } catch (_) {}
  }
  pagination.current = 1
  selectedIds.value = []
  await loadMails()
}

const contacts = ref([])
const toQuery = ref('')
const ccQuery = ref('')

// 部门归口由后端下发（deptName），这里只按部门顺序分组给下拉用；
// 关键字可匹配姓名 / 邮箱 / 部门名（分组后按部门搜更顺手）
const buildContactGroups = (keyword) => {
  const k = (keyword || '').trim().toLowerCase()
  const groups = []
  const index = new Map()
  for (const c of contacts.value) {
    if (k && !(c.name.toLowerCase().includes(k) || c.email.toLowerCase().includes(k) || (c.deptName || '').toLowerCase().includes(k))) continue
    const deptName = c.deptName || '未分配部门'
    if (!index.has(deptName)) {
      index.set(deptName, { deptName, list: [] })
      groups.push(index.get(deptName))
    }
    index.get(deptName).list.push(c)
  }
  return groups
}
const toGroups = computed(() => buildContactGroups(toQuery.value))
const ccGroups = computed(() => buildContactGroups(ccQuery.value))

const loadContacts = async () => {
  try {
    const res = await mailContactsApi(currentUserId.value)
    const rows = Array.isArray(res) ? res : []
    contacts.value = rows.map(u => ({
      userId: u.userId,
      name: u.realName || u.userName || '未命名',
      email: u.companyEmail || u.email || '',
      deptName: u.deptName || ''
    })).filter(u => u.email)
  } catch (e) {
    contacts.value = []
  }
}

// 列表由后端返回：文件夹归属、关键字、筛选、排序、分页全部在后端完成，前端直接渲染
const filteredMails = computed(() => allMails.value)

const loadUnreadCount = async () => {
  try {
    unreadCount.value = Number(await mailUnreadCountApi(
      currentUserId.value, { silent: true }, currentAccountEmail.value || undefined
    )) || 0
  } catch (_) {
    unreadCount.value = 0
  }
}

const loadMails = async () => {
  loading.value = true
  try {
    const params = {
      current: pagination.current,
      size: pagination.size,
      userId: currentUserId.value,
      type: currentMenu.value,
      keyword: searchKw.value?.trim() || undefined,
      filter: filterType.value && filterType.value !== 'all' ? filterType.value : undefined,
      // 切换邮箱账号后，收件箱/星标/已发送/草稿都只显示该账号的邮件
      accountEmail: currentAccountEmail.value || undefined
    }
    const res = await mailPageApi(params)
    allMails.value = Array.isArray(res?.records) ? res.records : []
    pagination.total = Number(res?.total || 0)
  } catch (e) {
    // 后端不可用时不造假数据，直接展示空列表
    allMails.value = []
    pagination.total = 0
  } finally {
    loading.value = false
    loadUnreadCount()
  }
}

const switchMenu = (key) => {
  currentMenu.value = key
  pagination.current = 1
  selectedIds.value = []
  loadMails()
}

const formatTime = (t) => {
  if (!t) return ''
  const d = new Date(t)
  const now = new Date()
  if (d.toDateString() === now.toDateString()) return t.slice(11, 16)
  if (d.getFullYear() === now.getFullYear()) return `${d.getMonth() + 1}月${d.getDate()}日`
  return t.slice(0, 10)
}

// 选择
const onSelectionChange = (val) => {
  selectedIds.value = val.map(v => v.id)
  checkAll.value = filteredMails.value.length > 0 && val.length === filteredMails.value.length
  indeterminate.value = val.length > 0 && val.length < filteredMails.value.length
}
const toggleCheckAll = (val) => {
  nextTick(() => {
    if (val) {
      selectedIds.value = filteredMails.value.map(m => m.id)
      indeterminate.value = false
    } else {
      selectedIds.value = []
      indeterminate.value = false
    }
  })
}

// 星标
const toggleStar = async (row) => {
  if (!row) return
  try {
    await mailStarApi(row.pkId || row.id, !row.starred)
  } catch (e) {}
  row.starred = !row.starred
  ElMessage.success(row.starred ? '已标为星标' : '已取消星标')
}

const batchMarkRead = async () => {
  let marked = 0
  for (const m of allMails.value) {
    if (selectedIds.value.includes(m.id) && !m.hasRead) {
      try {
        await mailReadApi(m.pkId || m.id)
        m.hasRead = true
        marked++
      } catch (_) {}
    }
  }
  selectedIds.value = []
  if (marked) {
    ElMessage.success(`已批量标记已读 ${marked} 封`)
    refreshUnreadBadge()
    loadUnreadCount()
  } else {
    ElMessage.info('选中的邮件已全部是已读状态')
  }
}
const batchMarkStar = () => {
  allMails.value.forEach(m => {
    if (selectedIds.value.includes(m.id)) {
      m.starred = true
      mailStarApi(m.pkId || m.id, true).catch(() => {})
    }
  })
  ElMessage.success('已批量标为星标')
  selectedIds.value = []
}
const batchDelete = () => {
  ElMessageBox.confirm(`确定删除选中的 ${selectedIds.value.length} 封邮件吗？`, '提示', { type: 'warning' })
    .then(async () => {
      await Promise.all(selectedIds.value.map(id => mailDeleteApi(id, currentUserId.value)))
      ElMessage.success('删除成功')
      selectedIds.value = []
      await loadMails()
    }).catch(() => {})
}
const handleDelete = (row) => {
  ElMessageBox.confirm('确定删除这封邮件吗？', '提示', { type: 'warning' })
    .then(async () => {
      await mailDeleteApi(row.id, currentUserId.value)
      row.isDeleted = true
      detailVisible.value = false
      ElMessage.success('删除成功')
    }).catch(() => {})
}
const batchPermanentDelete = () => {
  ElMessageBox.confirm(`确定彻底删除选中的 ${selectedIds.value.length} 封邮件吗？删除后无法恢复。`, '彻底删除', { type: 'warning' })
    .then(async () => {
      await mailBatchPermanentDeleteApi(selectedIds.value, currentUserId.value)
      ElMessage.success('彻底删除成功')
      selectedIds.value = []
      await loadMails()
    }).catch(() => {})
}
const handlePermanentDelete = (row) => {
  ElMessageBox.confirm('确定彻底删除这封邮件吗？删除后无法恢复。', '彻底删除', { type: 'warning' })
    .then(async () => {
      await mailPermanentDeleteApi(row.id, currentUserId.value)
      detailVisible.value = false
      ElMessage.success('彻底删除成功')
      await loadMails()
    }).catch(() => {})
}

// 详情 Drawer
const detailVisible = ref(false)
const currentMail = ref(null)
const openMailDetail = async (row) => {
  try {
    // 后端已返回可直接渲染的邮件详情（收件人/附件/已读星标等状态都在后端算好）
    const res = await mailDetailApi(row.id, currentUserId.value)
    currentMail.value = res && res.id ? res : (res || row)
  } catch (e) {
    currentMail.value = row
  }
  if (!row.hasRead) {
    try {
      // 等待后端标记成功后，再更新本地状态与徽标，避免并发读到旧未读数
      await mailReadApi(row.pkId || row.id)
      row.hasRead = true
      if (currentMail.value && currentMail.value.id === row.id) {
        currentMail.value.hasRead = true
      }
      refreshUnreadBadge()
      loadUnreadCount()
    } catch (_) {}
  }
  detailVisible.value = true
}

// QQ 邮箱风格详情页辅助
const showMoreInfo = ref(false)
const quickReplyContent = ref('')
const replyExpanded = ref(false)
const quickReplyRef = ref(null)
const isMobile = ref(false)
if (typeof window !== 'undefined') {
  isMobile.value = window.innerWidth < 768
  window.addEventListener('resize', () => { isMobile.value = window.innerWidth < 768 })
}

const currentMailIndex = computed(() => {
  if (!currentMail.value) return -1
  return filteredMails.value.findIndex(m => m.id === currentMail.value.id)
})
const hasPrevMail = computed(() => currentMailIndex.value > 0)
const hasNextMail = computed(() => currentMailIndex.value >= 0 && currentMailIndex.value < filteredMails.value.length - 1)

const recipientSummary = computed(() => {
  const list = currentMail.value?.toList || []
  if (!list.length) return '我'
  if (list.length === 1) return list[0]
  return `${list[0]} 等 ${list.length} 人`
})

const goPrevMail = () => {
  const idx = currentMailIndex.value
  if (idx > 0) openMailDetail(filteredMails.value[idx - 1])
}
const goNextMail = () => {
  const idx = currentMailIndex.value
  if (idx >= 0 && idx < filteredMails.value.length - 1) openMailDetail(filteredMails.value[idx + 1])
}

const handleMarkCommand = async (cmd) => {
  if (!currentMail.value) return
  if (cmd === 'read') {
    currentMail.value.hasRead = true
    await mailReadApi(currentMail.value.pkId || currentMail.value.id).catch(() => {})
    ElMessage.success('已标记为已读')
    refreshUnreadBadge()
  } else if (cmd === 'unread') {
    currentMail.value.hasRead = false
    ElMessage.success('已标记为未读（刷新后同步服务端）')
  } else if (cmd === 'star') {
    if (!currentMail.value.starred) await toggleStar(currentMail.value)
  } else if (cmd === 'unstar') {
    if (currentMail.value.starred) await toggleStar(currentMail.value)
  }
}

const handleMoveCommand = (cmd) => {
  if (!currentMail.value) return
  if (cmd === 'deleted') {
    if (currentMenu.value === 'deleted') {
      handlePermanentDelete(currentMail.value)
    } else {
      handleDelete(currentMail.value)
    }
  } else if (cmd === 'starred') {
    if (!currentMail.value.starred) toggleStar(currentMail.value)
    ElMessage.success('已移动到星标邮件')
  } else {
    ElMessage.info('移动到收件箱（刷新后生效）')
  }
}

const handleQuickReply = async () => {
  if (!currentMail.value) return
  const text = quickReplyContent.value.trim()
  if (!text) return ElMessage.warning('请输入回复内容')
  const payload = {
    inMailTitle: currentMail.value.subject?.startsWith('Re:') ? currentMail.value.subject : `Re: ${currentMail.value.subject || ''}`,
    inMailContent: text.replace(/\n/g, '<br>'),
    inMailPushUserId: currentUserId.value,
    inMailPushUserName: currentUserName.value,
    inMailPushState: 1,
    inMailStatus: 1,
    mailtype: 1,
    mailnumberId: selectedAccount.value?.id ?? null,
    fromEmail: selectedAccount.value?.email || currentUserEmail.value,
    toList: [currentMail.value.senderEmail].filter(Boolean),
    ccList: [],
    reciverIds: [currentMail.value.senderEmail].filter(Boolean)
  }
  try {
    await mailSendApi(payload)
    ElMessage.success('回复已发送')
    quickReplyContent.value = ''
    replyExpanded.value = false
  } catch (e) { /* 请求工具会展示后端错误 */ }
}
const cancelQuickReply = () => {
  quickReplyContent.value = ''
  replyExpanded.value = false
}
const insertEmoji = (emoji) => {
  quickReplyContent.value += emoji
}

// 附件
const getAttachColor = (type) => {
  switch (type) {
    case 'img': return 'linear-gradient(135deg,#A18CD1,#FBC2EB)'
    case 'pdf': return 'linear-gradient(135deg,#f5576c,#F093FB)'
    case 'word': return 'linear-gradient(135deg,#4facfe,#00f2fe)'
    case 'excel': return 'linear-gradient(135deg,#43e97b,#38f9d7)'
    case 'ppt': return 'linear-gradient(135deg,#fa709a,#fee140)'
    case 'zip': return 'linear-gradient(135deg,#ff9a9e,#fecfef)'
    case 'text': return 'linear-gradient(135deg,#a1c4fd,#c2e9fb)'
    default: return 'linear-gradient(135deg,#4facfe,#00f2fe)'
  }
}
const getAttachIcon = (type) => {
  switch (type) {
    case 'img': return Wallet
    case 'pdf': return DataAnalysis
    case 'excel': return Document
    case 'word': return Document
    case 'ppt': return Document
    case 'zip': return Folder
    case 'text': return Document
    default: return Document
  }
}
// 附件展示数据（名称/大小/类型/是否可预览/下载地址）全部由后端组装，前端只负责渲染
const downloadAttach = async (a) => {
  const url = a.downloadUrl || `/api/file/download/${a.id}`
  try {
    const res = await http.get(url, {}, { responseType: 'blob', silent: true })
    const blob = new Blob([res.data])
    const link = document.createElement('a')
    link.href = URL.createObjectURL(blob)
    link.download = a.name || '附件'
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    URL.revokeObjectURL(link.href)
    ElMessage.success('开始下载：' + a.name)
  } catch (e) {
    if (e.response?.status === 404) {
      ElMessage.error('文件不存在或已被删除')
    } else {
      ElMessage.error('下载失败')
    }
  }
}
const previewAttach = (a) => {
  // 后端已根据文件类型返回可直接预览的内容（PDF/图片/文本/HTML），浏览器新标签页打开即可。
  window.open(a.previewUrl || `/api/file/preview/${a.id}`, '_blank')
}

// 写邮件弹窗
const composeVisible = ref(false)
const composeMode = ref('new')
const composeTitle = computed(() => {
  if (composeMode.value === 'reply') return '回复邮件'
  if (composeMode.value === 'replyAll') return '回复全部'
  if (composeMode.value === 'forward') return '转发邮件'
  return '写邮件'
})
const composeFormRef = ref(null)
const composeForm = reactive({
  toList: [], ccList: [], subject: '', content: '', uploadFiles: [],
  fromEmail: currentUserEmail.value
})
const composeRules = {
  toList: [{ required: true, message: '请输入收件人', trigger: 'change', type: 'array' }],
  subject: [{ required: true, message: '请输入主题', trigger: 'blur' }],
  content: [{ required: true, message: '请输入正文', trigger: 'blur' }]
}

const openCompose = (mail = null, mode = 'new') => {
  composeMode.value = mode
  currentAccount.value = selectedAccount.value?.id ?? null
  composeForm.fromEmail = selectedAccount.value?.email || currentUserEmail.value
  if (mode === 'reply' && mail) {
    composeForm.toList = [mail.senderEmail]
    composeForm.ccList = mail.ccList ? [...mail.ccList] : []
    composeForm.subject = mail.subject.startsWith('Re:') ? mail.subject : `Re: ${mail.subject}`
    composeForm.content = `\n\n---------- 原始邮件 ----------\n发件人：${mail.senderName} <${mail.senderEmail}>\n时间：${mail.sendTime}\n主题：${mail.subject}\n\n${mail.preview || ''}`
  } else if (mode === 'replyAll' && mail) {
    const all = Array.isArray(mail.toList) ? [...mail.toList] : []
    if (mail.senderEmail && !all.includes(mail.senderEmail)) all.unshift(mail.senderEmail)
    composeForm.toList = all
    composeForm.ccList = mail.ccList ? [...mail.ccList] : []
    composeForm.subject = mail.subject.startsWith('Re:') ? mail.subject : `Re: ${mail.subject}`
    composeForm.content = `\n\n---------- 原始邮件 ----------\n发件人：${mail.senderName} <${mail.senderEmail}>\n时间：${mail.sendTime}\n主题：${mail.subject}\n\n${mail.preview || ''}`
  } else if (mode === 'forward' && mail) {
    composeForm.toList = []
    composeForm.subject = mail.subject.startsWith('Fwd:') ? mail.subject : `Fwd: ${mail.subject}`
    composeForm.content = `\n\n---------- 转发邮件 ----------\n发件人：${mail.senderName} <${mail.senderEmail}>\n时间：${mail.sendTime}\n主题：${mail.subject}\n\n${mail.preview || ''}`
  } else {
    composeForm.toList = []
    composeForm.ccList = []
    composeForm.subject = ''
    composeForm.content = ''
  }
  composeForm.uploadFiles = []
  composeVisible.value = true
}
const onUploadFile = (file, list) => { composeForm.uploadFiles = list }
const onRemoveFile = (file, list) => { composeForm.uploadFiles = list }

const sendMail = async () => {
  await composeFormRef.value.validate()
  // 统一转成后端 sendMail 需要的字段：inMailTitle/inMailContent/inMailPushUserId/reciverIds/mailtype...
  const payload = {
    inMailTitle: composeForm.subject,
    inMailContent: composeForm.content.replace(/\n/g, '<br>'),
    inMailPushUserId: currentUserId.value,
    inMailPushUserName: currentUserName.value,
    inMailPushState: 1,
    inMailStatus: 1,
    mailtype: 1,
    mailnumberId: selectedAccount.value?.id ?? null,
    fromEmail: composeForm.fromEmail || currentUserEmail.value,
    toList: composeForm.toList,
    ccList: composeForm.ccList,
    reciverIds: composeForm.toList // 如果后端支持 email→userId 映射更好，不支持则前端传纯 email 也兜底
  }
  try {
    await mailSendApi(payload)
    ElMessage.success('发送成功')
    composeVisible.value = false
    if (currentMenu.value === 'sent') loadMails()
  } catch (e) {
    // 请求工具会显示后端返回的具体错误；保留弹窗和内容以便修正后重试。
    return
  }
}
const saveDraft = async () => {
  if (!composeForm.subject) composeForm.subject = '(无主题草稿)'
  const payload = {
    inMailTitle: composeForm.subject,
    inMailContent: composeForm.content.replace(/\n/g, '<br>'),
    inMailPushUserId: currentUserId.value,
    inMailPushState: 0,
    inMailStatus: 'DRAFT',
    mailtype: 1,
    fromEmail: composeForm.fromEmail || currentUserEmail.value,
    toList: composeForm.toList,
    ccList: composeForm.ccList,
    reciverIds: composeForm.toList
  }
  try {
    // 草稿由后端落库（aoa_content status_key=DRAFT），前端不本地造假数据
    await mailSendApi(payload)
    ElMessage.success('已保存到草稿箱')
    composeVisible.value = false
    if (currentMenu.value === 'draft') loadMails()
  } catch (e) {
    // 请求工具已提示后端错误，保留弹窗便于修改后重试
    return
  }
}

onMounted(async () => {
  await loadMailAccounts()
  await loadMails()
  await loadContacts()
})
</script>

<style scoped lang="scss">
.mail-inbox {
  .layout-wrap {
    display: flex;
    gap: 16px;
  }
  .side-left {
    width: 260px;
    flex-shrink: 0;
  }
  .w-full { width: 100%; }
  .ml-10 { margin-left: 10px; }
  .mb-16 { margin-bottom: 16px; }
  .mt-16 { margin-top: 16px; }

  .menu-list {
    .menu-item {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 10px 12px;
      border-radius: 6px;
      cursor: pointer;
      color: var(--oa-muted);
      font-size: 14px;
      margin-bottom: 4px;
      transition: all .15s;
      .m-badge { margin-left: auto; }
      &:hover { background: var(--oa-surface-muted); }
      &.active {
        background: color-mix(in srgb, var(--oa-primary) 10%, var(--oa-surface));
        color: var(--oa-primary);
        font-weight: 500;
      }
    }
  }
  .section-title {
    font-size: 12px;
    color: var(--oa-muted);
    margin: 0 4px 10px;
  }
  .account-section {
    .account-item {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 10px;
      border-radius: 6px;
      cursor: pointer;
      margin-bottom: 6px;
      transition: all .15s;
      &:hover { background: var(--oa-surface-muted); }
      &.active { background: color-mix(in srgb, var(--oa-primary) 10%, var(--oa-surface)); }
      .acc-info {
        flex: 1; min-width: 0;
        .acc-name {
          display: flex;
          align-items: center;
          justify-content: space-between;
          gap: 8px;
          font-size: 14px;
          color: var(--oa-text);
          font-weight: 500;
          .name-text {
            flex: 1;
            min-width: 0;
            overflow: hidden;
            text-overflow: ellipsis;
            white-space: nowrap;
          }
          .el-tag {
            flex-shrink: 0;
            min-width: 64px;
            text-align: center;
          }
        }
        .acc-email {
          font-size: 12px;
          color: var(--oa-muted);
          margin-top: 2px;
          overflow: hidden;
          text-overflow: ellipsis;
          white-space: nowrap;
        }
      }
      .default-tag { color: var(--oa-warning); font-size: 16px; }
      .sync-icon {
        color: var(--oa-muted);
        font-size: 15px;
        cursor: pointer;
        margin-left: auto;
        &:hover { color: var(--oa-primary); }
      }
    }
  }

  .side-right { flex: 1; min-width: 0; padding: 14px 16px; }
  .toolbar {
    display: flex;
    justify-content: space-between;
    align-items: center;
    padding-bottom: 12px;
    border-bottom: 1px solid var(--oa-border);
    margin-bottom: 10px;
    .tl-left, .tl-right { display: flex; align-items: center; }
  }
  .mail-table {
    :deep(.el-table__row) { cursor: pointer; }
  }
  .star-icon {
    font-size: 18px;
    color: var(--oa-muted);
    cursor: pointer;
    transition: all .15s;
    &:hover { color: var(--oa-warning); }
    &.starred { color: var(--oa-warning); }
  }
  .sender-cell {
    display: flex; align-items: center; gap: 10px;
    .sender-info {
      min-width: 0;
      .sender-name { font-size: 14px; color: var(--oa-text); font-weight: 500; }
      .sender-email { font-size: 12px; color: var(--oa-muted); margin-top: 2px; }
    }
    &.unread .sender-name { font-weight: 600; }
  }
  .subject-cell {
    font-size: 14px;
    display: flex;
    align-items: center;
    gap: 8px;
    .unread-dot {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      background: var(--oa-danger);
      flex-shrink: 0;
    }
    .subject { color: var(--oa-text); font-weight: 500; }
    .preview { color: var(--oa-muted); font-weight: 400; }
    &.unread {
      .subject { font-weight: 600; color: var(--oa-text); }
    }
  }
  .unread { font-weight: 500; color: var(--oa-text); }

  /* Detail - QQ 邮箱风格 */
  :deep(.mail-detail-drawer .el-drawer__body) { padding: 0; }
  .detail-page {
    display: flex;
    flex-direction: column;
    height: 100%;
    background: var(--oa-surface-muted);
  }
  .detail-toolbar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 10px 0;
    background: transparent;
    border-bottom: 1px solid var(--oa-border);
    flex-wrap: wrap;
    gap: 10px;
    .toolbar-left, .toolbar-right {
      display: flex;
      align-items: center;
      gap: 6px;
      .el-button { color: var(--oa-muted); }
      .el-button:hover { color: var(--oa-primary); background: var(--oa-surface-muted); }
    }
  }
  .detail-subject-line {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 18px 0 10px;
    background: transparent;
    .subject-text {
      flex: 1;
      margin: 0;
      font-size: 20px;
      font-weight: 600;
      color: var(--oa-text);
      line-height: 1.4;
    }
    .star-action {
      font-size: 22px;
      color: var(--oa-muted);
      cursor: pointer;
      transition: color .2s;
      &:hover { color: var(--oa-warning); }
      &.starred { color: var(--oa-warning); }
    }
  }
  .detail-meta-layout {
    display: flex;
    gap: 14px;
    padding: 0 24px 16px;
    background: transparent;
    border-bottom: 1px solid var(--oa-border);
    .meta-main {
      flex: 1;
      min-width: 0;
      .meta-title-row {
        display: flex;
        align-items: center;
        flex-wrap: wrap;
        gap: 8px;
        font-size: 14px;
        .sender-name { font-weight: 600; color: var(--oa-text); }
        .sender-email { color: var(--oa-muted); }
        .mail-time { color: var(--oa-muted); margin-left: auto; }
      }
      .meta-recipient-row {
        margin-top: 6px;
        font-size: 13px;
        color: var(--oa-muted);
        display: flex;
        align-items: center;
        gap: 8px;
        .recipient-label { color: var(--oa-muted); }
        .recipient-text { flex: 1; }
      }
      .meta-more {
        margin-top: 10px;
        padding: 10px 12px;
        background: var(--oa-surface-muted);
        border-radius: 6px;
        font-size: 13px;
        color: var(--oa-muted);
        line-height: 1.8;
        .more-label { display: inline-block; width: 56px; color: var(--oa-muted); }
      }
    }
  }
  .mail-content {
    flex: 1;
    overflow-y: auto;
    padding: 24px;
    background: transparent;
    font-size: 14px;
    border-bottom: 1px solid var(--oa-border);
    line-height: 1.9;
    color: var(--oa-text);
    :deep(p) { margin: 0 0 10px; }
    :deep(ul), :deep(ol) { padding-left: 20px; margin: 10px 0; }
    :deep(h4) { margin: 16px 0 8px; }
  }
  .mail-attach {
    padding: 14px 24px;
    background: transparent;
    border-top: 1px solid var(--oa-border);
    .attach-title {
      font-size: 14px;
      color: var(--oa-muted);
      margin-bottom: 12px;
      display: flex;
      align-items: center;
      gap: 4px;
    }
    .attach-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
      gap: 10px;
    }
    .attach-card {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 10px 12px;
      border: 1px solid var(--oa-border);
      border-radius: 6px;
      transition: all .15s;
      cursor: pointer;
      &:hover { border-color: color-mix(in srgb, var(--oa-primary) 40%, var(--oa-border)); background: color-mix(in srgb, var(--oa-primary) 6%, var(--oa-surface)); }
      .att-icon {
        width: 46px; height: 46px;
        border-radius: 8px;
        display: flex; align-items: center; justify-content: center;
        flex-shrink: 0;
      }
      .att-info {
        flex: 1; min-width: 0;
        .att-name {
          font-size: 14px; color: var(--oa-text);
          overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
        }
        .att-size { font-size: 12px; color: var(--oa-muted); margin-top: 3px; }
      }
      .att-actions {
        display: flex;
        align-items: center;
        gap: 4px;
        flex-shrink: 0;
      }
      .att-btn { padding: 4px; }
    }
  }
  .quick-reply-bar {
    padding: 12px 24px 16px;
    background: transparent;
    border-top: 1px solid var(--oa-border);
  }
  .quick-reply-collapsed {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 8px 12px;
    border: 1px solid var(--oa-border);
    border-radius: 6px;
    background: var(--oa-surface-muted);
    cursor: text;
    transition: all .2s;
    &:hover { border-color: color-mix(in srgb, var(--oa-primary) 30%, var(--oa-border)); background: var(--oa-surface); }
    .collapsed-input {
      flex: 1;
      display: flex;
      align-items: center;
      gap: 8px;
      color: var(--oa-muted);
      font-size: 14px;
      .el-icon { font-size: 16px; }
    }
    .collapsed-actions {
      display: flex;
      align-items: center;
      gap: 4px;
      .el-button { color: var(--oa-muted); }
    }
  }
  .quick-reply-expanded {
    border: 1px solid var(--oa-primary);
    border-radius: 8px;
    background: transparent;
    padding: 12px;
    box-shadow: none;
    .reply-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      margin-bottom: 10px;
      .reply-title {
        display: flex;
        align-items: center;
        gap: 8px;
        font-size: 14px;
        color: var(--oa-text);
        .reply-target {
          color: var(--oa-primary);
          cursor: pointer;
          display: inline-flex;
          align-items: center;
        }
      }
    }
    .reply-textarea {
      :deep(.el-textarea__inner) {
        border: none;
        background: var(--oa-surface-muted);
        border-radius: 6px;
        resize: none;
        padding: 10px 12px;
      }
    }
    .quick-reply-actions {
      margin-top: 10px;
      display: flex;
      align-items: center;
      justify-content: space-between;
      .reply-left-tools {
        .el-button { color: var(--oa-muted); }
      }
      .reply-right-actions {
        display: flex;
        gap: 10px;
      }
    }
  }

  .mail-textarea {
    :deep(.el-textarea__inner) {
      line-height: 1.9;
      font-size: 14px;
      font-family: "PingFang SC", -apple-system, sans-serif;
    }
  }
  :deep(.compose-dialog .el-dialog__body) { padding-top: 8px; }
  .form-tip { color: var(--oa-muted); font-size: 12px; line-height: 1.4; margin-top: 4px; }
}
</style>
