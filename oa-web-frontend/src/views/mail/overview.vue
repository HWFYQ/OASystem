<template>
  <div class="page-container mail-overview">
    <div class="overview-head">
      <div>
        <h2>邮件概览</h2>
        <p>查看当前邮箱的邮件收发情况</p>
      </div>
      <el-button :icon="Refresh" @click="loadData">刷新数据</el-button>
    </div>

    <div class="metrics-grid" v-loading="loading">
      <div v-for="item in metrics" :key="item.key" class="metric-item" :style="{ '--metric-color': item.color }">
        <div class="metric-icon"><el-icon><component :is="item.icon" /></el-icon></div>
        <div>
          <div class="metric-label">{{ item.label }}</div>
          <strong>{{ item.value }}</strong>
        </div>
      </div>
    </div>

    <div class="charts-grid">
      <section class="chart-panel">
        <div class="panel-title"><span>邮件分类</span><small>按当前状态统计</small></div>
        <div ref="statusChartRef" class="chart"></div>
      </section>
      <section class="chart-panel">
        <div class="panel-title"><span>最近邮件</span><small>最近 7 天收发量</small></div>
        <div ref="trendChartRef" class="chart"></div>
      </section>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import { DataAnalysis, Delete, Message, Promotion, Refresh, Star } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { useSystemSettingsStore } from '@/stores/settings'
import { chartTheme } from '@/styles/chartTheme'
import { mailStatsApi } from '@/api/mail'

const userStore = useUserStore()
const settingsStore = useSystemSettingsStore()
const chartPalette = computed(() => settingsStore.theme === 'light' ? null : chartTheme(settingsStore.theme))
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)
const loading = ref(false)
const counts = ref({ inbox: 0, sent: 0, starred: 0, deleted: 0 })
// 近7天趋势由后端统计：{ date, inbox, sent }
const trend = ref([])
const statusChartRef = ref(null)
const trendChartRef = ref(null)
let statusChart
let trendChart

const metrics = computed(() => [
  { key: 'inbox', label: '收件箱', value: counts.value.inbox, color: chartPalette.value?.colors[0] || '#368bff', icon: Message },
  { key: 'sent', label: '已发送', value: counts.value.sent, color: chartPalette.value?.colors[1] || '#18b99a', icon: Promotion },
  { key: 'starred', label: '星标邮件', value: counts.value.starred, color: chartPalette.value?.colors[2] || '#f0a72d', icon: Star },
  { key: 'deleted', label: '已删除', value: counts.value.deleted, color: chartPalette.value?.colors[3] || '#ef6b73', icon: Delete }
])

// 后端返回的日期是 yyyy-MM-dd，这里只做展示格式转换
const dayLabel = value => {
  if (!value) return ''
  const [month, day] = String(value).split('-').slice(1)
  return `${Number(month)}/${Number(day)}`
}

const renderCharts = () => {
  if (!statusChartRef.value || !trendChartRef.value) return
  statusChart ||= echarts.init(statusChartRef.value)
  trendChart ||= echarts.init(trendChartRef.value)
  const theme = chartPalette.value
  const palette = theme?.colors || ['#368bff', '#18b99a', '#f0a72d', '#ef6b73']
  statusChart.setOption({
    tooltip: { trigger: 'item', ...(theme && { backgroundColor: theme.surface, textStyle: { color: theme.text } }) },
    color: palette,
    series: [{
      type: 'pie', radius: ['52%', '76%'], center: ['50%', '52%'],
      label: { formatter: '{b}\n{c}', fontSize: 13, lineHeight: 19, ...(theme && { color: theme.text }) },
      data: metrics.value.map(metric => ({ name: metric.label, value: metric.value }))
    }]
  })
  // 趋势数据由后端统计，前端只做渲染
  const labels = trend.value.map(row => dayLabel(row.date))
  const inbox = trend.value.map(row => Number(row.inbox || 0))
  const sent = trend.value.map(row => Number(row.sent || 0))
  trendChart.setOption({
    tooltip: { trigger: 'axis', ...(theme && { backgroundColor: theme.surface, textStyle: { color: theme.text } }) },
    legend: { data: ['收到', '发送'], right: 8, ...(theme && { textStyle: { color: theme.muted } }) },
    grid: { left: 38, right: 18, top: 48, bottom: 28 },
    xAxis: { type: 'category', boundaryGap: false, data: labels, axisLine: { lineStyle: { color: theme?.line || '#dbe5f0' } }, ...(theme && { axisLabel: { color: theme.muted } }) },
    yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: theme?.line || '#edf2f7' } }, ...(theme && { axisLabel: { color: theme.muted } }) },
    series: [
      { name: '收到', type: 'line', smooth: true, symbolSize: 7, data: inbox, lineStyle: { color: theme?.colors[0] || '#368bff' }, itemStyle: { color: theme?.colors[0] || '#368bff' }, areaStyle: { color: theme ? `${theme.colors[0]}20` : 'rgba(54,139,255,.12)' } },
      { name: '发送', type: 'line', smooth: true, symbolSize: 7, data: sent, lineStyle: { color: theme?.colors[1] || '#18b99a' }, itemStyle: { color: theme?.colors[1] || '#18b99a' }, areaStyle: { color: theme ? `${theme.colors[1]}20` : 'rgba(24,185,154,.10)' } }
    ]
  })
}

const resizeCharts = () => { statusChart?.resize(); trendChart?.resize() }
const loadData = async () => {
  loading.value = true
  try {
    // 各文件夹数量与近7天趋势全部由后端统计
    const res = await mailStatsApi(currentUserId.value)
    counts.value = {
      inbox: Number(res?.inbox || 0),
      sent: Number(res?.sent || 0),
      starred: Number(res?.starred || 0),
      deleted: Number(res?.deleted || 0)
    }
    trend.value = Array.isArray(res?.trend) ? res.trend : []
    await nextTick()
    renderCharts()
  } catch (_) {
    ElMessage.error('邮件统计数据加载失败')
  } finally {
    loading.value = false
  }
}

onMounted(() => { loadData(); window.addEventListener('resize', resizeCharts) })
watch(() => settingsStore.theme, () => { if (statusChart && trendChart) renderCharts() })
onBeforeUnmount(() => { window.removeEventListener('resize', resizeCharts); statusChart?.dispose(); trendChart?.dispose() })
</script>

<style scoped lang="scss">
.overview-head { display:flex; align-items:center; justify-content:space-between; margin:4px 0 20px; }
.overview-head h2 { margin:0 0 6px; font-size:21px; color:#263852; }
.overview-head p { margin:0; color:#8795aa; font-size:13px; }
.metrics-grid { display:grid; grid-template-columns:repeat(4,minmax(150px,1fr)); gap:0 20px; margin-bottom:28px; }
.metric-item { min-height:110px; display:flex; align-items:center; gap:14px; padding:20px 0; background:transparent; border:0; box-shadow:none; }
.metric-icon { width:42px; height:42px; display:grid; place-items:center; background:color-mix(in srgb, var(--metric-color) 12%, white); color:var(--metric-color); font-size:21px; border-radius:6px; }
.metric-label { color:#718199; font-size:13px; margin-bottom:7px; }
.metric-item strong { color:#263852; font-size:27px; }
.charts-grid { display:grid; grid-template-columns:1fr 1.25fr; gap:16px; }
.chart-panel { min-height:360px; background:transparent; border:0; padding:24px 0 0; }
.panel-title { display:flex; align-items:baseline; gap:9px; color:#30435e; font-size:15px; font-weight:600; }
.panel-title small { color:#9aa8ba; font-size:12px; font-weight:400; }
.chart { height:310px; }
@media (max-width:900px) { .metrics-grid { grid-template-columns:repeat(2,1fr); } .charts-grid { grid-template-columns:1fr; } }
</style>
