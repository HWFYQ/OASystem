<template>
  <div class="auto-page">
    <div class="auto-bar">
      <span class="auto-title">自动化规则</span>
      <el-tag size="small" type="info">DAG：条件分支 → 通知/待办/改记录</el-tag>
      <el-button size="small" :icon="Refresh" @click="loadAll">刷新</el-button>
    </div>

    <el-table :data="rules" border size="small" v-loading="loading">
      <el-table-column prop="rule_name" label="规则" min-width="220" />
      <el-table-column prop="trigger_type" label="触发" width="150" />
      <el-table-column label="节点" width="70" align="center">
        <template #default="{ row }">
          <el-link type="primary" @click="showNodes(row)">{{ row.node_count }}</el-link>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="row.enabled === 1 ? 'success' : 'info'">
            {{ row.enabled === 1 ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="最近运行" width="180">
        <template #default="{ row }">
          <span v-if="row.last_run_time">{{ row.last_run_time }}</span>
          <span v-else class="muted">未运行</span>
        </template>
      </el-table-column>
      <el-table-column prop="hit_count" label="累计命中" width="90" align="right" />
      <el-table-column label="操作" width="160">
        <template #default="{ row }">
          <!-- 字段变更类规则靠"改了哪一行"定位目标，按钮点不出上下文，
               与其点了弹红条报错，不如直接置灰说清怎么触发 -->
          <el-tooltip v-if="row.trigger_type === 'SHEET_FIELD_CHANGE'" placement="top"
                      content="由字段变更触发：请在表格里把该字段改成配置值">
            <!-- 套了 span 之后「日志」前面的兄弟节点不是 .el-button，
                 .el-button + .el-button 的 12px 间距失效，靠 op-gap 补回来 -->
            <span class="op-gap">
              <el-button size="small" type="primary" disabled>执行</el-button>
            </span>
          </el-tooltip>
          <el-button v-else size="small" type="primary" @click="runRule(row)">执行</el-button>
          <el-button size="small" @click="showRuns(row)">日志</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="auto-bar">
      <span class="auto-title">运行记录</span>
      <el-select v-model="filterRuleId" clearable placeholder="全部规则" size="small" style="width: 220px"
                 @change="loadRuns">
        <el-option v-for="r in rules" :key="r.rule_id" :label="r.rule_name" :value="r.rule_id" />
      </el-select>
      <el-button size="small" type="danger" plain @click="clearRuns">清空记录</el-button>
    </div>

    <!-- row-key 必须给：缺省时 el-table 在 data 变化后会清空 expandRows，
         而展开时回填 row.nodes 正是一次 data 变化，行会刚展开就被收起 -->
    <el-table ref="runTable" :data="pagedRuns" row-key="run_id" border size="small"
              v-loading="runLoading" @expand-change="onExpandChange">
      <el-table-column type="expand">
        <template #default="{ row }">
          <div v-if="row.nodes === null" class="muted">加载中…</div>
          <div v-else-if="!row.nodes.length" class="muted">
            {{ row.status === 'FAIL'
              ? '这次运行在取数阶段就失败了，一个节点都没执行（原因见「错误」列）'
              : '这次运行没有产生节点留痕' }}
          </div>
          <el-table v-else :data="row.nodes" border size="small" class="node-table">
            <el-table-column prop="node_name" label="节点" width="180" />
            <el-table-column prop="node_type" label="类型" width="110" />
            <el-table-column label="状态" width="90">
              <template #default="{ row: n }">
                <el-tag size="small" :type="statusType(n.status)">{{ n.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="target_key" label="命中对象" width="140" />
            <el-table-column label="输入 / 输出">
              <template #default="{ row: n }">
                <pre class="json">{{ pretty(n.input) }}</pre>
                <pre class="json">{{ pretty(n.output) }}</pre>
                <span v-if="n.error_msg" class="err err-cell" @click="showError(n.error_msg)">
                  {{ n.error_msg }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="cost_ms" label="耗时(ms)" width="90" align="right" />
          </el-table>
        </template>
      </el-table-column>
      <el-table-column prop="run_id" label="Run" width="70" />
      <el-table-column prop="rule_name" label="规则" min-width="200" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="statusType(row.status)">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="target_count" label="命中" width="70" align="right" />
      <el-table-column prop="node_run_count" label="节点数" width="80" align="right" />
      <el-table-column prop="start_time" label="开始" width="170" />
      <el-table-column prop="cost_ms" label="耗时(ms)" width="90" align="right" />
      <el-table-column label="错误" min-width="160">
        <template #default="{ row }">
          <!-- 不再用 show-overflow-tooltip：它只给一个单行气泡，
               SQL 类错误几百字符，屏幕放不下也复制不了 -->
          <span v-if="!row.error_msg" class="muted">—</span>
          <span v-else class="err-cell" @click="showError(row.error_msg)">
            {{ brief(row.error_msg) }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="明细" width="90">
        <template #default="{ row }">
          <el-button size="small" text @click="toggleDetail(row)">明细</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="run-pager mt-16">
      <el-pagination v-model:current-page="runPager.current" v-model:page-size="runPager.size"
                     :total="runs.length" :page-sizes="[10, 20, 50]"
                     layout="total, sizes, prev, pager, next" background
                     @size-change="onRunSizeChange" />
    </div>

    <el-drawer v-model="nodeVisible" :title="nodeTitle" size="45%">
      <el-timeline>
        <el-timeline-item v-for="n in nodeList" :key="n.node_id"
                          :type="n.node_type === 'CONDITION' ? 'info' : 'primary'">
          <div class="node-line">
            <b>{{ n.node_name }}</b>
            <el-tag size="small">{{ n.node_type }}</el-tag>
            <span class="muted">sort {{ n.sort }}</span>
          </div>
          <pre class="json">{{ pretty(n.config) }}</pre>
        </el-timeline-item>
      </el-timeline>
    </el-drawer>

    <el-dialog v-model="errVisible" title="运行错误" width="760px" top="8vh">
      <pre class="err-full">{{ errText }}</pre>
      <template #footer>
        <el-button @click="copyError">复制</el-button>
        <el-button type="primary" @click="errVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, nextTick } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  sheetAutoRulesApi, sheetAutoNodesApi, sheetAutoRunRuleApi, sheetAutoRunsApi, sheetAutoRunNodesApi,
  sheetAutoClearRunsApi
} from '@/api/sheet'

const rules = ref([])
const runs = ref([])
const loading = ref(false)
const runLoading = ref(false)
const filterRuleId = ref(null)
/* 运行记录分页：一次只渲染 10 行，展开行带内嵌表格，全量渲染会明显卡顿 */
const runPager = ref({ current: 1, size: 10 })
const pagedRuns = computed(() => {
  const start = (runPager.value.current - 1) * runPager.value.size
  return runs.value.slice(start, start + runPager.value.size)
})
const nodeVisible = ref(false)
const nodeTitle = ref('节点')
const nodeList = ref([])
/* 运行记录表格实例：点「明细」要能主动展开对应行 */
const runTable = ref(null)
/* 完整错误弹窗 */
const errVisible = ref(false)
const errText = ref('')

onMounted(loadAll)

async function loadAll() {
  await Promise.all([loadRules(), loadRuns()])
}

async function loadRules() {
  loading.value = true
  try {
    rules.value = await sheetAutoRulesApi()
  } finally {
    loading.value = false
  }
}

async function loadRuns() {
  runLoading.value = true
  runPager.value.current = 1
  try {
    const list = await sheetAutoRunsApi(filterRuleId.value)
    runs.value = (list || []).map(r => ({ ...r, nodes: null }))
    // 有了 row-key，el-table 会按 run_id 保留展开状态；这里 nodes 已重置为 null，
    // 若不收起，那行会停在"加载中…"且不再触发 expand-change
    await nextTick()
    pagedRuns.value.forEach(r => runTable.value?.toggleRowExpansion(r, false))
  } finally {
    runLoading.value = false
  }
}

/**
 * 展开行时懒加载节点明细。
 * 不看第二个参数 expanded：事件触发时它可能还是旧值，
 * 用 includes(row) 判断会把"刚展开"误判成"已收起"，表现为第一次点没反应。
 * 只按 nodes 是否为 null 决定加不加载，重复触发也只会请求一次。
 */
async function onExpandChange(row) {
  if (row.nodes !== null) return
  await loadNodes(row)
}

async function loadNodes(row) {
  try {
    row.nodes = (await sheetAutoRunNodesApi(row.run_id)) || []
  } catch (_) {
    row.nodes = []
  }
}

/** 按钮和箭头走同一条路：展开即加载 */
function toggleDetail(row) {
  runTable.value?.toggleRowExpansion(row)
}

/** 改每页条数后回到第一页，否则当前页可能已超出新的总页数，看到空白 */
function onRunSizeChange() {
  runPager.value.current = 1
}

/** 清空全部运行记录（含节点留痕）。删了查不回来，所以二次确认 */
async function clearRuns() {
  try {
    await ElMessageBox.confirm(
      '将清空全部运行记录及其节点留痕，删除后不可恢复。',
      '清空运行记录',
      { type: 'warning', confirmButtonText: '清空', cancelButtonText: '取消' }
    )
  } catch (_) {
    return
  }
  try {
    const res = await sheetAutoClearRunsApi()
    ElMessage.success(`已清空 ${res.deletedRuns} 条运行记录、${res.deletedNodes} 条节点留痕`)
    filterRuleId.value = null
    await loadRuns()
  } catch (e) {
    ElMessage.error(e?.message || '清空失败')
  }
}

/**
 * 规则表里的「日志」：把下方运行记录筛到这条规则，并滚过去。
 * 原来只设了筛选，页面没任何位移和提示，看起来像"点了没反应"。
 */
async function showRuns(row) {
  filterRuleId.value = row.rule_id
  await loadRuns()
  document.querySelector('.auto-bar')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  ElMessage.success(`已筛选「${row.rule_name}」的运行记录，共 ${runs.value.length} 条`)
}

async function showNodes(row) {
  nodeTitle.value = `${row.rule_name} · 节点链`
  nodeList.value = await sheetAutoNodesApi(row.rule_id)
  nodeVisible.value = true
}

async function runRule(row) {
  const res = await sheetAutoRunRuleApi(row.rule_id)
  ElMessage.success(`执行完成：命中 ${res.targetCount ?? 0} 条，产生动作 ${res.acted ?? 0} 条`)
  await loadAll()
}

const statusType = s => ({ SUCCESS: 'success', SKIP: 'info', FAIL: 'danger', RUNNING: 'warning' }[s] || 'info')
const pretty = v => {
  if (v == null) return ''
  return typeof v === 'string' ? v : JSON.stringify(v, null, 2)
}

/** 表格里只放一句摘要，完整内容点开看 */
function brief(s) {
  const one = String(s || '').replace(/\s+/g, ' ').trim()
  return one.length > 48 ? one.slice(0, 48) + '…' : one
}

function showError(text) {
  errText.value = String(text || '')
  errVisible.value = true
}

async function copyError() {
  try {
    await navigator.clipboard.writeText(errText.value)
    ElMessage.success('已复制')
  } catch (_) {
    ElMessage.warning('浏览器不允许自动复制，请手动选中文本复制')
  }
}
</script>

<style scoped>
.auto-page { display: flex; flex-direction: column; gap: 12px; padding: 16px 0; }
.auto-bar { display: flex; align-items: center; gap: 10px; }
.auto-title { font-size: 15px; font-weight: 600; }
.muted { color: var(--el-text-color-secondary); font-size: 12px; }
.err { color: var(--el-color-danger); font-size: 12px; }
.err-cell { cursor: pointer; color: var(--el-color-danger); }
.err-cell:hover { text-decoration: underline; }
.mt-16 { margin-top: 16px; }
.run-pager { display: flex; justify-content: flex-end; }
/* 与被 tooltip 包裹的禁用按钮保持与其他行一致的按钮间距 */
.op-gap { display: inline-block; margin-right: 12px; vertical-align: middle; }
.err-full {
  margin: 0;
  max-height: 55vh;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 12px;
  line-height: 1.6;
  font-family: Consolas, Monaco, monospace;
}
.json {
  margin: 2px 0; padding: 6px 8px; font-size: 12px; line-height: 1.5; white-space: pre-wrap; word-break: break-all;
  background: var(--el-fill-color-light); border-radius: 4px;
}
.node-table { margin: 4px 8px 12px; }
.node-line { display: flex; align-items: center; gap: 8px; font-size: 13px; }
</style>
