<template>
  <div class="sheet-grid">
    <el-table :data="displayRows" border stripe v-loading="loading" row-key="_uid"
              :row-class-name="rowClass" :span-method="spanMethod" height="100%">
      <!-- 多选：组头行不参与选择 -->
      <el-table-column width="46" fixed="left">
        <template #header>
          <el-checkbox :model-value="allChecked" :indeterminate="indeterminate" @change="toggleAll" />
        </template>
        <template #default="{ row }">
          <el-checkbox v-if="!row._isGroup" :model-value="selected.includes(row._id)"
                       @change="v => toggleRow(row._id, v)" />
        </template>
      </el-table-column>

      <!-- 列分组 → 多级表头；无分组的列平铺 -->
      <template v-for="g in colGroups" :key="g.name || '__flat__'">
        <el-table-column v-if="g.name" :label="g.name">
          <el-table-column v-for="c in g.columns" :key="c.key" :label="c.name"
                           :min-width="widthOf(c)" show-overflow-tooltip>
            <template #default="{ row }">
              <div v-if="row._isGroup" class="group-cell" @click="toggleGroup(row._groupKey)">
                <span class="group-label">{{ row._groupLabel }}</span>
                <span class="group-count">{{ row._groupCount }} 条记录</span>
              </div>
              <FieldCell v-else :column="c" :cell="row[c.key]" @change="onCellChange(row, $event)" />
            </template>
          </el-table-column>
        </el-table-column>
        <template v-else>
          <el-table-column v-for="c in g.columns" :key="c.key" :label="c.name"
                           :min-width="widthOf(c)" show-overflow-tooltip>
            <template #default="{ row }">
              <div v-if="row._isGroup" class="group-cell" @click="toggleGroup(row._groupKey)">
                <span class="group-label">{{ row._groupLabel }}</span>
                <span class="group-count">{{ row._groupCount }} 条记录</span>
              </div>
              <FieldCell v-else :column="c" :cell="row[c.key]" @change="onCellChange(row, $event)" />
            </template>
          </el-table-column>
        </template>
      </template>
    </el-table>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import FieldCell from './FieldCell.vue'

const props = defineProps({
  columns: { type: Array, default: () => [] },
  rows: { type: Array, default: () => [] },
  /** 分组模式：后端返回的 [{key,label,count,colorToken,rows}]，计数已是全量 */
  groups: { type: Array, default: () => [] },
  selected: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false }
})
const emit = defineEmits(['cell-change', 'update:selected'])

const collapsed = ref([])

/** 列分组 → 多级表头（注意：与 props.groups「记录分组」不是一回事） */
const colGroups = computed(() => {
  const list = []
  for (const c of props.columns) {
    const name = c.group || ''
    let g = list.find(x => (x.name || '') === name)
    if (!g) { g = { name, columns: [] }; list.push(g) }
    g.columns.push(c)
  }
  return list
})

/** 分组模式下插入组头行（扁平数组 + span-method 合并整行） */
const displayRows = computed(() => {
  if (!props.groups.length) return props.rows.map((r, i) => ({ ...r, _uid: r._id ?? 'r' + i }))
  const out = []
  props.groups.forEach((g, gi) => {
    out.push({ _uid: 'g' + gi, _isGroup: true, _groupKey: g.key, _groupLabel: g.label, _groupCount: g.count })
    if (collapsed.value.includes(g.key)) return
    g.rows.forEach((r, i) => out.push({ ...r, _uid: r._id ?? 'g' + gi + '-' + i }))
  })
  return out
})

const dataRows = computed(() => displayRows.value.filter(r => !r._isGroup))
const allChecked = computed(() => dataRows.value.length > 0 && props.selected.length >= dataRows.value.length)
const indeterminate = computed(() => props.selected.length > 0 && !allChecked.value)

function toggleGroup(key) {
  const i = collapsed.value.indexOf(key)
  if (i >= 0) collapsed.value.splice(i, 1)
  else collapsed.value.push(key)
}

function toggleRow(id, on) {
  const next = on ? [...props.selected, id] : props.selected.filter(x => x !== id)
  emit('update:selected', next)
}

function toggleAll(on) {
  emit('update:selected', on ? dataRows.value.map(r => r._id) : [])
}

/** 组头行：跳过复选框列，从第一个数据列开始跨满整行 */
function spanMethod({ row, columnIndex }) {
  if (!row._isGroup) return
  if (columnIndex === 1) return [1, props.columns.length]
  return [0, 0]
}

function widthOf(c) {
  if (c.type === 'PROGRESS') return 140
  if (c.type === 'DATE') return 120
  if (c.type === 'SELECT') return 110
  if (c.type === 'USER') return 110
  if (c.key === 'task_name') return 240
  return 130
}

function rowClass({ row }) {
  if (row._isGroup) return 'row-group'
  return row._color ? 'row-' + row._color : ''
}

function onCellChange(row, payload) {
  emit('cell-change', { id: row._id, ...payload })
}
</script>

<style scoped>
.sheet-grid { height: 100%; }
.group-cell { display: flex; align-items: center; gap: 8px; cursor: pointer; user-select: none; }
.group-label { font-weight: 600; font-size: 13px; }
.group-count { font-size: 12px; color: var(--el-text-color-secondary); }
:deep(.row-group) { background: var(--el-fill-color-light); }
:deep(.row-group:hover) { background: var(--el-fill-color) !important; }
:deep(.row-danger)  { --el-table-tr-bg-color: var(--el-color-danger-light-9); }
:deep(.row-warning) { --el-table-tr-bg-color: var(--el-color-warning-light-9); }
:deep(.row-success) { --el-table-tr-bg-color: var(--el-color-success-light-9); }
</style>
