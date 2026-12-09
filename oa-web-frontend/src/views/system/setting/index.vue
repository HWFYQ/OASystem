<template>
  <div class="system-settings-page" v-loading="loading">
    <header class="page-header">
      <div>
        <p class="page-kicker">SYSTEM SETTINGS</p>
        <h1>系统设置</h1>
        <p>统一维护平台品牌、界面偏好和访问策略。</p>
      </div>
      <div class="header-state">
        <span class="state-dot"></span>
        <div><b>配置服务正常</b><small>最近更新 {{ lastUpdated }}</small></div>
      </div>
    </header>

    <section class="settings-workspace">
      <nav class="section-nav" aria-label="设置分类">
        <button v-for="item in sections" :key="item.key" type="button" :class="{ active: activeSection === item.key }" @click="activeSection = item.key">
          <el-icon><component :is="item.icon" /></el-icon>
          <span><b>{{ item.title }}</b><small>{{ item.subtitle }}</small></span>
          <el-icon class="nav-arrow"><ArrowRight /></el-icon>
        </button>
      </nav>

      <main class="setting-content">
        <template v-if="activeSection === 'appearance'">
          <div class="section-title">
            <div class="title-icon"><el-icon><Brush /></el-icon></div>
            <div><h2>品牌与界面</h2><p>配置全平台统一的名称、主题和布局密度。</p></div>
          </div>

          <div class="form-section">
            <div class="form-section-head"><h3>平台标识</h3><span>全局生效</span></div>
            <div class="field-grid">
              <label class="field-block">
                <span>系统名称</span>
                <el-input v-model.trim="form.systemName" maxlength="40" show-word-limit placeholder="请输入系统名称" />
                <small>显示在登录页、侧栏和浏览器标题。</small>
              </label>
              <label class="field-block">
                <span>版权信息</span>
                <el-input v-model.trim="form.copyright" maxlength="80" show-word-limit placeholder="请输入版权信息" />
                <small>显示在登录页底部。</small>
              </label>
            </div>
          </div>

          <div class="form-section">
            <div class="form-section-head"><h3>一键界面方案</h3><span>选择后立即保存并应用</span></div>
            <div class="preset-grid">
              <button v-for="preset in presets" :key="preset.key" type="button" class="preset-option" :class="[{ active: form.uiPreset === preset.key }, `preset-${preset.key}`]" :disabled="Boolean(applyingPreset)" @click="applyPreset(preset.key)">
                <span class="preset-preview">
                  <i class="preview-sidebar"></i><i class="preview-header"></i>
                  <i class="preview-block block-one"></i><i class="preview-block block-two"></i><i class="preview-accent"></i>
                </span>
                <span class="preset-copy"><b>{{ preset.name }}</b><small>{{ preset.detail }}</small></span>
                <el-icon v-if="form.uiPreset === preset.key" class="preset-check"><CircleCheckFilled /></el-icon>
                <el-icon v-else-if="applyingPreset === preset.key" class="preset-check spinning"><Loading /></el-icon>
              </button>
            </div>
          </div>

          <div class="form-section">
            <div class="form-section-head"><h3>界面细节</h3><span v-if="form.uiPreset === 'custom'">自定义方案</span></div>
            <div class="detail-rows">
              <div class="detail-row">
                <div><b>品牌主色</b><small>用于按钮、选中态与重点操作。</small></div>
                <div class="color-control">
                  <span class="color-value">{{ form.primaryColor }}</span>
                  <el-color-picker v-model="form.primaryColor" :predefine="predefinedColors" @change="markCustom" />
                </div>
              </div>
              <div class="detail-row">
                <div><b>界面密度</b><small>调整表格、导航和常用控件的纵向间距。</small></div>
                <el-radio-group v-model="form.density" @change="markCustom">
                  <el-radio-button label="comfortable">舒适</el-radio-button>
                  <el-radio-button label="compact">紧凑</el-radio-button>
                </el-radio-group>
              </div>
              <div class="detail-row slider-row">
                <div><b>侧栏宽度</b><small>当前 {{ form.sidebarWidth }} px</small></div>
                <el-slider v-model="form.sidebarWidth" :min="180" :max="280" :step="4" show-stops @change="markCustom" />
              </div>
            </div>
          </div>
        </template>

        <template v-else-if="activeSection === 'login'">
          <div class="section-title">
            <div class="title-icon mint"><el-icon><UserFilled /></el-icon></div>
            <div><h2>登录入口</h2><p>控制用户进入平台前可使用的认证与注册能力。</p></div>
          </div>
          <div class="policy-list">
            <div class="policy-row">
              <div class="policy-icon"><el-icon><User /></el-icon></div>
              <div class="policy-copy"><b>开放自助注册</b><small>关闭后隐藏注册入口，后端同时拒绝新的注册请求。</small></div>
              <el-switch v-model="form.enableRegister" inline-prompt active-text="开" inactive-text="关" />
            </div>
            <div class="policy-row">
              <div class="policy-icon"><el-icon><Picture /></el-icon></div>
              <div class="policy-copy"><b>登录图形验证码</b><small>开启后登录必须通过一次性图形验证码校验。</small></div>
              <el-switch v-model="form.captcha" inline-prompt active-text="开" inactive-text="关" />
            </div>
          </div>
          <div class="policy-summary"><el-icon><InfoFilled /></el-icon><span>保存后，新打开的登录页将使用最新策略。</span></div>
        </template>

        <template v-else>
          <div class="section-title">
            <div class="title-icon amber"><el-icon><Lock /></el-icon></div>
            <div><h2>安全策略</h2><p>维护页面会话的基础安全行为。</p></div>
          </div>
          <div class="security-setting">
            <div><b>空闲自动退出</b><p>用户连续无操作达到设定时间后，页面会结束当前登录状态。</p></div>
            <div class="timeout-control">
              <el-input-number v-model="form.sessionTimeout" :min="5" :max="480" :step="5" controls-position="right" />
              <span>分钟</span>
            </div>
          </div>
          <div class="timeout-options">
            <button v-for="minute in [15, 30, 60, 120]" :key="minute" type="button" :class="{ active: form.sessionTimeout === minute }" @click="form.sessionTimeout = minute">{{ minute }} 分钟</button>
          </div>
          <div class="security-note">
            <el-icon><WarningFilled /></el-icon>
            <div><b>策略边界</b><span>该设置作用于浏览器页面会话；修改密码或停用账号仍会按独立安全流程处理。</span></div>
          </div>
        </template>
      </main>
    </section>

    <footer class="action-bar">
      <div class="change-state"><span :class="{ changed: dirty }"></span>{{ dirty ? '有未保存的修改' : '所有修改均已保存' }}</div>
      <div>
        <el-button :disabled="!dirty || saving" @click="restore">撤销修改</el-button>
        <el-button type="primary" :loading="saving" :disabled="!dirty" @click="save"><el-icon><Check /></el-icon>保存设置</el-button>
      </div>
    </footer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowRight, Brush, Check, CircleCheckFilled, InfoFilled, Loading, Lock, Picture, User, UserFilled, WarningFilled } from '@element-plus/icons-vue'
import { settingApplyPresetApi, settingListApi, settingSaveApi } from '@/api/system'
import { useSystemSettingsStore } from '@/stores/settings'

const sections = [
  { key: 'appearance', title: '品牌与界面', subtitle: '名称、主题、布局', icon: Brush },
  { key: 'login', title: '登录入口', subtitle: '注册与验证码', icon: UserFilled },
  { key: 'security', title: '安全策略', subtitle: '页面会话规则', icon: Lock }
]
const presets = [
  { key: 'classic', name: '经典明亮', detail: '蓝色主调 · 舒适布局' },
  { key: 'midnight', name: '深色专注', detail: '深色界面 · 低眩光' },
  { key: 'efficient', name: '高效紧凑', detail: '青绿主调 · 紧凑布局' }
]
const predefinedColors = ['#2878f0', '#0f9f8f', '#d9485f', '#7c5ce7', '#246b82', '#475569']

const systemSettingsStore = useSystemSettingsStore()
const activeSection = ref('appearance')
const loading = ref(false)
const saving = ref(false)
const applyingPreset = ref('')
const lastUpdated = ref('暂无记录')
const original = ref('')
const form = reactive({ systemName: '', copyright: '', uiPreset: 'classic', theme: 'light', primaryColor: '#2878f0', density: 'comfortable', sidebarWidth: 220, enableRegister: true, captcha: true, sessionTimeout: 60 })

const snapshot = () => JSON.stringify(form)
const dirty = computed(() => Boolean(original.value) && snapshot() !== original.value)

function hydrate(values) {
  form.systemName = values['system.name'] || 'OA 协同办公平台'
  form.copyright = values['system.copyright'] || 'OA System'
  form.uiPreset = values['ui.preset'] || 'classic'
  form.theme = values['ui.theme'] || 'light'
  form.primaryColor = values['ui.primaryColor'] || '#2878f0'
  form.density = values['ui.density'] || 'comfortable'
  form.sidebarWidth = Number(values['ui.sidebar.width']) || 220
  form.enableRegister = values['login.enableRegister'] !== 'false'
  form.captcha = values['login.captcha'] !== 'false'
  form.sessionTimeout = Number(values['security.sessionTimeout']) || 60
  original.value = snapshot()
}

function toPayload() {
  return {
    'system.name': form.systemName, 'system.copyright': form.copyright,
    'ui.preset': form.uiPreset, 'ui.theme': form.theme, 'ui.primaryColor': form.primaryColor,
    'ui.density': form.density, 'ui.sidebar.width': String(form.sidebarWidth),
    'login.enableRegister': String(form.enableRegister), 'login.captcha': String(form.captcha),
    'security.sessionTimeout': String(form.sessionTimeout)
  }
}

function formatTime(value) {
  if (!value) return '暂无记录'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleString('zh-CN', { hour12: false }).replaceAll('/', '-')
}

async function load() {
  loading.value = true
  try {
    const list = (await settingListApi()) || []
    const values = {}
    let newest = null
    list.filter(item => String(item.settingGroup || '').toUpperCase() !== 'AI').forEach(item => {
      values[item.settingKey] = item.settingValue ?? ''
      if (item.updateTime && (!newest || new Date(item.updateTime) > new Date(newest))) newest = item.updateTime
    })
    hydrate(values)
    lastUpdated.value = formatTime(newest)
  } catch (error) {
    ElMessage.error(error?.message || '系统设置加载失败')
  } finally {
    loading.value = false
  }
}

function markCustom() { form.uiPreset = 'custom' }
function restore() { if (original.value) Object.assign(form, JSON.parse(original.value)) }

async function applyPreset(key) {
  applyingPreset.value = key
  const draft = {
    systemName: form.systemName,
    copyright: form.copyright,
    enableRegister: form.enableRegister,
    captcha: form.captcha,
    sessionTimeout: form.sessionTimeout
  }
  try {
    const values = await settingApplyPresetApi(key)
    systemSettingsStore.setValues(values || {})
    await load()
    Object.assign(form, draft)
    ElMessage.success('界面方案已应用')
  } catch (error) {
    ElMessage.error(error?.message || '界面方案应用失败')
  } finally {
    applyingPreset.value = ''
  }
}

async function save() {
  if (!form.systemName || form.systemName.length < 2) {
    activeSection.value = 'appearance'
    ElMessage.warning('系统名称至少需要 2 个字符')
    return
  }
  saving.value = true
  try {
    const values = await settingSaveApi(toPayload())
    systemSettingsStore.setValues(values || toPayload())
    await load()
    ElMessage.success('系统设置已保存并生效')
  } catch (error) {
    ElMessage.error(error?.message || '系统设置保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.system-settings-page { max-width: 1440px; margin: 0 auto; color: var(--oa-text); }
.page-header { min-height: 116px; display: flex; align-items: center; justify-content: space-between; gap: 24px; padding: 8px 4px 22px; }
.page-kicker { margin: 0 0 7px; color: var(--oa-primary); font-size: 11px; font-weight: 700; letter-spacing: 0; }
.page-header h1 { margin: 0; font-size: 24px; line-height: 1.3; }
.page-header p:last-child { margin: 7px 0 0; color: var(--oa-muted); font-size: 13px; }
.header-state { display: flex; align-items: center; gap: 10px; min-width: 190px; padding-left: 18px; border-left: 1px solid var(--oa-border); }
.state-dot { width: 9px; height: 9px; border-radius: 50%; background: #20ad83; box-shadow: 0 0 0 4px rgba(32,173,131,.12); }
.header-state div { display: grid; gap: 3px; }.header-state b { font-size: 12px; }.header-state small { color: var(--oa-muted); font-size: 11px; }
.settings-workspace { min-height: 620px; display: grid; grid-template-columns: 236px minmax(0, 1fr); overflow: hidden; border: 0; border-radius: 0; background: transparent; }
.section-nav { padding: 16px 10px; border-right: 1px solid var(--oa-border); background: var(--oa-surface-muted); }
.section-nav button { width: 100%; min-height: 66px; display: grid; grid-template-columns: 30px minmax(0, 1fr) 18px; align-items: center; gap: 8px; margin-bottom: 4px; padding: 10px 9px; border: 0; border-radius: 6px; background: transparent; color: var(--oa-muted); text-align: left; cursor: pointer; }
.section-nav button:hover { background: var(--oa-hover); color: var(--oa-text); }.section-nav button.active { background: var(--oa-primary-soft); color: var(--oa-primary); }
.section-nav button > .el-icon:first-child { font-size: 18px; }.section-nav span { display: grid; gap: 3px; }.section-nav b { color: inherit; font-size: 13px; }.section-nav small { color: var(--oa-muted); font-size: 11px; }.nav-arrow { font-size: 13px; opacity: .7; }
.setting-content { min-width: 0; padding: 28px 32px 36px; }
.section-title { display: flex; align-items: center; gap: 13px; padding-bottom: 22px; border-bottom: 1px solid var(--oa-border); }
.title-icon { width: 40px; height: 40px; display: grid; place-items: center; border-radius: 7px; background: var(--oa-primary-soft); color: var(--oa-primary); font-size: 20px; }.title-icon.mint { background: rgba(15,159,143,.12); color: #0f9f8f; }.title-icon.amber { background: rgba(225,151,30,.13); color: #d99119; }
.section-title h2 { margin: 0; font-size: 18px; }.section-title p { margin: 5px 0 0; color: var(--oa-muted); font-size: 12px; }
.form-section { padding: 24px 0; border-bottom: 1px solid var(--oa-border); }.form-section:last-child { border-bottom: 0; }
.form-section-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 16px; }.form-section-head h3 { margin: 0; font-size: 14px; }.form-section-head span { color: var(--oa-muted); font-size: 11px; }
.field-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 20px; }.field-block { min-width: 0; display: grid; gap: 8px; }.field-block > span { font-size: 12px; font-weight: 600; }.field-block small { color: var(--oa-muted); font-size: 11px; }
.preset-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.preset-option { position: relative; min-width: 0; padding: 10px; border: 1px solid var(--oa-border); border-radius: 7px; background: var(--oa-surface); color: var(--oa-text); text-align: left; cursor: pointer; transition: border-color .18s, box-shadow .18s; }.preset-option:hover { border-color: var(--oa-primary); }.preset-option.active { border-color: var(--oa-primary); box-shadow: 0 0 0 2px var(--oa-primary-soft); }
.preset-preview { position: relative; height: 86px; display: block; overflow: hidden; border: 1px solid #dfe6f0; border-radius: 5px; background: #f4f7fb; }.preview-sidebar, .preview-header, .preview-block, .preview-accent { position: absolute; display: block; }.preview-sidebar { inset: 0 auto 0 0; width: 24%; background: #fff; border-right: 1px solid #e1e7ef; }.preview-header { left: 24%; right: 0; top: 0; height: 20%; background: #fff; border-bottom: 1px solid #e1e7ef; }.preview-block { top: 31%; height: 24%; border-radius: 3px; background: #fff; box-shadow: 0 1px 4px rgba(41,57,83,.08); }.block-one { left: 31%; width: 28%; }.block-two { left: 64%; width: 27%; }.preview-accent { left: 5%; top: 13%; width: 14%; height: 7%; border-radius: 4px; background: #2878f0; }
.preset-midnight .preset-preview { border-color: #354256; background: #171d28; }.preset-midnight .preview-sidebar, .preset-midnight .preview-header, .preset-midnight .preview-block { border-color: #354256; background: #242d3c; }.preset-midnight .preview-accent { background: #5b8ff9; }.preset-efficient .preview-accent { background: #0f9f8f; }.preset-efficient .preview-sidebar { width: 20%; }.preset-efficient .preview-header { left: 20%; }.preset-efficient .block-one { left: 27%; width: 31%; }.preset-efficient .block-two { left: 62%; width: 31%; }
.preset-copy { display: grid; gap: 3px; padding: 10px 2px 1px; }.preset-copy b { font-size: 12px; }.preset-copy small { overflow: hidden; color: var(--oa-muted); font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }.preset-check { position: absolute; right: 15px; bottom: 19px; color: var(--oa-primary); }.spinning { animation: spin 1s linear infinite; }
.detail-rows { border-top: 1px solid var(--oa-border); }.detail-row { min-height: 66px; display: flex; align-items: center; justify-content: space-between; gap: 22px; border-bottom: 1px solid var(--oa-border); }.detail-row:last-child { border-bottom: 0; }.detail-row > div:first-child { display: grid; gap: 5px; }.detail-row b { font-size: 12px; }.detail-row small { color: var(--oa-muted); font-size: 11px; }.color-control { display: flex; align-items: center; gap: 10px; }.color-value { color: var(--oa-muted); font: 11px Consolas, monospace; }.slider-row > .el-slider { width: min(46%, 360px); }
.policy-list { margin-top: 10px; }.policy-row { min-height: 94px; display: flex; align-items: center; gap: 14px; border-bottom: 1px solid var(--oa-border); }.policy-icon { width: 36px; height: 36px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 7px; background: var(--oa-surface-muted); color: var(--oa-muted); font-size: 17px; }.policy-copy { min-width: 0; flex: 1; display: grid; gap: 6px; }.policy-copy b { font-size: 13px; }.policy-copy small { color: var(--oa-muted); font-size: 11px; line-height: 1.5; }.policy-summary { display: flex; align-items: center; gap: 8px; margin-top: 24px; padding: 11px 13px; border: 1px solid var(--oa-primary-soft); border-radius: 6px; background: var(--oa-primary-soft); color: var(--oa-primary); font-size: 11px; }
.security-setting { display: flex; align-items: center; justify-content: space-between; gap: 24px; padding: 28px 0 22px; }.security-setting b { font-size: 14px; }.security-setting p { margin: 7px 0 0; color: var(--oa-muted); font-size: 12px; }.timeout-control { display: flex; align-items: center; gap: 8px; color: var(--oa-muted); font-size: 12px; }.timeout-options { display: flex; flex-wrap: wrap; gap: 8px; padding-bottom: 26px; border-bottom: 1px solid var(--oa-border); }.timeout-options button { min-width: 82px; height: 32px; border: 1px solid var(--oa-border); border-radius: 5px; background: var(--oa-surface); color: var(--oa-muted); cursor: pointer; }.timeout-options button.active { border-color: var(--oa-primary); background: var(--oa-primary-soft); color: var(--oa-primary); }.security-note { display: flex; gap: 11px; margin-top: 24px; padding: 14px; border: 1px solid rgba(217,145,25,.22); border-radius: 6px; background: rgba(217,145,25,.07); color: #c58418; }.security-note > .el-icon { margin-top: 2px; }.security-note div { display: grid; gap: 5px; }.security-note b { font-size: 12px; }.security-note span { color: var(--oa-muted); font-size: 11px; line-height: 1.55; }
.action-bar { min-height: 66px; position: sticky; bottom: 0; z-index: 5; display: flex; align-items: center; justify-content: space-between; gap: 20px; margin-top: 14px; padding: 10px 16px; border: 1px solid var(--oa-border); border-radius: 7px; background: color-mix(in srgb, var(--oa-surface) 94%, transparent); box-shadow: 0 8px 25px rgba(20,35,60,.08); backdrop-filter: blur(8px); }.action-bar > div:last-child { display: flex; gap: 9px; }.change-state { display: flex; align-items: center; gap: 8px; color: var(--oa-muted); font-size: 11px; }.change-state span { width: 7px; height: 7px; border-radius: 50%; background: #20ad83; }.change-state span.changed { background: #e29a25; }
@keyframes spin { to { transform: rotate(360deg); } }
@media (max-width: 900px) { .settings-workspace { grid-template-columns: 1fr; }.section-nav { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 5px; border-right: 0; border-bottom: 1px solid var(--oa-border); }.section-nav button { min-height: 52px; margin: 0; grid-template-columns: 24px minmax(0, 1fr); }.section-nav small, .nav-arrow { display: none; }.preset-grid { grid-template-columns: 1fr; }.preset-preview { height: 74px; }.field-grid { grid-template-columns: 1fr; } }
@media (max-width: 600px) { .page-header { align-items: flex-start; }.header-state { display: none; }.setting-content { padding: 22px 17px 28px; }.section-nav { padding: 8px; }.section-nav button { padding: 7px; }.section-nav b { font-size: 11px; }.detail-row, .security-setting { align-items: flex-start; flex-direction: column; padding: 17px 0; }.slider-row > .el-slider { width: 100%; }.action-bar { align-items: flex-start; flex-direction: column; }.action-bar > div:last-child { width: 100%; }.action-bar .el-button { flex: 1; } }
</style>
