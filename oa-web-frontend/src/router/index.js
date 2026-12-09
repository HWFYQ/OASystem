import { createRouter, createWebHistory } from 'vue-router'
import NProgress from 'nprogress'

// 不显示右上角转圈图，只保留顶部细进度条
NProgress.configure({ showSpinner: false })

const Layout = () => import('@/layout/index.vue')

// 通用静态路由
export const constantRoutes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/login/index.vue'),
    meta: { title: '登录', hidden: true }
  },
  {
    path: '/404',
    name: 'NotFound',
    component: () => import('@/views/error/404.vue'),
    meta: { title: '页面不存在', hidden: true }
  },
  // 数据大屏：顶层路由直接指向页面，不套 Layout，天然全屏（无侧边栏/顶栏）
  {
    path: '/screen',
    name: 'Screen',
    component: () => import('@/views/screen/index.vue'),
    meta: { title: '数据大屏', hidden: true }
  },
  {
    path: '/ai/artifact/:id',
    name: 'AiArtifactPreview',
    component: () => import('@/views/ai/artifact-preview.vue'),
    meta: { title: '文件预览', hidden: true }
  },
  {
    path: '/',
    component: Layout,
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('@/views/dashboard/index.vue'),
        meta: { title: '首页', icon: 'HomeFilled' }
      }
    ]
  },
  // === 一级菜单无子菜单时的显示兜底 redirect（双重保险，避免 /notice 404）===
  {
    path: '/notice',
    component: Layout,
    redirect: '/notice/list',
    meta: { title: '通知公告', icon: 'Bell' },
    children: [
      {
        path: 'list',
        name: 'NoticeListFallback',
        component: () => import('@/views/notice/index.vue'),
        meta: { title: '通知公告', icon: 'Bell' }
      }
    ]
  }
]

// 动态组件映射表（根据 path 映射到 views 目录下的页面）
// —— 双向别名：同时兼容 SQL 菜单表 menu_url（如 attendance/index）与前端旧命名（如 attendance/attend）
//    避免 buildRoutes 时因 componentMap[clean] 找不到而不生成动态路由
const _userView   = () => import('@/views/system/user/index.vue')
const _deptView   = () => import('@/views/system/dept/index.vue')
const _roleView   = () => import('@/views/system/role/index.vue')
const _menuView   = () => import('@/views/system/menu/index.vue')
const _registrationView = () => import('@/views/system/registration/index.vue')
const _employeeView = () => import('@/views/system/employee/index.vue')
const _attendView = () => import('@/views/attendance/index.vue')
const _schedView  = () => import('@/views/attendance/schedule.vue')
const _planView   = () => import('@/views/attendance/plan.vue')
const _attendRecordsView = () => import('@/views/attendance/records.vue')
const _attendStatsView   = () => import('@/views/attendance/statistics.vue')
const _attendVerifyView  = () => import('@/views/attendance/verify.vue')
const _attendFaceView    = () => import('@/views/attendance/face.vue')
const _procListView = () => import('@/views/process/index.vue')
const _procStarted  = () => import('@/views/process/myStarted.vue')
const _procTodo     = () => import('@/views/process/myTodo.vue')
const _procNew      = () => import('@/views/process/new.vue')
const _procDefinition = () => import('@/views/process/definition.vue')
const _procMyCc = () => import('@/views/process/myCc.vue')
const _procBottleneck = () => import('@/views/process/bottleneck/index.vue')
const _taskPubView  = () => import('@/views/task/index.vue')
const _taskRecView  = () => import('@/views/task/received.vue')
const _taskBoardView = () => import('@/views/task/board.vue')
const _noticeView   = () => import('@/views/notice/index.vue')
const _fileView     = () => import('@/views/file/index.vue')
const _noteView     = () => import('@/views/note/index.vue')
const _mailInbox    = () => import('@/views/mail/index.vue')
const _mailSent     = () => import('@/views/mail/sent.vue')
const _mailOverview = () => import('@/views/mail/overview.vue')
const _mailAccounts = () => import('@/views/mail/accounts.vue')
const _discussView  = () => import('@/views/discuss/index.vue')
const _discussMineView = () => import('@/views/discuss/myPosts.vue')
const _addressView  = () => import('@/views/address/index.vue')
const _addressSharedView = () => import('@/views/address/shared.vue')
const _aiAssistantView = () => import('@/views/ai/assistant.vue')
const _aiKnowledgeView = () => import('@/views/ai/knowledge.vue')
const _aiAgentView = () => import('@/views/ai/agent.vue')
const _aiOcrView = () => import('@/views/ai/ocr.vue')
const _aiApprovalView = () => import('@/views/ai/approval.vue')
const _imView = () => import('@/views/im/index.vue')
// ===== 系统管理 =====
const _sysHomeView    = () => import('@/views/system/home/index.vue')
const _sysSettingView = () => import('@/views/system/setting/index.vue')
const _sysAuditView   = () => import('@/views/system/audit/index.vue')
const _sysAttSetView  = () => import('@/views/system/attendance-setting/index.vue')
const _sysAiSetView   = () => import('@/views/system/ai-setting/index.vue')
const _sysPermissionTestView = () => import('@/views/system/permission-test/index.vue')
const _sysOfficeSupplyView = () => import('@/views/system/office-supplies/index.vue')
const _sysMeetingRoomView = () => import('@/views/system/meeting-rooms/index.vue')
const _sysMeetingLiveView = () => import('@/views/system/meeting-live/index.vue')
const _sysMeetingLiveAdminView = () => import('@/views/system/meeting-live-admin/index.vue')
const _sysMeetingView = () => import('@/views/system/meetings/index.vue')
const _sysAutomationRuleView = () => import('@/views/system/automation-rules/index.vue')
const _sysDeptCollabView = () => import('@/views/system/dept-collaboration/index.vue')
const _salaryPayslipView = () => import('@/views/salary/payslip.vue')
const _salaryProfileView = () => import('@/views/salary/profile.vue')
// ===== 业务模块 =====
const _pmsProjectView    = () => import('@/views/rdm/project.vue')
const _pmsProjectDetailView = () => import('@/views/rdm/project-detail.vue')
const _pmsLeadView       = () => import('@/views/rdm/lead.vue')
const _pmsBidView        = () => import('@/views/rdm/bid.vue')
const _pmsSetupView      = () => import('@/views/rdm/setup.vue')
const _pmsSetupFormView  = () => import('@/views/rdm/setup-form.vue')

const _rdmRequirementView = () => import('@/views/rdm/requirement.vue')
const _rdmBugView         = () => import('@/views/rdm/bug.vue')
const _rdmIterationView   = () => import('@/views/rdm/iteration.vue')
const _rdmReleaseView     = () => import('@/views/rdm/release.vue')
const _rdmCodeView        = () => import('@/views/rdm/code.vue')
const _rdmDevSummaryView  = () => import('@/views/rdm/dev-summary.vue')
const _rdmTestView        = () => import('@/views/rdm/test.vue')
const _rdmTaskBoardView   = () => import('@/views/rdm/task-board.vue')
const _rdmDeliverableView = () => import('@/views/rdm/deliverable.vue')
const _rdmOverdueView     = () => import('@/views/rdm/overdue.vue')
const _rdmPerfView        = () => import('@/views/rdm/perf-ledger.vue')
const _rdmCostView        = () => import('@/views/rdm/cost.vue')
const _rdmCostRateView    = () => import('@/views/rdm/cost-rate.vue')
const _rdmCommissionView  = () => import('@/views/rdm/commission.vue')
const _rdmReceivableView  = () => import('@/views/rdm/receivable.vue')
const _rdmContractPerfView = () => import('@/views/rdm/contract-perf.vue')
const _rdmSettlementView  = () => import('@/views/rdm/settlement.vue')
const _rdmCockpitView     = () => import('@/views/rdm/cockpit.vue')
const _rdmAlertView       = () => import('@/views/rdm/alert.vue')
const _sheetTaskView      = () => import('@/views/rdm/sheet/view.vue')
const _sheetAutomationView = () => import('@/views/rdm/sheet/automation.vue')
const _sheetReviewView    = () => import('@/views/rdm/sheet/review.vue')
const _ctListView         = () => import('@/views/contract/index.vue')
const _ctDraftView        = () => import('@/views/contract/draft-form.vue')
const _ctTplView          = () => import('@/views/contract/template-list.vue')
const _pmsContractView   = () => import('@/views/rdm/contract.vue')
const _pmsFundView       = () => import('@/views/rdm/fund.vue')
const _pmsDashboardView  = () => import('@/views/rdm/dashboard.vue')
const _rdmDesignView     = () => import('@/views/rdm/design.vue')
const _rdmDesignDetailView = () => import('@/views/rdm/design-detail.vue')
const _rdmMrView           = () => import('@/views/rdm/mr.vue')
const _rdmMrDetailView     = () => import('@/views/rdm/mr-detail.vue')
const _rdmDeployView       = () => import('@/views/rdm/deploy.vue')
const _rdmOpsView          = () => import('@/views/rdm/ops.vue')
const _rdmClosureView      = () => import('@/views/rdm/closure.vue')
const _rdmReleaseDetailView = () => import('@/views/rdm/release-detail.vue')
const _rdmMyWorkView        = () => import('@/views/rdm/my-work.vue')

const componentMap = {
// ===== 兜底映射（fallback）=====
  'system':     _userView,
  'attendance': _attendView,
  'process':    _procListView,
  'task':       _taskPubView,
  'notice':     _noticeView,
  'file':       _fileView,
  'note':       _noteView,
  'mail':       _mailInbox,
  'discuss':    _discussView,
  'address':    _addressView,
  'ai':         _aiAssistantView,
// 说明：键需与 SQL 菜单表 menu_url 保持一致
  'system/user': _userView,
  'system/dept': _deptView,
  'system/role': _roleView,
  'system/menu': _menuView,
  'system/registration': _registrationView,
  'system/employee': _employeeView,
  'system/dept-collaboration': _sysDeptCollabView,
  // 考勤日程: SQL=attendance/index；旧命名=attendance/attend；attendance/plan 为独立的工作计划页
  'attendance/index':    _attendView,
  'attendance/attend':   _attendView,
  'attendance/schedule': _schedView,
  'attendance/plan':     _planView,
  'attendance/records':  _attendRecordsView,
  'attendance/statistics': _attendStatsView,
  'attendance/verify':     _attendVerifyView,
  'attendance/face':       _attendFaceView,
  // 流程审批: SQL=process/index；旧命名=process/list；myStarted/myTodo SQL 缺但已加路由
  'process/list':      _procListView,
  'process/index':     _procListView,
  'process/myStarted': _procStarted,
  'process/myTodo':    _procTodo,
  'process/new':       _procNew,
  'process/definition': _procDefinition,
  'process/myCc':      _procMyCc,
  'process/bottleneck': _procBottleneck,
  // 任务: SQL=task/index & task/received；旧命名=task/publish & task/receive(d)
  'task/index':    _taskPubView,
  'task/publish':  _taskPubView,
  'task/received': _taskRecView,
  'task/receive':  _taskRecView,
  'task/board':    _taskBoardView,
  // 通知公告: SQL 菜单已用 notice/list
  'notice/list':   _noticeView,
  'notice/index':  _noticeView,
  // 文件/笔记: SQL=file/index、note/index；旧命名=file/list、note/list
  'file/list':  _fileView,
  'file/index': _fileView,
  'note/list':  _noteView,
  'note/index': _noteView,
  // 邮件：收件箱与发件箱承担读写操作；概览和账号管理为独立页面
  'mail/inbox':   _mailInbox,
  'mail/index':   _mailInbox,
  'mail/sent':    _mailSent,
  'mail/overview': _mailOverview,
  'mail/accounts': _mailAccounts,
  // 讨论区：帖子列表、我的帖子；保留 discuss/new 兼容旧菜单路径
  'discuss/list':  _discussView,
  'discuss/index': _discussView,
  'discuss/mine':  _discussMineView,
  'discuss/new':   _discussMineView,
  // 通讯录: SQL=address/index、address/shared（无独立页→index）；旧命名=address/list
  'address/list':   _addressView,
  'address/index': _addressView,
  'address/shared': _addressSharedView,
  'ai/assistant': _aiAssistantView,
  'ai/knowledge': _aiKnowledgeView,
  'ai/agent': _aiAgentView,
  'ai/ocr': _aiOcrView,
  'ai/approval': _aiApprovalView,
  'im': _imView,
  'im/index': _imView,
  // 平台治理（系统管理员专属）
  'system/home':               _sysHomeView,
  'system/setting':            _sysSettingView,
  'system/audit':              _sysAuditView,
  'system/attendance-setting': _sysAttSetView,
  'system/ai-setting':         _sysAiSetView,
  'system/permission-test':    _sysPermissionTestView,
  'system/office-supplies':    _sysOfficeSupplyView,
  'system/meeting-rooms':      _sysMeetingRoomView,
  'system/meeting-live':       _sysMeetingLiveView,
  'system/meeting-live-admin': _sysMeetingLiveAdminView,
  'system/meetings':           _sysMeetingView,
  'system/automation-rules':   _sysAutomationRuleView,
  // 薪资管理
  'salary':           _salaryPayslipView,
  'salary/payslip':   _salaryPayslipView,
  'salary/index':     _salaryPayslipView,
  'salary/profile':   _salaryProfileView,
  // 研发项目业务（菜单表 menu_url 为 /rdm/xxx）
  'rdm':                _pmsProjectView,
  'rdm/project':        _pmsProjectView,
  'rdm/design':         _rdmDesignView,
  'rdm/design-detail':  _rdmDesignDetailView,
  'rdm/mr':             _rdmMrView,
  'rdm/mr-detail':      _rdmMrDetailView,
  'rdm/deploy':         _rdmDeployView,
  'rdm/ops':            _rdmOpsView,
  'rdm/closure':        _rdmClosureView,
  'rdm/release-detail': _rdmReleaseDetailView,
  'rdm/my-work':        _rdmMyWorkView,
  'rdm/project-detail': _pmsProjectDetailView,
  'rdm/lead':           _pmsLeadView,
  'rdm/bid':            _pmsBidView,
  'rdm/setup':          _pmsSetupView,
  'rdm/setup-form':     _pmsSetupFormView,
  'rdm/requirement':    _rdmRequirementView,
  'rdm/bug':            _rdmBugView,
  'rdm/iteration':      _rdmIterationView,
  'rdm/release':        _rdmReleaseView,
  'rdm/code':           _rdmCodeView,
  'rdm/dev-summary':    _rdmDevSummaryView,
  'rdm/test':           _rdmTestView,
  'rdm/task-board':     _rdmTaskBoardView,
  'rdm/deliverable':    _rdmDeliverableView,
  'rdm/overdue':         _rdmOverdueView,
  'rdm/perf-ledger':     _rdmPerfView,
  'rdm/cost':            _rdmCostView,
  'rdm/cost-rate':       _rdmCostRateView,
  'rdm/commission':      _rdmCommissionView,
  'rdm/receivable':      _rdmReceivableView,
  'rdm/contract-perf':   _rdmContractPerfView,
  'rdm/settlement':      _rdmSettlementView,
  'rdm/cockpit':         _rdmCockpitView,
  'rdm/alert':           _rdmAlertView,
  'rdm/task-view':      _sheetTaskView,
  'rdm/automation-log': _sheetAutomationView,
  'rdm/plan-review':    _sheetReviewView,
  'rdm/contract':       _pmsContractView,
  'rdm/fund':           _pmsFundView,
  'rdm/dashboard':      _pmsDashboardView,
  'contract':           _ctListView,
  'contract/list':      _ctListView,
  'contract/draft':     _ctDraftView,
  'contract/templates': _ctTplView,
}

// 根据后端菜单生成路由（用于侧边栏显示；实际路由注册现已改为 buildAllRoutes 同步全量）
export function buildRoutes(menus) {
  const routes = []
  const helper = (list, parentPath) => {
    list.forEach(item => {
      const rawPath = item.path ?? item.resourceUrl ?? item.menu_url ?? item.menuUrl
      if (!rawPath) return
      const clean = String(rawPath).replace(/^\/+/, '')
      const isLeaf = !item.children || item.children.length === 0
      let component = componentMap[clean]
      if (!component && clean.indexOf('/') === -1) {
        component = componentMap[clean + '/index'] || componentMap[clean + '/list']
      }
      const title = item.name ?? item.resourceName ?? item.menu_name ?? item.menuName ?? '未命名'
      const icon  = item.icon ?? item.resourceIcon ?? item.menu_icon ?? item.menuIcon ?? 'Menu'
      if (isLeaf && component) {
        routes.push({
          path: '/' + clean,
          component: Layout,
          meta: { title, icon },
          children: [{
            path: '',
            name: clean.replace(/\//g, '_'),
            component,
            meta: { title, icon }
          }]
        })
      } else if (item.children && item.children.length) {
        helper(item.children, rawPath)
      }
    })
  }
  helper(menus || [])
  return routes
}

// ===== 菜单页面 componentMap 映射（键必须与菜单表 menu_url 一致）=====
// 路由在登录后根据菜单动态生成，标题与图标取自菜单表；未在菜单中的子页面由本表兜底标题，
// 避免 router.replace 与 addRoute 冲突导致 404。新增页面只需在 componentMap 增加映射即可。
const _titleOf = (clean) => {
  const map = {
    'system': '系统管理', 'system/user': '用户管理', 'system/dept': '部门管理', 'system/role': '角色管理',
    'system/menu': '菜单管理', 'system/registration': '注册审批', 'system/employee': '员工信息',
    'system/home': '平台工作台', 'system/setting': '系统设置', 'system/audit': '审计日志',
    'system/attendance-setting': '考勤设置', 'system/ai-setting': 'AI配置', 'system/permission-test': '权限测试管理',
    'system/office-supplies': '办公用品类别', 'system/meeting-rooms': '会议信息', 'system/meetings': '会议助手',
    'system/meeting-live': '线上参会', 'system/meeting-live-admin': '线上会议管理',
    'system/automation-rules': '自动化规则', 'system/dept-collaboration': '跨部门协作',
    'attendance': '考勤日程', 'attendance/index': '考勤打卡', 'attendance/attend': '考勤打卡',
    'attendance/schedule': '日程管理', 'attendance/plan': '工作计划', 'attendance/records': '打卡记录',
    'attendance/statistics': '打卡统计', 'attendance/verify': '定位核验', 'attendance/face': '人脸管理',
    'process': '流程审批', 'process/list': '流程列表', 'process/index': '流程列表',
    'process/myStarted': '我发起的', 'process/myTodo': '待我审批', 'process/new': '发起流程',
    'process/definition': '审批链配置', 'process/myCc': '抄送我的', 'process/bottleneck': '流程瓶颈分析',
    'task': '任务管理', 'task/index': '我发布的任务', 'task/publish': '我发布的任务',
    'task/received': '我收到的任务', 'task/receive': '我收到的任务',
    'task/board': '任务看板',
    'notice': '通知公告', 'notice/list': '通知公告', 'notice/index': '通知公告',
    'file': '文件管理', 'file/list': '文件管理', 'file/index': '文件管理',
    'note': '笔记', 'note/list': '笔记', 'note/index': '笔记',
    'mail': '邮件', 'mail/inbox': '收件箱', 'mail/index': '收件箱', 'mail/sent': '已发送',
    'mail/overview': '邮件概览', 'mail/accounts': '邮箱账号',
    'discuss': '讨论区', 'discuss/list': '讨论区', 'discuss/index': '帖子列表',
    'discuss/mine': '我的帖子', 'discuss/new': '我的帖子',
    'address': '通讯录', 'address/list': '通讯录', 'address/index': '通讯录', 'address/shared': '分享记录',
    'ai': 'AI智能助手', 'ai/assistant': 'AI智能助手', 'ai/knowledge': 'AI知识库', 'ai/agent': 'AI智能体',
    'ai/ocr': 'AI图像识别', 'ai/approval': 'AI审批助手',
    'im': '即时通讯', 'im/index': '即时通讯',
    'salary': '薪资管理', 'salary/payslip': '工资条管理', 'salary/index': '工资条管理', 'salary/profile': '薪酬档案',
    'screen': '数据大屏', 'screen/index': '数据大屏',
    'rdm': '研发项目管理', 'rdm/project': '项目台账', 'rdm/project-detail': '项目详情', 'rdm/lead': '线索跟踪',
    'rdm/bid': '投标管理', 'rdm/setup': '立项管理', 'rdm/setup-form': '立项申请', 'rdm/contract': '合同管理',
    'rdm/change': '变更管理', 'rdm/change-form': '变更申请',
    'rdm/fund': '资金管理',
    'rdm/dashboard': '经营看板',
    'contract': '合同管理', 'contract/list': '合同台账', 'contract/draft': '合同起草', 'contract/templates': '合同模板',
    'rdm/requirement': '需求管理', 'rdm/design': '设计文档', 'rdm/design-detail': '设计详情',
    'rdm/mr': '合并请求', 'rdm/mr-detail': 'MR 详情', 'rdm/deploy': '部署运维',
    'rdm/ops': '运维闭环', 'rdm/closure': '结项归档', 'rdm/release-detail': '发布详情',
    'rdm/my-work': '我的待办',
    'rdm/bug': '缺陷管理', 'rdm/iteration': '迭代管理', 'rdm/release': '版本发布',
    'rdm/code': '代码仓库', 'rdm/dev-summary': '研发看板', 'rdm/test': '测试管理', 'rdm/task-board': '任务看板',
    'rdm/deliverable': '交付物审批',
    'rdm/overdue': '逾期台账',
    'rdm/perf-ledger': '考核台账',
    'rdm/task-view': '任务视图', 'rdm/automation-log': '自动化运行日志', 'rdm/plan-review': '计划体检',
    'rdm/cost': '成本中心', 'rdm/cost-rate': '人力费率', 'rdm/commission': '项目提成',
    'rdm/receivable': '应收台账', 'rdm/contract-perf': '合同履约', 'rdm/settlement': '项目决算',
    'rdm/cockpit': '经营驾驶舱', 'rdm/alert': '经营预警'
  }
  return map[clean] || clean
}
const _iconOf = (clean) => {
  const top = clean.split('/')[0]
  const map = {
    system: 'Setting', attendance: 'Calendar', process: 'Tickets', task: 'List',
    notice: 'Bell', file: 'Folder', note: 'EditPen', mail: 'Message',
    discuss: 'ChatDotRound', address: 'AddressBook', ai: 'MagicStick',
    im: 'ChatDotRound', salary: 'Money', screen: 'DataAnalysis', pms: 'OfficeBuilding'
  }
  return map[top] || 'Menu'
}
export function buildAllRoutes() {
  const routes = []
  const seen = new Set()
  Object.keys(componentMap).forEach(clean => {
    const name = clean.replace(/\//g, '_')
    if (seen.has(name)) return // 去重
    seen.add(name)
    routes.push({
      path: '/' + clean,
      component: Layout,
      meta: { title: _titleOf(clean), icon: _iconOf(clean) },
      children: [{
        path: '',
        name,
        component: componentMap[clean],
        meta: { title: _titleOf(clean), icon: _iconOf(clean) }
      }]
    })
  })
  return routes
}

const router = createRouter({
  history: createWebHistory(),
  // 说明：过去动态 addRoute 曾导致 404，现改为一次性全量注册
  routes: [
    ...constantRoutes,
    ...buildAllRoutes(),
    { name: 'CatchAll', path: '/:pathMatch(.*)*', redirect: '/404' }
  ],
  scrollBehavior: () => ({ top: 0 })
})

// 白名单：无需登录即可访问
const WHITE = ['/login', '/404']

const ADMIN_BLOCKED_PATHS = ['/system/meeting-rooms', '/system/meetings', '/system/meeting-live']

const menuAliases = {
  '/attendance/attend': '/attendance/index',
  '/process/list': '/process/index',
  '/task/publish': '/task/index',
  '/task/receive': '/task/received',
  '/notice/list': '/notice',
  '/file/list': '/file/index',
  '/note/list': '/note/index',
  '/mail/inbox': '/mail/index',
  '/discuss/list': '/discuss/index',
  '/discuss/mine': '/discuss/new',
  '/address/list': '/address/index',
  // 数据大屏 screen 与 screen/index 均指向 /screen
  '/screen/index': '/screen'
}

function normalizePath(value) {
  const raw = '/' + String(value || '').replace(/^\/+|\/+$/g, '')
  return menuAliases[raw] || raw
}

function menuPathSet(menus, target = new Set()) {
  ;(menus || []).forEach(item => {
    const path = item.path ?? item.resourceUrl ?? item.menu_url ?? item.menuUrl
    if (path) target.add(normalizePath(path))
    if (item.children?.length) menuPathSet(item.children, target)
  })
  return target
}

/* 明确登记在菜单表里的独立页面：必须精确命中用户菜单，
   不参与下面「详情页/子页面继承父目录」的上溯。
   否则 /rdm/task-view 会被当成 /rdm 的详情页放行，菜单收了口但直接输 URL 仍能进。 */
const STRICT_MENU_PATHS = new Set([
  '/rdm/task-view',
  '/rdm/dev-summary',
  '/rdm/overdue',
  '/rdm/perf-ledger',
  '/rdm/automation-log',
  '/rdm/requirement',
  '/rdm/bug',
  '/rdm/cost',
  '/rdm/cost-rate',
  '/rdm/commission',
  '/rdm/receivable',
  '/rdm/contract-perf',
  '/rdm/settlement',
  '/rdm/cockpit',
  '/rdm/alert'
])

export function canAccessMenuPath(menus, path) {
  if (path === '/' || path === '/dashboard') return true
  const set = menuPathSet(menus)
  const current = normalizePath(path)
  if (set.has(current)) return true
  if (STRICT_MENU_PATHS.has(current)) return false
  // 表单/详情页继承同名列表页的权限: /rdm/setup-form 属于 /rdm/setup
  // 菜单表只登记列表页，表单页没有独立菜单项。若直接按目录上溯会跳到 /rdm，
  // 而「研发项目管理」这个一级菜单未必在当前用户的菜单树里，于是一点详情就 404。
  const sibling = current.replace(/-(?:detail|form|edit|print|view)(?:\/.*)?$/, '')
  if (sibling !== current && (set.has(sibling) || set.has(sibling + '/index') || set.has(sibling + '/list'))) {
    return true
  }
  // 兜底：整段子路径上溯到父目录: /rdm/project-detail 属于 /rdm
  const parent = current.replace(/\/(?:[^/]*-(?:detail|form|edit|print|view))(?:\/.*)?$/, '')
  if (parent !== current && set.has(parent)) return true
  // 逐级上溯: /a/b/c -> /a/b -> /a，命中任一祖先菜单即放行
  let upper = current
  while (upper.includes('/')) {
    upper = upper.slice(0, upper.lastIndexOf('/'))
    if (upper && set.has(upper)) return true
  }
  return false
}

router.beforeEach(async (to, from, next) => {
  NProgress.start()

  const { useUserStore } = await import('@/stores/user')
  const { useSystemSettingsStore } = await import('@/stores/settings')
  const userStore = useUserStore()
  const systemSettingsStore = useSystemSettingsStore()
  document.title = (to.meta?.title ? to.meta.title + ' - ' : '') + systemSettingsStore.systemName

  if (WHITE.includes(to.path)) {
    return next()
  }

  if (!userStore.isLogin) {
    // 未登录：CatchAll 不带 redirect，其余带原路径便于登录后回跳
    const resolved = router.resolve(to)
    const isCatchAll = resolved.matched.some(m => m.path.includes(':pathMatch') || m.path.endsWith('*'))
    return next({
      path: '/login',
      query: isCatchAll ? {} : { redirect: to.fullPath }
    })
  }

  // 菜单必须在任何放行分支之前加载：管理员在 /system/* 会被直接放行，
  // 若把加载放在后面会导致侧边栏永远为空。
  if (!userStore.menus.length) {
    await userStore.loadMenus().catch(() => {})
  }

  if (userStore.isSystemAdmin && (to.path === '/' || to.path === '/dashboard')) {
    return next('/system/home')
  }

  if (userStore.isSystemAdmin && to.path.startsWith('/system/')) {
    if (ADMIN_BLOCKED_PATHS.includes(to.path)) return next('/404')
    return next()
  }

  if (!canAccessMenuPath(userStore.menus, to.path)) {
    await userStore.loadMenus().catch(() => {})
    if (!canAccessMenuPath(userStore.menus, to.path)) {
      return next('/404')
    }
  }
  next()
})

router.afterEach(() => NProgress.done())

export function resetRouter() {
  // 退出登录时清空已注册路由，仅保留静态路由
  router.options.routes = constantRoutes
}

/** 注入动态路由（兼容旧调用方式） */
export function injectDynamicRoutes(routes) {
  return routes || []
}

/** 标记动态路由已注入（兼容旧调用方式） */
export function setDynamicAdded() {
}

export default router
