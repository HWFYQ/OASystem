<template>
  <div class="page-container discuss-page">
    <!-- 顶部工具栏 -->
    <div class="card-box mb-16 discuss-toolbar">
      <div class="flex-between flex-wrap" style="gap: 12px;">
        <div class="search-area">
          <el-input
            v-model="searchKw"
            placeholder="搜索帖子标题、内容..."
            clearable
            style="width: 280px;"
            :prefix-icon="Search"
            @keyup.enter="loadDiscuss"
          />
          <el-select v-model="searchType" placeholder="类型" style="width: 140px; margin-left: 10px;" clearable @change="loadDiscuss">
            <el-option v-for="t in typeOptions" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
          <el-button type="primary" style="margin-left: 10px;" @click="loadDiscuss">
            <el-icon><Search /></el-icon> 搜索
          </el-button>
        </div>
        <div>
          <el-button type="success" @click="openPostDialog">
            <el-icon><EditPen /></el-icon> 发布新帖
          </el-button>
        </div>
      </div>
    </div>

    <!-- 帖子列表：加载中显示骨架屏，避免先空白再刷出内容 -->
    <div v-if="loading && !filteredList.length" class="post-list">
      <el-skeleton v-for="i in 3" :key="i" animated class="card-box">
        <template #template>
          <div class="sk-body">
            <el-skeleton-item variant="circle" class="sk-avatar" />
            <div class="sk-main">
              <el-skeleton-item variant="p" class="sk-title" />
              <el-skeleton-item variant="text" class="sk-line" />
              <el-skeleton-item variant="text" class="sk-line sk-line-short" />
              <div class="sk-meta">
                <el-skeleton-item variant="text" class="sk-chip" />
                <el-skeleton-item variant="text" class="sk-chip" />
                <el-skeleton-item variant="text" class="sk-chip" />
                <el-skeleton-item variant="text" class="sk-chip" />
              </div>
            </div>
          </div>
        </template>
      </el-skeleton>
    </div>
    <div v-else-if="filteredList.length" class="post-list" v-loading="loading" element-loading-text="加载中...">
      <div
        v-for="p in filteredList"
        :key="p.id"
        class="post-card card-box"
        :class="{ 'is-top': p.isTop }"
        @click="openDetail(p)"
      >
        <div class="post-body">
          <div class="avatar-wrap">
            <el-avatar :size="48" :style="{ background: p.authorColor || '#409EFF' }">
              {{ (p.authorName || '?').charAt(0) }}
            </el-avatar>
          </div>
          <div class="post-content">
            <div class="post-title-row">
              <h3 class="post-title">
                <el-tag v-if="p.isTop" type="danger" effect="dark" size="small" class="mr-6">置顶</el-tag>
                <el-tag size="small" :type="p.typeId === 1 ? 'primary' : p.typeId === 2 ? 'success' : 'warning'" effect="plain" class="mr-6">
                  {{ p.typeName }}
                </el-tag>
                <el-tag v-if="p.hasVote" size="small" type="warning" class="mr-6">
                  <el-icon><Tickets /></el-icon> 投票
                </el-tag>
                <span>{{ p.discussTitle }}</span>
              </h3>
            </div>
            <div class="post-preview">{{ (p.discussContent || '').replace(/<[^>]+>/g, '').slice(0, 160) }}{{ (p.discussContent || '').length > 160 ? '...' : '' }}</div>
            <div class="post-attach" v-if="p.attachments && p.attachments.length">
              <el-icon><Paperclip /></el-icon>
              <span v-for="(a, i) in p.attachments.slice(0, 3)" :key="i" class="att-chip">{{ a.name }}</span>
              <span v-if="p.attachments.length > 3" class="att-chip">等{{ p.attachments.length }}个附件</span>
            </div>
            <div class="post-meta">
              <span class="meta-item author"><b>{{ p.authorName }}</b></span>
              <span class="meta-item">
                <el-icon><Clock /></el-icon> {{ p.createTime }}
              </span>
              <span class="meta-item" :class="{ loved: p.loved }">
                <el-icon><Star /></el-icon> {{ p.loveCount || 0 }}
              </span>
              <span class="meta-item">
                <el-icon><ChatDotRound /></el-icon> {{ p.replyCount || 0 }}
              </span>
              <span class="meta-item">
                <el-icon><View /></el-icon> {{ p.viewCount || 0 }}
              </span>
            </div>
          </div>
          <div class="post-ops" @click.stop>
            <el-button link @click="toggleTop(p)" v-if="canManage(p)">
              <el-icon><Top /></el-icon> {{ p.isTop ? '取消置顶' : '置顶' }}
            </el-button>
            <el-button link type="danger" @click="handleDelete(p)" v-if="canManage(p)">
              <el-icon><Delete /></el-icon> 删除
            </el-button>
          </div>
        </div>
      </div>
    </div>
    <el-empty v-else class="card-box" description="暂无帖子，来发布第一帖吧~" />

    <div v-if="pagination.total > 0" class="flex-center mt-16">
      <el-pagination
        v-model:current-page="pagination.current"
        v-model:page-size="pagination.size"
        :total="pagination.total"
        :page-sizes="[5, 10, 20]"
        layout="total, sizes, prev, pager, next, jumper"
        background
        @current-change="loadDiscuss"
        @size-change="loadDiscuss"
      />
    </div>

    <!-- 详情 Drawer -->
    <el-drawer v-model="detailVisible" size="70%" destroy-on-close>
      <template #header>
        <div class="detail-header">
          <h2 style="margin:0;font-size:20px;line-height:1.5;">{{ currentDiscuss?.discussTitle }}</h2>
          <div class="detail-tags mt-10">
            <el-tag v-if="currentDiscuss?.isTop" type="danger" effect="dark" size="small">置顶</el-tag>
            <el-tag size="small" :type="currentDiscuss?.typeId === 1 ? 'primary' : currentDiscuss?.typeId === 2 ? 'success' : 'warning'" effect="plain">
              {{ currentDiscuss?.typeName }}
            </el-tag>
          </div>
        </div>
      </template>
      <div class="detail-body" v-if="currentDiscuss">
        <!-- 作者信息 -->
        <div class="author-bar card-box mb-16">
          <div class="ab-left">
            <el-avatar :size="46" :style="{ background: currentDiscuss.authorColor || '#409EFF' }">
              {{ (currentDiscuss.authorName || '?').charAt(0) }}
            </el-avatar>
            <div class="ab-info">
              <div class="ab-name"><b>{{ currentDiscuss.authorName }}</b></div>
              <div class="ab-time">
                <el-icon><Clock /></el-icon> 发布于 {{ currentDiscuss.createTime }}
                <span style="margin: 0 8px;">·</span>
                <el-icon><View /></el-icon> {{ currentDiscuss.viewCount || 0 }} 浏览
              </div>
            </div>
          </div>
          <div class="ab-right">
            <el-button :type="currentDiscuss.loved ? 'danger' : 'default'" @click="toggleLove(currentDiscuss)">
              <el-icon><StarFilled v-if="currentDiscuss.loved" /><Star v-else /></el-icon>
              {{ currentDiscuss.loved ? '已点赞' : '点赞' }}
              <el-badge value="" v-if="currentDiscuss.loveCount"><template #value>{{ currentDiscuss.loveCount }}</template></el-badge>
            </el-button>
          </div>
        </div>

        <!-- 正文 -->
        <div class="discuss-content card-box mb-16" v-html="currentDiscuss.discussContent"></div>

        <!-- 投票模块 -->
        <div v-if="currentDiscuss.hasVote && voteInfo" class="vote-card card-box mb-16">
          <div class="vote-title">
            <el-icon><Tickets /></el-icon> <b>投票：{{ voteInfo.voteTitle }}</b>
            <el-tag size="small" type="info" effect="plain" style="margin-left:8px;">
              {{ voteInfo.isMultiple ? '多选' : '单选' }}
            </el-tag>
            <el-tag size="small" type="success" effect="plain" style="margin-left:4px;" v-if="voteInfo.voted">
              已投票
            </el-tag>
          </div>
          <div class="vote-total">共 {{ voteInfo.totalCount || 0 }} 人参与投票</div>
          <div class="vote-list">
            <div
              v-for="(opt, i) in voteInfo.options"
              :key="opt.id || i"
              class="vote-option"
              :class="{ selected: selectedVote.includes(opt.id || i), disabled: voteInfo.voted }"
              @click="!voteInfo.voted && onVoteOption(opt, i)"
            >
              <div class="vo-head">
                <el-radio v-if="!voteInfo.isMultiple" :model-value="voteInfo.voted ? true : (selectedVote[0] === (opt.id || i))" disabled>
                  {{ opt.optionText }}
                </el-radio>
                <el-checkbox v-else :model-value="voteInfo.voted ? opt.votedByMe : selectedVote.includes(opt.id || i)" disabled>
                  {{ opt.optionText }}
                </el-checkbox>
                <span class="vo-count">{{ voteInfo.voted ? `${opt.count || 0}票 · ${getPercent(opt.count || 0, voteInfo.totalCount)}%` : '' }}</span>
              </div>
              <el-progress
                v-if="voteInfo.voted"
                :percentage="getPercent(opt.count || 0, voteInfo.totalCount)"
                :stroke-width="10"
                :show-text="false"
                class="vo-progress"
              />
            </div>
          </div>
          <div class="vote-submit" v-if="!voteInfo.voted">
            <el-button type="primary" :disabled="!selectedVote.length" @click="submitVote">提交投票</el-button>
          </div>
        </div>

        <!-- 附件 -->
        <div v-if="currentDiscuss.attachments && currentDiscuss.attachments.length" class="attach-card card-box mb-16">
          <div class="att-title"><el-icon><Paperclip /></el-icon> 附件</div>
          <div class="att-grid">
            <div class="att-item" v-for="(a, i) in currentDiscuss.attachments" :key="i">
              <el-icon><Document /></el-icon>
              <span class="att-name">{{ a.name }}</span>
              <span class="att-size">{{ a.size }}</span>
            </div>
          </div>
        </div>

        <el-divider content-position="left"><span class="divider-title">回复（{{ replyList.length }}）</span></el-divider>

        <!-- 回复列表 -->
        <div class="reply-list">
          <div v-for="r in replyList" :key="r.id" class="reply-card card-box mb-16">
            <div class="reply-head">
              <el-avatar :size="38" :style="{ background: r.authorColor || '#67C23A' }">
                {{ (r.authorName || '?').charAt(0) }}
              </el-avatar>
              <div class="reply-info">
                <div class="reply-name"><b>{{ r.authorName }}</b></div>
                <div class="reply-time">
                  <el-icon><Clock /></el-icon> {{ r.createTime }}
                </div>
              </div>
              <div class="reply-ops" @click.stop>
                <el-button link size="small" type="danger" v-if="canManage(r)">
                  <el-icon><Delete /></el-icon>
                </el-button>
              </div>
            </div>
            <div class="reply-content">{{ r.replyContent }}</div>

            <!-- 评论列表 -->
            <div v-if="r.comments && r.comments.length" class="comment-wrap">
              <div v-for="cm in r.comments" :key="cm.id" class="comment-item">
                <b class="cm-name">{{ cm.authorName }}</b>：{{ cm.content }}
                <span class="cm-time">{{ cm.createTime }}</span>
              </div>
            </div>

            <!-- 添加评论 -->
            <div class="comment-input mt-10">
              <el-input
                v-model="r._commentText"
                placeholder="写下你的评论..."
                size="small"
                clearable
                @keyup.enter="submitComment(r)"
              >
                <template #append>
                  <el-button type="primary" @click="submitComment(r)">发送</el-button>
                </template>
              </el-input>
            </div>
          </div>

          <el-empty v-if="!replyList.length" description="暂无回复，快来抢沙发~" />
        </div>

        <!-- 回复输入框 -->
        <div class="reply-input-wrap card-box">
          <el-input
            v-model="replyText"
            type="textarea"
            :rows="3"
            placeholder="输入回复内容..."
          />
          <div style="margin-top: 10px; text-align: right;">
            <el-button type="primary" :disabled="!replyText.trim()" @click="submitReply">
              <el-icon><Promotion /></el-icon> 回复帖子
            </el-button>
          </div>
        </div>
      </div>
    </el-drawer>

    <!-- 发帖弹窗 -->
    <el-dialog v-model="postVisible" title="发布新帖" width="760px" top="6vh" destroy-on-close>
      <el-form :model="postForm" :rules="postRules" ref="postFormRef" label-width="90px">
        <el-row :gutter="14">
          <el-col :span="16">
            <el-form-item label="帖子标题" prop="discussTitle">
              <el-input v-model="postForm.discussTitle" placeholder="请输入标题" maxlength="120" show-word-limit />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="帖子类型" prop="typeId">
              <el-select v-model="postForm.typeId" placeholder="请选择类型" style="width:100%;">
                <el-option v-for="t in typeOptions" :key="t.id" :label="t.name" :value="t.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="发布方式">
              <el-switch
                v-model="postForm.anonymous"
                inline-prompt
                active-text="匿名发布"
                inactive-text="实名发布"
              />
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="正文" prop="discussContent">
          <el-input
            v-model="postForm.discussContent"
            type="textarea"
            :rows="10"
            placeholder="请输入帖子正文..."
            class="post-textarea"
          />
        </el-form-item>

        <el-form-item label="附件上传">
          <el-upload :auto-upload="false" :on-change="onPostFileChange" multiple>
            <el-button size="small"><el-icon><UploadFilled /></el-icon> 选择附件</el-button>
          </el-upload>
          <div v-if="postForm.attachments.length" class="attach-file-list mt-10">
            <div v-for="(a, i) in postForm.attachments" :key="i" class="att-chip-item">
              <el-icon><Document /></el-icon>
              <span>{{ a.name }}</span>
              <el-button link type="danger" size="small" @click="postForm.attachments.splice(i, 1)">
                <el-icon><Close /></el-icon>
              </el-button>
            </div>
          </div>
        </el-form-item>

        <el-form-item label="发起投票">
          <el-switch v-model="postForm.enableVote" />
        </el-form-item>

        <div v-if="postForm.enableVote" class="vote-setting card-box-plain mb-16">
          <el-row :gutter="14" class="mb-10">
            <el-col :span="18">
              <el-input v-model="postForm.voteTitle" placeholder="投票标题（如：你最喜欢的前端框架？）" />
            </el-col>
            <el-col :span="6">
              <el-select v-model="postForm.voteType" style="width:100%;">
                <el-option label="单选" :value="1" />
                <el-option label="多选" :value="2" />
              </el-select>
            </el-col>
          </el-row>
          <div v-for="(opt, i) in postForm.voteOptions" :key="i" class="vote-opt-row mb-10">
            <el-input v-model="opt.text" :placeholder="`选项 ${i + 1}`" />
            <el-button
              link
              type="danger"
              style="margin-left: 8px;"
              @click="postForm.voteOptions.splice(i, 1)"
              v-if="postForm.voteOptions.length > 2"
            >
              <el-icon><Minus /></el-icon>
            </el-button>
          </div>
          <el-button type="primary" link size="small" @click="postForm.voteOptions.push({ text: '' })">
            <el-icon><Plus /></el-icon> 添加选项
          </el-button>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="postVisible = false">取消</el-button>
        <el-button type="primary" @click="submitPost">
          <el-icon><Promotion /></el-icon> 发布帖子
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Search, EditPen, Tickets, Paperclip, Clock, Star, StarFilled,
  ChatDotRound, View, Top, Delete, Promotion, UploadFilled, Document,
  Close, Plus, Minus
} from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { useRoute, useRouter } from 'vue-router'
import {
  discussPageApi, discussDetailApi, discussAddApi, discussDeleteApi,
  discussTopApi, discussLoveApi, discussDictApi,
  replyListApi, replyAddApi, replyDeleteApi,
  commentAddApi, voteViewApi, voteSubmitApi
} from '@/api/discuss'

const userStore = useUserStore()
const route = useRoute()
const router = useRouter()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)
const currentUserName = computed(() =>
  userStore.userInfo?.userRealname || userStore.userInfo?.realName || userStore.userInfo?.userName || userStore.userInfo?.nickname || '我'
)

// 初始即为加载态，首帧直接渲染骨架屏，避免闪现“暂无帖子”
const loading = ref(true)
const searchKw = ref('')
const searchType = ref(null)
const allDiscuss = ref([])
const serverPaginated = ref(false)

const pagination = reactive({ current: 1, size: 10, total: 0 })

// 讨论分类由后端字典（discuss_type）返回，前端不硬编码
const typeOptions = ref([])
const loadTypeOptions = async () => {
  try {
    const res = await discussDictApi('discuss_type')
    typeOptions.value = Array.isArray(res) ? res : []
  } catch (_) {
    typeOptions.value = []
  }
}

const canManage = (p) => {
  // 作者自己或管理员(简化：任何都允许)
  return !p?.authorId || String(p.authorId) === String(currentUserId.value)
}

// 排序与过滤全部由后端完成，前端只负责分页切片
const filteredList = computed(() => {
  if (serverPaginated.value) return allDiscuss.value
  pagination.total = allDiscuss.value.length
  const s = (pagination.current - 1) * pagination.size
  return allDiscuss.value.slice(s, s + pagination.size)
})

const loadDiscuss = async () => {
  loading.value = true
  try {
    const res = await discussPageApi({
      keyword: searchKw.value?.trim() || undefined,
      typeId: searchType.value ?? undefined,
      userId: currentUserId.value,
      current: pagination.current,
      size: pagination.size,
    })
    if (res && Array.isArray(res.records)) {
      // 后端已返回 id/authorName/authorColor/replyCount/loved 等展示字段
      allDiscuss.value = res.records
      pagination.total = Number(res.total || 0)
      serverPaginated.value = true
    } else if (Array.isArray(res)) {
      allDiscuss.value = res
      serverPaginated.value = false
    } else {
      // 后端无数据时不造假数据
      allDiscuss.value = []
      serverPaginated.value = false
    }
  } catch (e) {
    allDiscuss.value = []
    serverPaginated.value = false
  } finally {
    loading.value = false
  }
}

// 置顶、点赞、删除
const toggleTop = async (row) => {
  try {
    await discussTopApi(row.id, row.isTop ? 0 : 1, currentUserId.value)
  } catch (e) {}
  row.isTop = !row.isTop
  ElMessage.success(row.isTop ? '已置顶' : '已取消置顶')
}
const toggleLove = async (row) => {
  if (!row?.id) return ElMessage.error('帖子编号不存在，无法点赞')
  try {
    const result = await discussLoveApi(row.id, currentUserId.value)
    row.loved = result?.loved ?? !row.loved
    row.loveCount = Number(result?.count ?? row.loveCount ?? 0)
  } catch (error) {
    ElMessage.error(error?.message || '点赞失败')
  }
}
const handleDelete = (row) => {
  ElMessageBox.confirm(`确定删除帖子【${row.discussTitle}】吗？`, '提示', { type: 'warning' })
    .then(async () => {
      try { await discussDeleteApi(row.id) } catch (e) {}
      allDiscuss.value = allDiscuss.value.filter(d => d.id !== row.id)
      ElMessage.success('删除成功')
    }).catch(() => {})
}

// 详情 Drawer
const detailVisible = ref(false)
const currentDiscuss = ref(null)
const replyList = ref([])
const replyText = ref('')
const voteInfo = ref(null)
const selectedVote = ref([])

const loadReplies = async (discussId) => {
  // 回复的作者名、头像色、评论作者名、点赞数都由后端返回
  const response = await replyListApi(discussId, currentUserId.value)
  replyList.value = Array.isArray(response) ? response : []
  replyList.value.forEach(reply => reply._commentText = '')
}

const openDetail = async (row, detail = null) => {
  try {
    // 详情（浏览量自增、展示字段）由后端处理
    const res = detail || await discussDetailApi(row.id, currentUserId.value)
    currentDiscuss.value = res || row
  } catch (e) {
    currentDiscuss.value = row
  }
  // 加载回复
  try {
    await loadReplies(currentDiscuss.value.id)
  } catch (e) {
    replyList.value = []
    ElMessage.error(e?.message || '加载回复失败')
  }
  // 加载投票
  if (currentDiscuss.value.hasVote) {
    try {
      voteInfo.value = await voteViewApi(currentDiscuss.value.id, currentUserId.value)
      if (!voteInfo.value) ElMessage.error('投票信息不存在')
    } catch (e) {
      voteInfo.value = null
      ElMessage.error(e?.message || '加载投票失败')
    }
    selectedVote.value = []
  } else {
    voteInfo.value = null
  }
  replyText.value = ''
  detailVisible.value = true
}

const getPercent = (count, total) => total > 0 ? Math.round(count * 100 / total) : 0

const onVoteOption = (opt, i) => {
  const key = opt.id || i
  if (voteInfo.value?.isMultiple) {
    const idx = selectedVote.value.indexOf(key)
    if (idx > -1) selectedVote.value.splice(idx, 1)
    else selectedVote.value.push(key)
  } else {
    selectedVote.value = [key]
  }
}
const submitVote = async () => {
  if (!selectedVote.value.length) return ElMessage.warning('请至少选择一个选项')
  try {
    await voteSubmitApi({ discussId: currentDiscuss.value.id, optionIds: selectedVote.value, userId: currentUserId.value })
    ElMessage.success('投票成功')
  } catch (error) {
    ElMessage.error(error?.message || '投票失败')
    return
  }
  // 更新本地投票结果
  voteInfo.value.options.forEach((o, i) => {
    if (selectedVote.value.includes(o.id || i)) {
      o.count = (o.count || 0) + 1
      o.votedByMe = true
    }
  })
  voteInfo.value.voted = true
  voteInfo.value.totalCount = (voteInfo.value.totalCount || 0) + 1
}

// 回复：JSON body: {discussId, replyContent, userId} -> /reply/json
const submitReply = async () => {
  const content = replyText.value.trim()
  if (!content) return
  try {
    await replyAddApi({ discussId: currentDiscuss.value.id, replyContent: content, userId: currentUserId.value })
    await loadReplies(currentDiscuss.value.id)
    currentDiscuss.value.replyCount = Math.max(0, (currentDiscuss.value.replyCount || 0) + 1)
    replyText.value = ''
    ElMessage.success('回复成功')
  } catch (error) {
    ElMessage.error(error?.message || '回复失败')
  }
}

// 评论：JSON body: {replyId, content, commentUserId, userId}
const submitComment = async (reply) => {
  const content = (reply._commentText || '').trim()
  if (!content) return
  try {
    await commentAddApi({ replyId: reply.id, content, commentUserId: currentUserId.value, userId: currentUserId.value })
  } catch (e) {}
  reply.comments = reply.comments || []
  reply.comments.push({
    id: Date.now(), authorName: currentUserName.value, content,
    createTime: new Date().toLocaleString('zh-CN')
  })
  reply._commentText = ''
}

const submitReplyDelete = async (reply) => {
  try { await replyDeleteApi(reply.id) } catch (e) {}
  replyList.value = replyList.value.filter(r => r.id !== reply.id)
}

// 发帖弹窗
const postVisible = ref(false)
const postFormRef = ref(null)
const postForm = reactive({
  discussTitle: '',
  discussContent: '',
  typeId: 1,
  attachments: [],
  anonymous: false,
  enableVote: false,
  voteTitle: '',
  voteType: 1,
  voteOptions: [{ text: '' }, { text: '' }]
})
const postRules = {
  discussTitle: [{ required: true, message: '请输入标题', trigger: 'blur' }],
  typeId: [{ required: true, message: '请选择类型', trigger: 'change' }],
  discussContent: [{ required: true, message: '请输入正文', trigger: 'blur' }]
}
const openPostDialog = () => {
  Object.assign(postForm, {
    discussTitle: '', discussContent: '', typeId: 1, attachments: [], anonymous: false,
    enableVote: false, voteTitle: '', voteType: 1, voteOptions: [{ text: '' }, { text: '' }]
  })
  postVisible.value = true
}

watch(() => route.path, path => {
  if (path !== '/discuss/new') return
  openPostDialog()
  router.replace('/discuss/index')
}, { immediate: true })

const openFromRoute = async () => {
  if (route.query.compose === '1') {
    openPostDialog()
    await router.replace('/discuss/index')
    return
  }
  const postId = Number(route.query.open)
  if (!postId) return
  try {
    const detail = await discussDetailApi(postId)
    if (detail?.id) await openDetail(detail, detail)
  } catch (error) {
    ElMessage.error(error?.message || '加载帖子失败')
  } finally {
    await router.replace('/discuss/index')
  }
}

watch(() => route.fullPath, () => {
  if (route.query.compose || route.query.open) openFromRoute()
})

const onPostFileChange = (file) => {
  postForm.attachments.push({ name: file.name, size: (file.size / 1024 / 1024).toFixed(2) + ' MB', raw: file.raw })
}
const submitPost = async () => {
  await postFormRef.value.validate()
  if (postForm.enableVote && !postForm.voteTitle.trim()) return ElMessage.warning('请输入投票标题')
  if (postForm.enableVote && postForm.voteOptions.filter(o => !o.text.trim()).length) return ElMessage.warning('请完整填写投票选项内容')
  // 归一化为后端 Discuss 实体字段
  const payload = {
    discussTitle: postForm.discussTitle,
    discussContent: postForm.discussContent.replace(/\n/g, '<br>'),
    typeId: Number(postForm.typeId),
    discussTop: 0,
    discussStatusId: 1,
    discussUid: currentUserId.value,
    authorName: currentUserName.value,
    anonymous: postForm.anonymous,
    voteTitle: postForm.enableVote ? postForm.voteTitle.trim() : null,
    voteType: postForm.enableVote ? postForm.voteType : null,
    voteOptions: postForm.enableVote ? postForm.voteOptions.map(option => option.text.trim()) : []
  }
  try {
    await discussAddApi(payload)
    ElMessage.success('发帖成功')
  } catch (e) {
    ElMessage.error(e?.message || '发帖失败')
    return
  }
  await loadDiscuss()
  postVisible.value = false
}

onMounted(async () => {
  // 字典与列表并行请求，缩短首屏等待
  await Promise.all([loadTypeOptions(), loadDiscuss()])
  await openFromRoute()
})
</script>

<style scoped lang="scss">
.discuss-page {
  .discuss-toolbar { padding: 14px 16px; }
  .search-area { display: flex; align-items: center; flex-wrap: wrap; }

  .post-list { display: flex; flex-direction: column; gap: 14px; }
  /* 骨架屏：结构与帖子卡片保持一致，避免加载完成时布局跳动 */
  .el-skeleton.card-box { padding: 18px; }
  .sk-body { display: flex; gap: 14px; }
  .sk-avatar { width: 48px; height: 48px; flex-shrink: 0; }
  .sk-main { flex: 1; min-width: 0; }
  .sk-title { width: 45%; height: 17px; margin-bottom: 12px; }
  .sk-line { height: 14px; margin-bottom: 8px; }
  .sk-line-short { width: 72%; }
  .sk-meta { display: flex; gap: 14px; margin-top: 12px; }
  .sk-chip { width: 76px; height: 13px; }
  .post-card {
    padding: 18px; cursor: pointer; transition: all .25s;
    border: 2px solid transparent;
    &:hover { box-shadow: 0 6px 22px rgba(0,21,41,.1); transform: translateY(-2px); }
    &.is-top {
      background: linear-gradient(to right, color-mix(in srgb, #F56C6C 10%, var(--oa-surface, #fff5f7)) 0%, var(--oa-surface, #fff) 20%);
      border-color: transparent;
    }
    .post-body {
      display: flex;
      gap: 14px;
      .avatar-wrap { flex-shrink: 0; }
      .post-content { flex: 1; min-width: 0; }
      .post-title {
        margin: 0 0 10px;
        font-size: 17px;
        color: var(--oa-text, #303133);
        line-height: 1.5;
        font-weight: 600;
        span { display: inline-block; max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
        &:hover { color: #409EFF; }
      }
      .post-preview {
        color: var(--oa-text, #606266);
        font-size: 14px;
        line-height: 1.7;
        margin-bottom: 12px;
        min-height: 24px;
      }
      .post-attach {
        margin-bottom: 12px;
        display: flex; align-items: center; flex-wrap: wrap; gap: 6px;
        color: var(--oa-muted, #909399); font-size: 12px;
        .att-chip {
          padding: 2px 8px; background: var(--oa-surface-muted, #f5f7fa);
          border-radius: 4px; color: var(--oa-text, #606266);
        }
      }
      .post-meta {
        display: flex; flex-wrap: wrap; gap: 14px;
        color: var(--oa-muted, #909399); font-size: 13px;
        .meta-item { display: flex; align-items: center; gap: 4px; &.loved { color: #F56C6C; } }
        .author { color: var(--oa-text, #606266); }
      }
    }
    .post-ops { display: flex; flex-direction: column; gap: 4px; align-items: flex-end; padding-top: 4px; }
  }
  .mr-6 { margin-right: 6px; }
  .mt-10 { margin-top: 10px; }
  .mt-16 { margin-top: 16px; }
  .mb-10 { margin-bottom: 10px; }
  .mb-16 { margin-bottom: 16px; }

  /* Detail */
  .detail-header {
    width: 100%;
    .detail-tags { display: flex; gap: 6px; flex-wrap: wrap; }
  }
  .author-bar {
    padding: 14px 18px; display: flex; justify-content: space-between; align-items: center;
    .ab-left { display: flex; align-items: center; gap: 12px; }
    .ab-info {
      .ab-name { font-size: 15px; color: var(--oa-text, #303133); }
      .ab-time { margin-top: 4px; color: var(--oa-muted, #909399); font-size: 13px; display: flex; align-items: center; gap: 4px; }
    }
  }
  .discuss-content {
    padding: 20px 24px;
    font-size: 14px; line-height: 1.9; color: var(--oa-text, #303133);
    :deep(p) { margin: 0 0 12px; }
    :deep(ul), :deep(ol) { padding-left: 20px; margin: 12px 0; }
    :deep(h4) { margin: 16px 0 8px; font-size: 15px; }
  }
  .vote-card {
    padding: 16px 18px;
    .vote-title { font-size: 15px; color: var(--oa-text, #303133); margin-bottom: 4px; display: flex; align-items: center; flex-wrap: wrap; }
    .vote-total { color: var(--oa-muted, #909399); font-size: 13px; margin-bottom: 14px; }
    .vote-list { display: flex; flex-direction: column; gap: 10px; }
    .vote-option {
      border: 1px solid var(--oa-border, #ebeef5); border-radius: 8px; padding: 12px 14px;
      transition: all .15s;
      &:not(.disabled):hover { border-color: #409EFF; background: color-mix(in srgb, #409EFF 16%, transparent); cursor: pointer; }
      &.selected:not(.disabled) { border-color: #409EFF; background: color-mix(in srgb, #409EFF 16%, transparent); }
      .vo-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 6px; }
      .vo-count { color: var(--oa-muted, #909399); font-size: 13px; }
      .vo-progress :deep(.el-progress-bar__outer) { border-radius: 4px; }
    }
    .vote-submit { margin-top: 14px; }
  }
  .attach-card {
    padding: 14px 18px;
    .att-title { color: var(--oa-text, #606266); margin-bottom: 10px; font-size: 14px; display: flex; align-items: center; gap: 4px; }
    .att-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(240px, 1fr)); gap: 8px; }
    .att-item {
      display: flex; align-items: center; gap: 8px; padding: 8px 10px;
      background: var(--oa-surface-muted, #f5f7fa); border-radius: 6px;
      .att-name { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--oa-text, #303133); font-size: 14px; }
      .att-size { color: var(--oa-muted, #909399); font-size: 12px; flex-shrink: 0; }
    }
  }
  .divider-title { font-size: 15px; font-weight: 600; color: var(--oa-text, #303133); }

  .reply-card {
    padding: 14px 16px;
    .reply-head { display: flex; align-items: center; gap: 10px; }
    .reply-info {
      flex: 1; min-width: 0;
      .reply-name { color: var(--oa-text, #303133); font-size: 14px; }
      .reply-time { color: var(--oa-muted, #909399); font-size: 12px; margin-top: 3px; display: flex; align-items: center; gap: 4px; }
    }
    .reply-content {
      margin-top: 12px;
      color: var(--oa-text, #303133); font-size: 14px; line-height: 1.8;
      padding-left: 48px;
    }
    .comment-wrap {
      margin: 14px 0 0 48px;
      padding: 10px 14px;
      background: var(--oa-surface-muted, #f7f9fb); border-radius: 6px;
      .comment-item {
        font-size: 13px; padding: 4px 0; line-height: 1.7;
        .cm-name { color: #409EFF; margin-right: 2px; }
        .cm-time { color: var(--oa-muted, #c0c4cc); font-size: 11px; margin-left: 8px; }
      }
    }
  }

  .reply-input-wrap { padding: 14px 16px; }

  /* 发帖弹窗 */
  .post-textarea {
    :deep(.el-textarea__inner) { line-height: 1.9; font-size: 14px; }
  }
  .attach-file-list {
    display: flex; flex-wrap: wrap; gap: 8px;
    .att-chip-item {
      display: flex; align-items: center; gap: 6px;
      padding: 4px 10px; border: 1px solid var(--oa-border, #ebeef5); border-radius: 4px;
      background: var(--oa-surface-muted, #f7f9fb); font-size: 13px; color: var(--oa-text, #606266);
    }
  }
  .card-box-plain {
    background: var(--oa-surface-muted, #f7f9fb);
    border-radius: 6px;
    padding: 14px;
    border: 1px dashed var(--oa-border, #ebeef5);
  }
  .vote-opt-row {
    display: flex; align-items: center; gap: 8px;
  }
}
</style>
