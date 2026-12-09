<template>
  <div class="ai-config-page" v-loading="loading">
    <header class="page-header">
      <div>
        <p class="page-kicker">智能能力治理</p>
        <h1>AI 配置</h1>
        <p>统一管理模型连接、生成参数与数据安全策略。</p>
      </div>
      <div class="header-actions">
        <div class="service-state" :class="stateClass">
          <span class="state-dot"></span>
          <div><b>{{ stateLabel }}</b><small>{{ stateDescription }}</small></div>
        </div>
        <el-button :icon="Connection" :loading="testing" @click="testConnection">测试连接</el-button>
      </div>
    </header>

    <section class="config-workspace">
      <aside class="section-nav">
        <button v-for="item in sections" :key="item.key" type="button"
          :class="{ active: activeSection === item.key }" @click="activeSection = item.key">
          <el-icon><component :is="item.icon" /></el-icon>
          <span><b>{{ item.title }}</b><small>{{ item.subtitle }}</small></span>
          <el-icon class="nav-arrow"><ArrowRight /></el-icon>
        </button>

        <div class="nav-summary">
          <span>当前运行模型</span>
          <b>{{ form.model || '未设置' }}</b>
          <small>{{ providerName }}</small>
        </div>
      </aside>

      <main class="config-content">
        <template v-if="activeSection === 'overview'">
          <div class="section-title">
            <div class="title-icon blue"><el-icon><Monitor /></el-icon></div>
            <div><h2>服务概览</h2><p>查看 AI 助手当前是否具备对外服务条件。</p></div>
          </div>

          <div class="switch-row">
            <div><b>启用 AI 助手</b><p>关闭后，后端会拒绝所有员工端 AI 对话请求。</p></div>
            <el-switch v-model="form.enabled" inline-prompt active-text="开" inactive-text="关" />
          </div>

          <div class="readiness-grid">
            <div class="readiness-item">
              <span class="readiness-icon" :class="form.baseUrl ? 'ok' : 'missing'"><el-icon><Connection /></el-icon></span>
              <div><b>服务地址</b><small>{{ form.baseUrl ? '已填写调用地址' : '需要填写服务地址' }}</small></div>
              <el-icon class="check-icon" :class="form.baseUrl ? 'ok-text' : 'muted-text'"><CircleCheckFilled /></el-icon>
            </div>
            <div class="readiness-item">
              <span class="readiness-icon" :class="secretAvailable ? 'ok' : 'missing'"><el-icon><Key /></el-icon></span>
              <div><b>访问凭证</b><small>{{ secretDescription }}</small></div>
              <el-icon class="check-icon" :class="secretAvailable ? 'ok-text' : 'muted-text'"><CircleCheckFilled /></el-icon>
            </div>
            <div class="readiness-item">
              <span class="readiness-icon" :class="form.model ? 'ok' : 'missing'"><el-icon><Cpu /></el-icon></span>
              <div><b>模型名称</b><small>{{ form.model || '需要填写模型名称' }}</small></div>
              <el-icon class="check-icon" :class="form.model ? 'ok-text' : 'muted-text'"><CircleCheckFilled /></el-icon>
            </div>
          </div>

          <div class="runtime-summary">
            <div><span>随机性</span><b>{{ Number(form.temperature).toFixed(1) }}</b></div>
            <div><span>最大输出</span><b>{{ form.maxTokens }} Token</b></div>
            <div><span>上下文</span><b>{{ form.historyMessageCount }} 条</b></div>
            <div><span>请求超时</span><b>{{ form.timeoutSeconds }} 秒</b></div>
          </div>

          <div v-if="testResult" class="test-result" :class="testResult.success ? 'success' : 'failed'">
            <el-icon><CircleCheckFilled v-if="testResult.success" /><WarningFilled v-else /></el-icon>
            <div><b>{{ testResult.success ? '最近测试成功' : '最近测试失败' }}</b><span>{{ testResult.message }}</span></div>
            <small>{{ testResult.latencyMs }} ms · {{ formatTime(testResult.testedAt) }}</small>
          </div>
        </template>

        <template v-else-if="activeSection === 'connection'">
          <div class="section-title">
            <div class="title-icon mint"><el-icon><Connection /></el-icon></div>
            <div><h2>模型连接</h2><p>配置兼容 Chat Completions 协议的模型服务。</p></div>
          </div>

          <div class="form-section">
            <div class="field-grid">
              <label class="field-block">
                <span>服务商</span>
                <div class="readonly-field">智谱 GLM（OpenAI 兼容）</div>
                <small>当前统一走智谱 GLM（OpenAI 兼容协议），也可接入其他兼容 Chat Completions 的服务商。</small>
              </label>
              <label class="field-block">
                <span>模型名称</span>
                <el-input v-model.trim="form.model" maxlength="100" placeholder="例如 glm-4-flash" />
                <small>必须与模型服务端开放的模型标识一致。对话与工具调用推荐 <code>glm-4-flash</code>（支持 Function Calling）。</small>
              </label>
            </div>
          </div>

          <div class="form-section">
            <label class="field-block full-width">
              <span>接口根地址</span>
              <el-input v-model.trim="form.baseUrl" placeholder="https://open.bigmodel.cn/api/paas/v4">
                <template #prefix><el-icon><Link /></el-icon></template>
              </el-input>
              <small>后端会自动拼接 <code>/chat/completions</code>，地址中不要包含该路径。</small>
            </label>
          </div>

          <div class="form-section">
            <label class="field-block full-width">
              <span>API Key</span>
              <div class="secret-control">
                <el-input v-model="form.apiKey" type="password" show-password maxlength="1000"
                  :placeholder="apiKeyPlaceholder" @input="form.clearApiKey = false">
                  <template #prefix><el-icon><Key /></el-icon></template>
                </el-input>
                <el-tooltip content="清除已保存的凭证" placement="top">
                  <el-button :icon="Delete" :disabled="!config.apiKeyConfigured || form.clearApiKey" @click="clearSecret" />
                </el-tooltip>
              </div>
              <small v-if="form.clearApiKey" class="danger-text">保存后将清除数据库中的 API Key。</small>
              <small v-else>{{ secretDescription }}；留空保存不会覆盖已有凭证。</small>
            </label>
          </div>

          <div class="connection-note">
            <el-icon><Lock /></el-icon>
            <div><b>凭证保护</b><span>API Key 仅提交到 OA 后端，读取配置时只返回配置状态与末四位提示，不向浏览器回传明文。</span></div>
          </div>
        </template>

        <template v-else-if="activeSection === 'generation'">
          <div class="section-title">
            <div class="title-icon amber"><el-icon><Odometer /></el-icon></div>
            <div><h2>生成参数</h2><p>控制回答风格、输出规模与请求资源边界。</p></div>
          </div>

          <div class="parameter-row slider-parameter">
            <div><b>随机性</b><p>数值越低越稳定，办公场景建议保持在 0.2-0.5。</p></div>
            <div class="slider-control"><el-slider v-model="form.temperature" :min="0" :max="2" :step="0.1" /><span>{{ Number(form.temperature).toFixed(1) }}</span></div>
          </div>
          <div class="parameter-row">
            <div><b>最大输出 Token</b><p>限制模型单次回答的最大长度。</p></div>
            <el-input-number v-model="form.maxTokens" :min="128" :max="8192" :step="128" controls-position="right" />
          </div>
          <div class="parameter-row">
            <div><b>上下文消息数</b><p>携带最近的历史消息，数量越高消耗的 Token 越多。</p></div>
            <el-input-number v-model="form.historyMessageCount" :min="2" :max="40" :step="2" controls-position="right" />
          </div>
          <div class="parameter-row">
            <div><b>请求超时</b><p>超过该时间未响应时，后端主动结束模型请求。</p></div>
            <div class="number-with-unit"><el-input-number v-model="form.timeoutSeconds" :min="5" :max="120" :step="5" controls-position="right" /><span>秒</span></div>
          </div>
        </template>

        <template v-else>
          <div class="section-title">
            <div class="title-icon rose"><el-icon><Lock /></el-icon></div>
            <div><h2>安全与提示词</h2><p>定义发往模型前的数据处理和全局行为约束。</p></div>
          </div>

          <div class="switch-row bordered">
            <div><b>敏感信息自动脱敏</b><p>在后端发送请求前，自动遮蔽文本中的手机号和身份证号。</p></div>
            <el-switch v-model="form.maskSensitive" inline-prompt active-text="开" inactive-text="关" />
          </div>

          <div class="prompt-editor">
            <div class="prompt-head">
              <div><b>企业补充提示词</b><p>该内容会追加到后端内置的办公任务与权限边界提示之后。</p></div>
              <span>{{ form.systemPrompt.length }} / 2000</span>
            </div>
            <el-input v-model="form.systemPrompt" type="textarea" :rows="9" maxlength="2000"
              placeholder="例如：回答应使用简洁正式的语言，日期统一使用 YYYY-MM-DD 格式。" />
          </div>

          <div class="security-boundary">
            <el-icon><WarningFilled /></el-icon>
            <div><b>固定安全边界不会被覆盖</b><span>实习生数据边界、隐私限制和各功能权限仍由后端强制执行，补充提示词不能绕过这些规则。</span></div>
          </div>
        </template>
      </main>
    </section>

    <footer class="action-bar">
      <div class="change-state"><span :class="{ changed: dirty }"></span>{{ dirty ? '有未保存的修改' : `上次更新：${formatTime(config.updatedAt)}` }}</div>
      <div>
        <el-button :icon="RefreshLeft" :disabled="!dirty || saving" @click="restore">撤销修改</el-button>
        <el-button type="primary" :icon="Check" :loading="saving" :disabled="!dirty" @click="save">保存并生效</el-button>
      </div>
    </footer>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowRight, Check, CircleCheckFilled, Connection, Cpu, Delete, Key, Link, Lock, Monitor, Odometer, RefreshLeft, WarningFilled } from '@element-plus/icons-vue'
import { aiConfigApi, aiSaveConfigApi, aiTestConfigApi } from '@/api/ai'

const sections = [
  { key: 'overview', title: '服务概览', subtitle: '启停与就绪状态', icon: Monitor },
  { key: 'connection', title: '模型连接', subtitle: '服务商、地址与凭证', icon: Connection },
  { key: 'generation', title: '生成参数', subtitle: '输出与超时限制', icon: Odometer },
  { key: 'security', title: '安全与提示词', subtitle: '脱敏与行为约束', icon: Lock }
]

const activeSection = ref('overview')
const loading = ref(false)
const saving = ref(false)
const testing = ref(false)
const original = ref('')
const testResult = ref(null)
const config = reactive({ apiKeyConfigured: false, apiKeyHint: '', apiKeySource: 'NONE', ready: false, updatedAt: null })
const form = reactive({ enabled: true, provider: 'OPENAI_COMPATIBLE', baseUrl: 'https://open.bigmodel.cn/api/paas/v4', apiKey: '', clearApiKey: false, model: 'glm-4-flash', temperature: 0.3, maxTokens: 2048, timeoutSeconds: 60, historyMessageCount: 12, maskSensitive: true, systemPrompt: '' })

const snapshot = () => JSON.stringify({ enabled: form.enabled, provider: form.provider, baseUrl: form.baseUrl, apiKey: form.apiKey, clearApiKey: form.clearApiKey, model: form.model, temperature: form.temperature, maxTokens: form.maxTokens, timeoutSeconds: form.timeoutSeconds, historyMessageCount: form.historyMessageCount, maskSensitive: form.maskSensitive, systemPrompt: form.systemPrompt })
const dirty = computed(() => Boolean(original.value) && snapshot() !== original.value)
const secretAvailable = computed(() => Boolean(form.apiKey || (config.apiKeyConfigured && !form.clearApiKey)))
const providerName = computed(() => '智谱 GLM')
const stateClass = computed(() => !form.enabled ? 'disabled' : (secretAvailable.value && form.baseUrl && form.model ? 'ready' : 'pending'))
const stateLabel = computed(() => !form.enabled ? '服务已停用' : (secretAvailable.value && form.baseUrl && form.model ? '配置已就绪' : '配置不完整'))
const stateDescription = computed(() => !form.enabled ? '员工端请求将被拒绝' : (secretAvailable.value ? '可执行连接测试' : '缺少 API Key'))
const apiKeyPlaceholder = computed(() => config.apiKeyConfigured && !form.clearApiKey ? `已配置 ${config.apiKeyHint}` : '请输入 API Key')
const secretDescription = computed(() => {
  if (form.apiKey) return '已填写新的凭证，尚未保存'
  if (form.clearApiKey) return '凭证将在保存后清除'
  if (!config.apiKeyConfigured) return '尚未配置 API Key'
  return config.apiKeySource === 'ENVIRONMENT' ? `环境变量提供 ${config.apiKeyHint}` : `数据库已保存 ${config.apiKeyHint}`
})

function hydrate(data) {
  Object.assign(config, data || {})
  // 旧数据可能存的是 DEEPSEEK，统一迁移到智谱 GLM
  let provider = data?.provider || 'OPENAI_COMPATIBLE'
  if (provider === 'DEEPSEEK') provider = 'OPENAI_COMPATIBLE'
  let baseUrl = data?.baseUrl || 'https://open.bigmodel.cn/api/paas/v4'
  let model = data?.model || 'glm-4-flash'
  if (baseUrl.includes('deepseek.com')) baseUrl = 'https://open.bigmodel.cn/api/paas/v4'
  if (model.startsWith('deepseek')) model = 'glm-4-flash'
  Object.assign(form, { enabled: data?.enabled !== false, provider, baseUrl, apiKey: '', clearApiKey: false, model, temperature: Number(data?.temperature ?? 0.3), maxTokens: Number(data?.maxTokens ?? 2048), timeoutSeconds: Number(data?.timeoutSeconds ?? 60), historyMessageCount: Number(data?.historyMessageCount ?? 12), maskSensitive: data?.maskSensitive !== false, systemPrompt: data?.systemPrompt || '' })
  original.value = snapshot()
}

function payload() {
  return { enabled: form.enabled, provider: form.provider, baseUrl: form.baseUrl, apiKey: form.apiKey || null, clearApiKey: form.clearApiKey, model: form.model, temperature: Number(form.temperature), maxTokens: Number(form.maxTokens), timeoutSeconds: Number(form.timeoutSeconds), historyMessageCount: Number(form.historyMessageCount), maskSensitive: form.maskSensitive, systemPrompt: form.systemPrompt }
}

function validate() {
  if (!form.baseUrl || !/^https?:\/\//i.test(form.baseUrl)) { activeSection.value = 'connection'; ElMessage.warning('请输入有效的 HTTP(S) 接口地址'); return false }
  if (!form.model) { activeSection.value = 'connection'; ElMessage.warning('请输入模型名称'); return false }
  return true
}

function changeProvider(value) {
  if (value === 'OPENAI_COMPATIBLE' && (!form.baseUrl || form.baseUrl.includes('deepseek.com'))) {
    form.baseUrl = 'https://open.bigmodel.cn/api/paas/v4'
    form.model = 'glm-4-flash'
  }
}

async function load() {
  loading.value = true
  try { hydrate(await aiConfigApi()) }
  catch (error) { ElMessage.error(error?.message || 'AI 配置加载失败') }
  finally { loading.value = false }
}

function restore() { if (original.value) Object.assign(form, JSON.parse(original.value)); testResult.value = null }

async function clearSecret() {
  try {
    await ElMessageBox.confirm('保存后将清除数据库中已配置的 API Key，是否继续？', '清除访问凭证', { type: 'warning' })
    form.apiKey = ''; form.clearApiKey = true
  } catch (_) {}
}

async function save() {
  if (!validate()) return
  saving.value = true
  try { hydrate(await aiSaveConfigApi(payload())); testResult.value = null; ElMessage.success('AI 配置已保存并实时生效') }
  catch (error) { ElMessage.error(error?.message || 'AI 配置保存失败') }
  finally { saving.value = false }
}

async function testConnection() {
  if (!validate()) return
  if (!secretAvailable.value) { activeSection.value = 'connection'; ElMessage.warning('请先填写 API Key'); return }
  testing.value = true; testResult.value = null
  try {
    testResult.value = await aiTestConfigApi(payload()); activeSection.value = 'overview'
    if (testResult.value?.success) ElMessage.success('模型连接测试成功')
    else ElMessage.warning(testResult.value?.message || '模型连接测试失败')
  } catch (error) { ElMessage.error(error?.message || '模型连接测试失败') }
  finally { testing.value = false }
}

function formatTime(value) {
  if (!value) return '暂无记录'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value).replace('T', ' ').slice(0, 19)
  return date.toLocaleString('zh-CN', { hour12: false }).replaceAll('/', '-')
}

onMounted(load)
</script>

<style scoped>
.ai-config-page { max-width: 1440px; margin: 0 auto; color: var(--oa-text); }
.page-header { min-height: 116px; display: flex; align-items: center; justify-content: space-between; gap: 24px; padding: 8px 4px 22px; }
.page-kicker { margin: 0 0 7px; color: var(--oa-primary); font-size: 11px; font-weight: 700; letter-spacing: 0; }
.page-header h1 { margin: 0; font-size: 24px; line-height: 1.3; }.page-header p:last-child { margin: 7px 0 0; color: var(--oa-muted); font-size: 13px; }
.header-actions { display: flex; align-items: center; gap: 16px; }.service-state { min-width: 178px; display: flex; align-items: center; gap: 10px; padding-left: 18px; border-left: 1px solid var(--oa-border); }
.service-state .state-dot { width: 9px; height: 9px; flex: 0 0 auto; border-radius: 50%; background: #d99620; box-shadow: 0 0 0 4px rgba(217,150,32,.12); }.service-state.ready .state-dot { background: #18a77c; box-shadow: 0 0 0 4px rgba(24,167,124,.12); }.service-state.disabled .state-dot { background: #929db0; box-shadow: 0 0 0 4px rgba(146,157,176,.12); }.service-state div { display: grid; gap: 3px; }.service-state b { font-size: 12px; }.service-state small { color: var(--oa-muted); font-size: 11px; }
.config-workspace { min-height: 620px; display: grid; grid-template-columns: 236px minmax(0, 1fr); overflow: hidden; border: 0; border-radius: 0; background: transparent; }
.section-nav { display: flex; flex-direction: column; padding: 16px 10px; border-right: 1px solid var(--oa-border); background: var(--oa-surface-muted); }.section-nav button { width: 100%; min-height: 66px; display: grid; grid-template-columns: 30px minmax(0, 1fr) 18px; align-items: center; gap: 8px; margin-bottom: 4px; padding: 10px 9px; border: 0; border-radius: 6px; background: transparent; color: var(--oa-muted); text-align: left; cursor: pointer; }.section-nav button:hover { background: var(--oa-hover); color: var(--oa-text); }.section-nav button.active { background: var(--oa-primary-soft); color: var(--oa-primary); }.section-nav button > .el-icon:first-child { font-size: 18px; }.section-nav button span { display: grid; gap: 3px; }.section-nav button b { color: inherit; font-size: 13px; }.section-nav button small { overflow: hidden; color: var(--oa-muted); font-size: 11px; text-overflow: ellipsis; white-space: nowrap; }.nav-arrow { font-size: 13px; opacity: .7; }
.nav-summary { display: grid; gap: 5px; margin-top: auto; padding: 15px 10px 6px; border-top: 1px solid var(--oa-border); }.nav-summary span, .nav-summary small { color: var(--oa-muted); font-size: 10px; }.nav-summary b { overflow: hidden; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.config-content { min-width: 0; padding: 28px 32px 36px; }.section-title { display: flex; align-items: center; gap: 13px; padding-bottom: 22px; border-bottom: 1px solid var(--oa-border); }.title-icon { width: 40px; height: 40px; display: grid; place-items: center; flex: 0 0 auto; border-radius: 7px; font-size: 20px; }.title-icon.blue { background: var(--oa-primary-soft); color: var(--oa-primary); }.title-icon.mint { background: rgba(15,159,143,.12); color: #0f9f8f; }.title-icon.amber { background: rgba(225,151,30,.13); color: #d99119; }.title-icon.rose { background: rgba(215,72,95,.11); color: #cf4960; }.section-title h2 { margin: 0; font-size: 18px; }.section-title p { margin: 5px 0 0; color: var(--oa-muted); font-size: 12px; }
.switch-row { min-height: 90px; display: flex; align-items: center; justify-content: space-between; gap: 24px; padding: 18px 0; }.switch-row.bordered { border-bottom: 1px solid var(--oa-border); }.switch-row b, .parameter-row b, .prompt-head b { font-size: 13px; }.switch-row p, .parameter-row p, .prompt-head p { margin: 6px 0 0; color: var(--oa-muted); font-size: 11px; line-height: 1.55; }
.readiness-grid { border-top: 1px solid var(--oa-border); }.readiness-item { min-height: 76px; display: grid; grid-template-columns: 38px minmax(0, 1fr) 20px; align-items: center; gap: 13px; border-bottom: 1px solid var(--oa-border); }.readiness-icon { width: 36px; height: 36px; display: grid; place-items: center; border-radius: 7px; }.readiness-icon.ok { background: rgba(24,167,124,.1); color: #15956f; }.readiness-icon.missing { background: var(--oa-surface-muted); color: var(--oa-muted); }.readiness-item > div { display: grid; gap: 5px; }.readiness-item b { font-size: 12px; }.readiness-item small { color: var(--oa-muted); font-size: 11px; }.check-icon { font-size: 16px; }.ok-text { color: #18a77c; }.muted-text { color: #c7cfdb; }
.runtime-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); margin-top: 24px; border: 1px solid var(--oa-border); border-radius: 7px; }.runtime-summary div { min-width: 0; display: grid; gap: 6px; padding: 15px; border-right: 1px solid var(--oa-border); }.runtime-summary div:last-child { border-right: 0; }.runtime-summary span { color: var(--oa-muted); font-size: 10px; }.runtime-summary b { overflow: hidden; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.test-result { display: grid; grid-template-columns: 24px minmax(0, 1fr) auto; align-items: center; gap: 10px; margin-top: 18px; padding: 13px 14px; border: 1px solid; border-radius: 7px; }.test-result.success { border-color: rgba(24,167,124,.22); background: rgba(24,167,124,.06); color: #148b69; }.test-result.failed { border-color: rgba(207,73,96,.2); background: rgba(207,73,96,.05); color: #c44158; }.test-result div { display: grid; gap: 4px; }.test-result b { font-size: 12px; }.test-result span, .test-result small { font-size: 10px; }.test-result span { color: var(--oa-muted); }.test-result small { white-space: nowrap; }
.form-section { padding: 24px 0; border-bottom: 1px solid var(--oa-border); }.field-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 20px; }.field-block { min-width: 0; display: grid; gap: 8px; }.field-block > span { font-size: 12px; font-weight: 600; }
.readonly-field { min-height: 32px; display: flex; align-items: center; padding: 0 12px; border: 1px solid var(--oa-border); border-radius: 4px; background: var(--oa-surface-muted); color: var(--oa-text); font-size: 14px; }.field-block small { color: var(--oa-muted); font-size: 11px; line-height: 1.5; }.field-block code { color: var(--oa-text); font-size: 10px; }.full-width { width: 100%; }.secret-control { display: grid; grid-template-columns: minmax(0, 1fr) 40px; gap: 8px; }.danger-text { color: var(--oa-danger) !important; }
.connection-note, .security-boundary { display: flex; gap: 11px; margin-top: 24px; padding: 14px; border: 1px solid rgba(15,159,143,.2); border-radius: 6px; background: rgba(15,159,143,.06); color: #0d8f81; }.connection-note div, .security-boundary div { display: grid; gap: 5px; }.connection-note b, .security-boundary b { font-size: 12px; }.connection-note span, .security-boundary span { color: var(--oa-muted); font-size: 11px; line-height: 1.55; }
.parameter-row { min-height: 94px; display: flex; align-items: center; justify-content: space-between; gap: 28px; border-bottom: 1px solid var(--oa-border); }.parameter-row > div:first-child { min-width: 0; }.slider-control { width: min(48%, 390px); display: grid; grid-template-columns: minmax(0, 1fr) 42px; align-items: center; gap: 14px; }.slider-control > span { color: var(--oa-text); font-size: 12px; font-weight: 600; text-align: right; }.number-with-unit { display: flex; align-items: center; gap: 8px; }.number-with-unit span { color: var(--oa-muted); font-size: 11px; }
.prompt-editor { padding: 25px 0 0; }.prompt-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 20px; margin-bottom: 13px; }.prompt-head > span { color: var(--oa-muted); font-size: 10px; white-space: nowrap; }.prompt-editor :deep(.el-textarea__inner) { line-height: 1.7; }.security-boundary { border-color: rgba(217,145,25,.22); background: rgba(217,145,25,.07); color: #c58418; }
.action-bar { min-height: 66px; position: sticky; bottom: 0; z-index: 5; display: flex; align-items: center; justify-content: space-between; gap: 20px; margin-top: 14px; padding: 10px 16px; border: 1px solid var(--oa-border); border-radius: 7px; background: color-mix(in srgb, var(--oa-surface) 94%, transparent); box-shadow: 0 8px 25px rgba(20,35,60,.08); backdrop-filter: blur(8px); }.action-bar > div:last-child { display: flex; gap: 9px; }.change-state { display: flex; align-items: center; gap: 8px; color: var(--oa-muted); font-size: 11px; }.change-state span { width: 7px; height: 7px; border-radius: 50%; background: #20ad83; }.change-state span.changed { background: #e29a25; }
@media (max-width: 900px) { .config-workspace { grid-template-columns: 1fr; }.section-nav { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 5px; border-right: 0; border-bottom: 1px solid var(--oa-border); }.section-nav button { min-height: 52px; margin: 0; grid-template-columns: 24px minmax(0, 1fr); }.section-nav button small, .nav-arrow, .nav-summary { display: none; }.runtime-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }.runtime-summary div:nth-child(2) { border-right: 0; }.runtime-summary div:nth-child(-n+2) { border-bottom: 1px solid var(--oa-border); } }
@media (max-width: 650px) { .page-header { align-items: flex-start; }.header-actions { align-items: flex-end; flex-direction: column-reverse; }.service-state { display: none; }.config-content { padding: 22px 17px 28px; }.section-nav { padding: 8px; }.section-nav button { padding: 7px; }.section-nav button b { font-size: 10px; }.field-grid { grid-template-columns: 1fr; }.parameter-row { align-items: flex-start; flex-direction: column; padding: 18px 0; }.slider-control { width: 100%; }.test-result { grid-template-columns: 22px minmax(0, 1fr); }.test-result small { grid-column: 2; }.action-bar { align-items: flex-start; flex-direction: column; }.action-bar > div:last-child { width: 100%; }.action-bar .el-button { flex: 1; } }

/* 与系统管理其他页面保持一致：正文 14px，辅助信息不小于 12px。 */
.ai-config-page { font-size: 14px; }
.page-kicker { font-size: 12px; }
.service-state b, .section-nav button b, .nav-summary b, .readiness-item b,
.runtime-summary b, .test-result b, .switch-row b, .parameter-row b,
.prompt-head b, .field-block > span, .connection-note b, .security-boundary b { font-size: 14px; }
.service-state small, .section-nav button small, .nav-summary span, .nav-summary small,
.readiness-item small, .runtime-summary span, .test-result span, .test-result small,
.field-block small, .field-block code, .slider-control > span, .number-with-unit span,
.prompt-head > span, .change-state { font-size: 12px; }
.switch-row p, .parameter-row p, .prompt-head p,
.connection-note span, .security-boundary span, .section-title p { font-size: 13px; }
.section-title h2 { font-size: 18px; }
.config-content :deep(.el-input__inner), .config-content :deep(.el-textarea__inner),
.config-content :deep(.el-select__placeholder), .config-content :deep(.el-button) { font-size: 14px; }
</style>
