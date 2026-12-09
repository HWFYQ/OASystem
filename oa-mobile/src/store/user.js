import { defineStore } from 'pinia'
import { loginApi } from '@/api/auth'

const STORAGE_KEY = 'oa_mobile_user'

/** 读取本地缓存的登录用户（App/H5 通用） */
function readCachedUser() {
  try {
    const cached = uni.getStorageSync(STORAGE_KEY)
    return cached || null
  } catch (e) {
    return null
  }
}

/**
 * 登录用户状态
 * 只持久化 userInfo；有 userId 就代表已登录（与 PC 端约定一致，不引入 token）。
 */
export const useUserStore = defineStore('user', {
  state: () => ({
    userInfo: readCachedUser()
  }),

  getters: {
    isLogin: (state) => !!state.userInfo?.userId,
    displayName: (state) => state.userInfo?.userRealname || state.userInfo?.userName || '未登录',
    roleName: (state) => state.userInfo?.roleName || state.userInfo?.roleCode || '',
    // 系统管理员保留 PC 管理端，移动端只做提示，不强制拦截（方便答辩演示）
    isSystemAdmin: (state) =>
      state.userInfo?.roleCode === 'SYS_ADMIN' || Number(state.userInfo?.roleId) === 1
  },

  actions: {
    /** 登录：成功后把用户信息写入 Pinia + 本地缓存 */
    async login(form) {
      const data = await loginApi(form)
      this.userInfo = {
        userId: data.userId,
        userName: data.userName,
        userRealname: data.userRealname,
        userImage: data.userImage,
        deptId: data.deptId,
        deptName: data.deptName,
        roleId: data.roleId,
        roleName: data.roleName,
        roleCode: data.roleCode,
        roleIds: data.roleIds || (data.roleId ? [data.roleId] : []),
        positionName: data.positionName,
        permissions: data.permissions || []
      }
      uni.setStorageSync(STORAGE_KEY, this.userInfo)
      return data
    },

    /** 退出登录：清空内存和缓存 */
    logout() {
      this.userInfo = null
      try {
        uni.removeStorageSync(STORAGE_KEY)
      } catch (e) {
        // 忽略存储异常
      }
    }
  }
})
