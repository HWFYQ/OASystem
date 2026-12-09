<template>
  <view class="detail-page">
    <view v-if="loading" class="empty">加载中...</view>

    <template v-else-if="detail">
      <view class="card head-card">
        <view class="head-top">
          <view class="head-title">{{ detail.noticeTitle || detail.title || '通知详情' }}</view>
          <text v-if="detail.typeName" class="tag tag-blue">{{ detail.typeName }}</text>
        </view>
        <view class="head-meta">
          <text class="meta-text">{{ detail.publisher || '系统' }}</text>
          <text class="meta-dot">·</text>
          <text class="meta-text">{{ shortTime(detail.noticeTime || detail.createTime) }}</text>
        </view>
      </view>

      <view class="card">
        <view class="section-title">公告内容</view>
        <rich-text v-if="content" class="content" :nodes="content"></rich-text>
        <view v-else class="empty-small">暂无正文内容</view>
      </view>
    </template>

    <view v-else class="empty">公告不存在或已删除</view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { noticeDetailApi, noticeMarkReadApi } from '@/api/notice'
import { useUserStore } from '@/store/user'
import { shortTime } from '@/utils/dict'

const userStore = useUserStore()

const noticeId = ref(null)
const loading = ref(true)
const detail = ref(null)

/** 正文兼容 content / noticeContent，纯文本自动换行转 <br/> */
const content = computed(() => {
  const raw = detail.value?.content || detail.value?.noticeContent || ''
  if (!raw) return ''
  const text = String(raw)
  return text.includes('<') ? text : text.replace(/\n/g, '<br/>')
})

async function loadDetail() {
  loading.value = true
  const userId = userStore.userInfo?.userId
  try {
    const data = await noticeDetailApi(noticeId.value, userId)
    detail.value = data || null
    // 静默标记已读：失败不影响正文展示
    try {
      await noticeMarkReadApi(noticeId.value, userId)
    } catch (error) {
      console.warn('[公告标记已读失败]', error?.message || error)
    }
  } catch (error) {
    detail.value = null
    console.warn('[公告详情加载失败]', error?.message || error)
  } finally {
    loading.value = false
  }
}

onLoad((options) => {
  noticeId.value = options?.id || options?.noticeId
  if (!noticeId.value) {
    loading.value = false
    uni.showToast({ title: '缺少公告ID', icon: 'none' })
    return
  }
  loadDetail()
})
</script>

<style scoped>
.detail-page {
  min-height: 100vh;
  padding: 24rpx 0 40rpx;
}

.head-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.head-title {
  flex: 1;
  margin-right: 16rpx;
  font-size: 36rpx;
  font-weight: 700;
  color: #1f2937;
  line-height: 1.45;
}

.head-meta {
  margin-top: 20rpx;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
}

.meta-text {
  font-size: 24rpx;
  color: #8a94a6;
}

.meta-dot {
  margin: 0 10rpx;
  color: #c4cad6;
}

.section-title {
  padding-left: 16rpx;
  margin-bottom: 20rpx;
  border-left: 6rpx solid #2f6bff;
  font-size: 28rpx;
  font-weight: 600;
  color: #1f2937;
  line-height: 1.4;
}

.content {
  font-size: 28rpx;
  color: #374151;
  line-height: 1.8;
  word-break: break-word;
}

.empty-small {
  padding: 40rpx 0;
  text-align: center;
  font-size: 26rpx;
  color: #9aa3b2;
}
</style>
