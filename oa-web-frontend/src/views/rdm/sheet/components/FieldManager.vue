<template>
  <el-drawer v-model="visible" title="字段管理" size="64%" @open="load">
    <div class="fm-head">
      <span class="fm-title">{{ info.tableName || '-' }}<i class="muted">（{{ info.tableCode }}）</i></span>
      <div>
        <el-button size="small" type="primary" :icon="Plus" @click="openCreate">新增字段</el-button>
        <el-button size="small" :icon="Refresh" @click="load">刷新</el-button>
      </div>
    </div>

    <el-table :data="fields" border size="small" row-key="field_key" max-height="calc(100vh - 200px)">
      <el-table-column prop="field_name" label="字段名称" width="150" show-overflow-tooltip />
      <el-table-column prop="field_key" label="标识" width="150" show-overflow-tooltip />
      <el-table-column label="类型" width="86">
        <template #default="{ row }">{{ typeLabel(row.field_type) }}</template>
      </el-table-column>
      <el-table-column label="来源" min-width="240">
        <template #default="{ row }">
          <span v-if="row.field_type === 'AI'" class="muted">AI 派生（无物理列）</span>
          <code v-else class="src">{{ row.source_column }}</code>
          <el-tag v-if="row.is_primary == 1" size="small" type="info">主列</el-tag>
          <el-tag v-else-if="row.is_writable == 1" size="small" type="success">可编辑</el-tag>
          <el-tag v-else size="small">只读</el-tag>
          <el-tag v-if="row.is_required == 1" size="small" type="warning">必填</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="group_name" label="分组" width="120" show-overflow-tooltip />
      <el-table-column prop="usedInViews" label="视图" width="60" align="center" />
      <el-table-column label="操作" width="196" align="center">
        <template #default="{ row, $index }">
          <el-button link size="small" :icon="Top" :disabled="$index === 0" @click="move($index, -1)" />
          <el-button link size="small" :icon="Bottom" :disabled="$index === fields.length - 1"
                     @click="move($index, 1)" />
          <el-button link size="small" @click="openEdit(row)">配置</el-button>
          <el-button link size="small" type="danger" :disabled="row.is_primary == 1"
                     @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 新增 / 配置 -->
    <el-dialog v-model="formVisible" :title="editing ? `配置字段 · ${form.fieldName}` : '新增字段'"
               width="680px" append-to-body destroy-on-close>
      <el-form :model="form" label-width="110px" size="small">
        <el-form-item label="字段名称" required>
          <el-input v-model="form.fieldName" maxlength="120" placeholder="给用户看的列名" />
        </el-form-item>
        <el-form-item label="字段标识" required>
          <el-input v-model="form.fieldKey" :disabled="editing" maxlength="41"
                    placeholder="小写字母开头，如 risk_level；创建后不可修改" />
        </el-form-item>
        <el-form-item label="字段类型" required>
          <el-select v-model="form.fieldType" :disabled="editing" style="width: 100%" @change="onTypeChange">
            <el-option v-for="t in formTypeOptions" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
          <div v-if="editing" class="tip">
            类型创建后不建议修改（会改变来源列与配置语义），需要别的类型请新建字段。
            <span v-if="!configurableType">当前类型由表注册预置，只能改名称/分组/排序/权限。</span>
          </div>
        </el-form-item>

        <!-- 来源列：物理列字段 -->
        <el-form-item v-if="needsColumn" label="来源列" required>
          <el-select v-model="form.sourceColumn" filterable style="width: 100%" placeholder="只能选表里真实存在的列">
            <el-option-group v-for="g in columnGroups" :key="g.alias" :label="g.label">
              <el-option v-for="c in g.items" :key="c.expr" :value="c.expr"
                         :label="`${c.column}${c.comment ? ' · ' + c.comment : ''}`"
                         :disabled="!!c.usedBy && c.usedBy !== form.fieldKey" />
            </el-option-group>
          </el-select>
          <div class="tip">
            可选列由后端从表配置解析；JOIN 表（非主表）的列只能展示，不能写回。
            <span v-if="currentColumn">当前：{{ currentColumn.comment || currentColumn.column }}（{{ currentColumn.dataType }}）</span>
          </div>
        </el-form-item>

        <!-- 人员字段：姓名列 -->
        <el-form-item v-if="form.fieldType === 'USER'" label="姓名来源列" required>
          <el-select v-model="form.config.displayExpr" filterable style="width: 100%">
            <el-option v-for="c in flatColumns" :key="c.expr" :value="c.expr"
                       :label="`${c.expr}${c.comment ? ' · ' + c.comment : ''}`" />
          </el-select>
        </el-form-item>

        <!-- 单选 / AI 单选：选项 -->
        <el-form-item v-if="needOptions" label="选项" required>
          <div class="options">
            <div v-for="(o, i) in form.config.options" :key="i" class="option-row">
              <el-input v-model="o.label" size="small" placeholder="显示名" style="width: 150px" />
              <el-input v-model="o.value" size="small" placeholder="值" style="width: 130px" />
              <el-select v-model="o.colorToken" size="small" style="width: 110px" placeholder="颜色">
                <el-option v-for="c in colors" :key="c" :label="c" :value="c" />
              </el-select>
              <el-button link type="danger" :icon="Delete" @click="form.config.options.splice(i, 1)" />
            </div>
            <el-button size="small" :icon="Plus" @click="addOption">加一个选项</el-button>
          </div>
        </el-form-item>

        <!-- AI 字段 -->
        <template v-if="form.fieldType === 'AI'">
          <el-form-item label="提示词" required>
            <el-input v-model="form.config.prompt" type="textarea" :rows="3" maxlength="500" show-word-limit
                      placeholder="例如：用一句话（40 字以内）概括这个任务的状态与风险，直接给结论" />
          </el-form-item>
          <el-form-item label="结果类型" required>
            <el-radio-group v-model="form.config.resultType" @change="onAiResultType">
              <el-radio-button value="TEXT">文本</el-radio-button>
              <el-radio-button value="NUMBER">数字</el-radio-button>
              <el-radio-button value="SELECT">单选</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="输入字段" required>
            <el-select v-model="form.config.inputFields" multiple filterable style="width: 100%"
                       placeholder="模型能看到哪些列">
              <el-option v-for="f in aiInputCandidates" :key="f.field_key" :value="f.field_key"
                         :label="`${f.field_name}（${f.field_key}）`" />
            </el-select>
            <div class="tip">只能选有物理列的字段；AI 字段之间不能互相引用。</div>
          </el-form-item>
          <el-form-item label="输入字数上限">
            <el-input-number v-model="form.config.maxInputChars" :min="200" :max="4000" :step="100" />
            <span class="tip" style="margin-left: 8px">超出会截断，控制 Token 开销</span>
          </el-form-item>
        </template>

        <!-- 公式字段 -->
        <template v-if="form.fieldType === 'FORMULA'">
          <el-form-item label="表达式" required>
            <el-input v-model="form.expression" type="textarea" :rows="3"
                      placeholder="(CASE WHEN t.status <> 'DONE' AND t.plan_end < CURDATE() THEN DATEDIFF(CURDATE(), t.plan_end) ELSE 0 END)" />
            <div class="expr-actions">
              <el-button size="small" :icon="MagicStick" :loading="aiLoading" @click="aiExpression">
                AI 生成表达式
              </el-button>
              <span class="tip">表达式会过白名单校验（函数与列都受限），可用列见下方提示</span>
            </div>
          </el-form-item>
          <el-form-item label="结果类型">
            <el-radio-group v-model="form.config.resultType">
              <el-radio-button value="NUMBER">数字</el-radio-button>
              <el-radio-button value="TEXT">文本</el-radio-button>
            </el-radio-group>
          </el-form-item>
        </template>

        <el-form-item label="列分组">
          <el-input v-model="form.groupName" placeholder="留空则单级表头；如 六、AI 辅助" style="width: 240px" />
          <el-input-number v-model="form.groupSort" :min="0" :max="99" controls-position="right"
                           style="width: 100px; margin-left: 8px" />
          <span class="tip" style="margin-left: 8px">分组序号决定分组先后</span>
        </el-form-item>
        <el-form-item label="列权限码">
          <el-input v-model="form.permCodes" placeholder="留空=所有人可见；多个用逗号分隔" />
        </el-form-item>
        <el-form-item v-if="canBeWritable" label="可编辑">
          <el-switch v-model="form.isWritable" />
          <span class="tip" style="margin-left: 8px">关闭则只读展示（写回永远走后端校验）</span>
        </el-form-item>
        <el-form-item label="必填">
          <el-switch v-model="form.isRequired" />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button size="small" @click="formVisible = false">取消</el-button>
        <el-button size="small" type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<script setup>
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Delete, Refresh, Top, Bottom, MagicStick } from '@element-plus/icons-vue'
import {
  sheetFieldConsoleApi, sheetFieldColumnsApi, sheetFieldCreateApi,
  sheetFieldUpdateApi, sheetFieldDeleteApi, sheetFieldSortApi, sheetAiFormulaApi
} from '@/api/sheet'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  tableCode: { type: String, default: '' },
  viewId: { type: [Number, String], default: null }
})
const emit = defineEmits(['update:modelValue', 'saved'])

const visible = computed({
  get: () => props.modelValue,
  set: v => emit('update:modelValue', v)
})

const info = ref({})
const fields = ref([])
const columns = ref([])
const formVisible = ref(false)
const editing = ref(false)
const saving = ref(false)
const aiLoading = ref(false)

const colors = ['default', 'primary', 'success', 'warning', 'danger', 'info']
const typeOptions = [
  { value: 'TEXT', label: '文本' },
  { value: 'NUMBER', label: '数字' },
  { value: 'DATE', label: '日期' },
  { value: 'SELECT', label: '单选' },
  { value: 'USER', label: '人员' },
  { value: 'PROGRESS', label: '进度' },
  { value: 'FORMULA', label: '公式（只读）' },
  { value: 'AI', label: 'AI 生成（只读）' }
]

const emptyForm = () => ({
  fieldKey: '', fieldName: '', fieldType: 'TEXT', sourceColumn: '',
  config: { options: [] }, expression: '', groupName: '', groupSort: 0,
  permCodes: '', isWritable: true, isRequired: false
})
const form = ref(emptyForm())

const needsColumn = computed(() => ['TEXT', 'NUMBER', 'DATE', 'SELECT', 'USER', 'PROGRESS'].includes(form.value.fieldType))
/* 表注册预置的类型（ROLLUP/LOOKUP 等）不在可配范围：只能改名/分组/排序 */
const configurableType = computed(() => typeOptions.some(t => t.value === form.value.fieldType))
const formTypeOptions = computed(() => configurableType.value
  ? typeOptions
  : [...typeOptions, { value: form.value.fieldType, label: `${form.value.fieldType}（表注册预置，不可改）` }])
const needOptions = computed(() => form.value.fieldType === 'SELECT'
  || (form.value.fieldType === 'AI' && form.value.config.resultType === 'SELECT'))
const canBeWritable = computed(() => needsColumn.value)
const flatColumns = computed(() => columns.value)
const currentColumn = computed(() => columns.value.find(c => c.expr === form.value.sourceColumn))
const columnGroups = computed(() => {
  const map = new Map()
  for (const c of columns.value) {
    if (!map.has(c.alias)) map.set(c.alias, { alias: c.alias, label: `${c.table}（${c.alias}）`, items: [] })
    map.get(c.alias).items.push(c)
  }
  return [...map.values()]
})
const aiInputCandidates = computed(() => fields.value.filter(f =>
  f.field_type !== 'AI' && f.source_column && f.field_key !== form.value.fieldKey))

async function load() {
  if (!props.tableCode) return
  const [consoleData, cols] = await Promise.all([
    sheetFieldConsoleApi(props.tableCode),
    sheetFieldColumnsApi(props.tableCode)
  ])
  info.value = consoleData
  fields.value = consoleData.fields || []
  columns.value = cols || []
}

function typeLabel(t) {
  return typeOptions.find(o => o.value === t)?.label || t
}

function openCreate() {
  editing.value = false
  form.value = emptyForm()
  formVisible.value = true
}

function openEdit(row) {
  editing.value = true
  const cfg = parseConfig(row.config)
  form.value = {
    fieldKey: row.field_key,
    fieldName: row.field_name,
    fieldType: row.field_type,
    sourceColumn: row.source_column || '',
    config: { ...cfg, options: cfg.options ? JSON.parse(JSON.stringify(cfg.options)) : [] },
    expression: row.expression || '',
    groupName: row.group_name || '',
    groupSort: row.group_sort || 0,
    permCodes: row.perm_codes || '',
    isWritable: row.is_writable == 1,
    isRequired: row.is_required == 1
  }
  formVisible.value = true
}

function onTypeChange() {
  form.value.sourceColumn = ''
  form.value.config = { options: [] }
  form.value.expression = ''
}

function onAiResultType() {
  if (form.value.config.resultType !== 'SELECT') return
  if (!form.value.config.options?.length) addOption()
}

function addOption() {
  if (!form.value.config.options) form.value.config.options = []
  form.value.config.options.push({ label: '', value: '', colorToken: 'default' })
}

async function aiExpression() {
  let desc = ''
  try {
    const res = await ElMessageBox.prompt('用一句话描述这个字段要算什么', 'AI 生成表达式', {
      inputPlaceholder: '例如：任务从计划完成日算起已经逾期几天（未完成才算）',
      inputValidator: v => (v && v.trim() ? true : '请先描述要算的东西')
    })
    desc = res.value
  } catch {
    return
  }
  aiLoading.value = true
  try {
    const res = await sheetAiFormulaApi({ tableCode: props.tableCode, naturalLanguage: desc })
    form.value.expression = res.expression || ''
    if (res.valid) ElMessage.success(`表达式已通过校验（尝试 ${res.attempts} 次）`)
    else ElMessage.warning(res.error || '表达式未通过校验，请手工调整')
  } finally {
    aiLoading.value = false
  }
}

async function submit() {
  if (!form.value.fieldName.trim()) return ElMessage.warning('请填写字段名称')
  if (!editing.value && !form.value.fieldKey.trim()) return ElMessage.warning('请填写字段标识')
  saving.value = true
  try {
    // 展示属性谁都能改；类型相关内容只有可配类型才提交（后端也会忽略）
    const payload = {
      fieldName: form.value.fieldName,
      groupName: form.value.groupName,
      groupSort: form.value.groupSort,
      permCodes: form.value.permCodes,
      isRequired: form.value.isRequired
    }
    if (configurableType.value) {
      Object.assign(payload, {
        fieldType: form.value.fieldType,
        sourceColumn: form.value.sourceColumn,
        config: buildConfig(),
        expression: form.value.expression,
        isWritable: form.value.isWritable
      })
    }
    if (editing.value) {
      const res = await sheetFieldUpdateApi(props.tableCode, form.value.fieldKey, payload)
      if (res?.aiValueCleared) ElMessage.info('AI 配置已变更，历史生成值已清空，下次执行会全部重算')
    } else {
      await sheetFieldCreateApi(props.tableCode, { ...payload, fieldKey: form.value.fieldKey },
        props.viewId || undefined)
    }
    ElMessage.success('已保存')
    formVisible.value = false
    await load()
    emit('saved')
  } finally {
    saving.value = false
  }
}

function buildConfig() {
  const type = form.value.fieldType
  const cfg = {}
  if (type === 'SELECT') cfg.options = form.value.config.options || []
  if (type === 'USER') cfg.displayExpr = form.value.config.displayExpr || ''
  if (type === 'AI') {
    cfg.prompt = form.value.config.prompt || ''
    cfg.resultType = form.value.config.resultType || 'TEXT'
    cfg.inputFields = form.value.config.inputFields || []
    cfg.maxInputChars = form.value.config.maxInputChars || 1200
    if (cfg.resultType === 'SELECT') cfg.options = form.value.config.options || []
  }
  if (type === 'FORMULA') cfg.resultType = form.value.config.resultType || 'NUMBER'
  return cfg
}

async function remove(row) {
  const warn = row.usedInViews > 0 ? `该字段被 ${row.usedInViews} 个视图引用，删除后会从这些视图里摘掉。` : ''
  try {
    await ElMessageBox.confirm(`${warn}确认删除字段「${row.field_name}」？历史生成数据会一并清理。`, '删除字段',
      { type: 'warning' })
  } catch {
    return
  }
  const res = await sheetFieldDeleteApi(props.tableCode, row.field_key)
  ElMessage.success(`已删除（影响 ${res?.touchedViews ?? 0} 个视图）`)
  await load()
  emit('saved')
}

async function move(index, delta) {
  const list = [...fields.value]
  const target = index + delta
  if (target < 0 || target >= list.length) return
  ;[list[index], list[target]] = [list[target], list[index]]
  fields.value = list
  await sheetFieldSortApi(props.tableCode, list.map(f => ({ fieldKey: f.field_key })))
  emit('saved')
}

function parseConfig(raw) {
  if (!raw) return {}
  if (typeof raw === 'object') return raw
  try { return JSON.parse(raw) } catch { return {} }
}
</script>

<style scoped>
.fm-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 10px; }
.fm-title { font-size: 14px; font-weight: 600; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; font-style: normal; }
.src { font-family: Consolas, Monaco, monospace; font-size: 12px; color: var(--el-text-color-regular); }
.tip { font-size: 12px; color: var(--el-text-color-secondary); line-height: 1.6; }
.options { width: 100%; }
.option-row { display: flex; align-items: center; gap: 8px; margin-bottom: 6px; }
.expr-actions { display: flex; align-items: center; gap: 10px; margin-top: 6px; }
</style>
