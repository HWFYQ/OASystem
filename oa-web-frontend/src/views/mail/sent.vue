<template>
  <div class="page-container mail-sent">
    <div class="layout-wrap">
      <!-- 左侧边栏：复用收件箱风格，默认已发送选中 -->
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
            <span class="m-icon"><el-icon :size="18"><component :is="m.icon" /></el-icon></span>
            <span class="m-label">{{ m.label }}</span>
          </div>
        </div>

        <el-divider />

        <div class="account-section">
          <div class="section-title">发送账号</div>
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
            <el-icon v-if="a.isDefault" class="default-tag"><StarFilled /></el-icon>
          </div>
        </div>
      </div>

      <!-- 右侧列表 -->
      <div class="side-right card-box">
        <div class="page-title mb-10 flex-between">
          <div>
            <h3 style="margin:0 0 4px;">
              {{ currentMenu === 'sent' ? '已发送邮件' : '草稿箱' }}
            </h3>
            <div class="sub-text">共 {{ pagination.total }} 封邮件</div>
          </div>
          <el-button type="primary" plain @click="openCompose">
            <el-icon><Promotion /></el-icon> 新邮件
          </el-button>
        </div>

        <div class="toolbar">
          <div class="tl-left">
            <el-checkbox v-model="checkAll" :indeterminate="indeterminate" @change="toggleCheckAll" />
            <el-button-group size="small" class="ml-10">
              <el-button type="danger" @click="batchDelete" :disabled="!selectedIds.length">
                <el-icon><Delete /></el-icon> 删除
              </el-button>
            </el-button-group>
          </div>
          <div class="tl-right">
            <el-input
              v-model="searchKw"
              placeholder="搜索主题、收件人..."
              clearable
              style="width: 240px;"
              :prefix-icon="Search"
            />
            <el-select v-model="filterStatus" style="width: 120px; margin-left: 10px;">
              <el-option label="发送状态" value="all" />
              <el-option label="发送成功" value="success" />
              <el-option label="发送失败" value="failed" />
              <el-option label="发送中" value="sending" />
            </el-select>
          </div>
        </div>

        <el-table
          :data="filteredMails"
          v-loading="loading"
          class="mail-table"
          @selection-change="onSelectionChange"
          @row-click="openMailDetail"
          style="width:100%;"
          row-key="id"
        >
          <el-table-column type="selection" width="46" align="center" @click.stop />
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.sendStatus === 'success'" size="small" type="success" effect="plain">
                <el-icon><Select /></el-icon> 成功
              </el-tag>
              <el-tag v-else-if="row.sendStatus === 'failed'" size="small" type="danger" effect="plain">
                <el-icon><CircleCloseFilled /></el-icon> 失败
              </el-tag>
              <el-tag v-else size="small" type="warning" effect="plain">
                <el-icon><Loading /></el-icon> 发送中
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="附件" width="44" align="center">
            <template #default="{ row }">
              <el-icon v-if="row.hasAttach" color="#909399"><Paperclip /></el-icon>
            </template>
          </el-table-column>
          <el-table-column label="收件人" min-width="200">
            <template #default="{ row }">
              <div class="receiver-cell">
                <div class="receiver-list">
                  <div class="receiver-person" v-for="(r, i) in displayReceivers(row)" :key="i" :title="r.email">
                    <el-avatar :size="30" class="receiver-avatar" :style="{ background: r.color }">{{ r.initial }}</el-avatar>
                    <div class="receiver-meta">
                      <span class="receiver-name">{{ r.name }}</span>
                      <span class="receiver-email">{{ r.email }}</span>
                    </div>
                  </div>
                  <span class="receiver-more" v-if="(row.toViews || row.toList || []).length > 2">
                    +{{ (row.toViews || row.toList).length - 2 }}
                  </span>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="主题" min-width="400">
            <template #default="{ row }">
              <div class="subject-cell">
                <span class="subject">{{ row.subject }}</span><span class="preview" v-if="row.preview"> - {{ row.preview }}</span>
                <el-tag v-if="currentMenu === 'draft'" size="small" type="warning" effect="plain" class="subject-draft">草稿</el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="sendTime" label="发送时间" width="180" align="right">
            <template #default="{ row }">
              <span>{{ formatTime(row.sendTime) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="130" align="center" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click.stop="openCompose(row, 'again')" title="再次发送">
                <el-icon><RefreshRight /></el-icon>
              </el-button>
              <el-button link type="warning" @click.stop="openCompose(row, 'edit')" v-if="currentMenu === 'draft'" title="编辑">
                <el-icon><Edit /></el-icon>
              </el-button>
              <el-button link type="danger" @click.stop="handleDelete(row)" title="删除">
                <el-icon><Delete /></el-icon>
              </el-button>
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
    <el-drawer v-model="detailVisible" size="60%" destroy-on-close>
      <template #header>
        <div class="detail-header">
          <div class="mail-subject-lg">{{ currentMail?.subject }}</div>
          <div class="header-tools">
            <el-tag
              v-if="currentMail?.sendStatus === 'success'"
              type="success"
              effect="light"
              size="default"
            >发送成功</el-tag>
            <el-tag v-else-if="currentMail?.sendStatus === 'failed'" type="danger">发送失败</el-tag>
            <el-tag v-else type="warning">发送中</el-tag>
            <el-button-group size="small" style="margin-left: 12px;">
              <el-button @click="openCompose(currentMail, 'again')">
                <el-icon><RefreshRight /></el-icon> 再次发送
              </el-button>
              <el-button @click="openCompose(currentMail, 'forward')">
                <el-icon><Right /></el-icon> 转发
              </el-button>
              <el-button type="danger" @click="handleDelete(currentMail)">
                <el-icon><Delete /></el-icon> 删除
              </el-button>
            </el-button-group>
          </div>
        </div>
      </template>
      <div class="mail-detail-body" v-if="currentMail">
        <div class="mail-meta card-box">
          <div class="meta-row">
            <div class="meta-left">
              <el-avatar :size="40" :style="{ background: currentMail.senderColor || '#409EFF' }">
                {{ (currentMail.senderName || '我').charAt(0) }}
              </el-avatar>
              <div class="meta-user">
                <div class="meta-name">
                  <b>{{ currentMail.senderName || '我' }}</b>
                  <span class="meta-email">&lt;{{ currentMail.senderEmail || 'me@company.com' }}&gt;</span>
                </div>
                <div class="meta-sub">
                  <span>发送时间：{{ currentMail.sendTime }}</span>
                </div>
              </div>
            </div>
          </div>

          <div class="meta-line mt-10">
            <span class="line-label">收件人：</span>
            <div class="line-content">
              <el-tag
                size="small"
                v-for="(t, i) in (currentMail.toList || [])"
                :key="i"
                effect="plain"
                class="addr-tag"
              >{{ t }}</el-tag>
            </div>
          </div>

          <div class="meta-line mt-10" v-if="currentMail.ccList && currentMail.ccList.length">
            <span class="line-label">抄送：</span>
            <div class="line-content">
              <el-tag
                size="small"
                v-for="(c, i) in currentMail.ccList"
                :key="i"
                effect="plain"
                type="warning"
                class="addr-tag"
              >{{ c }}</el-tag>
            </div>
          </div>
        </div>

        <div class="mail-content card-box mt-16" v-html="currentMail.content"></div>

        <div v-if="currentMail.attachments && currentMail.attachments.length" class="mail-attach card-box mt-16">
          <div class="attach-title">
            <el-icon><Paperclip /></el-icon> 附件 ({{ currentMail.attachments.length }})
          </div>
          <div class="attach-grid">
            <div class="attach-card" v-for="(a, i) in currentMail.attachments" :key="i">
              <div class="att-icon" :style="{ background: getAttachColor(a.type) }">
                <el-icon :size="26" color="#fff"><component :is="getAttachIcon(a.type)" /></el-icon>
              </div>
              <div class="att-info">
                <div class="att-name" :title="a.name">{{ a.name }}</div>
                <div class="att-size">{{ a.size }}</div>
              </div>
              <el-button link type="primary" class="att-btn">
                <el-icon><Download /></el-icon>
              </el-button>
            </div>
          </div>
        </div>
      </div>
    </el-drawer>

    <!-- 写邮件弹窗 -->
    <el-dialog v-model="composeVisible" :title="composeTitle" width="760px" top="5vh" destroy-on-close class="compose-dialog">
      <el-form :model="composeForm" :rules="composeRules" ref="composeFormRef" label-width="70px">
        <el-form-item label="发件人">
          <el-select v-model="composeForm.fromEmail" style="width:100%;">
            <el-option
              v-for="a in accounts"
              :key="a.id"
              :label="`${a.name} <${a.email}>`"
              :value="a.email"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="收件人" prop="toList">
          <el-select
            v-model="composeForm.toList"
            multiple
            filterable
            allow-create
            placeholder="输入邮箱或选择联系人"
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
  EditPen, Message, StarFilled, Delete, Search, Paperclip, Document, Share,
  Right, Download, UploadFilled, Promotion, Select, CircleCloseFilled,
  RefreshRight, Edit, Loading
} from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  mailPageApi, mailDetailApi, mailDeleteApi, mailSendApi,
  mailAccountListApi, mailAccountDefaultApi, mailContactsApi
} from '@/api/mail'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)
const currentUserName = computed(() => userStore.userInfo?.userName || userStore.userInfo?.nickname || '我')
const currentUserEmail = computed(() => userStore.userInfo?.companyEmail || userStore.userInfo?.email || '')

const loading = ref(false)
const allMails = ref([])
const searchKw = ref('')
const filterStatus = ref('all')
const currentMenu = ref('sent')
const currentAccount = ref(null)

const pagination = reactive({ current: 1, size: 10, total: 0 })
const selectedIds = ref([])
const checkAll = ref(false)
const indeterminate = ref(false)

const menuItems = computed(() => [
  { key: 'sent', label: '已发送', icon: Share },
  { key: 'draft', label: '草稿箱', icon: Document }
])

const accountColors = ['#409EFF', '#F56C6C', '#E6A23C', '#67C23A', '#A855F7']
const fallbackAccount = () => ({
  id: null,
  name: currentUserName.value || '工作邮箱',
  email: currentUserEmail.value || 'admin@company.com',
  isDefault: true,
  color: accountColors[0]
})
const accounts = ref([fallbackAccount()])
const selectedAccount = computed(() => accounts.value.find(a => a.id === currentAccount.value) || accounts.value[0])
// 当前选中账号地址：已发送列表只显示从该账号发出的邮件
const currentAccountEmail = computed(() => selectedAccount.value?.email || '')

const loadMailAccounts = async () => {
  try {
    const res = await mailAccountListApi(currentUserId.value)
    const rows = Array.isArray(res) ? res : (Array.isArray(res?.records) ? res.records : [])
    const configuredAccounts = rows.map((row, index) => ({
      id: row.mailNumberId ?? row.id,
      name: row.mailNumberDes || row.mailNumberType || '邮箱账号',
      email: row.mailNumberAccount || row.email || '',
      external: Number(row.external) === 1 || row.external === true,
      isDefault: Number(row.isDefault) === 1 || row.isDefault === true,
      color: accountColors[index % accountColors.length]
    })).filter(account => account.id != null && account.email)
    accounts.value = configuredAccounts.length ? configuredAccounts : [fallbackAccount()]
  } catch (_) {
    accounts.value = [fallbackAccount()]
  }
  // 进入页面默认选中公司邮箱（external=false，内置 id=0），没有公司邮箱再退回默认/第一个
  const company = accounts.value.find(account => !account.external)
  const preferred = company || accounts.value.find(account => account.isDefault) || accounts.value[0]
  currentAccount.value = preferred?.id ?? null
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
  // 切换账号后已发送列表同步刷新
  pagination.current = 1
  selectedIds.value = []
  await loadMails()
  ElMessage.success(`已切换邮箱账号：${account.email}`)
}

const contacts = ref([])
const toQuery = ref('')
const ccQuery = ref('')

// 部门归口由后端下发（deptName），这里只按部门顺序分组给下拉用；
// 关键字可匹配姓名 / 邮箱 / 部门名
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
  } catch (_) {
    contacts.value = []
  }
}

// 收件人：后端已拆成 {name,email,initial,color}（toViews），前端只渲染；老数据无 toViews 时退回 toList 文本
const displayReceivers = (row) => {
  const views = row.toViews || []
  if (views.length) return views.slice(0, 2)
  return (row.toList || []).slice(0, 2).map(text => {
    const matched = /^(.*?)\s*<([^>]+)>$/.exec(text)
    const name = matched ? matched[1].trim() : text
    const email = matched ? matched[2].trim() : text
    return { name, email, initial: (name || '?').charAt(0).toUpperCase(), color: '#409EFF' }
  })
}

// 列表由后端返回：文件夹归属、关键字、发送状态、分页全部在后端完成，前端直接渲染
const filteredMails = computed(() => allMails.value)

const loadMails = async () => {
  loading.value = true
  try {
    const params = {
      current: pagination.current,
      size: pagination.size,
      userId: currentUserId.value,
      type: currentMenu.value,
      keyword: searchKw.value?.trim() || undefined,
      sendStatus: filterStatus.value && filterStatus.value !== 'all' ? filterStatus.value : undefined,
      // 只显示从当前选中账号发出的邮件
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
  if (d.toDateString() === now.toDateString()) return t.slice(11, 16) + ' 今天'
  if (d.getFullYear() === now.getFullYear()) return `${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')} ${t.slice(11, 16)}`
  return t.slice(0, 16)
}

// 选择
const onSelectionChange = (val) => {
  selectedIds.value = val.map(v => v.id)
  checkAll.value = filteredMails.value.length > 0 && val.length === filteredMails.value.length
  indeterminate.value = val.length > 0 && val.length < filteredMails.value.length
}
const toggleCheckAll = (val) => {
  nextTick(() => {
    if (val) { selectedIds.value = filteredMails.value.map(m => m.id); indeterminate.value = false }
    else { selectedIds.value = []; indeterminate.value = false }
  })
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
      allMails.value = allMails.value.filter(m => m.id !== row.id)
      detailVisible.value = false
      ElMessage.success('删除成功')
    }).catch(() => {})
}

// Detail Drawer
const detailVisible = ref(false)
const currentMail = ref(null)
const openMailDetail = async (row) => {
  try {
    const res = await mailDetailApi(row.id, currentUserId.value)
    currentMail.value = res && res.id ? res : (res || row)
  } catch (e) {
    currentMail.value = row
  }
  detailVisible.value = true
}

const getAttachColor = (type) => {
  switch (type) {
    case 'img': return 'linear-gradient(135deg,#A18CD1,#FBC2EB)'
    case 'pdf': return 'linear-gradient(135deg,#f5576c,#F093FB)'
    case 'excel': return 'linear-gradient(135deg,#43e97b,#38f9d7)'
    case 'zip': return 'linear-gradient(135deg,#fa709a,#fee140)'
    default: return 'linear-gradient(135deg,#4facfe,#00f2fe)'
  }
}
const getAttachIcon = (type) => {
  switch (type) {
    case 'img': case 'pdf': case 'excel': case 'zip': default: return Document
  }
}

// 写邮件
const composeVisible = ref(false)
const composeMode = ref('new')
const composeTitle = computed(() => {
  if (composeMode.value === 'again') return '再次发送'
  if (composeMode.value === 'forward') return '转发邮件'
  if (composeMode.value === 'edit') return '编辑草稿'
  return '写邮件'
})
const composeFormRef = ref(null)
const defaultFromEmail = computed(() => accounts.value.find(a => a.id === currentAccount.value)?.email || currentUserEmail.value || 'zhangsan@company.com')
const composeForm = reactive({
  fromEmail: defaultFromEmail.value,
  toList: [], ccList: [], subject: '', content: '', uploadFiles: []
})
const composeRules = {
  toList: [{ required: true, message: '请输入收件人', trigger: 'change', type: 'array' }],
  subject: [{ required: true, message: '请输入主题', trigger: 'blur' }],
  content: [{ required: true, message: '请输入正文', trigger: 'blur' }]
}

const openCompose = (mail = null, mode = 'new') => {
  composeMode.value = mode
  if (mail && (mode === 'again' || mode === 'forward' || mode === 'edit')) {
    composeForm.fromEmail = mail.senderEmail || defaultFromEmail.value
    composeForm.toList = mode === 'forward' ? [] : [...(mail.toList || [])]
    composeForm.ccList = [...(mail.ccList || [])]
    composeForm.subject = mode === 'forward' ? `Fwd: ${mail.subject}` : mail.subject
    composeForm.content = (mail.content || '').replace(/<[^>]+>/g, '') || mail.preview || ''
  } else {
    composeForm.fromEmail = defaultFromEmail.value
    composeForm.toList = []
    composeForm.ccList = []
    composeForm.subject = ''
    composeForm.content = ''
  }
  composeForm.uploadFiles = []
  composeVisible.value = true
}

const onUploadFile = (_, list) => { composeForm.uploadFiles = list }
const onRemoveFile = (_, list) => { composeForm.uploadFiles = list }

const sendMail = async () => {
  await composeFormRef.value.validate()
  const payload = {
    inMailTitle: composeForm.subject,
    inMailContent: composeForm.content.replace(/\n/g, '<br>'),
    inMailPushUserId: currentUserId.value,
    inMailPushUserName: currentUserName.value,
    inMailPushState: 1,
    inMailStatus: 1,
    mailtype: 1,
    mailnumberId: selectedAccount.value?.id ?? null,
    fromEmail: composeForm.fromEmail || defaultFromEmail.value,
    toList: composeForm.toList,
    ccList: composeForm.ccList,
    reciverIds: composeForm.toList
  }
  try {
    await mailSendApi(payload)
    ElMessage.success('发送成功')
    composeVisible.value = false
    loadMails()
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
    fromEmail: composeForm.fromEmail || defaultFromEmail.value,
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
  // 账号地址是已发送列表的过滤条件，必须先选中公司邮箱再查邮件，否则首屏会用 fallback 账号查到空列表
  await loadMailAccounts()
  loadMails()
  loadContacts()
})
</script>

<style scoped lang="scss">
.mail-sent {
  .layout-wrap { display: flex; gap: 16px; }
  .side-left { width: 260px; flex-shrink: 0; }
  .w-full { width: 100%; }
  .ml-10 { margin-left: 10px; }
  .mb-16 { margin-bottom: 16px; }
  .mb-10 { margin-bottom: 10px; }
  .mt-10 { margin-top: 10px; }
  .mt-16 { margin-top: 16px; }

  .menu-list {
    .menu-item {
      display: flex; align-items: center; gap: 10px;
      padding: 10px 12px; border-radius: 6px; cursor: pointer;
      color: #606266; font-size: 14px; margin-bottom: 4px;
      transition: all .15s;
      &:hover { background: #f5f7fa; }
      &.active { background: #ecf5ff; color: #409EFF; font-weight: 500; }
    }
  }
  .section-title {
    font-size: 12px; color: #909399; margin: 0 4px 10px;
  }
  .account-section {
    .account-item {
      display: flex; align-items: center; gap: 10px;
      padding: 10px; border-radius: 6px; cursor: pointer; margin-bottom: 6px;
      transition: all .15s;
      &:hover { background: #f5f7fa; }
      &.active { background: #ecf5ff; }
      .acc-info {
        flex: 1; min-width: 0;
        .acc-name {
          display: flex;
          align-items: center;
          justify-content: space-between;
          gap: 8px;
          font-size: 14px; color: #303133; font-weight: 500;
          .name-text {
            flex: 1; min-width: 0;
            overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
          }
          .el-tag {
            flex-shrink: 0;
            min-width: 64px;
            text-align: center;
          }
        }
        .acc-email { font-size: 12px; color: #909399; margin-top: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
      }
      .default-tag { color: #E6A23C; font-size: 16px; }
    }
  }

  .side-right { flex: 1; min-width: 0; padding: 14px 16px; }
  .page-title {
    h3 { font-size: 18px; color: #303133; }
    .sub-text { color: #909399; font-size: 13px; }
  }
  .toolbar {
    display: flex; justify-content: space-between; align-items: center;
    padding: 12px 0; border-bottom: 1px solid #ebeef5; margin-bottom: 10px;
    .tl-left, .tl-right { display: flex; align-items: center; }
  }
  .mail-table { :deep(.el-table__row) { cursor: pointer; } }

  .receiver-cell {
    .receiver-list { display: flex; flex-wrap: nowrap; gap: 10px; overflow: hidden; }
    .receiver-person { display: flex; align-items: center; gap: 7px; min-width: 0; flex: 0 1 auto; }
    .receiver-avatar { flex: 0 0 30px; font-size: 13px; font-weight: 600; color: #fff; }
    .receiver-meta { display: flex; flex-direction: column; min-width: 0; line-height: 1.35; }
    .receiver-name { font-size: 13px; font-weight: 600; color: var(--el-text-color-primary); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .receiver-email { font-size: 11px; color: var(--oa-muted); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .receiver-more { align-self: center; font-size: 12px; color: var(--oa-muted); white-space: nowrap; }
  }
  .subject-cell {
    white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
    font-size: 14px; line-height: 1.5;
    .subject { color: var(--el-text-color-primary); font-weight: 600; }
    .preview { color: var(--oa-muted); font-weight: 400; }
    .subject-draft { margin-left: 8px; vertical-align: middle; }
  }

  /* Detail */
  .detail-header {
    width: 100%;
    .mail-subject-lg {
      font-size: 20px; font-weight: 600; color: #303133;
      margin-bottom: 14px; line-height: 1.4;
    }
    .header-tools { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
  }
  .mail-detail-body { padding: 0 4px; }
  .mail-meta {
    padding: 14px 18px;
    .meta-row { display: flex; align-items: center; }
    .meta-left { display: flex; align-items: center; gap: 12px; }
    .meta-user {
      .meta-name { font-size: 15px; color: #303133; }
      .meta-email { font-size: 13px; color: #909399; margin-left: 6px; font-weight: 400; }
      .meta-sub { margin-top: 4px; color: #909399; font-size: 13px; }
    }
    .meta-line {
      display: flex; align-items: flex-start;
      .line-label {
        width: 66px; color: #909399; font-size: 13px; flex-shrink: 0; padding-top: 2px;
      }
      .line-content { flex: 1; }
      .addr-tag { margin: 2px 6px 2px 0; }
    }
  }
  .mail-content {
    padding: 20px 24px;
    font-size: 14px; line-height: 1.9; color: #303133;
    :deep(p) { margin: 0 0 10px; }
    :deep(ul), :deep(ol) { padding-left: 20px; margin: 10px 0; }
  }
  .mail-attach {
    padding: 14px 18px;
    .attach-title { font-size: 14px; color: #606266; margin-bottom: 12px; display: flex; align-items: center; gap: 4px; }
    .attach-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(260px, 1fr)); gap: 10px; }
    .attach-card {
      display: flex; align-items: center; gap: 10px; padding: 10px 12px;
      border: 1px solid #ebeef5; border-radius: 6px; transition: all .15s;
      &:hover { border-color: #b3d8ff; background: #f5faff; }
      .att-icon { width: 46px; height: 46px; border-radius: 8px; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
      .att-info { flex: 1; min-width: 0; .att-name { font-size: 14px; color: #303133; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; } .att-size { font-size: 12px; color: #909399; margin-top: 3px; } }
      .att-btn { flex-shrink: 0; }
    }
  }
  .mail-textarea { :deep(.el-textarea__inner) { line-height: 1.9; font-size: 14px; } }
  :deep(.compose-dialog .el-dialog__body) { padding-top: 8px; }
}
</style>
