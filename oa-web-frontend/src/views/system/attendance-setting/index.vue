<template>
  <div class="attendance-admin" v-loading="loading">
    <header class="page-header">
      <div>
        <div class="title-row">
          <h1>考勤管理</h1>
          <span class="rule-status" :class="currentRule.enabled ? 'enabled' : 'disabled'">
            <i></i>{{ currentRule.enabled ? '规则生效中' : '规则已停用' }}
          </span>
        </div>
        <p>统一维护工作日与打卡判定规则，并查看规则的实际执行情况。</p>
      </div>
      <div class="header-actions">
        <el-radio-group v-model="rangeDays" size="small" @change="loadOverview(false)">
          <el-radio-button :value="7">近 7 天</el-radio-button>
          <el-radio-button :value="14">近 14 天</el-radio-button>
          <el-radio-button :value="30">近 30 天</el-radio-button>
        </el-radio-group>
        <el-tooltip content="刷新数据" placement="top">
          <el-button :icon="Refresh" circle :loading="refreshing" @click="loadOverview(false)" />
        </el-tooltip>
      </div>
    </header>

    <section class="metric-grid">
      <article v-for="metric in metrics" :key="metric.label" class="metric-item">
        <span class="metric-icon" :class="metric.tone"><el-icon><component :is="metric.icon" /></el-icon></span>
        <div><small>{{ metric.label }}</small><strong>{{ metric.value }}</strong><p>{{ metric.note }}</p></div>
      </article>
    </section>

    <section class="settings-grid">
      <article class="surface rule-editor">
        <header class="panel-header">
          <div><h2>全局考勤规则</h2><p>保存后，新产生的打卡记录立即按新规则判定</p></div>
          <el-switch v-model="form.enabled" inline-prompt active-text="启用" inactive-text="停用" :width="54" />
        </header>

        <el-form label-position="top" class="rule-form" @submit.prevent="saveRule">
          <div class="form-grid">
            <el-form-item label="规则名称" class="wide-field">
              <el-input v-model.trim="form.ruleName" maxlength="100" placeholder="例如：标准工作制" />
            </el-form-item>
            <el-form-item label="上班时间">
              <el-time-select v-model="form.workStartTime" start="05:00" step="00:05" end="14:00" placeholder="选择上班时间" />
            </el-form-item>
            <el-form-item label="下班时间">
              <el-time-select v-model="form.workEndTime" start="12:00" step="00:05" end="23:55" placeholder="选择下班时间" />
            </el-form-item>
            <el-form-item label="迟到宽限">
              <el-input-number v-model="form.lateGraceMinutes" :min="0" :max="120" :step="5" controls-position="right" />
              <span class="unit">分钟</span>
            </el-form-item>
            <el-form-item label="早退宽限">
              <el-input-number v-model="form.earlyLeaveGraceMinutes" :min="0" :max="120" :step="5" controls-position="right" />
              <span class="unit">分钟</span>
            </el-form-item>
            <el-form-item label="旷工预警阈值">
              <el-input-number v-model="form.absentThresholdDays" :min="1" :max="30" :step="1" controls-position="right" />
              <span class="unit">天</span>
            </el-form-item>
            <el-form-item label="旷工预警">
              <el-switch v-model="form.absentNotifyEnabled" inline-prompt active-text="启用" inactive-text="停用" :width="54" />
              <span class="unit">累计旷工达阈值时通知人事专员</span>
            </el-form-item>
            <el-form-item label="上班可打卡时间">
              <div class="time-range">
                <el-time-select v-model="form.checkInStartTime" start="00:00" step="00:05" end="12:00" placeholder="开始" />
                <span>至</span>
                <el-time-select v-model="form.checkInEndTime" start="05:00" step="00:05" end="14:00" placeholder="结束" />
              </div>
              <span class="unit">早于开始时间不能打卡；超过结束时间仍可打卡，是否迟到按「上班时间+迟到宽限」判定</span>
            </el-form-item>
            <el-form-item label="下班可打卡时间">
              <div class="time-range">
                <el-time-select v-model="form.checkOutStartTime" start="00:00" step="00:05" end="23:55" placeholder="开始" />
                <span>至</span>
                <el-time-select v-model="form.checkOutEndTime" start="12:00" step="00:05" end="23:55" placeholder="结束" />
              </div>
              <span class="unit">早于开始时间不能打卡；开始时间早于下班时间时，这段时间内打卡记为早退</span>
            </el-form-item>

            <div class="section-field">
              <div class="section-title">
                <b>打卡位置校验</b>
                <el-switch v-model="form.locationEnabled" inline-prompt active-text="启用" inactive-text="停用" :width="54" />
              </div>
              <div class="location-grid">
                <el-form-item label="位置名称">
                  <el-input v-model.trim="form.locationName" maxlength="100" placeholder="例如：公司总部（天心校区北院）" :disabled="!form.locationEnabled" />
                </el-form-item>
                <el-form-item label="允许半径">
                  <el-input-number v-model="form.locationRadiusMeters" :min="50" :max="100000" :step="500" controls-position="right" :disabled="!form.locationEnabled" />
                  <span class="unit">米</span>
                </el-form-item>
                <el-form-item label="中心经度">
                  <el-input v-model.trim="form.locationLongitude" placeholder="例如：112.98575" :disabled="!form.locationEnabled" />
                </el-form-item>
                <el-form-item label="中心纬度">
                  <el-input v-model.trim="form.locationLatitude" placeholder="例如：28.01056" :disabled="!form.locationEnabled" />
                </el-form-item>
              </div>
              <div class="section-note">
                <span>员工定位需落在该坐标 {{ form.locationRadiusMeters }} 米内，超出范围无法打卡；坐标用 WGS-84（与手机原生定位一致）。</span>
                <span class="unavailable-field">
                  未获取到定位时
                  <el-switch v-model="form.locationBlockWhenUnavailable" inline-prompt active-text="拒绝打卡" inactive-text="放行待核验" :width="96" :disabled="!form.locationEnabled" />
                </span>
              </div>
            </div>

            <div class="section-field">
              <div class="section-title">
                <b>人脸打卡校验</b>
                <el-switch v-model="form.faceEnabled" inline-prompt active-text="启用" inactive-text="停用" :width="54" />
              </div>
              <div class="location-grid">
                <el-form-item label="识别方案">
                  <el-select v-model="form.faceProvider" :disabled="!form.faceEnabled">
                    <el-option label="浏览器端识别（无需安装）" value="BROWSER" />
                  </el-select>
                  <span class="unit">在员工浏览器本地提取特征，服务端不保存人脸照片</span>
                </el-form-item>
                <el-form-item label="相似度阈值">
                  <el-input-number v-model="form.faceThreshold" :min="0.3" :max="0.95" :step="0.01" :precision="2" controls-position="right" :disabled="!form.faceEnabled" />
                  <span class="unit">高于该值判定为本人，建议 0.55~0.70</span>
                </el-form-item>
                <el-form-item label="活体检测">
                  <el-switch v-model="form.faceLivenessEnabled" inline-prompt active-text="要求" inactive-text="不要求" :width="62" :disabled="!form.faceEnabled" />
                  <span class="unit">打卡时需眨一次眼，防止用照片代打卡</span>
                </el-form-item>
                <el-form-item label="现场图保留">
                  <el-input-number v-model="form.faceRetentionDays" :min="1" :max="365" :step="1" controls-position="right" :disabled="!form.faceEnabled" />
                  <span class="unit">天（当前版本不保存现场图，此处仅预留）</span>
                </el-form-item>
              </div>
              <div class="section-note">
                <span>员工需先在「考勤打卡」页完成人脸录入，之后上下班打卡都要刷脸比对。</span>
                <span class="unavailable-field">
                  人脸未录入
                  <el-switch v-model="form.faceRequireEnroll" inline-prompt active-text="拒绝打卡" inactive-text="照常放行" :width="104" :disabled="!form.faceEnabled" />
                </span>
              </div>
              <div class="section-note">
                <span>活体未通过或相似度不足时：</span>
                <span class="unavailable-field">
                  校验不通过
                  <el-switch v-model="form.faceBlockWhenFailed" inline-prompt active-text="拒绝打卡" inactive-text="照常放行" :width="104" :disabled="!form.faceEnabled" />
                </span>
              </div>
            </div>
          </div>

          <el-form-item label="工作日" class="weekday-field">
            <el-checkbox-group v-model="form.workDays">
              <el-checkbox-button v-for="day in weekdayOptions" :key="day.value" :value="day.value">{{ day.label }}</el-checkbox-button>
            </el-checkbox-group>
          </el-form-item>

          <div class="form-footer">
            <span v-if="dirty" class="unsaved"><i></i>有未保存的修改</span>
            <span v-else class="saved"><el-icon><CircleCheck /></el-icon>当前显示已保存配置</span>
            <div>
              <el-button :disabled="!dirty" @click="resetForm">恢复</el-button>
              <el-button type="primary" :loading="saving" :disabled="!dirty" @click="saveRule">保存并生效</el-button>
            </div>
          </div>
        </el-form>
      </article>

      <aside class="surface rule-preview">
        <header class="panel-header"><div><h2>当前判定口径</h2><p>{{ currentRule.ruleName || '标准工作制' }}</p></div></header>
        <div class="schedule-line">
          <div class="schedule-node start"><span><el-icon><Sunrise /></el-icon></span><b>{{ currentRule.workStartTime }}</b><small>标准上班</small></div>
          <i></i>
          <div class="schedule-node end"><span><el-icon><Sunset /></el-icon></span><b>{{ currentRule.workEndTime }}</b><small>标准下班</small></div>
        </div>
        <dl class="rule-facts">
          <div><dt>迟到判定</dt><dd>{{ lateThreshold }} 后打卡</dd></div>
          <div><dt>早退判定</dt><dd>{{ earlyThreshold }} 前打卡</dd></div>
          <div><dt>工作日</dt><dd>{{ currentWorkdayText }}</dd></div>
          <div><dt>影响范围</dt><dd>{{ overview.affectedUsers }} 名在岗员工</dd></div>
          <div><dt>旷工预警</dt><dd>{{ absentWarningText }}</dd></div>
          <div><dt>打卡范围</dt><dd>{{ currentRule.locationTip || '未启用位置校验' }}</dd></div>
          <div><dt>人脸校验</dt><dd>{{ currentRule.faceTip || '未启用人脸打卡' }}</dd></div>
        </dl>
        <div class="update-info">
          <el-icon><Clock /></el-icon>
          <span><b>{{ overview.updatedByName || '系统默认' }}</b> 更新于 {{ formatDateTime(currentRule.updateTime) }}</span>
        </div>
        <el-alert v-if="!currentRule.enabled" type="warning" :closable="false" show-icon title="规则停用期间，员工无法提交上下班打卡" />
      </aside>
    </section>

    <section class="data-grid">
      <article class="surface trend-panel">
        <header class="panel-header">
          <div><h2>规则执行趋势</h2><p>正常、迟到与早退人数按日统计</p></div>
          <span class="updated-at">数据更新于 {{ formatDateTime(overview.generatedAt) }}</span>
        </header>
        <v-chart class="trend-chart" :option="trendOption" autoresize />
      </article>

      <article class="surface records-panel">
        <header class="panel-header"><div><h2>最近打卡记录</h2><p>数据库中最新的员工考勤</p></div></header>
        <el-table :data="overview.recentRecords" size="small" height="310" class="records-table">
          <el-table-column label="员工" min-width="130">
            <template #default="{ row }"><div class="employee-cell"><b>{{ row.realName || row.userName }}</b><small>{{ row.departmentName || '未分配部门' }}</small></div></template>
          </el-table-column>
          <el-table-column prop="attendDate" label="日期" width="100" />
          <el-table-column label="上班" width="112">
            <template #default="{ row }"><span :class="statusClass(row.amStatusKey)">{{ clockText(row.amTime) }}<i>{{ statusText(row.amStatusKey, 'am') }}</i></span></template>
          </el-table-column>
          <el-table-column label="下班" width="112">
            <template #default="{ row }"><span :class="statusClass(row.pmStatusKey)">{{ clockText(row.pmTime) }}<i>{{ statusText(row.pmStatusKey, 'pm') }}</i></span></template>
          </el-table-column>
          <template #empty><el-empty description="暂无打卡记录" :image-size="60" /></template>
        </el-table>
      </article>
    </section>

    <section class="surface warning-panel">
      <header class="panel-header">
        <div>
          <h2>旷工预警</h2>
          <p>工作日上下班均未打卡记为旷工；统计窗口内累计达到阈值时自动通知人事专员</p>
        </div>
        <div class="warning-actions">
          <el-button size="small" :loading="scanning" @click="scanAbsent">扫描今日旷工</el-button>
          <el-button size="small" type="primary" :loading="warningChecking" @click="checkWarnings">立即检查预警</el-button>
        </div>
      </header>
      <el-table :data="overview.absentWarnings" size="small" max-height="260" class="warning-table">
        <el-table-column label="员工" min-width="150">
          <template #default="{ row }">
            <div class="employee-cell"><b>{{ row.realName || row.userName }}</b><small>{{ row.deptName || '未分配部门' }}</small></div>
          </template>
        </el-table-column>
        <el-table-column prop="absentDays" label="旷工天数" width="110" />
        <el-table-column prop="thresholdDays" label="预警阈值" width="110" />
        <el-table-column label="统计区间" width="210">
          <template #default="{ row }">{{ row.startDate }} ~ {{ row.endDate }}</template>
        </el-table-column>
        <el-table-column label="通知状态" width="120">
          <template #default="{ row }">
            <span class="notice-flag" :class="row.noticeSent ? 'sent' : 'pending'">{{ row.noticeSent ? '已下发' : '未下发' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="预警时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
        </el-table-column>
        <template #empty><el-empty description="暂无旷工预警" :image-size="60" /></template>
      </el-table>
    </section>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart, LineChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import VChart from 'vue-echarts'
import { CircleCheck, Clock, Refresh, Sunrise, Sunset, UserFilled, WarningFilled } from '@element-plus/icons-vue'
import { attendanceAdminOverviewApi, updateAttendanceSettingApi, attendanceAbsentScanApi, attendanceAbsentWarningCheckApi } from '@/api/attendance'
import { useSystemSettingsStore } from '@/stores/settings'
import { chartTheme } from '@/styles/chartTheme'

use([CanvasRenderer, BarChart, LineChart, GridComponent, LegendComponent, TooltipComponent])

const settingsStore = useSystemSettingsStore()
const chartPalette = computed(() => chartTheme(settingsStore.theme))

const weekdayOptions = [
  { value: 1, label: '周一' }, { value: 2, label: '周二' }, { value: 3, label: '周三' },
  { value: 4, label: '周四' }, { value: 5, label: '周五' }, { value: 6, label: '周六' },
  { value: 7, label: '周日' }
]
const loading = ref(true)
const refreshing = ref(false)
const saving = ref(false)
const scanning = ref(false)
const warningChecking = ref(false)
const rangeDays = ref(7)
const currentRule = reactive(defaultRule())
const form = reactive(defaultForm())
const overview = reactive({ generatedAt: null, updatedByName: '', affectedUsers: 0, today: {}, trend: [], recentRecords: [], absentWarnings: [] })

/** 经纬度允许留空（留空=不配置），提交给后端时用 null 表示 */
function numOrNull(value) {
  if (value === null || value === undefined || String(value).trim() === '') return null
  const parsed = Number(value)
  return Number.isFinite(parsed) ? parsed : null
}
function defaultRule() {
  return { ruleName: '标准工作制', workStartTime: '09:00', workEndTime: '18:00', workDays: '1,2,3,4,5', lateGraceMinutes: 0, earlyLeaveGraceMinutes: 0, enabled: 1, absentThresholdDays: 3, absentNotifyEnabled: 1, checkInStartTime: '07:00', checkInEndTime: '09:00', checkOutStartTime: '18:00', checkOutEndTime: '20:00', locationEnabled: 1, locationName: '公司', locationLongitude: null, locationLatitude: null, locationRadiusMeters: 800, locationBlockWhenUnavailable: 0, locationTip: '', faceEnabled: 0, faceProvider: 'BROWSER', faceThreshold: 0.6, faceLivenessEnabled: 1, faceRequireEnroll: 0, faceBlockWhenFailed: 1, faceRetentionDays: 90, faceTip: '', updateTime: null }
}
function defaultForm() {
  return { ruleName: '标准工作制', workStartTime: '09:00', workEndTime: '18:00', workDays: [1, 2, 3, 4, 5], lateGraceMinutes: 0, earlyLeaveGraceMinutes: 0, enabled: true, absentThresholdDays: 3, absentNotifyEnabled: true, checkInStartTime: '07:00', checkInEndTime: '09:00', checkOutStartTime: '18:00', checkOutEndTime: '20:00', locationEnabled: true, locationName: '公司', locationLongitude: '', locationLatitude: '', locationRadiusMeters: 800, locationBlockWhenUnavailable: false, faceEnabled: false, faceProvider: 'BROWSER', faceThreshold: 0.6, faceLivenessEnabled: true, faceRequireEnroll: false, faceBlockWhenFailed: true, faceRetentionDays: 90 }
}
function normalizedForm() {
  return { ruleName: form.ruleName, workStartTime: form.workStartTime, workEndTime: form.workEndTime, workDays: [...form.workDays].sort((a, b) => a - b), lateGraceMinutes: Number(form.lateGraceMinutes || 0), earlyLeaveGraceMinutes: Number(form.earlyLeaveGraceMinutes || 0), enabled: Boolean(form.enabled), absentThresholdDays: Number(form.absentThresholdDays || 3), absentNotifyEnabled: Boolean(form.absentNotifyEnabled), checkInStartTime: form.checkInStartTime, checkInEndTime: form.checkInEndTime, checkOutStartTime: form.checkOutStartTime, checkOutEndTime: form.checkOutEndTime, locationEnabled: Boolean(form.locationEnabled), locationName: form.locationName, locationLongitude: numOrNull(form.locationLongitude), locationLatitude: numOrNull(form.locationLatitude), locationRadiusMeters: Number(form.locationRadiusMeters || 800), locationBlockWhenUnavailable: Boolean(form.locationBlockWhenUnavailable), faceEnabled: Boolean(form.faceEnabled), faceProvider: form.faceProvider || 'BROWSER', faceThreshold: Number(form.faceThreshold ?? 0.6), faceLivenessEnabled: Boolean(form.faceLivenessEnabled), faceRequireEnroll: Boolean(form.faceRequireEnroll), faceBlockWhenFailed: Boolean(form.faceBlockWhenFailed), faceRetentionDays: Number(form.faceRetentionDays || 90) }
}
function normalizedCurrent() {
  return { ruleName: currentRule.ruleName, workStartTime: currentRule.workStartTime, workEndTime: currentRule.workEndTime, workDays: parseWorkDays(currentRule.workDays), lateGraceMinutes: Number(currentRule.lateGraceMinutes || 0), earlyLeaveGraceMinutes: Number(currentRule.earlyLeaveGraceMinutes || 0), enabled: Number(currentRule.enabled) === 1, absentThresholdDays: Number(currentRule.absentThresholdDays || 3), absentNotifyEnabled: Number(currentRule.absentNotifyEnabled) === 1, checkInStartTime: currentRule.checkInStartTime, checkInEndTime: currentRule.checkInEndTime, checkOutStartTime: currentRule.checkOutStartTime, checkOutEndTime: currentRule.checkOutEndTime, locationEnabled: Number(currentRule.locationEnabled) === 1, locationName: currentRule.locationName || '公司', locationLongitude: numOrNull(currentRule.locationLongitude), locationLatitude: numOrNull(currentRule.locationLatitude), locationRadiusMeters: Number(currentRule.locationRadiusMeters || 800), locationBlockWhenUnavailable: Number(currentRule.locationBlockWhenUnavailable) === 1, faceEnabled: Number(currentRule.faceEnabled) === 1, faceProvider: currentRule.faceProvider || 'BROWSER', faceThreshold: Number(currentRule.faceThreshold ?? 0.6), faceLivenessEnabled: Number(currentRule.faceLivenessEnabled) === 1, faceRequireEnroll: Number(currentRule.faceRequireEnroll) === 1, faceBlockWhenFailed: Number(currentRule.faceBlockWhenFailed) === 1, faceRetentionDays: Number(currentRule.faceRetentionDays || 90) }
}

const dirty = computed(() => JSON.stringify(normalizedForm()) !== JSON.stringify(normalizedCurrent()))
const metrics = computed(() => {
  const today = overview.today || {}
  return [
    { label: '规则覆盖员工', value: overview.affectedUsers || 0, note: '不包含系统管理员', icon: UserFilled, tone: 'blue' },
    { label: '今日已上班打卡', value: today.checkedInUsers || 0, note: today.workday ? `应打卡 ${today.expectedUsers || 0} 人` : '今天不是工作日', icon: CircleCheck, tone: 'green' },
    { label: '今日未打卡', value: today.uncheckedUsers || 0, note: today.workday ? '截至当前时间' : '无需打卡', icon: Clock, tone: 'amber' },
    { label: '今日异常', value: Number(today.lateUsers || 0) + Number(today.earlyLeaveUsers || 0), note: `迟到 ${today.lateUsers || 0} · 早退 ${today.earlyLeaveUsers || 0}`, icon: WarningFilled, tone: 'red' }
  ]
})
const currentWorkdayText = computed(() => parseWorkDays(currentRule.workDays).map(value => weekdayOptions.find(item => item.value === value)?.label).filter(Boolean).join('、') || '未设置')
const absentWarningText = computed(() => Number(currentRule.absentNotifyEnabled) === 1
  ? `累计 ${Number(currentRule.absentThresholdDays || 3)} 天通知人事专员`
  : '未启用')
const lateThreshold = computed(() => shiftTime(currentRule.workStartTime, Number(currentRule.lateGraceMinutes || 0)))
const earlyThreshold = computed(() => shiftTime(currentRule.workEndTime, -Number(currentRule.earlyLeaveGraceMinutes || 0)))
const trendOption = computed(() => {
  const rows = overview.trend || []
  const palette = chartPalette.value
  // 三个系列语义色：正常=蓝、迟到=琥珀、早退=红，暗色主题下取调色板里的对应亮色
  const semantic = settingsStore.theme === 'light'
    ? ['#2383e2', '#e6a23c', '#e25563']
    : [palette.colors[0], palette.colors[2], palette.colors[3]]
  return {
    color: semantic,
    tooltip: { trigger: 'axis', backgroundColor: palette.surface, borderColor: palette.line, textStyle: { color: palette.text } },
    legend: { top: 0, right: 0, itemWidth: 10, itemHeight: 10, textStyle: { color: palette.muted } },
    grid: { left: 10, right: 12, top: 42, bottom: 8, containLabel: true },
    xAxis: { type: 'category', data: rows.map(item => chartDate(item.date)), axisTick: { show: false }, axisLine: { lineStyle: { color: palette.line } }, axisLabel: { color: palette.muted, hideOverlap: true } },
    yAxis: { type: 'value', minInterval: 1, axisLine: { show: false }, axisTick: { show: false }, axisLabel: { color: palette.muted }, splitLine: { lineStyle: { color: palette.line, type: 'dashed' } } },
    series: [
      { name: '正常', type: 'line', smooth: true, symbolSize: 6, data: rows.map(item => Number(item.normalUsers || 0)), lineStyle: { width: 3 }, areaStyle: { color: semantic[0], opacity: .08 } },
      { name: '迟到', type: 'bar', stack: 'abnormal', barMaxWidth: 14, data: rows.map(item => Number(item.lateUsers || 0)) },
      { name: '早退', type: 'bar', stack: 'abnormal', barMaxWidth: 14, data: rows.map(item => Number(item.earlyLeaveUsers || 0)) }
    ]
  }
})

async function loadOverview(syncForm = true) {
  refreshing.value = !loading.value
  try {
    const result = await attendanceAdminOverviewApi(rangeDays.value)
    Object.assign(overview, {
      generatedAt: result?.generatedAt || null,
      updatedByName: result?.updatedByName || '',
      affectedUsers: Number(result?.affectedUsers || 0),
      today: result?.today || {},
      trend: Array.isArray(result?.trend) ? result.trend : [],
      recentRecords: Array.isArray(result?.recentRecords) ? result.recentRecords : [],
      absentWarnings: Array.isArray(result?.absentWarnings) ? result.absentWarnings : []
    })
    Object.assign(currentRule, defaultRule(), result?.setting || {})
    if (syncForm || !dirty.value) resetForm()
  } catch (error) {
    ElMessage.error(error?.message || '考勤管理数据加载失败')
  } finally {
    loading.value = false
    refreshing.value = false
  }
}

function resetForm() {
  Object.assign(form, {
    ruleName: currentRule.ruleName || '标准工作制',
    workStartTime: currentRule.workStartTime || '09:00',
    workEndTime: currentRule.workEndTime || '18:00',
    workDays: parseWorkDays(currentRule.workDays),
    lateGraceMinutes: Number(currentRule.lateGraceMinutes || 0),
    earlyLeaveGraceMinutes: Number(currentRule.earlyLeaveGraceMinutes || 0),
    enabled: Number(currentRule.enabled) === 1,
    absentThresholdDays: Number(currentRule.absentThresholdDays || 3),
    absentNotifyEnabled: Number(currentRule.absentNotifyEnabled) === 1,
    checkInStartTime: currentRule.checkInStartTime || '07:00',
    checkInEndTime: currentRule.checkInEndTime || '09:00',
    checkOutStartTime: currentRule.checkOutStartTime || '18:00',
    checkOutEndTime: currentRule.checkOutEndTime || '20:00',
    locationEnabled: Number(currentRule.locationEnabled) === 1,
    locationName: currentRule.locationName || '公司',
    locationLongitude: numOrNull(currentRule.locationLongitude) ?? '',
    locationLatitude: numOrNull(currentRule.locationLatitude) ?? '',
    locationRadiusMeters: Number(currentRule.locationRadiusMeters || 800),
    locationBlockWhenUnavailable: Number(currentRule.locationBlockWhenUnavailable) === 1,
    faceEnabled: Number(currentRule.faceEnabled) === 1,
    faceProvider: currentRule.faceProvider || 'BROWSER',
    faceThreshold: Number(currentRule.faceThreshold ?? 0.6),
    faceLivenessEnabled: Number(currentRule.faceLivenessEnabled) === 1,
    faceRequireEnroll: Number(currentRule.faceRequireEnroll) === 1,
    faceBlockWhenFailed: Number(currentRule.faceBlockWhenFailed) === 1,
    faceRetentionDays: Number(currentRule.faceRetentionDays || 90)
  })
}

async function saveRule() {
  if (!form.ruleName) return ElMessage.warning('请输入规则名称')
  if (!form.workStartTime || !form.workEndTime) return ElMessage.warning('请选择上下班时间')
  if (form.workStartTime >= form.workEndTime) return ElMessage.warning('上班时间必须早于下班时间')
  if (!form.workDays.length) return ElMessage.warning('至少选择一个工作日')
  if (form.locationEnabled && (numOrNull(form.locationLongitude) === null || numOrNull(form.locationLatitude) === null)) {
    return ElMessage.warning('启用打卡位置校验时，请填写打卡中心经纬度')
  }
  if (!form.enabled && Number(currentRule.enabled) === 1) {
    try {
      await ElMessageBox.confirm('停用后，所有员工都无法提交上下班打卡。确认停用当前规则？', '停用考勤规则', { type: 'warning', confirmButtonText: '确认停用', cancelButtonText: '取消' })
    } catch (_) { return }
  }
  saving.value = true
  try {
    await updateAttendanceSettingApi(normalizedForm())
    ElMessage.success('考勤规则已保存并生效')
    await loadOverview(true)
  } catch (error) {
    ElMessage.error(error?.message || '考勤规则保存失败')
  } finally { saving.value = false }
}

async function scanAbsent() {
  scanning.value = true
  try {
    const result = await attendanceAbsentScanApi()
    ElMessage.success(`旷工扫描完成，判定旷工 ${result?.absentUsers || 0} 人`)
    await loadOverview(false)
  } catch (error) {
    ElMessage.error(error?.message || '旷工扫描失败')
  } finally { scanning.value = false }
}

async function checkWarnings() {
  warningChecking.value = true
  try {
    const warnings = await attendanceAbsentWarningCheckApi()
    ElMessage.success(Array.isArray(warnings) && warnings.length ? `已下发 ${warnings.length} 条旷工预警` : '当前没有需要预警的旷工记录')
    await loadOverview(false)
  } catch (error) {
    ElMessage.error(error?.message || '旷工预警检查失败')
  } finally { warningChecking.value = false }
}

function parseWorkDays(value) {
  const source = Array.isArray(value) ? value : String(value || '').split(',')
  return [...new Set(source.map(Number).filter(day => day >= 1 && day <= 7))].sort((a, b) => a - b)
}
function shiftTime(value, minutes) {
  const [hour, minute] = String(value || '00:00').split(':').map(Number)
  const total = (hour * 60 + minute + minutes + 1440) % 1440
  return `${String(Math.floor(total / 60)).padStart(2, '0')}:${String(total % 60).padStart(2, '0')}`
}
function chartDate(value) { const parts = String(value || '').split('-'); return parts.length === 3 ? `${Number(parts[1])}/${Number(parts[2])}` : value }
function formatDateTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '--' }
function clockText(value) { if (!value) return '--:--'; const text = String(value).replace('T', ' '); return text.includes(' ') ? text.split(' ')[1].slice(0, 5) : text.slice(0, 5) }
function statusText(value, type) { if (value == null) return ''; const key = Number(value); if (key === 11) return '迟到'; if (key === 12) return '早退'; if (key === 13) return '缺卡'; if (key === 14) return '旷工'; return type === 'am' || type === 'pm' ? '正常' : '' }
function statusClass(value) { const key = Number(value); return key === 11 || key === 12 || key === 13 || key === 14 ? 'punch-time abnormal' : 'punch-time' }

onMounted(() => loadOverview(true))
</script>

<style scoped>
/* 颜色全部走 --oa-* 主题变量，随 light/dark/glass/midnight 自动切换 */
.attendance-admin { max-width: 1560px; margin: 0 auto; color: var(--oa-text); }
.page-header { display: flex; align-items: flex-end; justify-content: space-between; gap: 20px; margin-bottom: 17px; }
.title-row { display: flex; align-items: center; gap: 11px; }
.page-header h1 { margin: 0; font-size: 24px; letter-spacing: 0; }
.page-header p { margin: 7px 0 0; color: var(--oa-muted); font-size: 13px; }
.rule-status { display: inline-flex; align-items: center; gap: 6px; padding: 4px 8px; border-radius: 5px; font-size: 11px; }
.rule-status i { width: 6px; height: 6px; border-radius: 50%; }
.rule-status.enabled { color: var(--oa-success); background: color-mix(in srgb, var(--oa-success) 14%, transparent); }.rule-status.enabled i { background: var(--oa-success); }
.rule-status.disabled { color: var(--oa-warning); background: color-mix(in srgb, var(--oa-warning) 16%, transparent); }.rule-status.disabled i { background: var(--oa-warning); }
.header-actions { display: flex; align-items: center; gap: 10px; }
.metric-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 13px; }
.metric-item { min-height: 105px; display: flex; align-items: center; gap: 13px; padding: 17px; background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 7px; }
.metric-icon { width: 42px; height: 42px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 7px; font-size: 20px; }
.metric-icon.blue { color: var(--oa-primary); background: color-mix(in srgb, var(--oa-primary) 12%, transparent); }.metric-icon.green { color: var(--oa-success); background: color-mix(in srgb, var(--oa-success) 12%, transparent); }.metric-icon.amber { color: var(--oa-warning); background: color-mix(in srgb, var(--oa-warning) 14%, transparent); }.metric-icon.red { color: var(--oa-danger); background: color-mix(in srgb, var(--oa-danger) 12%, transparent); }
.metric-item div { min-width: 0; display: grid; }.metric-item small { color: var(--oa-muted); font-size: 11px; }.metric-item strong { margin: 2px 0; color: var(--oa-text); font-size: 24px; }.metric-item p { margin: 0; color: var(--oa-muted); font-size: 10px; }
.surface { background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 7px; }
.settings-grid { display: grid; grid-template-columns: minmax(0, 1.65fr) minmax(320px, .75fr); gap: 13px; margin-top: 13px; }
.rule-editor, .rule-preview, .trend-panel, .records-panel { padding: 19px 21px; }
.panel-header { min-height: 42px; display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; }
.panel-header h2 { margin: 0; font-size: 16px; letter-spacing: 0; }.panel-header p { margin: 5px 0 0; color: var(--oa-muted); font-size: 11px; }
.rule-form { margin-top: 16px; }.form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 18px; }.wide-field { grid-column: 1 / -1; }
.rule-form :deep(.el-form-item) { margin-bottom: 17px; }.rule-form :deep(.el-form-item__label) { color: var(--oa-muted); font-size: 12px; }.rule-form :deep(.el-input-number), .rule-form :deep(.el-select) { width: calc(100% - 44px); }
.unit { margin-left: 9px; color: var(--oa-muted); font-size: 11px; }.weekday-field { margin-top: 1px; }.weekday-field :deep(.el-checkbox-group) { display: flex; flex-wrap: wrap; }
.time-range { display: flex; align-items: center; gap: 8px; }.time-range .el-time-select { width: 110px; }.time-range span { color: var(--oa-muted); font-size: 12px; }
.section-field { grid-column: 1 / -1; padding: 13px 15px 2px; border: 1px solid var(--oa-border); border-radius: 7px; background: var(--oa-surface-muted); }
.section-title { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 6px; }
.section-title b { color: var(--oa-text); font-size: 13px; }
.location-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 18px; }
.section-note { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px 14px; padding-bottom: 11px; color: var(--oa-muted); font-size: 11px; line-height: 1.5; }
.unavailable-field { display: inline-flex; align-items: center; gap: 9px; white-space: nowrap; }
.form-footer { min-height: 52px; display: flex; align-items: flex-end; justify-content: space-between; gap: 15px; padding-top: 14px; border-top: 1px solid var(--oa-border); }
.unsaved, .saved { display: inline-flex; align-items: center; gap: 6px; color: var(--oa-muted); font-size: 11px; }.unsaved { color: var(--oa-warning); }.unsaved i { width: 6px; height: 6px; border-radius: 50%; background: var(--oa-warning); }.saved .el-icon { color: var(--oa-success); }
.schedule-line { display: grid; grid-template-columns: auto 1fr auto; align-items: center; gap: 12px; margin: 23px 3px 19px; }.schedule-line > i { height: 2px; background: var(--oa-border); }
.schedule-node { display: grid; justify-items: center; gap: 3px; }.schedule-node > span { width: 38px; height: 38px; display: grid; place-items: center; border-radius: 50%; font-size: 18px; }.schedule-node.start > span { color: var(--oa-warning); background: color-mix(in srgb, var(--oa-warning) 14%, transparent); }.schedule-node.end > span { color: var(--oa-muted); background: var(--oa-surface-muted); }.schedule-node b { font-size: 15px; }.schedule-node small { color: var(--oa-muted); font-size: 10px; }
.rule-facts { margin: 0; }.rule-facts div { display: flex; justify-content: space-between; gap: 12px; padding: 11px 0; border-bottom: 1px solid var(--oa-border); font-size: 11px; }.rule-facts dt { color: var(--oa-muted); }.rule-facts dd { margin: 0; color: var(--oa-text); text-align: right; }
.update-info { display: flex; align-items: flex-start; gap: 7px; margin: 15px 0; color: var(--oa-muted); font-size: 10px; line-height: 1.5; }.update-info b { color: var(--oa-text); }
.data-grid { display: grid; grid-template-columns: minmax(0, 1.2fr) minmax(480px, 1fr); gap: 13px; margin-top: 13px; }.updated-at { color: var(--oa-muted); font-size: 10px; }.trend-chart { height: 310px; margin-top: 5px; }
.warning-panel { padding: 19px 21px; margin-top: 13px; }.warning-actions { display: flex; align-items: center; gap: 9px; }
.warning-table { margin-top: 7px; }.warning-table :deep(th.el-table__cell) { color: var(--oa-muted); background: var(--oa-surface-muted); font-size: 11px; }
.notice-flag { display: inline-flex; align-items: center; padding: 2px 7px; border-radius: 4px; font-size: 10px; }
.notice-flag.sent { color: var(--oa-success); background: color-mix(in srgb, var(--oa-success) 14%, transparent); }.notice-flag.pending { color: var(--oa-warning); background: color-mix(in srgb, var(--oa-warning) 16%, transparent); }
.records-table { margin-top: 7px; }.records-table :deep(th.el-table__cell) { color: var(--oa-muted); background: var(--oa-surface-muted); font-size: 11px; }.employee-cell { display: grid; gap: 2px; }.employee-cell b { color: var(--oa-text); font-size: 11px; }.employee-cell small { color: var(--oa-muted); font-size: 9px; }
.punch-time { display: inline-grid; gap: 1px; color: var(--oa-text); font-size: 11px; }.punch-time i { color: var(--oa-success); font-size: 9px; font-style: normal; }.punch-time.abnormal i { color: var(--oa-danger); }
@media (max-width: 1150px) { .metric-grid { grid-template-columns: repeat(2, 1fr); }.settings-grid, .data-grid { grid-template-columns: 1fr; } }
@media (max-width: 700px) { .form-grid, .location-grid { grid-template-columns: 1fr; } }
@media (max-width: 680px) { .page-header { align-items: flex-start; flex-direction: column; }.header-actions { width: 100%; justify-content: space-between; }.metric-grid { grid-template-columns: 1fr; gap: 9px; }.metric-item { min-height: 88px; padding: 13px; }.rule-editor, .rule-preview, .trend-panel, .records-panel { padding: 16px; }.form-grid { grid-template-columns: 1fr; }.wide-field { grid-column: auto; }.form-footer { align-items: flex-start; flex-direction: column; }.data-grid { display: block; }.records-panel { margin-top: 13px; }.updated-at { display: none; } }
</style>
