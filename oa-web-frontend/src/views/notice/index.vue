<template>
  <div class="page-container">
    <!-- 页头 -->
    <div class="card-box mb-16">
      <div class="flex-between">
        <div>
          <h2 style="margin:0 0 6px;">通知公告</h2>
          <span style="color:#909399;font-size:13px;">查看、发布和管理公司内部通知与公告</span>
        </div>
        <div>
          <el-button type="info" plain @click="markAllRead">
            <el-icon style="margin-right:4px;"><Checked /></el-icon>全部标为已读
          </el-button>
          <el-button v-if="canPublish" type="primary" style="margin-left:10px;" @click="openAddDialog">
            <el-icon style="margin-right:4px;"><Plus /></el-icon>发布公告
          </el-button>
        </div>
      </div>
    </div>

    <!-- 搜索栏 -->
    <div class="search-bar">
      <el-form :inline="true" :model="searchForm" @submit.prevent>
        <el-form-item label="公告标题">
          <el-input v-model="searchForm.title" placeholder="请输入关键词" clearable style="width:220px;" />
        </el-form-item>
        <el-form-item label="公告类型">
          <el-select v-model="searchForm.typeId" placeholder="全部" clearable style="width:150px;">
            <el-option v-for="t in typeOptions" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="公告状态">
          <el-select v-model="searchForm.statusId" placeholder="全部" clearable style="width:150px;">
            <el-option v-for="s in statusOptions" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="发布时间">
          <el-date-picker
            v-model="searchForm.dateRange"
            type="daterange"
            range-separator="至"
            start-placeholder="开始"
            end-placeholder="结束"
            value-format="YYYY-MM-DD"
            style="width:300px;"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">
            <el-icon style="margin-right:4px;"><Search /></el-icon>搜索
          </el-button>
          <el-button @click="resetSearch">
            <el-icon style="margin-right:4px;"><Refresh /></el-icon>重置
          </el-button>
        </el-form-item>
      </el-form>
    </div>

    <!-- 表格 -->
    <div class="card-box">
      <el-table :data="pagedList" border stripe style="width:100%;" row-key="noticeId">
        <el-table-column prop="noticeId" label="ID" width="70" align="center" />
        <el-table-column prop="noticeTitle" label="标题" min-width="280">
          <template #default="{ row }">
            <div style="display:flex;align-items:center;gap:6px;">
              <el-icon v-if="!row.isRead" style="color:#409EFF;"><BellFilled /></el-icon>
              <el-icon v-else style="color:#c0c4cc;"><Bell /></el-icon>
              <el-tag v-if="row.urgent" type="danger" effect="dark" size="small">
                <el-icon style="margin-right:2px;"><WarningFilled /></el-icon>紧急
              </el-tag>
              <el-tag v-else type="info" size="small" effect="plain">普通</el-tag>
              <span :class="{ unread: !row.isRead, 'text-ellipsis': true }">{{ row.noticeTitle }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="contentPreview" label="内容预览" min-width="220" show-overflow-tooltip />
        <el-table-column prop="publisher" label="发布人" width="100" />
        <el-table-column prop="noticeTime" label="发布时间" width="170" />
        <el-table-column label="类型" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.typeColor" size="small">{{ row.typeName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.statusColor" size="small">{{ row.statusName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="已读" width="70" align="center">
          <template #default="{ row }">
            <el-icon v-if="row.isRead" size="18" color="#67C23A"><CircleCheckFilled /></el-icon>
            <el-icon v-else size="18" color="#F56C6C"><CircleCloseFilled /></el-icon>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="260" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">
              <el-icon style="margin-right:2px;"><View /></el-icon>查看
            </el-button>
            <el-button v-if="canPublish && isMine(row)" link type="warning" size="small" @click="openEditDialog(row)">
              <el-icon style="margin-right:2px;"><Edit /></el-icon>编辑
            </el-button>
            <el-button
              v-if="!row.isRead"
              link type="info" size="small"
              @click="markRead(row)"
            >
              <el-icon style="margin-right:2px;"><Checked /></el-icon>标已读
            </el-button>
            <el-button v-if="canPublish && isMine(row)" link type="danger" size="small" @click="handleDelete(row)">
              <el-icon style="margin-right:2px;"><Delete /></el-icon>删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="mt-16"
        v-model:current-page="page.current"
        v-model:page-size="page.size"
        :page-sizes="[10, 20, 50]"
        :total="total"
        layout="total, sizes, prev, pager, next, jumper"
        background
        @current-change="loadList"
        @size-change="loadList"
      />
    </div>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="780px" @close="resetForm">
      <el-form :model="form" :rules="rules" ref="formRef" label-width="100px">
        <el-row :gutter="16">
          <el-col :span="24">
            <el-form-item label="公告标题" prop="noticeTitle">
              <el-input v-model="form.noticeTitle" placeholder="请输入公告标题（必填）" maxlength="150" show-word-limit />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="公告类型" prop="typeId">
              <el-select v-model="form.typeId" style="width:100%;">
                <el-option v-for="t in typeOptions" :key="t.id" :label="t.name" :value="t.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="公告状态" prop="statusId">
              <el-select v-model="form.statusId" style="width:100%;">
                <el-option v-for="s in statusOptions" :key="s.id" :label="s.name" :value="s.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="紧急程度" prop="urgent">
              <el-switch
                v-model="form.urgent"
                inline-prompt
                active-text="紧急"
                inactive-text="普通"
                active-color="#F56C6C"
                inactive-color="#A8ABB2"
              />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="通知范围" prop="scope">
              <el-checkbox-group v-model="form.scope">
                <el-checkbox label="all">全公司</el-checkbox>
                <el-checkbox label="研发部">研发部</el-checkbox>
                <el-checkbox label="产品部">产品部</el-checkbox>
                <el-checkbox label="市场部">市场部</el-checkbox>
                <el-checkbox label="销售部">销售部</el-checkbox>
                <el-checkbox label="人事部">人事部</el-checkbox>
                <el-checkbox label="财务部">财务部</el-checkbox>
                <el-checkbox label="行政部">行政部</el-checkbox>
              </el-checkbox-group>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="公告内容" prop="noticeContent">
              <el-input
                v-model="form.noticeContent"
                type="textarea"
                :rows="12"
                placeholder="请输入公告详细内容，支持换行排版"
                maxlength="5000"
                show-word-limit
              />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="附件上传">
              <el-upload
                multiple
                action="#"
                :auto-upload="false"
                v-model:file-list="form.attachments"
                :limit="5"
              >
                <el-button type="primary" plain>
                  <el-icon style="margin-right:4px;"><UploadFilled /></el-icon>选择附件（最多5个）
                </el-button>
                <template #tip>
                  <div style="color:#909399;font-size:12px;margin-top:4px;">
                    支持 pdf/doc/docx/xls/xlsx/ppt/pptx/jpg/png 格式，单个文件不超过20MB
                  </div>
                </template>
              </el-upload>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit">
          <el-icon style="margin-right:4px;"><Check /></el-icon>确认发布
        </el-button>
      </template>
    </el-dialog>

    <!-- 查看详情 Drawer -->
    <el-drawer v-model="detailVisible" title="公告详情" size="50%" direction="rtl">
      <div v-if="detailData.noticeId" class="notice-detail">
        <div class="detail-header">
          <div class="title-row">
            <h2>
              <el-tag v-if="detailData.urgent" type="danger" effect="dark" style="margin-right:8px;">
                <el-icon style="margin-right:2px;"><WarningFilled /></el-icon>紧急
              </el-tag>
              {{ detailData.noticeTitle }}
            </h2>
            <div class="meta">
              <el-tag :type="detailData.typeColor" style="margin-right:8px;">
                {{ detailData.typeName }}
              </el-tag>
              <el-tag :type="detailData.statusColor" effect="light">
                {{ detailData.statusName }}
              </el-tag>
            </div>
          </div>
          <el-descriptions :column="3" border size="small" class="mt-10">
            <el-descriptions-item label="发布人">{{ detailData.publisher }}</el-descriptions-item>
            <el-descriptions-item label="发布时间">{{ detailData.noticeTime }}</el-descriptions-item>
            <el-descriptions-item label="阅读状态">
              <el-tag :type="detailData.isRead ? 'success' : 'warning'" size="small">
                {{ detailData.isRead ? '已读' : '未读' }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="通知范围" :span="3">
              <el-tag v-for="s in detailData.scope" :key="s" style="margin-right:4px;" effect="plain" size="small">{{ scopeName(s) }}</el-tag>
              <span v-if="!detailData.scope?.length">全公司</span>
            </el-descriptions-item>
          </el-descriptions>
        </div>

        <el-divider content-position="left">公告内容</el-divider>

        <div class="detail-content">
          <p v-for="(p, i) in contentParagraphs" :key="i">{{ p }}</p>
        </div>

        <el-divider v-if="detailData.attachments?.length" content-position="left">附件</el-divider>
        <div v-if="detailData.attachments?.length" class="attach-list">
          <div v-for="(f, i) in detailData.attachments" :key="i" class="attach-item">
            <el-icon :size="20" style="color:#409EFF;"><Paperclip /></el-icon>
            <span class="attach-name">{{ f.name }}</span>
            <el-button link type="primary" size="small">下载</el-button>
          </div>
        </div>
      </div>

      <!-- footer 插槽必须挂在 el-drawer 直接子级：
           若放进上面的 v-if 元素内部，Vue 编译器在 transformIf 阶段会丢失 codegenNode，
           构建时报 "Codegen node is missing for element/if/for node" -->
      <template #footer>
        <div style="display:flex;justify-content:flex-end;gap:10px;">
          <el-button @click="detailVisible = false">关闭</el-button>
          <el-button v-if="canPublish && isMine(detailData)" type="warning" @click="openEditDialog(detailData)">
            <el-icon style="margin-right:4px;"><Edit /></el-icon>编辑公告
          </el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  noticePageApi, noticeDetailApi, noticeDictApi, noticeAddApi,
  noticeUpdateApi, noticeDeleteApi, noticeMarkReadApi, noticeReadAllApi
} from '@/api/notice'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()

// 发布/编辑/删除公告需要 notice:publish（部门经理、人事专员、公司领导）
const canPublish = computed(() => userStore.hasPermission('notice:publish'))
const currentUserId = computed(() => userStore.userInfo?.userId)
function isMine(row) {
  return row != null && Number(row.userId) === Number(currentUserId.value)
}

// 类型/状态字典来自后端 aoa_dict（/api/notice/dict/{model}）
const typeOptions = ref([])
const statusOptions = ref([])

const loadDicts = async () => {
  try {
    typeOptions.value = await noticeDictApi('notice_type') || []
  } catch (_) {
    typeOptions.value = []
  }
  try {
    statusOptions.value = await noticeDictApi('notice_status') || []
  } catch (_) {
    statusOptions.value = []
  }
}

// 搜索
const searchForm = reactive({
  title: '',
  typeId: '',
  statusId: '',
  dateRange: []
})

// 分页
const page = reactive({ current: 1, size: 10 })
const total = ref(0)
const list = ref([])
// 后端已分页、已排序、已组装好展示字段，前端直接渲染
const pagedList = computed(() => list.value)

// 弹窗
const dialogVisible = ref(false)
const dialogTitle = ref('发布公告')
const formRef = ref()
const form = reactive({
  noticeId: null,
  noticeTitle: '',
  noticeContent: '',
  typeId: '',
  statusId: '',
  urgent: false,
  scope: ['all'],
  attachments: []
})

const rules = {
  noticeTitle: [{ required: true, message: '请输入公告标题', trigger: 'blur' }],
  noticeContent: [{ required: true, message: '请输入公告内容', trigger: 'blur' }],
  typeId: [{ required: true, message: '请选择公告类型', trigger: 'change' }],
  statusId: [{ required: true, message: '请选择公告状态', trigger: 'change' }]
}

// 详情 Drawer
const detailVisible = ref(false)
const detailData = ref({})
const contentParagraphs = computed(() =>
  (detailData.value.noticeContent || '').split('\n').filter(Boolean)
)

// 展示：名称与颜色由后端字典返回，前端只渲染
function scopeName(s) {
  return s === 'all' ? '全公司' : s
}

// 加载列表
async function loadList() {
  try {
    const params = {
      current: page.current,
      size: page.size,
      userId: userStore.userInfo?.userId,
      title: searchForm.title,
      typeId: searchForm.typeId,
      statusId: searchForm.statusId
    }
    if (searchForm.dateRange?.length === 2) {
      params.startDate = searchForm.dateRange[0]
      params.endDate = searchForm.dateRange[1]
    }
    const res = await noticePageApi(params)
    list.value = Array.isArray(res?.records) ? res.records : []
    total.value = Number(res?.total || 0)
  } catch {
    // 后端不可用时不造假数据，直接展示空列表
    list.value = []
    total.value = 0
  }
}

function handleSearch() {
  page.current = 1
  loadList()
}
function resetSearch() {
  searchForm.title = ''
  searchForm.typeId = ''
  searchForm.statusId = ''
  searchForm.dateRange = []
  page.current = 1
  loadList()
}

// CRUD
function openAddDialog() {
  dialogTitle.value = '发布公告'
  resetForm()
  dialogVisible.value = true
}
function openEditDialog(row) {
  dialogTitle.value = '编辑公告'
  detailVisible.value = false
  Object.assign(form, {
    noticeId: row.noticeId,
    noticeTitle: row.noticeTitle,
    noticeContent: row.noticeContent,
    typeId: row.typeId,
    statusId: row.statusId,
    urgent: row.urgent,
    scope: row.scope && row.scope.length ? row.scope : ['all'],
    attachments: row.attachments || []
  })
  dialogVisible.value = true
}
function resetForm() {
  form.noticeId = null
  form.noticeTitle = ''
  form.noticeContent = ''
  // 默认值取后端字典
  form.typeId = typeOptions.value[0]?.id ?? ''
  form.statusId = statusOptions.value.find(s => s.name === '已发布')?.id
      ?? statusOptions.value[0]?.id ?? ''
  form.urgent = false
  form.scope = ['all']
  form.attachments = []
  formRef.value?.resetFields()
}
async function handleSubmit() {
  await formRef.value.validate()
  try {
    const payload = { ...form, noticeUrgent: form.urgent }
    // 发布时指定发布人；编辑时不允许修改发布人
    if (!form.noticeId) {
      payload.userId = Number(userStore.userInfo?.userId)
    }
    if (form.noticeId) {
      await noticeUpdateApi(payload)
      ElMessage.success('修改成功！')
    } else {
      await noticeAddApi(payload)
      ElMessage.success('发布成功！')
    }
    dialogVisible.value = false
    loadList()
  } catch (error) {
    ElMessage.error(error?.message || '提交失败，请检查后端服务')
  }
}
async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(`确认删除公告【${row.noticeTitle}】？此操作不可恢复！`, '提示', {
      type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消'
    })
    await noticeDeleteApi(row.noticeId)
    ElMessage.success('删除成功！')
    loadList()
  } catch (e) {
    if (e === 'cancel') return
    ElMessage.error(e?.message || '删除失败')
  }
}

async function openDetail(row) {
  try {
    // 详情字段（发布人、范围、附件、已读、类型/状态名称）由后端组装
    const res = await noticeDetailApi(row.noticeId, userStore.userInfo?.userId)
    detailData.value = res && res.noticeId ? res : (res || row)
  } catch {
    detailData.value = row
  }
  // 等待后端落库后再更新界面，避免用户立即刷新时看到旧状态。
  if (!row.isRead) {
    await markRead(row, false)
    if (row.isRead) detailData.value.isRead = true
  }
  detailVisible.value = true
}

async function markRead(row, showMsg = true) {
  try {
    await noticeMarkReadApi(row.noticeId, userStore.userInfo?.userId)
  } catch (error) {
    if (showMsg) ElMessage.error(error?.message || '标记已读失败')
    return
  }
  row.isRead = true
  if (showMsg) ElMessage.success('已标为已读')
}

async function markAllRead() {
  try {
    await ElMessageBox.confirm('确认将全部公告标为已读？', '提示', { type: 'info' })
    await noticeReadAllApi(userStore.userInfo?.userId)
    list.value.forEach(r => r.isRead = true)
    ElMessage.success('操作成功')
  } catch (error) {
    if (error !== 'cancel') ElMessage.error(error?.message || '操作失败')
  }
}

onMounted(async () => { await loadDicts(); await loadList() })
</script>

<style scoped lang="scss">
.unread {
  font-weight: 600;
  color: #303133;
}
.text-ellipsis {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.mt-10 { margin-top: 10px; }
.mt-16 { margin-top: 16px; }
.notice-detail {
  .detail-header {
    .title-row {
      h2 {
        margin: 0 0 10px;
        font-size: 22px;
        line-height: 1.5;
        display: flex;
        align-items: center;
        flex-wrap: wrap;
      }
      .meta {
        margin-bottom: 12px;
      }
    }
  }
  .detail-content {
    padding: 8px 4px;
    min-height: 200px;
    p {
      line-height: 1.9;
      color: #4a4a4a;
      font-size: 14px;
      text-indent: 2em;
      margin: 0 0 10px;
      white-space: pre-wrap;
    }
  }
  .attach-list {
    display: flex;
    flex-direction: column;
    gap: 10px;
    .attach-item {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 10px 14px;
      background: #f5f7fa;
      border-radius: 6px;
      border: 1px solid #ebeef5;
      .attach-name {
        flex: 1;
        color: #303133;
      }
    }
  }
}
</style>
