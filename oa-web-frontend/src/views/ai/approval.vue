<!--
  演示功能3：AI 审批助手
  两种用法：①批量预审今日待办，按风险分组，常规组可一键批量通过（后端逐条复核）；
           ②点单条待办的「AI 分析」，由智能体读流程详情 + 检索制度，产出摘要/风险/建议。
  接口：/api/ai/batch-review、/api/ai/batch-confirm、/api/ai/agent/run、/api/process/review。
  重要边界：AI 只出建议，真正提交审批一定走人工确认（approveWith 里必须二次弹窗）。
-->
<template>
  <div class="approval-page">
    <!-- 页头：标题 + 批量预审入口（已有结果时按钮变「重新批量预审」） -->
    <header class="page-head">
      <div class="page-title">
        <h1>AI 审批助手</h1>
        <p>批量预审今日待办，或选中单条流程生成摘要、合规提示与风险预警</p>
      </div>
      <div class="head-actions">
        <el-button type="primary" :loading="batching" @click="runBatch">
          {{ batchItems.length ? '重新批量预审' : '批量预审待办' }}
        </el-button>
      </div>
    </header>

    <!-- 左右两栏：左边待办列表，右边 AI 结果区（批量结果与单条分析共用这块） -->
    <div class="approval-body">
      <!-- 左：待我审批的流程，行点击即选中，行内「AI 分析」直接触发单条分析 -->
      <section class="todo-panel">
        <h2>我的待办</h2>
        <el-table
          :data="todos"
          size="default"
          highlight-current-row
          @row-click="selectRow"
          v-loading="loadingTodos"
        >
          <el-table-column prop="processName" label="流程名称" min-width="180" show-overflow-tooltip />
          <el-table-column prop="processTypeName" label="类型" width="100" />
          <el-table-column prop="applicant" label="申请人" width="100" />
          <el-table-column prop="applyTime" label="提交时间" width="160" />
          <el-table-column label="操作" width="110" align="center">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click.stop="analyze(row)">AI 分析</el-button>
            </template>
          </el-table-column>
          <template #empty><span class="empty">暂无待我审批的流程</span></template>
        </el-table>
      </section>

      <!-- 右：AI 结果区。有批量结果时优先展示批量视图，否则展示单条分析 -->
      <section class="ai-panel">
        <div class="ai-box">
          <div class="ai-head">
            <h2>{{ batchItems.length ? '批量预审结果' : 'AI 审批洞察' }}</h2>
            <el-button v-if="batchItems.length" link size="small" @click="clearBatch">返回单条分析</el-button>
          </div>

          <!-- 批量视图：总览一句话 + 高/中/低三档计数 -->
          <template v-if="batchItems.length">
            <div class="batch-overview">
              <p>{{ batchOverview }}</p>
              <div class="batch-counts">
                <span class="dot high" />高风险 {{ batchCounts.high }}
                <span class="dot medium" />需留意 {{ batchCounts.medium }}
                <span class="dot low" />常规 {{ batchCounts.low }}
              </div>
            </div>

            <!-- 按风险分组：只有「常规」组给批量通过按钮，高风险组故意不给批量入口 -->
            <section v-for="group in groupedItems" :key="group.level" class="batch-group" :class="group.level">
              <div class="group-head">
                <div class="group-label">
                  <b>{{ group.label }} · {{ group.items.length }} 条</b>
                  <span>{{ group.tip }}</span>
                </div>
                <el-button
                  v-if="group.level === 'low'"
                  type="primary"
                  size="small"
                  :loading="confirming"
                  @click="confirmLowBatch"
                >
                  批量确认通过（{{ group.items.length }}）
                </el-button>
              </div>

              <!-- 单条预审卡：风险标签 + 流程名 + 关键要素（金额/天数/等待时长）+ 摘要/规则信号/建议意见 -->
              <article
                v-for="item in group.items"
                :key="item.processId"
                class="batch-card"
                :class="item.risk"
              >
                <header class="card-head">
                  <el-tag :type="riskTag(item.risk)" size="small" effect="dark">{{ item.riskLabel }}</el-tag>
                  <b>{{ item.processName }}</b>
                </header>
                <p class="card-meta">
                  {{ item.applicant }} · {{ item.processType }}
                  <template v-if="item.totalMoney"> · {{ item.totalMoney }} 元</template>
                  <template v-if="item.days"> · {{ item.days }} 天</template>
                  · 已等待 {{ item.waitHours }} 小时
                </p>
                <p class="card-summary">{{ item.summary }}</p>
                <p v-if="item.ruleSignals?.length" class="card-signals">
                  <span v-for="signal in item.ruleSignals" :key="signal" class="signal">{{ signal }}</span>
                </p>
                <p v-if="item.opinion" class="card-opinion">建议意见：{{ item.opinion }}</p>
                <div class="card-actions">
                  <el-button size="small" @click="copyOpinion(item)">复制意见</el-button>
                  <el-button size="small" type="primary" plain @click="approveWith(item, true)">采纳并同意</el-button>
                  <el-button size="small" type="danger" plain @click="approveWith(item, false)">驳回</el-button>
                </div>
              </article>
            </section>
          </template>

          <!-- 单条分析视图：未选中给引导文案，选中后展示流程信息 + 生成按钮 + 三段结果 -->
          <template v-else>
            <p v-if="!selected" class="empty-tip">点击左侧「AI 分析」按钮生成单条流程的审批摘要；待办较多时用右上角「批量预审待办」一次看完。</p>
            <div v-else>
              <div class="selected-info">
                <b>{{ selected.processName }}</b>
                <span>申请人：{{ selected.applicant }} · 提交时间：{{ selected.applyTime }}</span>
              </div>
              <el-button type="primary" :loading="analyzing" :disabled="!selected" @click="analyze(selected)">
                生成审批摘要
              </el-button>
              <div v-if="analyzing" class="running-tip">
                <span class="spinner" />AI 正在读取流程详情、检索制度并生成分析，请稍候…
              </div>
              <!-- 结果三段式：摘要 / 风险合规 / 建议，字段由 parseAnswer 从模型文本中拆出来 -->
              <div v-if="result" class="result-box">
                <div class="result-section">
                  <h3>审批摘要</h3>
                  <pre>{{ result.summary || '（无明确摘要）' }}</pre>
                </div>
                <div class="result-section warn">
                  <h3>风险预警 / 合规提示</h3>
                  <pre>{{ result.risks || '（无明显风险）' }}</pre>
                </div>
                <div class="result-section suggest">
                  <h3>AI 建议</h3>
                  <pre>{{ result.suggestion || '（无明确建议）' }}</pre>
                </div>
              </div>
            </div>
          </template>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { processMyTodoApi, processReviewApi } from '@/api/process'
import { aiAgentRunApi, aiBatchReviewApi, aiBatchConfirmApi } from '@/api/ai'

/* ---------- 左侧待办 + 单条分析状态 ---------- */
const todos = ref([])
const loadingTodos = ref(false)
const selected = ref(null)
const analyzing = ref(false)
const result = ref(null)

/* ---------- 批量预审状态：items 为 AI 逐条结论，overview 为总览一句话 ---------- */
const batchItems = ref([])
const batchOverview = ref('')
const batching = ref(false)
const confirming = ref(false)

/* 按 risk 字段统计三档数量（risk 由后端判定，前端只数数） */
const batchCounts = computed(() => {
  const counts = { high: 0, medium: 0, low: 0 }
  for (const item of batchItems.value) counts[item.risk] = (counts[item.risk] || 0) + 1
  return counts
})

const groupedItems = computed(() => [
  {
    level: 'low',
    label: '常规',
    tip: '后端逐条复核，仅仍为常规的才通过',
    items: batchItems.value.filter(item => item.risk === 'low')
  },
  {
    level: 'medium',
    label: '需留意',
    tip: '建议逐条核对后处理',
    items: batchItems.value.filter(item => item.risk === 'medium')
  },
  {
    level: 'high',
    label: '高风险',
    tip: '必须逐条处理，不提供批量入口',
    items: batchItems.value.filter(item => item.risk === 'high')
  }
].filter(group => group.items.length))

onMounted(loadTodos)

/* 加载待我审批的前 20 条；接口有的版本包了一层 data，这里两种结构都兼容 */
async function loadTodos() {
  loadingTodos.value = true
  try {
    const res = await processMyTodoApi({ current: 1, size: 20 })
    const data = res?.data ?? res
    todos.value = data?.records ?? data ?? []
  } catch (error) {
    ElMessage.error(error.message || '加载待办失败')
  } finally {
    loadingTodos.value = false
  }
}

/* 选中某条待办：清掉上一条的分析结果，避免旧结果张冠李戴 */
function selectRow(row) {
  selected.value = row
  result.value = null
}

/* ==================== 批量预审 ==================== */

/* 批量预审：把当前待办（最多 20 条）整批交给后端分析，返回逐条风险与总览；
   成功提示里说明已按风险从高到低排列，方便用户先处理高风险 */
async function runBatch() {
  if (!todos.value.length) {
    ElMessage.warning('当前没有待办，无需批量预审')
    return
  }
  batching.value = true
  try {
    const data = await aiBatchReviewApi(Math.min(todos.value.length, 20))
    batchItems.value = data?.items ?? []
    batchOverview.value = data?.overview ?? ''
    if (!batchItems.value.length) ElMessage.info('AI 没有返回可分析的结果')
    else ElMessage.success(`已预审 ${batchItems.value.length} 条，按风险从高到低排列`)
  } catch (error) {
    ElMessage.error(error.message || '批量预审失败，请检查 AI 配置与流程数据')
  } finally {
    batching.value = false
  }
}

/* 清空批量结果，界面回到单条分析视图 */
function clearBatch() {
  batchItems.value = []
  batchOverview.value = ''
}

/**
 * 批量确认：只提交常规组。后端用同一套确定性规则逐条复核，
 * 复核不通过的条目带原因返回；前端只负责展示结果，不做业务判断。
 */
async function confirmLowBatch() {
  const low = batchItems.value.filter(item => item.risk === 'low')
  if (!low.length) {
    ElMessage.warning('没有可批量确认的常规流程')
    return
  }
  try {
    const answer = await ElMessageBox.prompt(
      `将对 ${low.length} 条常规流程批量提交同意审批。后端会逐条复核风险，通过后每条都会留下你的审批记录。\n\n请输入审批意见：`,
      '批量确认通过',
      { confirmButtonText: '确认批量提交', cancelButtonText: '取消', inputValue: '材料齐全，同意。' }
    )
    confirming.value = true
    const data = await aiBatchConfirmApi({
      processIds: low.map(item => item.processId),
      opinion: answer.value
    })
    const successIds = new Set((data?.success ?? []).map(item => String(item.processId)))
    batchItems.value = batchItems.value.filter(item => !successIds.has(String(item.processId)))
    todos.value = todos.value.filter(item => !successIds.has(String(item.processId)))
    const failed = data?.failed ?? []
    if (failed.length) {
      ElMessageBox.alert(
        failed.map(item => `流程 ${item.processId}：${item.reason}`).join('\n'),
        `${failed.length} 条未通过后端复核`,
        { confirmButtonText: '知道了', type: 'warning' }
      )
    } else {
      ElMessage.success(`批量确认完成，${data?.successCount ?? successIds.size} 条已审批`)
    }
    if (!batchItems.value.length) clearBatch()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      ElMessage.error(error?.message || '批量确认失败')
    }
  } finally {
    confirming.value = false
  }
}

/* 风险等级 -> el-tag 语义色：高=危险红，中=警告黄，其余=成功绿 */
function riskTag(risk) {
  if (risk === 'high') return 'danger'
  if (risk === 'medium') return 'warning'
  return 'success'
}

/* 复制 AI 意见到剪贴板：没有意见直接提示；浏览器禁剪贴板时给出明确报错 */
async function copyOpinion(item) {
  if (!item.opinion) {
    ElMessage.warning('这条没有生成意见')
    return
  }
  try {
    await navigator.clipboard.writeText(item.opinion)
    ElMessage.success('意见已复制，可粘贴到审批框')
  } catch (_) {
    ElMessage.error('浏览器不允许访问剪贴板')
  }
}

/**
 * 采纳并审批：必须先让用户看清流程与意见再确认，确认后才调用真实审批接口。
 * 驳回时要求填写理由，避免把 AI 意见直接当成驳回理由提交。
 */
async function approveWith(item, pass) {
  try {
    const opinion = pass
      ? (item.opinion || '同意。')
      : (await ElMessageBox.prompt('填写驳回理由（将写入审批意见）', '驳回流程', {
          confirmButtonText: '确认驳回',
          cancelButtonText: '取消',
          inputPlaceholder: '例如：金额与票据不符，请补充明细后重新提交'
        })).value

    await ElMessageBox.confirm(
      `将提交对《${item.processName}》的${pass ? '同意' : '驳回'}审批：\n\n${opinion}`,
      pass ? '确认同意' : '确认驳回',
      { confirmButtonText: '确认提交', cancelButtonText: '再想想', type: 'warning' }
    )

    await processReviewApi(item.processId, { result: pass ? '1' : '2', opinion })
    ElMessage.success('审批已提交')
    batchItems.value = batchItems.value.filter(entry => entry.processId !== item.processId)
    todos.value = todos.value.filter(entry => String(entry.processId) !== String(item.processId))
    if (!batchItems.value.length) clearBatch()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      ElMessage.error(error?.message || '审批提交失败')
    }
  }
}

/* ==================== 单条分析 ==================== */

/**
 * 单条分析：不用普通问答，而是让智能体按固定五步作业（读详情 → 抓关键字段 → 查制度 → 找风险 → 给建议），
 * allowWrite=false 保证这个入口不会误动流程；最后把文本答案拆成三段渲染。
 */
async function analyze(row) {
  selected.value = row
  result.value = null
  analyzing.value = true
  try {
    const goal =
      `请对流程 ${row.processId} 进行审批摘要分析：` +
      `1) 使用 getProcessDetail 读取该流程完整详情；` +
      `2) 总结申请人提交了什么事、关键字段（金额/天数/类型/事由等）；` +
      `3) 使用 searchKnowledge 检索公司相关制度，判断是否符合制度并引用出处；` +
      `4) 列出潜在风险点（如金额异常、频繁申请、材料不全等）；` +
      `5) 给出通过或驳回建议及理由。` +
      `只基于真实数据，禁止编造。`
    const agentResult = await aiAgentRunApi({ goal, allowWrite: false })
    const answer = agentResult?.answer ?? agentResult?.data?.answer ?? JSON.stringify(agentResult, null, 2)
    result.value = parseAnswer(answer)
  } catch (error) {
    ElMessage.error(error.message || 'AI 分析失败')
  } finally {
    analyzing.value = false
  }
}

/** 把 agent 返回的文本简单拆成三段：摘要 / 风险 / 建议 */
function parseAnswer(text) {
  if (!text) return { summary: '', risks: '', suggestion: '' }
  const lines = text.split('\n')
  const parts = { summary: [], risks: [], suggestion: [] }
  let section = 'summary'
  for (const line of lines) {
    const l = line.trim()
    if (!l) continue
    if (/^\d*[.、]?\s*(风险|合规|问题|预警|不符合|注意)/.test(l) || /潜在风险|合规风险|风险提示/.test(l)) {
      section = 'risks'
      continue
    }
    if (/^\d*[.、]?\s*(建议|结论|意见|审批意见|通过|驳回)/.test(l) || /建议通过|建议驳回|审批建议/.test(l)) {
      section = 'suggestion'
      continue
    }
    parts[section].push(l)
  }
  return {
    summary: parts.summary.join('\n'),
    risks: parts.risks.join('\n'),
    suggestion: parts.suggestion.join('\n')
  }
}
</script>

<style scoped lang="scss">
.approval-page {
  display: flex;
  flex-direction: column;
  height: calc(100vh - var(--oa-header-height) - 40px);
  min-height: 620px;
  overflow: hidden;
  border: 0;
  border-radius: 0;
  background: transparent;
}
.page-head {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: flex-end;
  justify-content: space-between;
  padding: 16px 24px;
  border-bottom: 1px solid var(--oa-border);
}
.page-title h1 {
  margin: 0;
  color: var(--oa-text);
  font-size: 18px;
}
.page-title p {
  margin: 4px 0 0;
  color: var(--oa-muted);
  font-size: 14px;
}
.head-actions {
  display: flex;
  gap: 10px;
}
.approval-body {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: 1fr 480px;
}
.todo-panel {
  min-width: 0;
  padding: 20px 24px;
  overflow-y: auto;
}
.todo-panel h2 {
  margin: 0 0 14px;
  color: var(--oa-text);
  font-size: 16px;
}
.empty {
  color: var(--oa-muted);
  font-size: 14px;
}
.ai-panel {
  min-width: 0;
  padding: 20px;
  border-left: 1px solid var(--oa-border);
  background: var(--oa-surface-muted);
  overflow-y: auto;
}
.ai-box {
  padding: 16px;
  border: 1px solid var(--oa-border);
  border-radius: 8px;
  background: var(--oa-surface);
}
.ai-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}
.ai-head h2 {
  margin: 0;
  color: var(--oa-text);
  font-size: 16px;
}
.empty-tip {
  margin: 0;
  color: var(--oa-muted);
  font-size: 14px;
  line-height: 1.7;
}
.selected-info {
  margin-bottom: 14px;
  padding: 10px 12px;
  border: 1px solid var(--oa-border);
  border-radius: 6px;
  background: var(--oa-surface-muted);
}
.selected-info b {
  display: block;
  margin-bottom: 4px;
  color: var(--oa-text);
  font-size: 14px;
}
.selected-info span {
  color: var(--oa-muted);
  font-size: 13px;
}
.running-tip {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 14px;
  padding: 10px 12px;
  border: 1px solid color-mix(in srgb, var(--oa-primary) 30%, var(--oa-border));
  border-radius: 6px;
  background: color-mix(in srgb, var(--oa-primary) 6%, var(--oa-surface));
  color: color-mix(in srgb, var(--oa-primary) 70%, var(--oa-text));
  font-size: 14px;
}
.spinner {
  width: 14px;
  height: 14px;
  border: 2px solid color-mix(in srgb, var(--oa-primary) 30%, var(--oa-border));
  border-top-color: var(--oa-primary);
  border-radius: 50%;
  animation: spin 0.7s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
.result-box {
  margin-top: 16px;
  display: grid;
  gap: 12px;
}
.result-section {
  padding: 12px 14px;
  border: 1px solid var(--oa-border);
  border-radius: 6px;
  background: var(--oa-surface-muted);
}
.result-section.warn {
  background: color-mix(in srgb, var(--oa-warning) 9%, var(--oa-surface));
  border-color: color-mix(in srgb, var(--oa-warning) 40%, var(--oa-border));
}
.result-section.suggest {
  background: color-mix(in srgb, var(--oa-success) 9%, var(--oa-surface));
  border-color: color-mix(in srgb, var(--oa-success) 35%, var(--oa-border));
}
.result-section h3 {
  margin: 0 0 8px;
  color: var(--oa-text);
  font-size: 14px;
}
.result-section pre {
  margin: 0;
  color: var(--oa-text);
  font-size: 14px;
  line-height: 1.7;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font-family: inherit;
}

/* ==================== 批量预审 ==================== */
.batch-group {
  margin-bottom: 14px;
  padding: 10px;
  border: 1px solid var(--oa-border);
  border-radius: 6px;
  background: var(--oa-surface);
}
.batch-group.low {
  border-color: color-mix(in srgb, var(--oa-success, #67c23a) 40%, var(--oa-border));
}
.batch-group.medium {
  border-color: color-mix(in srgb, var(--oa-warning, #e6a23c) 45%, var(--oa-border));
}
.batch-group.high {
  border-color: color-mix(in srgb, var(--oa-danger, #e24b4a) 45%, var(--oa-border));
}
.group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
  padding: 2px 4px;
}
.group-label b {
  display: block;
  color: var(--oa-text);
  font-size: 14px;
}
.group-label span {
  display: block;
  margin-top: 2px;
  color: var(--oa-muted);
  font-size: 12px;
}
.batch-group .batch-card {
  margin-bottom: 8px;
}
.batch-group .batch-card:last-child {
  margin-bottom: 0;
}
.batch-overview {
  padding: 10px 12px;
  border: 1px solid var(--oa-border);
  border-radius: 6px;
  background: var(--oa-surface-muted);
  margin-bottom: 12px;
}
.batch-overview p {
  margin: 0 0 8px;
  color: var(--oa-text);
  font-size: 13px;
  line-height: 1.6;
}
.batch-counts {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
  color: var(--oa-muted);
  font-size: 12px;
}
.dot {
  display: inline-block;
  width: 7px;
  height: 7px;
  margin-right: 4px;
  border-radius: 50%;
}
.dot.high { background: var(--oa-danger, #e24b4a); }
.dot.medium { background: var(--oa-warning, #e6a23c); }
.dot.low { background: var(--oa-success, #67c23a); }

.batch-card {
  padding: 12px 14px;
  margin-bottom: 10px;
  border: 1px solid var(--oa-border);
  border-left-width: 3px;
  border-radius: 6px;
  background: var(--oa-surface);
}
.batch-card.high {
  border-left-color: var(--oa-danger, #e24b4a);
  background: color-mix(in srgb, var(--oa-danger, #e24b4a) 5%, var(--oa-surface));
}
.batch-card.medium {
  border-left-color: var(--oa-warning, #e6a23c);
  background: color-mix(in srgb, var(--oa-warning, #e6a23c) 5%, var(--oa-surface));
}
.batch-card.low {
  border-left-color: var(--oa-success, #67c23a);
}
.card-head {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 6px;
}
.card-head b {
  flex: 1;
  min-width: 0;
  color: var(--oa-text);
  font-size: 14px;
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.card-meta {
  margin: 0 0 6px;
  color: var(--oa-muted);
  font-size: 12px;
}
.card-summary {
  margin: 0 0 6px;
  color: var(--oa-text);
  font-size: 13px;
  line-height: 1.65;
}
.card-signals {
  margin: 0 0 6px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.signal {
  padding: 2px 7px;
  border-radius: 4px;
  background: color-mix(in srgb, var(--oa-warning, #e6a23c) 14%, transparent);
  color: color-mix(in srgb, var(--oa-warning, #e6a23c) 80%, var(--oa-text));
  font-size: 11px;
}
.card-opinion {
  margin: 0 0 8px;
  padding: 8px 10px;
  border-radius: 5px;
  background: var(--oa-surface-muted);
  color: var(--oa-text);
  font-size: 13px;
  line-height: 1.6;
}
.card-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

@media (max-width: 900px) {
  .approval-page {
    height: auto;
  }
  .approval-body {
    grid-template-columns: 1fr;
  }
  .ai-panel {
    border-left: 0;
    border-top: 1px solid var(--oa-border);
  }
}
</style>
