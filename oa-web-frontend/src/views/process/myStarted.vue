<!--
  演示功能2：我发起的流程 —— 查看流程详情与「催办」
  列表接口：GET /api/process/myStarted
  催办接口：POST /api/process/{id}/urge —— 后端校验仅发起人可催办，给当前节点审批人发提醒，
           催办记录写 aoa_process_urge、催办次数 +1、追加流程轨迹。
  说明：按钮是否可催办（canUrge）由后端返回，前端不写判断逻辑。
-->
<template>
  <div class="page-container">
    <!-- 搜索栏 -->
    <div class="search-bar">
      <el-form :inline="true" :model="searchForm" @submit.prevent>
        <el-form-item label="流程名称">
          <el-input v-model="searchForm.name" placeholder="请输入流程名称" clearable style="width:200px;" />
        </el-form-item>
        <el-form-item label="流程类型">
          <el-select v-model="searchForm.type" placeholder="全部" clearable style="width:180px;">
            <el-option v-for="opt in typeOptions" :key="opt.id" :label="opt.name" :value="opt.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="流程状态">
          <el-select v-model="searchForm.status" placeholder="全部" clearable style="width:160px;">
            <el-option v-for="opt in statusOptions" :key="opt.id" :label="opt.name" :value="opt.id" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">
            <el-icon style="margin-right:4px;"><Search /></el-icon>搜索
          </el-button>
          <el-button @click="resetSearch">
            <el-icon style="margin-right:4px;"><Refresh /></el-icon>重置
          </el-button>
        </el-form-item>
      </el-form>
    </div>

    <!-- 表格 -->
    <div class="card-box">
      <div class="flex-between mb-16">
        <h3 style="margin:0;">我发起的流程</h3>
        <el-button v-if="canCreate" type="primary" @click="$router.push('/process/new')">
          <el-icon style="margin-right:4px;"><Plus /></el-icon>新建流程
        </el-button>
      </div>

      <el-table :data="pagedList" border stripe style="width:100%">
        <el-table-column prop="processId" label="流程ID" width="90" align="center" />
        <el-table-column prop="processName" label="流程名称" min-width="200">
          <template #default="{ row }">
            <div>
              <el-icon style="vertical-align:-2px;margin-right:4px;color:#409EFF;">
                <component :is="row.typeIcon" />
              </el-icon>
              <span>{{ row.processName }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="processType" label="类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.typeTag" size="small">{{ row.processType }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="applicant" label="申请人" width="100" />
        <el-table-column prop="applyTime" label="申请时间" width="170" />
        <el-table-column prop="statusText" label="状态" width="130" align="center">
          <template #default="{ row }">
            <el-tag :type="row.statusTag" effect="light" size="small">
              {{ row.statusText }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="curNode" label="当前节点" width="130" show-overflow-tooltip />
        <el-table-column prop="opinion" label="审批意见" min-width="180" show-overflow-tooltip />
        <el-table-column label="操作" width="250" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">
              <el-icon style="margin-right:2px;"><View /></el-icon>详情
            </el-button>
            <el-button
              v-if="row.canUrge ?? row.canRecall"
              link type="danger" size="small"
              @click="openUrge(row)"
            >
              <el-icon style="margin-right:2px;"><Bell /></el-icon>催办
            </el-button>
            <el-button
              v-if="row.canRecall"
              link type="warning" size="small"
              @click="handleRecall(row)"
            >
              <el-icon style="margin-right:2px;"><RefreshLeft /></el-icon>撤回
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="mt-16"
        v-model:current-page="page.current"
        v-model:page-size="page.size"
        :page-sizes="[10, 20, 50]"
        :total="total"
        layout="total, sizes, prev, pager, next, jumper"
        background
        @current-change="loadList"
        @size-change="loadList"
      />
    </div>

    <!-- 详情 Drawer -->
    <el-drawer v-model="detailVisible" title="流程详情" size="55%" direction="rtl">
      <div v-if="detailData.processId" class="process-detail">
        <!-- 流程摘要 -->
        <div class="detail-summary">
          <div class="summary-title">{{ detailData.processName }}</div>
          <div class="summary-meta">
            <el-tag :type="detailData.statusTag" effect="dark" size="large">{{ detailData.statusText }}</el-tag>
            <span class="summary-node" v-if="detailData.curNode">
              <el-icon><Clock /></el-icon>{{ detailData.curNode }}
            </span>
          </div>
        </div>

        <!-- 基本信息 -->
        <div class="detail-section">
          <div class="section-title">
            <span class="section-icon"><el-icon><User /></el-icon></span>基本信息
          </div>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="流程ID">{{ detailData.processId }}</el-descriptions-item>
            <el-descriptions-item label="流程类型">
              <el-tag :type="detailData.typeTag">{{ detailData.processType }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="申请人">{{ detailData.applicant }}</el-descriptions-item>
            <el-descriptions-item label="所属部门">{{ detailData.deptName || '—' }}</el-descriptions-item>
            <el-descriptions-item label="申请时间">{{ detailData.applyTime }}</el-descriptions-item>
            <el-descriptions-item label="当前审批人">{{ detailData.currentApproverName || '—' }}</el-descriptions-item>
            <el-descriptions-item label="抄送人" :span="2">{{ formatCcUsers(detailData.ccUsers) }}</el-descriptions-item>
          </el-descriptions>
        </div>

        <!-- 申请内容 -->
        <div class="detail-section">
          <div class="section-title">
            <span class="section-icon"><el-icon><Document /></el-icon></span>申请内容
          </div>
          <el-descriptions v-if="detailData.formList && detailData.formList.length" :column="1" border>
            <el-descriptions-item v-for="(item, idx) in detailData.formList" :key="idx" :label="item.label">
              <div v-if="item.key === 'documentBody'" class="rich-view" v-html="renderRich(item.display)"></div>
              <pre v-else-if="isLongText(item)" class="pre-wrap">{{ item.display }}</pre>
              <span v-else>{{ item.display }}</span>
            </el-descriptions-item>
          </el-descriptions>
          <el-empty v-else :image-size="64" description="暂无申请内容数据" />
        </div>

        <!-- 审批链路：完整展示全部审批节点，按实际审批结果标注状态 -->
        <div class="detail-section">
          <div class="section-title">
            <span class="section-icon"><el-icon><Connection /></el-icon></span>审批链路
          </div>
          <div class="flow-steps">
            <template v-for="(node, idx) in detailData.timeline" :key="idx">
              <div class="flow-step" :class="'is-' + (node.state || 'pending')">
                <div class="step-icon">
                  <el-icon v-if="node.state === 'done'"><Check /></el-icon>
                  <el-icon v-else-if="node.state === 'rejected'"><Close /></el-icon>
                  <span v-else class="step-index">{{ idx }}</span>
                </div>
                <div class="step-label">
                  {{ node.node }}
                  <span v-if="node.state === 'current'" class="step-flag">审批中</span>
                  <span v-else-if="node.state === 'rejected'" class="step-flag danger">已驳回</span>
                </div>
                <div class="step-desc">{{ formatStepDesc(node) }}</div>
              </div>
              <div
                v-if="idx < detailData.timeline.length - 1"
                class="step-line"
                :class="{ passed: node.state === 'done' }"
              />
            </template>
          </div>
        </div>

        <!-- 审批意见 -->
        <div class="detail-section">
          <div class="section-title">
            <span class="section-icon"><el-icon><ChatDotSquare /></el-icon></span>审批意见
          </div>
          <div v-if="detailData.reviews && detailData.reviews.length" class="review-list">
            <div v-for="(review, idx) in detailData.reviews" :key="idx" class="review-item">
              <div class="review-header">
                <span class="review-user">{{ review.userName || review.reviewer || review.userId || '—' }}</span>
                <el-tag size="small" :type="review.resultTag || (review.result === '驳回' ? 'danger' : 'success')">
                  {{ review.result || '通过' }}
                </el-tag>
                <span class="review-time">{{ review.time || '—' }}</span>
              </div>
              <div class="review-opinion">{{ review.opinion || '无意见' }}</div>
            </div>
          </div>
          <el-empty v-else :image-size="64" description="暂无审批意见" />
        </div>

        <!-- 可配置审批链：节点 + 多审批人状态（会签/或签） -->
        <div class="detail-section">
          <div class="section-title">
            <span class="section-icon"><el-icon><Connection /></el-icon></span>审批链状态
          </div>
          <el-skeleton v-if="flowLoading" :rows="3" animated />
          <el-timeline v-else-if="flowList.length">
            <el-timeline-item
              v-for="(n, i) in flowList"
              :key="i"
              :type="nodeTimelineType(n)"
              :hollow="!n.finished"
              placement="top"
            >
              <div style="font-weight:600;">{{ n.nodeName }}</div>
              <div style="font-size:12px;color:var(--oa-muted);margin:2px 0 4px;">
                {{ multiModeText(n.multiMode) }}
              </div>
              <div v-if="n.assignees?.length">
                <el-tag
                  v-for="a in n.assignees"
                  :key="a.userId"
                  size="small"
                  :type="assigneeTagType(a.status)"
                  style="margin:0 6px 4px 0;"
                >
                  {{ a.userName }} · {{ taskStatusText(a.status) }}
                  <el-tag v-if="a.isAddSign === 1" size="small" type="warning" style="margin-left:4px;">加签</el-tag>
                </el-tag>
              </div>
              <div v-else style="font-size:12px;color:var(--oa-muted);">未开始</div>
            </el-timeline-item>
          </el-timeline>
          <el-empty v-else description="暂无审批链数据" :image-size="60" />
        </div>

        <!-- 操作区 -->
        <div class="detail-footer" v-if="detailData.canRecall || detailData.canUrge">
          <el-button v-if="detailData.canUrge" type="danger" :icon="Bell" @click="openUrge(detailData)">催办</el-button>
          <el-button v-if="detailData.canRecall" type="warning" :icon="RefreshLeft" @click="handleRecall(detailData)">撤回流程</el-button>
        </div>
      </div>
    </el-drawer>

    <!-- 催办弹窗 -->
    <el-dialog v-model="urgeVisible" title="催办审批" width="460px">
      <el-alert
        :title="`将向「${urgeData.processName || ''}」当前所有待审人发送催办提醒`"
        type="warning" :closable="false" show-icon class="mb-16"
      />
      <el-form label-width="90px">
        <el-form-item label="催办内容">
          <el-input
            v-model="urgeContent"
            type="textarea" :rows="4"
            placeholder="选填，例如：请尽快审批，该事项较紧急"
            maxlength="200" show-word-limit
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="urgeVisible = false">取消</el-button>
        <el-button type="primary" :loading="urgeSubmitting" :icon="Bell" @click="submitUrge">发送催办</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { Search, Refresh, Plus, View, RefreshLeft, Clock, User, Document, Connection, ChatDotSquare, Bell, Check, Close } from '@element-plus/icons-vue'
import { processDetailApi, processDictApi, processMyStartedApi, processRecallApi, processUrgeApi, processFlowApi } from '@/api/process'
import { sanitizeRichText as renderRich } from '@/utils/richText'

const userStore = useUserStore()

// 发起流程入口需要 process:create
const canCreate = computed(() => userStore.hasPermission('process:create'))

// 筛选条件（名称/类型/状态）、分页与数据
const searchForm = reactive({ name: '', type: '', status: '' })
const page = reactive({ current: 1, size: 10 })
const total = ref(0)
const list = ref([])

// 后端分页已经处理, 不需要前端本地再切
const pagedList = computed(() => list.value)

const detailVisible = ref(false)
const detailData = ref({})

// 抄送人展示：空值或空数组统一显示破折号，其余用顿号连接
function formatCcUsers(ccUsers) {
  if (!ccUsers || (Array.isArray(ccUsers) && ccUsers.length === 0)) return '—'
  if (typeof ccUsers === 'string') return ccUsers || '—'
  if (Array.isArray(ccUsers)) {
    return ccUsers.map(u => {
      if (typeof u === 'string') return u
      if (u && u.name) return u.name
      if (u && u.userName) return u.userName
      return String(u)
    }).join('，') || '—'
  }
  return String(ccUsers)
}

function formatStepDesc(node) {
  if (node.state === 'current') return node.user ? `${node.user} · 待审批` : '待审批'
  if (node.state === 'pending') return node.user ? `审批人：${node.user}` : '未开始'
  const parts = []
  if (node.user) parts.push(node.user)
  if (node.time) parts.push(node.time)
  if (node.opinion) parts.push(node.opinion)
  return parts.length ? parts.join(' · ') : '—'
}

function isLongText(item) {
  const key = String(item.key || '')
  const label = String(item.label || '')
  const longKeys = ['reason', 'content', 'summary', 'body', 'remark', 'description', 'opinion', 'plan']
  const longLabels = ['原因', '说明', '内容', '摘要', '意见', '备注', '正文', '计划', '详情']
  if (longKeys.some(k => key.toLowerCase().includes(k))) return true
  if (longLabels.some(l => label.includes(l))) return true
  return String(item.display || '').length > 40
}

// 筛选下拉项：状态/类型字典由后端读 aoa_dict 返回，前端不做映射
const statusOptions = ref([])
const typeOptions = ref([])
async function loadOptions() {
  try {
    statusOptions.value = await processDictApi('process_status') || []
  } catch {
    statusOptions.value = []
  }
  try {
    typeOptions.value = await processDictApi('process_type') || []
  } catch {
    typeOptions.value = []
  }
}

// 加载数据（展示字段全部由后端组装，前端只负责渲染）
async function loadList() {
  try {
    const res = await processMyStartedApi({
      current: page.current,
      size: page.size,
      userId: userStore.userInfo?.userId,
      processName: searchForm.name,
      processType: searchForm.type,
      processStatus: searchForm.status
    })
    list.value = res?.records || []
    total.value = res?.total || 0
  } catch (error) {
    list.value = []
    total.value = 0
    console.warn('我发起的流程列表加载失败', error)
  }
}

function handleSearch() { page.current = 1; loadList() }
function resetSearch() {
  searchForm.name = ''; searchForm.type = ''; searchForm.status = ''
  page.current = 1; loadList()
}
// 审批链状态（后端按流程定义 + 任务实例组装，前端只渲染）
const flowList = ref([])
const flowLoading = ref(false)

// 多人审批模式文案（后端枚举 SINGLE/ALL/ANY/SEQUENTIAL 的中文说法）
function multiModeText(mode) {
  return { SINGLE: '单人审批', ALL: '会签（需全部通过）', ANY: '或签（任一通过即可）', SEQUENTIAL: '依次审批' }[mode] || ''
}
// 任务状态中文名：未知状态原样返回，便于发现后端新增状态
function taskStatusText(status) {
  return { PENDING: '待审', PASSED: '已通过', REJECTED: '已驳回', TRANSFERRED: '已转办', CANCELLED: '已作废' }[status] || status
}
function assigneeTagType(status) {
  return { PENDING: 'warning', PASSED: 'success', REJECTED: 'danger', TRANSFERRED: 'info', CANCELLED: 'info' }[status] || 'info'
}
function nodeTimelineType(n) {
  if (n.finished) return 'success'
  return n.assignees?.some(a => a.status === 'PENDING') ? 'primary' : 'info'
}

// 拉审批链：节点与审批人状态由后端组装，前端只按时间轴渲染
async function loadFlow(processId) {
  flowLoading.value = true
  flowList.value = []
  try {
    flowList.value = await processFlowApi(processId) || []
  } catch {
    flowList.value = []
  } finally {
    flowLoading.value = false
  }
}

// 打开详情抽屉：拿详情与审批链两条数据，任一失败给提示但不影响另一部分
async function openDetail(row) {
  try {
    detailData.value = await processDetailApi(row.processId, userStore.userInfo?.userId)
    detailVisible.value = true
    loadFlow(row.processId)
  } catch (error) {
    ElMessage.error(error.message || '流程详情加载失败')
  }
}

/* ===== 催办 ===== */
const urgeVisible = ref(false)
const urgeData = ref({})
const urgeContent = ref('')
const urgeSubmitting = ref(false)

// 打开催办弹窗：记住目标流程并清空上次留言
function openUrge(row) {
  urgeData.value = row
  urgeContent.value = ''
  urgeVisible.value = true
}
// 【演示功能2·催办】把催办留言发给后端 POST /api/process/{id}/urge，
// 由后端校验发起人身份、定位当前节点审批人、落催办记录并发送提醒；前端只刷新列表与提示。
async function submitUrge() {
  urgeSubmitting.value = true
  try {
    await processUrgeApi(urgeData.value.processId, urgeContent.value)
    ElMessage.success('催办已发送')
    urgeVisible.value = false
    loadList()
  } catch (error) {
    ElMessage.error(error.message || '催办失败')
  } finally {
    urgeSubmitting.value = false
  }
}
// 撤回流程：二次确认后调接口；撤回成功才刷新列表，失败保留原状并提示原因
async function handleRecall(row) {
  try {
    await ElMessageBox.confirm(`确认撤回流程【${row.processName}】？`, '提示', { type: 'warning' })
  } catch { return }
  try {
    await processRecallApi(row.processId, userStore.userInfo?.userId)
    ElMessage.success('撤回成功！')
    loadList()
  } catch (error) {
    ElMessage.error(error.message || '撤回失败')
  }
}

onMounted(async () => {
  await loadOptions()
  loadList()
})
</script>

<style scoped lang="scss">
.mb-16 { margin-bottom: 16px; }
.mt-16 { margin-top: 16px; }

.process-detail {
  padding: 0 8px 20px;

  .detail-summary {
    margin-bottom: 24px;
    padding-bottom: 20px;
    border-bottom: 1px solid #e4e7ed;

    .summary-title {
      font-size: 18px;
      font-weight: 600;
      color: #303133;
      margin-bottom: 12px;
      line-height: 1.4;
    }

    .summary-meta {
      display: flex;
      align-items: center;
      gap: 16px;
      flex-wrap: wrap;

      .summary-node {
        display: inline-flex;
        align-items: center;
        gap: 6px;
        color: #606266;
        font-size: 14px;

        .el-icon { color: #409eff; }
      }
    }
  }

  .detail-section {
    margin-bottom: 24px;

    .section-title {
      display: flex;
      align-items: center;
      gap: 8px;
      font-size: 16px;
      font-weight: 600;
      color: #303133;
      margin-bottom: 14px;
      padding-left: 10px;
      border-left: 4px solid #409eff;

      .section-icon {
        display: inline-flex;
        color: #409eff;
      }
    }

    :deep(.el-descriptions__cell) {
      padding: 12px 16px !important;
    }

    :deep(.el-descriptions__label) {
      width: 120px;
      background-color: #f5f7fa;
      font-weight: 500;
    }
  }

  .pre-wrap {
    margin: 0;
    white-space: pre-wrap;
    word-break: break-word;
    font-family: inherit;
    line-height: 1.6;
    color: #303133;
  }

  /* 审批链路：完整节点链，状态徽标 + 连接线 */
  .flow-steps {
    display: flex;
    align-items: flex-start;
    padding: 6px 2px 10px;
    overflow-x: auto;

    .flow-step {
      flex: 0 0 auto;
      min-width: 104px;
      max-width: 148px;
      display: flex;
      flex-direction: column;
      align-items: center;
      text-align: center;
      gap: 8px;

      .step-icon {
        width: 32px;
        height: 32px;
        display: flex;
        align-items: center;
        justify-content: center;
        border-radius: 8px;
        font-size: 15px;
        background: var(--oa-surface-muted);
        border: 1px solid var(--oa-border);
        color: var(--oa-muted);
        transition: background-color .2s, border-color .2s, color .2s;
      }

      .step-index {
        font-size: 13px;
        font-weight: 600;
      }

      .step-label {
        font-size: 13px;
        font-weight: 600;
        line-height: 1.3;
        color: var(--oa-muted);
        display: flex;
        align-items: center;
        gap: 6px;
      }

      .step-flag {
        font-size: 11px;
        font-weight: 500;
        line-height: 1;
        padding: 3px 6px;
        border-radius: 4px;
        color: var(--oa-primary);
        background: var(--oa-primary-soft);

        &.danger {
          color: var(--oa-danger);
          background: color-mix(in srgb, var(--oa-danger) 12%, transparent);
        }
      }

      .step-desc {
        font-size: 12px;
        line-height: 1.4;
        color: var(--oa-muted);
        max-width: 140px;
        word-break: break-all;
      }

      &.is-done {
        .step-icon {
          background: var(--oa-success);
          border-color: var(--oa-success);
          color: #fff;
        }
        .step-label { color: var(--oa-text); }
        .step-desc { color: var(--oa-muted); }
      }

      &.is-current {
        .step-icon {
          background: var(--oa-primary);
          border-color: var(--oa-primary);
          color: #fff;
          animation: step-pulse 2.2s ease-out infinite;
        }
        .step-label { color: var(--oa-primary); }
      }

      &.is-rejected {
        .step-icon {
          background: var(--oa-danger);
          border-color: var(--oa-danger);
          color: #fff;
        }
        .step-label { color: var(--oa-danger); }
      }
    }

    .step-line {
      flex: 1 1 24px;
      min-width: 24px;
      height: 2px;
      margin-top: 15px;
      border-radius: 1px;
      background: var(--oa-border);

      &.passed { background: var(--oa-success); }
    }
  }

  @keyframes step-pulse {
    0% { box-shadow: 0 0 0 0 color-mix(in srgb, var(--oa-primary) 45%, transparent); }
    70% { box-shadow: 0 0 0 8px transparent; }
    100% { box-shadow: 0 0 0 0 transparent; }
  }

  .review-list {
    display: flex;
    flex-direction: column;
    gap: 12px;

    .review-item {
      padding: 14px 16px;
      background: #f5f7fa;
      border-radius: 8px;

      .review-header {
        display: flex;
        align-items: center;
        gap: 12px;
        margin-bottom: 8px;
        flex-wrap: wrap;

        .review-user {
          font-weight: 600;
          color: #303133;
        }

        .review-time {
          margin-left: auto;
          color: #909399;
          font-size: 13px;
        }
      }

      .review-opinion {
        color: #606266;
        line-height: 1.6;
        padding-left: 4px;
      }
    }
  }

  .detail-footer {
    position: sticky;
    bottom: 0;
    margin-top: 8px;
    padding: 16px 0 4px;
    background: #fff;
    border-top: 1px solid #e4e7ed;
    display: flex;
    justify-content: flex-end;
  }
}

/* 公文正文富文本回显 */
.rich-view { line-height: 1.6; overflow-wrap: anywhere; }
.rich-view :deep(p), .rich-view :deep(div) { margin: 0 0 .4em; }
</style>
