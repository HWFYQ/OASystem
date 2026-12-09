<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-select v-model="query.projectId" placeholder="所属项目" clearable filterable style="width: 240px" @change="onQueryChange">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-input v-model="query.keyword" placeholder="迭代名称" clearable style="width: 180px" @keyup.enter="onQueryChange" />
      <el-radio-group v-model="query.status" size="small" @change="onQueryChange">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button value="ACTIVE">进行中</el-radio-button>
        <el-radio-button value="PLANNING">计划中</el-radio-button>
        <el-radio-button value="DONE">已结束</el-radio-button>
      </el-radio-group>
      <el-button type="primary" :icon="Plus" @click="openCreate">新建迭代</el-button>
      <el-button circle :icon="Refresh" @click="loadList" />
    </div>

    <!-- 当前迭代驾驶舱：一屏回答「这批节奏对不对、下一步干什么」 -->
    <section v-if="current" class="cockpit">
      <div class="ck-top">
        <div class="ck-title">
          <span class="ck-dot" :style="{ background: STATUS_COLOR[current.status] }"></span>
          <b>{{ current.iter_name }}</b>
          <span class="pill" :class="'pill-' + statusType(current.status)">{{ statusLabel(current.status) }}</span>
          <span class="ck-project">{{ current.project_name || '—' }}</span>
        </div>
        <div class="ck-ops">
          <el-button size="small" plain @click="openCockpit(current)">驾驶舱</el-button>
          <el-button size="small" @click="openEdit(current)">编辑</el-button>
          <el-button v-if="current.status === 'ACTIVE'" size="small" type="primary" @click="openClose(current)">结束迭代</el-button>
        </div>
      </div>
      <p class="ck-goal">{{ current.goal || '未填写迭代目标 —— 建议写清本批要交付什么，团队才有共同承诺' }}</p>

      <div class="ck-body">
        <div class="ck-time">
          <div class="ck-countdown">
            <b :class="{ danger: Number(current.days_left) < 0 }">{{ daysText(current) }}</b>
            <span>{{ current.start_date || '?' }} ~ {{ current.end_date || '?' }} · 共 {{ current.days_total || '—' }} 天</span>
          </div>
          <!-- 双标记条：灰底=时间已过，蓝=需求完成，落后时一眼看出 -->
          <div class="time-bar">
            <i class="fill-time" :style="{ width: pct(current.time_progress) }"></i>
            <i class="fill-work" :style="{ width: pct(current.progress) }"></i>
          </div>
          <span class="ck-time-note">时间已过 {{ current.time_progress || 0 }}% · 需求完成 {{ current.progress || 0 }}%
            <template v-if="gap(current) > 0"> · <b class="danger">落后 {{ gap(current) }}%</b></template>
            <template v-else-if="gap(current) < 0"> · <b class="ok">提前 {{ -gap(current) }}%</b></template>
          </span>
        </div>
        <div class="ck-stats">
          <div class="ck-stat"><b>{{ current.req_done || 0 }}<em>/{{ current.req_count || 0 }}</em></b><span>需求交付</span></div>
          <div class="ck-stat"><b>{{ current.task_done || 0 }}<em>/{{ current.task_count || 0 }}</em></b><span>任务完成</span></div>
          <div class="ck-stat"><b :class="{ danger: Number(current.bug_open) > 0 }">{{ current.bug_open || 0 }}</b><span>未关闭缺陷</span></div>
        </div>
      </div>

      <div class="ck-advice">
        <span class="advice" :class="'a-' + healthOf(current).level">
          <el-icon><Warning v-if="healthOf(current).level !== 'ok'" /><CircleCheck v-else /></el-icon>
          {{ healthOf(current).label }}
        </span>
        <span v-for="t in adviceOf(current)" :key="t" class="advice-text">{{ t }}</span>
      </div>
    </section>

    <div class="card" v-loading="loading">
      <div class="card-head">
        <h3 class="card-title">全部迭代</h3>
        <span class="head-total">{{ rows.length }} 个迭代 · 进行中 {{ countBy('ACTIVE') }} · 计划中 {{ countBy('PLANNING') }} · 已结束 {{ countBy('DONE') }}</span>
      </div>
      <div class="iter-grid">
        <article v-for="it in viewRows" :key="it.iteration_id" class="iter-card">
          <div class="it-top">
            <span class="ck-dot" :style="{ background: STATUS_COLOR[it.status] }"></span>
            <span class="it-name">{{ it.iter_name }}</span>
            <span class="pill" :class="'pill-' + statusType(it.status)">{{ statusLabel(it.status) }}</span>
          </div>
          <div class="it-meta">
            <span>{{ it.project_name || '—' }}</span>
            <span>{{ it.start_date || '?' }} ~ {{ it.end_date || '?' }}</span>
          </div>
          <p class="it-goal">{{ it.goal || '暂无迭代目标' }}</p>
          <div class="it-bar">
            <i :style="{ width: pct(it.progress) }"></i>
          </div>
          <div class="it-bar-note">
            <span>需求完成 {{ it.progress || 0 }}%</span>
            <span class="muted">{{ daysText(it) }}</span>
          </div>
          <div class="it-stats">
            <div><b>{{ it.req_done || 0 }}<em>/{{ it.req_count || 0 }}</em></b><span>需求</span></div>
            <div><b>{{ it.task_done || 0 }}<em>/{{ it.task_count || 0 }}</em></b><span>任务</span></div>
            <div><b :class="{ danger: Number(it.bug_open) > 0 }">{{ it.bug_open || 0 }}</b><span>未关闭缺陷</span></div>
          </div>
          <div class="it-ops">
            <el-tooltip content="驾驶舱" placement="top"><el-button link type="primary" :icon="DataBoard" @click="openCockpit(it)" /></el-tooltip>
            <el-tooltip v-if="it.status === 'PLANNING'" content="启动迭代" placement="top"><el-button link type="success" :icon="VideoPlay" @click="flow(it, 'ACTIVE')" /></el-tooltip>
            <el-tooltip v-if="it.status === 'ACTIVE'" content="结束迭代" placement="top"><el-button link type="primary" :icon="CircleCheck" @click="openClose(it)" /></el-tooltip>
            <el-tooltip content="编辑" placement="top"><el-button link type="primary" :icon="Edit" @click="openEdit(it)" /></el-tooltip>
            <el-tooltip content="删除" placement="top"><el-button link type="danger" :icon="Delete" @click="removeRow(it)" /></el-tooltip>
          </div>
        </article>
      </div>
      <el-empty v-if="!viewRows.length" description="当前筛选下没有迭代" :image-size="70" />
    </div>

    <!-- 驾驶舱抽屉：本批交付清单 + 燃尽轨迹 -->
    <el-drawer v-model="cockpitDrawer" size="560px">
      <template #header>
        <div class="ck-head">
          <b>{{ cockpit.iteration?.iter_name }}</b>
          <span class="pill" :class="'pill-' + statusType(cockpit.iteration?.status)">{{ statusLabel(cockpit.iteration?.status) }}</span>
        </div>
      </template>
      <div v-loading="cockpitLoading">
        <div class="ck-meta">
          {{ cockpit.iteration?.project_name || '—' }} · {{ cockpit.iteration?.start_date || '?' }} ~ {{ cockpit.iteration?.end_date || '?' }} · {{ daysText(cockpit.iteration) }}
        </div>
        <p class="ck-goal sm">{{ cockpit.iteration?.goal || '未填写迭代目标' }}</p>

        <h4 class="sec-title">燃尽轨迹</h4>
        <div v-if="burn" class="burn">
          <svg :viewBox="`0 0 ${burn.w} ${burn.h}`" class="burn-svg" preserveAspectRatio="none">
            <path :d="burn.area" fill="url(#burnFade)" />
            <line :x1="burn.ideal.split(' ')[0].split(',')[0]" :y1="burn.ideal.split(' ')[0].split(',')[1]"
              :x2="burn.ideal.split(' ')[1].split(',')[0]" :y2="burn.ideal.split(' ')[1].split(',')[1]"
              stroke="#cbd5e1" stroke-width="2" stroke-dasharray="5 4" />
            <polyline :points="burn.actual" fill="none" stroke="#6366f1" stroke-width="2.5" stroke-linejoin="round" />
            <defs>
              <linearGradient id="burnFade" x1="0" y1="0" x2="0" y2="1">
                <stop offset="0%" stop-color="rgba(99,102,241,.22)" />
                <stop offset="100%" stop-color="rgba(99,102,241,0)" />
              </linearGradient>
            </defs>
          </svg>
          <div class="burn-legend">
            <span><i class="lg-actual"></i>实际剩余 {{ burn.remaining }}</span>
            <span><i class="lg-ideal"></i>理想剩余</span>
            <span class="muted">总量 {{ burn.total }} · 已完成 {{ burn.done }}</span>
          </div>
          <p class="burn-note">{{ burn.note }}</p>
        </div>
        <el-empty v-else description="还没有快照记录（每日凌晨自动采集）" :image-size="60" />

        <h4 class="sec-title">本批交付清单（{{ (cockpit.requirements || []).length }}）</h4>
        <div v-if="(cockpit.requirements || []).length" class="req-list">
          <div v-for="r in cockpit.requirements" :key="r.requirement_id" class="req-row">
            <span class="pill" :class="'pill-' + reqStatusType(r.status)">{{ reqStatusLabel(r.status) }}</span>
            <span class="req-code">{{ r.req_code }}</span>
            <span class="req-title">{{ r.title }}</span>
            <span class="avatar sm" :style="{ background: avatarOf(r.owner_name).bg }" :title="r.owner_name || '未指派'">{{ avatarOf(r.owner_name).initials }}</span>
            <span class="req-task">任务 {{ r.task_done || 0 }}/{{ r.task_count || 0 }}</span>
            <span v-if="Number(r.bug_open) > 0" class="bug-open">缺陷 {{ r.bug_open }}</span>
          </div>
        </div>
        <el-empty v-else description="本迭代还没有绑定需求" :image-size="60" />
      </div>
      <template #footer>
        <div class="drawer-foot">
          <el-button v-if="cockpit.iteration?.status === 'ACTIVE'" type="primary" @click="openClose(cockpit.iteration)">结束迭代</el-button>
          <el-button v-if="cockpit.iteration?.status === 'PLANNING'" type="success" @click="flow(cockpit.iteration, 'ACTIVE')">启动迭代</el-button>
        </div>
      </template>
    </el-drawer>

    <el-dialog v-model="dialog" :title="form.iterationId ? '编辑迭代' : '新建迭代'" width="560px">
      <el-form :model="form" label-width="100px">
        <el-form-item label="所属项目" required>
          <el-select v-model="form.projectId" filterable style="width: 100%">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="迭代名称" required><el-input v-model="form.iterName" placeholder="如：Sprint 12" /></el-form-item>
        <el-form-item label="迭代目标">
          <el-input v-model="form.goal" type="textarea" :rows="2" placeholder="本批要交付什么，写清楚团队才有共同承诺" />
        </el-form-item>
        <el-form-item label="起止日期">
          <el-date-picker v-model="form.range" type="daterange" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" @click="submit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 结束迭代：先给复盘小结，再确认收口 -->
    <el-dialog v-model="closeDialog" title="结束迭代" width="520px">
      <div class="close-summary">
        <div class="cs-line"><span>交付需求</span><b class="ok">{{ closeInfo.done }} / {{ closeInfo.total }}</b></div>
        <div class="cs-line"><span>完成任务</span><b>{{ closeInfo.taskDone }} / {{ closeInfo.taskTotal }}</b></div>
        <div class="cs-line"><span>遗留未关闭缺陷</span><b :class="{ danger: Number(closeInfo.bugOpen) > 0 }">{{ closeInfo.bugOpen }}</b></div>
      </div>
      <div v-if="closeInfo.leftover.length" class="cs-leftover">
        <p class="cs-tip">以下需求未完成，结束后会留在项目里，需要转入下一迭代：</p>
        <div v-for="r in closeInfo.leftover" :key="r.requirement_id" class="cs-item">
          <span class="pill" :class="'pill-' + reqStatusType(r.status)">{{ reqStatusLabel(r.status) }}</span>
          <span class="req-code">{{ r.req_code }}</span>
          <span class="req-title">{{ r.title }}</span>
        </div>
      </div>
      <el-alert v-else type="success" :closable="false" title="本批需求全部交付完成" />
      <template #footer>
        <el-button @click="closeDialog = false">再想想</el-button>
        <el-button type="primary" :loading="closing" @click="confirmClose">确认结束迭代</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Plus, Edit, Delete, CircleCheck, VideoPlay, DataBoard, Warning } from '@element-plus/icons-vue'
import {
  rdmIterationsApi, rdmIterationAddApi, rdmIterationUpdateApi, rdmIterationDeleteApi,
  rdmIterationCockpitApi, pmsProjectListApi
} from '@/api/rdm'
import { avatarOf } from '@/utils/avatar'

const rows = ref([])
const projects = ref([])
const loading = ref(false)
const dialog = ref(false)
const query = reactive({ projectId: null, keyword: '', status: '' })
const form = reactive({ iterationId: null, projectId: null, iterName: '', goal: '', range: [] })

const STATUS_COLOR = { PLANNING: '#f59e0b', ACTIVE: '#6366f1', DONE: '#10b981' }
const statusLabel = (v) => ({ PLANNING: '计划中', ACTIVE: '进行中', DONE: '已结束' }[v] || v || '—')
const statusType = (v) => ({ PLANNING: 'warning', ACTIVE: 'primary', DONE: 'success' }[v] || 'info')
const reqStatusLabel = (v) => ({ DRAFT: '草稿', REVIEWING: '评审中', APPROVED: '已批准', DEV: '开发中', TESTING: '测试中', ACCEPTING: '待验收', DONE: '已完成', REJECTED: '已拒绝', CLOSED: '已关闭' }[v] || v || '—')
const reqStatusType = (v) => ({ DRAFT: 'info', REVIEWING: 'warning', APPROVED: 'primary', DEV: 'primary', TESTING: 'warning', ACCEPTING: 'warning', DONE: 'success', REJECTED: 'danger', CLOSED: 'info' }[v] || 'info')
const pct = (v) => `${Math.min(100, Math.max(0, Number(v) || 0))}%`
const num = (v) => Number(v || 0)

async function loadList() {
  loading.value = true
  try { rows.value = await rdmIterationsApi(query.projectId ? { projectId: query.projectId } : {}) || [] }
  finally { loading.value = false }
}
function onQueryChange() { loadList() }

const viewRows = computed(() => rows.value.filter(r =>
  (!query.status || r.status === query.status) &&
  (!query.keyword || String(r.iter_name || '').toLowerCase().includes(query.keyword.toLowerCase()))))
const countBy = (status) => rows.value.filter(r => r.status === status).length
/** 当前迭代：进行中、结束日最近的那个 */
const current = computed(() => rows.value.filter(r => r.status === 'ACTIVE')
  .slice().sort((a, b) => String(a.end_date || '').localeCompare(String(b.end_date || '')))[0] || null)

const gap = (it) => Math.round((num(it.time_progress) - num(it.progress)) * 100) / 100
function daysText(it) {
  if (!it) return ''
  if (it.status === 'DONE') return '已结束'
  const left = Number(it.days_left)
  if (Number.isNaN(left) || it.days_left === null || it.days_left === undefined) return `${it.days_total || '—'} 天`
  if (left < 0) return `已逾期 ${-left} 天`
  if (left === 0) return '今天结束'
  return `还剩 ${left} 天`
}
/** 健康度：把「时间过了多少」和「需求完成多少」放在一起比 */
function healthOf(it) {
  if (!it) return { level: 'ok', label: '正常' }
  if (it.status === 'DONE') return { level: 'ok', label: '已收口' }
  if (Number(it.overdue) === 1 || Number(it.days_left) < 0) return { level: 'risk', label: '已逾期' }
  if (gap(it) >= 20) return { level: 'risk', label: '进度严重落后' }
  if (gap(it) >= 8) return { level: 'warn', label: '进度落后' }
  if (num(it.bug_open) > 0 && Number(it.days_left) <= 3) return { level: 'warn', label: '收尾有缺陷' }
  return { level: 'ok', label: '节奏正常' }
}
/** 下一步该干什么：把健康度翻译成可执行动作 */
function adviceOf(it) {
  const tips = []
  if (!it) return tips
  if (it.status === 'PLANNING') tips.push('还没启动：确认需求已绑齐再点「启动迭代」')
  if (Number(it.overdue) === 1 || Number(it.days_left) < 0) tips.push('已过结束日期，建议立即结束迭代或延期并重设目标')
  else if (Number(it.days_left) <= 3 && it.status === 'ACTIVE') tips.push('临近收口：优先清未关闭缺陷，再结束迭代')
  if (gap(it) >= 20) tips.push(`需求完成度落后时间进度 ${Math.round(gap(it))}%，考虑缩减范围或补人力`)
  if (!num(it.req_count)) tips.push('本迭代还没绑需求，去需求管理把本批需求挂进来')
  if (num(it.bug_open) > 0) tips.push(`${num(it.bug_open)} 个缺陷未关闭，收口前处理掉`)
  if (!tips.length) tips.push('按当前节奏推进即可，到期前结束迭代并复盘')
  return tips
}

/* ==================== 驾驶舱抽屉 ==================== */
const cockpitDrawer = ref(false)
const cockpitLoading = ref(false)
const cockpit = ref({ iteration: null, requirements: [], snapshots: [] })
async function openCockpit(row) {
  cockpit.value = { iteration: row, requirements: [], snapshots: [] }
  cockpitDrawer.value = true
  cockpitLoading.value = true
  try {
    const res = await rdmIterationCockpitApi(row.iteration_id) || {}
    cockpit.value = { iteration: res.iteration || row, requirements: res.requirements || [], snapshots: res.snapshots || [] }
  } finally { cockpitLoading.value = false }
}

/** 燃尽轨迹：实际剩余 vs 理想线（纯 SVG，不引图表库） */
const burn = computed(() => {
  const snaps = cockpit.value.snapshots || []
  const it = cockpit.value.iteration || {}
  if (!snaps.length) return null
  const w = 480, h = 170, pl = 34, pr = 14, pt = 14, pb = 26
  const day = (d) => new Date(String(d).slice(0, 10)).getTime()
  const d0 = day(it.start_date || snaps[0].snapshot_date)
  const d1 = day(it.end_date || snaps[snaps.length - 1].snapshot_date)
  const span = Math.max(1, (d1 - d0) / 86400000)
  const total = Math.max(1, ...snaps.map(s => num(s.total_items)))
  const px = (d) => pl + (w - pl - pr) * Math.min(1, Math.max(0, (day(d) - d0) / 86400000 / span))
  const py = (v) => pt + (h - pt - pb) * (1 - v / total)
  const pts = snaps.map(s => `${px(s.snapshot_date).toFixed(1)},${py(num(s.remaining_items)).toFixed(1)}`)
  const actual = pts.join(' ')
  const area = `M ${px(snaps[0].snapshot_date).toFixed(1)},${py(0).toFixed(1)} L ${pts.join(' L ')} L ${px(snaps[snaps.length - 1].snapshot_date).toFixed(1)},${py(0).toFixed(1)} Z`
  const ideal = `${px(it.start_date || snaps[0].snapshot_date).toFixed(1)},${py(total).toFixed(1)} ${px(it.end_date || snaps[snaps.length - 1].snapshot_date).toFixed(1)},${py(0).toFixed(1)}`
  const remaining = num(snaps[snaps.length - 1].remaining_items)
  const done = num(snaps[snaps.length - 1].done_items)
  const idealLeft = Math.max(0, Math.round(total * (1 - Math.min(1, (Date.now() - d0) / 86400000 / span))))
  const note = remaining > idealLeft + Math.max(1, total * 0.1)
    ? `实际剩余 ${remaining} 高于理想剩余 ${idealLeft}，按当前速度有延期风险`
    : (remaining <= idealLeft ? `实际剩余 ${remaining} 优于理想线，节奏健康` : `实际剩余 ${remaining}，基本贴合理想线`)
  return { w, h, actual, area, ideal, total, done, remaining, note }
})

/* ==================== 新建 / 编辑 ==================== */
function openCreate() {
  Object.assign(form, { iterationId: null, projectId: query.projectId, iterName: '', goal: '', range: [] })
  dialog.value = true
}
function openEdit(row) {
  Object.assign(form, {
    iterationId: row.iteration_id, projectId: row.project_id, iterName: row.iter_name, goal: row.goal || '',
    range: row.start_date && row.end_date ? [row.start_date, row.end_date] : []
  })
  dialog.value = true
}
async function submit() {
  if (!form.projectId) return ElMessage.warning('请选择所属项目')
  if (!form.iterName || !form.iterName.trim()) return ElMessage.warning('请填写迭代名称')
  if (form.range?.length === 2 && form.range[0] > form.range[1]) return ElMessage.warning('开始日期不能晚于结束日期')
  const payload = { projectId: form.projectId, iterName: form.iterName, goal: form.goal, startDate: form.range?.[0], endDate: form.range?.[1] }
  if (form.iterationId) await rdmIterationUpdateApi(form.iterationId, payload)
  else await rdmIterationAddApi(payload)
  ElMessage.success('已保存')
  dialog.value = false
  loadList()
}
async function flow(row, status) {
  await rdmIterationUpdateApi(row.iteration_id, { status })
  ElMessage.success(status === 'ACTIVE' ? '迭代已启动' : '迭代已结束')
  loadList()
}

/* ==================== 结束迭代（带复盘小结） ==================== */
const closeDialog = ref(false)
const closing = ref(false)
const closeRow = ref(null)
const closeInfo = reactive({ total: 0, done: 0, taskTotal: 0, taskDone: 0, bugOpen: 0, leftover: [] })
async function openClose(row) {
  closeRow.value = row
  Object.assign(closeInfo, { total: 0, done: 0, taskTotal: 0, taskDone: 0, bugOpen: 0, leftover: [] })
  closeDialog.value = true
  const res = await rdmIterationCockpitApi(row.iteration_id).catch(() => ({})) || {}
  const reqs = res.requirements || []
  closeInfo.total = reqs.length
  closeInfo.done = reqs.filter(r => r.status === 'DONE').length
  closeInfo.taskTotal = reqs.reduce((s, r) => s + num(r.task_count), 0)
  closeInfo.taskDone = reqs.reduce((s, r) => s + num(r.task_done), 0)
  closeInfo.bugOpen = num(res.iteration?.bug_open ?? row.bug_open)
  closeInfo.leftover = reqs.filter(r => r.status !== 'DONE')
}
async function confirmClose() {
  if (!closeRow.value) return
  closing.value = true
  try {
    await rdmIterationUpdateApi(closeRow.value.iteration_id, { status: 'DONE' })
    ElMessage.success(`迭代已结束：交付 ${closeInfo.done}/${closeInfo.total}，遗留 ${closeInfo.leftover.length} 项`)
    closeDialog.value = false
    if (cockpitDrawer.value) cockpitDrawer.value = false
    loadList()
  } finally { closing.value = false }
}

async function removeRow(row) {
  await ElMessageBox.confirm(`确认删除迭代 ${row.iter_name}？关联需求会解除绑定`, '删除', { type: 'warning' })
  await rdmIterationDeleteApi(row.iteration_id)
  ElMessage.success('已删除')
  loadList()
}

onMounted(async () => {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  loadList()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.rdm-toolbar { display: flex; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; align-items: center; }
.card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 8px 12px 12px; }
.card-head { display: flex; align-items: baseline; justify-content: space-between; flex-wrap: wrap; }
.card-title { margin: 6px 0; font-size: 15px; font-weight: 600; color: #303133; }
.head-total { font-size: 12px; color: #909399; }
.muted { color: #909399; }
.danger { color: #f43f5e; }
.ok { color: #10b981; }

/* ===== 当前迭代驾驶舱 ===== */
.cockpit {
  position: relative;
  overflow: hidden;
  margin-bottom: 12px;
  padding: 16px 18px 14px;
  background: #fff;
  border: 1px solid #eef1f6;
  border-radius: 14px;
  box-shadow: 0 1px 2px rgba(16, 42, 83, .05);
}
.ck-top { position: relative; display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.ck-title { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.ck-title b { font-size: 16px; color: #1f2b43; }
.ck-dot { width: 8px; height: 8px; border-radius: 50%; flex: 0 0 8px; }
.ck-project { font-size: 12px; color: #909399; }
.ck-ops { display: flex; gap: 8px; }
.ck-goal { position: relative; margin: 8px 0 12px; font-size: 13px; color: #606266; line-height: 1.5; }
.ck-goal.sm { font-size: 12px; margin: 4px 0 12px; }
.ck-body { position: relative; display: flex; align-items: center; gap: 28px; flex-wrap: wrap; }
.ck-time { flex: 1 1 260px; min-width: 240px; }
.ck-countdown { display: flex; align-items: baseline; gap: 10px; }
.ck-countdown b { font-size: 20px; font-weight: 700; color: #1f2b43; }
.ck-countdown span { font-size: 12px; color: #909399; }
/* 双标记条：底层灰=时间进度，上层渐变=工作完成度 */
.time-bar { position: relative; height: 8px; margin: 8px 0 6px; border-radius: 4px; background: #eef1f6; overflow: hidden; }
.time-bar i { position: absolute; left: 0; top: 0; height: 100%; border-radius: 4px; }
.fill-time { background: rgba(148, 163, 184, .35); }
.fill-work { background: linear-gradient(90deg, #818cf8, #6366f1); }
.ck-time-note { font-size: 12px; color: #71809a; }
.ck-stats { display: flex; gap: 22px; margin-left: auto; }
.ck-stat { text-align: center; }
.ck-stat b { display: block; font-size: 20px; color: #1f2b43; font-variant-numeric: tabular-nums; }
.ck-stat b em { font-style: normal; font-size: 13px; color: #c0c4cc; }
.ck-stat span { font-size: 12px; color: #909399; }
.ck-advice { position: relative; display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-top: 12px; padding-top: 10px; border-top: 1px solid #f1f4f8; }
.advice { display: inline-flex; align-items: center; gap: 5px; padding: 1px 9px; border-radius: 9px; font-size: 12px; font-weight: 600; }
.a-ok { background: rgba(16, 185, 129, .12); color: #047857; }
.a-warn { background: rgba(245, 158, 11, .12); color: #b45309; }
.a-risk { background: rgba(244, 63, 94, .12); color: #be123c; }
.advice-text { font-size: 12px; color: #606266; }
.advice-text + .advice-text::before { content: '·'; margin-right: 8px; color: #c0c4cc; }

/* ===== 迭代卡片墙 ===== */
.iter-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: 12px; }
.iter-card {
  position: relative; overflow: hidden;
  padding: 12px 14px;
  background: #fff;
  border: 1px solid #eef1f6;
  border-radius: 12px;
  box-shadow: 0 1px 2px rgba(16, 42, 83, .05);
  transition: box-shadow .18s ease, border-color .18s ease;
}
.iter-card:hover { border-color: #d8e2f5; box-shadow: 0 6px 16px rgba(33, 56, 93, .10); }
.it-top { display: flex; align-items: center; gap: 7px; }
.it-name { font-size: 14px; font-weight: 600; color: #1f2b43; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.it-meta { display: flex; justify-content: space-between; gap: 8px; margin-top: 4px; font-size: 12px; color: #909399; }
.it-goal { margin: 8px 0 10px; font-size: 13px; color: #606266; line-height: 1.5; min-height: 36px; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.it-bar { height: 5px; border-radius: 3px; background: #eef1f6; overflow: hidden; }
.it-bar i { display: block; height: 100%; border-radius: 3px; background: linear-gradient(90deg, #818cf8, #6366f1); transition: width .5s cubic-bezier(.22, .68, .36, 1); }
.it-bar-note { display: flex; justify-content: space-between; margin-top: 5px; font-size: 12px; color: #606266; }
.it-stats { display: flex; gap: 20px; margin: 10px 0 4px; }
.it-stats div { text-align: center; }
.it-stats b { display: block; font-size: 16px; color: #1f2b43; font-variant-numeric: tabular-nums; }
.it-stats b em { font-style: normal; font-size: 12px; color: #c0c4cc; }
.it-stats span { font-size: 12px; color: #909399; }
.it-ops { display: flex; justify-content: flex-end; gap: 2px; border-top: 1px solid #f1f4f8; padding-top: 4px; }

/* ===== 抽屉内容 ===== */
.ck-head { display: flex; align-items: center; gap: 8px; }
.ck-head b { font-size: 14px; color: #303133; }
.ck-meta { font-size: 12px; color: #909399; }
.sec-title { margin: 14px 0 8px; font-size: 13px; font-weight: 600; color: #303133; }
.burn { border: 1px solid #eef1f6; border-radius: 10px; padding: 10px 12px; }
.burn-svg { width: 100%; height: 170px; display: block; }
.burn-legend { display: flex; gap: 14px; align-items: center; margin-top: 6px; font-size: 12px; color: #606266; }
.burn-legend i { display: inline-block; width: 14px; height: 3px; border-radius: 2px; margin-right: 5px; vertical-align: middle; }
.lg-actual { background: #6366f1; }
.lg-ideal { background: #cbd5e1; }
.burn-note { margin: 6px 0 0; font-size: 12px; color: #606266; }
.req-list { display: flex; flex-direction: column; gap: 6px; }
.req-row { display: flex; align-items: center; gap: 8px; padding: 7px 10px; border: 1px solid #eef1f6; border-radius: 8px; font-size: 12px; }
.req-code { color: #94a3b8; font-variant-numeric: tabular-nums; }
.req-title { flex: 1; color: #1f2b43; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.req-task { color: #71809a; }
.bug-open { color: #f43f5e; }
.avatar.sm { width: 18px; height: 18px; border-radius: 50%; display: inline-grid; place-items: center; font-size: 9px; font-weight: 600; color: #fff; }
.drawer-foot { display: flex; justify-content: flex-end; }

/* ===== 状态胶囊 ===== */
.pill { padding: 1px 8px; border-radius: 9px; font-size: 11px; line-height: 18px; white-space: nowrap; }
.pill-info { background: #f1f5f9; color: #64748b; }
.pill-primary { background: rgba(99, 102, 241, .12); color: #4f46e5; }
.pill-success { background: rgba(16, 185, 129, .12); color: #047857; }
.pill-warning { background: rgba(245, 158, 11, .12); color: #b45309; }
.pill-danger { background: rgba(244, 63, 94, .12); color: #be123c; }

/* ===== 结束迭代复盘 ===== */
.close-summary { display: flex; gap: 24px; flex-wrap: wrap; padding: 10px 12px; background: #f8fafc; border-radius: 10px; }
.cs-line { display: flex; flex-direction: column; gap: 2px; font-size: 12px; color: #909399; }
.cs-line b { font-size: 17px; color: #303133; }
.cs-leftover { margin-top: 12px; }
.cs-tip { margin: 0 0 6px; font-size: 12px; color: #606266; }
.cs-item { display: flex; align-items: center; gap: 8px; padding: 5px 8px; border: 1px solid #eef1f6; border-radius: 8px; font-size: 12px; margin-bottom: 6px; }

@media (prefers-reduced-motion: reduce) {
  .iter-card, .it-bar i { transition: none !important; }
}
</style>
