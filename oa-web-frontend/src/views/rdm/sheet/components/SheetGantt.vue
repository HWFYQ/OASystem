<template>
  <div class="sheet-gantt" v-loading="loading">
    <div v-if="!bars.length" class="gantt-empty">
      <el-empty description="没有带计划日期的记录" />
    </div>

    <div v-else class="gantt-wrap">
      <!-- 时间轴表头 -->
      <div class="gantt-head">
        <div class="g-left">任务</div>
        <div class="g-timeline">
          <div class="g-months">
            <span v-for="m in months" :key="m.key" class="g-month" :style="{ width: m.width + '%' }">
              {{ m.label }}
            </span>
          </div>
          <div class="g-days" v-if="showDays">
            <span v-for="d in days" :key="d.key" class="g-day" :style="{ width: d.width + '%' }">
              {{ d.label }}
            </span>
          </div>
        </div>
      </div>

      <!-- 任务条 -->
      <div class="gantt-body">
        <div v-for="b in bars" :key="b.id" class="gantt-row" :class="{ 'row-root': b.depth === 0 }">
          <div class="g-left" :style="{ paddingLeft: (8 + b.depth * 14) + 'px' }" :title="b.label">
            <span v-if="b.depth" class="g-indent">└</span>
            <span class="g-name">{{ b.label }}</span>
            <span v-if="b.pct != null" class="g-pct">{{ b.pct }}%</span>
          </div>
          <div class="g-track">
            <div class="g-bar" :class="{ 'bar-danger': b.danger }"
                 :style="{ left: b.left + '%', width: b.width + '%' }" :title="b.tip">
              <div class="g-bar-fill" :style="{ width: (b.pct || 0) + '%' }" />
            </div>
          </div>
        </div>
      </div>

      <div v-if="noDateCount" class="gantt-note">
        另有 {{ noDateCount }} 条记录没有计划开始/完成日期，未在甘特中显示
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  columns: { type: Array, default: () => [] },
  rows: { type: Array, default: () => [] },
  config: { type: Object, default: () => ({}) },
  loading: { type: Boolean, default: false }
})

const DAY = 86400000

const g = computed(() => props.config.gantt || {})
const labelKey = computed(() => g.value.label || 'task_name')
const startKey = computed(() => g.value.start || 'plan_start')
const endKey = computed(() => g.value.end || 'plan_end')
const progressKey = computed(() => g.value.progress || 'progress')
const parentKey = computed(() => g.value.parent || 'parent_id')

const textOf = (row, key) => {
  const c = row[key]
  return c ? (c.value ?? c.name ?? '') : ''
}
const numOf = (row, key) => {
  const c = row[key]
  return c && c.value != null ? Number(c.value) : null
}
const parseDate = (v) => {
  if (!v) return null
  const p = String(v).slice(0, 10).split('-')
  if (p.length !== 3) return null
  const d = new Date(Number(p[0]), Number(p[1]) - 1, Number(p[2]))
  return isNaN(d.getTime()) ? null : d
}

/** 原始条：只做日期解析与取值，不做任何业务判断（逾期由后端 _color 决定） */
const rawBars = computed(() => props.rows.map(r => {
  const s = parseDate(textOf(r, startKey.value))
  const e = parseDate(textOf(r, endKey.value))
  return {
    id: r._id,
    label: textOf(r, labelKey.value) || '—',
    start: s,
    end: e,
    pct: numOf(r, progressKey.value),
    parent: numOf(r, parentKey.value),
    danger: r._color === 'danger',
    hasDate: !!(s && e)
  }
}))

const bars = computed(() => {
  const list = rawBars.value.filter(b => b.hasDate)
  const range = spanOf(list)
  if (!range) return []
  const parentMap = new Map(rawBars.value.map(b => [b.id, b.parent]))
  const depthOf = (id) => {
    let d = 0
    let cur = parentMap.get(id)
    while (cur != null && d < 5) { d++; cur = parentMap.get(cur) }
    return d
  }
  return list
    .map(b => {
      const left = ((b.start - range.min) / DAY) / range.days * 100
      const width = Math.max(1.2, ((b.end - b.start) / DAY + 1) / range.days * 100)
      return {
        ...b,
        depth: depthOf(b.id),
        left: Math.max(0, Math.min(100, left)),
        width: Math.min(100 - Math.max(0, left), width),
        tip: `${b.label}｜${fmt(b.start)} ~ ${fmt(b.end)}`
      }
    })
    .sort((a, b) => a.start - b.start)
})

const noDateCount = computed(() => rawBars.value.filter(b => !b.hasDate).length)

const range = computed(() => spanOf(rawBars.value.filter(b => b.hasDate)))
const showDays = computed(() => !!range.value && range.value.days <= 92)

const months = computed(() => {
  const r = range.value
  if (!r) return []
  const out = []
  const cur = new Date(r.min.getFullYear(), r.min.getMonth(), 1)
  while (cur <= r.max) {
    const next = new Date(cur.getFullYear(), cur.getMonth() + 1, 1)
    const from = cur < r.min ? r.min : cur
    const to = next > r.maxPlus ? r.maxPlus : next
    const cover = (to - from) / DAY
    if (cover > 0) {
      out.push({
        key: cur.getFullYear() + '-' + (cur.getMonth() + 1),
        label: cur.getFullYear() + '年' + (cur.getMonth() + 1) + '月',
        width: cover / r.days * 100
      })
    }
    cur.setMonth(cur.getMonth() + 1)
  }
  return out
})

const days = computed(() => {
  const r = range.value
  if (!r || !showDays.value) return []
  const out = []
  for (let d = new Date(r.min); d <= r.max; d = new Date(d.getTime() + DAY)) {
    out.push({ key: d.getTime(), label: d.getDate(), width: 100 / r.days })
  }
  return out
})

function spanOf(list) {
  if (!list.length) return null
  let min = null, max = null
  for (const b of list) {
    if (!min || b.start < min) min = b.start
    if (!max || b.end > max) max = b.end
  }
  const days = Math.max(1, Math.round((max - min) / DAY) + 1)
  return { min, max, days, maxPlus: new Date(max.getTime() + DAY) }
}

function fmt(d) {
  if (!d) return ''
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${d.getFullYear()}-${m}-${day}`
}
</script>

<style scoped>
.sheet-gantt { height: 100%; overflow: auto; }
.gantt-wrap { min-width: 720px; }
.gantt-head {
  display: flex; position: sticky; top: 0; z-index: 2;
  background: var(--el-bg-color); border-bottom: 1px solid var(--el-border-color-light);
}
.g-left {
  flex: 0 0 240px; padding: 6px 8px; font-size: 12px; color: var(--el-text-color-secondary);
  border-right: 1px solid var(--el-border-color-light); overflow: hidden;
  text-overflow: ellipsis; white-space: nowrap;
}
.g-timeline { flex: 1; min-width: 0; }
.g-months, .g-days { display: flex; height: 22px; align-items: center; }
.g-month, .g-day {
  flex: none; font-size: 12px; text-align: center; overflow: hidden; white-space: nowrap;
  border-left: 1px solid var(--el-border-color-lighter);
}
.g-month { color: var(--el-text-color-regular); }
.g-day { font-size: 11px; color: var(--el-text-color-secondary); }
.gantt-body { padding-top: 4px; }
.gantt-row { display: flex; height: 28px; align-items: center; }
.gantt-row:hover { background: var(--el-fill-color-light); }
.gantt-row .g-left { display: flex; align-items: center; gap: 4px; font-size: 13px; color: var(--el-text-color-primary); }
.gantt-row.row-root .g-name { font-weight: 600; }
.g-indent { color: var(--el-text-color-placeholder); }
.g-pct { margin-left: auto; font-size: 12px; color: var(--el-text-color-secondary); }
.g-track { flex: 1; min-width: 0; position: relative; height: 100%; }
.g-bar {
  position: absolute; top: 6px; height: 16px; border-radius: 4px; overflow: hidden;
  background: var(--el-color-primary-light-8); border: 1px solid var(--el-color-primary-light-5);
}
.g-bar.bar-danger { background: var(--el-color-danger-light-8); border-color: var(--el-color-danger-light-5); }
.g-bar-fill { height: 100%; background: var(--el-color-primary); }
.g-bar.bar-danger .g-bar-fill { background: var(--el-color-danger); }
.gantt-note { padding: 8px 4px; font-size: 12px; color: var(--el-text-color-secondary); }
.gantt-empty { padding-top: 40px; }
</style>
