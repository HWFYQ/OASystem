<template>
  <view class="page">
    <view v-if="loading" class="tip">加载中...</view>
    <view v-else-if="!mail" class="tip">邮件不存在或已删除</view>

    <template v-else>
      <view class="card">
        <text class="subject">{{ mail.subject || '(无主题)' }}</text>
        <view class="meta">
          <text class="sender">{{ mail.senderName || mail.senderEmail || '未知发件人' }}</text>
          <text class="time">{{ mail.sendTime }}</text>
        </view>
        <view v-if="mail.toEmails || mail.toList" class="meta-line">
          收件人：{{ toText }}
        </view>
      </view>

      <view class="card body-card">
        <rich-text v-if="content" :nodes="content" />
        <text v-else class="empty-body">（无正文）</text>
      </view>

      <view class="actions">
        <view class="action" @click="reply">回复</view>
        <view class="action" @click="toggleStar">{{ starred ? '取消星标' : '标为星标' }}</view>
        <view class="action danger" @click="removeMail">删除</view>
      </view>
    </template>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import {
  mailDeleteApi,
  mailDetailApi,
  mailReadApi,
  mailStarApi
} from '@/api/mail'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()
const mailId = ref('')
const mail = ref(null)
const loading = ref(false)
const starred = ref(false)

const content = computed(() => mail.value?.content || mail.value?.inMailContent || '')
const toText = computed(() => {
  const value = mail.value?.toEmails || mail.value?.toList || ''
  if (Array.isArray(value)) return value.join('，')
  return String(value)
})

async function loadDetail() {
  loading.value = true
  try {
    const data = await mailDetailApi(mailId.value, userStore.userInfo?.userId)
    mail.value = data || null
    starred.value = Boolean(data?.starred)
    const pkId = data?.pkId
    if (pkId) {
      mailReadApi(pkId).catch(() => {})
    }
  } catch (error) {
    console.warn('[邮件详情失败]', error.message)
  } finally {
    loading.value = false
  }
}

function reply() {
  const to = mail.value?.senderEmail || ''
  const subject = mail.value?.subject?.startsWith('Re:')
    ? mail.value.subject
    : `Re: ${mail.value?.subject || ''}`
  uni.navigateTo({
    url: `/pages/mail/compose?to=${encodeURIComponent(to)}&subject=${encodeURIComponent(subject)}`
  })
}

async function toggleStar() {
  const pkId = mail.value?.pkId
  if (!pkId) {
    uni.showToast({ title: '当前邮件不支持星标', icon: 'none' })
    return
  }
  try {
    await mailStarApi(pkId, !starred.value)
    starred.value = !starred.value
    uni.showToast({ title: starred.value ? '已标星' : '已取消', icon: 'none' })
  } catch (error) {
    uni.showToast({ title: error.message || '操作失败', icon: 'none' })
  }
}

function removeMail() {
  uni.showModal({
    title: '删除邮件',
    content: '删除后可在已删除中找回，确定删除吗？',
    success: async (res) => {
      if (!res.confirm) return
      try {
        await mailDeleteApi(mailId.value, userStore.userInfo?.userId)
        uni.showToast({ title: '已删除', icon: 'success' })
        setTimeout(() => uni.navigateBack(), 500)
      } catch (error) {
        uni.showToast({ title: error.message || '删除失败', icon: 'none' })
      }
    }
  })
}

onLoad((options) => {
  mailId.value = options?.id || ''
  if (!mailId.value) {
    uni.showToast({ title: '缺少邮件ID', icon: 'none' })
    return
  }
  loadDetail()
})
</script>

<style scoped>
.page {
  min-height: 100vh;
  background: #f4f6fb;
  padding: 24rpx;
}

.card {
  background: #ffffff;
  border-radius: 24rpx;
  padding: 28rpx;
  margin-bottom: 20rpx;
}

.subject {
  font-size: 34rpx;
  font-weight: 700;
  color: #111827;
}

.meta {
  display: flex;
  justify-content: space-between;
  margin-top: 18rpx;
}

.sender {
  font-size: 27rpx;
  color: #374151;
}

.time {
  font-size: 23rpx;
  color: #9aa3b2;
}

.meta-line {
  margin-top: 12rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.body-card {
  min-height: 300rpx;
  font-size: 29rpx;
  color: #1f2937;
  line-height: 1.7;
}

.empty-body {
  color: #9aa3b2;
  font-size: 26rpx;
}

.actions {
  display: flex;
  margin-top: 10rpx;
}

.action {
  flex: 1;
  height: 84rpx;
  line-height: 84rpx;
  margin: 0 8rpx;
  text-align: center;
  border-radius: 42rpx;
  background: #ffffff;
  color: #2f6bff;
  font-size: 27rpx;
}

.action.danger {
  color: #dc2626;
}

.tip {
  padding: 120rpx 0;
  text-align: center;
  color: #9aa3b2;
  font-size: 26rpx;
}
</style>
