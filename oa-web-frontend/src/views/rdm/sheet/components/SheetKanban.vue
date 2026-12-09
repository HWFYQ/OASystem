<template>
  <div ref="boardRef" class="sheet-kanban" v-loading="loading">
    <div v-if="!groups.length" class="kanban-empty">
      <el-empty description="没有可分组的数据（请检查该视图的分组字段配置）" />
    </div>

    <div v-else class="kanban-cols">
      <section v-for="g in groups" :key="g.key" class="kanban-col">
        <header class="col-head">
          <span class="col-dot" :class="'dot-' + (g.colorToken || 'default')" />
          <span class="col-name">{{ g.label }}</span>
          <span class="col-count">{{ g.count }}</span>
        </header>

        <div class="col-body" :data-col-body="canSwitch ? '1' : null" :data-col-key="g.key">
          <article v-for="row in g.rows" :key="row._id" class="kanban-card"
                   :data-id="row._id" :data-group="row._group"
                   :class="{ 'card-warn': row._color === 'danger' }">
            <div class="card-title" :title="titleOf(row)">{{ titleOf(row) }}</div>

            <div class="card-meta">
              <span v-for="m in metaCells(row)" :key="m.key" class="meta-item">
                <i>{{ m.name }}</i>{{ m.text }}
              </span>
            </div>

            <div v-if="progressOf(row)" class="card-progress">
              <el-progress :percentage="progressOf(row)" :stroke-width="6" :show-text="false"
                           :status="row._color === 'danger' ? 'exception' : ''" />
              <i>{{ progressOf(row) }}%</i>
            </div>

            <!-- 改状态的两种方式：下拉选择 / 拖到别的列（走同一条 PATCH 链路） -->
            <el-select v-if="canSwitch" :model-value="groupBy.field && row[groupBy.field] ? row[groupBy.field].value : ''"
                       size="small" class="card-status" placeholder="状态"
                       @change="v => emit('cell-change', { id: row._id, key: groupBy.field, value: v })">
              <el-option v-for="o in switchOptions" :key="o.value" :label="o.label" :value="o.value" />
            </el-select>
          </article>

          <div v-if="!g.rows.length" class="col-empty">暂无</div>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch, nextTick, onBeforeUnmount } from 'vue'
import Sortable from 'sortablejs'

const props = defineProps({
  columns: { type: Array, default: () => [] },
  groups: { type: Array, default: () => [] },
  groupBy: { type: Object, default: () => ({}) },
  loading: { type: Boolean, default: false }
})
const emit = defineEmits(['cell-change'])

const boardRef = ref(null)
let instances = []

const titleKey = computed(() => {
  const c = props.columns.find(x => x.key === 'task_name') || props.columns.find(x => x.type === 'TEXT')
  return c ? c.key : null
})

const switchOptions = computed(() => {
  const c = props.columns.find(x => x.key === props.groupBy.field)
  return c && c.options ? c.options : []
})

/** 只有按单选字段（状态/类型）分组时，才允许拖拽与下拉切换 */
const canSwitch = computed(() => props.groupBy.type === 'SELECT' && switchOptions.value.length > 0)

const metaCells = computed(() => row => {
  const out = []
  for (const c of props.columns) {
    if (c.key === titleKey.value || c.key === props.groupBy.field) continue
    if (!['USER', 'DATE'].includes(c.type)) continue
    const cell = row[c.key]
    if (!cell) continue
    if (c.type === 'USER' && cell.name) out.push({ key: c.key, name: '', text: cell.name })
    if (c.type === 'DATE' && cell.value) out.push({ key: c.key, name: c.name + ' ', text: cell.value })
  }
  return out
})

function titleOf(row) {
  const v = titleKey.value ? row[titleKey.value] : null
  return v ? (v.value ?? '') : '—'
}

function progressOf(row) {
  const c = props.columns.find(x => x.type === 'PROGRESS')
  if (!c) return 0
  const cell = row[c.key]
  return cell ? Math.round(Number(cell.value || 0)) : 0
}

/* ==================== 拖拽 ==================== */
/* 说明：跨列拖拽 = 改分组字段的值（仍走 PATCH → Adapter → 业务校验）；
   同列内排序需要业务表有 sort_index 列，MAPPED 表暂不支持，本次不做。 */

function destroySortable() {
  instances.forEach(i => i.destroy())
  instances = []
}

function initSortable() {
  destroySortable()
  if (!canSwitch.value || !boardRef.value) return
  boardRef.value.querySelectorAll('[data-col-body]').forEach(el => {
    instances.push(new Sortable(el, {
      group: 'sheet-kanban',
      animation: 150,
      ghostClass: 'card-ghost',
      onEnd: evt => {
        const toKey = evt.to?.dataset?.colKey
        const id = Number(evt.item?.dataset?.id)
        const fromKey = evt.item?.dataset?.group
        if (!toKey || !id) return
        if (toKey === fromKey) return
        // 拖进「未分组」桶 = 把字段置空
        emit('cell-change', {
          id, key: props.groupBy.field, value: toKey === '__empty__' ? null : toKey
        })
      }
    }))
  })
}

watch(() => [props.groups, props.loading], () => {
  if (!props.loading) nextTick(initSortable)
}, { immediate: true })

onBeforeUnmount(destroySortable)
</script>

<style scoped>
.sheet-kanban { height: 100%; overflow: auto; }
.kanban-cols { display: flex; gap: 12px; height: 100%; align-items: stretch; padding-bottom: 8px; }
.kanban-col {
  flex: 0 0 260px; display: flex; flex-direction: column; min-height: 0;
  background: var(--el-fill-color-lighter); border-radius: 4px;
}
.col-head {
  display: flex; align-items: center; gap: 6px; padding: 8px 10px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}
.col-dot { width: 8px; height: 8px; border-radius: 2px; background: var(--el-color-info); flex: none; }
.dot-primary { background: var(--el-color-primary); }
.dot-success { background: var(--el-color-success); }
.dot-warning { background: var(--el-color-warning); }
.dot-danger  { background: var(--el-color-danger); }
.dot-default { background: var(--el-border-color); }
.col-name { font-size: 13px; font-weight: 600; }
.col-count {
  margin-left: auto; font-size: 12px; color: var(--el-text-color-secondary);
  background: var(--el-bg-color); border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px; padding: 0 6px; line-height: 18px;
}
.col-body { flex: 1; min-height: 0; overflow: auto; padding: 8px; display: flex; flex-direction: column; gap: 8px; }
.kanban-card {
  background: var(--el-bg-color); border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px; padding: 8px; cursor: grab;
}
.kanban-card.card-warn { border-color: var(--el-color-danger-light-5); background: var(--el-color-danger-light-9); }
.card-ghost { opacity: 0.5; border: 1px dashed var(--el-color-primary); }
.card-title { font-size: 13px; line-height: 18px; margin-bottom: 6px; word-break: break-all; }
.card-meta { display: flex; flex-wrap: wrap; gap: 4px 10px; font-size: 12px; color: var(--el-text-color-regular); }
.card-meta i { font-style: normal; color: var(--el-text-color-secondary); margin-right: 2px; }
.card-progress { display: flex; align-items: center; gap: 6px; margin-top: 6px; }
.card-progress .el-progress { flex: 1; }
.card-progress i { font-style: normal; font-size: 12px; color: var(--el-text-color-secondary); }
.card-status { margin-top: 8px; width: 100%; }
.col-empty { color: var(--el-text-color-placeholder); font-size: 12px; text-align: center; padding: 12px 0; }
</style>
