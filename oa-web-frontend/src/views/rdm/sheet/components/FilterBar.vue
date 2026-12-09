<template>
  <div class="filter-bar">
    <div v-for="(f, i) in modelValue" :key="i" class="filter-item">
      <el-select v-model="f.field" size="small" style="width: 130px" @change="onFieldChange(f)">
        <el-option v-for="c in filterColumns" :key="c.key" :label="c.name" :value="c.key" />
      </el-select>
      <el-select v-model="f.operator" size="small" style="width: 96px">
        <el-option v-for="op in opsOf(f.field)" :key="op.value" :label="op.label" :value="op.value" />
      </el-select>
      <el-select v-if="isSelect(f.field)" v-model="f.value" size="small" style="width: 140px" clearable>
        <el-option v-for="o in optionsOf(f.field)" :key="o.value" :label="o.label" :value="o.value" />
      </el-select>
      <el-date-picker v-else-if="isDate(f.field)" v-model="f.value" type="date" size="small"
                      value-format="YYYY-MM-DD" style="width: 150px" />
      <el-input v-else v-model="f.value" size="small" style="width: 140px" placeholder="值" />
      <el-button size="small" text :icon="Delete" @click="remove(i)" />
    </div>

    <el-button size="small" :icon="Plus" @click="add">添加条件</el-button>
    <el-button v-if="modelValue.length" size="small" type="primary" @click="emit('search')">应用筛选</el-button>
    <el-button v-if="modelValue.length" size="small" @click="clear">清空</el-button>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { Plus, Delete } from '@element-plus/icons-vue'

const props = defineProps({
  columns: { type: Array, default: () => [] },
  modelValue: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue', 'search'])

/* 后端明确标记不能筛选的字段（如 AI 字段）不列出来，避免选了就报错 */
const filterColumns = computed(() => props.columns.filter(c => c.filterable !== false))

const colOf = key => props.columns.find(c => c.key === key)
const isSelect = key => colOf(key)?.type === 'SELECT'
const isDate = key => colOf(key)?.type === 'DATE'
const optionsOf = key => colOf(key)?.options || []

/** 运算符按字段类型收敛：不让用户在人员列上输入文本 */
function opsOf(key) {
  const t = colOf(key)?.type
  if (t === 'SELECT') return [{ value: 'eq', label: '等于' }, { value: 'ne', label: '不等于' }]
  if (t === 'DATE') return [{ value: 'gte', label: '晚于' }, { value: 'lte', label: '早于' }, { value: 'eq', label: '等于' }]
  if (['NUMBER', 'PROGRESS', 'ROLLUP', 'FORMULA'].includes(t)) {
    return [{ value: 'eq', label: '等于' }, { value: 'gte', label: '≥' }, { value: 'lte', label: '≤' }]
  }
  return [{ value: 'contains', label: '包含' }, { value: 'eq', label: '等于' }]
}

function add() {
  const first = filterColumns.value.find(c => c.type === 'SELECT') || filterColumns.value[0]
  if (!first) return
  emit('update:modelValue', [...props.modelValue, { field: first.key, operator: 'eq', value: '' }])
}
function remove(i) {
  const next = [...props.modelValue]
  next.splice(i, 1)
  emit('update:modelValue', next)
  emit('search')
}
function clear() {
  emit('update:modelValue', [])
  emit('search')
}
/** 切换字段时重置运算符与值，避免"文本等于"套在日期列上 */
function onFieldChange(f) {
  f.operator = opsOf(f.field)[0].value
  f.value = ''
}
</script>

<style scoped>
.filter-bar { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
.filter-item { display: flex; gap: 6px; align-items: center; }
</style>
