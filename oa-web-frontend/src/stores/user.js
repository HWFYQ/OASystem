import { defineStore } from 'pinia'
import { loginApi, getUserInfoApi, getUserMenusApi, workspacePermissionsApi } from '@/api/system'
import { buildRoutes, resetRouter } from '@/router'
import { useAppStore } from '@/stores/app'
import { useSystemSettingsStore } from '@/stores/settings'

const SYSTEM_ADMIN_MENUS = [
  { path: 'system/home', name: '平台工作台', icon: 'Monitor' },
  {
    path: 'system/personnel', name: '人员管理', icon: 'UserFilled',
    children: [
      { path: 'system/user', name: '用户管理', icon: 'User' },
      { path: 'system/registration', name: '注册审批', icon: 'Postcard' },
      { path: 'system/employee', name: '员工信息', icon: 'Document' }
    ]
  },
  {
    path: 'system/org', name: '组织管理', icon: 'Grid',
    children: [
      { path: 'system/dept', name: '部门管理', icon: 'OfficeBuilding' },
      { path: 'system/role', name: '角色权限', icon: 'Avatar' },
      { path: 'system/menu', name: '菜单管理', icon: 'Menu' }
    ]
  },
  {
    path: 'system/config', name: '系统配置', icon: 'Setting',
    children: [
      { path: 'system/setting', name: '系统设置', icon: 'Tools' },
      { path: 'system/attendance-setting', name: '考勤设置', icon: 'Timer' },
      { path: 'system/ai-setting', name: 'AI配置', icon: 'MagicStick' }
    ]
  },
  {
    path: 'system/security', name: '审计安全', icon: 'Lock',
    children: [
      { path: 'system/audit', name: '审计日志', icon: 'Memo' },
      { path: 'system/permission-test', name: '权限测试', icon: 'Key' }
    ]
  },
  { path: 'system/dept-collaboration', name: '跨部门协作', icon: 'Connection' },
  { path: 'system/meeting-live-admin', name: '线上会议管理', icon: 'VideoCamera' },
  { path: 'im/index', name: '即时通讯', icon: 'ChatDotRound' }
]

export const useUserStore = defineStore('user', {
  state: () => ({
    // ===== 简化版登录：彻底移除 token 概念 =====
    // 登录态只看 userInfo.userId 是否存在, 不再有 JWT/过期/1005 等烦恼
    userInfo: null,
    menus: [],
    routes: []
  }),
  getters: {
    // 登录态 = userInfo.userId 是否存在 (存在 = 已登录)
    isLogin: state => !!state.userInfo?.userId,
    userName: state => state.userInfo?.userName || state.userInfo?.userRealname || '',
    avatar: state => state.userInfo?.userImage || '',
    roleIds: state => state.userInfo?.roleIds || (state.userInfo?.roleId ? [state.userInfo.roleId] : []),
    hasRole: state => roleId => (state.userInfo?.roleIds || [state.userInfo?.roleId]).some(id => Number(id) === Number(roleId)),
    // ===== 权限码（按钮级显隐的唯一依据）=====
    // 由后端登录/用户详情接口下发，与 PermissionGuard.hasPermission 同源。
    // 仅用于控制"按钮是否出现"，真正拦截始终在后端。
    permissions: state => state.userInfo?.permissions || [],
    hasPermission: state => code => {
      if (!code) return false
      const list = state.userInfo?.permissions
      return Array.isArray(list) ? list.includes(code) : false
    },
    // 任一权限满足即通过
    hasAnyPermission: state => codes => {
      const list = state.userInfo?.permissions
      if (!Array.isArray(list) || !Array.isArray(codes)) return false
      return codes.some(code => list.includes(code))
    },
    // ===== 角色编码（平台治理 / 业务角色的区分依据）=====
    roleCode: state => state.userInfo?.roleCode || '',
    hasRoleCode: state => code => (state.userInfo?.roleCode || '') === code,
    // 系统管理员：仅负责平台治理，不参与任何业务流程
    isSystemAdmin: state => state.userInfo?.roleCode === 'SYS_ADMIN'
      || Number(state.userInfo?.roleId) === 1,
    // 是否属于业务角色（部门经理 / 公司领导 / 人事专员 / 普通员工 / 实习生 / 财务审批人）
    isBusinessRole: state => {
      const code = state.userInfo?.roleCode
      if (code) return code !== 'SYS_ADMIN'
      return Number(state.userInfo?.roleId) !== 1
    }
  },
  actions: {
    // 登录：只比对账号密码，成功就把用户信息写进 state（并自动 persist 到 localStorage）
    async login(form) {
      const data = await loginApi(form)
      // 每次成功登录都开启新的页面会话，避免沿用上一个账号的导航页签。
      useAppStore().resetTags()
      this.userInfo = {
        userId: data.userId,
        userName: data.userName,
        userRealname: data.userRealname,
        userImage: data.userImage,
        userTheme: data.userTheme,
        deptId: data.deptId,
        deptName: data.deptName,
        roleId: data.roleId,
        roleName: data.roleName,
        roleCode: data.roleCode,
        roleIds: data.roleIds || (data.roleId ? [data.roleId] : []),
        roleNames: data.roleNames || (data.roleName ? [data.roleName] : []),
        permissions: data.permissions || [],
        employmentType: data.employmentType,
        accountStatus: data.accountStatus,
        validFrom: data.validFrom,
        validUntil: data.validUntil,
        positionId: data.positionId,
        positionName: data.positionName
      }
      useSystemSettingsStore().activateAppearanceTheme(data.userId, data.userTheme)
      return data
    },
    // 刷新当前用户权限码（后端为唯一事实来源，覆盖 localStorage 里的旧快照）
    async refreshPermissions() {
      if (!this.userInfo?.userId) return
      try {
        const codes = await workspacePermissionsApi()
        if (Array.isArray(codes)) this.userInfo = { ...this.userInfo, permissions: codes }
      } catch (_) { /* 拉取失败时沿用本地缓存，不阻断页面渲染 */ }
    },
    // 加载菜单（只用于侧边栏显示标题/图标；不参与路由注册，路由由 beforeEach 同步全量注入）
    async loadMenus() {
      if (!this.userInfo?.userId) {
        const name = this.userInfo?.userName || this.userInfo?.userRealname
        if (!name) return { menus: [], routes: [] }
        try {
          const info = await getUserInfoApi(name)
          this.userInfo = { ...this.userInfo, ...info }
        } catch (_) { /* 查不到不影响登录态 */ }
      }
      if (this.userInfo?.userId) {
        // 菜单与权限码彼此独立，任一接口失败都不影响另一项结果。
        const [, menuResult] = await Promise.allSettled([
          this.refreshPermissions(),
          getUserMenusApi(this.userInfo.userId)
        ])
        // 接口失败或返回空数组时，系统管理员回落到内置的平台治理菜单，
        // 避免后端授权数据缺失导致侧边栏全空。
        const fetched = menuResult.status === 'fulfilled' && Array.isArray(menuResult.value)
          ? menuResult.value
          : []
        const menus = fetched.length ? fetched : (this.isSystemAdmin ? SYSTEM_ADMIN_MENUS : [])
        this.menus = menus
        this.routes = buildRoutes(this.menus)
        return { menus: this.menus, routes: this.routes }
      }
      this.menus = []
      this.routes = []
      return { menus: [], routes: [] }
    },
    // 退出：清空 userInfo（= 未登录）+ 清路由 + 清菜单
    logout() {
      useAppStore().resetTags()
      useSystemSettingsStore().clearAppearanceTheme()
      this.userInfo = null
      this.menus = []
      this.routes = []
      resetRouter()
    }
  },
  persist: {
    key: 'oa_user_store',
    storage: localStorage,
    // 只持久化 userInfo: 有 userId = 已登录, 没 userId = 未登录
    paths: ['userInfo']
  }
})
