import axios from 'axios'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'

// 创建实例
const request = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '/',
  timeout: 15000
})

// 错误提示去重：多个接口同时失败时（例如某个微服务没起来）只提示一次，
// 避免同一条"服务器错误"连续弹 N 次刷屏。
let lastErrorMsg = ''
let lastErrorAt = 0
const notifyError = (msg) => {
  const now = Date.now()
  if (msg === lastErrorMsg && now - lastErrorAt < 3000) return
  lastErrorMsg = msg
  lastErrorAt = now
  ElMessage.error(msg)
}

// 请求拦截器
request.interceptors.request.use(config => {
  // ===== 简化版登录：从 Pinia 直接取 userId/userName 写入 Header =====
  // 取代之前"JWT token → Gateway 解析 → X-User-Id"的链路，完全没有 token 过期问题
  // 下游 Controller 仍然通过 @RequestHeader("X-User-Id") 拿 userId，业务代码零改动
  try {
    const userStore = useUserStore()
    if (userStore.userInfo?.userId) {
      config.headers['X-User-Id']   = String(userStore.userInfo.userId)
      config.headers['X-User-Name'] = encodeURIComponent(userStore.userInfo.userName || userStore.userInfo.userRealname || '')
    }
  } catch (_) { /* store/pinia 未初始化时忽略（如 main.js 挂载前） */ }

  // 支持表单传参也能接收
  if (config.method === 'get' && config.params) {
    // 去除空值参数
    Object.keys(config.params).forEach(k => {
      if (config.params[k] === '' || config.params[k] === null || config.params[k] === undefined) {
        delete config.params[k]
      }
    })
  }
  return config
}, error => {
  return Promise.reject(error)
})

// 响应拦截器
request.interceptors.response.use(
  response => {
    const res = response.data
    // 文件下载直接返回
    if (response.config.responseType === 'blob' || response.config.responseType === 'arraybuffer') {
      return response
    }
    // 业务成功: code===200 解包返回 data
    if (res.code === 200) {
      return res.data
    }
    // 其它业务失败（config.silent = true 时只 reject，不打扰用户）
    if (!response.config?.silent) notifyError(res.msg || '请求失败')
    return Promise.reject(new Error(res.msg || 'Error'))
  },
  error => {
    // 后台静默请求（如权限码刷新、顶栏未读徽标）失败时不弹提示，由调用方自行兜底
    if (error.config?.silent) return Promise.reject(error)
    const status = error.response?.status
    if (status === 403) {
      notifyError('权限不足')
    } else if (status === 404) {
      notifyError('接口不存在')
    } else if (status >= 500) {
      notifyError('服务器错误')
    } else if (error.code === 'ECONNABORTED') {
      notifyError('请求超时，请检查后端服务是否正常')
    } else {
      notifyError(error.message || '网络异常')
    }
    return Promise.reject(error)
  }
)

/**
 * 本封装的约定是 http.get(url, { a: 1 })，第二个参数直接就是查询参数。
 * 但 api 层有几处按 axios 原生习惯写成了 http.get(url, { params: { a: 1 } })，
 * 套进去会变成 ?params[a]=1，后端 @RequestParam 收不到值还不报错——
 * 表现为"传了筛选条件但查的是全量"，很难排查。
 * 这里对"只有 params 一个键"的写法做展开兼容，避免再踩。
 */
const normalizeParams = (params) => {
  if (params && typeof params === 'object' && !Array.isArray(params)) {
    const keys = Object.keys(params)
    if (keys.length === 1 && keys[0] === 'params' && params.params && typeof params.params === 'object') {
      return params.params
    }
  }
  return params
}

// 封装常用方法
export const http = {
  get: (url, params, config) => request.get(url, { params: normalizeParams(params), ...config }),
  post: (url, data, config) => request.post(url, data, config),
  put: (url, data, config) => request.put(url, data, config),
  patch: (url, data, config) => request.patch(url, data, config),
  delete: (url, params, config) => request.delete(url, { params: normalizeParams(params), ...config }),
  upload: (url, file, onProgress, params = {}) => {
    const form = new FormData()
    form.append('file', file)
    Object.entries(params || {}).forEach(([key, value]) => {
      if (value !== null && value !== undefined && value !== '') form.append(key, value)
    })
    return request.post(url, form, {
      headers: { 'Content-Type': 'multipart/form-data' },
      onUploadProgress: e => {
        if (onProgress && e.total) onProgress(Math.round(e.loaded * 100 / e.total))
      }
    })
  },
  download: (url, params) => request.get(url, { params, responseType: 'blob' })
}

export default request
