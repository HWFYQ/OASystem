const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { test } = require('node:test')
const vm = require('node:vm')
const vue = require('vue')
const { parse } = require('@vue/compiler-sfc')

const source = readFileSync(resolve(__dirname, '../src/views/ai/components/AiScheduledTasks.vue'), 'utf8')
const script = parse(source).descriptor.scriptSetup.content
const apiNames = ['aiScheduledTasksApi', 'aiScheduledTaskDetailApi', 'aiSaveScheduledTaskApi', 'aiEnableScheduledTaskApi',
  'aiDeleteScheduledTaskApi', 'aiRunScheduledTaskApi', 'aiScheduledTaskRunsApi', 'aiScheduledMailAccountsApi', 'aiScheduledMailRecipientsApi',
  'aiParseScheduledTaskApi']

function mockModule(values, context) {
  return new vm.SyntheticModule(Object.keys(values), function () {
    for (const [name, value] of Object.entries(values)) this.setExport(name, value)
  }, { context })
}

async function editor(accountRequest = async () => [], recipientRequest = async () => []) {
  const calls = { accounts: 0, recipients: [], saves: [], messages: [] }
  const timers = new Map()
  let timerId = 0
  let unmount = () => {}
  const context = vm.createContext({
    defineProps: () => ({ modes: [{ value: 'CHAT', enabled: true }], canManage: true, configured: true }),
    defineEmits: () => () => {}, defineExpose: () => {}, setInterval, clearInterval,
    setTimeout: fn => { timers.set(++timerId, fn); return timerId },
    clearTimeout: id => timers.delete(id),
    document: { hidden: false }
  })
  const api = Object.fromEntries(apiNames.map(name => [name, async () => []]))
  api.aiScheduledTasksApi = async () => ({ records: [], total: 0 })
  api.aiScheduledTaskDetailApi = async () => ({})
  api.aiScheduledMailAccountsApi = () => { calls.accounts++; return accountRequest() }
  api.aiScheduledMailRecipientsApi = prefix => { calls.recipients.push(prefix); return recipientRequest(prefix) }
  api.aiSaveScheduledTaskApi = async (id, payload) => { calls.saves.push({ id, payload }) }
  const messages = { success: value => calls.messages.push(value), warning: () => {} }
  const modules = {
    vue: mockModule({ ...vue, onMounted: () => {}, onUnmounted: fn => { unmount = fn } }, context),
    'element-plus': mockModule({ ElMessage: messages, ElMessageBox: {} }, context),
    '@element-plus/icons-vue': mockModule(Object.fromEntries(
      ['Clock', 'Delete', 'EditPen', 'List', 'Plus', 'Refresh', 'Search', 'VideoPlay'].map(name => [name, {}])), context),
    '@/api/ai': mockModule(api, context)
  }
  const module = new vm.SourceTextModule(script + `
    export { edit, form, formRef, editorOpen, extraAction, mailEnabled, toggleMail,
      deliveryChanged, accounts, accountsError, accountsLoading, loadAccounts, save, openDraft,
      recipients, recipientsLoading, recipientsError, recipientQuery, canCreateRecipient,
      recipientEmptyText, searchRecipients, recipientsChanged, clearRecipients }`, { context })
  await module.link(name => modules[name])
  await module.evaluate()
  const result = module.namespace
  result.formRef.value = { clearValidate() {}, validate: async () => true }
  const flushSearch = () => {
    const pending = [...timers.values()]
    timers.clear()
    return Promise.all(pending.map(fn => fn()))
  }
  return { state: result, calls, flushSearch, unmount: () => unmount() }
}

const settle = () => new Promise(resolve => setImmediate(resolve))
const options = () => ({ deliveryAction: 'SEND', mailAccountId: 1,
  mailTo: ['recipient@example.com'], mailSubject: 'Report', sendAuthorized: true })

test('new ordinary task keeps optional actions closed without loading mail accounts', async () => {
  const { state, calls } = await editor()
  state.edit()
  await state.loadAccounts()
  assert.equal(state.extraAction.value, '')
  assert.equal(state.mailEnabled.value, false)
  assert.equal(state.form.options.deliveryAction, 'NONE')
  assert.equal(calls.accounts, 0)
  state.form.mode = 'MAIL'
  assert.equal(state.mailEnabled.value, false)
})

test('mail is optin and starts with draft rather than automatic sending', async () => {
  const { state, calls } = await editor(async () => [{ id: 1 }])
  state.edit()
  state.toggleMail(true)
  await settle()
  assert.equal(state.form.options.deliveryAction, 'DRAFT')
  assert.equal(state.form.options.sendAuthorized, false)
  assert.equal(calls.accounts, 1)
  assert.equal(state.accounts.value[0].id, 1)
})

test('existing mail tasks expand their saved settings without changing their action', async () => {
  const { state, calls } = await editor(async () => [{ id: 1 }])
  state.edit({ taskId: 8, options: options() })
  await settle()
  assert.equal(state.extraAction.value, 'mail')
  assert.equal(state.form.options.deliveryAction, 'SEND')
  assert.equal(state.form.options.mailAccountId, 1)
  assert.equal(calls.accounts, 1)
  state.deliveryChanged()
  assert.equal(state.form.options.sendAuthorized, false)
})

test('disabling email clears private fields and saves an ordinary task after account errors', async () => {
  const { state, calls } = await editor(async () => { throw new Error('account request failed') })
  state.edit({ name: 'Daily report', prompt: 'Summarize my work', options: options() })
  await settle()
  assert.equal(state.accountsError.value, 'account request failed')
  state.toggleMail(false)
  await vue.nextTick()
  assert.equal(state.accountsError.value, '')
  assert.equal(state.form.options.mailAccountId, null)
  assert.equal(state.form.options.mailTo.length, 0)
  assert.equal(state.form.options.mailSubject, '')
  assert.equal(state.form.options.sendAuthorized, false)
  await state.save()
  assert.equal(calls.saves.length, 1)
  assert.equal(calls.saves[0].payload.options.deliveryAction, 'NONE')
  assert.equal(calls.saves[0].payload.options.sendAuthorized, false)
})

test('late account failure cannot contaminate a different task editor', async () => {
  let rejectAccount
  const { state } = await editor(() => new Promise((_resolve, reject) => { rejectAccount = reject }))
  state.edit({ options: options() })
  assert.equal(state.accountsLoading.value, true)
  state.toggleMail(false)
  state.edit()
  rejectAccount(new Error('stale permission error'))
  await settle()
  assert.equal(state.accountsError.value, '')
  assert.equal(state.accountsLoading.value, false)
  assert.equal(state.accounts.value.length, 0)
})

test('closing editor ignores late results and does not block loading another mail task', async () => {
  const pending = []
  const { state, calls } = await editor(() => new Promise(resolve => pending.push(resolve)))
  state.edit({ taskId: 1, options: options() })
  state.editorOpen.value = false
  await vue.nextTick()
  state.edit({ taskId: 2, options: options() })
  assert.equal(calls.accounts, 2)
  pending[0]([{ id: 99 }])
  await settle()
  assert.equal(state.accounts.value.length, 0)
  assert.equal(state.accountsLoading.value, true)
  pending[1]([{ id: 2 }])
  await settle()
  assert.equal(state.accounts.value[0].id, 2)
  assert.equal(state.accountsLoading.value, false)
})

test('natural language mail draft never inherits automatic send consent', async () => {
  const { state } = await editor()
  state.openDraft({ options: options() })
  assert.equal(state.extraAction.value, 'mail')
  assert.equal(state.form.options.sendAuthorized, false)
})

test('mail lookup API errors are handled inline without a duplicate global toast', async () => {
  const calls = []
  const context = vm.createContext({})
  const module = new vm.SourceTextModule(readFileSync(resolve(__dirname, '../src/api/ai.js'), 'utf8'), { context })
  const httpModule = mockModule({ http: { get: (...args) => { calls.push(args); return Promise.resolve([]) } } }, context)
  const userModule = mockModule({ useUserStore: () => ({ userInfo: {} }) }, context)
  await module.link(name => name === '@/stores/user' ? userModule : httpModule)
  await module.evaluate()
  await module.namespace.aiScheduledMailAccountsApi()
  await module.namespace.aiScheduledMailRecipientsApi('liw+tag')
  assert.equal(calls[0][0], '/api/ai/scheduled-tasks/mail-accounts')
  assert.equal(calls[0][2].silent, true)
  assert.equal(calls[1][0], '/api/ai/scheduled-tasks/mail-recipients')
  assert.equal(calls[1][1].prefix, 'liw+tag')
  assert.equal(calls[1][2].silent, true)
})

test('typing is debounced and only the latest nonempty prefix reaches the backend', async () => {
  const { state, calls, flushSearch } = await editor(undefined, async prefix => [{ address: `${prefix}@example.com`, name: 'Test' }])
  state.edit({ options: options() })
  state.searchRecipients('l')
  state.searchRecipients('li')
  state.searchRecipients(' liw ')
  assert.equal(calls.recipients.length, 0)
  assert.equal(state.recipientsLoading.value, true)
  assert.equal(state.canCreateRecipient.value, false)
  await flushSearch()
  assert.deepEqual(calls.recipients, ['liw'])
  assert.equal(state.recipients.value[0].address, 'liw@example.com')
  assert.equal(state.recipientsLoading.value, false)
})

test('ordinary tasks and empty or excessively long prefixes never search the directory', async () => {
  const { state, calls, flushSearch } = await editor()
  state.edit()
  state.searchRecipients('liw')
  await flushSearch()
  assert.equal(calls.recipients.length, 0)
  state.toggleMail(true)
  state.searchRecipients('liw')
  state.searchRecipients('  ')
  await flushSearch()
  assert.equal(calls.recipients.length, 0)
  state.searchRecipients('x'.repeat(255))
  await flushSearch()
  assert.equal(calls.recipients.length, 0)
  assert.match(state.recipientsError.value, /254/)
})

test('late successful search cannot replace suggestions for a newer prefix', async () => {
  const pending = []
  const { state, flushSearch } = await editor(undefined, () => new Promise(resolve => pending.push(resolve)))
  state.edit({ options: options() })
  state.searchRecipients('li')
  const first = flushSearch()
  state.searchRecipients('liw')
  const second = flushSearch()
  pending[1]([{ address: 'liwei@example.com' }])
  await second
  pending[0]([{ address: 'lin@example.com' }])
  await first
  assert.equal(state.recipients.value[0].address, 'liwei@example.com')
  assert.equal(state.recipientsLoading.value, false)
})

test('late search failure cannot reset a newer pending request or show a stale error', async () => {
  const pending = []
  const { state, flushSearch } = await editor(undefined, () => new Promise((resolve, reject) => pending.push({ resolve, reject })))
  state.edit({ options: options() })
  state.searchRecipients('li')
  const first = flushSearch()
  state.searchRecipients('liw')
  const second = flushSearch()
  pending[0].reject(new Error('stale failure'))
  await first
  assert.equal(state.recipientsError.value, '')
  assert.equal(state.recipientsLoading.value, true)
  pending[1].resolve([{ address: 'liwei@example.com' }])
  await second
  assert.equal(state.recipients.value[0].address, 'liwei@example.com')
})

test('search failure is retryable and still allows a complete external mailbox', async () => {
  let fail = true
  const { state, flushSearch } = await editor(undefined, async () => {
    if (fail) throw new Error('directory unavailable')
    return [{ address: 'liwei@example.com' }]
  })
  state.edit({ options: options() })
  state.searchRecipients('outside+tag@example.com')
  await flushSearch()
  assert.equal(state.recipientsError.value, 'directory unavailable')
  assert.equal(state.recipientsLoading.value, false)
  assert.equal(state.canCreateRecipient.value, true)
  fail = false
  state.searchRecipients(state.recipientQuery.value)
  await flushSearch()
  assert.equal(state.recipientsError.value, '')
  assert.equal(state.recipients.value.length, 1)
})

test('selecting recipients preserves other selections deduplicates addresses and revokes send consent', async () => {
  const { state, flushSearch } = await editor(undefined, async () => [{ address: 'liwei@example.com' }])
  state.edit({ name: 'Daily report', prompt: 'Summarize my work', options: options() })
  state.searchRecipients('liw')
  await flushSearch()
  assert.deepEqual(Array.from(state.form.options.mailTo), ['recipient@example.com'])
  assert.equal(state.form.options.sendAuthorized, true)
  state.recipientsChanged(['recipient@example.com', 'LIWEI@example.com', ' liwei@example.com ', 'outside+tag@example.com'])
  assert.deepEqual(Array.from(state.form.options.mailTo), ['recipient@example.com', 'liwei@example.com', 'outside+tag@example.com'])
  assert.equal(state.form.options.sendAuthorized, false)
  assert.equal(state.recipients.value.length, 0)
  assert.equal(state.recipientQuery.value, '')
  state.searchRecipients('other')
  await flushSearch()
  assert.equal(state.form.options.mailTo.length, 3)
  state.clearRecipients()
  assert.equal(state.form.options.mailTo.length, 3)
})

test('closing editor disabling mail switching tasks and unmounting cancel pending searches', async () => {
  for (const action of ['close', 'disable', 'switch', 'unmount']) {
    const { state, calls, flushSearch, unmount } = await editor()
    state.edit({ options: options() })
    state.searchRecipients('liw')
    if (action === 'close') { state.editorOpen.value = false; await vue.nextTick() }
    if (action === 'disable') state.toggleMail(false)
    if (action === 'switch') state.edit({ taskId: 2, options: options() })
    if (action === 'unmount') unmount()
    await flushSearch()
    assert.equal(calls.recipients.length, 0, action)
    assert.equal(state.recipientQuery.value, '', action)
    assert.equal(state.recipientsLoading.value, false, action)
  }
})

test('closed or replaced editors never receive in flight search responses', async () => {
  for (const action of ['close', 'disable', 'switch', 'unmount']) {
    let finish
    const { state, flushSearch, unmount } = await editor(undefined, () => new Promise(resolve => { finish = resolve }))
    state.edit({ options: options() })
    state.searchRecipients('liw')
    const request = flushSearch()
    if (action === 'close') { state.editorOpen.value = false; await vue.nextTick() }
    if (action === 'disable') state.toggleMail(false)
    if (action === 'switch') state.edit({ taskId: 2, options: options() })
    if (action === 'unmount') unmount()
    finish([{ address: 'liwei@example.com' }])
    await request
    assert.equal(state.recipients.value.length, 0, action)
    assert.equal(state.recipientsLoading.value, false, action)
    assert.equal(state.recipientsError.value, '', action)
  }
})

test('recipient template wires remote options and restricts creation to full email addresses', () => {
  const template = parse(source).descriptor.template.content
  assert.match(template, /:remote-method="searchRecipients"/)
  assert.match(template, /:allow-create="canCreateRecipient"/)
  assert.match(template, /:debounce="0"/)
  assert.match(template, /v-for="recipient in recipients"/)
  assert.match(template, /:label="recipient.address"/)
  assert.match(template, /@change="recipientsChanged"/)
  assert.match(template, /:multiple-limit="20"/)
})
