import { get, post, del } from '@/utils/request'

/** 会议（oa-cloud-system，前缀 /api/system/meetings） */
export const meetingPageApi = (params) => get('/api/system/meetings/page', params)
export const meetingDetailApi = (id) => get(`/api/system/meetings/${id}`)
export const meetingCreateApi = (data) => post('/api/system/meetings', data)
export const meetingCancelApi = (id) => del(`/api/system/meetings/${id}`)
export const meetingUpcomingApi = () => get('/api/system/meetings/upcoming', {}, { silent: true })
export const meetingLiveInvitesApi = () => get('/api/system/meetings/live/invites')
export const meetingLiveResolveApi = (no) => get('/api/system/meetings/live/resolve', { no })
export const meetingInviteReadApi = (id) => post(`/api/system/meetings/${id}/invite/read`)
