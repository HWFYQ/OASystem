<template>
  <view class="login-page">
    <!-- 顶部品牌区 -->
    <view class="brand">
      <view class="logo">OA</view>
      <view class="brand-title">智慧OA办公平台</view>
      <view class="brand-sub">移动审批 · 随时随地</view>
    </view>

    <!-- 登录表单 -->
    <view class="login-card">
      <view class="field">
        <text class="field-label">账号</text>
        <input
          v-model="form.userName"
          class="field-input"
          type="text"
          placeholder="请输入登录账号"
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
          placeholder="请输入密码"
          placeholder-class="ph"
          :disabled="loading"
          @confirm="handleLogin"
        />
        <view class="eye" @click="showPassword = !showPassword">
          <image class="eye-icon" :src="showPassword ? eyeOn : eyeOff" mode="aspectFit" />
        </view>
      </view>

      <view v-if="captchaEnabled" class="field">
        <text class="field-label">验证码</text>
        <view class="captcha-row">
          <input
            v-model="form.captchaCode"
            class="field-input captcha-input"
            type="text"
            maxlength="4"
            placeholder="请输入验证码"
            placeholder-class="ph"
            :disabled="loading"
            @confirm="handleLogin"
          />
          <view class="captcha-box" @click="loadCaptcha">
            <image v-if="captchaImage" class="captcha-img" :src="captchaImage" mode="aspectFit" />
            <text v-else class="captcha-refresh">点击获取</text>
          </view>
        </view>
      </view>

      <view class="btn-primary login-btn" :class="{ disabled: loading }" @click="handleLogin">
        {{ loading ? '登录中...' : '登 录' }}
      </view>

      <view v-if="registerEnabled" class="register-entry" @click="goRegister">
        还没有账号？<text class="register-link">注册账号</text>
      </view>
    </view>
  </view>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { useUserStore } from '@/store/user'
import { captchaApi, settingPublicApi } from '@/api/auth'

const userStore = useUserStore()

const form = reactive({
  userName: uni.getStorageSync('oa_mobile_last_user') || '',
  password: '',
  captchaCode: ''
})
const loading = ref(false)
const showPassword = ref(false)
const eyeOn = '/static/eye-on.png'
const eyeOff = '/static/eye-off.png'
// 图形验证码：后端开关为 login.captcha，开启时必须带 captchaId + captchaCode
const captchaEnabled = ref(false)
const captchaImage = ref('')
const captchaId = ref('')
// 是否开放自助注册，由后端 login.enableRegister 开关控制（默认开放，与 PC 一致）
const registerEnabled = ref(true)

// 已登录直接进入工作台，避免每次打开都停留在登录页
onLoad(() => {
  if (userStore.isLogin) {
    uni.switchTab({ url: '/pages/index/index' })
    return
  }
  loadCaptcha()
  loadSettings()
})

/** 读取公共系统设置，决定是否显示「注册账号」入口 */
async function loadSettings() {
  try {
    const values = (await settingPublicApi()) || {}
    if (values['login.enableRegister'] !== undefined) {
      registerEnabled.value = String(values['login.enableRegister']) !== 'false'
    }
  } catch (error) {
    console.warn('[系统设置加载失败]', error?.message || error)
  }
}

function goRegister() {
  uni.navigateTo({ url: '/pages/register/register' })
}

/** 拉取验证码；后端关闭时返回 { enabled: 'false' } */
async function loadCaptcha() {
  try {
    const data = await captchaApi()
    if (!data || String(data.enabled) === 'false' || !data.image) {
      captchaEnabled.value = false
      captchaId.value = ''
      captchaImage.value = ''
      return
    }
    captchaEnabled.value = true
    captchaId.value = data.captchaId || ''
    captchaImage.value = data.image || ''
    form.captchaCode = ''
  } catch (error) {
    console.warn('[验证码加载失败]', error?.message || error)
  }
}

async function handleLogin() {
  if (loading.value) return
  if (!form.userName.trim()) {
    uni.showToast({ title: '请输入账号', icon: 'none' })
    return
  }
  if (!form.password) {
    uni.showToast({ title: '请输入密码', icon: 'none' })
    return
  }
  if (captchaEnabled.value && !form.captchaCode.trim()) {
    uni.showToast({ title: '请输入验证码', icon: 'none' })
    return
  }

  loading.value = true
  try {
    await userStore.login({
      userName: form.userName.trim(),
      password: form.password,
      captchaId: captchaId.value,
      captchaCode: form.captchaCode.trim()
    })
    // 记住上次登录账号，下次打开不用重新输入
    uni.setStorageSync('oa_mobile_last_user', form.userName.trim())
    uni.showToast({ title: '登录成功', icon: 'success' })
    // tabBar 页面必须用 switchTab 跳转
    setTimeout(() => {
      uni.switchTab({ url: '/pages/index/index' })
    }, 300)
  } catch (error) {
    // 错误提示已由 request.js 统一弹出，这里只记录日志
    console.warn('[登录失败]', error.message)
    // 验证码一次性使用，失败后必须换一张
    if (captchaEnabled.value) loadCaptcha()
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  position: relative;
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  padding: 0 40rpx;
  overflow: hidden;
  /* 浅蓝渐变底：模板同款清爽配色，深浅层次保证文字清晰 */
  background: linear-gradient(180deg, #cfe3ff 0%, #e2eeff 30%, #f2f8ff 58%, #f7fbff 100%);
}

/* 背景光斑：让留白区域不显得空 */
.login-page::before,
.login-page::after {
  content: '';
  position: absolute;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.1);
}

.login-page::before {
  top: -180rpx;
  right: -140rpx;
  width: 460rpx;
  height: 460rpx;
}

.login-page::after {
  top: 300rpx;
  left: -180rpx;
  width: 420rpx;
  height: 420rpx;
}

.brand {
  position: relative;
  z-index: 1;
  padding-top: 150rpx;
  padding-bottom: 56rpx;
  color: #12325e;
  text-align: center;
}

.logo {
  width: 112rpx;
  height: 112rpx;
  line-height: 112rpx;
  margin: 0 auto 24rpx;
  border-radius: 32rpx;
  background: #ffffff;
  box-shadow: 0 10rpx 26rpx rgba(25, 55, 110, 0.12);
  color: #2f6bff;
  font-size: 40rpx;
  font-weight: 700;
  letter-spacing: 2rpx;
}

.brand-title {
  font-size: 40rpx;
  font-weight: 700;
  letter-spacing: 2rpx;
}

.brand-sub {
  margin-top: 12rpx;
  font-size: 25rpx;
  color: #4a678f;
}

.login-card {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 640rpx;
  margin: 0 auto;
  background: #ffffff;
  border-radius: 28rpx;
  padding: 40rpx 34rpx 34rpx;
  box-shadow: 0 16rpx 48rpx rgba(31, 41, 55, 0.14);
}

.field {
  position: relative;
  margin-bottom: 30rpx;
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

/* ===== 图形验证码 ===== */
.captcha-row {
  display: flex;
  align-items: center;
}

.captcha-input {
  flex: 1;
  min-width: 0;
}

.captcha-box {
  flex-shrink: 0;
  width: 220rpx;
  height: 86rpx;
  margin-left: 18rpx;
  border-radius: 18rpx;
  background: #f4f6fb;
  border: 1rpx solid #e3e9f4;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
}

.captcha-img {
  width: 100%;
  height: 100%;
}

.captcha-refresh {
  font-size: 24rpx;
  color: #2f6bff;
}

.login-btn {
  margin-top: 10rpx;
}

.register-entry {
  margin-top: 28rpx;
  text-align: center;
  font-size: 25rpx;
  color: #8a94a6;
}

.register-link {
  color: #2f6bff;
  font-weight: 600;
}
</style>
