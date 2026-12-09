<template>
  <div class="rate-page">
    <el-card shadow="never" class="main-card">
      <div class="toolbar">
        <div class="tl">
          <span class="title">人力成本费率</span>
          <el-tooltip placement="bottom">
            <template #content>
              归集工时成本时按此匹配，优先级：<br>
              按人 &gt; 按岗位 &gt; 按角色 &gt; 按部门<br>
              同级取生效日最新的一条
            </template>
            <el-tag size="small" type="info" effect="plain">匹配优先级说明</el-tag>
          </el-tooltip>
        </div>
        <div class="tr">
          <el-button type="primary" :icon="Plus" @click="openForm()">新增费率</el-button>
          <el-button :icon="Refresh" circle @click="load" />
        </div>
      </div>

      <el-alert type="info" :closable="false" show-icon class="tip"
                title="费率按“人天单价”录入，系统自动除以 8 换算时薪；已归集的历史成本不随费率变动，需要重算只能红冲后重新归集。" />

      <el-table :data="rows" v-loading="loading" stripe>
        <el-table-column label="适用范围" min-width="200">
          <template #default="{ row }">
            <el-tag size="small" :type="scopeTagType(row.scope_type)" effect="plain">{{ scopeLabel(row.scope_type) }}</el-tag>
            <span class="scope-name">{{ row.scope_name || ('#' + row.scope_id) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="人天单价" width="120" align="right">
          <template #default="{ row }">{{ (Number(row.rate_per_hour) * 8).toFixed(0) }} 元</template>
        </el-table-column>
        <el-table-column label="时薪" width="110" align="right">
          <template #default="{ row }">{{ Number(row.rate_per_hour).toFixed(2) }} 元</template>
        </el-table-column>
        <el-table-column prop="subject_name" label="归集科目" width="140" />
        <el-table-column label="生效期" width="200">
          <template #default="{ row }">
            {{ row.valid_from }} ~ {{ row.valid_to || '长期' }}
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip />
        <el-table-column label="操作" width="130" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="openForm(row)">编辑</el-button>
            <el-button link type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialog" :title="form.rateId ? '编辑费率' : '新增费率'" width="520px">
      <el-form :model="form" label-width="100px">
        <el-form-item label="适用范围" required>
          <el-select v-model="form.scopeType" style="width: 130px" @change="onScopeTypeChange">
            <el-option label="按人" value="USER" />
            <el-option label="按岗位" value="POSITION" />
            <el-option label="按角色" value="ROLE" />
            <el-option label="按部门" value="DEPT" />
          </el-select>
          <el-select v-model="form.scopeId" filterable placeholder="选择对象" style="width: 230px; margin-left: 8px">
            <el-option v-for="o in scopeOptions" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="人天单价" required>
          <el-input-number v-model="dayRate" :min="0" :step="50" :controls="false" style="width: 140px" />
          <span class="unit">元/人天</span>
          <span class="hint">= 时薪 {{ (Number(dayRate || 0) / 8).toFixed(2) }} 元</span>
        </el-form-item>
        <el-form-item label="归集科目" required>
          <el-select v-model="form.costSubjectId" filterable style="width: 100%">
            <el-option v-for="s in subjects" :key="s.subject_id"
                       :label="(s.parent_id ? '　' : '') + s.subject_name" :value="s.subject_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="生效日期">
          <el-date-picker v-model="form.validFrom" type="date" value-format="YYYY-MM-DD" style="width: 160px" />
          <span class="unit">至</span>
          <el-date-picker v-model="form.validTo" type="date" value-format="YYYY-MM-DD"
                          placeholder="留空=长期" style="width: 160px" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" placeholder="如：2026 年调薪后标准" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { costRateListApi, costRateSaveApi, costRateDeleteApi, pmsSubjectsApi } from '@/api/rdm'
import { workspaceUsersApi, positionListApi, roleListApi, deptListApi } from '@/api/system'

const loading = ref(false)
const saving = ref(false)
const rows = ref([])
const subjects = ref([])
const dialog = ref(false)
const dayRate = ref(600)

const form = reactive({
  rateId: null, scopeType: 'POSITION', scopeId: null,
  costSubjectId: null, validFrom: '', validTo: '', remark: ''
})

const scopeOptions = ref([])
const cache = { USER: null, POSITION: null, ROLE: null, DEPT: null }

const scopeLabel = (t) => ({ USER: '按人', POSITION: '按岗位', ROLE: '按角色', DEPT: '按部门' }[t] || t)
const scopeTagType = (t) => ({ USER: 'success', POSITION: 'primary', ROLE: 'warning', DEPT: 'info' }[t] || 'info')

async function loadScopeOptions(type) {
  if (cache[type]) {
    scopeOptions.value = cache[type]
    return
  }
  let list = []
  if (type === 'USER') {
    const users = await workspaceUsersApi() || []
    list = users.map(u => ({ value: u.user_id, label: u.user_realname }))
  } else if (type === 'POSITION') {
    const ps = await positionListApi() || []
    list = ps.map(p => ({ value: p.position_id || p.id, label: p.name || p.positionName }))
  } else if (type === 'ROLE') {
    const rs = await roleListApi() || []
    list = rs.map(r => ({ value: r.role_id, label: r.role_name }))
  } else {
    const ds = await deptListApi() || []
    list = (Array.isArray(ds) ? ds : ds.list || []).map(d => ({ value: d.dept_id, label: d.dept_name }))
  }
  cache[type] = list
  scopeOptions.value = list
}

function onScopeTypeChange() {
  form.scopeId = null
  loadScopeOptions(form.scopeType)
}

async function load() {
  loading.value = true
  try {
    rows.value = await costRateListApi() || []
  } finally {
    loading.value = false
  }
}

async function openForm(row) {
  if (!subjects.value.length) subjects.value = await pmsSubjectsApi() || []
  await loadScopeOptions(row?.scope_type || form.scopeType)
  Object.assign(form, row ? {
    rateId: row.rate_id, scopeType: row.scope_type, scopeId: row.scope_id,
    costSubjectId: row.cost_subject_id, validFrom: row.valid_from,
    validTo: row.valid_to, remark: row.remark
  } : {
    rateId: null, scopeType: 'POSITION', scopeId: null,
    costSubjectId: null, validFrom: new Date().toISOString().slice(0, 10), validTo: '', remark: ''
  })
  dayRate.value = row ? Number(row.rate_per_hour) * 8 : 600
  dialog.value = true
}

async function save() {
  if (!form.scopeId) return ElMessage.warning('请选择适用范围')
  if (!form.costSubjectId) return ElMessage.warning('请选择归集科目')
  saving.value = true
  try {
    await costRateSaveApi({
      scopeType: form.scopeType,
      scopeId: form.scopeId,
      ratePerHour: Number((Number(dayRate.value) / 8).toFixed(2)),
      costSubjectId: form.costSubjectId,
      validFrom: form.validFrom,
      validTo: form.validTo || null,
      remark: form.remark
    })
    ElMessage.success('已保存')
    dialog.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function remove(row) {
  await ElMessageBox.confirm('删除后该对象将回退到上一级费率匹配，确认删除？', '删除费率', { type: 'warning' })
  await costRateDeleteApi(row.rate_id)
  ElMessage.success('已删除')
  await load()
}

onMounted(async () => {
  await load()
  await loadScopeOptions('POSITION')
})
</script>

<style scoped>
.rate-page { padding: 4px; }
.main-card { border-radius: 10px; }
.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.toolbar .tl { display: flex; align-items: center; gap: 10px; }
.toolbar .title { font-size: 16px; font-weight: 600; }
.toolbar .tr { display: flex; gap: 8px; align-items: center; }
.tip { margin-bottom: 12px; }
.scope-name { margin-left: 8px; font-weight: 500; }
.unit { margin: 0 8px; color: #606266; font-size: 13px; }
.hint { color: #909399; font-size: 12px; }
</style>
