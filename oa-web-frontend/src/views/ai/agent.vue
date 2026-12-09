<!--
  演示功能5 配套页：AI 智能体（自主规划循环调用工具）
  与「办公问答」的区别：智能体会自己拆解任务、连续调用多个 OA 工具完成办事。
  接口：/api/ai/agent/run（oa-cloud-ai），轨迹同样落在 aoa_ai_execution_action。
-->
<template>
  <div class="agent-page">
    <header class="page-head">
      <div class="page-title">
        <h1>AI 智能体</h1>
        <p>只给一个目标，AI 自己规划步骤、调用工具、看结果反思，直到做完</p>
      </div>
    </header>

    <div class="agent-body">
      <!-- 左侧主区：目标输入 → 快捷示例 → 执行中提示 → 逐步执行轨迹与最终结论 -->
      <section class="run-panel">
        <!-- 目标输入框：右上角计字数，未填目标时执行按钮禁用 -->
        <div class="goal-box">
          <el-input v-model="goal" type="textarea" resize="none" :autosize="{ minRows: 2, maxRows: 5 }"
            :maxlength="500" placeholder="例如：帮我看看这个月考勤有没有异常，再按制度说明该怎么处理" />
          <div class="goal-actions">
            <el-checkbox v-model="allowWrite">允许写操作（提交请假 / 报销、审批流程）</el-checkbox>
            <span class="counter">{{ goal.length }} / 500</span>
            <el-button type="primary" :icon="MagicStick" :loading="running" :disabled="!goal.trim()" @click="run">执行</el-button>
          </div>
        </div>

        <!-- 快捷示例：点一下直接填进输入框，降低试错成本 -->
        <div class="samples">
          <button v-for="sample in samples" :key="sample" type="button" @click="goal = sample">{{ sample }}</button>
        </div>

        <!-- 执行中提示：智能体是同步长请求，明确告诉用户「别关页面」 -->
        <div v-if="running" class="running-tip">
          <span class="spinner" />智能体正在自主规划并调用工具，可能需要十几秒，请勿关闭页面…
        </div>

        <!-- 执行结果卡：状态徽标 + 步数/耗时/模型 + 每一步的思考-参数-观察 + 最终结论 -->
        <article v-if="result" class="result-card">
          <div class="result-head">
            <b>执行结果</b>
            <span class="status" :class="result.status.toLowerCase()">{{ statusText }}</span>
            <small>{{ result.steps.length }} 步 · {{ (result.durationMs / 1000).toFixed(1) }}s · {{ result.model }}</small>
          </div>

          <ol class="steps">
            <li v-for="item in result.steps" :key="item.index">
              <div class="step-head">
                <span class="seq">{{ item.index }}</span>
                <span class="tool">{{ item.action === 'finish' ? '任务结束' : item.toolLabel }}</span>
                <span v-if="item.action === 'tool'" class="dot" :class="item.success ? 'ok' : 'fail'" />
                <small v-if="item.action === 'tool'">{{ item.durationMs }}ms</small>
              </div>
              <p v-if="item.thought" class="thought"><em>思考</em>{{ item.thought }}</p>
              <p v-if="item.args" class="args"><em>参数</em>{{ item.args }}</p>
              <p class="obs"><em>观察</em>{{ item.observation }}</p>
            </li>
          </ol>

          <div class="answer">
            <b>结论</b>
            <p>{{ result.answer }}</p>
          </div>
        </article>
      </section>

      <!-- 右侧辅助区：可调用的 OA 工具清单（点卡片即执行）+ 安全边界说明 -->
      <aside class="side-panel">
        <div class="panel-block">
          <h2>OA 工具箱 · 点击直接执行</h2>
          <p class="panel-tip">点击卡片即可让 AI 调用该工具；写操作默认关闭，需在左下角勾选</p>
          <ul class="tool-list">
            <li v-for="tool in tools" :key="tool.name" class="tool-card" @click="runTool(tool)">
              <div class="tool-head">
                <span class="name">{{ tool.label }}</span>
                <span class="kind" :class="tool.kind">{{ tool.kind === 'write' ? '写操作' : '读操作' }}</span>
              </div>
              <p class="tool-desc">{{ tool.prompt }}</p>
            </li>
          </ul>
        </div>
        <div class="panel-block">
          <h2>安全边界</h2>
          <ul class="rule-list">
            <li>写操作（提交请假 / 报销、审批）默认关闭，需你勾选才允许</li>
            <li>即使开启，后端仍校验 <code>process:create</code> / <code>process:review</code> 权限</li>
            <li>结论只能来自工具真实返回，禁止编造</li>
            <li>有步数上限，到顶会基于已有记录收尾而不是继续幻想</li>
            <li>每一步调用的 OA 工具都会写入审计日志（模型「AI工具箱」）</li>
          </ul>
        </div>
      </aside>
    </div>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { MagicStick } from '@element-plus/icons-vue'
import { aiAgentRunApi } from '@/api/ai'

/* 页面状态：目标文本、是否允许写操作（默认关闭，安全优先）、执行中、执行结果 */
const goal = ref('')
const allowWrite = ref(false)
const running = ref(false)
const result = ref(null)

/* 预置示例目标，覆盖考勤/待办/制度/公告四类高频诉求 */
const samples = [
  '看看我这个月考勤有没有异常',
  '我有几个待办审批？按提交时间排一下',
  '查一下公司年假制度是怎么规定的',
  '看看最近有什么公告，帮我挑出和考勤有关的'
]

/* 工具清单：name 对应后端工具注册名，kind 区分读/写（写操作需用户显式勾选才执行） */
const tools = [
  { name: 'queryMyTodoProcesses', label: '查待办审批', kind: 'read', prompt: '查询我当前需要审批的流程，按提交时间排序' },
  { name: 'queryMyAttendance', label: '查考勤打卡', kind: 'read', prompt: '查一下我这个月的考勤打卡记录，看看有没有异常' },
  { name: 'queryNotices', label: '查公司公告', kind: 'read', prompt: '查询最近发布的公司公告，挑出和我部门相关的' },
  { name: 'queryMyTasks', label: '查我的任务', kind: 'read', prompt: '查询分配给我的任务，按紧急程度排序' },
  { name: 'searchKnowledge', label: '制度问答', kind: 'read', prompt: '在制度知识库中查询"年假/报销/考勤"相关规定，并给出制度出处' },
  { name: 'getProcessDetail', label: '读流程详情', kind: 'read', prompt: '读取指定流程编号的完整详情，用于审批摘要或合规分析' },
  { name: 'submitHolidayProcess', label: '提交请假', kind: 'write', prompt: '帮我提交一个请假流程，事由/类型/时间听我后续补充' },
  { name: 'submitExpenseProcess', label: '提交报销', kind: 'write', prompt: '帮我提交一笔费用报销，金额和事由听我后续补充' },
  { name: 'reviewTodoProcess', label: '审批流程', kind: 'write', prompt: '查询我的待办并按我后续给出的意见执行审批' }
]

/* 点工具卡片：先把工具自带的提示词填进输入框；写操作未勾选时直接拦下并提示，不让它白跑 */
function runTool(tool) {
  goal.value = tool.prompt
  if (tool.kind === 'write' && !allowWrite.value) {
    ElMessage.warning(`${tool.label} 是写操作，请在左下角勾选「允许写操作」后再执行`)
    return
  }
  run()
}

/* 状态文案映射：后端只回 DONE/MAX_STEPS/FAILED，中文在这里落，未知值原样透出便于排查 */
const statusText = computed(() => ({
  DONE: '已完成', MAX_STEPS: '达到步数上限', FAILED: '执行失败'
}[result.value?.status] || result.value?.status || ''))

/* 执行智能体：空目标或已在跑时忽略点击；FAILED 用 warning 提示，异常走 error 提示，finally 必定复位 running */
async function run() {
  if (!goal.value.trim() || running.value) return
  running.value = true
  result.value = null
  try {
    result.value = await aiAgentRunApi({ goal: goal.value.trim(), allowWrite: allowWrite.value })
    if (result.value.status === 'FAILED') ElMessage.warning('智能体执行中断，请看步骤详情')
  } catch (error) {
    ElMessage.error(error.message || '智能体执行失败')
  } finally { running.value = false }
}
</script>

<style scoped lang="scss">
.agent-page { display: flex; flex-direction: column; height: calc(100vh - var(--oa-header-height) - 40px); min-height: 620px; overflow: hidden; border: 0; border-radius: 0; background: transparent; }
.page-head { padding: 16px 24px; border-bottom: 1px solid var(--oa-border); }.page-title h1 { margin: 0; color: var(--oa-text); font-size: 18px; }.page-title p { margin: 4px 0 0; color: var(--oa-muted); font-size: 14px; }
.agent-body { flex: 1; min-height: 0; display: grid; grid-template-columns: minmax(0, 1fr) 320px; }
.run-panel { min-width: 0; padding: 20px 24px; overflow-y: auto; }.goal-box { padding: 10px 10px 8px 14px; border: 1px solid var(--oa-border); border-radius: 8px; background: var(--oa-surface); box-shadow: 0 5px 18px var(--oa-shadow); }.goal-box:focus-within { border-color: color-mix(in srgb, var(--oa-primary) 55%, var(--oa-border)); }.goal-box :deep(.el-textarea__inner) { padding: 0; border: 0; box-shadow: none; color: var(--oa-text); line-height: 1.6; }.goal-actions { display: flex; align-items: center; gap: 12px; margin-top: 7px; }.counter { margin-left: auto; color: var(--oa-muted); font-size: 12px; }
.samples { display: flex; flex-wrap: wrap; gap: 7px; margin-top: 12px; }.samples button { padding: 6px 12px; border: 1px solid var(--oa-border); border-radius: 13px; background: var(--oa-surface-muted); color: var(--oa-muted); font-size: 13px; cursor: pointer; }.samples button:hover { border-color: color-mix(in srgb, var(--oa-primary) 45%, var(--oa-border)); background: color-mix(in srgb, var(--oa-primary) 8%, var(--oa-surface)); color: var(--oa-primary); }
.running-tip { display: flex; align-items: center; gap: 8px; margin-top: 14px; padding: 10px 12px; border: 1px solid color-mix(in srgb, var(--oa-primary) 30%, var(--oa-border)); border-radius: 6px; background: color-mix(in srgb, var(--oa-primary) 6%, var(--oa-surface)); color: color-mix(in srgb, var(--oa-primary) 70%, var(--oa-text)); font-size: 14px; }.spinner { width: 12px; height: 12px; border: 2px solid color-mix(in srgb, var(--oa-primary) 30%, var(--oa-border)); border-top-color: var(--oa-primary); border-radius: 50%; animation: spin .7s linear infinite; }@keyframes spin { to { transform: rotate(360deg); } }
.result-card { margin-top: 16px; border: 0; border-top: 1px solid var(--oa-border); border-radius: 0; background: transparent; }.result-head { display: flex; align-items: center; gap: 10px; padding: 10px 14px; border-bottom: 1px solid var(--oa-border); }.result-head b { color: var(--oa-text); font-size: 14px; }.result-head small { margin-left: auto; color: var(--oa-muted); font-size: 12px; }.status { padding: 2px 8px; border-radius: 10px; font-size: 12px; }.status.done { background: color-mix(in srgb, var(--oa-success) 12%, var(--oa-surface)); color: var(--oa-success); }.status.max_steps { background: color-mix(in srgb, var(--oa-warning) 12%, var(--oa-surface)); color: var(--oa-warning); }.status.failed { background: color-mix(in srgb, var(--oa-danger) 12%, var(--oa-surface)); color: var(--oa-danger); }
.steps { margin: 0; padding: 12px 14px 4px; list-style: none; }.steps li { margin-bottom: 10px; padding: 9px 11px; border: 0; border-bottom: 1px solid var(--oa-border); border-radius: 0; background: transparent; }.step-head { display: flex; align-items: center; gap: 7px; }.steps .seq { width: 17px; height: 17px; border-radius: 50%; background: var(--oa-primary); color: #fff; font-size: 11px; line-height: 17px; text-align: center; }.steps .tool { color: var(--oa-text); font-size: 14px; font-weight: 600; }.steps .dot { width: 7px; height: 7px; border-radius: 50%; }.steps .dot.ok { background: var(--oa-success); }.steps .dot.fail { background: var(--oa-danger); }.steps .step-head small { margin-left: auto; color: var(--oa-muted); font-size: 12px; }.steps p { margin: 4px 0 0; color: var(--oa-muted); font-size: 13px; line-height: 1.7; overflow-wrap: anywhere; }.steps p em { margin-right: 6px; padding: 1px 5px; border-radius: 3px; background: var(--oa-hover); color: var(--oa-muted); font-size: 11px; font-style: normal; }.steps .obs { color: var(--oa-muted); }
.answer { padding: 12px 14px 14px; border-top: 1px solid var(--oa-border); }.answer b { display: block; margin-bottom: 6px; color: var(--oa-text); font-size: 14px; }.answer p { margin: 0; color: var(--oa-text); font-size: 14px; line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere; }
.side-panel { min-width: 0; padding: 20px; border-left: 1px solid var(--oa-border); background: var(--oa-surface-muted); overflow-y: auto; }.panel-block { margin-bottom: 16px; padding: 14px; border: 1px solid var(--oa-border); border-radius: 7px; background: var(--oa-surface); }.panel-block h2 { margin: 0 0 8px; color: var(--oa-text); font-size: 16px; }.panel-tip { margin: 0 0 12px; color: var(--oa-muted); font-size: 13px; }.tool-list { margin: 0; padding: 0; list-style: none; display: grid; gap: 8px; }.tool-list .tool-card { padding: 12px; border: 1px solid var(--oa-border); border-radius: 8px; background: var(--oa-surface); cursor: pointer; transition: all .15s; }.tool-list .tool-card:hover { border-color: color-mix(in srgb, var(--oa-primary) 45%, var(--oa-border)); box-shadow: 0 4px 12px var(--oa-shadow); }.tool-card .tool-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 6px; }.tool-card .name { color: var(--oa-text); font-size: 14px; font-weight: 600; }.tool-card .kind { padding: 2px 8px; border-radius: 4px; font-size: 12px; }.tool-card .kind.read { background: color-mix(in srgb, var(--oa-primary) 10%, var(--oa-surface)); color: var(--oa-primary); }.tool-card .kind.write { background: color-mix(in srgb, var(--oa-warning) 12%, var(--oa-surface)); color: var(--oa-warning); }.tool-card .tool-desc { margin: 0; color: var(--oa-muted); font-size: 13px; line-height: 1.6; }.rule-list { margin: 0; padding-left: 16px; color: var(--oa-muted); font-size: 14px; line-height: 1.85; }.rule-list code { padding: 0 4px; border-radius: 3px; background: var(--oa-hover); color: var(--oa-text); font-size: 13px; }
@media (max-width: 900px) { .agent-body { grid-template-columns: 1fr; } .side-panel { border-left: 0; border-top: 1px solid var(--oa-border); } }
</style>
