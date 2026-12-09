// OA 全局桌宠 API（后端 oa-cloud-ai）—— 文件总说明：本文件集中定义前端与桌宠微服务交互的全部 HTTP 接口
// 后端负责数据聚合、状态判定、意图识别与动作执行，前端只渲染。
import { http } from '@/utils/request'  // 导入项目统一封装的 axios 实例 http，它会自动在请求头里注入当前登录用户的 X-User-Id/X-User-Name，并支持 silent 静默模式

// 桌宠对话接口：向前端 AI 桌宠发送一条自然语言问题，返回 AI 的回答文本
// POST /api/ai/pet/chat，参数 question: 用户输入的问题字符串
// 特设 timeout:120000（2 分钟），因为 AI 生成回复可能较慢；silent:true 表示请求失败时不自动弹 ElMessage，由调用方自行处理错误提示
export const petChatApi = (question) => http.post('/api/ai/pet/chat', { question }, { timeout: 120000, silent: true })

// 桌宠首页聚合信息：一次性拉取渲染桌宠主面板所需的全部基础数据（如当前心情、任务提醒、待办概览等）
// GET /api/ai/pet/home，无业务参数；silent:true 让调用方可以平滑降级，不打扰用户
export const petHomeApi = () => http.get('/api/ai/pet/home', {}, { silent: true })

// 桌宠日程地图：返回当前用户的每日日程时间轴视图（会议、任务、考勤打卡等），用于桌宠"日程一览"面板
// GET /api/ai/pet/daymap
export const petDaymapApi = () => http.get('/api/ai/pet/daymap', {}, { silent: true })

// 意图识别接口：将用户自然语言文本交给后端大模型，解析出结构化的意图类型（如"查邮件"、"发起审批"、"写周报"等）
// POST /api/ai/pet/intent，参数 text: 需要解析的自然语言句子
export const petIntentApi = (text) => http.post('/api/ai/pet/intent', { text }, { silent: true })

// 动作执行接口：根据识别出的意图及参数，让后端真正执行业务动作（发送邮件、创建待办、发起审批等）
// POST /api/ai/pet/action，参数：
//   intent    —— 上一步 petIntentApi 返回的意图标识，如 'send_mail'
//   params    —— 该意图所需的结构化参数字典，如 { to: 'boss@xx.com', subject: '请假' }
//   confirmed —— 是否经过用户二次确认后才执行，true 表示用户已确认（有些危险操作必须确认）
export const petActionApi = (intent, params, confirmed) =>
  http.post('/api/ai/pet/action', { intent, params, confirmed }, { silent: true })

// 获取桌宠个性化档案：读取当前用户为桌宠设置的头像、名字、性格设定、是否启用等偏好配置
// GET /api/ai/pet/profile
export const petProfileApi = () => http.get('/api/ai/pet/profile', {}, { silent: true })

// 保存桌宠个性化档案：把用户修改后的桌宠偏好（名字、头像、性格等）持久化到后端
// PUT /api/ai/pet/profile，data 为完整的桌宠档案对象
export const petSaveProfileApi = (data) => http.put('/api/ai/pet/profile', data, { silent: true })

// 桌宠暂离接口：让桌宠在指定分钟数内"隐身"（例如开会时不想被打扰），倒计时结束后自动恢复
// POST /api/ai/pet/dismiss，参数 minutes: 暂时离开的分钟数
export const petDismissApi = (minutes) => http.post('/api/ai/pet/dismiss', { minutes }, { silent: true })