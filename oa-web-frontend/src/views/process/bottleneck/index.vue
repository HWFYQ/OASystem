<template>
  <div class="page-container bottleneck-page">
    <section class="page-header">
      <div>
        <h1>流程瓶颈分析</h1>
        <p>基于真实审批轨迹，定位最慢节点、识别超期流程、给出优化建议。</p>
      </div>
      <el-button type="primary" :loading="loading" @click="loadData">
        <el-icon><Refresh /></el-icon>刷新
      </el-button>
    </section>

    <!-- 顶部指标 -->
    <el-row :gutter="16" class="metric-row">
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="metric-card">
          <div class="metric-icon blue"><el-icon><CircleCheck /></el-icon></div>
          <div class="metric-body">
            <div class="metric-value">{{ summary.totalFinished }}</div>
            <div class="metric-label">已完成流程</div>
          </div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="metric-card">
          <div class="metric-icon orange"><el-icon><Timer /></el-icon></div>
          <div class="metric-body">
            <div class="metric-value">{{ summary.avgTotalHours }}</div>
            <div class="metric-label">平均总时长（小时）</div>
          </div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="metric-card">
          <div class="metric-icon red"><el-icon><Warning /></el-icon></div>
          <div class="metric-body">
            <div class="metric-value">{{ summary.timeoutRate }}%</div>
            <div class="metric-label">超期率（>48h）</div>
          </div>
        </div>
      </el-col>
      <el-col :xs="24" :sm="12" :lg="6">
        <div class="metric-card">
          <div class="metric-icon purple"><el-icon><Sort /></el-icon></div>
          <div class="metric-body">
            <div class="metric-value">{{ summary.slowestStage }}</div>
            <div class="metric-label">最慢节点</div>
          </div>
        </div>
      </el-col>
    </el-row>

    <!-- 图表区 -->
    <el-row :gutter="16" class="chart-row">
      <el-col :xs="24" :lg="12">
        <div class="panel-card">
          <div class="panel-title">各节点平均停留时长 <span class="unit">单位：小时</span></div>
          <v-chart class="chart" :option="stageOption" autoresize />
        </div>
      </el-col>
      <el-col :xs="24" :lg="12">
        <div class="panel-card">
          <div class="panel-title">各流程类型平均耗时</div>
          <v-chart class="chart" :option="typeOption" autoresize />
        </div>
      </el-col>
    </el-row>

    <!-- 优化建议 + 明细 -->
    <el-row :gutter="16" class="detail-row">
      <el-col :xs="24" :lg="8">
        <div class="panel-card suggestion-card">
          <div class="panel-title">优化建议</div>
          <div v-for="(s, idx) in suggestions" :key="idx" class="suggestion-item" :class="s.level">
            <el-icon v-if="s.level === 'warning'"><Warning /></el-icon>
            <el-icon v-else-if="s.level === 'success'"><CircleCheck /></el-icon>
            <el-icon v-else><InfoFilled /></el-icon>
            <div>
              <div class="suggestion-title">{{ s.title }}</div>
              <div class="suggestion-detail">{{ s.detail }}</div>
            </div>
          </div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="8">
        <div class="panel-card">
          <div class="panel-title">流程类型耗时明细</div>
          <el-table :data="byType" size="small" height="280">
            <el-table-column prop="type" label="类型" width="90">
              <template #default="{ row }">{{ typeName(row.type) }}</template>
            </el-table-column>
            <el-table-column prop="count" label="样本" width="70" />
            <el-table-column prop="avgHours" label="平均(h)" width="90" />
            <el-table-column prop="rejectedRate" label="驳回率" />
          </el-table>
        </div>
      </el-col>
      <el-col :xs="24" :lg="8">
        <div class="panel-card">
          <div class="panel-title">节点拥堵明细</div>
          <el-table :data="byStage" size="small" height="280">
            <el-table-column prop="stage" label="节点" width="110" />
            <el-table-column prop="count" label="样本" width="70" />
            <el-table-column prop="avgHours" label="平均(h)" width="90" />
            <el-table-column prop="timeoutRate" label="超时率" />
          </el-table>
        </div>
      </el-col>
    </el-row>

    <!-- AI 卡点解读：统计说明「哪里慢」，这一层回答「为什么慢、先改哪一处」 -->
    <el-row :gutter="16" class="ai-row">
      <el-col :span="24">
        <div class="panel-card ai-card">
          <div class="ai-card-head">
            <div class="panel-title">AI 卡点解读</div>
            <el-button type="primary" size="small" :loading="aiLoading" @click="loadAi">
              {{ ai ? '重新解读' : '生成解读' }}
            </el-button>
          </div>
          <p v-if="!ai && !aiLoading" class="ai-empty">
            统计数据只说明哪个环节慢，AI 会结合样本量、驳回率和节点分布判断成因，并按优先级给出可执行的调整动作。
          </p>
          <div v-if="aiLoading" class="ai-loading">
            <span class="spinner" />正在读取瓶颈数据并生成优化方案，约 10 到 30 秒…
          </div>
          <template v-if="ai">
            <div class="ai-verdict">
              <el-tag :type="healthTag(ai.health)" effect="dark" size="small">{{ healthLabel(ai.health) }}</el-tag>
              <span>{{ ai.verdict }}</span>
            </div>
            <div class="ai-columns">
              <div class="ai-col">
                <h4>卡点判断</h4>
                <div v-for="(item, idx) in ai.findings || []" :key="idx" class="ai-item" :class="item.level">
                  <span class="ai-item-title">{{ item.title }}</span>
                  <span class="ai-item-detail">{{ item.detail }}</span>
                </div>
                <p v-if="!ai.findings?.length" class="ai-empty">没有识别出明显卡点。</p>
              </div>
              <div class="ai-col">
                <h4>建议动作</h4>
                <div v-for="(item, idx) in ai.actions || []" :key="idx" class="ai-item">
                  <span class="ai-item-title">{{ item.action }}</span>
                  <span class="ai-item-detail">
                    负责：{{ item.owner }}<template v-if="item.expected"> · 预期：{{ item.expected }}</template>
                  </span>
                </div>
                <p v-if="!ai.actions?.length" class="ai-empty">暂无建议动作。</p>
              </div>
            </div>
            <p v-if="ai.notice" class="ai-notice">{{ ai.notice }}</p>
          </template>
        </div>
      </el-col>
    </el-row>

    <div class="update-time">数据更新时间：{{ updateTime }}</div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { BarChart, LineChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent, TitleComponent } from 'echarts/components'
import VChart from 'vue-echarts'
import { processBottleneckApi, processDictApi } from '@/api/process'
import { aiProcessEfficiencyApi } from '@/api/ai'

// 按需注册 ECharts 组件（只引这个页面用到的图表与组件，减小打包体积）
use([CanvasRenderer, BarChart, LineChart, GridComponent, LegendComponent, TooltipComponent, TitleComponent])

/* 页面数据：汇总指标、按类型/按阶段耗时、优化建议、数据更新时间、流程类型字典、AI 分析结果与 loading */
const loading = ref(false)
const summary = ref({})
const byType = ref([])
const byStage = ref([])
const suggestions = ref([])
const updateTime = ref('')
const typeMap = ref({})
const ai = ref(null)
const aiLoading = ref(false)

/* 按阶段耗时柱状图：数据单位为小时，类目取后端给的阶段名，颜色统一走深色主题配色 */
const stageOption = computed(() => ({
  tooltip: {
    trigger: 'axis',
    backgroundColor: 'rgba(16, 32, 58, 0.95)',
    borderColor: 'rgba(120, 170, 240, 0.3)',
    textStyle: { color: '#d8e6f8' },
    formatter: (params) => {
      const p = params[0]
      const row = byStage.value[p.dataIndex]
      return `<div style="font-weight:600;margin-bottom:4px">${p.axisValue}</div>`
        + `<div style="color:#7ab4f5">● 平均停留时长&nbsp;&nbsp;<b style="color:#d8e6f8">${p.value}</b> 小时</div>`
        + (row ? `<div style="color:#8fa8c8;margin-top:2px">超期率 ${row.timeoutRate}%</div>` : '')
    }
  },
  grid: { left: '3%', right: '4%', bottom: '3%', top: '16%', containLabel: true },
  xAxis: {
    type: 'category',
    boundaryGap: false,
    data: byStage.value.map(i => i.stage),
    axisLine: { lineStyle: { color: 'rgba(140, 170, 210, 0.3)' } },
    axisLabel: { color: '#8fa8c8' }
  },
  yAxis: {
    type: 'value',
    axisLine: { show: false },
    axisLabel: { color: '#8fa8c8' },
    splitLine: { lineStyle: { color: 'rgba(140, 170, 210, 0.15)' } }
  },
  series: [{
    name: '平均停留时长',
    type: 'line',
    smooth: true,
    symbol: 'circle',
    symbolSize: 8,
    data: byStage.value.map(i => i.avgHours),
    lineStyle: { color: '#5b8def', width: 3 },
    itemStyle: { color: '#5b8def', borderColor: '#0d1c30', borderWidth: 2 },
    label: { show: true, position: 'top', formatter: '{c}', color: '#9fc4f0', fontWeight: 600 },
    areaStyle: {
      color: {
        type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
        colorStops: [
          { offset: 0, color: 'rgba(91, 141, 239, 0.25)' },
          { offset: 1, color: 'rgba(91, 141, 239, 0.02)' }
        ]
      }
    }
  }]
}))

/* 按流程类型耗时折线/柱状图：类目名用 typeMap 把类型编码翻成中文，翻不到就原样显示 */
const typeOption = computed(() => ({
  tooltip: { trigger: 'axis', formatter: '{b}: {c} 小时' },
  grid: { left: '3%', right: '4%', bottom: '3%', containLabel: true },
  xAxis: { type: 'value', name: '小时' },
  yAxis: {
    type: 'category',
    data: byType.value.map(i => typeName(i.type)).reverse()
  },
  series: [{
    name: '平均总时长',
    type: 'bar',
    data: byType.value.map(i => i.avgHours).reverse(),
    itemStyle: { color: '#5b8def', borderRadius: [0, 4, 4, 0] },
    label: { show: true, position: 'right', formatter: '{c}', color: '#9fc4f0' }
  }]
}))

const typeName = (type) => typeMap.value[type] || type

// 拉瓶颈分析数据：四个区块（汇总/按类型/按阶段/建议）一次返回，失败只提示不清空旧数据
async function loadData() {
  loading.value = true
  try {
    // 请求封装已解包 R{code,msg,data}，这里直接拿业务对象；兼容仍在返回包装结构的旧网关
    const res = await processBottleneckApi()
    const data = res?.data ?? res ?? {}
    summary.value = data.summary || {}
    byType.value = data.byType || []
    byStage.value = data.byStage || []
    suggestions.value = data.suggestions || []
    updateTime.value = data.updateTime || ''
  } finally {
    loading.value = false
  }
}

// 让 AI 基于当前瓶颈数据出改进建议：结论只作参考，不写回任何业务数据
async function loadAi() {
  aiLoading.value = true
  try {
    const res = await aiProcessEfficiencyApi()
    const data = res?.data ?? res ?? {}
    ai.value = data.ai || null
  } catch (error) {
    ElMessage.error(error.message || 'AI 解读生成失败，请检查 AI 配置与流程数据')
  } finally {
    aiLoading.value = false
  }
}

// 健康度 -> 标签颜色：良好绿 / 关注黄 / 预警红，未知值按信息色兜底
function healthTag(health) {
  if (health === 'good') return 'success'
  if (health === 'critical') return 'danger'
  return 'warning'
}

// 健康度中文文案：未知值显示"待评估"，避免页面出现英文枚举
function healthLabel(health) {
  if (health === 'good') return '运转良好'
  if (health === 'critical') return '需要干预'
  if (health === 'unknown') return '样本不足'
  return '有待优化'
}

// 拉流程类型字典，组装成 code -> name 的映射（图表类目与列表都用它翻译）
async function loadTypeDict() {
  try {
    const res = await processDictApi('process_type')
    const data = res?.data ?? res
    if (Array.isArray(data)) {
      data.forEach(item => {
        typeMap.value[item.id] = item.name
      })
    }
  } catch (e) {
    console.warn('流程类型字典加载失败', e)
  }
}

onMounted(() => {
  loadTypeDict()
  loadData()
  // 自动跑一次 AI 卡点解读，避免统计页有数据但入口藏得更深，用户以为没做
  loadAi()
})
</script>

<style scoped lang="scss">
.bottleneck-page {
  /* 背景/内距统一交给全局 .page-container 与 .main-content，和抄送我的等页面保持一致 */
  min-height: calc(100vh - 84px);
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  h1 { margin: 0 0 4px; font-size: 22px; }
  p { margin: 0; color: var(--oa-text-secondary); font-size: 14px; }
}

.metric-row { margin-bottom: 16px; }

.metric-card {
  /* 背景/边框/圆角由全局 no-shell 规则统一处理，这里只管布局 */
  padding-top: 18px;
  padding-bottom: 18px;
  display: flex;
  align-items: center;
  gap: 16px;
  box-shadow: 0 2px 12px rgba(0,0,0,0.04);
  .metric-icon {
    width: 48px;
    height: 48px;
    border-radius: 10px;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 22px;
    background: transparent;
    border: 0;
    &.blue { color: var(--oa-primary); }
    &.orange { color: var(--oa-primary); opacity: 0.85; }
    &.red { color: var(--oa-primary); opacity: 0.7; }
    &.purple { color: var(--oa-primary); opacity: 0.9; }
  }
  .metric-value { font-size: 24px; font-weight: 700; color: var(--oa-text); }
  .metric-label { font-size: 13px; color: var(--oa-text-secondary); margin-top: 2px; }
}

.chart-row, .detail-row { margin-bottom: 16px; }

.panel-card {
  /* 背景/边框由全局 no-shell 规则统一处理，这里只管高度 */
  padding-top: 16px;
  height: 380px;
  display: flex;
  flex-direction: column;
  .panel-title {
    font-size: 15px;
    font-weight: 600;
    margin-bottom: 12px;
    color: var(--oa-text);
  }
  .chart { flex: 1; min-height: 0; }
  .unit { margin-left: 8px; color: var(--oa-text-secondary); font-size: 12px; font-weight: 400; }
}

.suggestion-card {
  .suggestion-item {
    display: flex;
    gap: 12px;
    padding: 12px;
    border-radius: 6px;
    margin-bottom: 10px;
    background: var(--oa-surface-muted);
    .el-icon { font-size: 18px; margin-top: 2px; }
    &.warning .el-icon { color: #c9a55c; }
    &.success .el-icon { color: #6aa5c9; }
    &.info .el-icon { color: #7f96b5; }
    .suggestion-title { font-weight: 600; font-size: 14px; }
    .suggestion-detail { font-size: 13px; color: var(--oa-text-secondary); margin-top: 4px; line-height: 1.5; }
  }
}

.update-time {
  text-align: right;
  color: var(--oa-text-secondary);
  font-size: 12px;
  margin-top: 8px;
}

.ai-row {
  margin-bottom: 16px;
}

.ai-card {
  height: auto;
  min-height: 180px;

  .ai-card-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
  }

  .ai-empty {
    margin: 4px 0 0;
    color: var(--oa-text-secondary);
    font-size: 13px;
    line-height: 1.7;
  }

  .ai-loading {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-top: 8px;
    padding: 10px 12px;
    border-radius: 6px;
    background: var(--oa-surface-muted);
    color: var(--oa-text-secondary);
    font-size: 13px;
  }

  .ai-verdict {
    display: flex;
    align-items: flex-start;
    gap: 10px;
    margin: 4px 0 14px;
    padding: 10px 12px;
    border-radius: 6px;
    background: var(--oa-surface-muted);
    font-size: 14px;
    line-height: 1.6;
    color: var(--oa-text);
  }

  .ai-columns {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 16px;
  }

  .ai-col h4 {
    margin: 0 0 8px;
    font-size: 13px;
    font-weight: 600;
    color: var(--oa-text-secondary);
  }

  .ai-item {
    display: flex;
    flex-direction: column;
    gap: 3px;
    padding: 9px 12px;
    margin-bottom: 8px;
    border-left: 3px solid var(--oa-border);
    border-radius: 5px;
    background: var(--oa-surface-muted);

    &.high { border-left-color: #f56c6c; }
    &.medium { border-left-color: #e6a23c; }
    &.low { border-left-color: #67c23a; }

    .ai-item-title {
      font-size: 13px;
      font-weight: 600;
      color: var(--oa-text);
      line-height: 1.5;
    }

    .ai-item-detail {
      font-size: 13px;
      color: var(--oa-text-secondary);
      line-height: 1.6;
    }
  }

  .ai-notice {
    margin: 6px 0 0;
    font-size: 12px;
    color: var(--oa-text-secondary);
  }

  .spinner {
    width: 14px;
    height: 14px;
    border: 2px solid var(--oa-border);
    border-top-color: #409eff;
    border-radius: 50%;
    animation: ai-spin 0.7s linear infinite;
  }
}

@keyframes ai-spin {
  to { transform: rotate(360deg); }
}

@media (max-width: 900px) {
  .ai-card .ai-columns {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
