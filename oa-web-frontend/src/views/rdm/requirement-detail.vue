<template>
  <el-drawer v-model="visible" :size="'92%'" :with-header="false" destroy-on-close @closed="onClosed">
    <div class="req-detail" v-loading="loading">
      <div class="detail-head">
        <div class="head-left">
          <span class="code">{{ req.req_code }}</span>
          <h2 class="title">{{ req.title }}</h2>
          <el-tag size="small" :type="statusType(req.status)" effect="light">{{ statusLabel(req.status) }}</el-tag>
          <el-tag size="small" type="info" effect="plain">{{ stageLabel(req.stage) }}</el-tag>
          <span class="proj">{{ req.project_name }}</span>
        </div>
        <div class="head-actions">
          <el-button v-if="can('submitReview')" type="primary" @click="submitReview">提交评审</el-button>
          <template v-if="can('review')">
            <el-button type="success" @click="openReview(true)">评审通过</el-button>
            <el-button type="danger" @click="openReview(false)">驳回</el-button>
          </template>
          <el-button v-if="can('startDev')" type="primary" @click="startDev">开始开发</el-button>
          <el-button v-if="can('submitTest')" type="primary" @click="openTest">提交测试</el-button>
          <template v-if="can('testResult')">
            <el-tooltip :disabled="canTestPass" :content="testPassTip" placement="bottom">
              <span><el-button type="success" :disabled="!canTestPass" @click="doTestResult(true)">测试通过</el-button></span>
            </el-tooltip>
            <el-button type="danger" @click="doTestResult(false)">测试打回</el-button>
          </template>
          <template v-if="can('accept')">
            <el-button type="success" @click="openAccept(true)">验收通过</el-button>
            <el-button type="danger" @click="openAccept(false)">验收打回</el-button>
          </template>
          <el-button v-if="can('close')" @click="openClose">关闭</el-button>
          <el-button v-if="frozen" @click="openChange">发起变更</el-button>
          <el-button circle :icon="Refresh" @click="load" />
        </div>
      </div>

      <div class="detail-body">
        <div class="body-main">
          <!-- 健康度：分数不重要，扣分原因才重要 -->
          <section class="block" v-if="health">
            <div class="block-head">
              <h3>健康度</h3>
              <span class="muted">100 分起扣，下面列出每一项扣分的来由</span>
            </div>
            <div class="health-box" :class="'hc-' + String(health.level).toLowerCase()">
              <div class="hb-score">
                <span class="hb-num">{{ health.score }}</span>
                <span class="hb-level">{{ health.levelLabel }}</span>
              </div>
              <div class="hb-reasons">
                <el-tag v-for="(r, i) in health.reasons" :key="i" size="small" effect="plain"
                  :type="health.level === 'RISK' ? 'danger' : 'warning'">{{ r.label }}：{{ r.detail }}（−{{ r.deduction }}）</el-tag>
                <span v-if="!health.reasons.length" class="muted">暂无风险项</span>
              </div>
            </div>
            <div class="chain-list">
              <div class="chain-row">
                <span class="chain-label">任务</span>
                <div class="chain-bar"><i class="chain-fill c-task" :style="{ width: pct(closure?.task_done, closure?.task_total) + '%' }"></i></div>
                <span class="chain-val">{{ closure?.task_done || 0 }}<span class="cv-total">/{{ closure?.task_total || 0 }}</span></span>
              </div>
              <div class="chain-row">
                <span class="chain-label">用例</span>
                <div class="chain-bar"><i class="chain-fill c-case" :style="{ width: pct(closure?.case_pass, closure?.case_total) + '%' }"></i></div>
                <span class="chain-val">{{ closure?.case_pass || 0 }}<span class="cv-total">/{{ closure?.case_total || 0 }}</span></span>
              </div>
              <div class="chain-row">
                <span class="chain-label">缺陷</span>
                <div class="chain-bar"><i class="chain-fill c-bug" :style="{ width: pct(closure?.bug_total - closure?.bug_open, closure?.bug_total) + '%' }"></i></div>
                <span class="chain-val">{{ (closure?.bug_total || 0) - (closure?.bug_open || 0) }}<span class="cv-total">/{{ closure?.bug_total || 0 }}</span></span>
              </div>
            </div>
          </section>
          <section class="block">
            <div class="block-head">
              <h3>需求描述</h3>
              <el-button v-if="canEditField('description')" link type="primary" @click="editDesc = !editDesc">
                {{ editDesc ? '取消' : '编辑' }}
              </el-button>
            </div>
            <div v-if="!editDesc" class="rich-text">
              <!-- eslint-disable-next-line vue/no-v-html -->
              <div v-if="isHtml(req.description)" v-html="sanitize(req.description)"></div>
              <div v-else class="plain">{{ req.description || '（未填写）' }}</div>
            </div>
            <div v-else>
              <rich-text v-model="descDraft" placeholder="需求背景、目标与范围" />
              <div class="mt8"><el-button type="primary" size="small" @click="saveField('description', descDraft)">保存</el-button></div>
            </div>
          </section>

          <section class="block">
            <div class="block-head">
              <h3>验收标准</h3>
              <el-button v-if="canEditField('criteria')" link type="primary" @click="editCrit = !editCrit">
                {{ editCrit ? '取消' : '编辑' }}
              </el-button>
            </div>
            <!-- 富文本排版时整段渲染，纯文本时按行列点，更好读 -->
            <div v-if="!editCrit">
              <!-- eslint-disable-next-line vue/no-v-html -->
              <div v-if="isHtml(req.criteria)" class="rich-text" v-html="sanitize(req.criteria)"></div>
              <ul v-else class="criteria">
                <li v-for="(c, i) in criteriaLines" :key="i">{{ c }}</li>
                <li v-if="!criteriaLines.length" class="muted">（未填写）</li>
              </ul>
            </div>
            <div v-else>
              <rich-text v-model="critDraft" placeholder="验收时要满足的条件，一行一条" />
              <div class="mt8"><el-button type="primary" size="small" @click="saveField('criteria', critDraft)">保存</el-button></div>
            </div>
          </section>

          <section class="block">
            <div class="block-head"><h3>附件 ({{ files.length }})</h3></div>
            <div class="file-bar">
              <el-select v-model="fileCategory" style="width: 130px">
                <el-option label="PRD" value="PRD" /><el-option label="原型" value="PROTOTYPE" />
                <el-option label="设计稿" value="DESIGN" /><el-option label="提测包" value="TEST" />
                <el-option label="验收单" value="ACCEPT" /><el-option label="其他" value="DOC" />
              </el-select>
              <el-upload :show-file-list="false" :http-request="uploadFile" accept="*/*">
                <el-button size="small" type="primary">上传附件</el-button>
              </el-upload>
              <span class="muted">PDF / 图片可在文件中心在线预览</span>
            </div>
            <el-table v-if="files.length" :data="files" border size="small">
              <el-table-column prop="file_name" label="文件名" min-width="200" show-overflow-tooltip />
              <el-table-column prop="category" label="分类" width="100">
                <template #default="{ row }"><el-tag size="small">{{ categoryLabel(row.category) }}</el-tag></template>
              </el-table-column>
              <el-table-column prop="create_time" label="上传时间" width="160" />
              <el-table-column label="操作" width="140">
                <template #default="{ row }">
                  <el-button link type="primary" @click="previewFile(row)">预览</el-button>
                  <el-button link type="danger" @click="removeFile(row)">移除</el-button>
                </template>
              </el-table-column>
            </el-table>
          </section>

          <el-tabs class="detail-tabs" v-model="tab">
            <el-tab-pane :label="`子需求 (${children.length})`" name="child">
              <div class="exec-bar">
                <span class="muted" v-if="childrenStats.total">
                  子需求完成 {{ childrenStats.done }}/{{ childrenStats.total }}
                </span>
                <span class="muted" v-else>还没有拆分</span>
                <el-button size="small" type="primary" @click="openChild">拆分子需求</el-button>
              </div>
              <el-table :data="children" border size="small" @row-click="r => emit('open', r.requirement_id)">
                <el-table-column prop="req_code" label="编号" width="130" />
                <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip />
                <el-table-column label="状态" width="100">
                  <template #default="{ row }"><el-tag size="small" :type="statusType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag></template>
                </el-table-column>
                <el-table-column prop="owner_name" label="负责人" width="100" />
                <el-table-column label="任务" width="90">
                  <template #default="{ row }">{{ row.task_done || 0 }}/{{ row.task_count || 0 }}</template>
                </el-table-column>
                <el-table-column prop="plan_finish" label="计划完成" width="110" />
              </el-table>
              <div v-if="parent" class="mt8">
                <span class="muted">父需求：</span>
                <el-button link type="primary" @click="$emit('open', parent.requirement_id)">{{ parent.req_code }} {{ parent.title }}</el-button>
              </div>
            </el-tab-pane>
            <el-tab-pane :label="`变更单 (${changes.length})`" name="change">
              <div class="exec-bar">
                <el-alert v-if="frozen" type="info" :closable="false" class="grow"
                  title="该需求已处于终态，改内容/计划请走变更单" description="变更单批准后会自动写回需求并记入活动记录" />
                <el-button size="small" type="primary" @click="openChange">发起变更</el-button>
              </div>
              <el-table :data="changes" border size="small">
                <el-table-column prop="change_code" label="变更单号" width="140" />
                <el-table-column label="类型" width="90">
                  <template #default="{ row }">{{ changeTypeLabel(row.change_type) }}</template>
                </el-table-column>
                <el-table-column prop="reason" label="变更原因" min-width="180" show-overflow-tooltip />
                <el-table-column label="状态" width="90">
                  <template #default="{ row }">
                    <el-tag size="small" :type="changeStatusType(row.status)" effect="light">{{ changeStatusLabel(row.status) }}</el-tag>
                  </template>
                </el-table-column>
                <el-table-column prop="apply_name" label="申请人" width="100" />
                <el-table-column prop="create_time" label="发起时间" width="160" />
                <el-table-column label="操作" width="200">
                  <template #default="{ row }">
                    <el-button v-if="row.status === 'DRAFT'" link type="primary" @click="submitChange(row)">提交审批</el-button>
                    <el-button v-if="row.status === 'DRAFT'" link type="danger" @click="cancelChange(row)">作废</el-button>
                    <el-button v-if="row.status === 'APPROVING'" link type="success" @click="reviewChange(row, true)">通过</el-button>
                    <el-button v-if="row.status === 'APPROVING'" link type="danger" @click="reviewChange(row, false)">驳回</el-button>
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="评审记录" name="review">
              <el-timeline>
                <el-timeline-item v-for="r in reviews" :key="r.review_id"
                  :type="r.status === 'PASS' ? 'success' : (r.status === 'REJECT' ? 'danger' : 'primary')"
                  :timestamp="r.review_time || '待评审'">
                  <div class="tl-row">
                    <strong>{{ r.reviewer_name || r.reviewer_id }}</strong>
                    <el-tag size="small">{{ roleLabel(r.reviewer_role) }}</el-tag>
                    <el-tag size="small" :type="r.status === 'PASS' ? 'success' : (r.status === 'REJECT' ? 'danger' : 'info')" effect="light">
                      {{ r.status === 'PASS' ? '通过' : (r.status === 'REJECT' ? '驳回' : '待评审') }}
                    </el-tag>
                    <span class="muted">第 {{ r.round }} 轮</span>
                  </div>
                  <div class="tl-comment">{{ r.comment || '—' }}</div>
                </el-timeline-item>
                <el-timeline-item v-if="!reviews.length" timestamp="">暂无评审记录</el-timeline-item>
              </el-timeline>
            </el-tab-pane>
            <el-tab-pane :label="`用例 (${caseExecs.length})`" name="case">
              <div class="exec-bar" v-if="caseExecs.length">
                <span class="muted">执行进度</span>
                <el-progress class="exec-progress" :percentage="execRate" :stroke-width="12" :status="execRate >= 100 ? 'success' : ''" />
                <span class="muted">通过 {{ execStats.pass }} / 失败 {{ execStats.fail }} / 阻塞 {{ execStats.block }} / 未执行 {{ execStats.unexec }}</span>
                <el-button size="small" @click="gotoTest">去测试管理执行</el-button>
              </div>
              <el-table :data="caseExecs" border size="small">
                <el-table-column prop="case_code" label="编号" width="110" />
                <el-table-column prop="title" label="用例" min-width="200" show-overflow-tooltip />
                <el-table-column prop="module_name" label="模块" width="110" />
                <el-table-column prop="priority" label="优先级" width="80">
                  <template #default="{ row }"><el-tag size="small" :type="row.priority === 'P0' ? 'danger' : 'info'">{{ row.priority }}</el-tag></template>
                </el-table-column>
                <el-table-column label="结果" width="90">
                  <template #default="{ row }">
                    <el-tag size="small" :type="row.result === 'PASS' ? 'success' : (row.result ? 'danger' : 'info')">
                      {{ row.result === 'PASS' ? '通过' : (row.result === 'FAIL' ? '失败' : (row.result === 'BLOCK' ? '阻塞' : '未执行')) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column label="转缺陷" width="90">
                  <template #default="{ row }"><span class="muted">{{ row.bug_id ? '#' + row.bug_id : '—' }}</span></template>
                </el-table-column>
                <el-table-column prop="executor_name" label="执行人" width="100" />
                <el-table-column prop="executed_time" label="执行时间" width="160" />
              </el-table>
            </el-tab-pane>
            <el-tab-pane :label="`缺陷 (${bugs.length})`" name="bug">
              <div class="exec-bar">
                <span class="muted">未关闭 {{ bugOpenCount }} / 共 {{ bugs.length }}</span>
                <el-button size="small" type="primary" @click="bugDialog = true">登记缺陷</el-button>
              </div>
              <!-- 闭环统计：只有 CLOSED 才算闭环，VERIFIED 还差一道验收 -->
              <div v-if="bugStats.total" class="bug-stat">
                <div class="bs-item">
                  <span class="bs-num">{{ bugStats.total }}</span><span class="bs-label">缺陷总数</span>
                </div>
                <div class="bs-item">
                  <span class="bs-num ok">{{ bugStats.closed }}</span><span class="bs-label">已闭环</span>
                </div>
                <div class="bs-item">
                  <span class="bs-num warn">{{ bugStats.open }}</span><span class="bs-label">遗留未闭环</span>
                </div>
                <div class="bs-item">
                  <span class="bs-num">{{ bugStats.rate == null ? '—' : bugStats.rate + '%' }}</span><span class="bs-label">闭环率</span>
                </div>
                <div class="bs-sev">
                  <el-tag v-for="s in bugStats.bySeverity" :key="s.severity" size="small" effect="plain"
                    :type="s.closed === s.total ? 'success' : 'warning'" class="bs-sev-item">
                    {{ severityLabel(s.severity) }} {{ s.closed }}/{{ s.total }}
                  </el-tag>
                </div>
              </div>
              <el-table :data="bugs" border size="small">
                <el-table-column prop="bug_code" label="编号" width="120" />
                <el-table-column prop="title" label="缺陷标题" min-width="200" show-overflow-tooltip />
                <el-table-column prop="severity" label="严重度" width="90">
                  <template #default="{ row }"><el-tag size="small" :type="row.severity === 'BLOCKER' ? 'danger' : (row.severity === 'MAJOR' ? 'warning' : 'info')">{{ severityLabel(row.severity) }}</el-tag></template>
                </el-table-column>
                <el-table-column label="状态" width="90">
                  <template #default="{ row }"><el-tag size="small" :type="['CLOSED','VERIFIED'].includes(row.status) ? 'success' : 'warning'">{{ bugStatusLabel(row.status) }}</el-tag></template>
                </el-table-column>
                <el-table-column prop="assignee_name" label="处理人" width="100" />
                <el-table-column prop="found_date" label="发现日期" width="110" />
                <el-table-column prop="closed_date" label="关闭日期" width="110" />
              </el-table>
            </el-tab-pane>
            <el-tab-pane :label="`评论 (${comments.length})`" name="comment">
              <div class="cmt-input">
                <el-input v-model="commentDraft" type="textarea" :rows="3" maxlength="1000" show-word-limit
                  placeholder="说点什么；需要提醒某人时在正文里写 @真实姓名（如 @张三），对方会收到通知" />
                <div class="mt8">
                  <el-button type="primary" size="small" :loading="commentLoading" @click="submitComment">发表评论</el-button>
                </div>
              </div>
              <el-divider />
              <el-empty v-if="!comments.length" description="还没有评论" :image-size="60" />
              <div v-for="c in comments" :key="c.comment_id" class="cmt-item">
                <div class="cmt-head">
                  <span class="cmt-name">{{ c.create_name || ('用户' + c.create_by) }}</span>
                  <span class="muted">{{ c.create_time }}</span>
                </div>
                <div class="cmt-body">{{ c.content }}</div>
              </div>
            </el-tab-pane>
            <el-tab-pane label="活动" name="log">
              <el-timeline>
                <el-timeline-item v-for="l in logs" :key="l.log_id" :timestamp="l.create_time" type="info">
                  <div class="tl-row">
                    <strong>{{ l.operator_name || ('用户' + l.operator_id) }}</strong>
                    <span class="muted">{{ actionLabel(l.action) }}</span>
                  </div>
                  <div v-if="l.field" class="tl-diff">
                    <span class="field">{{ l.field }}</span>
                    <span v-if="l.old_value" class="old">{{ l.old_value }}</span>
                    <span v-if="l.old_value || l.new_value">→</span>
                    <span v-if="l.new_value" class="new">{{ l.new_value }}</span>
                  </div>
                  <div class="tl-comment">{{ l.remark || '' }}</div>
                </el-timeline-item>
                <el-timeline-item v-if="!logs.length" timestamp="">暂无操作记录</el-timeline-item>
              </el-timeline>
            </el-tab-pane>
            <el-tab-pane :label="`提交 (${commits.length})`" name="commit">
              <el-table :data="commits" border size="small">
                <el-table-column label="提交" width="90">
                  <template #default="{ row }"><el-tag size="small">{{ String(row.sha).slice(0, 7) }}</el-tag></template>
                </el-table-column>
                <el-table-column prop="author_name" label="作者" width="100" />
                <el-table-column prop="message" label="提交说明" min-width="280" show-overflow-tooltip />
                <el-table-column prop="commit_time" label="时间" width="160" />
              </el-table>
            </el-tab-pane>
          </el-tabs>
        </div>

        <aside class="body-side">
          <h3 class="side-title">属性</h3>
          <div class="prop"><span>负责人</span><b>{{ req.owner_name || '—' }}</b></div>
          <div class="prop"><span>测试负责人</span><b>{{ req.tester_name || '—' }}</b></div>
          <div class="prop"><span>产品负责人</span><b>{{ req.product_owner_name || '—' }}</b></div>
          <div class="prop"><span>优先级</span><b>{{ priorityLabel(req.priority) }}</b></div>
          <div class="prop"><span>类型</span><b>{{ typeLabel(req.req_type) }}</b></div>
          <div class="prop"><span>来源</span><b>{{ sourceLabel(req.source) }}</b></div>
          <div class="prop"><span>迭代</span><b>{{ req.iter_name || '—' }}</b></div>
          <div class="prop"><span>计划完成</span><b>{{ req.plan_finish || '—' }}</b></div>
          <div class="prop"><span>创建人</span><b>{{ req.create_by || '—' }}</b></div>
          <div class="prop"><span>验收人</span><b>{{ req.accept_name || '—' }}</b></div>
          <h3 class="side-title">进度</h3>
          <div class="prop"><span>任务</span><b>{{ stats.taskDone || 0 }} / {{ stats.taskTotal || 0 }}</b></div>
          <div class="prop"><span>用例</span><b>{{ execStats.pass }} / {{ execStats.total }} 通过</b></div>
          <div class="prop"><span>缺陷</span><b>{{ stats.bugOpen || 0 }} 未关闭 / {{ stats.bugTotal || 0 }}</b></div>
          <div class="prop" v-if="req.status === 'REVIEWING'"><span>评审流程</span><b>#{{ req.review_process_id }}</b></div>
          <div class="prop" v-if="req.test_plan_id"><span>测试计划</span><b>#{{ req.test_plan_id }}</b></div>
        </aside>
      </div>
    </div>

    <!-- 评审意见 -->
    <el-dialog v-model="reviewDialog" :title="reviewPass ? '评审通过' : '评审驳回'" width="480px" append-to-body>
      <el-form label-width="80px">
        <el-form-item label="意见" required>
          <el-input v-model="reviewComment" type="textarea" :rows="3" :placeholder="reviewPass ? '评审意见（必填）' : '驳回原因（必填）'" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reviewDialog = false">取消</el-button>
        <el-button :type="reviewPass ? 'success' : 'danger'" @click="doReview">提交</el-button>
      </template>
    </el-dialog>

    <!-- 提交测试 -->
    <el-dialog v-model="testDialog" title="提交测试" width="560px" append-to-body>
      <el-alert type="info" :closable="false" title="必须先有用例才能提测" description="请先到「测试管理」为本需求编写用例，或在下方选择已有用例挂到本需求" />
      <el-form class="mt8" label-width="110px">
        <el-form-item label="测试负责人" required>
          <el-select v-model="testForm.testerId" filterable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="关联用例">
          <el-select v-model="testForm.caseIds" multiple filterable style="width: 100%" placeholder="不选则自动关联本需求全部用例">
            <el-option v-for="c in cases" :key="c.case_id" :label="c.title" :value="c.case_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="测试计划">
          <el-select v-model="testForm.planId" clearable filterable style="width: 100%" placeholder="不选则自动新建">
            <el-option v-for="p in plans" :key="p.plan_id" :label="p.plan_name" :value="p.plan_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="期望完成"><el-date-picker v-model="testForm.expectFinish" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="提测说明"><el-input v-model="testForm.remark" type="textarea" :rows="2" placeholder="构建号 / 环境 / 影响范围" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="testDialog = false">取消</el-button>
        <el-button type="primary" @click="doSubmitTest">提交测试</el-button>
      </template>
    </el-dialog>

    <!-- 验收（含附件与遗留缺陷确认） -->
    <el-dialog v-model="acceptDialog" :title="acceptPass ? '验收通过' : '验收打回'" width="520px" append-to-body>
      <el-alert v-if="acceptPass && bugOpenCount > 0" type="warning" :closable="false"
        :title="`该需求还有 ${bugOpenCount} 个缺陷未关闭`" description="建议先关闭缺陷；确认遗留可接受的，可勾选下方选项后强制验收" />
      <el-form class="mt8" label-width="90px">
        <el-form-item label="验收结论"><el-input v-model="acceptRemark" type="textarea" :rows="2" :placeholder="acceptPass ? '验收结论（如：功能符合预期，同意上线）' : '打回原因'" /></el-form-item>
        <el-form-item v-if="acceptPass" label="验收附件">
          <el-upload :show-file-list="false" :http-request="uploadAcceptFile" accept="*/*">
            <el-button size="small" type="primary">上传验收单</el-button>
          </el-upload>
          <div class="mt8" v-if="acceptFiles.length">
            <el-tag v-for="(f, i) in acceptFiles" :key="f.fileId" closable class="file-tag" @close="acceptFiles.splice(i, 1)">{{ f.name }}</el-tag>
          </div>
        </el-form-item>
        <el-form-item v-if="acceptPass && bugOpenCount > 0" label="强制验收">
          <el-checkbox v-model="acceptForce">确认遗留缺陷可接受，仍要验收</el-checkbox>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="acceptDialog = false">取消</el-button>
        <el-button :type="acceptPass ? 'success' : 'danger'" @click="doAccept">提交</el-button>
      </template>
    </el-dialog>

    <!-- 登记缺陷 -->
    <el-dialog v-model="bugDialog" title="登记缺陷（关联本需求）" width="500px" append-to-body>
      <el-form label-width="90px">
        <el-form-item label="标题" required><el-input v-model="bugForm.title" placeholder="缺陷现象" /></el-form-item>
        <el-form-item label="模块"><el-input v-model="bugForm.moduleName" style="width: 100%" /></el-form-item>
        <el-form-item label="严重度">
          <el-select v-model="bugForm.severity" style="width: 100%">
            <el-option label="致命" value="BLOCKER" /><el-option label="严重" value="MAJOR" />
            <el-option label="一般" value="NORMAL" /><el-option label="轻微" value="MINOR" />
          </el-select>
        </el-form-item>
        <el-form-item label="处理人">
          <el-select v-model="bugForm.assigneeId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="描述"><el-input v-model="bugForm.description" type="textarea" :rows="2" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bugDialog = false">取消</el-button>
        <el-button type="primary" @click="doCreateBug">提交</el-button>
      </template>
    </el-dialog>

    <!-- 拆分子需求 -->
    <el-dialog v-model="childDialog" title="拆分子需求" width="560px" append-to-body>
      <el-form label-width="90px">
        <el-form-item label="标题" required><el-input v-model="childForm.title" placeholder="子需求标题" /></el-form-item>
        <el-form-item label="类型">
          <el-select v-model="childForm.reqType" style="width: 100%">
            <el-option label="功能需求" value="FUNC" /><el-option label="性能需求" value="PERF" />
            <el-option label="技术需求" value="TECH" /><el-option label="接口需求" value="INTERFACE" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-radio-group v-model="childForm.priority">
            <el-radio value="HIGH">高</el-radio><el-radio value="MEDIUM">中</el-radio><el-radio value="LOW">低</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="负责人">
          <el-select v-model="childForm.ownerId" filterable clearable style="width: 100%">
            <el-option v-for="u in users" :key="u.user_id" :label="u.user_realname" :value="u.user_id" />
          </el-select>
        </el-form-item>
        <el-form-item label="计划完成"><el-date-picker v-model="childForm.planFinish" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
        <el-form-item label="描述"><rich-text v-model="childForm.description" placeholder="子需求说明" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="childDialog = false">取消</el-button>
        <el-button type="primary" @click="doCreateChild">保存</el-button>
      </template>
    </el-dialog>

    <!-- 发起变更：终态需求想改内容，只能走这条路 -->
    <el-dialog v-model="changeDialog" title="发起需求变更" width="620px" append-to-body>
      <el-alert type="info" :closable="false" title="变更内容留空表示不改动该项" description="审批通过后，下面的内容会写回需求并记录到活动" />
      <el-form class="mt8" label-width="100px">
        <el-form-item label="变更类型">
          <el-select v-model="changeForm.changeType" style="width: 100%">
            <el-option label="范围变更" value="SCOPE" /><el-option label="进度变更" value="SCHEDULE" />
            <el-option label="成本变更" value="COST" /><el-option label="其他" value="OTHER" />
          </el-select>
        </el-form-item>
        <el-form-item label="变更原因" required><el-input v-model="changeForm.reason" type="textarea" :rows="2" placeholder="为什么要改" /></el-form-item>
        <el-form-item label="范围影响"><el-input v-model="changeForm.impactScope" placeholder="对需求范围的影响，选填" /></el-form-item>
        <el-form-item label="进度影响"><el-input v-model="changeForm.impactSchedule" placeholder="对工期的影响，选填" /></el-form-item>
        <el-form-item label="新标题"><el-input v-model="changeForm.title" placeholder="留空表示不改动" /></el-form-item>
        <el-form-item label="新描述"><rich-text v-model="changeForm.description" placeholder="留空表示不改动" /></el-form-item>
        <el-form-item label="新验收标准"><rich-text v-model="changeForm.criteria" placeholder="留空表示不改动" /></el-form-item>
        <el-form-item label="新计划完成"><el-date-picker v-model="changeForm.planFinish" value-format="YYYY-MM-DD" style="width: 100%" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="changeDialog = false">取消</el-button>
        <el-button type="primary" @click="doCreateChange">保存草稿</el-button>
        <el-button type="success" @click="doCreateChange(true)">保存并提交审批</el-button>
      </template>
    </el-dialog>

    <!-- 关闭 -->
    <el-dialog v-model="closeDialog" title="关闭需求（不实现）" width="440px" append-to-body>
      <el-form label-width="90px">
        <el-form-item label="关闭原因" required>
          <el-select v-model="closeReason" style="width: 100%">
            <el-option label="重复需求" value="DUPLICATE" /><el-option label="延期处理" value="POSTPONE" />
            <el-option label="已取消" value="CANCEL" /><el-option label="不予实现" value="NOT_DO" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="closeDialog = false">取消</el-button>
        <el-button type="danger" @click="doClose">确认关闭</el-button>
      </template>
    </el-dialog>
  </el-drawer>
</template>

<script setup>
import { ref, reactive, computed, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  rdmRequirementDetailApi, rdmRequirementUpdateApi, rdmReqSubmitReviewApi, rdmReqReviewApi,
  rdmReqStartDevApi, rdmReqSubmitTestApi, rdmReqTestResultApi, rdmReqAcceptApi, rdmReqCloseApi,
  rdmReqFilesApi, rdmReqFileAddApi, rdmReqFileRemoveApi,
  rdmTestCasesApi, rdmTestPlansApi, rdmCommitLinksApi, rdmBugAddApi,
  rdmReqChildrenApi, rdmReqChildAddApi, rdmReqChangeAddApi, rdmReqChangeSubmitApi,
  rdmReqChangeReviewApi, rdmReqChangeCancelApi, rdmReqCommentAddApi
} from '@/api/rdm'
import { useRouter } from 'vue-router'
import RichText from './rich-text.vue'
import { userOptionsApi } from '@/api/system'
import { fileUploadApi, filePreviewUrl } from '@/api/file'

const props = defineProps({
  modelValue: Boolean,
  requirementId: [Number, String],
  currentUserId: [Number, String]
})
const emit = defineEmits(['update:modelValue', 'changed', 'open'])

const visible = ref(props.modelValue)
watch(() => props.modelValue, v => { visible.value = v; if (v) load() })
watch(visible, v => emit('update:modelValue', v))
// 从子需求跳父需求（或反过来）时，抽屉不关，直接换内容
watch(() => props.requirementId, v => { if (v && visible.value) load() })

const loading = ref(false)
const tab = ref('review')
const req = ref({})
const reviews = ref([])
const files = ref([])
const logs = ref([])
const stats = ref({})
const commits = ref([])
const caseExecs = ref([])
const bugs = ref([])
const bugStats = ref({ total: 0, closed: 0, open: 0, rate: null, bySeverity: [] })
const comments = ref([])
const commentDraft = ref('')
const commentLoading = ref(false)
const closure = ref(null)
const health = ref(null)
const pct = (a, b) => (!b ? 0 : Math.min(100, Math.round((a || 0) * 100 / b)))
const changes = ref([])
const children = ref([])
const childrenStats = ref({ total: 0, done: 0 })
const parent = ref(null)
const users = ref([])
const cases = ref([])
const plans = ref([])
const canEdit = ref([])
const editDesc = ref(false)
const editCrit = ref(false)
const descDraft = ref('')
const critDraft = ref('')

const reviewDialog = ref(false)
const reviewPass = ref(true)
const reviewComment = ref('')
const testDialog = ref(false)
const testForm = reactive({ testerId: null, caseIds: [], planId: null, expectFinish: '', remark: '' })
const closeDialog = ref(false)
const closeReason = ref('CANCEL')
const fileCategory = ref('DOC')
const acceptDialog = ref(false)
const acceptPass = ref(true)
const acceptRemark = ref('')
const acceptFiles = ref([])
const acceptForce = ref(false)
const bugDialog = ref(false)
const bugForm = reactive({ title: '', moduleName: '', severity: 'MAJOR', assigneeId: null, description: '' })
const childDialog = ref(false)
const childForm = reactive({ title: '', reqType: 'FUNC', priority: 'MEDIUM', ownerId: null, planFinish: '', description: '' })
const changeDialog = ref(false)
const changeForm = reactive({ changeType: 'SCOPE', reason: '', impactScope: '', impactSchedule: '', title: '', description: '', criteria: '', planFinish: '' })
const router = useRouter()

const criteriaLines = computed(() => (req.value.criteria || '').split('\n').map(s => s.trim()).filter(Boolean))

/** 用例执行统计：全部执行完且全部通过才允许「测试通过」 */
const execStats = computed(() => {
  const s = { total: caseExecs.value.length, pass: 0, fail: 0, block: 0, unexec: 0 }
  caseExecs.value.forEach(c => {
    if (!c.result) s.unexec++
    else if (c.result === 'PASS') s.pass++
    else if (c.result === 'FAIL') s.fail++
    else s.block++
  })
  return s
})
const execRate = computed(() => {
  const s = execStats.value
  return s.total ? Math.round((s.pass / s.total) * 100) : 0
})
const canTestPass = computed(() => execStats.value.total > 0 && execStats.value.unexec === 0
  && execStats.value.fail === 0 && execStats.value.block === 0)
const testPassTip = computed(() => {
  const s = execStats.value
  if (!s.total) return '该需求还没有关联用例'
  if (s.unexec || s.fail || s.block) return `未执行 ${s.unexec} / 失败 ${s.fail} / 阻塞 ${s.block}，需先到测试管理执行完并全部通过`
  return ''
})
const bugOpenCount = computed(() => bugs.value.filter(b => !['CLOSED', 'VERIFIED'].includes(b.status)).length)

const statusLabel = (v) => ({ DRAFT: '草稿', REVIEWING: '评审中', APPROVED: '已批准', DEV: '开发中', TESTING: '测试中', ACCEPTING: '待验收', DONE: '已完成', REJECTED: '已拒绝', CLOSED: '已关闭' }[v] || v)
const statusType = (v) => ({ DRAFT: 'info', REVIEWING: 'warning', APPROVED: 'primary', DEV: 'primary', TESTING: 'warning', ACCEPTING: 'warning', DONE: 'success', REJECTED: 'danger', CLOSED: 'info' }[v] || 'info')
const stageLabel = (v) => ({ WAIT: '未开始', PLANNED: '已排期', DEVELOPING: '开发中', TESTING: '测试中', ACCEPTING: '待验收', RELEASED: '已发布' }[v] || '未开始')
const typeLabel = (v) => ({ FUNC: '功能需求', PERF: '性能需求', TECH: '技术需求', INTERFACE: '接口需求' }[v] || v)
const priorityLabel = (v) => ({ HIGH: '高', MEDIUM: '中', LOW: '低' }[v] || v)
const sourceLabel = (v) => ({ CUSTOMER: '客户提出', INTERNAL: '内部规划', COMPETITOR: '竞品对标', REGULATION: '监管要求' }[v] || v)
const roleLabel = (v) => ({ PRODUCT_OWNER: '产品负责人', TECH_LEAD: '技术负责人' }[v] || v || '评审人')
const actionLabel = (v) => ({ CREATE: '创建', UPDATE: '编辑', REVIEW: '评审', TEST: '测试', ACCEPT: '验收', CLOSE: '关闭', FILE: '附件' }[v] || v)
/** 终态需求：正文只能靠变更单改 */
const frozen = computed(() => ['DONE', 'CLOSED'].includes(req.value.status))
const isHtml = (v) => !!v && /<[a-z][\s\S]*>/i.test(v)
/** v-html 前做一次清洗，防住 script/事件属性这类东西 */
const sanitize = (v) => String(v || '')
  .replace(/<\s*(script|iframe|object|embed|link|style|form|input|button)[\s\S]*?<\s*\/\s*\1\s*>/gi, '')
  .replace(/<\s*\/?\s*(script|iframe|object|embed|link|style|form|input|button)[^>]*>/gi, '')
  .replace(/\son[a-z]+\s*=\s*("[^"]*"|'[^']*'|[^\s>]+)/gi, '')
  .replace(/(href|src)\s*=\s*("|')?\s*javascript:[^"'>]*/gi, '')
const changeTypeLabel = (v) => ({ SCOPE: '范围', SCHEDULE: '进度', COST: '成本', OTHER: '其他' }[v] || v)
const changeStatusLabel = (v) => ({ DRAFT: '草稿', APPROVING: '审批中', APPROVED: '已批准', REJECTED: '已驳回' }[v] || v)
const changeStatusType = (v) => ({ DRAFT: 'info', APPROVING: 'warning', APPROVED: 'success', REJECTED: 'danger' }[v] || 'info')
const severityLabel = (v) => ({ BLOCKER: '致命', MAJOR: '严重', NORMAL: '一般', MINOR: '轻微' }[v] || v)
const bugStatusLabel = (v) => ({ NEW: '新建', ASSIGNED: '已指派', FIXED: '已修复', VERIFIED: '已验证', CLOSED: '已关闭', REJECTED: '已拒绝' }[v] || v)
const categoryLabel = (v) => ({ PRD: 'PRD', PROTOTYPE: '原型', DESIGN: '设计稿', TEST: '提测', ACCEPT: '验收', DOC: '其他' }[v] || v)

function canEditField(f) { return canEdit.value.includes(f) }

/** 按钮可见性：状态 + 是否本轮评审人 */
function can(act) {
  const s = req.value.status
  switch (act) {
    case 'submitReview': return s === 'DRAFT' || s === 'REJECTED'
    case 'review': return s === 'REVIEWING' && isMyReview()
    case 'startDev': return s === 'APPROVED'
    case 'submitTest': return s === 'DEV'
    case 'testResult': return s === 'TESTING'
    case 'accept': return s === 'ACCEPTING'
    case 'close': return !['DONE', 'CLOSED'].includes(s)
    default: return false
  }
}
function isMyReview() {
  const round = req.value.review_round || 1
  return reviews.value.some(r => r.round === round && r.status === 'PENDING' && String(r.reviewer_id) === String(props.currentUserId))
}

async function load() {
  if (!props.requirementId) return
  loading.value = true
  try {
    const d = await rdmRequirementDetailApi(props.requirementId)
    req.value = d.requirement || {}
    reviews.value = d.reviews || []
    files.value = d.files || []
    logs.value = d.logs || []
    stats.value = d.stats || {}
    caseExecs.value = d.caseExecs || []
    bugs.value = d.bugs || []
    bugStats.value = d.bugStats || { total: 0, closed: 0, open: 0, rate: null, bySeverity: [] }
    comments.value = d.comments || []
    closure.value = d.closure || null
    health.value = d.health || null
    changes.value = d.changes || []
    children.value = d.children || []
    childrenStats.value = d.childrenStats || { total: 0, done: 0 }
    parent.value = d.parent || null
    canEdit.value = d.canEdit || []
    descDraft.value = req.value.description || ''
    critDraft.value = req.value.criteria || ''
    const [cs, ps, us, cm] = await Promise.all([
      rdmTestCasesApi({ projectId: req.value.project_id }).catch(() => []),
      rdmTestPlansApi({ projectId: req.value.project_id }).catch(() => []),
      userOptionsApi().catch(() => []),
      rdmCommitLinksApi({ refType: 'REQ', refId: props.requirementId }).catch(() => [])
    ])
    cases.value = cs || []
    plans.value = ps || []
    users.value = us || []
    commits.value = cm || []
  } finally {
    loading.value = false
  }
}
function onClosed() { emit('changed') }

async function saveField(field, value) {
  await rdmRequirementUpdateApi(props.requirementId, { [field]: value })
  ElMessage.success('已保存')
  editDesc.value = false
  editCrit.value = false
  await load()
}
async function submitReview() {
  await ElMessageBox.confirm('提交后将生成评审单并进入流程中心，由产品负责人与技术负责人依次评审', '提交评审', { type: 'warning' })
  await rdmReqSubmitReviewApi(props.requirementId)
  ElMessage.success('已提交评审，评审人可在「流程中心 / 我待办」处理')
  await load()
  emit('changed')
}
function openReview(pass) { reviewPass.value = pass; reviewComment.value = ''; reviewDialog.value = true }
async function doReview() {
  if (!reviewComment.value.trim()) return ElMessage.warning('请填写评审意见')
  await rdmReqReviewApi(props.requirementId, { result: reviewPass.value ? 'pass' : 'reject', comment: reviewComment.value })
  ElMessage.success('已提交评审结论')
  reviewDialog.value = false
  await load()
  emit('changed')
}
async function startDev() {
  await rdmReqStartDevApi(props.requirementId)
  ElMessage.success('已进入开发')
  await load()
  emit('changed')
}
async function openTest() {
  if (!cases.value.length && !(stats.value.caseTotal > 0)) {
    return ElMessage.warning('该需求还没有测试用例，请先到「测试管理」编写用例')
  }
  testForm.testerId = null
  testForm.caseIds = []
  testForm.planId = null
  testDialog.value = true
}
async function doSubmitTest() {
  if (!testForm.testerId) return ElMessage.warning('请选择测试负责人')
  await rdmReqSubmitTestApi(props.requirementId, {
    testerId: testForm.testerId,
    caseIds: testForm.caseIds,
    planId: testForm.planId,
    expectFinish: testForm.expectFinish,
    remark: testForm.remark
  })
  ElMessage.success('已提测')
  testDialog.value = false
  await load()
  emit('changed')
}
async function doTestResult(pass) {
  const remark = pass ? '测试通过' : await ElMessageBox.prompt('打回原因', '测试打回', { inputPattern: /\S+/, inputErrorMessage: '请填写原因' }).then(r => r.value).catch(() => null)
  if (!pass && remark === null) return
  await rdmReqTestResultApi(props.requirementId, { result: pass ? 'pass' : 'reject', remark: typeof remark === 'string' ? remark : '' })
  ElMessage.success(pass ? '已转待验收' : '已打回开发')
  await load()
  emit('changed')
}
function openAccept(pass) {
  acceptPass.value = pass
  acceptRemark.value = ''
  acceptFiles.value = []
  acceptForce.value = false
  acceptDialog.value = true
}
async function doAccept() {
  if (!acceptPass.value && !acceptRemark.value.trim()) return ElMessage.warning('请填写打回原因')
  if (acceptPass.value && bugOpenCount.value > 0 && !acceptForce.value) {
    return ElMessage.warning(`还有 ${bugOpenCount.value} 个缺陷未关闭，请勾选「确认遗留缺陷可接受」或先关闭缺陷`)
  }
  await rdmReqAcceptApi(props.requirementId, {
    result: acceptPass.value ? 'pass' : 'reject',
    remark: acceptRemark.value,
    fileIds: acceptFiles.value.map(f => f.fileId),
    force: acceptForce.value
  })
  ElMessage.success(acceptPass.value ? '验收完成' : '已打回开发')
  acceptDialog.value = false
  await load()
  emit('changed')
}
async function uploadAcceptFile({ file }) {
  try {
    const res = await fileUploadApi(file)
    const id = res?.file_id ?? res?.id ?? res?.data?.file_id ?? res?.data?.id
    if (!id) return ElMessage.error('上传失败：未返回文件ID')
    acceptFiles.value.push({ fileId: id, name: file.name })
  } catch (e) {
    ElMessage.error('上传失败')
  }
}
async function doCreateBug() {
  if (!bugForm.title.trim()) return ElMessage.warning('请填写缺陷标题')
  await rdmBugAddApi({
    projectId: req.value.project_id,
    requirementId: props.requirementId,
    title: bugForm.title,
    moduleName: bugForm.moduleName,
    severity: bugForm.severity,
    assigneeId: bugForm.assigneeId,
    description: bugForm.description
  })
  ElMessage.success('缺陷已登记并关联本需求')
  bugDialog.value = false
  Object.assign(bugForm, { title: '', moduleName: '', severity: 'MAJOR', assigneeId: null, description: '' })
  await load()
  emit('changed')
}
function gotoTest() {
  router.push({ name: 'rdm-test' }).catch(() => router.push('/rdm/test'))
}

/* ==================== 评论 ==================== */
async function submitComment() {
  if (!commentDraft.value.trim()) return ElMessage.warning('请输入评论内容')
  commentLoading.value = true
  try {
    await rdmReqCommentAddApi(props.requirementId, { content: commentDraft.value })
    commentDraft.value = ''
    ElMessage.success('已发表')
    await load()
  } finally {
    commentLoading.value = false
  }
}

/* ==================== 父子需求拆分 ==================== */
function openChild() {
  Object.assign(childForm, { title: '', reqType: 'FUNC', priority: 'MEDIUM', ownerId: null, planFinish: '', description: '' })
  childDialog.value = true
}
async function doCreateChild() {
  if (!childForm.title.trim()) return ElMessage.warning('请填写子需求标题')
  await rdmReqChildAddApi(props.requirementId, { ...childForm })
  ElMessage.success('已拆出子需求')
  childDialog.value = false
  await load()
  emit('changed')
}

/* ==================== 变更单 ==================== */
function openChange() {
  Object.assign(changeForm, { changeType: 'SCOPE', reason: '', impactScope: '', impactSchedule: '', title: '', description: '', criteria: '', planFinish: '' })
  changeDialog.value = true
}
async function doCreateChange(submit) {
  if (!changeForm.reason.trim()) return ElMessage.warning('请填写变更原因')
  const empty = !changeForm.title.trim() && !stripTags(changeForm.description) && !stripTags(changeForm.criteria) && !changeForm.planFinish
  if (empty) return ElMessage.warning('请至少填写一项变更后的内容')
  const res = await rdmReqChangeAddApi(props.requirementId, {
    changeType: changeForm.changeType,
    reason: changeForm.reason,
    impactScope: changeForm.impactScope,
    impactSchedule: changeForm.impactSchedule,
    title: changeForm.title,
    description: changeForm.description,
    criteria: changeForm.criteria,
    planFinish: changeForm.planFinish
  })
  changeDialog.value = false
  if (submit) {
    await rdmReqChangeSubmitApi(res.changeId)
    ElMessage.success('变更单已提交审批')
  } else {
    ElMessage.success('变更单已存为草稿')
  }
  await load()
  emit('changed')
}
async function submitChange(row) {
  await ElMessageBox.confirm(`提交「${row.change_code}」进入审批？`, '变更审批', { type: 'warning' })
  await rdmReqChangeSubmitApi(row.change_id)
  ElMessage.success('已提交审批')
  await load()
  emit('changed')
}
async function reviewChange(row, pass) {
  const advice = pass ? '同意变更' : await ElMessageBox.prompt('驳回原因', '变更驳回', {
    inputPattern: /\S+/, inputErrorMessage: '请填写原因'
  }).then(r => r.value).catch(() => null)
  if (!pass && advice === null) return
  await rdmReqChangeReviewApi(row.change_id, { result: pass ? 'pass' : 'reject', advice: typeof advice === 'string' ? advice : '' })
  ElMessage.success(pass ? '变更已批准，内容已写回需求' : '变更已驳回')
  await load()
  emit('changed')
}
async function cancelChange(row) {
  await ElMessageBox.confirm(`作废变更单「${row.change_code}」？`, '作废', { type: 'warning' })
  await rdmReqChangeCancelApi(row.change_id)
  ElMessage.success('已作废')
  await load()
  emit('changed')
}
const stripTags = (v) => String(v || '').replace(/<[^>]*>/g, '').trim()
async function doClose() {
  await rdmReqCloseApi(props.requirementId, { reason: closeReason.value })
  ElMessage.success('已关闭')
  closeDialog.value = false
  await load()
  emit('changed')
}
async function uploadFile({ file }) {
  try {
    const res = await fileUploadApi(file)
    const id = res?.file_id ?? res?.id ?? res?.data?.file_id ?? res?.data?.id
    if (!id) return ElMessage.error('上传失败：未返回文件ID')
    await rdmReqFileAddApi(props.requirementId, { fileId: id, fileName: file.name, category: fileCategory.value })
    ElMessage.success('已上传')
    files.value = await rdmReqFilesApi(props.requirementId)
    emit('changed')
  } catch (e) {
    ElMessage.error('上传失败')
  }
}
function previewFile(row) { window.open(filePreviewUrl(row.file_id), '_blank') }
async function removeFile(row) {
  await ElMessageBox.confirm(`移除附件「${row.file_name}」？`, '移除', { type: 'warning' })
  await rdmReqFileRemoveApi(props.requirementId, row.file_id)
  files.value = await rdmReqFilesApi(props.requirementId)
  emit('changed')
}
</script>

<style scoped>
.req-detail { padding: 4px 2px; }
.detail-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; border-bottom: 1px solid var(--oa-border, #e4e7ed); padding-bottom: 10px; }
.head-left { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.head-left .code { font-size: 12px; color: #909399; font-family: Consolas, monospace; }
.head-left .title { margin: 0; font-size: 18px; font-weight: 600; color: #303133; }
.head-left .proj { font-size: 12px; color: #909399; }
.head-actions { display: flex; gap: 8px; flex-wrap: wrap; }
.detail-body { display: flex; gap: 16px; margin-top: 12px; }
.body-main { flex: 1; min-width: 0; }
.body-side { width: 260px; border-left: 1px solid var(--oa-border, #e4e7ed); padding-left: 14px; }
.block { margin-bottom: 16px; }
.block-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; }
.block-head h3 { margin: 0; font-size: 15px; font-weight: 600; color: #303133; }
.rich-text { white-space: pre-wrap; font-size: 14px; color: #606266; line-height: 1.7; background: #fafafa; border: 1px solid #ebeef5; border-radius: 6px; padding: 10px; }
.criteria { margin: 0; padding-left: 18px; font-size: 14px; color: #606266; line-height: 1.8; }
.file-bar { display: flex; gap: 8px; align-items: center; margin-bottom: 8px; flex-wrap: wrap; }
.side-title { margin: 0 0 8px; font-size: 13px; font-weight: 600; color: #303133; }
.side-title:not(:first-child) { margin-top: 14px; }
.prop { display: flex; justify-content: space-between; font-size: 13px; color: #606266; padding: 4px 0; }
.prop span { color: #909399; }
.tl-row { display: flex; align-items: center; gap: 8px; font-size: 13px; }
.tl-comment { font-size: 13px; color: #606266; margin-top: 2px; white-space: pre-wrap; }
.tl-diff { font-size: 12px; margin-top: 2px; }
.tl-diff .field { color: #909399; margin-right: 6px; }
.tl-diff .old { color: #f56c6c; text-decoration: line-through; }
.tl-diff .new { color: #67c23a; }
.muted { color: #909399; font-size: 12px; }
.mt8 { margin-top: 8px; }
.exec-bar { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap; }
.exec-progress { width: 180px; }
.file-tag { margin-right: 6px; }
.bug-stat { display: flex; align-items: center; gap: 22px; flex-wrap: wrap; padding: 10px 14px; margin-bottom: 10px; background: #fafcff; border: 1px solid #ebeef5; border-radius: 4px; }
.bs-item { display: flex; flex-direction: column; align-items: flex-start; }
.bs-num { font-size: 18px; font-weight: 600; color: #303133; line-height: 1.2; }
.bs-num.ok { color: #67c23a; }
.bs-num.warn { color: #e6a23c; }
.bs-label { font-size: 12px; color: #909399; }
.bs-sev { display: flex; gap: 6px; flex-wrap: wrap; margin-left: auto; }
.bs-sev-item { margin: 0; }
.cmt-input { max-width: 720px; }
.cmt-item { padding: 10px 0; border-bottom: 1px dashed #ebeef5; }
.cmt-head { display: flex; align-items: center; gap: 10px; }
.cmt-name { font-size: 13px; font-weight: 600; color: #303133; }
.cmt-body { margin-top: 4px; font-size: 13px; color: #606266; line-height: 1.7; white-space: pre-wrap; word-break: break-word; }
.health-box { display: flex; align-items: center; gap: 18px; padding: 10px 14px; background: #fafcff; border: 1px solid #ebeef5; border-left: 3px solid #67c23a; border-radius: 4px; }
.health-box.hc-watch { border-left-color: #409eff; }
.health-box.hc-warn { border-left-color: #e6a23c; }
.health-box.hc-risk { border-left-color: #f56c6c; }
.hb-score { display: flex; align-items: baseline; gap: 6px; }
.hb-num { font-size: 26px; font-weight: 700; color: #4b9a5b; line-height: 1; }
.hc-watch .hb-num { color: #409eff; }
.hc-warn .hb-num { color: #e6a23c; }
.hc-risk .hb-num { color: #f56c6c; }
.hb-level { font-size: 13px; color: #909399; }
.hb-reasons { display: flex; gap: 6px; flex-wrap: wrap; margin-left: auto; }
.chain-list { display: flex; flex-direction: column; gap: 6px; margin-top: 10px; }
.chain-row { display: flex; align-items: center; gap: 8px; font-size: 12px; }
.chain-label { width: 28px; color: #909399; }
.chain-bar { flex: 1; max-width: 320px; height: 6px; background: #ebeef5; border-radius: 3px; overflow: hidden; }
.chain-fill { display: block; height: 100%; border-radius: 3px; }
.c-task { background: #409eff; }
.c-case { background: #67c23a; }
.c-bug { background: #e6a23c; }
.chain-val { width: 52px; text-align: right; color: #303133; }
.cv-total { color: #c0c4cc; }
</style>
