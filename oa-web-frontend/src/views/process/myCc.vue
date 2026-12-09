<!--
  流程中心 · 抄送我的
  用途：列出所有抄送给当前账号的流程（发起时抄送 + 节点抄送），支持按名称/已读状态/流程状态筛选，
       可单条或一键标为已读，点「详情」在抽屉里看表单内容。
  接口：/api/process/cc/mine、/cc/unread、/cc/{id}/read、/cc/read-all、/process/{id}/detail、/dict
-->
<template>
  <div class="page-container">
    <!-- 搜索栏：三个筛选条件（名称模糊、已读状态、流程状态），搜索会把页码重置到第一页 -->
    <div class="search-bar">
      <el-form :inline="true" :model="searchForm" @submit.prevent>
        <el-form-item label="流程名称">
          <el-input v-model="searchForm.processName" placeholder="请输入流程名称" clearable style="width:200px;" />
        </el-form-item>
        <el-form-item label="已读状态">
          <el-select v-model="searchForm.isRead" placeholder="全部" clearable style="width:140px;">
            <el-option label="未读" :value="0" />
            <el-option label="已读" :value="1" />
          </el-select>
        </el-form-item>
        <el-form-item label="流程状态">
          <el-select v-model="searchForm.statusKey" placeholder="全部" clearable style="width:160px;">
            <el-option v-for="opt in statusOptions" :key="opt.id" :label="opt.name" :value="opt.id" />
          </el-select>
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

    <!-- 表格区：标题带未读角标，有未读时右上角出现「全部标为已读」 -->
    <div class="card-box">
      <div class="flex-between mb-16">
        <h3 style="margin:0;">
          抄送我的
          <el-tag v-if="unreadCount > 0" type="danger" size="small" style="margin-left:8px;">
            未读 {{ unreadCount }}
          </el-tag>
        </h3>
        <el-button v-if="unreadCount > 0" type="primary" @click="markAllRead">
          <el-icon style="margin-right:4px;"><Check /></el-icon>全部标为已读
        </el-button>
      </div>

      <el-table :data="list" border stripe style="width:100%" v-loading="loading">
        <el-table-column prop="processId" label="流程ID" width="90" align="center" />
        <el-table-column prop="processName" label="流程名称" min-width="200" show-overflow-tooltip />
        <el-table-column prop="applicant" label="申请人" width="110" />
        <el-table-column prop="nodeCode" label="抄送节点" width="120" align="center">
          <template #default="{ row }">
            <span v-if="row.nodeCode">{{ row.nodeCode }}</span>
            <span v-else style="color:var(--oa-muted);">发起时抄送</span>
          </template>
        </el-table-column>
        <el-table-column prop="statusKey" label="流程状态" width="120" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.statusKey)" effect="light" size="small">
              {{ statusText(row.statusKey) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="ccTime" label="抄送时间" width="170" />
        <el-table-column prop="isRead" label="已读" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="row.isRead === 1 ? 'info' : 'danger'" size="small">
              {{ row.isRead === 1 ? '已读' : '未读' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openDetail(row)">
              <el-icon style="margin-right:2px;"><View /></el-icon>详情
            </el-button>
            <el-button
              v-if="row.isRead !== 1"
              link type="success" size="small"
              @click="markRead(row)"
            >
              <el-icon style="margin-right:2px;"><Check /></el-icon>标为已读
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无抄送给你的流程" :image-size="80" />
        </template>
      </el-table>

      <!-- 分页 -->
      <div class="flex-between" style="margin-top:16px;">
        <span style="font-size:13px;color:var(--oa-muted);">共 {{ total }} 条</span>
        <el-pagination
          v-model:current-page="page.current"
          v-model:page-size="page.size"
          :page-sizes="[10, 20, 50]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="loadList"
          @current-change="loadList"
        />
      </div>
    </div>

    <!-- 流程详情抽屉：上半部分是基础信息，下半部分是表单字段（长文本用 pre 保留换行，公文正文走富文本渲染） -->
    <el-drawer v-model="detailVisible" title="流程详情" size="55%">
      <div v-if="detailData.processId" class="process-detail">
        <el-descriptions :column="2" border size="small" class="mb-16">
          <el-descriptions-item label="流程名称">{{ detailData.processName }}</el-descriptions-item>
          <el-descriptions-item label="流程类型">{{ detailData.processType }}</el-descriptions-item>
          <el-descriptions-item label="申请人">{{ detailData.applicant }}</el-descriptions-item>
          <el-descriptions-item label="申请时间">{{ detailData.applyTime }}</el-descriptions-item>
        </el-descriptions>

        <el-descriptions
          v-if="detailData.formList && detailData.formList.length"
          :column="1" border size="small" class="mb-16"
        >
          <el-descriptions-item v-for="(item, idx) in detailData.formList" :key="idx" :label="item.label">
            <div v-if="item.key === 'documentBody'" class="rich-view" v-html="renderRich(item.display)"></div>
            <pre v-else-if="isLongText(item)" class="pre-wrap">{{ item.display }}</pre>
            <span v-else>{{ item.display }}</span>
          </el-descriptions-item>
        </el-descriptions>

        <div class="detail-footer">
          <el-button
            v-if="currentCc && currentCc.isRead !== 1"
            type="primary" :icon="Check"
            @click="markRead(currentCc)"
          >
            标为已读
          </el-button>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { Search, Refresh, View, Check } from '@element-plus/icons-vue'
import {
  processCcMineApi, processCcUnreadApi, processCcReadApi, processCcReadAllApi, processDetailApi, processDictApi
} from '@/api/process'
import { sanitizeRichText as renderRich } from '@/utils/richText'

const userStore = useUserStore()

/* 筛选条件：流程名称（模糊）、已读状态（0 未读 / 1 已读 / 空 全部）、流程状态（字典值） */
const searchForm = reactive({ processName: '', isRead: '', statusKey: '' })
/* 分页与列表数据、加载态、未读数（未读数同时用于角标与一键已读提示） */
const page = reactive({ current: 1, size: 10 })
const total = ref(0)
const list = ref([])
const loading = ref(false)
const unreadCount = ref(0)

/* 流程状态字典选项（来源 /api/process/dict?model=process_status，前端不写死状态名） */
const statusOptions = ref([])
/* 详情抽屉：开关、详情数据、当前操作的那条抄送记录（标已读要用 ccId） */
const detailVisible = ref(false)
const detailData = ref({})
const currentCc = ref(null)

// 当前登录用户ID：查流程详情时后端要据此判断字段级可见性
const userId = computed(() => userStore.userInfo?.userId)

// 状态名从字典里查，查不到就原样回显状态值（兜底便于排查后端新增状态）
function statusText(key) {
  const hit = statusOptions.value.find(o => String(o.id) === String(key))
  return hit ? hit.name : (key == null ? '—' : String(key))
}
// 状态 -> 标签颜色：通过/完成=绿，拒绝/撤销=红，审批中=蓝，其余（待审批）=黄
function statusTagType(key) {
  // 1待审批 2审批中 3已通过 4已拒绝 5已完成 23已撤销
  const k = Number(key)
  if (k === 3 || k === 5) return 'success'
  if (k === 4 || k === 23) return 'danger'
  if (k === 2) return 'primary'
  return 'warning'
}

// 判断字段是否按长文本渲染：标签命中常见长文本关键词，或内容超过 40 字
function isLongText(item) {
  const label = String(item.label || '')
  const longLabels = ['原因', '说明', '内容', '摘要', '意见', '备注', '正文', '计划', '详情']
  if (longLabels.some(l => label.includes(l))) return true
  return String(item.display || '').length > 40
}

/* 拉流程状态字典：失败当成空字典，页面仍能列出流程，只是状态显示原始值 */
async function loadOptions() {
  try {
    statusOptions.value = await processDictApi('process_status') || []
  } catch {
    statusOptions.value = []
  }
}

/* 只拉未读数：一键已读按钮与标题角标用，比整页刷新轻 */
async function loadUnread() {
  try {
    const res = await processCcUnreadApi()
    unreadCount.value = res?.unread || 0
  } catch {
    unreadCount.value = 0
  }
}

/* 拉抄送列表：空字符串筛选值要转成 undefined 才不会被当成条件传下去；
   后端顺带回未读数，所以这里不必再单独查一次 */
async function loadList() {
  loading.value = true
  try {
    const res = await processCcMineApi({
      current: page.current,
      size: page.size,
      isRead: searchForm.isRead === '' ? undefined : searchForm.isRead,
      statusKey: searchForm.statusKey === '' ? undefined : searchForm.statusKey,
      processName: searchForm.processName || undefined
    })
    list.value = res?.list || []
    total.value = res?.total || 0
    unreadCount.value = res?.unread ?? unreadCount.value
  } catch (error) {
    list.value = []
    total.value = 0
    console.warn('抄送列表加载失败', error)
  } finally {
    loading.value = false
  }
}

// 点搜索：条件变了必须回第一页，否则可能停在越界页看到空列表
function handleSearch() {
  page.current = 1
  loadList()
}
// 重置：清空三个条件并回到第一页重查
function resetSearch() {
  searchForm.processName = ''
  searchForm.isRead = ''
  searchForm.statusKey = ''
  page.current = 1
  loadList()
}

// 单条标为已读：成功后先本地置 1（抽屉里的按钮立刻消失），再刷新列表与未读数保持与服务端一致
async function markRead(row) {
  try {
    await processCcReadApi(row.ccId)
    ElMessage.success('已标记为已读')
    if (row.isRead !== undefined) row.isRead = 1
    await Promise.all([loadList(), loadUnread()])
  } catch (error) {
    ElMessage.error(error.message || '标记已读失败')
  }
}

// 一键全部已读：先确认（明确条数），取消不报错；成功后刷新列表与未读数
async function markAllRead() {
  try {
    await ElMessageBox.confirm(`确认把全部 ${unreadCount.value} 条抄送标记为已读？`, '提示', { type: 'warning' })
  } catch { return }
  try {
    const res = await processCcReadAllApi()
    ElMessage.success(`已标记 ${res?.updated || 0} 条为已读`)
    await Promise.all([loadList(), loadUnread()])
  } catch (error) {
    ElMessage.error(error.message || '操作失败')
  }
}

/* 打开详情：先记住当前抄送行（标已读要用它的 ccId），拿到详情再开抽屉；
   失败时不开抽屉，避免出现空白抽屉 */
async function openDetail(row) {
  currentCc.value = row
  try {
    detailData.value = await processDetailApi(row.processId, userId.value)
    detailVisible.value = true
  } catch (error) {
    ElMessage.error(error.message || '流程详情加载失败')
  }
}

/* 进页面：先拿字典（状态名要靠它翻译），再拉列表；未读数单独异步拉，不阻塞首屏 */
onMounted(async () => {
  await loadOptions()
  await loadList()
  loadUnread()
})
</script>

<style scoped lang="scss">
.mb-16 { margin-bottom: 16px; }

.process-detail {
  padding: 0 8px 20px;
}

.detail-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  margin-top: 16px;
}

.pre-wrap {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-all;
  font-family: inherit;
}

/* 公文正文富文本回显 */
.rich-view { line-height: 1.6; overflow-wrap: anywhere; }
.rich-view :deep(p), .rich-view :deep(div) { margin: 0 0 .4em; }
</style>
