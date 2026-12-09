import { processStatisticsApi, ccUnreadApi } from '@/api/process'
import { noticeUnreadCountApi } from '@/api/notice'
import { useUserStore } from '@/store/user'

/**
 * 移动端消息提醒（前端轮询版）
 * 说明：
 * - H5/小程序没有统一的推送通道，这里每 60 秒拉一次待办/通知/抄送未读数
 * - 待办数同步到 TabBar 角标
 * - H5 且已授权浏览器通知时，未读数增加会弹系统通知
 * - 真正的离线推送需要后端接 WebSocket / 微信订阅消息
 */

const POLL_INTERVAL = 60 * 1000
let timer = null
let baseline = null

function safeNumber(value) {
  const num = Number(value)
  return Number.isFinite(num) ? num : 0
}

function updateBadge(todoCount) {
  if (todoCount > 0) {
    uni.setTabBarBadge({
      index: 1,
      text: todoCount > 99 ? '99+' : String(todoCount),
      fail: () => {}
    })
  } else {
    uni.removeTabBarBadge({ index: 1, fail: () => {} })
  }
}

function notify(title, body) {
  // #ifdef H5
  try {
    if (typeof Notification !== 'undefined' && Notification.permission === 'granted') {
      new Notification(title, { body, tag: 'oa-mobile' })
    }
  } catch (error) {
    // 浏览器通知失败不影响业务
  }
  // #endif
}

async function tick() {
  const userStore = useUserStore()
  const userId = userStore.userInfo?.userId
  if (!userStore.isLogin || !userId) return

  let todoCount = 0
  let noticeUnread = 0
  let ccUnread = 0

  try {
    const stats = await processStatisticsApi(userId)
    todoCount = safeNumber(stats?.todoCount)
  } catch (error) {
    return
  }
  try {
    noticeUnread = safeNumber(await noticeUnreadCountApi(userId))
  } catch (error) {
    noticeUnread = 0
  }
  try {
    ccUnread = safeNumber(await ccUnreadApi())
  } catch (error) {
    ccUnread = 0
  }

  updateBadge(todoCount)

  if (baseline) {
    if (todoCount > baseline.todoCount) {
      notify('新的待办审批', `你有 ${todoCount} 条待办待处理`)
    }
    if (noticeUnread > baseline.noticeUnread) {
      notify('新的通知公告', `你有 ${noticeUnread} 条未读通知`)
    }
    if (ccUnread > baseline.ccUnread) {
      notify('新的抄送', `你有 ${ccUnread} 条抄送未读`)
    }
  }
  baseline = { todoCount, noticeUnread, ccUnread }
}

/** 请求 H5 浏览器通知权限（只需在用户操作后调用一次） */
export function requestNotifyPermission() {
  // #ifdef H5
  try {
    if (typeof Notification !== 'undefined' && Notification.permission === 'default') {
      Notification.requestPermission().catch(() => {})
    }
  } catch (error) {
    // ignore
  }
  // #endif
}

/** 启动轮询（重复调用只保留一个定时器） */
export function startMessageWatcher() {
  if (timer) return
  tick()
  timer = setInterval(tick, POLL_INTERVAL)
}

/** 退出登录时清理角标与定时器 */
export function stopMessageWatcher() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
  baseline = null
  uni.removeTabBarBadge({ index: 1, fail: () => {} })
}
