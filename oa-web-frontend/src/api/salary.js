import { http } from '@/utils/request'

// 工资条管理
export const payslipPageApi = (params) => http.get('/api/salary/payslip/page', params)
export const payslipSummaryApi = (params) => http.get('/api/salary/payslip/summary', params)
export const payslipEmployeesApi = () => http.get('/api/salary/payslip/employees')
export const payslipGetApi = (id) => http.get(`/api/salary/payslip/${id}`)
export const payslipSaveApi = (data) => http.post('/api/salary/payslip', data)
export const payslipDeleteApi = (id) => http.delete(`/api/salary/payslip/${id}`)
export const payslipPublishApi = (id) => http.post(`/api/salary/payslip/${id}/publish`)
export const payslipBatchSendApi = (ids) => http.post('/api/salary/payslip/batchSend', ids)
export const payslipImportApi = (file) => {
  const fd = new FormData()
  fd.append('file', file)
  return http.post('/api/salary/payslip/import', fd, { headers: { 'Content-Type': 'multipart/form-data' } })
}
export const payslipTemplateApi = () => http.get('/api/salary/payslip/template', {}, { responseType: 'blob', silent: true })

// 工资条自动结算
export const payslipSettleApi = (data) => http.post('/api/salary/payslip/settle', data)
export const salaryProfileListApi = (params) => http.get('/api/salary/profile/list', params)
export const salaryProfileSaveApi = (data) => http.post('/api/salary/profile/save', data)
export const salaryConfigApi = () => http.get('/api/salary/config')
