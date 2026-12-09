import { get, post } from '@/utils/request'

/**
 * 登录相关接口（oa-cloud-system）
 * 后端：UserController @RequestMapping({"/api/user", "/api/system/user"})
 */

// 账号密码登录：body { userName, password }，返回用户信息（userId/userName/roleCode/permissions...）
// 注意：必须走网关已路由的 /api/system/** 前缀，PC 端同样是这个地址
export const loginApi = (data) => post('/api/system/user/login', data)

// 是否开启图形验证码（默认关闭；开启时登录需要额外传 captchaId/captchaCode）
export const captchaApi = () => get('/api/system/user/captcha', null, { silent: true })

// 自助注册：body { userName, employeeNo, password, realName, mobile, companyEmail }
// 提交后生成待审批账号，需系统管理员在 PC 端「注册审批」通过后才能登录
export const registerApi = (data) => post('/api/system/user/register', data)

// 公共系统设置（判断是否开放注册、是否开启验证码），无需登录
export const settingPublicApi = () => get('/api/system/setting/public', null, { silent: true })
