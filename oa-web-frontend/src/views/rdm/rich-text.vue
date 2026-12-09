<template>
  <div class="rt">
    <div class="rt-bar">
      <el-button-group>
        <el-button size="small" title="加粗（Ctrl+B）" @click="exec('bold')"><b>B</b></el-button>
        <el-button size="small" title="斜体（Ctrl+I）" @click="exec('italic')"><i>I</i></el-button>
        <el-button size="small" title="下划线（Ctrl+U）" @click="exec('underline')"><u>U</u></el-button>
      </el-button-group>
      <el-button size="small" title="无序列表" @click="exec('insertUnorderedList')">• 列表</el-button>
      <el-button size="small" title="有序列表" @click="exec('insertOrderedList')">1. 列表</el-button>
      <el-button size="small" title="小标题" @click="exec('formatBlock', 'h4')">标题</el-button>
      <el-button size="small" title="清除格式" @click="exec('removeFormat')">清格式</el-button>
      <el-button size="small" title="插入链接" @click="insertLink">链接</el-button>
      <span class="rt-count">{{ textLength }} 字</span>
    </div>
    <div ref="editorRef" class="rt-body" contenteditable="true" :placeholder="placeholder"
      @input="onInput" @blur="onInput" @paste="onPaste"></div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { ElMessageBox } from 'element-plus'

const props = defineProps({
  modelValue: { type: String, default: '' },
  placeholder: { type: String, default: '请输入内容' }
})
const emit = defineEmits(['update:modelValue'])

const editorRef = ref(null)

/**
 * 用 contenteditable + document.execCommand 做轻量富文本。
 * execCommand 已被标准标记为废弃，但各浏览器仍普遍支持，
 * 需求描述这种"加粗/列表"级别的排版够用，也免得再引一个编辑器依赖。
 * 粘贴一律按纯文本处理，避免从网页/Word 带进一堆脏样式。
 */
function exec (cmd, value) {
  document.execCommand(cmd, false, value || null)
  editorRef.value?.focus()
  sync()
}

function insertLink () {
  ElMessageBox.prompt('链接地址（需以 http:// 或 https:// 开头）', '插入链接', {
    inputPattern: /^https?:\/\/\S+$/, inputErrorMessage: '请输入正确的链接'
  }).then(({ value }) => {
    document.execCommand('createLink', false, value)
    sync()
  }).catch(() => {})
}

// 粘贴：只留纯文本，不让外部样式混进来
function onPaste (e) {
  e.preventDefault()
  const text = (e.clipboardData || window.clipboardData).getData('text/plain')
  document.execCommand('insertText', false, text)
  sync()
}

function onInput () {
  // 空内容时清掉浏览器留下的 <br>/<div>，避免保存一堆空标签
  sync()
}

function sync () {
  if (!editorRef.value) return
  let html = editorRef.value.innerHTML || ''
  if (html === '<br>' || html === '<div><br></div>') html = ''
  emit('update:modelValue', html)
}

const textLength = computed(() => (props.modelValue || '').replace(/<[^>]*>/g, '').trim().length)

// 外部赋值时同步进编辑器（自己输入引起的不回写，否则光标会跳到开头）
watch(() => props.modelValue, (v) => {
  if (editorRef.value && v !== editorRef.value.innerHTML) {
    editorRef.value.innerHTML = v || ''
  }
})

onMounted(() => {
  if (editorRef.value) editorRef.value.innerHTML = props.modelValue || ''
})
</script>

<style scoped>
.rt { border: 1px solid #dcdfe6; border-radius: 4px; overflow: hidden; }
.rt-bar { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; padding: 5px 6px; background: #fafafa; border-bottom: 1px solid #ebeef5; }
.rt-count { margin-left: auto; font-size: 12px; color: #909399; }
.rt-body { min-height: 90px; max-height: 260px; overflow-y: auto; padding: 8px 10px; font-size: 13px; line-height: 1.7; outline: none; background: #fff; }
.rt-body:empty::before { content: attr(placeholder); color: #c0c4cc; }
.rt-body :deep(h4) { margin: 6px 0; font-size: 14px; }
.rt-body :deep(ul), .rt-body :deep(ol) { margin: 4px 0; padding-left: 22px; }
.rt-body :deep(a) { color: #409eff; }
</style>
