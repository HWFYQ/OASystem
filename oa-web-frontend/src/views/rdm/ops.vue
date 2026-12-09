<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="projectId" placeholder="选择项目" filterable clearable style="width: 240px" @change="loadAll">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <span class="hint">故障四步走：登记 → 缓解 → 恢复 → 闭环，恢复了不写根因照样过不了门禁</span>
    </div>

    <el-alert v-if="!projectId" type="info" :closable="false" show-icon title="请先选择一个项目" />

    <div v-else class="card">
      <el-tabs v-model="tab">
        <el-tab-pane label="故障" name="incident">
          <div class="exec-bar">
            <span class="ds-tip">只有「已闭环」才算完，没写根因与解决方案的不允许闭环</span>
            <el-button size="small" type="primary" @click="openIncidentForm">登记故障</el-button>
          </div>
          <el-table :data="incidents" border size="small">
            <el-table-column prop="incident_no" label="编号" width="110" />
            <el-table-column prop="title" label="故障标题" min-width="180" show-overflow-tooltip />
            <el-table-column label="等级" width="80" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.levelKey">{{ row.levelText }}</span></template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.statusKey">{{ row.statusText }}</span></template>
            </el-table-column>
            <el-table-column prop="env_name" label="环境" width="100" />
            <el-table-column prop="version_no" label="涉及版本" width="100" />
            <el-table-column label="影响时长" width="100" align="center">
              <template #default="{ row }">{{ row.durationText }}</template>
            </el-table-column>
            <el-table-column prop="owner_name" label="负责人" width="90" />
            <el-table-column prop="find_at" label="发现时间" width="160" />
            <el-table-column label="操作" width="240" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openIncidentForm(row)">编辑</el-button>
                <el-button v-if="row.canMitigate" link type="warning" @click="doMitigate(row)">缓解</el-button>
                <el-button v-if="row.canRecover" link type="success" @click="doRecover(row)">恢复</el-button>
                <el-button v-if="row.canClose" link type="success" @click="openCloseForm(row)">闭环</el-button>
                <el-button v-if="row.canRemove" link type="danger" @click="removeIncident(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="!incidents.length" class="ds-empty">尚无线上故障</div>
        </el-tab-pane>

        <el-tab-pane label="工单" name="ticket">
          <div class="exec-bar">
            <span class="ds-tip">工单要有人接、有始有终，未闭环的工单会卡住部署运维阶段</span>
            <el-button size="small" type="primary" @click="openTicketForm">新建工单</el-button>
          </div>
          <el-table :data="tickets" border size="small">
            <el-table-column prop="ticket_no" label="单号" width="110" />
            <el-table-column prop="title" label="标题" min-width="180" show-overflow-tooltip />
            <el-table-column label="类型" width="90" align="center">
              <template #default="{ row }">{{ row.ticketTypeText }}</template>
            </el-table-column>
            <el-table-column label="优先级" width="90" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.priorityKey">{{ row.priorityText }}</span></template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.statusKey">{{ row.statusText }}</span></template>
            </el-table-column>
            <el-table-column prop="handler_name" label="处理人" width="90" />
            <el-table-column prop="incident_no" label="关联故障" width="110" />
            <el-table-column prop="due_date" label="要求日期" width="110" />
            <el-table-column label="操作" width="230" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openTicketForm(row)">编辑</el-button>
                <el-button v-if="row.canStart" link type="warning" @click="doStartTicket(row)">接单</el-button>
                <el-button v-if="row.canResolve" link type="success" @click="doResolveTicket(row)">已解决</el-button>
                <el-button v-if="row.canClose" link type="success" @click="doCloseTicket(row)">闭环</el-button>
                <el-button v-if="row.canRemove" link type="danger" @click="removeTicket(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="!tickets.length" class="ds-empty">尚无运维工单</div>
        </el-tab-pane>

        <el-tab-pane label="告警" name="alert">
          <div class="exec-bar">
            <span class="ds-tip">告警不能只是响过，必须有人认领；认领后可直接转工单跟进</span>
            <el-button size="small" type="primary" @click="openAlertForm">登记告警</el-button>
          </div>
          <el-table :data="alerts" border size="small">
            <el-table-column prop="alert_no" label="编号" width="110" />
            <el-table-column prop="title" label="告警标题" min-width="200" show-overflow-tooltip />
            <el-table-column prop="source" label="来源" width="100" />
            <el-table-column label="级别" width="90" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.levelKey">{{ row.levelText }}</span></template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.statusKey">{{ row.statusText }}</span></template>
            </el-table-column>
            <el-table-column prop="ack_name" label="认领人" width="90" />
            <el-table-column prop="fire_at" label="触发时间" width="160" />
            <el-table-column label="操作" width="230" fixed="right">
              <template #default="{ row }">
                <el-button v-if="row.canAck" link type="warning" @click="doAckAlert(row)">认领</el-button>
                <el-button v-if="row.canToTicket" link type="success" @click="doToTicket(row)">转工单</el-button>
                <el-button v-if="row.canResolve" link type="success" @click="doResolveAlert(row)">恢复</el-button>
                <el-button link type="danger" @click="removeAlert(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="!alerts.length" class="ds-empty">尚无告警记录</div>
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-dialog v-model="incidentVisible" :title="incidentForm.incidentId ? '编辑故障' : '登记故障'" width="560">
      <el-form :model="incidentForm" label-width="92px">
        <el-form-item label="故障标题" required><el-input v-model="incidentForm.title" /></el-form-item>
        <el-form-item label="等级">
          <el-select v-model="incidentForm.level" style="width: 100%">
            <el-option label="P0 致命" value="P0" />
            <el-option label="P1 严重" value="P1" />
            <el-option label="P2 一般" value="P2" />
            <el-option label="P3 轻微" value="P3" />
          </el-select>
        </el-form-item>
        <el-form-item label="发生环境">
          <el-select v-model="incidentForm.envId" clearable style="width: 100%">
            <el-option v-for="e in envs" :key="e.env_id" :label="e.env_name" :value="e.env_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="涉及版本">
          <el-select v-model="incidentForm.releaseId" clearable style="width: 100%">
            <el-option v-for="r in releases" :key="r.release_id" :label="r.version_no" :value="r.release_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="负责人">
          <el-select v-model="incidentForm.ownerId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="影响范围"><el-input v-model="incidentForm.impact" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="incidentVisible = false">取消</el-button>
        <el-button type="primary" @click="submitIncident">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="closeVisible" title="故障闭环" width="560">
      <el-alert type="warning" :closable="false" show-icon
                title="闭环前必须写清根因与解决方案" description="恢复了就当没事，下次照踩——这条规矩就是不让这么干。" />
      <el-form :model="closeForm" label-width="92px" style="margin-top: 12px">
        <el-form-item label="根因分析" required>
          <el-input v-model="closeForm.rootCause" type="textarea" :rows="3" placeholder="如：慢查询未走索引，大促流量下连接池打满" />
        </el-form-item>
        <el-form-item label="解决方案" required>
          <el-input v-model="closeForm.solution" type="textarea" :rows="3" placeholder="如：补充联合索引，并给连接池加限流" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="closeVisible = false">取消</el-button>
        <el-button type="primary" @click="submitClose">闭环</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="ticketVisible" :title="ticketForm.ticketId ? '编辑工单' : '新建工单'" width="560">
      <el-form :model="ticketForm" label-width="92px">
        <el-form-item label="标题" required><el-input v-model="ticketForm.title" /></el-form-item>
        <el-form-item label="类型" v-if="!ticketForm.ticketId">
          <el-select v-model="ticketForm.ticketType" style="width: 100%">
            <el-option label="故障" value="INCIDENT" />
            <el-option label="变更" value="CHANGE" />
            <el-option label="问题" value="PROBLEM" />
            <el-option label="服务请求" value="REQUEST" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-select v-model="ticketForm.priority" style="width: 100%">
            <el-option label="P0 致命" value="P0" />
            <el-option label="P1 严重" value="P1" />
            <el-option label="P2 一般" value="P2" />
            <el-option label="P3 轻微" value="P3" />
          </el-select>
        </el-form-item>
        <el-form-item label="处理人">
          <el-select v-model="ticketForm.handlerId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="关联故障">
          <el-select v-model="ticketForm.incidentId" clearable style="width: 100%">
            <el-option v-for="i in incidents" :key="i.incident_id" :label="i.incident_no + ' ' + i.title" :value="i.incident_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="要求日期">
          <el-date-picker v-model="ticketForm.dueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="描述"><el-input v-model="ticketForm.description" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ticketVisible = false">取消</el-button>
        <el-button type="primary" @click="submitTicket">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="alertVisible" title="登记告警" width="520">
      <el-form :model="alertForm" label-width="92px">
        <el-form-item label="告警标题" required><el-input v-model="alertForm.title" /></el-form-item>
        <el-form-item label="来源">
          <el-select v-model="alertForm.source" style="width: 100%">
            <el-option label="Prometheus" value="PROMETHEUS" />
            <el-option label="Zabbix" value="ZABBIX" />
            <el-option label="ELK" value="ELK" />
            <el-option label="人工登记" value="MANUAL" />
          </el-select>
        </el-form-item>
        <el-form-item label="级别">
          <el-select v-model="alertForm.level" style="width: 100%">
            <el-option label="紧急" value="CRITICAL" />
            <el-option label="重要" value="MAJOR" />
            <el-option label="次要" value="MINOR" />
            <el-option label="提示" value="INFO" />
          </el-select>
        </el-form-item>
        <el-form-item label="内容"><el-input v-model="alertForm.content" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="alertVisible = false">取消</el-button>
        <el-button type="primary" @click="submitAlert">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  pmsProjectListApi, rdmEnvListApi, rdmReleasesApi,
  rdmIncidentListApi, rdmIncidentAddApi, rdmIncidentUpdateApi,
  rdmIncidentMitigateApi, rdmIncidentRecoverApi, rdmIncidentCloseApi, rdmIncidentDeleteApi,
  rdmTicketListApi, rdmTicketAddApi, rdmTicketUpdateApi, rdmTicketStartApi,
  rdmTicketResolveApi, rdmTicketCloseApi, rdmTicketDeleteApi, rdmTicketFromAlertApi,
  rdmAlertListApi, rdmAlertAddApi, rdmAlertAckApi, rdmAlertResolveApi, rdmAlertDeleteApi
} from '@/api/rdm'
import { userOptionsApi } from '@/api/system'

const projects = ref([])
const users = ref([])
const envs = ref([])
const releases = ref([])
const incidents = ref([])
const tickets = ref([])
const alerts = ref([])
const projectId = ref(null)
const tab = ref('incident')
const incidentVisible = ref(false)
const closeVisible = ref(false)
const ticketVisible = ref(false)
const alertVisible = ref(false)

const incidentForm = reactive({ incidentId: null, title: '', level: 'P2', envId: null, releaseId: null, ownerId: null, impact: '' })
const closeForm = reactive({ incidentId: null, rootCause: '', solution: '' })
const ticketForm = reactive({ ticketId: null, title: '', ticketType: 'REQUEST', priority: 'P2', handlerId: null, incidentId: null, dueDate: '', description: '' })
const alertForm = reactive({ title: '', source: 'MANUAL', level: 'MAJOR', content: '' })

async function loadAll () {
  if (!projectId.value) { incidents.value = []; tickets.value = []; alerts.value = []; return }
  await Promise.all([loadIncidents(), loadTickets(), loadAlerts()])
  envs.value = await rdmEnvListApi(projectId.value).catch(() => []) || []
  const rel = await rdmReleasesApi({ projectId: projectId.value }).catch(() => null)
  releases.value = Array.isArray(rel) ? rel : (rel?.rows || rel?.data || [])
}

async function loadIncidents () {
  const res = await rdmIncidentListApi({ projectId: projectId.value }).catch(() => null)
  incidents.value = res?.rows || []
}
async function loadTickets () {
  const res = await rdmTicketListApi({ projectId: projectId.value }).catch(() => null)
  tickets.value = res?.rows || []
}
async function loadAlerts () {
  const res = await rdmAlertListApi({ projectId: projectId.value }).catch(() => null)
  alerts.value = res?.rows || []
}

function reloadIncidents () { return Promise.all([loadIncidents(), loadTickets()]) }

/* ---- 故障 ---- */
function openIncidentForm (row) {
  if (row && row.incident_id) {
    incidentForm.incidentId = row.incident_id
    incidentForm.title = row.title
    incidentForm.level = row.level
    incidentForm.envId = row.env_id
    incidentForm.releaseId = row.release_id
    incidentForm.ownerId = row.owner_id
    incidentForm.impact = row.impact || ''
  } else {
    incidentForm.incidentId = null
    incidentForm.title = ''
    incidentForm.level = 'P2'
    incidentForm.envId = null
    incidentForm.releaseId = null
    incidentForm.ownerId = null
    incidentForm.impact = ''
  }
  incidentVisible.value = true
}

async function submitIncident () {
  if (!incidentForm.title.trim()) return ElMessage.warning('请填写故障标题')
  const data = {
    projectId: projectId.value, title: incidentForm.title, level: incidentForm.level,
    envId: incidentForm.envId, releaseId: incidentForm.releaseId,
    ownerId: incidentForm.ownerId, impact: incidentForm.impact
  }
  if (incidentForm.incidentId) await rdmIncidentUpdateApi(incidentForm.incidentId, data)
  else await rdmIncidentAddApi(data)
  ElMessage.success('已保存')
  incidentVisible.value = false
  await reloadIncidents()
}

async function doMitigate (row) {
  const { value } = await ElMessageBox.prompt('缓解措施：', '标记已缓解', { inputPlaceholder: '如：先切到备用节点' })
  await rdmIncidentMitigateApi(row.incident_id, { note: value || '' })
  ElMessage.success('已标记缓解')
  await reloadIncidents()
}

async function doRecover (row) {
  const { value } = await ElMessageBox.prompt('恢复说明：', '标记已恢复', { inputPlaceholder: '如：连接池扩容完成，服务恢复' })
  await rdmIncidentRecoverApi(row.incident_id, { note: value || '' })
  ElMessage.success('已标记恢复，别忘了补根因后闭环')
  await reloadIncidents()
}

function openCloseForm (row) {
  closeForm.incidentId = row.incident_id
  closeForm.rootCause = ''
  closeForm.solution = ''
  closeVisible.value = true
}

async function submitClose () {
  if (!closeForm.rootCause.trim()) return ElMessage.warning('请填写根因分析')
  if (!closeForm.solution.trim()) return ElMessage.warning('请填写解决方案')
  await rdmIncidentCloseApi(closeForm.incidentId, {
    rootCause: closeForm.rootCause, solution: closeForm.solution
  })
  ElMessage.success('故障已闭环')
  closeVisible.value = false
  await reloadIncidents()
}

async function removeIncident (row) {
  await ElMessageBox.confirm(`删除故障「${row.title}」？`, '删除故障', { type: 'warning' })
  await rdmIncidentDeleteApi(row.incident_id)
  ElMessage.success('已删除')
  await reloadIncidents()
}

/* ---- 工单 ---- */
function openTicketForm (row) {
  if (row && row.ticket_id) {
    ticketForm.ticketId = row.ticket_id
    ticketForm.title = row.title
    ticketForm.priority = row.priority
    ticketForm.handlerId = row.handler_id
    ticketForm.incidentId = row.incident_id
    ticketForm.dueDate = row.due_date || ''
    ticketForm.description = row.description || ''
  } else {
    ticketForm.ticketId = null
    ticketForm.title = ''
    ticketForm.ticketType = 'REQUEST'
    ticketForm.priority = 'P2'
    ticketForm.handlerId = null
    ticketForm.incidentId = null
    ticketForm.dueDate = ''
    ticketForm.description = ''
  }
  ticketVisible.value = true
}

async function submitTicket () {
  if (!ticketForm.title.trim()) return ElMessage.warning('请填写工单标题')
  const data = {
    projectId: projectId.value, title: ticketForm.title, priority: ticketForm.priority,
    handlerId: ticketForm.handlerId, incidentId: ticketForm.incidentId,
    dueDate: ticketForm.dueDate, description: ticketForm.description
  }
  if (ticketForm.ticketId) await rdmTicketUpdateApi(ticketForm.ticketId, data)
  else await rdmTicketAddApi({ ...data, ticketType: ticketForm.ticketType })
  ElMessage.success('已保存')
  ticketVisible.value = false
  await loadTickets()
}

async function doStartTicket (row) {
  await rdmTicketStartApi(row.ticket_id)
  ElMessage.success('已接单')
  await loadTickets()
}

async function doResolveTicket (row) {
  const { value } = await ElMessageBox.prompt('处理说明：', '标记已解决', { inputPlaceholder: '如：配置已修正并验证' })
  await rdmTicketResolveApi(row.ticket_id, { note: value || '' })
  ElMessage.success('已标记解决')
  await loadTickets()
}

async function doCloseTicket (row) {
  await rdmTicketCloseApi(row.ticket_id)
  ElMessage.success('工单已闭环')
  await loadTickets()
}

async function removeTicket (row) {
  await ElMessageBox.confirm(`删除工单「${row.title}」？`, '删除工单', { type: 'warning' })
  await rdmTicketDeleteApi(row.ticket_id)
  ElMessage.success('已删除')
  await loadTickets()
}

/* ---- 告警 ---- */
function openAlertForm () {
  alertForm.title = ''
  alertForm.source = 'MANUAL'
  alertForm.level = 'MAJOR'
  alertForm.content = ''
  alertVisible.value = true
}

async function submitAlert () {
  if (!alertForm.title.trim()) return ElMessage.warning('请填写告警标题')
  await rdmAlertAddApi({
    projectId: projectId.value, title: alertForm.title,
    source: alertForm.source, level: alertForm.level, content: alertForm.content
  })
  ElMessage.success('已登记')
  alertVisible.value = false
  await loadAlerts()
}

async function doAckAlert (row) {
  await rdmAlertAckApi(row.alert_id)
  ElMessage.success('已认领')
  await loadAlerts()
}

async function doResolveAlert (row) {
  await rdmAlertResolveApi(row.alert_id)
  ElMessage.success('已标记恢复')
  await loadAlerts()
}

async function doToTicket (row) {
  await rdmTicketFromAlertApi(row.alert_id, {})
  ElMessage.success('已转为工单，去「工单」页跟进')
  tab.value = 'ticket'
  await Promise.all([loadAlerts(), loadTickets()])
}

async function removeAlert (row) {
  await ElMessageBox.confirm(`删除告警「${row.title}」？`, '删除告警', { type: 'warning' })
  await rdmAlertDeleteApi(row.alert_id)
  ElMessage.success('已删除')
  await loadAlerts()
}

onMounted(async () => {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  users.value = await userOptionsApi().catch(() => []) || []
  /* 默认选中权限下的第一个项目，免得每次进来都空着手选 */
  if (!projectId.value && projects.value.length) {
    projectId.value = projects.value[0].project_id
    await loadAll()
  }
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.rdm-toolbar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }
.hint { color: #909399; font-size: 12px; margin-left: 8px; }
.card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 12px 14px 14px; }
.exec-bar { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap; }
.exec-bar .el-button { margin-left: auto; }

.ds-tag { display: inline-block; padding: 1px 6px; border-radius: 4px; font-size: 11px; line-height: 16px; border: 1px solid transparent; white-space: nowrap; }
.ds-tag-pass { color: #67c23a; background: #f0f9eb; border-color: #b3e19d; }
.ds-tag-doing { color: #409eff; background: #ecf5ff; border-color: #b3d8ff; }
.ds-tag-warn { color: #e6a23c; background: #fdf6ec; border-color: #f5dab1; }
.ds-tag-block { color: #f56c6c; background: #fef0f0; border-color: #fbc4c4; }
.ds-tag-todo { color: #909399; background: #f4f4f5; border-color: #e9e9eb; }
.ds-tag-skip { color: #c0c4cc; background: #fafafa; border-color: #ebeef5; }
.ds-empty { color: #909399; font-size: 12px; padding: 12px 0; }
.ds-tip { color: #909399; font-size: 12px; }
</style>
