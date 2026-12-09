<template>
  <main class="login-page">
    <section class="login-shell">
      <aside class="showcase-panel">
        <div class="brand-line"><span class="brand-icon"><el-icon><OfficeBuilding /></el-icon></span><span>{{ systemName }}</span></div>
        <div class="showcase-copy">
          <p class="showcase-kicker">INTELLIGENT OFFICE</p>
          <h1>让协作更简单</h1>
          <p>统一处理流程、任务、沟通与日程，让每一项工作都有清晰进展。</p>
        </div>
        <div class="showcase-visual" aria-hidden="true">
          <div class="visual-orbit orbit-a"></div><div class="visual-orbit orbit-b"></div>
          <div class="visual-card visual-card-top"><el-icon><DataAnalysis /></el-icon><span>工作数据</span></div>
          <div class="visual-card visual-card-bottom"><el-icon><CircleCheck /></el-icon><span>流程协同</span></div>
          <div class="visual-center"><el-icon><OfficeBuilding /></el-icon></div>
        </div>
        <div class="feature-list">
          <div><el-icon><CircleCheck /></el-icon><span>流程协同</span><small>审批动态统一管理</small></div>
          <div><el-icon><CircleCheck /></el-icon><span>数据看板</span><small>业务数据实时汇总</small></div>
          <div><el-icon><CircleCheck /></el-icon><span>安全可靠</span><small>验证码保护登录入口</small></div>
        </div>
        <p class="copyright">{{ copyright }}</p>
      </aside>

      <section class="login-panel">
        <div class="form-wrap">
          <div class="mobile-brand"><span class="brand-icon"><el-icon><OfficeBuilding /></el-icon></span><span>{{ systemName }}</span></div>
          <div class="form-heading"><p>{{ isRegister ? 'CREATE ACCOUNT' : 'WELCOME BACK' }}</p><h2>{{ isRegister ? '创建账号' : '欢迎登录' }}</h2><i></i><span>{{ systemName }}</span></div>
          <el-form ref="formRef" :model="form" :rules="currentRules" :validate-on-rule-change="false" @keyup.enter="onSubmit">
            <el-form-item v-if="isRegister" prop="realName"><el-input v-model.trim="form.realName" size="large" placeholder="请输入姓名" :prefix-icon="User" autocomplete="name" /></el-form-item>
            <el-form-item prop="userName"><el-input v-model.trim="form.userName" size="large" :placeholder="isRegister ? '请输入用户名（登录账号）' : '请输入登录账号'" :prefix-icon="User" autocomplete="username" /></el-form-item>
            <el-form-item prop="password"><el-input v-model="form.password" size="large" type="password" show-password :placeholder="isRegister ? '请输入密码（至少 6 位）' : '请输入密码'" :prefix-icon="Lock" :autocomplete="isRegister ? 'new-password' : 'current-password'" /></el-form-item>
            <el-form-item v-if="isRegister" prop="confirmPassword"><el-input v-model="form.confirmPassword" size="large" type="password" show-password placeholder="请再次输入密码" :prefix-icon="Lock" autocomplete="new-password" /></el-form-item>
            <el-form-item v-if="isRegister" prop="employeeNo"><el-input v-model.trim="form.employeeNo" size="large" placeholder="请输入工号" :prefix-icon="Postcard" autocomplete="off" /></el-form-item>
            <el-form-item v-if="isRegister" prop="companyEmail"><el-input v-model.trim="form.companyEmail" size="large" maxlength="255" placeholder="请输入公司邮箱" :prefix-icon="Message" autocomplete="email" /></el-form-item>
            <el-form-item v-if="isRegister" prop="mobile"><el-input v-model.trim="form.mobile" size="large" maxlength="11" placeholder="请输入手机号" :prefix-icon="Phone" autocomplete="tel" /></el-form-item>
            <el-form-item v-if="!isRegister && captchaEnabled" prop="captchaCode" class="captcha-field">
              <el-input v-model.trim="form.captchaCode" size="large" maxlength="4" placeholder="请输入验证码" :prefix-icon="CircleCheck" autocomplete="off" />
              <button class="captcha-image" type="button" title="点击刷新验证码" :disabled="captchaLoading" @click="refreshCaptcha"><img v-if="captchaImage" :src="captchaImage" :alt="isRegister ? '注册验证码' : '登录验证码'"></button>
              <button class="captcha-refresh" type="button" title="刷新验证码" :disabled="captchaLoading" @click="refreshCaptcha"><el-icon :class="{ rotating: captchaLoading }"><RefreshRight /></el-icon></button>
            </el-form-item>
            <el-button class="submit-button" type="primary" size="large" :loading="loading" @click="onSubmit">{{ isRegister ? '注 册' : '登 录' }}</el-button>
            <div v-if="isRegister || registerEnabled" class="form-switch"><span>{{ isRegister ? '已有账号？' : '还没有账号？' }}</span><button type="button" @click="switchMode">{{ isRegister ? '返回登录' : '注册账号' }}</button></div>
          </el-form>
        </div>
      </section>
    </section>
  </main>
</template>

<script setup>
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { useSystemSettingsStore } from '@/stores/settings'
import { captchaApi, registerApi } from '@/api/system'
import { CircleCheck, DataAnalysis, Lock, Message, OfficeBuilding, Phone, Postcard, RefreshRight, User } from '@element-plus/icons-vue'

const isRegister = ref(false)
const form = reactive({ userName: 'admin', employeeNo: '', password: '123456', confirmPassword: '', realName: '', mobile: '', companyEmail: '', captchaCode: '', captchaId: '' })
const loginBaseRules = {
  userName: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}
const registerRules = {
  realName: [{ required: true, message: '请输入真实姓名', trigger: 'blur' }, { max: 50, message: '姓名不能超过 50 个字符', trigger: 'blur' }],
  userName: [{ required: true, message: '请输入用户名', trigger: 'blur' }, { pattern: /^[a-zA-Z0-9_]{3,20}$/, message: '用户名须为 3-20 位字母、数字或下划线', trigger: 'blur' }],
  employeeNo: [{ required: true, message: '请输入工号', trigger: 'blur' }, { pattern: /^[a-zA-Z0-9_-]{2,30}$/, message: '工号须为 2-30 位字母、数字、下划线或横线', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }, { min: 6, max: 50, message: '密码长度须为 6-50 位', trigger: 'blur' }],
  confirmPassword: [{ required: true, message: '请再次输入密码', trigger: 'blur' }, { validator: (_rule, value, callback) => value === form.password ? callback() : callback(new Error('两次输入的密码不一致')), trigger: 'blur' }],
  mobile: [{ required: true, message: '请输入手机号', trigger: 'blur' }, { pattern: /^1[3-9]\d{9}$/, message: '手机号格式不正确', trigger: 'blur' }],
  companyEmail: [{ required: true, message: '请输入公司邮箱', trigger: 'blur' }, { pattern: /^[A-Za-z0-9+._%-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/, message: '公司邮箱格式不正确', trigger: 'blur' }]
}
const formRef = ref()
const loading = ref(false)
const captchaLoading = ref(false)
const captchaImage = ref('')
const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const systemSettingsStore = useSystemSettingsStore()
const systemName = computed(() => systemSettingsStore.systemName)
const copyright = computed(() => systemSettingsStore.copyright)
const registerEnabled = computed(() => systemSettingsStore.registerEnabled)
const captchaEnabled = computed(() => systemSettingsStore.captchaEnabled)
const currentRules = computed(() => {
  if (isRegister.value) return registerRules
  if (!captchaEnabled.value) return loginBaseRules
  return {
    ...loginBaseRules,
    captchaCode: [
      { required: true, message: '请输入验证码', trigger: 'blur' },
      { min: 4, max: 4, message: '请输入 4 位验证码', trigger: 'blur' }
    ]
  }
})

async function refreshCaptcha() {
  if (!captchaEnabled.value) {
    form.captchaId = ''
    form.captchaCode = ''
    captchaImage.value = ''
    return
  }
  captchaLoading.value = true
  try {
    const captcha = await captchaApi()
    form.captchaId = captcha?.captchaId || ''
    form.captchaCode = ''
    captchaImage.value = captcha?.image || ''
  } catch (_) {
    form.captchaId = ''
    captchaImage.value = ''
    ElMessage.error('验证码加载失败，请刷新后重试')
  } finally {
    captchaLoading.value = false
  }
}

async function onSubmit() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) return
  if (!isRegister.value && captchaEnabled.value && !form.captchaId) {
    ElMessage.error('验证码已失效，请刷新验证码后重试')
    await refreshCaptcha()
    return
  }

  loading.value = true
  try {
    if (isRegister.value) {
      await registerApi({
        userName: form.userName,
        employeeNo: form.employeeNo,
        password: form.password,
        realName: form.realName,
        mobile: form.mobile,
        companyEmail: form.companyEmail
      })
      ElMessage.success('注册申请已提交，请等待系统管理员审批')
      switchMode(false)
    } else {
      await userStore.login(form)
      ElMessage.success('登录成功')
      const redirect = route.query.redirect
      const safeRedirect = typeof redirect === 'string'
        && /^\/[\w\-/?=&%#.]*$/.test(redirect)
      // 系统管理员进入平台治理工作台；业务角色进入业务首页
      const fallback = userStore.isSystemAdmin ? '/system/home' : '/dashboard'
      const target = safeRedirect && !redirect.startsWith('/login') && !redirect.startsWith('/404') ? redirect : fallback
      router.replace(target).catch(() => router.replace(fallback))
    }
  } catch (error) {
    if (!isRegister.value && captchaEnabled.value) await refreshCaptcha()
  } finally {
    loading.value = false
  }
}

function switchMode(target) {
  const nextMode = typeof target === 'boolean' ? target : !isRegister.value
  if (nextMode && !registerEnabled.value) return
  isRegister.value = nextMode
  form.userName = isRegister.value ? '' : 'admin'
  form.employeeNo = ''
  form.password = isRegister.value ? '' : '123456'
  form.confirmPassword = ''
  form.realName = ''
  form.mobile = ''
  form.companyEmail = ''
  form.captchaCode = ''
  nextTick(() => formRef.value?.clearValidate())
  if (!isRegister.value) refreshCaptcha()
}

onMounted(async () => {
  if (!systemSettingsStore.loaded) await systemSettingsStore.loadPublic().catch(() => {})
  await refreshCaptcha()
})
</script>

<style scoped lang="scss">
.login-page { min-height: 100vh; display: grid; place-items: stretch; padding: 0; background: #fff; }.login-shell { width: 100%; min-height: 100vh; display: grid; grid-template-columns: 1.08fr .92fr; overflow: hidden; background: #fff; border: 0; border-radius: 0; box-shadow: none; }.showcase-panel { position: relative; display: flex; flex-direction: column; overflow: hidden; padding: 42px 46px 30px; color: #fff; background: #2878e8; }.showcase-panel::before, .showcase-panel::after { position: absolute; content: ''; border: 1px solid rgba(255,255,255,.17); border-radius: 50%; }.showcase-panel::before { width: 590px; height: 590px; top: -255px; right: -225px; }.showcase-panel::after { width: 440px; height: 440px; right: -145px; bottom: -205px; }.brand-line, .mobile-brand { position: relative; z-index: 1; display: inline-flex; align-items: center; gap: 10px; font-size: 19px; font-weight: 700; }.brand-icon { width: 34px; height: 34px; display: grid; place-items: center; border: 1px solid rgba(255,255,255,.5); border-radius: 10px; font-size: 20px; }.showcase-copy { position: relative; z-index: 1; margin-top: 72px; }.showcase-kicker { margin: 0; color: rgba(255,255,255,.72); font-size: 11px; font-weight: 700; letter-spacing: 1.5px; }.showcase-copy h1 { margin: 11px 0; color: #fff; font-size: 36px; letter-spacing: 1px; }.showcase-copy > p:last-child { max-width: 370px; margin: 0; color: rgba(255,255,255,.82); font-size: 15px; line-height: 1.8; }.showcase-visual { position: relative; z-index: 1; width: 100%; height: 205px; margin: 12px 0 4px; }.visual-orbit { position: absolute; left: 50%; top: 52%; border: 1px solid rgba(255,255,255,.35); border-radius: 50%; transform: translate(-50%, -50%) rotate(-19deg); }.orbit-a { width: 295px; height: 116px; }.orbit-b { width: 338px; height: 135px; transform: translate(-50%, -50%) rotate(23deg); }.visual-center { position: absolute; left: 50%; top: 52%; width: 67px; height: 67px; display: grid; place-items: center; border: 7px solid rgba(255,255,255,.3); border-radius: 20px; background: #fff; color: #2878e8; font-size: 32px; transform: translate(-50%, -50%); box-shadow: 0 12px 28px rgba(16, 69, 151, .22); }.visual-card { position: absolute; display: grid; gap: 5px; justify-items: center; padding: 11px 13px; border: 1px solid rgba(255,255,255,.4); border-radius: 10px; background: rgba(255,255,255,.15); backdrop-filter: blur(4px); color: #fff; font-size: 11px; }.visual-card .el-icon { font-size: 21px; }.visual-card-top { top: 26px; right: 56px; }.visual-card-bottom { bottom: 18px; left: 48px; }.feature-list { position: relative; z-index: 1; display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; margin-top: auto; padding: 18px 0; border-top: 1px solid rgba(255,255,255,.22); }.feature-list div { display: grid; gap: 5px; }.feature-list .el-icon { color: #d9ebff; font-size: 19px; }.feature-list span { font-size: 13px; font-weight: 600; }.feature-list small { color: rgba(255,255,255,.68); font-size: 11px; line-height: 1.45; }.copyright { position: relative; z-index: 1; margin: 0; color: rgba(255,255,255,.62); font-size: 10px; letter-spacing: .7px; }
.login-panel { display: grid; place-items: center; padding: 46px; background: #fff; }.form-wrap { width: min(100%, 370px); }.mobile-brand { display: none; color: #2878e8; }.mobile-brand .brand-icon { border-color: #cbdfff; }.form-heading { text-align: center; }.form-heading p { margin: 0; color: #2878e8; font-size: 11px; font-weight: 700; letter-spacing: 1.4px; }.form-heading h2 { margin: 10px 0 9px; color: #1f2e4d; font-size: 28px; }.form-heading i { display: block; width: 34px; height: 3px; margin: 0 auto 12px; border-radius: 3px; background: #2878e8; }.form-heading span { color: #8b98ae; font-size: 13px; }.el-form { margin-top: 32px; }.el-form-item { margin-bottom: 18px; }.el-form :deep(.el-input__wrapper) { min-height: 50px; padding: 1px 15px; background: #fbfcff; }.el-form :deep(.el-input__prefix) { color: #71809a; font-size: 18px; }.captcha-field :deep(.el-form-item__content) { display: grid; grid-template-columns: minmax(0, 1fr) 112px 34px; gap: 8px; }.captcha-image { height: 50px; padding: 0; overflow: hidden; border: 1px solid #e1e9f3; border-radius: 7px; background: #f7faff; cursor: pointer; }.captcha-image img { width: 100%; height: 100%; object-fit: cover; }.captcha-refresh { display: grid; place-items: center; height: 50px; padding: 0; border: 0; background: transparent; color: #61718a; font-size: 20px; cursor: pointer; }.captcha-refresh:hover { color: #2878e8; }.rotating { animation: rotate .7s linear infinite; }.submit-button { width: 100%; height: 50px; margin-top: 4px; border-radius: 7px; font-size: 16px; font-weight: 600; box-shadow: 0 8px 18px rgba(40, 120, 232, .22); }.form-switch { display: flex; justify-content: center; gap: 5px; margin-top: 18px; color: #8b98ae; font-size: 13px; }.form-switch button { padding: 0; border: 0; background: transparent; color: #2878e8; font: inherit; cursor: pointer; }.form-switch button:hover { color: #1765cf; text-decoration: underline; }@keyframes rotate { to { transform: rotate(360deg); } }
@media (max-width: 860px) { .login-page { padding: 18px; }.login-shell { min-height: auto; grid-template-columns: 1fr; max-width: 530px; }.showcase-panel { display: none; }.login-panel { min-height: 640px; padding: 42px 32px; }.mobile-brand { display: inline-flex; margin-bottom: 36px; } } @media (max-width: 440px) { .login-page { padding: 0; }.login-shell { min-height: 100vh; border: 0; border-radius: 0; }.login-panel { padding: 38px 24px; }.captcha-field :deep(.el-form-item__content) { grid-template-columns: minmax(0, 1fr) 100px 28px; gap: 6px; } }
.login-page, .login-shell, .login-panel { background: var(--oa-surface); }
.showcase-panel { background: var(--oa-primary); }
.visual-center, .mobile-brand, .form-heading p, .captcha-refresh:hover, .form-switch button { color: var(--oa-primary); }
.form-heading h2 { color: var(--oa-text); }
.form-heading i { background: var(--oa-primary); }
.form-heading span, .form-switch { color: var(--oa-muted); }
.el-form :deep(.el-input__wrapper) { background: var(--oa-surface-muted); }
</style>
