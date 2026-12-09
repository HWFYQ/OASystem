<template>
  <div class="rdm-page">
    <div class="rdm-toolbar">
      <el-radio-group v-model="scope" size="small" @change="onScopeChange">
        <el-radio-button value="">全部</el-radio-button>
        <el-radio-button value="mine">我负责的</el-radio-button>
        <el-radio-button value="created">我提的</el-radio-button>
        <el-radio-button value="review">待我评审</el-radio-button>
        <el-radio-button value="test">待我测试</el-radio-button>
        <el-radio-button value="accept">待我验收</el-radio-button>
      </el-radio-group>
      <el-input v-model="query.keyword" placeholder="需求编号 / 标题" clearable style="width: 200px" @keyup.enter="loadList" />
      <el-select v-model="query.projectId" placeholder="所属项目" clearable filterable style="width: 200px" @change="loadList">
        <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
      </el-select>
      <el-select v-model="query.status" placeholder="状态" clearable style="width: 140px" @change="loadList">
        <el-option label="草稿" value="DRAFT" /><el-option label="评审中" value="REVIEWING" />
        <el-option label="已批准" value="APPROVED" /><el-option label="开发中" value="DEV" />
        <el-option label="测试中" value="TESTING" /><el-option label="待验收" value="ACCEPTING" />
        <el-option label="已完成" value="DONE" />
        <el-option label="已拒绝" value="REJECTED" /><el-option label="已关闭" value="CLOSED" />
      </el-select>
      <el-button type="primary" @click="loadList">搜索</el-button>
      <el-button @click="resetQuery">重置</el-button>
    </div>

    <div class="card">
      <div class="card-head">
        <div class="head-left">
          <h3 class="card-title">需求管理</h3>
          <span class="head-total">{{ total }} 条</span>
        </div>
        <div class="head-actions">
          <el-radio-group v-model="view" size="small" @change="onViewChange">
            <el-radio-button value="list">列表</el-radio-button>
            <el-radio-button value="board">看板</el-radio-button>
            <el-radio-button value="closure">闭环</el-radio-button>
          </el-radio-group>
          <el-button type="primary" :icon="Plus" @click="openCreate">新建需求</el-button>
          <el-dropdown @command="onDataCommand">
            <el-button>数据<el-icon class="el-icon--right"><ArrowDown /></el-icon></el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="baseline">需求基线</el-dropdown-item>
                <el-dropdown-item command="template">需求模板库</el-dropdown-item>
                <el-dropdown-item command="importTpl" divided>下载导入模板</el-dropdown-item>
                <el-dropdown-item command="export">导出当前筛选</el-dropdown-item>
                <el-dropdown-item>
                  <el-upload :show-file-list="false" accept=".xlsx" :before-upload="importFile">
                    <span class="up-inline">导入需求</span>
                  </el-upload>
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-dropdown :disabled="!selectedIds.length" @command="openBatch">
            <el-button :disabled="!selectedIds.length">
              批量({{ selectedIds.length }})<el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="ASSIGN">批量指派负责人</el-dropdown-item>
                <el-dropdown-item command="PRIORITY">批量改优先级</el-dropdown-item>
                <el-dropdown-item command="submitReview" divided>批量提交评审</el-dropdown-item>
                <el-dropdown-item command="startDev">批量开始开发</el-dropdown-item>
                <el-dropdown-item command="submitTest">批量提交测试</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-button circle :icon="Refresh" @click="loadList" />
        </div>
      </div>

      <el-table v-if="view === 'list'" :data="rows" border stripe v-loading="loading"
        @selection-change="onSelectionChange">
        <el-table-column type="selection" width="45" />
        <el-table-column prop="req_code" label="需求编号" width="140" />
        <el-table-column prop="title" label="需求标题" min-width="200" show-overflow-tooltip />
        <el-table-column prop="project_name" label="所属项目" width="160" show-overflow-tooltip />
        <el-table-column label="类型" width="70">
          <template #default="{ row }"><span class="muted">{{ typeLabel(row.req_type) }}</span></template>
        </el-table-column>
        <el-table-column label="优先级" width="80" align="center">
          <template #default="{ row }">
            <span class="prio" :class="'p-' + String(row.priority || 'LOW').toLowerCase()">{{ priorityMeta(row.priority).label }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="owner_name" label="负责人" width="90" />
        <el-table-column prop="iter_name" label="迭代" width="120" />
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="进展" width="150">
          <template #default="{ row }">
            <span class="muted">任务 {{ row.task_done || 0 }}/{{ row.task_count || 0 }}</span>
            <template v-if="row.case_count"> · 用例 {{ row.case_pass || 0 }}/{{ row.case_count }}</template>
          </template>
        </el-table-column>
        <el-table-column prop="plan_finish" label="计划完成" width="110" />
        <el-table-column label="遗留缺陷" width="90" align="center">
          <template #default="{ row }">
            <span v-if="!row.bug_total" class="muted">—</span>
            <span v-else :class="row.bug_open ? 'bug-open' : 'bug-closed'">
              {{ row.bug_open ? `${row.bug_open} 未闭环` : `全部闭环 ${row.bug_total}` }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="140" fixed="right">
          <template #default="{ row }">
            <el-tooltip content="打开" placement="top"><el-button link type="primary" :icon="View" @click="openDetail(row)" /></el-tooltip>
            <el-tooltip v-if="canSubmitReview(row)" content="提交评审" placement="top"><el-button link type="success" :icon="Promotion" @click="submitReview(row)" /></el-tooltip>
            <el-tooltip v-if="!isFrozen(row)" content="编辑" placement="top"><el-button link type="primary" :icon="Edit" @click="openEdit(row)" /></el-tooltip>
            <el-tooltip content="删除" placement="top"><el-button link type="danger" :icon="Delete" @click="removeRow(row)" /></el-tooltip>
          </template>
        </el-table-column>
      </el-table>

      <!-- 闭环看板：一条需求从头到尾卡在哪，摆在一起才看得出来 -->
      <div v-else-if="view === 'closure'" class="closure" v-loading="loading">
        <div class="clo-summary">
          <div class="clo-sum">
            <div v-for="s in cloSummaryItems" :key="s.label" class="cs-item">
              <span class="cs-num" :class="s.cls">{{ s.value }}</span>
              <span class="cs-label">{{ s.label }}</span>
            </div>
          </div>
          <div class="clo-chains">
            <div v-for="c in cloChains" :key="c.label" class="chain-row">
              <span class="chain-label">{{ c.label }}</span>
              <div class="chain-bar"><i class="chain-fill" :class="c.cls" :style="{ width: pct(c.done, c.total) + '%' }"></i></div>
              <span class="chain-val">{{ c.done }}/{{ c.total }}</span>
            </div>
          </div>
        </div>
        <el-empty v-if="!closureCards.length" description="当前筛选下没有需求" :image-size="70" />
        <div class="clo-grid">
          <div v-for="(row, ci) in closureCards" :key="row.requirement_id" class="clo-card"
            :class="'hc-' + String(row.health.level).toLowerCase()"
            :style="{ '--d': (ci % 12) * 40 + 'ms' }" @click="openDetail(row)">
            <div class="clo-head">
              <span class="prio-dot" :class="'pd-' + String(row.priority || 'LOW').toLowerCase()"
                :title="'优先级：' + priorityMeta(row.priority).label"></span>
              <span class="clo-code">{{ row.req_code }}</span>
              <span class="clo-score" :class="'sc-' + String(row.health.level).toLowerCase()" :title="'闭环健康分 ' + row.health.score">
                <i class="score-ring" :style="{ '--p': row.health.score }"></i><b>{{ row.health.score }}</b>
              </span>
            </div>
            <div class="clo-title">{{ row.title }}</div>
            <div class="clo-chains">
              <div class="chain-row">
                <span class="chain-label">任务</span>
                <div class="chain-bar"><i class="chain-fill c-task" :style="{ width: pct(row.task_done, row.task_total) + '%' }"></i></div>
                <span class="chain-val">{{ row.task_done }}<span class="cv-total">/{{ row.task_total }}</span></span>
              </div>
              <div class="chain-row">
                <span class="chain-label">用例</span>
                <div class="chain-bar"><i class="chain-fill c-case" :style="{ width: pct(row.case_pass, row.case_total) + '%' }"></i></div>
                <span class="chain-val">{{ row.case_pass }}<span class="cv-total">/{{ row.case_total }}</span></span>
              </div>
              <div class="chain-row">
                <span class="chain-label">缺陷</span>
                <div class="chain-bar"><i class="chain-fill c-bug" :style="{ width: pct(row.bug_total - row.bug_open, row.bug_total) + '%' }"></i></div>
                <span class="chain-val">{{ row.bug_total - row.bug_open }}<span class="cv-total">/{{ row.bug_total }}</span></span>
              </div>
            </div>
            <div class="clo-reasons">
              <span v-for="(r, i) in row.health.reasons" :key="i" class="reason"
                :class="row.health.level === 'RISK' ? 'reason-risk' : 'reason-warn'">{{ r.label }} {{ r.detail }}</span>
              <span v-if="!row.health.reasons.length" class="muted">无风险项</span>
            </div>
            <div class="clo-foot">
              <span class="clo-owner">
                <span class="avatar sm" :style="{ background: avatarOf(row.owner_name).bg }">{{ avatarOf(row.owner_name).initials }}</span>
                {{ row.owner_name || '未指派' }}
              </span>
              <span class="pill" :class="'pill-' + statusType(row.status)">{{ statusLabel(row.status) }}</span>
            </div>
          </div>
        </div>
      </div>

      <!-- 看板：Linear 风格轻量卡片，点开走详情里的正规流转动作，不做拖拽改状态 -->
      <div v-else class="board" v-loading="loading">
        <div v-for="col in boardColumns" :key="col.code" class="board-col">
          <div class="board-col-head">
            <span class="col-dot" :style="{ background: statusDot(col.code) }"></span>
            <span class="col-name">{{ col.name }}</span>
            <span class="col-count">{{ col.items.length }}</span>
          </div>
          <div class="board-col-body">
            <div v-for="(row, ci) in col.items" :key="row.requirement_id" class="board-card"
              :style="{ '--d': (ci % 12) * 40 + 'ms' }" @click="openDetail(row)">
              <div class="bc-top">
                <span class="prio-dot" :class="'pd-' + String(row.priority || 'LOW').toLowerCase()"
                  :title="'优先级：' + priorityMeta(row.priority).label"></span>
                <span class="bc-code">{{ row.req_code }}</span>
                <span class="avatar" :style="{ background: avatarOf(row.owner_name).bg }" :title="row.owner_name || '未指派'">{{ avatarOf(row.owner_name).initials }}</span>
              </div>
              <div class="bc-title">{{ row.title }}</div>
              <div class="bc-progress" :title="`任务 ${row.task_done || 0}/${row.task_count || 0}`">
                <i :style="{ width: pct(row.task_done, row.task_count) + '%' }"></i>
              </div>
              <div class="bc-foot">
                <span class="bc-owner">{{ row.owner_name || '未指派' }}</span>
                <span class="bc-task">{{ row.task_done || 0 }}/{{ row.task_count || 0 }} 任务</span>
              </div>
            </div>
            <div v-if="!col.items.length" class="board-empty">暂无需求</div>
          </div>
        </div>
      </div>

      <div v-if="view === 'list'" class="pager">
        <el-pagination background layout="total, sizes, prev, pager, next" :total="total"
          v-model:current-page="page" v-model:page-size="size" :page-sizes="[20, 50, 100]" @current-change="loadList" @size-change="loadList" />
      </div>
    </div>

    <requirement-detail v-model="detailVisible" :requirement-id="detailId" :current-user-id="currentUserId"
      @changed="loadList" @open="openById" />

    <el-dialog v-model="commitDialog" title="关联提交（代码证据）" width="720px">
      <el-alert v-if="!commitRows.length" type="info" :closable="false"
        title="暂无关联提交" description="研发在 commit message 中写入 #REQ-编号（如 #REQ-12），系统每 5 分钟自动同步后在此显示" />
      <el-table v-else :data="commitRows" border size="small">
        <el-table-column label="提交" width="90">
          <template #default="{ row }"><el-tag size="small">{{ String(row.sha).slice(0, 7) }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="author_name" label="作者" width="90" />
        <el-table-column prop="message" label="提交说明" min-width="260" show-overflow-tooltip />
        <el-table-column prop="repo_name" label="仓库" width="130" show-overflow-tooltip />
        <el-table-column prop="commit_time" label="时间" width="160" />
        <el-table-column label="动作" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.auto_action" size="small" type="success" effect="light">已自动标记修复</el-tag>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="commitDialog = false">关闭</el-button>
        <el-button type="primary" :loading="syncing" @click="manualSync">立即同步</el-button>
      </template>
    </el-dialog>

    <!-- 批量操作：每条都会走单条该走的校验，失败的原因会逐条列出来 -->
    <el-dialog v-model="batchDialog" :title="`批量操作（已选 ${selectedIds.length} 条）`" width="560px">
      <el-form label-width="100px">
        <template v-if="batchAction === 'ASSIGN'">
          <el-form-item label="负责人" required>
            <el-select v-model="batchForm.ownerId" filterable clearable style="width: 100%">
              <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
            </el-select>
          </el-form-item>
        </template>
        <template v-else-if="batchAction === 'PRIORITY'">
          <el-form-item label="优先级" required>
            <el-radio-group v-model="batchForm.priority">
              <el-radio value="HIGH">高</el-radio><el-radio value="MEDIUM">中</el-radio><el-radio value="LOW">低</el-radio>
            </el-radio-group>
          </el-form-item>
        </template>
        <template v-else-if="batchAction === 'submitTest'">
          <el-form-item label="测试负责人" required>
            <el-select v-model="batchForm.testerId" filterable clearable style="width: 100%">
              <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
            </el-select>
          </el-form-item>
          <el-alert type="info" :closable="false" title="只有开发中的需求能提测，且必须已写好测试用例" />
        </template>
        <el-alert v-else type="info" :closable="false" :title="batchTip" />
      </el-form>
      <template #footer>
        <el-button @click="batchDialog = false">取消</el-button>
        <el-button type="primary" :loading="batchLoading" @click="doBatch">执行</el-button>
      </template>
    </el-dialog>

    <!-- 需求基线：冻结范围，之后随时对比"计划内 vs 实际" -->
    <el-dialog v-model="baselineDialog" title="需求基线" width="880px" top="6vh">
      <div class="dlg-bar">
        <el-radio-group v-model="baselineTab" size="small" @change="onBaselineTabChange">
          <el-radio-button value="list">基线列表</el-radio-button>
          <el-radio-button value="create">建立基线</el-radio-button>
        </el-radio-group>
      </div>

      <el-table v-if="baselineTab === 'list'" v-loading="baselineLoading" :data="baselines" border size="small">
        <el-table-column prop="baseline_code" label="基线编号" width="140" />
        <el-table-column prop="name" label="名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="req_count" label="需求数" width="80" align="center" />
        <el-table-column prop="create_name" label="创建人" width="90" />
        <el-table-column prop="create_time" label="创建时间" width="160" />
        <el-table-column label="操作" width="200">
          <template #default="{ row }">
            <el-button link type="primary" @click="showBaselineDetail(row)">明细</el-button>
            <el-button link type="primary" @click="showCompare(row)">对比当前</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-form v-else-if="baselineTab === 'create'" label-width="100px" style="max-width: 560px">
        <el-form-item label="项目" required>
          <el-select v-model="baselineForm.projectId" filterable style="width: 100%" @change="loadIterations">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="迭代">
          <el-select v-model="baselineForm.iterationId" clearable placeholder="不选则冻结整个项目" style="width: 100%">
            <el-option v-for="i in iterations" :key="i.iteration_id" :label="i.iter_name" :value="i.iteration_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="基线名称" required><el-input v-model="baselineForm.name" placeholder="如：V2.0 范围确认版" /></el-form-item>
        <el-form-item label="说明"><el-input v-model="baselineForm.remark" type="textarea" :rows="2" /></el-form-item>
        <el-button type="primary" :loading="baselineLoading" @click="createBaseline">冻结当前需求</el-button>
      </el-form>

      <template v-if="baselineTab === 'detail'">
        <div class="dlg-bar">
          <span class="muted">{{ baselineDetail.baseline?.baseline_code }} · {{ baselineDetail.baseline?.name }}</span>
          <el-button link type="primary" @click="baselineTab = 'list'">返回列表</el-button>
        </div>
        <el-table :data="baselineDetail.items" border size="small" max-height="420">
          <el-table-column prop="req_code" label="编号" width="130" />
          <el-table-column prop="title" label="标题" min-width="180" show-overflow-tooltip />
          <el-table-column prop="priority" label="优先级" width="80" />
          <el-table-column prop="status" label="状态" width="90" />
          <el-table-column prop="owner_name" label="负责人" width="90" />
          <el-table-column prop="plan_finish" label="计划完成" width="110" />
        </el-table>
      </template>

      <template v-if="baselineTab === 'compare'">
        <div class="dlg-bar">
          <span class="muted">{{ compareData.baseline?.baseline_code }} 与当前范围对比</span>
          <el-button link type="primary" @click="baselineTab = 'list'">返回列表</el-button>
        </div>
        <div class="cmp-summary">
          <el-tag size="small" type="success" effect="plain">未变 {{ compareData.summary?.unchanged ?? 0 }}</el-tag>
          <el-tag size="small" type="danger" effect="plain">新增 {{ compareData.summary?.added ?? 0 }}</el-tag>
          <el-tag size="small" type="warning" effect="plain">改动 {{ compareData.summary?.modified ?? 0 }}</el-tag>
          <el-tag size="small" type="info" effect="plain">移出 {{ compareData.summary?.removed ?? 0 }}</el-tag>
          <span class="muted">基线 {{ compareData.summary?.baselineCount ?? 0 }} 条 → 当前 {{ compareData.summary?.currentCount ?? 0 }} 条</span>
        </div>
        <div v-for="(row, i) in compareData.modified" :key="'m' + i" class="cmp-item">
          <div class="cmp-title">{{ row.req_code }} {{ row.title }}</div>
          <div v-for="d in row.diffs" :key="d.field" class="cmp-diff">
            <span class="cmp-field">{{ d.label }}</span>
            <span class="cmp-old">{{ d.oldValue || '（空）' }}</span>
            <span class="cmp-arrow">→</span>
            <span class="cmp-new">{{ d.newValue || '（空）' }}</span>
          </div>
        </div>
        <div v-for="(row, i) in compareData.added" :key="'a' + i" class="cmp-item cmp-added">
          <div class="cmp-title">＋ {{ row.req_code }} {{ row.title }}<el-tag size="small" type="danger" effect="plain">基线外新增</el-tag></div>
        </div>
        <div v-for="(row, i) in compareData.removed" :key="'r' + i" class="cmp-item cmp-removed">
          <div class="cmp-title">－ {{ row.req_code }} {{ row.title }}<el-tag size="small" type="info" effect="plain">基线内已移除</el-tag></div>
        </div>
        <el-empty v-if="!compareData.modified?.length && !compareData.added?.length && !compareData.removed?.length"
          description="与基线完全一致" :image-size="60" />
      </template>
    </el-dialog>

    <!-- 模板库 -->
    <el-dialog v-model="templateDialog" title="需求模板库" width="780px">
      <div class="dlg-bar">
        <el-button size="small" type="primary" @click="openNewTemplate">新建模板</el-button>
        <span class="muted">套用后描述与验收标准会填好骨架，只需把括号里的内容替换成实际情况</span>
      </div>
      <el-table v-loading="templateLoading" :data="templates" border size="small">
        <el-table-column prop="template_code" label="编号" width="130" />
        <el-table-column prop="name" label="模板名称" min-width="150" show-overflow-tooltip />
        <el-table-column prop="title_tpl" label="标题范式" min-width="160" show-overflow-tooltip />
        <el-table-column prop="use_count" label="使用" width="70" align="center" />
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button link type="primary" @click="applyTemplate(row)">套用</el-button>
            <el-button link type="danger" @click="removeTemplate(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <el-dialog v-model="newTemplateDialog" title="新建需求模板" width="620px" append-to-body>
      <el-form label-width="100px">
        <el-form-item label="模板名称" required><el-input v-model="templateForm.name" placeholder="如：功能需求-标准" /></el-form-item>
        <el-form-item label="需求类型">
          <el-select v-model="templateForm.reqType" style="width: 100%">
            <el-option label="功能需求" value="FUNC" /><el-option label="性能需求" value="PERF" />
            <el-option label="技术需求" value="TECH" /><el-option label="接口需求" value="INTERFACE" />
          </el-select>
        </el-form-item>
        <el-form-item label="默认优先级">
          <el-select v-model="templateForm.priority" style="width: 100%">
            <el-option label="高" value="HIGH" /><el-option label="中" value="MEDIUM" /><el-option label="低" value="LOW" />
          </el-select>
        </el-form-item>
        <el-form-item label="标题范式"><el-input v-model="templateForm.titleTpl" placeholder="【功能】{功能名称}" /></el-form-item>
        <el-form-item label="描述骨架"><rich-text v-model="templateForm.description" placeholder="描述里该写哪些内容" /></el-form-item>
        <el-form-item label="验收标准"><rich-text v-model="templateForm.criteria" placeholder="验收标准骨架" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="newTemplateDialog = false">取消</el-button>
        <el-button type="primary" @click="createTemplate">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="dialog" :title="form.requirementId ? '编辑需求' : '新建需求'" width="620px">
      <el-form :model="form" label-width="100px">
        <el-form-item v-if="!form.requirementId" label="套用模板">
          <el-select v-model="pickedTemplateId" placeholder="选模板可自动填好描述骨架" clearable style="width: 100%"
            @change="applyTemplateById">
            <el-option v-for="t in templates" :key="t.template_id" :label="`${t.name}（用过 ${t.use_count} 次）`" :value="t.template_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="所属项目" required>
          <el-select v-model="form.projectId" filterable style="width: 100%">
            <el-option v-for="p in projects" :key="p.project_id" :label="p.project_name" :value="p.project_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="需求标题" required><el-input v-model="form.title" /></el-form-item>
        <el-form-item label="需求类型">
          <el-select v-model="form.reqType" style="width: 100%">
            <el-option label="功能需求" value="FUNC" /><el-option label="性能需求" value="PERF" />
            <el-option label="技术需求" value="TECH" /><el-option label="接口需求" value="INTERFACE" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-radio-group v-model="form.priority">
            <el-radio value="HIGH">高</el-radio><el-radio value="MEDIUM">中</el-radio><el-radio value="LOW">低</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="来源">
          <el-select v-model="form.source" style="width: 100%">
            <el-option label="客户提出" value="CUSTOMER" /><el-option label="内部规划" value="INTERNAL" />
            <el-option label="竞品对标" value="COMPETITOR" /><el-option label="监管要求" value="REGULATION" />
          </el-select>
        </el-form-item>
        <el-form-item label="负责人">
          <el-select v-model="form.ownerId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="计划完成"><el-date-picker v-model="form.planFinish" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="需求描述"><rich-text v-model="form.description" placeholder="需求背景、目标与范围" /></el-form-item>
        <el-form-item label="验收标准"><rich-text v-model="form.criteria" placeholder="验收时要满足的条件" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">取消</el-button>
        <el-button type="primary" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, ArrowDown, View, Promotion, Edit, Delete } from '@element-plus/icons-vue'
import {
  rdmRequirementPageApi, rdmRequirementAddApi, rdmRequirementUpdateApi, rdmRequirementDeleteApi,
  rdmRequirementBoardApi, rdmRequirementClosureApi, rdmRequirementExportApi,
  rdmRequirementTemplateApi, rdmRequirementImportApi,
  rdmReqSubmitReviewApi,
  rdmRequirementBatchApi, rdmBaselineListApi, rdmBaselineCreateApi, rdmBaselineDetailApi, rdmBaselineCompareApi,
  rdmTemplateListApi, rdmTemplateCreateApi, rdmTemplateApplyApi, rdmTemplateDeleteApi,
  rdmIterationsApi, pmsProjectListApi, rdmCommitLinksApi, rdmCommitSyncApi
} from '@/api/rdm'
import { avatarOf } from '@/utils/avatar'
import { userOptionsApi } from '@/api/system'
import { useUserStore } from '@/stores/user'
import RequirementDetail from './requirement-detail.vue'
import RichText from './rich-text.vue'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId || null)

const rows = ref([])
const projects = ref([])
const users = ref([])
const loading = ref(false)
const dialog = ref(false)
const commitDialog = ref(false)
const commitRows = ref([])
const syncing = ref(false)
const commitRow = ref(null)

function openCommits(row) {
  commitRow.value = row
  rdmCommitLinksApi({ refType: 'REQ', refId: row.requirement_id }).then(list => { commitRows.value = list || [] })
  commitDialog.value = true
}
async function manualSync() {
  syncing.value = true
  try {
    await rdmCommitSyncApi()
    const list = await rdmCommitLinksApi({ refType: 'REQ', refId: commitRow.value.requirement_id })
    commitRows.value = list || []
    ElMessage.success(commitRows.value.length ? `已同步，找到 ${commitRows.value.length} 条关联提交` : '同步完成，暂无关联提交')
  } finally { syncing.value = false }
}
const query = reactive({ keyword: '', projectId: null, status: '' })
const form = reactive({ requirementId: null, projectId: null, title: '', reqType: 'FUNC', priority: 'MEDIUM', source: 'INTERNAL', ownerId: null, planFinish: '', description: '', criteria: '' })
const scope = ref('')
const view = ref('list')
const boardColumns = ref([])
const closureData = ref({ summary: {}, items: [] })
const page = ref(1)
const size = ref(20)
const total = ref(0)
const detailVisible = ref(false)
const detailId = ref(null)

/* ---------------- 批量操作 ---------------- */
const selectedIds = ref([])
const batchDialog = ref(false)
const batchAction = ref('')
const batchLoading = ref(false)
const batchForm = reactive({ ownerId: null, priority: 'MEDIUM', testerId: null })
const BATCH_TIP = {
  submitReview: '只有草稿/已驳回的需求能提交评审，评审结论仍要走产品与技术负责人，不存在直接通过',
  startDev: '只有已批准的需求能开始开发'
}
const batchTip = computed(() => BATCH_TIP[batchAction.value] || '')
function onSelectionChange(rows) {
  selectedIds.value = rows.map(r => r.requirement_id)
}
function openBatch(action) {
  batchAction.value = action
  Object.assign(batchForm, { ownerId: null, priority: 'MEDIUM', testerId: null })
  batchDialog.value = true
}
async function doBatch() {
  if (batchAction.value === 'ASSIGN' && !batchForm.ownerId) return ElMessage.warning('请选择负责人')
  if (batchAction.value === 'PRIORITY' && !batchForm.priority) return ElMessage.warning('请选择优先级')
  if (batchAction.value === 'submitTest' && !batchForm.testerId) return ElMessage.warning('请选择测试负责人')
  batchLoading.value = true
  try {
    const res = await rdmRequirementBatchApi({ ids: selectedIds.value, action: batchAction.value, ...batchForm }) || {}
    const errors = res.errors || []
    batchDialog.value = false
    if (errors.length) {
      ElMessageBox.alert(
        errors.map(e => `${e.reqCode || e.requirementId}：${e.reason}`).slice(0, 12).join('\n')
          + (errors.length > 12 ? `\n… 共 ${errors.length} 条失败` : ''),
        `成功 ${res.success || 0} 条，失败 ${errors.length} 条`, { type: 'warning' })
    } else {
      ElMessage.success(`已处理 ${res.success || 0} 条`)
    }
    loadList()
  } finally {
    batchLoading.value = false
  }
}

/* ---------------- 需求基线 ---------------- */
const baselineDialog = ref(false)
const baselineTab = ref('list')
const baselineLoading = ref(false)
const baselines = ref([])
const baselineDetail = ref({})
const compareData = ref({})
const iterations = ref([])
const baselineForm = reactive({ projectId: null, iterationId: null, name: '', remark: '' })
function openBaseline() {
  baselineDialog.value = true
  baselineTab.value = 'list'
  if (!baselineForm.projectId) baselineForm.projectId = query.projectId
  loadBaselines()
}
function onBaselineTabChange(v) {
  if (v === 'create') {
    if (!baselineForm.projectId) baselineForm.projectId = query.projectId
    loadIterations()
  }
}
async function loadBaselines() {
  baselineLoading.value = true
  try {
    baselines.value = await rdmBaselineListApi(baselineForm.projectId || query.projectId) || []
  } finally {
    baselineLoading.value = false
  }
}
async function loadIterations() {
  iterations.value = baselineForm.projectId
    ? await rdmIterationsApi({ projectId: baselineForm.projectId }) || []
    : []
}
async function createBaseline() {
  if (!baselineForm.projectId) return ElMessage.warning('请选择项目')
  if (!baselineForm.name.trim()) return ElMessage.warning('请填写基线名称')
  baselineLoading.value = true
  try {
    const res = await rdmBaselineCreateApi({ ...baselineForm }) || {}
    ElMessage.success(`已冻结 ${res.reqCount || 0} 条需求`)
    baselineTab.value = 'list'
    loadBaselines()
  } finally {
    baselineLoading.value = false
  }
}
async function showBaselineDetail(row) {
  baselineDetail.value = await rdmBaselineDetailApi(row.baseline_id) || {}
  baselineTab.value = 'detail'
}
async function showCompare(row) {
  compareData.value = await rdmBaselineCompareApi(row.baseline_id) || {}
  baselineTab.value = 'compare'
}

/* ---------------- 模板库 ---------------- */
const templateDialog = ref(false)
const templateLoading = ref(false)
const templates = ref([])
const newTemplateDialog = ref(false)
const pickedTemplateId = ref(null)
const templateForm = reactive({ name: '', reqType: 'FUNC', priority: 'MEDIUM', source: 'INTERNAL', titleTpl: '', description: '', criteria: '' })
async function loadTemplates() {
  templateLoading.value = true
  try {
    templates.value = await rdmTemplateListApi() || []
  } finally {
    templateLoading.value = false
  }
}
function openTemplateDialog() {
  templateDialog.value = true
  loadTemplates()
}
function openNewTemplate() {
  Object.assign(templateForm, { name: '', reqType: 'FUNC', priority: 'MEDIUM', source: 'INTERNAL', titleTpl: '', description: '', criteria: '' })
  newTemplateDialog.value = true
}
async function createTemplate() {
  if (!templateForm.name.trim()) return ElMessage.warning('请填写模板名称')
  await rdmTemplateCreateApi({ ...templateForm })
  ElMessage.success('已保存模板')
  newTemplateDialog.value = false
  loadTemplates()
}
/** 套用模板：后端返回骨架，前端只负责填进表单 */
async function applyTemplateById(id) {
  if (!id) return
  const t = await rdmTemplateApplyApi(id) || {}
  Object.assign(form, {
    reqType: t.reqType || form.reqType,
    priority: t.priority || form.priority,
    source: t.source || form.source,
    description: t.description || '',
    criteria: t.criteria || ''
  })
  if (!form.title && t.title) form.title = t.title
  ElMessage.success(`已套用「${t.name}」`)
  loadTemplates()
}
async function applyTemplate(row) {
  templateDialog.value = false
  dialog.value = true
  Object.assign(form, { requirementId: null, projectId: query.projectId, title: '', reqType: 'FUNC', priority: 'MEDIUM', source: 'INTERNAL', ownerId: null, planFinish: '', description: '', criteria: '' })
  await applyTemplateById(row.template_id)
}
async function removeTemplate(row) {
  await ElMessageBox.confirm(`删除模板「${row.name}」？`, '删除', { type: 'warning' })
  await rdmTemplateDeleteApi(row.template_id)
  ElMessage.success('已删除')
  loadTemplates()
}

/** 能提评审的只有草稿和被驳回的：其余状态再提交要么重复评审、要么已经在流程里 */
const canSubmitReview = (row) => ['DRAFT', 'REJECTED'].includes(row.status)
/** 终态不给编辑入口，后端也会拒，没必要点一次才告诉用户 */
const isFrozen = (row) => ['DONE', 'CLOSED'].includes(row.status)
async function submitReview(row) {
  await ElMessageBox.confirm(
    `提交「${row.req_code} ${row.title}」进入评审？评审要依次过产品负责人和技术负责人，不能直接通过。`,
    '提交评审', { type: 'warning' })
  await rdmReqSubmitReviewApi(row.requirement_id)
  ElMessage.success('已提交评审')
  loadList()
}
const priorityMeta = (v) => ({ HIGH: { label: '高' }, MEDIUM: { label: '中' }, LOW: { label: '低' } })[v] || { label: v || '低' }
/* 看板列头状态点：现代配色（靛蓝/青/翠绿体系，与研发看板一致） */
const STATUS_DOTS = { DRAFT: '#94a3b8', REVIEWING: '#a5b4fc', APPROVED: '#818cf8', DEV: '#6366f1', TESTING: '#06b6d4', ACCEPTING: '#f59e0b', DONE: '#10b981', REJECTED: '#f43f5e', CLOSED: '#94a3b8' }
const statusDot = (code) => STATUS_DOTS[code] || '#94a3b8'

const statusLabel = (v) => ({ DRAFT: '草稿', REVIEWING: '评审中', APPROVED: '已批准', DEV: '开发中', TESTING: '测试中', ACCEPTING: '待验收', DONE: '已完成', REJECTED: '已拒绝', CLOSED: '已关闭' }[v] || v)
const statusType = (v) => ({ DRAFT: 'info', REVIEWING: 'warning', APPROVED: 'primary', DEV: 'primary', TESTING: 'warning', ACCEPTING: 'warning', DONE: 'success', REJECTED: 'danger', CLOSED: 'info' }[v] || 'info')
const typeLabel = (v) => ({ FUNC: '功能', PERF: '性能', TECH: '技术', INTERFACE: '接口' }[v] || v)

async function loadList() {
  loading.value = true
  try {
    const res = await rdmRequirementPageApi({
      scope: scope.value, projectId: query.projectId, status: query.status, keyword: query.keyword,
      current: page.value, size: size.value
    }) || {}
    rows.value = res.rows || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}
/** 看板与列表共用筛选条件，切换视图时重新取数 */
function onScopeChange() { page.value = 1; loadList() }
function onViewChange() {
  if (view.value === 'board') loadBoard()
  else if (view.value === 'closure') loadClosure()
  else loadList()
}
function onDataCommand(cmd) {
  if (cmd === 'baseline') openBaseline()
  else if (cmd === 'template') openTemplateDialog()
  else if (cmd === 'importTpl') downloadTemplate()
  else if (cmd === 'export') exportList()
}
/** 闭环看板：一条需求从头到尾卡在哪，光看状态栏看不出来 */
async function loadClosure() {
  loading.value = true
  try {
    closureData.value = await rdmRequirementClosureApi({
      scope: scope.value, projectId: query.projectId, keyword: query.keyword
    }) || { summary: {}, items: [] }
  } finally {
    loading.value = false
  }
}
const pct = (a, b) => (!b ? 0 : Math.min(100, Math.round((a || 0) * 100 / b)))
/** 最该被看见的需求排最前面：健康分从低到高 */
const closureCards = computed(() => [...(closureData.value.items || [])]
  .sort((a, b) => (a.health?.score ?? 100) - (b.health?.score ?? 100)))
const cloSummaryItems = computed(() => {
  const s = closureData.value.summary || {}
  return [
    { label: '需求', value: s.total ?? 0, cls: '' },
    { label: '平均健康分', value: s.avgScore ?? 0, cls: '' },
    { label: '预警', value: s.warn ?? 0, cls: 'cs-warn' },
    { label: '风险', value: s.risk ?? 0, cls: 'cs-risk' }
  ]
})
const cloChains = computed(() => {
  const s = closureData.value.summary || {}
  return [
    { label: '任务', done: s.task?.done ?? 0, total: s.task?.total ?? 0, cls: 'c-task' },
    { label: '用例', done: s.case?.pass ?? 0, total: s.case?.total ?? 0, cls: 'c-case' },
    { label: '缺陷', done: s.bug?.closed ?? 0, total: s.bug?.total ?? 0, cls: 'c-bug' }
  ]
})
async function loadBoard() {
  loading.value = true
  try {
    const res = await rdmRequirementBoardApi({
      scope: scope.value, projectId: query.projectId, keyword: query.keyword
    }) || {}
    boardColumns.value = res.columns || []
  } finally {
    loading.value = false
  }
}
/** 导出当前筛选出来的需求 */
async function exportList() {
  try {
    const res = await rdmRequirementExportApi({
      scope: scope.value, projectId: query.projectId, status: query.status, keyword: query.keyword
    })
    saveBlob(res.data, `需求列表_${new Date().toISOString().slice(0, 10)}.xlsx`)
  } catch (e) {
    ElMessage.error(e?.message || '导出失败')
  }
}
async function downloadTemplate() {
  try {
    const res = await rdmRequirementTemplateApi()
    saveBlob(res.data, '需求导入模板.xlsx')
  } catch (e) {
    ElMessage.error(e?.message || '模板下载失败')
  }
}
function saveBlob (data, fileName) {
  const url = URL.createObjectURL(new Blob([data]))
  const a = document.createElement('a')
  a.href = url
  a.download = fileName
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  URL.revokeObjectURL(url)
}
/** 导入：返回 false 阻止 el-upload 的默认上传行为，由这里自己发请求拿结果 */
async function importFile (file) {
  try {
    const res = await rdmRequirementImportApi(file, query.projectId)
    const errors = res?.errors || []
    if (errors.length) {
      ElMessageBox.alert(
        errors.slice(0, 10).map(e => `第 ${e.row} 行「${e.title || '空'}」：${e.reason}`).join('\n')
          + (errors.length > 10 ? `\n… 共 ${errors.length} 行失败` : ''),
        `导入完成：成功 ${res?.success || 0} 条，失败 ${errors.length} 条`, { type: 'warning' })
    } else {
      ElMessage.success(`已导入 ${res?.success || 0} 条需求`)
    }
    loadList()
  } catch (e) {
    ElMessage.error(e?.message || '导入失败')
  }
  return false
}
function resetQuery() {
  Object.assign(query, { keyword: '', projectId: null, status: '' })
  page.value = 1
  loadList()
}
function openDetail(row) {
  detailId.value = row.requirement_id
  detailVisible.value = true
}
/** 详情抽屉内部跳到父/子需求：只换 ID，抽屉不关 */
function openById(id) {
  detailId.value = id
}
function openCreate() {
  Object.assign(form, { requirementId: null, projectId: query.projectId, title: '', reqType: 'FUNC', priority: 'MEDIUM', source: 'INTERNAL', ownerId: null, planFinish: '', description: '', criteria: '' })
  pickedTemplateId.value = null
  dialog.value = true
  if (!templates.value.length) loadTemplates()
}
function openEdit(row) {
  Object.assign(form, {
    requirementId: row.requirement_id, projectId: row.project_id, title: row.title, reqType: row.req_type,
    priority: row.priority, source: row.source, ownerId: row.owner_id, planFinish: row.plan_finish,
    description: row.description || '', criteria: row.criteria || ''
  })
  dialog.value = true
}
async function submit() {
  if (!form.projectId) return ElMessage.warning('请选择所属项目')
  if (!form.title || !form.title.trim()) return ElMessage.warning('请填写需求标题')
  const payload = { ...form }
  if (form.requirementId) await rdmRequirementUpdateApi(form.requirementId, payload)
  else await rdmRequirementAddApi(payload)
  ElMessage.success('已保存')
  dialog.value = false
  loadList()
}
async function removeRow(row) {
  await ElMessageBox.confirm(`确认删除需求 ${row.req_code}？`, '删除', { type: 'warning' })
  await rdmRequirementDeleteApi(row.requirement_id)
  ElMessage.success('已删除')
  loadList()
}

onMounted(async () => {
  projects.value = await pmsProjectListApi().catch(() => []) || []
  users.value = await userOptionsApi().catch(() => []) || []
  loadList()
})
</script>

<style scoped>
.rdm-page { padding: 0; }
.rdm-toolbar { display: flex; align-items: center; gap: 8px; margin-bottom: 12px; flex-wrap: wrap; }
.card { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 8px 12px 12px; }
.card-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; }
.card-title { margin: 6px 0; font-size: 15px; font-weight: 600; color: #303133; }
.pager { display: flex; justify-content: flex-end; margin-top: 10px; }
.head-actions { display: flex; align-items: center; gap: 8px; }
/* ===== 看板：Linear 风格幽灵列 + 轻量卡片 ===== */
.board { display: flex; gap: 10px; overflow-x: auto; padding: 4px 2px 10px; align-items: flex-start; }
.board-col { flex: 0 0 252px; background: linear-gradient(180deg, #f8fafc, #f3f5fa); border-radius: 12px; padding: 8px; }
.board-col-head { display: flex; align-items: center; gap: 7px; padding: 4px 6px 9px; }
.col-dot { width: 8px; height: 8px; border-radius: 50%; flex: 0 0 8px; }
.col-name { font-size: 13px; font-weight: 600; color: #303133; }
.col-count { margin-left: auto; min-width: 20px; text-align: center; padding: 0 7px; font-size: 11px; line-height: 18px; color: #64748b; background: rgba(100, 116, 139, .12); border-radius: 9px; font-variant-numeric: tabular-nums; }
.board-col-body { display: flex; flex-direction: column; gap: 8px; max-height: 540px; overflow-y: auto; padding: 2px; }
.board-card {
  background: #fff;
  border: 1px solid #eef1f6;
  border-radius: 10px;
  padding: 10px 11px;
  cursor: pointer;
  box-shadow: 0 1px 2px rgba(16, 42, 83, .05);
  transition: transform .18s ease, box-shadow .18s ease, border-color .18s ease;
  animation: card-in .38s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: var(--d, 0ms);
}
.board-card:hover { transform: translateY(-2px); border-color: #d8e2f5; box-shadow: 0 6px 16px rgba(33, 56, 93, .10); }
@keyframes card-in {
  from { opacity: 0; translate: 0 6px; }
  to { opacity: 1; translate: 0 0; }
}
.bc-top { display: flex; align-items: center; gap: 6px; }
/* 优先级改色点：比满屏文字标签安静，悬停有 title */
.prio-dot { width: 8px; height: 8px; border-radius: 50%; flex: 0 0 8px; }
.pd-high { background: #f43f5e; box-shadow: 0 0 0 3px rgba(244, 63, 94, .14); }
.pd-medium { background: #f59e0b; box-shadow: 0 0 0 3px rgba(245, 158, 11, .14); }
.pd-low { background: #94a3b8; box-shadow: 0 0 0 3px rgba(148, 163, 184, .14); }
.bc-code { font-size: 11px; color: #94a3b8; font-variant-numeric: tabular-nums; }
.avatar { margin-left: auto; width: 20px; height: 20px; border-radius: 50%; display: grid; place-items: center; font-size: 10px; font-weight: 600; color: #fff; flex: 0 0 20px; }
.avatar.sm { width: 16px; height: 16px; flex-basis: 16px; font-size: 9px; margin-left: 0; }
.bc-title { margin-top: 6px; font-size: 13px; font-weight: 500; color: #1f2b43; line-height: 1.5; word-break: break-all; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.bc-progress { margin-top: 8px; height: 4px; border-radius: 2px; background: #eef1f6; overflow: hidden; }
.bc-progress i { display: block; height: 100%; border-radius: 2px; background: linear-gradient(90deg, #818cf8, #6366f1); transition: width .5s cubic-bezier(.22, .68, .36, 1); }
.bc-foot { display: flex; justify-content: space-between; align-items: center; margin-top: 6px; font-size: 11px; color: #909399; }
.bc-task { font-variant-numeric: tabular-nums; }
.board-empty { padding: 18px 0; text-align: center; font-size: 12px; color: #c0c4cc; border: 1px dashed #e4e9f0; border-radius: 8px; }
.head-left { display: flex; align-items: baseline; gap: 8px; }
.head-total { font-size: 12px; color: #909399; }
.up-inline { display: block; width: 100%; }
/* 优先级用文字+色块，不铺满彩色标签：一屏十几个标签反而看不出哪个是高优 */
.prio { display: inline-block; padding: 1px 6px; border-radius: 3px; font-size: 12px; line-height: 18px; font-weight: 600; }
.p-high { color: #c45656; background: #fef0f0; }
.p-medium { color: #b88230; background: #fdf6ec; }
.p-low { color: #73767a; background: #f4f4f5; }
.bug-open { color: #c45656; font-weight: 600; }
.bug-closed { color: #4b9a5b; }
.closure { padding: 2px 0 4px; }
.clo-summary { display: flex; align-items: center; gap: 28px; flex-wrap: wrap; padding: 12px 16px; margin-bottom: 12px; background: #fff; border: 1px solid #eef1f6; border-radius: 12px; box-shadow: 0 1px 2px rgba(16, 42, 83, .05); }
.clo-sum { display: flex; gap: 20px; }
.cs-item { display: flex; flex-direction: column; align-items: flex-start; }
.cs-num { font-size: 17px; font-weight: 600; color: #303133; line-height: 1.2; }
.cs-num.cs-warn { color: #e6a23c; }
.cs-num.cs-risk { color: #f56c6c; }
.cs-label { font-size: 12px; color: #909399; }
.clo-chains { display: flex; flex-direction: column; gap: 6px; margin-left: auto; min-width: 260px; }
.chain-row { display: flex; align-items: center; gap: 8px; font-size: 12px; }
.chain-label { width: 28px; color: #909399; }
.chain-bar { flex: 1; height: 5px; background: #eef1f6; border-radius: 3px; overflow: hidden; }
.chain-fill { display: block; height: 100%; border-radius: 3px; background: linear-gradient(90deg, #818cf8, #6366f1); transition: width .5s cubic-bezier(.22, .68, .36, 1); }
.chain-fill.c-task { background: linear-gradient(90deg, #818cf8, #6366f1); }
.chain-fill.c-case { background: linear-gradient(90deg, #34d399, #10b981); }
.chain-fill.c-bug { background: linear-gradient(90deg, #fbbf24, #f59e0b); }
.chain-val { width: 52px; text-align: right; color: #303133; font-variant-numeric: tabular-nums; }
.cv-total { color: #c0c4cc; }
.clo-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: 12px; }
/* 闭环卡：顶部健康色渐变发丝线替代左侧粗彩条，悬停轻浮起 */
.clo-card {
  --hc: #10b981;
  position: relative;
  overflow: hidden;
  background: #fff;
  border: 1px solid #eef1f6;
  border-radius: 12px;
  padding: 12px 14px;
  cursor: pointer;
  box-shadow: 0 1px 2px rgba(16, 42, 83, .05);
  transition: transform .18s ease, box-shadow .18s ease, border-color .18s ease;
  animation: card-in .38s cubic-bezier(.22, .68, .36, 1) both;
  animation-delay: var(--d, 0ms);
}
.clo-card::before { content: ''; position: absolute; left: 0; right: 0; top: 0; height: 3px; background: linear-gradient(90deg, var(--hc), transparent 72%); }
.clo-card:hover { transform: translateY(-2px); border-color: #d8e2f5; box-shadow: 0 8px 20px rgba(33, 56, 93, .10); }
.clo-card.hc-watch { --hc: #6366f1; }
.clo-card.hc-warn { --hc: #f59e0b; }
.clo-card.hc-risk { --hc: #f43f5e; }
.clo-head { display: flex; align-items: center; gap: 6px; }
.clo-code { font-size: 11px; color: #94a3b8; font-variant-numeric: tabular-nums; }
/* 健康分圆环：conic-gradient + mask 挖空，替代干巴巴的数字 */
.clo-score { position: relative; margin-left: auto; width: 34px; height: 34px; display: grid; place-items: center; }
.clo-score .score-ring {
  position: absolute; inset: 0; border-radius: 50%;
  background: conic-gradient(currentColor calc(var(--p) * 1%), #eef1f6 0);
  -webkit-mask: radial-gradient(farthest-side, transparent 60%, #000 61%);
  mask: radial-gradient(farthest-side, transparent 60%, #000 61%);
}
.clo-score b { position: relative; font-size: 11px; font-weight: 700; color: #303133; }
.clo-score.sc-ok { color: #10b981; }
.clo-score.sc-watch { color: #6366f1; }
.clo-score.sc-warn { color: #f59e0b; }
.clo-score.sc-risk { color: #f43f5e; }
.clo-title { margin: 8px 0 10px; font-size: 13px; font-weight: 500; color: #1f2b43; line-height: 1.5; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
/* 风险原因：软色芯片，替代高饱和 el-tag */
.clo-reasons { display: flex; gap: 6px; flex-wrap: wrap; margin-top: 10px; }
.reason { padding: 1px 8px; border-radius: 8px; font-size: 11px; line-height: 18px; }
.reason-warn { background: rgba(245, 158, 11, .12); color: #b45309; }
.reason-risk { background: rgba(244, 63, 94, .12); color: #be123c; }
.clo-foot { display: flex; align-items: center; justify-content: space-between; margin-top: 10px; font-size: 12px; color: #606266; }
.clo-owner { display: inline-flex; align-items: center; gap: 6px; }
/* 状态软色胶囊 */
.pill { padding: 1px 8px; border-radius: 9px; font-size: 11px; line-height: 18px; }
.pill-info { background: #f1f5f9; color: #64748b; }
.pill-primary { background: rgba(99, 102, 241, .12); color: #4f46e5; }
.pill-success { background: rgba(16, 185, 129, .12); color: #047857; }
.pill-warning { background: rgba(245, 158, 11, .12); color: #b45309; }
.pill-danger { background: rgba(244, 63, 94, .12); color: #be123c; }
.dlg-bar { display: flex; align-items: center; gap: 10px; margin-bottom: 10px; }
.cmp-summary { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-bottom: 12px; }
.cmp-item { border: 1px solid #ebeef5; border-radius: 4px; padding: 8px 10px; margin-bottom: 8px; background: #fafcff; }
.cmp-added { border-color: #f5c2c7; background: #fef0f0; }
.cmp-removed { border-color: #d3d4d6; background: #f4f4f5; }
.cmp-title { font-size: 13px; color: #303133; display: flex; align-items: center; gap: 6px; }
.cmp-diff { display: flex; align-items: center; gap: 6px; margin-top: 4px; font-size: 12px; }
.cmp-field { color: #909399; min-width: 62px; }
.cmp-old { color: #c0c4cc; text-decoration: line-through; }
.cmp-arrow { color: #c0c4cc; }
.cmp-new { color: #67c23a; font-weight: 600; }
</style>
