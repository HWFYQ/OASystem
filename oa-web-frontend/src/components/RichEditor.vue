<template>
  <div class="rte">
    <div class="rte-bar">
      <el-select v-model="fontFamily" size="small" class="rte-font" placeholder="字体" clearable @change="setFontFamily">
        <el-option v-for="f in FONTS" :key="f.value" :label="f.name" :value="f.value" />
      </el-select>
      <el-select v-model="fontSize" size="small" class="rte-size" placeholder="字号" clearable @change="setFontSize">
        <el-option v-for="s in SIZES" :key="s.px" :label="s.name" :value="s.px" />
      </el-select>
      <el-color-picker v-model="color" size="small" :predefine="COLORS" @change="setColor" />
      <span class="rte-sep"></span>
      <button class="rte-btn" :class="{ on: activeMarks.bold }" title="加粗" @mousedown.prevent @click="exec('bold')"><b>B</b></button>
      <button class="rte-btn" :class="{ on: activeMarks.italic }" title="斜体" @mousedown.prevent @click="exec('italic')"><i>I</i></button>
      <button class="rte-btn" :class="{ on: activeMarks.underline }" title="下划线" @mousedown.prevent @click="exec('underline')"><u>U</u></button>
      <span class="rte-sep"></span>
      <button class="rte-btn" :class="{ on: alignOn('left') }" title="左对齐" @mousedown.prevent @click="exec('justifyLeft')">⇤</button>
      <button class="rte-btn" :class="{ on: alignOn('center') }" title="居中" @mousedown.prevent @click="exec('justifyCenter')">☰</button>
      <button class="rte-btn" :class="{ on: alignOn('right') }" title="右对齐" @mousedown.prevent @click="exec('justifyRight')">⇥</button>
      <span class="rte-sep"></span>
      <el-select v-model="lineHeight" size="small" class="rte-lh" placeholder="行距" clearable @change="setLineHeight">
        <el-option v-for="lh in LINE_HEIGHTS" :key="lh" :label="lh + ' 倍行距'" :value="lh" />
      </el-select>
      <el-select v-model="paraSpace" size="small" class="rte-ps" placeholder="段距" clearable @change="setParaSpace">
        <el-option label="无段距" value="0em" />
        <el-option label="紧凑 (0.25em)" value="0.25em" />
        <el-option label="标准 (0.5em)" value="0.5em" />
        <el-option label="宽松 (1em)" value="1em" />
      </el-select>
      <span class="rte-sep"></span>
      <button class="rte-btn rte-wide" :class="{ on: indentOn }" title="首行缩进" @mousedown.prevent @click="toggleIndent">缩进</button>
      <button class="rte-btn rte-wide" :class="{ on: painterOn }" title="格式刷：吸取当前段落格式，点击目标段落应用" @mousedown.prevent @click="pickPainter">格式刷</button>
      <button class="rte-btn rte-wide" title="清除所选文字与段落格式" @mousedown.prevent @click="clearFormat">清除格式</button>
      <span class="rte-sep"></span>
      <button class="rte-btn" title="撤销" @mousedown.prevent @click="exec('undo')">↶</button>
      <button class="rte-btn" title="恢复" @mousedown.prevent @click="exec('redo')">↷</button>
    </div>
    <div
      ref="areaRef"
      class="rte-area"
      :style="{ minHeight: height + 'px' }"
      contenteditable="true"
      :data-placeholder="placeholder"
      @input="emitHtml"
      @paste="onPaste"
      @keyup="syncState"
      @mouseup="syncState"
      @click="onAreaClick"
    ></div>
  </div>
</template>

<script setup>
// 自制轻量富文本编辑器（contenteditable + execCommand）。
// 不用 wangeditor 的原因：Slate 受控 DOM 会打回手动段落样式，首行缩进/格式刷无法外挂实现。
// 本组件 DOM 即数据源，段落级手改样式可靠；粘贴内容过白名单过滤。
import { ref, reactive, watch, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { sanitizeRichText } from '@/utils/richText'

const props = defineProps({
  modelValue: { type: String, default: '' },
  placeholder: { type: String, default: '请输入内容…' },
  height: { type: Number, default: 280 }
})
const emit = defineEmits(['update:modelValue'])

// 公文字号（号数 + px），字体含中英文常用款
const FONTS = [
  { name: '仿宋_GB2312', value: '仿宋_GB2312' },
  { name: '仿宋', value: '仿宋' },
  { name: '宋体', value: '宋体' },
  { name: '黑体', value: '黑体' },
  { name: '楷体', value: '楷体' },
  { name: '微软雅黑', value: '微软雅黑' },
  { name: '隶书', value: '隶书' },
  { name: '幼圆', value: '幼圆' },
  { name: 'Arial', value: 'Arial' },
  { name: 'Times New Roman', value: 'Times New Roman' },
  { name: 'Courier New', value: 'Courier New' }
]
const SIZES = [
  { name: '初号 (42px)', px: 42 }, { name: '小初 (36px)', px: 36 },
  { name: '一号 (26px)', px: 26 }, { name: '小一 (24px)', px: 24 },
  { name: '二号 (22px)', px: 22 }, { name: '小二 (18px)', px: 18 },
  { name: '三号 (16px)', px: 16 }, { name: '小三 (15px)', px: 15 },
  { name: '四号 (14px)', px: 14 }, { name: '小四 (12px)', px: 12 },
  { name: '五号 (10.5px)', px: 10.5 }, { name: '小五 (9px)', px: 9 }
]
const COLORS = ['#000000', '#595959', '#ff4d4f', '#fa8c16', '#fadb14', '#52c41a', '#1890ff', '#722ed1']

const areaRef = ref(null)
const fontFamily = ref('')
const fontSize = ref('')
const color = ref('')
const indentOn = ref(false)
const lineHeight = ref('')
const paraSpace = ref('')
const painterOn = ref(false)
const painterFormat = ref(null)
const activeMarks = reactive({ bold: false, italic: false, underline: false })
const activeAlign = ref('')
let savedRange = null
let composing = false

// ---------- 选区保存/恢复：下拉与色板会夺走焦点，应用前先还原 ----------
function saveSelection() {
  const sel = window.getSelection()
  if (sel.rangeCount && areaRef.value && areaRef.value.contains(sel.anchorNode)) {
    savedRange = sel.getRangeAt(0).cloneRange()
  }
}
function restoreSelection() {
  areaRef.value?.focus()
  const sel = window.getSelection()
  if (savedRange) {
    sel.removeAllRanges()
    sel.addRange(savedRange)
  }
}
function currentBlock() {
  const sel = window.getSelection()
  const anchor = (sel && sel.rangeCount && sel.anchorNode) || (savedRange && savedRange.startContainer)
  if (!anchor || !areaRef.value || !areaRef.value.contains(anchor)) return null
  let node = anchor
  while (node && node !== areaRef.value) {
    if (node.nodeType === 1 && /^(P|DIV|H[1-6]|LI)$/.test(node.tagName)) return node
    node = node.parentNode
  }
  return null
}
// 顶层裸文本（未形成段落元素）时先包一层 div，段落样式才有地方放，
// 否则缩进/对齐加在容器上会随 innerHTML 一起丢失
function ensureBlock() {
  const area = areaRef.value
  if (!area) return null
  const block = currentBlock()
  if (block) return block
  const inner = area.innerHTML.trim()
  if (!inner) return null
  area.innerHTML = '<div>' + inner + '</div>'
  const el = area.firstElementChild
  const sel = window.getSelection()
  const range = document.createRange()
  range.selectNodeContents(el)
  range.collapse(false)
  sel.removeAllRanges()
  sel.addRange(range)
  savedRange = range.cloneRange()
  return el
}

// ---------- 内联格式：优先用浏览器原生命令（选区管理最可靠），产出 span style ----------
function requireSelection() {
  restoreSelection()
  const sel = window.getSelection()
  if (!sel.rangeCount || sel.isCollapsed) {
    ElMessage.warning('请先选中要设置的文字')
    return false
  }
  return true
}
function setFontFamily(value) {
  if (!value) return
  if (!requireSelection()) return
  document.execCommand('fontName', false, value)
  normalizeFontTags()
  emitHtml()
}
function setFontSize(value) {
  if (!value) return
  if (!requireSelection()) return
  // fontSize 命令只有 1-7 档：先用最大档 7，再把 font[size=7] 换算成目标 px
  document.execCommand('fontSize', false, '7')
  normalizeFontTags(value)
  emitHtml()
}
function setColor(value) {
  if (!value) return
  if (!requireSelection()) return
  document.execCommand('foreColor', false, value)
  normalizeFontTags()
  emitHtml()
}
/**
 * styleWithCSS 状态不保证生效：fontName/foreColor 可能产出 <font face/color> 老标签，
 * 其属性会被存储白名单剥掉（表现为编辑器变了、预览不变）。
 * 这里统一把 font 标签转成 span style，保证所见即所得。
 */
function normalizeFontTags(px) {
  areaRef.value?.querySelectorAll('font').forEach(font => {
    const span = document.createElement('span')
    const face = font.getAttribute('face')
    const size = font.getAttribute('size')
    const colorAttr = font.getAttribute('color')
    if (face) span.style.fontFamily = face
    if (size === '7' && px) span.style.fontSize = px + 'px'
    if (colorAttr) span.style.color = colorAttr
    while (font.firstChild) span.appendChild(font.firstChild)
    font.replaceWith(span)
  })
}

// ---------- 命令类：加粗/斜体/下划线/对齐/撤销 ----------
function exec(command) {
  restoreSelection()
  document.execCommand(command, false, null)
  emitHtml()
  syncState()
}
function alignOn(direction) {
  return activeAlign.value === direction
}

// ---------- 段落级：首行缩进（选中多段时全部统一切换） ----------
function toggleIndent() {
  const blocks = targetBlocks()
  if (!blocks.length) return
  const on = blocks[0].style.textIndent === '2em'
  blocks.forEach(block => { block.style.textIndent = on ? '' : '2em' })
  indentOn.value = !on
  emitHtml()
}

// ---------- 段落级：行距与段前/段后间距（Word 式：选中多段时全部应用） ----------
const LINE_HEIGHTS = [1, 1.15, 1.5, 1.75, 2, 2.5, 3]
/** 选区覆盖的所有段落（跨段选择时每一段都算），无选区时回落到光标所在段落 */
function targetBlocks() {
  restoreSelection()
  const area = areaRef.value
  const sel = window.getSelection()
  if (!area) return []
  let blocks = []
  if (sel.rangeCount) {
    const range = sel.getRangeAt(0)
    blocks = Array.from(area.querySelectorAll('p,div,h1,h2,h3,h4,h5,h6,li'))
      .filter(el => el.textContent.trim() && range.intersectsNode(el))
  }
  if (!blocks.length) {
    const one = ensureBlock()
    if (one) blocks = [one]
  }
  if (!blocks.length) ElMessage.warning('请先输入正文内容')
  return blocks
}
function setLineHeight(value) {
  if (!value) return
  const blocks = targetBlocks()
  if (!blocks.length) return
  blocks.forEach(block => { block.style.lineHeight = String(value) })
  syncParaControls(blocks[0])
  emitHtml()
}
function setParaSpace(value) {
  if (!value) return
  const blocks = targetBlocks()
  if (!blocks.length) return
  blocks.forEach(block => {
    block.style.marginTop = value
    block.style.marginBottom = value
  })
  syncParaControls(blocks[0])
  emitHtml()
}
function syncParaControls(block) {
  lineHeight.value = block && block.style.lineHeight ? String(parseFloat(block.style.lineHeight)) : ''
  paraSpace.value = block && block.style.marginBottom ? block.style.marginBottom : ''
}

// ---------- 格式刷（段落级）：吸取字体/字号/颜色/缩进/对齐，点击目标段落应用 ----------
function pickPainter() {
  if (painterOn.value) {
    painterOn.value = false
    painterFormat.value = null
    return
  }
  restoreSelection()
  const block = ensureBlock()
  if (!block) {
    ElMessage.warning('请先把光标放在要复制格式的段落上')
    return
  }
  const fmt = {}
  for (const key of ['fontFamily', 'fontSize', 'color', 'fontWeight', 'fontStyle', 'textDecoration',
    'textIndent', 'textAlign', 'lineHeight', 'marginTop', 'marginBottom']) {
    if (block.style[key]) fmt[key] = block.style[key]
  }
  if (!Object.keys(fmt).length) {
    ElMessage.warning('该段落没有可复制的格式')
    return
  }
  painterFormat.value = fmt
  painterOn.value = true
  ElMessage.success('格式已吸取，点击目标段落应用')
}
function onAreaClick() {
  if (!painterOn.value || !painterFormat.value) return
  const block = currentBlock()
  if (!block) return
  block.removeAttribute('style')
  for (const [key, value] of Object.entries(painterFormat.value)) block.style[key] = value
  painterOn.value = false
  painterFormat.value = null
  emitHtml()
}

// ---------- 清除格式 ----------
function clearFormat() {
  restoreSelection()
  const sel = window.getSelection()
  if (sel.rangeCount && !sel.isCollapsed) document.execCommand('removeFormat', false, null)
  areaRef.value?.querySelectorAll('p,div,h1,h2,h3,h4,h5,h6,li').forEach(el => el.removeAttribute('style'))
  fontFamily.value = ''
  fontSize.value = ''
  color.value = ''
  indentOn.value = false
  emitHtml()
}

// ---------- 粘贴过滤：HTML 过白名单后插入，纯文本直接插 ----------
function onPaste(event) {
  const html = event.clipboardData?.getData('text/html')
  event.preventDefault()
  if (html) {
    document.execCommand('insertHTML', false, sanitizeRichText(html))
  } else {
    const text = event.clipboardData?.getData('text/plain') || ''
    document.execCommand('insertText', false, text)
  }
  emitHtml()
}

// ---------- 状态同步 ----------
function emitHtml() {
  if (!areaRef.value) return
  emit('update:modelValue', areaRef.value.innerHTML)
}
function syncState() {
  saveSelection()
  try {
    activeMarks.bold = document.queryCommandState('bold')
    activeMarks.italic = document.queryCommandState('italic')
    activeMarks.underline = document.queryCommandState('underline')
    activeAlign.value = ['left', 'center', 'right'].find(d => document.queryCommandState('justify' + d[0].toUpperCase() + d.slice(1))) || ''
  } catch { /* queryCommandState 个别浏览器抛错，忽略 */ }
  const block = currentBlock()
  indentOn.value = !!block && block.style.textIndent === '2em'
  syncParaControls(block)
}
function onCompositionStart() { composing = true }
function onCompositionEnd() { composing = false; emitHtml() }

// 外部值变化（恢复草稿等）：与当前 DOM 不一致时整体重绘
watch(() => props.modelValue, value => {
  if (!areaRef.value) return
  if ((areaRef.value.innerHTML || '') !== (value || '')) areaRef.value.innerHTML = value || ''
})

onMounted(() => {
  areaRef.value.innerHTML = props.modelValue || ''
  // 各行独立保护：任何 execCommand 异常都不能影响 selectionchange 监听挂载，
  // 否则选区永远保存不了，所有「选中后设置」都会失灵
  try { document.execCommand('styleWithCSS', false, true) } catch (e) { /* 忽略 */ }
  try { document.execCommand('defaultParagraphSeparator', false, 'p') } catch (e) { /* 忽略 */ }
  document.addEventListener('selectionchange', saveSelection)
})
onBeforeUnmount(() => {
  document.removeEventListener('selectionchange', saveSelection)
})

defineExpose({ focus: () => areaRef.value?.focus() })
</script>

<style scoped>
.rte {
  border: 1px solid var(--oa-border);
  border-radius: 4px;
  background: var(--oa-surface);
}
.rte-bar {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 6px 8px;
  border-bottom: 1px solid var(--oa-border);
  background: var(--oa-surface);
  flex-wrap: wrap;
}
.rte-font { width: 128px; }
.rte-size { width: 118px; }
.rte-lh { width: 108px; }
.rte-ps { width: 128px; }
.rte-sep { width: 1px; height: 18px; background: var(--oa-border); margin: 0 4px; }
.rte-btn {
  min-width: 30px;
  height: 26px;
  padding: 0 6px;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--oa-text);
  font-size: 13px;
  cursor: pointer;
  line-height: 1;
}
.rte-btn:hover { background: var(--oa-hover); }
.rte-btn.on { background: var(--oa-primary); color: #fff; }
.rte-area {
  padding: 10px 14px;
  outline: none;
  color: var(--oa-text);
  line-height: 1.6;
  overflow-y: auto;
  word-break: break-word;
}
.rte-area:empty::before {
  content: attr(data-placeholder);
  color: var(--oa-muted);
  pointer-events: none;
}
.rte-area p, .rte-area div { margin: 0 0 .4em; }
.rte-area :deep(span) { /* 内联格式由 style 承载，无需额外处理 */ }
</style>
