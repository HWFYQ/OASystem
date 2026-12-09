<template>
  <div class="ct-tpl-page">
    <!-- 搜索栏 -->
    <div class="search-bar">
      <el-input v-model="q.keyword" placeholder="搜索模板名称" clearable style="width: 200px" @keyup.enter="load" @clear="load" />
      <el-select v-model="q.type" placeholder="合同类型" clearable style="width: 150px" @change="onTabType">
        <el-option v-for="t in CONTRACT_TYPES" :key="t.value" :label="t.label" :value="t.value" />
      </el-select>
      <el-select v-model="q.status" placeholder="状态" clearable style="width: 130px" @change="load">
        <el-option label="启用" value="ENABLED" /><el-option label="停用" value="DISABLED" />
      </el-select>
      <el-button @click="reset">重 置</el-button>
      <div class="bar-right">
        <el-button :icon="Refresh" @click="load">刷 新</el-button>
        <el-button type="primary" @click="openForm(null)">新增模板</el-button>
      </div>
    </div>

    <!-- 类型页签 -->
    <div class="type-tabs">
      <span class="type-tab" :class="{ active: !q.type }" @click="onTabType('')">全部({{ stats.total || 0 }})</span>
      <span v-for="t in typeTabs" :key="t.type" class="type-tab" :class="{ active: q.type === t.type }" @click="onTabType(t.type)">
        {{ t.label }}({{ t.count }})
      </span>
    </div>

    <!-- 卡片网格 -->
    <div class="tpl-grid">
      <div v-for="t in list" :key="t.tpl_id" class="tpl-card">
        <div class="thumb">
          <span class="thumb-tag" :type="typeTag(t.contract_type)">{{ typeLabel(t.contract_type) }}</span>
          <div class="doc-preview">
            <div class="doc-title">{{ t.content ? t.content.split('\n')[0] : t.tpl_name }}</div>
            <div class="doc-lines"><span v-for="n in 5" :key="n" :style="{ width: (88 - n * 9) + '%' }" /></div>
          </div>
        </div>
        <div class="card-body">
          <div class="tpl-name">{{ t.tpl_name }}</div>
          <div class="tpl-meta">{{ t.category || typeLabel(t.contract_type) }} · v{{ t.version }} · 引用 {{ t.ref_count }}</div>
          <div class="tpl-desc">{{ t.description || '暂无说明' }}</div>
        </div>
        <div class="card-ops">
          <el-button link type="primary" size="small" @click="draftFrom(t)">起草</el-button>
          <el-button link type="primary" size="small" @click="openForm(t)">配置</el-button>
          <el-button link type="primary" size="small" @click="preview(t)">预览</el-button>
          <el-button link type="primary" size="small" @click="openForm(t)">编辑</el-button>
          <el-button link type="danger" size="small" @click="remove(t)">删除</el-button>
        </div>
      </div>
      <el-empty v-if="!list.length" description="暂无模板" style="grid-column: 1 / -1" />
    </div>

    <!-- 新增/编辑模板 -->
    <el-dialog v-model="formVisible" :title="form.tplId ? '编辑模板' : '新增模板'" width="720px" top="6vh">
      <el-form :model="form" label-width="90px">
        <el-row :gutter="16">
          <el-col :span="12"><el-form-item label="模板名称" required><el-input v-model="form.tplName" placeholder="请输入模板名称" /></el-form-item></el-col>
          <el-col :span="12">
            <el-form-item label="合同类型" required>
              <el-select v-model="form.contractType" placeholder="请选择合同类型" style="width: 100%">
                <el-option v-for="t in CONTRACT_TYPES" :key="t.value" :label="t.label" :value="t.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12"><el-form-item label="分类"><el-input v-model="form.category" placeholder="如：软件销售" /></el-form-item></el-col>
          <el-col :span="12"><el-form-item label="版本"><el-input-number v-model="form.version" :min="1" style="width: 100%" /></el-form-item></el-col>
        </el-row>
        <el-form-item label="说明"><el-input v-model="form.description" placeholder="模板适用场景说明" /></el-form-item>
        <el-form-item label="合同正文">
          <el-input v-model="form.content" type="textarea" :rows="12" placeholder="支持 {{我方主体}}/{{对方单位}}/{{合同名称}}/{{合同金额}}/{{生效日期}}/{{截止日期}}/{{对方地址}} 占位符，起草时自动替换" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" @click="saveForm">确定</el-button>
      </template>
    </el-dialog>

    <!-- 预览 -->
    <el-dialog v-model="previewVisible" :title="`模板预览 - ${previewRow?.tpl_name || ''}`" width="720px" top="6vh">
      <div class="preview-doc">
        <h3>{{ previewRow?.tpl_name }}</h3>
        <pre>{{ previewRow?.content || '（暂无正文内容）' }}</pre>
      </div>
      <template #footer>
        <el-button @click="previewVisible = false">关 闭</el-button>
        <el-button type="primary" @click="previewVisible = false; draftFrom(previewRow)">用此模板起草</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  ctTemplatesApi, ctTemplateAddApi, ctTemplateUpdateApi, ctTemplateDeleteApi,
  CONTRACT_TYPES, typeLabel, typeTag
} from '@/api/contract'

const router = useRouter()
const q = reactive({ keyword: '', type: '', status: '' })
const list = ref([])
const stats = ref({})
const formVisible = ref(false)
const previewVisible = ref(false)
const previewRow = ref(null)
const form = reactive({ tplId: null, tplName: '', contractType: '', category: '', version: 1, description: '', content: '' })

const typeTabs = computed(() => CONTRACT_TYPES
  .map(t => ({ type: t.value, label: t.label, count: stats.value[t.value] || 0 }))
  .filter(t => t.count > 0))

async function load() {
  const res = await ctTemplatesApi({ keyword: q.keyword || undefined, type: q.type || undefined, status: q.status || undefined }).catch(() => null)
  list.value = res?.list || []
  stats.value = res?.stats || {}
}

function reset() {
  Object.assign(q, { keyword: '', type: '', status: '' })
  load()
}

function onTabType(v) {
  q.type = v
  load()
}

function openForm(row) {
  Object.assign(form, {
    tplId: row?.tpl_id || null, tplName: row?.tpl_name || '', contractType: row?.contract_type || '',
    category: row?.category || '', version: row?.version || 1, description: row?.description || '', content: row?.content || ''
  })
  formVisible.value = true
}

async function saveForm() {
  if (!form.tplName) return ElMessage.warning('请填写模板名称')
  if (!form.contractType) return ElMessage.warning('请选择合同类型')
  if (form.tplId) {
    await ctTemplateUpdateApi({ ...form })
    ElMessage.success('已保存')
  } else {
    await ctTemplateAddApi({ ...form })
    ElMessage.success('模板已创建')
  }
  formVisible.value = false
  load()
}

function preview(t) {
  previewRow.value = t
  previewVisible.value = true
}

function draftFrom(t) {
  router.push({ path: '/contract/draft', query: { tplId: t.tpl_id } })
}

async function remove(t) {
  await ElMessageBox.confirm(`确认删除模板「${t.tpl_name}」？`, '删除', { type: 'warning' })
  await ctTemplateDeleteApi(t.tpl_id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>

<style scoped>
/* 颜色一律走 --oa-* 主题变量（亮/暗/蓝三套都有定义），
   只有"纸"本身保留白底深字——缩略图和预览渲染的就是一张纸 */
.ct-tpl-page { padding: 16px 0 0; }
.search-bar { display: flex; align-items: center; gap: 10px; }
/* Element 的输入框默认白底，在深色主题下会亮成一块 */
.search-bar :deep(.el-input__wrapper),
.search-bar :deep(.el-select__wrapper) {
  background: var(--oa-surface-muted);
  box-shadow: 0 0 0 1px var(--oa-border) inset;
}
.bar-right { margin-left: auto; display: flex; gap: 10px; }
.type-tabs { display: flex; gap: 4px; margin: 14px 0 12px; border-bottom: 1px solid var(--oa-border); }
.type-tab { position: relative; padding: 8px 14px; font-size: 14px; color: var(--oa-muted); cursor: pointer; transition: color .15s; }
.type-tab:hover { color: var(--oa-text); }
.type-tab.active { color: var(--el-color-primary); font-weight: 600; }
.type-tab.active::after { content: ''; position: absolute; left: 10px; right: 10px; bottom: -1px; height: 2px; background: var(--el-color-primary); }
.tpl-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(215px, 1fr)); gap: 14px; }
.tpl-card { background: transparent; border: 0; border-radius: 0; overflow: hidden; transition: box-shadow .2s; display: flex; flex-direction: column; }
.tpl-card:hover { box-shadow: 0 4px 14px var(--oa-shadow, rgba(0, 0, 0, .08)); }
.thumb { position: relative; height: 150px; background: var(--oa-surface-muted); display: flex; align-items: center; justify-content: center; overflow: hidden; }
.thumb-tag { position: absolute; top: 8px; left: 8px; z-index: 1; font-size: 12px; padding: 1px 8px; border-radius: 3px; background: var(--el-color-primary); color: #fff; }
/* 纸样缩略图：模拟纸张，白底深字不跟主题走 */
.doc-preview { width: 150px; background: #fff; border: 1px solid rgba(0, 0, 0, .08); box-shadow: 0 2px 8px var(--oa-shadow, rgba(0, 0, 0, .12)); padding: 12px 10px; margin-top: 14px; }
.doc-title { font-size: 11px; font-weight: 600; color: #303133; text-align: center; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; margin-bottom: 8px; }
.doc-lines span { display: block; height: 4px; background: #e8ecf3; border-radius: 2px; margin: 5px auto; }
.card-body { padding: 10px 0 4px; }
.tpl-name { font-size: 14px; font-weight: 600; color: var(--oa-text); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.tpl-meta { font-size: 12px; color: var(--oa-muted); margin-top: 3px; }
.tpl-desc { font-size: 12px; color: var(--oa-muted); margin-top: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.card-ops { display: flex; justify-content: space-around; padding: 6px 8px 8px; }
/* 预览弹窗里的正文同样是一张纸 */
.preview-doc { max-height: 60vh; overflow: auto; background: #fff; border: 1px solid var(--oa-border); border-radius: 6px; padding: 18px 22px; }
.preview-doc h3 { text-align: center; color: #303133; margin: 0 0 12px; }
.preview-doc pre { white-space: pre-wrap; font-family: inherit; font-size: 13px; color: #4b5b70; line-height: 1.9; margin: 0; }
</style>
