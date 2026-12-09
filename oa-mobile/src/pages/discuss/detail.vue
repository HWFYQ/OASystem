<template>
  <view class="detail-page">
    <view v-if="loading" class="empty">加载中...</view>

    <template v-else-if="detail">
      <!-- 标题与作者 -->
      <view class="card head-card">
        <view class="title-tags">
          <text v-if="detail.isTop" class="tag tag-red">置顶</text>
          <text v-if="detail.typeName" class="tag tag-blue">{{ detail.typeName }}</text>
          <text v-if="detail.hasVote" class="tag tag-orange">投票</text>
        </view>
        <view class="head-title">{{ detail.discussTitle || '无标题' }}</view>
        <view class="author-row">
          <view class="avatar">{{ authorInitial }}</view>
          <view class="author-info">
            <text class="author-name">{{ detail.authorName || '匿名' }}</text>
            <text class="author-time">
              {{ shortTime(detail.createTime || detail.discussTime) }} · {{ detail.viewCount || 0 }} 浏览
            </text>
          </view>
          <view class="like-btn" :class="{ loved: detail.loved }" @click="toggleLove">
            <text class="like-text">{{ detail.loved ? '已赞' : '点赞' }}</text>
            <text class="like-count">{{ detail.loveCount || 0 }}</text>
          </view>
        </view>
      </view>

      <!-- 正文 -->
      <view class="card">
        <rich-text v-if="content" class="content" :nodes="content"></rich-text>
        <view v-else class="empty-small">暂无正文内容</view>
      </view>

      <!-- 投票 -->
      <view v-if="detail.hasVote && voteInfo" class="card">
        <view class="section-head">
          <text class="section-title">投票：{{ voteInfo.voteTitle }}</text>
          <text class="tag tag-gray">{{ voteInfo.isMultiple ? '多选' : '单选' }}</text>
        </view>
        <view class="vote-total">
          共 {{ voteInfo.totalCount || 0 }} 人参与
          <text v-if="voteInfo.voted" class="voted-tip">· 已投票</text>
        </view>
        <view class="vote-list">
          <view
            v-for="(opt, index) in voteInfo.options || []"
            :key="opt.optionId || opt.id || index"
            class="vote-option"
            :class="{ selected: isSelected(opt, index), voted: voteInfo.voted }"
            @click="chooseOption(opt, index)"
          >
            <view class="vote-head">
              <text class="vote-text">{{ opt.optionText || opt.name || '-' }}</text>
              <text v-if="voteInfo.voted" class="vote-count">
                {{ opt.count || 0 }}票 · {{ percent(opt.count, voteInfo.totalCount) }}%
              </text>
            </view>
            <view v-if="voteInfo.voted" class="vote-bar">
              <view
                class="vote-bar-inner"
                :style="{ width: percent(opt.count, voteInfo.totalCount) + '%' }"
              ></view>
            </view>
          </view>
        </view>
        <view v-if="!voteInfo.voted" class="vote-submit">
          <view
            class="submit-btn"
            :class="{ disabled: submittingVote || selectedVote.length === 0 }"
            @click="submitVote"
          >
            {{ submittingVote ? '提交中...' : '提交投票' }}
          </view>
        </view>
      </view>

      <!-- 回复列表 -->
      <view class="card">
        <view class="section-head">
          <text class="section-title">回复（{{ replies.length }}）</text>
        </view>
        <view v-if="replies.length" class="reply-list">
          <view v-for="(reply, index) in replies" :key="reply.id || reply.replyId || index" class="reply-item">
            <view class="reply-head">
              <view class="reply-avatar">{{ (reply.authorName || '?').charAt(0) }}</view>
              <view class="reply-info">
                <text class="reply-name">{{ reply.authorName || '匿名' }}</text>
                <text class="reply-time">{{ shortTime(reply.createTime || reply.replyTime) }}</text>
              </view>
            </view>
            <view class="reply-content">{{ reply.replyContent || reply.content || '' }}</view>
            <view v-if="reply.comments && reply.comments.length" class="comment-list">
              <view
                v-for="(comment, cIndex) in reply.comments"
                :key="comment.id || comment.commentId || cIndex"
                class="comment-item"
              >
                <text class="comment-name">{{ comment.authorName || '匿名' }}</text>
                <text class="comment-text">：{{ comment.content || comment.comment || '' }}</text>
              </view>
            </view>
          </view>
        </view>
        <view v-else class="empty-small">暂无回复，快来抢沙发</view>
      </view>

      <!-- 底部回复栏 -->
      <view class="reply-bar">
        <textarea
          v-model="replyText"
          class="reply-input"
          :auto-height="true"
          maxlength="500"
          placeholder="写下你的回复..."
        />
        <view class="send-btn" :class="{ disabled: sendingReply || !replyText.trim() }" @click="submitReply">
          {{ sendingReply ? '发送中' : '发送' }}
        </view>
      </view>
    </template>

    <view v-else class="empty">帖子不存在或已删除</view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { discussDetailApi, discussLoveApi, replyListApi, replyAddApi, voteViewApi, voteSubmitApi } from '@/api/discuss'
import { useUserStore } from '@/store/user'
import { shortTime } from '@/utils/dict'

const userStore = useUserStore()

const discussId = ref(null)
const loading = ref(true)
const detail = ref(null)
const replies = ref([])
const voteInfo = ref(null)
const selectedVote = ref([])
const replyText = ref('')
const sendingReply = ref(false)
const submittingVote = ref(false)

const authorInitial = computed(() => (detail.value?.authorName || '?').charAt(0))

const content = computed(() => {
  const raw = detail.value?.discussContent || ''
  if (!raw) return ''
  const text = String(raw)
  return text.includes('<') ? text : text.replace(/\n/g, '<br/>')
})

const currentId = () => detail.value?.id || detail.value?.discussId || discussId.value

function parseArray(res) {
  return Array.isArray(res) ? res : res?.list || res?.records || []
}

async function loadReplies() {
  try {
    const res = await replyListApi(currentId(), userStore.userInfo?.userId)
    replies.value = parseArray(res)
  } catch (error) {
    replies.value = []
    console.warn('[回复加载失败]', error?.message || error)
  }
}

async function loadVote() {
  if (!detail.value?.hasVote) {
    voteInfo.value = null
    return
  }
  try {
    voteInfo.value = await voteViewApi(currentId(), userStore.userInfo?.userId)
    selectedVote.value = []
  } catch (error) {
    voteInfo.value = null
    console.warn('[投票加载失败]', error?.message || error)
  }
}

async function loadDetail() {
  loading.value = true
  try {
    detail.value = (await discussDetailApi(discussId.value, userStore.userInfo?.userId)) || null
  } catch (error) {
    detail.value = null
    console.warn('[帖子详情加载失败]', error?.message || error)
  } finally {
    loading.value = false
  }
  if (detail.value) {
    await Promise.all([loadReplies(), loadVote()])
  }
}

function optionKey(option, index) {
  return option?.optionId || option?.id || index + 1
}

function isSelected(option, index) {
  return selectedVote.value.includes(optionKey(option, index))
}

function chooseOption(option, index) {
  if (voteInfo.value?.voted) return
  const key = optionKey(option, index)
  if (voteInfo.value?.isMultiple) {
    const position = selectedVote.value.indexOf(key)
    if (position > -1) selectedVote.value.splice(position, 1)
    else selectedVote.value.push(key)
  } else {
    selectedVote.value = [key]
  }
}

function percent(count, total) {
  const totalNum = Number(total) || 0
  if (!totalNum) return 0
  return Math.round((Number(count) || 0) * 100 / totalNum)
}

async function submitVote() {
  if (submittingVote.value || voteInfo.value?.voted) return
  if (!selectedVote.value.length) {
    uni.showToast({ title: '请先选择选项', icon: 'none' })
    return
  }
  submittingVote.value = true
  try {
    await voteSubmitApi({
      discussId: currentId(),
      optionIds: selectedVote.value,
      userId: userStore.userInfo?.userId
    })
    uni.showToast({ title: '投票成功', icon: 'success' })
    await loadVote()
  } catch (error) {
    console.warn('[投票失败]', error?.message || error)
  } finally {
    submittingVote.value = false
  }
}

async function toggleLove() {
  if (!detail.value) return
  try {
    const res = await discussLoveApi(currentId(), userStore.userInfo?.userId)
    const loved = res?.loved
    detail.value.loved = typeof loved === 'boolean' ? loved : !detail.value.loved
    const count = res?.count ?? res?.loveCount
    if (count !== undefined && count !== null) {
      detail.value.loveCount = Number(count) || 0
    }
  } catch (error) {
    console.warn('[点赞失败]', error?.message || error)
  }
}

async function submitReply() {
  if (sendingReply.value) return
  const text = replyText.value.trim()
  if (!text) {
    uni.showToast({ title: '请输入回复内容', icon: 'none' })
    return
  }
  sendingReply.value = true
  try {
    await replyAddApi({
      discussId: currentId(),
      replyContent: text,
      userId: userStore.userInfo?.userId
    })
    replyText.value = ''
    detail.value.replyCount = Number(detail.value.replyCount || 0) + 1
    uni.showToast({ title: '回复成功', icon: 'success' })
    await loadReplies()
  } catch (error) {
    console.warn('[回复失败]', error?.message || error)
  } finally {
    sendingReply.value = false
  }
}

onLoad((options) => {
  discussId.value = options?.id || options?.discussId
  if (!discussId.value) {
    loading.value = false
    uni.showToast({ title: '缺少帖子ID', icon: 'none' })
    return
  }
  loadDetail()
})
</script>

<style scoped>
.detail-page {
  min-height: 100vh;
  padding: 24rpx 0 220rpx;
}

.head-card {
  padding-bottom: 24rpx;
}

.title-tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
}

.title-tags .tag {
  margin-right: 10rpx;
}

.head-title {
  margin-top: 14rpx;
  font-size: 36rpx;
  font-weight: 700;
  color: #1f2937;
  line-height: 1.45;
}

.author-row {
  margin-top: 24rpx;
  display: flex;
  align-items: center;
}

.avatar {
  width: 68rpx;
  height: 68rpx;
  border-radius: 50%;
  background: #2f6bff;
  color: #ffffff;
  font-size: 30rpx;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.author-info {
  flex: 1;
  margin-left: 16rpx;
  display: flex;
  flex-direction: column;
}

.author-name {
  font-size: 27rpx;
  color: #1f2937;
  font-weight: 600;
}

.author-time {
  margin-top: 6rpx;
  font-size: 22rpx;
  color: #8a94a6;
}

.like-btn {
  padding: 10rpx 24rpx;
  border-radius: 999rpx;
  background: #f1f3f9;
  display: flex;
  align-items: center;
}

.like-btn.loved {
  background: #feecec;
}

.like-text {
  font-size: 24rpx;
  color: #6b7280;
}

.like-btn.loved .like-text {
  color: #dc2626;
}

.like-count {
  margin-left: 8rpx;
  font-size: 24rpx;
  color: #2f6bff;
  font-weight: 600;
}

.content {
  font-size: 28rpx;
  color: #374151;
  line-height: 1.85;
  word-break: break-word;
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16rpx;
}

.section-title {
  font-size: 29rpx;
  font-weight: 600;
  color: #1f2937;
}

.vote-total {
  margin-bottom: 18rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.voted-tip {
  color: #16a34a;
}

.vote-option {
  margin-bottom: 16rpx;
  padding: 20rpx 22rpx;
  border: 1rpx solid #e5e9f2;
  border-radius: 16rpx;
}

.vote-option.selected {
  border-color: #2f6bff;
  background: #f2f6ff;
}

.vote-option.voted {
  background: #fafbff;
}

.vote-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.vote-text {
  font-size: 27rpx;
  color: #374151;
}

.vote-count {
  font-size: 23rpx;
  color: #8a94a6;
}

.vote-bar {
  margin-top: 14rpx;
  height: 12rpx;
  border-radius: 6rpx;
  background: #eef1f7;
  overflow: hidden;
}

.vote-bar-inner {
  height: 100%;
  border-radius: 6rpx;
  background: #2f6bff;
}

.vote-submit {
  margin-top: 24rpx;
}

.submit-btn {
  height: 80rpx;
  line-height: 80rpx;
  text-align: center;
  border-radius: 40rpx;
  background: #2f6bff;
  color: #ffffff;
  font-size: 28rpx;
  font-weight: 600;
}

.submit-btn.disabled {
  opacity: 0.5;
}

.reply-list {
  margin-top: 8rpx;
}

.reply-item {
  padding: 20rpx 0;
  border-bottom: 1rpx solid #eef1f7;
}

.reply-item:last-child {
  border-bottom: none;
}

.reply-head {
  display: flex;
  align-items: center;
}

.reply-avatar {
  width: 56rpx;
  height: 56rpx;
  border-radius: 50%;
  background: #10b981;
  color: #ffffff;
  font-size: 24rpx;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.reply-info {
  margin-left: 14rpx;
  display: flex;
  flex-direction: column;
}

.reply-name {
  font-size: 26rpx;
  color: #1f2937;
  font-weight: 600;
}

.reply-time {
  margin-top: 4rpx;
  font-size: 21rpx;
  color: #9aa3b2;
}

.reply-content {
  margin-top: 14rpx;
  padding-left: 70rpx;
  font-size: 27rpx;
  color: #374151;
  line-height: 1.7;
  word-break: break-word;
}

.comment-list {
  margin: 14rpx 0 0 70rpx;
  padding: 14rpx 18rpx;
  background: #f7f9fc;
  border-radius: 12rpx;
}

.comment-item {
  padding: 4rpx 0;
  font-size: 24rpx;
  color: #4b5563;
  line-height: 1.6;
}

.comment-name {
  color: #2f6bff;
}

.empty-small {
  padding: 36rpx 0;
  text-align: center;
  font-size: 25rpx;
  color: #9aa3b2;
}

/* 底部回复栏 */
.reply-bar {
  position: fixed;
  right: 0;
  bottom: 0;
  left: 0;
  z-index: 20;
  padding: 18rpx 24rpx calc(18rpx + env(safe-area-inset-bottom));
  display: flex;
  align-items: flex-end;
  background: #ffffff;
  box-shadow: 0 -6rpx 20rpx rgba(31, 41, 55, 0.06);
}

.reply-input {
  flex: 1;
  min-height: 72rpx;
  max-height: 200rpx;
  padding: 16rpx 20rpx;
  background: #f5f7fb;
  border-radius: 16rpx;
  font-size: 26rpx;
  color: #1f2937;
  line-height: 1.5;
}

.send-btn {
  width: 130rpx;
  height: 72rpx;
  margin-left: 16rpx;
  line-height: 72rpx;
  text-align: center;
  border-radius: 36rpx;
  background: #2f6bff;
  color: #ffffff;
  font-size: 26rpx;
  font-weight: 600;
  flex-shrink: 0;
}

.send-btn.disabled {
  opacity: 0.5;
}
</style>
