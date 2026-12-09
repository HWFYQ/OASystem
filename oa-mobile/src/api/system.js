import { get } from '@/utils/request'

/** 系统/工作台公共接口（oa-cloud-system） */
export const workspaceUsersApi = () => get('/api/system/workspace/users')
