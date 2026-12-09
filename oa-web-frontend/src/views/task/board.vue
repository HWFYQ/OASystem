<template>
  <div class="page-container task-board-page">
    <div class="board-shell">
      <!-- 左侧：WPS 式任务树 -->
      <aside class="board-side">
        <div class="side-head">
          <span class="side-title">任务</span>
          <span class="side-total">{{ summary.total }}</span>
        </div>
        <el-input
          v-model="treeKeyword"
          size="small"
          placeholder="搜索分组 / 清单"
          :prefix-icon="Search"
          clearable
          class="side-search"
        />
        <el-tree
          ref="treeRef"
          :data="treeData"
          node-key="key"
          :props="{ label: 'label', children: 'children' }"
          default-expand-all
          highlight-current
          :expand-on-click-node="false"
          :filter-node-method="filterTreeNode"
          class="side-tree"
          @node-click="onNodeClick"
        >
          <template #default="{ data }">
            <div class="tree-node" :class="{ 'is-view': !data.children }">
              <el-icon v-if="iconOf(data.icon)" class="tree-icon"><component :is="iconOf(data.icon)" /></el-icon>
              <span class="tree-label">{{ data.label }}</span>
              <span class="tree-count" :class="{ danger: data.danger }">{{ data.count ?? '' }}</span>
            </div>
          </template>
        </el-tree>
        <div class="side-foot">拖拽卡片可以直接改状态</div>
      </aside>

      <!-- 右侧：状态看板 -->
      <section class="board-main">
        <header class="board-head">
          <div class="head-left">
            <h3>{{ selectedLabel }}</h3>
            <p class="head-sub">
              共 {{ summary.total }} 个任务
              <span class="sep">·</span>进行中 {{ summary.doing }}
              <span class="sep">·</span>已完成 {{ summary.done }}
              <span class="sep">·</span>逾期 {{ summary.overdue }}
            </p>
          </div>
          <div class="head-right">
            <el-input
              v-model="keyword"
              placeholder="搜索标题 / 发布人 / 接收人"
              :prefix-icon="Search"
              clearable
              class="head-search"
            />
            <el-button :icon="Refresh" :loading="loading" @click="reload">刷新</el-button>
          </div>
        </header>

        <div v-loading="loading" class="kanban">
          <div v-for="col in columns" :key="col.id" class="kanban-col">
            <div class="col-head">
              <span class="col-dot" :style="{ background: col.color || 'var(--oa-muted)' }"></span>
              <span class="col-name">{{ col.name }}</span>
              <span class="col-count">{{ keyword ? filteredCards(col).length : col.count }}</span>
            </div>
            <div :ref="el => setColRef(el, col.id)" class="col-body" :data-status="col.id">
              <article
                v-for="card in filteredCards(col)"
                :key="card.taskId"
                class="kanban-card"
                :data-id="card.taskId"
                @click="openDetail(card)"
              >
                <div class="card-inner">
                  <div class="card-head">
                    <span class="card-type" :style="typeStyle(card)">{{ card.typeName }}</span>
                    <span v-if="card.priority" class="card-priority">{{ card.priority }}</span>
                  </div>
                  <div class="card-title">{{ card.taskTitle }}</div>
                  <div class="card-meta">
                    <span class="meta" :class="{ danger: card.overdue }">
                      <el-icon><Calendar /></el-icon>{{ card.endTime || '无截止' }}
                    </span>
                    <span class="meta ellipsis">
                      <el-icon><User /></el-icon>{{ card.receiverText }}
                    </span>
                  </div>
                  <div class="card-bar">
                    <div class="bar-track">
                      <div class="bar-inner" :style="{ width: progressOf(card) + '%', background: col.color || 'var(--oa-primary)' }"></div>
                    </div>
                    <span class="bar-num">{{ progressOf(card) }}%</span>
                  </div>
                </div>
              </article>
              <div v-if="!filteredCards(col).length" class="col-empty">暂无任务</div>
            </div>
          </div>
        </div>
      </section>
    </div>

    <!-- 任务详情 -->
    <el-drawer v-model="detailVisible" title="任务详情" size="480px">
      <div v-if="detailCard" class="board-detail">
        <div class="d-title">{{ detailCard.taskTitle }}</div>
        <div class="d-tags">
          <span class="card-type" :style="typeStyle(detailCard)">{{ detailCard.typeName }}</span>
          <span v-if="detailCard.overdue" class="d-overdue">已逾期</span>
          <span v-if="detailCard.priority" class="card-priority">{{ detailCard.priority }}</span>
        </div>

        <div class="d-progress">
          <div class="bar-track">
            <div class="bar-inner" :style="{ width: progressOf(detailCard) + '%' }"></div>
          </div>
          <span class="bar-num">{{ progressOf(detailCard) }}%</span>
        </div>

        <el-descriptions :column="1" border size="small" class="d-desc">
          <el-descriptions-item label="发布人">{{ detailCard.publisherName }}</el-descriptions-item>
          <el-descriptions-item label="接收人">{{ detailCard.receiverText }}</el-descriptions-item>
          <el-descriptions-item label="截止时间">{{ detailCard.endTime || '—' }}</el-descriptions-item>
          <el-descriptions-item label="发布时间">{{ detailCard.publishTime || '—' }}</el-descriptions-item>
        </el-descriptions>

        <div class="d-block">
          <div class="d-block-title">任务描述</div>
          <div class="d-text">{{ detailCard.taskDescribe || '暂无描述' }}</div>
        </div>

        <div class="d-block">
          <div class="d-block-title">修改状态</div>
          <div class="d-status">
            <el-select v-model="detailStatus" size="default" style="width: 180px">
              <el-option v-for="col in columns" :key="col.id" :label="col.name" :value="col.id" />
            </el-select>
            <el-button type="primary" :loading="savingStatus" @click="saveDetailStatus">保存状态</el-button>
          </div>
        </div>

        <div class="d-block">
          <div class="d-block-title">处理日志</div>
          <el-timeline v-if="detailLogs.length" class="d-logs">
            <el-timeline-item
              v-for="(log, idx) in detailLogs"
              :key="idx"
              :timestamp="log.createTime || log.time"
              placement="top"
            >
              <div class="log-title">{{ log.loggerTitle || '处理记录' }}</div>
              <div class="log-content">{{ log.loggerContent || log.taskDescribe || '无说明' }}</div>
            </el-timeline-item>
          </el-timeline>
          <div v-else class="d-empty">暂无处理日志</div>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount, nextTick, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  Search, Refresh, Calendar, User, Files, Promotion, Download,
  WarningFilled, Collection, Document
} from '@element-plus/icons-vue'
import Sortable from 'sortablejs'
import { useUserStore } from '@/stores/user'
import { taskBoardTreeApi, taskBoardListApi, taskDetailApi, taskUpdateStatusApi } from '@/api/task'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)

const ICONS = { User, Files, Promotion, Download, WarningFilled, Collection, Document }
const iconOf = (name) => ICONS[name] || null

const treeRef = ref(null)
const treeData = ref([])
const treeKeyword = ref('')
const selectedKey = ref('all')
const selectedLabel = ref('全部任务')

const keyword = ref('')
const loading = ref(false)
const columns = ref([])
const summary = reactive({ total: 0, doing: 0, done: 0, overdue: 0 })

const detailVisible = ref(false)
const detailCard = ref(null)
const detailLogs = ref([])
const detailStatus = ref(null)
const savingStatus = ref(false)

const colRefs = new Map()
let sortables = []
let suppressClick = false

watch(treeKeyword, (v) => treeRef.value?.filter(v))

function filterTreeNode(value, data) {
  return !value || String(data.label || '').includes(value)
}

function setColRef(el, id) {
  if (el) colRefs.set(id, el)
}

async function loadTree() {
  try {
    const res = await taskBoardTreeApi()
    treeData.value = Array.isArray(res) ? res : []
  } catch (e) {
    treeData.value = []
  }
}

function parseNode(key) {
  const value = String(key || 'all')
  if (value.startsWith('type:')) return { view: 'all', typeId: Number(value.slice(5)) }
  return { view: value, typeId: null }
}

async function loadBoard() {
  loading.value = true
  try {
    const node = parseNode(selectedKey.value)
    const res = await taskBoardListApi({ view: node.view, typeId: node.typeId ?? undefined })
    columns.value = Array.isArray(res?.columns) ? res.columns : []
    summary.total = Number(res?.total ?? 0)
    summary.doing = Number(res?.doing ?? 0)
    summary.done = Number(res?.done ?? 0)
    summary.overdue = Number(res?.overdue ?? 0)
    await nextTick()
    initSortable()
  } catch (e) {
    columns.value = []
    ElMessage.error(e?.message || '看板加载失败')
  } finally {
    loading.value = false
  }
}

async function reload() {
  await Promise.all([loadTree(), loadBoard()])
}

function onNodeClick(data) {
  if (data.children && data.children.length) return
  selectedKey.value = data.key
  selectedLabel.value = data.label
  loadBoard()
}

function filteredCards(col) {
  const kw = keyword.value.trim()
  const cards = Array.isArray(col?.cards) ? col.cards : []
  if (!kw) return cards
  return cards.filter(c =>
    String(c.taskTitle || '').includes(kw) ||
    String(c.publisherName || '').includes(kw) ||
    String(c.receiverText || '').includes(kw) ||
    String(c.typeName || '').includes(kw)
  )
}

function progressOf(card) {
  const value = Number(card?.progress)
  return Number.isFinite(value) ? Math.max(0, Math.min(100, value)) : 0
}

function typeStyle(card) {
  const color = card?.typeColor || 'var(--oa-primary)'
  return { color, background: `color-mix(in srgb, ${color} 14%, transparent)` }
}

function initSortable() {
  destroySortable()
  for (const col of columns.value) {
    const el = colRefs.get(col.id)
    if (!el) continue
    sortables.push(Sortable.create(el, {
      group: 'task-kanban',
      animation: 150,
      ghostClass: 'card-ghost',
      draggable: '.kanban-card',
      onEnd: onCardDrop
    }))
  }
}

function destroySortable() {
  sortables.forEach(s => { try { s.destroy() } catch (e) { /* 忽略已销毁实例 */ } })
  sortables = []
}

async function onCardDrop(evt) {
  // 拖拽结束后浏览器仍可能补一次 click，避免误开详情
  suppressClick = true
  setTimeout(() => { suppressClick = false }, 200)
  const taskId = Number(evt.item?.dataset?.id)
  const toStatus = Number(evt.to?.dataset?.status)
  const fromStatus = Number(evt.from?.dataset?.status)
  if (!taskId || !toStatus || toStatus === fromStatus) return
  try {
    await taskUpdateStatusApi(taskId, toStatus, currentUserId.value)
    ElMessage.success('任务状态已更新')
  } catch (e) {
    ElMessage.error(e?.message || '状态更新失败')
  } finally {
    // 状态、完成时间、列计数都由后端重算，前端重新拉取
    await reload()
  }
}

async function openDetail(card) {
  if (suppressClick) return
  detailCard.value = card
  detailStatus.value = card.statusId
  detailLogs.value = []
  detailVisible.value = true
  try {
    const res = await taskDetailApi(card.taskId)
    detailLogs.value = Array.isArray(res?.comments) ? res.comments : []
  } catch (e) {
    detailLogs.value = []
  }
}

async function saveDetailStatus() {
  if (!detailCard.value || detailStatus.value == null) return
  savingStatus.value = true
  try {
    await taskUpdateStatusApi(detailCard.value.taskId, detailStatus.value, currentUserId.value)
    ElMessage.success('任务状态已更新')
    detailVisible.value = false
    await reload()
  } catch (e) {
    ElMessage.error(e?.message || '状态更新失败')
  } finally {
    savingStatus.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadTree(), loadBoard()])
  treeRef.value?.setCurrentKey('all')
})

onBeforeUnmount(destroySortable)
</script>

<style scoped lang="scss">
.task-board-page {
  .board-shell {
    display: flex;
    gap: 14px;
    align-items: stretch;
    min-height: calc(100vh - 172px);
  }

  /* ---------- 左侧任务树：去卡片化，与全站一致用分隔线分界 ---------- */
  .board-side {
    flex: 0 0 236px;
    display: flex;
    flex-direction: column;
    gap: 10px;
    padding: 4px 14px 4px 2px;
    background: transparent;
    border-right: 1px solid var(--oa-border);
    border-radius: 0;

    .side-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 0 4px;

      .side-title {
        font-size: 15px;
        font-weight: 600;
        color: var(--oa-text);
      }

      .side-total {
        font-size: 12px;
        color: var(--oa-muted);
      }
    }

    .side-search {
      :deep(.el-input__wrapper) {
        background: var(--oa-surface-muted);
        box-shadow: none;
        border: 1px solid var(--oa-border);
        border-radius: 6px;
      }
    }

    .side-tree {
      flex: 1;
      background: transparent;
      overflow-y: auto;

      :deep(.el-tree-node__content) {
        height: 34px;
        border-radius: 6px;
        margin-bottom: 1px;
        background: transparent;
      }

      :deep(.el-tree-node__content:hover) {
        background: var(--oa-hover);
      }

      :deep(.el-tree-node.is-current > .el-tree-node__content) {
        background: var(--oa-primary-soft);
      }

      :deep(.el-tree-node__expand-icon) {
        color: var(--oa-muted);
      }

      .tree-node {
        flex: 1;
        display: flex;
        align-items: center;
        gap: 8px;
        min-width: 0;
        padding-right: 6px;

        .tree-icon {
          color: var(--oa-muted);
          font-size: 14px;
        }

        .tree-label {
          flex: 1;
          min-width: 0;
          overflow: hidden;
          text-overflow: ellipsis;
          white-space: nowrap;
          font-size: 13px;
          color: var(--oa-text);
        }

        .tree-count {
          font-size: 12px;
          color: var(--oa-muted);
          font-variant-numeric: tabular-nums;

          &.danger { color: var(--oa-danger); }
        }

        &.is-view .tree-label { color: var(--oa-text); }
      }
    }

    .side-foot {
      padding: 8px 4px 0;
      border-top: 1px solid var(--oa-border);
      font-size: 12px;
      color: var(--oa-muted);
    }
  }

  /* ---------- 右侧看板：去卡片化，内容直接落在页面底色上 ---------- */
  .board-main {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 14px;
    padding: 2px 0 0 16px;
    background: transparent;
    border: 0;
    border-radius: 0;

    .board-head {
      display: flex;
      align-items: flex-start;
      justify-content: space-between;
      gap: 16px;
      flex-wrap: wrap;

      .head-left {
        h3 {
          margin: 0 0 6px;
          font-size: 16px;
          font-weight: 600;
          color: var(--oa-text);
        }

        .head-sub {
          margin: 0;
          font-size: 12px;
          color: var(--oa-muted);

          .sep { margin: 0 4px; }
        }
      }

      .head-right {
        display: flex;
        align-items: center;
        gap: 10px;

        .head-search { width: 240px; }
      }
    }

    .kanban {
      flex: 1;
      display: flex;
      gap: 0;
      align-items: stretch;
      overflow-x: auto;
      padding-bottom: 4px;

      /* 列不再给底色外壳，列与列之间用一条竖向分隔线切开 */
      .kanban-col {
        flex: 1 0 236px;
        min-width: 236px;
        display: flex;
        flex-direction: column;
        padding: 0 14px;
        background: transparent;
        border: 0;
        border-radius: 0;

        + .kanban-col { border-left: 1px solid var(--oa-border); }
        &:first-child { padding-left: 0; }
        &:last-child { padding-right: 0; }

        .col-head {
          display: flex;
          align-items: center;
          gap: 8px;
          padding: 8px 2px 10px;
          border-bottom: 1px solid var(--oa-border);

          .col-dot {
            width: 8px;
            height: 8px;
            border-radius: 2px;
          }

          .col-name {
            flex: 1;
            font-size: 13px;
            font-weight: 600;
            color: var(--oa-text);
          }

          .col-count {
            font-size: 12px;
            color: var(--oa-muted);
            font-variant-numeric: tabular-nums;
          }
        }

        .col-body {
          flex: 1;
          display: flex;
          flex-direction: column;
          gap: 4px;
          padding: 10px 0 10px;
          overflow-y: auto;
          max-height: calc(100vh - 330px);
          min-height: 120px;
        }

        .col-empty {
          padding: 22px 0;
          text-align: center;
          font-size: 12px;
          color: var(--oa-muted);
        }
      }
    }
  }

  /* ---------- 卡片：与全站去卡片口径一致（透明 + 底部 1px 分隔线），
     hover 反馈放在 .card-inner 上，避免被 no-shell 的 !important 规则压掉 ---------- */
  .kanban-card {
    background: transparent;
    border: 0;
    border-bottom: 1px solid var(--oa-border);
    border-radius: 0;
    box-shadow: none;
    cursor: pointer;

    &:last-child { border-bottom-color: transparent; }

    &:hover .card-inner,
    &:focus-visible .card-inner { background: var(--oa-hover); }

    .card-inner {
      padding: 10px 8px;
      border-radius: 6px;
      transition: background-color .15s;
    }

    .card-head {
      display: flex;
      align-items: center;
      gap: 6px;
      margin-bottom: 6px;
    }

    .card-type {
      display: inline-block;
      padding: 2px 6px;
      border-radius: 4px;
      font-size: 11px;
      font-weight: 500;
      line-height: 1.4;
    }

    .card-priority {
      font-size: 11px;
      color: var(--oa-warning);
    }

    .card-title {
      font-size: 13px;
      font-weight: 500;
      line-height: 1.5;
      color: var(--oa-text);
      display: -webkit-box;
      -webkit-line-clamp: 2;
      -webkit-box-orient: vertical;
      overflow: hidden;
      margin-bottom: 8px;
    }

    .card-meta {
      display: flex;
      flex-direction: column;
      gap: 4px;
      margin-bottom: 8px;

      .meta {
        display: flex;
        align-items: center;
        gap: 4px;
        font-size: 12px;
        color: var(--oa-muted);
        min-width: 0;

        &.danger { color: var(--oa-danger); }
        &.ellipsis {
          overflow: hidden;
          text-overflow: ellipsis;
          white-space: nowrap;
        }
      }
    }

    .card-bar {
      display: flex;
      align-items: center;
      gap: 8px;

      .bar-num {
        font-size: 11px;
        color: var(--oa-muted);
        font-variant-numeric: tabular-nums;
      }
    }
  }

  .card-ghost {
    opacity: 1;

    .card-inner {
      background: color-mix(in srgb, var(--oa-primary) 10%, transparent);
      outline: 1px dashed var(--oa-primary);
      outline-offset: -1px;
    }
  }

  .bar-track {
    flex: 1;
    height: 4px;
    border-radius: 2px;
    background: var(--oa-border);
    overflow: hidden;

    .bar-inner {
      height: 100%;
      border-radius: 2px;
      background: var(--oa-primary);
      transition: width .3s;
    }
  }

  /* ---------- 详情抽屉 ---------- */
  .board-detail {
    .d-title {
      font-size: 17px;
      font-weight: 600;
      line-height: 1.5;
      color: var(--oa-text);
      margin-bottom: 10px;
    }

    .d-tags {
      display: flex;
      align-items: center;
      gap: 8px;
      margin-bottom: 12px;
    }

    .d-overdue {
      font-size: 11px;
      color: var(--oa-danger);
      padding: 2px 6px;
      border-radius: 4px;
      background: color-mix(in srgb, var(--oa-danger) 12%, transparent);
    }

    .d-progress {
      display: flex;
      align-items: center;
      gap: 8px;
      margin-bottom: 14px;

      .bar-num {
        font-size: 12px;
        color: var(--oa-muted);
      }
    }

    .d-desc {
      margin-bottom: 16px;

      :deep(.el-descriptions__label) {
        background: var(--oa-surface-muted);
        color: var(--oa-muted);
      }

      :deep(.el-descriptions__content) {
        background: var(--oa-surface);
        color: var(--oa-text);
      }
    }

    .d-block {
      margin-bottom: 18px;

      .d-block-title {
        font-size: 13px;
        font-weight: 600;
        color: var(--oa-text);
        padding-left: 8px;
        border-left: 3px solid var(--oa-primary);
        margin-bottom: 10px;
      }

      .d-text {
        font-size: 13px;
        line-height: 1.7;
        color: var(--oa-text);
        white-space: pre-wrap;
        word-break: break-word;
        padding: 12px;
        background: var(--oa-surface-muted);
        border: 1px solid var(--oa-border);
        border-radius: 6px;
      }

      .d-status {
        display: flex;
        align-items: center;
        gap: 10px;
      }

      .d-empty {
        font-size: 12px;
        color: var(--oa-muted);
        padding: 8px 0;
      }

      .d-logs {
        padding-left: 2px;

        .log-title {
          font-size: 13px;
          font-weight: 500;
          color: var(--oa-text);
        }

        .log-content {
          margin-top: 4px;
          font-size: 12px;
          line-height: 1.6;
          color: var(--oa-muted);
          white-space: pre-wrap;
          word-break: break-word;
        }
      }
    }
  }

  @media (max-width: 1200px) {
    .board-side { flex: 0 0 200px; }
    .board-main .head-right .head-search { width: 180px; }
  }

  @media (max-width: 900px) {
    .board-shell { flex-direction: column; }
    .board-side { flex: none; }
  }
}
</style>
