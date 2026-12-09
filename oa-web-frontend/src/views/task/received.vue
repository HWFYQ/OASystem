<template>
  <div class="page-container task-receive">
    <div class="card-box mb-16">
      <el-tabs v-model="activeTab" @tab-change="onTabChange">
        <el-tab-pane label="全部" name="all">
          <span class="tab-badge">{{ getTabCount('total') }}</span>
        </el-tab-pane>
        <el-tab-pane label="进行中" name="progress">
          <span class="tab-badge primary">{{ getTabCount('progress') }}</span>
        </el-tab-pane>
        <el-tab-pane label="已完成" name="done">
          <span class="tab-badge success">{{ getTabCount('done') }}</span>
        </el-tab-pane>
        <el-tab-pane label="已逾期" name="overdue">
          <span class="tab-badge danger">{{ getTabCount('overdue') }}</span>
        </el-tab-pane>
      </el-tabs>
    </div>

    <div v-if="filteredList.length" class="card-grid">
      <div class="task-card" v-for="t in filteredList" :key="t.id" @click="openTaskDialog(t)">
        <div class="card-header">
          <div class="task-title" :title="t.taskTitle">{{ t.taskTitle }}</div>
          <el-tag
            size="small"
            effect="dark"
            :type="activeTab === 'done' ? 'success' : activeTab === 'overdue' ? 'danger' : 'primary'"
          >{{ t.statusName }}</el-tag>
        </div>
        <div class="card-meta">
          <div class="meta-item">
            <el-icon><UserFilled /></el-icon>
            <span>发布人：{{ t.publisherName }}</span>
          </div>
          <div class="meta-item" :class="{ 'danger-text': t.isOverdue && activeTab !== 'done' }">
            <el-icon><Clock /></el-icon>
            <span>截止：{{ t.endTime }}</span>
          </div>
        </div>
        <div class="card-desc">{{ (t.taskDesc || '').slice(0, 60) }}{{ (t.taskDesc || '').length > 60 ? '...' : '' }}</div>
        <div class="card-progress">
          <div class="progress-label">
            <span>完成进度</span>
            <span class="progress-num">{{ t.completePercent || 0 }}%</span>
          </div>
          <el-progress
            :percentage="t.completePercent || 0"
            :stroke-width="8"
            :color="activeTab === 'done' ? '#67C23A' : activeTab === 'overdue' ? '#F56C6C' : '#409EFF'"
          />
        </div>
        <div class="card-footer">
          <div class="score-tag">
            <el-icon><Medal /></el-icon>
            <span>{{ t.score || 0 }} 分</span>
          </div>
          <div class="type-tag">
            <el-tag size="small" type="warning" effect="plain">{{ t.typeName }}</el-tag>
          </div>
        </div>
      </div>
    </div>

    <el-empty v-else description="暂无相关任务" class="card-box mt-16" />

    <!-- 任务详情弹窗 -->
    <el-dialog v-model="dialogVisible" title="任务详情" width="640px" destroy-on-close>
      <div class="task-detail" v-if="currentTask">
        <div class="detail-title">{{ currentTask.taskTitle }}</div>
        <div class="detail-tags mb-16">
          <el-tag type="warning" effect="plain">{{ currentTask.typeName }}</el-tag>
          <el-tag :type="currentTask.statusType">{{ currentTask.statusName }}</el-tag>
          <el-tag type="info" effect="plain">
            <el-icon><Medal /></el-icon> {{ currentTask.score || 0 }} 分
          </el-tag>
        </div>

        <el-descriptions :column="2" border size="small" class="mb-16">
          <el-descriptions-item label="发布人">{{ currentTask.publisherName }}</el-descriptions-item>
          <el-descriptions-item label="发布时间">{{ currentTask.publishTime }}</el-descriptions-item>
          <el-descriptions-item label="截止时间" :span="2" :class="{ 'danger-text': currentTask.isOverdue }">
            {{ currentTask.endTime }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="section-label">任务描述</div>
        <div class="desc-box mb-16">{{ currentTask.taskDesc || '暂无描述' }}</div>

        <div class="section-label">当前进度</div>
        <el-progress :percentage="currentTask.completePercent || 0" :stroke-width="14" class="mb-16" />

        <el-divider />

        <!-- 更新状态 -->
        <template v-if="canUpdate">
          <div class="section-label">更新任务状态</div>
          <el-form :inline="true" :model="statusForm" class="mb-16">
            <el-form-item label="状态">
              <el-select v-model="statusForm.statusId" style="width:160px;">
                <el-option v-for="s in statusOptions" :key="s.id" :label="s.name" :value="s.id" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="submitStatus">更新状态</el-button>
            </el-form-item>
          </el-form>

          <el-divider />

          <!-- 添加处理日志 -->
          <div class="section-label">添加处理日志</div>
          <el-form :model="loggerForm" label-width="80px">
            <el-form-item label="日志标题">
              <el-input v-model="loggerForm.loggerTitle" placeholder="请输入日志标题，如：需求分析完成" />
            </el-form-item>
            <el-form-item label="日志内容">
              <el-input
                v-model="loggerForm.loggerContent"
                type="textarea"
                :rows="3"
                placeholder="请输入详细处理内容..."
              />
            </el-form-item>
            <el-form-item label="当前状态">
              <el-select v-model="loggerForm.statusId" style="width:160px;">
                <el-option v-for="s in statusOptions" :key="s.id" :label="s.name" :value="s.id" />
              </el-select>
            </el-form-item>
            <el-form-item label="完成进度">
              <el-slider
                v-model="loggerForm.progress"
                :min="0"
                :max="100"
                show-input
                :show-input-controls="false"
                style="width:260px;"
              />
            </el-form-item>
            <el-form-item label="附件">
              <el-upload
                v-model:file-list="loggerForm.attachList"
                multiple
                action="#"
                :auto-upload="false"
                :limit="5"
              >
                <el-button type="primary" plain size="small">
                  <el-icon style="margin-right:4px;"><UploadFilled /></el-icon>选择附件（最多5个）
                </el-button>
                <template #tip>
                  <div class="upload-tip">
                    支持 pdf/doc/docx/xls/xlsx/jpg/png 等，提交日志时一并上传
                  </div>
                </template>
              </el-upload>
            </el-form-item>
            <el-form-item>
              <el-button type="success" :loading="submitting" @click="submitLogger">
                <el-icon><EditPen /></el-icon> 提交日志
              </el-button>
            </el-form-item>
          </el-form>
        </template>

        <el-divider content-position="left">
          <span class="divider-label">历史日志</span>
        </el-divider>
        <el-timeline>
          <el-timeline-item
            v-for="(log, idx) in loggerHistory"
            :key="idx"
            :timestamp="log.createTime"
            :color="log.statusColor"
            placement="top"
          >
            <div class="log-card card-box">
              <div class="flex-between mb-8">
                <strong>{{ log.loggerTitle }}</strong>
                <el-tag size="small" :type="log.statusType">{{ log.statusName }}</el-tag>
              </div>
              <div class="log-content">{{ log.loggerContent }}</div>
              <div v-if="log.attachments?.length" class="log-attach">
                <div v-for="f in log.attachments" :key="f.fileId" class="attach-item">
                  <el-icon><Paperclip /></el-icon>
                  <span class="attach-name">{{ (f.fileName || '附件') + (f.suffix || '') }}</span>
                  <el-button link type="primary" size="small" @click="downloadAttach(f)">下载</el-button>
                </div>
              </div>
              <div class="log-meta">
                <el-icon><User /></el-icon> {{ log.creatorName }}
              </div>
            </div>
          </el-timeline-item>
        </el-timeline>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, reactive, onMounted, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { UserFilled, Clock, Medal, User, EditPen, UploadFilled, Paperclip } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  taskMyReceivedApi, taskMyReceivedTabCountsApi, taskDictApi,
  taskUpdateStatusApi, taskAddLoggerApi, taskDetailApi
} from '@/api/task'
import { fileUploadApi, fileDownloadApi } from '@/api/file'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)

// 处理本人任务（更新状态 / 提交日志）需要 task:update:self
const canUpdate = computed(() => userStore.hasPermission('task:update:self'))

const activeTab = ref('all')
const loading = ref(false)
const allTasks = ref([])

// 状态字典、名称、颜色、标签类型都由后端返回
const statusOptions = ref([])
const loadStatusOptions = async () => {
  try {
    const res = await taskDictApi('task_status')
    statusOptions.value = Array.isArray(res) ? res : []
  } catch (_) {
    statusOptions.value = []
  }
}

// 页签数量与分组（是否逾期）都由后端计算
const tabCounts = reactive({ progress: 0, done: 0, overdue: 0, total: 0 })
const getTabCount = (tab) => tabCounts[tab] ?? 0

const filteredList = computed(() => allTasks.value)

const loadTabCounts = async () => {
  try {
    const res = await taskMyReceivedTabCountsApi(currentUserId.value)
    tabCounts.progress = Number(res?.progress ?? 0)
    tabCounts.done = Number(res?.done ?? 0)
    tabCounts.overdue = Number(res?.overdue ?? 0)
    tabCounts.total = Number(res?.total ?? 0)
  } catch (_) {
    tabCounts.progress = tabCounts.done = tabCounts.overdue = tabCounts.total = 0
  }
}

const loadList = async () => {
  loading.value = true
  try {
    // 分组过滤在后端；「全部」页签传空串由后端返回全量
    const res = await taskMyReceivedApi(currentUserId.value, activeTab.value === 'all' ? '' : activeTab.value)
    allTasks.value = Array.isArray(res) ? res : []
  } catch (e) {
    allTasks.value = []
  } finally {
    loading.value = false
  }
  await loadTabCounts()
}

// 切换页签重新请求后端
watch(activeTab, () => loadList())

// 日志历史由后端返回（含作者名、状态名与颜色）
const loadLoggerHistory = async (taskId) => {
  try {
    const res = await taskDetailApi(taskId)
    loggerHistory.value = Array.isArray(res?.comments) ? res.comments : []
  } catch (_) {
    loggerHistory.value = []
  }
}

// 弹窗
const dialogVisible = ref(false)
const currentTask = ref(null)
const submitting = ref(false)
const statusForm = reactive({ statusId: 2 })
const loggerForm = reactive({
  loggerTitle: '',
  loggerContent: '',
  statusId: 2,
  progress: 0,
  attachList: [],
  attachIds: []
})
const loggerHistory = ref([])

const openTaskDialog = (task) => {
  currentTask.value = task
  statusForm.statusId = task.statusId
  loggerForm.statusId = task.statusId
  // 进度默认沿用任务当前进度，未填写即表示保持原值
  loggerForm.progress = task.completePercent || 0
  loggerForm.loggerTitle = ''
  loggerForm.loggerContent = ''
  loggerForm.attachList = []
  loggerForm.attachIds = []
  loggerHistory.value = []
  loadLoggerHistory(task.id)
  dialogVisible.value = true
}

// 附件在点击「提交日志」时才真正上传（auto-upload=false），避免选了又取消产生垃圾文件记录
const uploadAttachments = async () => {
  const pending = (loggerForm.attachList || []).filter(f => f.raw)
  const ids = [...(loggerForm.attachIds || [])]
  for (const f of pending) {
    const res = await fileUploadApi(f.raw, { userId: currentUserId.value })
    if (res?.fileId) ids.push(res.fileId)
  }
  return ids
}

const downloadAttach = async (f) => {
  try {
    const response = await fileDownloadApi(f.fileId)
    const url = URL.createObjectURL(response.data)
    const link = document.createElement('a')
    link.href = url
    link.download = `${f.fileName || '附件'}${f.suffix || ''}`
    link.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    ElMessage.error(e?.message || '下载失败')
  }
}

const submitStatus = async () => {
  const userId = currentUserId.value
  if (!userId) {
    ElMessage.error('登录信息已失效，请重新登录')
    return
  }
  try {
    await taskUpdateStatusApi(currentTask.value.id, statusForm.statusId, userId)
    ElMessage.success('状态更新成功')
  } catch (e) {
    ElMessage.error(e?.message || '状态更新失败')
    return
  }
  // 状态与进度以服务端为准，重新拉取
  await loadLoggerHistory(currentTask.value.id)
  loadList()
}

const submitLogger = async () => {
  if (!loggerForm.loggerTitle.trim()) {
    ElMessage.warning('请输入日志标题')
    return
  }
  if (!loggerForm.loggerContent.trim()) {
    ElMessage.warning('请输入日志内容')
    return
  }
  submitting.value = true
  try {
    // 先上传本次附件拿到 fileId，再随日志一起提交，由后端同步到任务节点
    const attachIds = await uploadAttachments()
    await taskAddLoggerApi(currentTask.value.id, { ...loggerForm, attachIds }, currentUserId.value)
    ElMessage.success('日志提交成功')
  } catch (e) {
    ElMessage.error(e?.message || '日志提交失败')
    return
  } finally {
    submitting.value = false
  }
  // 日志展示字段由后端组装，提交后重新拉取
  await loadLoggerHistory(currentTask.value.id)
  loggerForm.loggerTitle = ''
  loggerForm.loggerContent = ''
  loggerForm.attachList = []
  loggerForm.attachIds = []
  loadList()
}

onMounted(async () => {
  await loadStatusOptions()
  await loadList()
})
</script>

<style scoped lang="scss">
.task-receive {
  .tab-badge {
    display: inline-block;
    min-width: 20px;
    padding: 0 6px;
    margin-left: 6px;
    border-radius: 10px;
    color: #fff;
    font-size: 12px;
    text-align: center;
    line-height: 18px;
    background: #909399;
    &.primary { background: #409EFF; }
    &.success { background: #67C23A; }
    &.danger { background: #F56C6C; }
  }
  .card-grid {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
    gap: 16px;
  }
  .task-card {
    background: #fff;
    border-radius: 8px;
    padding: 18px;
    box-shadow: 0 2px 8px rgba(0,21,41,.08);
    cursor: pointer;
    transition: all .25s;
    border: 1px solid transparent;
    &:hover {
      transform: translateY(-3px);
      box-shadow: 0 6px 20px rgba(64,158,255,.15);
      border-color: #b3d8ff;
    }
    .card-header {
      display: flex;
      align-items: flex-start;
      justify-content: space-between;
      gap: 10px;
      margin-bottom: 12px;
      .task-title {
        font-size: 16px;
        font-weight: 600;
        color: #303133;
        flex: 1;
        overflow: hidden;
        text-overflow: ellipsis;
        display: -webkit-box;
        -webkit-line-clamp: 2;
        -webkit-box-orient: vertical;
        line-height: 1.4;
      }
    }
    .card-meta {
      display: flex;
      flex-direction: column;
      gap: 6px;
      font-size: 13px;
      color: #909399;
      margin-bottom: 12px;
      .meta-item {
        display: flex;
        align-items: center;
        gap: 6px;
        &.danger-text { color: #F56C6C; font-weight: 500; }
      }
    }
    .card-desc {
      font-size: 13px;
      color: #606266;
      line-height: 1.6;
      min-height: 42px;
      margin-bottom: 14px;
    }
    .card-progress {
      margin-bottom: 14px;
      .progress-label {
        display: flex;
        justify-content: space-between;
        font-size: 12px;
        color: #909399;
        margin-bottom: 6px;
        .progress-num { font-weight: 600; color: #409EFF; }
      }
    }
    .card-footer {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding-top: 12px;
      border-top: 1px dashed #ebeef5;
      .score-tag {
        display: flex;
        align-items: center;
        gap: 4px;
        font-size: 13px;
        color: #E6A23C;
        font-weight: 500;
      }
    }
  }
  .mt-16 { margin-top: 16px; }
  .mb-16 { margin-bottom: 16px; }
  .mb-8 { margin-bottom: 8px; }
  .danger-text { color: #F56C6C !important; font-weight: 500; }
  .task-detail {
    .detail-title {
      font-size: 20px;
      font-weight: 600;
      color: #303133;
      margin-bottom: 12px;
    }
    .detail-tags {
      display: flex;
      gap: 8px;
      flex-wrap: wrap;
    }
    .section-label {
      font-size: 14px;
      font-weight: 600;
      color: #303133;
      margin-bottom: 10px;
      padding-left: 10px;
      border-left: 3px solid #409EFF;
    }
    .desc-box {
      background: #f5f7fa;
      padding: 14px;
      border-radius: 6px;
      line-height: 1.8;
      color: #606266;
    }
    .divider-label {
      font-size: 14px;
      font-weight: 600;
      color: #303133;
    }
    .log-card {
      padding: 12px 14px;
      border: 1px solid #ebeef5;
      box-shadow: none;
      .log-content {
        color: #606266;
        font-size: 14px;
        line-height: 1.7;
        padding: 6px 0;
      }
      .log-meta {
        color: #909399;
        font-size: 12px;
        display: flex;
        align-items: center;
        gap: 4px;
      }
      .log-attach {
        border-top: 1px dashed #ebeef5;
        padding-top: 8px;
        .attach-item {
          display: flex;
          align-items: center;
          gap: 6px;
          font-size: 13px;
          color: #606266;
          padding: 2px 0;
          .attach-name {
            max-width: 320px;
            overflow: hidden;
            text-overflow: ellipsis;
            white-space: nowrap;
          }
        }
      }
    }
    .upload-tip {
      color: #909399;
      font-size: 12px;
      margin-top: 4px;
      line-height: 1.5;
    }
  }
}
</style>
