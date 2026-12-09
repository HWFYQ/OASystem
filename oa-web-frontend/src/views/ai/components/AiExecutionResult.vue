<!--
  演示功能5：AI 工具调用轨迹展示组件
  把后端 aoa_ai_execution / aoa_ai_execution_action 返回的每一步动作
  （工具名、状态、参数、待确认操作、生成的文件）逐条渲染出来，
  让「AI 调用了什么工具、查了什么数据」可见可追溯。写操作需用户在此点确认后才执行。
-->
<template>
  <!-- aria-live：状态变化时读屏软件会播报，轮询更新的进度可被无障碍感知 -->
  <section class="execution-result" aria-live="polite">
    <!-- 顶部状态行：轮询中转圈 + 中文状态 + 动态文案（正在调用哪个工具）；轮询失败给手动重试入口 -->
    <div class="execution-status">
      <el-icon v-if="needsPolling(message)" class="is-loading"><Loading /></el-icon>
      <b>{{ executionLabels[message.status] || message.status }}</b>
      <span v-if="isGenerating(message)">{{ generationLabel(message) }}</span>
      <el-button v-if="message.pollError" link type="primary" :icon="Refresh" @click="$emit('refresh', message)">重新获取状态</el-button>
    </div>
    <!-- 三种提示：用户主动停止（已生成的文件仍可下载）、执行异常、轮询失败（可能后台还在跑，别重复发起） -->
    <p v-if="message.status === 'STOPPED'" class="execution-note">已停止本次生成。停止前生成的文件仍可下载，尚未确认的操作不会执行。</p>
    <p v-if="message.error" class="execution-error">{{ message.error }}</p>
    <p v-if="message.pollError" class="execution-error">{{ message.pollError }}，任务可能仍在后台执行，请勿重复发起。</p>
    <!-- 产物列表：KB 向上取整且最小显示 1KB；有 previewHtml 才给「预览」（无内容的不放死链接） -->
    <ul v-if="message.artifacts?.length" class="artifact-list">
      <li v-for="file in message.artifacts" :key="file.artifactId">
        <el-icon><Document /></el-icon>
        <span>{{ file.fileName }}<small>{{ Math.max(1, Math.ceil(file.size / 1024)) }} KB</small></span>
        <el-button v-if="file.previewHtml" :icon="View" link type="primary" @click="$emit('preview', file)">预览</el-button>
        <el-button :icon="Download" :loading="file.downloading" link type="primary" @click="$emit('download', file)">下载</el-button>
      </li>
    </ul>
    <!-- 逐条动作卡：工具名 + 状态 + 参数键值对 + 回执/错误；写操作在此处等用户点确认 -->
    <section v-for="action in message.actions || []" :key="action.actionId" class="execution-action">
      <header><b>{{ actionLabels[action.toolName] || action.toolName }}</b><span>{{ executionLabels[action.status] || action.status }}</span></header>
      <dl>
        <template v-for="field in actionFields(action)" :key="field.key">
          <dt>{{ field.label }}</dt><dd>{{ field.value || '未填写' }}</dd>
        </template>
      </dl>
      <p v-if="action.result" class="action-receipt">{{ action.result }}</p>
      <p v-if="action.error" class="execution-error">{{ action.error }}</p>
      <!-- 待确认态：取消 / 确认两个出口，发邮件场景按钮文案单独区分 -->
      <div v-if="canConfirm(message, action)" class="confirmation-actions">
        <el-button size="small" :disabled="action.busy" @click="$emit('decide', message, action, false)">取消操作</el-button>
        <el-button size="small" type="primary" :loading="action.busy" @click="$emit('decide', message, action, true)">
          {{ action.args?.action === 'SEND' ? '确认发送邮件' : '确认执行' }}
        </el-button>
      </div>
      <!-- 任务已异常结束但仍挂着 PENDING：明确告知不会执行，避免用户一直等 -->
      <p v-else-if="action.status === 'PENDING'" class="execution-error">本次任务未正常完成，此操作未执行且不可确认。</p>
    </section>
  </section>
</template>

<script setup>
import { Document, Download, Loading, Refresh, View } from '@element-plus/icons-vue'
// 状态文案与判定函数统一放在 ../execution，组件里不重复写映射
import { actionFields, actionLabels, canConfirm, executionLabels, generationLabel, isGenerating, needsPolling } from '../execution'
// message：一条 AI 执行记录（含 status / actions / artifacts）；事件全部抛给父组件处理，本组件不发请求
defineProps({ message: { type: Object, required: true } })
defineEmits(['decide', 'download', 'preview', 'refresh'])
</script>

<style scoped>
.execution-result { margin: 10px 0; font-size: 13px; overflow-wrap: anywhere; }
.execution-status { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; color: var(--ai-primary); }
.execution-error { color: var(--oa-danger); margin: 8px 0; line-height: 1.6; }
.execution-note { color: var(--ai-muted); margin: 8px 0; line-height: 1.6; }
.artifact-list { list-style: none; margin: 12px 0; padding: 0; }
.artifact-list li { display: flex; align-items: center; gap: 10px; padding: 10px 0; border-bottom: 1px solid var(--ai-border); }
.artifact-list span { flex: 1; min-width: 0; }
.artifact-list small { display: block; margin-top: 4px; color: var(--ai-muted); }
.execution-action { border: 1px solid var(--ai-border); border-radius: 6px; padding: 14px; margin-top: 12px; background: var(--ai-panel); }
.execution-action header { display: flex; flex-wrap: wrap; gap: 8px; justify-content: space-between; }
.execution-action header span { color: var(--ai-muted); }
.execution-action dl { display: grid; grid-template-columns: 100px minmax(0, 1fr); gap: 8px 12px; margin: 14px 0; }
.execution-action dt { color: var(--ai-muted); }
.execution-action dd { margin: 0; white-space: pre-wrap; max-height: 240px; overflow-y: auto; }
.action-receipt { white-space: pre-wrap; line-height: 1.6; margin: 10px 0; }
.confirmation-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.confirmation-actions .el-button + .el-button { margin-left: 0; }
@media (max-width: 520px) { .execution-action dl { grid-template-columns: 1fr; gap: 5px; }.execution-action dd { margin-bottom: 8px; } }
</style>
