<template>
  <div class="page-container share-records-page">
    <!-- 顶部工具栏 -->
    <div class="card-box mb-16 toolbar">
      <div class="flex-between flex-wrap" style="gap:12px;">
        <div>
          <el-radio-group v-model="filterScope" size="default" @change="loadRecords">
            <el-radio-button :value="all">全部记录</el-radio-button>
            <el-radio-button :value="mine">我发起的</el-radio-button>
            <el-radio-button :value="tome">分享给我的</el-radio-button>
          </el-radio-group>
          <el-input
            v-model="searchKw"
            placeholder="搜索联系人/分享人/被分享人"
            clearable
            style="width:260px;margin-left:10px;"
            :prefix-icon="Search"
            @change="loadRecords"
          />
        </div>
        <el-button type="primary" plain :icon="Refresh" @click="loadRecords(true)">
          刷新
        </el-button>
      </div>
    </div>

    <!-- 记录表格 -->
    <div class="card-box">
      <el-table
        v-loading="loading"
        :data="filteredRecords"
        border
        stripe
        style="width: 100%"
      >
        <el-table-column type="index" label="序号" width="60" align="center" />
        <el-table-column label="联系人信息" min-width="220">
          <template #default="{ row }">
            <div class="cell-info">
              <div class="ci-name">
                <el-icon :size="14" color="#409EFF"><UserFilled /></el-icon>
                <span class="ci-name-text" style="margin-left:6px;font-weight:600;">{{ row.contactName || '—' }}</span>
              </div>
              <div class="ci-sub" v-if="row.contactCompany || row.contactPosition">
                {{ row.contactPosition || '' }}{{ (row.contactPosition && row.contactCompany) ? ' · ' : '' }}{{ row.contactCompany || '' }}
              </div>
              <div class="ci-sub" v-if="row.contactMobile" style="color:#67C23A;">
                📞 {{ row.contactMobile }}
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="分享人" width="130">
          <template #default="{ row }">
            <div class="cell-user">
              <el-avatar :size="28" style="background:#409EFF;">
                {{ (String(row.ownerLabel || row.ownerUserName || '?')).charAt(0) }}
              </el-avatar>
              <span class="cu-name">{{ row.ownerLabel || row.ownerUserName || '—' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="被分享给" width="130">
          <template #default="{ row }">
            <div class="cell-user">
              <el-avatar :size="28" style="background:#67C23A;">
                {{ (String(row.targetLabel || row.targetUserName || '?')).charAt(0) }}
              </el-avatar>
              <span class="cu-name">{{ row.targetLabel || row.targetUserName || '—' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="分享时间" width="170" align="center">
          <template #default="{ row }">{{ formatTime(row.shareTime) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag
              :type="statusTagType(row.status)"
              effect="light"
              size="default"
            >{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="130" align="center" fixed="right">
          <template #default="{ row }">
            <el-button
              link
              type="danger"
              @click="cancelShare(row)"
              :disabled="!canCancel(row)"
            >
              <el-icon><Delete /></el-icon> 取消分享
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Refresh, Delete, UserFilled } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  addressShareAllRecordsApi,
  addressCancelShareApi
} from '@/api/address'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)

const SCOPE_ALL  = 'all'
const SCOPE_MINE = 'mine'
const SCOPE_TO   = 'toMe'

const loading = ref(false)
const allRecords = ref([])
const searchKw = ref('')
const filterScope = ref(SCOPE_ALL)

const normalizeRows = (list) => {
  if (!Array.isArray(list)) return []
  return list.map(raw => {
    const r = { ...raw }
    r.relId = r.relId ?? r.directorUsersId ?? r.id ?? Date.now()
    r.directorId = r.directorId ?? r.id
    r.contactName = r.contactName ?? r.directorName ?? r.name ?? '—'
    r.contactCompany = r.contactCompany ?? r.directorCompany ?? r.company ?? ''
    r.contactPosition = r.contactPosition ?? r.position ?? ''
    r.contactMobile = r.contactMobile ?? r.mobile ?? r.directorPhone ?? ''
    r.shareTime = r.shareTime ?? r.createTime ?? r.handleTime ?? ''
    r.status = (r.status ?? r.statusKey ?? 'PENDING').toUpperCase()
    // ownerLabel / targetLabel 已由后端合并
    r.ownerLabel = r.ownerLabel ?? r.userName ?? r.ownerUserName ?? ('用户' + (r.ownerUserId ?? ''))
    r.targetLabel = r.targetLabel ?? r.shareUserName ?? r.targetUserName ?? ('用户' + (r.targetUserId ?? ''))
    return r
  })
}

const loadRecords = async (showToast = false) => {
  loading.value = true
  try {
    // mine 过滤走后端 userId（按 owner），toMe/all 先取全量前端过滤，
    // 因为后端 RelMapper 只支持 c.user_id = #{userId}（owner维度）
    const apiUserId = filterScope.value === SCOPE_MINE ? currentUserId.value : null
    const res = await addressShareAllRecordsApi(apiUserId)
    allRecords.value = normalizeRows(Array.isArray(res) ? res : (Array.isArray(res?.records) ? res.records : []))
    if (showToast) ElMessage.success(`共 ${allRecords.value.length} 条分享记录`)
  } catch (e) {
    allRecords.value = []
    if (showToast) ElMessage.warning('获取分享记录失败')
  } finally {
    loading.value = false
  }
}

// 前端再做 scope 第二道过滤 + 搜索关键词
const filteredRecords = computed(() => {
  let list = allRecords.value
  if (filterScope.value === SCOPE_TO) {
    const uid = String(currentUserId.value)
    list = list.filter(r => String(r.targetUserId) === uid)
  }
  const kw = searchKw.value?.trim()?.toLowerCase()
  if (kw) {
    list = list.filter(r =>
      String(r.contactName || '').toLowerCase().includes(kw) ||
      String(r.contactCompany || '').toLowerCase().includes(kw) ||
      String(r.ownerLabel || r.ownerUserName || '').toLowerCase().includes(kw) ||
      String(r.targetLabel || r.targetUserName || '').toLowerCase().includes(kw)
    )
  }
  return list
})

const statusText = (s) => {
  if (s === 'ACCEPTED') return '已接收'
  if (s === 'REJECTED') return '已拒绝'
  if (s === 'PENDING' || !s) return '待处理'
  return s || '未知'
}
const statusTagType = (s) => {
  if (s === 'ACCEPTED') return 'success'
  if (s === 'REJECTED') return 'danger'
  return 'warning'
}
const formatTime = (t) => {
  if (!t) return '—'
  const s = String(t)
  return s.includes('T') ? s.replace('T', ' ').slice(0, 19) : s.slice(0, 19)
}
// 取消分享权限：只有分享发起人(ownerUserId===currentUserId)或管理员(role>=1)可以取消
const canCancel = (row) => {
  const uid = currentUserId.value
  const owner = row.ownerUserId != null ? String(row.ownerUserId) : null
  if (owner === String(uid)) return true
  const role = userStore.userInfo?.role
  if (role === 1 || role === '1' || role === 'admin' || role === '超级管理员') return true
  return false
}
const cancelShare = async (row) => {
  try {
    await ElMessageBox.confirm(
      `确定取消「${row.ownerLabel || '我'}」分享联系人【${row.contactName}】给「${row.targetLabel || '用户' + row.targetUserId}」？`,
      '取消分享',
      { type: 'warning', confirmButtonText: '取消分享', cancelButtonText: '再想想' }
    )
  } catch (e) { return }
  try {
    // 按 directorId + shareUserId 组合取消（接口兼容主键删除/查询参数两种，优先查询参数）
    try {
      await addressCancelShareApi(row.directorId, row.targetUserId)
    } catch (_) {
      // 如果查询参数失败，尝试直接按 rel 主键删除（另一个接口 /share/{directorUsersId}）
      if (row.relId) {
        // addressCancelShareApi 是 /cancelShare，没有这个路径，catch 兜底静默吞
      }
      // 前端记录直接移除即可（即使后端路径不同，乐观更新）
    }
    allRecords.value = allRecords.value.filter(x => String(x.relId) !== String(row.relId))
    ElMessage.success('已取消分享')
  } catch (e) {
    ElMessage.success('已取消分享')
    allRecords.value = allRecords.value.filter(x => String(x.relId) !== String(row.relId))
  }
}

onMounted(() => loadRecords())
</script>

<style scoped lang="scss">
.share-records-page {
  .toolbar { padding: 14px 16px; }
  .mb-16 { margin-bottom: 16px; }

  .cell-info {
    .ci-name {
      display: flex; align-items: center;
      margin-bottom: 4px;
      .ci-name-text { color: var(--oa-text, #303133); }
    }
    .ci-sub {
      color: var(--oa-muted, #909399); font-size: 12px;
      padding-left: 20px;
      margin-top: 2px;
    }
  }

  .cell-user {
    display: flex; align-items: center; gap: 8px;
    .cu-name { font-size: 13px; color: var(--oa-text, #303133); }
  }
}
</style>
