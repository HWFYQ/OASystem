import { defineStore } from 'pinia'
import { noticeUnreadCountApi } from '@/api/notice'
import { mailUnreadCountApi } from '@/api/mail'
import { processStatisticsApi } from '@/api/process'
import { imUnreadSummaryApi } from '@/api/im'
import { meetingLiveInviteCountApi, meetingLiveActiveCountApi, registrationPendingCountApi } from '@/api/system'
import { aiTaskUnreadApi } from '@/api/ai'
import { useUserStore } from '@/stores/user'

/**
 * 顶栏消息中心统一计数：通知未读 / 邮件未读 / 待我审批 / 即时通讯未读 / AI任务未读
 * 徽标总数 = 五者之和；由 HeaderBar 轮询刷新，Sidebar 菜单徽标复用同一份数据。
 */
export const useNotificationStore = defineStore('notification', {
  state: () => ({
    noticeUnread: 0,
    mailUnread: 0,
    todoCount: 0,
    imUnread: 0,
    aiUnread: 0,
    // 线上会议邀请未读数：只驱动侧栏「线上参会」的红色徽标，不计入顶栏消息中心总数
    liveInviteUnread: 0,
    // 我未结束的线上会议数：驱动「会议管理」父菜单与「线上会议」页签角标，不计入顶栏总数
    liveMeetingCount: 0,
    // 待审核注册申请数：只驱动侧栏「注册审批」的徽标，无权限时保持 0
    registrationPending: 0
  }),
  getters: {
    total(state) {
      return state.noticeUnread + state.mailUnread + state.todoCount + state.imUnread + state.aiUnread + state.registrationPending
    }
  },
  actions: {
    async refresh(userId) {
      if (!userId) return
      if (useUserStore().hasPermission('ai:chat')) {
        try { this.aiUnread = Number(await aiTaskUnreadApi()) || 0 } catch (_) { this.aiUnread = 0 }
      } else this.aiUnread = 0
      // 各类计数互相独立，全部静默拉取，任一微服务未启动不影响其它
      try { this.noticeUnread = Number(await noticeUnreadCountApi(userId, { silent: true })) || 0 } catch (_) {}
      try { this.mailUnread = Number(await mailUnreadCountApi(userId, { silent: true })) || 0 } catch (_) {}
      try {
        const stats = await processStatisticsApi()
        this.todoCount = Number(stats?.todoCount ?? 0) || 0
      } catch (_) {}
      try {
        const imRes = await imUnreadSummaryApi({ silent: true })
        this.imUnread = Number(imRes?.totalUnread ?? 0) || 0
      } catch (_) {}
      try { this.liveInviteUnread = Number(await meetingLiveInviteCountApi()) || 0 } catch (_) {}
      // 会议数按后端实时口径（未结束、未取消）拉取：到点结束后下一次轮询角标自然消失
      await this.refreshLiveMeetings()
      try { this.registrationPending = Number(await registrationPendingCountApi()) || 0 } catch (_) { this.registrationPending = 0 }
    },
    /** 只刷新线上会议角标：预约/取消/进页面后立即同步，避免整包刷新多打接口 */
    async refreshLiveMeetings() {
      try { this.liveMeetingCount = Number(await meetingLiveActiveCountApi()) || 0 } catch (_) {}
    }
  }
})
