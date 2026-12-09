<template>
  <div class="audit-page">
    <header class="page-header">
      <div>
        <p class="page-kicker">平台安全中心</p>
        <h1>审计日志</h1>
        <p>追踪登录与关键操作记录，定位异常行为和操作来源。</p>
      </div>
      <el-button type="primary" :icon="Download" :loading="exporting" @click="exportLogs">导出当前结果</el-button>
    </header>

    <section class="metric-grid">
      <article class="metric-item">
        <span class="metric-icon blue"><el-icon><Document /></el-icon></span>
        <div><small>匹配记录</small><b>{{ number(overview.total) }}</b><p>当前筛选范围</p></div>
      </article>
      <article class="metric-item">
        <span class="metric-icon mint"><el-icon><CircleCheckFilled /></el-icon></span>
        <div><small>成功率</small><b>{{ Number(overview.successRate || 0).toFixed(1) }}%</b><p>{{ number(overview.successCount) }} 次成功</p></div>
      </article>
      <article class="metric-item">
        <span class="metric-icon amber"><el-icon><Calendar /></el-icon></span>
        <div><small>今日事件</small><b>{{ number(overview.todayCount) }}</b><p>实时累计</p></div>
      </article>
      <article class="metric-item">
        <span class="metric-icon rose"><el-icon><WarningFilled /></el-icon></span>
        <div><small>失败事件</small><b>{{ number(overview.failureCount) }}</b><p>{{ number(overview.userCount) }} 位相关用户</p></div>
      </article>
    </section>

    <section class="filter-panel">
      <div class="primary-filter">
        <el-input v-model="query.keyword" :prefix-icon="Search" clearable
          placeholder="搜索用户、操作内容、请求地址或 IP" @keyup.enter="search" />
        <el-button type="primary" :icon="Search" @click="search">查询</el-button>
        <el-button :icon="RefreshLeft" :disabled="!activeFilterCount" @click="reset">重置</el-button>
      </div>
      <div class="filter-row">
        <el-select v-model="query.auditType" placeholder="全部类型" clearable @change="search">
          <el-option label="登录日志" value="LOGIN" />
          <el-option label="操作日志" value="OPERATION" />
        </el-select>
        <el-select v-model="query.status" placeholder="全部结果" clearable @change="search">
          <el-option label="成功" :value="1" />
          <el-option label="失败" :value="0" />
        </el-select>
        <el-select v-model="query.model" placeholder="全部模块" clearable filterable @change="search">
          <el-option v-for="item in modelOptions" :key="item" :label="moduleName(item)" :value="item" />
        </el-select>
        <el-input v-model="query.userId" placeholder="用户 ID" clearable @keyup.enter="search" />
        <el-date-picker v-model="query.dateRange" type="datetimerange" range-separator="至"
          start-placeholder="开始时间" end-placeholder="结束时间" value-format="YYYY-MM-DD HH:mm:ss"
          :default-time="defaultTimes" @change="search" />
      </div>
    </section>

    <section class="table-panel">
      <header class="table-head">
        <div><h2>事件记录</h2><span v-if="activeFilterCount">已应用 {{ activeFilterCount }} 项筛选</span></div>
        <el-tooltip content="刷新记录" placement="top">
          <el-button :icon="Refresh" circle :loading="loading" @click="loadAll" />
        </el-tooltip>
      </header>

      <el-table v-loading="loading" :data="rows" row-key="auditId" class="audit-table" @row-click="openDetail">
        <el-table-column label="发生时间" width="168">
          <template #default="{ row }">
            <div class="time-cell"><b>{{ formatDate(row.createTime) }}</b><small>{{ formatClock(row.createTime) }}</small></div>
          </template>
        </el-table-column>
        <el-table-column label="操作用户" min-width="170">
          <template #default="{ row }">
            <div class="user-cell">
              <span>{{ userInitial(row) }}</span>
              <div><b>{{ displayUser(row) }}</b><small>{{ row.deptName || (row.userId ? `ID ${row.userId}` : '未识别用户') }}</small></div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="事件" min-width="230">
          <template #default="{ row }">
            <div class="event-cell"><b>{{ row.title || '-' }}</b><small>{{ row.url || '无请求地址' }}</small></div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="108">
          <template #default="{ row }"><span class="type-badge" :class="row.auditType?.toLowerCase()">{{ typeName(row.auditType) }}</span></template>
        </el-table-column>
        <el-table-column label="模块" width="130">
          <template #default="{ row }"><span class="module-text">{{ moduleName(row.model) }}</span></template>
        </el-table-column>
        <el-table-column label="访问来源" min-width="165">
          <template #default="{ row }"><div class="source-cell"><b>{{ row.ip || '-' }}</b><small>{{ row.deviceType || '未知设备' }}</small></div></template>
        </el-table-column>
        <el-table-column label="结果" width="92" align="center">
          <template #default="{ row }"><span class="result-dot" :class="Number(row.status) === 1 ? 'success' : 'failed'"><i></i>{{ Number(row.status) === 1 ? '成功' : '失败' }}</span></template>
        </el-table-column>
        <el-table-column width="56" align="center">
          <template #default="{ row }">
            <el-tooltip content="查看详情" placement="top"><el-button :icon="View" link @click.stop="openDetail(row)" /></el-tooltip>
          </template>
        </el-table-column>
        <template #empty><el-empty description="没有匹配的审计记录" :image-size="72" /></template>
      </el-table>

      <footer class="table-footer">
        <span>共 {{ page.total }} 条记录</span>
        <el-pagination background layout="sizes, prev, pager, next" :total="page.total"
          :current-page="page.current" :page-size="page.size" :page-sizes="[10, 20, 50, 100]"
          @current-change="onPageChange" @size-change="onSizeChange" />
      </footer>
    </section>

    <el-drawer v-model="detailVisible" size="min(540px, 92vw)" :with-header="false" destroy-on-close>
      <div class="detail-drawer" v-loading="detailLoading">
        <header class="detail-head">
          <div>
            <span class="type-badge" :class="detail.auditType?.toLowerCase()">{{ typeName(detail.auditType) }}</span>
            <h2>{{ detail.title || '审计详情' }}</h2>
            <p>日志编号 #{{ detail.auditId || '-' }}</p>
          </div>
          <el-button :icon="Close" circle @click="detailVisible = false" />
        </header>

        <div class="detail-result" :class="Number(detail.status) === 1 ? 'success' : 'failed'">
          <el-icon><CircleCheckFilled v-if="Number(detail.status) === 1" /><WarningFilled v-else /></el-icon>
          <div><b>{{ Number(detail.status) === 1 ? '操作执行成功' : '操作执行失败' }}</b><span>{{ formatTime(detail.createTime) }}</span></div>
        </div>

        <section class="detail-section">
          <h3>身份信息</h3>
          <dl class="detail-grid">
            <div><dt>操作用户</dt><dd>{{ displayUser(detail) }}</dd></div>
            <div><dt>用户 ID</dt><dd>{{ detail.userId || '-' }}</dd></div>
            <div><dt>所属部门</dt><dd>{{ detail.deptName || '-' }}</dd></div>
            <div><dt>日志类型</dt><dd>{{ typeName(detail.auditType) }}</dd></div>
          </dl>
        </section>

        <section class="detail-section">
          <h3>请求环境</h3>
          <dl class="detail-list">
            <div><dt>业务模块</dt><dd>{{ moduleName(detail.model) }}</dd></div>
            <div><dt>请求地址</dt><dd class="breakable">{{ detail.url || '-' }}</dd></div>
            <div><dt>IP 地址</dt><dd>{{ detail.ip || '-' }}</dd></div>
            <div><dt>浏览器</dt><dd>{{ detail.browser || '-' }}</dd></div>
            <div><dt>设备类型</dt><dd>{{ detail.deviceType || '-' }}</dd></div>
          </dl>
        </section>

        <section v-if="detail.extra" class="detail-section extra-section">
          <div class="section-heading"><h3>扩展信息</h3><el-button :icon="CopyDocument" link @click="copyExtra">复制</el-button></div>
          <pre>{{ formattedExtra }}</pre>
        </section>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Calendar, CircleCheckFilled, Close, CopyDocument, Document, Download, Refresh, RefreshLeft, Search, View, WarningFilled } from '@element-plus/icons-vue'
import { auditDetailApi, auditExportApi, auditOptionsApi, auditOverviewApi, auditPageApi } from '@/api/system'

const loading = ref(false)
const exporting = ref(false)
const detailLoading = ref(false)
const detailVisible = ref(false)
const rows = ref([])
const modelOptions = ref([])
const detail = reactive({})
const page = reactive({ current: 1, size: 20, total: 0 })
const overview = reactive({ total: 0, successCount: 0, failureCount: 0, todayCount: 0, userCount: 0, successRate: 0 })
const query = reactive({ keyword: '', auditType: '', status: null, model: '', userId: '', dateRange: [] })
const defaultTimes = [new Date(2000, 0, 1, 0, 0, 0), new Date(2000, 0, 1, 23, 59, 59)]

const activeFilterCount = computed(() => [query.keyword, query.auditType, query.status !== null ? query.status : '', query.model, query.userId, query.dateRange?.length ? 'date' : ''].filter(value => value !== '' && value !== null && value !== undefined).length)
const formattedExtra = computed(() => {
  if (!detail.extra) return ''
  try { return JSON.stringify(typeof detail.extra === 'string' ? JSON.parse(detail.extra) : detail.extra, null, 2) }
  catch (_) { return String(detail.extra) }
})

function params(includePage = false) {
  const result = {
    keyword: query.keyword || undefined,
    auditType: query.auditType || undefined,
    status: query.status === null || query.status === '' ? undefined : query.status,
    model: query.model || undefined,
    userId: query.userId ? Number(query.userId) : undefined,
    startTime: query.dateRange?.[0] || undefined,
    endTime: query.dateRange?.[1] || undefined
  }
  if (includePage) Object.assign(result, { current: page.current, size: page.size })
  return result
}

async function loadAll() {
  if (query.userId && (!Number.isInteger(Number(query.userId)) || Number(query.userId) <= 0)) {
    ElMessage.warning('用户 ID 必须为正整数'); return
  }
  loading.value = true
  try {
    const [pageResult, overviewResult] = await Promise.all([auditPageApi(params(true)), auditOverviewApi(params())])
    rows.value = pageResult?.records || []
    page.total = Number(pageResult?.total || 0)
    Object.assign(overview, overviewResult || {})
  } catch (error) {
    rows.value = []; page.total = 0
    ElMessage.error(error?.message || '审计日志加载失败')
  } finally { loading.value = false }
}

function search() { page.current = 1; loadAll() }
function reset() { Object.assign(query, { keyword: '', auditType: '', status: null, model: '', userId: '', dateRange: [] }); search() }
function onPageChange(current) { page.current = current; loadAll() }
function onSizeChange(size) { page.size = size; page.current = 1; loadAll() }

async function openDetail(row) {
  detailVisible.value = true; detailLoading.value = true; Object.keys(detail).forEach(key => delete detail[key])
  try { Object.assign(detail, await auditDetailApi(row.auditId)) }
  catch (error) { ElMessage.error(error?.message || '审计详情加载失败'); detailVisible.value = false }
  finally { detailLoading.value = false }
}

async function exportLogs() {
  exporting.value = true
  try {
    const response = await auditExportApi(params())
    const disposition = response.headers?.['content-disposition'] || ''
    const matched = disposition.match(/filename\*=UTF-8''([^;]+)/i)
    const fileName = matched ? decodeURIComponent(matched[1]) : `审计日志-${Date.now()}.csv`
    const url = URL.createObjectURL(response.data)
    const link = document.createElement('a'); link.href = url; link.download = fileName; link.click(); URL.revokeObjectURL(url)
    ElMessage.success('审计日志已导出')
  } catch (error) { ElMessage.error(error?.message || '审计日志导出失败') }
  finally { exporting.value = false }
}

async function copyExtra() {
  try { await navigator.clipboard.writeText(formattedExtra.value); ElMessage.success('扩展信息已复制') }
  catch (_) { ElMessage.warning('复制失败，请手动选择内容') }
}

function number(value) { return Number(value || 0).toLocaleString('zh-CN') }
function displayUser(row) { return row?.userRealname || row?.userName || '未知用户' }
function userInitial(row) { return displayUser(row).slice(0, 1).toUpperCase() }
function typeName(value) { return value === 'LOGIN' ? '登录' : value === 'OPERATION' ? '操作' : '未知' }
function moduleName(value) {
  const names = {
    login: '登录认证', system: '系统管理', user: '用户管理', role: '角色权限',
    permission: '权限管理', 'permission-test': '权限测试', registration: '注册审批',
    employee: '员工信息', menu: '菜单管理', dept: '部门管理', dict: '数据字典',
    setting: '系统设置', audit: '审计日志', ai: 'AI 助手'
  }
  return names[value] || value || '-'
}
function parseDate(value) { const date = value ? new Date(value) : null; return date && !Number.isNaN(date.getTime()) ? date : null }
function pad(value) { return String(value).padStart(2, '0') }
function formatDate(value) { const date = parseDate(value); return date ? `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}` : '-' }
function formatClock(value) { const date = parseDate(value); return date ? `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}` : '' }
function formatTime(value) { const date = formatDate(value); const clock = formatClock(value); return clock ? `${date} ${clock}` : date }

onMounted(async () => {
  try { modelOptions.value = (await auditOptionsApi())?.models || [] } catch (_) { modelOptions.value = [] }
  await loadAll()
})
</script>

<style scoped>
.audit-page { max-width: 1500px; margin: 0 auto; color: var(--oa-text); }
.page-header { min-height: 112px; display: flex; align-items: center; justify-content: space-between; gap: 24px; padding: 8px 4px 20px; }.page-kicker { margin: 0 0 7px; color: var(--oa-primary); font-size: 11px; font-weight: 700; letter-spacing: 0; }.page-header h1 { margin: 0; font-size: 24px; line-height: 1.3; }.page-header p:last-child { margin: 7px 0 0; color: var(--oa-muted); font-size: 13px; }
.metric-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); border: 1px solid var(--oa-border); border-radius: 8px; background: var(--oa-surface); }.metric-item { min-width: 0; display: flex; align-items: center; gap: 13px; padding: 18px 20px; border-right: 1px solid var(--oa-border); }.metric-item:last-child { border-right: 0; }.metric-icon { width: 38px; height: 38px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 7px; font-size: 18px; }.metric-icon.blue { color: var(--oa-primary); background: var(--oa-primary-soft); }.metric-icon.mint { color: #15956f; background: rgba(24,167,124,.1); }.metric-icon.amber { color: #c88718; background: rgba(217,150,32,.11); }.metric-icon.rose { color: #cb425a; background: rgba(207,73,96,.1); }.metric-item div { min-width: 0; display: grid; grid-template-columns: auto 1fr; align-items: baseline; column-gap: 8px; }.metric-item small { grid-column: 1 / -1; color: var(--oa-muted); font-size: 10px; }.metric-item b { margin-top: 4px; font-size: 22px; }.metric-item p { overflow: hidden; margin: 0; color: var(--oa-muted); font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }
.filter-panel { margin-top: 16px; padding: 16px 18px; border: 1px solid var(--oa-border); border-radius: 8px; background: var(--oa-surface); }.primary-filter { display: grid; grid-template-columns: minmax(260px, 1fr) auto auto; gap: 9px; }.filter-row { display: grid; grid-template-columns: 145px 130px 160px 130px minmax(340px, 1fr); gap: 9px; margin-top: 11px; }.filter-row :deep(.el-date-editor) { width: 100%; }
.table-panel { margin-top: 16px; overflow: hidden; border: 1px solid var(--oa-border); border-radius: 8px; background: var(--oa-surface); }.table-head { min-height: 58px; display: flex; align-items: center; justify-content: space-between; padding: 10px 16px 10px 18px; border-bottom: 1px solid var(--oa-border); }.table-head > div { display: flex; align-items: baseline; gap: 10px; }.table-head h2 { margin: 0; font-size: 14px; }.table-head span { color: var(--oa-muted); font-size: 10px; }.audit-table { cursor: pointer; }.time-cell, .event-cell, .source-cell { min-width: 0; display: grid; gap: 4px; }.time-cell b, .event-cell b, .source-cell b { overflow: hidden; color: var(--oa-text); font-size: 12px; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }.time-cell small, .event-cell small, .source-cell small { overflow: hidden; color: var(--oa-muted); font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }.user-cell { min-width: 0; display: flex; align-items: center; gap: 9px; }.user-cell > span { width: 30px; height: 30px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 6px; background: var(--oa-primary-soft); color: var(--oa-primary); font-size: 11px; font-weight: 700; }.user-cell div { min-width: 0; display: grid; gap: 3px; }.user-cell b, .user-cell small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }.user-cell b { font-size: 12px; }.user-cell small { color: var(--oa-muted); font-size: 10px; }.type-badge { display: inline-flex; align-items: center; width: fit-content; min-height: 24px; padding: 0 8px; border-radius: 5px; font-size: 10px; font-weight: 600; }.type-badge.login { color: #2567bd; background: rgba(40,120,240,.1); }.type-badge.operation { color: #a96e0c; background: rgba(217,150,32,.12); }.module-text { color: #53627a; font-size: 11px; }.result-dot { display: inline-flex; align-items: center; gap: 6px; font-size: 11px; }.result-dot i { width: 7px; height: 7px; border-radius: 50%; }.result-dot.success { color: #168968; }.result-dot.success i { background: #20aa81; }.result-dot.failed { color: #c63f57; }.result-dot.failed i { background: #d84c63; }.table-footer { min-height: 62px; display: flex; align-items: center; justify-content: space-between; gap: 20px; padding: 10px 16px; border-top: 1px solid var(--oa-border); }.table-footer > span { color: var(--oa-muted); font-size: 11px; }
.detail-drawer { min-height: 100%; color: var(--oa-text); }.detail-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 18px; padding-bottom: 20px; border-bottom: 1px solid var(--oa-border); }.detail-head > div { display: grid; gap: 8px; }.detail-head h2 { margin: 0; font-size: 19px; }.detail-head p { margin: 0; color: var(--oa-muted); font-size: 10px; }.detail-result { display: flex; align-items: center; gap: 11px; margin: 20px 0 4px; padding: 13px 14px; border: 1px solid; border-radius: 7px; }.detail-result.success { color: #148b69; border-color: rgba(24,167,124,.2); background: rgba(24,167,124,.06); }.detail-result.failed { color: #c44158; border-color: rgba(207,73,96,.2); background: rgba(207,73,96,.05); }.detail-result div { display: grid; gap: 4px; }.detail-result b { font-size: 12px; }.detail-result span { color: var(--oa-muted); font-size: 10px; }.detail-section { padding: 22px 0; border-bottom: 1px solid var(--oa-border); }.detail-section h3 { margin: 0 0 14px; font-size: 12px; }.detail-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px 24px; margin: 0; }.detail-grid div, .detail-list div { min-width: 0; }.detail-grid dt, .detail-list dt { color: var(--oa-muted); font-size: 10px; }.detail-grid dd { margin: 5px 0 0; font-size: 12px; }.detail-list { display: grid; gap: 0; margin: 0; }.detail-list div { display: grid; grid-template-columns: 90px minmax(0, 1fr); gap: 14px; padding: 11px 0; border-bottom: 1px solid var(--oa-border); }.detail-list div:last-child { border-bottom: 0; }.detail-list dd { margin: 0; font-size: 11px; text-align: right; }.breakable { overflow-wrap: anywhere; }.section-heading { display: flex; align-items: center; justify-content: space-between; }.section-heading h3 { margin: 0; }.extra-section pre { max-height: 280px; overflow: auto; margin: 10px 0 0; padding: 13px; border: 1px solid var(--oa-border); border-radius: 6px; background: var(--oa-surface-muted); color: var(--oa-text); font: 11px/1.65 Consolas, monospace; white-space: pre-wrap; overflow-wrap: anywhere; }
@media (max-width: 1100px) { .metric-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }.metric-item:nth-child(2) { border-right: 0; }.metric-item:nth-child(-n+2) { border-bottom: 1px solid var(--oa-border); }.filter-row { grid-template-columns: repeat(4, minmax(0, 1fr)); }.filter-row :deep(.el-date-editor) { grid-column: 1 / -1; } }
@media (max-width: 700px) { .page-header { align-items: flex-start; }.page-header > div { min-width: 0; }.page-header p:last-child { line-height: 1.5; }.metric-item { padding: 14px; }.metric-item b { font-size: 18px; }.metric-item p { display: none; }.primary-filter { grid-template-columns: minmax(0, 1fr) auto; }.primary-filter .el-button:last-child { grid-column: 1 / -1; }.filter-row { grid-template-columns: repeat(2, minmax(0, 1fr)); }.filter-row :deep(.el-date-editor) { grid-column: 1 / -1; }.table-footer { align-items: flex-start; flex-direction: column; overflow-x: auto; }.detail-grid { grid-template-columns: 1fr; }.detail-list div { grid-template-columns: 76px minmax(0, 1fr); } }

/* 与系统管理其他页面保持一致：正文 14px，辅助信息不小于 12px。 */
.audit-page { font-size: 14px; }
.page-kicker { font-size: 12px; }
.metric-item small, .metric-item p, .table-head span, .time-cell small, .event-cell small,
.source-cell small, .user-cell small, .detail-head p, .detail-result span,
.detail-grid dt, .detail-list dt, .table-footer > span { font-size: 12px; }
.table-head h2 { font-size: 18px; }
.time-cell b, .event-cell b, .source-cell b, .user-cell b { font-size: 14px; }
.user-cell > span, .type-badge { font-size: 12px; }
.module-text, .result-dot, .detail-list dd { font-size: 13px; }
.detail-result b, .detail-section h3, .detail-grid dd { font-size: 14px; }
.extra-section pre { font-size: 12px; }
.audit-table :deep(.el-table__header), .audit-table :deep(.el-table__body) { font-size: 14px; }
</style>
