<template>
  <view class="discuss-page">
    <!-- 顶部概览 -->
    <view class="page-head">
      <view class="head-left">
        <view class="head-title">讨论区</view>
        <view class="head-sub">共 {{ total }} 个帖子</view>
      </view>
      <view class="post-btn" @click="openPost">发帖</view>
    </view>

    <!-- 帖子列表 -->
    <view class="list">
      <view
        v-for="(item, index) in list"
        :key="item.id || item.discussId || index"
        class="card post-card"
        @click="openDetail(item)"
      >
        <view class="title-tags">
          <text v-if="item.isTop" class="tag tag-red">置顶</text>
          <text v-if="item.typeName" class="tag tag-blue">{{ item.typeName }}</text>
          <text v-if="item.hasVote" class="tag tag-orange">投票</text>
        </view>
        <view class="post-title">{{ item.discussTitle || '无标题' }}</view>
        <view class="post-preview">{{ previewText(item.discussContent) }}</view>
        <view class="post-foot">
          <text class="author">{{ item.authorName || '匿名' }}</text>
          <text class="meta-dot">·</text>
          <text class="meta-text">{{ shortTime(item.createTime || item.discussTime) }}</text>
          <view class="stats">
            <text class="stat">赞 {{ item.loveCount || 0 }}</text>
            <text class="stat">回复 {{ item.replyCount || 0 }}</text>
          </view>
        </view>
      </view>

      <view v-if="!loading && list.length === 0" class="empty">暂无帖子，来发布第一帖吧</view>
      <view v-if="loading" class="loading">加载中...</view>
      <view v-else-if="list.length > 0 && finished" class="loading">没有更多了</view>
    </view>

    <!-- 发帖弹层 -->
    <view v-if="postVisible" class="modal-mask" @click="closePost">
      <view class="modal" @click.stop>
        <view class="modal-title">发布新帖</view>

        <view class="form-item">
          <text class="form-label">标题</text>
          <input
            v-model="postForm.title"
            class="form-input"
            placeholder="请输入帖子标题"
            maxlength="120"
          />
        </view>

        <view class="form-item">
          <text class="form-label">类型</text>
          <picker :range="typeNames" :value="typeIndex" @change="onTypeChange">
            <view class="picker-value">{{ currentTypeName }}</view>
          </picker>
        </view>

        <view class="form-item">
          <text class="form-label">内容</text>
          <textarea
            v-model="postForm.content"
            class="form-textarea"
            placeholder="请输入帖子正文..."
            maxlength="2000"
          />
        </view>

        <view class="modal-actions">
          <view class="modal-btn cancel" @click="closePost">取消</view>
          <view class="modal-btn confirm" :class="{ disabled: submitting }" @click="submitPost">
            {{ submitting ? '发布中...' : '发布' }}
          </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow, onPullDownRefresh, onReachBottom } from '@dcloudio/uni-app'
import { discussPageApi, discussDictApi, discussAddApi } from '@/api/discuss'
import { useUserStore } from '@/store/user'
import { shortTime } from '@/utils/dict'

const userStore = useUserStore()

const list = ref([])
const total = ref(0)
const current = ref(1)
const size = 10
const loading = ref(false)
const finished = ref(false)

const postVisible = ref(false)
const submitting = ref(false)
const typeLoaded = ref(false)
const typeOptions = ref([
  { id: 1, name: '技术交流' },
  { id: 2, name: '产品建议' },
  { id: 3, name: '综合讨论' },
  { id: 4, name: '活动公告' }
])
const typeIndex = ref(0)
const postForm = ref({ title: '', content: '' })

const typeNames = ref(typeOptions.value.map((item) => item.name))
const currentTypeName = ref(typeNames.value[0] || '请选择类型')

/** 分页返回兼容 { records,total } / { list,total } / 数组 */
function parsePage(res) {
  const records = Array.isArray(res) ? res : res?.records || res?.list || res?.rows || []
  const rawTotal = Array.isArray(res) ? res.length : res?.total ?? res?.totalCount
  const totalNum = rawTotal === undefined || rawTotal === null ? records.length : Number(rawTotal) || 0
  return { records, total: totalNum }
}

/** 正文预览：去掉富文本标签 */
function previewText(html) {
  const text = String(html || '')
    .replace(/<[^>]+>/g, '')
    .replace(/&nbsp;/g, ' ')
    .trim()
  return text || '暂无内容'
}

async function loadList(reset = false) {
  if (loading.value) return
  if (!reset && finished.value) return

  if (reset) {
    current.value = 1
    finished.value = false
  }

  loading.value = true
  try {
    const res = await discussPageApi({
      current: current.value,
      size,
      userId: userStore.userInfo?.userId
    })
    const page = parsePage(res)
    list.value = reset ? page.records : [...list.value, ...page.records]
    total.value = page.total
    finished.value = page.records.length < size
    if (!finished.value) current.value += 1
  } catch (error) {
    if (reset) {
      list.value = []
      total.value = 0
    }
    console.warn('[讨论列表加载失败]', error?.message || error)
  } finally {
    loading.value = false
  }
}

async function loadTypes() {
  if (typeLoaded.value) return
  try {
    const res = await discussDictApi('discuss_type')
    if (Array.isArray(res) && res.length) {
      typeOptions.value = res
      typeNames.value = res.map((item) => item.name)
    }
  } catch (error) {
    console.warn('[讨论类型加载失败]', error?.message || error)
  } finally {
    typeIndex.value = 0
    currentTypeName.value = typeNames.value[0] || '请选择类型'
    typeLoaded.value = true
  }
}

function openDetail(item) {
  const id = item.id || item.discussId
  if (!id) {
    uni.showToast({ title: '帖子信息不完整', icon: 'none' })
    return
  }
  uni.navigateTo({ url: `/pages/discuss/detail?id=${id}` })
}

function openPost() {
  postForm.value = { title: '', content: '' }
  typeIndex.value = 0
  currentTypeName.value = typeNames.value[0] || '请选择类型'
  postVisible.value = true
}

function closePost() {
  if (submitting.value) return
  postVisible.value = false
}

function onTypeChange(event) {
  typeIndex.value = Number(event.detail.value) || 0
  currentTypeName.value = typeNames.value[typeIndex.value] || '请选择类型'
}

async function submitPost() {
  if (submitting.value) return
  const title = postForm.value.title.trim()
  const content = postForm.value.content.trim()
  if (!title) {
    uni.showToast({ title: '请输入标题', icon: 'none' })
    return
  }
  if (!content) {
    uni.showToast({ title: '请输入正文', icon: 'none' })
    return
  }

  const userId = userStore.userInfo?.userId
  const type = typeOptions.value[typeIndex.value] || typeOptions.value[0] || {}
  submitting.value = true
  try {
    await discussAddApi({
      discussTitle: title,
      discussContent: content.replace(/\n/g, '<br>'),
      typeId: Number(type.id) || 1,
      discussTop: 0,
      discussStatusId: 1,
      discussUid: userId,
      authorName: userStore.displayName,
      anonymous: false,
      voteTitle: null,
      voteType: null,
      voteOptions: []
    })
    postVisible.value = false
    uni.showToast({ title: '发帖成功', icon: 'success' })
    await loadList(true)
  } catch (error) {
    console.warn('[发帖失败]', error?.message || error)
  } finally {
    submitting.value = false
  }
}

onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  loadTypes()
  loadList(true)
})

onPullDownRefresh(async () => {
  await loadList(true)
  uni.stopPullDownRefresh()
})

onReachBottom(() => {
  loadList(false)
})
</script>

<style scoped>
.discuss-page {
  min-height: 100vh;
  padding-bottom: 40rpx;
}

.page-head {
  margin: 0 0 20rpx;
  padding: 36rpx 32rpx 40rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: linear-gradient(160deg, #d9e9ff 0%, #e9f2ff 58%, #f4f9ff 100%);
  border-bottom-left-radius: 40rpx;
  border-bottom-right-radius: 40rpx;
}

.head-title {
  font-size: 34rpx;
  font-weight: 700;
  color: #12325e;
}

.head-sub {
  margin-top: 8rpx;
  font-size: 24rpx;
  color: #4a678f;
}

.post-btn {
  padding: 12rpx 30rpx;
  border-radius: 999rpx;
  background: #2f6bff;
  color: #ffffff;
  font-size: 26rpx;
  font-weight: 600;
}

.post-btn:active {
  opacity: 0.85;
}

.post-card:active {
  background: #fafbff;
}

.title-tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
}

.title-tags .tag {
  margin-right: 10rpx;
}

.post-title {
  margin-top: 10rpx;
  font-size: 32rpx;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.45;
}

.post-preview {
  margin-top: 12rpx;
  font-size: 25rpx;
  color: #8a94a6;
  line-height: 1.6;
  overflow: hidden;
  text-overflow: ellipsis;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.post-foot {
  margin-top: 20rpx;
  padding-top: 20rpx;
  border-top: 1rpx solid #eef1f7;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
}

.author {
  font-size: 24rpx;
  color: #4b5563;
  font-weight: 600;
}

.meta-dot {
  margin: 0 10rpx;
  color: #c4cad6;
  font-size: 24rpx;
}

.meta-text {
  font-size: 24rpx;
  color: #8a94a6;
}

.stats {
  margin-left: auto;
  display: flex;
  align-items: center;
}

.stat {
  margin-left: 20rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.loading {
  padding: 28rpx 0;
  text-align: center;
  font-size: 24rpx;
  color: #9aa3b2;
}

/* ===== 发帖弹层 ===== */
.modal-mask {
  position: fixed;
  top: 0;
  right: 0;
  bottom: 0;
  left: 0;
  z-index: 99;
  background: rgba(17, 24, 39, 0.5);
  display: flex;
  align-items: flex-end;
}

.modal {
  width: 100%;
  padding: 32rpx 32rpx calc(32rpx + env(safe-area-inset-bottom));
  background: #ffffff;
  border-top-left-radius: 32rpx;
  border-top-right-radius: 32rpx;
}

.modal-title {
  font-size: 32rpx;
  font-weight: 700;
  color: #1f2937;
  text-align: center;
}

.form-item {
  margin-top: 24rpx;
}

.form-label {
  display: block;
  margin-bottom: 10rpx;
  font-size: 25rpx;
  color: #6b7280;
}

.form-input,
.picker-value {
  height: 80rpx;
  padding: 0 22rpx;
  background: #f5f7fb;
  border-radius: 16rpx;
  font-size: 27rpx;
  color: #1f2937;
  line-height: 80rpx;
}

.form-textarea {
  width: 100%;
  height: 220rpx;
  padding: 20rpx 22rpx;
  background: #f5f7fb;
  border-radius: 16rpx;
  font-size: 27rpx;
  color: #1f2937;
  line-height: 1.6;
}

.modal-actions {
  margin-top: 32rpx;
  display: flex;
}

.modal-btn {
  flex: 1;
  height: 84rpx;
  line-height: 84rpx;
  text-align: center;
  border-radius: 42rpx;
  font-size: 30rpx;
  font-weight: 600;
}

.modal-btn.cancel {
  margin-right: 20rpx;
  background: #f1f3f9;
  color: #6b7280;
}

.modal-btn.confirm {
  background: #2f6bff;
  color: #ffffff;
}

.modal-btn.disabled {
  opacity: 0.6;
}
</style>
