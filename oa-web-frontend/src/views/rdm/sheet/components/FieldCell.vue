<template>
  <div class="field-cell" :class="{ editable: column.editable }" @dblclick="beginEdit">
    <!-- 编辑态 -->
    <template v-if="editing">
      <el-select v-if="column.options && column.options.length" v-model="draft" size="small"
                 style="width:100%" @change="commit" @blur="editing = false" @keyup.enter="commit">
        <el-option v-for="o in column.options" :key="o.value" :label="o.label" :value="o.value" />
      </el-select>
      <el-date-picker v-else-if="column.type === 'DATE'" v-model="draft" type="date" size="small"
                      value-format="YYYY-MM-DD" style="width:100%" @change="commit" />
      <el-input v-else v-model="draft" size="small" @blur="commit" @keyup.enter="commit" />
    </template>

    <!-- 只读态：全部渲染后端给的展示结构 -->
    <template v-else>
      <span v-if="isTagColumn" class="s-tag" :class="'s-tag-' + (cell.colorToken || 'default')">
        {{ cell.label || '—' }}
      </span>
      <span v-else-if="column.type === 'USER'">{{ cell.name || '—' }}</span>
      <span v-else-if="column.type === 'PROGRESS'" class="cell-progress">
        <el-progress :percentage="Number(cell.value || 0)" :stroke-width="8" :show-text="false" />
        <i>{{ cell.label }}</i>
      </span>
      <span v-else-if="isNumericColumn">{{ fmtNumber(cell.value) }}</span>
      <span v-else>{{ cell.value == null || cell.value === '' ? '—' : cell.value }}</span>
    </template>
  </div>
</template>

<script setup>
import { ref, computed } from 'vue'

const props = defineProps({
  column: { type: Object, required: true },
  cell: { type: [Object, String, Number], default: () => ({}) }
})
const emit = defineEmits(['change'])

const editing = ref(false)
const draft = ref('')

const cell = computed(() => (props.cell && typeof props.cell === 'object' ? props.cell : { value: props.cell }))

/* AI 字段按后端给的结果类型渲染：单选走标签+颜色，数字走数值格式 */
const isTagColumn = computed(() => props.column.type === 'SELECT'
  || (props.column.type === 'AI' && props.column.resultType === 'SELECT'))
const isNumericColumn = computed(() => props.column.type === 'NUMBER'
  || (props.column.type === 'AI' && props.column.resultType === 'NUMBER'))

function beginEdit() {
  if (!props.column.editable) return
  draft.value = cell.value.value == null ? '' : String(cell.value.value)
  editing.value = true
}

function commit() {
  if (!editing.value) return
  editing.value = false
  const next = draft.value
  const prev = cell.value.value == null ? '' : String(cell.value.value)
  if (next === prev) return
  emit('change', { key: props.column.key, value: next, type: props.column.type })
}

function fmtNumber(v) {
  if (v == null) return '—'
  const n = Number(v)
  return Number.isFinite(n) ? String(Math.round(n * 10) / 10) : '—'
}
</script>

<style scoped>
.field-cell { min-height: 22px; display: flex; align-items: center; }
.field-cell.editable { cursor: text; }
.s-tag {
  display: inline-block; padding: 1px 8px; font-size: 12px; line-height: 18px;
  border-radius: 4px; border: 1px solid transparent;
}
.s-tag-primary { color: var(--el-color-primary); background: var(--el-color-primary-light-9); border-color: var(--el-color-primary-light-7); }
.s-tag-success { color: var(--el-color-success); background: var(--el-color-success-light-9); border-color: var(--el-color-success-light-7); }
.s-tag-warning { color: var(--el-color-warning); background: var(--el-color-warning-light-9); border-color: var(--el-color-warning-light-7); }
.s-tag-danger  { color: var(--el-color-danger);  background: var(--el-color-danger-light-9);  border-color: var(--el-color-danger-light-7); }
.s-tag-info    { color: var(--el-color-info);    background: var(--el-color-info-light-9);    border-color: var(--el-color-info-light-7); }
.s-tag-default { color: var(--el-text-color-regular); background: var(--el-fill-color-light); border-color: var(--el-border-color-light); }
.cell-progress { display: flex; align-items: center; gap: 6px; width: 100%; }
.cell-progress .el-progress { flex: 1; }
.cell-progress i { font-style: normal; font-size: 12px; color: var(--el-text-color-secondary); }
</style>
