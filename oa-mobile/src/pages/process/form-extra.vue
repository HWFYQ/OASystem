<template>
  <view class="form-page">
    <!-- 类型头 -->
    <view class="type-head card">
      <view class="type-badge" :style="{ background: meta.color }">{{ meta.label.slice(0, 1) }}</view>
      <view class="type-info">
        <view class="type-title">{{ meta.label }}</view>
        <view class="type-sub">请填写以下信息后提交</view>
      </view>
    </view>

    <!-- 公文发文 -->
    <template v-if="typeKey === 'official_outgoing'">
      <view class="card">
        <view class="section-title">发文信息</view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>套红模板</text>
          <picker class="picker" mode="selector" :range="templateOptions" :value="indexOf(templateOptions, form.outgoingTemplate)" @change="onPick('outgoingTemplate', templateOptions, $event)">
            <view class="field-value" :class="{ placeholder: !form.outgoingTemplate }">{{ form.outgoingTemplate || '请选择套红模板' }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>标题</text>
          <input v-model="form.documentTitle" class="field-input" :maxlength="100" placeholder="请输入公文标题" />
        </view>
        <view class="field">
          <text class="field-label">字号</text>
          <input v-model="form.documentPrefix" class="field-input" :maxlength="30" placeholder="如：OA发" />
        </view>
        <view class="field">
          <text class="field-label">年份</text>
          <input v-model="form.documentYear" class="field-input" type="number" :maxlength="4" placeholder="请输入年份" />
        </view>
        <view class="field">
          <text class="field-label">第几号文</text>
          <input v-model="form.documentSequence" class="field-input" :maxlength="20" placeholder="请输入序号" />
        </view>
        <view class="field">
          <text class="field-label">密级</text>
          <picker class="picker" mode="selector" :range="securityOptions" :value="indexOf(securityOptions, form.documentSecurity)" @change="onPick('documentSecurity', securityOptions, $event)">
            <view class="field-value">{{ form.documentSecurity }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label">紧急程度</text>
          <picker class="picker" mode="selector" :range="urgencyOptions" :value="indexOf(urgencyOptions, form.documentUrgency)" @change="onPick('documentUrgency', urgencyOptions, $event)">
            <view class="field-value">{{ form.documentUrgency }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label">公开类别</text>
          <picker class="picker" mode="selector" :range="openTypeOptions" :value="indexOf(openTypeOptions, form.documentOpenType)" @change="onPick('documentOpenType', openTypeOptions, $event)">
            <view class="field-value">{{ form.documentOpenType }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>发文日期</text>
          <picker class="picker" mode="date" :value="datePart(form.issueDate)" @change="onDate('issueDate', $event)">
            <view class="field-value" :class="{ placeholder: !form.issueDate }">{{ form.issueDate || '请选择发文日期' }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label">发文部门</text>
          <input v-model="form.issuingDept" class="field-input" :maxlength="50" placeholder="请输入发文部门" />
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>主送部门</text>
          <input v-model="form.mainRecipientText" class="field-input" :maxlength="200" placeholder="多个部门用逗号分隔" />
        </view>
        <view class="field">
          <text class="field-label">抄送部门</text>
          <input v-model="form.copyRecipientText" class="field-input" :maxlength="200" placeholder="多个部门用逗号分隔" />
        </view>
        <view class="field field-block">
          <text class="field-label">附注</text>
          <textarea v-model="form.documentNote" class="field-textarea" :maxlength="500" placeholder="请输入附注/备注" />
        </view>
      </view>

      <view class="card">
        <view class="section-title">公文正文</view>
        <view class="field field-block">
          <textarea v-model="form.documentBody" class="field-textarea body-textarea" :maxlength="5000" placeholder="请输入公文正文内容" />
        </view>
      </view>
    </template>

    <!-- 公文收文 -->
    <template v-if="typeKey === 'official_incoming'">
      <view class="card">
        <view class="section-title">收文信息</view>
        <view class="field">
          <text class="field-label">收文类型</text>
          <picker class="picker" mode="selector" :range="incomingTypeOptions" :value="indexOf(incomingTypeOptions, form.incomingType)" @change="onPick('incomingType', incomingTypeOptions, $event)">
            <view class="field-value">{{ form.incomingType }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label">来文字号</text>
          <input v-model="form.documentNumber" class="field-input" :maxlength="50" placeholder="请输入来文字号" />
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>公文标题</text>
          <input v-model="form.documentTitle" class="field-input" :maxlength="100" placeholder="请输入公文标题" />
        </view>
        <view class="field">
          <text class="field-label">密级</text>
          <picker class="picker" mode="selector" :range="securityOptions" :value="indexOf(securityOptions, form.documentSecurity)" @change="onPick('documentSecurity', securityOptions, $event)">
            <view class="field-value">{{ form.documentSecurity }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label">紧急程度</text>
          <picker class="picker" mode="selector" :range="urgencyOptions" :value="indexOf(urgencyOptions, form.documentUrgency)" @change="onPick('documentUrgency', urgencyOptions, $event)">
            <view class="field-value">{{ form.documentUrgency }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>收文日期</text>
          <picker class="picker" mode="date" :value="datePart(form.receivedDate)" @change="onDate('receivedDate', $event)">
            <view class="field-value" :class="{ placeholder: !form.receivedDate }">{{ form.receivedDate || '请选择收文日期' }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label">主办人</text>
          <input v-model="form.incomingHandler" class="field-input" :maxlength="50" placeholder="请输入主办人姓名" />
        </view>
        <view class="field">
          <text class="field-label">办理期限</text>
          <picker class="picker" mode="date" :value="datePart(form.handlingDeadline)" @change="onDate('handlingDeadline', $event)">
            <view class="field-value" :class="{ placeholder: !form.handlingDeadline }">{{ form.handlingDeadline || '请选择办理期限' }}</view>
          </picker>
        </view>
      </view>

      <view class="card">
        <view class="section-title">收文内容</view>
        <view class="field field-block">
          <text class="field-label"><text class="required">*</text>内容摘要</text>
          <textarea v-model="form.contentSummary" class="field-textarea" :maxlength="1000" placeholder="请输入内容摘要" />
        </view>
        <view class="field field-block">
          <text class="field-label">领导批示</text>
          <textarea v-model="form.leadershipInstruction" class="field-textarea" :maxlength="1000" placeholder="请输入领导批示" />
        </view>
        <view class="field field-block">
          <text class="field-label">办理结果</text>
          <textarea v-model="form.handlingResult" class="field-textarea" :maxlength="1000" placeholder="请输入办理结果" />
        </view>
        <view class="field field-block">
          <text class="field-label">备注</text>
          <textarea v-model="form.incomingRemark" class="field-textarea" :maxlength="500" placeholder="请输入备注" />
        </view>
      </view>
    </template>

    <!-- 工作汇报 -->
    <template v-if="typeKey === 'work_report'">
      <view class="card">
        <view class="section-title">汇报信息</view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>汇报类型</text>
          <picker class="picker" mode="selector" :range="reportPeriodOptions" :value="indexOf(reportPeriodOptions, form.reportPeriod)" @change="onPick('reportPeriod', reportPeriodOptions, $event)">
            <view class="field-value">{{ form.reportPeriod }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>开始日期</text>
          <picker class="picker" mode="date" :value="datePart(form.reportStartDate)" @change="onDate('reportStartDate', $event)">
            <view class="field-value" :class="{ placeholder: !form.reportStartDate }">{{ form.reportStartDate || '请选择开始日期' }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>结束日期</text>
          <picker class="picker" mode="date" :value="datePart(form.reportEndDate)" @change="onDate('reportEndDate', $event)">
            <view class="field-value" :class="{ placeholder: !form.reportEndDate }">{{ form.reportEndDate || '请选择结束日期' }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label">标题</text>
          <input v-model="form.reportTitle" class="field-input" :maxlength="100" placeholder="选填，默认自动生成" />
        </view>
      </view>

      <view class="card">
        <view class="section-title">汇报内容</view>
        <view class="field field-block">
          <text class="field-label"><text class="required">*</text>工作总结</text>
          <textarea v-model="form.workSummary" class="field-textarea" :maxlength="500" placeholder="请输入工作总结" />
        </view>
        <view class="field field-block">
          <text class="field-label">工作计划</text>
          <textarea v-model="form.workPlanSummary" class="field-textarea" :maxlength="500" placeholder="请输入工作计划" />
        </view>
        <view class="field field-block">
          <text class="field-label">问题/协调事项</text>
          <textarea v-model="form.reportIssues" class="field-textarea" :maxlength="500" placeholder="请输入遇到的问题或需要协调的事项" />
        </view>
        <view class="field field-block">
          <text class="field-label">备注</text>
          <textarea v-model="form.reportRemark" class="field-textarea" :maxlength="500" placeholder="请输入备注" />
        </view>
      </view>
    </template>

    <!-- 用品领用 -->
    <template v-if="typeKey === 'office_supplies'">
      <view class="card">
        <view class="section-title">领用信息</view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>领用日期</text>
          <picker class="picker" mode="date" :value="datePart(form.supplyReceiveDate)" @change="onDate('supplyReceiveDate', $event)">
            <view class="field-value" :class="{ placeholder: !form.supplyReceiveDate }">{{ form.supplyReceiveDate || '请选择领用日期' }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>使用类型</text>
          <picker class="picker" mode="selector" :range="supplyUseTypeOptions" :value="indexOf(supplyUseTypeOptions, form.supplyUseType)" @change="onPick('supplyUseType', supplyUseTypeOptions, $event)">
            <view class="field-value">{{ form.supplyUseType }}</view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>领取方式</text>
          <picker class="picker" mode="selector" :range="supplyMethodOptions" :value="indexOf(supplyMethodOptions, form.supplyReceiveMethod)" @change="onPick('supplyReceiveMethod', supplyMethodOptions, $event)">
            <view class="field-value">{{ form.supplyReceiveMethod }}</view>
          </picker>
        </view>
        <view class="field field-block">
          <text class="field-label"><text class="required">*</text>申请事由</text>
          <textarea v-model="form.supplyReason" class="field-textarea" :maxlength="500" placeholder="请输入申请事由" />
        </view>
        <view class="field field-block">
          <text class="field-label">备注</text>
          <textarea v-model="form.supplyRemark" class="field-textarea" :maxlength="500" placeholder="请输入备注" />
        </view>
      </view>

      <view class="card">
        <view class="section-title">领用明细</view>
        <view v-for="(row, index) in supplyItems" :key="index" class="supply-row">
          <view class="supply-head">
            <text class="supply-index">明细 {{ index + 1 }}</text>
            <text class="supply-del" @click="removeSupplyItem(index)">删除</text>
          </view>
          <view class="supply-line">
            <text class="supply-label">名称</text>
            <input v-model="row.name" class="supply-input" :maxlength="100" placeholder="请输入物品名称" />
          </view>
          <view class="supply-line">
            <text class="supply-label">规格</text>
            <input v-model="row.specification" class="supply-input" :maxlength="100" placeholder="请输入规格型号" />
          </view>
          <view class="supply-line">
            <text class="supply-label">数量</text>
            <input v-model="row.quantity" class="supply-input" type="number" placeholder="请输入领用数量" />
          </view>
        </view>
        <view class="add-row-btn" @click="addSupplyItem">添加办公用品</view>
      </view>
    </template>

    <!-- 会议预定 -->
    <template v-if="typeKey === 'meeting_room'">
      <view class="card">
        <view class="section-title">会议信息</view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>会议主题</text>
          <input v-model="form.meetingTheme" class="field-input" :maxlength="100" placeholder="请输入会议主题" />
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>开始时间</text>
          <view class="datetime">
            <picker class="dt-picker" mode="date" :value="datePart(form.startTime)" @change="onDateTime('startTime', 'date', $event)">
              <view class="dt-value" :class="{ placeholder: !form.startTime }">{{ form.startTime ? datePart(form.startTime) : '选择日期' }}</view>
            </picker>
            <picker class="dt-picker" mode="time" :value="timePart(form.startTime)" @change="onDateTime('startTime', 'time', $event)">
              <view class="dt-value" :class="{ placeholder: !form.startTime }">{{ form.startTime ? timePart(form.startTime) : '选择时间' }}</view>
            </picker>
          </view>
        </view>
        <view class="field">
          <text class="field-label"><text class="required">*</text>结束时间</text>
          <view class="datetime">
            <picker class="dt-picker" mode="date" :value="datePart(form.endTime)" @change="onDateTime('endTime', 'date', $event)">
              <view class="dt-value" :class="{ placeholder: !form.endTime }">{{ form.endTime ? datePart(form.endTime) : '选择日期' }}</view>
            </picker>
            <picker class="dt-picker" mode="time" :value="timePart(form.endTime)" @change="onDateTime('endTime', 'time', $event)">
              <view class="dt-value" :class="{ placeholder: !form.endTime }">{{ form.endTime ? timePart(form.endTime) : '选择时间' }}</view>
            </picker>
          </view>
        </view>
        <view class="field">
          <text class="field-label">会议室ID</text>
          <input v-model="form.meetingRoom" class="field-input" type="number" placeholder="可留空表示线上会议" />
        </view>
        <view class="field">
          <text class="field-label">参会人ID</text>
          <input v-model="form.meetingParticipants" class="field-input" :maxlength="200" placeholder="选填，多个ID用逗号分隔" />
        </view>
        <view class="field field-block">
          <text class="field-label">会议说明</text>
          <textarea v-model="form.meetingDescription" class="field-textarea" :maxlength="500" placeholder="请输入会议议程、注意事项等" />
        </view>
        <view class="field field-block">
          <text class="field-label">申请备注</text>
          <textarea v-model="form.meetingRemark" class="field-textarea" :maxlength="500" placeholder="请输入申请备注" />
        </view>
      </view>
    </template>

    <!-- 5 类扩展流程统一支持附件，后端字段 attachments: [{fileId,fileName,remark}] -->
    <AttachmentPicker v-model="form.attachments" />

    <view class="bottom-space"></view>

    <view class="submit-bar">
      <view class="submit-btn" :class="{ disabled: submitting }" @click="submit">
        {{ submitting ? '提交中...' : '提交申请' }}
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { processCreateApi } from '@/api/process'
import { useUserStore } from '@/store/user'
import AttachmentPicker from '@/components/AttachmentPicker.vue'

const userStore = useUserStore()

const TYPE_META = {
  official_outgoing: { label: '公文发文', desc: '红头文件与发文审批', color: '#8a63d2' },
  official_incoming: { label: '公文收文', desc: '收文登记与办理', color: '#7c5cd6' },
  work_report: { label: '工作汇报', desc: '日报 / 周报 / 月报', color: '#0ea5e9' },
  office_supplies: { label: '用品领用', desc: '办公用品领用申请', color: '#14b8a6' },
  meeting_room: { label: '会议预定', desc: '会议室与参会安排', color: '#ff8a3d' }
}

const templateOptions = ['标准红头文件', '通知类公文', '函件类公文']
const securityOptions = ['公开', '内部', '秘密', '机密']
const urgencyOptions = ['普通', '加急', '特急']
const openTypeOptions = ['主动公开', '依申请公开', '不予公开']
const incomingTypeOptions = ['主送（需办理）', '抄送（阅知）', '内部传阅']
const reportPeriodOptions = ['日报', '周报', '月报']
const supplyUseTypeOptions = ['个人使用', '部门使用', '项目使用']
const supplyMethodOptions = ['自取', '配送']

const typeKey = ref('')
const submitting = ref(false)
const meta = computed(() => TYPE_META[typeKey.value] || { label: '填写申请', color: '#2f6bff', desc: '' })

const form = reactive({
  // 公文发文
  outgoingTemplate: '标准红头文件',
  documentTitle: '',
  documentPrefix: '',
  documentYear: new Date().getFullYear(),
  documentSequence: '',
  documentSecurity: '公开',
  documentUrgency: '普通',
  documentOpenType: '主动公开',
  issueDate: '',
  issuingDept: '',
  mainRecipientText: '',
  copyRecipientText: '',
  documentNote: '',
  documentBody: '',
  // 公文收文
  incomingType: '主送（需办理）',
  documentNumber: '',
  receivedDate: '',
  incomingHandler: '',
  leadershipInstruction: '',
  handlingResult: '',
  handlingDeadline: '',
  contentSummary: '',
  incomingRemark: '',
  // 工作汇报
  reportPeriod: '日报',
  reportStartDate: '',
  reportEndDate: '',
  reportTitle: '',
  workSummary: '',
  workPlanSummary: '',
  reportIssues: '',
  reportRemark: '',
  // 用品领用
  supplyReceiveDate: '',
  supplyUseType: '个人使用',
  supplyReceiveMethod: '自取',
  supplyReason: '',
  supplyRemark: '',
  // 会议预定
  meetingTheme: '',
  meetingRoom: '',
  meetingParticipants: '',
  meetingDescription: '',
  meetingRemark: '',
  // 会议起止时间
  startTime: '',
  endTime: '',
  // 通用附件（5 类扩展流程共用）
  attachments: []
})

const supplyItems = ref([{ name: '', specification: '', quantity: 1 }])

function localDate() {
  const now = new Date()
  const pad = (value) => String(value).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

function datePart(value) {
  return value ? String(value).slice(0, 10) : localDate()
}

function timePart(value) {
  const text = value ? String(value) : ''
  return text.length >= 16 ? text.slice(11, 16) : '09:00'
}

function indexOf(options, value) {
  const index = options.indexOf(value)
  return index < 0 ? 0 : index
}

function onPick(key, options, event) {
  const value = options[Number(event.detail.value)]
  form[key] = value || ''
}

function onDate(key, event) {
  form[key] = event.detail.value
}

function onDateTime(key, part, event) {
  const date = datePart(form[key])
  const time = timePart(form[key])
  const nextDate = part === 'date' ? event.detail.value : date
  const nextTime = part === 'time' ? event.detail.value : time
  form[key] = `${nextDate} ${nextTime}:00`
}

function splitList(text) {
  return String(text || '')
    .split(/[,，、\s]+/)
    .map((item) => item.trim())
    .filter(Boolean)
}

function addSupplyItem() {
  supplyItems.value.push({ name: '', specification: '', quantity: 1 })
}

function removeSupplyItem(index) {
  supplyItems.value.splice(index, 1)
}

function timeValue(value) {
  return new Date(String(value).replace(/-/g, '/')).getTime()
}

function validate() {
  const type = typeKey.value
  if (type === 'official_outgoing') {
    if (!form.outgoingTemplate) return '请选择套红模板'
    if (!form.documentTitle.trim()) return '请输入公文标题'
    if (!form.issueDate) return '请选择发文日期'
    if (!splitList(form.mainRecipientText).length) return '请输入主送部门'
    if (!form.documentBody.trim()) return '请输入公文正文'
    return ''
  }
  if (type === 'official_incoming') {
    if (!form.documentTitle.trim()) return '请输入公文标题'
    if (!form.receivedDate) return '请选择收文日期'
    if (!form.contentSummary.trim()) return '请输入内容摘要'
    return ''
  }
  if (type === 'work_report') {
    if (!form.reportPeriod) return '请选择汇报类型'
    if (!form.reportStartDate) return '请选择开始日期'
    if (!form.reportEndDate) return '请选择结束日期'
    if (timeValue(form.reportEndDate) < timeValue(form.reportStartDate)) return '结束日期不能早于开始日期'
    if (!form.workSummary.trim()) return '请输入工作总结'
    return ''
  }
  if (type === 'office_supplies') {
    if (!form.supplyReceiveDate) return '请选择领用日期'
    if (!form.supplyUseType) return '请选择使用类型'
    if (!form.supplyReceiveMethod) return '请选择领取方式'
    if (!form.supplyReason.trim()) return '请输入申请事由'
    if (!supplyItems.value.length) return '请至少添加一条领用明细'
    const invalid = supplyItems.value.some((row) => !String(row.name || '').trim() || !(Number(row.quantity) > 0))
    if (invalid) return '请完善领用明细的名称和数量'
    return ''
  }
  if (type === 'meeting_room') {
    if (!form.meetingTheme.trim()) return '请输入会议主题'
    if (!form.startTime) return '请选择会议开始时间'
    if (!form.endTime) return '请选择会议结束时间'
    if (timeValue(form.endTime) <= timeValue(form.startTime)) return '结束时间必须晚于开始时间'
    return ''
  }
  return '暂不支持该流程类型'
}

function buildPayload() {
  const type = typeKey.value
  const userName =
    userStore.userInfo?.userRealname ||
    userStore.userInfo?.realName ||
    userStore.userInfo?.userName ||
    ''
  const base = {
    processType: type,
    userId: userStore.userInfo?.userId ?? 1,
    userName,
    deptId: userStore.userInfo?.deptId,
    attachments: (form.attachments || []).map((item) => ({
      fileId: item.fileId,
      fileName: item.fileName,
      remark: item.remark || ''
    }))
  }

  if (type === 'official_outgoing') {
    return {
      ...base,
      processName: form.documentTitle.trim(),
      outgoingTemplate: form.outgoingTemplate,
      documentTitle: form.documentTitle.trim(),
      documentPrefix: form.documentPrefix.trim(),
      documentYear: Number(form.documentYear) || new Date().getFullYear(),
      documentSequence: form.documentSequence.trim(),
      documentSecurity: form.documentSecurity,
      documentUrgency: form.documentUrgency,
      documentOpenType: form.documentOpenType,
      issueDate: form.issueDate,
      issuingDept: form.issuingDept.trim(),
      mainRecipient: splitList(form.mainRecipientText),
      copyRecipient: splitList(form.copyRecipientText),
      documentNote: form.documentNote.trim(),
      documentBody: form.documentBody.trim()
    }
  }

  if (type === 'official_incoming') {
    return {
      ...base,
      processName: form.documentTitle.trim(),
      incomingType: form.incomingType,
      documentNumber: form.documentNumber.trim(),
      documentTitle: form.documentTitle.trim(),
      documentSecurity: form.documentSecurity,
      documentUrgency: form.documentUrgency,
      receivedDate: form.receivedDate,
      incomingHandler: form.incomingHandler.trim(),
      leadershipInstruction: form.leadershipInstruction.trim(),
      handlingResult: form.handlingResult.trim(),
      handlingDeadline: form.handlingDeadline,
      contentSummary: form.contentSummary.trim(),
      incomingRemark: form.incomingRemark.trim()
    }
  }

  if (type === 'work_report') {
    const title = form.reportTitle.trim() || `${form.reportPeriod}${form.reportEndDate}工作汇报`
    return {
      ...base,
      processName: title,
      reportPeriod: form.reportPeriod,
      reportStartDate: form.reportStartDate,
      reportEndDate: form.reportEndDate,
      reportTitle: form.reportTitle.trim(),
      workSummary: form.workSummary.trim(),
      workPlanSummary: form.workPlanSummary.trim(),
      reportIssues: form.reportIssues.trim(),
      reportRemark: form.reportRemark.trim(),
      completedWorkItems: [],
      workPlanItems: []
    }
  }

  if (type === 'office_supplies') {
    return {
      ...base,
      processName: '办公用品领用申请-' + form.supplyReceiveDate,
      supplyReceiveDate: form.supplyReceiveDate,
      supplyUseType: form.supplyUseType,
      supplyReceiveMethod: form.supplyReceiveMethod,
      supplyReason: form.supplyReason.trim(),
      supplyRemark: form.supplyRemark.trim(),
      supplyItems: supplyItems.value.map((row) => ({
        name: String(row.name || '').trim(),
        specification: String(row.specification || '').trim(),
        unit: '个',
        managementType: '办公耗材',
        quantity: Number(row.quantity) || 1
      }))
    }
  }

  return {
    ...base,
    processName: '会议室预定申请-' + form.meetingTheme.trim(),
    meetingTheme: form.meetingTheme.trim(),
    meetingRoom: String(form.meetingRoom || '').trim(),
    startTime: form.startTime,
    endTime: form.endTime,
    meetingParticipants: splitList(form.meetingParticipants).map((id) => (/^\d+$/.test(id) ? Number(id) : id)),
    meetingDescription: form.meetingDescription.trim(),
    meetingRemark: form.meetingRemark.trim()
  }
}

async function submit() {
  if (submitting.value) return
  const message = validate()
  if (message) {
    uni.showToast({ title: message, icon: 'none' })
    return
  }
  submitting.value = true
  try {
    await processCreateApi(buildPayload())
    uni.showToast({ title: '提交成功', icon: 'success', duration: 1200 })
    setTimeout(() => {
      uni.redirectTo({ url: '/pages/process/started' })
    }, 800)
  } catch (error) {
    console.warn('[提交失败]', error?.message || error)
  } finally {
    submitting.value = false
  }
}

onLoad((options) => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
    return
  }
  const normalized = String(options?.type || '').trim()
  if (!TYPE_META[normalized]) {
    uni.showToast({ title: '暂不支持的流程类型', icon: 'none' })
    setTimeout(() => uni.navigateBack(), 800)
    return
  }
  typeKey.value = normalized
  if (normalized === 'official_outgoing') form.issueDate = localDate()
  if (normalized === 'official_incoming') form.receivedDate = localDate()
  if (normalized === 'work_report') {
    form.reportStartDate = localDate()
    form.reportEndDate = localDate()
  }
  if (normalized === 'office_supplies') form.supplyReceiveDate = localDate()
})
</script>

<style scoped>
.form-page {
  min-height: 100vh;
  padding-top: 24rpx;
}

.type-head {
  display: flex;
  align-items: center;
}

.type-badge {
  width: 88rpx;
  height: 88rpx;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 24rpx;
  color: #ffffff;
  font-size: 38rpx;
  font-weight: 700;
}

.type-info {
  margin-left: 20rpx;
}

.type-title {
  font-size: 34rpx;
  font-weight: 700;
  color: #1f2937;
}

.type-sub {
  margin-top: 8rpx;
  font-size: 24rpx;
  color: #8a94a6;
}

.section-title {
  margin-bottom: 8rpx;
  font-size: 30rpx;
  font-weight: 600;
  color: #1f2937;
}

.field {
  display: flex;
  align-items: center;
  min-height: 88rpx;
  border-bottom: 1rpx solid #eef1f7;
}

.field:last-child {
  border-bottom: none;
}

.field-block {
  display: block;
  padding: 20rpx 0;
}

.field-label {
  width: 200rpx;
  flex-shrink: 0;
  font-size: 26rpx;
  color: #4b5563;
}

.required {
  margin-right: 4rpx;
  color: #e0657a;
}

.picker {
  flex: 1;
  min-width: 0;
}

.field-value {
  min-height: 44rpx;
  font-size: 26rpx;
  color: #1f2937;
  text-align: right;
  line-height: 44rpx;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.field-value.placeholder {
  color: #c0c6d4;
}

.field-input {
  flex: 1;
  min-width: 0;
  height: 56rpx;
  font-size: 26rpx;
  color: #1f2937;
  text-align: right;
}

.field-textarea {
  width: 100%;
  height: 170rpx;
  margin-top: 14rpx;
  padding: 16rpx 18rpx;
  background: #f7f9fd;
  border-radius: 14rpx;
  font-size: 26rpx;
  color: #1f2937;
  line-height: 1.6;
}

.body-textarea {
  height: 300rpx;
  margin-top: 0;
}

.datetime {
  flex: 1;
  display: flex;
  align-items: center;
}

.dt-picker {
  flex: 1;
  min-width: 0;
}

.dt-value {
  height: 56rpx;
  font-size: 26rpx;
  color: #1f2937;
  text-align: right;
  line-height: 56rpx;
}

.dt-value.placeholder {
  color: #c0c6d4;
}

.dt-picker + .dt-picker {
  margin-left: 16rpx;
}

.supply-row {
  padding: 18rpx 0;
  border-bottom: 1rpx dashed #eef1f7;
}

.supply-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8rpx;
}

.supply-index {
  font-size: 26rpx;
  font-weight: 600;
  color: #2f6bff;
}

.supply-del {
  font-size: 24rpx;
  color: #e0657a;
}

.supply-line {
  display: flex;
  align-items: center;
  margin-top: 10rpx;
}

.supply-label {
  width: 90rpx;
  flex-shrink: 0;
  font-size: 24rpx;
  color: #8a94a6;
}

.supply-input {
  flex: 1;
  min-width: 0;
  height: 68rpx;
  padding: 0 16rpx;
  background: #f7f9fd;
  border-radius: 12rpx;
  font-size: 26rpx;
  color: #1f2937;
}

.add-row-btn {
  margin-top: 20rpx;
  height: 76rpx;
  line-height: 76rpx;
  text-align: center;
  border-radius: 38rpx;
  border: 1rpx dashed #2f6bff;
  background: #f5f8ff;
  color: #2f6bff;
  font-size: 26rpx;
}

.bottom-space {
  height: 170rpx;
}

.submit-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 18rpx 24rpx;
  padding-bottom: calc(18rpx + env(safe-area-inset-bottom));
  background: #ffffff;
  border-top: 1rpx solid #eef1f7;
}

.submit-btn {
  height: 92rpx;
  line-height: 92rpx;
  text-align: center;
  border-radius: 46rpx;
  background: linear-gradient(135deg, #3b7bff, #2f6bff);
  color: #ffffff;
  font-size: 32rpx;
  font-weight: 600;
}

.submit-btn.disabled {
  opacity: 0.55;
}
</style>
