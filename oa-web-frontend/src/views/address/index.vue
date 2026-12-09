<template>
  <div class="page-container address-page">
    <!-- 顶部工具栏 -->
    <div class="card-box mb-16 address-toolbar">
      <div class="flex-between flex-wrap" style="gap: 12px;">
        <div class="search-area">
          <el-input
            v-model="searchKw"
            placeholder="搜索姓名、公司、职位、手机..."
            clearable
            style="width: 280px;"
            :prefix-icon="Search"
          />
          <el-select v-model="categoryId" placeholder="分类" style="width: 140px; margin-left: 10px;" clearable>
            <el-option v-for="c in categoryOptions" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
          <el-tabs v-model="ownerTab" class="no-pad-tabs ml-10" @tab-change="onTabChange">
            <el-tab-pane label="我创建的" name="mine" />
            <el-tab-pane label="分享给我的" name="shared" />
          </el-tabs>
        </div>
        <el-button type="primary" @click="openFormDialog()">
          <el-icon><Plus /></el-icon> 新增联系人
        </el-button>
      </div>
    </div>

    <!-- 主体：左公司分组 / 右联系人 -->
    <div class="address-layout" v-loading="loading">
      <!-- 左栏：公司分组 -->
      <div class="company-pane card-box">
        <div class="cp-head">
          <el-icon><OfficeBuilding /></el-icon> 公司 / 分组
          <el-button link type="primary" size="small" style="margin-left:auto;" @click="openCompanyDialog()">
            <el-icon><Plus /></el-icon> 新建
          </el-button>
        </div>
        <div
          v-for="g in companyGroups"
          :key="g.key"
          class="company-item"
          :class="{ active: selectedCompany === g.key }"
          @click="selectedCompany = g.key"
        >
          <el-icon class="ci-icon" :color="g.companyId == null ? '#E6A23C' : '#409EFF'">
            <User v-if="g.companyId == null" />
            <OfficeBuilding v-else />
          </el-icon>
          <span class="ci-body">
            <span class="ci-name" :title="g.name">{{ g.name }}</span>
            <span v-if="g.industry" class="ci-industry">{{ g.industry }}</span>
          </span>
          <span class="ci-count">{{ g.items.length }}</span>
          <el-icon v-if="g.companyId != null" class="ci-edit" title="编辑公司" @click.stop="openCompanyDialog(g)">
            <Edit />
          </el-icon>
        </div>
        <el-empty v-if="!companyGroups.length && !loadError" :image-size="60" description="还没有公司，点击上方新建" />
      </div>

      <!-- 右栏：联系人卡片 -->
      <div class="contacts-pane">
        <div class="pane-head card-box">
          <span class="ph-name">{{ currentGroupName }}</span>
          <el-tag v-if="currentGroupIndustry" size="small" effect="plain" type="info">{{ currentGroupIndustry }}</el-tag>
          <span class="ph-count">{{ currentContacts.length }} 位联系人</span>
        </div>

        <div v-if="loadError" class="card-box load-error">
          <el-empty :image-size="72" description="通讯录加载失败">
            <el-button type="primary" @click="loadAddress">重新加载</el-button>
          </el-empty>
        </div>

        <div v-else-if="currentContacts.length" class="card-grid">
          <div
            v-for="a in currentContacts"
            :key="a.id"
            class="addr-card card-box"
            :style="{ '--card-color': a.avatarColor || '#409EFF' }"
          >
            <div class="ac-head">
              <el-avatar :size="56" :style="{ background: a.avatarColor || '#409EFF' }" :src="a.avatar || ''">
                {{ (a.name || '?').charAt(0) }}
              </el-avatar>
              <div class="ac-info">
                <div class="ac-name">
                  {{ a.name }}
                  <el-tag size="small" type="warning" effect="plain" v-if="a.categoryName" style="margin-left:6px;">
                    {{ a.categoryName }}
                  </el-tag>
                </div>
                <div class="ac-company" v-if="isSearching" :title="a.company">{{ a.company || '个人联系人' }}</div>
                <div class="ac-position" :title="a.position">{{ a.position || '—' }}</div>
              </div>
            </div>

            <div class="ac-detail">
              <div class="detail-row" v-if="a.mobile">
                <el-icon color="#409EFF"><PhoneFilled /></el-icon>
                <a class="dr-link" :href="`tel:${a.mobile}`">{{ a.mobile }}</a>
              </div>
              <div class="detail-row" v-if="a.phone">
                <el-icon color="#67C23A"><Phone /></el-icon>
                <a class="dr-link" :href="`tel:${a.phone}`">{{ a.phone }}</a>
              </div>
              <div class="detail-row" v-if="a.email">
                <el-icon color="#E6A23C"><Message /></el-icon>
                <a class="dr-link" :href="`mailto:${a.email}`">{{ a.email }}</a>
              </div>
              <div class="detail-row" v-if="a.address">
                <el-icon color="#A855F7"><LocationFilled /></el-icon>
                <span class="dr-addr" :title="a.address">{{ a.address }}</span>
              </div>
              <div class="detail-row" v-if="a.remark">
                <el-icon color="#909399"><EditPen /></el-icon>
                <span class="dr-addr" :title="a.remark">{{ a.remark }}</span>
              </div>
            </div>

            <div class="ac-footer">
              <a v-if="a.mobile" class="mini-op" :href="`tel:${a.mobile}`" title="拨打手机">
                <el-icon><PhoneFilled /></el-icon> 电话
              </a>
              <a v-if="a.email" class="mini-op" :href="`mailto:${a.email}`" title="发送邮件">
                <el-icon><Message /></el-icon> 邮件
              </a>
              <el-dropdown trigger="click" @command="(cmd) => handleCardOp(cmd, a)" v-if="canEdit(a)">
                <el-button link size="small">
                  更多 <el-icon><ArrowDown /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="detail">详情</el-dropdown-item>
                    <el-dropdown-item command="edit">编辑</el-dropdown-item>
                    <el-dropdown-item command="share">分享</el-dropdown-item>
                    <el-dropdown-item command="shareRecords">分享记录</el-dropdown-item>
                    <el-dropdown-item command="delete" divided>删除</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </div>
        </div>
        <el-empty v-else class="card-box" description="该公司暂无联系人，点击右上角新增~" />
      </div>
    </div>

    <!-- 新增/编辑/详情 弹窗 -->
    <el-dialog
      v-model="formVisible"
      :title="formModeTitle"
      width="640px"
      destroy-on-close
    >
      <el-form
        :model="addrForm"
        :rules="addrRules"
        ref="addrFormRef"
        label-width="90px"
        :disabled="formMode === 'detail'"
      >
        <el-row :gutter="16">
          <el-col :span="8" class="avatar-col">
            <div class="avatar-uploader" :class="{ 'is-readonly': formMode === 'detail' }">
              <el-upload
                :show-file-list="false"
                :before-upload="beforeAvatarUpload"
                :http-request="customAvatarUpload"
                accept="image/*"
              >
                <div class="avatar-box" :style="{ background: addrForm.avatarColor }">
                  <img v-if="addrForm.avatar && !avatarLoading" :src="addrForm.avatar" alt="" />
                  <el-icon v-else-if="!avatarLoading" :size="36" color="#fff"><User /></el-icon>
                  <el-icon v-else :size="36" color="#fff" class="is-loading"><Loading /></el-icon>
                </div>
              </el-upload>
              <div class="avatar-tip" v-if="formMode !== 'detail'">点击上传头像</div>
            </div>
          </el-col>
          <el-col :span="16">
            <el-form-item label="姓名" prop="name">
              <el-input v-model="addrForm.name" placeholder="请输入姓名" maxlength="20" />
            </el-form-item>
            <el-form-item label="性别" prop="gender">
              <el-radio-group v-model="addrForm.gender">
                <el-radio :value="1">男</el-radio>
                <el-radio :value="2">女</el-radio>
                <el-radio :value="0">保密</el-radio>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="分类" prop="categoryId">
              <el-select v-model="addrForm.categoryId" placeholder="请选择分类" style="width:100%;" clearable>
                <el-option v-for="c in categoryOptions" :key="c.id" :label="c.name" :value="c.id" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>

        <el-divider />

        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="手机号" prop="mobile">
              <el-input v-model="addrForm.mobile" placeholder="请输入手机号" maxlength="11" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="公司电话">
              <el-input v-model="addrForm.phone" placeholder="如：010-12345678" maxlength="20" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="邮箱" prop="email">
              <el-input v-model="addrForm.email" placeholder="name@example.com" maxlength="60" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="公司">
              <el-select
                v-model="addrForm.companyId"
                filterable
                allow-create
                default-first-option
                clearable
                placeholder="选择公司或输入新公司名"
                style="width:100%;"
              >
                <el-option v-for="c in companies" :key="c.companyId" :label="c.companyName" :value="c.companyId">
                  <span>{{ c.companyName }}</span>
                  <span style="margin-left:auto;color:#909399;font-size:12px;">{{ c.industry || '未设类型' }}</span>
                </el-option>
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24" v-if="formMode !== 'detail' && isCompanyName(addrForm.companyId)">
            <el-form-item label="公司类型">
              <el-select v-model="newCompanyIndustry" placeholder="为新公司选择类型（可选）" style="width:100%;" clearable>
                <el-option v-for="t in INDUSTRY_OPTIONS" :key="t" :label="t" :value="t" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="职位">
              <el-input v-model="addrForm.position" placeholder="职位，如：前端工程师" maxlength="30" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="地址">
              <el-input v-model="addrForm.address" placeholder="详细地址" maxlength="200" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="备注">
              <el-input v-model="addrForm.remark" type="textarea" :rows="3" maxlength="200" show-word-limit />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">{{ formMode === 'detail' ? '关闭' : '取消' }}</el-button>
        <el-button v-if="formMode !== 'detail'" type="primary" @click="submitForm">确定</el-button>
      </template>
    </el-dialog>

    <!-- 公司 新建/编辑 弹窗 -->
    <el-dialog v-model="compVisible" :title="compMode === 'add' ? '新建公司' : '编辑公司'" width="480px" destroy-on-close>
      <el-form :model="compForm" label-width="90px">
        <el-form-item label="公司名称" required>
          <el-input v-model="compForm.companyName" placeholder="如：北京某某软件开发有限公司" maxlength="100" />
        </el-form-item>
        <el-form-item label="公司类型">
          <el-select v-model="compForm.industry" placeholder="如：软件开发公司" style="width:100%;" clearable filterable allow-create>
            <el-option v-for="t in INDUSTRY_OPTIONS" :key="t" :label="t" :value="t" />
          </el-select>
        </el-form-item>
        <el-form-item label="公司地址">
          <el-input v-model="compForm.address" maxlength="200" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="compForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button v-if="compMode === 'edit'" type="danger" plain @click="handleCompanyDelete">删除公司</el-button>
        <el-button @click="compVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCompany">保存</el-button>
      </template>
    </el-dialog>

    <!-- 分享弹窗 -->
    <el-dialog v-model="shareVisible" title="分享联系人" width="520px" destroy-on-close>
      <div class="mb-10">
        当前联系人：
        <el-tag type="primary" effect="plain" size="default">
          {{ shareTarget?.name }} · {{ shareTarget?.company || '个人联系人' }}
        </el-tag>
      </div>
      <el-form label-width="90px">
        <el-form-item label="分享给用户">
          <el-select
            v-model="shareUserIds"
            multiple
            filterable
            :loading="shareUsersLoading"
            placeholder="请选择要分享的用户（可多选）"
            style="width:100%;"
          >
            <el-option v-for="u in userOptions" :key="u.id" :label="`${u.nickname || u.username}（${u.deptName}）`" :value="u.id">
              <div style="display:flex;align-items:center;gap:8px;">
                <el-avatar :size="24">{{ (u.nickname || u.username).charAt(0) }}</el-avatar>
                <span>{{ u.nickname || u.username }}</span>
                <span style="margin-left:auto;color:#909399;font-size:12px;">{{ u.deptName }}</span>
              </div>
            </el-option>
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="shareVisible = false">取消</el-button>
        <el-button type="primary" @click="submitShare">确定分享</el-button>
      </template>
    </el-dialog>

    <!-- 分享记录 Drawer -->
    <el-drawer v-model="recordsVisible" title="分享记录" size="420px" destroy-on-close>
      <div class="mb-10">
        <b>{{ recordsTarget?.name }}</b> 的分享记录
      </div>
      <div v-if="shareRecords.length" class="record-list">
        <div v-for="(r, i) in shareRecords" :key="i" class="record-item card-box">
          <div class="ri-head">
            <el-avatar :size="32" style="background:#67C23A;">
              {{ (r.shareUserName || '?').charAt(0) }}
            </el-avatar>
            <div class="ri-info">
              <div class="ri-name">{{ r.shareUserName }}</div>
              <div class="ri-time">分享于 {{ r.createTime }}</div>
            </div>
            <el-button link type="danger" @click="cancelShare(r)">
              <el-icon><Close /></el-icon> 取消分享
            </el-button>
          </div>
        </div>
      </div>
      <el-empty v-else description="暂无分享记录" />
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Search, Plus, PhoneFilled, Phone, Message, LocationFilled, EditPen, Edit,
  ArrowDown, User, Loading, Close, OfficeBuilding
} from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  addressPageApi, addressListApi, addressAddApi, addressUpdateApi, addressDeleteApi,
  addressSharedToApi, addressShareApi, addressShareRecordsApi, addressCancelShareApi,
  companyListApi, companyAddApi, companyUpdateApi, companyDeleteApi
} from '@/api/address'
import { workspaceUsersApi } from '@/api/system'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)

const loading = ref(false)
const loadError = ref(false)
const searchKw = ref('')
const categoryId = ref(null)
const ownerTab = ref('mine')
const allAddress = ref([])
const avatarLoading = ref(false)

// ===== 公司（aoa_company）=====
const INDUSTRY_OPTIONS = [
  '软件开发公司', '互联网公司', '硬件/设备公司', '贸易销售公司', '咨询服务公司',
  '物流运输公司', '金融服务公司', '教育培训公司', '制造企业', '文化传媒公司', '其他'
]
const companies = ref([])
const loadCompanies = async () => {
  try {
    const res = await companyListApi()
    companies.value = Array.isArray(res) ? res : (Array.isArray(res?.records) ? res.records : [])
  } catch (e) {
    companies.value = []
  }
}
const isCompanyName = (v) => typeof v === 'string' && v.trim() !== ''

// 归一化：后端 Address 返回 directorName/directorPhone/directorNumber/directorEmail/directorCompany 等字段
const normalizeRows = (list) => {
  if (!Array.isArray(list)) return []
  return list.map(raw => {
    const r = raw || {}
    const id = r.id ?? r.addressId ?? r.directorId ?? r.contactId ?? null
    const name = r.name ?? r.directorName ?? r.contactName ?? ''
    const mobile = r.mobile ?? (r.directorPhone != null ? String(r.directorPhone) : '') ?? ''
    const phone = r.phone ?? (r.directorNumber != null ? String(r.directorNumber) : '') ?? r.telephone ?? ''
    const email = r.email ?? r.directorEmail ?? ''
    const company = (r.company ?? r.directorCompany ?? '').trim()
    const companyId = r.companyId ?? r.directorCompanyId ?? null
    const address = r.address ?? r.directorAddress ?? ''
    const position = r.position ?? r.directorPosition ?? ''
    const categoryId = r.categoryId ?? r.typeId ?? r.catelogId ?? null
    const categoryName = r.categoryName ?? r.typeName ?? r.catelogName ?? (categoryOptions.find(c => c.id === Number(categoryId))?.name || '')
    const directorUserId = r.directorUserId ?? r.userId ?? r.creatorId ?? r.ownerId ?? null
    const isSharedToMe = r.isShared === true || (r.shareUserId != null && String(r.shareUserId) === String(currentUserId.value))
    let createdByMe = r.createdByMe
    if (createdByMe == null) {
      createdByMe = directorUserId != null ? String(directorUserId) === String(currentUserId.value) : (ownerTab.value === 'mine')
    }
    if (isSharedToMe) createdByMe = false
    const avatarColor = r.avatarColor ?? r.color ?? (['#409EFF','#67C23A','#E6A23C','#F56C6C','#909399','#A855F7','#06B6D4','#F97316','#14b8a6','#84cc16'][(String(name).charCodeAt(0)||0) % 10])
    return {
      ...r,
      id, addressId: id, directorId: id,
      name, mobile, phone, email, company, companyId, address, position,
      categoryId, categoryName,
      createdByMe, avatarColor,
      gender: r.gender ?? 0,
      remark: r.remark ?? '',
      avatar: r.avatar ?? ''
    }
  })
}

const categoryOptions = [
  { id: 1, name: '同事' },
  { id: 2, name: '客户' },
  { id: 3, name: '合作伙伴' },
  { id: 4, name: '家人朋友' },
  { id: 5, name: '其他' }
]

const userOptions = ref([])
const shareUsersLoading = ref(false)

const loadShareUsers = async () => {
  shareUsersLoading.value = true
  try {
    const res = await workspaceUsersApi()
    const raw = res?.members || res?.records || res || []
    const rows = Array.isArray(raw) ? raw : (Array.isArray(res?.data?.members) ? res.data.members : [])
    userOptions.value = rows
      .map(row => ({
        id: row.userId ?? row.user_id ?? row.id,
        username: row.userName ?? row.user_name ?? '',
        nickname: row.userRealname ?? row.user_realname ?? row.realName ?? '',
        deptName: row.deptName ?? row.dept_name ?? ''
      }))
      .filter(user => user.id != null && String(user.id) !== String(currentUserId.value))
  } catch (e) {
    userOptions.value = []
    ElMessage.error('无法获取数据库用户，暂时不能分享联系人')
  } finally {
    shareUsersLoading.value = false
  }
}

// 姓名首字母（提交给后端 pinyin 字段）
const pyMap = {
  '陈': 'C', '李': 'L', '王': 'W', '张': 'Z', '赵': 'Z', '孙': 'S', '周': 'Z',
  '吴': 'W', '郑': 'Z', '刘': 'L', '钱': 'Q', '冯': 'F', '蒋': 'J', '沈': 'S',
  '韩': 'H', '杨': 'Y', '朱': 'Z', '秦': 'Q', '林': 'L', '何': 'H', '高': 'G',
  '马': 'M'
}
const getPy = (name) => {
  if (!name) return '#'
  const first = name.charAt(0).toUpperCase()
  if (/[A-Z]/.test(first)) return first
  return pyMap[first] || '#'
}

const isSearching = computed(() => !!searchKw.value.trim())

// 过滤（tab / 分类 / 关键词）
const filteredList = computed(() => {
  let list = allAddress.value
  list = ownerTab.value === 'mine' ? list.filter(a => a.createdByMe) : list.filter(a => !a.createdByMe)
  if (categoryId.value) list = list.filter(a => a.categoryId === categoryId.value)
  if (searchKw.value.trim()) {
    const kw = searchKw.value.trim().toLowerCase()
    list = list.filter(a =>
      (a.name || '').toLowerCase().includes(kw) ||
      (a.company || '').toLowerCase().includes(kw) ||
      (a.position || '').toLowerCase().includes(kw) ||
      (a.mobile || '').includes(kw) ||
      (a.email || '').toLowerCase().includes(kw)
    )
  }
  return list
})

// 按公司分组：以公司表（aoa_company）为框架，联系人按 companyId 归组；无关联的归「未分组联系人」
const companyGroups = computed(() => {
  const byId = new Map()
  const ungrouped = []
  filteredList.value.forEach(a => {
    if (a.companyId != null) {
      if (!byId.has(a.companyId)) byId.set(a.companyId, [])
      byId.get(a.companyId).push(a)
    } else {
      ungrouped.push(a)
    }
  })
  // 只展示当前用户在当前 Tab 下有联系人的公司（全量公司表仍保留给新增/管理弹窗用）
  const groups = companies.value
    .filter(c => byId.has(c.companyId))
    .map(c => ({
    key: 'c' + c.companyId,
    companyId: c.companyId,
    name: c.companyName,
    industry: c.industry || '',
    items: (byId.get(c.companyId) || []).sort((x, y) => String(x.name).localeCompare(String(y.name), 'zh'))
  }))
  if (ungrouped.length) {
    groups.push({ key: '__ungrouped__', companyId: null, name: '未分组联系人', industry: '', items: ungrouped })
  }
  return groups
})

const selectedCompany = ref('')
// 数据/tab/搜索变化后，选中的公司不在列表里就回落到第一个
const validCompany = computed(() =>
  companyGroups.value.some(g => g.key === selectedCompany.value) ? selectedCompany.value : (companyGroups.value[0]?.key || '')
)
const currentContacts = computed(() => {
  // 搜索时跨公司展示全部匹配；平时只看选中公司
  if (isSearching.value) return filteredList.value
  return companyGroups.value.find(g => g.key === validCompany.value)?.items || []
})
const currentGroupName = computed(() =>
  isSearching.value ? `搜索「${searchKw.value.trim()}」` : (companyGroups.value.find(g => g.key === validCompany.value)?.name || '联系人')
)
const currentGroupIndustry = computed(() =>
  companyGroups.value.find(g => g.key === validCompany.value)?.industry || ''
)

const canEdit = (a) => a.createdByMe !== false
const handleCardOp = (cmd, a) => {
  switch (cmd) {
    case 'detail': openFormDialog(a, 'detail'); break
    case 'edit': openFormDialog(a, 'edit'); break
    case 'share': openShareDialog(a); break
    case 'shareRecords': openShareRecords(a); break
    case 'delete': handleDelete(a); break
  }
}

const onTabChange = () => {
  selectedCompany.value = ''
  loadAddress()
}

const loadAddress = async () => {
  loading.value = true
  loadError.value = false
  try {
    // 两个 tab 分别走不同接口：mine = 我创建的 list(userId); shared = sharedTo(shareUserId)
    let res = null
    if (ownerTab.value === 'mine') {
      try {
        res = await addressListApi(currentUserId.value)
      } catch (_) { res = null }
      if (!res || (!Array.isArray(res) && !res?.records)) {
        try {
          res = await addressPageApi({ current: 1, size: 500, userId: currentUserId.value })
        } catch (_) { res = null }
      }
    } else {
      try {
        res = await addressSharedToApi(currentUserId.value)
      } catch (_) { res = null }
      if (!res || (!Array.isArray(res) && !res?.records)) {
        try {
          res = await addressPageApi({ current: 1, size: 500, userId: currentUserId.value, owner: 'shared' })
        } catch (_) { res = null }
      }
    }
    if (res && Array.isArray(res.records)) {
      allAddress.value = normalizeRows(res.records)
    } else if (Array.isArray(res)) {
      allAddress.value = normalizeRows(res)
    } else {
      // 两条路径都失败：明确报错 + 可重试，不再用假数据顶上
      loadError.value = true
      allAddress.value = []
    }
  } catch (e) {
    loadError.value = true
    allAddress.value = []
  } finally {
    loading.value = false
  }
}

const handleDelete = async (a) => {
  try {
    await ElMessageBox.confirm(`确定删除联系人【${a.name}】吗？`, '提示', { type: 'warning' })
  } catch { return }
  try {
    await addressDeleteApi(a.id)
    allAddress.value = allAddress.value.filter(x => x.id !== a.id)
    ElMessage.success('删除成功')
  } catch (e) {
    ElMessage.error(e?.message || '删除失败，请稍后重试')
  }
}

// 表单弹窗
const formVisible = ref(false)
const formMode = ref('add') // add / edit / detail
const formModeTitle = computed(() => formMode.value === 'add' ? '新增联系人' : formMode.value === 'edit' ? '编辑联系人' : '联系人详情')
const addrFormRef = ref(null)
const avatarColors = ['#409EFF', '#67C23A', '#E6A23C', '#F56C6C', '#909399', '#A855F7', '#06B6D4', '#F97316', '#14b8a6', '#84cc16']
const addrForm = reactive({
  id: null, name: '', gender: 1, categoryId: null,
  mobile: '', phone: '', email: '', companyId: null, position: '',
  address: '', remark: '', avatar: '', avatarColor: avatarColors[0]
})
const newCompanyIndustry = ref('')
const addrRules = {
  name: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  mobile: [{ required: true, message: '请输入手机号', trigger: 'blur' }, { pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确', trigger: 'blur' }],
  email: [{ type: 'email', message: '邮箱格式不正确', trigger: 'blur' }]
}

const openFormDialog = (row = null, mode = 'add') => {
  formMode.value = row ? (mode === 'edit' ? 'edit' : mode === 'detail' ? 'detail' : 'edit') : 'add'
  newCompanyIndustry.value = ''
  if (row) {
    Object.assign(addrForm, {
      id: row.id, name: row.name, gender: row.gender ?? 1, categoryId: row.categoryId || null,
      mobile: row.mobile || '', phone: row.phone || '', email: row.email || '',
      companyId: row.companyId ?? null, position: row.position || '', address: row.address || '',
      remark: row.remark || '', avatar: row.avatar || '', avatarColor: row.avatarColor || '#409EFF'
    })
  } else {
    // 新增时默认带入当前所在公司
    const cur = companyGroups.value.find(g => g.key === validCompany.value)
    Object.assign(addrForm, {
      id: null, name: '', gender: 1, categoryId: categoryId.value || null,
      mobile: '', phone: '', email: '',
      companyId: (cur && cur.companyId != null && !isSearching.value) ? cur.companyId : null,
      position: '', address: '', remark: '', avatar: '',
      avatarColor: avatarColors[Math.floor(Math.random() * avatarColors.length)]
    })
  }
  formVisible.value = true
}

const beforeAvatarUpload = (file) => {
  const ok = file.type.startsWith('image/')
  if (!ok) ElMessage.warning('请上传图片文件')
  return ok
}
const customAvatarUpload = (options) => {
  avatarLoading.value = true
  const reader = new FileReader()
  reader.onload = (e) => {
    setTimeout(() => {
      addrForm.avatar = e.target.result
      avatarLoading.value = false
      ElMessage.success('头像上传成功')
    }, 600)
  }
  reader.readAsDataURL(options.file)
}

const submitForm = async () => {
  await addrFormRef.value.validate()
  // 公司解析：数字 id = 公司表已有；输入的新名字 = 自动建档（可带类型），保证联系人一定挂到公司实体上
  const resolveCompany = async () => {
    const v = addrForm.companyId
    if (v == null || v === '') return { id: null, name: '' }
    const id = Number(v)
    if (Number.isInteger(id) && id > 0) {
      const c = companies.value.find(x => x.companyId === id)
      if (c) return { id, name: c.companyName }
    }
    const name = String(v).trim()
    if (!name) return { id: null, name: '' }
    const exist = companies.value.find(x => x.companyName === name)
    if (exist) return { id: exist.companyId, name: exist.companyName }
    const newId = await companyAddApi({ companyName: name, industry: newCompanyIndustry.value || null, userId: currentUserId.value })
    await loadCompanies()
    return { id: newId, name }
  }
  const comp = await resolveCompany()
  // 后端 Address 实体接受 directorName/directorPhone/directorNumber/directorEmail/directorCompany 等
  const payload = {
    directorId: addrForm.id,
    directorName: addrForm.name,
    directorPhone: addrForm.mobile ? Number(String(addrForm.mobile).replace(/\D/g, '')) || null : null,
    directorNumber: addrForm.phone ? Number(String(addrForm.phone).replace(/\D/g, '')) || null : null,
    directorEmail: addrForm.email,
    directorCompanyId: comp.id,
    directorCompany: comp.name,
    directorAddress: addrForm.address,
    directorUserId: currentUserId.value,
    pinyin: addrForm.name ? getPy(addrForm.name) : '#',
    position: addrForm.position,
    remark: addrForm.remark,
    gender: addrForm.gender,
    categoryId: addrForm.categoryId
  }
  try {
    if (formMode.value === 'add') {
      await addressAddApi(payload)
      await Promise.all([loadAddress(), loadCompanies()])
      ElMessage.success('新增成功')
    } else {
      await addressUpdateApi(payload)
      await Promise.all([loadAddress(), loadCompanies()])
      ElMessage.success('修改成功')
    }
    formVisible.value = false
  } catch (e) {
    ElMessage.error(e?.message || (formMode.value === 'add' ? '新增失败' : '修改失败'))
  }
}

// ===== 公司新建/编辑 =====
const compVisible = ref(false)
const compMode = ref('add')
const compForm = reactive({ companyId: null, companyName: '', industry: '', address: '', remark: '' })
const openCompanyDialog = (c = null) => {
  compMode.value = c ? 'edit' : 'add'
  Object.assign(compForm, {
    companyId: c?.companyId ?? null,
    companyName: c?.name || c?.companyName || '',
    industry: c?.industry || '',
    address: c?.address || '',
    remark: c?.remark || ''
  })
  compVisible.value = true
}
const submitCompany = async () => {
  if (!compForm.companyName.trim()) return ElMessage.warning('请输入公司名称')
  try {
    if (compMode.value === 'add') {
      await companyAddApi({ ...compForm, userId: currentUserId.value })
      ElMessage.success('公司已创建')
    } else {
      await companyUpdateApi(compForm)
      ElMessage.success('公司已更新')
    }
    compVisible.value = false
    await loadCompanies()
  } catch (e) {
    ElMessage.error(e?.message || '保存失败')
  }
}
const handleCompanyDelete = async () => {
  try {
    await ElMessageBox.confirm(
      `删除公司【${compForm.companyName}】后，其联系人会保留并变为「未分组联系人」。确定删除？`,
      '删除公司', { type: 'warning' }
    )
  } catch { return }
  try {
    await companyDeleteApi(compForm.companyId)
    ElMessage.success('公司已删除')
    compVisible.value = false
    selectedCompany.value = ''
    await Promise.all([loadCompanies(), loadAddress()])
  } catch (e) {
    ElMessage.error(e?.message || '删除失败')
  }
}

// 分享弹窗
const shareVisible = ref(false)
const shareTarget = ref(null)
const shareUserIds = ref([])
const openShareDialog = async (a) => {
  shareTarget.value = a
  shareUserIds.value = []
  shareVisible.value = true
  await loadShareUsers()
}
const submitShare = async () => {
  if (!shareUserIds.value.length) return ElMessage.warning('请至少选择一位用户')
  if (!shareTarget.value?.id) return ElMessage.error('联系人信息无效，无法分享')
  try {
    for (const uid of shareUserIds.value) {
      await addressShareApi(shareTarget.value.id, uid, currentUserId.value)
    }
    ElMessage.success(`已分享给 ${shareUserIds.value.length} 位用户`)
  } catch (e) {
    return
  }
  shareVisible.value = false
}

// 分享记录
const recordsVisible = ref(false)
const recordsTarget = ref(null)
const shareRecords = ref([])
const normalizeShareRecords = (list) => {
  if (!Array.isArray(list)) return []
  return list.map(raw => {
    const r = raw || {}
    const id = r.id ?? r.directorUsersId ?? Date.now() + Math.random()
    const shareUserId = r.shareUserId ?? r.targetId ?? r.userId ?? null
    const shareUserName = r.shareUserName ?? r.userName ?? r.nickname ?? (shareUserId ? ('用户' + shareUserId) : '')
    const createTime = r.createTime ?? r.shareTime ?? r.handleTime ?? ''
    return { ...r, id, shareUserId, shareUserName, createTime }
  })
}
const openShareRecords = async (a) => {
  recordsTarget.value = a
  try {
    const res = await addressShareRecordsApi(a.id)
    shareRecords.value = normalizeShareRecords(Array.isArray(res) ? res : (Array.isArray(res?.records) ? res.records : []))
    if (!shareRecords.value.length && res == null) throw new Error('empty')
  } catch (e) {
    shareRecords.value = []
    ElMessage.error('分享记录加载失败')
  }
  recordsVisible.value = true
}
const cancelShare = async (r) => {
  try {
    await ElMessageBox.confirm(`确定取消对【${r.shareUserName}】的分享吗？`, '提示', { type: 'warning' })
  } catch { return }
  try {
    await addressCancelShareApi(recordsTarget.value.id, r.shareUserId)
    shareRecords.value = shareRecords.value.filter(x => x.id !== r.id)
    ElMessage.success('已取消分享')
  } catch (e) {
    ElMessage.error(e?.message || '取消分享失败')
  }
}

onMounted(() => {
  loadCompanies()
  loadAddress()
})
</script>

<style scoped lang="scss">
.address-toolbar {
  padding-bottom: 4px;
}

/* 两栏布局：左公司树 260px，右联系人自适应 */
.address-layout {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}
.company-pane {
  width: 260px;
  flex-shrink: 0;
  padding: 10px;
  max-height: calc(100vh - 260px);
  overflow-y: auto;
}
.cp-head {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px 12px;
  font-size: 13px;
  font-weight: 600;
  color: var(--oa-muted);
  border-bottom: 1px solid var(--oa-border);
  margin-bottom: 6px;
}
.company-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 10px;
  border-radius: 4px;
  cursor: pointer;
  color: var(--oa-text);
  &:hover { background: var(--oa-hover); }
  &.active {
    background: color-mix(in srgb, var(--oa-primary) 14%, transparent);
    color: var(--oa-primary);
    .ci-count { color: var(--oa-primary); }
  }
}
.ci-icon { flex-shrink: 0; }
.ci-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.ci-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 14px;
}
.ci-industry {
  font-size: 11.5px;
  color: var(--oa-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ci-count { font-size: 12px; color: var(--oa-muted); }
.ci-edit {
  flex-shrink: 0;
  opacity: 0;
  transition: opacity .15s;
  color: var(--oa-muted);
  &:hover { color: var(--oa-primary); }
}
.company-item:hover .ci-edit { opacity: 1; }

.contacts-pane { flex: 1; min-width: 0; }
.pane-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  padding: 12px 16px;
  margin-bottom: 14px;
}
.ph-name { font-size: 15px; font-weight: 600; color: var(--oa-text); }
.ph-count { font-size: 12.5px; color: var(--oa-muted); }
.load-error { padding: 24px 0; }

.card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 14px;
}
.addr-card {
  position: relative;
  border-top: 3px solid var(--card-color, #409EFF);
  padding: 16px;
}
.ac-head {
  display: flex;
  gap: 12px;
  margin-bottom: 12px;
}
.ac-info { min-width: 0; }
.ac-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--oa-text);
  display: flex;
  align-items: center;
  flex-wrap: wrap;
}
.ac-company {
  font-size: 13px;
  color: var(--oa-primary);
  margin-top: 2px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ac-position {
  font-size: 12.5px;
  color: var(--oa-muted);
  margin-top: 2px;
}
.ac-detail {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-top: 10px;
  border-top: 1px dashed var(--oa-border);
}
.detail-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--oa-text);
  min-width: 0;
  .el-icon { flex-shrink: 0; }
}
.dr-link {
  color: var(--oa-text);
  text-decoration: none;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  &:hover { color: var(--oa-primary); }
}
.dr-addr {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.ac-footer {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px solid var(--oa-border);
}
.mini-op {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  color: var(--oa-primary);
  text-decoration: none;
  &:hover { opacity: .8; }
}

.avatar-col { text-align: center; }
.avatar-uploader {
  display: inline-block;
  cursor: pointer;
  &.is-readonly { cursor: default; }
}
.avatar-box {
  width: 88px;
  height: 88px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  img { width: 100%; height: 100%; object-fit: cover; }
}
.avatar-tip {
  margin-top: 6px;
  font-size: 12px;
  color: var(--oa-muted);
}

.record-list { display: flex; flex-direction: column; gap: 10px; }
.record-item { padding: 10px 12px; }
.ri-head { display: flex; align-items: center; gap: 10px; }
.ri-info { flex: 1; }
.ri-name { font-size: 14px; color: var(--oa-text); }
.ri-time { font-size: 12px; color: var(--oa-muted); margin-top: 2px; }

@media (max-width: 900px) {
  .address-layout { flex-direction: column; }
  .company-pane { width: 100%; max-height: 200px; }
}
</style>
