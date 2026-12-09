import { defineStore } from 'pinia'

/** 桌宠显隐与形象状态：按用户存 localStorage，右键隐藏后可在系统设置里重新唤出 */
export const usePetStore = defineStore('pet', {
  state: () => ({
    currentUserId: '',
    visibleByUser: {},
    skinByUser: {},
    // 直接响应式控制渲染，避免 getter 依赖非响应式的 localStorage 导致视图不更新
    visible: true,
    skin: 'dsh'
  }),
  actions: {
    syncUser(userId) {
      const uid = String(userId || '')
      this.currentUserId = uid
      const raw = window.localStorage.getItem(`oa_pet_visible_${uid}`)
      const next = raw === null ? true : raw === '1'
      this.visibleByUser[uid] = next
      this.visible = next
      const skin = window.localStorage.getItem(`oa_pet_skin_${uid}`) || 'dsh'
      this.skinByUser[uid] = skin
      this.skin = skin
    },
    setVisible(userId, visible) {
      const uid = String(userId || this.currentUserId || '')
      this.currentUserId = uid
      this.visibleByUser[uid] = !!visible
      this.visible = !!visible
      window.localStorage.setItem(`oa_pet_visible_${uid}`, visible ? '1' : '0')
    },
    setSkin(userId, skin) {
      const uid = String(userId || this.currentUserId || '')
      const value = skin || 'dsh'
      this.currentUserId = uid
      this.skinByUser[uid] = value
      this.skin = value
      window.localStorage.setItem(`oa_pet_skin_${uid}`, value)
    }
  }
})
