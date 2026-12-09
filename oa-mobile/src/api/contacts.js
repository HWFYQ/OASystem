import { get } from '@/utils/request'

/** 通讯录（oa-cloud-im） */
export const contactsApi = () => get('/api/im/contacts')
export const deptsApi = () => get('/api/im/depts')
