<!--
  发起流程页（全类型通用）：请假 / 报销 / 出差 / 加班 / 转正 / 离职 / 公文收发 / 办公用品 / 会议室 / 工作汇报 / 考勤补卡…
  两步式交互：
    ①activeStep=0 选类型（类型清单来自 /api/process/types，按分组渲染）；
    ②activeStep=1 填表单（同一套容器，按 selectedType 切换 12 个专属表单块），提交后回流程中心。
  AI 能力（均为可选增强，失败不阻断手工填单）：
    · 一句话智能填单：POST /api/ai/form/fill 解析出字段 →「应用到表单」回填；
    · 语音填单：浏览器录音 → 转 16k 单声道 WAV → 后端转文字再走填单；
    · 提交前预检：POST /api/ai/form/precheck 给出风险提示。
  分工：本页只做展示与调用，语义解析、字段校验、审批链生成全部在 oa-cloud-process / oa-cloud-ai 完成。
-->
<template>
  <div class="page-container">
    <!-- 页头 + 步骤：动态 Hero -->
    <div class="process-hero mb-16" v-show="!(activeStep === 1 && ['official_outgoing', 'official_incoming', 'office_supplies', 'meeting_room', 'work_report', 'holiday', 'bursement', 'evection', 'overtime', 'regular', 'resign', 'attendance_patch'].includes(selectedType))">
      <div class="hero-top">
        <div class="hero-title-wrap">
          <div class="hero-icon">
            <el-icon :size="22"><Promotion /></el-icon>
          </div>
          <div>
            <h2 class="hero-title">新建流程</h2>
            <p class="hero-sub">选择流程类型，填写申请信息并提交审批</p>
          </div>
        </div>
      </div>

      <!-- 自定义步骤指示器 -->
      <div class="hero-steps">
        <template v-for="(s, i) in heroSteps" :key="s.title">
          <div class="hero-step" :class="stepState(i)">
            <div class="hero-step-node">
              <el-icon v-if="i < activeStep" :size="15"><Check /></el-icon>
              <component v-else :is="s.icon" :size="15" />
              <span v-if="i === activeStep" class="hero-step-pulse"></span>
            </div>
            <div class="hero-step-text">
              <span class="hero-step-title">{{ s.title }}</span>
              <span class="hero-step-desc">{{ s.desc }}</span>
            </div>
          </div>
          <div v-if="i < heroSteps.length - 1" class="hero-step-line" :class="{ done: i < activeStep }">
            <span class="hero-step-line-fill"></span>
          </div>
        </template>
      </div>
    </div>

    <!-- AI 助手：智能填单 / 语音输入 / 合规预审（仅支持智能填单的类型显示，其余类型整块隐藏） -->
    <div class="card-box mb-16" v-show="activeStep === 1 && aiSupported">
      <div class="flex-between mb-16">
        <h3 style="margin:0;">
          <el-icon style="vertical-align:-3px;margin-right:6px;color:#409EFF;"><MagicStick /></el-icon>
          AI 填单助手
        </h3>
        <el-tag v-if="aiSupported" type="success" effect="light" size="small">
          支持「{{ currentTypeLabel }}」智能识别
        </el-tag>
        <el-tag v-else type="info" effect="light" size="small">
          「{{ currentTypeLabel }}」暂不支持智能填单，可用语音输入
        </el-tag>
      </div>

      <el-input
        v-model="aiDescription"
        type="textarea" :rows="2" resize="none"
        placeholder="用一句话描述你要办理的事项，例如：下周三到周五请事假，家里有事需要处理"
      />
      <div style="display:flex;align-items:center;gap:8px;margin-top:8px;">
        <el-button
          type="primary" :icon="MagicStick" :loading="aiFillLoading"
          :disabled="!aiSupported || !aiDescription.trim()"
          @click="runAiFill"
        >
          AI 智能填单
        </el-button>
        <el-button
          :icon="Microphone" :loading="aiSpeechLoading"
          :title="voiceBlockReason || '点击开始录音，再次点击结束'"
          @click="startVoiceInput"
        >
          语音输入
        </el-button>
        <el-button :icon="CircleCheck" :loading="aiPrecheckLoading" @click="runAiPrecheck">
          合规预审
        </el-button>
        <el-button v-if="aiResult.note" text @click="aiResult = {}">清空结果</el-button>
      </div>

      <!-- 填单结果 -->
      <div v-if="aiResult.fields && Object.keys(aiResult.fields).length" class="mt-8">
        <div style="font-size:12px;color:#909399;margin-bottom:6px;">识别结果（请核对后再应用）</div>
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item v-for="(v, k) in aiResult.fields" :key="k" :label="aiFieldLabel(k)">
            {{ v }}
          </el-descriptions-item>
        </el-descriptions>
        <div v-if="aiResult.missing?.length" style="font-size:12px;color:#E6A23C;margin-top:6px;">
          待补充：{{ aiResult.missing.join('、') }}
        </div>
        <el-button type="primary" size="small" class="mt-8" @click="applyAiFields">
          应用到表单
        </el-button>
      </div>
      <div v-if="aiResult.note" style="font-size:12px;color:#909399;margin-top:6px;">
        {{ aiResult.note }}
      </div>

      <!-- 合规预审结果 -->
      <div v-if="aiPrecheck.issues?.length" class="mt-8">
        <div style="font-size:12px;color:#909399;margin-bottom:6px;">
          预审结果：
          <el-tag :type="aiPrecheck.passed ? 'success' : 'danger'" size="small">
            {{ aiPrecheck.passed ? '未发现严重问题' : '存在需要修改的问题' }}
          </el-tag>
          <span v-if="aiPrecheck.summary" style="margin-left:6px;">{{ aiPrecheck.summary }}</span>
        </div>
        <el-alert
          v-for="(issue, i) in aiPrecheck.issues" :key="i"
          :type="issue.level === 'high' ? 'error' : (issue.level === 'medium' ? 'warning' : 'info')"
          :closable="false" show-icon style="margin-bottom:6px;"
          :title="issue.message"
        >
          <div v-if="issue.suggestion" style="font-size:12px;">建议：{{ issue.suggestion }}</div>
        </el-alert>
      </div>
      <div v-else-if="aiPrecheckChecked" style="font-size:12px;color:#67C23A;margin-top:6px;">
        合规预审通过，未发现问题
      </div>
    </div>

    <!-- 步骤1：选择类型 -->
    <div class="card-box type-select-panel mb-16" v-show="activeStep === 0">
      <div class="type-select-head">
        <div>
          <h3 class="type-select-title">请选择流程类型</h3>
          <p class="type-select-sub">共 {{ processTypes.length }} 种业务，点击卡片开始填写</p>
        </div>
        <div class="type-select-hint">
          <el-icon><Right /></el-icon>
          <span>选择后进入下一步</span>
        </div>
      </div>

      <div class="type-groups">
        <section v-for="g in groupedTypes" :key="g.key" class="type-group">
          <div class="type-group-head">
            <span class="type-group-dot" :style="{ background: g.color }"></span>
            <span class="type-group-name">{{ g.name }}</span>
            <span class="type-group-line"></span>
            <span class="type-group-count">{{ g.items.length }}</span>
          </div>
          <div class="type-grid">
            <div
              v-for="t in g.items"
              :key="t.code"
              class="type-card"
              :class="{ active: selectedType === t.code }"
              @click="selectType(t.code)"
            >
              <div class="type-icon" :style="{ color: t.color }">
                <el-icon :size="26"><component :is="t.icon" /></el-icon>
              </div>
              <div class="type-name">{{ t.label }}</div>
              <div class="check-icon" v-if="selectedType === t.code">
                <el-icon :size="18"><CircleCheckFilled /></el-icon>
              </div>
            </div>
          </div>
        </section>
      </div>
    </div>

    <!-- 步骤2：工作汇报 -->
    <!-- 工作汇报表单：统计周期 + 已完成工作（多行）+ 下阶段计划 + 附件 -->
    <div v-if="activeStep === 1 && selectedType === 'work_report'" class="outgoing-document incoming-document work-report-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>工作汇报</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta">
          <span>单据编号：{{ workReportDocumentNo }}</span>
          <span>申请人：{{ currentUserName }}</span>
          <span>申请日期：{{ today }}</span>
          <span>所属单位：{{ currentCompany }}</span>
          <span>所属部门：{{ currentDepartment }}</span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">基本信息</div>
          <el-form class="outgoing-form" label-width="88px">
            <el-row :gutter="24">
              <el-col :span="6"><el-form-item label="汇报类型" required><el-select v-model="formData.reportPeriod" style="width:100%"><el-option label="日报" value="日报" /><el-option label="周报" value="周报" /><el-option label="月报" value="月报" /></el-select></el-form-item></el-col>
              <el-col :span="6"><el-form-item label="开始日期" required><el-date-picker v-model="formData.reportStartDate" type="date" value-format="YYYY-MM-DD" style="width:100%" /></el-form-item></el-col>
              <el-col :span="6"><el-form-item label="结束日期" required><el-date-picker v-model="formData.reportEndDate" type="date" value-format="YYYY-MM-DD" style="width:100%" /></el-form-item></el-col>
            </el-row>
            <el-row :gutter="24"><el-col :span="12"><el-form-item label="标题"><el-input v-model="formData.reportTitle" maxlength="100" placeholder="请输入标题（可选，默认自动生成）" /></el-form-item></el-col></el-row>
            <el-form-item label="工作总结"><el-input v-model="formData.workSummary" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="请输入工作总结补充说明（可选，工作项已在下方单独填写）" /></el-form-item>
            <el-form-item label="工作计划"><el-input v-model="formData.workPlanSummary" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="请输入工作计划补充说明（可选，计划项已在下方单独填写）" /></el-form-item>
            <el-form-item label="问题/协调事项"><el-input v-model="formData.reportIssues" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="请输入遇到的问题或需要协调的事项" /></el-form-item>
            <el-form-item label="备注"><el-input v-model="formData.reportRemark" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="请输入备注" /></el-form-item>
          </el-form>
        </section>

        <section class="outgoing-section work-report-table-section">
          <div class="section-caption">已完成工作</div>
          <el-button class="work-report-add-button" type="primary" @click="addCompletedWork">添加工作项</el-button>
          <el-table :data="completedWorkItems" border class="outgoing-attachment-table" empty-text="暂无数据">
            <el-table-column type="index" label="序号" width="68" align="center" />
            <el-table-column label="工作内容" min-width="340"><template #default="{ row }"><el-input v-model="row.content" maxlength="500" placeholder="请输入已完成的工作内容" /></template></el-table-column>
            <el-table-column label="完成进度" width="200"><template #default="{ row }"><el-input-number v-model="row.progress" :min="0" :max="100" :precision="0" controls-position="right" style="width:140px" /><span class="progress-unit">%</span></template></el-table-column>
            <el-table-column label="操作" width="80" align="center"><template #default="{ $index }"><el-tooltip content="删除工作项"><el-button link type="danger" :icon="Delete" aria-label="删除工作项" @click="removeCompletedWork($index)" /></el-tooltip></template></el-table-column>
          </el-table>
        </section>

        <section class="outgoing-section work-report-table-section">
          <div class="section-caption">工作计划</div>
          <el-button class="work-report-add-button" type="primary" @click="addWorkPlanItem">添加计划项</el-button>
          <el-table :data="workPlanItems" border class="outgoing-attachment-table" empty-text="暂无数据">
            <el-table-column type="index" label="序号" width="68" align="center" />
            <el-table-column label="计划内容" min-width="480"><template #default="{ row }"><el-input v-model="row.content" maxlength="500" placeholder="请输入计划内容" /></template></el-table-column>
            <el-table-column label="操作" width="80" align="center"><template #default="{ $index }"><el-tooltip content="删除计划项"><el-button link type="danger" :icon="Delete" aria-label="删除计划项" @click="removeWorkPlanItem($index)" /></el-tooltip></template></el-table-column>
          </el-table>
        </section>

        <section class="outgoing-section attachment-section">
          <div class="section-caption">附件信息</div>
          <el-upload :show-file-list="false" :http-request="uploadWorkReportAttachment" multiple><el-button type="primary" :icon="Upload">上传附件</el-button></el-upload>
          <el-table :data="workReportAttachments" border class="outgoing-attachment-table" empty-text="暂无数据">
            <el-table-column type="index" label="序号" width="64" align="center" />
            <el-table-column prop="fileName" label="文件名" min-width="220" show-overflow-tooltip />
            <el-table-column label="文件大小" width="120"><template #default="{ row }">{{ formatAttachmentSize(row.fileSize) }}</template></el-table-column>
            <el-table-column prop="fileType" label="文件类型" width="130" show-overflow-tooltip />
            <el-table-column prop="uploadTime" label="上传时间" width="180" />
            <el-table-column label="备注" min-width="160"><template #default="{ row }"><el-input v-model="row.remark" maxlength="100" placeholder="填写备注" /></template></el-table-column>
            <el-table-column label="操作" width="80" align="center"><template #default="{ $index }"><el-tooltip content="删除附件"><el-button link type="danger" :icon="Delete" aria-label="删除附件" @click="removeWorkReportAttachment($index)" /></el-tooltip></template></el-table-column>
          </el-table>
        </section>
      </main>
      <footer class="outgoing-actions">
        <el-button type="primary" :loading="submittingWorkReport" @click="submitWorkReport">提交</el-button>
        <el-button @click="saveWorkReportDraft">保存</el-button>
        <el-button @click="closeWorkReport">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：会议室预定申请 -->
    <!-- 会议室预定表单：会议室（含容纳人数提示）+ 起止时间 + 参会人 + 议题 -->
    <div v-if="activeStep === 1 && selectedType === 'meeting_room'" class="outgoing-document incoming-document meeting-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>会议室预定申请单</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta">
          <span>单据编号：{{ meetingDocumentNo }}</span>
          <span>申请人：{{ currentUserName }}</span>
          <span>申请日期：{{ today }}</span>
          <span>所属单位：{{ currentCompany }}</span>
          <span>所属部门：{{ currentDepartment }}</span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">基本信息</div>
          <el-form class="outgoing-form" label-width="88px">
            <el-row :gutter="24">
              <el-col :span="6"><el-form-item label="会议室" required><el-select v-model="formData.meetingRoom" filterable style="width:100%" placeholder="请选择会议室"><el-option v-for="room in meetingRooms" :key="room.roomId" :label="room.roomName" :value="room.roomName" /></el-select></el-form-item></el-col>
              <el-col :span="6"><el-form-item label="会议室位置"><el-input :model-value="selectedMeetingRoom?.location || ''" disabled /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="会议主题" required><el-input v-model="formData.meetingTheme" maxlength="100" placeholder="请输入会议主题" /></el-form-item></el-col>
            </el-row>
            <el-row :gutter="24">
              <el-col :span="6"><el-form-item label="会议开始时间" required><el-date-picker v-model="formData.startTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" :disabled-date="disableTimeStartDate" style="width:100%" placeholder="不能早于今天" /></el-form-item></el-col>
              <el-col :span="6"><el-form-item label="会议结束时间" required><el-date-picker v-model="formData.endTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" :disabled-date="disableTimeEndDate" style="width:100%" placeholder="不能早于开始时间" /></el-form-item></el-col>
              <el-col :span="6"><el-form-item label="主持人" required><el-select v-model="formData.meetingHost" filterable style="width:100%" placeholder="请选择主持人"><el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.name" /></el-select></el-form-item></el-col>
              <el-col :span="6"><el-form-item label="会议提醒"><el-select v-model="formData.meetingReminder" style="width:100%" placeholder="请选择会议提醒方式"><el-option label="不提醒" value="不提醒" /><el-option label="开始前15分钟" value="开始前15分钟" /><el-option label="开始前30分钟" value="开始前30分钟" /><el-option label="开始前1小时" value="开始前1小时" /></el-select></el-form-item></el-col>
            </el-row>
            <el-row :gutter="24"><el-col :span="12"><el-form-item label="参会人员"><el-select v-model="formData.meetingParticipants" multiple filterable collapse-tags style="width:100%" placeholder="请选择参会人员"><el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.name" /></el-select></el-form-item></el-col></el-row>
            <el-form-item label="会议说明"><el-input v-model="formData.meetingDescription" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="请输入会议备注信息（如会议议程、注意事项等）" /></el-form-item>
            <el-form-item label="申请备注"><el-input v-model="formData.meetingRemark" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="请输入申请备注" /></el-form-item>
          </el-form>
        </section>

        <section class="outgoing-section attachment-section">
          <div class="section-caption">附件信息</div>
          <el-upload :show-file-list="false" :http-request="uploadMeetingAttachment" multiple><el-button type="primary" :icon="Upload">上传附件</el-button></el-upload>
          <el-table :data="meetingAttachments" border class="outgoing-attachment-table" empty-text="暂无数据">
            <el-table-column type="index" label="序号" width="64" align="center" />
            <el-table-column prop="fileName" label="文件名" min-width="220" show-overflow-tooltip />
            <el-table-column label="文件大小" width="120"><template #default="{ row }">{{ formatAttachmentSize(row.fileSize) }}</template></el-table-column>
            <el-table-column prop="fileType" label="文件类型" width="130" show-overflow-tooltip />
            <el-table-column prop="uploadTime" label="上传时间" width="180" />
            <el-table-column label="备注" min-width="160"><template #default="{ row }"><el-input v-model="row.remark" maxlength="100" placeholder="填写备注" /></template></el-table-column>
            <el-table-column label="操作" width="80" align="center"><template #default="{ $index }"><el-tooltip content="删除附件"><el-button link type="danger" :icon="Delete" aria-label="删除附件" @click="removeMeetingAttachment($index)" /></el-tooltip></template></el-table-column>
          </el-table>
        </section>
      </main>
      <footer class="outgoing-actions">
        <el-button type="primary" :loading="submittingMeeting" @click="submitMeetingApplication">提交</el-button>
        <el-button @click="saveMeetingDraft">保存</el-button>
        <el-button @click="closeMeetingApplication">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：办公用品领用申请 -->
    <!-- 办公用品领用表单：领用日期 + 明细行（物品/数量/单价）+ 合计 -->
    <div v-if="activeStep === 1 && selectedType === 'office_supplies'" class="outgoing-document incoming-document office-supplies-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>办公用品领用申请单</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta">
          <span>单据编号：{{ officeSupplyDocumentNo }}</span>
          <span>申请人：{{ currentUserName }}</span>
          <span>申请日期：{{ today }}</span>
          <span>所属单位：{{ currentCompany }}</span>
          <span>所属部门：{{ currentDepartment }}</span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">基本信息</div>
          <el-form class="outgoing-form" label-width="88px">
            <el-row :gutter="24">
              <el-col :span="8"><el-form-item label="领用日期" required><el-date-picker v-model="formData.supplyReceiveDate" type="date" value-format="YYYY-MM-DD" :disabled-date="disableTimeStartDate" style="width:100%" placeholder="不能早于今天" /></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="使用类型" required><el-select v-model="formData.supplyUseType" style="width:100%"><el-option label="个人使用" value="个人使用" /><el-option label="部门使用" value="部门使用" /><el-option label="项目使用" value="项目使用" /></el-select></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="领取方式" required><el-select v-model="formData.supplyReceiveMethod" style="width:100%"><el-option label="自取" value="自取" /><el-option label="配送" value="配送" /></el-select></el-form-item></el-col>
            </el-row>
            <el-form-item label="申请事由" required><el-input v-model="formData.supplyReason" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="请输入申请事由" /></el-form-item>
            <el-form-item label="备注"><el-input v-model="formData.supplyRemark" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="请输入备注" /></el-form-item>
          </el-form>
        </section>

        <section class="outgoing-section supply-detail-section">
          <div class="section-caption">领用明细</div>
          <el-button class="supply-add-button" type="primary" @click="addSupplyItem">添加办公用品</el-button>
          <el-table :data="supplyItems" border class="outgoing-attachment-table" empty-text="暂无数据">
            <el-table-column type="index" label="序号" width="70" align="center" />
            <el-table-column label="物品名称" min-width="200"><template #default="{ row }"><el-input v-model="row.name" maxlength="100" placeholder="请输入物品名称" /></template></el-table-column>
            <el-table-column label="规格型号" min-width="180"><template #default="{ row }"><el-input v-model="row.specification" maxlength="100" placeholder="请输入规格型号" /></template></el-table-column>
            <el-table-column label="计量单位" width="120"><template #default="{ row }"><el-select v-model="row.unit" placeholder="单位"><el-option label="个" value="个" /><el-option label="支" value="支" /><el-option label="本" value="本" /><el-option label="包" value="包" /><el-option label="盒" value="盒" /></el-select></template></el-table-column>
            <el-table-column label="管理类型" width="140"><template #default="{ row }"><el-select v-model="row.managementType" placeholder="类型"><el-option label="低值易耗品" value="低值易耗品" /><el-option label="办公耗材" value="办公耗材" /><el-option label="固定资产" value="固定资产" /></el-select></template></el-table-column>
            <el-table-column label="领用数量" width="140"><template #default="{ row }"><el-input-number v-model="row.quantity" :min="1" :precision="0" style="width:100%" /></template></el-table-column>
            <el-table-column label="操作" width="80" align="center"><template #default="{ $index }"><el-tooltip content="删除"><el-button link type="danger" :icon="Delete" aria-label="删除" @click="removeSupplyItem($index)" /></el-tooltip></template></el-table-column>
          </el-table>
        </section>

        <section class="outgoing-section attachment-section">
          <div class="section-caption">附件信息</div>
          <el-upload :show-file-list="false" :http-request="uploadSupplyAttachment" multiple>
            <el-button type="primary" :icon="Upload">上传附件</el-button>
          </el-upload>
          <el-table :data="supplyAttachments" border class="outgoing-attachment-table" empty-text="暂无数据">
            <el-table-column type="index" label="序号" width="64" align="center" />
            <el-table-column prop="fileName" label="文件名" min-width="220" show-overflow-tooltip />
            <el-table-column label="文件大小" width="120"><template #default="{ row }">{{ formatAttachmentSize(row.fileSize) }}</template></el-table-column>
            <el-table-column prop="fileType" label="文件类型" width="130" show-overflow-tooltip />
            <el-table-column prop="uploadTime" label="上传时间" width="180" />
            <el-table-column label="备注" min-width="160"><template #default="{ row }"><el-input v-model="row.remark" maxlength="100" placeholder="填写备注" /></template></el-table-column>
            <el-table-column label="操作" width="80" align="center"><template #default="{ $index }"><el-tooltip content="删除附件"><el-button link type="danger" :icon="Delete" aria-label="删除附件" @click="removeSupplyAttachment($index)" /></el-tooltip></template></el-table-column>
          </el-table>
        </section>
      </main>

      <footer class="outgoing-actions">
        <el-button type="primary" :loading="submittingSupply" @click="submitSupplyApplication">提交</el-button>
        <el-button @click="saveSupplyDraft">保存</el-button>
        <el-button @click="closeSupplyApplication">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：公文收文 -->
    <!-- 收文登记表单：来文单位/文号/密级/份数 + 正文件 + 拟办意见（走公文版式渲染） -->
    <div v-if="activeStep === 1 && selectedType === 'official_incoming'" class="outgoing-document incoming-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>公文收文</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta">
          <span>单据编号：{{ incomingDocumentNo }}</span>
          <span>申请人：{{ currentUserName }}</span>
          <span>申请日期：{{ today }}</span>
          <span>所属单位：{{ currentCompany }}</span>
          <span>所属部门：{{ currentDepartment }}</span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">基本信息</div>
          <el-form class="outgoing-form" label-width="88px">
            <el-row :gutter="24">
              <el-col :span="8"><el-form-item label="收文类型"><el-select v-model="formData.incomingType" style="width:100%"><el-option label="主送（需办理）" value="主送（需办理）" /><el-option label="抄送（阅知）" value="抄送（阅知）" /><el-option label="内部传阅" value="内部传阅" /></el-select></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="来文字号"><el-input v-model="formData.documentNumber" maxlength="50" placeholder="请输入来文字号" /></el-form-item></el-col>
            </el-row>
            <el-form-item label="公文标题" required><el-input v-model="formData.documentTitle" maxlength="100" placeholder="请输入公文标题" /></el-form-item>
            <el-row :gutter="24">
              <el-col :span="6"><el-form-item label="密级"><el-select v-model="formData.documentSecurity" style="width:100%"><el-option label="公开" value="公开" /><el-option label="内部" value="内部" /><el-option label="秘密" value="秘密" /><el-option label="机密" value="机密" /></el-select></el-form-item></el-col>
              <el-col :span="6"><el-form-item label="紧急程度"><el-select v-model="formData.documentUrgency" style="width:100%"><el-option label="普通" value="普通" /><el-option label="加急" value="加急" /><el-option label="特急" value="特急" /></el-select></el-form-item></el-col>
              <el-col :span="6"><el-form-item label="收文日期" required><el-date-picker v-model="formData.receivedDate" type="date" value-format="YYYY-MM-DD" style="width:100%" /></el-form-item></el-col>
              <el-col :span="6"><el-form-item label="收文部门"><el-input :model-value="formData.incomingReceiveDept || currentDepartment" disabled /></el-form-item></el-col>
            </el-row>
            <el-row :gutter="24">
              <el-col :span="6"><el-form-item label="主办人"><el-input v-model="formData.incomingHandler" maxlength="50" placeholder="请输入主办人姓名" /></el-form-item></el-col>
            </el-row>
            <el-form-item label="领导批示"><el-input v-model="formData.leadershipInstruction" type="textarea" :rows="2" maxlength="1000" show-word-limit placeholder="请输入领导批示" /></el-form-item>
            <el-form-item label="办理结果"><el-input v-model="formData.handlingResult" type="textarea" :rows="2" maxlength="1000" show-word-limit placeholder="请输入办理结果" /></el-form-item>
            <el-row :gutter="24">
              <el-col :span="6"><el-form-item label="办理期限"><el-date-picker v-model="formData.handlingDeadline" type="date" value-format="YYYY-MM-DD" style="width:100%" /></el-form-item></el-col>
            </el-row>
            <el-form-item label="内容摘要"><el-input v-model="formData.contentSummary" type="textarea" :rows="2" maxlength="1000" show-word-limit placeholder="请输入内容摘要" /></el-form-item>
            <el-form-item label="备注"><el-input v-model="formData.incomingRemark" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="请输入备注" /></el-form-item>
          </el-form>
        </section>

        <section class="outgoing-section attachment-section">
          <div class="section-caption">附件信息</div>
          <el-upload :show-file-list="false" :http-request="uploadIncomingAttachment" multiple>
            <el-button type="primary" :icon="Upload">上传附件</el-button>
          </el-upload>
          <el-table :data="incomingAttachments" border class="outgoing-attachment-table" empty-text="暂无数据">
            <el-table-column type="index" label="序号" width="64" align="center" />
            <el-table-column prop="fileName" label="文件名" min-width="220" show-overflow-tooltip />
            <el-table-column label="文件大小" width="120"><template #default="{ row }">{{ formatAttachmentSize(row.fileSize) }}</template></el-table-column>
            <el-table-column prop="fileType" label="文件类型" width="130" show-overflow-tooltip />
            <el-table-column prop="uploadTime" label="上传时间" width="180" />
            <el-table-column label="备注" min-width="160"><template #default="{ row }"><el-input v-model="row.remark" maxlength="100" placeholder="填写备注" /></template></el-table-column>
            <el-table-column label="操作" width="80" align="center"><template #default="{ $index }"><el-tooltip content="删除附件"><el-button link type="danger" :icon="Delete" aria-label="删除附件" @click="removeIncomingAttachment($index)" /></el-tooltip></template></el-table-column>
          </el-table>
        </section>

        <section class="outgoing-section incoming-official-section">
          <div class="section-caption">正式公文</div>
          <el-upload class="incoming-official-upload" drag :show-file-list="false" :http-request="uploadIncomingOfficialFile" accept=".pdf,.doc,.docx">
            <template v-if="incomingOfficialFile">
              <el-icon class="official-file-icon"><DocumentChecked /></el-icon>
              <div class="official-file-name">{{ incomingOfficialFile.fileName }}</div>
              <div class="official-file-help">已上传，点击可重新上传</div>
            </template>
            <template v-else>
              <el-icon class="official-file-icon"><UploadFilled /></el-icon>
              <div class="official-file-name">请上传正式公文文件（支持 PDF、Word 格式）</div>
              <div class="official-file-help">点击或拖拽文件到此处上传</div>
            </template>
          </el-upload>
          <el-button v-if="incomingOfficialFile" link type="danger" class="remove-official-file" @click="incomingOfficialFile = null">移除正式公文</el-button>
        </section>
      </main>

      <footer class="outgoing-actions">
        <el-button type="primary" :loading="submittingIncoming" @click="submitIncomingDocument">提交</el-button>
        <el-button @click="saveIncomingDraft">保存</el-button>
        <el-button @click="closeIncomingDocument">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：公文发文 -->
    <!-- 发文拟稿表单：文号前缀/标题/主送抄送/正文富文本 + 右侧实时公文排版预览 + 发文字号字段 -->
    <div v-if="activeStep === 1 && selectedType === 'official_outgoing'" class="outgoing-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>公文发文</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta">
          <span>单据编号：{{ outgoingDocumentNo }}</span>
          <span>申请人：{{ currentUserName }}</span>
          <span>申请日期：{{ today }}</span>
          <span>所属单位：{{ currentCompany }}</span>
          <span>所属部门：{{ currentDepartment }}</span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">基本信息</div>
          <el-form class="outgoing-form" label-width="88px">
            <el-form-item label="套红模板" required>
              <el-select v-model="formData.outgoingTemplate" filterable style="width:100%" placeholder="请选择套红模板">
                <el-option label="标准红头文件" value="标准红头文件" />
                <el-option label="通知类公文" value="通知类公文" />
                <el-option label="函件类公文" value="函件类公文" />
              </el-select>
            </el-form-item>
            <el-form-item label="标题" required>
              <el-input v-model="formData.documentTitle" maxlength="100" placeholder="请输入公文标题" />
            </el-form-item>
            <el-row :gutter="24">
              <el-col :span="8"><el-form-item label="字号"><el-input v-model="formData.documentPrefix" maxlength="30" placeholder="如：OA发" /></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="年份"><el-input-number v-model="formData.documentYear" :min="2000" :max="2100" controls-position="right" style="width:100%" /></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="第几号文"><el-input v-model="formData.documentSequence" maxlength="20" placeholder="序号" /></el-form-item></el-col>
            </el-row>
            <el-row :gutter="24">
              <el-col :span="8"><el-form-item label="密级"><el-select v-model="formData.documentSecurity" style="width:100%"><el-option label="公开" value="公开" /><el-option label="内部" value="内部" /><el-option label="秘密" value="秘密" /><el-option label="机密" value="机密" /></el-select></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="紧急程度"><el-select v-model="formData.documentUrgency" style="width:100%"><el-option label="普通" value="普通" /><el-option label="加急" value="加急" /><el-option label="特急" value="特急" /></el-select></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="公开类别"><el-select v-model="formData.documentOpenType" style="width:100%"><el-option label="主动公开" value="主动公开" /><el-option label="依申请公开" value="依申请公开" /><el-option label="不予公开" value="不予公开" /></el-select></el-form-item></el-col>
            </el-row>
            <el-row :gutter="24">
              <el-col :span="8"><el-form-item label="发文日期" required><el-date-picker v-model="formData.issueDate" type="date" value-format="YYYY-MM-DD" :disabled-date="disableTimeStartDate" style="width:100%" placeholder="不能早于今天" /></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="发文部门"><el-select v-model="formData.issuingDept" filterable clearable style="width:100%" placeholder="请选择发文部门"><el-option v-for="dept in deptOptions" :key="dept.id" :label="dept.name" :value="dept.name" /></el-select></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="主送部门" required><el-select v-model="formData.mainRecipient" multiple filterable collapse-tags style="width:100%" placeholder="请选择主送部门"><el-option v-for="dept in deptOptions" :key="dept.id" :label="dept.name" :value="dept.name" /></el-select></el-form-item></el-col>
            </el-row>
            <el-row :gutter="24">
              <el-col :span="8"><el-form-item label="抄送部门"><el-select v-model="formData.copyRecipient" multiple filterable collapse-tags style="width:100%" placeholder="请选择抄送部门"><el-option v-for="dept in deptOptions" :key="dept.id" :label="dept.name" :value="dept.name" /></el-select></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="签发人"><el-input :model-value="currentUserName" disabled /></el-form-item></el-col>
            </el-row>
            <el-form-item label="附注">
              <el-input v-model="formData.documentNote" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="请输入附注/备注" />
            </el-form-item>
          </el-form>
        </section>

        <section class="outgoing-section">
          <div class="section-caption">公文内容</div>
          <RichEditor v-model="formData.documentBody" :height="300"
            placeholder="请输入公文正文内容，支持字体、字号、颜色、加粗、对齐、首行缩进与格式刷…" />
        </section>

        <section class="outgoing-section attachment-section">
          <div class="section-caption">附件信息</div>
          <el-upload :show-file-list="false" :http-request="uploadOutgoingAttachment" multiple>
            <el-button type="primary" :icon="Upload">上传附件</el-button>
          </el-upload>
          <el-table :data="outgoingAttachments" border class="outgoing-attachment-table" empty-text="暂无数据">
            <el-table-column type="index" label="序号" width="64" align="center" />
            <el-table-column prop="fileName" label="文件名" min-width="200" show-overflow-tooltip />
            <el-table-column label="文件大小" width="120"><template #default="{ row }">{{ formatAttachmentSize(row.fileSize) }}</template></el-table-column>
            <el-table-column prop="fileType" label="文件类型" width="130" show-overflow-tooltip />
            <el-table-column prop="uploadTime" label="上传时间" width="180" />
            <el-table-column label="备注" min-width="160"><template #default="{ row }"><el-input v-model="row.remark" maxlength="100" placeholder="填写备注" /></template></el-table-column>
            <el-table-column label="操作" width="80" align="center"><template #default="{ $index }"><el-tooltip content="删除附件"><el-button link type="danger" :icon="Delete" aria-label="删除附件" @click="removeOutgoingAttachment($index)" /></el-tooltip></template></el-table-column>
          </el-table>
        </section>
      </main>

      <aside class="outgoing-preview">
        <header><strong>公文预览</strong><el-tag size="small" effect="plain">标准预览</el-tag></header>
        <article class="document-sheet">
          <div class="document-unit">{{ currentCompany }}</div>
          <div class="document-kind">文 件</div>
          <div class="document-rule"></div>
          <h4>{{ formData.documentTitle || '（公文标题）' }}</h4>
          <p v-if="outgoingBodyPreviewHtml" class="document-body-preview rich-view" v-html="outgoingBodyPreviewHtml"></p>
          <p v-else class="document-body-preview">（正文内容）</p>
          <div class="document-signature"><span>{{ formData.issuingDept || currentDepartment }}</span><span>{{ formData.issueDate || today }}</span></div>
        </article>
      </aside>

      <footer class="outgoing-actions">
        <el-button type="primary" :loading="submittingOutgoing" @click="submitOutgoingDocument">提交</el-button>
        <el-button @click="saveOutgoingDraft">保存</el-button>
        <el-button @click="closeOutgoingDocument">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：考勤补卡 -->
    <!-- 考勤补卡表单：补卡日期/时段、补卡类型（上下班）、原因、证明材料、见证人（不能选自己） -->
    <div v-if="activeStep === 1 && selectedType === 'attendance_patch'" class="outgoing-document incoming-document application-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>考勤补卡申请单</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta application-meta">
          <span><small>单据编号</small><strong>{{ patchDocumentNo }}</strong></span>
          <span><small>申请人</small><strong>{{ currentUserName }}</strong></span>
          <span><small>申请日期</small><strong>{{ today }}</strong></span>
          <span><small>所属单位</small><strong>{{ currentCompany }}</strong></span>
          <span><small>所属部门</small><strong>{{ currentDepartment }}</strong></span>
        </div>

        <section class="outgoing-section attendance-patch-section">
          <h3>单据信息</h3>
          <el-form :model="formData" :rules="formRules" ref="formRef" label-width="88px"
            class="outgoing-form" label-position="right">
            <div class="section-caption">考勤记录</div>
            <el-row :gutter="24">
              <el-col :span="12">
                <el-form-item label="补卡日期" prop="patchDate">
                  <el-date-picker v-model="formData.patchDate" type="date" value-format="YYYY-MM-DD"
                    :disabled-date="disablePatchDate" style="width:100%;" placeholder="仅支持最近30天的工作日"
                    @change="loadAttendancePatchContext" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="补卡范围" prop="patchType">
                  <el-select v-model="formData.patchType" :disabled="!patchContext || patchContextLoading"
                    style="width:100%;" placeholder="请先选择日期">
                    <el-option v-for="option in patchTypeOptions" :key="option.value" :label="option.label"
                      :value="option.value" :disabled="option.disabled" />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="24">
                <div class="attendance-snapshot" v-loading="patchContextLoading">
                  <template v-if="patchContext">
                    <div class="attendance-snapshot__heading">
                      <span>{{ patchContext.ruleName }}</span>
                      <small>标准班次 {{ patchContext.workStartTime }} - {{ patchContext.workEndTime }}</small>
                    </div>
                    <div class="attendance-snapshot__item">
                      <span>上班记录</span><strong>{{ patchContext.amTime || '未打卡' }}</strong>
                      <el-tag size="small" :type="attendanceStatusTag(patchContext.amStatusKey)">{{ patchContext.amStatusName }}</el-tag>
                    </div>
                    <div class="attendance-snapshot__item">
                      <span>下班记录</span><strong>{{ patchContext.pmTime || '未打卡' }}</strong>
                      <el-tag size="small" :type="attendanceStatusTag(patchContext.pmStatusKey)">{{ patchContext.pmStatusName }}</el-tag>
                    </div>
                    <p class="attendance-snapshot__message">{{ patchContext.message }}</p>
                  </template>
                  <el-empty v-else :image-size="54" description="选择日期后自动读取当天考勤记录" />
                </div>
              </el-col>
            </el-row>

            <div class="section-caption">补卡内容</div>
            <el-row :gutter="24">
              <el-col v-if="formData.patchType === 'AM' || formData.patchType === 'BOTH'" :span="12">
                <el-form-item label="实际上班" prop="requestedAmTime">
                  <el-time-picker v-model="formData.requestedAmTime" value-format="HH:mm:ss" format="HH:mm"
                    style="width:100%;" placeholder="填写实际上班时间" />
                </el-form-item>
              </el-col>
              <el-col v-if="formData.patchType === 'PM' || formData.patchType === 'BOTH'" :span="12">
                <el-form-item label="实际下班" prop="requestedPmTime">
                  <el-time-picker v-model="formData.requestedPmTime" value-format="HH:mm:ss" format="HH:mm"
                    style="width:100%;" placeholder="填写实际下班时间" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="补卡原因" prop="patchReasonType">
                  <el-select v-model="formData.patchReasonType" style="width:100%;" placeholder="请选择原因类型">
                    <el-option label="忘记打卡" value="忘记打卡" />
                    <el-option label="设备或系统故障" value="设备或系统故障" />
                    <el-option label="外勤未打卡" value="外勤未打卡" />
                    <el-option label="网络异常" value="网络异常" />
                    <el-option label="其他" value="其他" />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="证明人">
                  <el-select v-model="formData.witnessUserId" filterable clearable
                    :popper-options="{ placement: 'bottom-start', modifiers: [{ name: 'flip', enabled: false }] }"
                    popper-class="attendance-patch-witness-popper"
                    style="width:100%;" placeholder="可选择知情同事">
                    <el-option v-for="user in patchWitnessOptions" :key="user.id" :label="user.name" :value="user.id" />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="24">
                <el-form-item label="补卡说明" prop="reason">
                  <el-input v-model="formData.reason" type="textarea" :rows="4" maxlength="500" show-word-limit
                    placeholder="请说明未打卡原因、当天实际到岗或离岗情况及可核实信息（至少10个字）" />
                </el-form-item>
              </el-col>
              <el-col :span="24">
                <el-form-item label="证明材料" class="patch-evidence-item">
                  <el-upload :http-request="uploadPatchEvidence" :before-upload="beforePatchEvidenceUpload"
                    :show-file-list="false" :disabled="patchAttachments.length + patchEvidenceUploading >= 5" accept="image/*,.pdf">
                    <el-button :disabled="patchAttachments.length + patchEvidenceUploading >= 5" type="primary" plain
                      :icon="Upload">上传附件（考勤证明等）</el-button>
                  </el-upload>
                  <span class="patch-evidence-tip">支持图片或 PDF，单个不超过 10MB，最多 5 份</span>
                  <el-table v-if="patchAttachments.length" :data="patchAttachments" border size="small" class="patch-evidence-table">
                    <el-table-column prop="fileName" label="文件名" min-width="220" show-overflow-tooltip />
                    <el-table-column label="大小" width="100"><template #default="scope">{{ formatAttachmentSize(scope.row.fileSize) }}</template></el-table-column>
                    <el-table-column label="操作" width="76"><template #default="scope"><el-button link type="danger" @click="removePatchEvidence(scope.$index)">移除</el-button></template></el-table-column>
                  </el-table>
                </el-form-item>
              </el-col>
              <el-col :span="24">
                <el-form-item label="抄送人员">
                  <el-select v-model="formData.ccUsers" multiple filterable collapse-tags collapse-tags-tooltip
                    :popper-options="{ placement: 'bottom-start', modifiers: [{ name: 'flip', enabled: false }] }"
                    style="width:100%;" placeholder="可选抄送人员">
                    <el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.id" />
                  </el-select>
                </el-form-item>
              </el-col>
            </el-row>


          </el-form>
        </section>
      </main>
      <footer class="outgoing-actions">
        <el-button type="primary" @click="submitForm">提交</el-button>
        <el-button @click="saveCommonDraft">保存</el-button>
        <el-button @click="closeCommonForm">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：请假申请 -->
    <!-- 请假申请表单：请假类型（带薪类型有提示）+ 起止时间 + 天数 + 事由 + 附件 -->
    <div v-if="activeStep === 1 && selectedType === 'holiday'" class="outgoing-document incoming-document application-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>请假申请单</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta application-meta">
          <span><small>单据编号</small><strong>{{ holidayDocumentNo }}</strong></span>
          <span><small>申请人</small><strong>{{ currentUserName }}</strong></span>
          <span><small>申请日期</small><strong>{{ today }}</strong></span>
          <span><small>所属单位</small><strong>{{ currentCompany }}</strong></span>
          <span><small>所属部门</small><strong>{{ currentDepartment }}</strong></span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">请假安排</div>
          <el-form
            :model="formData"
            :rules="formRules"
            ref="formRef"
            label-width="88px"
            class="outgoing-form"
            label-position="right"
          >
            <el-row :gutter="24">
              <el-col :span="8"><el-form-item label="请假类型" prop="holidayType"><el-select v-model="formData.holidayType" style="width:100%;" placeholder="请选择请假类型"><el-option label="事假" value="事假" /><el-option label="病假" value="病假" /><el-option label="年假" value="年假" /><el-option label="婚假" value="婚假" /><el-option label="产假" value="产假" /><el-option label="陪产假" value="陪产假" /><el-option label="调休" value="调休" /></el-select></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="请假天数" prop="days"><el-input-number v-model="formData.days" :min="0.5" :step="0.5" :precision="1" style="width:100%;" /><span style="color:#909399;margin-left:6px;">天</span></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="薪资口径"><span style="color:#606266;font-size:13px;">{{ leavePaidHint }}</span></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="开始时间" prop="startTime"><el-date-picker v-model="formData.startTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" :disabled-date="disableTimeStartDate" style="width:100%;" placeholder="不能早于今天" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="结束时间" prop="endTime"><el-date-picker v-model="formData.endTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" :disabled-date="disableTimeEndDate" style="width:100%;" placeholder="不能早于开始时间" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="工作交接人" prop="handover"><el-input v-model="formData.handover" placeholder="请输入工作交接人" maxlength="50" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="联系电话" prop="contactPhone"><el-input v-model="formData.contactPhone" placeholder="请输入联系电话" maxlength="20" /></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="请假事由" prop="reason"><el-input v-model="formData.reason" type="textarea" :rows="4" placeholder="请详细说明请假事由" maxlength="500" show-word-limit /></el-form-item></el-col>
              <el-col :span="24"><el-form-item class="attachment-form-item" label="附件"><el-upload multiple action="#" :auto-upload="false" :limit="5"><el-button type="primary" plain><el-icon style="margin-right:4px;"><UploadFilled /></el-icon>上传附件（病假证明等）</el-button></el-upload></el-form-item></el-col>
            </el-row>
          </el-form>
        </section>
      </main>
      <footer class="outgoing-actions">
        <el-button type="primary" @click="submitForm">提交</el-button>
        <el-button @click="saveCommonDraft">保存</el-button>
        <el-button @click="closeCommonForm">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：报销申请 -->
    <!-- 报销申请表单：费用明细行（金额/发票数）+ 明细合计与发票合计（computed 实时算）+ 凭证附件 -->
    <div v-if="activeStep === 1 && selectedType === 'bursement'" class="outgoing-document incoming-document application-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>报销申请单</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta application-meta">
          <span><small>单据编号</small><strong>{{ bursementDocumentNo }}</strong></span>
          <span><small>申请人</small><strong>{{ currentUserName }}</strong></span>
          <span><small>申请日期</small><strong>{{ today }}</strong></span>
          <span><small>所属单位</small><strong>{{ currentCompany }}</strong></span>
          <span><small>所属部门</small><strong>{{ currentDepartment }}</strong></span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">报销概况</div>
          <el-form
            :model="formData"
            :rules="formRules"
            ref="formRef"
            label-width="88px"
            class="outgoing-form reimbursement-form"
            label-position="right"
          >
            <el-row :gutter="24">
              <el-col :span="12"><el-form-item label="报销总金额" prop="totalMoney"><el-input-number :model-value="reimbursementDetailTotal" :min="0" :precision="2" disabled style="width:100%;" /><span class="field-unit">元</span></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="报销日期" prop="reimbursementDate"><el-date-picker v-model="formData.reimbursementDate" type="date" value-format="YYYY-MM-DD" style="width:100%;" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="发票总张数"><el-input-number :model-value="reimbursementInvoiceTotal" :min="0" :precision="0" disabled style="width:100%;" /><span class="field-unit">张</span></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="报销科目" prop="subject"><el-select v-model="formData.subject" style="width:100%;" placeholder="选择报销科目"><el-option label="差旅费" value="差旅费" /><el-option label="办公费" value="办公费" /><el-option label="招待费" value="招待费" /><el-option label="培训费" value="培训费" /><el-option label="通讯费" value="通讯费" /><el-option label="其他" value="其他" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="支付方式" prop="paymentMethod"><el-select v-model="formData.paymentMethod" style="width:100%;"><el-option label="银行转账" value="银行转账" /><el-option label="随工资发放" value="随工资发放" /><el-option label="现金" value="现金" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="项目/成本中心"><el-input v-model="formData.costCenter" maxlength="100" placeholder="请输入项目或成本中心" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="收款账户"><el-input v-model="formData.payeeAccount" maxlength="100" placeholder="请输入收款账户或银行卡尾号" /></el-form-item></el-col>
              <el-col :span="24">
                <el-form-item class="detail-form-item" label="报销明细">
                  <el-table :data="formData.details" border size="small" style="width:100%;">
                    <el-table-column label="序号" type="index" width="60" align="center" />
                    <el-table-column label="发生日期" width="130"><template #default="{ row }"><el-date-picker v-model="row.expenseDate" type="date" value-format="YYYY-MM-DD" size="small" style="width:100%;" /></template></el-table-column>
                    <el-table-column label="费用类别" width="120"><template #default="{ row }"><el-select v-model="row.expenseType" placeholder="请选择" size="small" style="width:100%;"><el-option label="交通" value="交通" /><el-option label="住宿" value="住宿" /><el-option label="餐饮" value="餐饮" /><el-option label="办公" value="办公" /><el-option label="招待" value="招待" /><el-option label="其他" value="其他" /></el-select></template></el-table-column>
                    <el-table-column label="费用描述" min-width="210"><template #default="{ row }"><el-input v-model="row.descript" placeholder="请输入费用描述" size="small" /></template></el-table-column>
                    <el-table-column label="金额(元)" width="145"><template #default="{ row }"><el-input-number v-model="row.detailmoney" :min="0" :precision="2" size="small" style="width:100%;" /></template></el-table-column>
                    <el-table-column label="发票号码" width="150"><template #default="{ row }"><el-input v-model="row.invoiceNo" maxlength="40" placeholder="可选" size="small" /></template></el-table-column>
                    <el-table-column label="发票张数" width="110"><template #default="{ row }"><el-input-number v-model="row.invoices" :min="0" :precision="0" size="small" style="width:100%;" /></template></el-table-column>
                    <el-table-column label="操作" width="70" align="center"><template #default="{ $index }"><el-button link type="danger" size="small" @click="removeDetail($index)">删除</el-button></template></el-table-column>
                  </el-table>
                  <div style="margin-top:10px;display:flex;align-items:center;gap:10px;flex-wrap:wrap;">
                    <el-button type="primary" plain @click="addDetail"><el-icon style="margin-right:4px;"><Plus /></el-icon>新增明细行</el-button>
                    <el-button type="success" plain :loading="invoiceRecognizing" @click="triggerInvoicePick">AI 识别发票</el-button>
                    <span style="color:#a1aabc;font-size:11px;">上传发票图片，自动填入明细行（金额请核对）</span>
                    <input ref="invoiceInput" type="file" accept="image/*" hidden @change="onInvoicePicked" />
                  </div>
                </el-form-item>
              </el-col>
              <el-col :span="24"><el-form-item label="报销说明" prop="reason"><el-input v-model="formData.reason" type="textarea" :rows="3" placeholder="请说明报销背景、用途及特殊情况" maxlength="500" show-word-limit /></el-form-item></el-col>
            </el-row>
          </el-form>
        </section>
      </main>
      <footer class="outgoing-actions">
        <el-button type="primary" @click="submitForm">提交</el-button>
        <el-button @click="saveCommonDraft">保存</el-button>
        <el-button @click="closeCommonForm">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：出差申请 -->
    <!-- 出差申请表单：目的地 + 起止时间 + 天数（按日期自动算）+ 事由 + 预算 -->
    <div v-if="activeStep === 1 && selectedType === 'evection'" class="outgoing-document incoming-document application-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>出差申请单</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta application-meta">
          <span><small>单据编号</small><strong>{{ evectionDocumentNo }}</strong></span>
          <span><small>申请人</small><strong>{{ currentUserName }}</strong></span>
          <span><small>申请日期</small><strong>{{ today }}</strong></span>
          <span><small>所属单位</small><strong>{{ currentCompany }}</strong></span>
          <span><small>所属部门</small><strong>{{ currentDepartment }}</strong></span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">行程信息</div>
          <el-form
            :model="formData"
            :rules="formRules"
            ref="formRef"
            label-width="88px"
            class="outgoing-form enterprise-form"
            label-position="right"
          >
            <el-row :gutter="24">
              <el-col :span="12"><el-form-item label="出差类型" prop="tripType"><el-select v-model="formData.tripType" style="width:100%;"><el-option label="国内出差" value="国内出差" /><el-option label="境外出差" value="境外出差" /><el-option label="驻场支持" value="驻场支持" /><el-option label="培训/会议" value="培训/会议" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="出差目的地" prop="destination"><el-input v-model="formData.destination" placeholder="例：上海市浦东新区" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="出发时间" prop="startTime"><el-date-picker v-model="formData.startTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" :disabled-date="disableTimeStartDate" style="width:100%;" placeholder="不能早于今天" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="返程时间" prop="endTime"><el-date-picker v-model="formData.endTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" :disabled-date="disableTimeEndDate" style="width:100%;" placeholder="不能早于出发时间" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="出差天数"><el-input-number :model-value="businessTripDays" :min="0" :precision="1" disabled style="width:100%;" /><span class="field-unit">天</span></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="住宿晚数" prop="stayDays"><el-input-number v-model="formData.stayDays" :min="0" :precision="0" style="width:100%;" /><span class="field-unit">晚</span></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="交通工具" prop="traffic"><el-select v-model="formData.traffic" style="width:100%;" placeholder="选择交通工具"><el-option label="飞机" value="飞机" /><el-option label="高铁" value="高铁" /><el-option label="火车" value="火车" /><el-option label="汽车" value="汽车" /><el-option label="自驾" value="自驾" /><el-option label="其他" value="其他" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="同行人员"><el-select v-model="formData.partners" multiple filterable collapse-tags placeholder="请选择同行人员" style="width:100%;"><el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.name" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="项目/成本中心"><el-input v-model="formData.tripCostCenter" maxlength="100" placeholder="请输入项目或成本中心" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="预订需求"><el-select v-model="formData.bookingRequirement" multiple collapse-tags style="width:100%;" placeholder="可多选"><el-option label="机票/车票" value="机票/车票" /><el-option label="酒店" value="酒店" /><el-option label="用车" value="用车" /><el-option label="无需协助" value="无需协助" /></el-select></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="行程安排" prop="itinerary"><el-input v-model="formData.itinerary" type="textarea" :rows="3" maxlength="1000" show-word-limit placeholder="请填写每日行程、拜访单位及主要工作安排" /></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="出差事由" prop="reason"><el-input v-model="formData.reason" type="textarea" :rows="4" placeholder="请详细说明出差事由、预期成果等" maxlength="500" show-word-limit /></el-form-item></el-col>
            </el-row>
            <div class="section-caption form-subsection">费用预算</div>
            <el-row :gutter="24">
              <el-col :span="8"><el-form-item label="交通预算"><el-input-number v-model="formData.transportBudget" :min="0" :precision="2" style="width:100%;" /><span class="field-unit">元</span></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="住宿预算"><el-input-number v-model="formData.hotelBudget" :min="0" :precision="2" style="width:100%;" /><span class="field-unit">元</span></el-form-item></el-col>
              <el-col :span="8"><el-form-item label="其他预算"><el-input-number v-model="formData.otherTripBudget" :min="0" :precision="2" style="width:100%;" /><span class="field-unit">元</span></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="预算合计"><el-input-number :model-value="businessTripBudgetTotal" :min="0" :precision="2" disabled style="width:100%;" /><span class="field-unit">元</span></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="是否借款"><el-radio-group v-model="formData.advanceRequired"><el-radio label="否">否</el-radio><el-radio label="是">是</el-radio></el-radio-group></el-form-item></el-col>
              <el-col v-if="formData.advanceRequired === '是'" :span="12"><el-form-item label="借款金额" prop="advanceAmount"><el-input-number v-model="formData.advanceAmount" :min="0" :precision="2" style="width:100%;" /><span class="field-unit">元</span></el-form-item></el-col>
            </el-row>
            <div class="section-caption form-subsection">审批设置</div>
            <el-row :gutter="24">
              <el-col :span="12"><el-form-item label="审批人" prop="approver"><el-select v-model="formData.approver" filterable style="width:100%;" placeholder="请选择审批人"><el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.name" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="抄送人"><el-select v-model="formData.ccUsers" multiple filterable collapse-tags style="width:100%;" placeholder="请选择抄送人"><el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.name" /></el-select></el-form-item></el-col>
            </el-row>
          </el-form>
        </section>
      </main>
      <footer class="outgoing-actions">
        <el-button type="primary" @click="submitForm">提交</el-button>
        <el-button @click="saveCommonDraft">保存</el-button>
        <el-button @click="closeCommonForm">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：加班申请 -->
    <!-- 加班申请表：加班日期/时段 + 时长 + 事由 + 是否调休 -->
    <div v-if="activeStep === 1 && selectedType === 'overtime'" class="outgoing-document incoming-document application-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>加班申请单</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta application-meta">
          <span><small>单据编号</small><strong>{{ overtimeDocumentNo }}</strong></span>
          <span><small>申请人</small><strong>{{ currentUserName }}</strong></span>
          <span><small>申请日期</small><strong>{{ today }}</strong></span>
          <span><small>所属单位</small><strong>{{ currentCompany }}</strong></span>
          <span><small>所属部门</small><strong>{{ currentDepartment }}</strong></span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">加班安排</div>
          <el-form
            :model="formData"
            :rules="formRules"
            ref="formRef"
            label-width="88px"
            class="outgoing-form enterprise-form"
            label-position="right"
          >
            <el-row :gutter="24">
              <el-col :span="12"><el-form-item label="加班类型" prop="overtimeType"><el-select v-model="formData.overtimeType" style="width:100%;"><el-option label="工作日加班" value="工作日加班" /><el-option label="周末加班" value="周末加班" /><el-option label="节假日加班" value="节假日加班" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="补偿方式" prop="compensationType"><el-select v-model="formData.compensationType" style="width:100%;"><el-option label="调休" value="调休" /><el-option label="加班工资" value="加班工资" /><el-option label="按公司制度执行" value="按公司制度执行" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="开始时间" prop="startTime"><el-date-picker v-model="formData.startTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" :disabled-date="disableOvertimeStartDate" style="width:100%;" placeholder="可补报最近2天" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="结束时间" prop="endTime"><el-date-picker v-model="formData.endTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" :disabled-date="disableOvertimeEndDate" style="width:100%;" placeholder="不能早于开始时间" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="休息时长"><el-input-number v-model="formData.overtimeBreakHours" :min="0" :step="0.5" :precision="1" style="width:100%;" /><span class="field-unit">小时</span></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="有效时长" prop="hours"><el-input-number :model-value="calculatedOvertimeHours" :min="0" :precision="1" disabled style="width:100%;" /><span class="field-unit">小时</span></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="加班地点" prop="overtimeLocation"><el-select v-model="formData.overtimeLocation" style="width:100%;"><el-option label="公司办公区" value="公司办公区" /><el-option label="客户现场" value="客户现场" /><el-option label="居家办公" value="居家办公" /><el-option label="其他" value="其他" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="关联项目/任务"><el-input v-model="formData.overtimeProject" maxlength="100" placeholder="请输入项目、任务或工单编号" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="交通安排"><el-select v-model="formData.transportArrangement" style="width:100%;"><el-option label="无需安排" value="无需安排" /><el-option label="申请加班用车" value="申请加班用车" /><el-option label="自行安排后报销" value="自行安排后报销" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="餐食安排"><el-select v-model="formData.mealArrangement" style="width:100%;"><el-option label="无需安排" value="无需安排" /><el-option label="申请工作餐" value="申请工作餐" /><el-option label="自行安排后报销" value="自行安排后报销" /></el-select></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="工作内容" prop="overtimeWork"><el-input v-model="formData.overtimeWork" type="textarea" :rows="3" placeholder="请列明加班期间计划完成的工作内容及交付成果" maxlength="1000" show-word-limit /></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="加班原因" prop="reason"><el-input v-model="formData.reason" type="textarea" :rows="3" placeholder="请说明必须在正常工作时间外完成的原因" maxlength="500" show-word-limit /></el-form-item></el-col>
            </el-row>
            <div class="section-caption form-subsection">审批设置</div>
            <el-row :gutter="24">
              <el-col :span="12"><el-form-item label="审批人" prop="approver"><el-select v-model="formData.approver" filterable style="width:100%;" placeholder="请选择审批人"><el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.name" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="抄送人"><el-select v-model="formData.ccUsers" multiple filterable collapse-tags style="width:100%;" placeholder="请选择抄送人"><el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.name" /></el-select></el-form-item></el-col>
            </el-row>
          </el-form>
        </section>
      </main>
      <footer class="outgoing-actions">
        <el-button type="primary" @click="submitForm">提交</el-button>
        <el-button @click="saveCommonDraft">保存</el-button>
        <el-button @click="closeCommonForm">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：转正申请 -->
    <!-- 转正申请表单：入职日期/试用期、转正日期、自我评价 -->
    <div v-if="activeStep === 1 && selectedType === 'regular'" class="outgoing-document incoming-document application-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>转正申请单</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta application-meta">
          <span><small>单据编号</small><strong>{{ regularDocumentNo }}</strong></span>
          <span><small>申请人</small><strong>{{ currentUserName }}</strong></span>
          <span><small>申请日期</small><strong>{{ today }}</strong></span>
          <span><small>所属单位</small><strong>{{ currentCompany }}</strong></span>
          <span><small>所属部门</small><strong>{{ currentDepartment }}</strong></span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">任职信息</div>
          <el-form
            :model="formData"
            :rules="formRules"
            ref="formRef"
            label-width="88px"
            class="outgoing-form"
            label-position="right"
          >
            <el-row :gutter="24">
              <el-col :span="12"><el-form-item label="入职日期" prop="entryDate"><el-date-picker v-model="formData.entryDate" type="date" value-format="YYYY-MM-DD" style="width:100%;" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="申请转正日期" prop="regularDate"><el-date-picker v-model="formData.regularDate" type="date" value-format="YYYY-MM-DD" style="width:100%;" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="所属部门" prop="dept"><el-select v-model="formData.dept" style="width:100%;"><el-option label="研发部" value="研发部" /><el-option label="产品部" value="产品部" /><el-option label="市场部" value="市场部" /><el-option label="销售部" value="销售部" /><el-option label="人事部" value="人事部" /><el-option label="财务部" value="财务部" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="现任职位" prop="position"><el-input v-model="formData.position" placeholder="请输入职位名称" /></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="试用期工作总结" prop="workSummary"><el-input v-model="formData.workSummary" type="textarea" :rows="5" placeholder="请描述试用期内的工作内容、成果及成长" maxlength="1000" show-word-limit /></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="后续工作计划" prop="plan"><el-input v-model="formData.plan" type="textarea" :rows="3" placeholder="请简述转正后的工作规划" maxlength="500" show-word-limit /></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="转正申请原因" prop="reason"><el-input v-model="formData.reason" type="textarea" :rows="2" placeholder="请说明申请转正的理由" maxlength="500" show-word-limit /></el-form-item></el-col>
            </el-row>
          </el-form>
        </section>
      </main>
      <footer class="outgoing-actions">
        <el-button type="primary" @click="submitForm">提交</el-button>
        <el-button @click="saveCommonDraft">保存</el-button>
        <el-button @click="closeCommonForm">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤2：离职申请 -->
    <!-- 离职申请表单：预计离职日期 + 离职原因 + 交接说明 -->
    <div v-if="activeStep === 1 && selectedType === 'resign'" class="outgoing-document incoming-document application-document">
      <main class="outgoing-editor">
        <header class="outgoing-header">
          <h2>离职申请单</h2>
          <el-tag effect="plain" type="info">未提交</el-tag>
        </header>
        <div class="outgoing-meta application-meta">
          <span><small>单据编号</small><strong>{{ resignDocumentNo }}</strong></span>
          <span><small>申请人</small><strong>{{ currentUserName }}</strong></span>
          <span><small>申请日期</small><strong>{{ today }}</strong></span>
          <span><small>所属单位</small><strong>{{ currentCompany }}</strong></span>
          <span><small>所属部门</small><strong>{{ currentDepartment }}</strong></span>
        </div>

        <section class="outgoing-section">
          <h3>单据信息</h3>
          <div class="section-caption">离职安排</div>
          <el-form
            :model="formData"
            :rules="formRules"
            ref="formRef"
            label-width="88px"
            class="outgoing-form enterprise-form"
            label-position="right"
          >
            <el-row :gutter="24">
              <el-col :span="12"><el-form-item label="离职类型" prop="resignType"><el-select v-model="formData.resignType" style="width:100%;"><el-option label="主动离职" value="主动离职" /><el-option label="协商离职" value="协商离职" /><el-option label="试用期内离职" value="试用期内离职" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="计划离职日期" prop="leaveDate"><el-date-picker v-model="formData.leaveDate" type="date" value-format="YYYY-MM-DD" style="width:100%;" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="离职原因类别" prop="resignReasonType"><el-select v-model="formData.resignReasonType" style="width:100%;"><el-option label="职业发展" value="职业发展" /><el-option label="薪酬福利" value="薪酬福利" /><el-option label="工作地点" value="工作地点" /><el-option label="家庭/健康" value="家庭/健康" /><el-option label="继续深造" value="继续深造" /><el-option label="其他" value="其他" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="通知期"><el-input-number :model-value="resignationNoticeDays" :min="0" :precision="0" disabled style="width:100%;" /><span class="field-unit">天</span></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="工作交接人" prop="handoverPerson"><el-select v-model="formData.handoverPerson" filterable style="width:100%;" placeholder="请选择工作交接人"><el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.name" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="证明送达方式" prop="certificateDelivery"><el-select v-model="formData.certificateDelivery" style="width:100%;"><el-option label="本人领取" value="本人领取" /><el-option label="邮寄" value="邮寄" /><el-option label="电子版" value="电子版" /></el-select></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="离职原因" prop="reason"><el-input v-model="formData.reason" type="textarea" :rows="3" placeholder="请详细说明离职原因" maxlength="500" show-word-limit /></el-form-item></el-col>
            </el-row>
            <div class="section-caption form-subsection">交接与结清</div>
            <el-row :gutter="24">
              <el-col :span="24"><el-form-item label="工作交接计划" prop="handover"><el-input v-model="formData.handover" type="textarea" :rows="4" placeholder="请列明待交接项目、客户、文件、系统权限、完成时间及责任人" maxlength="1200" show-word-limit /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="未结事项"><el-input v-model="formData.outstandingItems" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="未完成任务、借款、报销或其他待结事项" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="资产归还"><el-checkbox-group v-model="formData.assetReturnItems"><el-checkbox label="办公设备" /><el-checkbox label="门禁/工牌" /><el-checkbox label="钥匙" /><el-checkbox label="资料文件" /><el-checkbox label="无公司资产" /></el-checkbox-group></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="个人联系电话" prop="personalPhone"><el-input v-model="formData.personalPhone" maxlength="20" placeholder="用于离职后必要联系" /></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="个人邮箱" prop="personalEmail"><el-input v-model="formData.personalEmail" maxlength="100" placeholder="用于接收离职证明等材料" /></el-form-item></el-col>
              <el-col :span="24"><el-form-item label="离职确认" prop="resignAcknowledged"><el-checkbox v-model="formData.resignAcknowledged">本人确认按公司要求完成工作交接、资产归还及财务结清，并继续履行保密义务</el-checkbox></el-form-item></el-col>
            </el-row>
            <div class="section-caption form-subsection">审批设置</div>
            <el-row :gutter="24">
              <el-col :span="12"><el-form-item label="审批人" prop="approver"><el-select v-model="formData.approver" filterable style="width:100%;" placeholder="请选择审批人"><el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.name" /></el-select></el-form-item></el-col>
              <el-col :span="12"><el-form-item label="抄送人"><el-select v-model="formData.ccUsers" multiple filterable collapse-tags style="width:100%;" placeholder="请选择抄送人"><el-option v-for="user in meetingUserOptions" :key="user.id" :label="user.name" :value="user.name" /></el-select></el-form-item></el-col>
            </el-row>
          </el-form>
        </section>
      </main>
      <footer class="outgoing-actions">
        <el-button type="primary" @click="submitForm">提交</el-button>
        <el-button @click="saveCommonDraft">保存</el-button>
        <el-button @click="closeCommonForm">关闭</el-button>
      </footer>
    </div>

    <!-- 步骤3：完成 -->
    <div class="card-box" v-show="activeStep === 2">
      <div class="success-panel">
        <el-result icon="success" title="提交成功！" sub-title="您的申请已提交至审批人，请注意查收审批进度通知。">
          <template #extra>
            <div class="result-actions">
              <el-button type="primary" size="large" @click="$router.push('/process/list')">
                查看我的流程
              </el-button>
              <el-button size="large" @click="restart">
                <el-icon style="margin-right:4px;"><Plus /></el-icon>再新建一个
              </el-button>
            </div>
          </template>
        </el-result>
        <el-descriptions :column="1" border class="mt-16 summary-box">
          <template #title>
            <el-icon style="vertical-align:-2px;margin-right:4px;"><Document /></el-icon>
            申请摘要
          </template>
          <el-descriptions-item label="流程类型">{{ currentTypeMeta?.label }}</el-descriptions-item>
          <el-descriptions-item label="提交时间">{{ submitTime }}</el-descriptions-item>
          <el-descriptions-item label="审批人">{{ formData.approver || '默认审批流' }}</el-descriptions-item>
          <el-descriptions-item v-if="formData.reason" label="摘要">{{ formData.reason }}</el-descriptions-item>
        </el-descriptions>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount, toRaw, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Upload, Delete, MagicStick, Microphone, CircleCheck, CircleCheckFilled, Right, Check } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { deptListApi, workspaceUsersApi, meetingRoomListApi } from '@/api/system'
import { processTypesApi, aiFormFillApi, aiFormPrecheckApi, aiFormTypesApi, aiSpeechTranscribeApi } from '@/api/process'
import { fileUploadApi } from '@/api/file'
import RichEditor from '@/components/RichEditor.vue'
import { sanitizeRichText, isEmptyRichText } from '@/utils/richText'
import {
  holidayAddApi, bursementAddApi, evectionAddApi,
  overtimeAddApi, processCreateApi, regularAddApi, resignAddApi,
  attendancePatchCreateApi, attendancePatchContextApi
} from '@/api/process'
import { aiInvoiceRecognizeApi } from '@/api/ai'

const userStore = useUserStore()
const currentUserId = computed(() => userStore.userInfo?.userId ?? 1)
const currentUserName = computed(() => userStore.userInfo?.userRealname || userStore.userInfo?.realName || userStore.userInfo?.userName || '')
const currentDepartment = computed(() => userStore.userInfo?.deptName || '未设置部门')
const currentCompany = computed(() => userStore.userInfo?.companyName || 'OA系统')
const today = computed(() => localDateString())

/* 两步向导：activeStep 0=选类型、1=填表单；selectedType 决定渲染哪块表单 */
const activeStep = ref(0)
const selectedType = ref('')

/* ===== Hero 步骤指示器 ===== */
const heroSteps = [
  { title: '选择类型', desc: '挑选需要的流程', icon: 'CollectionTag' },
  { title: '填写表单', desc: '填写详细申请信息', icon: 'EditPen' },
  { title: '完成提交', desc: '提交等待审批', icon: 'CircleCheck' },
]
function stepState(i) {
  if (i < activeStep.value) return 'done'
  if (i === activeStep.value) return 'active'
  return 'todo'
}

// 可选流程类型（类型码/名称/图标/配色全部由后端维护，前端只渲染）
/* 可选流程类型（来自 /api/process/types，含 code/label/分组），加载失败会退回内置列表 */
const processTypes = ref([])
const router = useRouter()
async function loadProcessTypes() {
  try {
    processTypes.value = await processTypesApi() || []
  } catch (error) {
    processTypes.value = []
    ElMessage.error('流程类型加载失败，请稍后重试')
  }
}

const currentTypeMeta = computed(() => processTypes.value.find(t => t.code === selectedType.value))
const currentTypeLabel = computed(() => currentTypeMeta.value?.label || selectedType.value || '')

/* ===== 流程类型展示配置（前端视觉分组/图标/配色，后端仅提供 code/label） ===== */
const TYPE_GROUPS = [
  { key: 'project', name: '项目管理', color: '#e0657a', types: ['pm_setup_apply', 'pm_change_apply', 'contract_draft'] },
  { key: 'attendance', name: '考勤人事', color: '#5b8cff', types: ['holiday', 'overtime', 'evection', 'regular', 'resign', 'attendance_patch'] },
  { key: 'finance', name: '财务报销', color: '#2fbf71', types: ['bursement'] },
  { key: 'daily', name: '日常办公', color: '#ff8a3d', types: ['work_report', 'meeting_room', 'office_supplies'] },
  { key: 'official', name: '公文流转', color: '#8a63d2', types: ['official_outgoing', 'official_incoming'] },
]
// 项目管理组: 业务模块直通入口（不走通用流程表单）
const PROJECT_ENTRIES = [
  { code: 'pm_setup_apply',    label: '项目立项申请',     icon: 'DocumentAdd', color: '#e0657a', route: '/rdm/setup-form' },
  { code: 'pm_change_apply',   label: '项目变更申请',     icon: 'EditPen',     color: '#2fbf71', route: '/rdm/change-form' },
  { code: 'contract_draft',    label: '合同起草审批',     icon: 'Files',       color: '#8a63d2', route: '/contract/draft' },
]
const TYPE_META = {
  holiday:          { icon: 'Sunny',            color: '#5b8cff' },
  overtime:         { icon: 'Timer',            color: '#8a63d2' },
  evection:         { icon: 'Position',         color: '#2fbf71' },
  regular:          { icon: 'CircleCheck',      color: '#14b8a6' },
  resign:           { icon: 'SwitchButton',     color: '#e0657a' },
  attendance_patch: { icon: 'AlarmClock',       color: '#ff8a3d' },
  bursement:        { icon: 'Wallet',           color: '#2fbf71' },
  work_report:      { icon: 'Document',         color: '#5b8cff' },
  meeting_room:     { icon: 'OfficeBuilding',   color: '#ff8a3d' },
  office_supplies:  { icon: 'Box',              color: '#14b8a6' },
  official_outgoing:{ icon: 'Promotion',        color: '#8a63d2' },
  official_incoming:{ icon: 'Message',          color: '#5b8cff' },
}
function decorateType(t) {
  const meta = TYPE_META[t.code] || {}
  return { ...t, icon: meta.icon || t.icon || 'Document', color: meta.color || t.color || 'var(--oa-primary)' }
}
const groupedTypes = computed(() => {
  const list = processTypes.value || []
  const groups = TYPE_GROUPS.map(g => ({
    ...g,
    items: g.key === 'project'
      ? PROJECT_ENTRIES.map(e => decorateType(e))
      : list.filter(t => g.types.includes(t.code)).map(decorateType),
  })).filter(g => g.items.length)
  const known = TYPE_GROUPS.flatMap(g => g.types)
  const rest = list.filter(t => !known.includes(t.code)).map(decorateType)
  if (rest.length) groups.push({ key: 'other', name: '其他', color: 'var(--oa-muted)', items: rest })
  return groups
})

/* ===== AI 填单助手（智能填单 / 语音输入 / 合规预审） ===== */
/* AI 智能填单：一句话描述、三个独立 loading（填单/语音识别/提交预检）、是否已预检、解析结果、预检结果 */
const aiDescription = ref('')
const aiFillLoading = ref(false)
const aiSpeechLoading = ref(false)
const aiPrecheckLoading = ref(false)
const aiPrecheckChecked = ref(false)
const aiResult = ref({})
const aiPrecheck = ref({})

// 支持智能填单的类型：选类型时顺带拉取一次
/* 后端告诉前端哪些类型支持 AI 填单：不支持的类型直接隐藏 AI 卡片，避免用户白试 */
const aiSupportedTypes = ref([])
const aiSupported = computed(() => aiSupportedTypes.value.includes(selectedType.value))

// 识别结果的字段中文标签由后端 fieldLabels 下发，前端只渲染
function aiFieldLabel(key) {
  return aiResult.value?.fieldLabels?.[key] || key
}

async function loadAiTypes() {
  try {
    const types = await aiFormTypesApi() || []
    aiSupportedTypes.value = types.map(t => t.processType)
  } catch {
    aiSupportedTypes.value = []
  }
}

// 【演示功能1】把用户输入的一句话发给后端 AI 智能填单接口（/api/ai/form/fill），
// 后端调大模型做语义解析，返回结构化字段（请假类型/起止时间/事由等）与缺失项提示；
// 本函数只负责发起请求与展示识别结果，不做任何解析逻辑。
/* 一句话智能填单：把自然语言 + 当前类型交给后端解析，结果只填进预览区，
   必须用户点「应用到表单」才真正落到 formData（避免误改用户已手填的内容） */
async function runAiFill() {
  if (!aiDescription.value.trim()) return
  aiFillLoading.value = true
  try {
    aiResult.value = await aiFormFillApi({
      processType: selectedType.value,
      description: aiDescription.value.trim()
    })
    if (!Object.keys(aiResult.value.fields || {}).length) {
      ElMessage.info('未能识别出可用字段，请描述得更具体一些')
    }
  } catch (error) {
    ElMessage.error(error.message || 'AI 填单失败')
    aiResult.value = {}
  } finally {
    aiFillLoading.value = false
  }
}

// 【演示功能1】「应用到表单」：把后端识别出的结构化字段回填到当前表单。
// 只写入表单已存在的字段（防止污染 formData 结构），空值跳过，用户核对后再提交。
// 应用 AI 识别结果：只覆盖后端明确给出的字段（空值不覆盖），回填后清掉表单校验残留
function applyAiFields() {
  const fields = aiResult.value?.fields || {}
  let applied = 0
  for (const [key, value] of Object.entries(fields)) {
    if (value === '' || value == null) continue
    // 只写入表单里已存在的字段，避免污染 formData 结构
    if (Object.prototype.hasOwnProperty.call(formData, key)) {
      formData[key] = value
      applied++
    }
  }
  if (applied === 0) {
    ElMessage.warning('识别出的字段与当前表单不匹配，请手动填写')
    return
  }
  ElMessage.success(`已填充 ${applied} 个字段，请核对后提交`)
}

// 提交前预检：把当前表单值发给后端做合规/完整性检查，结果只是提示，不拦截提交
async function runAiPrecheck() {
  aiPrecheckLoading.value = true
  aiPrecheckChecked.value = false
  try {
    aiPrecheck.value = await aiFormPrecheckApi({
      processType: selectedType.value,
      form: { ...toRaw(formData) }
    })
    aiPrecheckChecked.value = true
  } catch (error) {
    ElMessage.error(error.message || '合规预审失败')
    aiPrecheck.value = {}
  } finally {
    aiPrecheckLoading.value = false
  }
}

// 语音输入：浏览器录音 → 转 base64 → 调 ASR，识别结果填入描述框
/* 语音填单：录音器实例与已录到的音频分片（停止后拼成 Blob 再转 WAV 上传） */
const mediaRecorder = ref(null)
const audioChunks = ref([])

// 录音依赖安全上下文（HTTPS / localhost / 127.0.0.1）。
// 用局域网 IP 走 http 访问时 navigator.mediaDevices 为 undefined——这是浏览器安全策略，不是代码缺陷。
// 这里把不可用原因拆开，避免把"访问方式不对"说成"浏览器不支持"。
const voiceBlockReason = computed(() => {
  if (typeof window === 'undefined') return '当前环境不支持语音输入'
  if (!window.isSecureContext) {
    const origin = `${window.location.protocol}//${window.location.host}`
    return `语音输入需要 HTTPS 或 localhost 环境，当前访问地址是 ${origin}（非安全上下文）。请改用 http://localhost:5173 访问，或直接输入文字`
  }
  if (!navigator.mediaDevices?.getUserMedia) return '当前浏览器不支持录音，请直接输入文字'
  if (!window.MediaRecorder) return '当前浏览器不支持音频编码，请直接输入文字'
  return ''
})

// Safari 只支持 audio/mp4，Chrome/Firefox 走 audio/webm，按浏览器能力依次探测
// 选一个浏览器支持的录音格式（webm/opus 优先），都不支持返回空串让 MediaRecorder 自选
function pickAudioMimeType() {
  if (!window.MediaRecorder?.isTypeSupported) return ''
  const candidates = ['audio/webm;codecs=opus', 'audio/webm', 'audio/mp4', 'audio/ogg;codecs=opus']
  return candidates.find(type => MediaRecorder.isTypeSupported(type)) || ''
}

// 麦克风异常转中文：区分"用户拒绝授权""找不到设备""被占用"三种常见情况
function describeMicError(error) {
  switch (error?.name) {
    case 'NotAllowedError':
    case 'SecurityError':
      return '麦克风权限被拒绝，请点击地址栏左侧的权限图标允许麦克风后重试'
    case 'NotFoundError':
    case 'DevicesNotFoundError':
      return '未检测到麦克风设备，请检查设备是否连接'
    case 'NotReadableError':
      return '麦克风被其他程序占用，请关闭占用的程序后重试'
    default:
      return `无法访问麦克风：${error?.message || '未知错误'}`
  }
}

// 语音输入开关：已在录就停；首次点击申请麦克风权限，授权后开始收集音频分片
async function startVoiceInput() {
  if (mediaRecorder.value) { stopVoiceInput(); return }
  const blockReason = voiceBlockReason.value
  if (blockReason) {
    ElMessage.warning({ message: blockReason, duration: 6000 })
    return
  }
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    audioChunks.value = []
    const mimeType = pickAudioMimeType()
    const recorder = new MediaRecorder(stream, mimeType ? { mimeType } : undefined)
    recorder.ondataavailable = e => { if (e.data.size) audioChunks.value.push(e.data) }
    recorder.onstop = async () => {
      stream.getTracks().forEach(t => t.stop())
      await uploadVoice()
    }
    recorder.start()
    mediaRecorder.value = recorder
    ElMessage.info('开始录音，再次点击结束')
  } catch (error) {
    ElMessage.warning(describeMicError(error))
  }
}

// 停止录音：停掉录音器并断开麦克风轨道（否则浏览器标签页会一直显示录音中）
function stopVoiceInput() {
  if (mediaRecorder.value) {
    mediaRecorder.value.stop()
    mediaRecorder.value = null
  }
}

// 智谱 /audio/transcriptions 只认 wav/mp3/m4a 这类常规容器，浏览器 MediaRecorder 产出的
// webm/opus 会被拒（code 1214 不支持当前文件格式）。所以录制后统一转码成
// 16kHz 单声道 16bit PCM 的 WAV 再上传，不再依赖浏览器的录制格式。
const ASR_SAMPLE_RATE = 16000

/* 把录到的音频转成后端要的格式：解码 → 混成单声道 → 重采样到 16kHz。
   后端语音识别按 16k 单声道 WAV 处理，前端先转好可以省一次服务端转换 */
async function decodeToMono16k(blob) {
  const AudioCtx = window.AudioContext || window.webkitAudioContext
  const OfflineCtx = window.OfflineAudioContext || window.webkitOfflineAudioContext
  if (!AudioCtx || !OfflineCtx) throw new Error('当前浏览器不支持音频转码，请更换 Chrome/Edge')
  const ctx = new AudioCtx()
  try {
    const decoded = await ctx.decodeAudioData(await blob.arrayBuffer())
    const frames = Math.max(1, Math.ceil(decoded.duration * ASR_SAMPLE_RATE))
    const offline = new OfflineCtx(1, frames, ASR_SAMPLE_RATE)
    const source = offline.createBufferSource()
    source.buffer = decoded
    source.connect(offline.destination)
    source.start()
    const rendered = await offline.startRendering()
    return rendered.getChannelData(0)
  } finally {
    try { ctx.close() } catch { /* 关闭失败不影响结果 */ }
  }
}

/** 录音峰值振幅，用来判断麦克风到底有没有采到声音 */
// 峰值振幅：用来判断"是否录到声音"，全静音（峰值过小）就不必上传浪费时间
function peakAmplitude(samples) {
  let peak = 0
  for (let i = 0; i < samples.length; i++) {
    const value = samples[i] < 0 ? -samples[i] : samples[i]
    if (value > peak) peak = value
  }
  return peak
}

// 手工拼 44 字节 WAV 头 + PCM 数据（浏览器没有现成的 WAV 编码器，这里自己写最省依赖）
function encodeWav(samples, sampleRate) {
  const dataSize = samples.length * 2
  const view = new DataView(new ArrayBuffer(44 + dataSize))
  const writeAscii = (offset, value) => {
    for (let i = 0; i < value.length; i++) view.setUint8(offset + i, value.charCodeAt(i))
  }
  writeAscii(0, 'RIFF')
  view.setUint32(4, 36 + dataSize, true)
  writeAscii(8, 'WAVE')
  writeAscii(12, 'fmt ')
  view.setUint32(16, 16, true)               // fmt 块长度
  view.setUint16(20, 1, true)                // 编码：PCM
  view.setUint16(22, 1, true)                // 声道数：单声道
  view.setUint32(24, sampleRate, true)       // 采样率
  view.setUint32(28, sampleRate * 2, true)   // 字节率
  view.setUint16(32, 2, true)                // 块对齐
  view.setUint16(34, 16, true)               // 位深
  writeAscii(36, 'data')
  view.setUint32(40, dataSize, true)
  for (let i = 0, offset = 44; i < samples.length; i++, offset += 2) {
    const s = Math.max(-1, Math.min(1, samples[i]))
    view.setInt16(offset, s < 0 ? s * 0x8000 : s * 0x7fff, true)
  }
  return new Blob([view], { type: 'audio/wav' })
}

/* 上传语音做识别：先校验有没有录到音频、有没有声音，再把 WAV 交给后端 ASR，
   识别文本直接追加进 AI 描述框（用户可改），不自动触发填单 */
async function uploadVoice() {
  if (!audioChunks.value.length) { ElMessage.warning('没有录到音频，请重试'); return }
  aiSpeechLoading.value = true
  try {
    const recorded = new Blob(audioChunks.value, { type: audioChunks.value[0]?.type || 'audio/webm' })
    const samples = await decodeToMono16k(recorded)
    const seconds = samples.length / ASR_SAMPLE_RATE
    // 智谱靠静音检测切分人声片段，全程无声的录音会直接回 1210「no audio segment found」。
    // 实测 0.5 秒的真实语音就能正常识别，所以门槛只用来拦误触的瞬间起停
    if (seconds < 0.3) {
      ElMessage.warning(`录音只有 ${seconds.toFixed(2)} 秒，太短了。请说完再点击“语音输入”结束录音`)
      return
    }
    if (peakAmplitude(samples) < 0.005) {
      ElMessage.warning('这段录音没有人声。请检查系统麦克风是否被静音、输入音量是否为 0，或被其他程序占用')
      return
    }
    const wav = encodeWav(samples, ASR_SAMPLE_RATE)
    const base64 = await new Promise((resolve, reject) => {
      const reader = new FileReader()
      reader.onload = () => resolve(String(reader.result).split(',')[1] || '')
      reader.onerror = reject
      reader.readAsDataURL(wav)
    })
    const res = await aiSpeechTranscribeApi(base64, 'voice.wav', 'zh')
    const text = res?.text || ''
    if (!text) { ElMessage.warning('未识别出内容，请重试'); return }
    aiDescription.value = aiDescription.value
      ? aiDescription.value + ' ' + text
      : text
    ElMessage.success(`语音已转写（${seconds.toFixed(1)} 秒）`)
  } catch (error) {
    const message = error?.message || ''
    // 1210 = 智谱静音检测没找到人声片段，原始报错用户看不懂
    ElMessage.error(message.includes('1210') || message.includes('no audio segment')
      ? '没有检测到人声，请靠近麦克风、放慢语速再说一次'
      : (message || '语音转写失败'))
  } finally {
    aiSpeechLoading.value = false
  }
}

/* 表单主体：实例引用 + 全部字段的默认值（一个 reactive 装所有类型的字段，切类型时只重置相关项）
   PAID_LEAVE_TYPES：带薪假期白名单，用于在界面上提示"该类型不扣薪" */
const formRef = ref()
const formData = reactive(getDefaultForm())
const PAID_LEAVE_TYPES = ['年假', '婚假', '产假', '陪产假', '调休']
const leavePaidHint = computed(() => {
  const type = formData.holidayType
  if (!type) return '按请假类型自动判定'
  return PAID_LEAVE_TYPES.includes(type) ? '带薪假（系统自动判定）' : '无薪假（系统自动判定）'
})
/* 校验规则按类型动态生成（每种表单的必填项不同），不写死一份大规则表；
   submitTime 是页面上展示的"提交时间"，deptOptions 给部门下拉用 */
const formRules = computed(() => buildRules(selectedType.value))
const submitTime = ref('')
const deptOptions = ref([])
/* 各表单独立的附件/子项状态与提交中标记：分开存是为了切类型时互不干扰 */
const outgoingAttachments = ref([])
const submittingOutgoing = ref(false)
const incomingAttachments = ref([])
const incomingOfficialFile = ref(null)
const submittingIncoming = ref(false)
const supplyItems = ref([])
const supplyAttachments = ref([])
const submittingSupply = ref(false)
const meetingAttachments = ref([])
const submittingMeeting = ref(false)
const meetingUserOptions = ref([])
const patchContext = ref(null)
const patchContextLoading = ref(false)
const patchAttachments = ref([])
const patchEvidenceUploading = ref(0)
const patchWitnessOptions = computed(() => meetingUserOptions.value.filter(user => user.id !== Number(currentUserId.value)))
const patchTypeOptions = computed(() => {
  const context = patchContext.value
  const pending = context?.pendingTypes || []
  const pendingAm = pending.includes('AM') || pending.includes('BOTH')
  const pendingPm = pending.includes('PM') || pending.includes('BOTH')
  return [
    { label: '上班打卡', value: 'AM', disabled: !context?.canPatchAm || pendingAm },
    { label: '下班打卡', value: 'PM', disabled: !context?.canPatchPm || pendingPm },
    { label: '上下班打卡', value: 'BOTH', disabled: !context?.canPatchAm || !context?.canPatchPm || pendingAm || pendingPm }
  ]
})
const completedWorkItems = ref([])
const workPlanItems = ref([])
const workReportAttachments = ref([])
const submittingWorkReport = ref(false)
const meetingRooms = ref([])
async function loadMeetingRooms() {
  try {
    meetingRooms.value = await meetingRoomListApi() || []
  } catch (e) {
    meetingRooms.value = []
  }
}
const selectedMeetingRoom = computed(() => meetingRooms.value.find(room => room.roomName === formData.meetingRoom))
const outgoingDocumentNo = computed(() => {
  const prefix = formData.documentPrefix || 'OA发'
  const year = formData.documentYear || new Date().getFullYear()
  const sequence = formData.documentSequence || '未发文'
  return prefix + '〔' + year + '〕' + sequence + '号'
})
const outgoingBodyPreview = computed(() => {
  const html = sanitizeRichText(formData.documentBody || '')
  return isEmptyRichText(html) ? '（正文内容）' : html
})
const outgoingBodyPreviewHtml = computed(() =>
  outgoingBodyPreview.value === '（正文内容）' ? '' : outgoingBodyPreview.value)

const incomingDocumentNo = computed(() => '收文-' + (formData.documentNumber || '未编号'))
const officeSupplyDocumentNo = computed(() => '用品领用-' + (formData.supplyReceiveDate || today.value).replaceAll('-', ''))
const meetingDocumentNo = computed(() => '会议预定-' + (formData.startTime || today.value).replace(/[- :]/g, '').slice(0, 12))
const workReportDocumentNo = computed(() => '工作汇报-' + (formData.reportEndDate || today.value).replaceAll('-', ''))
const holidayDocumentNo = computed(() => '请假-' + today.value.replaceAll('-', ''))
const bursementDocumentNo = computed(() => '报销-' + today.value.replaceAll('-', ''))
const evectionDocumentNo = computed(() => '出差-' + today.value.replaceAll('-', ''))
const overtimeDocumentNo = computed(() => '加班-' + today.value.replaceAll('-', ''))
const regularDocumentNo = computed(() => '转正-' + today.value.replaceAll('-', ''))
const resignDocumentNo = computed(() => '离职-' + today.value.replaceAll('-', ''))
const patchDocumentNo = computed(() => '考勤补卡-' + (formData.patchDate || today.value).replaceAll('-', ''))
const reimbursementDetailTotal = computed(() => formData.details.reduce((sum, row) => sum + (Number(row.detailmoney) || 0), 0))
const reimbursementInvoiceTotal = computed(() => formData.details.reduce((sum, row) => sum + (Number(row.invoices) || 0), 0))
const businessTripDays = computed(() => {
  const start = parseLocalDateTime(formData.startTime)
  const end = parseLocalDateTime(formData.endTime)
  if (!start || !end || end <= start) return 0
  return Math.ceil(((end - start) / 86400000) * 2) / 2
})
const businessTripBudgetTotal = computed(() => Number(formData.transportBudget || 0) + Number(formData.hotelBudget || 0) + Number(formData.otherTripBudget || 0))
const calculatedOvertimeHours = computed(() => {
  const start = parseLocalDateTime(formData.startTime)
  const end = parseLocalDateTime(formData.endTime)
  if (!start || !end || end <= start) return 0
  return Math.max(0, Number((((end - start) / 3600000) - Number(formData.overtimeBreakHours || 0)).toFixed(1)))
})
const resignationNoticeDays = computed(() => {
  if (!formData.leaveDate) return 0
  const leave = new Date(formData.leaveDate + 'T00:00:00').getTime()
  const current = new Date(today.value + 'T00:00:00').getTime()
  return Math.max(0, Math.ceil((leave - current) / 86400000))
})
watch(reimbursementDetailTotal, value => { formData.totalMoney = Number(value.toFixed(2)) })
watch(reimbursementInvoiceTotal, value => { formData.invoices = value })
watch(calculatedOvertimeHours, value => { formData.hours = value })
async function loadAttendancePatchContext(value, preserveValues = false) {
  const savedType = formData.patchType
  const savedAmTime = formData.requestedAmTime
  const savedPmTime = formData.requestedPmTime
  if (!preserveValues) {
    formData.patchType = ''
    formData.requestedAmTime = ''
    formData.requestedPmTime = ''
  }
  patchContext.value = null
  if (!value) return
  patchContextLoading.value = true
  try {
    patchContext.value = await attendancePatchContextApi(value)
    const available = patchTypeOptions.value.filter(option => !option.disabled)
    if (preserveValues && available.some(option => option.value === savedType)) {
      formData.patchType = savedType
      formData.requestedAmTime = savedAmTime
      formData.requestedPmTime = savedPmTime
    } else if (available.length === 1) {
      formData.patchType = available[0].value
    }
  } catch (error) {
    ElMessage.error(error.message || '考勤记录读取失败')
  } finally {
    patchContextLoading.value = false
  }
}

/** 取 YYYY-MM-DD HH:mm:ss 的日期部分，手写解析避免各浏览器对 "-" 分隔串的处理差异 */
function parseDay(value) {
  const matched = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(value || ''))
  if (!matched) return null
  return new Date(Number(matched[1]), Number(matched[2]) - 1, Number(matched[3]))
}

function startOfToday() {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return today
}

/** 起止时间最早可选日。backfillDays=0 即今天，>0 时往前放宽（加班补报昨天/前天） */
function earliestDate(backfillDays = 0) {
  const floor = startOfToday()
  if (backfillDays > 0) floor.setDate(floor.getDate() - backfillDays)
  return floor
}

/** 输出 YYYY-MM-DD，让提示文案里的日期和后端保持一致 */
function formatDay(date) {
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
}

/** 起点时间（请假开始/出差出发/加班开始）：下限之前禁选 */
function disableTimeStartDate(date, backfillDays = 0) {
  if (!date) return false
  const day = new Date(date)
  day.setHours(0, 0, 0, 0)
  return day.getTime() < earliestDate(backfillDays).getTime()
}

/** 终点时间：既不早于下限，也不早于起点时间 */
function disableTimeEndDate(date, backfillDays = 0) {
  if (!date) return false
  const day = new Date(date)
  day.setHours(0, 0, 0, 0)
  const floor = earliestDate(backfillDays)
  const start = parseDay(formData.startTime)
  if (start && start.getTime() > floor.getTime()) floor.setTime(start.getTime())
  return day.getTime() < floor.getTime()
}

/** 加班允许补报的天数：昨天、前天 */
const OVERTIME_BACKFILL_DAYS = 2
const disableOvertimeStartDate = (date) => disableTimeStartDate(date, OVERTIME_BACKFILL_DAYS)
const disableOvertimeEndDate = (date) => disableTimeEndDate(date, OVERTIME_BACKFILL_DAYS)

/** 起止时间通用校验，传各流程自己的字段名与补报天数，报错文案才对得上表单 */
function timeRangeValidators(startLabel, endLabel, backfillDays = 0) {
  const tooEarly = (label) => backfillDays > 0
    ? `${label}不能早于${formatDay(earliestDate(backfillDays))}，补报只限最近${backfillDays}天`
    : `${label}不能早于今天`
  return {
    start: (_rule, value, callback) => {
      const start = parseDay(value)
      if (start && start.getTime() < earliestDate(backfillDays).getTime()) {
        return callback(new Error(tooEarly(startLabel)))
      }
      return callback()
    },
    end: (_rule, value, callback) => {
      const end = parseDay(value)
      if (!end) return callback()
      const start = parseDay(formData.startTime)
      if (start && end.getTime() < start.getTime()) {
        return callback(new Error(`${endLabel}不能早于${startLabel}`))
      }
      if (end.getTime() < earliestDate(backfillDays).getTime()) {
        return callback(new Error(tooEarly(endLabel)))
      }
      return callback()
    }
  }
}

const leaveTimeValidators = timeRangeValidators('开始时间', '结束时间')
const evectionTimeValidators = timeRangeValidators('出发时间', '返程时间')
const overtimeTimeValidators = timeRangeValidators('开始时间', '结束时间', OVERTIME_BACKFILL_DAYS)

/** 单日期是否早于今天。选择器已禁选，但手输、复制粘贴、旧草稿恢复仍可能带进历史日期 */
function isBeforeToday (value) {
  const day = parseDay(value)
  return !!day && day.getTime() < startOfToday().getTime()
}

/** 提交前兜底拦截：命中就提示并阻断，返回 true 表示调用方应 return */
function blockIfBeforeToday (value, label) {
  if (!isBeforeToday(value)) return false
  ElMessage.warning(`${label}不能早于${formatDay(startOfToday())}`)
  return true
}

function disablePatchDate(date) {
  if (!date) return false
  const value = new Date(date)
  value.setHours(0, 0, 0, 0)
  const latest = new Date()
  latest.setHours(23, 59, 59, 999)
  const earliest = new Date()
  earliest.setHours(0, 0, 0, 0)
  earliest.setDate(earliest.getDate() - 30)
  return value > latest || value < earliest
}

function attendanceStatusTag(status) {
  if (Number(status) === 10) return 'success'
  if (Number(status) === 13 || Number(status) === 14) return 'danger'
  return 'warning'
}

function parseLocalDateTime(value) {
  if (!value) return 0
  const timestamp = new Date(String(value).replace(' ', 'T')).getTime()
  return Number.isNaN(timestamp) ? 0 : timestamp
}

function getDefaultForm() {
  return {
    // 通用
    approver: '', ccUsers: [], reason: '',
    // 请假
    holidayType: '', days: 0.5, startTime: '', endTime: '', paidLeave: '否', handover: '', contactPhone: '',
    // 报销
    totalMoney: 0, invoices: 0, subject: '', reimbursementDate: localDateString(),
    paymentMethod: '银行转账', costCenter: '', payeeAccount: '',
    details: [{ expenseDate: localDateString(), expenseType: '', descript: '', detailmoney: 0, invoiceNo: '', invoices: 0 }],
    // 出差
    destination: '', traffic: '', stayDays: 0, partners: [], tripType: '国内出差', itinerary: '',
    tripCostCenter: '', bookingRequirement: [], transportBudget: 0, hotelBudget: 0,
    otherTripBudget: 0, advanceRequired: '否', advanceAmount: 0,
    // 加班
    overtimeType: '', hours: 0, compensationType: '按公司制度执行', overtimeBreakHours: 0,
    overtimeLocation: '公司办公区', overtimeProject: '', transportArrangement: '无需安排',
    mealArrangement: '无需安排', overtimeWork: '',
    // 转正
    entryDate: '', regularDate: '', dept: '', position: '', workSummary: '', plan: '',
    // 离职
    resignType: '', leaveDate: '', handover: '', resignReasonType: '', handoverPerson: '',
    certificateDelivery: '本人领取', outstandingItems: '', assetReturnItems: [],
    personalPhone: '', personalEmail: '', resignAcknowledged: false,
    // 工作汇报
    reportPeriod: '日报', reportDate: '', workContent: '', workPlan: '',    reportStartDate: localDateString(), reportEndDate: localDateString(), reportTitle: '',
    workSummary: '', workPlanSummary: '', reportIssues: '', reportRemark: '',
    // 会议室预定
    meetingRoom: '', attendeeCount: 1,
    // 办公用品领用
    supplyName: '', supplyQuantity: 1, receiveDate: '', supplyCategory: '',
    // 公文收发
    documentTitle: '', documentNumber: '', mainRecipient: [], copyRecipient: [],
    sourceOrganization: '', receivedDate: '',
    // 公文发文专属
    outgoingTemplate: '标准红头文件', documentPrefix: '', documentYear: new Date().getFullYear(), documentSequence: '',
    documentSecurity: '公开', documentUrgency: '普通', documentOpenType: '主动公开',
    issueDate: localDateString(), issuingDept: '', documentNote: '', documentBody: '',
    // 公文收文专属
    incomingType: '主送（需办理）', incomingReceiveDept: '', incomingHandler: '', leadershipInstruction: '',
    handlingResult: '', handlingDeadline: '', contentSummary: '', incomingRemark: '',
    // 办公用品领用专属
    supplyReceiveDate: localDateString(), supplyUseType: '个人使用', supplyReceiveMethod: '自取',
    supplyReason: '', supplyRemark: '',
    // 会议室预定专属
    meetingRoom: '', meetingTheme: '', meetingHost: '', meetingReminder: '不提醒', meetingParticipants: [],
    meetingDescription: '', meetingRemark: '',
    // 考勤补卡专属
    patchDate: '', patchType: '', requestedAmTime: '', requestedPmTime: '',
    patchReasonType: '', witnessUserId: null
  }
}

/* 按流程类型生成校验规则：每种表单的必填项与格式约束不同，
   统一在这里返回给 formRules，模板上只写 prop 不写规则 */
function buildRules(type) {
  const base = {
    approver: [{ required: true, message: '请选择审批人', trigger: 'change' }],
    reason: [{ required: true, message: '请填写原因/说明', trigger: 'blur' }]
  }
  const t = type
  if (t === 'holiday') return {
    holidayType: [{ required: true, message: '请选择请假类型', trigger: 'change' }],
    startTime: [
      { required: true, message: '请选择开始时间', trigger: 'change' },
      { validator: leaveTimeValidators.start, trigger: 'change' }
    ],
    endTime: [
      { required: true, message: '请选择结束时间', trigger: 'change' },
      { validator: leaveTimeValidators.end, trigger: 'change' }
    ],
    days: [{ required: true, message: '请填写请假天数', trigger: 'blur' }],
    paidLeave: [{ required: true, message: '请选择是否带薪', trigger: 'change' }],
    contactPhone: [{ pattern: /^1[3-9]\d{9}$/, message: '请输入正确的手机号', trigger: 'blur' }],
    reason: base.reason
  }
  if (t === 'bursement') return {
    totalMoney: [{ required: true, message: '请填写报销总金额', trigger: 'blur' }],
    reimbursementDate: [{ required: true, message: '请选择报销日期', trigger: 'change' }],
    subject: [{ required: true, message: '请选择报销科目', trigger: 'change' }],
    paymentMethod: [{ required: true, message: '请选择支付方式', trigger: 'change' }],
    reason: base.reason, approver: base.approver
  }
  if (t === 'evection') return {
    tripType: [{ required: true, message: '请选择出差类型', trigger: 'change' }],
    destination: [{ required: true, message: '请填写目的地', trigger: 'blur' }],
    startTime: [
      { required: true, message: '请选择出发时间', trigger: 'change' },
      { validator: evectionTimeValidators.start, trigger: 'change' }
    ],
    endTime: [
      { required: true, message: '请选择返程时间', trigger: 'change' },
      { validator: evectionTimeValidators.end, trigger: 'change' }
    ],
    traffic: [{ required: true, message: '请选择交通工具', trigger: 'change' }],
    itinerary: [{ required: true, message: '请填写行程安排', trigger: 'blur' }],
    reason: base.reason, approver: base.approver
  }
  if (t === 'overtime') return {
    overtimeType: [{ required: true, message: '请选择加班类型', trigger: 'change' }],
    compensationType: [{ required: true, message: '请选择补偿方式', trigger: 'change' }],
    startTime: [
      { required: true, message: '请选择开始时间', trigger: 'change' },
      { validator: overtimeTimeValidators.start, trigger: 'change' }
    ],
    endTime: [
      { required: true, message: '请选择结束时间', trigger: 'change' },
      { validator: overtimeTimeValidators.end, trigger: 'change' }
    ],
    hours: [{ required: true, message: '请填写加班时长', trigger: 'blur' }],
    overtimeLocation: [{ required: true, message: '请选择加班地点', trigger: 'change' }],
    overtimeWork: [{ required: true, message: '请填写加班工作内容', trigger: 'blur' }],
    reason: base.reason, approver: base.approver
  }
  if (t === 'regular') return {
    entryDate: [{ required: true, message: '请选择入职日期', trigger: 'change' }],
    regularDate: [{ required: true, message: '请选择转正日期', trigger: 'change' }],
    dept: [{ required: true, message: '请选择部门', trigger: 'change' }],
    position: [{ required: true, message: '请填写职位', trigger: 'blur' }],
    workSummary: [{ required: true, message: '请填写工作总结', trigger: 'blur' }],
    reason: base.reason, approver: base.approver
  }
  if (t === 'resign') return {
    resignType: [{ required: true, message: '请选择离职类型', trigger: 'change' }],
    leaveDate: [{ required: true, message: '请选择离职日期', trigger: 'change' }],
    resignReasonType: [{ required: true, message: '请选择离职原因类别', trigger: 'change' }],
    handoverPerson: [{ required: true, message: '请选择工作交接人', trigger: 'change' }],
    handover: [{ required: true, message: '请填写工作交接计划', trigger: 'blur' }],
    certificateDelivery: [{ required: true, message: '请选择证明送达方式', trigger: 'change' }],
    personalPhone: [{ pattern: /^1[3-9]\d{9}$/, message: '请输入正确的手机号', trigger: 'blur' }],
    personalEmail: [{ type: 'email', message: '请输入正确的邮箱地址', trigger: 'blur' }],
    resignAcknowledged: [{ validator: (_rule, value, callback) => value ? callback() : callback(new Error('请确认离职交接与保密义务')), trigger: 'change' }],
    reason: base.reason, approver: base.approver
  }
  if (t === 'work_report') return {
    reportPeriod: [{ required: true, message: '请选择汇报周期', trigger: 'change' }],
    reportStartDate: [{ required: true, message: '请选择开始日期', trigger: 'change' }],
    reportEndDate: [{ required: true, message: '请选择结束日期', trigger: 'change' }]
  }
  if (t === 'meeting_room') return {
    meetingRoom: [{ required: true, message: '请选择会议室', trigger: 'change' }],
    attendeeCount: [{ required: true, message: '请填写参会人数', trigger: 'blur' }],
    startTime: [{ required: true, message: '请选择开始时间', trigger: 'change' }],
    endTime: [{ required: true, message: '请选择结束时间', trigger: 'change' }],
    reason: base.reason, approver: base.approver
  }
  if (t === 'office_supplies') return {
    supplyName: [{ required: true, message: '请填写用品名称', trigger: 'blur' }],
    supplyQuantity: [{ required: true, message: '请填写领用数量', trigger: 'blur' }],
    receiveDate: [{ required: true, message: '请选择领用日期', trigger: 'change' }],
    supplyCategory: [{ required: true, message: '请选择用途类别', trigger: 'change' }],
    reason: base.reason, approver: base.approver
  }
  if (t === 'official_outgoing') return {
    documentTitle: [{ required: true, message: '请填写公文标题', trigger: 'blur' }],
    documentNumber: [{ required: true, message: '请填写发文字号', trigger: 'blur' }],
    mainRecipient: [{ required: true, message: '请填写主送单位', trigger: 'blur' }],
    reason: base.reason, approver: base.approver
  }
  if (t === 'official_incoming') return {
    documentTitle: [{ required: true, message: '请填写来文标题', trigger: 'blur' }],
    documentNumber: [{ required: true, message: '请填写来文字号', trigger: 'blur' }],
    sourceOrganization: [{ required: true, message: '请填写来文单位', trigger: 'blur' }],
    receivedDate: [{ required: true, message: '请选择收文日期', trigger: 'change' }],
    reason: base.reason, approver: base.approver
  }
  if (t === 'attendance_patch') return {
    patchDate: [{ required: true, message: '请选择补卡日期', trigger: 'change' }],
    patchType: [{ required: true, message: '请选择补卡范围', trigger: 'change' }],
    requestedAmTime: [{ required: ['AM', 'BOTH'].includes(formData.patchType), message: '请选择实际上班时间', trigger: 'change' }],
    requestedPmTime: [{ required: ['PM', 'BOTH'].includes(formData.patchType), message: '请选择实际下班时间', trigger: 'change' }],
    patchReasonType: [{ required: true, message: '请选择补卡原因', trigger: 'change' }],
    reason: [{ required: true, min: 10, max: 500, message: '请填写10至500字的补卡说明', trigger: 'blur' }]
  }
  return base
}

// 报销明细行
// 报销明细行：新增空行 / 删除指定行（至少保留一条由模板的 disabled 控制）
function addDetail() {
  formData.details.push({ expenseDate: localDateString(), expenseType: '', descript: '', detailmoney: 0, invoiceNo: '', invoices: 0 })
}
function removeDetail(i) {
  if (formData.details.length <= 1) {
    ElMessage.warning('至少保留一条明细')
    return
  }
  formData.details.splice(i, 1)
}

// ===== AI 发票识别：上传票据图片 → 自动填一行报销明细 =====
const invoiceInput = ref(null)
const invoiceRecognizing = ref(false)

function triggerInvoicePick() { invoiceInput.value?.click() }

function onInvoicePicked(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.warning('发票图片不能超过 5MB，请压缩后重试')
    return
  }
  const reader = new FileReader()
  reader.onload = async () => {
    invoiceRecognizing.value = true
    try {
      const res = await aiInvoiceRecognizeApi({ image: reader.result, fileName: file.name })
      applyInvoiceDetail(res?.detail)
    } catch (error) {
      ElMessage.error(error.message || '发票识别失败')
    } finally {
      invoiceRecognizing.value = false
    }
  }
  reader.onerror = () => ElMessage.error('图片读取失败')
  reader.readAsDataURL(file)
}

/** 识别结果填进明细：首行还是空行就覆盖，否则追加一行 */
function applyInvoiceDetail(detail) {
  if (!detail) {
    ElMessage.warning('未能识别出可用字段，请手动填写')
    return
  }
  const row = {
    expenseDate: detail.expenseDate || localDateString(),
    expenseType: detail.expenseType || '',
    descript: detail.descript || '',
    detailmoney: Number(detail.detailmoney) || 0,
    invoiceNo: detail.invoiceNo || '',
    invoices: Number(detail.invoices) || 1
  }
  const first = formData.details[0]
  const isBlank = first && !String(first.descript || '').trim()
    && !Number(first.detailmoney) && !String(first.invoiceNo || '').trim()
  if (isBlank) Object.assign(first, row)
  else formData.details.push(row)

  if (!row.detailmoney) ElMessage.warning('已填入明细，但没能识别出金额，请手动补填')
  else ElMessage.success(`已识别并填入明细：${row.detailmoney} 元，请核对金额与类别`)
}

async function loadDeptOptions() {
  try {
    const result = await deptListApi()
    const rows = Array.isArray(result) ? result : (result?.records || [])
    deptOptions.value = rows.map(row => ({
      id: Number(row.deptId ?? row.dept_id ?? row.id),
      name: row.deptName ?? row.dept_name ?? row.name
    })).filter(row => Number.isFinite(row.id) && row.name)
  } catch {
    deptOptions.value = []
  }
}

async function loadMeetingUserOptions() {
  try {
    const result = await workspaceUsersApi()
    const rows = Array.isArray(result?.members)
      ? result.members
      : (Array.isArray(result?.records) ? result.records : (Array.isArray(result) ? result : []))
    meetingUserOptions.value = rows.map(row => ({
      id: Number(row.userId ?? row.user_id ?? row.id),
      name: row.userRealname ?? row.user_realname ?? row.realName ?? row.userName ?? row.user_name
    })).filter(row => Number.isFinite(row.id) && row.name)
  } catch {
    meetingUserOptions.value = []
  }
}

function formatAttachmentSize(value) {
  const size = Number(value || 0)
  if (!size) return '-'
  if (size < 1024) return size + ' B'
  if (size < 1024 * 1024) return (size / 1024).toFixed(1) + ' KB'
  return (size / 1024 / 1024).toFixed(2) + ' MB'
}

function beforePatchEvidenceUpload(file) {
  if (patchAttachments.value.length + patchEvidenceUploading.value >= 5) {
    ElMessage.warning('补卡证明材料最多上传5份')
    return false
  }
  const suffix = String(file.name || '').split('.').pop()?.toLowerCase()
  const allowed = file.type?.startsWith('image/') || suffix === 'pdf'
  if (!allowed) {
    ElMessage.warning('证明材料仅支持图片或 PDF')
    return false
  }
  if (file.size > 10 * 1024 * 1024) {
    ElMessage.warning('单个证明材料不能超过 10MB')
    return false
  }
  return true
}

async function uploadPatchEvidence(options) {
  if (patchAttachments.value.length + patchEvidenceUploading.value >= 5) {
    options.onError?.(new Error('补卡证明材料最多上传5份'))
    return
  }
  patchEvidenceUploading.value += 1
  try {
    const uploaded = await fileUploadApi(options.file, {}, percent => options.onProgress?.({ percent }))
    patchAttachments.value.push({
      fileId: uploaded.fileId,
      fileName: options.file.name,
      fileSize: options.file.size,
      fileType: options.file.type || options.file.name.split('.').pop() || '未知'
    })
    options.onSuccess?.(uploaded)
    ElMessage.success('证明材料上传成功')
  } catch (error) {
    options.onError?.(error)
    ElMessage.error(error.message || '证明材料上传失败')
  } finally {
    patchEvidenceUploading.value -= 1
  }
}

function removePatchEvidence(index) {
  patchAttachments.value.splice(index, 1)
}

function formatNow() {
  const now = new Date()
  const pad = value => String(value).padStart(2, '0')
  return now.getFullYear() + '-' + pad(now.getMonth() + 1) + '-' + pad(now.getDate()) + ' ' + pad(now.getHours()) + ':' + pad(now.getMinutes()) + ':' + pad(now.getSeconds())
}

function localDateString() {
  const now = new Date()
  const pad = value => String(value).padStart(2, '0')
  return now.getFullYear() + '-' + pad(now.getMonth() + 1) + '-' + pad(now.getDate())
}

async function uploadOutgoingAttachment(options) {
  try {
    const uploaded = await fileUploadApi(options.file, { userId: currentUserId.value }, percent => options.onProgress?.({ percent }))
    outgoingAttachments.value.push({
      fileId: uploaded.fileId,
      fileName: options.file.name,
      fileSize: options.file.size,
      fileType: options.file.type || options.file.name.split('.').pop() || '未知',
      uploadTime: formatNow(),
      remark: ''
    })
    options.onSuccess?.(uploaded)
    ElMessage.success('附件上传成功')
  } catch (error) {
    options.onError?.(error)
    ElMessage.error(error.message || '附件上传失败')
  }
}

function removeOutgoingAttachment(index) {
  outgoingAttachments.value.splice(index, 1)
}

function outgoingDraftKey() {
  return 'oa-outgoing-document-draft-' + currentUserId.value
}

function saveOutgoingDraft() {
  const draft = {
    formData: { ...formData },
    attachments: outgoingAttachments.value
  }
  localStorage.setItem(outgoingDraftKey(), JSON.stringify(draft))
  ElMessage.success('草稿已保存')
}

function restoreOutgoingDraft() {
  try {
    const saved = JSON.parse(localStorage.getItem(outgoingDraftKey()) || 'null')
    if (!saved) return
    Object.assign(formData, saved.formData || {})
    outgoingAttachments.value = Array.isArray(saved.attachments) ? saved.attachments : []
  } catch {
    outgoingAttachments.value = []
  }
}

function closeOutgoingDocument() {
  activeStep.value = 0
}

// 发文提交：校验必填（标题/正文）后调发文接口，附上富文本正文与附件
async function submitOutgoingDocument() {
  const richBody = sanitizeRichText(formData.documentBody || '')
  if (!formData.outgoingTemplate || !formData.documentTitle || !formData.issueDate || !formData.mainRecipient.length || isEmptyRichText(richBody)) {
    ElMessage.warning('请填写套红模板、标题、发文日期、主送部门和公文正文')
    return
  }
  if (blockIfBeforeToday(formData.issueDate, '发文日期')) return
  submittingOutgoing.value = true
  try {
    await processCreateApi({
      ...formData,
      documentBody: richBody,
      processType: 'official_outgoing',
      processName: formData.documentTitle,
      userId: currentUserId.value,
      userName: currentUserName.value,
      deptId: userStore.userInfo?.deptId,
      attachId: outgoingAttachments.value[0]?.fileId,
      attachmentIds: outgoingAttachments.value.map(item => item.fileId),
      attachments: outgoingAttachments.value.map(item => ({ fileId: item.fileId, fileName: item.fileName, remark: item.remark }))
    })
    localStorage.removeItem(outgoingDraftKey())
    ElMessage.success('公文发文已提交')
    submitTime.value = formatNow()
    activeStep.value = 2
  } catch (error) {
    ElMessage.error(error.message || '提交失败')
  } finally {
    submittingOutgoing.value = false
  }
}

async function uploadIncomingAttachment(options) {
  try {
    const uploaded = await fileUploadApi(options.file, { userId: currentUserId.value }, percent => options.onProgress?.({ percent }))
    incomingAttachments.value.push({
      fileId: uploaded.fileId,
      fileName: options.file.name,
      fileSize: options.file.size,
      fileType: options.file.type || options.file.name.split('.').pop() || '未知',
      uploadTime: formatNow(),
      remark: ''
    })
    options.onSuccess?.(uploaded)
    ElMessage.success('附件上传成功')
  } catch (error) {
    options.onError?.(error)
    ElMessage.error(error.message || '附件上传失败')
  }
}

async function uploadIncomingOfficialFile(options) {
  const extension = options.file.name.split('.').pop()?.toLowerCase()
  if (!['pdf', 'doc', 'docx'].includes(extension)) {
    const error = new Error('请上传 PDF 或 Word 格式的正式公文')
    options.onError?.(error)
    ElMessage.warning(error.message)
    return
  }
  try {
    const uploaded = await fileUploadApi(options.file, { userId: currentUserId.value }, percent => options.onProgress?.({ percent }))
    incomingOfficialFile.value = {
      fileId: uploaded.fileId,
      fileName: options.file.name,
      fileSize: options.file.size,
      fileType: options.file.type || extension,
      uploadTime: formatNow()
    }
    options.onSuccess?.(uploaded)
    ElMessage.success('正式公文上传成功')
  } catch (error) {
    options.onError?.(error)
    ElMessage.error(error.message || '正式公文上传失败')
  }
}

function removeIncomingAttachment(index) {
  incomingAttachments.value.splice(index, 1)
}

function incomingDraftKey() {
  return 'oa-incoming-document-draft-' + currentUserId.value
}

function saveIncomingDraft() {
  localStorage.setItem(incomingDraftKey(), JSON.stringify({
    formData: { ...formData },
    attachments: incomingAttachments.value,
    officialFile: incomingOfficialFile.value
  }))
  ElMessage.success('草稿已保存')
}

function restoreIncomingDraft() {
  try {
    const saved = JSON.parse(localStorage.getItem(incomingDraftKey()) || 'null')
    if (!saved) return
    Object.assign(formData, saved.formData || {})
    incomingAttachments.value = Array.isArray(saved.attachments) ? saved.attachments : []
    incomingOfficialFile.value = saved.officialFile || null
  } catch {
    incomingAttachments.value = []
    incomingOfficialFile.value = null
  }
}

function closeIncomingDocument() {
  activeStep.value = 0
}

// 收文提交：来文信息 + 正文件一起提交，登记成功后回列表
async function submitIncomingDocument() {
  if (!formData.documentTitle || !formData.receivedDate || !incomingOfficialFile.value) {
    ElMessage.warning('请填写公文标题、收文日期并上传正式公文')
    return
  }
  submittingIncoming.value = true
  try {
    const attachmentIds = [
      ...incomingAttachments.value.map(item => item.fileId),
      incomingOfficialFile.value.fileId
    ].filter(Boolean)
    await processCreateApi({
      ...formData,
      processType: 'official_incoming',
      processName: formData.documentTitle,
      userId: currentUserId.value,
      userName: currentUserName.value,
      deptId: userStore.userInfo?.deptId,
      attachId: incomingOfficialFile.value.fileId,
      attachmentIds,
      attachments: incomingAttachments.value.map(item => ({ fileId: item.fileId, fileName: item.fileName, remark: item.remark })),
      officialFile: incomingOfficialFile.value
    })
    localStorage.removeItem(incomingDraftKey())
    ElMessage.success('公文收文已提交')
    submitTime.value = formatNow()
    activeStep.value = 2
  } catch (error) {
    ElMessage.error(error.message || '提交失败')
  } finally {
    submittingIncoming.value = false
  }
}

function addSupplyItem() {
  supplyItems.value.push({
    name: '',
    specification: '',
    unit: '个',
    managementType: '办公耗材',
    quantity: 1
  })
}

function removeSupplyItem(index) {
  supplyItems.value.splice(index, 1)
}

async function uploadSupplyAttachment(options) {
  try {
    const uploaded = await fileUploadApi(options.file, { userId: currentUserId.value }, percent => options.onProgress?.({ percent }))
    supplyAttachments.value.push({
      fileId: uploaded.fileId,
      fileName: options.file.name,
      fileSize: options.file.size,
      fileType: options.file.type || options.file.name.split('.').pop() || '未知',
      uploadTime: formatNow(),
      remark: ''
    })
    options.onSuccess?.(uploaded)
    ElMessage.success('附件上传成功')
  } catch (error) {
    options.onError?.(error)
    ElMessage.error(error.message || '附件上传失败')
  }
}

function removeSupplyAttachment(index) {
  supplyAttachments.value.splice(index, 1)
}

function supplyDraftKey() {
  return 'oa-office-supply-draft-' + currentUserId.value
}

function saveSupplyDraft() {
  localStorage.setItem(supplyDraftKey(), JSON.stringify({
    formData: { ...formData },
    items: supplyItems.value,
    attachments: supplyAttachments.value
  }))
  ElMessage.success('草稿已保存')
}

function restoreSupplyDraft() {
  try {
    const saved = JSON.parse(localStorage.getItem(supplyDraftKey()) || 'null')
    if (!saved) return
    Object.assign(formData, saved.formData || {})
    supplyItems.value = Array.isArray(saved.items) ? saved.items : []
    supplyAttachments.value = Array.isArray(saved.attachments) ? saved.attachments : []
  } catch {
    supplyItems.value = []
    supplyAttachments.value = []
  }
}

function closeSupplyApplication() {
  activeStep.value = 0
}

// 办公用品领用提交：至少一条明细，明细与附件一起提交
async function submitSupplyApplication() {
  const hasInvalidItem = supplyItems.value.some(item => !item.name?.trim() || !item.quantity)
  if (!formData.supplyReceiveDate || !formData.supplyUseType || !formData.supplyReceiveMethod || !formData.supplyReason.trim() || !supplyItems.value.length || hasInvalidItem) {
    ElMessage.warning('请填写领用日期、使用类型、领取方式、申请事由，并至少添加一条完整的领用明细')
    return
  }
  if (blockIfBeforeToday(formData.supplyReceiveDate, '领用日期')) return
  submittingSupply.value = true
  try {
    await processCreateApi({
      ...formData,
      processType: 'office_supplies',
      processName: '办公用品领用申请-' + formData.supplyReceiveDate,
      userId: currentUserId.value,
      userName: currentUserName.value,
      deptId: userStore.userInfo?.deptId,
      supplyItems: supplyItems.value,
      attachId: supplyAttachments.value[0]?.fileId,
      attachmentIds: supplyAttachments.value.map(item => item.fileId),
      attachments: supplyAttachments.value.map(item => ({ fileId: item.fileId, fileName: item.fileName, remark: item.remark }))
    })
    localStorage.removeItem(supplyDraftKey())
    ElMessage.success('办公用品领用申请已提交')
    submitTime.value = formatNow()
    activeStep.value = 2
  } catch (error) {
    ElMessage.error(error.message || '提交失败')
  } finally {
    submittingSupply.value = false
  }
}

function addCompletedWork() {
  completedWorkItems.value.push({ content: '', progress: 100 })
}

function removeCompletedWork(index) {
  completedWorkItems.value.splice(index, 1)
}

function addWorkPlanItem() {
  workPlanItems.value.push({ content: '' })
}

function removeWorkPlanItem(index) {
  workPlanItems.value.splice(index, 1)
}

async function uploadWorkReportAttachment(options) {
  try {
    const uploaded = await fileUploadApi(options.file, { userId: currentUserId.value }, percent => options.onProgress?.({ percent }))
    workReportAttachments.value.push({
      fileId: uploaded.fileId,
      fileName: options.file.name,
      fileSize: options.file.size,
      fileType: options.file.type || options.file.name.split('.').pop() || '未知',
      uploadTime: formatNow(),
      remark: ''
    })
    options.onSuccess?.(uploaded)
    ElMessage.success('附件上传成功')
  } catch (error) {
    options.onError?.(error)
    ElMessage.error(error.message || '附件上传失败')
  }
}

function removeWorkReportAttachment(index) {
  workReportAttachments.value.splice(index, 1)
}

function workReportDraftKey() {
  return 'oa-work-report-draft-' + currentUserId.value
}

function saveWorkReportDraft() {
  localStorage.setItem(workReportDraftKey(), JSON.stringify({
    formData: { ...formData },
    completedWorkItems: completedWorkItems.value,
    workPlanItems: workPlanItems.value,
    attachments: workReportAttachments.value
  }))
  ElMessage.success('草稿已保存')
}

function restoreWorkReportDraft() {
  try {
    const saved = JSON.parse(localStorage.getItem(workReportDraftKey()) || 'null')
    if (!saved) return
    Object.assign(formData, saved.formData || {})
    completedWorkItems.value = Array.isArray(saved.completedWorkItems) ? saved.completedWorkItems : []
    workPlanItems.value = Array.isArray(saved.workPlanItems) ? saved.workPlanItems : []
    workReportAttachments.value = Array.isArray(saved.attachments) ? saved.attachments : []
  } catch {
    completedWorkItems.value = []
    workPlanItems.value = []
    workReportAttachments.value = []
  }
}

function closeWorkReport() {
  activeStep.value = 0
}

// 工作汇报提交：已完成工作与下阶段计划两个列表都转成文本提交，可带附件
async function submitWorkReport() {
  if (!formData.reportPeriod || !formData.reportStartDate || !formData.reportEndDate) {
    ElMessage.warning('请填写汇报类型、开始日期和结束日期')
    return
  }
  if (new Date(formData.reportEndDate).getTime() < new Date(formData.reportStartDate).getTime()) {
    ElMessage.warning('结束日期不能早于开始日期')
    return
  }
  const hasInvalidCompletedWork = completedWorkItems.value.some(item => !item.content?.trim())
  const hasInvalidPlan = workPlanItems.value.some(item => !item.content?.trim())
  if (hasInvalidCompletedWork || hasInvalidPlan) {
    ElMessage.warning('请完善已添加的工作项和计划项内容')
    return
  }

  submittingWorkReport.value = true
  try {
    const reportTitle = formData.reportTitle.trim() || `${formData.reportPeriod}${formData.reportEndDate}工作汇报`
    await processCreateApi({
      ...formData,
      processType: 'work_report',
      processName: reportTitle,
      userId: currentUserId.value,
      userName: currentUserName.value,
      deptId: userStore.userInfo?.deptId,
      completedWorkItems: completedWorkItems.value,
      workPlanItems: workPlanItems.value,
      attachId: workReportAttachments.value[0]?.fileId,
      attachmentIds: workReportAttachments.value.map(item => item.fileId),
      attachments: workReportAttachments.value.map(item => ({ fileId: item.fileId, fileName: item.fileName, remark: item.remark }))
    })
    localStorage.removeItem(workReportDraftKey())
    ElMessage.success('工作汇报已提交')
    submitTime.value = formatNow()
    activeStep.value = 2
  } catch (error) {
    ElMessage.error(error.message || '提交失败')
  } finally {
    submittingWorkReport.value = false
  }
}

async function uploadMeetingAttachment(options) {
  try {
    const uploaded = await fileUploadApi(options.file, { userId: currentUserId.value }, percent => options.onProgress?.({ percent }))
    meetingAttachments.value.push({
      fileId: uploaded.fileId,
      fileName: options.file.name,
      fileSize: options.file.size,
      fileType: options.file.type || options.file.name.split('.').pop() || '未知',
      uploadTime: formatNow(),
      remark: ''
    })
    options.onSuccess?.(uploaded)
    ElMessage.success('附件上传成功')
  } catch (error) {
    options.onError?.(error)
    ElMessage.error(error.message || '附件上传失败')
  }
}

function removeMeetingAttachment(index) {
  meetingAttachments.value.splice(index, 1)
}

function meetingDraftKey() {
  return 'oa-meeting-room-draft-' + currentUserId.value
}

function saveMeetingDraft() {
  localStorage.setItem(meetingDraftKey(), JSON.stringify({
    formData: { ...formData, meetingParticipants: [...formData.meetingParticipants] },
    attachments: meetingAttachments.value
  }))
  ElMessage.success('草稿已保存')
}

function restoreMeetingDraft() {
  try {
    const saved = JSON.parse(localStorage.getItem(meetingDraftKey()) || 'null')
    if (!saved) return
    Object.assign(formData, saved.formData || {})
    formData.meetingParticipants = Array.isArray(formData.meetingParticipants) ? formData.meetingParticipants : []
    meetingAttachments.value = Array.isArray(saved.attachments) ? saved.attachments : []
  } catch {
    meetingAttachments.value = []
  }
}

function closeMeetingApplication() {
  activeStep.value = 0
}

// 会议室预定提交：冲突校验（同房间同时段）在后端做，前端只负责收集参数
async function submitMeetingApplication() {
  if (!formData.meetingRoom || !formData.meetingTheme.trim() || !formData.startTime || !formData.endTime || !formData.meetingHost) {
    ElMessage.warning('请填写会议室、会议主题、会议时间和主持人')
    return
  }
  if (blockIfBeforeToday(formData.startTime, '会议开始时间')) return
  if (blockIfBeforeToday(formData.endTime, '会议结束时间')) return
  if (new Date(formData.endTime).getTime() <= new Date(formData.startTime).getTime()) {
    ElMessage.warning('会议结束时间必须晚于开始时间')
    return
  }

  submittingMeeting.value = true
  try {
    await processCreateApi({
      ...formData,
      processType: 'meeting_room',
      processName: '会议室预定申请-' + formData.meetingTheme.trim(),
      userId: currentUserId.value,
      userName: currentUserName.value,
      deptId: userStore.userInfo?.deptId,
      meetingRoomLocation: selectedMeetingRoom.value?.location || '',
      attachId: meetingAttachments.value[0]?.fileId,
      attachmentIds: meetingAttachments.value.map(item => item.fileId),
      attachments: meetingAttachments.value.map(item => ({ fileId: item.fileId, fileName: item.fileName, remark: item.remark }))
    })
    localStorage.removeItem(meetingDraftKey())
    ElMessage.success('会议室预定申请已提交')
    submitTime.value = formatNow()
    activeStep.value = 2
  } catch (error) {
    ElMessage.error(error.message || '提交失败')
  } finally {
    submittingMeeting.value = false
  }
}

// 走 saveCommonDraft / restoreCommonDraft 的流程类型（共用同一份 formData 草稿）
const COMMON_DRAFT_TYPES = ['holiday', 'bursement', 'evection', 'overtime', 'regular', 'resign', 'attendance_patch']

function goStep1Next() {
  Object.assign(formData, getDefaultForm())
  outgoingAttachments.value = []
  incomingAttachments.value = []
  incomingOfficialFile.value = null
  supplyItems.value = []
  supplyAttachments.value = []
  meetingAttachments.value = []
  completedWorkItems.value = []
  workPlanItems.value = []
  workReportAttachments.value = []
  patchAttachments.value = []
  if (selectedType.value === 'official_outgoing') restoreOutgoingDraft()
  if (selectedType.value === 'official_incoming') restoreIncomingDraft()
  if (selectedType.value === 'office_supplies') restoreSupplyDraft()
  if (selectedType.value === 'meeting_room') restoreMeetingDraft()
  if (selectedType.value === 'work_report') restoreWorkReportDraft()
  if (COMMON_DRAFT_TYPES.includes(selectedType.value)) restoreCommonDraft()
  activeStep.value = 1
}

// 选择流程类型：重置表单为初始值、清掉 AI 结果与预检标记，再进第二步（防止上一类残留数据）
function selectType(code) {
  // 项目管理组直通入口: 跳转业务模块页面
  const entry = PROJECT_ENTRIES.find(e => e.code === code)
  if (entry) return router.push(entry.route)
  selectedType.value = code
  Object.assign(formData, getDefaultForm())
  outgoingAttachments.value = []
  incomingAttachments.value = []
  incomingOfficialFile.value = null
  supplyItems.value = []
  supplyAttachments.value = []
  meetingAttachments.value = []
  completedWorkItems.value = []
  workPlanItems.value = []
  workReportAttachments.value = []
  patchAttachments.value = []
  // 切换流程类型后上一类型的 AI 结果不再适用，一并清掉（描述、识别结果、预审）
  aiDescription.value = ''
  aiResult.value = {}
  aiPrecheck.value = {}
  aiPrecheckChecked.value = false
  if (selectedType.value === 'official_outgoing') restoreOutgoingDraft()
  if (selectedType.value === 'official_incoming') restoreIncomingDraft()
  if (selectedType.value === 'office_supplies') restoreSupplyDraft()
  if (selectedType.value === 'meeting_room') restoreMeetingDraft()
  if (selectedType.value === 'work_report') restoreWorkReportDraft()
  if (COMMON_DRAFT_TYPES.includes(selectedType.value)) restoreCommonDraft()
  activeStep.value = 1
}

function closeCommonForm() {
  activeStep.value = 0
}

function saveCommonDraft() {
  try {
    const draft = selectedType.value === 'attendance_patch'
      ? { formData: toRaw(formData), patchAttachments: toRaw(patchAttachments.value) }
      : toRaw(formData)
    localStorage.setItem('process_draft_' + selectedType.value, JSON.stringify(draft))
    ElMessage.success('草稿已保存')
  } catch {
    ElMessage.error('草稿保存失败')
  }
}

function restoreCommonDraft() {
  try {
    const saved = localStorage.getItem('process_draft_' + selectedType.value)
    if (saved) {
      const draft = JSON.parse(saved)
      if (selectedType.value === 'attendance_patch' && draft.formData) {
        Object.assign(formData, draft.formData)
        patchAttachments.value = Array.isArray(draft.patchAttachments) ? draft.patchAttachments : []
        if (formData.patchDate) loadAttendancePatchContext(formData.patchDate, true)
      } else {
        Object.assign(formData, draft)
      }
    }
  } catch {
    localStorage.removeItem('process_draft_' + selectedType.value)
  }
}

/* 通用提交入口（请假/报销/出差/加班/转正/离职/补卡等走这里）：
   先用当前类型对应的规则校验，再按类型调用各自接口；成功提示后跳回流程中心。
   公文、办公用品、会议室、工作汇报有独立提交函数（各自结构不同） */
async function submitForm() {
  try {
    await formRef.value.validate()
  } catch {
    ElMessage.warning('请完善必填信息')
    return
  }
  if (selectedType.value === 'bursement') {
    const invalidDetail = formData.details.some(row => !row.expenseDate || !row.expenseType || !String(row.descript || '').trim() || Number(row.detailmoney) <= 0)
    if (invalidDetail || reimbursementDetailTotal.value <= 0) {
      ElMessage.warning('请完善报销明细，金额必须大于 0')
      return
    }
  }
  if (selectedType.value === 'evection') {
    if (businessTripDays.value <= 0) {
      ElMessage.warning('返程时间必须晚于出发时间')
      return
    }
    if (formData.advanceRequired === '是' && (Number(formData.advanceAmount) <= 0 || Number(formData.advanceAmount) > businessTripBudgetTotal.value)) {
      ElMessage.warning('借款金额必须大于 0 且不能超过预算合计')
      return
    }
  }
  if (selectedType.value === 'overtime' && calculatedOvertimeHours.value < 0.5) {
    ElMessage.warning('扣除休息时间后，有效加班时长不能少于 0.5 小时')
    return
  }
  if (selectedType.value === 'resign' && resignationNoticeDays.value <= 0) {
    ElMessage.warning('计划离职日期必须晚于申请日期')
    return
  }
  if (selectedType.value === 'attendance_patch') {
    if (patchEvidenceUploading.value > 0) {
      ElMessage.warning('证明材料仍在上传，请稍后再提交')
      return
    }
    if (!patchContext.value) {
      ElMessage.warning('请先读取补卡日期的考勤记录')
      return
    }
    const selectedOption = patchTypeOptions.value.find(option => option.value === formData.patchType)
    if (!selectedOption || selectedOption.disabled) {
      ElMessage.warning('所选考勤范围不可补卡或已有待审批申请')
      return
    }
    if (formData.patchType === 'BOTH' && formData.requestedAmTime >= formData.requestedPmTime) {
      ElMessage.warning('实际下班时间必须晚于实际上班时间')
      return
    }
  }
  let api
  switch (selectedType.value) {
    case 'holiday': api = holidayAddApi; break
    case 'bursement': api = bursementAddApi; break
    case 'evection': api = evectionAddApi; break
    case 'overtime': api = overtimeAddApi; break
    case 'regular': api = regularAddApi; break
    case 'resign': api = resignAddApi; break
    case 'attendance_patch': api = attendancePatchCreateApi; break
    case 'work_report':
    case 'meeting_room':
    case 'office_supplies':
    case 'official_outgoing':
    case 'official_incoming': api = processCreateApi; break
  }
  try {
    if (api) {
      const payload = { ...formData, userId: currentUserId.value, userName: currentUserName.value }
      if (selectedType.value === 'bursement') {
        payload.totalMoney = reimbursementDetailTotal.value
        payload.allMoney = reimbursementDetailTotal.value
        payload.invoices = reimbursementInvoiceTotal.value
      }
      if (selectedType.value === 'evection') {
        payload.tripDays = businessTripDays.value
        payload.tripBudgetTotal = businessTripBudgetTotal.value
        payload.money = {
          transportMoney: Number(formData.transportBudget || 0),
          hotelMoney: Number(formData.hotelBudget || 0),
          otherMoney: Number(formData.otherTripBudget || 0),
          totalMoney: businessTripBudgetTotal.value,
          advanceAmount: formData.advanceRequired === '是' ? Number(formData.advanceAmount || 0) : 0
        }
      }
      if (selectedType.value === 'overtime') payload.hours = calculatedOvertimeHours.value
      if (selectedType.value === 'resign') payload.noticeDays = resignationNoticeDays.value
      if (selectedType.value === 'attendance_patch') {
        payload.evidenceFileIds = patchAttachments.value.map(item => item.fileId)
      }
      if (api === processCreateApi) {
        payload.processType = selectedType.value
        payload.processName = currentTypeMeta.value.label + '-' + Date.now()
      }
      await api(payload)
      localStorage.removeItem('process_draft_' + selectedType.value)
    }
    const d = new Date()
    const p = n => String(n).padStart(2,'0')
    submitTime.value = `${d.getFullYear()}-${p(d.getMonth()+1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
    activeStep.value = 2
    ElMessage.success('提交成功！')
  } catch (error) {
    ElMessage.error(error.message || '提交失败，请稍后重试')
  }
}

function restart() {
  selectedType.value = ''
  Object.assign(formData, getDefaultForm())
  patchContext.value = null
  patchAttachments.value = []
  activeStep.value = 0
}

onMounted(() => {
  loadProcessTypes()
  loadAiTypes()
  loadDeptOptions()
  loadMeetingUserOptions()
  loadMeetingRooms()
})
</script>

<style scoped lang="scss">
/* ===== 页头 + 步骤：动态 Hero ===== */
.process-hero {
  position: relative;
  overflow: hidden;
  border-radius: 14px;
  padding: 22px 24px 20px;
  background: var(--oa-surface);
  border: 1px solid var(--oa-border);
  color: var(--oa-text);
  box-shadow: 0 1px 2px var(--oa-shadow);
}
.hero-top {
  position: relative;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 22px;
}
.hero-title-wrap {
  display: flex;
  align-items: center;
  gap: 13px;
}
.hero-icon {
  width: 44px; height: 44px;
  border-radius: 12px;
  display: flex; align-items: center; justify-content: center;
  background: var(--oa-primary-soft);
  color: var(--oa-primary);
  flex-shrink: 0;
  animation: heroIconPop .45s cubic-bezier(.34,1.56,.64,1) both;
}
@keyframes heroIconPop {
  from { transform: scale(.86); opacity: 0; }
  to { transform: scale(1); opacity: 1; }
}
.hero-title {
  margin: 0 0 3px;
  font-size: 20px;
  font-weight: 650;
  letter-spacing: -.2px;
  color: var(--oa-text);
}
.hero-sub {
  margin: 0;
  font-size: 12.5px;
  color: var(--oa-muted);
}
/* 自定义步骤指示器：细线 + 小方节点 */
.hero-steps {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 10px;
}
.hero-step {
  display: flex;
  align-items: center;
  gap: 9px;
  flex-shrink: 0;
}
.hero-step-node {
  position: relative;
  width: 26px; height: 26px;
  border-radius: 8px;
  display: flex; align-items: center; justify-content: center;
  background: var(--oa-surface);
  border: 1px solid var(--oa-border);
  color: var(--oa-muted);
  font-size: 11px;
  flex-shrink: 0;
  transition: all .28s ease;
}
.hero-step-pulse {
  position: absolute;
  inset: -1px;
  border-radius: 9px;
  border: 1.5px solid color-mix(in srgb, var(--oa-primary) 50%, transparent);
  animation: heroPulse 2.2s ease-out infinite;
}
@keyframes heroPulse {
  0% { transform: scale(1); opacity: .85; }
  100% { transform: scale(1.5); opacity: 0; }
}
.hero-step-text {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
}
.hero-step-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--oa-muted);
  transition: color .3s;
}
.hero-step-desc {
  font-size: 11.5px;
  color: color-mix(in srgb, var(--oa-muted) 72%, transparent);
  transition: color .3s;
}
.hero-step.active {
  .hero-step-node {
    background: var(--oa-primary);
    color: #fff;
    border-color: var(--oa-primary);
    box-shadow: 0 4px 12px -4px color-mix(in srgb, var(--oa-primary) 65%, transparent);
  }
  .hero-step-title { color: var(--oa-text); }
  .hero-step-desc { color: var(--oa-muted); }
}
.hero-step.done {
  .hero-step-node {
    background: color-mix(in srgb, var(--oa-primary) 12%, var(--oa-surface));
    border-color: color-mix(in srgb, var(--oa-primary) 26%, var(--oa-border));
    color: var(--oa-primary);
  }
  .hero-step-title { color: color-mix(in srgb, var(--oa-text) 78%, transparent); }
  .hero-step-desc { color: color-mix(in srgb, var(--oa-muted) 86%, transparent); }
}
.hero-step-line {
  flex: 1;
  height: 1px;
  margin-top: 13px;
  border-radius: 1px;
  background: var(--oa-border);
  overflow: hidden;
  min-width: 30px;
}
.hero-step-line-fill {
  display: block;
  height: 100%;
  width: 0;
  background: var(--oa-primary);
  border-radius: 1px;
  transition: width .45s ease;
}
.hero-step-line.done .hero-step-line-fill { width: 100%; }
@media (max-width: 640px) {
  .hero-step-desc { display: none; }
  .process-hero { padding: 18px 16px 16px; }
}
@media (prefers-reduced-motion: reduce) {
  .hero-icon, .hero-step-pulse { animation: none; }
  .hero-step-node, .hero-step-line-fill { transition: none; }
}

.outgoing-document {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 350px;
  min-height: calc(100vh - 160px);
  background: #fff;
  border: 1px solid #e5eaf2;
  color: #334155;
}
.outgoing-editor {
  min-width: 0;
  padding: 20px 24px 34px;
}
.incoming-document {
  display: block;
  min-height: calc(100vh - 160px);
}
.incoming-document .outgoing-editor {
  max-width: none;
  padding-bottom: 42px;
}
.outgoing-header {
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
  min-height: 34px;
  h2 { margin: 0; font-size: 20px; color: #26364b; }
  .el-tag { position: absolute; right: 0; }
}
.outgoing-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 42px;
  margin: 18px 0 16px;
  font-size: 13px;
  color: #465568;
}
.outgoing-section {
  position: relative;
  padding: 0 0 24px;
  h3 {
    margin: 0 0 14px;
    padding: 0 0 12px;
    border-bottom: 2px solid #bbd9ff;
    color: #3b4a5d;
    font-size: 15px;
  }
}
.section-caption {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 16px 0 18px;
  color: #1677d9;
  font-size: 15px;
  font-weight: 600;
  &::before {
    width: 4px;
    height: 15px;
    border-radius: 2px;
    background: #1677d9;
    content: '';
  }
}
.outgoing-form {
  padding: 0 28px 0 10px;
  :deep(.el-form-item) { margin-bottom: 18px; }
}

// 请假、报销、出差等常用申请统一使用更舒展的单据布局。
.application-document {
  background: #fff;

  .outgoing-editor {
    box-sizing: border-box;
    width: 100%;
    max-width: 1280px;
    margin: 0 auto;
    padding: 32px 48px 56px;
  }

  .outgoing-header {
    min-height: 34px;
    padding-bottom: 0;

    h2 {
      font-size: 20px;
      font-weight: 600;
    }
  }

  .application-meta {
    display: flex;
    flex-wrap: wrap;
    gap: 12px 42px;
    margin: 18px 0 26px;
    border: 0;
    background: transparent;

    span {
      display: inline-flex;
      min-width: 0;
      align-items: center;
      padding: 0;
      border: 0;
    }

    small {
      color: #465568;
      font-size: 13px;
      line-height: 20px;

      &::after { content: '：'; }
    }

    strong {
      overflow: hidden;
      color: #465568;
      font-size: 13px;
      font-weight: 400;
      line-height: 20px;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
  }

  .outgoing-section {
    padding-bottom: 12px;

    h3 {
      margin-bottom: 24px;
      padding-bottom: 13px;
    }
  }

  .section-caption {
    max-width: 1080px;
    margin: 0 auto 24px;
  }

  .outgoing-form {
    max-width: 1080px;
    margin: 0 auto;
    padding: 0;

    :deep(.el-row) { row-gap: 2px; }
    :deep(.el-col-8) { max-width: 50%; flex: 0 0 50%; }
    :deep(.el-form-item) { margin-bottom: 26px; }
    :deep(.el-form-item__label) {
      padding-right: 14px;
      color: #4b5b70;
      font-weight: 500;
    }
    :deep(.el-input__wrapper),
    :deep(.el-select__wrapper),
    :deep(.el-input-number .el-input__wrapper) { min-height: 40px; }
    :deep(.el-form-item__content > .el-input-number) {
      width: auto !important;
      min-width: 0;
      flex: 1;
    }
    :deep(.el-textarea__inner) {
      padding: 12px 14px;
      line-height: 1.7;
    }
  }

  .detail-form-item,
  .attachment-form-item {
    display: block;
    padding-top: 8px;

    :deep(.el-form-item__label) {
      display: flex;
      width: 100% !important;
      height: auto;
      justify-content: flex-start;
      margin-bottom: 12px;
      padding: 0;
      line-height: 22px;
    }

    :deep(.el-form-item__content) {
      display: block;
      margin-left: 0 !important;
    }
  }

  .detail-form-item :deep(.el-table) { border-radius: 4px; }
}

.field-unit {
  flex: 0 0 auto;
  margin-left: 8px;
  color: #64748b;
  line-height: 40px;
}

.reimbursement-form {
  :deep(.el-form-item__label) { white-space: nowrap; }
  .detail-form-item {
    overflow-x: auto;
    padding-bottom: 4px;
  }
  .detail-form-item :deep(.el-table) {
    min-width: 995px;
  }
}

.enterprise-form {
  :deep(.el-form-item__label) {
    width: 112px !important;
    flex: 0 0 112px;
    white-space: nowrap;
  }

  .form-subsection {
    max-width: none;
    margin: 8px 0 24px;
    padding-top: 22px;
    border-top: 1px solid #edf1f6;
  }

  :deep(.el-checkbox-group) {
    display: flex;
    flex-wrap: wrap;
    gap: 8px 20px;
  }

  :deep(.el-checkbox) {
    height: auto;
    margin-right: 0;
    white-space: normal;
  }

  :deep(.el-checkbox__label) {
    line-height: 1.6;
    white-space: normal;
  }
}

.attendance-patch-section {
  .section-caption:not(:first-of-type) { margin-top: 12px; }
}

.attendance-snapshot {
  display: grid;
  grid-template-columns: minmax(220px, 1.4fr) repeat(2, minmax(180px, 1fr));
  min-height: 92px;
  margin: -2px 0 30px 88px;
  border: 1px solid #dce3ec;
  border-radius: 6px;
  background: #f8fafc;

  :deep(.el-empty) {
    grid-column: 1 / -1;
    padding: 14px 0;
  }
}

.attendance-snapshot__heading,
.attendance-snapshot__item {
  display: flex;
  min-width: 0;
  align-items: center;
  padding: 18px 20px;
  border-right: 1px solid #e3e8ef;
}

.attendance-snapshot__heading {
  flex-direction: column;
  align-items: flex-start;
  justify-content: center;
  gap: 7px;

  span { color: #24364b; font-size: 15px; font-weight: 600; }
  small { color: #68778a; font-size: 12px; }
}

.attendance-snapshot__item {
  gap: 12px;
  white-space: nowrap;

  span { color: #68778a; font-size: 13px; }
  strong { color: #26364b; font-size: 16px; font-weight: 600; }
  .el-tag { margin-left: auto; }
}

.attendance-snapshot__message {
  grid-column: 1 / -1;
  margin: 0;
  padding: 9px 20px;
  border-top: 1px solid #e3e8ef;
  color: #68778a;
  font-size: 12px;
}


.patch-evidence-item {
  :deep(.el-form-item__content) { display: flex; flex-wrap: wrap; gap: 10px 14px; }
}

.patch-evidence-tip {
  color: #7a8798;
  font-size: 12px;
}

.patch-evidence-table {
  width: 100%;
  margin-top: 2px;
}

:global(.attendance-patch-witness-popper .el-select-dropdown__wrap) {
  max-height: 220px !important;
}

@media (max-width: 1100px) {
  .application-document {
    .outgoing-editor { padding: 28px 32px 48px; }
  }
  .attendance-snapshot { grid-template-columns: 1fr 1fr; }
  .attendance-snapshot__heading { grid-column: 1 / -1; border-right: 0; border-bottom: 1px solid #e3e8ef; }
  .attendance-snapshot__item:nth-of-type(3) { border-right: 0; }
}

@media (max-width: 800px) {
  .application-document {
    .outgoing-editor { padding: 22px 18px 40px; }
    .outgoing-header { justify-content: flex-start; }
    .outgoing-header .el-tag { position: static; margin-left: auto; }
    .application-meta { gap: 8px 24px; }
    .outgoing-form :deep(.el-col) { width: 100%; max-width: 100%; flex: 0 0 100%; }
  }
  .attendance-snapshot { margin-left: 0; }
}

@media (max-width: 520px) {
  .application-document {
    .outgoing-editor { padding-right: 14px; padding-left: 14px; }
    .application-meta { display: grid; grid-template-columns: 1fr; }
    .outgoing-form :deep(.el-form-item) { display: block; }
    .outgoing-form :deep(.el-form-item__label) {
      width: 100% !important;
      height: auto;
      justify-content: flex-start;
      margin-bottom: 8px;
      padding: 0;
      line-height: 22px;
    }
    .outgoing-form :deep(.el-form-item__content) { margin-left: 0 !important; }
  }
  .attendance-snapshot { display: block; }
  .attendance-snapshot__heading,
  .attendance-snapshot__item { border-right: 0; border-bottom: 1px solid #e3e8ef; }
  .attendance-snapshot__message { border-top: 0; }
}
.attachment-section {
  .el-upload {
    position: absolute;
    right: 0;
    top: -6px;
  }
}
.supply-detail-section {
  .supply-add-button {
    position: absolute;
    top: -6px;
    right: 0;
  }
}
.work-report-table-section {
  .work-report-add-button {
    position: absolute;
    top: -6px;
    right: 0;
  }
}
.progress-unit { margin-left: 6px; color: #64748b; }
.outgoing-attachment-table {
  width: 100%;
  margin-top: 12px;
  :deep(.el-table__empty-block) { min-height: 116px; }
}
.incoming-official-section { padding-bottom: 12px; }
.incoming-official-upload {
  display: block;
  width: 100%;
  :deep(.el-upload) { display: block; width: 100%; }
  :deep(.el-upload-dragger) {
    display: flex;
    width: 100%;
    min-height: 154px;
    flex-direction: column;
    justify-content: center;
    border-color: #dfe7f0;
    background: #fff;
  }
}
.official-file-icon {
  margin-bottom: 10px;
  color: #8da1bb;
  font-size: 30px;
}
.official-file-name { color: #7b8da4; font-size: 14px; }
.official-file-help { margin-top: 8px; color: #a8b4c3; font-size: 12px; }
.remove-official-file { margin-top: 6px; }
.rich-view :deep(p), .rich-view :deep(div) { margin: 0 0 .4em; }
/* 预览是白纸公文，正文固定深色；用户未选颜色时显示的也是黑字（与打印一致） */
.document-body-preview.rich-view { color: #1f2328; line-height: 1.6; }
.outgoing-preview {
  padding: 0 12px;
  border-left: 1px solid #e5eaf2;
  background: #fbfcfe;
  > header {
    display: flex;
    justify-content: space-between;
    align-items: center;
    height: 42px;
    border-bottom: 1px solid #e6ebf2;
    color: #334155;
    font-size: 14px;
  }
}
.document-sheet {
  display: flex;
  flex-direction: column;
  box-sizing: border-box;
  min-height: 380px;
  margin: 12px 0;
  padding: 38px 28px 34px;
  background: #fff;
  border: 1px solid #e0e4e9;
  box-shadow: 0 2px 9px rgba(40, 60, 80, .13);
  text-align: center;
  font-family: 'SimSun', serif;
}
.document-unit { color: #d81e1e; font-size: 22px; letter-spacing: 5px; }
.document-kind { margin-top: 8px; color: #d81e1e; font-size: 15px; letter-spacing: 10px; }
.document-rule { height: 2px; margin: 18px 0 46px; background: #d81e1e; }
.document-sheet h4 { margin: 0 0 16px; color: #242424; font-size: 16px; line-height: 1.6; }
.document-body-preview {
  flex: 1;
  margin: 0;
  color: #9aa4b2;
  font-size: 13px;
  line-height: 1.8;
  text-align: left;
  white-space: pre-wrap;
  word-break: break-all;
}
.document-signature {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 10px;
  margin-top: 38px;
  color: #415064;
  font-size: 13px;
}
.outgoing-actions {
  position: sticky;
  bottom: 0;
  z-index: 2;
  grid-column: 1 / -1;
  display: flex;
  justify-content: center;
  gap: 10px;
  padding: 12px;
  border-top: 1px solid #e4eaf1;
  background: rgba(255, 255, 255, .96);
  box-shadow: 0 -3px 12px rgba(30, 55, 80, .06);
  .el-button { min-width: 72px; }
}
@media (max-width: 1150px) {
  .outgoing-document { grid-template-columns: 1fr; }
  .outgoing-preview { display: none; }
}
@media (max-width: 720px) {
  .outgoing-editor { padding: 16px 12px 26px; }
  .outgoing-meta { gap: 8px 16px; }
  .outgoing-form { padding-right: 0; }
  .outgoing-form :deep(.el-col) { width: 100%; max-width: 100%; flex: 0 0 100%; }
}
/* ===== 步骤1 类型选择：分组 + 卡片 ===== */
.type-select-panel {
  padding: 20px 22px 24px;
}
.type-select-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  margin-bottom: 20px;
  gap: 16px;
}
.type-select-title {
  margin: 0 0 4px;
  font-size: 17px;
  font-weight: 600;
  color: var(--oa-text);
}
.type-select-sub {
  margin: 0;
  font-size: 13px;
  color: var(--oa-muted);
}
.type-select-hint {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: var(--oa-muted);
  .el-icon { color: var(--oa-primary); }
}
.type-groups {
  display: flex;
  flex-direction: column;
  gap: 22px;
}
.type-group-head {
  display: flex;
  align-items: center;
  gap: 9px;
  margin-bottom: 12px;
}
.type-group-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex-shrink: 0;
}
.type-group-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--oa-text);
  white-space: nowrap;
}
.type-group-line {
  flex: 1;
  height: 1px;
  background: var(--oa-border);
  opacity: .6;
}
.type-group-count {
  font-size: 12px;
  color: var(--oa-muted);
  background: var(--oa-hover);
  border-radius: 10px;
  padding: 1px 9px;
  white-space: nowrap;
}
.type-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(148px, 1fr));
  gap: 14px;
}
.type-card {
  position: relative;
  min-height: 108px;
  padding: 16px 10px 13px;
  border: 1px solid var(--oa-border);
  border-radius: 12px;
  cursor: pointer;
  transition: transform .22s ease, box-shadow .22s ease, border-color .22s ease, background .22s ease;
  background: var(--oa-surface);
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  .type-icon {
    width: 50px;
    height: 50px;
    border-radius: 14px;
    display: flex;
    align-items: center;
    justify-content: center;
    background: color-mix(in srgb, currentColor 11%, transparent);
    transition: transform .22s ease;
    flex-shrink: 0;
  }
  .type-name {
    font-size: 13.5px;
    font-weight: 500;
    color: var(--oa-text);
    line-height: 1.35;
  }
  .check-icon {
    position: absolute;
    top: 8px;
    right: 8px;
    color: var(--oa-primary);
    animation: typeCheckPop .25s ease;
  }
  &:hover {
    transform: translateY(-3px);
    border-color: color-mix(in srgb, var(--oa-primary) 40%, var(--oa-border));
    box-shadow: 0 8px 22px rgba(20, 30, 60, .09);
    .type-icon { transform: scale(1.07); }
  }
  &.active {
    border-color: var(--oa-primary);
    background: var(--oa-primary-soft);
    box-shadow: 0 6px 18px color-mix(in srgb, var(--oa-primary) 18%, transparent);
  }
}
@keyframes typeCheckPop {
  from { transform: scale(.4); opacity: 0; }
  to { transform: scale(1); opacity: 1; }
}
@media (max-width: 720px) {
  .type-grid { grid-template-columns: repeat(auto-fill, minmax(118px, 1fr)); }
  .type-select-head { flex-direction: column; align-items: flex-start; }
}
@media (prefers-reduced-motion: reduce) {
  .type-card, .type-icon, .check-icon { transition: none; animation: none; }
}
.process-form {
  padding: 8px 4px;
}
.detail-table {
  width: 100%;
}
.success-panel {
  padding: 20px 60px 40px;
  .result-actions {
    display: flex;
    justify-content: center;
    gap: 14px;
  }
}
.mt-16 { margin-top: 16px; }
.summary-box {
  max-width: 600px;
  margin: 0 auto;
}
</style>
