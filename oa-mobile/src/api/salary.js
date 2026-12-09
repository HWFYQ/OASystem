import { get } from '@/utils/request'

/** 薪资 / 工资条（oa-cloud-system） */
// 员工自助：仅返回当前登录人已发布的工资条，userId 由请求头 X-User-Id 带入
export const payslipMyApi = () => get('/api/salary/payslip/my')
export const payslipPageApi = (params) => get('/api/salary/payslip/page', params)
// 详情需要 salary:payslip:read 权限，员工端失败时由页面回退到 /my 数据
export const payslipDetailApi = (id) => get(`/api/salary/payslip/${id}`, {}, { silent: true })
