import { useUserStore } from '@/store/user'
import { API_BASE } from '@/utils/request'

/**
 * 上传文件到文件中心（oa-cloud-file）
 * 后端：POST /api/file/upload，multipart 字段名 file，必须带 X-User-Id
 * 返回：{ fileId, fileName, fileSize, filePath }
 */
export function uploadFile(filePath) {
  return new Promise((resolve, reject) => {
    const userStore = useUserStore()
    const userId = userStore.userInfo?.userId
    if (!userId) {
      reject(new Error('登录已失效，请重新登录'))
      return
    }
    uni.uploadFile({
      url: `${API_BASE}/api/file/upload`,
      filePath,
      name: 'file',
      header: {
        'X-User-Id': String(userId)
      },
      formData: {
        userId
      },
      success: (res) => {
        let body = res.data
        try {
          body = JSON.parse(res.data)
        } catch (error) {
          // 非 JSON 响应交给下面统一报错
        }
        const code = Number(body?.code)
        if (res.statusCode === 200 && (code === 200 || code === 0)) {
          resolve(body.data || {})
          return
        }
        reject(new Error(body?.msg || `上传失败（HTTP ${res.statusCode}）`))
      },
      fail: (error) => {
        reject(new Error(error.errMsg || '上传失败'))
      }
    })
  })
}

/** 文件下载地址（附件回显/下载用） */
export function fileDownloadUrl(fileId) {
  return `${API_BASE}/api/file/download/${fileId}`
}
