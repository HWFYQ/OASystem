/**
 * 统一请求封装（uni.request）
 *
 * 设计要点：
 * 1. 复用 PC 端的"简化登录"约定：不传 token，只传 X-User-Id / X-User-Name，
 *    下游 Controller 通过 @RequestHeader("X-User-Id") 取当前用户，业务代码零改动。
 * 2. H5 开发环境 baseURL 留空，由 vite.config.js 的 /api 代理转发到网关；
 *    App 打包时通过 .env.production 的 VITE_API_BASE 指定完整后端地址。
 * 3. 后端统一返回 { code, msg, data }，这里解包成 data，业务层只关心数据。
 */

// H5 开发环境走 vite 代理（base 留空）；小程序/App 没有代理，必须用完整地址
// #ifdef H5
const BASE_URL = import.meta.env.VITE_API_BASE || ''
// #endif
// #ifndef H5
const BASE_URL = import.meta.env.VITE_API_BASE || 'http://localhost:8080'
// #endif
/** 供 uni.uploadFile 等上传类接口复用同一个后端地址 */
export const API_BASE = BASE_URL
const USER_STORAGE_KEY = 'oa_mobile_user'

/** 从本地缓存读取登录用户（请求拦截器要用，不能依赖 Pinia 初始化时机） */
function currentUser() {
  try {
    return uni.getStorageSync(USER_STORAGE_KEY) || null
  } catch (e) {
    return null
  }
}

/** 去掉 GET 请求里的空参数，避免后端把空串当成有效筛选条件 */
function cleanParams(params) {
  if (!params || typeof params !== 'object') return params
  const result = {}
  Object.keys(params).forEach((key) => {
    const value = params[key]
    if (value !== '' && value !== null && value !== undefined) {
      result[key] = value
    }
  })
  return result
}

/**
 * 发起请求
 * @param {Object} options
 * @param {string} options.url      接口路径，例如 /api/process/myTodo
 * @param {string} [options.method] 请求方法，默认 GET
 * @param {Object} [options.data]   请求参数
 * @param {boolean} [options.silent] 为 true 时失败不弹 toast（用于静默刷新）
 */
export function request(options) {
  const { url, method = 'GET', data, silent = false, header = {} } = options
  const user = currentUser()

  const headers = {
    'Content-Type': 'application/json',
    ...header
  }
  // 登录态：把 userId 放进 Header，后端所有业务接口都靠它识别"当前操作人"
  if (user && user.userId) {
    headers['X-User-Id'] = String(user.userId)
    headers['X-User-Name'] = encodeURIComponent(user.userName || user.userRealname || '')
  }

  const payload = method.toUpperCase() === 'GET' ? cleanParams(data) : data

  return new Promise((resolve, reject) => {
    uni.request({
      url: BASE_URL + url,
      method: method.toUpperCase(),
      data: payload,
      header: headers,
      timeout: 15000,
      success(res) {
        const body = res.data
        // 成功：HTTP 2xx 且业务码 200
        if (res.statusCode >= 200 && res.statusCode < 300 && body && body.code === 200) {
          resolve(body.data)
          return
        }
        const msg = (body && (body.msg || body.message)) || `请求失败(${res.statusCode})`
        if (!silent) {
          uni.showToast({ title: msg, icon: 'none', duration: 2500 })
        }
        reject(new Error(msg))
      },
      fail(err) {
        if (!silent) {
          uni.showToast({ title: '网络异常，请检查后端服务', icon: 'none', duration: 2500 })
        }
        reject(err)
      }
    })
  })
}

export const get = (url, params, options = {}) =>
  request({ url, method: 'GET', data: params, ...options })

export const post = (url, data, options = {}) =>
  request({ url, method: 'POST', data, ...options })

export const put = (url, data, options = {}) =>
  request({ url, method: 'PUT', data, ...options })

export const del = (url, data, options = {}) =>
  request({ url, method: 'DELETE', data, ...options })
