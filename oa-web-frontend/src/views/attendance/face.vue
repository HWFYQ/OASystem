<template>
  <div class="page-container face-manage-page">
    <div class="page-header">
      <div>
        <h2>人脸管理</h2>
        <p>查看员工人脸录入情况与校验流水，向未录入的同事发送催录通知；采集只能由员工本人在考勤打卡页完成</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" circle title="刷新" @click="loadAll" />
      </div>
    </div>

    <!-- 规则状态：结论由后端下发，这里只选择展示哪种说法 -->
    <el-alert v-if="summary.faceEnabled !== 1" type="info" show-icon :closable="false" class="rule-alert">
      <template #title>当前考勤规则未开启人脸打卡，下面的名单仅作为底库台账参考。</template>
    </el-alert>
    <el-alert v-else-if="summary.faceRequireEnroll === 1 && (summary.missingCount ?? 0) > 0" type="warning" show-icon :closable="false" class="rule-alert">
      <template #title>
        规则要求「必须录入人脸才能打卡」，目前还有 {{ summary.missingCount }} 人未录入，这些同事打卡会被拒绝。
        <el-button v-if="canManage" type="warning" size="small" class="alert-btn" @click="remindAll">一键催录</el-button>
      </template>
    </el-alert>
    <el-alert v-else-if="summary.faceRequireEnroll === 1" type="success" show-icon :closable="false" class="rule-alert">
      <template #title>规则要求「必须录入人脸才能打卡」，当前员工均已录入。</template>
    </el-alert>
    <el-alert v-else type="info" show-icon :closable="false" class="rule-alert">
      <template #title>未录入人脸时只做记录提示，不影响打卡。</template>
    </el-alert>

    <!-- 统计卡：数值、百分比、比例全部来自后端 summary，前端只负责渲染 -->
    <el-row :gutter="16" class="face-stats">
      <el-col :xs="12" :sm="8" :md="6" :lg="4">
        <div class="stat-card cover" :style="{ '--i': 0 }" @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><Camera /></el-icon></span>
          <div class="info">
            <div class="num"><CountUpValue :value="summary.coveragePercent ?? 0" /><i>%</i></div>
            <div class="title">覆盖率</div>
            <div class="note">{{ summary.enrolledCount ?? 0 }} / {{ summary.totalEmployees ?? 0 }} 人</div>
          </div>
          <div class="stat-viz"><MiniCoverageTicks :ratio="summary.coverageRatio ?? 0" color="#2878f0" /></div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="8" :md="6" :lg="4">
        <div class="stat-card missing" :style="{ '--i': 1 }" @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><WarningFilled /></el-icon></span>
          <div class="info">
            <div class="num"><CountUpValue :value="summary.missingCount ?? 0" /></div>
            <div class="title">未录入</div>
            <div class="note">打卡会被拒绝</div>
          </div>
          <div class="stat-viz">
            <MiniFaceOutline :ratio="summary.missingRatio ?? 0" :warn="(summary.missingCount ?? 0) > 0" color="#dc921d" />
          </div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="8" :md="6" :lg="4">
        <div class="stat-card stale" :style="{ '--i': 2 }" @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><RefreshRight /></el-icon></span>
          <div class="info">
            <div class="num"><CountUpValue :value="summary.staleCount ?? 0" /></div>
            <div class="title">需重新录入</div>
            <div class="note">算法版本升级</div>
          </div>
          <div class="stat-viz"><MiniStackBlocks :ratio="summary.staleRatio ?? 0" color="#7465d6" /></div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="8" :md="6" :lg="4">
        <div class="stat-card pass" :style="{ '--i': 3 }" @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><CircleCheckFilled /></el-icon></span>
          <div class="info">
            <div class="num"><CountUpValue :value="summary.todayPassPercent ?? 0" /><i>%</i></div>
            <div class="title">校验通过率</div>
            <div class="note">今日 {{ summary.todayPassCount ?? 0 }}/{{ summary.todayCount ?? 0 }} 次</div>
          </div>
          <div class="stat-viz"><MiniPingRings :ratio="summary.todayPassRatio ?? 0" color="#12a37f" /></div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="8" :md="6" :lg="4">
        <div class="stat-card rejected" :style="{ '--i': 4 }" @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><Lock /></el-icon></span>
          <div class="info">
            <div class="num"><CountUpValue :value="summary.todayNoFaceCount ?? 0" /></div>
            <div class="title">未录脸被拒</div>
            <div class="note">今日累计</div>
          </div>
          <div class="stat-viz">
            <MiniDropStreaks :ratio="summary.todayNoFaceRatio ?? 0" :active="(summary.todayNoFaceCount ?? 0) > 0" color="#ec6175" />
          </div>
        </div>
      </el-col>
      <el-col :xs="12" :sm="8" :md="6" :lg="4">
        <div class="stat-card scheme" :style="{ '--i': 5 }" @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><Cpu /></el-icon></span>
          <div class="info">
            <div class="num is-text">{{ summary.currentProvider || '—' }}</div>
            <div class="title">识别方案</div>
            <div class="note">{{ summary.currentAlgorithm || '—' }}</div>
          </div>
          <div class="stat-viz"><MiniFaceFrame color="#64748b" /></div>
        </div>
      </el-col>
    </el-row>

    <el-tabs v-model="activeTab" class="face-tabs" @tab-change="handleTabChange">
      <el-tab-pane label="底库名单" name="members">
        <div class="filter-panel card-box">
          <el-form :inline="true" :model="memberFilters" @submit.prevent="loadMembers">
            <el-form-item label="员工">
              <el-input v-model="memberFilters.userName" clearable placeholder="姓名或账号" @keyup.enter="loadMembers" />
            </el-form-item>
            <el-form-item label="录入状态">
              <el-select v-model="memberFilters.status" clearable placeholder="全部" style="width:170px">
                <el-option label="全部" value="" />
                <el-option label="已录入" value="enrolled" />
                <el-option label="未录入" value="missing" />
                <el-option label="需重新录入" value="stale" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button @click="resetMemberFilters">重置</el-button>
              <el-button type="primary" :icon="Search" @click="loadMembers">搜索</el-button>
            </el-form-item>
          </el-form>
        </div>

        <div class="toolbar-row" v-if="canManage">
          <span class="toolbar-tip">已选 {{ selected.length }} 人</span>
          <el-button size="small" :icon="Bell" :disabled="!selected.length" @click="remind(selectedIds)">发送催录通知</el-button>
          <el-button size="small" :icon="RefreshRight" :disabled="!selected.length" @click="confirmReset(selectedIds)">重置（要求重录）</el-button>
          <el-button size="small" type="danger" :icon="Delete" :disabled="!selected.length" @click="confirmRemove(selectedIds)">删除底库</el-button>
        </div>
        <div v-else class="readonly-tip-bar">
          <el-icon><InfoFilled /></el-icon>
          <span>当前账号只有查看权限，如需催录或删除人脸请联系人事经理。</span>
        </div>

        <div class="table-panel card-box">
          <el-table v-loading="membersLoading" :data="members" border stripe @selection-change="onSelectionChange">
            <el-table-column v-if="canManage" type="selection" width="46" />
            <el-table-column prop="realName" label="员工" width="110" />
            <el-table-column prop="deptName" label="部门" width="140" show-overflow-tooltip />
            <el-table-column prop="positionName" label="岗位" width="130" show-overflow-tooltip />
            <el-table-column label="录入状态" width="130" align="center">
              <template #default="{ row }">
                <el-tag size="small" effect="light" :type="memberState(row).type">{{ memberState(row).text }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="录入时间" width="160">
              <template #default="{ row }">{{ row.enrolledAt ? formatTime(row.enrolledAt) : '—' }}</template>
            </el-table-column>
            <el-table-column label="最近校验" width="160">
              <template #default="{ row }">{{ row.lastVerifiedAt ? formatTime(row.lastVerifiedAt) : '—' }}</template>
            </el-table-column>
            <el-table-column label="最近相似度" width="110" align="right">
              <template #default="{ row }">{{ similarityText(row.lastSimilarity) }}</template>
            </el-table-column>
            <el-table-column label="连续失败" width="100" align="right">
              <template #default="{ row }">{{ row.failCount ?? 0 }} 次</template>
            </el-table-column>
            <el-table-column prop="algorithm" label="特征算法" width="140" />
            <el-table-column label="操作" width="200" fixed="right" align="center">
              <template #default="{ row }">
                <template v-if="canManage">
                  <el-button link type="primary" :icon="Bell" @click="remind([row.userId])">催录</el-button>
                  <el-button link type="warning" :icon="RefreshRight" @click="confirmReset([row.userId])">重置</el-button>
                  <el-button link type="danger" :icon="Delete" @click="confirmRemove([row.userId])">删除</el-button>
                </template>
                <span v-else class="cell-muted">—</span>
              </template>
            </el-table-column>
            <template #empty><el-empty description="没有符合条件的员工" /></template>
          </el-table>
          <div class="pagination">
            <el-pagination
              v-model:current-page="memberPage.current"
              v-model:page-size="memberPage.size"
              layout="total, sizes, prev, pager, next"
              :total="memberTotal"
              :page-sizes="[10, 20, 50, 100]"
              @current-change="loadMembers"
              @size-change="loadMembers"
            />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="校验流水" name="logs">
        <div class="filter-panel card-box">
          <el-form :inline="true" :model="logFilters" @submit.prevent="loadLogs">
            <el-form-item label="员工">
              <el-input v-model="logFilters.userName" clearable placeholder="姓名或账号" @keyup.enter="loadLogs" />
            </el-form-item>
            <el-form-item label="打卡日期">
              <el-date-picker
                v-model="logDateRange"
                type="daterange"
                value-format="YYYY-MM-DD"
                start-placeholder="开始日期"
                end-placeholder="结束日期"
                @change="onLogDateChange"
              />
            </el-form-item>
            <el-form-item label="校验结果">
              <el-select v-model="logFilters.result" clearable placeholder="全部" style="width:140px">
                <el-option label="全部" value="" />
                <el-option label="通过" value="pass" />
                <el-option label="未通过" value="fail" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button @click="resetLogFilters">重置</el-button>
              <el-button type="primary" :icon="Search" @click="loadLogs">搜索</el-button>
            </el-form-item>
          </el-form>
        </div>

        <div class="table-panel card-box">
          <el-table v-loading="logsLoading" :data="logs" border stripe>
            <el-table-column prop="realName" label="员工" width="110" />
            <el-table-column prop="deptName" label="部门" width="140" show-overflow-tooltip />
            <el-table-column prop="attendDate" label="打卡日期" width="120" />
            <el-table-column label="班次" width="90" align="center">
              <template #default="{ row }">
                <el-tag size="small" effect="light" :type="row.punchType === 'PM' ? 'warning' : 'success'">{{ row.punchType === 'PM' ? '下班' : '上班' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="结果" width="100" align="center">
              <template #default="{ row }">
                <el-tag size="small" effect="light" :type="row.verified === 1 ? 'success' : 'danger'">{{ row.verified === 1 ? '通过' : '未通过' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="相似度" width="100" align="right">
              <template #default="{ row }">{{ similarityText(row.similarity) }}</template>
            </el-table-column>
            <el-table-column label="阈值" width="90" align="right">
              <template #default="{ row }">{{ similarityText(row.threshold) }}</template>
            </el-table-column>
            <el-table-column label="活体" width="90" align="center">
              <template #default="{ row }">{{ row.liveness === 1 ? '通过' : (row.liveness === null ? '—' : '未通过') }}</template>
            </el-table-column>
            <el-table-column label="耗时" width="90" align="right">
              <template #default="{ row }">{{ row.elapsedMs == null ? '—' : row.elapsedMs + 'ms' }}</template>
            </el-table-column>
            <el-table-column label="说明" min-width="200" show-overflow-tooltip>
              <template #default="{ row }">{{ row.message || '—' }}</template>
            </el-table-column>
            <el-table-column label="校验时间" width="170">
              <template #default="{ row }">{{ row.createTime ? formatTime(row.createTime) : '—' }}</template>
            </el-table-column>
            <el-table-column prop="ip" label="来源IP" width="140" />
            <template #empty><el-empty description="暂无校验流水" /></template>
          </el-table>
          <div class="pagination">
            <el-pagination
              v-model:current-page="logPage.current"
              v-model:page-size="logPage.size"
              layout="total, sizes, prev, pager, next"
              :total="logTotal"
              :page-sizes="[10, 20, 50, 100]"
              @current-change="loadLogs"
              @size-change="loadLogs"
            />
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh, RefreshRight, Delete, Bell, InfoFilled, Camera, WarningFilled, CircleCheckFilled, Lock, Cpu } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import CountUpValue from '@/components/CountUpValue.vue'
import MiniCoverageTicks from './components/MiniCoverageTicks.vue'
import MiniFaceOutline from './components/MiniFaceOutline.vue'
import MiniStackBlocks from './components/MiniStackBlocks.vue'
import MiniPingRings from './components/MiniPingRings.vue'
import MiniDropStreaks from './components/MiniDropStreaks.vue'
import MiniFaceFrame from './components/MiniFaceFrame.vue'
import {
  faceManageSummaryApi,
  faceManageListApi,
  faceManageLogsApi,
  faceManageRemindApi,
  faceManageResetApi,
  faceManageRemoveApi
} from '@/api/attendance'

const userStore = useUserStore()
// 真正的拦截在后端，这里只决定按钮出不出来
const canManage = computed(() => userStore.hasPermission('attendance:face:manage'))

const activeTab = ref('members')
const summary = ref({})

const members = ref([])
const memberTotal = ref(0)
const membersLoading = ref(false)
const selected = ref([])
const memberFilters = reactive({ userName: '', status: '' })
const memberPage = reactive({ current: 1, size: 20 })

const logs = ref([])
const logTotal = ref(0)
const logsLoading = ref(false)
const logDateRange = ref([])
const logFilters = reactive({ userName: '', startDate: '', endDate: '', result: '' })
const logPage = reactive({ current: 1, size: 20 })

const selectedIds = computed(() => selected.value.map(row => row.userId))

/** 三种状态由后端给的标志位决定：未录入 / 需重录 / 已录入 */
function memberState (row) {
  if (row.enrolled !== 1) return { type: 'info', text: '未录入' }
  if (row.needRenew) return { type: 'warning', text: '需重新录入' }
  return { type: 'success', text: '已录入' }
}

function similarityText (value) {
  if (value === null || value === undefined || value === '') return '—'
  return Number(value).toFixed(4)
}

function formatTime (value) {
  const text = String(value || '')
  return text.includes('T') ? text.replace('T', ' ').slice(0, 19) : text
}

function cleanParams (obj) {
  return Object.fromEntries(Object.entries(obj).filter(([_, v]) => v !== null && v !== undefined && v !== ''))
}

function onSelectionChange (rows) {
  selected.value = rows
}

function onLogDateChange (val) {
  logFilters.startDate = val?.[0] || ''
  logFilters.endDate = val?.[1] || ''
}

function resetMemberFilters () {
  memberFilters.userName = ''
  memberFilters.status = ''
  memberPage.current = 1
  loadMembers()
}

function resetLogFilters () {
  logFilters.userName = ''
  logFilters.startDate = ''
  logFilters.endDate = ''
  logFilters.result = ''
  logDateRange.value = []
  logPage.current = 1
  loadLogs()
}

async function loadSummary () {
  try {
    summary.value = await faceManageSummaryApi() || {}
  } catch (e) {
    summary.value = {}
  }
}

async function loadMembers () {
  membersLoading.value = true
  try {
    const data = await faceManageListApi({
      ...cleanParams({ ...memberFilters }),
      current: memberPage.current,
      size: memberPage.size
    })
    members.value = data.records || []
    memberTotal.value = data.total || 0
  } catch (e) {
    ElMessage.error(e?.message || '人脸名单加载失败')
  } finally {
    membersLoading.value = false
  }
}

async function loadLogs () {
  logsLoading.value = true
  try {
    const data = await faceManageLogsApi({
      ...cleanParams({ ...logFilters }),
      current: logPage.current,
      size: logPage.size
    })
    logs.value = data.records || []
    logTotal.value = data.total || 0
  } catch (e) {
    ElMessage.error(e?.message || '校验流水加载失败')
  } finally {
    logsLoading.value = false
  }
}

function handleTabChange (tab) {
  if (tab === 'logs' && !logs.value.length) loadLogs()
}

async function remind (userIds) {
  try {
    const res = await faceManageRemindApi({ userIds })
    ElMessage.success(res?.sent === false
      ? `已处理 ${res.targetCount} 人，但通知下发失败，请手动提醒`
      : `已向 ${res?.targetCount ?? 0} 人发送催录通知`)
  } catch (e) {
    ElMessage.error(e?.message || '催录通知发送失败')
  }
}

function remindAll () {
  remind([])
}

async function confirmReset (userIds) {
  try {
    await ElMessageBox.confirm(
      '重置后这些同事的底库会被停用，下次打卡前必须重新录入人脸。',
      '确认重置人脸底库',
      { type: 'warning', confirmButtonText: '确认重置', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    const res = await faceManageResetApi({ userIds })
    ElMessage.success(`已重置 ${res?.affected ?? 0} 人`)
    loadAll()
  } catch (e) {
    ElMessage.error(e?.message || '重置失败')
  }
}

async function confirmRemove (userIds) {
  try {
    await ElMessageBox.confirm(
      '删除后人脸特征将被彻底清除，需要员工本人重新录入。通常用于员工要求删除其个人信息。',
      '确认删除人脸底库',
      { type: 'error', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    const res = await faceManageRemoveApi({ userIds })
    ElMessage.success(`已删除 ${res?.affected ?? 0} 人的底库`)
    loadAll()
  } catch (e) {
    ElMessage.error(e?.message || '删除失败')
  }
}

/** 卡片表面跟随光标的高光，与首页/流程中心同一套交互（motion-ref 11.5 Glow Trace） */
function trackGlow (event) {
  const target = event.currentTarget
  if (!target) return
  const rect = target.getBoundingClientRect()
  target.style.setProperty('--mx', `${event.clientX - rect.left}px`)
  target.style.setProperty('--my', `${event.clientY - rect.top}px`)
}

function resetGlow (event) {
  const target = event.currentTarget
  target?.style.removeProperty('--mx')
  target?.style.removeProperty('--my')
}

function loadAll () {
  loadSummary()
  if (activeTab.value === 'logs') {
    loadLogs()
  } else {
    loadMembers()
  }
}

onMounted(loadAll)
</script>

<style scoped>
/* 颜色全部走 --oa-* 主题变量，随 light/dark/glass/midnight 自动切换 */

/* ---- 页内 Element 表格：映射到主题变量（light 下取值与默认一致） ---- */
.face-manage-page :deep(.el-table) {
  --el-table-bg-color: var(--oa-surface);
  --el-table-tr-bg-color: var(--oa-surface);
  --el-table-header-bg-color: var(--oa-surface-muted);
  --el-table-header-text-color: var(--oa-muted);
  --el-table-text-color: var(--oa-text);
  --el-table-row-hover-bg-color: var(--oa-hover);
  --el-table-border-color: var(--oa-border);
  color: var(--oa-text);
}
.face-manage-page :deep(.el-table th.el-table__cell) { color: var(--oa-muted); }

/* 状态徽标与标签一律直角/小圆角，不用胶囊 */
.face-manage-page :deep(.el-tag) {
  border-radius: 4px;
}

.rule-alert {
  margin-bottom: 14px;
  border-radius: 6px;
}

.alert-btn {
  margin-left: 12px;
  border-radius: 4px;
}

/* ---- 统计卡：与首页、流程中心同一套结构与交互（常驻柔光 + 光标高光） ---- */
.face-stats { margin-bottom: 14px; }
/* 同行卡片等高：el-row 是 flex，el-col 先撑满行高，卡片再铺满 el-col */
.face-stats :deep(.el-col) { display: flex; }

.stat-card {
  position: relative;
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 92px;
  padding: 14px 0;
  transition: transform .2s;
  animation: stat-rise .5s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i, 0) * 80ms);

  &:hover { transform: translateY(-2px); }

  /* 六张卡各取一个色调，与右侧迷你图、图标底色保持一致 */
  &.cover { --tone: #2878f0; }
  &.missing { --tone: #dc921d; }
  &.stale { --tone: #7465d6; }
  &.pass { --tone: #12a37f; }
  &.rejected { --tone: #ec6175; }
  &.scheme { --tone: #64748b; }
}

/* 入场位移走 translate 独立属性，animation 终态不会覆盖 hover 的 transform 上浮 */
@keyframes stat-rise {
  from { opacity: 0; translate: 0 14px; }
  to { opacity: 1; translate: 0 0; }
}

.stat-glow {
  position: absolute;
  inset: 0;
  border-radius: inherit;
  overflow: hidden;
  pointer-events: none;
}
.stat-glow::before {
  content: '';
  position: absolute;
  left: -20%;
  top: -55%;
  width: 140%;
  height: 210%;
  background: radial-gradient(closest-side, color-mix(in srgb, var(--tone) 11%, transparent), transparent 72%);
  animation: glow-drift 7s ease-in-out infinite;
  animation-delay: calc(var(--i) * 900ms);
  will-change: transform, opacity;
}
@keyframes glow-drift {
  0% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
  30% { transform: translate3d(13%, -9%, 0) scale(1.2); opacity: 1; }
  62% { transform: translate3d(17%, 5%, 0) scale(1.05); opacity: .74; }
  100% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
}
/* 悬停时叠加一层跟随光标的高光（motion-ref 11.5 Glow Trace） */
.stat-glow::after {
  content: '';
  position: absolute;
  inset: 0;
  opacity: 0;
  background: radial-gradient(190px circle at var(--mx, 50%) var(--my, 50%), color-mix(in srgb, var(--tone) 16%, transparent), transparent 66%);
  transition: opacity .3s ease;
}
.stat-card:hover .stat-glow::after { opacity: 1; }

/* 内容抬到柔光之上 */
.info, .stat-viz { position: relative; z-index: 1; }
.stat-icon {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 38px;
  height: 38px;
  flex: 0 0 38px;
  border-radius: 7px;
  background: color-mix(in srgb, var(--tone) 16%, var(--oa-surface));
  color: var(--tone);
  font-size: 19px;
}
.stat-viz { position: relative; display: grid; place-items: center; flex: 0 0 auto; margin-left: auto; padding-left: 4px; }

.stat-card {
  .info {
    position: relative;
    min-width: 0;
    .num { color: var(--oa-text); font-size: 21px; font-weight: 700; line-height: 1.1; font-variant-numeric: tabular-nums; white-space: nowrap; transition: color .24s ease; }
    /* 百分比单位跟着数字走，读起来是一个整体 */
    .num i { margin-left: 1px; color: var(--oa-muted); font-size: 11px; font-style: normal; font-weight: 600; }
    /* 识别方案是文字型数值，字号降一档避免撑破卡片 */
    .num.is-text { font-size: 14px; letter-spacing: -.2px; word-break: break-all; }
    .title { margin-top: 4px; color: var(--oa-muted); font-size: 12px; white-space: nowrap; }
    .note { margin-top: 3px; color: var(--oa-muted); font-size: 11px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  }
  &:hover .info .num { color: var(--tone); }
}

@media (max-width: 768px) {
  .stat-viz { display: none; }
}

@media (prefers-reduced-motion: reduce) {
  .stat-card { animation: none !important; }
  .stat-card, .info .num { transition: none !important; }
  .stat-glow::before { animation: none; transform: translate3d(-16%, 7%, 0); opacity: .85; }
}

.face-tabs {
  margin-top: 4px;
}

.toolbar-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  padding: 10px 14px;
  background: var(--oa-surface);
  border: 1px solid var(--oa-border);
  border-radius: 6px;
}

.toolbar-tip {
  font-size: 13px;
  color: var(--el-text-color-secondary);
  margin-right: auto;
}

.readonly-tip-bar {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 12px;
  padding: 10px 14px;
  font-size: 13px;
  color: var(--el-color-info);
  background: var(--el-color-info-light-9);
  border: 1px solid var(--el-color-info-light-5);
  border-radius: 6px;
}

.cell-muted {
  color: var(--el-text-color-placeholder);
}

.pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>
