<template>
  <div class="page-container note-manage">
    <div class="layout-wrap">
      <!-- 左侧分类树 -->
      <div class="side-left card-box">
        <div class="side-header">
          <h4 style="margin:0;">笔记本</h4>
          <el-button-group size="small">
            <el-button type="primary" link @click="openAddCatalog">
              <el-icon><Plus /></el-icon>
            </el-button>
          </el-button-group>
        </div>

        <el-input
          v-model="searchKw"
          placeholder="搜索笔记..."
          clearable
          size="default"
          class="mt-10 mb-10"
          :prefix-icon="Search"
        />

        <el-tree
          :data="catalogTree"
          :props="{ label: 'catalogName', children: 'children' }"
          node-key="id"
          highlight-current
          default-expand-all
          @node-click="onCatalogClick"
          class="catalog-tree"
        >
          <template #default="{ node, data }">
            <div class="tree-node">
              <span class="node-label">
                <el-icon v-if="!data.children || !data.children.length"><Notebook /></el-icon>
                <el-icon v-else><FolderOpened /></el-icon>
                <span>{{ data.catalogName }}</span>
              </span>
              <span class="node-ops" v-if="node.isLeaf || (!data.children || !data.children.length)">
                <el-tag size="small" type="info" effect="plain">{{ getNoteCount(data.id) }}</el-tag>
                <el-dropdown trigger="click" @command="(cmd) => handleCatalogOp(cmd, data)">
                  <el-icon class="more-icon"><MoreFilled /></el-icon>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="delete" divided>
                        <el-icon><Delete /></el-icon> 删除分类
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </span>
            </div>
          </template>
        </el-tree>
      </div>

      <!-- 右侧笔记列表 -->
      <div class="side-right">
        <div class="card-box mb-16 note-toolbar">
          <div class="flex-between">
            <div class="note-count">
              <el-tag type="primary" effect="plain" round>
                {{ currentCatalog?.catalogName || '全部笔记' }} · 共 {{ filteredNotes.length }} 篇
              </el-tag>
            </div>
            <div class="ops-right">
              <el-radio-group v-model="viewMode" size="default" style="margin-right:12px;">
                <el-radio-button value="waterfall">
                  <el-icon><Grid /></el-icon>
                </el-radio-button>
                <el-radio-button value="list">
                  <el-icon><List /></el-icon>
                </el-radio-button>
              </el-radio-group>
              <el-button type="primary" @click="openNoteEditor()">
                <el-icon><EditPen /></el-icon> 新建笔记
              </el-button>
            </div>
          </div>
        </div>

        <!-- 瀑布流视图 -->
        <div v-if="viewMode === 'waterfall'" class="waterfall">
          <div class="wf-col">
            <div
              class="note-card card-box"
              v-for="n in col1Notes"
              :key="n.id"
              @click="openNoteEditor(n)"
              :style="{ borderLeftColor: n.color }"
            >
              <div class="nc-title">{{ n.noteTitle }}</div>
              <div class="nc-content">{{ (n.noteContent || '').slice(0, 140) }}{{ (n.noteContent || '').length > 140 ? '...' : '' }}</div>
              <div class="nc-footer">
                <el-tag size="small" type="warning" effect="plain">{{ n.catalogName }}</el-tag>
                <span class="nc-time">{{ (n.updateTime || n.createTime || '').slice(0, 10) }}</span>
              </div>
            </div>
          </div>
          <div class="wf-col">
            <div
              class="note-card card-box"
              v-for="n in col2Notes"
              :key="n.id"
              @click="openNoteEditor(n)"
              :style="{ borderLeftColor: n.color }"
            >
              <div class="nc-title">{{ n.noteTitle }}</div>
              <div class="nc-content">{{ (n.noteContent || '').slice(0, 160) }}{{ (n.noteContent || '').length > 160 ? '...' : '' }}</div>
              <div class="nc-footer">
                <el-tag size="small" type="warning" effect="plain">{{ n.catalogName }}</el-tag>
                <span class="nc-time">{{ (n.updateTime || n.createTime || '').slice(0, 10) }}</span>
              </div>
            </div>
          </div>
          <div class="wf-col">
            <div
              class="note-card card-box"
              v-for="n in col3Notes"
              :key="n.id"
              @click="openNoteEditor(n)"
              :style="{ borderLeftColor: n.color }"
            >
              <div class="nc-title">{{ n.noteTitle }}</div>
              <div class="nc-content">{{ (n.noteContent || '').slice(0, 120) }}{{ (n.noteContent || '').length > 120 ? '...' : '' }}</div>
              <div class="nc-footer">
                <el-tag size="small" type="warning" effect="plain">{{ n.catalogName }}</el-tag>
                <span class="nc-time">{{ (n.updateTime || n.createTime || '').slice(0, 10) }}</span>
              </div>
            </div>
          </div>
        </div>

        <!-- 列表视图 -->
        <div v-else class="card-box">
          <el-table :data="filteredNotes" v-loading="loading" border stripe>
            <el-table-column prop="noteTitle" label="标题" min-width="220">
              <template #default="{ row }">
                <div class="list-title" @click="openNoteEditor(row)">
                  <el-icon :color="row.color"><Document /></el-icon>
                  <span>{{ row.noteTitle }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="noteContent" label="内容预览" min-width="280" show-overflow-tooltip>
              <template #default="{ row }">{{ (row.noteContent || '').slice(0, 80) }}</template>
            </el-table-column>
            <el-table-column prop="catalogName" label="分类" width="120" align="center">
              <template #default="{ row }">
                <el-tag size="small" type="warning" effect="plain">{{ row.catalogName }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="statusName" label="状态" width="90" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.statusId === 1 ? 'success' : 'info'">{{ row.statusName || '正常' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="authorName" label="作者" width="100" align="center" />
            <el-table-column prop="updateTime" label="更新时间" width="170" />
            <el-table-column label="操作" width="140" align="center" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click="openNoteEditor(row)">编辑</el-button>
                <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <el-empty v-if="!filteredNotes.length" class="card-box mt-16" description="暂无笔记，点击新建一篇吧" />
      </div>
    </div>

    <!-- 新建分类弹窗 -->
    <el-dialog v-model="catalogVisible" :title="editingCatalog ? '重命名分类' : '新建分类'" width="420px" destroy-on-close>
      <el-form :model="catalogForm" label-width="80px">
        <el-form-item label="上级分类">
          <el-tree-select
            v-model="catalogForm.parentId"
            :data="catalogTree"
            :props="{ label: 'catalogName', value: 'id' }"
            check-strictly
            clearable
            placeholder="无（作为一级分类）"
            style="width:100%;"
            :disabled="!!editingCatalog"
          />
        </el-form-item>
        <el-form-item label="分类名称">
          <el-input v-model="catalogForm.catalogName" placeholder="请输入分类名称" maxlength="30" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="catalogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCatalog">确定</el-button>
      </template>
    </el-dialog>

    <!-- 笔记编辑器弹窗 -->
    <el-dialog v-model="editorVisible" :title="isEditNote ? '编辑笔记' : '新建笔记'" width="820px" destroy-on-close top="6vh" class="note-manage">
      <el-form :model="noteForm" :rules="noteRules" ref="noteFormRef" label-width="80px">
        <el-row :gutter="14">
          <el-col :span="16">
            <el-form-item label="标题" prop="noteTitle">
              <el-input v-model="noteForm.noteTitle" placeholder="笔记标题" maxlength="120" show-word-limit />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="分类" prop="catalogId">
              <el-tree-select
                v-model="noteForm.catalogId"
                :data="catalogTree"
                :props="{ label: 'catalogName', value: 'id' }"
                check-strictly
                placeholder="请选择分类"
                style="width:100%;"
              />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="状态" prop="statusId">
              <el-select v-model="noteForm.statusId" style="width:100%;">
                <el-option label="正常" :value="1" />
                <el-option label="草稿" :value="2" />
                <el-option label="已归档" :value="3" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="颜色标签" prop="color">
              <el-color-picker v-model="noteForm.color" show-alpha />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="作者">
              <el-input v-model="noteForm.authorName" placeholder="作者名称" disabled />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="附件">
              <el-upload :auto-upload="false" :on-change="onFileChange" multiple>
                <el-button size="small">
                  <el-icon><Upload /></el-icon> 选择附件
                </el-button>
                <template #tip><span style="color:#909399;font-size:12px;">（可选）可上传多个附件</span></template>
              </el-upload>
              <div v-if="noteForm.attachments.length" class="attach-list mt-10">
                <div class="attach-item" v-for="(a, idx) in noteForm.attachments" :key="idx">
                  <el-icon><Paperclip /></el-icon>
                  <span class="fname">{{ a.name }}</span>
                  <span class="fsize">{{ formatSize(a.size) }}</span>
                  <el-button link type="danger" @click="noteForm.attachments.splice(idx, 1)">
                    <el-icon><Close /></el-icon>
                  </el-button>
                </div>
              </div>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="内容" prop="noteContent">
              <el-input
                v-model="noteForm.noteContent"
                type="textarea"
                :rows="14"
                placeholder="在这里记录你的想法..."
                class="note-textarea"
              />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="editorVisible = false">取消</el-button>
        <el-button type="primary" @click="submitNote">
          {{ isEditNote ? '保存修改' : '创建笔记' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Plus, Search, Notebook, FolderOpened, MoreFilled, Delete, Grid, List,
  EditPen, Document, Upload, Paperclip, Close
} from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  notePageApi, noteListApi, noteAddApi, noteUpdateApi, noteDeleteApi,
  noteCatalogListApi, catalogAddApi, catalogDeleteApi
} from '@/api/file'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)
const currentUserName = computed(() => userStore.userInfo?.realName || userStore.userInfo?.nickname || '我')

const searchKw = ref('')
const viewMode = ref('waterfall')
const loading = ref(false)
const allNotes = ref([])
const catalogTree = ref([])
const currentCatalogId = ref(null)
const currentCatalog = ref(null)

// 分类数量由后端统计（含子分类），前端直接展示
const getNoteCount = (catalogId) => {
  const node = catalogFlat.value.find(n => n.id === catalogId)
  return node?.noteCount ?? 0
}

// 分类过滤与关键字搜索都由后端完成，前端直接渲染返回结果
const filteredNotes = computed(() => allNotes.value)

const catalogFlat = computed(() => {
  const arr = []
  const walk = (nodes) => {
    nodes.forEach(n => {
      arr.push({ id: n.id, catalogName: n.catalogName, parentId: n.parentId })
      if (n.children && n.children.length) walk(n.children)
    })
  }
  walk(catalogTree.value)
  return arr
})

// 瀑布流分三列
const col1Notes = computed(() => filteredNotes.value.filter((_, i) => i % 3 === 0))
const col2Notes = computed(() => filteredNotes.value.filter((_, i) => i % 3 === 1))
const col3Notes = computed(() => filteredNotes.value.filter((_, i) => i % 3 === 2))

const loadCatalog = async () => {
  try {
    const res = await noteCatalogListApi(currentUserId.value)
    const list = Array.isArray(res) ? res : (Array.isArray(res?.records) ? res.records : [])
    // 后端返回树形结构（children + noteCount），前端直接渲染
    catalogTree.value = list
  } catch (_) {
    // 后端不可用时不造假数据，直接展示空分类
    catalogTree.value = []
  }
}

const loadNotes = async () => {
  loading.value = true
  try {
    // 分类（含子分类）与关键字都在后端过滤
    const params = {
      current: 1,
      size: 1000,
      userId: currentUserId.value,
      catalogId: currentCatalogId.value,
      keyword: searchKw.value?.trim() || undefined
    }
    const res = await notePageApi(params)
    allNotes.value = Array.isArray(res?.records) ? res.records : []
  } catch (_) {
    // 后端不可用时不造假数据，直接展示空列表
    allNotes.value = []
  } finally {
    loading.value = false
  }
}

const onCatalogClick = (data) => {
  currentCatalogId.value = data.id
  currentCatalog.value = data
  // 分类过滤在后端，切换分类需重新请求
  loadNotes()
}

// 关键字搜索也在后端，输入后重新请求（简单防抖）
let searchTimer = null
watch(searchKw, () => {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(loadNotes, 300)
})

// 分类操作
const catalogVisible = ref(false)
const editingCatalog = ref(null)
const catalogForm = reactive({ id: null, catalogName: '', parentId: null })
const openAddCatalog = () => {
  editingCatalog.value = null
  Object.assign(catalogForm, { id: null, catalogName: '', parentId: null })
  catalogVisible.value = true
}
const handleCatalogOp = (cmd, data) => {
  if (cmd === 'delete') {
    ElMessageBox.confirm(`确定删除分类【${data.catalogName}】吗？分类下的笔记不会删除。`, '提示', { type: 'warning' })
      .then(async () => {
        try { await catalogDeleteApi(data.id) } catch (e) {}
        const removeNode = (list) => {
          const i = list.findIndex(n => n.id === data.id)
          if (i > -1) { list.splice(i, 1); return true }
          return list.some(n => n.children && removeNode(n.children))
        }
        removeNode(catalogTree.value)
        ElMessage.success('分类已删除')
        if (currentCatalogId.value === data.id) { currentCatalogId.value = null; currentCatalog.value = null }
      }).catch(() => {})
  }
}
const submitCatalog = async () => {
  if (!catalogForm.catalogName.trim()) return ElMessage.warning('请输入分类名称')
  try {
    const res = await catalogAddApi(catalogForm)
    const newNode = { id: res?.id || Date.now(), catalogName: catalogForm.catalogName, parentId: catalogForm.parentId || 0, children: [] }
    if (newNode.parentId) {
      const addToParent = (list) => {
        list.forEach(n => {
          if (n.id === newNode.parentId) {
            n.children = n.children || []
            n.children.push(newNode)
          } else if (n.children) addToParent(n.children)
        })
      }
      addToParent(catalogTree.value)
    } else {
      catalogTree.value.push(newNode)
    }
    ElMessage.success('分类创建成功')
  } catch (e) {
    const newNode = { id: Date.now(), catalogName: catalogForm.catalogName, parentId: catalogForm.parentId || 0, children: [] }
    if (newNode.parentId) {
      const addToParent = (list) => {
        list.forEach(n => {
          if (n.id === newNode.parentId) {
            n.children = n.children || []
            n.children.push(newNode)
          } else if (n.children) addToParent(n.children)
        })
      }
      addToParent(catalogTree.value)
    } else {
      catalogTree.value.push(newNode)
    }
    ElMessage.success('分类创建成功')
  }
  catalogVisible.value = false
}

// 笔记编辑器
const editorVisible = ref(false)
const isEditNote = ref(false)
const noteFormRef = ref(null)
const noteForm = reactive({
  id: null, noteTitle: '', noteContent: '', catalogId: null,
  // 颜色不指定时由后端分配，作者名由后端返回
  statusId: 1, color: '', authorName: currentUserName.value,
  attachments: []
})
const noteRules = {
  noteTitle: [{ required: true, message: '请输入标题', trigger: 'blur' }],
  catalogId: [{ required: true, message: '请选择分类', trigger: 'change' }],
  noteContent: [{ required: true, message: '请输入内容', trigger: 'blur' }]
}

const openNoteEditor = (row) => {
  isEditNote.value = !!row
  if (row) {
    Object.assign(noteForm, {
      id: row.id, noteTitle: row.noteTitle, noteContent: row.noteContent,
      catalogId: row.catalogId, statusId: row.statusId || 1, color: row.color || '',
      authorName: row.authorName || currentUserName.value, attachments: []
    })
  } else {
    Object.assign(noteForm, {
      id: null, noteTitle: '', noteContent: '', catalogId: currentCatalogId.value,
      statusId: 1, color: '',
      authorName: currentUserName.value, attachments: []
    })
  }
  editorVisible.value = true
}
const onFileChange = (file) => {
  noteForm.attachments.push({ name: file.name, size: file.size, raw: file.raw })
}
const formatSize = (bytes) => {
  if (!bytes) return '0 B'
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / 1024 / 1024).toFixed(1) + ' MB'
}
const submitNote = async () => {
  await noteFormRef.value.validate()
  try {
    const payload = {
      noteId: noteForm.id,
      title: noteForm.noteTitle,
      content: noteForm.noteContent,
      catalogId: noteForm.catalogId,
      statusId: noteForm.statusId,
      noteColor: noteForm.color,
      userId: currentUserId.value,
      createrId: currentUserId.value
    }
    if (isEditNote.value) {
      await noteUpdateApi(payload)
      ElMessage.success('修改成功')
    } else {
      await noteAddApi(payload)
      ElMessage.success('创建成功')
    }
    await loadNotes()
    editorVisible.value = false
  } catch (e) {
    ElMessage.error(e?.message || (isEditNote.value ? '修改失败' : '创建失败'))
  }
}

const handleDelete = (row) => {
  ElMessageBox.confirm(`确定删除笔记【${row.noteTitle}】吗？`, '提示', { type: 'warning' })
    .then(async () => {
      try { await noteDeleteApi(row.id) } catch (e) {}
      allNotes.value = allNotes.value.filter(n => n.id !== row.id)
      ElMessage.success('删除成功')
    }).catch(() => {})
}

onMounted(() => {
  loadCatalog()
  loadNotes()
})
</script>

<style scoped lang="scss">
.note-manage {
  .layout-wrap {
    display: flex;
    gap: 16px;
    min-height: calc(100vh - 120px);
  }
  .side-left {
    width: 260px;
    flex-shrink: 0;
    .side-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding-bottom: 12px;
      border-bottom: 1px solid #ebeef5;
    }
    .catalog-tree {
      max-height: calc(100vh - 260px);
      overflow: auto;
      padding-right: 4px;
    }
    .tree-node {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex: 1;
      padding: 4px 0;
      .node-label {
        display: flex;
        align-items: center;
        gap: 6px;
        font-size: 14px;
      }
      .node-ops {
        display: flex;
        align-items: center;
        gap: 6px;
        .more-icon {
          cursor: pointer;
          color: #909399;
          padding: 2px;
          border-radius: 4px;
          &:hover { background: #ecf5ff; color: #409EFF; }
        }
      }
    }
  }
  .side-right { flex: 1; min-width: 0; }
  .note-toolbar { padding: 12px 16px; }

  /* 瀑布流 */
  .waterfall {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: 16px;
    align-items: start;
  }
  .note-card {
    margin-bottom: 0;
    padding: 16px 16px 12px;
    cursor: pointer;
    transition: all .25s;
    border-left: 4px solid #409EFF;
    border-radius: 6px 8px 8px 6px;
    &:hover {
      transform: translateY(-3px);
      box-shadow: 0 8px 22px rgba(0,21,41,.12);
    }
    .nc-title {
      font-size: 16px;
      font-weight: 600;
      color: #303133;
      line-height: 1.4;
      margin-bottom: 10px;
      overflow: hidden;
      display: -webkit-box;
      -webkit-line-clamp: 2;
      -webkit-box-orient: vertical;
    }
    .nc-content {
      color: #606266;
      font-size: 13px;
      line-height: 1.75;
      margin-bottom: 12px;
      min-height: 40px;
    }
    .nc-footer {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding-top: 10px;
      border-top: 1px dashed #ebeef5;
      .nc-time { color: #909399; font-size: 12px; }
    }
  }

  .list-title {
    display: flex;
    align-items: center;
    gap: 6px;
    cursor: pointer;
    color: #303133;
    &:hover { color: #409EFF; }
  }

  .mt-16 { margin-top: 16px; }
  .mt-10 { margin-top: 10px; }
  .mb-10 { margin-bottom: 10px; }
  .mb-16 { margin-bottom: 16px; }

  .attach-list {
    .attach-item {
      display: flex;
      align-items: center;
      gap: 8px;
      padding: 8px 10px;
      background: #f5f7fa;
      border-radius: 6px;
      margin-bottom: 6px;
      .fname {
        flex: 1;
        font-size: 13px;
        color: #303133;
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
      }
      .fsize {
        color: #909399;
        font-size: 12px;
      }
    }
  }
  .note-textarea {
    :deep(.el-textarea__inner) {
      line-height: 1.8;
      font-size: 14px;
      padding: 14px;
      font-family: "PingFang SC", -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
    }
  }
}
</style>
