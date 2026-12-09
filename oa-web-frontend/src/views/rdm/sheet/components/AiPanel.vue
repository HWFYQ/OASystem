<template>
  <el-drawer v-model="visible" title="AI 助手" size="46%" @open="loadAll">
    <div class="quota">
      <div class="quota-head">
        <span class="quota-title">本月额度（{{ quota.month || '-' }}）</span>
        <el-tag v-if="quota.degraded" size="small" type="warning">已降级 · 规则版</el-tag>
        <el-tag v-else-if="quota.enabled" size="small" type="success">已启用 · {{ quota.model }}</el-tag>
        <el-tag v-else size="small" type="info">未启用 AI</el-tag>
      </div>
      <div class="quota-row">
        <span class="quota-label">团队</span>
        <el-progress :percentage="pct(quota.used, quota.monthlyQuota)" :stroke-width="8"
                     :show-text="false" stroke-linecap="butt" class="quota-bar" />
        <span class="quota-num">{{ quota.used ?? 0 }} / {{ quota.monthlyQuota ?? '-' }}</span>
      </div>
      <div class="quota-row">
        <span class="quota-label">我个人</span>
        <el-progress :percentage="pct(quota.userUsed, quota.perUserQuota)" :stroke-width="8"
                     :show-text="false" stroke-linecap="butt" class="quota-bar" />
        <span class="quota-num">{{ quota.userUsed ?? 0 }} / {{ quota.perUserQuota ?? '-' }}</span>
      </div>
      <div v-if="quota.reason" class="quota-reason">{{ quota.reason }}</div>
    </div>

    <el-tabs v-model="tab">
      <!-- ---------- AI 字段 ---------- -->
      <el-tab-pane label="AI 字段" name="field">
        <div class="hint">
          已勾选 <b>{{ selectedIds.length }}</b> 行；单次最多 {{ quota.fieldMaxRows || 100 }} 行。
          结果只落在表格的派生数据里，不改业务表。
        </div>

        <el-table :data="fields" border size="small" empty-text="该表还没有 AI 字段">
          <el-table-column prop="field_name" label="字段" width="130" />
          <el-table-column label="结果类型" width="100">
            <template #default="{ row }">{{ resultTypeLabel(row.config) }}</template>
          </el-table-column>
          <el-table-column label="提示词" min-width="220">
            <template #default="{ row }">
              <span class="muted">{{ promptOf(row.config) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="generated" label="已生成" width="80" align="right" />
          <el-table-column label="操作" width="110">
            <template #default="{ row }">
              <el-button size="small" type="primary" :loading="running === row.field_key"
                         :disabled="!selectedIds.length || quota.degraded || !quota.enabled"
                         @click="runField(row)">
                生成
              </el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="force-row">
          <el-checkbox v-model="force">强制重算（输入没变也重新调用模型）</el-checkbox>
          <el-button size="small" :icon="Refresh" @click="loadAll">刷新</el-button>
        </div>

        <div v-if="lastRun" class="run-result">
          <div class="run-title">上次执行 · {{ lastRun.fieldName }}</div>
          <div class="run-line">
            共 {{ lastRun.rows }} 行：生成 <b>{{ lastRun.generated }}</b> · 缓存命中 <b>{{ lastRun.cached }}</b>
            · 跳过 <b>{{ lastRun.skipped }}</b> · 失败 <b class="danger">{{ lastRun.failed }}</b>
            <span class="muted">（模型 {{ lastRun.model }}）</span>
          </div>
          <div v-if="lastRun.firstError" class="run-error">首条错误：{{ lastRun.firstError }}</div>
        </div>
      </el-tab-pane>

      <!-- ---------- 生成公式 ---------- -->
      <el-tab-pane label="生成公式" name="formula">
        <div class="hint">
          用一句话描述要算的东西，模型输出 MySQL 表达式；<b>必须过白名单校验</b>才算通过。
          生成结果不会自动落库，确认后再保存到字段配置里。
        </div>
        <el-input v-model="nl" type="textarea" :rows="3" maxlength="200" show-word-limit
                  placeholder="例如：任务从计划完成日算起已经逾期几天（未完成才算）" />
        <div class="formula-actions">
          <el-button size="small" type="primary" :icon="MagicStick" :loading="generating"
                     :disabled="quota.degraded || !quota.enabled" @click="generateFormula">
            生成表达式
          </el-button>
        </div>

        <div v-if="formula" class="formula-box">
          <div class="formula-head">
            <el-tag size="small" :type="formula.valid ? 'success' : 'danger'">
              {{ formula.valid ? '校验通过' : '校验未通过' }}
            </el-tag>
            <span class="muted">尝试 {{ formula.attempts }} 次 · {{ formula.model }}</span>
            <el-button v-if="formula.expression" size="small" text :icon="CopyDocument"
                       @click="copy(formula.expression)">复制</el-button>
          </div>
          <pre class="expr">{{ formula.expression }}</pre>
          <div v-if="formula.error" class="run-error">{{ formula.error }}</div>
        </div>
      </el-tab-pane>
    </el-tabs>
  </el-drawer>
</template>

<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { CopyDocument, MagicStick, Refresh } from '@element-plus/icons-vue'
import { sheetAiQuotaApi, sheetAiFieldsApi, sheetAiFieldRunApi, sheetAiFormulaApi } from '@/api/sheet'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  tableCode: { type: String, default: '' },
  selectedIds: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue', 'refresh'])

const visible = computed({
  get: () => props.modelValue,
  set: v => emit('update:modelValue', v)
})

const tab = ref('field')
const quota = ref({})
const fields = ref([])
const running = ref('')
const force = ref(false)
const lastRun = ref(null)
const nl = ref('')
const formula = ref(null)
const generating = ref(false)

async function loadAll() {
  quota.value = await sheetAiQuotaApi()
  if (props.tableCode) fields.value = await sheetAiFieldsApi(props.tableCode)
}

async function runField(f) {
  if (!props.selectedIds.length) return ElMessage.warning('请先在表格里勾选要生成的行')
  running.value = f.field_key
  try {
    const res = await sheetAiFieldRunApi({
      tableCode: props.tableCode, fieldKey: f.field_key,
      recordIds: props.selectedIds, force: force.value
    })
    lastRun.value = res
    if (res.quota) quota.value = res.quota
    ElMessage.success(`生成 ${res.generated} 行，缓存命中 ${res.cached} 行`)
    emit('refresh')
    await loadAll()
  } finally {
    running.value = ''
  }
}

async function generateFormula() {
  if (!nl.value.trim()) return ElMessage.warning('请先描述要算的东西')
  generating.value = true
  try {
    formula.value = await sheetAiFormulaApi({ tableCode: props.tableCode, naturalLanguage: nl.value })
    if (formula.value.quota) quota.value = formula.value.quota
  } finally {
    generating.value = false
  }
}

function copy(text) {
  navigator.clipboard?.writeText(text)
  ElMessage.success('已复制')
}

function pct(used, total) {
  if (!total) return 0
  return Math.min(100, Math.round(((used || 0) / total) * 100))
}

function parseConfig(raw) {
  if (!raw) return {}
  if (typeof raw === 'object') return raw
  try { return JSON.parse(raw) } catch { return {} }
}
const resultTypeLabel = raw => ({ TEXT: '文本', NUMBER: '数字', SELECT: '单选' }[parseConfig(raw).resultType] || '文本')
const promptOf = raw => parseConfig(raw).prompt || '—'
</script>

<style scoped>
.quota { border: 1px solid var(--el-border-color-light); border-radius: 6px; padding: 12px 14px; margin-bottom: 8px; }
.quota-head { display: flex; align-items: center; gap: 10px; margin-bottom: 10px; }
.quota-title { font-size: 13px; font-weight: 600; }
.quota-row { display: flex; align-items: center; gap: 10px; margin-top: 6px; }
.quota-label { width: 56px; font-size: 12px; color: var(--el-text-color-secondary); }
.quota-bar { flex: 1; }
.quota-num { width: 86px; text-align: right; font-size: 12px; color: var(--el-text-color-secondary); }
.quota-reason { margin-top: 10px; font-size: 12px; color: var(--el-color-warning); line-height: 1.6; }

.hint { font-size: 12px; color: var(--el-text-color-secondary); line-height: 1.7; margin-bottom: 10px; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.danger { color: var(--el-color-danger); }

.force-row { display: flex; align-items: center; justify-content: space-between; margin-top: 10px; }
.run-result { margin-top: 12px; border: 1px solid var(--el-border-color-light); border-radius: 6px; padding: 10px 12px; }
.run-title { font-size: 13px; font-weight: 600; margin-bottom: 6px; }
.run-line { font-size: 12px; line-height: 1.8; }
.run-error { margin-top: 8px; font-size: 12px; color: var(--el-color-danger); line-height: 1.6; word-break: break-all; }

.formula-actions { margin-top: 10px; }
.formula-box { margin-top: 12px; border: 1px solid var(--el-border-color-light); border-radius: 6px; padding: 10px 12px; }
.formula-head { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
.expr {
  margin: 0; padding: 10px; background: var(--el-fill-color-light); border-radius: 4px;
  font-family: Consolas, Monaco, monospace; font-size: 12px; line-height: 1.7;
  white-space: pre-wrap; word-break: break-all;
}
</style>
