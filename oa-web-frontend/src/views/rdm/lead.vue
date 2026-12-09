<template>
  <div class="rdm-page lead-page">
    <!-- 统计卡：动效与流程中心一致（错峰入场 + 常驻柔光漂移 + 光标追随高光），
         四张卡各配一种形态的动效图，颜色从 --tone 派生 -->
    <el-row :gutter="16" class="lead-stats">
      <el-col v-for="(card, index) in cards" :key="card.key" :xs="24" :sm="12" :lg="6">
        <div class="stat-card" :class="card.tone" :style="{ '--i': index }"
             @mousemove="trackGlow" @mouseleave="resetGlow">
          <span class="stat-glow" aria-hidden="true"></span>
          <span class="stat-icon"><el-icon><component :is="card.icon" /></el-icon></span>
          <div class="info">
            <div class="num">
              <CountUpValue :value="card.value" :decimals="card.decimals || 0" />
              <em v-if="card.unit">{{ card.unit }}</em>
            </div>
            <div class="title">{{ card.title }}</div>
            <div class="hint">{{ card.hint }}</div>
          </div>
          <div class="stat-viz"><component :is="card.viz.comp" v-bind="card.viz.props" /></div>
        </div>
      </el-col>
    </el-row>

    <div class="rdm-toolbar">
      <el-input v-model="query.keyword" placeholder="项目 / 客户" clearable style="width: 220px" @keyup.enter="loadList" />
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 130px">
        <el-option label="跟进中" value="FOLLOWING" />
        <el-option label="已转投标" value="CONVERTED" />
        <el-option label="已放弃" value="GIVEN_UP" />
      </el-select>
      <el-button type="primary" @click="loadList">查询</el-button>
      <el-button type="success" @click="openCreate">登记线索</el-button>
    </div>

    <el-table :data="rows" border stripe v-loading="loading">
      <el-table-column prop="lead_code" label="线索编号" width="130" />
      <el-table-column prop="project_name" label="拟跟踪项目" min-width="200" show-overflow-tooltip />
      <el-table-column prop="owner_name" label="客户" min-width="160" show-overflow-tooltip />
      <el-table-column prop="source" label="渠道" width="110" />
      <el-table-column prop="region" label="所在地" width="90" />
      <el-table-column label="预计投资额(元)" width="140" align="right">
        <template #default="{ row }">{{ money(row.estimated_amount) }}</template>
      </el-table-column>
      <el-table-column prop="follow_user_name" label="跟进人" width="100" />
      <el-table-column prop="status" label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="statusTagType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="投标" width="150">
        <template #default="{ row }">
          <template v-if="row.bid_code">
            <span class="bid-code">{{ row.bid_code }}</span>
            <el-tag :type="bidTag(row.bid_result)" size="small" effect="light">{{ bidLabel(row.bid_result) }}</el-tag>
          </template>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="190" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <el-button link type="primary" :disabled="row.status === 'CONVERTED'" @click="openFollow(row)">跟进</el-button>
          <el-button link type="warning" :disabled="row.status !== 'FOLLOWING'" @click="toBid(row)">转投标</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 线索详情：跟进时间线 + 关联投标 -->
    <el-drawer v-model="detailVisible" size="560px" :with-header="false">
      <div class="detail-body" v-loading="detailLoading">
        <div class="detail-head">
          <div>
            <span class="detail-code">{{ detail?.lead_code }}</span>
            <h3 class="detail-title">{{ detail?.project_name || '线索详情' }}</h3>
          </div>
          <el-button size="small" @click="detailVisible = false">关闭</el-button>
        </div>

        <template v-if="detail">
          <el-descriptions :column="2" border size="small" class="detail-desc">
            <el-descriptions-item label="客户">{{ detail.owner_name || '-' }}</el-descriptions-item>
            <el-descriptions-item label="渠道">{{ detail.source || '-' }}</el-descriptions-item>
            <el-descriptions-item label="所在地">{{ detail.region || '-' }}</el-descriptions-item>
            <el-descriptions-item label="预计投资额">¥{{ money(detail.estimated_amount) }}</el-descriptions-item>
            <el-descriptions-item label="跟进人">{{ detail.follow_user_name || '-' }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag :type="statusTagType(detail.status)" size="small">{{ statusLabel(detail.status) }}</el-tag>
            </el-descriptions-item>
          </el-descriptions>

          <div v-if="detail.bid_code" class="bid-box">
            <div class="bid-box-head">
              <span>关联投标</span>
              <el-button link type="primary" size="small" @click="goBid">去投标台账</el-button>
            </div>
            <div class="bid-box-body">
              <b>{{ detail.bid_code }}</b>
              <el-tag :type="bidTag(detail.bid_result)" size="small" effect="light">{{ bidLabel(detail.bid_result) }}</el-tag>
              <span class="muted">报价 ¥{{ money(detail.bid_amount) }}</span>
              <span class="muted">保证金 ¥{{ money(detail.bond_amount) }}</span>
              <span class="muted">开标 {{ detail.bid_date || '待定' }}</span>
            </div>
          </div>

          <div class="tl-title">跟进记录（{{ (detail.follows || []).length }}）</div>
          <el-timeline v-if="detail.follows?.length">
            <el-timeline-item
              v-for="f in detail.follows"
              :key="f.follow_id"
              :timestamp="fmtTime(f.create_time)"
              :type="f.action === 'CONVERT' ? 'success' : (f.action === 'STATUS' ? 'warning' : 'primary')"
              placement="top">
              <div class="tl-head">
                <span class="tl-action">{{ actionLabel(f.action) }}</span>
                <span class="muted">{{ f.create_by_name || '-' }}</span>
                <el-tag v-if="f.status_to" size="small" effect="plain">
                  {{ statusLabel(f.status_from) }} → {{ statusLabel(f.status_to) }}
                </el-tag>
              </div>
              <div class="tl-content">{{ f.content }}</div>
            </el-timeline-item>
          </el-timeline>
          <el-empty v-else :image-size="48" description="还没有跟进记录" />
        </template>
      </div>
    </el-drawer>

    <!-- 登记线索 -->
    <el-dialog v-model="createVisible" title="登记线索" width="520px">
      <el-form :model="form" label-width="110px">
        <el-form-item label="项目名称"><el-input v-model="form.projectName" /></el-form-item>
        <el-form-item label="客户名称"><el-input v-model="form.ownerName" /></el-form-item>
        <el-form-item label="渠道"><el-input v-model="form.source" placeholder="招标公告 / 客户直委 / 合作介绍" /></el-form-item>
        <el-form-item label="所在地"><el-input v-model="form.region" /></el-form-item>
        <el-form-item label="预计投资额"><el-input-number v-model="form.estimatedAmount" :min="0" :step="100000" style="width: 100%" /></el-form-item>
        <el-form-item label="跟进记录"><el-input v-model="form.followNote" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreate">保存</el-button>
      </template>
    </el-dialog>

    <!-- 追加跟进：以前是覆盖写，现在是往时间线里追加一条 -->
    <el-dialog v-model="followVisible" title="追加跟进记录" width="520px">
      <el-form :model="followForm" label-width="90px">
        <el-form-item label="跟进内容">
          <el-input v-model="followForm.content" type="textarea" :rows="4" placeholder="本次沟通了什么、下一步做什么" />
        </el-form-item>
        <el-form-item label="线索状态">
          <el-select v-model="followForm.status" style="width: 100%">
            <el-option label="跟进中" value="FOLLOWING" />
            <el-option label="已放弃" value="GIVEN_UP" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="followVisible = false">取消</el-button>
        <el-button type="primary" @click="submitFollow">保存</el-button>
      </template>
    </el-dialog>

    <!-- 转投标：一次把报价、保证金、开标日期填全，落到投标台账 -->
    <el-dialog v-model="bidVisible" title="线索转投标" width="520px">
      <el-alert type="info" :closable="false" show-icon class="bid-tip"
                title="转投标会在投标台账生成一条记录，线索状态变为「已转投标」并记录留痕" />
      <el-form :model="bidForm" label-width="110px" class="bid-form">
        <el-form-item label="项目名称"><el-input v-model="bidForm.projectName" disabled /></el-form-item>
        <el-form-item label="客户"><el-input v-model="bidForm.ownerName" disabled /></el-form-item>
        <el-form-item label="投标报价" required>
          <el-input-number v-model="bidForm.bidAmount" :min="0" :step="10000" style="width: 100%" />
        </el-form-item>
        <el-form-item label="投标保证金">
          <el-input-number v-model="bidForm.bondAmount" :min="0" :step="5000" style="width: 100%" />
        </el-form-item>
        <el-form-item label="开标日期">
          <el-date-picker v-model="bidForm.bidDate" type="date" value-format="YYYY-MM-DD"
                          placeholder="选择开标日期" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bidVisible = false">取消</el-button>
        <el-button type="primary" @click="submitBid">确认转投标</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Aim, ChatDotRound, TrendCharts, Coin } from '@element-plus/icons-vue'
import CountUpValue from '@/components/CountUpValue.vue'
import MiniHexComb from '@/views/rdm/components/MiniHexComb.vue'
import MiniRippleSplit from '@/views/rdm/components/MiniRippleSplit.vue'
import MiniRiseArc from '@/views/rdm/components/MiniRiseArc.vue'
import MiniRunnerTrack from '@/views/rdm/components/MiniRunnerTrack.vue'
import {
  pmsLeadsApi, pmsLeadAddApi, pmsLeadToBidApi,
  pmsLeadStatsApi, pmsLeadDetailApi, pmsLeadFollowApi
} from '@/api/rdm'

const router = useRouter()

const rows = ref([])
const stats = ref({})
const loading = ref(false)
const query = reactive({ keyword: '', status: '' })

const createVisible = ref(false)
const form = reactive({ projectName: '', ownerName: '', source: '', region: '', estimatedAmount: 0, followNote: '' })

const detailVisible = ref(false)
const detail = ref(null)
const detailLoading = ref(false)

const followVisible = ref(false)
const followForm = reactive({ leadId: null, content: '', status: 'FOLLOWING' })

const bidVisible = ref(false)
const bidForm = reactive({ leadId: null, projectName: '', ownerName: '', bidAmount: null, bondAmount: 0, bidDate: '' })

const money = (v) => (v === null || v === undefined) ? '-' : Number(v).toLocaleString('zh-CN', { maximumFractionDigits: 2 })
const statusLabel = (v) => ({ FOLLOWING: '跟进中', CONVERTED: '已转投标', GIVEN_UP: '已放弃' }[v] || v || '-')
const statusTagType = (v) => ({ CONVERTED: 'success', GIVEN_UP: 'info' }[v] || 'primary')
const bidLabel = (v) => ({ PENDING: '待开标', WON: '已中标', LOST: '未中标' }[v] || '待开标')
const bidTag = (v) => ({ WON: 'success', LOST: 'danger' }[v] || 'warning')
const actionLabel = (v) => ({ NOTE: '跟进', STATUS: '状态变更', CONVERT: '转投标' }[v] || '跟进')
const fmtTime = (v) => (v || '').replace('T', ' ').slice(0, 16) || '-'

/* 金额按「万」展示：27px 的数字塞不下 7,000,000，四张卡要一样高 */
const wan = (v) => Math.round((Number(v) || 0) / 10000)

/**
 * 四张卡：数值来自后端统计，右侧各配一种形态的动效图。
 * 图不是装饰——表盘显示转化率、跑道显示已转化占预计的比例，
 * 蜂窝和涟漪用 active 表达「有没有货 / 还在不在动」。
 */
const cards = computed(() => {
  const s = stats.value
  const total = Number(s.total) || 0
  const following = Number(s.following) || 0
  const converted = Number(s.converted) || 0
  const estimated = Number(s.estimatedAmount) || 0
  const convertedAmount = Number(s.convertedAmount) || 0
  const rate = Number(s.convertRate) || 0
  return [
    {
      key: 'total', tone: 'is-total', icon: Aim, title: '线索总数',
      value: total, unit: ' 条', hint: `预计 ¥${wan(estimated)} 万`,
      viz: { comp: MiniHexComb, props: { active: total > 0, color: '#2878f0' } }
    },
    {
      key: 'following', tone: 'is-following', icon: ChatDotRound, title: '跟进中',
      value: following, unit: ' 条', hint: following ? '还有机会，继续推进' : '没有在跟的线索',
      viz: { comp: MiniRippleSplit, props: { active: following > 0, color: '#e8681a' } }
    },
    {
      key: 'converted', tone: 'is-converted', icon: TrendCharts, title: '已转投标',
      value: converted, unit: ' 条', hint: `转化率 ${rate}%`,
      viz: { comp: MiniRiseArc, props: { ratio: rate / 100, color: '#21a881' } }
    },
    {
      key: 'amount', tone: 'is-money', icon: Coin, title: '已转化金额',
      value: wan(convertedAmount), unit: ' 万元',
      hint: estimated ? `占预计 ${Math.round(convertedAmount / estimated * 100)}%` : '暂无预计金额',
      viz: { comp: MiniRunnerTrack, props: { ratio: estimated ? convertedAmount / estimated : 0, color: '#7465d6' } }
    }
  ]
})

/* 光标位置写进 CSS 变量，::after 用它定位高光圆心 */
function trackGlow(event) {
  const target = event.currentTarget
  if (!target) return
  const rect = target.getBoundingClientRect()
  target.style.setProperty('--mx', `${event.clientX - rect.left}px`)
  target.style.setProperty('--my', `${event.clientY - rect.top}px`)
}
function resetGlow(event) {
  const target = event.currentTarget
  target?.style.removeProperty('--mx')
  target?.style.removeProperty('--my')
}

async function loadList() {
  loading.value = true
  try {
    const [list, st] = await Promise.all([
      pmsLeadsApi(query).catch(() => []),
      pmsLeadStatsApi().catch(() => ({}))
    ])
    rows.value = list || []
    stats.value = st || {}
  } finally {
    loading.value = false
  }
}

function openCreate() {
  Object.assign(form, { projectName: '', ownerName: '', source: '', region: '', estimatedAmount: 0, followNote: '' })
  createVisible.value = true
}

async function submitCreate() {
  if (!form.projectName) return ElMessage.warning('请填写项目名称')
  await pmsLeadAddApi(form)
  ElMessage.success('线索已登记')
  createVisible.value = false
  loadList()
}

async function openDetail(row) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  try {
    detail.value = await pmsLeadDetailApi(row.lead_id)
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '加载线索详情失败')
  } finally {
    detailLoading.value = false
  }
}

function openFollow(row) {
  followForm.leadId = row.lead_id
  followForm.content = ''
  followForm.status = row.status === 'GIVEN_UP' ? 'GIVEN_UP' : 'FOLLOWING'
  followVisible.value = true
}

async function submitFollow() {
  if (!followForm.content.trim()) return ElMessage.warning('请填写跟进内容')
  try {
    await pmsLeadFollowApi(followForm.leadId, { content: followForm.content, status: followForm.status })
    ElMessage.success('跟进记录已保存')
    followVisible.value = false
    const current = followForm.leadId
    loadList()
    if (detailVisible.value && detail.value?.lead_id === current) openDetail({ lead_id: current })
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '保存失败')
  }
}

function toBid(row) {
  bidForm.leadId = row.lead_id
  bidForm.projectName = row.project_name
  bidForm.ownerName = row.owner_name
  bidForm.bidAmount = Number(row.estimated_amount) || null
  bidForm.bondAmount = 0
  bidForm.bidDate = ''
  bidVisible.value = true
}

async function submitBid() {
  if (!bidForm.bidAmount) return ElMessage.warning('请填写投标报价')
  try {
    await pmsLeadToBidApi(bidForm.leadId, {
      bidAmount: bidForm.bidAmount,
      bondAmount: bidForm.bondAmount,
      bidDate: bidForm.bidDate || null
    })
    ElMessage.success('已转入投标台账，可在投标管理中查看')
    bidVisible.value = false
    loadList()
    if (detailVisible.value) detailVisible.value = false
  } catch (e) {
    ElMessage.error(e?.response?.data?.message || '转投标失败')
  }
}

function goBid() {
  detailVisible.value = false
  router.push('/rdm/bid')
}

onMounted(loadList)
</script>

<style scoped>
.lead-page { padding: 0; }

/* ---- 统计卡：错峰上滑 + 常驻柔光漂移 + 光标追随高光，与流程中心一致 ---- */
.stat-card {
  position: relative; display: flex; align-items: center; gap: 14px;
  min-height: 118px; margin-bottom: 16px; padding: 18px 20px; overflow: hidden;
  background: var(--oa-surface); border: 1px solid var(--oa-border); border-radius: 10px;
  box-shadow: 0 5px 18px var(--oa-shadow, rgba(33, 56, 93, .035));
  transition: border-color .2s, box-shadow .2s, transform .2s;
  animation: stat-rise .5s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: calc(var(--i, 0) * 80ms);
}
.stat-card:hover {
  border-color: color-mix(in srgb, var(--tone) 40%, var(--oa-border));
  box-shadow: 0 8px 22px var(--oa-shadow, rgba(33, 56, 93, .08));
  transform: translateY(-2px);
}

/* 每张卡一个色调，柔光、图标底色、数字悬停色都从这儿派生 */
.stat-card.is-total { --tone: #2878f0; }
.stat-card.is-following { --tone: #e8681a; }
.stat-card.is-converted { --tone: #21a881; }
.stat-card.is-money { --tone: #7465d6; }

@keyframes stat-rise {
  from { opacity: 0; translate: 0 14px; }
  to { opacity: 1; translate: 0 0; }
}

/* 常驻柔光：不依赖鼠标，用本卡色调持续漂移 + 呼吸 */
.stat-glow { position: absolute; inset: 0; border-radius: inherit; overflow: hidden; pointer-events: none; }
.stat-glow::before {
  content: ''; position: absolute; left: -20%; top: -55%; width: 140%; height: 210%;
  background: radial-gradient(closest-side, color-mix(in srgb, var(--tone) 14%, transparent), transparent 72%);
  animation: glow-drift 7s ease-in-out infinite; animation-delay: calc(var(--i) * 900ms);
  will-change: transform, opacity;
}
@keyframes glow-drift {
  0% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
  30% { transform: translate3d(13%, -9%, 0) scale(1.2); opacity: 1; }
  62% { transform: translate3d(17%, 5%, 0) scale(1.05); opacity: .74; }
  100% { transform: translate3d(-16%, 7%, 0) scale(1); opacity: .8; }
}
/* 悬停时再叠一层跟随光标的高光，常驻光由动画自己控制 */
.stat-glow::after {
  content: ''; position: absolute; inset: 0; opacity: 0;
  background: radial-gradient(190px circle at var(--mx, 50%) var(--my, 50%),
              color-mix(in srgb, var(--tone) 18%, transparent), transparent 66%);
  transition: opacity .3s ease;
}
.stat-card:hover .stat-glow::after { opacity: 1; }

.info, .stat-viz { position: relative; z-index: 1; }
.stat-icon {
  position: relative; display: inline-flex; align-items: center; justify-content: center;
  width: 48px; height: 48px; flex: 0 0 48px; border-radius: 8px;
  background: color-mix(in srgb, var(--tone) 14%, var(--oa-surface)); color: var(--tone); font-size: 23px;
}
.stat-viz { position: relative; display: grid; place-items: center; flex: 0 0 auto; margin-left: auto; padding-left: 10px; }
/* 迷你图内部写死了深色描边，暗色主题下会在深底上消失，这里统一换成主题色 */
.stat-viz :deep(.pct) { color: var(--oa-text); }
.stat-viz :deep(.pct i) { color: var(--oa-muted); }
.stat-viz :deep(.track) { stroke: var(--oa-border); }
.stat-viz :deep(.needle line) { stroke: var(--oa-text); }
.stat-viz :deep(.hub) { fill: var(--oa-text); }
.stat-viz :deep(.rail) { background: var(--oa-border); }
.stat-viz :deep(.mark.end) { background: var(--oa-border); }
.stat-card .info .num {
  color: var(--oa-text); font-size: 27px; font-weight: 700; line-height: 1.1;
  font-variant-numeric: tabular-nums; transition: color .24s ease;
}
.stat-card .info .num em { margin-left: 2px; font-size: 14px; font-style: normal; font-weight: 600; color: var(--oa-muted); }
.stat-card .info .title { margin-top: 7px; color: var(--oa-muted); font-size: 13px; }
.stat-card .info .hint { margin-top: 3px; color: var(--oa-muted); font-size: 12px; opacity: .85; }
.stat-card:hover .info .num { color: var(--tone); }

@media (max-width: 768px) { .stat-viz { display: none; } }
@media (prefers-reduced-motion: reduce) {
  /* 只关入场与过渡；常驻柔光降级为静态保留，颜色不该消失 */
  .stat-card { animation: none !important; }
  .stat-card, .info .num { transition: none !important; }
  .stat-glow::before { animation: none; transform: translate3d(-16%, 7%, 0); opacity: .85; }
}

.rdm-toolbar { display: flex; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }
.muted { color: var(--oa-muted); font-size: 12px; }
.bid-code { font-size: 12px; color: var(--oa-text); margin-right: 6px; }

/* 详情抽屉 */
.detail-body { padding: 18px 20px 28px; }
.detail-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; margin-bottom: 14px; }
.detail-code { font-size: 12px; color: var(--oa-muted); letter-spacing: .5px; }
.detail-title { margin: 4px 0 0; font-size: 18px; color: var(--oa-text); }
.detail-desc { margin-bottom: 14px; }

.bid-box { margin-bottom: 18px; padding: 10px 12px; border-radius: 8px;
  background: var(--oa-surface-muted); border: 1px solid var(--oa-border); }
.bid-box-head { display: flex; align-items: center; justify-content: space-between; font-size: 13px; color: var(--oa-text); margin-bottom: 6px; }
.bid-box-body { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; font-size: 13px; color: var(--oa-text); }

.tl-title { font-size: 13px; font-weight: 600; color: var(--oa-text); margin: 6px 0 12px; }
.tl-head { display: flex; align-items: center; gap: 8px; margin-bottom: 4px; }
.tl-action { font-size: 13px; font-weight: 600; color: var(--oa-text); }
.tl-content { font-size: 13px; line-height: 1.7; color: var(--oa-text); white-space: pre-wrap; }

.bid-tip { margin-bottom: 14px; }
.bid-form { margin-top: 4px; }
</style>
