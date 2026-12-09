<template>
  <view class="attachment-card">
    <view class="head">
      <text class="title">附件</text>
      <text class="count">{{ list.length }}/9</text>
    </view>

    <view v-if="list.length" class="file-list">
      <view v-for="(item, index) in list" :key="item.fileId || index" class="file-item">
        <view class="file-info">
          <text class="file-name">{{ item.fileName || '未命名文件' }}</text>
          <text v-if="item.fileSize" class="file-size">{{ formatSize(item.fileSize) }}</text>
        </view>
        <text class="remove" @click="removeFile(index)">删除</text>
      </view>
    </view>

    <view class="add-btn" :class="{ disabled: uploading || list.length >= 9 }" @click="chooseFile">
      {{ uploading ? '上传中...' : '添加附件' }}
    </view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue'
import { uploadFile } from '@/utils/upload'

const props = defineProps({
  modelValue: {
    type: Array,
    default: () => []
  }
})
const emit = defineEmits(['update:modelValue'])

const uploading = ref(false)

const list = computed(() => props.modelValue || [])

function formatSize(size) {
  const value = Number(size)
  if (!value || Number.isNaN(value)) return ''
  if (value < 1024) return `${value} B`
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`
  return `${(value / 1024 / 1024).toFixed(1)} MB`
}

function updateList(items) {
  emit('update:modelValue', items)
}

function removeFile(index) {
  const next = [...list.value]
  next.splice(index, 1)
  updateList(next)
}

function pickFiles() {
  return new Promise((resolve) => {
    // #ifdef H5
    uni.chooseFile({
      count: Math.max(1, 9 - list.value.length),
      success: (res) => resolve(res.tempFilePaths || []),
      fail: () => resolve([])
    })
    // #endif

    // #ifndef H5
    uni.chooseMessageFile({
      count: Math.max(1, 9 - list.value.length),
      type: 'all',
      success: (res) => resolve((res.tempFiles || []).map((file) => file.path)),
      fail: () => resolve([])
    })
    // #endif
  })
}

async function chooseFile() {
  if (uploading.value || list.value.length >= 9) return
  const paths = await pickFiles()
  if (!paths.length) return
  uploading.value = true
  const uploaded = []
  try {
    for (const path of paths) {
      const data = await uploadFile(path)
      if (data?.fileId) {
        uploaded.push({
          fileId: data.fileId,
          fileName: data.fileName || '附件',
          fileSize: data.fileSize || '',
          remark: ''
        })
      }
    }
    if (uploaded.length) {
      updateList([...list.value, ...uploaded])
      uni.showToast({ title: `已上传 ${uploaded.length} 个附件`, icon: 'none' })
    }
  } catch (error) {
    uni.showToast({ title: error.message || '上传失败', icon: 'none' })
  } finally {
    uploading.value = false
  }
}
</script>

<style scoped>
.attachment-card {
  background: #ffffff;
  border-radius: 24rpx;
  padding: 24rpx;
  margin-bottom: 20rpx;
}

.head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12rpx;
}

.title {
  font-size: 28rpx;
  font-weight: 600;
  color: #1f2937;
}

.count {
  font-size: 22rpx;
  color: #9aa3b2;
}

.file-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 18rpx 20rpx;
  margin-top: 12rpx;
  background: #f6f8fc;
  border-radius: 14rpx;
}

.file-info {
  flex: 1;
  min-width: 0;
}

.file-name {
  display: block;
  font-size: 26rpx;
  color: #1f2937;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.file-size {
  display: block;
  margin-top: 4rpx;
  font-size: 21rpx;
  color: #9aa3b2;
}

.remove {
  margin-left: 20rpx;
  font-size: 24rpx;
  color: #dc2626;
}

.add-btn {
  margin-top: 16rpx;
  height: 76rpx;
  line-height: 76rpx;
  border-radius: 38rpx;
  border: 1rpx dashed #b9cdf8;
  color: #2f6bff;
  font-size: 26rpx;
  text-align: center;
}

.add-btn.disabled {
  opacity: 0.5;
}
</style>
