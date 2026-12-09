import { defineStore } from 'pinia'
import { settingPublicApi, userThemeApi, userThemeSaveApi } from '@/api/system'

const DEFAULTS = {
  'system.name': 'OA 协同办公平台',
  'system.copyright': 'OA System',
  'ui.preset': 'classic',
  'ui.theme': 'light',
  'ui.primaryColor': '#2878f0',
  'ui.density': 'comfortable',
  'ui.sidebar.width': '220',
  'login.enableRegister': 'true',
  'login.captcha': 'true',
  'security.sessionTimeout': '60'
}

const APPEARANCE_THEMES = ['light', 'dark', 'glass', 'midnight']
const THEME_PRIMARY = {
  dark: '#5b8ff9',
  glass: '#526dbb',
  midnight: '#649bff'
}

export const useSystemSettingsStore = defineStore('systemSettings', {
  state: () => ({
    values: { ...DEFAULTS },
    appearanceTheme: '',
    appearanceUserId: null,
    appearanceRevision: 0,
    loaded: false
  }),
  getters: {
    systemName: state => state.values['system.name'] || DEFAULTS['system.name'],
    copyright: state => state.values['system.copyright'] || DEFAULTS['system.copyright'],
    preset: state => state.values['ui.preset'] || DEFAULTS['ui.preset'],
    theme: state => state.appearanceTheme || state.values['ui.theme'] || DEFAULTS['ui.theme'],
    primaryColor: state => state.values['ui.primaryColor'] || DEFAULTS['ui.primaryColor'],
    density: state => state.values['ui.density'] || DEFAULTS['ui.density'],
    sidebarWidth: state => Number(state.values['ui.sidebar.width']) || 220,
    sessionTimeout: state => Number(state.values['security.sessionTimeout']) || 60,
    registerEnabled: state => state.values['login.enableRegister'] !== 'false',
    captchaEnabled: state => state.values['login.captcha'] !== 'false'
  },
  actions: {
    async loadPublic() {
      try {
        const values = await settingPublicApi()
        if (values && typeof values === 'object') this.setValues(values)
      } finally {
        this.loaded = true
      }
      return this.values
    },
    setValues(values) {
      this.values = { ...this.values, ...values }
      this.applyToDocument()
    },
    activateAppearanceTheme(userId, theme) {
      this.appearanceRevision++
      this.appearanceUserId = String(userId)
      this.appearanceTheme = APPEARANCE_THEMES.includes(theme) ? theme : ''
      this.applyToDocument()
    },
    clearAppearanceTheme() {
      this.appearanceRevision++
      this.appearanceUserId = null
      this.appearanceTheme = ''
      this.applyToDocument()
    },
    async loadAppearanceTheme(userId) {
      const revision = this.appearanceRevision
      const theme = await userThemeApi()
      if (this.appearanceUserId !== String(userId) || this.appearanceRevision !== revision) return undefined
      this.activateAppearanceTheme(userId, theme)
      return theme
    },
    async setAppearanceTheme(theme) {
      if (!this.appearanceUserId || !APPEARANCE_THEMES.includes(theme)) throw new Error('无法保存主题设置')
      const userId = this.appearanceUserId
      const saved = await userThemeSaveApi(theme)
      if (this.appearanceUserId === userId) this.activateAppearanceTheme(userId, saved)
      return saved
    },
    applyToDocument() {
      const root = document.documentElement
      root.dataset.theme = this.theme
      root.dataset.density = this.density
      const primary = THEME_PRIMARY[this.theme] || this.primaryColor
      root.style.setProperty('--oa-primary', primary)
      root.style.setProperty('--el-color-primary', primary)
      root.style.setProperty('--oa-sidebar-width', `${this.sidebarWidth}px`)
      root.style.colorScheme = ['dark', 'midnight'].includes(this.theme) ? 'dark' : 'light'
      const separator = document.title.lastIndexOf(' - ')
      document.title = separator > -1 ? `${document.title.slice(0, separator)} - ${this.systemName}` : this.systemName
    }
  },
  persist: {
    key: 'oa_system_settings_v2',
    storage: localStorage,
    paths: ['values']
  }
})
