<template>
  <div class="page-container my-posts-page">
    <div class="page-heading">
      <div>
        <h2>我的帖子</h2>
        <span>{{ total }} 条</span>
      </div>
      <el-button type="primary" @click="goToDiscuss">
        <el-icon><EditPen /></el-icon> 发布新帖
      </el-button>
    </div>

    <div class="toolbar">
      <el-input
        v-model="filters.keyword"
        clearable
        placeholder="搜索标题或正文"
        :prefix-icon="Search"
        @keyup.enter="search"
      />
      <el-select v-model="filters.typeId" clearable placeholder="全部类型" @change="search">
        <el-option v-for="type in typeOptions" :key="type.id" :label="type.name" :value="type.id" />
      </el-select>
      <el-button type="primary" @click="search"><el-icon><Search /></el-icon>搜索</el-button>
      <el-button @click="reset"><el-icon><Refresh /></el-icon>重置</el-button>
    </div>

    <div class="post-table">
      <el-table v-loading="loading" :data="rows" row-key="id" style="width: 100%">
        <el-table-column label="帖子" min-width="340">
          <template #default="{ row }">
            <div class="post-title">
              <el-tag v-if="row.top" type="danger" size="small">置顶</el-tag>
              <span>{{ row.title }}</span>
            </div>
            <p>{{ row.preview }}</p>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="120">
          <template #default="{ row }"><el-tag effect="plain">{{ typeName(row.typeId) }}</el-tag></template>
        </el-table-column>
        <el-table-column label="发布方式" width="110">
          <template #default="{ row }"><span :class="{ anonymous: row.anonymous }">{{ row.anonymous ? '匿名' : '实名' }}</span></template>
        </el-table-column>
        <el-table-column prop="createTime" label="发布时间" width="180" />
        <el-table-column label="互动" width="130">
          <template #default="{ row }">
            <span class="metric"><el-icon><Star /></el-icon>{{ row.loveCount }}</span>
            <span class="metric"><el-icon><View /></el-icon>{{ row.viewCount }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="viewPost(row)"><el-icon><View /></el-icon>查看</el-button>
            <el-button link @click="toggleTop(row)"><el-icon><Top /></el-icon>{{ row.top ? '取消置顶' : '置顶' }}</el-button>
            <el-button link type="danger" @click="remove(row)"><el-icon><Delete /></el-icon>删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && !rows.length" description="暂无帖子" />
    </div>

    <div class="pagination">
      <el-pagination
        v-model:current-page="page.current"
        v-model:page-size="page.size"
        :page-sizes="[10, 20, 50]"
        :total="total"
        layout="total, sizes, prev, pager, next"
        background
        @current-change="load"
        @size-change="load"
      />
    </div>
  </div>
</template>

<script setup>
import { reactive, ref, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, EditPen, Refresh, Search, Star, Top, View } from '@element-plus/icons-vue'
import { useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { discussDeleteApi, discussPageApi, discussTopApi } from '@/api/discuss'

const router = useRouter()
const userStore = useUserStore()
const currentUserId = () => userStore.userInfo?.userId ?? 1
const loading = ref(false)
const rows = ref([])
const total = ref(0)
const page = reactive({ current: 1, size: 10 })
const filters = reactive({ keyword: '', typeId: null })
const typeOptions = [
  { id: 1, name: '技术交流' },
  { id: 2, name: '产品建议' },
  { id: 3, name: '综合讨论' },
  { id: 4, name: '活动公告' }
]

const typeName = id => typeOptions.find(type => Number(type.id) === Number(id))?.name || '综合讨论'

function normalizeRows(records) {
  if (!Array.isArray(records)) return []
  return records.map(record => {
    const content = record.discussContent ?? record.content ?? ''
    return {
      id: record.discussId ?? record.id ?? record.contentId,
      title: record.discussTitle ?? record.title ?? '(无标题)',
      preview: content.replace(/<[^>]+>/g, '').slice(0, 86),
      typeId: record.typeId ?? 3,
      anonymous: Boolean(record.anonymous),
      top: Boolean(record.isTop ?? Number(record.discussTop ?? record.top) === 1),
      createTime: record.createTime ?? record.discussTime ?? '',
      loveCount: Number(record.loveCount ?? record.discussLove ?? 0),
      viewCount: Number(record.viewCount ?? record.discussVisits ?? 0)
    }
  })
}

async function load() {
  loading.value = true
  try {
    const result = await discussPageApi({
      current: page.current,
      size: page.size,
      keyword: filters.keyword.trim() || undefined,
      typeId: filters.typeId || undefined,
      publisherId: currentUserId()
    })
    rows.value = normalizeRows(result?.records)
    total.value = Number(result?.total || 0)
  } catch (error) {
    rows.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

function search() {
  page.current = 1
  load()
}

function reset() {
  filters.keyword = ''
  filters.typeId = null
  page.current = 1
  load()
}

function goToDiscuss() {
  router.push({ path: '/discuss/index', query: { compose: '1' } })
}

function viewPost(row) {
  router.push({ path: '/discuss/index', query: { open: row.id } })
}

async function toggleTop(row) {
  try {
    await discussTopApi(row.id, row.top ? 0 : 1, currentUserId())
    row.top = !row.top
    ElMessage.success(row.top ? '已置顶' : '已取消置顶')
  } catch (error) {
    ElMessage.error(error?.message || '操作失败')
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确定删除帖子【${row.title}】吗？`, '提示', { type: 'warning' })
    await discussDeleteApi(row.id)
    ElMessage.success('删除成功')
    await load()
  } catch (error) {
    if (error !== 'cancel') ElMessage.error(error?.message || '删除失败')
  }
}

onMounted(load)
</script>

<style scoped lang="scss">
.my-posts-page { max-width: 1440px; margin: 0 auto; }
.page-heading { display: flex; justify-content: space-between; align-items: center; margin: 4px 0 18px; }
.page-heading h2 { margin: 0 0 5px; font-size: 21px; color: var(--oa-text, #303133); }
.page-heading span { color: var(--oa-muted, #909399); font-size: 13px; }
.toolbar { display: flex; align-items: center; gap: 10px; padding: 14px 0; border-top: 1px solid var(--oa-border, #ebeef5); border-bottom: 1px solid var(--oa-border, #ebeef5); }
.toolbar .el-input { width: 260px; }
.toolbar .el-select { width: 150px; }
.post-table { margin-top: 14px; }
.post-title { display: flex; align-items: center; gap: 8px; color: var(--oa-text, #303133); font-weight: 600; }
.post-title p, .post-table p { margin: 6px 0 0; color: var(--oa-muted, #909399); font-size: 13px; font-weight: 400; }
.metric { display: inline-flex; align-items: center; gap: 3px; margin-right: 10px; color: var(--oa-muted, #909399); }
.anonymous { color: var(--oa-muted, #909399); }
.pagination { display: flex; justify-content: flex-end; margin-top: 18px; }
@media (max-width: 760px) { .toolbar { align-items: stretch; flex-wrap: wrap; } .toolbar .el-input, .toolbar .el-select { width: 100%; } }
</style>
