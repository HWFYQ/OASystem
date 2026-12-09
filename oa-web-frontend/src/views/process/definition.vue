<!--
  演示功能3：审批链配置（系统管理员）
  左侧流程定义列表（启用/停用），右侧节点配置：审批人策略 = 申请人部门经理 / 按角色 / 指定人，
  下方「节点走向与条件分支」配置条件表达式（如请假天数 > 3 须经公司领导审批），
  修改后点「发布新版本」生效，在途流程仍按原版本执行。
  接口前缀：/api/process/definition（oa-cloud-process）
  数据表：aoa_process_definition、aoa_process_node、aoa_process_node_link
-->
<template>
  <div class="page-container">
    <div class="def-layout">
      <!-- 左侧：流程定义列表 -->
      <div class="card-box def-side">
        <div class="flex-between mb-16">
          <h3 style="margin:0;">流程定义</h3>
          <el-button v-if="canManage" size="small" type="primary" :icon="Plus" @click="openDefCreate">新增</el-button>
        </div>
        <el-input v-model="defKeyword" placeholder="搜索名称 / 类型" clearable size="small" class="mb-16" />
        <el-skeleton v-if="defLoading" :rows="6" animated />
        <div v-else class="def-list">
          <div
            v-for="d in filteredDefs" :key="d.defId"
            class="def-item" :class="{ active: currentDefId === d.defId }"
            @click="selectDef(d)"
          >
            <div class="def-item-head">
              <span class="def-item-name">{{ d.defName }}</span>
              <el-tag :type="d.status === 1 ? 'success' : 'info'" size="small" effect="light">
                {{ d.status === 1 ? '启用' : '停用' }}
              </el-tag>
            </div>
            <div class="def-item-type">{{ d.processType }}</div>
            <div class="def-item-summary" :title="d.nodeSummary">{{ d.nodeSummary || '暂无节点' }}</div>
          </div>
          <el-empty v-if="!filteredDefs.length" description="暂无流程定义" :image-size="60" />
        </div>
      </div>

      <!-- 右侧：审批链配置 -->
      <div class="def-main">
        <el-empty v-if="!currentDef" description="请选择左侧的流程定义" :image-size="90" />

        <template v-else>
          <!-- 定义头部 -->
          <div class="card-box mb-16">
            <div class="flex-between">
              <div>
                <h3 style="margin:0 0 4px;">
                  {{ currentDef.defName }}
                  <el-tag size="small" type="info" effect="plain" style="margin-left:8px;">{{ currentDef.processType }}</el-tag>
                  <el-tag size="small" effect="plain" style="margin-left:6px;">v{{ currentDef.version }}</el-tag>
                  <el-tag v-if="currentDef.isHistory" size="small" type="warning" effect="light" style="margin-left:6px;">
                    历史版本（只读）
                  </el-tag>
                </h3>
                <div style="font-size:12px;color:var(--oa-muted);">
                  共 {{ currentDef.nodes?.length || 0 }} 个节点
                  <span v-if="currentDef.runningCount"> · 在途 {{ currentDef.runningCount }} 条</span>
                  <span v-if="currentDef.publishedTime"> · 发布于 {{ currentDef.publishedTime }}</span>
                  <span v-if="currentDef.remark"> · {{ currentDef.remark }}</span>
                </div>
              </div>
              <div style="display:flex;align-items:center;gap:12px;">
                <span style="font-size:13px;color:var(--oa-muted);">
                  <template v-if="currentDef.isHistory">历史版本</template>
                  <template v-else>{{ currentDef.status === 1 ? '已启用' : '已停用' }}</template>
                </span>
                <el-switch
                  v-if="canManage && !currentDef.isHistory"
                  :model-value="currentDef.status === 1"
                  active-text="" inactive-text=""
                  @change="toggleStatus"
                />
                <el-button v-if="canManage" size="small" :icon="Edit" :disabled="currentDef.isHistory" @click="openDefEdit">编辑</el-button>
                <el-button v-if="canManage" size="small" :icon="DocumentCopy" @click="openVersions">版本</el-button>
                <el-button
                  v-if="canManage && !currentDef.isHistory"
                  size="small" type="primary" :icon="Upload"
                  @click="publishVersion"
                >
                  发布新版本
                </el-button>
              </div>
            </div>
          </div>

          <!-- 节点 -->
          <div class="card-box mb-16">
            <div class="flex-between mb-16">
              <div class="section-title">
                <span class="section-icon"><el-icon><Connection /></el-icon></span>审批节点
              </div>
              <el-button v-if="canManage" size="small" type="primary" :icon="Plus" @click="openNodeCreate">新增节点</el-button>
            </div>

            <el-table :data="currentDef.nodes || []" border stripe style="width:100%">
              <el-table-column label="顺序" width="60" align="center">
                <template #default="{ $index }">{{ $index + 1 }}</template>
              </el-table-column>
              <el-table-column prop="nodeCode" label="节点编码" width="110" />
              <el-table-column prop="nodeName" label="节点名称" min-width="130" />
              <el-table-column label="类型" width="90" align="center">
                <template #default="{ row }">
                  <el-tag :type="row.nodeType === 'CC' ? 'info' : 'primary'" size="small" effect="light">
                    {{ row.nodeType === 'CC' ? '抄送' : '审批' }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="审批人" min-width="180">
                <template #default="{ row }">
                  <span>{{ strategyText(row.approverStrategy) }}</span>
                  <span v-if="row.approverStrategy === 'ROLE' && row.approverRole" class="def-sub"> · {{ roleName(row.approverRole) }}</span>
                  <span v-if="row.approverStrategy === 'SPECIFIC' && row.approverUserNames?.length" class="def-sub">
                     · {{ row.approverUserNames.join('、') }}
                  </span>
                </template>
              </el-table-column>
              <el-table-column label="多人方式" width="140">
                <template #default="{ row }">
                  <el-tag v-if="row.nodeType !== 'CC'" size="small" :type="multiTagType(row.multiMode)" effect="light">
                    {{ multiModeText(row.multiMode) }}
                  </el-tag>
                  <span v-else class="def-sub">—</span>
                </template>
              </el-table-column>
              <el-table-column label="超时" width="150">
                <template #default="{ row }">
                  <span v-if="row.timeoutHours">
                    {{ row.timeoutHours }} 小时 · {{ timeoutActionText(row.timeoutAction) }}
                  </span>
                  <span v-else class="def-sub">未启用</span>
                </template>
              </el-table-column>
              <el-table-column label="允许" width="110" align="center">
                <template #default="{ row }">
                  <el-tag v-if="row.allowTransfer === 1" size="small" effect="plain">转办</el-tag>
                  <el-tag v-if="row.allowAddSign === 1" size="small" effect="plain">加签</el-tag>
                </template>
              </el-table-column>
              <el-table-column v-if="canManage" label="操作" width="180" align="center" fixed="right">
                <template #default="{ row, $index }">
                  <el-button link type="primary" size="small" :disabled="$index === 0" @click="moveNode($index, -1)">
                    <el-icon><ArrowUp /></el-icon>
                  </el-button>
                  <el-button link type="primary" size="small" :disabled="$index === (currentDef.nodes.length - 1)" @click="moveNode($index, 1)">
                    <el-icon><ArrowDown /></el-icon>
                  </el-button>
                  <el-button link type="warning" size="small" @click="openNodeEdit(row)">编辑</el-button>
                  <el-button link type="danger" size="small" @click="removeNode(row)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
          </div>

          <!-- 连线 -->
          <div class="card-box">
            <div class="flex-between mb-16">
              <div class="section-title">
                <span class="section-icon"><el-icon><Share /></el-icon></span>节点走向与条件分支
              </div>
              <el-button v-if="canManage" size="small" type="primary" :icon="Plus" @click="openLinkCreate">新增连线</el-button>
            </div>

            <el-table :data="currentDef.links || []" border stripe style="width:100%">
              <el-table-column label="起点" min-width="140">
                <template #default="{ row }">{{ row.sourceNodeName }}</template>
              </el-table-column>
              <el-table-column width="40" align="center">
                <template #default><el-icon><Right /></el-icon></template>
              </el-table-column>
              <el-table-column label="终点" min-width="140">
                <template #default="{ row }">{{ row.targetNodeName }}</template>
              </el-table-column>
              <el-table-column label="条件表达式" min-width="200">
                <template #default="{ row }">
                  <code v-if="row.conditionExpr" class="def-expr">{{ row.conditionExpr }}</code>
                  <span v-else class="def-sub">默认分支（无条件）</span>
                </template>
              </el-table-column>
              <el-table-column label="默认" width="80" align="center">
                <template #default="{ row }">
                  <el-tag v-if="row.isDefault === 1" size="small" type="success" effect="light">是</el-tag>
                  <span v-else class="def-sub">否</span>
                </template>
              </el-table-column>
              <el-table-column v-if="canManage" label="操作" width="140" align="center" fixed="right">
                <template #default="{ row }">
                  <el-button link type="warning" size="small" @click="openLinkEdit(row)">编辑</el-button>
                  <el-button link type="danger" size="small" @click="removeLink(row)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
            <div style="font-size:12px;color:var(--oa-muted);margin-top:10px;">
              提示：同一节点可配置多条连线，带条件表达式的分支优先命中；默认分支作为兜底（默认分支不能带条件）。
              条件表达式支持 <code class="def-expr">&amp;&amp;</code>、<code class="def-expr">||</code>、括号与 <code class="def-expr">!</code> 取反，例如
              <code class="def-expr">total_money &gt; 5000 &amp;&amp; days &gt;= 3</code>、
              <code class="def-expr">(dept_id == 3 || dept_id == 5) &amp;&amp; hours &gt; 8</code>；
              可用字段：total_money / days / hours / dept_id / user_id / process_type / status_key，以及表单里的同名字段（字符串用引号，如 <code class="def-expr">process_type == 'holiday'</code>）。
            </div>
          </div>
        </template>
      </div>
    </div>

    <!-- 定义新增 / 编辑 -->
    <el-dialog v-model="defDialogVisible" :title="defForm.defId ? '编辑流程定义' : '新增流程定义'" width="480px">
      <el-form :model="defForm" :rules="defRules" ref="defFormRef" label-width="90px">
        <el-form-item label="流程类型" prop="processType">
          <el-input
            v-model="defForm.processType" placeholder="如 holiday / bursement"
            :disabled="!!defForm.defId"
          />
          <div v-if="!defForm.defId" style="font-size:12px;color:var(--oa-muted);margin-top:4px;">
            业务类型编码，创建后不可修改
          </div>
        </el-form-item>
        <el-form-item label="流程名称" prop="defName">
          <el-input v-model="defForm.defName" placeholder="如 请假申请" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="defForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="defDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitDef">保存</el-button>
      </template>
    </el-dialog>

    <!-- 节点新增 / 编辑 -->
    <el-dialog v-model="nodeDialogVisible" :title="nodeForm.nodeId ? '编辑节点' : '新增节点'" width="640px">
      <el-form :model="nodeForm" :rules="nodeRules" ref="nodeFormRef" label-width="110px">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="节点编码" prop="nodeCode">
              <el-input v-model="nodeForm.nodeCode" placeholder="如 MANAGER / HR" :disabled="!!nodeForm.nodeId" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="节点名称" prop="nodeName">
              <el-input v-model="nodeForm.nodeName" placeholder="如 部门经理审批" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="节点类型" prop="nodeType">
              <el-select v-model="nodeForm.nodeType" style="width:100%;">
                <el-option label="审批" value="APPROVE" />
                <el-option label="抄送" value="CC" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <!-- 【演示功能3】审批人策略：DEPT_MANAGER 取申请人部门经理（节点一）、
                 ROLE 按角色定位人事（节点二）、SPECIFIC 指定公司领导（节点三）、COMPANY_LEADER 公司领导。
                 策略由后端 aoa_process_node 保存并在流程引擎中解析，前端只提供选项。 -->
            <el-form-item label="审批人策略" prop="approverStrategy">
              <el-select v-model="nodeForm.approverStrategy" style="width:100%;">
                <el-option label="申请人部门经理" value="DEPT_MANAGER" />
                <el-option label="按角色" value="ROLE" />
                <el-option label="指定人" value="SPECIFIC" />
                <el-option label="公司领导" value="COMPANY_LEADER" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item v-if="nodeForm.approverStrategy === 'ROLE'" label="角色" prop="approverRole">
          <el-select v-model="nodeForm.approverRole" filterable placeholder="请选择角色" style="width:100%;">
            <el-option v-for="r in roleOptions" :key="r.roleCode" :label="r.roleName" :value="r.roleCode" />
          </el-select>
        </el-form-item>

        <el-form-item v-if="nodeForm.approverStrategy === 'SPECIFIC'" label="指定审批人" prop="approverUserIds">
          <el-select v-model="nodeForm.approverUserIds" multiple filterable placeholder="可多选" style="width:100%;">
            <el-option v-for="u in userOptions" :key="u.value" :label="u.label" :value="u.value" />
          </el-select>
        </el-form-item>

        <el-form-item v-if="nodeForm.nodeType !== 'CC'" label="多人方式">
          <el-radio-group v-model="nodeForm.multiMode">
            <el-radio value="SINGLE" border>单人</el-radio>
            <el-radio value="ALL" border>会签</el-radio>
            <el-radio value="ANY" border>或签</el-radio>
            <el-radio value="SEQUENTIAL" border>依次</el-radio>
          </el-radio-group>
          <div style="font-size:12px;color:var(--oa-muted);margin-top:4px;">
            会签：全部通过才进入下一节点；或签：任一人通过即通过；依次：按顺序逐个审批
          </div>
        </el-form-item>

        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="超时小时数">
              <el-input-number v-model="nodeForm.timeoutHours" :min="1" :max="720" controls-position="right" style="width:100%;" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="超时动作">
              <el-select v-model="nodeForm.timeoutAction" clearable placeholder="不启用" style="width:100%;">
                <el-option label="自动通过" value="PASS" />
                <el-option label="自动驳回" value="REJECT" />
                <el-option label="转上级" value="TRANSFER_UP" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>

        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="允许转办">
              <el-switch v-model="nodeForm.allowTransfer" :active-value="1" :inactive-value="0" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="允许加签">
              <el-switch v-model="nodeForm.allowAddSign" :active-value="1" :inactive-value="0" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="表单权限">
          <div style="width:100%;">
            <div
              v-for="(row, idx) in nodeForm.permissionRows"
              :key="idx"
              style="display:flex;align-items:center;gap:8px;margin-bottom:8px;"
            >
              <el-select
                v-model="row.field" filterable allow-create default-first-option
                placeholder="字段名（如 totalMoney / reason）"
                style="flex:1;"
              >
                <el-option v-for="f in formFieldOptions" :key="f" :label="f" :value="f" />
              </el-select>
              <el-select v-model="row.mode" style="width:120px;">
                <el-option label="只读" value="read" />
                <el-option label="可编辑" value="edit" />
                <el-option label="隐藏" value="hide" />
              </el-select>
              <el-button link type="danger" :icon="Delete" @click="removePermissionRow(idx)" />
            </div>
            <el-button size="small" :icon="Plus" @click="addPermissionRow">添加字段权限</el-button>
          </div>
          <div style="font-size:12px;color:var(--oa-muted);margin-top:4px;">
            控制该节点审批人能看到/修改哪些表单字段：只读 / 可编辑 / 隐藏。
            未配置的字段默认只读。
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="nodeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitNode">保存</el-button>
      </template>
    </el-dialog>

    <!-- 连线新增 / 编辑 -->
    <el-dialog v-model="linkDialogVisible" :title="linkForm.linkId ? '编辑连线' : '新增连线'" width="520px">
      <el-form :model="linkForm" :rules="linkRules" ref="linkFormRef" label-width="90px">
        <el-form-item label="起点节点" prop="sourceNodeCode">
          <el-select v-model="linkForm.sourceNodeCode" placeholder="请选择" style="width:100%;">
            <el-option v-for="n in currentDef?.nodes || []" :key="n.nodeCode" :label="n.nodeName" :value="n.nodeCode" />
          </el-select>
        </el-form-item>
        <el-form-item label="终点节点" prop="targetNodeCode">
          <el-select v-model="linkForm.targetNodeCode" placeholder="请选择" style="width:100%;">
            <el-option v-for="n in currentDef?.nodes || []" :key="n.nodeCode" :label="n.nodeName" :value="n.nodeCode" />
          </el-select>
        </el-form-item>
        <el-form-item label="默认分支">
          <el-switch v-model="linkForm.isDefault" :active-value="1" :inactive-value="0" />
          <div style="font-size:12px;color:var(--oa-muted);margin-top:4px;">
            默认分支无条件，作为兜底走向；开启后不填条件表达式
          </div>
        </el-form-item>
        <el-form-item v-if="linkForm.isDefault !== 1" label="条件表达式">
          <el-input
            v-model="linkForm.conditionExpr"
            placeholder="如 total_money > 5000 && days >= 3"
          />
          <div style="font-size:12px;color:var(--oa-muted);margin-top:4px;">
            支持 &amp;&amp; / || / 括号 / ! 取反；字符串值加引号，如 process_type == 'holiday'
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="linkDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitLink">保存</el-button>
      </template>
    </el-dialog>

    <!-- 版本历史 -->
    <el-dialog v-model="versionVisible" title="版本历史" width="640px">
      <el-alert
        type="info" :closable="false" show-icon class="mb-16"
        title="发布新版本会复制当前节点与连线生成新版本，原版本转为历史版本；在途流程仍按原版本执行，不受影响。"
      />
      <el-table :data="versionList" border stripe style="width:100%">
        <el-table-column prop="version" label="版本" width="80" align="center">
          <template #default="{ row }">v{{ row.version }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.status === 1" size="small" type="success" effect="light">启用中</el-tag>
            <el-tag v-else-if="row.status === 2" size="small" type="warning" effect="light">历史版本</el-tag>
            <el-tag v-else size="small" type="info" effect="light">已停用</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="nodeCount" label="节点数" width="90" align="center" />
        <el-table-column prop="runningCount" label="在途流程" width="100" align="center" />
        <el-table-column prop="publishedTime" label="发布时间" min-width="170" />
        <el-table-column label="操作" width="90" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="switchVersion(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Edit, Connection, Share, Right, ArrowUp, ArrowDown, DocumentCopy, Upload, Delete } from '@element-plus/icons-vue'
import {
  processDefListApi, processDefDetailApi, processDefCreateApi, processDefUpdateApi, processDefStatusApi,
  processNodeCreateApi, processNodeUpdateApi, processNodeDeleteApi, processNodeSortApi,
  processLinkCreateApi, processLinkUpdateApi, processLinkDeleteApi,
  processDefRoleOptionsApi, processDefPublishApi, processDefVersionsApi
} from '@/api/process'
import { workspaceUsersApi } from '@/api/system'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()
// 只有具备 process:definition 权限的人才能新增/编辑/发布，其余人只读浏览
const canManage = computed(() => userStore.hasPermission('process:definition'))

/* 左侧定义列表：加载态、全量数据、搜索关键词、当前选中的定义ID与完整定义（含节点与连线） */
const defLoading = ref(false)
const defs = ref([])
const defKeyword = ref('')
const currentDefId = ref(null)
const currentDef = ref(null)

const filteredDefs = computed(() => {
  const kw = defKeyword.value.trim().toLowerCase()
  if (!kw) return defs.value
  return defs.value.filter(d =>
    (d.defName || '').toLowerCase().includes(kw) ||
    (d.processType || '').toLowerCase().includes(kw))
})

// 选项（角色 / 人员），后端返回，前端只做展示
// 审批人候选：角色列表（按角色审批用）与用户列表（指定人审批用），打开节点弹窗时懒加载
const roleOptions = ref([])
const userOptions = ref([])

const STRATEGY_MAP = {
  DEPT_MANAGER: '申请人部门经理',
  ROLE: '按角色',
  SPECIFIC: '指定人',
  COMPANY_LEADER: '公司领导'
}
const MULTI_MAP = { SINGLE: '单人审批', ALL: '会签', ANY: '或签', SEQUENTIAL: '依次审批' }
const TIMEOUT_MAP = { PASS: '自动通过', REJECT: '自动驳回', TRANSFER_UP: '转上级' }

/* 枚举转中文：策略/多人模式/超时动作三组映射表 + 标签颜色，未收录的值原样显示便于排查 */
function strategyText(s) { return STRATEGY_MAP[s] || s || '—' }
function multiModeText(m) { return MULTI_MAP[m] || m || '—' }
function timeoutActionText(a) { return TIMEOUT_MAP[a] || a || '—' }
function multiTagType(m) {
  return { SINGLE: 'info', ALL: 'warning', ANY: 'success', SEQUENTIAL: 'primary' }[m] || 'info'
}
function roleName(code) {
  const r = roleOptions.value.find(x => x.roleCode === code)
  return r ? r.roleName : code
}

// 拉全部流程定义：成功后若还没选中任何定义，默认选第一条，避免右侧一直空白
async function loadDefs() {
  defLoading.value = true
  try {
    defs.value = await processDefListApi() || []
    if (!currentDefId.value && defs.value.length) selectDef(defs.value[0])
    else if (currentDefId.value) await reloadCurrent()
  } finally {
    defLoading.value = false
  }
}

// 点左侧定义：记住ID并拉完整详情（节点 + 连线 + 版本号），右侧据此渲染
async function selectDef(d) {
  currentDefId.value = d.defId
  await reloadCurrent()
}

// 重载当前定义：节点/连线增删改后统一调它，保证右侧看到的是服务端最新结构
async function reloadCurrent() {
  if (!currentDefId.value) return
  currentDef.value = await processDefDetailApi(currentDefId.value)
}

async function loadOptions() {
  try { roleOptions.value = await processDefRoleOptionsApi() || [] } catch { roleOptions.value = [] }
  if (userOptions.value.length) return
  try {
    const res = await workspaceUsersApi()
    const raw = res?.members || res?.records || res || []
    const rows = Array.isArray(raw) ? raw : (Array.isArray(res?.data?.members) ? res.data.members : [])
    userOptions.value = rows.map(u => ({
      label: `${u.userRealname || u.userName}（${u.userName}）`,
      value: u.userId
    }))
  } catch { userOptions.value = [] }
}

/* ===== 定义 ===== */
/* 新建/编辑定义弹窗：开关、表单实例、表单值（defId 为空即新建） */
const defDialogVisible = ref(false)
const defFormRef = ref()
const defForm = reactive({ defId: null, processType: '', defName: '', remark: '' })
const defRules = {
  processType: [{ required: true, message: '请输入流程类型', trigger: 'blur' }],
  defName: [{ required: true, message: '请输入流程名称', trigger: 'blur' }]
}

// 新增定义：清空表单（defId 置空）再开弹窗，防止带出上一条的值
function openDefCreate() {
  Object.assign(defForm, { defId: null, processType: '', defName: '', remark: '' })
  defDialogVisible.value = true
}
// 编辑当前定义：把 currentDef 的值灌进表单（带上 defId，提交时走更新）
function openDefEdit() {
  Object.assign(defForm, {
    defId: currentDef.value.defId,
    processType: currentDef.value.processType,
    defName: currentDef.value.defName,
    remark: currentDef.value.remark || ''
  })
  defDialogVisible.value = true
}

const submitting = ref(false)
// 保存定义：校验通过后提交，成功则关弹窗、刷新列表并重新选中当前定义
async function submitDef() {
  await defFormRef.value.validate()
  submitting.value = true
  try {
    if (defForm.defId) {
      await processDefUpdateApi(defForm.defId, { defName: defForm.defName, remark: defForm.remark })
    } else {
      await processDefCreateApi({
        processType: defForm.processType.trim(),
        defName: defForm.defName.trim(),
        remark: defForm.remark
      })
    }
    ElMessage.success('保存成功')
    defDialogVisible.value = false
    await loadDefs()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    submitting.value = false
  }
}

// 启用/停用定义：停用后不能再发起新流程，但在途流程照常流转
async function toggleStatus(val) {
  const status = val ? 1 : 0
  try {
    await processDefStatusApi(currentDef.value.defId, status)
    ElMessage.success(status === 1 ? '已启用' : '已停用')
    await loadDefs()
  } catch (e) {
    ElMessage.error(e.message || '操作失败')
  }
}

/* ===== 版本 ===== */
/* 版本弹窗：开关与历史版本列表（发布后生成快照，可回切到旧版本） */
const versionVisible = ref(false)
const versionList = ref([])

// 打开版本弹窗：先清空旧列表再拉，避免短暂显示上一个定义的版本
async function openVersions() {
  versionList.value = []
  versionVisible.value = true
  try {
    versionList.value = await processDefVersionsApi(currentDef.value.processType) || []
  } catch (e) {
    ElMessage.error(e.message || '版本历史加载失败')
  }
}

/* 发布新版本：把当前节点/连线配置存成快照并升版本号；
   发布只在"下一次发起流程"时生效，已在途的流程仍按发起时的版本执行 */
async function publishVersion() {
  const def = currentDef.value
  if (!def) return
  const running = def.runningCount || 0
  const tip = running > 0
    ? `当前版本有 ${running} 条在途流程。发布后新流程走新版本，在途流程仍按 v${def.version} 执行。确认发布？`
    : `确认基于 v${def.version} 发布新版本？`
  try {
    await ElMessageBox.confirm(tip, '发布新版本', { type: 'warning' })
  } catch { return }
  try {
    const res = await processDefPublishApi(def.defId)
    ElMessage.success('新版本已发布')
    await loadDefs()
    const newDefId = res?.defId || def.defId
    await selectDef({ defId: newDefId })
  } catch (e) {
    ElMessage.error(e.message || '发布失败')
  }
}

// 切到历史版本：确认后把该版本设为当前，新发起的流程按它走
async function switchVersion(row) {
  versionVisible.value = false
  await selectDef({ defId: row.defId })
}

/* ===== 节点 ===== */
/* 节点弹窗：开关、表单实例、节点表单（审批人策略/多人模式/超时动作/字段权限都在这里配） */
const nodeDialogVisible = ref(false)
const nodeFormRef = ref()
const nodeForm = reactive({
  nodeId: null, nodeCode: '', nodeName: '', nodeType: 'APPROVE',
  approverStrategy: 'DEPT_MANAGER', approverRole: '', approverUserIds: [],
  multiMode: 'SINGLE', timeoutHours: null, timeoutAction: null,
  allowTransfer: 1, allowAddSign: 1, permissionRows: []
})

// 表单权限常用字段（与后端 ProcessFormAssembler 的主字段保持一致）
const formFieldOptions = [
  'subject', 'holidayType', 'overtimeType', 'destination', 'meetingRoom', 'meetingTheme',
  'documentTitle', 'sourceOrganization', 'receivedDate', 'issueDate', 'issuingDept',
  'startTime', 'endTime', 'reportStartDate', 'reportEndDate', 'reportPeriod',
  'supplyName', 'supplyQuantity', 'patchDate', 'patchSlot', 'totalMoney', 'reason'
]

// 字段权限行：新增一行空行 / 删除指定行（最终提交时转成 {字段: 读写模式} 的对象）
function addPermissionRow() {
  nodeForm.permissionRows.push({ field: '', mode: 'read' })
}
function removePermissionRow(idx) {
  nodeForm.permissionRows.splice(idx, 1)
}
/** 把权限行数组转成 {字段: read|edit|hide}，跳过未填字段名的行 */
/* 字段权限两种形态互转：
   buildPermissionMap 把多行 {field,mode} 压成对象（空字段名与重复字段直接跳过）；
   toPermissionRows 把后端对象拆回多行供表格编辑 */
function buildPermissionMap() {
  const map = {}
  for (const row of nodeForm.permissionRows || []) {
    const field = String(row.field || '').trim()
    if (!field) continue
    map[field] = row.mode || 'read'
  }
  return map
}
function toPermissionRows(permission) {
  if (!permission || typeof permission !== 'object') return []
  return Object.entries(permission)
    .filter(([k]) => k && k !== 'null')
    .map(([field, mode]) => ({ field: String(field), mode: String(mode || 'read') }))
}
const nodeRules = {
  nodeCode: [{ required: true, message: '请输入节点编码', trigger: 'blur' }],
  nodeName: [{ required: true, message: '请输入节点名称', trigger: 'blur' }],
  approverStrategy: [{ required: true, message: '请选择审批人策略', trigger: 'change' }],
  approverRole: [{
    validator: (r, v, cb) => {
      if (nodeForm.approverStrategy === 'ROLE' && !v) cb(new Error('请选择角色'))
      else cb()
    }, trigger: 'change'
  }],
  approverUserIds: [{
    validator: (r, v, cb) => {
      if (nodeForm.approverStrategy === 'SPECIFIC' && (!v || !v.length)) cb(new Error('请选择指定审批人'))
      else cb()
    }, trigger: 'change'
  }]
}

// 新增节点：先确保角色/用户候选已加载，再把表单复位成默认值
async function openNodeCreate() {
  await loadOptions()
  Object.assign(nodeForm, {
    nodeId: null, nodeCode: '', nodeName: '', nodeType: 'APPROVE',
    approverStrategy: 'DEPT_MANAGER', approverRole: '', approverUserIds: [],
    multiMode: 'SINGLE', timeoutHours: null, timeoutAction: null,
    allowTransfer: 1, allowAddSign: 1, permissionRows: []
  })
  nodeDialogVisible.value = true
}
// 编辑节点：把节点配置（含审批人、字段权限对象）回填进表单，字段权限要拆成行
async function openNodeEdit(row) {
  await loadOptions()
  Object.assign(nodeForm, {
    nodeId: row.nodeId,
    nodeCode: row.nodeCode,
    nodeName: row.nodeName,
    nodeType: row.nodeType || 'APPROVE',
    approverStrategy: row.approverStrategy,
    approverRole: row.approverRole || '',
    approverUserIds: row.approverUserIds ? [...row.approverUserIds] : [],
    multiMode: row.multiMode || 'SINGLE',
    timeoutHours: row.timeoutHours ?? null,
    timeoutAction: row.timeoutAction || null,
    allowTransfer: row.allowTransfer ?? 1,
    allowAddSign: row.allowAddSign ?? 1,
    permissionRows: toPermissionRows(row.formPermission)
  })
  nodeDialogVisible.value = true
}

/* 组装节点提交体：按审批人策略只带对应字段（部门经理不需要审批人、按角色带角色码、指定人带用户ID），
   同时把字段权限行转成对象、超时动作转成后端枚举值 */
function buildNodePayload() {
  const p = {
    nodeCode: nodeForm.nodeCode.trim().toUpperCase(),
    nodeName: nodeForm.nodeName.trim(),
    nodeType: nodeForm.nodeType,
    approverStrategy: nodeForm.approverStrategy,
    multiMode: nodeForm.nodeType === 'CC' ? 'SINGLE' : nodeForm.multiMode,
    timeoutHours: nodeForm.timeoutHours ?? null,
    timeoutAction: nodeForm.timeoutAction || null,
    allowTransfer: nodeForm.allowTransfer,
    allowAddSign: nodeForm.allowAddSign
  }
  if (nodeForm.approverStrategy === 'ROLE') p.approverRole = nodeForm.approverRole
  if (nodeForm.approverStrategy === 'SPECIFIC') p.approverUserIds = nodeForm.approverUserIds
  const perm = buildPermissionMap()
  if (Object.keys(perm).length) p.formPermission = perm
  return p
}

// 保存节点：校验通过后提交，成功则关弹窗并重载当前定义（节点顺序/摘要会变）
async function submitNode() {
  await nodeFormRef.value.validate()
  let payload
  try {
    payload = buildNodePayload()
  } catch (e) {
    ElMessage.error(e.message)
    return
  }
  submitting.value = true
  try {
    if (nodeForm.nodeId) {
      await processNodeUpdateApi(currentDefId.value, nodeForm.nodeId, payload)
    } else {
      await processNodeCreateApi(currentDefId.value, payload)
    }
    ElMessage.success('保存成功')
    nodeDialogVisible.value = false
    await reloadCurrent()
    await loadDefs()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    submitting.value = false
  }
}

// 删除节点：确认后调接口，若有连线指向该节点后端会一并处理或报错提示
async function removeNode(row) {
  try {
    await ElMessageBox.confirm(`确认删除节点【${row.nodeName}】？相关连线会一并清理。`, '提示', { type: 'warning' })
  } catch { return }
  try {
    await processNodeDeleteApi(currentDefId.value, row.nodeId)
    ElMessage.success('已删除')
    await reloadCurrent()
    await loadDefs()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

// 调整节点顺序：先拷一份数组再交换（不直接改 currentDef），成功后重载确认服务端顺序
async function moveNode(index, delta) {
  const nodes = [...(currentDef.value.nodes || [])]
  const target = index + delta
  if (target < 0 || target >= nodes.length) return
  const tmp = nodes[index]
  nodes[index] = nodes[target]
  nodes[target] = tmp
  try {
    await processNodeSortApi(currentDefId.value, nodes.map(n => n.nodeCode))
    await reloadCurrent()
  } catch (e) {
    ElMessage.error(e.message || '排序失败')
  }
}

/* ===== 连线 ===== */
/* 连线弹窗（节点走向）：开关、表单实例、连线表单（源/目标节点、条件表达式、是否默认分支） */
const linkDialogVisible = ref(false)
const linkFormRef = ref()
const linkForm = reactive({
  linkId: null, sourceNodeCode: '', targetNodeCode: '', conditionExpr: '', isDefault: 0
})
const linkRules = {
  sourceNodeCode: [{ required: true, message: '请选择起点节点', trigger: 'change' }],
  targetNodeCode: [{ required: true, message: '请选择终点节点', trigger: 'change' }]
}

// 新增连线：表单复位（条件留空、非默认分支），默认从第一个节点出发
function openLinkCreate() {
  Object.assign(linkForm, { linkId: null, sourceNodeCode: '', targetNodeCode: '', conditionExpr: '', isDefault: 0 })
  linkDialogVisible.value = true
}
// 编辑连线：回填源/目标节点与条件表达式
function openLinkEdit(row) {
  Object.assign(linkForm, {
    linkId: row.linkId,
    sourceNodeCode: row.sourceNodeCode,
    targetNodeCode: row.targetNodeCode,
    conditionExpr: row.conditionExpr || '',
    isDefault: row.isDefault ?? 0
  })
  linkDialogVisible.value = true
}

// 保存连线：校验通过后提交（默认分支只能有一条，冲突由后端校验并返回提示）
async function submitLink() {
  await linkFormRef.value.validate()
  submitting.value = true
  try {
    const payload = {
      sourceNodeCode: linkForm.sourceNodeCode,
      targetNodeCode: linkForm.targetNodeCode,
      isDefault: linkForm.isDefault,
      conditionExpr: linkForm.isDefault === 1 ? null : (linkForm.conditionExpr || null)
    }
    if (linkForm.linkId) {
      await processLinkUpdateApi(currentDefId.value, linkForm.linkId, payload)
    } else {
      await processLinkCreateApi(currentDefId.value, payload)
    }
    ElMessage.success('保存成功')
    linkDialogVisible.value = false
    await reloadCurrent()
  } catch (e) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    submitting.value = false
  }
}

// 删除连线：确认后调接口，成功后重载（走向会变）
async function removeLink(row) {
  try {
    await ElMessageBox.confirm('确认删除该连线？', '提示', { type: 'warning' })
  } catch { return }
  try {
    await processLinkDeleteApi(currentDefId.value, row.linkId)
    ElMessage.success('已删除')
    await reloadCurrent()
  } catch (e) {
    ElMessage.error(e.message || '删除失败')
  }
}

/* 进页面：先拉角色/用户候选（节点弹窗要用），再拉定义列表（会自动选中第一条） */
onMounted(async () => {
  await loadOptions()
  loadDefs()
})
</script>

<style scoped lang="scss">
.def-layout {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}
.def-side {
  width: 300px;
  flex: 0 0 300px;
}
.def-main {
  flex: 1;
  min-width: 0;
}
.def-list {
  max-height: calc(100vh - 260px);
  overflow-y: auto;
}
.def-item {
  padding: 10px 12px;
  border: 1px solid var(--oa-border);
  border-radius: 8px;
  margin-bottom: 8px;
  cursor: pointer;
  transition: background .15s, border-color .15s;
  &:hover { background: var(--oa-hover); }
  &.active {
    border-color: var(--oa-primary);
    background: var(--oa-primary-soft);
  }
}
.def-item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.def-item-name { font-weight: 600; }
.def-item-type {
  font-size: 12px;
  color: var(--oa-muted);
  margin-top: 2px;
}
.def-item-summary {
  font-size: 12px;
  color: var(--oa-muted);
  margin-top: 4px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 600;
}
.section-icon {
  display: inline-flex;
  color: var(--oa-primary);
}
.def-sub { color: var(--oa-muted); }
.def-expr {
  background: var(--oa-surface-muted);
  padding: 2px 6px;
  border-radius: 4px;
  font-size: 12px;
}
.mb-16 { margin-bottom: 16px; }
@media (max-width: 1100px) {
  .def-layout { flex-direction: column; }
  .def-side { width: 100%; flex: none; }
}
</style>
