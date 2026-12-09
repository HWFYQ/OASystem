<template>
  <view class="page">
    <view class="head">
      <view class="head-main">
        <view class="head-title">通讯录</view>
        <view class="head-sub">共 {{ contacts.length }} 位同事</view>
      </view>
    </view>

    <view class="search">
      <input
        v-model="keyword"
        class="search-input"
        type="text"
        placeholder="搜索姓名、部门或电话"
        confirm-type="search"
      />
      <text v-if="keyword" class="search-clear" @click="keyword = ''">清空</text>
    </view>

    <view v-if="loading" class="loading">加载中...</view>

    <view v-else class="groups">
      <view v-for="group in groups" :key="group.name" class="group">
        <view class="group-head">
          <text class="group-name">{{ group.name }}</text>
          <text class="group-count">{{ group.list.length }}</text>
        </view>
        <view class="card contact-card">
          <view v-for="item in group.list" :key="item.id" class="contact" @click="openContact(item)">
            <view class="avatar">{{ initial(item) }}</view>
            <view class="info">
              <text class="name">{{ nameOf(item) }}</text>
              <text class="sub">{{ positionOf(item) || item.userName || '员工' }}</text>
            </view>
            <text class="phone" :class="{ muted: !phoneOf(item) }">{{ phoneOf(item) || '无电话' }}</text>
          </view>
        </view>
      </view>

      <view v-if="groups.length === 0" class="empty">没有匹配的联系人</view>
    </view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { contactsApi, deptsApi } from '@/api/contacts'
import { imCreatePrivateApi } from '@/api/im'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()

const contacts = ref([])
const depts = ref([])
const keyword = ref('')
const loading = ref(false)

const deptNameMap = computed(() => {
  const map = {}
  depts.value.forEach((dept) => {
    const id = dept?.deptId ?? dept?.id
    if (id !== undefined && id !== null) map[String(id)] = dept?.deptName ?? dept?.name ?? ''
  })
  return map
})

const deptOrder = computed(() =>
  [...depts.value]
    .sort((a, b) => Number(a?.deptId ?? 0) - Number(b?.deptId ?? 0))
    .map((dept) => dept?.deptName ?? dept?.name ?? '')
    .filter(Boolean)
)

const groups = computed(() => {
  const key = keyword.value.trim().toLowerCase()
  const buckets = new Map()

  contacts.value.forEach((item) => {
    const deptId = item?.deptId
    const deptName =
      textOf(item?.deptName, item?.dept_name, deptId != null ? deptNameMap.value[String(deptId)] : '') ||
      '未分组'
    if (key) {
      const haystack = [
        nameOf(item),
        item?.userName,
        deptName,
        positionOf(item),
        phoneOf(item)
      ]
        .join(' ')
        .toLowerCase()
      if (!haystack.includes(key)) return
    }
    if (!buckets.has(deptName)) buckets.set(deptName, [])
    buckets.get(deptName).push(item)
  })

  const names = [...buckets.keys()]
  names.sort((a, b) => {
    if (a === '未分组') return 1
    if (b === '未分组') return -1
    const ai = deptOrder.value.indexOf(a)
    const bi = deptOrder.value.indexOf(b)
    if (ai !== -1 && bi !== -1) return ai - bi
    if (ai !== -1) return -1
    if (bi !== -1) return 1
    return a.localeCompare(b)
  })

  return names.map((name) => ({
    name,
    list: buckets.get(name).slice().sort((a, b) => nameOf(a).localeCompare(nameOf(b), 'zh'))
  }))
})

function textOf(...values) {
  for (let i = 0; i < values.length; i += 1) {
    const value = values[i]
    if (value !== undefined && value !== null && value !== '') return String(value)
  }
  return ''
}

function nameOf(item) {
  return textOf(item?.realName, item?.userRealname, item?.userName, item?.name) || '未命名'
}

function positionOf(item) {
  return textOf(
    item?.positionName,
    item?.position,
    item?.userPosition,
    item?.userPost,
    item?.postName
  )
}

function phoneOf(item) {
  return textOf(item?.userMobile, item?.userTel, item?.mobile, item?.phone)
}

function initial(item) {
  const name = nameOf(item)
  return name && name !== '未命名' ? name.slice(0, 1) : '同'
}

function normalizeContact(row, index) {
  return {
    ...row,
    id: row?.userId ?? row?.user_id ?? row?.id ?? `contact-${index}`
  }
}

async function loadData() {
  loading.value = true
  const results = await Promise.allSettled([contactsApi(), deptsApi()])
  const contactRes = results[0].status === 'fulfilled' ? results[0].value : null
  const deptRes = results[1].status === 'fulfilled' ? results[1].value : null

  const contactRows = Array.isArray(contactRes)
    ? contactRes
    : contactRes?.records || contactRes?.list || []
  contacts.value = contactRows.map(normalizeContact)

  const deptRows = Array.isArray(deptRes) ? deptRes : deptRes?.records || deptRes?.list || []
  depts.value = deptRows

  loading.value = false
}

function openContact(item) {
  const hasPhone = Boolean(phoneOf(item))
  const actions = hasPhone ? ['发消息', '拨打电话'] : ['发消息']
  uni.showActionSheet({
    itemList: actions,
    success: (res) => {
      if (res.tapIndex === 0) startChat(item)
      else if (res.tapIndex === 1) callContact(item)
    }
  })
}

/** 创建（或复用）单聊会话后进入聊天页 */
async function startChat(item) {
  try {
    const conversation = await imCreatePrivateApi(item.id)
    const conversationId = conversation?.conversationId || conversation?.id
    if (!conversationId) throw new Error('未获取到会话')
    uni.navigateTo({
      url: `/pages/im/chat?conversationId=${conversationId}&name=${encodeURIComponent(nameOf(item))}`
    })
  } catch (error) {
    uni.showToast({ title: error.message || '发起聊天失败', icon: 'none' })
  }
}

function callContact(item) {
  const phone = phoneOf(item)
  const number = String(phone).replace(/[^\d+]/g, '')
  if (!number) {
    uni.showToast({ title: '暂无联系电话', icon: 'none' })
    return
  }
  uni.makePhoneCall({
    phoneNumber: number,
    fail: () => {}
  })
}

onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  loadData()
})
</script>

<style scoped>
.page {
  min-height: 100vh;
  padding-bottom: 40rpx;
}

.head {
  padding: 36rpx 32rpx 40rpx;
  background: linear-gradient(160deg, #d9e9ff 0%, #e9f2ff 58%, #f4f9ff 100%);
  border-bottom-left-radius: 40rpx;
  border-bottom-right-radius: 40rpx;
}

.head-title {
  font-size: 40rpx;
  font-weight: 700;
  color: #12325e;
}

.head-sub {
  margin-top: 8rpx;
  font-size: 24rpx;
  color: #4a678f;
}

.search {
  display: flex;
  align-items: center;
  margin: 20rpx 24rpx 8rpx;
  padding: 0 24rpx;
  height: 80rpx;
  border-radius: 20rpx;
  background: #ffffff;
  box-shadow: 0 8rpx 24rpx rgba(31, 41, 55, 0.05);
}

.search-input {
  flex: 1;
  height: 80rpx;
  font-size: 27rpx;
  color: #1f2937;
}

.search-clear {
  margin-left: 16rpx;
  font-size: 23rpx;
  color: #8a94a6;
}

.groups {
  padding-top: 12rpx;
}

.group {
  margin-top: 12rpx;
}

.group-head {
  display: flex;
  align-items: center;
  margin: 0 40rpx 12rpx;
}

.group-name {
  font-size: 27rpx;
  font-weight: 600;
  color: #1f2937;
}

.group-count {
  margin-left: 12rpx;
  padding: 0 12rpx;
  border-radius: 999rpx;
  background: #eef3ff;
  color: #2f6bff;
  font-size: 20rpx;
  line-height: 32rpx;
}

.contact-card {
  padding: 0 28rpx;
}

.contact {
  display: flex;
  align-items: center;
  padding: 24rpx 0;
  border-bottom: 1rpx solid #f2f4f9;
}

.contact:last-child {
  border-bottom: none;
}

.contact:active {
  opacity: 0.75;
}

.avatar {
  flex-shrink: 0;
  width: 76rpx;
  height: 76rpx;
  margin-right: 20rpx;
  border-radius: 50%;
  background: linear-gradient(135deg, #5b8dff, #2f6bff);
  color: #ffffff;
  font-size: 30rpx;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
}

.info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.name {
  font-size: 28rpx;
  font-weight: 600;
  color: #1f2937;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.sub {
  margin-top: 6rpx;
  font-size: 22rpx;
  color: #8a94a6;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.phone {
  flex-shrink: 0;
  margin-left: 20rpx;
  font-size: 24rpx;
  color: #2f6bff;
}

.phone.muted {
  color: #b6bfcc;
}

.loading {
  padding: 40rpx 0;
  text-align: center;
  color: #9aa3b2;
  font-size: 24rpx;
}
</style>
