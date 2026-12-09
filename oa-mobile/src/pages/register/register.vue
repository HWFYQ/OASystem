<template>
  <view class="register-page">
    <!-- 返回条 -->
    <view class="status-bar"></view>
    <view class="nav">
      <view class="back-btn" @click="goBack">
        <text class="back-icon">‹</text>
      </view>
      <text class="nav-title">注册账号</text>
      <view class="nav-holder"></view>
    </view>

    <scroll-view class="form-scroll" :scroll-y="true">
      <view class="register-card">
        <view class="card-title">填写账号信息</view>
        <view class="card-sub">提交后需系统管理员审批，通过后即可登录</view>

        <view class="field">
          <text class="field-label">真实姓名</text>
          <input
            v-model="form.realName"
            class="field-input"
            type="text"
            maxlength="50"
            placeholder="请输入真实姓名"
            placeholder-class="ph"
            :disabled="loading"
          />
        </view>

        <view class="field">
          <text class="field-label">用户名</text>
          <input
            v-model="form.userName"
            class="field-input"
            type="text"
            maxlength="20"
            placeholder="3-20 位字母、数字或下划线"
            placeholder-class="ph"
            :disabled="loading"
          />
        </view>

        <view class="field">
          <text class="field-label">工号</text>
          <input
            v-model="form.employeeNo"
            class="field-input"
            type="text"
            maxlength="30"
            placeholder="请输入员工工号"
            placeholder-class="ph"
            :disabled="loading"
          />
        </view>

        <view class="field">
          <text class="field-label">手机号</text>
          <input
            v-model="form.mobile"
            class="field-input"
            type="number"
            maxlength="11"
            placeholder="请输入手机号"
            placeholder-class="ph"
            :disabled="loading"
          />
        </view>

        <view class="field">
          <text class="field-label">公司邮箱</text>
          <input
            v-model="form.companyEmail"
            class="field-input"
            type="text"
            maxlength="255"
            placeholder="请输入公司邮箱"
            placeholder-class="ph"
            :disabled="loading"
          />
        </view>

        <view class="field">
          <text class="field-label">密码</text>
          <input
            v-model="form.password"
            class="field-input"
            :password="!showPassword"
            maxlength="50"
            placeholder="6-50 位密码"
            placeholder-class="ph"
            :disabled="loading"
          />
          <view class="eye" @click="showPassword = !showPassword">
            <image class="eye-icon" :src="showPassword ? eyeOn : eyeOff" mode="aspectFit" />
          </view>
        </view>

        <view class="field">
          <text class="field-label">确认密码</text>
          <input
            v-model="form.confirmPassword"
            class="field-input"
            :password="!showPassword"
            maxlength="50"
            placeholder="请再次输入密码"
            placeholder-class="ph"
            :disabled="loading"
            @confirm="handleRegister"
          />
        </view>

        <view class="btn-primary register-btn" :class="{ disabled: loading }" @click="handleRegister">
          {{ loading ? '提交中...' : '提交注册申请' }}
        </view>
      </view>
    </scroll-view>
  </view>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { registerApi } from '@/api/auth'

const loading = ref(false)
const showPassword = ref(false)
const eyeOn = '/static/eye-on.png'
const eyeOff = '/static/eye-off.png'

const form = reactive({
  realName: '',
  userName: '',
  employeeNo: '',
  mobile: '',
  companyEmail: '',
  password: '',
  confirmPassword: ''
})

function goBack() {
  uni.navigateBack({
    delta: 1,
    fail: () => uni.reLaunch({ url: '/pages/login/login' })
  })
}

function toast(title) {
  uni.showToast({ title, icon: 'none', duration: 2200 })
}

/** 与 PC 端注册规则保持一致 */
function validate() {
  if (!form.realName.trim()) return '请输入真实姓名'
  if (!/^[a-zA-Z0-9_]{3,20}$/.test(form.userName.trim())) return '用户名须为 3-20 位字母、数字或下划线'
  if (!/^[a-zA-Z0-9_-]{2,30}$/.test(form.employeeNo.trim())) return '工号须为 2-30 位字母、数字、下划线或横线'
  if (!/^1\d{10}$/.test(form.mobile.trim())) return '请输入正确的 11 位手机号'
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.companyEmail.trim())) return '请输入正确的公司邮箱'
  if (form.password.length < 6 || form.password.length > 50) return '密码长度须为 6-50 位'
  if (form.password !== form.confirmPassword) return '两次输入的密码不一致'
  return ''
}

async function handleRegister() {
  if (loading.value) return
  const message = validate()
  if (message) {
    toast(message)
    return
  }

  loading.value = true
  try {
    await registerApi({
      userName: form.userName.trim(),
      employeeNo: form.employeeNo.trim(),
      password: form.password,
      realName: form.realName.trim(),
      mobile: form.mobile.trim(),
      companyEmail: form.companyEmail.trim()
    })
    uni.showModal({
      title: '提交成功',
      content: '注册申请已提交，请等待系统管理员审批通过后再登录。',
      showCancel: false,
      confirmText: '返回登录',
      success: () => {
        uni.reLaunch({ url: '/pages/login/login' })
      }
    })
  } catch (error) {
    // 错误提示由 request.js 统一弹出（如「系统当前未开放自助注册」）
    console.warn('[注册失败]', error?.message || error)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.register-page {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: #f4f6fb;
}

.status-bar {
  height: var(--status-bar-height);
}

.nav {
  flex: none;
  display: flex;
  align-items: center;
  height: 88rpx;
  padding: 0 24rpx;
  background: #ffffff;
  border-bottom: 1rpx solid #eef1f7;
}

.back-btn {
  width: 60rpx;
  height: 60rpx;
  display: flex;
  align-items: center;
  justify-content: center;
}

.back-icon {
  font-size: 48rpx;
  line-height: 1;
  color: #1f2937;
}

.nav-title {
  flex: 1;
  text-align: center;
  font-size: 32rpx;
  font-weight: 600;
  color: #1f2937;
}

.nav-holder {
  width: 60rpx;
}

.form-scroll {
  flex: 1;
  min-height: 0;
}

.register-card {
  margin: 28rpx 24rpx 48rpx;
  padding: 36rpx 32rpx 32rpx;
  background: #ffffff;
  border-radius: 24rpx;
  box-shadow: 0 12rpx 36rpx rgba(31, 41, 55, 0.08);
}

.card-title {
  font-size: 32rpx;
  font-weight: 700;
  color: #1f2937;
}

.card-sub {
  margin: 10rpx 0 28rpx;
  font-size: 23rpx;
  color: #8a94a6;
}

.field {
  position: relative;
  margin-bottom: 26rpx;
}

.field-label {
  display: block;
  font-size: 24rpx;
  color: #6b7280;
  margin-bottom: 12rpx;
}

.field-input {
  height: 86rpx;
  padding: 0 24rpx;
  background: #f4f6fb;
  border-radius: 18rpx;
  font-size: 30rpx;
  color: #1f2937;
}

.ph {
  color: #b0b7c3;
}

.eye {
  position: absolute;
  right: 12rpx;
  bottom: 13rpx;
  width: 60rpx;
  height: 60rpx;
  display: flex;
  align-items: center;
  justify-content: center;
}

.eye-icon {
  width: 40rpx;
  height: 40rpx;
}

.btn-primary {
  height: 92rpx;
  line-height: 92rpx;
  text-align: center;
  border-radius: 46rpx;
  background: linear-gradient(135deg, #4b82ff, #2f6bff);
  color: #ffffff;
  font-size: 31rpx;
  font-weight: 600;
}

.btn-primary.disabled {
  opacity: 0.6;
}

.register-btn {
  margin-top: 12rpx;
}
</style>
