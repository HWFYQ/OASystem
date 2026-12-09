<!--
  问答内嵌图表组件：AI 回答里需要"看图"时（如各部门待办量对比）由后端下发 chart 结构，
  前端只把 chart 翻译成 ECharts option，不做任何取数。
  chart 约定：{ title, kind: 'bar' | 'pie', categories?, series?: [{name,data}], data?: [{name,value}] }
-->
<template>
  <div class="ai-chart">
    <!-- 标题行：图名 + 数据口径提示（明确数据是实时查出来的，不是模型编的） -->
    <div class="ai-chart-head">
      <span class="ai-chart-title">{{ chart.title || '数据图表' }}</span>
      <span class="ai-chart-note">数据来自业务系统实时查询</span>
    </div>
    <VChart class="ai-chart-canvas" :option="option" autoresize />
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import VChart from 'vue-echarts'

// 按需注册：只引入问答里会用到的柱状图、饼图，避免整包引入
use([CanvasRenderer, BarChart, PieChart, GridComponent, LegendComponent, TooltipComponent])

/* 入参：后端给好的 chart 结构（见文件头约定），必传 */
const props = defineProps({
  chart: { type: Object, required: true }
})

/* 主题令牌取当前主题的强调色，保证四个主题下图表不突兀 */
function cssVar(name, fallback) {
  const value = getComputedStyle(document.documentElement).getPropertyValue(name)
  return value ? value.trim() : fallback
}

/* 配色：主题令牌里取 5 个语义色，切主题时图表自动跟着变，不用写死色值 */
const palette = computed(() => [
  cssVar('--oa-primary', '#409eff'),
  cssVar('--oa-warning', '#e6a23c'),
  cssVar('--oa-success', '#67c23a'),
  cssVar('--oa-danger', '#f56c6c'),
  cssVar('--oa-info', '#909399')
])

/* chart 结构 -> ECharts option：kind 只支持 pie 与 bar（bar 是默认兜底），
   所有数据字段都做 Array.isArray 兜底，后端少传/传错时渲染空图而不是抛异常白屏 */
const option = computed(() => {
  const chart = props.chart || {}
  const axisColor = cssVar('--ai-muted', '#909399')
  const textColor = cssVar('--ai-text', '#303133')
  const splitColor = cssVar('--ai-border', '#e5e7eb')
  const colors = palette.value

  // 饼图：环形 + 默认隐藏标签，只有 hover 高亮时才显示"名称+数值"，避免小比例标签糊在一起
  if (chart.kind === 'pie') {
    return {
      color: colors,
      tooltip: { trigger: 'item', formatter: '{b}：{c}（{d}%）' },
      legend: { bottom: 0, textStyle: { color: axisColor, fontSize: 11 }, icon: 'circle' },
      series: [{
        type: 'pie',
        radius: ['42%', '68%'],
        center: ['50%', '44%'],
        avoidLabelOverlap: true,
        itemStyle: { borderColor: 'transparent', borderWidth: 2 },
        label: { show: false },
        emphasis: { label: { show: true, fontSize: 12, color: textColor, formatter: '{b}\n{c}' } },
        data: Array.isArray(chart.data) ? chart.data : []
      }]
    }
  }

  // 柱状图（默认分支）：类目轴标签超长截断到 76px，多组 series 由后端按需给
  return {
    color: colors,
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: { top: 0, textStyle: { color: axisColor, fontSize: 11 }, icon: 'circle' },
    grid: { left: 8, right: 12, top: 34, bottom: 4, containLabel: true },
    xAxis: {
      type: 'category',
      data: Array.isArray(chart.categories) ? chart.categories : [],
      axisLabel: { color: axisColor, fontSize: 11, interval: 0, width: 76, overflow: 'truncate' },
      axisLine: { lineStyle: { color: splitColor } },
      axisTick: { show: false }
    },
    yAxis: {
      type: 'value',
      axisLabel: { color: axisColor, fontSize: 11 },
      splitLine: { lineStyle: { color: splitColor, type: 'dashed' } }
    },
    series: (Array.isArray(chart.series) ? chart.series : []).map(item => ({
      name: item.name,
      type: 'bar',
      barMaxWidth: 26,
      itemStyle: { borderRadius: [4, 4, 0, 0] },
      data: Array.isArray(item.data) ? item.data : []
    }))
  }
})
</script>

<style scoped>
.ai-chart { border: 1px solid var(--ai-border); border-radius: 10px; background: var(--ai-panel); padding: 10px 12px 6px; margin: 8px 0; }
.ai-chart-head { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; margin-bottom: 4px; }
.ai-chart-title { font-size: 13px; font-weight: 600; color: var(--ai-text); }
.ai-chart-note { font-size: 11px; color: var(--ai-muted); }
.ai-chart-canvas { height: 220px; width: 100%; }
</style>
