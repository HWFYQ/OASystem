const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { webcrypto } = require('node:crypto')
const { test } = require('node:test')
const vm = require('node:vm')
const vue = require('vue')
const { parse } = require('@vue/compiler-sfc')

const source = readFileSync(resolve(__dirname, '../src/views/ai/assistant.vue'), 'utf8')
const script = parse(source).descriptor.scriptSetup.content
const helpers = readFileSync(resolve(__dirname, '../src/views/ai/execution.js'), 'utf8')
const plain = value => JSON.parse(JSON.stringify(value))
const deferred = () => {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}
const settle = () => new Promise(resolve => setImmediate(resolve))
const run = (id = 'run-1', status = 'RUNNING', actions = []) => ({ executionId: id, conversationId: 10, status, actions, artifacts: [] })
const pendingAction = () => ({ actionId: 'action-1', toolName: 'submitExpenseProcess', status: 'PENDING', args: { subject: 'Travel', totalMoney: 20 } })

function mockModule(values, context) {
  return new vm.SyntheticModule(Object.keys(values), function () {
    for (const [name, value] of Object.entries(values)) this.setExport(name, value)
  }, { context })
}

async function assistant(overrides = {}, confirmation = async () => true) {
  const timers = new Map(), calls = { submissions: [], queries: [], decisions: [], confirmations: [] }
  let timerId = 0, unmount = () => {}
  const context = vm.createContext({
    crypto: webcrypto, Date,
    setTimeout: fn => { timers.set(++timerId, fn); return timerId },
    clearTimeout: id => timers.delete(id)
  })
  const api = {
    aiCapabilitiesApi: async () => ({}), aiConversationsApi: async () => [],
    aiMessagesApi: async () => [], aiDeleteConversationApi: async () => {}, aiArtifactDownloadApi: async () => {},
    aiChatApi: async () => run(), aiExecutionApi: async () => run(), aiDecideActionApi: async () => run('run-1', 'SUCCEEDED'),
    aiStopExecutionApi: async () => run('run-1', 'CANCELLED'), aiRegenerateExecutionApi: async () => run(),
    ...overrides
  }
  for (const [name, target] of [['aiChatApi', 'submissions'], ['aiExecutionApi', 'queries'], ['aiDecideActionApi', 'decisions']]) {
    const implementation = api[name]
    api[name] = (...args) => { calls[target].push(args); return implementation(...args) }
  }
  const execution = new vm.SourceTextModule(helpers, { context })
  await execution.link(() => { throw new Error('Unexpected helper import') })
  const modules = {
    vue: mockModule({ ...vue, onMounted: () => {}, onUnmounted: fn => { unmount = fn } }, context),
    'vue-router': mockModule({ useRoute: () => ({ fullPath: '/ai', query: {} }) }, context),
    'element-plus': mockModule({ ElMessage: { error() {}, success() {} }, ElMessageBox: {
      confirm: (...args) => { calls.confirmations.push(args); return confirmation(...args) }
    } }, context),
    '@element-plus/icons-vue': mockModule(Object.fromEntries(['ArrowDown', 'ArrowLeft', 'ArrowRight', 'ChatLineRound', 'Clock',
      'CopyDocument', 'Cpu', 'Delete', 'Document', 'EditPen', 'Lock', 'MagicStick', 'Message', 'Operation',
      'Plus', 'Promotion', 'Refresh', 'Tickets', 'User', 'VideoPause', 'Warning'].map(name => [name, {}])), context),
    '@/api/ai': mockModule(api, context),
    './components/AiScheduledTasks.vue': mockModule({ default: {} }, context),
    './components/AiExecutionResult.vue': mockModule({ default: {} }, context),
    './execution': execution
  }
  const module = new vm.SourceTextModule(script + `
    export { capabilities, messages, draft, sending, canSend, activeConversationId, activeView,
      sendMessage, retrySubmission, openConversation, newConversation, mergeExecution,
      schedulePolling, refreshExecution, decideAction }`, { context })
  await module.link(name => modules[name])
  await module.evaluate()
  const state = module.namespace
  state.capabilities.value = { configured: true, chat: true, draft: true, summarize: true, toolsEnabled: true }
  const tick = async () => {
    const pending = [...timers.values()]
    timers.clear()
    await Promise.all(pending.map(fn => fn()))
  }
  return { state, calls, timers, tick, unmount: () => unmount(), helpers: execution.namespace }
}

test('ordinary chat queues one task without requiring mail settings or authorization', async () => {
  const { state, calls, timers } = await assistant()
  state.draft.value = 'Summarize my tasks'
  await state.sendMessage()
  assert.equal(calls.submissions.length, 1)
  assert.equal(state.messages.value.length, 2)
  assert.equal(state.activeConversationId.value, 10)
  assert.equal(state.messages.value[1].status, 'RUNNING')
  assert.equal(state.canSend.value, false)
  assert.match(calls.submissions[0][0].requestKey, /^[a-zA-Z0-9_-]{16,80}$/)
  assert.deepEqual(Object.keys(calls.submissions[0][0]).sort(), ['content', 'conversationId', 'mode', 'requestKey'])
  assert.equal(timers.size, 1)
})

test('uncertain submission retries the same key without duplicating the user message', async () => {
  let fail = true
  const { state, calls } = await assistant({ aiChatApi: async () => {
    if (fail) throw new Error('timeout')
    return run('run-1', 'SUCCEEDED')
  } })
  state.draft.value = 'Generate a report'
  await state.sendMessage()
  assert.match(state.messages.value[0].submitError, /timeout/)
  state.draft.value = 'Other request'
  assert.equal(state.canSend.value, false)
  const key = calls.submissions[0][0].requestKey
  fail = false
  await state.retrySubmission(state.messages.value[0])
  assert.equal(calls.submissions[1][0].requestKey, key)
  assert.equal(state.messages.value.filter(message => message.role === 'user').length, 1)
  assert.equal(state.messages.value[0].submitError, '')
})

test('newer conversation wins when old history finishes late', async () => {
  const first = deferred(), second = deferred()
  const { state } = await assistant({ aiMessagesApi: id => id === 1 ? first.promise : second.promise })
  const old = state.openConversation({ conversationId: 1 })
  const latest = state.openConversation({ conversationId: 2 })
  second.resolve([{ role: 'assistant', content: 'New history' }])
  await latest
  first.resolve([{ role: 'assistant', content: 'Stale history' }])
  await old
  assert.equal(state.activeConversationId.value, 2)
  assert.equal(state.messages.value[0].content, 'New history')
})

test('submission finishing after new conversation cannot insert stale execution', async () => {
  const request = deferred()
  const { state, timers } = await assistant({ aiChatApi: () => request.promise })
  state.draft.value = 'Old request'
  const sending = state.sendMessage()
  state.newConversation()
  request.resolve(run())
  await sending
  assert.equal(state.activeConversationId.value, null)
  assert.equal(state.messages.value.length, 0)
  assert.equal(state.sending.value, false)
  assert.equal(timers.size, 0)
})

test('poll requests are deduplicated and stale responses cannot change another view', async () => {
  const request = deferred()
  const { state, calls, timers } = await assistant({ aiExecutionApi: () => request.promise })
  state.mergeExecution(run())
  const message = state.messages.value[0]
  const first = state.refreshExecution(message), second = state.refreshExecution(message)
  await settle()
  assert.equal(calls.queries.length, 1)
  state.newConversation()
  request.resolve(run('run-1', 'SUCCEEDED'))
  await Promise.all([first, second])
  assert.equal(state.messages.value.length, 0)
  assert.equal(timers.size, 0)
})

test('three poll failures stop polling and manual refresh can recover', async () => {
  let fail = true
  const { state, timers, tick } = await assistant({ aiExecutionApi: async () => {
    if (fail) throw new Error('Status unavailable')
    return run('run-1', 'SUCCEEDED')
  } })
  state.mergeExecution(run())
  state.schedulePolling()
  await tick(); await tick(); await tick()
  assert.equal(state.messages.value[0].pollFailures, 3)
  assert.equal(state.messages.value[0].pollError, 'Status unavailable')
  assert.equal(timers.size, 0)
  fail = false
  await state.refreshExecution(state.messages.value[0])
  assert.equal(state.messages.value[0].status, 'SUCCEEDED')
  assert.equal(state.messages.value[0].pollError, '')
})

test('unmount cancels timers and ignores already inflight polling responses', async () => {
  const request = deferred()
  const { state, timers, tick, unmount } = await assistant({ aiExecutionApi: () => request.promise })
  state.mergeExecution(run())
  state.schedulePolling()
  const active = tick()
  await settle()
  unmount()
  request.resolve(run('run-1', 'SUCCEEDED'))
  await active
  assert.equal(timers.size, 0)
  assert.equal(state.messages.value[0].status, 'RUNNING')
})

test('confirmation requires explicit approval and submits only stored action identifiers', async () => {
  const modal = deferred()
  const { state, calls } = await assistant({}, () => modal.promise)
  state.mergeExecution(run('run-1', 'WAITING_CONFIRMATION', [pendingAction()]))
  const message = state.messages.value[0], action = message.actions[0]
  const first = state.decideAction(message, action, true)
  await state.decideAction(message, action, true)
  assert.equal(calls.confirmations.length, 1)
  assert.equal(calls.decisions.length, 0)
  modal.resolve(true)
  await first
  assert.deepEqual(plain(calls.decisions), [['run-1', 'action-1', true]])
  assert.equal(state.messages.value[0].status, 'SUCCEEDED')
})

test('dismissing confirmation or switching conversation never dispatches an operation', async () => {
  for (const switchView of [false, true]) {
    const modal = deferred()
    const { state, calls } = await assistant({}, () => modal.promise)
    state.mergeExecution(run('run-1', 'WAITING_CONFIRMATION', [pendingAction()]))
    const message = state.messages.value[0], action = message.actions[0]
    const decision = state.decideAction(message, action, true)
    if (switchView) { state.newConversation(); modal.resolve(true) }
    else modal.reject(new Error('cancel'))
    await decision
    assert.equal(calls.decisions.length, 0)
    assert.equal(action.busy, false)
  }
})

test('cancel posts a negative decision and failed executions cannot confirm stale actions', async () => {
  const { state, calls } = await assistant()
  state.mergeExecution(run('run-1', 'FAILED', [pendingAction()]))
  await state.decideAction(state.messages.value[0], state.messages.value[0].actions[0], true)
  assert.equal(calls.decisions.length, 0)
  state.mergeExecution(run('run-1', 'WAITING_CONFIRMATION', [pendingAction()]))
  await state.decideAction(state.messages.value[0], state.messages.value[0].actions[0], false)
  assert.deepEqual(plain(calls.decisions), [['run-1', 'action-1', false]])
  assert.equal(calls.confirmations.length, 0)
})

test('uncertain action response only refreshes receipt and never replays submission', async () => {
  const { state, calls } = await assistant({
    aiDecideActionApi: async () => { throw new Error('Response lost') },
    aiExecutionApi: async () => run('run-1', 'WAITING_CONFIRMATION', [{ ...pendingAction(), status: 'DELIVERING' }])
  })
  state.mergeExecution(run('run-1', 'WAITING_CONFIRMATION', [pendingAction()]))
  const message = state.messages.value[0]
  await state.decideAction(message, message.actions[0], true)
  assert.equal(calls.decisions.length, 1)
  assert.equal(calls.queries.length, 1)
  assert.equal(calls.submissions.length, 0)
  assert.equal(message.actions[0].status, 'DELIVERING')
})

test('natural language schedule drafts still open the editor instead of a mail operation', async () => {
  const { state, calls } = await assistant({ aiChatApi: async () => ({ type: 'scheduled-task-draft', content: 'Check timing', scheduleDraft: { name: 'Daily report' } }) })
  state.draft.value = 'Every day at 7:15 summarize my tasks'
  await state.sendMessage()
  assert.equal(state.activeView.value, 'tasks')
  assert.equal(calls.decisions.length, 0)
  assert.equal(state.messages.value[1].scheduleDraft.name, 'Daily report')
})

async function fileHelpers() {
  const calls = { clicks: [], revoked: [], removed: 0 }, timers = []
  const context = vm.createContext({
    setTimeout: fn => timers.push(fn),
    URL: { createObjectURL: () => 'blob:test', revokeObjectURL: value => calls.revoked.push(value) },
    document: { body: { appendChild() {} }, createElement: () => {
      const anchor = { click() { calls.clicks.push({ name: anchor.download, href: anchor.href }) }, remove() { calls.removed++ } }
      return anchor
    } }
  })
  const module = new vm.SourceTextModule(helpers, { context })
  await module.link(() => { throw new Error('Unexpected helper import') })
  await module.evaluate()
  return { state: module.namespace, calls, timers }
}

test('mail delivery remains pending and action review keeps draft and send semantics distinct', async () => {
  const { state } = await fileHelpers()
  assert.equal(state.needsPolling(run('run-1', 'WAITING_CONFIRMATION', [{ status: 'DELIVERING' }])), true)
  assert.equal(state.canConfirm(run('run-1', 'FAILED'), pendingAction()), false)
  assert.equal(state.actionFields({ args: { action: 'DRAFT' } })[0].value, '仅保存草稿，不发送')
  assert.equal(state.actionFields({ args: { action: 'SEND' } })[0].value, '发送邮件')
})

test('download uses real blob sanitized UTF8 filename and releases the object URL', async () => {
  const { state, calls, timers } = await fileHelpers()
  await state.downloadArtifact({ data: new Blob(['Report']), headers: {
    'content-disposition': "attachment; filename*=UTF-8''" + encodeURIComponent('../周报.txt')
  } }, 'fallback.txt')
  assert.equal(calls.clicks[0].name, '.._周报.txt')
  assert.equal(calls.clicks[0].href, 'blob:test')
  assert.equal(calls.removed, 1)
  timers.forEach(fn => fn())
  assert.deepEqual(calls.revoked, ['blob:test'])
})

test('JSON error and empty file responses never create a fake download', async () => {
  const { state, calls } = await fileHelpers()
  await assert.rejects(state.downloadArtifact({ data: new Blob(['{"msg":"Access denied"}'], { type: 'application/json' }) }), /Access denied/)
  await assert.rejects(state.downloadArtifact({ data: new Blob([]) }), /文件内容为空/)
  assert.equal(calls.clicks.length, 0)
})
