<template>
  <view class="page">
    <view class="card">
      <view class="field">
        <text class="label">收件人</text>
        <input v-model="form.to" class="input" placeholder="多个邮箱用逗号分隔" />
      </view>
      <view class="field">
        <text class="label">抄送</text>
        <input v-model="form.cc" class="input" placeholder="选填，多个邮箱用逗号分隔" />
      </view>
      <view class="field">
        <text class="label">主题</text>
        <input v-model="form.subject" class="input" placeholder="请输入邮件主题" maxlength="200" />
      </view>
    </view>

    <view class="card">
      <textarea
        v-model="form.content"
        class="content"
        placeholder="请输入邮件正文"
        maxlength="5000"
      />
    </view>

    <view class="send-bar">
      <view class="send-btn" :class="{ disabled: sending }" @click="submit">
        {{ sending ? '发送中...' : '发送邮件' }}
      </view>
    </view>
  </view>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { mailSendApi } from '@/api/mail'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()
const sending = ref(false)

const form = reactive({
  to: '',
  cc: '',
  subject: '',
  content: ''
})

function splitEmails(text) {
  return String(text || '')
    .split(/[,;，；\s]+/)
    .map((item) => item.trim())
    .filter(Boolean)
}

function validate() {
  if (splitEmails(form.to).length === 0) return '请填写收件人邮箱'
  if (!form.subject.trim()) return '请填写邮件主题'
  if (!form.content.trim()) return '请填写邮件正文'
  return ''
}

async function submit() {
  if (sending.value) return
  const message = validate()
  if (message) {
    uni.showToast({ title: message, icon: 'none' })
    return
  }
  const toList = splitEmails(form.to)
  const ccList = splitEmails(form.cc)
  sending.value = true
  try {
    await mailSendApi({
      inMailTitle: form.subject.trim(),
      // 后端正文按 HTML 存储，换行统一转成 <br>
      inMailContent: form.content.trim().replace(/\n/g, '<br>'),
      inMailPushUserId: userStore.userInfo?.userId,
      inMailPushUserName: userStore.userInfo?.userRealname || userStore.userInfo?.userName || '',
      inMailPushState: 1,
      inMailStatus: 1,
      mailtype: 1,
      mailnumberId: null,
      fromEmail: userStore.userInfo?.email || userStore.userInfo?.userEmail || '',
      toList,
      ccList,
      reciverIds: toList
    })
    uni.showToast({ title: '发送成功', icon: 'success' })
    setTimeout(() => uni.navigateBack(), 700)
  } catch (error) {
    uni.showToast({ title: error.message || '发送失败', icon: 'none' })
  } finally {
    sending.value = false
  }
}

onLoad((options) => {
  if (options?.to) form.to = decodeURIComponent(options.to)
  if (options?.subject) form.subject = decodeURIComponent(options.subject)
})
</script>

<style scoped>
.page {
  min-height: 100vh;
  background: #f4f6fb;
  padding: 24rpx 24rpx 180rpx;
}

.card {
  background: #ffffff;
  border-radius: 24rpx;
  padding: 8rpx 28rpx;
  margin-bottom: 20rpx;
}

.field {
  display: flex;
  align-items: center;
  min-height: 92rpx;
}

.field + .field {
  border-top: 1rpx solid #f0f2f7;
}

.label {
  width: 120rpx;
  font-size: 27rpx;
  color: #6b7280;
}

.input {
  flex: 1;
  font-size: 28rpx;
  color: #1f2937;
}

.content {
  width: 100%;
  height: 520rpx;
  padding: 20rpx 0;
  font-size: 29rpx;
  line-height: 1.6;
  color: #1f2937;
}

.send-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 16rpx 24rpx calc(16rpx + env(safe-area-inset-bottom));
  background: #ffffff;
  border-top: 1rpx solid #eef1f6;
}

.send-btn {
  height: 88rpx;
  line-height: 88rpx;
  border-radius: 44rpx;
  background: #2f6bff;
  color: #ffffff;
  text-align: center;
  font-size: 30rpx;
}

.send-btn.disabled {
  opacity: 0.6;
}
</style>
