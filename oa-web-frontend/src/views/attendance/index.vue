<template>
  <div class="attendance-workbench">
    <section class="attendance-hero">
      <div class="hero-copy">
        <p class="eyebrow">ATTENDANCE CENTER</p>
        <h1>考勤打卡</h1>
        <p>记录每日出勤，掌握本月工作节奏。</p>
        <div class="hero-meta"><span><el-icon><Calendar /></el-icon>{{ today }} {{ weekDay }}</span><span><el-icon><Location /></el-icon>办公网络已连接</span></div>
      </div>

      <div class="hero-dial" role="timer" :aria-label="`当前时间 ${clockParts.hm} 分 ${clockParts.ss} 秒，${clockState.text}`">
        <!-- 盘面：中心放射光束 + 光晕，随秒针一起给盘面提供动态感 -->
        <span class="dial-beams" aria-hidden="true"></span>
        <span class="dial-glow" aria-hidden="true"></span>
        <!-- 六十等分刻度：每 15 分钟一个长刻度，对应表盘 12/3/6/9 点 -->
        <span class="dial-ticks" aria-hidden="true">
          <i v-for="tick in dialTicks" :key="tick.key" :class="{ major: tick.major }" :style="{ '--angle': `${tick.angle}deg` }"></i>
        </span>
        <!-- 秒针：绕圆心一圈 = 60 秒；dial-mark 是盘面 6 点方向那枚固定标记点 -->
        <span class="dial-second" :style="{ '--angle': `${secondAngle}deg` }" aria-hidden="true"></span>
        <span class="dial-mark" aria-hidden="true"></span>

        <div class="dial-face">
          <span class="sr-only">当前时间 {{ clockParts.hm }} 分 {{ clockParts.ss }} 秒</span>
          <span class="matrix-line matrix-stamp" aria-hidden="true">
            <span v-for="glyph in clockStampMatrix" :key="glyph.key" class="matrix-glyph" :style="{ '--cols': glyph.cols }"><i v-for="(dot, index) in glyph.dots" :key="index" :class="{ on: dot }"></i></span>
          </span>
          <span class="matrix-line matrix-time" aria-hidden="true">
            <span v-for="glyph in clockMatrix" :key="glyph.key" class="matrix-glyph" :style="{ '--cols': glyph.cols }"><i v-for="(dot, index) in glyph.dots" :key="index" :class="{ on: dot }"></i></span>
          </span>
          <span class="matrix-line matrix-meridiem" aria-hidden="true">
            <span v-for="glyph in meridiemMatrix" :key="glyph.key" class="matrix-glyph" :style="{ '--cols': glyph.cols }"><i v-for="(dot, index) in glyph.dots" :key="index" :class="{ on: dot }"></i></span>
          </span>
          <!-- 盘面底部两组读数：本月正常天数 / 今日进度，数字同样是点阵 -->
          <div class="dial-stats">
            <span class="dial-stat">
              <span class="matrix-line matrix-stat" aria-hidden="true"><span v-for="glyph in monthMatrix" :key="glyph.key" class="matrix-glyph" :style="{ '--cols': glyph.cols }"><i v-for="(dot, index) in glyph.dots" :key="index" :class="{ on: dot }"></i></span></span>
              <small class="dial-label">MONTH</small>
            </span>
            <i class="dial-divider"></i>
            <span class="dial-stat">
              <span class="matrix-line matrix-stat" aria-hidden="true"><span v-for="glyph in rateMatrix" :key="glyph.key" class="matrix-glyph" :style="{ '--cols': glyph.cols }"><i v-for="(dot, index) in glyph.dots" :key="index" :class="{ on: dot }"></i></span></span>
              <small class="dial-label">TODAY</small>
            </span>
          </div>
        </div>
      </div>
    </section>

    <section class="main-grid">
      <article class="q-panel punch-panel">
        <div class="section-heading"><div><p class="section-kicker">TODAY</p><h2>今日打卡</h2></div><span class="status-dot" :class="{ active: attendStatus.onDuty && !attendStatus.offDuty }"><i></i>{{ attendStatus.offDuty ? '今日已完成' : attendStatus.onDuty ? '工作进行中' : '尚未打卡' }}</span></div>
        <div class="schedule-strip"><div><el-icon><Sunny /></el-icon><span>上班时间</span><b>{{ attendanceSetting.workStartTime }}</b></div><div><el-icon><Moon /></el-icon><span>下班时间</span><b>{{ attendanceSetting.workEndTime }}</b></div><div><el-icon><Location /></el-icon><span>打卡地点</span><b>{{ locationText }}</b></div></div>
        <div class="punch-actions">
          <button type="button" class="punch-button on-duty" :class="{ done: attendStatus.onDuty, loading: punching === 8 }" :disabled="attendStatus.onDuty || !attendanceSetting.enabled || !todayIsWorkday || !canPunchOnDuty || punching !== null" @click="handleAttend(8)"><span class="punch-button-icon"><el-icon class="spin-icon" v-if="punching === 8"><Loading /></el-icon><el-icon v-else><Right /></el-icon></span><span><b>{{ punching === 8 ? '正在打卡…' : attendStatus.onDuty ? '已上班打卡' : '上班打卡' }}</b><small>{{ punching === 8 ? punchStage : attendStatus.onDutyTime ? `打卡时间 ${attendStatus.onDutyTime}` : !attendanceSetting.enabled ? '考勤规则已停用' : !todayIsWorkday ? '今天不是工作日' : !canPunchOnDuty ? `请在 ${attendanceSetting.checkInStartTime} 后打卡` : onDutyPunchHint }}</small></span></button>
          <button type="button" class="punch-button off-duty" :class="{ done: attendStatus.offDuty, loading: punching === 9 }" :disabled="attendStatus.offDuty || !attendStatus.onDuty || !attendanceSetting.enabled || !todayIsWorkday || !canPunchOffDuty || punching !== null" @click="handleAttend(9)"><span class="punch-button-icon"><el-icon class="spin-icon" v-if="punching === 9"><Loading /></el-icon><el-icon v-else><Left /></el-icon></span><span><b>{{ punching === 9 ? '正在打卡…' : attendStatus.offDuty ? '已下班打卡' : '下班打卡' }}</b><small>{{ punching === 9 ? punchStage : attendStatus.offDutyTime ? `打卡时间 ${attendStatus.offDutyTime}` : !attendanceSetting.enabled ? '考勤规则已停用' : !todayIsWorkday ? '今天不是工作日' : !attendStatus.onDuty ? '请先完成上班打卡' : !canPunchOffDuty ? `请在 ${attendanceSetting.checkOutStartTime} 后打卡` : offDutyPunchHint }}</small></span></button>
        </div>
        <p v-if="attendanceSetting.locationTip" class="location-note"><el-icon><Location /></el-icon>{{ attendanceSetting.locationTip }}</p>
        <div class="network-note"><el-icon><Lock /></el-icon> 服务器记录地址：{{ currentIp }} <span>打卡数据已与服务器同步</span></div>
        <div v-if="faceEnabled" class="face-entry" :class="{ alert: faceRequireEnroll && faceChecked && !faceEnrolled }">
          <div class="face-entry-head">
            <span class="face-entry-title"><el-icon><User /></el-icon><b>人脸打卡</b></span>
            <el-tag size="small" effect="light" :type="faceTagType">{{ faceTagText }}</el-tag>
          </div>
          <p class="face-entry-desc">{{ faceEntryDesc }}</p>
          <el-button class="face-entry-btn" :type="faceRequireEnroll && faceChecked && !faceEnrolled ? 'warning' : 'primary'" size="small" @click="openFaceEnroll"><el-icon><Camera /></el-icon>{{ faceEnrolled ? '重新录入人脸' : '立即录入人脸' }}</el-button>
        </div>
      </article>

      <article class="q-panel q-chart"><div class="section-heading"><div><p class="section-kicker">MONTHLY OVERVIEW</p><h2>本月打卡结构</h2></div><el-tag effect="plain" type="primary">{{ searchForm.month }}</el-tag></div><v-chart class="stat-chart" :option="chartOption" autoresize @click="handleChartClick" /><p class="chart-hint">点击「请假」可查看带薪/无薪明细</p></article>
    </section>

    <section class="analytics-grid">
      <article class="q-panel q-chart q-trend"><div class="section-heading"><div><p class="section-kicker">ATTENDANCE TREND</p><h2>近七日打卡趋势</h2></div><span class="chart-caption">实时统计</span></div><v-chart class="trend-chart" :option="trendOption" autoresize /></article>
      <article class="q-panel quick-panel"><div class="section-heading"><div><p class="section-kicker">QUICK ACCESS</p><h2>考勤服务</h2></div></div><button type="button" class="service-link" @click="loadMonthAttends"><span class="service-icon blue"><el-icon><Refresh /></el-icon></span><span><b>刷新考勤数据</b><small>同步最新打卡记录</small></span><el-icon><ArrowRight /></el-icon></button><button type="button" class="service-link" @click="searchForm.month = currentMonth; loadMonthAttends()"><span class="service-icon mint"><el-icon><Calendar /></el-icon></span><span><b>查看本月记录</b><small>快速回到当前月份</small></span><el-icon><ArrowRight /></el-icon></button><div class="attendance-tip"><el-icon><InfoFilled /></el-icon><span v-if="!attendanceSetting.enabled">当前考勤规则已停用，暂时无法打卡。</span><span v-else-if="!todayIsWorkday">今天不是规则设定的工作日，无需打卡。</span><span v-else>{{ attendanceSetting.ruleTip }}</span></div></article>
    </section>

    <section class="q-panel records-panel"><div class="records-toolbar"><div><p class="section-kicker">RECORDS</p><h2>月度考勤明细</h2><span>共 {{ attendList.length }} 条记录</span></div><el-form :inline="true" :model="searchForm" class="month-search"><el-form-item label="选择月份"><el-date-picker v-model="searchForm.month" type="month" placeholder="选择月份" format="YYYY年MM月" value-format="YYYY-MM" @change="loadMonthAttends" /></el-form-item><el-button type="primary" class="search-button" @click="loadMonthAttends"><el-icon><Search /></el-icon><span>查询</span></el-button></el-form></div><el-table :data="pagedAttends" border stripe size="default" style="width:100%"><el-table-column prop="date" label="日期" width="130" /><el-table-column prop="time" label="时间" width="110" /><el-table-column prop="type" label="类型" width="110"><template #default="{ row }"><span class="type-label" :class="row.typeId === 8 ? 'on' : 'off'"><el-icon><component :is="row.typeId === 8 ? 'Right' : 'Left'" /></el-icon>{{ row.type }}</span></template></el-table-column><el-table-column prop="status" label="状态" width="110"><template #default="{ row }"><el-tag :type="row.statusTag || statusTagType(row.status)" size="small" effect="light">{{ row.status }}</el-tag></template></el-table-column><el-table-column label="请假" min-width="170"><template #default="{ row }"><span v-if="row.leaveDays" class="leave-cell">{{ row.leaveTypes }} {{ row.leaveDays }}天 · {{ row.paidType === 'PAID' ? '带薪' : '无薪' }}</span><span v-else class="muted">-</span></template></el-table-column><el-table-column prop="ip" label="IP地址" width="150" /><el-table-column prop="remark" label="备注" /></el-table><el-pagination class="records-pagination" v-model:current-page="page.current" v-model:page-size="page.size" :page-sizes="[5, 10, 20]" :total="attendList.length" layout="total, sizes, prev, pager, next, jumper" background /></section>

    <FaceCaptureDialog v-model="faceDialogVisible" :mode="faceAction" :liveness-required="faceLivenessRequired" @success="handleFaceCaptured" />
    <el-dialog v-model="leaveDialogVisible" title="本月请假明细" width="480px">
      <el-table :data="monthStat.leaveDetails" border size="small">
        <el-table-column prop="type" label="请假类型" />
        <el-table-column prop="days" label="天数" width="90" />
        <el-table-column prop="paidTypeName" label="薪资口径" width="110"><template #default="{ row }"><span class="paid-badge" :class="row.paidType === 'PAID' ? 'paid' : 'unpaid'">{{ row.paidTypeName }}</span></template></el-table-column>
      </el-table>
      <div class="leave-summary">带薪 {{ monthStat.paidLeaveDays }} 天 · 无薪 {{ monthStat.unpaidLeaveDays }} 天</div>
      <template #footer><el-button type="primary" @click="leaveDialogVisible = false">知道了</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { PieChart, BarChart, LineChart } from 'echarts/charts'
import { LegendComponent, TooltipComponent, TitleComponent, GridComponent } from 'echarts/components'
import VChart from 'vue-echarts'
import { attendApi, monthAttendsApi, monthAttendStatsApi, attendanceSettingApi, faceStatusApi, faceEnrollApi } from '@/api/attendance'
import FaceCaptureDialog from '@/components/FaceCaptureDialog.vue'
import { useUserStore } from '@/stores/user'

use([CanvasRenderer, PieChart, BarChart, LineChart, LegendComponent, TooltipComponent, TitleComponent, GridComponent])

// 用户身份
const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)

// 上下班时间、打卡规则与文案均由后端下发，员工端只做展示与当前时间比较
const attendanceSetting = ref({ workStartTime: '09:00', workEndTime: '18:00', workDays: '1,2,3,4,5', enabled: true, checkInStartTime: '07:00', checkOutStartTime: '18:00', lateThresholdTime: '09:00', earlyLeaveThresholdTime: '18:00', ruleTip: '', locationTip: '' })
const todayIsoWeekday = now => now.getDay() === 0 ? 7 : now.getDay()
const todayIsWorkday = computed(() => String(attendanceSetting.value.workDays || '1,2,3,4,5').split(',').map(Number).includes(todayIsoWeekday(new Date())))

function timeToMinutes(t) {
  const [h, m] = String(t || '00:00').split(':').map(Number)
  return h * 60 + m
}
const currentMinutes = computed(() => timeToMinutes(currentTime.value))
// 只判断"是否已到最早可打卡时间"；超过时间不再拦截打卡，只影响迟到/早退状态
const canPunchOnDuty = computed(() => currentMinutes.value >= timeToMinutes(attendanceSetting.value.checkInStartTime))
const canPunchOffDuty = computed(() => currentMinutes.value >= timeToMinutes(attendanceSetting.value.checkOutStartTime))
const onDutyPunchHint = computed(() => currentMinutes.value > timeToMinutes(attendanceSetting.value.lateThresholdTime) ? `现在打卡将记为迟到（${attendanceSetting.value.lateThresholdTime} 后）` : '开始今日工作')
const offDutyPunchHint = computed(() => currentMinutes.value < timeToMinutes(attendanceSetting.value.earlyLeaveThresholdTime) ? `现在打卡将记为早退（${attendanceSetting.value.earlyLeaveThresholdTime} 前）` : '结束今日工作')

// ── 今日节奏卡：时间刻度与状态，全部由上面这套规则时间推导 ──────────────
const clockParts = computed(() => {
  const [h = '00', m = '00', s = '00'] = String(currentTime.value).split(':')
  return { hm: `${h}:${m}`, ss: s }
})

// ── 点阵字形：5×7 点阵（行优先，'1' 为亮点），时间/日期用圆点拼出来 ──
const DOT_FONT = {
  '0': ['01110', '10001', '10011', '10101', '11001', '10001', '01110'],
  '1': ['00100', '01100', '00100', '00100', '00100', '00100', '01110'],
  '2': ['01110', '10001', '00001', '00010', '00100', '01000', '11111'],
  '3': ['11111', '00010', '00100', '00010', '00001', '10001', '01110'],
  '4': ['00010', '00110', '01010', '10010', '11111', '00010', '00010'],
  '5': ['11111', '10000', '11110', '00001', '00001', '10001', '01110'],
  '6': ['00110', '01000', '10000', '11110', '10001', '10001', '01110'],
  '7': ['11111', '00001', '00010', '00100', '01000', '01000', '01000'],
  '8': ['01110', '10001', '10001', '01110', '10001', '10001', '01110'],
  '9': ['01110', '10001', '10001', '01111', '00001', '00010', '01100'],
  ':': ['000', '010', '000', '000', '000', '010', '000'],
  ' ': ['00000', '00000', '00000', '00000', '00000', '00000', '00000'],
  A: ['01110', '10001', '10001', '11111', '10001', '10001', '10001'],
  D: ['11110', '10001', '10001', '10001', '10001', '10001', '11110'],
  E: ['11111', '10000', '10000', '11110', '10000', '10000', '11111'],
  F: ['11111', '10000', '10000', '11110', '10000', '10000', '10000'],
  H: ['10001', '10001', '10001', '11111', '10001', '10001', '10001'],
  I: ['11111', '00100', '00100', '00100', '00100', '00100', '11111'],
  M: ['10001', '11011', '10101', '10101', '10001', '10001', '10001'],
  N: ['10001', '11001', '10101', '10011', '10001', '10001', '10001'],
  O: ['01110', '10001', '10001', '10001', '10001', '10001', '01110'],
  R: ['11110', '10001', '10001', '11110', '10100', '10010', '10001'],
  S: ['01111', '10000', '10000', '01110', '00001', '00001', '11110'],
  T: ['11111', '00100', '00100', '00100', '00100', '00100', '00100'],
  U: ['10001', '10001', '10001', '10001', '10001', '10001', '01110'],
  P: ['11110', '10001', '10001', '11110', '10000', '10000', '10000'],
  W: ['10001', '10001', '10001', '10101', '10101', '11011', '10001'],
  '%': ['11001', '11011', '00010', '00100', '01000', '11011', '10011']
}
/** 把一段文本转成点阵字块（一位 = 一个点），供模板 v-for 渲染 */
function toMatrixGlyphs(text, prefix) {
  return String(text).toUpperCase().split('').map((char, index) => {
    const rows = DOT_FONT[char] || DOT_FONT[' ']
    return {
      key: `${prefix}-${index}-${char}`,
      cols: rows[0].length,
      dots: rows.join('').split('').map(bit => bit === '1')
    }
  })
}
const clockMatrix = computed(() => toMatrixGlyphs(clockParts.value.hm, 'hm'))
/** 时间下方的 AM / PM 点阵，对应参考图里那行红色小字 */
const meridiem = computed(() => (Number(clockParts.value.hm.slice(0, 2)) < 12 ? 'AM' : 'PM'))
const meridiemMatrix = computed(() => toMatrixGlyphs(meridiem.value, 'meridiem'))
const WEEKDAY_EN = ['SUN', 'MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT']
/** 点阵日期行：TUE 13TH（星期缩写 + 日期序数），与点阵时间同一套模块化语言 */
const clockStamp = computed(() => {
  const nowDate = new Date()
  const day = nowDate.getDate()
  const suffix = day % 10 === 1 && day !== 11 ? 'ST'
    : day % 10 === 2 && day !== 12 ? 'ND'
      : day % 10 === 3 && day !== 13 ? 'RD' : 'TH'
  return `${WEEKDAY_EN[nowDate.getDay()]} ${day}${suffix}`
})
const clockStampMatrix = computed(() => toMatrixGlyphs(clockStamp.value, 'stamp'))
const workStartMinutes = computed(() => timeToMinutes(attendanceSetting.value.workStartTime))
const workEndMinutes = computed(() => timeToMinutes(attendanceSetting.value.workEndTime))
const checkInStartMinutes = computed(() => timeToMinutes(attendanceSetting.value.checkInStartTime))
const lateThresholdMinutes = computed(() => timeToMinutes(attendanceSetting.value.lateThresholdTime))

// 今日进度环：上班时间 → 下班时间 已走过的比例
const dayProgress = computed(() => {
  const span = workEndMinutes.value - workStartMinutes.value
  if (span <= 0) return 0
  return Math.round(Math.min(Math.max((currentMinutes.value - workStartMinutes.value) / span, 0), 1) * 100)
})
// 圆形表盘：60 等分刻度（每 15 分钟一个长刻度，即 12/3/6/9 点）+ 秒针
const dialTicks = Array.from({ length: 60 }, (_, index) => ({ key: index, angle: index * 6, major: index % 15 === 0 }))
// 秒针角度：每秒 6°，与表盘刻度同源
const secondAngle = computed(() => Number(clockParts.value.ss || 0) * 6)

const clockState = computed(() => {
  if (!attendanceSetting.value.enabled) return { key: 'off', text: '考勤规则已停用' }
  if (!todayIsWorkday.value) return { key: 'rest', text: '今天休息，无需打卡' }
  if (attendStatus.value.offDuty) return { key: 'done', text: '今日打卡已完成' }
  if (attendStatus.value.onDuty) {
    return { key: 'working', text: currentMinutes.value >= workEndMinutes.value ? '下班时间已到，记得打卡' : '工作进行中' }
  }
  if (currentMinutes.value < checkInStartMinutes.value) {
    return { key: 'waiting', text: `等待上班打卡 · ${attendanceSetting.value.checkInStartTime} 开始` }
  }
  if (currentMinutes.value > lateThresholdMinutes.value) return { key: 'late', text: '已过迟到线，打卡记为迟到' }
  return { key: 'ready', text: '可以打上班卡了' }
})

// 新旧状态兼容
const STATUS_KEY_MAP = {
  // 正常
  0: { text: '正常', tag: 'success' }, 10: { text: '正常', tag: 'success' }, 30: { text: '正常', tag: 'success' }, '正常': { text: '正常', tag: 'success' },
  // 迟到
  1: { text: '迟到', tag: 'warning' }, 11: { text: '迟到', tag: 'warning' }, 31: { text: '迟到', tag: 'warning' }, '迟到': { text: '迟到', tag: 'warning' },
  // 早退
  2: { text: '早退', tag: 'danger' }, 12: { text: '早退', tag: 'danger' }, 32: { text: '早退', tag: 'danger' }, '早退': { text: '早退', tag: 'danger' },
  // 缺勤
  3: { text: '缺勤', tag: 'info' }, 13: { text: '缺勤', tag: 'info' }, 33: { text: '缺勤', tag: 'info' }, '缺勤': { text: '缺勤', tag: 'info' },
  // 请假
  15: { text: '请假', tag: 'primary' }, '请假': { text: '请假', tag: 'primary' }
}
function resolveStatus(val) {
  if (val == null) return { text: '正常', tag: 'success' }
  if (STATUS_KEY_MAP[val]) return STATUS_KEY_MAP[val]
  // 字符串形式
  if (typeof val === 'string' && STATUS_KEY_MAP[val.trim()]) return STATUS_KEY_MAP[val.trim()]
  return { text: String(val), tag: 'info' }
}
// 下划线/驼峰字段归一化
function normalizeRows(list) {
  if (!Array.isArray(list)) return []
  return list.map(item => {
    const r = { ...item }
    r.date = r.date ?? r.attends_date ?? r.attend_date ?? r.attendDate ?? ''
    r.time = r.time ?? r.attends_time ?? r.attendTime ?? r.attend_time_str ?? r.attendHmtime ?? ''
    r.typeId = Number(r.typeId ?? r.type_id ?? r.typeKey ?? r.type_key ?? (r.type === '上班' ? 8 : r.type === '下班' ? 9 : 0))
    r.type = r.type ?? (r.typeId === 8 ? '上班' : r.typeId === 9 ? '下班' : r.type_name ?? r.typeName ?? '')
    const s = resolveStatus(r.status ?? r.statusName ?? r.status_name ?? r.statusId ?? r.status_id ?? r.attends_status ?? r.attendStatus ?? 0)
    r.status = s.text
    r.statusTag = s.tag
    r.ip = r.ip ?? r.ip_addr ?? r.ipAddr ?? r.attends_ip ?? ''
    r.remark = r.remark ?? r.remark ?? ''
    return r
  })
}

// 日期时间
const now = new Date()
const today = ref(formatDate(now))
const weekDay = ref(getWeekDay(now))
const currentTime = ref(formatTime(now))
let timer = null
const currentMonth = `${now.getFullYear()}-${String(now.getMonth()+1).padStart(2,'0')}`
const currentIp = ref('127.0.0.1')
// 打卡地点：打卡后显示定位校验结论
const locationText = ref('待定位')

/* ===== 人脸打卡 =====
 * 是否启用、要不要活体，都以后端下发的考勤配置为准，员工端不自己拍脑袋。
 * 特征是浏览器本地算出来的，只把结果（一串数字）随打卡请求发给后端。 */
// 后端可能下发 0/1 数字，也可能（配置页回填时）是布尔，统一按数字口径判，避免入口被误判隐藏
const faceEnabled = computed(() => Number(attendanceSetting.value?.faceEnabled) === 1)
const faceLivenessRequired = computed(() => Number(attendanceSetting.value?.faceLivenessEnabled ?? 1) === 1)
const faceRequireEnroll = computed(() => Number(attendanceSetting.value?.faceRequireEnroll) === 1)
const faceDialogVisible = ref(false)
const faceEnrolled = ref(false)
const faceChecked = ref(false)
/** verify=打卡时采集 enroll=录入底库 */
const faceAction = ref('verify')
const faceResultText = ref('')
/** 人脸状态口径：检查中 / 已录入 / 必须录入 / 可不录入 */
const faceTagType = computed(() => {
  if (!faceChecked.value) return 'info'
  return faceEnrolled.value ? 'success' : (faceRequireEnroll.value ? 'danger' : 'warning')
})
const faceTagText = computed(() => {
  if (!faceChecked.value) return '检查中…'
  return faceEnrolled.value ? '底库已录入' : (faceRequireEnroll.value ? '未录入 · 必须录入才能打卡' : '未录入')
})
const faceEntryDesc = computed(() => {
  if (faceResultText.value) return faceResultText.value
  if (!faceChecked.value) return '正在检查人脸底库状态…'
  return faceEnrolled.value
    ? '底库已就绪，打卡时正对摄像头眨一次眼完成比对'
    : (faceRequireEnroll.value
      ? '考勤规则要求必须录入人脸，未录入将无法打卡，请点击下方按钮录入'
      : '未录入人脸，打卡时只校验定位，不校验人脸')
})
/** 打卡进行中的按钮序号（8=上班 9=下班），用于按钮加载动效 */
const punching = ref(null)
/** 打卡当前阶段文案，让用户知道卡在哪一步而不是以为没反应 */
const punchStage = ref('')

/** 打卡流程在这里等用户把脸拍完 */
let pendingFaceResolve = null
/** 因未录脸被拦下的打卡，录入成功后自动续上 */
const pendingPunchAfterEnroll = ref(null)

async function loadFaceStatus() {
  try {
    const data = await faceStatusApi()
    faceEnrolled.value = !!data?.enrolled
  } catch (error) {
    faceEnrolled.value = false
  } finally {
    faceChecked.value = true
  }
}

// 考勤配置是异步拉回来的，拿到"已启用"之后再查一次录入状态
watch(faceEnabled, enabled => {
  if (enabled) loadFaceStatus()
}, { immediate: true })

function stopPunching() {
  punching.value = null
  punchStage.value = ''
}

watch(faceDialogVisible, visible => {
  // 关掉采集框等于放弃这次打卡，让等待中的流程拿到 null 后收手
  if (!visible && pendingFaceResolve) {
    pendingFaceResolve(null)
    pendingFaceResolve = null
  }
  // 录入框被关掉且没有继续提交：把"等待录入"的加载态收掉，避免按钮一直转
  if (!visible && faceAction.value === 'enroll' && !pendingFaceResolve) {
    pendingPunchAfterEnroll.value = null
    stopPunching()
  }
})

function waitForFace() {
  faceAction.value = 'verify'
  faceDialogVisible.value = true
  return new Promise(resolve => {
    pendingFaceResolve = resolve
  })
}

function openFaceEnroll() {
  faceAction.value = 'enroll'
  faceDialogVisible.value = true
}

async function handleFaceCaptured(payload) {
  if (faceAction.value === 'enroll') {
    try {
      await faceEnrollApi(payload, { silent: true })
      faceEnrolled.value = true
      ElMessage.success('人脸录入成功，之后打卡需要刷脸')
      const typeId = pendingPunchAfterEnroll.value
      if (typeId) {
        // 录入前被拦下的那次打卡直接续上：刚采的特征是新鲜的，复用它去打卡
        pendingPunchAfterEnroll.value = null
        punching.value = typeId
        punchStage.value = '人脸已录入，正在提交打卡…'
        await submitAttend(typeId, payload)
      }
      stopPunching()
    } catch (error) {
      pendingPunchAfterEnroll.value = null
      stopPunching()
      ElMessage.error('人脸录入失败：' + (error?.message || '请重试'))
    }
    return
  }
  faceDialogVisible.value = false
  if (pendingFaceResolve) {
    pendingFaceResolve(payload)
    pendingFaceResolve = null
  }
}

function formatDate(d) {
  return `${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}`
}
function formatTime(d) {
  return `${String(d.getHours()).padStart(2,'0')}:${String(d.getMinutes()).padStart(2,'0')}:${String(d.getSeconds()).padStart(2,'0')}`
}
function getWeekDay(d) {
  const arr = ['周日','周一','周二','周三','周四','周五','周六']
  return arr[d.getDay()]
}

// 打卡状态
const attendStatus = ref({
  onDuty: false,
  offDuty: false,
  onDutyTime: '',
  offDutyTime: ''
})

// 搜索条件
const searchForm = ref({
  month: currentMonth
})

// 分页
const page = ref({ current: 1, size: 10 })

// 考勤列表
const attendList = ref([])

// 月度统计
const monthStat = ref({ normal: 0, late: 0, early: 0, absent: 0, leave: 0, leaveDays: 0, paidLeaveDays: 0, unpaidLeaveDays: 0, leaveDetails: [] })
const leaveDialogVisible = ref(false)
// 表盘底部两组读数：本月正常天数（计数）与今日进度（百分比），同样是点阵
const monthMatrix = computed(() => toMatrixGlyphs(String(monthStat.value.normal ?? 0), 'month'))
const rateMatrix = computed(() => toMatrixGlyphs(`${dayProgress.value}%`, 'rate'))

// 分页数据
const pagedAttends = computed(() => {
  const start = (page.value.current - 1) * page.value.size
  return attendList.value.slice(start, start + page.value.size)
})

// 状态标签类型
function statusTagType(status) {
  switch (status) {
    case '正常': return 'success'
    case '迟到': return 'warning'
    case '早退': return 'danger'
    case '缺勤': return 'info'
    case '请假': return 'primary'
    default: return ''
  }
}

function normalizeMonthRows(list) {
  if (!Array.isArray(list)) return []
  const rows = []
  list.forEach(item => {
    const base = normalizeRows([item])[0]
    if (!base) return
    const date = base.date || item.attend_date || ''
    const common = { ...base, date }
    if (item.amTime) {
      const amStatus = resolveStatus(item.amStatusKey ?? item.am_status_key ?? item.amStatusName ?? item.am_status_name ?? base.status)
      rows.push({ ...common, time: displayTime(item.amTime), type: '上班', typeId: 8, status: amStatus.text, statusTag: amStatus.tag })
    }
    if (item.pmTime) {
      const pmStatus = resolveStatus(item.pmStatusKey ?? item.pm_status_key ?? item.pmStatusName ?? item.pm_status_name ?? base.status)
      rows.push({ ...common, time: displayTime(item.pmTime), type: '下班', typeId: 9, status: pmStatus.text, statusTag: pmStatus.tag })
    }
    if (!item.amTime && !item.pmTime) rows.push(common)
  })
  return rows
}

async function loadAttendanceSetting() {
  try {
    const data = await attendanceSettingApi()
    const next = {
      workStartTime: data?.workStartTime || '09:00',
      workEndTime: data?.workEndTime || '18:00',
      workDays: data?.workDays || '1,2,3,4,5',
      enabled: Number(data?.enabled ?? 1) === 1,
      checkInStartTime: data?.checkInStartTime || '07:00',
      checkOutStartTime: data?.checkOutStartTime || '18:00',
      lateThresholdTime: data?.lateThresholdTime || '09:00',
      earlyLeaveThresholdTime: data?.earlyLeaveThresholdTime || '18:00',
      ruleTip: data?.ruleTip || '',
      // 打卡范围说明由后端按管理员配置推导，前端只展示
      locationTip: data?.locationTip || '',
      // 人脸开关必须透传，否则员工端永远看不到"立即录入"入口；统一透传 0/1 数字
      faceEnabled: Number(data?.faceEnabled ?? 0),
      faceLivenessEnabled: Number(data?.faceLivenessEnabled ?? 1),
      faceRequireEnroll: Number(data?.faceRequireEnroll ?? 0)
    }
    attendanceSetting.value = next
  } catch (error) {
    ElMessage.error(error?.message || '上下班时间加载失败')
  }
}

function displayTime(value) {
  const text = String(value || '')
  if (text.includes(' ')) return text.slice(text.lastIndexOf(' ') + 1, text.lastIndexOf(' ') + 9)
  return text.length > 8 ? text.slice(0, 8) : text
}

function resetTodayStatus() {
  attendStatus.value = { onDuty: false, offDuty: false, onDutyTime: '', offDutyTime: '' }
}

function syncTodayStatus(rows) {
  resetTodayStatus()
  if (searchForm.value.month !== currentMonth) return
  const todayRows = rows.filter(row => String(row.date).slice(0, 10) === today.value)
  const onDuty = todayRows.find(row => row.typeId === 8)
  const offDuty = todayRows.find(row => row.typeId === 9)
  if (onDuty) { attendStatus.value.onDuty = true; attendStatus.value.onDutyTime = onDuty.time || '' }
  if (offDuty) { attendStatus.value.offDuty = true; attendStatus.value.offDutyTime = offDuty.time || '' }
  const latestIp = todayRows.find(row => row.ip)?.ip
  if (latestIp) currentIp.value = latestIp
}

// 定位失败原因文案
const LOCATION_FAIL_TEXT = {
  unsupported: '当前环境不支持定位（需 HTTPS 或 localhost）',
  denied: '定位权限被拒绝',
  unavailable: '无法获取定位信息',
  timeout: '定位超时'
}

/**
 * 浏览器原生定位。拿不到就返回 { ok: false, reason }，由后端按"未校验"放行并记备注，
 * 不在这里拦死——PC 没有 GPS、非 HTTPS 环境下浏览器直接禁用定位。
 */
function getGeoLocation() {
  return new Promise((resolve) => {
    if (!window.isSecureContext || !navigator.geolocation) {
      return resolve({ ok: false, reason: 'unsupported' })
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => resolve({
        ok: true,
        latitude: pos.coords.latitude,
        longitude: pos.coords.longitude,
        accuracy: pos.coords.accuracy
      }),
      (err) => resolve({
        ok: false,
        reason: err?.code === 1 ? 'denied' : err?.code === 3 ? 'timeout' : 'unavailable'
      }),
      { enableHighAccuracy: true, timeout: 10000, maximumAge: 60000 }
    )
  })
}

// 打卡操作
async function handleAttend(typeId) {
  // 人脸校验排在定位前面：先把这一次的人脸特征采下来，由后端和底库比对，
  // 通过之后才继续后面的定位和落库
  let face = null
  punching.value = typeId
  punchStage.value = '正在准备打卡…'
  if (faceEnabled.value) {
    if (!faceEnrolled.value) {
      if (faceRequireEnroll.value) {
        // 必须录脸：直接把用户带到录入流程，加载态一直保持到录入完成并自动续上打卡，
        // 而不是让后端拒绝后用户找不到入口
        pendingPunchAfterEnroll.value = typeId
        punchStage.value = '等待完成人脸录入…'
        ElMessage.warning('考勤规则要求人脸打卡，请先完成人脸录入')
        openFaceEnroll()
        return
      }
      ElMessage.warning('尚未录入人脸，本次不做人脸校验')
    } else {
      punchStage.value = '请正对摄像头完成刷脸…'
      face = await waitForFace()
      if (!face) {
        stopPunching()
        return
      }
    }
  }
  await submitAttend(typeId, face)
  stopPunching()
}

async function submitAttend(typeId, face) {
  const label = typeId === 8 ? '上班' : '下班'
  try {
    punchStage.value = face ? '正在获取定位…' : '正在准备打卡…'
    const location = await getGeoLocation()
    punchStage.value = face ? '正在校验人脸与位置…' : '正在提交打卡…'
    const payload = { userId: currentUserId.value, typeId }
    if (location.ok) {
      payload.latitude = location.latitude
      payload.longitude = location.longitude
      payload.accuracy = location.accuracy
    }
    if (face) {
      payload.descriptorBase64 = face.descriptorBase64
      payload.liveness = face.liveness
      payload.quality = face.quality
    }
    // silent：错误提示由本函数统一弹，避免拦截器重复弹两次
    const result = await attendApi(payload, { silent: true })
    if (result?.repeat) {
      ElMessage.warning(result.message || `今日${label}已打卡`)
    } else if (result?.locationVerified) {
      ElMessage.success(`${label}打卡成功！${result.locationNote || ''}`)
    } else if (result?.locationEnabled) {
      ElMessage.warning(`${label}打卡成功，但${LOCATION_FAIL_TEXT[location.reason] || '未获取到定位'}，已标记为未校验`)
    } else {
      ElMessage.success(`${label}打卡成功！`)
    }
    if (result?.locationEnabled) {
      locationText.value = result.locationVerified
        ? `已校验 · ${result.locationName || '公司'} ${result.distanceMeters ?? 0}m`
        : `未校验 · ${LOCATION_FAIL_TEXT[location.reason] || '无定位'}`
    }
    if (result?.faceEnabled) {
      faceResultText.value = result.faceVerified
        ? `已校验 · 相似度 ${result.faceSimilarity ?? '-'}`
        : `未通过 · ${result.faceNote || '未做人脸校验'}`
    }
    await loadMonthAttends()
  } catch (e) {
    // 打卡失败时绝不清空本地状态（那会把"已打上班卡"误显示成"未打卡"），
    // 改为从服务器重新同步今日真实打卡情况
    await loadMonthAttends()
    ElMessage.error(e?.message || '打卡失败，请检查后端服务和数据库连接')
  }
}

// 加载月度考勤
async function loadMonthAttends() {
  if (!searchForm.value.month) return
  const [year, month] = searchForm.value.month.split('-')
  try {
    const [records, stats] = await Promise.all([
      monthAttendsApi(currentUserId.value, year, month),
      monthAttendStatsApi(currentUserId.value, year, month)
    ])
    const rawRows = Array.isArray(records) ? records : (records?.records || [])
    attendList.value = normalizeMonthRows(rawRows)
    monthStat.value = {
      normal: Number(stats?.normalCount ?? 0),
      late: Number(stats?.lateCount ?? 0),
      early: Number(stats?.earlyLeaveCount ?? 0),
      absent: Number(stats?.missingCount ?? 0),
      leave: Number(stats?.leaveDays ?? 0),
      leaveDays: Number(stats?.leaveDays ?? 0),
      paidLeaveDays: Number(stats?.paidLeaveDays ?? 0),
      unpaidLeaveDays: Number(stats?.unpaidLeaveDays ?? 0),
      leaveDetails: Array.isArray(stats?.leaveDetails) ? stats.leaveDetails : []
    }
    syncTodayStatus(attendList.value)
  } catch (error) {
    attendList.value = []
    monthStat.value = { normal: 0, late: 0, early: 0, absent: 0, leave: 0, leaveDays: 0, paidLeaveDays: 0, unpaidLeaveDays: 0, leaveDetails: [] }
    if (searchForm.value.month === currentMonth) resetTodayStatus()
    ElMessage.error(error?.message || '考勤数据加载失败，请检查后端服务和数据库连接')
  }
}

function handleChartClick(params) {
  if (params?.name === '请假') leaveDialogVisible.value = true
}

// ECharts 配置
const chartOption = computed(() => {
  const total = monthStat.value.normal + monthStat.value.late + monthStat.value.early + monthStat.value.absent + monthStat.value.leave
  return {
    color: ['#2878F0', '#20BFA3', '#F39B4A', '#F06B86', '#8B7CF6'],
    tooltip: {
      trigger: 'item',
      formatter: params => `<div style="font-weight:600;margin-bottom:4px">${params.name}</div><span style="display:inline-block;width:8px;height:8px;border-radius:50%;background:${params.color};margin-right:6px"></span>${params.value} ${params.name === '请假' ? '天' : '次'}（${params.percent}%）<div style="color:#9AA7BB;margin-top:4px">${params.name === '请假' ? '点击查看带薪/无薪明细' : ''}</div>`
    },
    legend: {
      bottom: 2,
      left: 'center',
      itemWidth: 9,
      itemHeight: 9,
      itemGap: 16,
      icon: 'circle',
      textStyle: { color: '#71809A', fontSize: 12 }
    },
    graphic: [
      { type: 'text', left: 'center', top: '34%', style: { text: String(total), fill: '#1D2B4D', fontSize: 28, fontWeight: 700, textAlign: 'center' } },
      { type: 'text', left: 'center', top: '51%', style: { text: '累计打卡', fill: '#9AA7BB', fontSize: 12, textAlign: 'center' } }
    ],
    series: [{
      name: '打卡统计',
      type: 'pie',
      radius: ['52%', '74%'],
      center: ['50%', '43%'],
      startAngle: 90,
      avoidLabelOverlap: true,
      selectedMode: false,
      itemStyle: { borderColor: '#fff', borderWidth: 4, borderRadius: 7 },
      label: { show: false },
      emphasis: { scale: true, scaleSize: 7, itemStyle: { shadowBlur: 16, shadowColor: 'rgba(39, 74, 125, .16)' } },
      animationType: 'expansion',
      animationDuration: 850,
      animationDurationUpdate: 650,
      data: [
        { value: monthStat.value.normal, name: '正常' },
        { value: monthStat.value.late, name: '迟到' },
        { value: monthStat.value.early, name: '早退' },
        { value: monthStat.value.absent, name: '缺勤' },
        { value: monthStat.value.leave, name: '请假' }
      ]
    }]
  }
})

const trendOption = computed(() => {
  const days = []
  const normal = []
  const exception = []
  const leave = []
  const base = new Date(now.getFullYear(), now.getMonth(), now.getDate())
  for (let i = 6; i >= 0; i--) {
    const d = new Date(base)
    d.setDate(base.getDate() - i)
    const key = formatDate(d)
    const rows = attendList.value.filter(row => String(row.date).slice(0, 10) === key)
    days.push(`${d.getMonth() + 1}/${d.getDate()}`)
    normal.push(rows.filter(row => row.status === '正常').length)
    exception.push(rows.filter(row => row.status !== '正常' && row.status !== '请假').length)
    leave.push(rows.filter(row => row.status === '请假').length)
  }
  return {
    color: ['#2878f0', '#f2a33a', '#8b7cf6'],
    tooltip: { trigger: 'axis' },
    legend: { top: 0, right: 0, itemWidth: 9, itemHeight: 9, textStyle: { color: '#71809a', fontSize: 12 } },
    grid: { left: 4, right: 8, top: 38, bottom: 4, containLabel: true },
    xAxis: { type: 'category', data: days, axisLine: { lineStyle: { color: '#dce5f2' } }, axisTick: { show: false }, axisLabel: { color: '#8b98ae' } },
    yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: '#eef2f8' } }, axisLabel: { color: '#8b98ae' }, axisLine: { show: false }, axisTick: { show: false } },
    series: [
      { name: '正常', type: 'bar', barMaxWidth: 18, data: normal, itemStyle: { borderRadius: [5, 5, 0, 0] }, animationDuration: 700 },
      { name: '异常', type: 'line', smooth: true, symbol: 'circle', symbolSize: 7, data: exception, lineStyle: { width: 3 }, itemStyle: { borderWidth: 2, borderColor: '#fff' }, animationDuration: 900 },
      { name: '请假', type: 'bar', barMaxWidth: 18, data: leave, itemStyle: { borderRadius: [5, 5, 0, 0] }, animationDuration: 700 }
    ]
  }
})

onMounted(() => {
  timer = setInterval(() => {
    const d = new Date()
    currentTime.value = formatTime(d)
  }, 1000)
  loadAttendanceSetting()
  loadMonthAttends()
})

onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
})
</script>

<style scoped lang="scss">
/* 与首页同源：去掉每一块的外壳（底色 / 边框 / 圆角 / 投影），
   只用 1px 分隔线 + 大留白分块；类名避开 .surface / .chart-panel，
   它们会被 styles/index.scss 里的深色主题 !important 把底色强加回来。 */
.attendance-workbench { max-width: 1560px; margin: 0 auto; color: var(--oa-text); }
.attendance-hero { min-height: 188px; position: relative; overflow: hidden; display: flex; align-items: center; justify-content: space-between; gap: 24px; padding: 26px 4px 24px; border-bottom: 1px solid var(--oa-border); }
.hero-copy { position: relative; z-index: 1; min-width: 0; }
.eyebrow, .section-kicker { margin: 0; color: var(--oa-primary); font-size: 11px; font-weight: 700; letter-spacing: 1.1px; }
.hero-copy h1 { margin: 8px 0 6px; color: var(--oa-text); font-size: 27px; line-height: 1.25; }
.hero-copy p:not(.eyebrow) { margin: 0; color: var(--oa-muted); font-size: 14px; }
.hero-meta { display: flex; flex-wrap: wrap; gap: 18px; margin-top: 20px; color: var(--oa-muted); font-size: 12px; }
.hero-meta span { display: inline-flex; align-items: center; gap: 5px; }
/* 圆形表盘：盘面配色全部走 var(--dial-*)，各主题在 styles/index.scss 里覆盖 */
.hero-dial { position: relative; flex: none; width: 180px; height: 180px; display: grid; place-items: center; border: 1px solid var(--dial-border); border-radius: 50%; background: var(--dial-bg); box-shadow: var(--dial-shadow); overflow: hidden; font-variant-numeric: tabular-nums; font-feature-settings: 'tnum' 1; }
/* 中心放射光束：60 条细光线（与刻度同源），越往外越淡 */
.dial-beams { position: absolute; inset: 0; border-radius: 50%; pointer-events: none; background: repeating-conic-gradient(from 0deg at 50% 64%, color-mix(in srgb, var(--dial-accent) var(--dial-beam-alpha), transparent) 0deg .7deg, transparent .7deg 6deg); -webkit-mask-image: radial-gradient(circle at 50% 64%, rgba(0, 0, 0, 1) 2%, rgba(0, 0, 0, .62) 30%, transparent 72%); mask-image: radial-gradient(circle at 50% 64%, rgba(0, 0, 0, 1) 2%, rgba(0, 0, 0, .62) 30%, transparent 72%); }
/* 中心光晕：缓慢呼吸，给盘面一点动态 */
.dial-glow { position: absolute; left: 50%; top: 64%; width: 104px; height: 104px; margin: -52px 0 0 -52px; border-radius: 50%; pointer-events: none; background: radial-gradient(circle, color-mix(in srgb, var(--dial-accent) var(--dial-glow-alpha), transparent) 0%, color-mix(in srgb, var(--dial-accent) calc(var(--dial-glow-alpha) * .4), transparent) 30%, transparent 66%); animation: dialBreathe 3.6s ease-in-out infinite; }
.dial-ticks { position: absolute; inset: 0; }
.dial-ticks i { position: absolute; top: 50%; left: 50%; width: 2px; height: 2px; margin: -1px 0 0 -1px; border-radius: 50%; background: var(--dial-tick); transform: rotate(var(--angle)) translateY(-83px); }
.dial-ticks i.major { width: 3px; height: 10px; margin: -5px 0 0 -1.5px; border-radius: 1px; background: var(--dial-tick-major); transform: rotate(var(--angle)) translateY(-85px); }
/* 秒针红点：绕圆心一圈 = 60 秒 */
.dial-second { position: absolute; top: 50%; left: 50%; width: 7px; height: 7px; margin: -3.5px 0 0 -3.5px; border-radius: 50%; background: var(--dial-accent); box-shadow: 0 0 9px color-mix(in srgb, var(--dial-accent) 85%, transparent); transform: rotate(var(--angle)) translateY(-80px); }
/* 盘面 6 点方向的固定标记点 */
.dial-mark { position: absolute; left: 50%; top: 50%; width: 5px; height: 5px; margin: -2.5px 0 0 -2.5px; border-radius: 50%; background: var(--dial-accent); box-shadow: 0 0 7px color-mix(in srgb, var(--dial-accent) 80%, transparent); transform: translateY(72px); }
.dial-face { position: relative; z-index: 1; display: grid; justify-items: center; gap: 5px; text-align: center; }
.dial-stats { display: flex; align-items: center; gap: 8px; margin-top: 3px; }
.dial-stat { min-width: 46px; display: grid; justify-items: center; gap: 4px; }
.dial-label { color: var(--dial-label); font-size: 8.5px; font-weight: 600; letter-spacing: 1.2px; }
.dial-divider { width: 1px; height: 28px; background: var(--dial-divider); }
@keyframes dialBreathe { 0%, 100% { opacity: .78; transform: scale(.96); } 50% { opacity: 1; transform: scale(1.05); } }

.sr-only { position: absolute; width: 1px; height: 1px; margin: -1px; padding: 0; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; border: 0; }

/* 点阵模块：--dot-size 控制圆点大小，--cols 由数据决定（数字 5 列、冒号 3 列） */
.matrix-line { display: flex; align-items: flex-end; gap: calc(var(--dot-size) * 1.15); }
.matrix-glyph { display: grid; grid-template-columns: repeat(var(--cols, 5), var(--dot-size)); grid-auto-rows: var(--dot-size); gap: calc(var(--dot-size) * .5); }
.matrix-glyph i { width: var(--dot-size); height: var(--dot-size); border-radius: 50%; background: var(--dot-off); transition: background .28s ease; }
.matrix-glyph i.on { background: var(--dot-on); }
.matrix-stamp { --dot-size: 1.5px; --dot-on: var(--dial-dim); --dot-off: var(--dial-off); }
.matrix-time { --dot-size: 3.2px; --dot-on: var(--dial-on); --dot-off: var(--dial-off); }
.matrix-meridiem { --dot-size: 1.9px; --dot-on: var(--dial-accent); --dot-off: color-mix(in srgb, var(--dial-accent) 20%, transparent); }
.matrix-stat { --dot-size: 1.6px; --dot-on: var(--dial-on); --dot-off: var(--dial-off); }

.q-panel { background: transparent; border: 0; border-radius: 0; box-shadow: none; }
.main-grid { display: grid; grid-template-columns: minmax(0, 1.45fr) minmax(340px, .85fr); column-gap: 68px; }
.analytics-grid { display: grid; grid-template-columns: minmax(0, 1.45fr) minmax(300px, .85fr); column-gap: 68px; }
/* 板块之间：大留白 + 每块底部一条横线；底线画在整个板块容器上，
   左右两栏共享同一条，不在栏间隙断开 */
.main-grid, .analytics-grid { margin-top: 32px; border-bottom: 1px solid var(--oa-border); }
.records-panel { margin-top: 32px; }
.main-grid > *, .analytics-grid > * { position: relative; padding-bottom: 14px; }
/* 分栏竖线画在两列正中：no-shell 会把面板左右内距清零，所以间距交给 column-gap */
.main-grid > * + *::before, .analytics-grid > * + *::before { content: ''; position: absolute; left: -34px; top: 0; bottom: 14px; width: 1px; background: var(--oa-border); }
.section-heading, .records-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 14px; }.section-heading h2, .records-toolbar h2 { margin: 4px 0 0; color: var(--oa-text); font-size: 17px; }.section-heading > span, .chart-caption, .records-toolbar > div > span { color: var(--oa-muted); font-size: 12px; }
.status-dot { display: inline-flex; align-items: center; gap: 6px; color: var(--oa-muted); font-size: 12px; }.status-dot i { width: 7px; height: 7px; border-radius: 50%; background: var(--oa-border); }.status-dot.active { color: #18aa8a; }.status-dot.active i { background: #18aa8a; box-shadow: 0 0 0 4px #e7f8f3; }
.schedule-strip { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; margin-top: 20px; padding: 13px 0; border-top: 1px solid var(--oa-border); border-bottom: 1px solid var(--oa-border); background: transparent; }.schedule-strip div { display: grid; grid-template-columns: auto 1fr; align-items: center; column-gap: 7px; }.schedule-strip .el-icon { grid-row: span 2; color: #2878f0; font-size: 18px; }.schedule-strip div:nth-child(2) .el-icon { color: #e79a24; }.schedule-strip div:nth-child(3) .el-icon { color: #18aa8a; }.schedule-strip span { color: var(--oa-muted); font-size: 11px; }.schedule-strip b { color: var(--oa-text); font-size: 14px; font-weight: 650; }
.punch-actions { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; margin-top: 18px; }.punch-button { min-height: 72px; display: flex; align-items: center; gap: 12px; padding: 12px 16px; border: 1px solid transparent; border-radius: 4px; text-align: left; cursor: pointer; transition: transform .18s ease, box-shadow .18s ease, opacity .18s ease; }.punch-button:hover:not(:disabled) { transform: translateY(-2px); box-shadow: 0 8px 18px rgba(44, 100, 180, .12); }.punch-button:disabled { cursor: not-allowed; opacity: .72; }.punch-button-icon { width: 38px; height: 38px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 4px; font-size: 19px; }.punch-button b, .punch-button small { display: block; }.punch-button b { font-size: 14px; }.punch-button small { margin-top: 4px; font-size: 11px; }.punch-button.on-duty { border-color: #ccefe4; background: #f0fbf7; color: #157e69; }.punch-button.on-duty .punch-button-icon { background: #d5f4e9; color: #18aa8a; }.punch-button.off-duty { border-color: #d5e4ff; background: #f3f7ff; color: #275da8; }.punch-button.off-duty .punch-button-icon { background: #dfeaff; color: #2878f0; }.punch-button.done { background: #f6f8fb; border-color: #e4eaf1; color: #78879b; }.punch-button.done .punch-button-icon { background: #e9eef4; color: #8290a4; }
.location-note { display: flex; align-items: center; gap: 7px; margin: 13px 0 0; padding: 9px 0; border-bottom: 1px dashed var(--oa-border); color: var(--oa-muted); font-size: 11.5px; }.location-note .el-icon { color: var(--oa-primary); }
.network-note { display: flex; align-items: center; gap: 6px; margin-top: 15px; color: var(--oa-muted); font-size: 11px; }.network-note span { margin-left: auto; color: var(--oa-muted); }
.face-entry { margin-top: 13px; padding: 12px 0 2px; border-top: 1px solid var(--oa-border); background: transparent; }.face-entry.alert { border-top-color: #f0c9b2; }.face-entry-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; }.face-entry-title { display: inline-flex; align-items: center; gap: 6px; color: var(--oa-text); font-size: 12.5px; }.face-entry-title .el-icon { color: var(--oa-primary); }.face-entry.alert .face-entry-title .el-icon { color: #e07a45; }.face-entry-desc { margin: 7px 0 10px; color: var(--oa-muted); font-size: 11.5px; line-height: 1.6; }.face-entry-btn { display: inline-flex; align-items: center; gap: 5px; }
.punch-button.loading { position: relative; opacity: .92; }.spin-icon { animation: oa-spin .8s linear infinite; }@keyframes oa-spin { from { transform: rotate(0deg); } to { transform: rotate(360deg); } }
.stat-chart, .trend-chart { height: 276px; margin-top: 8px; }.quick-panel { min-height: 300px; }.service-link { width: 100%; display: flex; align-items: center; gap: 11px; margin-top: 15px; padding: 11px 0; border: 0; border-bottom: 1px solid var(--oa-border); background: transparent; color: inherit; text-align: left; cursor: pointer; }.service-link > span:nth-child(2) { flex: 1; display: grid; gap: 3px; }.service-link b { color: var(--oa-text); font-size: 13px; }.service-link small { color: var(--oa-muted); font-size: 11px; }.service-link > .el-icon { color: var(--oa-muted); }.service-icon { width: 34px; height: 34px; display: grid; place-items: center; border-radius: 12px; font-size: 17px; }.service-icon.blue { color: #2878f0; background: #eaf2ff; }.service-icon.mint { color: #18aa8a; background: #e7f8f3; }.service-link:hover b { color: var(--oa-primary); }.attendance-tip { display: flex; gap: 8px; margin-top: 21px; padding: 11px 0; border-top: 1px solid var(--oa-border); background: transparent; color: #97702d; font-size: 11px; line-height: 1.5; }.attendance-tip .el-icon { flex: 0 0 auto; margin-top: 2px; }
.schedule-settings { margin-top: 18px; padding-top: 16px; border-top: 1px solid #edf1f6; }.settings-title { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 12px; }.settings-title > span { display: inline-flex; align-items: center; gap: 6px; color: #445572; font-size: 13px; font-weight: 650; }.settings-title > span .el-icon { color: #2878f0; }.settings-title small { color: #9aa7bb; font-size: 11px; }.settings-fields { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }.settings-fields label { min-width: 0; display: grid; gap: 6px; color: #71809a; font-size: 11px; }.settings-fields :deep(.el-select) { width: 100%; }.save-setting-button { width: 100%; margin-top: 11px; }
.records-panel { margin-top: 32px; padding-bottom: 14px; border-bottom: 1px solid var(--oa-border); }.records-toolbar { margin-bottom: 17px; }.records-toolbar > div { display: grid; gap: 2px; }.records-toolbar h2 { margin-bottom: 3px; }.month-search { display: flex; align-items: center; gap: 8px; }.month-search :deep(.el-form-item) { margin: 0; }.search-button { min-width: 78px; }.type-label { display: inline-flex; align-items: center; gap: 5px; font-size: 13px; }.type-label.on { color: #18aa8a; }.type-label.off { color: #2878f0; }.records-pagination { margin-top: 16px; }
/* 入场节奏与首页同一套 */
@keyframes panel-rise { from { opacity: 0; translate: 0 16px; } to { opacity: 1; translate: 0 0; } }
@keyframes item-rise { from { opacity: 0; translate: 0 10px; scale: .96; } to { opacity: 1; translate: 0 0; scale: 1; } }
.attendance-hero { animation: panel-rise .62s cubic-bezier(.22, .68, .36, 1) both; }
.main-grid { animation: panel-rise .6s cubic-bezier(.22, .68, .36, 1) both; animation-delay: .1s; }
.analytics-grid { animation: panel-rise .6s cubic-bezier(.22, .68, .36, 1) both; animation-delay: .2s; }
.records-panel { animation: panel-rise .6s cubic-bezier(.22, .68, .36, 1) both; animation-delay: .28s; }
.punch-button { animation: item-rise .5s cubic-bezier(.34, 1.2, .64, 1) both; }
.punch-button:nth-child(2) { animation-delay: .06s; }
.service-link { animation: item-rise .5s cubic-bezier(.22, .68, .36, 1) both; }
.service-link:nth-child(2) { animation-delay: .1s; }
.service-link:nth-child(3) { animation-delay: .16s; }

@media (max-width: 1100px) {
  .main-grid, .analytics-grid { grid-template-columns: 1fr; column-gap: 0; }
  .main-grid > * + *, .analytics-grid > * + * { margin-top: 28px; }
  .main-grid > * + *::before, .analytics-grid > * + *::before { display: none; }
}
@media (max-width: 820px) { .attendance-hero { flex-direction: column; align-items: flex-start; gap: 16px; padding: 26px 4px; }.hero-dial { width: 164px; height: 164px; align-self: center; }.dial-ticks i { transform: rotate(var(--angle)) translateY(-76px); }.dial-ticks i.major { transform: rotate(var(--angle)) translateY(-77px); }.dial-second { transform: rotate(var(--angle)) translateY(-73px); }.dial-mark { transform: translateY(66px); }.matrix-time { --dot-size: 2.95px; }.matrix-meridiem { --dot-size: 1.7px; }.matrix-stat { --dot-size: 1.45px; }.dial-stat { min-width: 42px; }.records-toolbar { align-items: flex-start; flex-direction: column; }.month-search { width: 100%; }.month-search .el-date-editor { flex: 1; }.schedule-strip { grid-template-columns: 1fr; }.punch-actions { grid-template-columns: 1fr; } }
@media (max-width: 560px) { .records-panel { overflow-x: auto; -webkit-overflow-scrolling: touch; } .attendance-hero { display: block; padding: 20px 4px 24px; }.hero-dial { width: 150px; height: 150px; margin: 16px auto 2px; }.dial-ticks i { transform: rotate(var(--angle)) translateY(-69px); }.dial-ticks i.major { transform: rotate(var(--angle)) translateY(-71px); }.dial-second { transform: rotate(var(--angle)) translateY(-67px); }.dial-mark { transform: translateY(60px); }.matrix-time { --dot-size: 2.7px; }.matrix-stamp { --dot-size: 1.25px; }.matrix-meridiem { --dot-size: 1.6px; }.matrix-stat { --dot-size: 1.35px; }.dial-stats { gap: 8px; }.dial-stat { min-width: 40px; }.network-note span { display: none; }.settings-fields { grid-template-columns: 1fr; } }
/* 时钟每秒更新，尊重系统的"减少动态效果"偏好 */
@media (prefers-reduced-motion: reduce) {
  .hero-dial *, .dial-glow { animation: none !important; transition: none !important; }
  .attendance-hero, .main-grid, .analytics-grid, .records-panel, .punch-button, .service-link { animation: none !important; opacity: 1; translate: none; scale: none; }
}
.chart-hint { margin: 2px 0 0; text-align: center; color: #9AA7BB; font-size: 11px; }
.leave-cell { color: #6C4FD6; font-size: 12px; }
.muted { color: #B7C1D1; }
.leave-summary { margin-top: 12px; padding-top: 10px; border-top: 1px solid var(--oa-border); color: #445572; font-size: 12px; text-align: center; }
.paid-badge { display: inline-block; padding: 2px 8px; border-radius: 4px; font-size: 12px; }
.paid-badge.paid { color: #18aa8a; background: #e7f8f3; }
.paid-badge.unpaid { color: #e07a45; background: #fdf1e9; }
</style>
