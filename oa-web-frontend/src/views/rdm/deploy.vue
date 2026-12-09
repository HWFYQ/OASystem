<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="projectId" placeholder="选择项目" filterable clearable style="width: 240px" @change="loadAll">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-select v-model="deployStatus" placeholder="部署状态" clearable style="width: 130px" @change="loadDeploys">
        <el-option label="进行中" value="RUNNING" />
        <el-option label="成功" value="SUCCESS" />
        <el-option label="失败" value="FAILED" />
        <el-option label="已回滚" value="ROLLBACK" />
      </el-select>
      <span class="hint">环境是资产，上线要留痕：每次部署都记录谁、什么时候、发到哪、结果如何</span>
    </div>

    <el-alert v-if="!projectId" type="info" :closable="false" show-icon title="请先选择一个项目" />

    <div v-else class="card">
      <el-tabs v-model="tab">
        <el-tab-pane label="环境" name="env">
          <div class="exec-bar">
            <span class="ds-tip">登记开发 / 测试 / 预发 / 生产环境，部署才知道往哪儿发</span>
            <el-button size="small" type="primary" @click="openEnvForm">登记环境</el-button>
          </div>
          <el-table :data="envs" border size="small">
            <el-table-column prop="env_code" label="类型" width="90" />
            <el-table-column prop="env_name" label="环境名称" min-width="160" />
            <el-table-column label="访问地址" min-width="220">
              <template #default="{ row }">
                <el-link v-if="row.host_url" type="primary" :underline="false" :href="row.host_url" target="_blank">{{ row.host_url }}</el-link>
                <span v-else class="ds-none">未填写</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.statusKey">{{ row.statusText }}</span></template>
            </el-table-column>
            <el-table-column label="部署次数" width="140" align="center">
              <template #default="{ row }">共 {{ row.deploy_count }} 次，成功 {{ row.success_count }} 次</template>
            </el-table-column>
            <el-table-column label="操作" width="130" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openEnvForm(row)">编辑</el-button>
                <el-button link type="danger" @click="removeEnv(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="!envs.length" class="ds-empty">该项目尚未登记环境</div>
        </el-tab-pane>

        <el-tab-pane label="部署记录" name="deploy">
          <div class="exec-bar">
            <span class="ds-tip">登记上线后必须回报结果；失败与回滚同样计入门禁</span>
            <el-button size="small" type="primary" @click="openDeployForm">登记上线</el-button>
          </div>
          <el-table :data="deploys" border size="small">
            <el-table-column prop="deploy_no" label="单号" width="110" />
            <el-table-column label="环境" width="120">
              <template #default="{ row }">{{ row.env_name || '-' }}</template>
            </el-table-column>
            <el-table-column prop="version_no" label="版本" width="100" />
            <el-table-column label="提交" width="90">
              <template #default="{ row }">
                <span v-if="row.commit_sha" class="sha">{{ row.commit_sha.slice(0, 8) }}</span>
                <span v-else class="ds-none">-</span>
              </template>
            </el-table-column>
            <el-table-column prop="title" label="说明" min-width="180" show-overflow-tooltip />
            <el-table-column label="状态" width="90" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.statusKey">{{ row.statusText }}</span></template>
            </el-table-column>
            <el-table-column prop="operator_name" label="操作人" width="90" />
            <el-table-column prop="start_time" label="开始时间" width="160" />
            <el-table-column label="耗时" width="90" align="center">
              <template #default="{ row }">{{ row.duration_sec ? fmtDuration(row.duration_sec) : '-' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="180" fixed="right">
              <template #default="{ row }">
                <el-button v-if="row.canFinish" link type="primary" @click="finishDeploy(row)">回报结果</el-button>
                <el-button v-if="row.canRollback" link type="warning" @click="rollbackDeploy(row)">回滚</el-button>
                <el-button v-if="row.canRemove" link type="danger" @click="removeDeploy(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div v-if="!deploys.length" class="ds-empty">尚无部署记录</div>
        </el-tab-pane>

        <el-tab-pane label="外部事件" name="event">
          <div class="exec-bar">
            <span class="ds-tip">
              把 <code>/api/rdm/webhook/gitee</code>（或 github / gitea）配到仓库的 Webhook 地址，
              外部动静就会留在这里；识别不了的仓库记为「已忽略」，绝不静默丢弃
            </span>
            <el-button size="small" @click="loadEvents">刷新</el-button>
          </div>
          <el-table :data="events" border size="small">
            <el-table-column prop="create_time" label="时间" width="160" />
            <el-table-column prop="source" label="来源" width="80" />
            <el-table-column prop="event_type" label="类型" width="80" />
            <el-table-column prop="summary" label="摘要" min-width="260" show-overflow-tooltip />
            <el-table-column prop="project_name" label="识别到的项目" width="160" />
            <el-table-column label="结果" width="90" align="center">
              <template #default="{ row }"><span class="ds-tag" :class="'ds-tag-' + row.resultKey">{{ row.resultText }}</span></template>
            </el-table-column>
            <el-table-column prop="message" label="说明" min-width="180" show-overflow-tooltip />
          </el-table>
          <div v-if="!events.length" class="ds-empty">尚未收到外部事件</div>
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-dialog v-model="envVisible" :title="envForm.envId ? '编辑环境' : '登记环境'" width="520">
      <el-form :model="envForm" label-width="92px">
        <el-form-item label="环境类型">
          <el-select v-model="envForm.envCode" style="width: 100%" :disabled="!!envForm.envId">
            <el-option label="开发环境 DEV" value="DEV" />
            <el-option label="测试环境 TEST" value="TEST" />
            <el-option label="预发环境 UAT" value="UAT" />
            <el-option label="生产环境 PROD" value="PROD" />
          </el-select>
        </el-form-item>
        <el-form-item label="环境名称"><el-input v-model="envForm.envName" placeholder="如：生产环境（华东）" /></el-form-item>
        <el-form-item label="访问地址"><el-input v-model="envForm.hostUrl" placeholder="https://..." /></el-form-item>
        <el-form-item label="状态">
          <el-select v-model="envForm.status" style="width: 100%">
            <el-option label="正常" value="ACTIVE" />
            <el-option label="维护中" value="MAINTAIN" />
            <el-option label="停用" value="INACTIVE" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序"><el-input-number v-model="envForm.sortNo" :min="0" controls-position="right" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="envVisible = false">取消</el-button>
        <el-button type="primary" @click="submitEnv">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="deployVisible" title="登记上线" width="520">
      <el-form :model="deployForm" label-width="92px">
        <el-form-item label="部署环境" required>
          <el-select v-model="deployForm.envId" style="width: 100%">
            <el-option v-for="e in envs" :key="e.env_id" :label="e.env_name + ' (' + e.env_code + ')'" :value="e.env_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="部署版本">
          <el-select v-model="deployForm.releaseId" clearable style="width: 100%">
            <el-option v-for="r in releases" :key="r.release_id" :label="r.version_no" :value="r.release_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="提交 SHA"><el-input v-model="deployForm.commitSha" placeholder="如 a1b2c3d4" /></el-form-item>
        <el-form-item label="操作人">
          <el-select v-model="deployForm.operatorId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="说明"><el-input v-model="deployForm.title" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="deployVisible = false">取消</el-button>
        <el-button type="primary" @click="submitDeploy">开始部署</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  pmsProjectListApi, rdmReleasesApi,
  rdmEnvListApi, rdmEnvAddApi, rdmEnvUpdateApi, rdmEnvDeleteApi,
  rdmDeployListApi, rdmDeployAddApi, rdmDeployFinishApi, rdmDeployRollbackApi, rdmDeployDeleteApi,
  rdmEventListApi
} from '@/api/rdm'
import { userOptionsApi } from '@/api/system'

const projects = ref([])
const users = ref([])
const releases = ref([])
const envs = ref([])
const deploys = ref([])
const events = ref([])
const projectId = ref(null)
const deployStatus = ref('')
const tab = ref('env')
const envVisible = ref(false)
const deployVisible = ref(false)

const envForm = reactive({ envId: null, envCode: 'TEST', envName: '', hostUrl: '', status: 'ACTIVE', sortNo: 0 })
const deployForm = reactive({ envId: null, releaseId: null, commitSha: '', operatorId: null, title: '' })

async function loadAll () {
  if (!projectId.value) { envs.value = []; deploys.value = []; events.value = []; return }
  await Promise.all([loadEnvs(), loadDeploys(), loadEvents()])
  const rel = await rdmReleasesApi({ projectId: projectId.value }).catch(() => null)
  releases.value = Array.isArray(rel) ? rel : (rel?.rows || rel?.data || [])
}

async function loadEnvs () {
  envs.value = await rdmEnvListApi(projectId.value).catch(() => []) || []
}

async function loadDeploys () {
  const res = await rdmDeployListApi({ projectId: projectId.value, status: deployStatus.value }).catch(() => null)
  deploys.value = res?.rows || []
}

async function loadEvents () {
  const res = await rdmEventListApi({ projectId: projectId.value }).catch(() => null)
  events.value = res?.rows || []
}

function fmtDuration (sec) {
  if (sec < 60) return sec + ' 秒'
  return Math.floor(sec / 60) + ' 分 ' + (sec % 60) + ' 秒'
}

/* ---- 环境 ---- */
function openEnvForm (row) {
  if (row && row.env_id) {
    envForm.envId = row.env_id
    envForm.envCode = row.env_code
    envForm.envName = row.env_name
    envForm.hostUrl = row.host_url || ''
    envForm.status = row.status
    envForm.sortNo = row.sort_no || 0
  } else {
    envForm.envId = null
    envForm.envCode = 'TEST'
    envForm.envName = ''
    envForm.hostUrl = ''
    envForm.status = 'ACTIVE'
    envForm.sortNo = envs.value.length
  }
  envVisible.value = true
}

async function submitEnv () {
  const data = {
    projectId: projectId.value, envCode: envForm.envCode, envName: envForm.envName,
    hostUrl: envForm.hostUrl, status: envForm.status, sortNo: envForm.sortNo
  }
  if (envForm.envId) await rdmEnvUpdateApi(envForm.envId, data)
  else await rdmEnvAddApi(data)
  ElMessage.success('已保存')
  envVisible.value = false
  await loadEnvs()
}

async function removeEnv (row) {
  await ElMessageBox.confirm(`删除环境「${row.env_name}」？`, '删除环境', { type: 'warning' })
  await rdmEnvDeleteApi(row.env_id)
  ElMessage.success('已删除')
  await loadEnvs()
}

/* ---- 部署 ---- */
function openDeployForm () {
  if (!envs.value.length) return ElMessage.warning('请先登记至少一个环境')
  deployForm.envId = envs.value[0].env_id
  deployForm.releaseId = null
  deployForm.commitSha = ''
  deployForm.operatorId = null
  deployForm.title = ''
  deployVisible.value = true
}

async function submitDeploy () {
  if (!deployForm.envId) return ElMessage.warning('请选择部署环境')
  await rdmDeployAddApi({
    projectId: projectId.value, envId: deployForm.envId, releaseId: deployForm.releaseId,
    commitSha: deployForm.commitSha, operatorId: deployForm.operatorId, title: deployForm.title
  })
  ElMessage.success('已登记，部署完成后请回报结果')
  deployVisible.value = false
  tab.value = 'deploy'
  await Promise.all([loadDeploys(), loadEnvs()])
}

async function finishDeploy (row) {
  try {
    await ElMessageBox.confirm(
      `「${row.deploy_no}」部署结果：点「成功」记为上线成功，点「失败」记为上线失败。`,
      '回报部署结果',
      { distinguishCancelAndClose: true, confirmButtonText: '成功', cancelButtonText: '失败', type: 'warning' })
    await rdmDeployFinishApi(row.deploy_id, { result: 'SUCCESS', logText: '' })
    ElMessage.success('已记为成功')
  } catch (e) {
    if (e !== 'cancel') return
    await rdmDeployFinishApi(row.deploy_id, { result: 'FAILED', logText: '部署失败' })
    ElMessage.warning('已记为失败')
  }
  await Promise.all([loadDeploys(), loadEnvs()])
}

async function rollbackDeploy (row) {
  const { value } = await ElMessageBox.prompt('回滚原因（必填）：', '回滚部署', {
    inputPattern: /\S+/, inputErrorMessage: '必须填写回滚原因'
  })
  await rdmDeployRollbackApi(row.deploy_id, { reason: value })
  ElMessage.success('已回滚')
  await Promise.all([loadDeploys(), loadEnvs()])
}

async function removeDeploy (row) {
  await ElMessageBox.confirm(`删除部署记录「${row.deploy_no}」？`, '删除记录', { type: 'warning' })
  await rdmDeployDeleteApi(row.deploy_id)
  ElMessage.success('已删除')
  await Promise.all([loadDeploys(), loadEnvs()])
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
.sha { font-family: Consolas, Monaco, monospace; font-size: 12px; }

.ds-tag { display: inline-block; padding: 1px 6px; border-radius: 4px; font-size: 11px; line-height: 16px; border: 1px solid transparent; white-space: nowrap; }
.ds-tag-pass { color: #67c23a; background: #f0f9eb; border-color: #b3e19d; }
.ds-tag-doing { color: #409eff; background: #ecf5ff; border-color: #b3d8ff; }
.ds-tag-warn { color: #e6a23c; background: #fdf6ec; border-color: #f5dab1; }
.ds-tag-block { color: #f56c6c; background: #fef0f0; border-color: #fbc4c4; }
.ds-tag-todo { color: #909399; background: #f4f4f5; border-color: #e9e9eb; }
.ds-tag-skip { color: #c0c4cc; background: #fafafa; border-color: #ebeef5; }
.ds-none { color: #c0c4cc; font-size: 12px; }
.ds-empty { color: #909399; font-size: 12px; padding: 12px 0; }
.ds-tip { color: #909399; font-size: 12px; }
.ds-tip code { background: #f4f4f5; padding: 1px 4px; border-radius: 3px; }
</style>
