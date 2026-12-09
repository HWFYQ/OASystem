<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="projectId" placeholder="全部项目" clearable filterable style="width: 220px" @change="onQueryChange">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-input v-model="keyword" placeholder="任务名称" clearable style="width: 180px" @keyup.enter="onQueryChange" />
      <el-select v-model="status" placeholder="状态" clearable style="width: 130px" @change="onQueryChange">
        <el-option label="未开始" value="NOT_STARTED" /><el-option label="进行中" value="IN_PROGRESS" />
        <el-option label="已完成" value="DONE" /><el-option label="已挂起" value="SUSPENDED" />
      </el-select>
      <el-button type="primary" @click="onQueryChange">搜索</el-button>
      <el-button circle :icon="Refresh" @click="onQueryChange" />
    </div>

    <div class="card">
      <div class="card-head">
        <h3 class="card-title">任务看板</h3>
        <!-- 发布任务是计划动作，在项目详情的任务管理里做（那边能定阶段、挂需求、挂父任务）；
             从这里一键跳过去，省得有人在看板上找不到"新建任务"的入口 -->
        <div class="head-right">
          <el-button v-if="canManage" size="small" type="primary" :icon="Plus" @click="goPublish">发布任务</el-button>
          <el-radio-group v-model="tab" size="small" @change="onQueryChange">
            <el-radio-button value="ALL">全部</el-radio-button>
            <el-radio-button value="MINE">我负责</el-radio-button>
            <el-radio-button value="UNFINISHED">未完成</el-radio-button>
            <el-radio-button value="OVERDUE">已逾期</el-radio-button>
            <el-radio-button value="DONE">已完成</el-radio-button>
          </el-radio-group>
        </div>
      </div>

      <el-table :data="rows" border stripe v-loading="loading" @selection-change="onSelect">
        <el-table-column type="selection" width="45" />
        <el-table-column prop="task_name" label="任务名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="project_name" label="所属项目" min-width="160" show-overflow-tooltip />
        <el-table-column prop="owner_name" label="负责人" min-width="100" />
        <el-table-column label="状态" min-width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="light" :type="statusType(row.status)">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="进度" min-width="170">
          <template #default="{ row }">
            <el-tooltip v-if="row.progress_note" :content="row.progress_note" placement="top">
              <div class="pg-cell">
                <el-progress :percentage="Number(row.progress || 0)" :stroke-width="10" :color="progressColor(row)" />
                <el-tag size="small" effect="light" :type="sourceType(row.progress_source)">{{ sourceLabel(row.progress_source) }}</el-tag>
              </div>
            </el-tooltip>
            <el-progress v-else :percentage="Number(row.progress || 0)" :stroke-width="10" :color="progressColor(row)" />
          </template>
        </el-table-column>
        <el-table-column label="阶段" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.stage_name">{{ row.stage_name }}</span>
            <span v-else class="muted">未归属</span>
          </template>
        </el-table-column>
        <el-table-column label="缺陷" min-width="70" align="center">
          <template #default="{ row }">
            <el-tag v-if="Number(row.bug_count)" size="small" effect="light" type="danger">{{ row.bug_count }}</el-tag>
            <span v-else class="muted">0</span>
          </template>
        </el-table-column>
        <el-table-column label="产出物" min-width="80" align="center">
          <template #default="{ row }">
            <el-tag v-if="Number(row.deliverable_count)" size="small" effect="light" type="success">{{ row.deliverable_count }}</el-tag>
            <span v-else class="muted">0</span>
          </template>
        </el-table-column>
        <el-table-column prop="plan_end" label="计划完成" min-width="120" />
        <el-table-column label="操作" width="140" fixed="right" class-name="op-col">
          <template #default="{ row }">
            <el-tooltip content="关联（需求/缺陷/产出物/阶段）" placement="top"><el-button link type="primary" :icon="View" @click="openRelations(row)" /></el-tooltip>
            <el-tooltip content="更新进度" placement="top"><el-button link type="primary" :icon="RefreshRight" @click="openProgress(row)" /></el-tooltip>
            <el-tooltip content="进度履历" placement="top"><el-button link type="primary" :icon="Clock" @click="openHistory(row)" /></el-tooltip>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination background layout="total, sizes, prev, pager, next" :total="total"
          v-model:current-page="page" v-model:page-size="size" :page-sizes="[20, 50, 100]"
          @current-change="loadList" @size-change="onSizeChange" />
      </div>

      <div v-if="picked.length" class="batch-bar">
        <span>已选 {{ picked.length }} 项</span>
        <!-- 历史任务没有阶段归属，产出物就进不了阶段清单——这里按项目批量指一次 -->
        <el-select v-if="canManage" v-model="batchStageId" placeholder="归入阶段" clearable filterable size="small" style="width: 200px">
          <el-option v-for="s in stageOptions" :key="s.stage_id" :label="s.stage_name" :value="s.stage_id" />
        </el-select>
        <el-button v-if="canManage" size="small" :disabled="!batchStageId" @click="batchSetStage">归入阶段</el-button>
        <!-- 归档是项目维护动作，需要 rdm:project:write。
             普通员工只有 rdm:task:update，看不到这个按钮（后端也会拦，这里只是不让他白点）。 -->
        <el-button v-if="canManage" size="small" type="warning" @click="batchArchive">批量归档</el-button>
      </div>
    </div>

    <el-dialog v-model="progressDialog" title="更新进度" width="560px" :close-on-click-modal="false">
      <div v-if="progressRow" class="pd-task">
        <div class="pd-head">
          <b class="pd-name">{{ progressRow.task_name }}</b>
          <el-tag size="small" effect="light" :type="statusType(progressRow.status)">{{ statusLabel(progressRow.status) }}</el-tag>
          <el-tag v-if="isOverdue(progressRow)" size="small" type="danger" effect="light">已逾期</el-tag>
        </div>
        <p class="pd-meta">{{ progressRow.project_name }} · 负责人 {{ progressRow.owner_name || '—' }} · 计划 {{ progressRow.plan_start || '—' }} ~ {{ progressRow.plan_end || '—' }}</p>
        <div class="pd-curve">
          <el-progress class="pd-bar" :percentage="Number(progressRow.progress || 0)" :stroke-width="8" :color="progressColor(progressRow)" />
          <span class="pd-hours">累计 <b>{{ progressRow.consumed_hours ?? 0 }}</b> / 预估 {{ progressRow.estimated_hours ?? 0 }} h</span>
        </div>
      </div>

      <el-form label-width="90px">
        <el-form-item label="目标进度" required>
          <!-- 父任务进度是子任务汇总出来的，手改就和子任务对不上了，这里直接锁死 -->
          <el-alert v-if="isParentTask" type="info" :closable="false" show-icon class="pd-lock"
                    :title="`这是父任务，进度由 ${progressRow?.child_count} 个子任务按工时加权汇总，请在子任务上登记`" />
          <div class="pd-slider">
            <el-slider v-model="progressValue" :min="0" :max="100" :step="5" :show-input="true"
                       :show-input-controls="false" input-size="small" :disabled="isParentTask" />
          </div>
          <div class="pd-delta">
            当前 {{ progressRow?.progress ?? 0 }}%
            <template v-if="progressValue > Number(progressRow?.progress || 0)">
              → <b class="pct up">{{ progressValue }}%（+{{ progressValue - Number(progressRow?.progress || 0) }}）</b>
            </template>
            <template v-else-if="progressValue < Number(progressRow?.progress || 0)">
              → <b class="pct down">{{ progressValue }}%（回退 {{ Number(progressRow?.progress || 0) - progressValue }}）</b>
            </template>
            <template v-else><span class="muted">（维持不变，仅补充说明）</span></template>
          </div>
          <p class="pd-hint">{{ progressValue >= 100
            ? '自评 100% 不等于完成：需缺陷全部闭环且有一件产出物审批通过，否则生效进度停在 90%'
            : '保存后未完成任务自动置为「进行中」，父任务进度按工时加权同步汇总' }}</p>
        </el-form-item>
        <el-form-item label="本次耗工时">
          <el-input-number v-model="progressHours" :min="0" :max="999" :step="0.5" controls-position="right" style="width: 140px" />
          <span class="pd-unit">小时</span>
        </el-form-item>
        <el-form-item label="进展说明" required>
          <div class="pd-chips">
            <el-tag v-for="chip in QUICK_REMARKS" :key="chip" class="pd-chip" effect="plain" @click="progressRemark = chip">{{ chip }}</el-tag>
          </div>
          <el-input v-model="progressRemark" type="textarea" :rows="3" maxlength="200" show-word-limit
            placeholder="填写本次进展、遇到的问题或需要的支持（写入履历，供负责人与项目经理查看）" />
        </el-form-item>
        <el-form-item label="产出文件">
          <el-upload :show-file-list="false" multiple :limit="5" :before-upload="pickFile">
            <el-button size="small" :icon="UploadFilled" :loading="uploading">选择文件</el-button>
          </el-upload>
          <span class="pd-unit">保存进度时一起挂到任务上</span>

          <!-- 顺手交产出：勾上后第一个产出文件同时登记为阶段产出物并送审，
               不用再跑去项目详情找阶段；文件照旧挂任务，两者不冲突 -->
          <div v-if="pendingFiles.length" class="pd-dlv">
            <el-checkbox v-model="progDlvOn">同时登记为阶段产出物并送审</el-checkbox>
            <div v-if="progDlvOn" class="pd-dlv-form">
              <el-input v-model="progDlvName" size="small" style="width: 200px"
                        :placeholder="pendingFiles[0]?.fileName || '产出物名称'" />
              <el-select v-model="progDlvType" size="small" style="width: 104px">
                <el-option label="文档" value="DOC" /><el-option label="设计" value="DESIGN" />
                <el-option label="代码" value="CODE" /><el-option label="测试" value="TEST" />
                <el-option label="报告" value="REPORT" /><el-option label="其他" value="OTHER" />
              </el-select>
            </div>
            <p class="pd-hint">审批通过后进项目详情对应阶段的产出物清单；任务未归属阶段时先在「关联」里归入阶段</p>
          </div>

          <ul v-if="pendingFiles.length" class="pd-files">
            <li v-for="(f, i) in pendingFiles" :key="f.fileId">
              <el-icon><Paperclip /></el-icon>
              <span class="pd-file-name">{{ f.fileName }}</span>
              <el-tag size="small" effect="plain">待提交</el-tag>
              <el-button link type="danger" :icon="Delete" @click="dropPending(i)" />
            </li>
          </ul>
          <ul v-if="taskFiles.length" class="pd-files">
            <li v-for="f in taskFiles" :key="f.id">
              <span class="pd-file-name link" @click="downloadFile(f)">{{ f.fileName || ('附件' + f.fileId) }}</span>
              <span class="pd-file-meta">{{ f.uploadName || '—' }} · {{ String(f.createTime || '').slice(0, 10) }}</span>
              <el-button link type="danger" :icon="Delete" @click="detachFile(f)" />
            </li>
          </ul>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="progressDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="isParentTask" @click="saveProgress">保存并写入履历</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="historyDrawer" size="480px">
      <template #header>
        <div class="hd-head">
          <b>{{ historyRow?.task_name || '进度履历' }}</b>
          <el-button v-if="historyRow" size="small" type="primary" plain @click="openProgress(historyRow)">更新进度</el-button>
        </div>
      </template>
      <div v-if="history.length" class="hd-stats">
        <div class="hd-stat"><em>{{ history.length }}</em><span>更新次数</span></div>
        <div class="hd-stat"><em>{{ totalHistoryHours }}</em><span>累计工时 (h)</span></div>
        <div class="hd-stat"><em class="hd-ellipsis">{{ history[0]?.create_name || '—' }}</em><span>最近更新人</span></div>
      </div>
      <el-timeline v-if="history.length" class="hd-timeline">
        <el-timeline-item v-for="(h, i) in history" :key="h.log_id || i"
          :timestamp="fmtLogTime(h)" placement="top" :type="i === 0 ? 'primary' : undefined">
          <div class="hd-item">
            <div class="hd-line1">
              <b>进度 {{ h.progress ?? 0 }}%</b>
              <span v-if="logDelta(h, i) > 0" class="pct up">+{{ logDelta(h, i) }}</span>
              <span v-else-if="logDelta(h, i) < 0" class="pct down">{{ logDelta(h, i) }}</span>
              <el-tag v-if="Number(h.hours) > 0" size="small" effect="plain">{{ h.hours }}h</el-tag>
              <span class="hd-user">{{ h.create_name || '—' }}</span>
            </div>
            <p class="hd-remark">{{ h.remark || '未填写说明' }}</p>
          </div>
        </el-timeline-item>
      </el-timeline>
      <el-empty v-else description="还没有进度记录">
        <el-button v-if="historyRow" type="primary" size="small" @click="openProgress(historyRow)">登记第一条进度</el-button>
      </el-empty>
    </el-drawer>

    <!-- 任务关联：这个活从哪来（需求）、干出了什么（产出物）、出了什么问题（缺陷）、归到哪个阶段 -->
    <el-drawer v-model="relDrawer" size="640px">
      <template #header>
        <div class="hd-head">
          <b>{{ relRow?.task_name || '任务关联' }}</b>
          <el-tag size="small" effect="light" :type="statusType(relRow?.status)">{{ statusLabel(relRow?.status) }}</el-tag>
        </div>
      </template>

      <div v-if="!rel" class="rel-loading">加载中…</div>
      <div v-else class="rel-wrap">
        <!-- 进度构成：这个数是怎么来的，卡在哪 -->
        <div class="rel-sec">
          <div class="rel-head">
            <span class="rel-title">
              进度 {{ Number(rel.progress || 0) }}%
              <el-tag size="small" effect="light" :type="sourceType(rel.progress_source)">{{ sourceLabel(rel.progress_source) }}</el-tag>
            </span>
            <span v-if="pb.manualProgress != null && Number(pb.manualProgress) !== Number(rel.progress)" class="rel-meta">
              自评 {{ Number(pb.manualProgress) }}%
            </span>
          </div>
          <div class="pg-grid">
            <div class="pg-item">
              <em>{{ (pb.children || []).length }}</em>
              <span>子任务</span>
            </div>
            <div class="pg-item" :class="{ 'is-warn': Number(pb.openBugs) > 0 }">
              <em>{{ pb.openBugs ?? 0 }}</em>
              <span>未闭环缺陷</span>
            </div>
            <div class="pg-item" :class="{ 'is-warn': pb.needDeliverable && !Number(pb.approvedDeliverables) }">
              <em>{{ pb.approvedDeliverables ?? 0 }}</em>
              <span>已通过产出物</span>
            </div>
          </div>
          <p v-if="rel.progress_note" class="rel-warn">{{ rel.progress_note }}</p>
          <p v-else class="rel-tip">标 100% 需：缺陷全部闭环 + 一件产出物审批通过（项目可关闭产出物卡控）</p>
        </div>

        <!-- 需求来源 -->
        <div class="rel-sec">
          <div class="rel-title">需求来源</div>
          <div v-if="rel.requirement" class="rel-item">
            <span class="rel-code">{{ rel.requirement.req_code }}</span>
            <span class="rel-name">{{ rel.requirement.title }}</span>
            <el-tag size="small" effect="light">{{ rel.requirement.status || '—' }}</el-tag>
          </div>
          <div v-else class="rel-empty">未关联需求——可在项目详情「任务管理」里给任务挂需求</div>
        </div>

        <!-- 所属阶段：产出物按它归到项目详情的阶段清单 -->
        <div class="rel-sec">
          <div class="rel-title">所属阶段</div>
          <el-select v-if="canManage" v-model="relStageId" size="small" clearable placeholder="未归属阶段"
                     style="width: 260px" @change="saveStage">
            <el-option v-for="s in (rel.stageOptions || [])" :key="s.stage_id" :label="s.stage_name" :value="s.stage_id" />
          </el-select>
          <span v-else class="rel-name">{{ rel.stage?.stage_name || '未归属阶段' }}</span>
          <p v-if="!relStageId" class="rel-warn">
            未归属阶段时，这里登记的产出物不会出现在项目详情的阶段清单里
          </p>
        </div>

        <!-- 关联缺陷 -->
        <div class="rel-sec">
          <div class="rel-title">关联缺陷（{{ (rel.bugs || []).length }}）</div>
          <div v-if="(rel.bugs || []).length" class="rel-list">
            <div v-for="b in rel.bugs" :key="b.bug_id" class="rel-item">
              <span class="rel-code">{{ b.bug_code }}</span>
              <span class="rel-name">{{ b.title }}</span>
              <el-tag size="small" effect="light" :type="b.status === 'CLOSED' ? 'success' : (b.status === 'NEW' ? 'danger' : 'warning')">
                {{ bugStatusLabel(b.status) }}
              </el-tag>
              <span class="rel-meta">{{ b.severity }}</span>
            </div>
          </div>
          <div v-else class="rel-empty">还没有关联缺陷——在缺陷管理登记时选择这个任务即可</div>
        </div>

        <!-- 产出物：员工在这里交，审批通过后进阶段清单 -->
        <div class="rel-sec">
          <div class="rel-head">
            <span class="rel-title">产出物（{{ (rel.deliverables || []).length }}）</span>
            <el-button size="small" type="primary" @click="openDlvForm">登记产出物</el-button>
          </div>
          <div v-if="(rel.deliverables || []).length" class="rel-list">
            <div v-for="d in rel.deliverables" :key="d.deliverable_id" class="rel-item">
              <span class="rel-name">{{ d.name }}</span>
              <el-tag size="small" effect="light" :type="dlvType(d.status)">{{ dlvStatusLabel(d.status) }}</el-tag>
              <span class="rel-meta">{{ d.deliverable_type }}</span>
              <el-button v-if="d.status === 'DRAFT' || d.status === 'REJECTED'" link type="primary" size="small"
                         @click="submitDlv(d)">提交审批</el-button>
            </div>
          </div>
          <div v-else class="rel-empty">还没有产出物——干完的活在这里登记并提交审批</div>
          <p class="rel-tip">提交后进入交付物审批，项目经理通过后会出现在项目详情对应阶段的产出物清单</p>
        </div>
      </div>
    </el-drawer>

    <!-- 登记产出物（从任务）：阶段归属由任务带出，不用人找阶段 -->
    <el-dialog v-model="dlvVisible" title="登记产出物" width="480px">
      <el-form label-width="88px">
        <el-form-item label="名称" required>
          <el-input v-model="dlvForm.name" placeholder="如：登录模块接口文档 V1.0" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="dlvForm.deliverableType" style="width: 100%">
            <el-option label="文档" value="DOC" /><el-option label="设计" value="DESIGN" />
            <el-option label="代码" value="CODE" /><el-option label="测试" value="TEST" />
            <el-option label="报告" value="REPORT" /><el-option label="其他" value="OTHER" />
          </el-select>
        </el-form-item>
        <el-form-item label="附件">
          <el-upload :show-file-list="true" :auto-upload="false" :limit="1" :on-change="onDlvFile">
            <el-button size="small" :icon="Upload">选择文件</el-button>
          </el-upload>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlvVisible = false">取消</el-button>
        <el-button type="primary" @click="addDlv">登记</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { useRoute, useRouter } from 'vue-router'
import { Refresh, RefreshRight, Clock, Paperclip, UploadFilled, Delete, View, Upload, Plus } from '@element-plus/icons-vue'
import {
  pmsTaskBoardProjectsApi, pmsTaskBoardListApi, pmsTaskProgressApi, pmsTaskHistoryApi, pmsTaskBatchArchiveApi,
  pmsTaskFilesApi, pmsTaskAddFileApi, pmsTaskRemoveFileApi,
  pmsTaskRelationsApi, pmsTaskSetStageApi, pmsTaskBatchStageApi, rdmTaskDeliverableAddApi, rdmDeliverableSubmitApi,
  rdmStageTimelineApi
} from '@/api/rdm'
import { fileUploadApi, filePreviewUrl } from '@/api/file'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()
const canManage = computed(() => userStore.hasPermission('rdm:project:write'))

const projects = ref([])
const projectId = ref(null)
const keyword = ref('')
const status = ref(null)
const tab = ref('ALL')
const rows = ref([])
const loading = ref(false)
const picked = ref([])
const page = ref(1)
const size = ref(20)
const total = ref(0)

const statusLabel = (s) => ({ NOT_STARTED: '未开始', IN_PROGRESS: '进行中', DOING: '进行中', DONE: '已完成', SUSPENDED: '已挂起' }[s] || s || '—')
/* 进度来源：自评（人填的）/ 汇总（子任务按工时加权）/ 受限（缺陷或产出物没过关，压在 90%） */
const sourceLabel = (s) => ({ MANUAL: '自评', ROLLUP: '汇总', LIMITED: '受限' }[s] || '自评')
const sourceType = (s) => ({ MANUAL: 'info', ROLLUP: 'primary', LIMITED: 'warning' }[s] || 'info')
const statusType = (s) => ({ NOT_STARTED: 'info', IN_PROGRESS: 'primary', DOING: 'primary', DONE: 'success', SUSPENDED: 'warning' }[s] || 'info')
const progressColor = (row) => {
  if (row.plan_end && row.plan_end < new Date().toISOString().slice(0, 10) && Number(row.progress) < 100) return '#d64550'
  return Number(row.progress) >= 100 ? '#22a06b' : '#2f7de1'
}

async function loadList() {
  loading.value = true
  const res = await pmsTaskBoardListApi({
    projectId: projectId.value, tab: tab.value, keyword: keyword.value || undefined, status: status.value || undefined,
    current: page.value, size: size.value
  }).catch(() => ({})) || {}
  rows.value = res.records || res || []
  total.value = Number(res.total) || 0
  loading.value = false
}
/** 筛选/切 tab 从第一页重新查；阶段选项跟着项目走 */
function onQueryChange() { page.value = 1; loadList(); loadStageOptions() }
function onSizeChange() { page.value = 1; loadList() }
function onSelect(list) { picked.value = list }

const progressDialog = ref(false)
const progressRow = ref(null)
const progressValue = ref(0)
const progressHours = ref(0)
const progressRemark = ref('')
const saving = ref(false)
/** 进展说明快捷话术：点一下填入，鼓励写出可追溯的说明 */
const QUICK_REMARKS = ['按计划推进', '完成阶段产出', '联调中', '等待上游交付', '遇到阻塞，需协调资源']
const isOverdue = (row) => row.plan_end && row.plan_end < new Date().toISOString().slice(0, 10) && Number(row.progress) < 100
/** 有子任务 = 汇总任务：进度只读，登记入口锁死（后端也会拒） */
const isParentTask = computed(() => Number(progressRow.value?.child_count || 0) > 0)

function openProgress(row) {
  progressRow.value = row
  progressValue.value = Number(row.progress || 0)
  progressHours.value = 0
  progressRemark.value = ''
  pendingFiles.value = []
  taskFiles.value = []
  progDlvOn.value = false
  progDlvName.value = ''
  progDlvType.value = 'DOC'
  progressDialog.value = true
  // 历史附件异步补，不挡弹窗打开
  pmsTaskFilesApi(row.task_id).then(list => { taskFiles.value = list || [] }).catch(() => {})
}
/* 顺手交产出：勾选后随本次进度登记，把第一个产出文件登记为阶段产出物并送审 */
const progDlvOn = ref(false)
const progDlvName = ref('')
const progDlvType = ref('DOC')
async function saveProgress() {
  if (!String(progressRemark.value).trim()) {
    ElMessage.warning('请填写进展说明，进度记录需要可追溯')
    return
  }
  saving.value = true
  try {
    const res = await pmsTaskProgressApi(progressRow.value.task_id, {
      progress: progressValue.value,
      hours: progressHours.value || 0,
      remark: progressRemark.value.trim()
    })
    // 产出文件跟着这次登记一起挂上，标记为 PROGRESS 便于区分普通附件
    let dlvFirst = null
    if (pendingFiles.value.length) {
      dlvFirst = pendingFiles.value[0]
      await Promise.all(pendingFiles.value.map(
        f => pmsTaskAddFileApi(progressRow.value.task_id, f.fileId, 'PROGRESS')))
      pendingFiles.value = []
      taskFiles.value = await pmsTaskFilesApi(progressRow.value.task_id).catch(() => []) || []
    }
    // 顺手交产出：第一个产出文件登记为阶段产出物并直接送审（阶段由任务带出）
    if (progDlvOn.value && dlvFirst) {
      const res = await rdmTaskDeliverableAddApi(progressRow.value.task_id, {
        name: String(progDlvName.value).trim() || dlvFirst.fileName || '进度产出文件',
        deliverableType: progDlvType.value,
        fileId: dlvFirst.fileId
      })
      await rdmDeliverableSubmitApi(res.deliverableId)
    }
    const delta = progressValue.value - Number(progressRow.value?.progress || 0)
    const eff = Number(res?.progress ?? progressValue.value)
    const note = res?.progress_note
    if (eff < progressValue.value) {
      /* 自评没被采纳：把原因说清楚，别让人以为系统没存 */
      ElMessage.warning(`自评 ${progressValue.value}% → 生效 ${eff}%${note ? '：' + note : ''}`)
    } else if (progDlvOn.value && dlvFirst) {
      ElMessage.success(`进度已更新，产出物「${String(progDlvName.value).trim() || dlvFirst.fileName || '进度产出文件'}」已送审`)
    } else {
      ElMessage.success(delta > 0 ? `进度已更新（+${delta}%），履历已写入` : '进度记录已写入履历')
    }
    progressDialog.value = false
    if (historyDrawer.value) await openHistory(progressRow.value)
    await loadList()
  } finally { saving.value = false }
}

const historyDrawer = ref(false)
const historyRow = ref(null)
const history = ref([])
const totalHistoryHours = computed(() => history.value.reduce((sum, h) => sum + (Number(h.hours) || 0), 0))
const fmtLogTime = (h) => String(h.log_time || h.create_time || '').replace('T', ' ').slice(0, 16)
/** 相对上一条记录的进度增量；最后一条以任务起点 0% 为基准 */
function logDelta(h, index) {
  const cur = Number(h.progress || 0)
  const prev = index < history.value.length - 1 ? Number(history.value[index + 1]?.progress || 0) : 0
  return Math.round((cur - prev) * 100) / 100
}
async function openHistory(row) {
  historyRow.value = row
  history.value = await pmsTaskHistoryApi(row.task_id).catch(() => []) || []
  historyDrawer.value = true
}

/* ===== 任务产出文件：跟着进度登记一起提交，不单开入口 ===== */
const pendingFiles = ref([])   // 本次选中、尚未保存的文件
const taskFiles = ref([])      // 该任务已有的附件
const uploading = ref(false)

/** before-upload 返回 false：先传文件中心换 fileId，暂存起来，保存进度时才真正挂载 */
async function pickFile (file) {
  if (!file) return false
  uploading.value = true
  try {
    const res = await fileUploadApi(file)
    if (!res || !res.fileId) throw new Error('上传未返回文件ID')
    pendingFiles.value.push({ fileId: res.fileId, fileName: res.fileName || file.name })
  } catch (e) {
    ElMessage.error('上传失败' + (e?.message ? '：' + e.message : ''))
  } finally {
    uploading.value = false
  }
  return false
}
function dropPending (i) { pendingFiles.value.splice(i, 1) }

async function detachFile (f) {
  try {
    taskFiles.value = await pmsTaskRemoveFileApi(progressRow.value.task_id, f.fileId)
    ElMessage.success('已移除附件')
  } catch (e) {
    ElMessage.error('移除失败')
  }
}
/** 与需求/设计/产出物同一口径：走文件中心预览地址，新窗口打开 */
function downloadFile (f) {
  if (f?.fileId) window.open(filePreviewUrl(f.fileId), '_blank')
}

async function batchArchive() {
  await pmsTaskBatchArchiveApi({ taskIds: picked.value.map(t => t.task_id) })
  ElMessage.success(`已归档 ${picked.value.length} 项`); picked.value = []; await loadList()
}

/* ===== 发布任务入口：看板只管执行，发布在项目详情的任务管理里 ===== */
const route = useRoute()
const router = useRouter()
function goPublish () {
  if (!projectId.value) return ElMessage.warning('先选一个项目，再去发布任务')
  router.push({ path: '/rdm/project-detail', query: { id: projectId.value, tab: 'tasks', newTask: '1' } })
}

/* ===== 批量归入阶段：阶段选项跟随当前筛选的项目 ===== */
const stageOptions = ref([])
const batchStageId = ref(null)
async function loadStageOptions () {
  const pid = projectId.value
  stageOptions.value = pid
    ? await rdmStageTimelineApi(pid).catch(() => []) || []
    : []
  batchStageId.value = null
}
async function batchSetStage () {
  if (!batchStageId.value) return
  await pmsTaskBatchStageApi({ taskIds: picked.value.map(t => t.task_id), stageId: batchStageId.value })
  ElMessage.success('已归入阶段，这些任务产出的东西会进该阶段清单')
  await loadList()
}

/* ===== 任务关联：需求来源 / 关联缺陷 / 产出物 / 所属阶段 ===== */
const relDrawer = ref(false)
const relRow = ref(null)
const rel = ref(null)
const relStageId = ref(null)
const pb = computed(() => rel.value?.progressBreakdown || {})

const bugStatusLabel = (s) => ({ NEW: '新建', ASSIGNED: '已指派', FIXED: '已修复', VERIFIED: '已验证', CLOSED: '已关闭', REJECTED: '已拒绝' }[s] || s || '—')
const dlvStatusLabel = (s) => ({ DRAFT: '草稿', APPROVING: '审批中', APPROVED: '已通过', REJECTED: '已驳回' }[s] || s || '—')
const dlvType = (s) => ({ DRAFT: 'info', APPROVING: 'warning', APPROVED: 'success', REJECTED: 'danger' }[s] || 'info')

async function openRelations (row) {
  relRow.value = row
  rel.value = null
  relDrawer.value = true
  const res = await pmsTaskRelationsApi(row.task_id).catch(() => null)
  rel.value = res || null
  relStageId.value = res?.stage_id ?? null
}

async function saveStage (v) {
  if (!relRow.value) return
  await pmsTaskSetStageApi(relRow.value.task_id, { stageId: v ?? null })
  ElMessage.success(v ? '已归入阶段，后续产出物会进该阶段清单' : '已解除阶段归属')
  rel.value = await pmsTaskRelationsApi(relRow.value.task_id).catch(() => rel.value)
  await loadList()
}

/* 从任务登记产出物：阶段由任务带出，登记完在这里直接提交审批 */
const dlvVisible = ref(false)
const dlvForm = reactive({ name: '', deliverableType: 'DOC', fileId: null })
function openDlvForm () {
  dlvForm.name = ''
  dlvForm.deliverableType = 'DOC'
  dlvForm.fileId = null
  dlvVisible.value = true
}
async function onDlvFile (file) {
  const res = await fileUploadApi(file.raw).catch(() => null)
  const id = res?.file_id ?? res?.id ?? res?.data?.file_id ?? res?.data?.id
  if (!id) return ElMessage.error('上传失败：未返回文件ID')
  dlvForm.fileId = id
}
async function addDlv () {
  if (!String(dlvForm.name).trim()) return ElMessage.warning('请填写产出物名称')
  await rdmTaskDeliverableAddApi(relRow.value.task_id, {
    name: dlvForm.name.trim(), deliverableType: dlvForm.deliverableType, fileId: dlvForm.fileId
  })
  ElMessage.success('产出物已登记')
  dlvVisible.value = false
  rel.value = await pmsTaskRelationsApi(relRow.value.task_id).catch(() => rel.value)
  await loadList()
}
async function submitDlv (row) {
  await rdmDeliverableSubmitApi(row.deliverable_id)
  ElMessage.success('已提交，等待项目经理审批')
  rel.value = await pmsTaskRelationsApi(relRow.value.task_id).catch(() => rel.value)
}

onMounted(async () => {
  projects.value = await pmsTaskBoardProjectsApi().catch(() => []) || []
  /* 从项目详情「项目任务」进来时带了 projectId，直接按该项目筛，别让人再选一次 */
  const q = route.query.projectId
  if (q) projectId.value = Number(q)
  await loadList()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.rdm-toolbar { display: flex; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; align-items: center; }
.card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 8px 12px 12px; }
.card-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; }
/* 发布任务紧贴筛选 tabs 左侧 */
.head-right { display: flex; align-items: center; gap: 12px; }
.card-title { margin: 6px 0; font-size: 15px; font-weight: 600; color: #303133; }
.pager { display: flex; justify-content: flex-end; margin-top: 10px; }
/* 操作列图标按钮收紧间距并禁止换行 */
:deep(.op-col .cell) { white-space: nowrap; }
:deep(.op-col .el-button + .el-button) { margin-left: 6px; }
.batch-bar { display: flex; align-items: center; gap: 12px; margin-top: 10px; color: #606266; font-size: 13px; }

/* ===== 更新进度：任务上下文登记单 ===== */
.pd-task { background: #f7f9fc; border: 1px solid #ebeef5; border-radius: 8px; padding: 12px 14px; margin-bottom: 16px; }
.pd-head { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.pd-name { font-size: 14px; color: #303133; }
.pd-meta { margin: 6px 0 0; font-size: 12px; color: #909399; }
.pd-curve { display: flex; align-items: center; gap: 12px; margin-top: 10px; }
.pd-bar { flex: 1; }
.pd-hours { flex-shrink: 0; font-size: 12px; color: #909399; }
.pd-hours b { color: #303133; }
.pd-slider { width: 100%; }
.pd-delta { margin-top: 4px; font-size: 13px; color: #606266; }
.pct.up { color: #22a06b; }
.pct.down { color: #d64550; }
.muted { color: #909399; }
.pd-hint { margin: 2px 0 0; font-size: 12px; color: #b0b6c0; }
.pd-unit { margin-left: 8px; font-size: 13px; color: #606266; }
.pd-chips { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 8px; }
.pd-chip { cursor: pointer; }
.pd-chip:hover { color: var(--el-color-primary); border-color: var(--el-color-primary); }

/* ===== 更新进度里顺手交产出 ===== */
.pd-dlv { margin-top: 10px; }
.pd-dlv-form { display: flex; gap: 8px; margin: 4px 0 2px 24px; }
.pd-lock { margin-bottom: 8px; }

/* ===== 进度：来源标记 + 构成三宫格 ===== */
.pg-cell { display: flex; align-items: center; gap: 8px; }
.pg-cell .el-progress { flex: 1; }
.pg-grid { display: flex; gap: 10px; margin-top: 8px; }
.pg-item {
  flex: 1; background: #f7f9fc; border: 1px solid #ebeef5; border-radius: 6px;
  padding: 10px 12px; text-align: center;
}
.pg-item em { display: block; font-style: normal; font-size: 18px; font-weight: 700; color: #303133; }
.pg-item span { font-size: 12px; color: #909399; }
.pg-item.is-warn { border-color: rgba(197, 59, 70, .35); }
.pg-item.is-warn em { color: #d64550; }

/* ===== 任务关联抽屉 ===== */
.rel-wrap { display: flex; flex-direction: column; gap: 18px; }
.rel-loading { color: #909399; font-size: 13px; padding: 12px 0; }
.rel-sec { border-top: 1px solid var(--oa-border, #ebeef5); padding-top: 12px; }
.rel-sec:first-child { border-top: 0; padding-top: 0; }
.rel-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.rel-title { font-size: 13px; font-weight: 600; color: #303133; margin-bottom: 8px; }
.rel-head .rel-title { margin-bottom: 0; }
.rel-list { display: flex; flex-direction: column; gap: 8px; }
.rel-item { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.rel-code { font-size: 12px; color: #909399; font-family: monospace; }
.rel-name { font-size: 13px; color: #303133; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; max-width: 340px; }
.rel-meta { font-size: 12px; color: #909399; }
.rel-empty { font-size: 12px; color: #909399; }
.rel-warn { margin: 8px 0 0; font-size: 12px; color: #e6a23c; }
.rel-tip { margin: 8px 0 0; font-size: 12px; color: #909399; }

/* ===== 进度履历：统计 + 时间线 ===== */
.hd-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; width: 100%; }
.hd-head b { font-size: 14px; color: #303133; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.hd-stats { display: flex; gap: 10px; margin-bottom: 16px; }
.hd-stat { flex: 1; background: #f7f9fc; border: 1px solid #ebeef5; border-radius: 8px; padding: 10px 12px; text-align: center; }
.hd-stat em { display: block; font-style: normal; font-size: 18px; font-weight: 700; color: #303133; }
.hd-stat span { display: block; margin-top: 2px; font-size: 12px; color: #909399; }
.hd-ellipsis { overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.hd-timeline { padding-left: 4px; }
.hd-item { padding: 2px 0 4px; }
.hd-line1 { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.hd-line1 b { font-size: 13px; color: #303133; }
.hd-user { margin-left: auto; font-size: 12px; color: #909399; }
.hd-remark { margin: 4px 0 0; font-size: 13px; color: #606266; line-height: 1.5; white-space: pre-wrap; }

/* ===== 更新进度弹窗里的产出文件 ===== */
/* 颜色走 Element 变量：暗色主题下跟随，不像 .card 那样写死白底 */
.pd-files { list-style: none; margin: 8px 0 0; padding: 0; display: flex; flex-direction: column; gap: 6px; }
.pd-files li {
  display: flex; align-items: center; gap: 8px; padding: 6px 8px;
  border: 1px solid var(--oa-border, #e4e7ed); border-radius: 6px;
  background: var(--el-fill-color-blank, #fafcff);
}
.pd-file-name {
  flex: 1; min-width: 0; font-size: 13px; color: var(--el-text-color-primary, #303133);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.pd-file-name.link { cursor: pointer; }
.pd-file-name.link:hover { color: var(--el-color-primary); text-decoration: underline; }
.pd-file-meta { flex-shrink: 0; font-size: 12px; color: #909399; }
</style>
