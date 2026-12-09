<template>
  <div class="rdm-page" v-loading="loading">
    <div class="detail-head">
      <el-button :icon="ArrowLeft" link @click="goBack">返回列表</el-button>
      <span class="detail-title">{{ d.project_name || '项目详情' }}</span>
      <el-tag :type="statusType(d.status)" effect="light">{{ statusLabel(d.status) }}</el-tag>
      <el-tag :type="{ HIGH: 'danger', MEDIUM: 'warning', LOW: 'info' }[d.priority]" effect="light">
        {{ { HIGH: '高', MEDIUM: '中', LOW: '低' }[d.priority] || '中' }}优先级
      </el-tag>
      <div class="detail-actions">
        <!-- 能否操作由后端按"研发部经理 / 项目负责人"判定后下发，前端只负责显隐 -->
        <el-button v-if="d.canOperate && d.status === 'ACTIVE'" size="small" type="warning" plain @click="changeStatus('SUSPENDED', '暂停')">暂停</el-button>
        <el-button v-if="d.canOperate && d.status === 'ACTIVE'" size="small" type="success" @click="changeStatus('DONE', '完成')">完成</el-button>
        <el-button v-if="d.canOperate && ['ACTIVE','SUSPENDED'].includes(d.status)" size="small" type="danger" plain @click="changeStatus('CLOSED', '终止')">终止</el-button>
        <el-button v-if="d.canOperate && ['DONE','SUSPENDED','SETTLING','LOST'].includes(d.status)" size="small" @click="changeStatus('ARCHIVED', '归档')">归档</el-button>
        <el-button v-if="d.canOperate && d.status === 'ACTIVE'" size="small" plain @click="openDelay">延期申请</el-button>
        <el-button size="small" @click="openDelayList">延期记录</el-button>
        <el-button v-if="d.setup_id" size="small" @click="showSetup">查看立项原件</el-button>
        <!-- 原来只是切到本页的任务管理 tab，而本页默认就停在这个 tab，点了跟没点一样；
             改成去任务看板看这个项目下所有任务（执行视图），名字才对得上行为 -->
        <el-button size="small" type="primary" plain @click="goBoard">项目任务</el-button>
      </div>
    </div>

    <!-- 项目生命周期：七阶段 → 门禁 → 产出物（结论全部由后端算好下发） -->
    <div class="lc-panel">
      <div class="lc-head">
        <span class="lc-title">项目生命周期</span>
        <span class="lc-tip">阶段状态、门禁结论、产出物完成度均由后端按系统里的实际记录计算，点击阶段查看门禁明细</span>
        <div class="lc-actions">
          <el-button v-if="canManage && !lifeStages.length" size="small" type="primary" @click="doInitStages('WATERFULL')">初始化七阶段</el-button>
          <el-button v-else-if="canManage" size="small" @click="doInitStages('AGILE')">切换敏捷模板</el-button>
          <el-button size="small" :loading="lifeLoading" @click="loadLifeStages">刷新门禁</el-button>
        </div>
      </div>

      <div v-if="lifeStages.length" class="lc-track">
        <template v-for="(s, i) in lifeStages" :key="s.stage_id">
          <div class="lc-node" :class="[lcNodeClass(s), { 'is-active': activeStageId === s.stage_id }]" @click="openStageFromTimeline(s)">
            <div class="lc-seq">{{ s.seq }}</div>
            <div class="lc-name">{{ s.stage_name }}</div>
            <el-progress class="lc-bar" :percentage="s.progress || 0" :stroke-width="4" :show-text="false" />
            <div class="lc-node-foot">
              <span class="lc-tag" :class="'lc-tag-' + lcKey(s.status)">{{ stageStatusLabel(s.status) }}</span>
              <span class="lc-tag" :class="'lc-tag-' + lcKey(s.exitGate && s.exitGate.status)">{{ gateLabel(s.exitGate && s.exitGate.status) }}</span>
              <!-- 按基线判：改一下阶段日期，这个角标不会消失 -->
              <span v-if="s.overdue" class="lc-tag lc-tag-overdue"
                    :title="`基线计划 ${s.baseline_plan_end} 结束，已逾期 ${s.overdue_days} 天`">
                逾期 {{ s.overdue_days }}d
              </span>
            </div>
            <div v-if="s.blockReason" class="lc-sub lc-sub-warn" :title="s.blockReason">{{ s.blockReason }}</div>
            <div class="lc-sub">产出 {{ s.deliverableApproved }}/{{ s.suggestedTotal }}</div>
          </div>
          <span v-if="i < lifeStages.length - 1" class="lc-link" :class="{ 'is-done': s.status === 'PASSED' }"></span>
        </template>
      </div>
      <div v-else class="lc-empty">该项目尚未初始化生命周期阶段</div>

      <div v-if="stageDetail.stage_id" class="lc-detail">
        <div class="lc-detail-head">
          <span class="lc-detail-title">{{ stageDetail.stage_name }} · 门禁与产出物</span>
          <span class="lc-tip">计划 {{ stageDetail.plan_start || '—' }} ~ {{ stageDetail.plan_end || '—' }}</span>
          <span class="lc-tip">检查项结论取自系统记录，尚未接入数据的检查项一律记为“未接入”，不算通过</span>
          <div class="lc-actions">
            <!-- 阶段计划是承诺的一部分，改完后端自动冻结新基线，改期洗不掉逾期 -->
            <el-button v-if="canManage" size="small" plain @click="openStagePlan">调整计划</el-button>
            <el-button v-if="canSubmitDlv" size="small" type="primary" plain @click="openDlvForm">登记产出物</el-button>
          </div>
        </div>

        <div class="lc-gates">
          <div v-for="g in stageDetail.gates" :key="g.gate_id" class="lc-gate">
            <div class="lc-gate-head">
              <span class="lc-gate-name">{{ g.gate_name }}</span>
              <span class="lc-tag" :class="'lc-tag-' + lcKey(g.status)">{{ gateLabel(g.status) }}</span>
            </div>
            <el-table :data="g.checks" size="small" border class="lc-table">
              <el-table-column prop="check_name" label="检查项" min-width="170" />
              <el-table-column label="要求" width="72" align="center">
                <template #default="{ row }"><span :class="{ 'lc-req': row.required === 1 }">{{ row.required === 1 ? '必过' : '可放行' }}</span></template>
              </el-table-column>
              <el-table-column label="结果" width="80" align="center">
                <template #default="{ row }"><span class="lc-tag" :class="'lc-tag-' + lcKey(row.result)">{{ checkLabel(row.result) }}</span></template>
              </el-table-column>
              <el-table-column label="系统取证" min-width="220">
                <template #default="{ row }"><span class="lc-evidence">{{ row.evidence || '-' }}</span></template>
              </el-table-column>
            </el-table>
          </div>
        </div>

        <div class="lc-sub-title">本阶段业务对象<span class="lc-sub-tip">门禁结论就是拿下面这些记录算出来的</span></div>
        <div class="lc-objs">
          <div v-for="g in stageObjects" :key="g.key" class="lc-obj">
            <div class="lc-obj-head">
              <span class="lc-obj-title">{{ g.title }}</span>
              <div class="lc-obj-acts">
                <el-button v-if="g.link && !g.count" link type="primary" size="small" @click="goLink(g.link)">去登记</el-button>
                <span class="lc-obj-count">{{ g.count }}</span>
              </div>
            </div>
            <template v-if="g.count">
              <div v-for="r in g.rows" :key="r.id"
                   class="lc-obj-row" :class="{ 'is-link': r.link }" @click="goObject(r)">
                <span class="lc-tag" :class="'lc-tag-' + r.statusKey">{{ r.statusText }}</span>
                <span class="lc-obj-name" :title="r.name">{{ r.name }}</span>
                <span class="lc-obj-meta">{{ r.meta }}</span>
                <span v-if="r.link" class="lc-obj-go">进入</span>
              </div>
            </template>
            <div v-else class="lc-obj-empty">{{ g.empty }}</div>
          </div>
        </div>

        <div class="lc-sub-title">产出物清单（建议 {{ stageDetail.suggestedDeliverables.length }} 项）</div>
        <el-table :data="stageDetail.deliverables" size="small" border class="lc-table">
          <el-table-column prop="name" label="产出物" min-width="180" />
          <el-table-column prop="deliverable_type" label="类型" width="100" />
          <el-table-column label="责任人" width="90">
            <template #default="{ row }">{{ row.owner_name || '-' }}</template>
          </el-table-column>
          <el-table-column label="状态" width="80" align="center">
            <template #default="{ row }"><span class="lc-tag" :class="'lc-tag-' + lcKey(row.status)">{{ dlvStatusLabel(row.status) }}</span></template>
          </el-table-column>
          <el-table-column label="附件" min-width="150">
            <template #default="{ row }">
              <el-link v-if="row.file_id" type="primary" :underline="false" @click="previewFile(row.file_id)">{{ row.file_name || '查看附件' }}</el-link>
              <span v-else class="lc-none">无</span>
            </template>
          </el-table-column>
          <el-table-column v-if="canManage || canSubmitDlv || canApproveDlv" label="操作" width="170" fixed="right">
            <template #default="{ row }">
              <el-button v-if="canSubmitDlv && row.status === 'DRAFT'" link type="primary" size="small" @click="doSubmitDlv(row)">提交</el-button>
              <template v-if="canApproveDlv && row.status === 'SUBMITTED'">
                <el-button link type="success" size="small" @click="doApproveDlv(row, true)">通过</el-button>
                <el-button link type="danger" size="small" @click="doApproveDlv(row, false)">驳回</el-button>
              </template>
              <el-button v-if="canManage" link type="danger" size="small" @click="doRemoveDlv(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div v-if="!stageDetail.deliverables.length" class="lc-empty">该阶段尚未登记产出物</div>
      </div>
    </div>

    <el-descriptions :column="3" border class="detail-card">
      <el-descriptions-item label="项目编号">{{ d.project_code }}</el-descriptions-item>
      <el-descriptions-item label="项目名称">{{ d.project_name }}</el-descriptions-item>
      <el-descriptions-item label="项目状态">{{ statusLabel(d.status) }}</el-descriptions-item>
      <el-descriptions-item label="项目分类">{{ typeLabel(d.project_type) }}</el-descriptions-item>
      <el-descriptions-item label="项目经理">{{ d.manager_name || '-' }}</el-descriptions-item>
      <el-descriptions-item label="所属部门">{{ d.team_name || '-' }}</el-descriptions-item>
      <el-descriptions-item label="计划开始">{{ d.plan_start_date || '-' }}</el-descriptions-item>
      <el-descriptions-item label="计划结束">
        <span :class="{ 'rdm-danger': d.overdue }">{{ d.plan_end_date || '-' }}</span>
      </el-descriptions-item>
      <el-descriptions-item label="项目进度">{{ d.progressPercent || 0 }}%</el-descriptions-item>
      <el-descriptions-item label="预算金额(元)">{{ d.costVisible || true ? money(d.target_cost_total) : '-' }}</el-descriptions-item>
      <el-descriptions-item label="实际成本(元)">{{ d.costVisible ? money(d.actualCost) : '-' }}</el-descriptions-item>
      <el-descriptions-item label="对方单位">{{ d.owner_name || '-' }}</el-descriptions-item>
      <el-descriptions-item label="项目描述" :span="3">{{ d.description || '-' }}</el-descriptions-item>
      <el-descriptions-item label="创建时间" :span="3">{{ (d.create_time || '').replace('T', ' ').slice(0, 19) || '-' }}</el-descriptions-item>
    </el-descriptions>

    <!-- 挂起项目：只有状态没人知道为什么停、什么条件能恢复，这就成了烂尾 -->
    <div v-if="d.status === 'SUSPENDED'" class="suspend-card">
      <div class="suspend-head">
        <span class="suspend-title">项目已挂起</span>
        <span class="suspend-tip">挂起是处置手段，不是不管了——四要素缺一项就是没人认领的僵尸项目</span>
        <el-button v-if="canManage" size="small" plain @click="openSuspend">编辑挂起信息</el-button>
      </div>
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item label="挂起时间">{{ (d.suspend_at || '').replace('T', ' ').slice(0, 16) || '—' }}</el-descriptions-item>
        <el-descriptions-item label="责任人">{{ d.suspend_owner_name || '—' }}</el-descriptions-item>
        <el-descriptions-item label="搁置成本(元)">
          <span class="rdm-danger">{{ d.suspend_cost != null ? money(d.suspend_cost) : '—' }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="要素完整度">
          <el-tag v-if="d.suspend_reason && d.resume_condition && d.suspend_owner_id && d.suspend_cost != null"
                  size="small" type="success" effect="plain">四要素齐全</el-tag>
          <el-tag v-else size="small" type="warning" effect="plain">有要素缺失</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="挂起原因" :span="2">{{ d.suspend_reason || '未填写' }}</el-descriptions-item>
        <el-descriptions-item label="恢复条件" :span="2">{{ d.resume_condition || '未填写' }}</el-descriptions-item>
      </el-descriptions>
    </div>

    <!-- 完工口径：任务标 100% 要不要产出物证据（纯事务性项目可关） -->
    <div class="need-dlv-bar">
      <span class="ndb-label">任务完成需产出物审批通过</span>
      <el-switch v-model="needDlv" @change="saveNeedDlv" />
      <span class="ndb-tip">{{ needDlv
        ? '任务标 100% 前，必须缺陷全部闭环且有一件产出物审批通过'
        : '任务可不带产出物标 100%（纯事务性项目适用）' }}</span>
    </div>

    <el-tabs v-model="tab" class="detail-tabs" @tab-change="onTab">
      <!-- 任务管理 (WBS) —— 只读查看, 新增/编辑/删除等操作请到 任务管理->项目任务 -->
      <el-tab-pane label="任务管理" name="tasks">
        <div class="wbs-head">
          <span class="wbs-title">任务计划 (WBS)</span>
          <!-- 上面生命周期时间轴点到哪个阶段，这里就显示哪个阶段的任务 -->
          <el-tag v-if="taskStageName" size="small" effect="light">当前阶段：{{ taskStageName }}</el-tag>
          <el-button v-if="taskStageName" link type="primary" size="small" @click="showAllTasks">查看全部</el-button>
          <span class="tab-tip" style="margin-bottom: 0;">父任务进度 = 子任务按工时加权汇总（不可手改）；标 100% 需缺陷闭环 + 产出物已审批</span>
          <!-- 建任务的唯一入口：定阶段、挂需求、选负责人都在这个弹窗里一次做完 -->
          <el-button v-if="canManage" type="primary" size="small" @click="openTaskForm(null)">发布任务</el-button>
        </div>
        <el-table :data="tasks" row-key="task_id" :tree-props="{ children: 'children' }" class="wbs-table"
                  :header-cell-style="tableHeaderStyle"
                  :cell-style="tableCellStyle">
          <el-table-column prop="task_name" label="任务名称" min-width="200">
            <template #default="{ row }">
              <span class="wbs-name" :class="{ 'wbs-stage': row.task_type === 'STAGE' }">{{ row.task_name }}</span>
            </template>
          </el-table-column>
          <el-table-column label="任务类型" min-width="105">
            <template #default="{ row }">
              <el-tag size="small" effect="light"
                      :type="{ STAGE: 'primary', TASK: 'info', MILESTONE: 'success' }[row.task_type] || 'info'">
                {{ { STAGE: '阶段', TASK: '普通任务', MILESTONE: '里程碑任务' }[row.task_type] || row.task_type }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="优先级" min-width="70">
            <template #default="{ row }">
              <el-tag size="small" effect="light" :type="{ HIGH: 'danger', MEDIUM: 'warning', LOW: 'info' }[row.priority] || 'warning'">
                {{ { HIGH: '高', MEDIUM: '中', LOW: '低' }[row.priority] || '中' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" min-width="90">
            <template #default="{ row }">
              <el-tag v-if="taskOverdue(row)" size="small" type="danger" effect="light">已逾期</el-tag>
              <el-tag v-else size="small" effect="light" :type="{ NOT_STARTED: 'info', IN_PROGRESS: 'primary', DOING: 'primary', DONE: 'success' }[row.status] || 'info'">
                {{ { NOT_STARTED: '待开始', IN_PROGRESS: '进行中', DOING: '进行中', DONE: '已完成' }[row.status] || row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="进度" min-width="80">
            <template #default="{ row }">{{ fmtProgress(row.progress) }}</template>
          </el-table-column>
          <el-table-column label="关联需求" min-width="150">
            <template #default="{ row }">
              <span v-if="row.requirement_title" class="wbs-req">{{ row.req_code || '' }} {{ row.requirement_title }}</span>
              <span v-else style="color:#c0c4cc">—</span>
            </template>
          </el-table-column>
          <el-table-column label="负责人" min-width="100">
            <template #default="{ row }">{{ row.owner_name || '-' }}</template>
          </el-table-column>
          <el-table-column label="计划开始" min-width="105">
            <template #default="{ row }">{{ row.plan_start || '-' }}</template>
          </el-table-column>
          <el-table-column label="计划结束" min-width="105">
            <template #default="{ row }">
              <span :class="{ 'rdm-danger': taskOverdue(row) }">{{ row.plan_end || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column v-if="canManage" label="操作" width="190" fixed="right" class-name="op-col">
            <template #default="{ row }">
              <template v-if="canManage">
                <el-button link type="primary" size="small" @click="openTaskForm(null, 'TASK', row.task_id)">加子任务</el-button>
                <el-button link type="primary" size="small" @click="openTaskForm(row)">编辑</el-button>
                <el-button link type="danger" size="small" @click="removeTask(row)">删除</el-button>
              </template>
            </template>
          </el-table-column>
        </el-table>
        <div v-if="!tasks.length" class="lc-empty">
          {{ taskStageName ? `「${taskStageName}」阶段暂无任务；新增/编辑任务时选择“所属阶段”即可归入` : '该项目暂无任务' }}
        </div>
      </el-tab-pane>

      <!-- 看板 -->
      <el-tab-pane label="看板" name="board">
        <div class="board-cards">
          <div class="board-card"><div class="num">{{ flatTasks.length }}</div><div class="lbl">任务总数</div></div>
          <div class="board-card"><div class="num warn">{{ cnt('IN_PROGRESS') }}</div><div class="lbl">进行中</div></div>
          <div class="board-card"><div class="num ok">{{ cnt('DONE') }}</div><div class="lbl">已完成</div></div>
          <div class="board-card"><div class="num bad">{{ flatTasks.filter(taskOverdue).length }}</div><div class="lbl">已逾期</div></div>
          <div class="board-card"><div class="num bad">{{ openIssues }}</div><div class="lbl">未解决风险/问题</div></div>
          <div class="board-card"><div class="num">{{ totalHours30 }}</div><div class="lbl">近30天工时(h)</div></div>
        </div>
        <el-descriptions :column="2" border style="margin-top: 12px">
          <el-descriptions-item label="项目进度">
            <el-progress :percentage="Number(d.progressPercent || 0)" :stroke-width="12" style="width: 260px" />
          </el-descriptions-item>
          <el-descriptions-item label="预算执行率">
            <el-progress :percentage="budgetExec" :stroke-width="12" :status="budgetExec > 100 ? 'exception' : ''" style="width: 260px" />
          </el-descriptions-item>
        </el-descriptions>
      </el-tab-pane>

      <!-- 阶段/迭代 -->
      <el-tab-pane label="Sprint/迭代" name="sprint">
        <div class="sprint-list">
          <div v-for="s in stages" :key="s.task_id" class="sprint-card">
            <div class="sprint-head">
              <b>{{ s.task_name }}</b>
              <el-tag size="small" :type="{ NOT_STARTED: 'info', IN_PROGRESS: 'primary', DONE: 'success' }[s.status]" effect="light">
                {{ { NOT_STARTED: '未开始', IN_PROGRESS: '进行中', DONE: '已完成' }[s.status] }}
              </el-tag>
            </div>
            <el-progress :percentage="Number(s.progress || 0)" :stroke-width="10" />
            <div class="sprint-meta">{{ s.plan_start }} ~ {{ s.plan_end }} · 负责人 {{ s.owner_name || '-' }}</div>
            <div class="sprint-meta">子任务 {{ (s.children || []).length }} 个</div>
          </div>
          <el-empty v-if="!stages.length" description="暂无阶段" :image-size="80" />
        </div>
      </el-tab-pane>

      <!-- 甘特图 -->
      <el-tab-pane label="甘特图" name="gantt">
        <div class="gantt" v-if="flatTasks.length">
          <div class="gantt-axis">
            <span v-for="m in ganttTicks" :key="m.label" class="tick" :style="{ left: m.pct + '%' }">{{ m.label }}</span>
          </div>
          <div v-for="row in flatTasks" :key="row.task_id" class="gantt-row">
            <div class="gantt-name" :style="{ paddingLeft: row.task_type === 'TASK' ? '20px' : '0' }">
              {{ row.task_type === 'MILESTONE' ? '◆ ' : '' }}{{ row.task_name }}
            </div>
            <div class="gantt-track">
              <div v-if="row.task_type === 'MILESTONE'" class="gantt-milestone" :style="ganttStyle(row)" />
              <div v-else class="gantt-bar" :class="{ done: row.status === 'DONE', overdue: taskOverdue(row) }" :style="ganttStyle(row)">
                <span class="gantt-pct">{{ Number(row.progress || 0) }}%</span>
              </div>
            </div>
          </div>
        </div>
        <el-empty v-else description="暂无任务" :image-size="80" />
      </el-tab-pane>

      <!-- 项目成员 -->
      <el-tab-pane label="项目成员" name="members">
        <div class="tab-toolbar">
          <el-select v-model="memberForm.userId" filterable clearable placeholder="选择成员" style="width: 220px" size="small">
            <el-option-group v-for="g in groupedUsers" :key="g.dept" :label="g.dept">
              <el-option v-for="u in g.users" :key="u.id" :label="u.name" :value="u.id">
                <span>{{ u.name }}</span><span class="opt-dept">{{ u.dept }}</span>
              </el-option>
            </el-option-group>
          </el-select>
          <el-select v-model="memberForm.roleCode" size="small" style="width: 150px">
            <el-option label="项目经理" value="PROJECT_MANAGER" />
            <el-option label="项目总工" value="CHIEF_ENGINEER" />
            <el-option label="商务主管" value="COMMERCIAL" />
            <el-option label="施工员" value="SUPERVISOR" />
            <el-option label="资料员" value="DOC_KEEPER" />
            <el-option label="普通成员" value="WORKER" />
          </el-select>
          <el-button v-if="canManage" type="primary" size="small" @click="addMember">添加成员</el-button>
        </div>
        <el-table :data="d.members || []" border size="small">
          <el-table-column prop="user_realname" label="姓名" width="110" />
          <el-table-column prop="dept_name" label="所属小组" width="140" />
          <el-table-column prop="position_name" label="职位" width="150" />
          <el-table-column prop="role_code" label="项目角色" min-width="140" />
          <el-table-column v-if="canManage" label="操作" width="90">
            <template #default="{ row }">
              <el-button v-if="canManage" link type="danger" size="small" @click="removeMember(row)">移除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 里程碑 -->
      <el-tab-pane label="里程碑" name="milestones">
        <div class="tab-toolbar">
          <el-button v-if="canManage" type="primary" size="small" @click="openMilestoneForm">新增里程碑</el-button>
        </div>
        <el-table :data="milestones" border size="small">
          <el-table-column prop="task_name" label="里程碑" min-width="180" />
          <el-table-column label="状态" width="95" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="{ NOT_STARTED: 'info', IN_PROGRESS: 'primary', DONE: 'success' }[row.status]" effect="light">
                {{ { NOT_STARTED: '待达成', IN_PROGRESS: '进行中', DONE: '已达成' }[row.status] || row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="owner_name" label="责任人" width="100" />
          <el-table-column prop="plan_end" label="目标日期" width="110" />
          <el-table-column prop="description" label="说明" min-width="180" show-overflow-tooltip />
          <el-table-column v-if="canManage" label="操作" width="110">
            <template #default="{ row }">
              <el-button v-if="canManage" link type="success" size="small" :disabled="row.status === 'DONE'" @click="reachMilestone(row)">达成</el-button>
              <el-button v-if="canManage" link type="danger" size="small" @click="removeTask(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 工时记录 -->
      <el-tab-pane label="工时记录" name="worklogs">
        <div class="tab-toolbar">
          <el-button v-if="canManage" type="primary" size="small" @click="worklogVisible = true">填报工时</el-button>
          <span class="tab-tip">工时同时作为资源负载统计来源</span>
        </div>
        <el-table :data="worklogs" border size="small">
          <el-table-column prop="user_realname" label="填报人" width="100" />
          <el-table-column prop="task_name" label="关联任务" min-width="160" show-overflow-tooltip>
            <template #default="{ row }">{{ row.task_name || '-' }}</template>
          </el-table-column>
          <el-table-column prop="work_date" label="日期" width="105" />
          <el-table-column label="工时(h)" width="85" align="right">
            <template #default="{ row }">{{ row.hours }}</template>
          </el-table-column>
          <el-table-column prop="content" label="工作内容" min-width="220" show-overflow-tooltip />
          <el-table-column v-if="canManage" label="操作" width="80">
            <template #default="{ row }">
              <el-button v-if="canManage" link type="danger" size="small" @click="removeWorklog(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 资源负载 -->
      <el-tab-pane label="资源负载" name="workload">
        <el-table :data="workload" border size="small">
          <el-table-column prop="user_realname" label="成员" width="110" />
          <el-table-column prop="dept_name" label="所属小组" width="140" />
          <el-table-column label="近30天工时(h)" width="130" align="right">
            <template #default="{ row }">{{ Number(row.total_hours).toFixed(1) }}</template>
          </el-table-column>
          <el-table-column prop="entry_count" label="填报次数" width="100" align="right" />
          <el-table-column label="负载" min-width="220">
            <template #default="{ row }">
              <el-progress :percentage="Math.min(100, Math.round(Number(row.total_hours) / 160 * 100))"
                           :stroke-width="10" :status="Number(row.total_hours) > 176 ? 'exception' : ''" />
            </template>
          </el-table-column>
          <el-table-column prop="last_work_date" label="最近填报" width="110" />
        </el-table>
        <div class="tab-tip" style="margin-top: 8px">负载 = 近30天工时 / 160h 标准月工时，&gt;110% 标红</div>
      </el-tab-pane>

      <!-- 预算/成本 -->
      <el-tab-pane label="预算/成本" name="budget">
        <div class="tab-toolbar">
          <el-button v-if="canBudgetWrite" type="primary" size="small" @click="openBudgetForm">编制/调整预算</el-button>
          <el-button v-if="canCostWrite" size="small" @click="doAccrue">归集工时成本</el-button>
          <el-button size="small" @click="$router.push('/rdm/cost')">成本中心</el-button>
        </div>
        <el-table :data="d.budget || []" border size="small">
          <el-table-column prop="subject_name" label="成本科目" width="150" />
          <el-table-column label="项目预算(元)" width="130" align="right">
            <template #default="{ row }">{{ money(row.amount) }}</template>
          </el-table-column>
          <el-table-column label="实际发生(元)" width="130" align="right">
            <template #default="{ row }">{{ money(row.actual_amount) }}</template>
          </el-table-column>
          <el-table-column label="偏差(元)" width="120" align="right">
            <template #default="{ row }">
              <span :class="Number(row.amount) - Number(row.actual_amount) < 0 ? 'rdm-danger' : 'rdm-success'">
                {{ money(Number(row.amount) - Number(row.actual_amount)) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="执行率" min-width="180">
            <template #default="{ row }">
              <el-progress :percentage="Math.min(execRate(row), 100)" :stroke-width="10"
                           :status="execRate(row) > 100 ? 'exception' : execRate(row) > 90 ? 'warning' : ''"
                           :format="() => execRate(row) + '%'" />
            </template>
          </el-table-column>
          <el-table-column label="版本" width="70" align="center">
            <template #default="{ row }"><el-tag size="small" effect="plain">v{{ row.version || 1 }}</el-tag></template>
          </el-table-column>
        </el-table>
        <div class="tab-tip" style="margin-top: 8px">
          预算编在一级科目时，实际发生额自动汇总下级科目；工时成本 = 工时 × 生效费率，已归集的历史成本不随费率调整变化，需重算只能红冲后重新归集。
        </div>

        <el-dialog v-model="budgetDialog" title="编制 / 调整目标成本" width="640px" append-to-body>
          <el-table :data="budgetForm.items" size="small" border max-height="420">
            <el-table-column prop="label" label="成本科目" min-width="200" />
            <el-table-column label="预算金额(元)" width="190">
              <template #default="{ row }">
                <el-input-number v-model="row.amount" :min="0" :controls="false" style="width: 100%" />
              </template>
            </el-table-column>
          </el-table>
          <el-form label-width="90px" style="margin-top: 12px">
            <el-form-item label="调整原因">
              <el-input v-model="budgetForm.changeReason" placeholder="首次编制可留空；调整请写明原因" />
            </el-form-item>
            <el-form-item label="预算合计">
              <b>{{ money(budgetTotal) }}</b>
              <span class="tab-tip" style="margin-left: 12px">保存后同步项目目标成本</span>
            </el-form-item>
          </el-form>
          <template #footer>
            <el-button @click="budgetDialog = false">取消</el-button>
            <el-button type="primary" :loading="budgetSaving" @click="saveBudget">保存</el-button>
          </template>
        </el-dialog>
      </el-tab-pane>

      <!-- 盈亏分析 -->
      <el-tab-pane label="盈亏分析" name="profit">
        <template v-if="d.costVisible">
          <el-descriptions :column="3" border class="detail-card">
            <el-descriptions-item label="合同额(元)">{{ money(d.contract_amount) }}</el-descriptions-item>
            <el-descriptions-item label="预计收入(元)">{{ money(d.income) }}</el-descriptions-item>
            <el-descriptions-item label="项目预算(元)">{{ money(d.target_cost_total) }}</el-descriptions-item>
            <el-descriptions-item label="实际成本(元)">{{ money(d.actualCost) }}</el-descriptions-item>
            <el-descriptions-item label="毛利(元)">
              <span :class="Number(d.grossProfit) < 0 ? 'rdm-danger' : 'rdm-success'">{{ money(d.grossProfit) }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="已收款(元)">{{ money(d.receivedAmount) }}</el-descriptions-item>
            <el-descriptions-item label="已付款(元)">{{ money(d.paidAmount) }}</el-descriptions-item>
            <el-descriptions-item label="应收款(元)" :span="2">{{ money(d.receivableAmount) }}</el-descriptions-item>
          </el-descriptions>
          <h4 class="block-title">成本构成</h4>
          <el-table :data="d.costBySubject || []" border size="small">
            <el-table-column prop="subject_name" label="科目" width="150" />
            <el-table-column label="金额(元)" align="right">
              <template #default="{ row }">{{ money(row.amount) }}</template>
            </el-table-column>
          </el-table>
        </template>
        <el-empty v-else description="无成本查看权限 (pm:cost:read)" :image-size="80" />
      </el-tab-pane>

      <!-- 风险/问题 -->
      <el-tab-pane label="风险/问题" name="issues">
        <div class="tab-toolbar">
          <el-button v-if="canManage" type="primary" size="small" @click="openIssueForm()">登记风险/问题</el-button>
        </div>
        <el-table :data="issues" border size="small">
          <el-table-column label="类型" width="80" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="row.issue_type === 'RISK' ? 'warning' : 'danger'" effect="light">
                {{ row.issue_type === 'RISK' ? '风险' : '问题' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="title" label="标题" min-width="220" show-overflow-tooltip />
          <el-table-column label="级别" width="70" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="{ HIGH: 'danger', MEDIUM: 'warning', LOW: 'info' }[row.level]" effect="light">
                {{ { HIGH: '高', MEDIUM: '中', LOW: '低' }[row.level] }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="{ OPEN: 'danger', HANDLING: 'primary', RESOLVED: 'success' }[row.status]" effect="light">
                {{ { OPEN: '待处理', HANDLING: '处理中', RESOLVED: '已解决' }[row.status] }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="owner_name" label="责任人" width="90" />
          <el-table-column prop="plan_resolve_date" label="计划解决" width="105" />
          <el-table-column v-if="canManage" label="操作" width="140">
            <template #default="{ row }">
              <el-button v-if="canManage && row.status !== 'RESOLVED'" link type="success" size="small" @click="resolveIssue(row)">解决</el-button>
              <el-button v-if="canManage" link type="primary" size="small" @click="openIssueForm(row)">编辑</el-button>
              <el-button v-if="canManage" link type="danger" size="small" @click="deleteIssue(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 项目文档 -->
      <el-tab-pane label="项目文档" name="docs">
        <div class="tab-toolbar">
          <el-button v-if="canManage" type="primary" size="small" @click="docVisible = true">登记文档</el-button>
        </div>
        <el-table :data="docs" border size="small">
          <el-table-column prop="doc_name" label="文档名称" min-width="220" />
          <el-table-column label="分类" width="90" align="center">
            <template #default="{ row }">{{ { PLAN: '方案', DRAWING: '图纸', REPORT: '报告', CONTRACT: '合同', OTHER: '其他' }[row.category] || row.category }}</template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="180" show-overflow-tooltip />
          <el-table-column prop="create_name" label="登记人" width="100" />
          <el-table-column v-if="canManage" label="操作" width="80">
            <template #default="{ row }">
              <el-button v-if="canManage" link type="danger" size="small" @click="deleteDoc(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 验收交付 -->
      <el-tab-pane label="验收交付" name="acceptances">
        <div class="tab-toolbar">
          <el-button v-if="canManage" type="primary" size="small" @click="openAcceptForm()">登记验收</el-button>
        </div>
        <el-table :data="acceptances" border size="small">
          <el-table-column prop="name" label="验收事项" min-width="200" />
          <el-table-column label="类别" width="90" align="center">
            <template #default="{ row }">{{ { STAGE: '分部验收', COMPLETION: '竣工验收', DELIVERY: '交付' }[row.category] || row.category }}</template>
          </el-table-column>
          <el-table-column prop="accept_date" label="验收日期" width="105" />
          <el-table-column label="结果" width="110" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="{ PENDING: 'info', PASS: 'success', CONDITIONAL: 'warning', FAIL: 'danger' }[row.result]" effect="light">
                {{ { PENDING: '待验收', PASS: '通过', CONDITIONAL: '整改后通过', FAIL: '不通过' }[row.result] }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="participants" label="参与单位" min-width="160" show-overflow-tooltip />
          <el-table-column v-if="canManage" label="操作" width="150">
            <template #default="{ row }">
              <el-button v-if="canManage && row.result === 'PENDING'" link type="success" size="small" @click="acceptPass(row)">通过</el-button>
              <el-button v-if="canManage" link type="primary" size="small" @click="openAcceptForm(row)">编辑</el-button>
              <el-button v-if="canManage" link type="danger" size="small" @click="deleteAccept(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 复盘报告 -->
      <el-tab-pane label="复盘报告" name="review">
        <el-form :model="reviewForm" label-width="90px" style="max-width: 720px">
          <el-form-item label="整体总结"><el-input v-model="reviewForm.summary" type="textarea" :rows="3" /></el-form-item>
          <el-form-item label="盈利复盘"><el-input v-model="reviewForm.profitReview" type="textarea" :rows="3" /></el-form-item>
          <el-form-item label="经验教训"><el-input v-model="reviewForm.lessons" type="textarea" :rows="3" /></el-form-item>
          <el-form-item label="改进措施"><el-input v-model="reviewForm.improvement" type="textarea" :rows="3" /></el-form-item>
          <el-form-item label="项目评级">
            <el-rate v-model="reviewForm.rating" :max="5" />
          </el-form-item>
          <el-form-item>
            <el-button v-if="canManage" type="primary" @click="saveReview">保存复盘</el-button>
          </el-form-item>
        </el-form>
      </el-tab-pane>

      <!-- 项目动态 -->
      <el-tab-pane label="项目动态" name="logs">
        <el-timeline class="log-timeline">
          <el-timeline-item v-for="l in logs" :key="l.log_id" :timestamp="l.create_time" placement="top">
            <b>{{ l.create_name || '系统' }}</b>　{{ l.detail }}
          </el-timeline-item>
        </el-timeline>
        <el-empty v-if="!logs.length" description="暂无动态" :image-size="80" />
      </el-tab-pane>

      <!-- 关联合同 -->
      <el-tab-pane label="关联合同" name="contracts">
        <el-table :data="contracts" border size="small">
          <el-table-column prop="contract_code" label="合同编号" width="130" />
          <el-table-column prop="contract_name" label="合同名称" min-width="180" show-overflow-tooltip />
          <el-table-column prop="contract_type" label="类型" width="100">
            <template #default="{ row }">{{ { SOFTWARE: '软件开发合同', SALE: '产品销售合同', MAINTENANCE: '运维服务合同', OUTSOURCE: '外包采购合同' }[row.contract_type] || row.contract_type }}</template>
          </el-table-column>
          <el-table-column prop="partner_name" label="对方单位" min-width="150" />
          <el-table-column label="金额(元)" width="130" align="right">
            <template #default="{ row }">{{ money(row.amount) }}</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="95">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status === 'APPROVED' ? 'success' : 'primary'" effect="light">
                {{ { DRAFT: '草稿', APPROVING: '审批中', APPROVED: '已生效', REJECTED: '已驳回' }[row.status] || row.status }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- 任务表单 -->
    <el-dialog v-model="taskFormVisible" :title="taskForm.taskId ? '编辑任务' : '新增任务'" width="520px">
      <el-form :model="taskForm" label-width="90px">
        <el-form-item label="任务名称"><el-input v-model="taskForm.taskName" /></el-form-item>
        <el-form-item label="父级任务">
          <el-select v-model="taskForm.parentId" clearable style="width: 100%">
            <el-option v-for="s in stageOptions" :key="s.task_id" :label="s.task_name" :value="s.task_id" />
          </el-select>
        </el-form-item>
        <!-- 建任务就定阶段：后面交产出物、算阶段进度、过门禁都靠这层归属，留到事后补只会留一片"未归属" -->
        <el-form-item label="所属阶段">
          <el-select v-model="taskForm.stageId" clearable placeholder="选阶段（产出物会进该阶段清单）" style="width: 100%">
            <el-option v-for="s in lifeStages" :key="s.stage_id" :label="s.stage_name" :value="s.stage_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-radio-group v-model="taskForm.priority">
            <el-radio value="HIGH">高</el-radio><el-radio value="MEDIUM">中</el-radio><el-radio value="LOW">低</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="taskForm.status" style="width: 100%">
            <el-option label="待开始" value="NOT_STARTED" />
            <el-option label="进行中" value="IN_PROGRESS" />
            <el-option label="已完成" value="DONE" />
          </el-select>
        </el-form-item>
        <el-form-item label="关联需求">
          <el-select v-model="taskForm.requirementId" clearable filterable placeholder="挂到需求上（燃尽图会统计它）" style="width: 100%">
            <el-option v-for="r in requirementOptions" :key="r.requirement_id" :label="`${r.req_code} ${r.title}`" :value="r.requirement_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="进度(%)"><el-input-number v-model="taskForm.progress" :min="0" :max="100" style="width: 100%" /></el-form-item>
        <el-form-item label="负责人">
          <el-select v-model="taskForm.ownerId" filterable clearable placeholder="按部门选择负责人" style="width: 100%">
            <el-option-group v-for="g in groupedUsers" :key="g.dept" :label="g.dept">
              <el-option v-for="u in g.users" :key="u.id" :label="u.name" :value="u.id">
                <span>{{ u.name }}</span><span class="opt-dept">{{ u.dept }}</span>
              </el-option>
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item label="计划工期">
          <el-date-picker v-model="taskForm.dateRange" type="daterange" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="说明"><el-input v-model="taskForm.description" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="taskFormVisible = false">取消</el-button>
        <el-button type="primary" @click="submitTask">确定</el-button>
      </template>
    </el-dialog>

    <!-- 风险/问题表单 -->
    <el-dialog v-model="issueFormVisible" :title="issueForm.issueId ? '编辑风险/问题' : '登记风险/问题'" width="520px">
      <el-form :model="issueForm" label-width="90px">
        <el-form-item label="类型">
          <el-radio-group v-model="issueForm.issueType">
            <el-radio value="ISSUE">问题</el-radio><el-radio value="RISK">风险</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="标题"><el-input v-model="issueForm.title" /></el-form-item>
        <el-form-item label="级别">
          <el-radio-group v-model="issueForm.level">
            <el-radio value="HIGH">高</el-radio><el-radio value="MEDIUM">中</el-radio><el-radio value="LOW">低</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="issueForm.status" style="width: 100%">
            <el-option label="待处理" value="OPEN" /><el-option label="处理中" value="HANDLING" /><el-option label="已解决" value="RESOLVED" />
          </el-select>
        </el-form-item>
        <el-form-item label="责任人">
          <el-select v-model="issueForm.ownerId" filterable clearable placeholder="按部门选择责任人" style="width: 100%">
            <el-option-group v-for="g in groupedUsers" :key="g.dept" :label="g.dept">
              <el-option v-for="u in g.users" :key="u.id" :label="u.name" :value="u.id">
                <span>{{ u.name }}</span><span class="opt-dept">{{ u.dept }}</span>
              </el-option>
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item label="计划解决"><el-date-picker v-model="issueForm.planResolveDate" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="描述"><el-input v-model="issueForm.description" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="issueFormVisible = false">取消</el-button>
        <el-button type="primary" @click="submitIssue">确定</el-button>
      </template>
    </el-dialog>

    <!-- 工时表单 -->
    <el-dialog v-model="worklogVisible" title="填报工时" width="480px">
      <el-form :model="worklogForm" label-width="90px">
        <el-form-item label="关联任务">
          <el-select v-model="worklogForm.taskId" clearable style="width: 100%">
            <el-option v-for="t in allTaskOptions" :key="t.task_id" :label="t.task_name" :value="t.task_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="日期"><el-date-picker v-model="worklogForm.workDate" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="工时(h)"><el-input-number v-model="worklogForm.hours" :min="0.5" :max="24" :step="0.5" style="width: 100%" /></el-form-item>
        <el-form-item label="工作内容"><el-input v-model="worklogForm.content" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="worklogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitWorklog">确定</el-button>
      </template>
    </el-dialog>

    <!-- 阶段计划：改完后端自动冻结新基线，逾期天数才不会跟着被改掉 -->
    <el-dialog v-model="stagePlanVisible" title="调整阶段计划" width="480px">
      <el-form :model="stagePlanForm" label-width="96px">
        <el-form-item label="阶段">{{ stageDetail.stage_name }}</el-form-item>
        <el-form-item label="计划开始" required>
          <el-date-picker v-model="stagePlanForm.planStart" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="计划结束" required>
          <el-date-picker v-model="stagePlanForm.planEnd" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="stagePlanVisible = false">取消</el-button>
        <el-button type="primary" @click="submitStagePlan">确定</el-button>
      </template>
    </el-dialog>

    <!-- 文档表单 -->
    <el-dialog v-model="dlvVisible" title="登记阶段产出物" width="520px">
      <el-form :model="dlvForm" label-width="92px">
        <el-form-item label="产出物名称" required>
          <el-input v-model="dlvForm.name" placeholder="如：协同办公平台需求规格说明书 V1.0" />
        </el-form-item>
        <el-form-item label="类型">
          <el-select v-model="dlvForm.deliverableType" style="width: 100%">
            <el-option v-for="o in dlvTypeOptions" :key="o.type" :label="o.name" :value="o.type" />
            <el-option label="其他" value="OTHER" />
          </el-select>
        </el-form-item>
        <el-form-item label="责任人">
          <el-select v-model="dlvForm.ownerId" filterable clearable placeholder="按部门选择责任人" style="width: 100%">
            <el-option-group v-for="g in groupedUsers" :key="g.dept" :label="g.dept">
              <el-option v-for="u in g.users" :key="u.id" :label="u.name" :value="u.id" />
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item label="附件">
          <el-upload :show-file-list="false" :http-request="uploadDlvFile" accept="*/*">
            <el-button size="small">选择文件</el-button>
          </el-upload>
          <span v-if="dlvFile" class="lc-file">
            {{ dlvFile.name }}
            <el-button link type="danger" size="small" @click="dlvFile = null">移除</el-button>
          </span>
          <span v-else class="lc-none">未选择（产出物可以只有结构化记录）</span>
        </el-form-item>
        <el-form-item label="说明"><el-input v-model="dlvForm.remark" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dlvVisible = false">取消</el-button>
        <el-button type="primary" @click="doAddDlv">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="docVisible" title="登记文档" width="480px">
      <el-form :model="docForm" label-width="90px">
        <el-form-item label="文档名称"><el-input v-model="docForm.docName" /></el-form-item>
        <el-form-item label="分类">
          <el-select v-model="docForm.category" style="width: 100%">
            <el-option label="方案" value="PLAN" /><el-option label="图纸" value="DRAWING" />
            <el-option label="报告" value="REPORT" /><el-option label="合同" value="CONTRACT" /><el-option label="其他" value="OTHER" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注"><el-input v-model="docForm.remark" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="docVisible = false">取消</el-button>
        <el-button type="primary" @click="submitDoc">确定</el-button>
      </template>
    </el-dialog>

    <!-- 验收表单 -->
    <el-dialog v-model="acceptFormVisible" :title="acceptForm.acceptId ? '编辑验收' : '登记验收'" width="520px">
      <el-form :model="acceptForm" label-width="90px">
        <el-form-item label="验收事项"><el-input v-model="acceptForm.name" /></el-form-item>
        <el-form-item label="类别">
          <el-select v-model="acceptForm.category" style="width: 100%">
            <el-option label="分部验收" value="STAGE" /><el-option label="竣工验收" value="COMPLETION" /><el-option label="交付" value="DELIVERY" />
          </el-select>
        </el-form-item>
        <el-form-item label="验收日期"><el-date-picker v-model="acceptForm.acceptDate" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="结果">
          <el-select v-model="acceptForm.result" style="width: 100%">
            <el-option label="待验收" value="PENDING" /><el-option label="通过" value="PASS" />
            <el-option label="整改后通过" value="CONDITIONAL" /><el-option label="不通过" value="FAIL" />
          </el-select>
        </el-form-item>
        <el-form-item label="参与单位"><el-input v-model="acceptForm.participants" /></el-form-item>
        <el-form-item label="备注"><el-input v-model="acceptForm.remark" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="acceptFormVisible = false">取消</el-button>
        <el-button type="primary" @click="submitAccept">确定</el-button>
      </template>
    </el-dialog>

    <!-- 延期申请：改基线必须走审批，通过才改计划并冻结新基线 -->
    <el-dialog v-model="delayDlg" title="项目延期申请" width="520px">
      <el-form label-width="96px">
        <el-form-item label="基线承诺">{{ d.baseline_end_date || d.plan_end_date }}</el-form-item>
        <el-form-item label="延期到" required>
          <el-date-picker v-model="delayForm.newEnd" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="延期原因" required>
          <el-input v-model="delayForm.reason" type="textarea" :rows="3"
                    placeholder="为什么必须延：需求变更、依赖延期、人力缺口…" />
        </el-form-item>
        <el-form-item label="影响说明">
          <el-input v-model="delayForm.impact" type="textarea" :rows="2"
                    placeholder="对客户、合同、其他项目的影响" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="delayDlg = false">取消</el-button>
        <el-button type="primary" @click="submitDelay">提交申请</el-button>
      </template>
    </el-dialog>

    <!-- 延期记录：改过几次、谁批的、批的什么意见 -->
    <el-drawer v-model="delayDrawer" size="880px" title="延期申请记录">
      <el-table :data="delayList" border stripe size="small">
        <el-table-column label="变更" min-width="180">
          <template #default="{ row }">
            <span class="suspend-tip">{{ row.old_end }}</span>
            <span> → </span><strong>{{ row.new_end }}</strong>
            <el-tag size="small" type="warning" effect="plain" style="margin-left: 6px">+{{ row.delay_days }} 天</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="reason" label="原因" min-width="180" show-overflow-tooltip />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.status === 'PENDING'" size="small" type="warning">待审批</el-tag>
            <el-tag v-else-if="row.status === 'APPROVED'" size="small" type="success">已通过</el-tag>
            <el-tag v-else size="small" type="danger">已驳回</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="申请人" width="110">
          <template #default="{ row }">{{ row.apply_name || '—' }}</template>
        </el-table-column>
        <el-table-column label="审批" width="160">
          <template #default="{ row }">
            <div v-if="row.approve_name">{{ row.approve_name }}</div>
            <div v-if="row.approve_note" class="suspend-tip">{{ row.approve_note }}</div>
            <span v-if="!row.approve_name" class="suspend-tip">—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <template v-if="row.status === 'PENDING'">
              <el-button link type="success" @click="approveDelay(row)">通过</el-button>
              <el-button link type="danger" @click="rejectDelay(row)">驳回</el-button>
            </template>
            <span v-else class="suspend-tip">—</span>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="没有延期申请记录" :image-size="70" />
        </template>
      </el-table>
    </el-drawer>

    <!-- 挂起信息：四要素 -->
    <el-dialog v-model="suspendDlg" title="挂起信息" width="560px">
      <el-form label-width="100px">
        <el-form-item label="挂起原因" required>
          <el-input v-model="suspendForm.suspendReason" type="textarea" :rows="3"
                    placeholder="为什么停：人力被抽调、门禁卡住、方案要重做…" />
        </el-form-item>
        <el-form-item label="恢复条件" required>
          <el-input v-model="suspendForm.resumeCondition" type="textarea" :rows="3"
                    placeholder="满足什么条件才能重启：人力回补至 6 人且设计门禁通过…" />
        </el-form-item>
        <el-form-item label="搁置成本(元)">
          <el-input-number v-model="suspendForm.suspendCost" :min="0" :precision="2" :step="10000"
                           controls-position="right" style="width: 100%" />
        </el-form-item>
        <el-form-item label="责任人">
          <span class="suspend-tip">提交后记为当前操作人，已有责任人保持不变</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="suspendDlg = false">取消</el-button>
        <el-button type="primary" @click="submitSuspend">确定</el-button>
      </template>
    </el-dialog>

    <!-- 立项原件 -->
    <el-drawer v-model="setupVisible" title="立项原件" size="55%">
      <el-descriptions :column="2" border>
        <el-descriptions-item label="立项编号">{{ setupDoc.setup_code }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ { DRAFT: '草稿', APPROVING: '审批中', APPROVED: '已通过', REJECTED: '已驳回' }[setupDoc.status] || setupDoc.status }}</el-descriptions-item>
        <el-descriptions-item label="项目名称">{{ setupDoc.project_name }}</el-descriptions-item>
        <el-descriptions-item label="项目类型">{{ setupDoc.project_type }}</el-descriptions-item>
        <el-descriptions-item label="合同额(元)">{{ money(setupDoc.contract_amount) }}</el-descriptions-item>
        <el-descriptions-item label="项目预算(元)">{{ money(setupDoc.target_cost_total) }}</el-descriptions-item>
        <el-descriptions-item label="计划开始">{{ setupDoc.plan_start_date || '-' }}</el-descriptions-item>
        <el-descriptions-item label="计划结束">{{ setupDoc.plan_end_date || '-' }}</el-descriptions-item>
        <el-descriptions-item label="项目描述" :span="2">{{ setupDoc.description || '-' }}</el-descriptions-item>
      </el-descriptions>
      <el-divider content-position="left">项目预算明细</el-divider>
      <el-table :data="setupDoc.budgetItems || []" border size="small">
        <el-table-column prop="subjectId" label="成本科目" width="150">
          <template #default="{ row }">{{ { 1:'人力成本', 5:'云资源费', 9:'软件与工具', 12:'外包服务费', 15:'其他费用' }[row.subjectId] || row.subjectId }}</template>
        </el-table-column>
        <el-table-column label="金额(元)" align="right">
          <template #default="{ row }">{{ money(row.amount) }}</template>
        </el-table-column>
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft } from '@element-plus/icons-vue'
import {
  pmsProjectDetailApi, pmsProjectStatusApi, pmsProjectUpdateApi, pmsProjectMembersApi, pmsMemberAddApi, pmsMemberRemoveApi,
  pmsTasksApi, pmsTaskAddApi, pmsTaskUpdateApi, pmsTaskDeleteApi,
  pmsMilestonesApi, pmsLogsApi, pmsContractsApi, pmsOptionsApi, pmsSetupDetailApi, rdmRequirementsApi,
  pmsWorklogsApi, pmsWorklogAddApi, pmsWorklogDeleteApi, pmsWorkloadApi,
  pmsIssuesApi, pmsIssueAddApi, pmsIssueUpdateApi, pmsIssueDeleteApi,
  pmsDocsApi, pmsDocAddApi, pmsDocDeleteApi,
  pmsProjAcceptancesApi, pmsProjAcceptanceAddApi, pmsProjAcceptanceUpdateApi, pmsProjAcceptanceDeleteApi,
  pmsReviewApi, pmsReviewSaveApi,
  rdmStageTimelineApi, rdmStageInitApi, rdmStageDetailApi, rdmStageObjectsApi, rdmStagePlanApi,
  rdmProjectSuspendApi,
  rdmDelayApplyApi, rdmDelayListApi, rdmDelayApproveApi, rdmDelayRejectApi,
  rdmDeliverableAddApi, rdmDeliverableSubmitApi, rdmDeliverableApproveApi, rdmDeliverableDeleteApi,
  pmsBudgetSaveApi, pmsSubjectsApi, costAccrueApi
} from '@/api/rdm'
import { workspaceUsersApi } from '@/api/system'
import { fileUploadApi, filePreviewUrl } from '@/api/file'
import { useSystemSettingsStore } from '@/stores/settings'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const projectId = Number(route.query.id)
const settingsStore = useSystemSettingsStore()

// WBS 表格的表头/单元格颜色跟着主题走，浅色主题保持原有观感
const isDarkTheme = computed(() => ['dark', 'midnight', 'glass'].includes(settingsStore.theme))
const tableHeaderStyle = computed(() => isDarkTheme.value
  ? { background: 'var(--oa-surface-muted)', color: 'var(--oa-text)', fontWeight: 500, height: '44px' }
  : { background: '#fafafa', color: '#333', fontWeight: 500, height: '44px' })
const tableCellStyle = computed(() => isDarkTheme.value
  ? { height: '44px', color: 'var(--oa-text)' }
  : { height: '44px', color: '#303133' })

const loading = ref(false)
const d = ref({})
/* 按钮显隐与后端 PermissionGuard 的权限码一一对应：
   rdm:project:write → 研发经理/项目经理（普通员工只有 read，进详情页即只读视角）；
   产出物的登记/提交走 rdm:deliverable:submit（普通成员可交产出物），
   审批走 rdm:deliverable:approve。后端各写接口本就按这些码校验，这里只负责不显示。 */
const userStore = useUserStore()
const canManage = computed(() => userStore.hasPermission('rdm:project:write'))
const canBudgetWrite = computed(() => userStore.hasPermission('rdm:budget:write'))
const canCostWrite = computed(() => userStore.hasPermission('rdm:cost:write'))
const canSubmitDlv = computed(() => userStore.hasPermission('rdm:deliverable:submit'))
const canApproveDlv = computed(() => userStore.hasPermission('rdm:deliverable:approve'))
const tab = ref('tasks')
const options = ref({})
const tasks = ref([])
const milestones = ref([])
const logs = ref([])
const contracts = ref([])
const worklogs = ref([])
const workload = ref([])
const issues = ref([])
const docs = ref([])
const acceptances = ref([])
const reviewForm = reactive({ summary: '', profitReview: '', lessons: '', improvement: '', rating: 0 })
const setupDoc = ref({})
const setupVisible = ref(false)

/* 生命周期：七阶段 / 门禁 / 产出物（只读渲染后端算好的结论） */
const lifeStages = ref([])
const lifeLoading = ref(false)
const activeStageId = ref(null)
/* 任务管理跟着生命周期走：时间轴点到哪个阶段，任务列表就换成那个阶段的（null = 全部） */
const taskStageFilter = ref(null)
const stageDetail = ref({})
const stageObjects = ref([])
const dlvVisible = ref(false)
const dlvFile = ref(null)
/* 阶段计划调整：日期一改就冻结新基线，避免改期把逾期洗掉 */
const stagePlanVisible = ref(false)
const stagePlanForm = reactive({ planStart: '', planEnd: '' })
/* 挂起四要素 */
const suspendDlg = ref(false)
const suspendForm = reactive({ suspendReason: '', resumeCondition: '', suspendCost: undefined })
/* 延期申请 */
const delayDlg = ref(false)
const delayDrawer = ref(false)
const delayList = ref([])
const delayForm = reactive({ newEnd: '', reason: '', impact: '' })
const dlvForm = reactive({ name: '', deliverableType: '', ownerId: null, remark: '' })
const dlvTypeOptions = ref([])

const memberForm = reactive({ userId: '', roleCode: 'WORKER' })
const taskFormVisible = ref(false)
const taskForm = reactive({ taskId: null, parentId: null, stageId: null, taskName: '', priority: 'MEDIUM', status: 'NOT_STARTED', progress: 0, ownerId: '', dateRange: [], description: '', requirementId: null })
const issueFormVisible = ref(false)
const issueForm = reactive({ issueId: null, issueType: 'ISSUE', title: '', level: 'MEDIUM', status: 'OPEN', ownerId: '', planResolveDate: '', description: '' })
const worklogVisible = ref(false)
const worklogForm = reactive({ taskId: null, workDate: '', hours: 8, content: '' })
const docVisible = ref(false)
const docForm = reactive({ docName: '', category: 'PLAN', remark: '' })
const acceptFormVisible = ref(false)
const acceptForm = reactive({ acceptId: null, name: '', category: 'STAGE', acceptDate: '', result: 'PENDING', participants: '', remark: '' })

const loaded = reactive({})
const money = (v) => (v === null || v === undefined || v === '') ? '-' : Number(v).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const statusLabel = (v) => (options.value.projectStatus || []).find(s => s.value === v)?.label || v
const statusType = (v) => ({ ACTIVE: 'success', SUSPENDED: 'warning', DONE: 'info', CLOSED: 'danger', ARCHIVED: 'info' }[v] || 'primary')
const typeLabel = (v) => (options.value.projectTypes || []).find(t => t.value === v)?.label || v
const execRate = (row) => Number(row.amount) > 0 ? Math.min(999, Math.round(Number(row.actual_amount) / Number(row.amount) * 100)) : 0
const taskOverdue = (row) => row.plan_end && row.status !== 'DONE' && new Date(row.plan_end) < new Date()

/* 进度文本: 整数不带小数, 非整数保留两位 (如 52.83%), 与 RuoYi 展示一致 */
const fmtProgress = (v) => {
  const n = Number(v || 0)
  return (Number.isInteger(n) ? n : Math.round(n * 100) / 100) + '%'
}

const flatTasks = computed(() => {
  const out = []
  for (const s of tasks.value) {
    out.push(s)
    for (const c of s.children || []) out.push(c)
  }
  return out
})
/* 当前过滤到的阶段名，任务管理标题条上展示 */
const taskStageName = computed(() =>
  (lifeStages.value.find(s => s.stage_id === taskStageFilter.value) || {}).stage_name || '')
const stages = computed(() => tasks.value.filter(t => t.task_type === 'STAGE'))
const stageOptions = computed(() => stages.value)
const allTaskOptions = computed(() => flatTasks.value.filter(t => t.task_type !== 'MILESTONE'))
const cnt = (st) => flatTasks.value.filter(t => t.status === st).length
const openIssues = computed(() => issues.value.filter(i => i.status !== 'RESOLVED').length)
const totalHours30 = computed(() => workload.value.reduce((s, w) => s + Number(w.total_hours || 0), 0).toFixed(1))
const budgetExec = computed(() => {
  const budget = Number(d.value.budgetTotal || 0), actual = Number(d.value.actualCost || 0)
  return budget > 0 ? Math.min(999, Math.round(actual / budget * 100)) : 0
})

/* 甘特图: 时间轴与条形定位 */
const ganttTicks = computed(() => {
  const { min, max } = ganttRange.value
  if (!min) return []
  const span = max - min || 1
  const ticks = []
  const start = new Date(min)
  let cur = new Date(start.getFullYear(), start.getMonth() + 1, 1)
  while (cur.getTime() < max) {
    ticks.push({ label: `${cur.getMonth() + 1}月`, pct: Math.round((cur.getTime() - min) / span * 100) })
    cur = new Date(cur.getFullYear(), cur.getMonth() + 1, 1)
  }
  ticks.push({ label: '结束', pct: 100 })
  return ticks
})
const ganttRange = computed(() => {
  const dates = flatTasks.value.flatMap(t => [t.plan_start, t.plan_end]).filter(Boolean).map(s => new Date(s).getTime())
  if (!dates.length) return { min: 0, max: 0 }
  return { min: Math.min(...dates), max: Math.max(...dates) }
})
function ganttStyle(row) {
  const { min, max } = ganttRange.value
  const span = max - min || 1
  const s = row.plan_start ? new Date(row.plan_start).getTime() : min
  const e = row.plan_end ? new Date(row.plan_end).getTime() : min
  const left = Math.max(0, (s - min) / span * 100)
  const width = Math.max(1.5, (e - s) / span * 100)
  return { left: left + '%', width: Math.min(width, 100 - left) + '%' }
}

const ONCE_TABS = ['tasks', 'milestones', 'worklogs', 'workload', 'issues', 'docs', 'acceptances', 'review', 'logs', 'contracts']

function onTab(name) {
  if (!ONCE_TABS.includes(name) || loaded[name]) return
  loaded[name] = true
  if (name === 'milestones') loadMilestones()
  else if (name === 'worklogs') loadWorklogs()
  else if (name === 'workload') loadWorkload()
  else if (name === 'issues') loadIssues()
  else if (name === 'docs') loadDocs()
  else if (name === 'acceptances') loadAcceptances()
  else if (name === 'review') loadReview()
  else if (name === 'logs') loadLogs()
  else if (name === 'contracts') loadContracts()
}

/** 顶部「项目任务」：去任务看板看本项目全部任务，看板按 projectId 预筛 */
async function goBoard () {
  router.push({ path: '/rdm/task-board', query: { projectId } })
}

/* 完工口径开关：任务标 100% 要不要产出物证据，项目级配置 */
const needDlv = ref(true)
watch(() => d.value?.task_done_need_dlv, v => { needDlv.value = v !== 0 })
async function saveNeedDlv () {
  const v = needDlv.value ? 1 : 0
  try {
    await pmsProjectUpdateApi(projectId, { taskDoneNeedDlv: v })
    needDlv.value = v === 1
    ElMessage.success(v === 1 ? '已开启：任务完成需产出物审批通过' : '已关闭：任务可不带产出物完成')
  } catch (e) {
    needDlv.value = v !== 1
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  }
}

/* ==================== 预算编制 / 工时归集 ==================== */
const budgetDialog = ref(false)
const budgetSaving = ref(false)
const budgetForm = reactive({ items: [], changeReason: '' })
const budgetTotal = computed(() =>
  budgetForm.items.reduce((sum, i) => sum + Number(i.amount || 0), 0))

async function openBudgetForm() {
  const subjects = await pmsSubjectsApi() || []
  const exist = new Map((d.value.budget || []).map(b => [Number(b.subject_id), Number(b.amount || 0)]))
  budgetForm.items = subjects.map(s => ({
    subjectId: s.subject_id,
    label: (s.parent_id ? '　└ ' : '') + s.subject_name,
    amount: exist.get(Number(s.subject_id)) || 0
  }))
  budgetForm.changeReason = ''
  budgetDialog.value = true
}

async function saveBudget() {
  budgetSaving.value = true
  try {
    const items = budgetForm.items
      .filter(i => Number(i.amount) > 0)
      .map(i => ({ subjectId: i.subjectId, amount: Number(i.amount) }))
    await pmsBudgetSaveApi(projectId, items, budgetForm.changeReason)
    ElMessage.success('预算已保存，项目目标成本已同步')
    budgetDialog.value = false
    await loadCore(false)
  } finally {
    budgetSaving.value = false
  }
}

async function doAccrue() {
  const r = await costAccrueApi({})
  const skip = r.skipped?.length || 0
  ElMessage.success(`扫描 ${r.scanned} 条工时，归集 ${r.accrued} 条，金额 ${money(r.amount)}` +
    (skip ? `；${skip} 条未配置费率` : ''))
  await loadCore(false)
}

/* manageLoading=false 供首屏使用：遮罩由 onMounted 统一管，避免加载一半就撤掉 */
async function loadCore(manageLoading = true) {
  if (manageLoading) loading.value = true
  try {
    if (!options.value.projectStatus) options.value = await pmsOptionsApi().catch(() => ({})) || {}
    d.value = await pmsProjectDetailApi(projectId) || {}
    needDlv.value = d.value.task_done_need_dlv !== 0
    tasks.value = await pmsTasksApi(projectId) || []
    loaded.tasks = true
  } finally {
    if (manageLoading) loading.value = false
  }
}
const loadMilestones = async () => { milestones.value = await pmsMilestonesApi(projectId) || [] }
const loadWorklogs = async () => { worklogs.value = await pmsWorklogsApi(projectId) || [] }
const loadWorkload = async () => { workload.value = await pmsWorkloadApi(projectId) || [] }
const loadIssues = async () => { issues.value = await pmsIssuesApi(projectId) || [] }
const loadDocs = async () => { docs.value = await pmsDocsApi(projectId) || [] }
const loadAcceptances = async () => { acceptances.value = await pmsProjAcceptancesApi(projectId) || [] }
const loadLogs = async () => { logs.value = await pmsLogsApi(projectId) || [] }
const loadContracts = async () => { contracts.value = await pmsContractsApi({ projectId }).catch(() => []) || [] }
async function loadReview() {
  const r = await pmsReviewApi(projectId).catch(() => ({})) || {}
  Object.assign(reviewForm, {
    summary: r.summary || '', profitReview: r.profit_review || '', lessons: r.lessons || '',
    improvement: r.improvement || '', rating: Number(r.rating || 0)
  })
}

function goBack() { router.push('/rdm/project') }

async function changeStatus(status, name) {
  await ElMessageBox.confirm(`确认${name}该项目？`, name, { type: status === 'CLOSED' ? 'warning' : 'info' })
  await pmsProjectStatusApi(projectId, status)
  ElMessage.success(`已${name}`)
  loadCore()
}

/* ---- 成员 ---- */
async function addMember() {
  if (!memberForm.userId) return ElMessage.warning('请选择要添加的成员')
  await pmsMemberAddApi(projectId, { userId: Number(memberForm.userId), roleCode: memberForm.roleCode })
  ElMessage.success('已添加')
  d.value.members = await pmsProjectMembersApi(projectId) || []
}

async function removeMember(row) {
  await ElMessageBox.confirm(`确认移除成员「${row.user_realname}」？`, '移除', { type: 'warning' })
  await pmsMemberRemoveApi(projectId, row.member_id)
  ElMessage.success('已移除')
  d.value.members = await pmsProjectMembersApi(projectId) || []
}

/* ---- 任务 ---- */
const requirementOptions = ref([])
async function loadRequirementOptions() {
  if (requirementOptions.value.length) return
  requirementOptions.value = await rdmRequirementsApi({ projectId }).catch(() => []) || []
}

async function openTaskForm(row, type, parentId) {
  Object.assign(taskForm, {
    taskId: row?.task_id || null, parentId: row?.parent_id ?? parentId ?? null,
    /* 任务管理停在某个阶段时发布任务，默认归入当前阶段 */
    stageId: row?.stage_id ?? taskStageFilter.value ?? null,
    taskName: row?.task_name || '', priority: row?.priority || 'MEDIUM',
    status: row?.status || 'NOT_STARTED', progress: Number(row?.progress || 0),
    ownerId: row?.owner_id || '', description: row?.description || '',
    requirementId: row?.requirement_id || null,
    dateRange: row?.plan_start ? [row.plan_start, row.plan_end] : []
  })
  taskFormVisible.value = true
  loadRequirementOptions()
}

async function submitTask() {
  if (!taskForm.taskName) return ElMessage.warning('请填写任务名称')
  const payload = {
    taskName: taskForm.taskName, parentId: taskForm.parentId, priority: taskForm.priority,
    status: taskForm.status, progress: taskForm.progress,
    ownerId: taskForm.ownerId || null, description: taskForm.description,
    requirementId: taskForm.requirementId || null,
    stageId: taskForm.stageId || null,
    planStart: taskForm.dateRange?.[0] || null, planEnd: taskForm.dateRange?.[1] || null
  }
  if (taskForm.taskId) {
    await pmsTaskUpdateApi(projectId, taskForm.taskId, payload)
    ElMessage.success('已更新')
  } else {
    await pmsTaskAddApi(projectId, payload)
    ElMessage.success('已新增')
  }
  taskFormVisible.value = false
  await loadTasks()
  loadLogs()
}

async function removeTask(row) {
  await ElMessageBox.confirm(`确认删除「${row.task_name}」？${row.task_type === 'STAGE' ? '阶段下所有任务将一并删除。' : ''}`, '删除', { type: 'warning' })
  await pmsTaskDeleteApi(projectId, row.task_id)
  ElMessage.success('已删除')
  await loadTasks()
}

/* ---- 里程碑 ---- */
function openMilestoneForm() {
  Object.assign(taskForm, {
    taskId: null, parentId: null, stageId: null, taskName: '', priority: 'HIGH', status: 'NOT_STARTED',
    progress: 0, ownerId: '', description: '', dateRange: [], requirementId: null
  })
  taskFormVisible.value = true
}

async function reachMilestone(row) {
  await pmsTaskUpdateApi(projectId, row.task_id, { status: 'DONE', progress: 100 })
  ElMessage.success('里程碑已达成')
  loadMilestones()
}

/* ---- 工时 ---- */
async function submitWorklog() {
  if (!worklogForm.workDate) return ElMessage.warning('请选择日期')
  await pmsWorklogAddApi(projectId, { ...worklogForm })
  ElMessage.success('已填报')
  worklogVisible.value = false
  loadWorklogs()
  loadWorkload()
}

async function removeWorklog(row) {
  await ElMessageBox.confirm(`确认删除该条工时记录？`, '删除', { type: 'warning' })
  await pmsWorklogDeleteApi(projectId, row.log_id)
  ElMessage.success('已删除')
  loadWorklogs()
  loadWorkload()
}

/* ---- 风险/问题 ---- */
function openIssueForm(row) {
  Object.assign(issueForm, {
    issueId: row?.issue_id || null, issueType: row?.issue_type || 'ISSUE', title: row?.title || '',
    level: row?.level || 'MEDIUM', status: row?.status || 'OPEN', ownerId: row?.owner_id || '',
    planResolveDate: row?.plan_resolve_date || '', description: row?.description || ''
  })
  issueFormVisible.value = true
}

async function submitIssue() {
  if (!issueForm.title) return ElMessage.warning('请填写标题')
  const payload = { ...issueForm, ownerId: issueForm.ownerId || null }
  delete payload.issueId
  if (issueForm.issueId) {
    await pmsIssueUpdateApi(projectId, issueForm.issueId, payload)
    ElMessage.success('已更新')
  } else {
    await pmsIssueAddApi(projectId, payload)
    ElMessage.success('已登记')
  }
  issueFormVisible.value = false
  loadIssues()
}

async function resolveIssue(row) {
  await pmsIssueUpdateApi(projectId, row.issue_id, { status: 'RESOLVED', resolvedDate: new Date().toISOString().slice(0, 10) })
  ElMessage.success('已标记解决')
  loadIssues()
}

async function deleteIssue(row) {
  await ElMessageBox.confirm(`确认删除「${row.title}」？`, '删除', { type: 'warning' })
  await pmsIssueDeleteApi(projectId, row.issue_id)
  ElMessage.success('已删除')
  loadIssues()
}

/* ---- 文档 ---- */
async function submitDoc() {
  if (!docForm.docName) return ElMessage.warning('请填写文档名称')
  await pmsDocAddApi(projectId, { ...docForm })
  ElMessage.success('已登记')
  docVisible.value = false
  loadDocs()
}

async function deleteDoc(row) {
  await ElMessageBox.confirm(`确认删除文档「${row.doc_name}」？`, '删除', { type: 'warning' })
  await pmsDocDeleteApi(projectId, row.doc_id)
  ElMessage.success('已删除')
  loadDocs()
}

/* ---- 验收 ---- */
function openAcceptForm(row) {
  Object.assign(acceptForm, {
    acceptId: row?.accept_id || null, name: row?.name || '', category: row?.category || 'STAGE',
    acceptDate: row?.accept_date || '', result: row?.result || 'PENDING',
    participants: row?.participants || '', remark: row?.remark || ''
  })
  acceptFormVisible.value = true
}

async function submitAccept() {
  if (!acceptForm.name) return ElMessage.warning('请填写验收事项')
  const payload = { ...acceptForm }
  delete payload.acceptId
  if (acceptForm.acceptId) {
    await pmsProjAcceptanceUpdateApi(projectId, acceptForm.acceptId, payload)
    ElMessage.success('已更新')
  } else {
    await pmsProjAcceptanceAddApi(projectId, payload)
    ElMessage.success('已登记')
  }
  acceptFormVisible.value = false
  loadAcceptances()
}

async function acceptPass(row) {
  await pmsProjAcceptanceUpdateApi(projectId, row.accept_id, { result: 'PASS', acceptDate: new Date().toISOString().slice(0, 10) })
  ElMessage.success('已标记通过')
  loadAcceptances()
}

async function deleteAccept(row) {
  await ElMessageBox.confirm(`确认删除「${row.name}」？`, '删除', { type: 'warning' })
  await pmsProjAcceptanceDeleteApi(projectId, row.accept_id)
  ElMessage.success('已删除')
  loadAcceptances()
}

/* ---- 复盘 ---- */
async function saveReview() {
  await pmsReviewSaveApi(projectId, { ...reviewForm, rating: reviewForm.rating || null })
  ElMessage.success('复盘已保存')
}

/* ---- 立项原件 ---- */
async function showSetup() {
  if (!d.value.setup_id) return
  setupDoc.value = await pmsSetupDetailApi(d.value.setup_id).catch(() => ({})) || {}
  setupVisible.value = true
}

/* ---- 人员选择（按部门分组，与文件管理/测试管理一致） ---- */
const users = ref([])
const groupedUsers = computed(() => {
  const map = new Map()
  users.value.forEach(item => {
    const key = item.dept || '未分配部门'
    if (!map.has(key)) map.set(key, [])
    map.get(key).push(item)
  })
  return [...map.entries()].sort((a, b) => a[0].localeCompare(b[0], 'zh'))
    .map(([dept, list]) => ({ dept, users: [...list].sort((a, b) => a.name.localeCompare(b.name, 'zh')) }))
})
async function loadUsers() {
  if (users.value.length) return
  const res = await workspaceUsersApi().catch(() => null)
  const rows = Array.isArray(res?.members) ? res.members : (Array.isArray(res) ? res : [])
  users.value = rows.map(item => ({
    id: Number(item.userId ?? item.user_id ?? item.id),
    name: item.userRealname ?? item.realName ?? item.userName ?? item.username,
    dept: item.deptName ?? item.dept_name ?? '未分配部门'
  })).filter(item => Number.isFinite(item.id) && item.name)
}

/* ============ 生命周期：状态色 / 文案映射（只做展示，不做判断） ============ */
const lcKey = (v) => ({
  PASSED: 'pass', DOING: 'doing', BLOCKED: 'block', NOT_STARTED: 'todo', SKIPPED: 'skip',
  PASS: 'pass', PASS_WITH_ISSUE: 'pass', REJECT: 'block', PENDING: 'todo', NA: 'na',
  APPROVED: 'pass', SUBMITTED: 'doing', DRAFT: 'todo', REJECTED: 'block'
}[v] || 'todo')
const lcNodeClass = (s) => ({
  'is-pass': s.status === 'PASSED',
  'is-doing': s.status === 'DOING',
  'is-block': s.status === 'BLOCKED',
  'is-skip': s.status === 'SKIPPED'
})
const stageStatusLabel = (v) => ({ NOT_STARTED: '未开始', DOING: '进行中', PASSED: '已通过', BLOCKED: '受阻', SKIPPED: '已跳过' }[v] || v)
const gateLabel = (v) => ({ PASS: '准出通过', PASS_WITH_ISSUE: '带条件放行', REJECT: '准出被拒', PENDING: '待校验', NA: '无门禁要求' }[v] || v || '-')
const checkLabel = (v) => ({ PASS: '通过', FAIL: '未通过', NA: '未接入', PENDING: '待校验' }[v] || v)
const dlvStatusLabel = (v) => ({ DRAFT: '草稿', SUBMITTED: '待审批', APPROVED: '已审批', REJECTED: '已驳回' }[v] || v)

async function loadLifeStages () {
  lifeLoading.value = true
  try {
    const res = await rdmStageTimelineApi(projectId)
    lifeStages.value = Array.isArray(res) ? res : (Array.isArray(res?.data) ? res.data : [])
    // 首屏默认选中第一个阶段（按 seq 排第一的「计划与立项」），
    // 不自动跳到进行中的阶段，避免一进页面看到的是别人正在干的那一段；
    // 任务管理也停在该阶段，进页面看到的就是这一段该干的活
    if (!activeStageId.value && lifeStages.value.length) {
      const first = lifeStages.value[0]
      taskStageFilter.value = first.stage_id
      await openStage(first)
    }
  } finally {
    lifeLoading.value = false
  }
}

async function doInitStages (template) {
  await ElMessageBox.confirm(
    template === 'AGILE' ? '按敏捷模板重建：跳过独立的「设计」阶段，其余六个阶段保留' : '按瀑布模板初始化七个阶段（已存在的阶段不会重复创建）',
    '生命周期初始化', { type: 'warning' })
  await rdmStageInitApi(projectId, template)
  ElMessage.success('生命周期已初始化')
  await refreshLife()
}

async function openStage (s) {
  activeStageId.value = s.stage_id
  const res = await rdmStageDetailApi(s.stage_id)
  const row = res && res.stage_id ? res : (res?.data || {})
  stageDetail.value = row
  dlvTypeOptions.value = row.suggestedDeliverables || []
  const objs = await rdmStageObjectsApi(s.stage_id).catch(() => [])
  stageObjects.value = Array.isArray(objs) ? objs : (Array.isArray(objs?.data) ? objs.data : [])
}

/**
 * 手动点时间轴阶段才联动任务管理（openStage 还会被首屏自动展开、
 * 刷新生命周期复用，那里不该抢走任务的过滤状态，否则一进来只剩空列表）
 */
function openStageFromTimeline (s) {
  taskStageFilter.value = s.stage_id
  openStage(s)
  /* 设了过滤条件必须重新拉任务，否则列表还是上一次的全量数据 */
  loadTasks()
}

/** 任务管理数据：带阶段过滤，随生命周期切换而变化 */
async function loadTasks () {
  tasks.value = await pmsTasksApi(projectId, taskStageFilter.value) || []
}

/** 清掉阶段过滤，回到全部任务 */
function showAllTasks () {
  taskStageFilter.value = null
  loadTasks()
}

/** 点业务对象进它的归属页面；链接由后端拼好，这里只负责跳，不判断该往哪跳 */
function goLink (link) {
  if (link) router.push(link)
}
function goObject (row) {
  goLink(row.link)
}

function openDlvForm () {
  dlvForm.name = ''
  dlvForm.deliverableType = (stageDetail.value.suggestedDeliverables || [])[0]?.type || 'OTHER'
  dlvForm.ownerId = null
  dlvForm.remark = ''
  dlvFile.value = null
  dlvVisible.value = true
}

async function uploadDlvFile ({ file }) {
  const res = await fileUploadApi(file)
  const id = res?.file_id ?? res?.id ?? res?.data?.file_id ?? res?.data?.id
  if (!id) return ElMessage.error('上传失败：未返回文件ID')
  dlvFile.value = { fileId: id, name: file.name }
}

async function doAddDlv () {
  if (!dlvForm.name.trim()) return ElMessage.warning('请填写产出物名称')
  await rdmDeliverableAddApi(activeStageId.value, {
    name: dlvForm.name,
    deliverableType: dlvForm.deliverableType,
    ownerId: dlvForm.ownerId,
    fileId: dlvFile.value ? dlvFile.value.fileId : null,
    remark: dlvForm.remark
  })
  ElMessage.success('产出物已登记')
  dlvVisible.value = false
  await refreshLife()
}

async function doSubmitDlv (row) {
  await rdmDeliverableSubmitApi(row.deliverable_id)
  ElMessage.success('已提交，等待审批')
  await refreshLife()
}

async function doApproveDlv (row, pass) {
  await rdmDeliverableApproveApi(row.deliverable_id, { result: pass ? 'pass' : 'reject' })
  ElMessage.success(pass ? '已审批通过' : '已驳回')
  await refreshLife()
}

async function doRemoveDlv (row) {
  await ElMessageBox.confirm(`删除产出物「${row.name}」？`, '删除产出物', { type: 'warning' })
  await rdmDeliverableDeleteApi(row.deliverable_id)
  ElMessage.success('已删除')
  await refreshLife()
}

function previewFile (fileId) { window.open(filePreviewUrl(fileId), '_blank') }

/* ==================== 延期申请 ==================== */

function openDelay () {
  delayForm.newEnd = ''
  delayForm.reason = ''
  delayForm.impact = ''
  delayDlg.value = true
}

async function submitDelay () {
  if (!delayForm.newEnd) return ElMessage.warning('请选择延期后的日期')
  if (!delayForm.reason?.trim()) return ElMessage.warning('延期原因不能为空')
  try {
    await rdmDelayApplyApi(d.value.project_id, {
      newEnd: delayForm.newEnd,
      reason: delayForm.reason.trim(),
      impact: delayForm.impact?.trim() || null
    })
    ElMessage.success('已提交，等待审批')
    delayDlg.value = false
    if (delayDrawer.value) await openDelayList()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '提交失败')
  }
}

async function openDelayList () {
  delayList.value = (await rdmDelayListApi(d.value.project_id).catch(() => [])) || []
  delayDrawer.value = true
}

async function approveDelay (row) {
  let note = null
  try {
    const res = await ElMessageBox.prompt('审批意见（选填）', '通过延期申请', { inputPlaceholder: '选填' })
    note = res.value || null
  } catch {
    return /* 用户取消 */
  }
  try {
    await rdmDelayApproveApi(row.req_id, { note })
    ElMessage.success('已通过，计划已更新并冻结新基线')
    delayList.value = (await rdmDelayListApi(d.value.project_id).catch(() => [])) || []
    await loadCore()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '审批失败')
  }
}

async function rejectDelay (row) {
  let note = ''
  try {
    const res = await ElMessageBox.prompt('驳回理由（必填）', '驳回延期申请', {
      inputPlaceholder: '必须说明理由，否则申请人不知道为什么被驳回'
    })
    note = res.value
  } catch {
    return
  }
  try {
    await rdmDelayRejectApi(row.req_id, { note })
    ElMessage.success('已驳回')
    delayList.value = (await rdmDelayListApi(d.value.project_id).catch(() => [])) || []
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '驳回失败')
  }
}

/* ==================== 挂起四要素 ==================== */

function openSuspend () {
  suspendForm.suspendReason = d.value?.suspend_reason || ''
  suspendForm.resumeCondition = d.value?.resume_condition || ''
  suspendForm.suspendCost = d.value?.suspend_cost != null ? Number(d.value.suspend_cost) : undefined
  suspendDlg.value = true
}

async function submitSuspend () {
  if (!suspendForm.suspendReason?.trim()) return ElMessage.warning('挂起原因不能为空')
  if (!suspendForm.resumeCondition?.trim()) return ElMessage.warning('恢复条件不能为空')
  try {
    await rdmProjectSuspendApi(d.value.project_id, {
      suspendReason: suspendForm.suspendReason.trim(),
      resumeCondition: suspendForm.resumeCondition.trim(),
      suspendCost: suspendForm.suspendCost ?? null
    })
    ElMessage.success('已保存挂起信息')
    suspendDlg.value = false
    await loadCore()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  }
}

function openStagePlan () {
  stagePlanForm.planStart = stageDetail.value.plan_start || ''
  stagePlanForm.planEnd = stageDetail.value.plan_end || ''
  stagePlanVisible.value = true
}

/** 阶段计划改完后端会冻结新基线：逾期按基线算，改期洗不掉 */
async function submitStagePlan () {
  if (!stagePlanForm.planStart || !stagePlanForm.planEnd) {
    return ElMessage.warning('计划起止日期都要填')
  }
  try {
    await rdmStagePlanApi(stageDetail.value.stage_id, {
      planStart: stagePlanForm.planStart,
      planEnd: stagePlanForm.planEnd
    })
    ElMessage.success('已更新阶段计划并冻结新基线')
    stagePlanVisible.value = false
    await refreshLife()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  }
}

/** 产出物变动后，阶段与门禁结论都要跟着重算 */
async function refreshLife () {
  await loadLifeStages()
  if (activeStageId.value) await openStage({ stage_id: activeStageId.value })
}

onMounted(async () => {
  /* 首屏并行取数，等详情、任务、人员、生命周期（含首个阶段门禁）全部就绪再撤遮罩。
     原来是串行 await，遮罩只罩住第一步，后面几屏内容边转圈边回填，看起来就是闪一下。 */
  loading.value = true
  try {
    await Promise.all([loadCore(false), loadUsers(), loadLifeStages()])
    /* loadCore 取的是全量任务，与首屏选中的阶段可能抢先后；
       这里按已选中的阶段再取一次，保证首屏任务列表停在第一个阶段 */
    if (taskStageFilter.value) await loadTasks()
  } finally {
    loading.value = false
  }
  /* 从任务看板「发布任务」跳过来时，直接把新增任务弹窗打开，别让人再找一遍入口 */
  if (route.query.newTask && canManage.value) openTaskForm(null)
})
</script>

<style scoped>
/* 给首屏一个最小高度，遮罩期间与加载完成后页面高度不跳，避免内容撑开时的抽动感 */
.rdm-page { padding: 0; min-height: calc(100vh - 140px); }
/* 详情页内所有 small 表格正文与台账页保持一致（14px） */
.rdm-page :deep(.el-table--small) { font-size: 14px; }
.detail-head { display: flex; align-items: center; gap: 10px; margin-bottom: 12px; flex-wrap: wrap; }
.detail-title { font-size: 17px; font-weight: 600; color: #303133; }
.detail-actions { margin-left: auto; display: flex; gap: 6px; flex-wrap: wrap; }
.detail-card { margin-bottom: 12px; }
/* ---- 挂起四要素 ---- */
.suspend-card { background: #fff8f0; border: 1px solid #f5c08a; border-radius: 8px; padding: 12px 14px 14px; margin-bottom: 12px; }
.suspend-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 10px; }
.suspend-title { font-size: 15px; font-weight: 600; color: #c4560c; }
.suspend-tip { color: #909399; font-size: 12px; }
/* 完工口径开关 */
.need-dlv-bar {
  display: flex; align-items: center; gap: 10px; flex-wrap: wrap;
  background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px;
  padding: 8px 12px; margin-bottom: 10px;
}
.ndb-label { font-size: 13px; font-weight: 600; color: #303133; }
.ndb-tip { font-size: 12px; color: #909399; }
.suspend-head .el-button { margin-left: auto; }
.detail-tabs { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 8px 12px 12px; }
.tab-toolbar { display: flex; align-items: center; gap: 8px; margin-bottom: 10px; flex-wrap: wrap; }
.tab-tip { color: #909399; font-size: 13px; display: inline-block; margin-bottom: 10px; }
.wbs-head { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; margin-bottom: 4px; }
.wbs-title { font-size: 15px; font-weight: 600; color: #303133; }
.wbs-table { width: 100%; }
.wbs-table :deep(.el-table__row) { height: 44px; }
.wbs-table :deep(td.el-table__cell), .wbs-table :deep(th.el-table__cell) { border-bottom: 1px solid #f0f0f0; }
.wbs-table :deep(.el-table__row:hover > td.el-table__cell) { background: #f5f7fa; }
.wbs-name { color: #606266; }
.wbs-req { color: #409eff; }
.opt-dept { float: right; color: #98a2b3; font-size: 13px; margin-left: 12px; }
.wbs-stage { font-weight: 600; color: #303133; }
.block-title { margin: 14px 0 8px; color: #303133; }
.log-timeline { padding: 8px 8px 0 4px; }
.rdm-danger { color: #f56c6c; font-weight: 600; }
.rdm-success { color: #67c23a; }
.board-cards { display: flex; gap: 12px; flex-wrap: wrap; }
.board-card { flex: 1; min-width: 120px; background: #f7f9fc; border: 1px solid #ebeef5; border-radius: 8px; text-align: center; padding: 14px 0; }
.board-card .num { font-size: 27px; font-weight: 700; color: #303133; }
.board-card .num.warn { color: #e6a23c; }
.board-card .num.ok { color: #67c23a; }
.board-card .num.bad { color: #f56c6c; }
.board-card .lbl { color: #909399; font-size: 13px; margin-top: 4px; }
.sprint-list { display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: 12px; }
.sprint-card { background: #f7f9fc; border: 1px solid #ebeef5; border-radius: 8px; padding: 12px; }
.sprint-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.sprint-meta { color: #909399; font-size: 13px; margin-top: 6px; }
.gantt { min-width: 700px; }
.gantt-axis { position: relative; height: 24px; margin-left: 220px; border-bottom: 1px solid #ebeef5; }
.gantt-axis .tick { position: absolute; font-size: 12px; color: #909399; transform: translateX(-50%); }
.gantt-row { display: flex; align-items: center; height: 32px; border-bottom: 1px solid #f5f7fa; }
.gantt-name { width: 220px; flex: none; font-size: 14px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.gantt-track { position: relative; flex: 1; height: 20px; background: repeating-linear-gradient(90deg, #fafbfc 0 1px, transparent 1px 100%); }
.gantt-bar { position: absolute; top: 3px; height: 14px; border-radius: 7px; background: #a0cfff; min-width: 8px; }
.gantt-bar.done { background: #95d475; }
.gantt-bar.overdue { background: #f89898; }
.gantt-pct { font-size: 12px; color: #fff; padding-left: 6px; line-height: 14px; }
.gantt-milestone { position: absolute; top: 2px; width: 14px; height: 14px; background: #f56c6c; transform: translateX(-7px) rotate(45deg); border-radius: 2px; }

/* ---- 项目生命周期：阶段时间轴 / 门禁 / 产出物 ---- */
.lc-panel { background: #fff; border: 1px solid var(--oa-border, #e4e7ed); border-radius: 8px; padding: 12px 14px 14px; margin-bottom: 12px; }
.lc-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.lc-title { font-size: 15px; font-weight: 600; color: #303133; }
.lc-tip { color: #909399; font-size: 13px; }
.lc-tag-overdue { color: #fff; background: #f56c6c; border-color: #f56c6c; }
.lc-actions { margin-left: auto; display: flex; gap: 6px; }
.lc-track { display: flex; align-items: stretch; }
.lc-node { width: 134px; flex: none; border: 1px solid #ebeef5; border-radius: 6px; background: #fafbfc; padding: 8px 10px 10px; cursor: pointer; transition: border-color .15s, background .15s; }
.lc-node:hover { border-color: #c0c4cc; }
.lc-node.is-doing { border-color: #79bbff; background: #ecf5ff; }
.lc-node.is-pass { border-color: #95d475; background: #f0f9eb; }
.lc-node.is-block { border-color: #f89898; background: #fef0f0; }
.lc-node.is-skip { opacity: .6; }
.lc-node.is-active { border-color: #409eff; box-shadow: 0 0 0 2px rgba(64,158,255,.12); }
.lc-seq { width: 20px; height: 20px; line-height: 20px; text-align: center; border-radius: 4px; background: #409eff; color: #fff; font-size: 13px; font-weight: 600; }
.lc-node.is-pass .lc-seq { background: #67c23a; }
.lc-node.is-block .lc-seq { background: #f56c6c; }
.lc-name { font-size: 14px; font-weight: 600; color: #303133; margin-top: 6px; }
.lc-bar { margin-top: 8px; }
.lc-bar :deep(.el-progress-bar__outer) { border-radius: 2px; }
.lc-bar :deep(.el-progress-bar__inner) { border-radius: 2px; }
.lc-node-foot { display: flex; gap: 4px; margin-top: 8px; flex-wrap: wrap; }
.lc-sub { color: #909399; font-size: 12px; margin-top: 4px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.lc-sub-warn { color: #f56c6c; }
.lc-link { flex: 1; min-width: 10px; align-self: center; height: 2px; background: #e4e7ed; }
.lc-link.is-done { background: #95d475; }

/* 状态标签一律小圆角方块，不用胶囊 */
.lc-tag { display: inline-block; padding: 1px 6px; border-radius: 4px; font-size: 12px; line-height: 18px; border: 1px solid transparent; white-space: nowrap; }
.lc-tag-pass { color: #67c23a; background: #f0f9eb; border-color: #b3e19d; }
.lc-tag-doing { color: #409eff; background: #ecf5ff; border-color: #b3d8ff; }
.lc-tag-block { color: #f56c6c; background: #fef0f0; border-color: #fbc4c4; }
.lc-tag-todo { color: #909399; background: #f4f4f5; border-color: #e9e9eb; }
.lc-tag-na { color: #a8abb2; background: #fafafa; border-color: #ebeef5; }
.lc-tag-skip { color: #c0c4cc; background: #fafafa; border-color: #ebeef5; }
.lc-tag-warn { color: #e6a23c; background: #fdf6ec; border-color: #f5dab1; }
.lc-sub-tip { margin-left: 8px; font-weight: 400; font-size: 13px; color: #909399; }
.lc-objs { display: grid; grid-template-columns: repeat(auto-fill, minmax(340px, 1fr)); gap: 10px; }
.lc-obj { border: 1px solid #ebeef5; border-radius: 6px; padding: 8px 10px; }
.lc-obj-head { display: flex; align-items: center; margin-bottom: 4px; }
.lc-obj-title { font-size: 14px; font-weight: 600; color: #303133; }
.lc-obj-acts { margin-left: auto; display: flex; align-items: center; gap: 8px; }
.lc-obj-count { color: #909399; font-size: 13px; }
.lc-obj-row { display: flex; align-items: center; gap: 8px; padding: 4px 0; border-top: 1px dashed #f2f6fc; }
.lc-obj-row.is-link { cursor: pointer; }
.lc-obj-row.is-link:hover { background: #f5f9ff; }
.lc-obj-name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #303133; font-size: 13px; }
.lc-obj-meta { color: #909399; font-size: 12px; white-space: nowrap; }
.lc-obj-go { color: #409eff; font-size: 12px; }
.lc-obj-empty { color: #909399; font-size: 13px; padding: 2px 0 4px; }

.lc-detail { margin-top: 14px; border-top: 1px solid #ebeef5; padding-top: 12px; }
.lc-detail-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 10px; }
.lc-detail-title { font-size: 15px; font-weight: 600; color: #303133; }
.lc-gates { display: grid; grid-template-columns: repeat(auto-fit, minmax(420px, 1fr)); gap: 12px; }
.lc-gate { border: 1px solid #ebeef5; border-radius: 6px; padding: 10px 12px; background: #fff; }
.lc-gate-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 8px; }
.lc-gate-name { font-size: 14px; font-weight: 600; color: #303133; }
.lc-table { width: 100%; }
.lc-req { color: #f56c6c; font-weight: 600; }
.lc-evidence { color: #606266; font-size: 13px; }
.lc-sub-title { margin: 14px 0 8px; font-size: 14px; font-weight: 600; color: #303133; }
.lc-empty { color: #909399; font-size: 13px; padding: 10px 0; }
.lc-none { color: #c0c4cc; font-size: 13px; }
.lc-file { margin-left: 10px; color: #606266; font-size: 13px; }
</style>
