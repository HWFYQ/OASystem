<template>
  <el-dialog
    :model-value="modelValue"
    class="theme-settings-dialog"
    width="760px"
    align-center
    append-to-body
    :show-close="false"
    @close="close"
  >
    <template #header>
      <div class="settings-titlebar">
        <div>
          <span class="settings-kicker">APPEARANCE</span>
          <h2>系统设置</h2>
        </div>
        <button class="close-button" type="button" aria-label="关闭系统设置" @click="close">
          <el-icon><Close /></el-icon>
        </button>
      </div>
    </template>

    <div class="settings-layout">
      <aside class="settings-nav">
        <button type="button" class="nav-item" :class="{ active: activeTab === 'general' }" @click="activeTab = 'general'">
          <el-icon><Setting /></el-icon>
          <span>通用设置</span>
        </button>
        <button type="button" class="nav-item" :class="{ active: activeTab === 'pet' }" @click="activeTab = 'pet'">
          <el-icon><Brush /></el-icon>
          <span>宠物</span>
        </button>
        <div class="nav-note">
          <el-icon><Brush /></el-icon>
          <span>界面风格保存在当前账号，换设备登录也会同步。</span>
        </div>
      </aside>

      <section v-if="activeTab === 'general'" class="settings-content">
        <div class="content-heading">
          <div>
            <h3>主题外观</h3>
            <p>切换后立即应用，不影响任何业务数据和操作。</p>
          </div>
          <span class="current-theme">{{ currentThemeName }}</span>
        </div>

        <div class="theme-grid" role="radiogroup" aria-label="主题外观">
          <button
            v-for="theme in themes"
            :key="theme.key"
            type="button"
            class="theme-card"
            :class="[`theme-${theme.key}`, { active: currentTheme === theme.key }]"
            role="radio"
            :aria-checked="currentTheme === theme.key"
            :disabled="Boolean(savingTheme)"
            @click="selectTheme(theme.key)"
          >
            <span class="theme-preview" aria-hidden="true">
              <span class="preview-sidebar">
                <i></i><i></i><i></i>
              </span>
              <span class="preview-main">
                <span class="preview-topbar"></span>
                <span class="preview-cards"><i></i><i></i></span>
                <span class="preview-table"><i></i><i></i><i></i></span>
              </span>
            </span>
            <span class="theme-meta">
              <span class="theme-icon"><el-icon><component :is="theme.icon" /></el-icon></span>
              <span class="theme-copy"><b>{{ theme.name }}</b><small>{{ theme.description }}</small></span>
              <el-icon v-if="currentTheme === theme.key" class="selected-icon"><CircleCheckFilled /></el-icon>
            </span>
          </button>
        </div>

        <div class="pet-section">
          <div class="pet-section-head">
            <div>
              <h3>桌宠助手</h3>
              <p>右下角的小鲸，随手提醒待办、问答和快捷操作。</p>
            </div>
            <el-switch v-model="petVisible" @change="onPetVisibleChange" />
          </div>
          <div class="pet-section-tip">
            <el-icon><InfoFilled /></el-icon>
            <span>关闭后桌宠将从右下角隐藏，在这里重新打开即可唤出。</span>
          </div>
        </div>

        <div class="settings-footnote">
          <el-icon><InfoFilled /></el-icon>
          <span>毛玻璃主题在支持背景模糊的浏览器中效果最佳。</span>
        </div>
      </section>

      <!-- 宠物页：模仿 Codex「迷你界面和智能伙伴」 -->
      <section v-else class="settings-content pet-page">
        <div class="pet-page-head">
          <div>
            <h3>迷你界面和智能伙伴</h3>
            <p>选择一位伙伴陪你办公，桌宠会在右下角待命。</p>
          </div>
          <button type="button" class="pet-page-toggle" @click="petVisible = !petVisible; onPetVisibleChange(petVisible)">
            {{ petVisible ? '隐藏桌宠' : '显示桌宠' }}
          </button>
        </div>

        <div class="pet-stage">
          <div class="pet-stage-figure">
            <img :src="currentSkinThumb" :alt="currentSkinName" />
            <div class="pet-stage-tools">
              <button type="button" title="摸摸头" @click="tryPetAction('pat')"><el-icon><Brush /></el-icon></button>
              <button type="button" title="语音朗读" @click="tryPetAction('sound')"><el-icon><InfoFilled /></el-icon></button>
              <span class="pet-stage-name">{{ currentSkinName }}</span>
            </div>
          </div>
          <div class="pet-stage-custom">
            <span>自定义</span>
          </div>
        </div>

        <div class="pet-partner-head">
          <h4>我的智能伙伴</h4>
          <span class="pet-partner-count">{{ petSkins.length }} 位</span>
        </div>
        <div class="pet-partner-grid" role="radiogroup" aria-label="宠物形象">
          <button
            v-for="skin in petSkins"
            :key="skin.id"
            type="button"
            class="pet-partner-card"
            :class="{ active: currentSkin === skin.id }"
            role="radio"
            :aria-checked="currentSkin === skin.id"
            :disabled="Boolean(savingSkin)"
            @click="selectSkin(skin.id)"
          >
            <span class="partner-thumb"><img :src="skin.thumb" :alt="skin.name" /></span>
            <span class="partner-copy"><b>{{ skin.name }}</b><small>{{ skin.desc }}</small></span>
            <el-icon v-if="currentSkin === skin.id" class="partner-check"><CircleCheckFilled /></el-icon>
          </button>
        </div>
      </section>
    </div>
  </el-dialog>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { Brush, CircleCheckFilled, Close, InfoFilled, Moon, Setting, Sunny } from '@element-plus/icons-vue'
import { useSystemSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'
import { usePetStore } from '@/stores/pet'
import { petSaveProfileApi } from '@/api/pet'

const props = defineProps({ modelValue: Boolean })
const emit = defineEmits(['update:modelValue'])
const settingsStore = useSystemSettingsStore()
const userStore = useUserStore()
const petStore = usePetStore()
const savingTheme = ref('')
const petVisible = ref(true)
const savingSkin = ref('')
const activeTab = ref('general')

// 桌宠可选形象（dsh = 原小鲸；其余 crosspet，CC BY-NC-SA 4.0）
const petSkins = [
  { id: 'dsh', name: '小鲸', desc: '原版桌宠，陪你处理待办', thumb: '/pet/character.png' },
  { id: 'claude', name: 'Claude', desc: '橙发小魔法师', thumb: '/pet/crosspet/claude/avatar.webp' },
  { id: 'gpt', name: 'GPT', desc: '白龙小天使', thumb: '/pet/crosspet/gpt/avatar.webp' },
  { id: 'gemini', name: 'Gemini', desc: '紫发猫耳少女', thumb: '/pet/crosspet/gemini/avatar.webp' },
  { id: 'glm', name: 'GLM', desc: '黑裙女仆', thumb: '/pet/crosspet/glm/avatar.webp' }
]
const currentSkin = computed(() => petStore.skin)
const currentSkinThumb = computed(() => petSkins.find(s => s.id === currentSkin.value)?.thumb || petSkins[0].thumb)
const currentSkinName = computed(() => petSkins.find(s => s.id === currentSkin.value)?.name || '小鲸')

const GlassIcon = Brush
const themes = [
  { key: 'light', name: '浅色', description: '清爽明亮，适合日间办公', icon: Sunny },
  { key: 'dark', name: '深色', description: '中性深灰，降低夜间眩光', icon: Moon },
  { key: 'glass', name: '毛玻璃', description: '暖色透光，深色玻璃', icon: GlassIcon },
  { key: 'midnight', name: '暗色系蓝色', description: '深海蓝黑，蓝色高光聚焦', icon: Moon }
]

const currentTheme = computed(() => settingsStore.theme)
const currentThemeName = computed(() => themes.find(item => item.key === currentTheme.value)?.name || '浅色')

// 打开设置时同步桌宠显隐（store 按用户存 localStorage）
watch(() => props.modelValue, (open) => {
  if (open) {
    petStore.syncUser(userStore.userInfo?.userId)
    petVisible.value = petStore.visible
  }
}, { immediate: true })

function onPetVisibleChange(val) {
  petStore.setVisible(userStore.userInfo?.userId, val)
}

async function selectSkin(skin) {
  if (savingSkin.value || skin === currentSkin.value) return
  const uid = String(userStore.userInfo?.userId || '')
  savingSkin.value = skin
  petStore.setSkin(uid, skin) // 即时生效，桌宠组件 watch 到会自动切换
  try {
    await petSaveProfileApi({ skin })
  } catch (_) { /* 静默失败：本地已切换，下次登录会同步 */ }
  finally { savingSkin.value = '' }
}

// 通知桌宠做动作（GlobalPet.vue 监听 CustomEvent，避免组件耦合）
function tryPetAction(action) {
  window.dispatchEvent(new CustomEvent('oa-pet-action', { detail: { action } }))
}

function close() {
  emit('update:modelValue', false)
}

async function selectTheme(theme) {
  if (savingTheme.value || theme === currentTheme.value) return
  const userId = String(userStore.userInfo?.userId)
  savingTheme.value = theme
  try {
    const saved = await settingsStore.setAppearanceTheme(theme)
    if (String(userStore.userInfo?.userId) === userId && settingsStore.appearanceUserId === userId) {
      userStore.userInfo = { ...userStore.userInfo, userTheme: saved }
    }
  } catch (_) { /* Request interceptor displays the save failure. */ }
  finally { savingTheme.value = '' }
}
</script>

<style scoped lang="scss">
:global(.theme-settings-dialog) {
  overflow: hidden;
  border: 1px solid color-mix(in srgb, var(--oa-border) 88%, transparent);
  border-radius: 8px;
  background: var(--oa-dialog-bg, var(--oa-surface));
  box-shadow: 0 28px 80px rgba(7, 20, 42, .24);
  backdrop-filter: blur(18px) saturate(120%);
}
:global(.theme-settings-dialog .el-dialog__header) { margin: 0; padding: 24px 28px 18px; border-bottom: 1px solid var(--oa-border); }
:global(.theme-settings-dialog .el-dialog__body) { padding: 0; color: var(--oa-text); }
.settings-titlebar { display: flex; align-items: center; justify-content: space-between; }
.settings-kicker { display: block; margin-bottom: 4px; color: var(--oa-primary); font-size: 10px; font-weight: 750; }
.settings-titlebar h2 { margin: 0; color: var(--oa-text); font-size: 21px; }
.close-button { width: 34px; height: 34px; display: grid; place-items: center; border: 1px solid transparent; border-radius: 8px; background: transparent; color: var(--oa-muted); cursor: pointer; font-size: 18px; }
.close-button:hover { border-color: var(--oa-border); background: var(--oa-hover); color: var(--oa-text); }
.settings-layout { min-height: 470px; display: grid; grid-template-columns: 190px minmax(0, 1fr); }
.settings-nav { padding: 20px 14px; border-right: 1px solid var(--oa-border); background: color-mix(in srgb, var(--oa-surface-muted) 86%, transparent); }
.nav-item { width: 100%; height: 46px; display: flex; align-items: center; gap: 10px; padding: 0 13px; border: 0; border-radius: 9px; background: transparent; color: var(--oa-muted); cursor: pointer; font-size: 14px; text-align: left; }
.nav-item.active { background: var(--oa-primary-soft); color: var(--oa-primary); font-weight: 650; }
.nav-item .el-icon { font-size: 18px; }
.nav-note { display: flex; gap: 9px; margin: 22px 8px 0; padding-top: 18px; border-top: 1px solid var(--oa-border); color: var(--oa-muted); font-size: 11px; line-height: 1.6; }
.nav-note .el-icon { flex: 0 0 auto; margin-top: 2px; color: var(--oa-primary); }
.settings-content { padding: 25px 26px 24px; }
.content-heading { display: flex; align-items: flex-start; justify-content: space-between; gap: 20px; margin-bottom: 20px; }
.content-heading h3 { margin: 0; color: var(--oa-text); font-size: 16px; }
.content-heading p { margin: 7px 0 0; color: var(--oa-muted); font-size: 12px; }
.current-theme { flex: 0 0 auto; padding: 6px 10px; border: 1px solid var(--oa-border); border-radius: 7px; background: var(--oa-surface-muted); color: var(--oa-primary); font-size: 11px; font-weight: 650; }
.theme-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 13px; }
.theme-card { min-width: 0; padding: 8px; border: 1px solid var(--oa-border); border-radius: 10px; background: var(--oa-surface); color: var(--oa-text); cursor: pointer; text-align: left; transition: border-color .18s, box-shadow .18s, transform .18s; }
.theme-card:hover { border-color: color-mix(in srgb, var(--oa-primary) 60%, var(--oa-border)); transform: translateY(-1px); }
.theme-card.active { border-color: var(--oa-primary); box-shadow: 0 0 0 2px var(--oa-primary-soft); }
.theme-preview { height: 104px; display: grid; grid-template-columns: 25% 1fr; overflow: hidden; border: 1px solid #dde5f0; border-radius: 7px; background: #eef3f9; }
.preview-sidebar { display: flex; flex-direction: column; gap: 8px; padding: 18px 8px; background: #fff; border-right: 1px solid #e0e7f0; }
.preview-sidebar i { height: 6px; border-radius: 4px; background: #dfe7f2; }.preview-sidebar i:first-child { background: #4f7ff1; }
.preview-main { display: block; position: relative; padding: 26px 9px 8px; }
.preview-topbar { position: absolute; inset: 0 0 auto; height: 18px; border-bottom: 1px solid #dde5ef; background: rgba(255,255,255,.82); }
.preview-cards { display: grid; grid-template-columns: 1fr 1fr; gap: 6px; }.preview-cards i { height: 25px; border-radius: 4px; background: #fff; box-shadow: 0 2px 6px rgba(39,62,93,.08); }
.preview-table { display: grid; gap: 5px; margin-top: 8px; padding: 8px; border-radius: 4px; background: #fff; }.preview-table i { height: 4px; border-radius: 4px; background: #e2e8f1; }.preview-table i:first-child { width: 72%; background: #82a8f8; }
.theme-dark .theme-preview { border-color: #3b414b; background: #1b1e24; }.theme-dark .preview-sidebar, .theme-dark .preview-topbar, .theme-dark .preview-cards i, .theme-dark .preview-table { border-color: #363b45; background: #252a32; }.theme-dark .preview-sidebar i, .theme-dark .preview-table i { background: #444b58; }
.theme-midnight .theme-preview { border-color: #263e68; background: #071225; }.theme-midnight .preview-sidebar, .theme-midnight .preview-topbar, .theme-midnight .preview-cards i, .theme-midnight .preview-table { border-color: #29436e; background: #0d1d36; }.theme-midnight .preview-sidebar i, .theme-midnight .preview-table i { background: #29436e; }.theme-midnight .preview-sidebar i:first-child, .theme-midnight .preview-table i:first-child { background: #4b7dff; box-shadow: 0 0 8px rgba(75,125,255,.7); }
.theme-glass .theme-preview { border-color: #765f60; background: linear-gradient(125deg, #283647, #714b50 53%, #bd8050); }.theme-glass .preview-sidebar, .theme-glass .preview-topbar, .theme-glass .preview-cards i, .theme-glass .preview-table { border-color: rgba(255,255,255,.27); background: rgba(37,39,48,.5); box-shadow: inset 0 1px 0 rgba(255,255,255,.28), 0 4px 12px rgba(16,17,25,.18); backdrop-filter: blur(8px); }.theme-glass .preview-sidebar i, .theme-glass .preview-table i { background: rgba(255,255,255,.35); }.theme-glass .preview-sidebar i:first-child, .theme-glass .preview-table i:first-child { background: #ffad79; }
.theme-meta { display: grid; grid-template-columns: 32px minmax(0, 1fr) 18px; align-items: center; gap: 9px; padding: 10px 4px 3px; }
.theme-icon { width: 30px; height: 30px; display: grid; place-items: center; border-radius: 7px; background: var(--oa-primary-soft); color: var(--oa-primary); }
.theme-copy { min-width: 0; display: grid; gap: 3px; }.theme-copy b { color: var(--oa-text); font-size: 12px; }.theme-copy small { overflow: hidden; color: var(--oa-muted); font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }
.selected-icon { color: var(--oa-primary); font-size: 17px; }
.pet-section { margin-top: 22px; padding-top: 20px; border-top: 1px solid var(--oa-border); }
.pet-section-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 20px; }
.pet-section-head h3 { margin: 0; color: var(--oa-text); font-size: 16px; }
.pet-section-head p { margin: 7px 0 0; color: var(--oa-muted); font-size: 12px; }
.pet-section-tip { display: flex; align-items: center; gap: 8px; margin-top: 14px; padding: 10px 12px; border-radius: 7px; background: var(--oa-surface-muted); color: var(--oa-muted); font-size: 11px; }
.pet-section-tip .el-icon { color: var(--oa-primary); }
/* 宠物页 */
.pet-page-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.pet-page-head h3 { margin: 0; color: var(--oa-text); font-size: 17px; }
.pet-page-head p { margin: 6px 0 0; color: var(--oa-muted); font-size: 12px; }
.pet-page-toggle { flex: 0 0 auto; padding: 6px 12px; border: 1px solid var(--oa-border); border-radius: 6px; background: var(--oa-surface-muted); color: var(--oa-text); cursor: pointer; font-size: 11px; }
.pet-page-toggle:hover { border-color: var(--oa-primary); color: var(--oa-primary); }
.pet-stage { display: flex; align-items: flex-start; justify-content: center; gap: 24px; margin: 22px 0 26px; padding: 24px 20px 18px; border: 1px solid var(--oa-border); border-radius: 8px; background: var(--oa-surface-muted); }
.pet-stage-figure { display: flex; flex-direction: column; align-items: center; gap: 12px; }
.pet-stage-figure > img { width: 150px; height: 168px; object-fit: contain; filter: drop-shadow(0 10px 18px rgba(0,0,0,.18)); }
.pet-stage-tools { display: flex; align-items: center; gap: 4px; padding: 4px 8px; border: 1px solid var(--oa-border); border-radius: 6px; background: var(--oa-surface); }
.pet-stage-tools button { width: 26px; height: 26px; display: grid; place-items: center; border: 0; border-radius: 4px; background: transparent; color: var(--oa-muted); cursor: pointer; }
.pet-stage-tools button:hover { background: var(--oa-hover); color: var(--oa-primary); }
.pet-stage-name { padding: 0 6px; color: var(--oa-text); font-size: 11px; font-weight: 650; }
.pet-stage-custom { align-self: flex-start; padding-top: 6px; color: var(--oa-muted); font-size: 11px; }
.pet-partner-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px; }
.pet-partner-head h4 { margin: 0; color: var(--oa-text); font-size: 13px; font-weight: 650; }
.pet-partner-count { color: var(--oa-muted); font-size: 11px; }
.pet-partner-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 11px; }
.pet-partner-card { position: relative; min-width: 0; display: flex; flex-direction: column; align-items: center; gap: 8px; padding: 12px 6px 10px; border: 1px solid var(--oa-border); border-radius: 8px; background: var(--oa-surface); color: var(--oa-text); cursor: pointer; text-align: center; transition: border-color .18s, box-shadow .18s, transform .18s; }
.pet-partner-card:hover { border-color: color-mix(in srgb, var(--oa-primary) 60%, var(--oa-border)); transform: translateY(-1px); }
.pet-partner-card.active { border-color: var(--oa-primary); box-shadow: 0 0 0 2px var(--oa-primary-soft); }
.partner-thumb { width: 78px; height: 86px; display: grid; place-items: center; border-radius: 6px; background: var(--oa-surface-muted); overflow: hidden; }
.partner-thumb img { max-width: 100%; max-height: 100%; object-fit: contain; }
.partner-copy { min-width: 0; display: grid; gap: 3px; }
.partner-copy b { color: var(--oa-text); font-size: 12px; }
.partner-copy small { overflow: hidden; color: var(--oa-muted); font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }
.partner-check { position: absolute; top: 7px; right: 7px; color: var(--oa-primary); font-size: 16px; }
.settings-footnote { display: flex; align-items: center; gap: 8px; margin-top: 19px; padding: 10px 12px; border-radius: 7px; background: var(--oa-primary-soft); color: color-mix(in srgb, var(--oa-primary) 82%, var(--oa-text)); font-size: 11px; }
@media (max-width: 720px) {
  :global(.theme-settings-dialog) { width: calc(100vw - 24px) !important; margin: 12px; }
  .settings-layout { grid-template-columns: 1fr; }.settings-nav { padding: 10px 14px; border-right: 0; border-bottom: 1px solid var(--oa-border); }.nav-note { display: none; }.settings-content { padding: 20px 16px; }.theme-grid { grid-template-columns: 1fr; }.theme-preview { height: 90px; }
}
</style>
