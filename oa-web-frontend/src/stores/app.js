import { defineStore } from 'pinia'

export const useAppStore = defineStore('app', {
  state: () => ({
    collapse: false,
    // 首页标签由 Layout 根据当前登录角色创建：系统管理员使用平台工作台，业务角色使用业务首页。
    tagsList: []
  }),
  actions: {
    toggleSidebar() { this.collapse = !this.collapse },
    addTag(view) {
      if (!this.tagsList.some(t => t.path === view.path)) {
        this.tagsList.push({ path: view.path, title: view.title || view.meta?.title, icon: view.icon || view.meta?.icon, closable: view.closable !== false })
      }
    },
    removeTag(path) {
      const idx = this.tagsList.findIndex(t => t.path === path)
      if (idx > -1) this.tagsList.splice(idx, 1)
    },
    clearOtherTags(path) {
      this.tagsList = this.tagsList.filter(t => t.path === path || !t.closable)
    },
    clearAllTags() {
      this.tagsList = this.tagsList.filter(t => !t.closable)
    },
    resetTags() {
      // 账号会话结束或切换时，首页等不可关闭页签也必须一并移除。
      this.tagsList = []
    }
  },
  persist: {
    key: 'oa_app_store',
    storage: localStorage,
    paths: ['collapse'],
    // 兼容旧版本曾写入本地缓存的 tagsList，恢复后只保留全局界面偏好。
    afterRestore: ({ store }) => store.resetTags()
  }
})
