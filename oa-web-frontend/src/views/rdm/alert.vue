<template>
  <div class="alert-page">
    <el-row :gutter="12" class="stat-row">
      <el-col :span="6">
        <BizStatCard title="我的待处理" :value="Number(sum.myPending) || 0" tone="is-red" :icon="Bell" :index="0"
                     :hint="`其中必须处理 ${sum.myBlockPending || 0} 条`"
                     :viz="MiniPingRings" :viz-props="{ ratio: sum.todayTotal ? (Number(sum.myPending) || 0) / sum.todayTotal : 0, color: '#e0455f' }" />
      </el-col>
      <el-col :span="6">
        <BizStatCard title="涉及金额" :value="Number(((sum.myPendingAmount || 0) / 10000).toFixed(2))" unit=" 万" :decimals="2"
                     tone="is-purple" :icon="Money" :index="1" hint="待处理预警合计"
                     :viz="MiniStackBlocks" :viz-props="{ ratio: sum.todayTotal ? (Number(sum.myPending) || 0) / sum.todayTotal : 0, segments: 5, color: '#7465d6' }" />
      </el-col>
      <el-col :span="6">
        <BizStatCard title="今日全公司" :value="Number(sum.todayPending) || 0" tone="is-blue" :icon="DataLine" :index="2"
                     :hint="`共生成 ${sum.todayTotal || 0} 条`"
                     :viz="MiniDotMatrix" :viz-props="{ values: [sum.todayTotal || 0], color: '#2878f0' }" />
      </el-col>
      <el-col :span="6">
        <BizStatCard title="手动补跑" value="生成今日预警" tone="is-amber" :icon="Refresh" :index="3" clickable
                     hint="每日 08:30 自动执行，此处用于补跑" @activate="generate"
                     :viz="MiniHexComb" :viz-props="{ active: true, color: '#e79a24' }" />
      </el-col>
    </el-row>

    <el-card shadow="never" class="main-card">
      <el-tabs v-model="tab" @tab-change="onTabChange">
        <el-tab-pane name="my">
          <template #label>
            <span>我的预警</span>
            <span v-if="Number(sum.myPending) > 0" class="tab-badge">{{ sum.myPending }}</span>
          </template>

          <div class="toolbar">
            <el-radio-group v-model="myStatus" size="small" @change="loadMy">
              <el-radio-button value="">全部</el-radio-button>
              <el-radio-button value="PENDING">待处理</el-radio-button>
              <el-radio-button value="HANDLED">已处理</el-radio-button>
              <el-radio-button value="IGNORED">已忽略</el-radio-button>
            </el-radio-group>
          </div>

          <el-table :data="mine" stripe :row-class-name="rowClass" v-loading="loading">
            <el-table-column label="级别" width="96">
              <template #default="{ row }">
                <el-tag size="small" effect="plain" :type="row.alert_level === 'BLOCK' ? 'danger' : 'warning'">
                  {{ row.levelText }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="typeText" label="类型" width="110" />
            <el-table-column label="预警内容" min-width="340">
              <template #default="{ row }">
                <div class="a-title">{{ row.title }}</div>
                <div class="a-msg">{{ row.content }}</div>
              </template>
            </el-table-column>
            <el-table-column label="金额" width="120" align="right">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <span :class="row.status === 'PENDING' ? 'st-pending' : 'st-done'">{{ row.statusText }}</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="170" align="center">
              <template #default="{ row }">
                <template v-if="canHandle && row.status === 'PENDING'">
                  <el-button link type="success" @click="doHandle(row, 'HANDLED')">已解决</el-button>
                  <el-button link type="info" @click="doHandle(row, 'IGNORED')">忽略</el-button>
                </template>
                <span v-else class="a-msg">{{ row.handle_remark || '-' }}</span>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-if="!loading && !mine.length" description="没有预警，说明目前账上没有需要你处理的事" :image-size="70" />
        </el-tab-pane>

        <el-tab-pane label="全部预警" name="all">
          <div class="toolbar">
            <div class="tl">
              <el-select v-model="filter.status" placeholder="全部状态" clearable style="width: 140px" @change="loadAll">
                <el-option label="待处理" value="PENDING" />
                <el-option label="已处理" value="HANDLED" />
                <el-option label="已忽略" value="IGNORED" />
              </el-select>
              <el-select v-model="filter.level" placeholder="全部级别" clearable style="width: 140px" @change="loadAll">
                <el-option label="必须处理" value="BLOCK" />
                <el-option label="知情即可" value="WARN" />
              </el-select>
            </div>
            <span class="hint">管理者视角：看全公司谁还没处理</span>
          </div>

          <el-table :data="all" stripe :row-class-name="rowClass" v-loading="loading">
            <el-table-column label="级别" width="96">
              <template #default="{ row }">
                <el-tag size="small" effect="plain" :type="row.alert_level === 'BLOCK' ? 'danger' : 'warning'">
                  {{ row.levelText }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="typeText" label="类型" width="110" />
            <el-table-column label="预警内容" min-width="320">
              <template #default="{ row }">
                <div class="a-title">{{ row.title }}</div>
                <div class="a-msg">{{ row.content }}</div>
              </template>
            </el-table-column>
            <el-table-column label="金额" width="120" align="right">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
            <el-table-column label="责任人" width="110">
              <template #default="{ row }">{{ row.receiver_name || '未指派' }}</template>
            </el-table-column>
            <el-table-column prop="biz_date" label="批次" width="110">
              <template #default="{ row }">{{ String(row.biz_date).slice(0, 10) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <span :class="row.status === 'PENDING' ? 'st-pending' : 'st-done'">{{ row.statusText }}</span>
              </template>
            </el-table-column>
            <el-table-column label="推送" width="120">
              <template #default="{ row }">
                <span v-if="row.push_error" class="st-error" :title="row.push_error">失败</span>
                <span v-else class="a-msg">{{ channelText(row.push_channel) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="处理说明" min-width="180">
              <template #default="{ row }">
                <span class="a-msg">{{ row.handle_remark || '-' }}</span>
              </template>
            </el-table-column>
          </el-table>
          <el-empty v-if="!loading && !all.length" description="还没有生成过预警" :image-size="70" />
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Bell, Money, DataLine, Refresh } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { alertGenerateApi, alertMyApi, alertListApi, alertSummaryApi, alertHandleApi } from '@/api/rdm'
import BizStatCard from './components/BizStatCard.vue'
import MiniPingRings from '@/views/attendance/components/MiniPingRings.vue'
import MiniStackBlocks from '@/views/attendance/components/MiniStackBlocks.vue'
import MiniDotMatrix from '@/views/process/components/MiniDotMatrix.vue'
import MiniHexComb from './components/MiniHexComb.vue'

const userStore = useUserStore()
const canHandle = computed(() => userStore.hasPermission('rdm:alert:handle'))

const tab = ref('my')
const loading = ref(false)
const myStatus = ref('PENDING')
const mine = ref([])
const all = ref([])
const sum = reactive({})
const filter = reactive({ status: 'PENDING', level: '' })

const money = (v) => {
  const n = Number(v || 0)
  if (Math.abs(n) >= 10000) return (n / 10000).toFixed(1) + ' 万'
  return n.toFixed(2)
}
const rowClass = ({ row }) => (row.status === 'PENDING' && row.alert_level === 'BLOCK' ? 'row-block' : '')

/* push_channel 形如 "INBOX" 或 "INBOX,WECOM,DING" */
const channelText = (v) => {
  const s = String(v || '')
  if (s.includes('WECOM') && s.includes('DING')) return '企微 + 钉钉'
  if (s.includes('WECOM')) return '已推企业微信'
  if (s.includes('DING')) return '已推钉钉'
  return '仅站内'
}

async function loadMy() {
  mine.value = await alertMyApi(myStatus.value || undefined) || []
}

async function loadAll() {
  all.value = await alertListApi({
    status: filter.status || undefined,
    level: filter.level || undefined
  }) || []
}

async function loadSummary() {
  Object.assign(sum, await alertSummaryApi() || {})
}

function onTabChange() {
  return Promise.all([loadMy(), loadAll()])
}

async function generate() {
  loading.value = true
  try {
    const r = await alertGenerateApi()
    ElMessage.success(`已生成：当日共 ${r.total} 条，待处理 ${r.pending} 条`)
    await Promise.all([loadMy(), loadAll(), loadSummary()])
  } finally {
    loading.value = false
  }
}

async function doHandle(row, status) {
  let remark = ''
  if (status === 'IGNORED') {
    const { value } = await ElMessageBox.prompt(
      '忽略必须写原因，否则下次没人知道为什么放过这笔', '忽略预警',
      { inputPattern: /\S+/, inputErrorMessage: '必须填写原因' })
    remark = value
  } else {
    const { value } = await ElMessageBox.prompt(
      `确认「${row.title}」已解决？可填处理说明：`, '标记已解决',
      { inputPlaceholder: '例如：已补建应收 15 万，凭证号 XXX' })
    remark = value || ''
  }
  await alertHandleApi(row.alert_id, status, remark || undefined)
  ElMessage.success('已更新')
  await Promise.all([loadMy(), loadAll(), loadSummary()])
}

onMounted(async () => {
  loading.value = true
  try {
    await Promise.all([loadMy(), loadAll(), loadSummary()])
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.alert-page { padding: 4px; }
/* 统计卡动效样式在 BizStatCard 组件内 */
.stat-row { margin-bottom: 12px; }

.main-card { border-radius: 8px; }
.toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.toolbar .tl { display: flex; gap: 8px; }
.hint { font-size: 12px; color: #b1b3b8; }
.tab-badge { display: inline-block; margin-left: 6px; font-size: 11px; color: #f56c6c;
  background: #fef0f0; padding: 0 5px; border-radius: 8px; }

.a-title { font-weight: 500; color: #303133; font-size: 13px; }
.a-msg { font-size: 12px; color: #909399; margin-top: 2px; line-height: 1.5; }
.st-pending { color: #e6a23c; }
.st-done { color: #909399; }
.st-error { color: #f56c6c; cursor: help; }

:deep(.row-block) { background: #fffafa; }
</style>
