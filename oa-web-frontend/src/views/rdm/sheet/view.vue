<template>
  <div class="sheet-page">
    <div class="sheet-toolbar">
      <el-select v-model="tableCode" placeholder="选择表" style="width: 180px" @change="onTableChange">
        <el-option v-for="t in tables" :key="t.table_code" :label="t.table_name" :value="t.table_code" />
      </el-select>
      <el-radio-group v-model="viewId" size="small" @change="onViewChange">
        <el-radio-button v-for="v in gridViews" :key="v.view_id" :value="v.view_id">
          {{ v.view_name }}
        </el-radio-button>
      </el-radio-group>
      <el-button circle :icon="Refresh" @click="loadRecords" />
      <span class="sheet-total">共 {{ total }} 条</span>

      <!-- 字段显隐：开关列表来自全量字段，保存后写回视图配置 -->
      <el-dropdown trigger="click" :hide-on-click="false">
        <el-button size="small">字段 · {{ visibleCount }}/{{ allFields.length }}</el-button>
        <template #dropdown>
          <el-dropdown-menu>
            <div class="field-toggle">
              <el-checkbox v-for="f in allFields" :key="f.field_key" :model-value="isVisible(f.field_key)"
                           :disabled="f.field_key === groupBy.field"
                           @change="v => setVisible(f.field_key, v)">
                {{ f.field_name }}
              </el-checkbox>
            </div>
            <div class="field-toggle-foot">
              <el-button size="small" type="primary" @click="saveView">保存字段显隐</el-button>
            </div>
          </el-dropdown-menu>
        </template>
      </el-dropdown>

      <el-button size="small" :icon="MagicStick" @click="aiVisible = true">AI 助手</el-button>
      <el-button size="small" :icon="Setting" @click="fieldMgrVisible = true">字段管理</el-button>
    </div>

    <FilterBar v-model="filters" :columns="columns" @search="loadRecords" />

    <!-- 批量操作：多选后统一改字段，逐条走后端校验 -->
    <div v-if="selected.length" class="sheet-batch">
      已选 {{ selected.length }} 条
      <el-select v-model="batchField" size="small" style="width: 120px">
        <el-option v-for="c in editableColumns" :key="c.key" :label="c.name" :value="c.key" />
      </el-select>
      <el-select v-if="batchOptions.length" v-model="batchValue" size="small" style="width: 130px">
        <el-option v-for="o in batchOptions" :key="o.value" :label="o.label" :value="o.value" />
      </el-select>
      <el-input v-else v-model="batchValue" size="small" style="width: 130px" placeholder="值" />
      <el-button size="small" type="primary" @click="applyBatch">应用</el-button>

      <!-- 任务表专属：改负责人 / 置归档是研发业务动作，不是表格的通用能力，
           所以只对 TASK 表开放，并沿用研发侧权限码——没有项目维护权的人看不到这块。 -->
      <template v-if="tableCode === 'TASK' && canManageTask">
        <el-select v-model="assignTo" size="small" style="width: 150px" placeholder="指派给" filterable>
          <el-option v-for="u in userOptions" :key="u.userId"
                     :label="u.userRealname || u.userName" :value="u.userId" />
        </el-select>
        <el-button size="small" type="warning" :disabled="!assignTo" @click="batchAssign">批量指派</el-button>
        <el-button size="small" type="info" @click="batchArchive">批量归档</el-button>
      </template>

      <el-button size="small" text @click="selected = []">取消选择</el-button>
    </div>

    <div class="sheet-body">
      <SheetKanban v-if="viewType === 'KANBAN'"
                   :columns="columns" :groups="groups" :group-by="groupBy" :loading="loading"
                   @cell-change="onCellChange" />
      <SheetGantt v-else-if="viewType === 'GANTT'"
                  :columns="columns" :rows="rows" :config="config" :loading="loading" />
      <SheetGrid v-else-if="viewType === 'GRID'"
                 v-model:selected="selected"
                 :columns="columns" :rows="rows" :groups="groups" :loading="loading"
                 @cell-change="onCellChange" />
      <el-empty v-else description="该视图类型暂未开放（日历/画册）" />
    </div>

    <div class="sheet-pager">
      <span v-if="groupBy.field" class="pager-tip">分组视图：每组最多 {{ groupSize }} 条</span>
      <el-pagination background layout="total, sizes, prev, pager, next"
                     :total="total" v-model:current-page="page" v-model:page-size="size"
                     :page-sizes="[20, 50, 100]" @current-change="loadRecords" @size-change="loadRecords" />
    </div>

    <!-- AI 助手：AI 字段生成 + 自然语言生成公式（只对勾选行执行） -->
    <AiPanel v-model="aiVisible" :table-code="tableCode" :selected-ids="selected" @refresh="loadRecords" />

    <!-- 字段管理：增删改字段与排序，保存后重拉列与记录 -->
    <FieldManager v-model="fieldMgrVisible" :table-code="tableCode" :view-id="viewId" @saved="reloadFields" />
  </div>
</template>

<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Refresh, MagicStick, Setting } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  sheetTablesApi, sheetFieldsApi, sheetViewsApi, sheetRecordsApi,
  sheetUpdateApi, sheetBatchApi, sheetViewSaveApi
} from '@/api/sheet'
import { pmsTaskBatchAssignApi, pmsTaskBatchArchiveApi } from '@/api/rdm'
import { userOptionsApi } from '@/api/system'
import { useUserStore } from '@/stores/user'
import SheetGrid from './components/SheetGrid.vue'
import SheetKanban from './components/SheetKanban.vue'
import SheetGantt from './components/SheetGantt.vue'
import FilterBar from './components/FilterBar.vue'
import AiPanel from './components/AiPanel.vue'
import FieldManager from './components/FieldManager.vue'

const tables = ref([])
const route = useRoute()
const views = ref([])
const allFields = ref([])
const tableCode = ref('')
const viewId = ref(null)
const columns = ref([])
const rows = ref([])
const groups = ref([])
const groupBy = ref({})
const groupSize = ref(20)
const config = ref({})
const filters = ref([])
const selected = ref([])
const batchField = ref('status')
const batchValue = ref('')
const total = ref(0)
const page = ref(1)
const size = ref(50)
const keyword = ref('')
const loading = ref(false)
const aiVisible = ref(false)
const fieldMgrVisible = ref(false)

/* ===== 任务表专属：批量指派 / 归档（管理者动作，需 rdm:project:write） ===== */
const userStore = useUserStore()
const canManageTask = computed(() => userStore.hasPermission('rdm:project:write'))
const assignTo = ref(null)
const userOptions = ref([])

/* 用户列表懒加载：第一次勾中行才拉，避免每个进页面的人都白请求一次 */
watch(() => selected.value.length, n => {
  if (n > 0 && !userOptions.value.length) {
    userOptionsApi().then(list => { userOptions.value = list || [] }).catch(() => {})
  }
})

/** 字段改动后重拉列定义与当前页记录（新字段已由后端加进当前视图的列白名单） */
async function reloadFields() {
  allFields.value = await sheetFieldsApi(tableCode.value)
  await loadRecords()
}

const viewType = computed(() => {
  const v = views.value.find(x => x.view_id === viewId.value)
  return v ? v.view_type : 'GRID'
})
const gridViews = computed(() => views.value.filter(v => v.view_type !== 'FORM'))
const editableColumns = computed(() => columns.value.filter(c => c.editable))
const batchOptions = computed(() => {
  const c = columns.value.find(x => x.key === batchField.value)
  return c && c.options ? c.options : []
})

/* ---------- 字段显隐 ---------- */
const pendingColumns = ref(null)

/** 视图 config.columns 支持 ["key"] 或 [{key,visible}]，统一解析成"可见的 key 集合" */
const visibleKeys = computed(() => {
  const raw = config.value.columns
  if (!Array.isArray(raw) || !raw.length) return allFields.value.map(f => f.field_key)
  const out = []
  for (const item of raw) {
    if (typeof item === 'string') out.push(item)
    else if (item && item.key && item.visible !== 0 && item.visible !== false) out.push(item.key)
  }
  return out
})
const visibleCount = computed(() => visibleKeys.value.length)
const isVisible = key => visibleKeys.value.includes(key)

function setVisible(key, on) {
  const next = new Set(visibleKeys.value)
  if (on) next.add(key)
  else next.delete(key)
  // 以全量字段为基准写出完整白名单，避免"隐藏过的字段再也找不回来"
  pendingColumns.value = allFields.value.map(f => ({ key: f.field_key, visible: next.has(f.field_key) ? 1 : 0 }))
}

/* ---------- 生命周期 ---------- */
onMounted(async () => {
  tables.value = await sheetTablesApi()
  if (tables.value.length) {
    // 支持 URL 直达指定表：/rdm/task-view?table=TASK
    const wanted = String(route.query.table || '')
    const hit = tables.value.find(t => t.table_code === wanted)
    tableCode.value = hit ? hit.table_code : tables.value[0].table_code
    await onTableChange()
  }
})

async function onTableChange() {
  views.value = await sheetViewsApi(tableCode.value)
  allFields.value = await sheetFieldsApi(tableCode.value)
  const def = gridViews.value.find(v => v.is_default === 1) || gridViews.value[0]
  viewId.value = def ? def.view_id : null
  page.value = 1
  await loadRecords()
}

async function onViewChange() {
  pendingColumns.value = null
  filters.value = []
  selected.value = []
  page.value = 1
  await loadRecords()
}

async function loadRecords() {
  if (!viewId.value) return
  loading.value = true
  try {
    const res = await sheetRecordsApi(viewId.value, {
      page: page.value, size: size.value, keyword: keyword.value, groupSize: groupSize.value,
      filters: filters.value.filter(f => f.value !== '' && f.value != null),
      aggregate: ['estimated_hours', 'consumed_hours']
    })
    columns.value = res.columns || []
    rows.value = res.rows || []
    groups.value = res.groups || []
    groupBy.value = res.groupBy || {}
    config.value = res.config || {}
    if (res.groupSize) groupSize.value = res.groupSize
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

async function saveView() {
  const body = {}
  if (pendingColumns.value) body.columns = pendingColumns.value
  body.filters = filters.value.filter(f => f.value !== '' && f.value != null)
  await sheetViewSaveApi(viewId.value, body)
  pendingColumns.value = null
  ElMessage.success('视图已保存')
  await loadRecords()
}

/* ---------- 写操作 ---------- */
async function onCellChange({ id, key, value }) {
  try {
    await sheetUpdateApi(id, { table: tableCode.value, field: key, value })
    ElMessage.success('已保存')
    await loadRecords()
  } catch (e) {
    ElMessage.error(e?.message || '保存失败')
  }
}

async function applyBatch() {
  if (!selected.value.length) return
  try {
    const res = await sheetBatchApi({
      table: tableCode.value, ids: selected.value, field: batchField.value, value: batchValue.value
    })
    ElMessage.success(`已更新 ${res.updated}/${res.requested} 条`)
    selected.value = []
    await loadRecords()
  } catch (e) {
    ElMessage.error(e?.message || '批量更新失败')
  }
}

/**
 * 批量指派：选中的行 id 就是 task_id，直接交给研发侧的批量接口。
 * 后端会按项目可见范围逐条校验，越权的整单失败，不会部分生效。
 */
async function batchAssign() {
  if (!assignTo.value) return
  try {
    const res = await pmsTaskBatchAssignApi({ taskIds: selected.value, ownerId: assignTo.value })
    ElMessage.success(`已指派 ${res.updated ?? selected.value.length} 条`)
    selected.value = []
    assignTo.value = null
    await loadRecords()
  } catch (e) {
    ElMessage.error(e?.message || '批量指派失败')
  }
}

async function batchArchive() {
  const n = selected.value.length
  try {
    await ElMessageBox.confirm(
      `确认归档选中的 ${n} 个任务？归档后它们不再出现在未归档列表中。`,
      '批量归档', { type: 'warning', confirmButtonText: '确认归档', cancelButtonText: '取消' })
  } catch { return }
  try {
    const res = await pmsTaskBatchArchiveApi({ taskIds: selected.value })
    ElMessage.success(`已归档 ${res.updated ?? n} 条`)
    selected.value = []
    await loadRecords()
  } catch (e) {
    ElMessage.error(e?.message || '批量归档失败')
  }
}
</script>

<style scoped>
.sheet-page { display: flex; flex-direction: column; height: 100%; gap: 10px; padding: 16px; }
.sheet-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.sheet-total { margin-left: auto; color: var(--el-text-color-secondary); font-size: 13px; }
.sheet-batch {
  display: flex; align-items: center; gap: 8px; padding: 6px 10px; font-size: 13px;
  background: var(--el-color-primary-light-9); border: 1px solid var(--el-color-primary-light-7);
  border-radius: 4px;
}
.sheet-body { flex: 1; min-height: 0; }
.sheet-pager { display: flex; align-items: center; justify-content: flex-end; gap: 12px; }
.pager-tip { color: var(--el-text-color-secondary); font-size: 12px; }
.field-toggle { max-height: 320px; overflow: auto; padding: 8px 12px; display: flex; flex-direction: column; gap: 4px; }
.field-toggle-foot { padding: 8px 12px; border-top: 1px solid var(--el-border-color-lighter); text-align: right; }
</style>
