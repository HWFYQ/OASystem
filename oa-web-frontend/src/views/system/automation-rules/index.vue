<template>
  <div class="page-container automation-rule-page">
    <div class="page-header">
      <div>
        <h2>自动化规则</h2>
        <p>可视化 IFTTT：当触发条件满足时自动执行动作，替代配置文件里的硬编码阈值</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" circle title="刷新" @click="loadPage" />
      </div>
    </div>

    <div class="filter-panel card-box">
      <el-form :inline="true" :model="filters" @submit.prevent="loadPage">
        <el-form-item label="规则名称">
          <el-input v-model="filters.keyword" clearable placeholder="请输入规则名称" @keyup.enter="loadPage" />
        </el-form-item>
        <el-form-item label="触发条件">
          <el-select v-model="filters.triggerType" clearable placeholder="全部" style="width:180px">
            <el-option v-for="t in triggerOptions" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="filters.enabled" clearable placeholder="全部" style="width:120px">
            <el-option label="已启用" :value="1" />
            <el-option label="已停用" :value="0" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button @click="resetFilters">重置</el-button>
          <el-button type="primary" :icon="Search" @click="loadPage">搜索</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="toolbar card-box">
      <div class="toolbar-left">
        <el-button v-if="can('automation:rule:create')" type="primary" :icon="Plus" @click="openCreate">新增规则</el-button>
      </div>
      <span class="result-count">共 {{ total }} 条</span>
    </div>

    <div class="table-panel card-box">
      <el-table v-loading="loading" :data="rows" border stripe>
        <el-table-column prop="ruleName" label="规则名称" min-width="160" show-overflow-tooltip />
        <el-table-column label="触发条件" min-width="260">
          <template #default="{ row }">
            <div class="rule-cell">
              <el-tag size="small" type="warning">{{ row.triggerLabel }}</el-tag>
              <span class="rule-params">{{ describeParams(row.triggerConfig) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="执行动作" min-width="180">
          <template #default="{ row }">
            <div class="rule-cell">
              <el-tag size="small" type="success">{{ row.actionLabel }}</el-tag>
              <span class="rule-params">{{ describeParams(row.actionConfig) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="90" align="center">
          <template #default="{ row }">
            <el-switch
              v-if="can('automation:rule:update')"
              v-model="row.enabled"
              @change="v => toggle(row, v)"
            />
            <el-tag v-else :type="row.enabled ? 'success' : 'info'" size="small">{{ row.enabled ? '启用' : '停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最近执行" width="170">
          <template #default="{ row }">
            <div v-if="row.lastRunTime">{{ row.lastRunTime }}</div>
            <div class="run-result">{{ row.lastRunResult || '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="执行/命中" width="110" align="center">
          <template #default="{ row }">{{ row.runCount || 0 }} / {{ row.hitCount || 0 }}</template>
        </el-table-column>
        <el-table-column label="操作" width="280" fixed="right" align="center">
          <template #default="{ row }">
            <el-button v-if="can('automation:rule:run')" link type="primary" :icon="VideoPlay" @click="runNow(row)">执行</el-button>
            <el-button link type="primary" :icon="Document" @click="openLogs(row)">日志</el-button>
            <el-button v-if="can('automation:rule:update')" link type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="can('automation:rule:delete')" link type="danger" :icon="Delete" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty><el-empty description="暂无自动化规则" /></template>
      </el-table>
      <div class="pagination">
        <el-pagination v-model:current-page="page.current" v-model:page-size="page.size" layout="total, sizes, prev, pager, next" :total="total" :page-sizes="[10,20,50]" @current-change="loadPage" @size-change="loadPage" />
      </div>
    </div>

    <!-- 新增 / 编辑规则 -->
    <el-dialog v-model="dialog.visible" :title="dialog.mode === 'create' ? '新增规则' : '编辑规则'" width="720px" destroy-on-close>
      <el-alert type="info" :closable="false" show-icon class="rule-preview">
        <span>当 <b>{{ currentTriggerLabel }}</b> 满足时，执行 <b>{{ currentActionLabel }}</b></span>
      </el-alert>

      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="规则名称" prop="ruleName">
          <el-input v-model="form.ruleName" maxlength="120" placeholder="请输入规则名称" />
        </el-form-item>
        <el-form-item label="触发条件" prop="triggerType">
          <el-select v-model="form.triggerType" style="width:100%" @change="onTriggerChange">
            <el-option v-for="t in triggerOptions" :key="t.value" :label="t.label" :value="t.value" />
          </el-select>
        </el-form-item>
        <template v-for="p in currentTriggerParams" :key="'t-' + p.key">
          <el-form-item :label="p.label">
            <el-input-number v-if="p.type === 'number'" v-model="form.triggerConfig[p.key]" :min="0" :max="9999" />
            <el-input v-else-if="p.type === 'text'" v-model="form.triggerConfig[p.key]" :placeholder="p.label" />
            <el-switch v-else-if="p.type === 'switch'" v-model="form.triggerConfig[p.key]" />
          </el-form-item>
        </template>
        <el-form-item label="执行动作" prop="actionType">
          <el-select v-model="form.actionType" style="width:100%" @change="onActionChange">
            <el-option v-for="a in actionOptions" :key="a.value" :label="a.label" :value="a.value" />
          </el-select>
        </el-form-item>
        <div v-if="currentActionDesc" class="action-desc">{{ currentActionDesc }}</div>
        <template v-for="p in currentActionParams" :key="'a-' + p.key">
          <el-form-item :label="p.label">
            <el-input-number v-if="p.type === 'number'" v-model="form.actionConfig[p.key]" :min="0" :max="9999" />
            <el-input v-else-if="p.type === 'text'" v-model="form.actionConfig[p.key]" :placeholder="p.label" />
            <el-switch v-else-if="p.type === 'switch'" v-model="form.actionConfig[p.key]" />
          </el-form-item>
        </template>
        <el-form-item label="启用规则">
          <el-switch v-model="form.enabled" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" placeholder="规则说明（可选）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.loading" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <!-- 执行日志 -->
    <el-drawer v-model="logDrawer.visible" :title="`执行日志 · ${logDrawer.ruleName}`" size="52%">
      <el-table v-loading="logDrawer.loading" :data="logDrawer.rows" border stripe size="small">
        <el-table-column prop="createTime" label="执行时间" width="170" />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'SUCCESS' ? 'success' : (row.status === 'FAIL' ? 'danger' : 'info')" size="small">
              {{ row.status === 'SUCCESS' ? '成功' : (row.status === 'FAIL' ? '失败' : '跳过') }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="targetDesc" label="命中对象" min-width="200" show-overflow-tooltip />
        <el-table-column prop="message" label="执行结果" min-width="240" show-overflow-tooltip />
        <template #empty><el-empty description="暂无执行记录" /></template>
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Search, Edit, Delete, Refresh, VideoPlay, Document } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  automationRuleOptionsApi,
  automationRulePageApi,
  automationRuleCreateApi,
  automationRuleUpdateApi,
  automationRuleDeleteApi,
  automationRuleToggleApi,
  automationRuleRunApi,
  automationRuleLogsApi
} from '@/api/system'

const userStore = useUserStore()
const can = code => userStore.hasPermission(code)

const rows = ref([])
const total = ref(0)
const loading = ref(false)
const triggerOptions = ref([])
const actionOptions = ref([])
const filters = reactive({ keyword: '', triggerType: '', enabled: null })
const page = reactive({ current: 1, size: 20 })

const dialog = reactive({ visible: false, mode: 'create', loading: false, targetId: null })
const formRef = ref()
const emptyForm = () => ({
  ruleName: '',
  triggerType: '',
  actionType: '',
  triggerConfig: {},
  actionConfig: {},
  enabled: false,
  remark: ''
})
const form = reactive(emptyForm())

const rules = {
  ruleName: [{ required: true, message: '请输入规则名称', trigger: 'blur' }],
  triggerType: [{ required: true, message: '请选择触发条件', trigger: 'change' }],
  actionType: [{ required: true, message: '请选择执行动作', trigger: 'change' }]
}

const logDrawer = reactive({ visible: false, loading: false, ruleId: null, ruleName: '', rows: [] })

const currentTrigger = computed(() => triggerOptions.value.find(t => t.value === form.triggerType) || null)
const currentAction = computed(() => actionOptions.value.find(a => a.value === form.actionType) || null)
const currentTriggerLabel = computed(() => currentTrigger.value?.label || '（请选择触发条件）')
const currentActionLabel = computed(() => currentAction.value?.label || '（请选择执行动作）')
const currentActionDesc = computed(() => currentAction.value?.description || '')
const currentTriggerParams = computed(() => currentTrigger.value?.params || [])
const currentActionParams = computed(() => currentAction.value?.params || [])

function describeParams (cfg) {
  if (!cfg) return ''
  return Object.entries(cfg)
    .filter(([, v]) => v !== null && v !== undefined && v !== '')
    .map(([k, v]) => `${k}=${typeof v === 'boolean' ? (v ? '是' : '否') : v}`)
    .join('，')
}

async function loadOptions () {
  try {
    const data = await automationRuleOptionsApi()
    triggerOptions.value = data.triggers || []
    actionOptions.value = data.actions || []
  } catch (e) {
    ElMessage.error(e.message || '规则可选项加载失败')
  }
}

async function loadPage () {
  loading.value = true
  try {
    const data = await automationRulePageApi({
      current: page.current,
      size: page.size,
      keyword: filters.keyword || undefined,
      triggerType: filters.triggerType || undefined,
      enabled: filters.enabled === null ? undefined : filters.enabled
    })
    rows.value = data.records || []
    total.value = data.total || 0
  } finally {
    loading.value = false
  }
}

function resetFilters () {
  Object.assign(filters, { keyword: '', triggerType: '', enabled: null })
  page.current = 1
  loadPage()
}

function fillDefaults (params, target) {
  params.forEach(p => {
    if (target[p.key] === undefined) target[p.key] = p.default
  })
}

function onTriggerChange () {
  form.triggerConfig = {}
  fillDefaults(currentTriggerParams.value, form.triggerConfig)
}

function onActionChange () {
  form.actionConfig = {}
  fillDefaults(currentActionParams.value, form.actionConfig)
}

function openCreate () {
  Object.assign(form, emptyForm())
  dialog.targetId = null
  dialog.mode = 'create'
  if (triggerOptions.value.length) {
    form.triggerType = triggerOptions.value[0].value
    onTriggerChange()
  }
  if (actionOptions.value.length) {
    form.actionType = actionOptions.value[0].value
    onActionChange()
  }
  dialog.visible = true
}

function openEdit (row) {
  Object.assign(form, {
    ruleName: row.ruleName,
    triggerType: row.triggerType,
    actionType: row.actionType,
    triggerConfig: { ...(row.triggerConfig || {}) },
    actionConfig: { ...(row.actionConfig || {}) },
    enabled: !!row.enabled,
    remark: row.remark || ''
  })
  fillDefaults(currentTriggerParams.value, form.triggerConfig)
  fillDefaults(currentActionParams.value, form.actionConfig)
  dialog.targetId = row.ruleId
  dialog.mode = 'edit'
  dialog.visible = true
}

async function submitForm () {
  if (!(await formRef.value?.validate().catch(() => false))) return
  dialog.loading = true
  try {
    const payload = {
      ruleName: form.ruleName,
      triggerType: form.triggerType,
      actionType: form.actionType,
      triggerConfig: form.triggerConfig,
      actionConfig: form.actionConfig,
      enabled: form.enabled,
      remark: form.remark
    }
    if (dialog.mode === 'create') {
      await automationRuleCreateApi(payload)
      ElMessage.success('新增成功')
    } else {
      await automationRuleUpdateApi(dialog.targetId, payload)
      ElMessage.success('保存成功')
    }
    dialog.visible = false
    await loadPage()
  } finally {
    dialog.loading = false
  }
}

async function toggle (row, value) {
  const old = row.enabled
  try {
    await automationRuleToggleApi(row.ruleId, value)
    ElMessage.success(value ? '规则已启用' : '规则已停用')
    row.enabled = value
  } catch (e) {
    row.enabled = old
    ElMessage.error(e.message || '操作失败')
  }
}

async function runNow (row) {
  try {
    const stat = await automationRuleRunApi(row.ruleId)
    ElMessage.success(`执行完成：${stat.result || ('命中 ' + (stat.matched || 0) + ' 条')}`)
    await loadPage()
  } catch (e) {
    ElMessage.error(e.message || '执行失败')
  }
}

async function openLogs (row) {
  logDrawer.ruleId = row.ruleId
  logDrawer.ruleName = row.ruleName
  logDrawer.rows = []
  logDrawer.visible = true
  logDrawer.loading = true
  try {
    logDrawer.rows = await automationRuleLogsApi(row.ruleId, 50) || []
  } catch (e) {
    ElMessage.error(e.message || '日志加载失败')
  } finally {
    logDrawer.loading = false
  }
}

async function remove (row) {
  try {
    await ElMessageBox.confirm(`确认删除规则「${row.ruleName}」吗？`, '提示', { type: 'warning' })
    await automationRuleDeleteApi(row.ruleId)
    ElMessage.success('删除成功')
    await loadPage()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '删除失败')
  }
}

onMounted(async () => {
  await loadOptions()
  await loadPage()
})
</script>

<style scoped>
.rule-preview {
  margin-bottom: 18px;
}
.rule-cell {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.rule-params {
  font-size: 12px;
  color: #909399;
}
.run-result {
  font-size: 12px;
  color: #909399;
  margin-top: 2px;
}
.action-desc {
  margin: -8px 0 18px 110px;
  font-size: 12px;
  color: #909399;
}
</style>
