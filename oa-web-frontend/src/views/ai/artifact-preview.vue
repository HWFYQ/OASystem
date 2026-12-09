<!--
  AI 产物（artifact）在线预览页（独立路由，不套后台 Layout）。
  用途：AI 生成的文档/表格/幻灯片被点开后在新窗口渲染，避免打断对话。
  数据：GET /api/ai/artifact/{id}/preview 返回 { fileName, previewHtml }，
        previewHtml 由后端把结构化内容渲染成 HTML，前端只管 innerHTML 展示。
  兜底：没有 previewHtml 时给出提示并引导下载，不出现空白页。
-->
<template>
  <div class="preview-page">
    <!-- 顶栏：文件名 + 无内容提示 + 下载/关闭操作 -->
    <header class="preview-header">
      <div class="preview-title">
        <el-icon><Document /></el-icon>
        <span>{{ fileName || '文件预览' }}</span>
        <el-tag v-if="!html" type="warning" size="small" effect="plain">此文件无在线预览内容</el-tag>
      </div>
      <div class="preview-actions">
        <el-button :icon="Download" type="primary" :loading="downloading" @click="download">下载文件</el-button>
        <el-button :icon="Close" @click="close">关闭</el-button>
      </div>
    </header>
    <!-- 正文：四种状态互斥（加载中 / 失败 / 有内容 / 无可预览内容） -->
    <main class="preview-body">
      <div v-if="loading" class="preview-state">正在加载预览…</div>
      <div v-else-if="error" class="preview-state error">{{ error }}</div>
      <div v-else-if="html" class="preview-content" v-html="html"></div>
      <div v-else class="preview-state">该文件没有在线预览内容，请下载后查看。</div>
    </main>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Document, Download, Close } from '@element-plus/icons-vue'
import { aiArtifactPreviewApi, aiArtifactDownloadApi } from '@/api/ai'
import { downloadArtifact } from './execution'

/* 产物 ID 直接取路由参数（/ai/artifact/:id），转成字符串避免数字类型差异导致接口 400 */
const route = useRoute()
const id = String(route.params.id || '')
/* 页面状态：文件名、渲染好的 HTML、加载中、错误文案、下载按钮 loading */
const fileName = ref('')
const html = ref('')
const loading = ref(true)
const error = ref('')
const downloading = ref(false)

/* 进页面即拉预览：成功填文件名与 HTML，失败把后端 msg 显示在正文区，无论成败都要关掉 loading */
onMounted(async () => {
  try {
    const data = await aiArtifactPreviewApi(id)
    fileName.value = data?.fileName || '文件预览'
    html.value = data?.previewHtml || ''
  } catch (e) {
    error.value = e?.message || '预览加载失败'
  } finally {
    loading.value = false
  }
})

/* 下载：拿二进制流交给 downloadArtifact 统一落盘（文件名优先用响应头里的，其次用页面上的） */
async function download() {
  if (downloading.value) return
  downloading.value = true
  try { await downloadArtifact(await aiArtifactDownloadApi(id), fileName.value || '文件') }
  catch (e) { ElMessage.error(e?.message || '下载失败') }
  finally { downloading.value = false }
}

/* 关闭：本页由新窗口打开就关掉标签页，否则回退上一页，避免留下空白页 */
function close() {
  if (window.opener) window.close()
  else history.back()
}
</script>

<style scoped>
/* 整页纵向布局：顶栏固定、正文滚动 */
.preview-page { min-height: 100vh; display: flex; flex-direction: column; background: var(--oa-bg, #f4f6fa); }
.preview-header { display: flex; align-items: center; justify-content: space-between; gap: 16px; padding: 14px 22px; background: #fff; border-bottom: 1px solid var(--oa-border, #e3e8ef); }
.preview-title { display: flex; align-items: center; gap: 8px; font-size: 16px; font-weight: 600; color: #1f2d3d; }
.preview-actions { display: flex; gap: 8px; }
.preview-body { flex: 1; padding: 22px; overflow: auto; }
.preview-content, .preview-state { max-width: 980px; margin: 0 auto; padding: 28px 32px; background: #fff; border: 1px solid var(--oa-border, #e3e8ef); border-radius: 8px; min-height: 200px; }
.preview-state { color: #8c99ad; text-align: center; padding-top: 80px; }
.preview-state.error { color: var(--oa-danger, #e05b5b); }
.preview-content :deep(h2) { font-size: 22px; margin: 14px 0; color: #1d3a6b; }
.preview-content :deep(h3) { font-size: 17px; margin: 16px 0 8px; color: #2e7be0; }
.preview-content :deep(p) { margin: 8px 0; line-height: 1.8; color: #33425a; }
.preview-content :deep(.bullet) { padding-left: 10px; }
.preview-content :deep(table) { width: 100%; border-collapse: collapse; font-size: 14px; }
.preview-content :deep(th), .preview-content :deep(td) { border: 1px solid #dfe6f0; padding: 9px 12px; text-align: left; }
.preview-content :deep(th) { background: #eaf1fb; font-weight: 600; color: #1d3a6b; }
.preview-content :deep(.slide) { border-left: 3px solid #2e7be0; padding-left: 16px; margin: 18px 0; }
.preview-content :deep(.slide ul) { margin: 8px 0; padding-left: 22px; }
.preview-content :deep(.slide li) { line-height: 1.8; color: #33425a; }
</style>
