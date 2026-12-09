// 公文正文富文本的安全过滤：编辑器输出的 HTML 在预览/详情回显前必须过白名单，
// 只保留排版所需标签与内联样式，其余标签、属性、事件一律剥离。

const ALLOWED_TAGS = new Set(['P', 'DIV', 'BR', 'SPAN', 'STRONG', 'B', 'EM', 'I', 'U', 'S'])

// style 里只放行排版属性，防 style 注入（url/javascript）。
// margin 必须带 -top/-bottom 等子属性：段落操作写入的是 margin-top/margin-bottom
const ALLOWED_STYLE = /^(font-family|font-size|font-weight|font-style|color|line-height|text-indent|text-align|text-decoration|margin(-top|-right|-bottom|-left)?)\s*:/

export function sanitizeRichText(raw) {
  if (!raw) return ''
  let html = String(raw)
  html = html.replace(/<!--[\s\S]*?-->/g, '')
  html = html.replace(/<(script|style|iframe|object|embed|link|meta)[\s\S]*?<\/\1\s*>/gi, '')
  html = html.replace(/<\/?\s*(script|style|iframe|object|embed|link|meta)[^>]*>/gi, '')
  html = html.replace(/<\/?([a-zA-Z][a-zA-Z0-9]*)((?:\s+[^>]*)?)>/g, (match, tag, attrs) => {
    const lower = tag.toLowerCase()
    if (!ALLOWED_TAGS.has(tag.toUpperCase())) return ''
    if (match.startsWith('</')) return '</' + lower + '>'
    const styleMatch = attrs && attrs.match(/style\s*=\s*("([^"]*)"|'([^']*)')/i)
    if (!styleMatch) return '<' + lower + '>'
    const style = (styleMatch[2] || styleMatch[3] || '')
      .split(';')
      .filter(part => ALLOWED_STYLE.test(part.trim()))
      .join(';')
      .replace(/"/g, '')
    return style ? '<' + lower + ' style="' + style + '">' : '<' + lower + '>'
  })
  return html
}

/** 富文本是否没有实际内容（只有空标签/空白/全角空格视为空） */
export function isEmptyRichText(html) {
  if (!html) return true
  const text = String(html).replace(/<[^>]*>/g, '').replace(/&nbsp;?/gi, '')
  return text.replace(/[\s\u3000]/g, '').length === 0
}
