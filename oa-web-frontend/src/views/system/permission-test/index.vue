<template>
  <div class="permission-test-page">
    <section class="surface page-heading">
      <div>
        <p class="kicker">ACCESS CONTROL LAB</p>
        <h2>权限测试管理</h2>
        <p class="subtitle">验证运行时授权结果，定位权限来自哪个角色。</p>
      </div>
      <div class="heading-actions">
        <span class="runtime-state" :class="overview.accountActive ? 'online' : 'offline'">
          <i />{{ overview.accountActive ? '账号有效' : '账号不可用' }}
        </span>
        <el-tooltip content="重新读取角色和权限目录" placement="bottom">
          <el-button :icon="Refresh" :loading="loading" circle aria-label="刷新" @click="load" />
        </el-tooltip>
      </div>
    </section>

    <section class="surface account-strip" v-loading="loading">
      <div class="identity-block">
        <span class="avatar"><el-icon><UserFilled /></el-icon></span>
        <div>
          <strong>{{ overview.userRealname || overview.userName || `用户 ${overview.userId || '-'}` }}</strong>
          <span>{{ overview.userName || '-' }} · ID {{ overview.userId || '-' }}</span>
        </div>
      </div>
      <div class="account-metric"><span>生效角色</span><strong>{{ overview.roles.length }}</strong></div>
      <div class="account-metric"><span>有效权限</span><strong>{{ overview.permissions.length }}</strong></div>
      <div class="account-metric scope-metric"><span>数据范围</span><strong>{{ scopeName(overview.dataScope) }}</strong></div>
      <div class="effective-roles">
        <el-tag v-for="role in overview.roles" :key="role.roleId" effect="plain">{{ role.roleName }}</el-tag>
        <span v-if="!overview.roles.length" class="empty-copy">无生效角色</span>
      </div>
    </section>

    <div class="workbench">
      <aside class="surface test-config">
        <header class="section-head">
          <div><h3>测试配置</h3><p>单次最多 {{ limits.maxRoles }} 个角色、{{ limits.maxPermissions }} 个权限点</p></div>
          <el-icon><Operation /></el-icon>
        </header>

        <el-form label-position="top">
          <el-form-item label="测试场景">
            <el-radio-group v-model="targetType" class="scenario-switch" @change="applyScenario">
              <el-radio-button value="CURRENT_USER">当前账号</el-radio-button>
              <el-radio-button value="ROLE_MATRIX">角色对比</el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item v-if="targetType === 'ROLE_MATRIX'" label="受测角色">
            <el-select v-model="selectedRoleIds" multiple collapse-tags :max-collapse-tags="2" filterable
              placeholder="选择要对比的角色" class="full-control" @change="enforceRoleLimit">
              <el-option v-for="role in roles" :key="role.roleId"
                :label="`${role.roleName} (${role.roleCode})`" :value="role.roleId" />
            </el-select>
          </el-form-item>

          <el-form-item label="权限范围">
            <el-select v-model="selectedPermissionCodes" multiple collapse-tags :max-collapse-tags="2" filterable
              placeholder="选择权限点" class="full-control" @change="enforcePermissionLimit">
              <el-option-group v-for="group in permissionGroups" :key="group.module" :label="moduleName(group.module)">
                <el-option v-for="item in group.items" :key="item.permissionCode"
                  :label="item.permissionName" :value="item.permissionCode">
                  <span>{{ item.permissionName }}</span><small>{{ item.permissionCode }}</small>
                </el-option>
              </el-option-group>
            </el-select>
          </el-form-item>

          <div class="quick-select">
            <button v-for="module in modules" :key="module" type="button"
              :class="{ active: selectedModule === module }" @click="selectModule(module)">
              {{ moduleName(module) }}
            </button>
          </div>

          <div class="selection-footer">
            <span>已选 {{ selectedPermissionCodes.length }} 项</span>
            <el-button link type="primary" @click="selectCurrentPermissions">按当前账号</el-button>
            <el-button link @click="selectedPermissionCodes = []">清空</el-button>
          </div>

          <el-button type="primary" class="run-button" :icon="VideoPlay" :loading="running"
            :disabled="!canRun" @click="runTest">执行权限测试</el-button>
        </el-form>

        <div v-if="history.length" class="run-history">
          <div class="subhead"><span>最近运行</span><button type="button" @click="history = []">清除</button></div>
          <button v-for="item in history" :key="item.runId" type="button" class="history-row"
            :class="{ selected: result?.runId === item.runId }" @click="result = item">
            <span><b>{{ item.runId }}</b>{{ item.targetType === 'CURRENT_USER' ? '当前账号' : '角色对比' }}</span>
            <small>{{ formatTime(item.executedAt) }}</small>
          </button>
        </div>
      </aside>

      <main class="surface result-panel" v-loading="running">
        <template v-if="result">
          <header class="result-heading">
            <div>
              <span class="run-id">{{ result.runId }}</span>
              <h3>{{ result.targetType === 'CURRENT_USER' ? '当前账号权限审计' : '角色授权矩阵' }}</h3>
              <p>{{ formatTime(result.executedAt) }}</p>
            </div>
            <el-tag type="success" effect="plain">服务端已执行</el-tag>
          </header>

          <div class="result-summary">
            <div><span>判定总数</span><strong>{{ result.summary.totalChecks }}</strong></div>
            <div class="allowed"><span>允许</span><strong>{{ result.summary.grantedCount }}</strong></div>
            <div class="blocked"><span>拒绝</span><strong>{{ result.summary.deniedCount }}</strong></div>
            <div><span>授权覆盖率</span><strong>{{ result.summary.grantRate }}%</strong></div>
          </div>

          <div class="matrix-wrap">
            <el-table :data="result.subjects" border height="100%" class="matrix-table">
              <el-table-column fixed label="受测主体" width="188">
                <template #default="{ row }">
                  <div class="subject-cell">
                    <strong>{{ row.subjectName }}</strong>
                    <span v-if="row.subjectType === 'ROLE'">{{ row.roleCode }} · {{ scopeName(row.dataScope) }}</span>
                    <span v-else>{{ row.roles?.map(item => item.roleName).join('、') || '无生效角色' }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column v-for="permission in result.permissions" :key="permission.permissionCode" :width="154">
                <template #header>
                  <el-tooltip :content="permission.permissionCode" placement="top">
                    <div class="permission-head"><strong>{{ permission.permissionName }}</strong><span>{{ moduleName(permission.module) }}</span></div>
                  </el-tooltip>
                </template>
                <template #default="{ row }">
                  <button v-if="decisionFor(row.subjectKey, permission.permissionCode)" type="button"
                    class="decision-cell"
                    :class="decisionFor(row.subjectKey, permission.permissionCode).granted ? 'granted' : 'denied'"
                    @click="openDecision(row, permission)">
                    <el-icon><CircleCheck v-if="decisionFor(row.subjectKey, permission.permissionCode).granted" /><CircleClose v-else /></el-icon>
                    <span>{{ decisionFor(row.subjectKey, permission.permissionCode).granted ? '允许' : '拒绝' }}</span>
                  </button>
                </template>
              </el-table-column>
            </el-table>
          </div>
          <p class="matrix-hint"><el-icon><InfoFilled /></el-icon>点击判定单元格查看服务端返回的授权依据</p>
        </template>

        <div v-else class="empty-result">
          <span><el-icon><DataAnalysis /></el-icon></span><h3>暂无测试结果</h3><p>选择受测范围后执行测试</p>
        </div>
      </main>
    </div>

    <section class="surface action-section">
      <header class="section-head action-head">
        <div><h3>受保护接口演练</h3><p>真实调用后端权限守卫，不写入业务数据</p></div>
        <el-tag type="info" effect="plain">无副作用</el-tag>
      </header>
      <div class="action-list">
        <div v-for="item in actions" :key="item.key" class="action-row">
          <span class="action-icon"><el-icon><Lock /></el-icon></span>
          <div class="action-copy"><strong>{{ item.name }}</strong><code>{{ item.permissionCode }}</code></div>
          <el-tag :type="item.available ? 'success' : 'danger'" effect="plain" size="small">
            {{ item.available ? '预计允许' : '预计拒绝' }}
          </el-tag>
          <el-button plain :type="item.available ? 'primary' : 'danger'" :loading="actionLoading === item.key"
            @click="runAction(item)">发起请求</el-button>
        </div>
      </div>
    </section>

    <el-drawer v-model="drawerVisible" title="判定详情" size="420px">
      <div v-if="activeDecision" class="decision-detail">
        <div class="detail-verdict" :class="activeDecision.decision.granted ? 'granted' : 'denied'">
          <el-icon><CircleCheck v-if="activeDecision.decision.granted" /><CircleClose v-else /></el-icon>
          <div><strong>{{ activeDecision.decision.granted ? '允许访问' : '拒绝访问' }}</strong><span>{{ activeDecision.decision.reason }}</span></div>
        </div>

        <dl>
          <div><dt>受测主体</dt><dd>{{ activeDecision.subject.subjectName }}</dd></div>
          <div><dt>权限名称</dt><dd>{{ activeDecision.permission.permissionName }}</dd></div>
          <div><dt>权限码</dt><dd><code>{{ activeDecision.permission.permissionCode }}</code></dd></div>
          <div><dt>所属模块</dt><dd>{{ moduleName(activeDecision.permission.module) }}</dd></div>
        </dl>

        <div v-if="activeDecision.decision.evidence?.effectiveRoles" class="evidence-block">
          <h4>生效角色</h4>
          <div class="evidence-list">
            <span v-for="role in activeDecision.decision.evidence.effectiveRoles" :key="role.roleId">{{ role.roleName }} <code>{{ role.roleCode }}</code></span>
            <p v-if="!activeDecision.decision.evidence.effectiveRoles.length">无生效角色</p>
          </div>
        </div>

        <div v-if="activeDecision.decision.evidence?.grantedByRoles" class="evidence-block">
          <h4>授权来源</h4>
          <div class="evidence-list">
            <span v-for="role in activeDecision.decision.evidence.grantedByRoles" :key="role.roleId">{{ role.roleName }} <code>{{ role.roleCode }}</code></span>
            <p v-if="!activeDecision.decision.evidence.grantedByRoles.length">没有角色直接授予该权限</p>
          </div>
        </div>

        <div v-if="activeDecision.decision.evidence?.directRoleGrant !== undefined" class="evidence-block">
          <h4>角色授权配置</h4>
          <p>{{ activeDecision.decision.evidence.directRoleGrant ? '存在直接授权记录' : '不存在直接授权记录' }}</p>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { CircleCheck, CircleClose, DataAnalysis, InfoFilled, Lock, Operation, Refresh, UserFilled, VideoPlay } from '@element-plus/icons-vue'
import { permissionTestActionApi, permissionTestCatalogApi, permissionTestOverviewApi, permissionTestRunApi } from '@/api/system'

const loading = ref(false)
const running = ref(false)
const actionLoading = ref('')
const targetType = ref('CURRENT_USER')
const selectedRoleIds = ref([])
const selectedPermissionCodes = ref([])
const selectedModule = ref('')
const overview = ref({ userId: null, accountActive: false, dataScope: '', roles: [], permissions: [] })
const permissions = ref([])
const roles = ref([])
const modules = ref([])
const actions = ref([])
const limits = ref({ maxRoles: 8, maxPermissions: 20 })
const result = ref(null)
const history = ref([])
const drawerVisible = ref(false)
const activeDecision = ref(null)

const permissionGroups = computed(() => modules.value.map(module => ({
  module,
  items: permissions.value.filter(item => item.module === module)
})).filter(group => group.items.length))

const canRun = computed(() => selectedPermissionCodes.value.length > 0 &&
  (targetType.value === 'CURRENT_USER' || selectedRoleIds.value.length > 0))

function scopeName(value) {
  return ({ SELF: '仅本人', DEPT: '本部门', DEPT_TREE: '本部门及下级', ALL: '全部数据' })[value] || value || '-'
}

function moduleName(value) {
  return ({ system: '系统治理', task: '任务协作', process: '流程审批', attendance: '考勤', mail: '邮件', notice: '公告', ai: '智能助手' })[value] || value || '其他'
}

function formatTime(value) {
  if (!value) return '-'
  return new Date(value).toLocaleString('zh-CN', { hour12: false })
}

function applyScenario(value) {
  if (value === 'CURRENT_USER') {
    selectCurrentPermissions()
    return
  }
  selectedRoleIds.value = roles.value.slice(0, Math.min(3, limits.value.maxRoles)).map(item => item.roleId)
  if (!selectedPermissionCodes.value.length) selectModule(modules.value[0])
}

function selectCurrentPermissions() {
  const registered = new Set(permissions.value.map(item => item.permissionCode))
  const current = overview.value.permissions.filter(code => registered.has(code))
  selectedPermissionCodes.value = (current.length ? current : permissions.value.map(item => item.permissionCode))
    .slice(0, limits.value.maxPermissions)
  selectedModule.value = ''
}

function selectModule(module) {
  if (!module) return
  selectedModule.value = module
  selectedPermissionCodes.value = permissions.value.filter(item => item.module === module)
    .map(item => item.permissionCode).slice(0, limits.value.maxPermissions)
}

function enforceRoleLimit(values) {
  if (values.length <= limits.value.maxRoles) return
  selectedRoleIds.value = values.slice(0, limits.value.maxRoles)
  ElMessage.warning(`单次最多选择 ${limits.value.maxRoles} 个角色`)
}

function enforcePermissionLimit(values) {
  if (values.length <= limits.value.maxPermissions) return
  selectedPermissionCodes.value = values.slice(0, limits.value.maxPermissions)
  ElMessage.warning(`单次最多选择 ${limits.value.maxPermissions} 个权限点`)
}

async function load() {
  loading.value = true
  try {
    const [nextOverview, catalog] = await Promise.all([permissionTestOverviewApi(), permissionTestCatalogApi()])
    overview.value = { roles: [], permissions: [], ...nextOverview }
    permissions.value = catalog?.permissions || []
    roles.value = catalog?.roles || []
    modules.value = catalog?.modules || [...new Set(permissions.value.map(item => item.module))]
    actions.value = catalog?.actions || []
    limits.value = { ...limits.value, ...(catalog?.limits || {}) }
    if (!selectedPermissionCodes.value.length) selectCurrentPermissions()
  } finally {
    loading.value = false
  }
}

async function runTest() {
  if (!canRun.value) return
  running.value = true
  try {
    const nextResult = await permissionTestRunApi({
      targetType: targetType.value,
      roleIds: targetType.value === 'ROLE_MATRIX' ? selectedRoleIds.value : [],
      permissionCodes: selectedPermissionCodes.value
    })
    result.value = nextResult
    history.value = [nextResult, ...history.value.filter(item => item.runId !== nextResult.runId)].slice(0, 6)
    ElMessage.success(`测试完成：${nextResult.summary.totalChecks} 项判定`)
  } finally {
    running.value = false
  }
}

function decisionFor(subjectKey, permissionCode) {
  return result.value?.decisions?.find(item => item.subjectKey === subjectKey && item.permissionCode === permissionCode)
}

function openDecision(subject, permission) {
  const decision = decisionFor(subject.subjectKey, permission.permissionCode)
  if (!decision) return
  activeDecision.value = { subject, permission, decision }
  drawerVisible.value = true
}

async function runAction(item) {
  actionLoading.value = item.key
  try {
    const response = await permissionTestActionApi(item.key)
    ElMessage.success(response?.message || '后端权限校验通过')
  } finally {
    actionLoading.value = ''
  }
}

onMounted(load)
</script>

<style scoped>
.permission-test-page { display: flex; flex-direction: column; gap: 16px; max-width: 1600px; margin: 0 auto; color: var(--oa-text); }
.surface { background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 8px; box-shadow: 0 4px 16px var(--oa-shadow); }
.page-heading { display: flex; align-items: center; justify-content: space-between; gap: 20px; padding: 19px 22px; }
.kicker { margin: 0 0 4px; color: var(--oa-primary); font-size: 10px; font-weight: 700; letter-spacing: 1px; }
.page-heading h2, .section-head h3, .result-heading h3 { margin: 0; color: var(--oa-text); letter-spacing: 0; }
.page-heading h2 { font-size: 20px; }
.subtitle, .section-head p, .result-heading p { margin: 5px 0 0; color: var(--oa-muted); font-size: 12px; }
.heading-actions { display: flex; align-items: center; gap: 12px; }
.runtime-state { display: flex; align-items: center; gap: 7px; color: var(--oa-muted); font-size: 12px; }
.runtime-state i { width: 7px; height: 7px; border-radius: 50%; background: var(--oa-danger); box-shadow: 0 0 0 4px color-mix(in srgb, var(--oa-danger) 13%, transparent); }
.runtime-state.online i { background: var(--oa-success); box-shadow: 0 0 0 4px color-mix(in srgb, var(--oa-success) 13%, transparent); }
.account-strip { display: grid; grid-template-columns: minmax(230px, 1.4fr) repeat(3, minmax(90px, .55fr)) minmax(230px, 1.2fr); align-items: stretch; min-height: 82px; overflow: hidden; }
.identity-block, .account-metric, .effective-roles { display: flex; align-items: center; padding: 16px 20px; }
.identity-block { gap: 12px; }
.avatar { display: grid; width: 40px; height: 40px; flex: 0 0 auto; place-items: center; color: #fff; border-radius: 7px; background: var(--oa-primary); font-size: 20px; }
.identity-block div, .subject-cell { display: grid; gap: 4px; min-width: 0; }
.identity-block strong { color: var(--oa-text); font-size: 14px; }
.identity-block span, .subject-cell span { color: var(--oa-muted); font-size: 11px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.account-metric { flex-direction: column; align-items: flex-start; justify-content: center; gap: 4px; border-left: 1px solid var(--oa-border); }
.account-metric span { color: var(--oa-muted); font-size: 11px; }
.account-metric strong { color: var(--oa-text); font-size: 18px; }
.scope-metric strong { font-size: 14px; }
.effective-roles { align-content: center; flex-wrap: wrap; gap: 6px; border-left: 1px solid var(--oa-border); }
.empty-copy { color: var(--oa-muted); font-size: 12px; }
.workbench { display: grid; grid-template-columns: 340px minmax(0, 1fr); gap: 16px; min-height: 570px; }
.test-config { min-width: 0; padding: 20px; }
.section-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; margin-bottom: 18px; }
.section-head h3, .result-heading h3 { font-size: 16px; }
.section-head > .el-icon { color: var(--oa-primary); font-size: 20px; }
.test-config :deep(.el-form-item) { margin-bottom: 17px; }
.test-config :deep(.el-form-item__label) { color: var(--oa-text); font-size: 12px; font-weight: 600; }
.scenario-switch { display: grid; grid-template-columns: repeat(2, 1fr); width: 100%; }
.scenario-switch :deep(.el-radio-button), .scenario-switch :deep(.el-radio-button__inner) { width: 100%; }
.full-control { width: 100%; }
.test-config :deep(.el-select-dropdown__item small) { float: right; color: var(--oa-muted); font-family: Consolas, monospace; }
.quick-select { display: flex; flex-wrap: wrap; gap: 6px; margin: -4px 0 10px; }
.quick-select button { height: 27px; padding: 0 9px; color: var(--oa-muted); background: var(--oa-surface-muted); border: 1px solid var(--oa-border); border-radius: 5px; cursor: pointer; font-size: 11px; }
.quick-select button:hover, .quick-select button.active { color: var(--oa-primary); border-color: color-mix(in srgb, var(--oa-primary) 45%, var(--oa-border)); background: var(--oa-primary-soft); }
.selection-footer { display: flex; align-items: center; min-height: 30px; margin-bottom: 14px; color: var(--oa-muted); font-size: 11px; }
.selection-footer span { margin-right: auto; }
.selection-footer :deep(.el-button + .el-button) { margin-left: 8px; }
.run-button { width: 100%; height: 40px; }
.run-history { margin-top: 22px; padding-top: 17px; border-top: 1px solid var(--oa-border); }
.subhead { display: flex; justify-content: space-between; margin-bottom: 8px; color: var(--oa-text); font-size: 12px; font-weight: 600; }
.subhead button { padding: 0; color: var(--oa-muted); background: none; border: 0; cursor: pointer; font-size: 11px; }
.history-row { display: flex; width: 100%; align-items: center; justify-content: space-between; gap: 8px; padding: 9px 8px; color: var(--oa-text); background: transparent; border: 0; border-left: 2px solid transparent; cursor: pointer; text-align: left; }
.history-row:hover, .history-row.selected { background: var(--oa-hover); border-left-color: var(--oa-primary); }
.history-row > span { display: grid; gap: 2px; font-size: 11px; }
.history-row b { font-family: Consolas, monospace; font-size: 11px; }
.history-row small { flex: 0 0 auto; color: var(--oa-muted); font-size: 10px; }
.result-panel { display: flex; min-width: 0; flex-direction: column; padding: 20px; overflow: hidden; }
.result-heading { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; }
.run-id { display: block; margin-bottom: 4px; color: var(--oa-primary); font-family: Consolas, monospace; font-size: 10px; font-weight: 700; }
.result-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); margin-bottom: 16px; border: 1px solid var(--oa-border); border-radius: 7px; }
.result-summary div { display: flex; align-items: center; justify-content: space-between; min-height: 58px; padding: 10px 14px; border-left: 1px solid var(--oa-border); }
.result-summary div:first-child { border-left: 0; }
.result-summary span { color: var(--oa-muted); font-size: 11px; }
.result-summary strong { color: var(--oa-text); font-size: 19px; }
.result-summary .allowed strong { color: var(--oa-success); }
.result-summary .blocked strong { color: var(--oa-danger); }
.matrix-wrap { min-height: 335px; flex: 1; overflow: hidden; }
.matrix-table { width: 100%; }
.permission-head { display: grid; gap: 3px; line-height: 1.3; }
.permission-head strong { overflow: hidden; color: var(--oa-text); font-size: 11px; text-overflow: ellipsis; white-space: nowrap; }
.permission-head span { color: var(--oa-muted); font-size: 10px; font-weight: 400; }
.subject-cell strong { overflow: hidden; color: var(--oa-text); font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.decision-cell { display: flex; width: 100%; height: 34px; align-items: center; justify-content: center; gap: 6px; border: 1px solid; border-radius: 5px; cursor: pointer; font-size: 11px; }
.decision-cell.granted { color: #15896f; border-color: color-mix(in srgb, var(--oa-success) 35%, var(--oa-border)); background: color-mix(in srgb, var(--oa-success) 9%, var(--oa-surface)); }
.decision-cell.denied { color: #cf4f63; border-color: color-mix(in srgb, var(--oa-danger) 30%, var(--oa-border)); background: color-mix(in srgb, var(--oa-danger) 7%, var(--oa-surface)); }
.matrix-hint { display: flex; align-items: center; gap: 5px; margin: 11px 0 0; color: var(--oa-muted); font-size: 10px; }
.empty-result { display: grid; flex: 1; place-content: center; justify-items: center; color: var(--oa-muted); }
.empty-result > span { display: grid; width: 58px; height: 58px; place-items: center; color: var(--oa-primary); border: 1px solid var(--oa-border); border-radius: 8px; background: var(--oa-surface-muted); font-size: 26px; }
.empty-result h3 { margin: 16px 0 5px; color: var(--oa-text); font-size: 15px; }
.empty-result p { margin: 0; font-size: 12px; }
.action-section { padding: 20px; }
.action-head { margin-bottom: 12px; }
.action-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); border: 1px solid var(--oa-border); border-radius: 7px; overflow: hidden; }
.action-row { display: grid; grid-template-columns: 34px minmax(0, 1fr) auto auto; align-items: center; gap: 10px; min-height: 72px; padding: 12px; border-left: 1px solid var(--oa-border); }
.action-row:first-child { border-left: 0; }
.action-icon { display: grid; width: 34px; height: 34px; place-items: center; color: var(--oa-primary); border-radius: 6px; background: var(--oa-primary-soft); }
.action-copy { display: grid; min-width: 0; gap: 4px; }
.action-copy strong { overflow: hidden; color: var(--oa-text); font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.action-copy code { overflow: hidden; color: var(--oa-muted); font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }
.decision-detail { color: var(--oa-text); }
.detail-verdict { display: flex; align-items: flex-start; gap: 11px; padding: 14px; border: 1px solid; border-radius: 7px; }
.detail-verdict > .el-icon { margin-top: 2px; font-size: 22px; }
.detail-verdict div { display: grid; gap: 5px; }
.detail-verdict strong { font-size: 14px; }
.detail-verdict span { color: var(--oa-muted); font-size: 12px; line-height: 1.6; }
.detail-verdict.granted { color: #15896f; border-color: color-mix(in srgb, var(--oa-success) 35%, var(--oa-border)); background: color-mix(in srgb, var(--oa-success) 8%, var(--oa-surface)); }
.detail-verdict.denied { color: #cf4f63; border-color: color-mix(in srgb, var(--oa-danger) 30%, var(--oa-border)); background: color-mix(in srgb, var(--oa-danger) 7%, var(--oa-surface)); }
.decision-detail dl { margin: 20px 0; }
.decision-detail dl div { display: grid; grid-template-columns: 86px minmax(0, 1fr); padding: 11px 0; border-bottom: 1px solid var(--oa-border); }
.decision-detail dt { color: var(--oa-muted); font-size: 12px; }
.decision-detail dd { margin: 0; color: var(--oa-text); font-size: 12px; overflow-wrap: anywhere; }
.decision-detail code, .evidence-list code { color: var(--oa-primary); font-family: Consolas, monospace; }
.evidence-block { margin-top: 20px; }
.evidence-block h4 { margin: 0 0 9px; color: var(--oa-text); font-size: 12px; }
.evidence-block > p, .evidence-list p { margin: 0; color: var(--oa-muted); font-size: 12px; }
.evidence-list { display: grid; border-top: 1px solid var(--oa-border); }
.evidence-list span { display: flex; justify-content: space-between; gap: 10px; padding: 9px 0; border-bottom: 1px solid var(--oa-border); font-size: 12px; }
@media (max-width: 1200px) {
  .account-strip { grid-template-columns: minmax(220px, 1.5fr) repeat(3, minmax(85px, .6fr)); }
  .effective-roles { grid-column: 1 / -1; border-top: 1px solid var(--oa-border); border-left: 0; }
  .action-list { grid-template-columns: 1fr; }
  .action-row { border-top: 1px solid var(--oa-border); border-left: 0; }
  .action-row:first-child { border-top: 0; }
}
@media (max-width: 900px) {
  .workbench { grid-template-columns: 1fr; }
  .result-panel { min-height: 520px; }
}
@media (max-width: 640px) {
  .page-heading { align-items: flex-start; padding: 16px; }
  .subtitle { max-width: 240px; }
  .account-strip { grid-template-columns: 1fr 1fr; }
  .identity-block { grid-column: 1 / -1; }
  .account-metric { border-top: 1px solid var(--oa-border); border-left: 0; }
  .scope-metric { grid-column: 1 / -1; }
  .test-config, .result-panel, .action-section { padding: 16px; }
  .result-summary { grid-template-columns: repeat(2, 1fr); }
  .result-summary div:nth-child(3) { border-left: 0; border-top: 1px solid var(--oa-border); }
  .result-summary div:nth-child(4) { border-top: 1px solid var(--oa-border); }
  .action-row { grid-template-columns: 34px minmax(0, 1fr) auto; }
  .action-row > .el-tag { display: none; }
}

/* 与系统管理其他页面保持一致：正文 14px，辅助信息不小于 12px。 */
.permission-test-page { font-size: 14px; }
.kicker { font-size: 12px; }
.subtitle, .section-head p, .result-heading p, .runtime-state, .empty-copy { font-size: 13px; }
.identity-block strong { font-size: 15px; }
.identity-block span, .subject-cell span, .account-metric span, .selection-footer,
.subhead button, .history-row small, .run-id, .result-summary span,
.permission-head span, .matrix-hint, .action-copy code { font-size: 12px; }
.account-metric strong { font-size: 20px; }
.scope-metric strong, .subhead, .subject-cell strong, .action-copy strong,
.detail-verdict strong, .evidence-block h4 { font-size: 14px; }
.section-head h3, .result-heading h3 { font-size: 18px; }
.test-config :deep(.el-form-item__label) { font-size: 14px; }
.quick-select button, .history-row > span, .history-row b, .permission-head strong,
.decision-cell, .empty-result p, .detail-verdict span, .decision-detail dt,
.decision-detail dd, .evidence-block > p, .evidence-list p, .evidence-list span { font-size: 13px; }
.empty-result h3 { font-size: 16px; }
.test-config :deep(.el-input__inner), .test-config :deep(.el-select__placeholder),
.test-config :deep(.el-button), .matrix-table :deep(.el-table__header),
.matrix-table :deep(.el-table__body) { font-size: 14px; }
</style>
