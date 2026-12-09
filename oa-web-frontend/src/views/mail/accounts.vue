<template>
  <div class="page-container account-page">
    <div class="account-head">
      <div>
        <h2>邮箱账号</h2>
        <p>管理写邮件时可选用的发件账号；外部账号可用于投递到系统外真实邮箱</p>
      </div>
      <el-button type="primary" :icon="Plus" @click="openDialog()">新增账号</el-button>
    </div>

    <section class="table-panel">
      <el-table v-loading="loading" :data="accounts" style="width:100%">
        <el-table-column label="账号" min-width="260">
          <template #default="{ row }">
            <div class="account-cell">
              <el-avatar :size="34" :style="{ background: row.color }">{{ row.email.charAt(0).toUpperCase() }}</el-avatar>
              <div>
                <b>{{ row.name }}</b>
                <span>{{ row.email }}</span>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="120"><template #default="{ row }">{{ typeLabel(row.type) }}</template></el-table-column>
        <el-table-column label="用途" width="120">
          <template #default="{ row }">
            <el-tag :type="row.external ? 'success' : 'info'" effect="light" size="small">{{ row.external ? '外部 SMTP' : '仅站内' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'info'" effect="light">{{ row.enabled ? '启用' : '停用' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="收信" width="100">
          <template #default="{ row }"><el-tag v-if="row.receiveEnabled" type="success" effect="plain" size="small">已开启</el-tag><span v-else class="muted">—</span></template>
        </el-table-column>
        <el-table-column label="默认账号" width="120">
          <template #default="{ row }"><el-tag v-if="row.isDefault" type="warning" effect="plain"><el-icon><StarFilled /></el-icon> 默认</el-tag><span v-else class="muted">—</span></template>
        </el-table-column>
        <el-table-column label="操作" width="200" align="right">
          <template #default="{ row }">
            <el-tooltip content="测试发信连接"><el-button link type="success" :icon="Connection" @click="testAccount(row)" /></el-tooltip>
            <el-tooltip content="立即收取邮件"><el-button :disabled="!row.external || !row.receiveEnabled" link type="primary" :icon="RefreshRight" @click="pullMail(row)" /></el-tooltip>
            <el-tooltip content="设为默认"><el-button :disabled="row.isDefault" link type="warning" :icon="Star" @click="setDefault(row)" /></el-tooltip>
            <el-tooltip content="编辑"><el-button :disabled="row.builtin" link type="primary" :icon="EditPen" @click="openDialog(row)" /></el-tooltip>
            <el-tooltip content="删除"><el-button :disabled="row.builtin" link type="danger" :icon="Delete" @click="removeAccount(row)" /></el-tooltip>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !accounts.length" description="尚未配置邮箱账号" :image-size="110" />
    </section>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑邮箱账号' : '新增邮箱账号'" width="560px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px">
        <el-form-item label="账号名称" prop="name"><el-input v-model="form.name" maxlength="30" placeholder="例如：工作邮箱" /></el-form-item>
        <el-form-item label="邮箱地址" prop="email"><el-input v-model="form.email" maxlength="100" placeholder="name@company.com" /></el-form-item>
        <el-form-item label="邮箱类型"><el-select v-model="form.type" style="width:100%"><el-option label="企业邮箱" :value="1" /><el-option label="QQ 邮箱" :value="2" /><el-option label="Gmail" :value="3" /><el-option label="其他" :value="9" /></el-select></el-form-item>

        <el-form-item label="外发账号">
          <el-switch v-model="form.external" active-text="外部 SMTP（可发送到系统外邮箱）" inactive-text="公司邮箱（仅系统内）" />
          <div class="form-tip">关闭时只能给系统内用户发站内信；开启后可用于真实邮箱外发</div>
        </el-form-item>

        <template v-if="form.external">
          <el-form-item label="SMTP 服务器" prop="smtpHost"><el-input v-model="form.smtpHost" maxlength="100" placeholder="smtp.qq.com" /></el-form-item>
          <el-form-item label="SMTP 端口" prop="smtpPort">
            <el-input-number v-model="form.smtpPort" :min="1" :max="65535" controls-position="right" style="width:100%" />
          </el-form-item>
          <el-form-item label="SSL">
            <el-switch v-model="form.smtpSsl" active-text="启用（465端口）" inactive-text="关闭（587端口走STARTTLS）" />
            <div class="form-tip">QQ/163 一般用 465 + SSL；Gmail/企业邮箱可用 587 + 关闭 SSL</div>
          </el-form-item>
          <el-form-item label="授权码/密码" prop="smtpPwd">
            <el-input v-model="form.smtpPwd" type="password" show-password maxlength="100" placeholder="QQ邮箱填16位SMTP授权码" />
          </el-form-item>

          <el-form-item label="收取邮件">
            <el-switch v-model="form.receiveEnabled" active-text="开启（拉取到系统收件箱）" inactive-text="不收取" />
            <div class="form-tip">开启后系统定时用 IMAP 把该邮箱收到的邮件拉进系统收件箱</div>
          </el-form-item>

          <template v-if="form.receiveEnabled">
            <el-form-item label="IMAP 服务器" prop="imapHost"><el-input v-model="form.imapHost" maxlength="100" placeholder="imap.qq.com" /></el-form-item>
            <el-form-item label="IMAP 端口" prop="imapPort">
              <el-input-number v-model="form.imapPort" :min="1" :max="65535" controls-position="right" style="width:100%" />
            </el-form-item>
            <el-form-item label="IMAP SSL">
              <el-switch v-model="form.imapSsl" active-text="启用（993端口）" inactive-text="关闭（143端口）" />
            </el-form-item>
            <el-form-item label=" ">
              <el-button :icon="Connection" :disabled="!editingId" @click="testReceive">测试 IMAP 收信连接</el-button>
              <div class="form-tip">授权码与 SMTP 共用；QQ邮箱需在「设置 → 账户」同时开启 IMAP 服务</div>
            </el-form-item>
          </template>
        </template>

        <el-form-item label="账号状态"><el-switch v-model="form.enabled" active-text="启用" inactive-text="停用" /></el-form-item>
        <el-form-item label="默认账号"><el-switch v-model="form.isDefault" active-text="设为默认" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="dialogVisible = false">取消</el-button><el-button type="primary" @click="submit">保存</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Connection, Delete, EditPen, Plus, RefreshRight, Star, StarFilled } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { mailAccountAddApi, mailAccountDefaultApi, mailAccountDeleteApi, mailAccountListApi, mailAccountUpdateApi, mailAccountTestApi, mailAccountTestReceiveApi, mailPullApi } from '@/api/mail'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)
const loading = ref(false)
const accounts = ref([])
const dialogVisible = ref(false)
const editingId = ref(null)
const formRef = ref(null)
const colors = ['#368bff', '#ef6b73', '#e7a42e', '#18b99a', '#8b6ee8']
const form = reactive({
  name: '', email: '', type: 1, enabled: true, isDefault: false,
  external: false, smtpHost: 'smtp.qq.com', smtpPort: 465, smtpSsl: true, smtpPwd: '',
  receiveEnabled: false, imapHost: 'imap.qq.com', imapPort: 993, imapSsl: true
})
const rules = {
  name: [{ required: true, message: '请输入账号名称', trigger: 'blur' }],
  email: [{ required: true, message: '请输入邮箱地址', trigger: 'blur' }, { type: 'email', message: '邮箱格式不正确', trigger: 'blur' }],
  smtpHost: [{ required: true, message: '请输入 SMTP 服务器', trigger: 'blur' }],
  smtpPort: [{ required: true, message: '请输入 SMTP 端口', trigger: 'blur' }],
  smtpPwd: [{ required: true, message: '外部账号必须填写授权码/密码', trigger: 'blur' }],
  imapHost: [{ required: true, message: '请输入 IMAP 服务器', trigger: 'blur' }],
  imapPort: [{ required: true, message: '请输入 IMAP 端口', trigger: 'blur' }]
}
const typeLabel = type => ({ 1: '企业邮箱', 2: 'QQ 邮箱', 3: 'Gmail', 9: '其他' }[Number(type)] || '其他')

const normalize = rows => (Array.isArray(rows) ? rows : []).map((row, index) => ({
  id: row.mailNumberId ?? row.id,
  name: row.mailNumberDes || '邮箱账号',
  email: row.mailNumberAccount || '',
  type: Number(row.mailNumberType || 9),
  enabled: row.status == null || Number(row.status) === 1,
  isDefault: Number(row.isDefault) === 1 || row.isDefault === true,
  external: Number(row.external) === 1 || row.external === true,
  smtpHost: row.smtpHost || 'smtp.qq.com',
  smtpPort: Number(row.smtpPort || 465),
  smtpSsl: Number(row.smtpSsl) !== 0,
  smtpPwd: row.smtpPwd || '',
  receiveEnabled: Number(row.receiveEnabled) === 1 || row.receiveEnabled === true,
  imapHost: row.imapHost || 'imap.qq.com',
  imapPort: Number(row.imapPort || 993),
  imapSsl: Number(row.imapSsl) !== 0,
  color: colors[index % colors.length],
  builtin: (row.mailNumberId ?? row.id) === 0
})).filter(account => account.id != null && account.email)

const loadAccounts = async () => {
  loading.value = true
  try { accounts.value = normalize(await mailAccountListApi(currentUserId.value)) }
  finally { loading.value = false }
}
const openDialog = row => {
  editingId.value = row?.id ?? null
  Object.assign(form, row ? {
    name: row.name, email: row.email, type: row.type, enabled: row.enabled, isDefault: row.isDefault,
    external: row.external, smtpHost: row.smtpHost, smtpPort: row.smtpPort, smtpSsl: row.smtpSsl, smtpPwd: row.smtpPwd,
    receiveEnabled: row.receiveEnabled, imapHost: row.imapHost, imapPort: row.imapPort, imapSsl: row.imapSsl
  } : {
    name: '', email: '', type: 1, enabled: true, isDefault: !accounts.value.length,
    external: false, smtpHost: 'smtp.qq.com', smtpPort: 465, smtpSsl: true, smtpPwd: '',
    receiveEnabled: false, imapHost: 'imap.qq.com', imapPort: 993, imapSsl: true
  })
  dialogVisible.value = true
}
const submit = async () => {
  await formRef.value.validate()
  const payload = {
    mailNumberId: editingId.value,
    mailUserId: currentUserId.value,
    mailNumberAccount: form.email,
    mailNumberPwd: form.smtpPwd,
    mailNumberType: form.type,
    mailNumberDes: form.name,
    status: form.enabled ? 1 : 0,
    isDefault: form.isDefault ? 1 : 0,
    external: form.external ? 1 : 0,
    smtpHost: form.smtpHost,
    smtpPort: form.smtpPort,
    smtpSsl: form.smtpSsl ? 1 : 0,
    smtpPwd: form.smtpPwd,
    receiveEnabled: form.receiveEnabled ? 1 : 0,
    imapHost: form.imapHost,
    imapPort: form.imapPort,
    imapSsl: form.imapSsl ? 1 : 0
  }
  if (editingId.value) await mailAccountUpdateApi(payload)
  else await mailAccountAddApi(payload)
  ElMessage.success('保存成功')
  dialogVisible.value = false
  await loadAccounts()
}
const setDefault = async row => { await mailAccountDefaultApi(row.id, currentUserId.value); ElMessage.success('已设为默认账号'); await loadAccounts() }
const testAccount = async row => {
  try {
    await mailAccountTestApi(row.id, currentUserId.value)
    ElMessage.success('SMTP 连接测试通过')
  } catch (e) {
    ElMessage.error(e?.message || 'SMTP 连接测试失败')
  }
}
const testReceive = async () => {
  if (!editingId.value) return
  try {
    await mailAccountTestReceiveApi(editingId.value, currentUserId.value)
    ElMessage.success('IMAP 收信连接测试通过')
  } catch (e) {
    ElMessage.error(e?.message || 'IMAP 收信连接测试失败')
  }
}
const pullMail = async row => {
  try {
    const res = await mailPullApi(currentUserId.value, row.id)
    ElMessage.success(res?.message || '收取完成')
  } catch (e) {
    ElMessage.error(e?.message || '收取失败')
  }
}
const removeAccount = async row => {
  await ElMessageBox.confirm(`确定删除邮箱账号「${row.email}」吗？`, '删除账号', { type: 'warning' })
  await mailAccountDeleteApi(row.id)
  ElMessage.success('删除成功')
  await loadAccounts()
}
onMounted(loadAccounts)
</script>

<style scoped lang="scss">
.account-head { display: flex; justify-content: space-between; align-items: center; margin: 4px 0 20px; }
.account-head h2 { margin: 0 0 6px; color: #263852; font-size: 21px; }
.account-head p { margin: 0; color: #8795aa; font-size: 13px; }
.table-panel { min-height: 360px; padding: 20px 0 0; background: transparent; border: 0; }
.account-cell { display: flex; align-items: center; gap: 10px; }
.account-cell b { display: block; color: #34455f; font-size: 14px; }
.account-cell span { display: block; margin-top: 4px; color: #8a98aa; font-size: 12px; }
.muted { color: #a2afbf; }
.form-tip { color: #8a98aa; font-size: 12px; line-height: 1.4; margin-top: 4px; }
</style>
