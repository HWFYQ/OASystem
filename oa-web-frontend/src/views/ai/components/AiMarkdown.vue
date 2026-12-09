<!--
  Markdown 渲染组件：把 AI 返回的 markdown 文本转成 HTML 展示。
  用途：办公问答、智能体结论、Agent 早安报等所有需要富文本的地方共用。
  安全：markdown-it 关闭 html 选项（原始 HTML 一律转义），并在渲染前剔除模型编造的 sandbox:/mnt/data 假下载链接。
-->
<template>
  <!-- 渲染结果通过 v-html 注入，样式由下方 :deep 统一约束 -->
  <div class="ai-md" v-html="html" />
</template>

<script setup>
import { computed } from 'vue'
import MarkdownIt from 'markdown-it'

/* 唯一入参：markdown 原文，默认空串避免父组件未传时报错 */
const props = defineProps({
  content: { type: String, default: '' }
})

/* html:false：正文里的原始 HTML 一律按纯文本转义，杜绝脚本注入（XSS）；
   linkify 自动把网址变成链接；breaks 把单个换行渲染成换行，贴近聊天习惯 */
const md = new MarkdownIt({ html: false, linkify: true, breaks: true })

// 外链统一新窗口打开并断开引用，避免聊天页被跳转劫持
const defaultLinkOpen = md.renderer.rules.link_open
  || ((tokens, idx, options, env, self) => self.renderToken(tokens, idx, options))
md.renderer.rules.link_open = (tokens, idx, options, env, self) => {
  tokens[idx].attrSet('target', '_blank')
  tokens[idx].attrSet('rel', 'noopener noreferrer')
  return defaultLinkOpen(tokens, idx, options, env, self)
}

// 模型偶尔编造 sandbox:/mnt/data 假下载链接（从训练数据学来的 ChatGPT 格式）。
// 真实产物由产物卡片渲染，这里在渲染前剔除这些链接，只保留显示文字。
function stripFakeLinks(text) {
  return (text || '')
    .replace(/!?\[([^\]]{1,200})\]\(\s*sandbox:[^)]*\)/g, '$1（请在下方产物列表中下载）')
    .replace(/sandbox:\/[^\s)）】\]]+/g, '')
    .replace(/(?:file:)?\/mnt\/data\/[^\s)）】\]]+/g, '')
}
const html = computed(() => md.render(stripFakeLinks(props.content)))
</script>

<style scoped>
.ai-md { font-size: 13px; line-height: 1.75; color: var(--ai-text); overflow-wrap: anywhere; }
.ai-md :deep(p) { margin: 0 0 8px; }
.ai-md :deep(p:last-child) { margin-bottom: 0; }
.ai-md :deep(ul),
.ai-md :deep(ol) { margin: 4px 0 8px; padding-left: 20px; }
.ai-md :deep(li) { margin: 3px 0; }
.ai-md :deep(strong) { font-weight: 650; }
.ai-md :deep(a) { color: var(--ai-primary); text-decoration: none; }
.ai-md :deep(a:hover) { text-decoration: underline; }
.ai-md :deep(code) { padding: 1px 5px; border-radius: 4px; background: var(--ai-panel-muted); border: 1px solid var(--ai-border); font-size: 12px; }
.ai-md :deep(pre) { margin: 6px 0 10px; padding: 10px 12px; border-radius: 6px; background: var(--ai-panel-muted); border: 1px solid var(--ai-border); overflow-x: auto; }
.ai-md :deep(pre code) { padding: 0; border: 0; background: transparent; font-size: 12px; }
.ai-md :deep(blockquote) { margin: 6px 0; padding: 4px 12px; border-left: 3px solid var(--ai-primary); color: var(--ai-muted); background: var(--ai-panel-muted); }
.ai-md :deep(blockquote p) { margin: 0; }
.ai-md :deep(h1), .ai-md :deep(h2), .ai-md :deep(h3), .ai-md :deep(h4) { margin: 10px 0 6px; font-size: 13.5px; font-weight: 650; }
.ai-md :deep(hr) { margin: 10px 0; border: 0; border-top: 1px solid var(--ai-border); }
.ai-md :deep(table) { margin: 6px 0 10px; border-collapse: collapse; font-size: 12px; }
.ai-md :deep(th), .ai-md :deep(td) { padding: 5px 10px; border: 1px solid var(--ai-border); text-align: left; }
.ai-md :deep(th) { background: var(--ai-panel-muted); font-weight: 600; }
</style>
