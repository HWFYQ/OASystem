<template>
  <div class="mw-page">
    <div class="mw-head">
      <span class="mw-title">我的待办</span>
      <span class="mw-tip">汇总 SDLC 里等你动手的事，点条目直接进入对应页面处理</span>
      <div class="mw-acts">
        <span class="mw-total">共 {{ total }} 项</span>
        <el-button size="small" :loading="loading" @click="load">刷新</el-button>
      </div>
    </div>

    <div v-if="!groups.length && loading" class="mw-loading">加载中……</div>
    <div v-else class="mw-groups">
      <div v-for="g in groups" :key="g.key" class="mw-card" :class="{ 'is-empty': !g.count }">
        <div class="mw-card-head">
          <span class="mw-card-title">{{ g.title }}</span>
          <span class="mw-card-count" :class="{ 'is-zero': !g.count }">{{ g.count }}</span>
        </div>
        <template v-if="g.count">
          <div v-for="r in g.rows" :key="r.id" class="mw-row" @click="go(r)">
            <span class="mw-tag" :class="'mw-tag-' + r.statusKey">{{ r.statusText }}</span>
            <span class="mw-name" :title="r.name">{{ r.name }}</span>
            <span class="mw-meta">{{ r.meta }}</span>
            <span class="mw-go">处理</span>
          </div>
        </template>
        <div v-else class="mw-row-empty">{{ g.empty }}</div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { rdmMyWorkApi } from '@/api/rdm'

const router = useRouter()
const loading = ref(false)
const total = ref(0)
const groups = ref([])

async function load () {
  loading.value = true
  try {
    const res = await rdmMyWorkApi()
    const d = res && res.groups ? res : (res?.data || {})
    total.value = d.total || 0
    groups.value = d.groups || []
  } finally {
    loading.value = false
  }
}

function go (row) {
  if (row.link) router.push(row.link)
}

onMounted(load)
</script>

<style scoped>
.mw-head { display: flex; align-items: center; gap: 10px; margin-bottom: 12px; }
.mw-title { font-size: 15px; font-weight: 600; color: #303133; }
.mw-tip { color: #909399; font-size: 12px; }
.mw-acts { margin-left: auto; display: flex; align-items: center; gap: 10px; }
.mw-total { color: #606266; font-size: 12px; }
.mw-loading { color: #909399; font-size: 12px; padding: 20px 0; }
.mw-groups { display: grid; grid-template-columns: repeat(auto-fill, minmax(400px, 1fr)); gap: 12px; }
.mw-card { border: 1px solid #ebeef5; border-radius: 6px; padding: 10px 12px; }
.mw-card.is-empty { background: #fcfcfd; }
.mw-card-head { display: flex; align-items: center; margin-bottom: 4px; }
.mw-card-title { font-size: 13px; font-weight: 600; color: #303133; }
.mw-card-count {
  margin-left: auto; min-width: 22px; text-align: center;
  font-size: 12px; color: #fff; background: #409eff; border-radius: 4px; padding: 1px 6px;
}
.mw-card-count.is-zero { background: #c0c4cc; }
.mw-row { display: flex; align-items: center; gap: 8px; padding: 5px 0; border-top: 1px dashed #f2f6fc; cursor: pointer; }
.mw-row:hover { background: #f5f9ff; }
.mw-name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 12px; color: #303133; }
.mw-meta { color: #909399; font-size: 11px; white-space: nowrap; }
.mw-go { color: #409eff; font-size: 11px; }
.mw-row-empty { color: #a8abb2; font-size: 12px; padding: 4px 0 2px; }
.mw-tag { display: inline-block; padding: 1px 6px; font-size: 11px; border: 1px solid; border-radius: 4px; }
.mw-tag-pass { color: #67c23a; background: #f0f9eb; border-color: #b3e19d; }
.mw-tag-warn { color: #e6a23c; background: #fdf6ec; border-color: #f5dab1; }
.mw-tag-block { color: #f56c6c; background: #fef0f0; border-color: #fbc4c4; }
.mw-tag-todo { color: #909399; background: #f4f4f5; border-color: #e9e9eb; }
</style>
