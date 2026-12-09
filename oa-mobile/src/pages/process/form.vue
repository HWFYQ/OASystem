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

    <!-- AI 智能填单 -->
    <view class="card">
      <view class="section-title">AI 智能填单</view>
      <textarea
        v-model="aiText"
        class="ai-input"
        :maxlength="500"
        placeholder="用一句话描述要办理的事项，例如：下周三开始请两天年假，回老家"
      />
      <view class="ai-actions">
        <view class="ai-btn" :class="{ disabled: aiLoading }" @click="runAiFill">
          {{ aiLoading ? '识别中...' : '智能填单' }}
        </view>
      </view>
      <view v-if="aiHint" class="ai-hint">{{ aiHint }}</view>
    </view>

    <!-- 请假 -->
    <view v-if="typeKey === 'holiday'" class="card">
      <view class="section-title">请假信息</view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>请假类型</text>
        <picker
          class="picker"
          mode="selector"
          :range="holidayTypes"
          range-key="label"
          :value="selectIndex(holidayTypes, form.holidayType)"
          @change="onSelect(holidayTypes, 'holidayType', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.holidayType }">
            {{ selectLabel(holidayTypes, form.holidayType) || '请选择请假类型' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>请假天数</text>
        <input v-model="form.days" class="field-input" type="digit" placeholder="请输入天数" />
        <text class="field-unit">天</text>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>开始时间</text>
        <view class="datetime">
          <picker class="dt-picker" mode="date" :value="datePart(form.startTime)" @change="onDateTime('startTime', 'date', $event)">
            <view class="dt-value" :class="{ placeholder: !form.startTime }">
              {{ form.startTime ? datePart(form.startTime) : '选择日期' }}
            </view>
          </picker>
          <picker class="dt-picker" mode="time" :value="timePart(form.startTime)" @change="onDateTime('startTime', 'time', $event)">
            <view class="dt-value" :class="{ placeholder: !form.startTime }">
              {{ form.startTime ? timePart(form.startTime) : '选择时间' }}
            </view>
          </picker>
        </view>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>结束时间</text>
        <view class="datetime">
          <picker class="dt-picker" mode="date" :value="datePart(form.endTime)" @change="onDateTime('endTime', 'date', $event)">
            <view class="dt-value" :class="{ placeholder: !form.endTime }">
              {{ form.endTime ? datePart(form.endTime) : '选择日期' }}
            </view>
          </picker>
          <picker class="dt-picker" mode="time" :value="timePart(form.endTime)" @change="onDateTime('endTime', 'time', $event)">
            <view class="dt-value" :class="{ placeholder: !form.endTime }">
              {{ form.endTime ? timePart(form.endTime) : '选择时间' }}
            </view>
          </picker>
        </view>
      </view>
      <view class="field">
        <text class="field-label">工作交接人</text>
        <input v-model="form.handover" class="field-input" :maxlength="50" placeholder="请输入工作交接人" />
      </view>
      <view class="field">
        <text class="field-label">联系电话</text>
        <input v-model="form.contactPhone" class="field-input" type="number" :maxlength="20" placeholder="请输入联系电话" />
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>请假事由</text>
        <textarea v-model="form.reason" class="field-textarea" :maxlength="500" placeholder="请详细说明请假事由" />
      </view>
    </view>

    <!-- 报销 -->
    <view v-if="typeKey === 'bursement'" class="card">
      <view class="section-title">报销概况</view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>报销日期</text>
        <picker class="picker" mode="date" :value="form.reimbursementDate" @change="onDate('reimbursementDate', $event)">
          <view class="field-value" :class="{ placeholder: !form.reimbursementDate }">
            {{ form.reimbursementDate || '请选择报销日期' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>报销科目</text>
        <picker
          class="picker"
          mode="selector"
          :range="subjects"
          range-key="label"
          :value="selectIndex(subjects, form.subject)"
          @change="onSelect(subjects, 'subject', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.subject }">
            {{ selectLabel(subjects, form.subject) || '请选择报销科目' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>支付方式</text>
        <picker
          class="picker"
          mode="selector"
          :range="paymentMethods"
          range-key="label"
          :value="selectIndex(paymentMethods, form.paymentMethod)"
          @change="onSelect(paymentMethods, 'paymentMethod', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.paymentMethod }">
            {{ selectLabel(paymentMethods, form.paymentMethod) || '请选择支付方式' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label">项目/成本中心</text>
        <input v-model="form.costCenter" class="field-input" :maxlength="100" placeholder="请输入项目或成本中心" />
      </view>
      <view class="field">
        <text class="field-label">收款账户</text>
        <input v-model="form.payeeAccount" class="field-input" :maxlength="100" placeholder="请输入收款账户或卡号尾号" />
      </view>
      <view class="field">
        <text class="field-label">报销总金额</text>
        <view class="field-value readonly">{{ detailTotal.toFixed(2) }} 元</view>
      </view>
      <view class="field">
        <text class="field-label">发票总张数</text>
        <view class="field-value readonly">{{ invoiceTotal }} 张</view>
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>报销说明</text>
        <textarea v-model="form.reason" class="field-textarea" :maxlength="500" placeholder="请说明报销背景、用途及特殊情况" />
      </view>
    </view>

    <view v-if="typeKey === 'bursement'" class="card">
      <view class="section-title">报销明细</view>
      <view v-for="(row, index) in form.details" :key="index" class="detail-row">
        <view class="detail-head">
          <text class="detail-index">明细 {{ index + 1 }}</text>
          <text v-if="form.details.length > 1" class="detail-del" @click="removeDetail(index)">删除</text>
        </view>
        <view class="field">
          <text class="field-label">发生日期</text>
          <picker class="picker" mode="date" :value="row.expenseDate" @change="onDetailDate(index, $event)">
            <view class="field-value" :class="{ placeholder: !row.expenseDate }">
              {{ row.expenseDate || '请选择日期' }}
            </view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label">费用类别</text>
          <picker
            class="picker"
            mode="selector"
            :range="expenseTypes"
            range-key="label"
            :value="selectIndex(expenseTypes, row.expenseType)"
            @change="onDetailSelect(index, 'expenseType', expenseTypes, $event)"
          >
            <view class="field-value" :class="{ placeholder: !row.expenseType }">
              {{ selectLabel(expenseTypes, row.expenseType) || '请选择费用类别' }}
            </view>
          </picker>
        </view>
        <view class="field">
          <text class="field-label">费用描述</text>
          <input v-model="row.descript" class="field-input" placeholder="请输入费用描述" />
        </view>
        <view class="field">
          <text class="field-label">金额</text>
          <input v-model="row.detailmoney" class="field-input" type="digit" placeholder="请输入金额" />
          <text class="field-unit">元</text>
        </view>
        <view class="field">
          <text class="field-label">发票号码</text>
          <input v-model="row.invoiceNo" class="field-input" :maxlength="40" placeholder="可选" />
        </view>
        <view class="field">
          <text class="field-label">发票张数</text>
          <input v-model="row.invoices" class="field-input" type="number" placeholder="可选" />
        </view>
      </view>
      <view class="add-row" @click="addDetail">+ 新增明细行</view>
    </view>

    <!-- 出差 -->
    <view v-if="typeKey === 'evection'" class="card">
      <view class="section-title">行程信息</view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>出差类型</text>
        <picker
          class="picker"
          mode="selector"
          :range="tripTypes"
          range-key="label"
          :value="selectIndex(tripTypes, form.tripType)"
          @change="onSelect(tripTypes, 'tripType', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.tripType }">
            {{ selectLabel(tripTypes, form.tripType) || '请选择出差类型' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>目的地</text>
        <input v-model="form.destination" class="field-input" placeholder="例：上海市浦东新区" />
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>出发时间</text>
        <view class="datetime">
          <picker class="dt-picker" mode="date" :value="datePart(form.startTime)" @change="onDateTime('startTime', 'date', $event)">
            <view class="dt-value" :class="{ placeholder: !form.startTime }">
              {{ form.startTime ? datePart(form.startTime) : '选择日期' }}
            </view>
          </picker>
          <picker class="dt-picker" mode="time" :value="timePart(form.startTime)" @change="onDateTime('startTime', 'time', $event)">
            <view class="dt-value" :class="{ placeholder: !form.startTime }">
              {{ form.startTime ? timePart(form.startTime) : '选择时间' }}
            </view>
          </picker>
        </view>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>返程时间</text>
        <view class="datetime">
          <picker class="dt-picker" mode="date" :value="datePart(form.endTime)" @change="onDateTime('endTime', 'date', $event)">
            <view class="dt-value" :class="{ placeholder: !form.endTime }">
              {{ form.endTime ? datePart(form.endTime) : '选择日期' }}
            </view>
          </picker>
          <picker class="dt-picker" mode="time" :value="timePart(form.endTime)" @change="onDateTime('endTime', 'time', $event)">
            <view class="dt-value" :class="{ placeholder: !form.endTime }">
              {{ form.endTime ? timePart(form.endTime) : '选择时间' }}
            </view>
          </picker>
        </view>
      </view>
      <view class="field">
        <text class="field-label">出差天数</text>
        <view class="field-value readonly">{{ tripDays.toFixed(1) }} 天</view>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>交通工具</text>
        <picker
          class="picker"
          mode="selector"
          :range="trafficTypes"
          range-key="label"
          :value="selectIndex(trafficTypes, form.traffic)"
          @change="onSelect(trafficTypes, 'traffic', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.traffic }">
            {{ selectLabel(trafficTypes, form.traffic) || '请选择交通工具' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label">住宿晚数</text>
        <input v-model="form.stayDays" class="field-input" type="number" placeholder="请输入住宿晚数" />
        <text class="field-unit">晚</text>
      </view>
      <view class="field">
        <text class="field-label">项目/成本中心</text>
        <input v-model="form.tripCostCenter" class="field-input" :maxlength="100" placeholder="请输入项目或成本中心" />
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>行程安排</text>
        <textarea v-model="form.itinerary" class="field-textarea" :maxlength="1000" placeholder="请填写每日行程、拜访单位及主要工作安排" />
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>出差事由</text>
        <textarea v-model="form.reason" class="field-textarea" :maxlength="500" placeholder="请详细说明出差事由、预期成果等" />
      </view>
    </view>

    <view v-if="typeKey === 'evection'" class="card">
      <view class="section-title">费用预算</view>
      <view class="field">
        <text class="field-label">交通预算</text>
        <input v-model="form.transportBudget" class="field-input" type="digit" placeholder="0.00" />
        <text class="field-unit">元</text>
      </view>
      <view class="field">
        <text class="field-label">住宿预算</text>
        <input v-model="form.hotelBudget" class="field-input" type="digit" placeholder="0.00" />
        <text class="field-unit">元</text>
      </view>
      <view class="field">
        <text class="field-label">其他预算</text>
        <input v-model="form.otherTripBudget" class="field-input" type="digit" placeholder="0.00" />
        <text class="field-unit">元</text>
      </view>
      <view class="field">
        <text class="field-label">预算合计</text>
        <view class="field-value readonly">{{ budgetTotal.toFixed(2) }} 元</view>
      </view>
      <view class="field">
        <text class="field-label">是否借款</text>
        <picker
          class="picker"
          mode="selector"
          :range="yesNoOptions"
          range-key="label"
          :value="selectIndex(yesNoOptions, form.advanceRequired)"
          @change="onSelect(yesNoOptions, 'advanceRequired', $event)"
        >
          <view class="field-value">{{ selectLabel(yesNoOptions, form.advanceRequired) || '否' }}</view>
        </picker>
      </view>
      <view v-if="form.advanceRequired === '是'" class="field">
        <text class="field-label"><text class="required">*</text>借款金额</text>
        <input v-model="form.advanceAmount" class="field-input" type="digit" placeholder="请输入借款金额" />
        <text class="field-unit">元</text>
      </view>
      <view class="field field-block">
        <text class="field-label">预订需求</text>
        <checkbox-group class="chips" @change="onCheckbox('bookingRequirement', $event)">
          <label v-for="item in bookingOptions" :key="item.value" class="chip">
            <checkbox :value="item.value" :checked="form.bookingRequirement.includes(item.value)" color="#2f6bff" />
            <text class="chip-text">{{ item.label }}</text>
          </label>
        </checkbox-group>
      </view>
    </view>

    <!-- 加班 -->
    <view v-if="typeKey === 'overtime'" class="card">
      <view class="section-title">加班安排</view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>加班类型</text>
        <picker
          class="picker"
          mode="selector"
          :range="overtimeTypes"
          range-key="label"
          :value="selectIndex(overtimeTypes, form.overtimeType)"
          @change="onSelect(overtimeTypes, 'overtimeType', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.overtimeType }">
            {{ selectLabel(overtimeTypes, form.overtimeType) || '请选择加班类型' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>补偿方式</text>
        <picker
          class="picker"
          mode="selector"
          :range="compensationTypes"
          range-key="label"
          :value="selectIndex(compensationTypes, form.compensationType)"
          @change="onSelect(compensationTypes, 'compensationType', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.compensationType }">
            {{ selectLabel(compensationTypes, form.compensationType) || '请选择补偿方式' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>开始时间</text>
        <view class="datetime">
          <picker class="dt-picker" mode="date" :value="datePart(form.startTime)" @change="onDateTime('startTime', 'date', $event)">
            <view class="dt-value" :class="{ placeholder: !form.startTime }">
              {{ form.startTime ? datePart(form.startTime) : '选择日期' }}
            </view>
          </picker>
          <picker class="dt-picker" mode="time" :value="timePart(form.startTime)" @change="onDateTime('startTime', 'time', $event)">
            <view class="dt-value" :class="{ placeholder: !form.startTime }">
              {{ form.startTime ? timePart(form.startTime) : '选择时间' }}
            </view>
          </picker>
        </view>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>结束时间</text>
        <view class="datetime">
          <picker class="dt-picker" mode="date" :value="datePart(form.endTime)" @change="onDateTime('endTime', 'date', $event)">
            <view class="dt-value" :class="{ placeholder: !form.endTime }">
              {{ form.endTime ? datePart(form.endTime) : '选择日期' }}
            </view>
          </picker>
          <picker class="dt-picker" mode="time" :value="timePart(form.endTime)" @change="onDateTime('endTime', 'time', $event)">
            <view class="dt-value" :class="{ placeholder: !form.endTime }">
              {{ form.endTime ? timePart(form.endTime) : '选择时间' }}
            </view>
          </picker>
        </view>
      </view>
      <view class="field">
        <text class="field-label">休息时长</text>
        <input v-model="form.overtimeBreakHours" class="field-input" type="digit" placeholder="0" />
        <text class="field-unit">小时</text>
      </view>
      <view class="field">
        <text class="field-label">有效时长</text>
        <view class="field-value readonly">{{ overtimeHours.toFixed(1) }} 小时</view>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>加班地点</text>
        <picker
          class="picker"
          mode="selector"
          :range="overtimeLocations"
          range-key="label"
          :value="selectIndex(overtimeLocations, form.overtimeLocation)"
          @change="onSelect(overtimeLocations, 'overtimeLocation', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.overtimeLocation }">
            {{ selectLabel(overtimeLocations, form.overtimeLocation) || '请选择加班地点' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label">关联项目/任务</text>
        <input v-model="form.overtimeProject" class="field-input" :maxlength="100" placeholder="请输入项目、任务或工单编号" />
      </view>
      <view class="field">
        <text class="field-label">交通安排</text>
        <picker
          class="picker"
          mode="selector"
          :range="transportArrangements"
          range-key="label"
          :value="selectIndex(transportArrangements, form.transportArrangement)"
          @change="onSelect(transportArrangements, 'transportArrangement', $event)"
        >
          <view class="field-value">{{ selectLabel(transportArrangements, form.transportArrangement) }}</view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label">餐食安排</text>
        <picker
          class="picker"
          mode="selector"
          :range="mealArrangements"
          range-key="label"
          :value="selectIndex(mealArrangements, form.mealArrangement)"
          @change="onSelect(mealArrangements, 'mealArrangement', $event)"
        >
          <view class="field-value">{{ selectLabel(mealArrangements, form.mealArrangement) }}</view>
        </picker>
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>工作内容</text>
        <textarea v-model="form.overtimeWork" class="field-textarea" :maxlength="1000" placeholder="请列明加班期间计划完成的工作内容及交付成果" />
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>加班原因</text>
        <textarea v-model="form.reason" class="field-textarea" :maxlength="500" placeholder="请说明必须在正常工作时间外完成的原因" />
      </view>
    </view>

    <!-- 转正 -->
    <view v-if="typeKey === 'regular'" class="card">
      <view class="section-title">任职信息</view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>入职日期</text>
        <picker class="picker" mode="date" :value="form.entryDate" @change="onDate('entryDate', $event)">
          <view class="field-value" :class="{ placeholder: !form.entryDate }">
            {{ form.entryDate || '请选择入职日期' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>申请转正日期</text>
        <picker class="picker" mode="date" :value="form.regularDate" @change="onDate('regularDate', $event)">
          <view class="field-value" :class="{ placeholder: !form.regularDate }">
            {{ form.regularDate || '请选择转正日期' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>所属部门</text>
        <picker
          class="picker"
          mode="selector"
          :range="deptOptions"
          range-key="label"
          :value="selectIndex(deptOptions, form.dept)"
          @change="onSelect(deptOptions, 'dept', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.dept }">
            {{ selectLabel(deptOptions, form.dept) || '请选择所属部门' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>现任职位</text>
        <input v-model="form.position" class="field-input" placeholder="请输入职位名称" />
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>试用期工作总结</text>
        <textarea v-model="form.workSummary" class="field-textarea" :maxlength="1000" placeholder="请描述试用期内的工作内容、成果及成长" />
      </view>
      <view class="field field-block">
        <text class="field-label">后续工作计划</text>
        <textarea v-model="form.plan" class="field-textarea" :maxlength="500" placeholder="请简述转正后的工作规划" />
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>转正申请原因</text>
        <textarea v-model="form.reason" class="field-textarea" :maxlength="500" placeholder="请说明申请转正的理由" />
      </view>
    </view>

    <!-- 离职 -->
    <view v-if="typeKey === 'resign'" class="card">
      <view class="section-title">离职安排</view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>离职类型</text>
        <picker
          class="picker"
          mode="selector"
          :range="resignTypes"
          range-key="label"
          :value="selectIndex(resignTypes, form.resignType)"
          @change="onSelect(resignTypes, 'resignType', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.resignType }">
            {{ selectLabel(resignTypes, form.resignType) || '请选择离职类型' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>计划离职日期</text>
        <picker class="picker" mode="date" :value="form.leaveDate" @change="onDate('leaveDate', $event)">
          <view class="field-value" :class="{ placeholder: !form.leaveDate }">
            {{ form.leaveDate || '请选择离职日期' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>离职原因类别</text>
        <picker
          class="picker"
          mode="selector"
          :range="resignReasons"
          range-key="label"
          :value="selectIndex(resignReasons, form.resignReasonType)"
          @change="onSelect(resignReasons, 'resignReasonType', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.resignReasonType }">
            {{ selectLabel(resignReasons, form.resignReasonType) || '请选择离职原因类别' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label">通知期</text>
        <view class="field-value readonly">{{ noticeDays }} 天</view>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>工作交接人</text>
        <input v-model="form.handoverPerson" class="field-input" placeholder="请输入工作交接人" />
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>证明送达方式</text>
        <picker
          class="picker"
          mode="selector"
          :range="certificateOptions"
          range-key="label"
          :value="selectIndex(certificateOptions, form.certificateDelivery)"
          @change="onSelect(certificateOptions, 'certificateDelivery', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.certificateDelivery }">
            {{ selectLabel(certificateOptions, form.certificateDelivery) || '请选择送达方式' }}
          </view>
        </picker>
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>离职原因</text>
        <textarea v-model="form.reason" class="field-textarea" :maxlength="500" placeholder="请详细说明离职原因" />
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>工作交接计划</text>
        <textarea v-model="form.handover" class="field-textarea" :maxlength="1200" placeholder="请列明待交接项目、客户、文件、系统权限、完成时间及责任人" />
      </view>
      <view class="field field-block">
        <text class="field-label">未结事项</text>
        <textarea v-model="form.outstandingItems" class="field-textarea" :maxlength="500" placeholder="未完成任务、借款、报销或其他待结事项" />
      </view>
      <view class="field field-block">
        <text class="field-label">资产归还</text>
        <checkbox-group class="chips" @change="onCheckbox('assetReturnItems', $event)">
          <label v-for="item in assetOptions" :key="item.value" class="chip">
            <checkbox :value="item.value" :checked="form.assetReturnItems.includes(item.value)" color="#2f6bff" />
            <text class="chip-text">{{ item.label }}</text>
          </label>
        </checkbox-group>
      </view>
      <view class="field">
        <text class="field-label">个人联系电话</text>
        <input v-model="form.personalPhone" class="field-input" type="number" :maxlength="20" placeholder="用于离职后必要联系" />
      </view>
      <view class="field">
        <text class="field-label">个人邮箱</text>
        <input v-model="form.personalEmail" class="field-input" :maxlength="100" placeholder="用于接收离职证明等材料" />
      </view>
      <view class="field field-block">
        <checkbox-group @change="onAckChange">
          <label class="checkbox-line">
            <checkbox value="1" :checked="form.resignAcknowledged" color="#2f6bff" />
            <text class="checkbox-text">本人确认按公司要求完成工作交接、资产归还及财务结清，并继续履行保密义务</text>
          </label>
        </checkbox-group>
      </view>
    </view>

    <!-- 考勤补卡 -->
    <view v-if="typeKey === 'attendance_patch'" class="card">
      <view class="section-title">考勤记录</view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>补卡日期</text>
        <picker class="picker" mode="date" :value="form.patchDate" @change="onPatchDate">
          <view class="field-value" :class="{ placeholder: !form.patchDate }">
            {{ form.patchDate || '请选择补卡日期' }}
          </view>
        </picker>
      </view>
      <view v-if="patchContextLoading" class="ctx-loading">正在读取考勤记录...</view>
      <view v-else-if="patchContext" class="patch-context">
        <view class="ctx-row">
          <text class="ctx-label">考勤规则</text>
          <text class="ctx-value">{{ patchContext.ruleName || '标准工作制' }}</text>
        </view>
        <view class="ctx-row">
          <text class="ctx-label">标准班次</text>
          <text class="ctx-value">{{ patchContext.workStartTime }} - {{ patchContext.workEndTime }}</text>
        </view>
        <view class="ctx-row">
          <text class="ctx-label">上班记录</text>
          <text class="ctx-value">{{ patchContext.amTime || '未打卡' }} {{ patchContext.amStatusName || '' }}</text>
        </view>
        <view class="ctx-row">
          <text class="ctx-label">下班记录</text>
          <text class="ctx-value">{{ patchContext.pmTime || '未打卡' }} {{ patchContext.pmStatusName || '' }}</text>
        </view>
        <view v-if="patchContext.message" class="ctx-msg">{{ patchContext.message }}</view>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>补卡范围</text>
        <picker
          class="picker"
          mode="selector"
          :range="patchTypeOptions"
          range-key="label"
          :value="selectIndex(patchTypeOptions, form.patchType)"
          @change="onSelect(patchTypeOptions, 'patchType', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.patchType }">
            {{ selectLabel(patchTypeOptions, form.patchType) || '请选择补卡范围' }}
          </view>
        </picker>
      </view>
      <view v-if="form.patchType === 'AM' || form.patchType === 'BOTH'" class="field">
        <text class="field-label"><text class="required">*</text>实际上班</text>
        <picker class="picker" mode="time" :value="timeOnly(form.requestedAmTime)" @change="onTimeOnly('requestedAmTime', $event)">
          <view class="field-value" :class="{ placeholder: !form.requestedAmTime }">
            {{ form.requestedAmTime ? form.requestedAmTime.slice(0, 5) : '请选择时间' }}
          </view>
        </picker>
      </view>
      <view v-if="form.patchType === 'PM' || form.patchType === 'BOTH'" class="field">
        <text class="field-label"><text class="required">*</text>实际下班</text>
        <picker class="picker" mode="time" :value="timeOnly(form.requestedPmTime)" @change="onTimeOnly('requestedPmTime', $event)">
          <view class="field-value" :class="{ placeholder: !form.requestedPmTime }">
            {{ form.requestedPmTime ? form.requestedPmTime.slice(0, 5) : '请选择时间' }}
          </view>
        </picker>
      </view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>补卡原因</text>
        <picker
          class="picker"
          mode="selector"
          :range="patchReasonOptions"
          range-key="label"
          :value="selectIndex(patchReasonOptions, form.patchReasonType)"
          @change="onSelect(patchReasonOptions, 'patchReasonType', $event)"
        >
          <view class="field-value" :class="{ placeholder: !form.patchReasonType }">
            {{ selectLabel(patchReasonOptions, form.patchReasonType) || '请选择补卡原因' }}
          </view>
        </picker>
      </view>
      <view class="field field-block">
        <text class="field-label"><text class="required">*</text>补卡说明</text>
        <textarea v-model="form.reason" class="field-textarea" :maxlength="500" placeholder="请说明未打卡原因、当天实际到岗或离岗情况及可核实信息（至少10个字）" />
      </view>
    </view>

    <!-- 审批设置 -->
    <view v-if="showApprover" class="card">
      <view class="section-title">审批设置</view>
      <view class="field">
        <text class="field-label"><text class="required">*</text>审批人</text>
        <input v-model="form.approver" class="field-input" placeholder="请输入审批人姓名" />
      </view>
    </view>

    <view class="bottom-space" />

    <view class="submit-bar">
      <view class="submit-btn" :class="{ disabled: submitting }" @click="submit">
        {{ submitting ? '提交中...' : '提交申请' }}
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import {
  holidayAddApi,
  bursementAddApi,
  evectionAddApi,
  overtimeAddApi,
  regularAddApi,
  resignAddApi,
  attendancePatchCreateApi,
  attendancePatchContextApi,
  aiFormFillApi
} from '@/api/process'
import { useUserStore } from '@/store/user'

const userStore = useUserStore()
const typeKey = ref('')
const aiText = ref('')
const aiHint = ref('')
const aiLoading = ref(false)
const submitting = ref(false)
const patchContext = ref(null)
const patchContextLoading = ref(false)

const TYPE_META = {
  holiday: { label: '请假申请', color: '#5b8cff' },
  bursement: { label: '报销申请', color: '#2fbf71' },
  evection: { label: '出差申请', color: '#14b8a6' },
  overtime: { label: '加班申请', color: '#8a63d2' },
  attendance_patch: { label: '考勤补卡', color: '#ff8a3d' },
  regular: { label: '转正申请', color: '#0ea5e9' },
  resign: { label: '离职申请', color: '#e0657a' }
}

const meta = computed(() => TYPE_META[typeKey.value] || { label: '填写申请', color: '#2f6bff' })
const showApprover = computed(
  () => ['bursement', 'evection', 'overtime', 'regular', 'resign'].includes(typeKey.value)
)

const ADD_API = {
  holiday: holidayAddApi,
  bursement: bursementAddApi,
  evection: evectionAddApi,
  overtime: overtimeAddApi,
  regular: regularAddApi,
  resign: resignAddApi,
  attendance_patch: attendancePatchCreateApi
}

function pad2(value) {
  return String(value).padStart(2, '0')
}

/** 本地日期 YYYY-MM-DD */
function localDate() {
  const d = new Date()
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`
}

function newDetail() {
  return {
    expenseDate: localDate(),
    expenseType: '',
    descript: '',
    detailmoney: 0,
    invoiceNo: '',
    invoices: 0
  }
}

const form = reactive({
  // 通用
  approver: '',
  reason: '',
  // 请假
  holidayType: '',
  days: 0.5,
  startTime: '',
  endTime: '',
  handover: '',
  contactPhone: '',
  // 报销
  reimbursementDate: localDate(),
  subject: '',
  paymentMethod: '银行转账',
  costCenter: '',
  payeeAccount: '',
  details: [newDetail()],
  // 出差
  tripType: '国内出差',
  destination: '',
  traffic: '',
  stayDays: 0,
  partners: [],
  itinerary: '',
  tripCostCenter: '',
  bookingRequirement: [],
  transportBudget: 0,
  hotelBudget: 0,
  otherTripBudget: 0,
  advanceRequired: '否',
  advanceAmount: 0,
  // 加班
  overtimeType: '',
  compensationType: '按公司制度执行',
  overtimeBreakHours: 0,
  overtimeLocation: '公司办公区',
  overtimeProject: '',
  transportArrangement: '无需安排',
  mealArrangement: '无需安排',
  overtimeWork: '',
  // 转正
  entryDate: '',
  regularDate: '',
  dept: '',
  position: '',
  workSummary: '',
  plan: '',
  // 离职
  resignType: '',
  leaveDate: '',
  resignReasonType: '',
  handoverPerson: '',
  certificateDelivery: '本人领取',
  outstandingItems: '',
  assetReturnItems: [],
  personalPhone: '',
  personalEmail: '',
  resignAcknowledged: false,
  // 补卡
  patchDate: '',
  patchType: '',
  requestedAmTime: '',
  requestedPmTime: '',
  patchReasonType: ''
})

function opt(list) {
  return list.map((value) => ({ label: value, value }))
}

const holidayTypes = opt(['事假', '病假', '年假', '婚假', '产假', '陪产假', '调休'])
const subjects = opt(['差旅费', '办公费', '招待费', '培训费', '通讯费', '其他'])
const paymentMethods = opt(['银行转账', '随工资发放', '现金'])
const expenseTypes = opt(['交通', '住宿', '餐饮', '办公', '招待', '其他'])
const tripTypes = opt(['国内出差', '境外出差', '驻场支持', '培训/会议'])
const trafficTypes = opt(['飞机', '高铁', '火车', '汽车', '自驾', '其他'])
const bookingOptions = opt(['机票/车票', '酒店', '用车', '无需协助'])
const overtimeTypes = opt(['工作日加班', '周末加班', '节假日加班'])
const compensationTypes = opt(['调休', '加班工资', '按公司制度执行'])
const overtimeLocations = opt(['公司办公区', '客户现场', '居家办公', '其他'])
const transportArrangements = opt(['无需安排', '申请加班用车', '自行安排后报销'])
const mealArrangements = opt(['无需安排', '申请工作餐', '自行安排后报销'])
const deptOptions = opt(['研发部', '产品部', '市场部', '销售部', '人事部', '财务部'])
const resignTypes = opt(['主动离职', '协商离职', '试用期内离职'])
const resignReasons = opt(['职业发展', '薪酬福利', '工作地点', '家庭/健康', '继续深造', '其他'])
const certificateOptions = opt(['本人领取', '邮寄', '电子版'])
const patchReasonOptions = opt(['忘记打卡', '设备或系统故障', '外勤未打卡', '网络异常', '其他'])
const patchTypeOptions = [
  { label: '上班打卡', value: 'AM' },
  { label: '下班打卡', value: 'PM' },
  { label: '上下班打卡', value: 'BOTH' }
]
const yesNoOptions = opt(['否', '是'])
const assetOptions = opt(['办公设备', '门禁/工牌', '钥匙', '资料文件', '无公司资产'])

/* ===== 通用格式化 ===== */
function normalizeType(raw) {
  const value = String(raw || '').toLowerCase()
  if (value === 'attendance-patch' || value === 'attendancepatch') return 'attendance_patch'
  return value
}

function selectIndex(list, value) {
  const index = list.findIndex((item) => item.value === value)
  return index < 0 ? 0 : index
}

function selectLabel(list, value) {
  const item = list.find((row) => row.value === value)
  return item ? item.label : ''
}

function onSelect(list, key, event) {
  const index = Number(event.detail.value)
  form[key] = list[index] ? list[index].value : ''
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

function datePart(value) {
  return value ? String(value).slice(0, 10) : localDate()
}

function timePart(value) {
  const text = value ? String(value) : ''
  return text.length >= 16 ? text.slice(11, 16) : '09:00'
}

function timeOnly(value) {
  const text = value ? String(value) : ''
  return text.length >= 5 ? text.slice(0, 5) : '09:00'
}

function onTimeOnly(key, event) {
  form[key] = `${event.detail.value}:00`
}

function onDetailDate(index, event) {
  form.details[index].expenseDate = event.detail.value
}

function onDetailSelect(index, key, list, event) {
  const value = list[Number(event.detail.value)]
  form.details[index][key] = value ? value.value : ''
}

function addDetail() {
  form.details.push(newDetail())
}

function removeDetail(index) {
  if (form.details.length <= 1) return
  form.details.splice(index, 1)
}

function onCheckbox(key, event) {
  form[key] = event.detail.value || []
}

function onAckChange(event) {
  form.resignAcknowledged = (event.detail.value || []).length > 0
}

function parseDateTime(value) {
  if (!value) return 0
  const timestamp = new Date(String(value).replace(/-/g, '/')).getTime()
  return Number.isNaN(timestamp) ? 0 : timestamp
}

function num(value) {
  const n = Number(value)
  return Number.isFinite(n) ? n : 0
}

function round2(value) {
  return Math.round(num(value) * 100) / 100
}

/* ===== 汇总计算 ===== */
const detailTotal = computed(() =>
  round2(form.details.reduce((sum, row) => sum + num(row.detailmoney), 0))
)
const invoiceTotal = computed(() =>
  form.details.reduce((sum, row) => sum + num(row.invoices), 0)
)
const tripDays = computed(() => {
  const start = parseDateTime(form.startTime)
  const end = parseDateTime(form.endTime)
  if (!start || !end || end <= start) return 0
  return Math.ceil(((end - start) / 86400000) * 2) / 2
})
const budgetTotal = computed(() =>
  round2(num(form.transportBudget) + num(form.hotelBudget) + num(form.otherTripBudget))
)
const overtimeHours = computed(() => {
  const start = parseDateTime(form.startTime)
  const end = parseDateTime(form.endTime)
  if (!start || !end || end <= start) return 0
  return Math.max(0, Number((((end - start) / 3600000) - num(form.overtimeBreakHours)).toFixed(1)))
})
const noticeDays = computed(() => {
  if (!form.leaveDate) return 0
  const leave = parseDateTime(form.leaveDate)
  const today = parseDateTime(localDate())
  if (!leave) return 0
  return Math.max(0, Math.ceil((leave - today) / 86400000))
})

/* ===== 补卡上下文 ===== */
async function loadPatchContext(preserveType = false) {
  patchContext.value = null
  if (!form.patchDate) return
  const savedType = form.patchType
  const savedAm = form.requestedAmTime
  const savedPm = form.requestedPmTime
  if (!preserveType) {
    form.patchType = ''
    form.requestedAmTime = ''
    form.requestedPmTime = ''
  }
  patchContextLoading.value = true
  try {
    patchContext.value = await attendancePatchContextApi(form.patchDate)
  } catch (error) {
    patchContext.value = null
  } finally {
    patchContextLoading.value = false
  }
  if (preserveType) {
    form.patchType = savedType
    form.requestedAmTime = savedAm
    form.requestedPmTime = savedPm
  }
}

function onPatchDate(event) {
  form.patchDate = event.detail.value
  loadPatchContext(false)
}

/* ===== AI 智能填单 ===== */
function extractFields(data) {
  if (!data || typeof data !== 'object') return {}
  if (data.fields && typeof data.fields === 'object') return data.fields
  if (data.form && typeof data.form === 'object') return data.form
  if (data.data && typeof data.data === 'object') {
    const inner = data.data
    if (inner.fields && typeof inner.fields === 'object') return inner.fields
    if (inner.form && typeof inner.form === 'object') return inner.form
    return inner
  }
  return data
}

function normalizeAiValue(key, value) {
  if (key === 'startTime' || key === 'endTime') {
    const text = String(value).trim().replace('T', ' ')
    if (/^\d{4}-\d{2}-\d{2}$/.test(text)) return `${text} 09:00:00`
    if (/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$/.test(text)) return `${text}:00`
    return text
  }
  if (['reimbursementDate', 'entryDate', 'regularDate', 'leaveDate', 'patchDate', 'expenseDate'].includes(key)) {
    return String(value).trim().slice(0, 10)
  }
  return value
}

async function runAiFill() {
  const text = aiText.value.trim()
  if (!text) {
    uni.showToast({ title: '请先描述要办理的事项', icon: 'none' })
    return
  }
  if (aiLoading.value) return
  aiLoading.value = true
  aiHint.value = ''
  try {
    const res = await aiFormFillApi({
      processType: typeKey.value,
      description: text,
      text
    })
    const data = res || {}
    const fields = extractFields(data)
    let applied = 0
    Object.keys(fields).forEach((key) => {
      const value = fields[key]
      if (value === '' || value === null || value === undefined) return
      if (key === 'patchSlot') {
        const slot = String(value)
        if (slot.includes('全天') || /BOTH/i.test(slot)) form.patchType = 'BOTH'
        else if (slot.includes('上班') || slot.includes('上午') || /^AM$/i.test(slot)) form.patchType = 'AM'
        else if (slot.includes('下班') || slot.includes('下午') || /^PM$/i.test(slot)) form.patchType = 'PM'
        applied += 1
        return
      }
      // 离职场景后端 AI 用 endTime 表示预计离职日期，这里映射到表单字段
      if (typeKey.value === 'resign' && key === 'endTime') {
        form.leaveDate = normalizeAiValue('leaveDate', value)
        applied += 1
        return
      }
      if (!Object.prototype.hasOwnProperty.call(form, key)) return
      form[key] = normalizeAiValue(key, value)
      applied += 1
    })
    if (typeKey.value === 'attendance_patch' && form.patchDate) {
      await loadPatchContext(true)
    }
    if (Array.isArray(data.missing) && data.missing.length) {
      aiHint.value = `建议补充：${data.missing.join('、')}`
    } else if (data.note) {
      aiHint.value = data.note
    }
    uni.showToast({
      title: applied ? `已填充 ${applied} 项，请核对` : '未识别到可回填字段',
      icon: 'none'
    })
  } catch (error) {
    console.warn('[AI填单失败]', error?.message || error)
  } finally {
    aiLoading.value = false
  }
}

/* ===== 校验 ===== */
function requireFields(pairs) {
  for (let i = 0; i < pairs.length; i++) {
    const key = pairs[i][0]
    const label = pairs[i][1]
    const value = form[key]
    if (value === null || value === undefined || String(value).trim() === '') {
      return `请填写${label}`
    }
  }
  return ''
}

function validateForm() {
  const t = typeKey.value
  if (t === 'holiday') {
    let msg = requireFields([
      ['holidayType', '请假类型'],
      ['startTime', '开始时间'],
      ['endTime', '结束时间'],
      ['reason', '请假事由']
    ])
    if (msg) return msg
    if (!(num(form.days) > 0)) return '请填写请假天数'
    if (parseDateTime(form.endTime) <= parseDateTime(form.startTime)) return '结束时间必须晚于开始时间'
    if (form.contactPhone && !/^1[3-9]\d{9}$/.test(form.contactPhone)) return '请输入正确的联系电话'
    return ''
  }

  if (t === 'bursement') {
    let msg = requireFields([
      ['reimbursementDate', '报销日期'],
      ['subject', '报销科目'],
      ['paymentMethod', '支付方式'],
      ['reason', '报销说明']
    ])
    if (msg) return msg
    if (detailTotal.value <= 0) return '报销金额必须大于 0'
    for (let i = 0; i < form.details.length; i++) {
      const row = form.details[i]
      if (!row.expenseDate || !row.expenseType || !String(row.descript || '').trim() || num(row.detailmoney) <= 0) {
        return `请完善第 ${i + 1} 条报销明细`
      }
    }
    if (!String(form.approver || '').trim()) return '请填写审批人'
    return ''
  }

  if (t === 'evection') {
    let msg = requireFields([
      ['tripType', '出差类型'],
      ['destination', '出差目的地'],
      ['startTime', '出发时间'],
      ['endTime', '返程时间'],
      ['traffic', '交通工具'],
      ['itinerary', '行程安排'],
      ['reason', '出差事由']
    ])
    if (msg) return msg
    if (parseDateTime(form.endTime) <= parseDateTime(form.startTime)) return '返程时间必须晚于出发时间'
    if (form.advanceRequired === '是') {
      const amount = num(form.advanceAmount)
      if (amount <= 0 || amount > budgetTotal.value) return '借款金额必须大于 0 且不能超过预算合计'
    }
    if (!String(form.approver || '').trim()) return '请填写审批人'
    return ''
  }

  if (t === 'overtime') {
    let msg = requireFields([
      ['overtimeType', '加班类型'],
      ['compensationType', '补偿方式'],
      ['startTime', '开始时间'],
      ['endTime', '结束时间'],
      ['overtimeLocation', '加班地点'],
      ['overtimeWork', '加班工作内容'],
      ['reason', '加班原因']
    ])
    if (msg) return msg
    if (overtimeHours.value < 0.5) return '有效加班时长不能少于 0.5 小时'
    if (!String(form.approver || '').trim()) return '请填写审批人'
    return ''
  }

  if (t === 'regular') {
    let msg = requireFields([
      ['entryDate', '入职日期'],
      ['regularDate', '申请转正日期'],
      ['dept', '所属部门'],
      ['position', '现任职位'],
      ['workSummary', '试用期工作总结'],
      ['reason', '转正申请原因']
    ])
    if (msg) return msg
    if (!String(form.approver || '').trim()) return '请填写审批人'
    return ''
  }

  if (t === 'resign') {
    let msg = requireFields([
      ['resignType', '离职类型'],
      ['leaveDate', '计划离职日期'],
      ['resignReasonType', '离职原因类别'],
      ['handoverPerson', '工作交接人'],
      ['certificateDelivery', '证明送达方式'],
      ['handover', '工作交接计划'],
      ['reason', '离职原因']
    ])
    if (msg) return msg
    if (noticeDays.value <= 0) return '计划离职日期必须晚于今天'
    if (form.personalPhone && !/^1[3-9]\d{9}$/.test(form.personalPhone)) return '请输入正确的手机号'
    if (form.personalEmail && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.personalEmail)) return '请输入正确的邮箱地址'
    if (!form.resignAcknowledged) return '请确认离职交接与保密义务'
    if (!String(form.approver || '').trim()) return '请填写审批人'
    return ''
  }

  if (t === 'attendance_patch') {
    if (!form.patchDate) return '请选择补卡日期'
    if (!form.patchType) return '请选择补卡范围'
    if ((form.patchType === 'AM' || form.patchType === 'BOTH') && !form.requestedAmTime) return '请选择实际上班时间'
    if ((form.patchType === 'PM' || form.patchType === 'BOTH') && !form.requestedPmTime) return '请选择实际下班时间'
    if (form.patchType === 'BOTH' && form.requestedAmTime >= form.requestedPmTime) return '实际下班时间必须晚于实际上班时间'
    if (!form.patchReasonType) return '请选择补卡原因'
    const reason = String(form.reason || '').trim()
    if (reason.length < 10) return '补卡说明至少填写 10 个字'
    if (reason.length > 500) return '补卡说明不能超过 500 个字'
    return ''
  }

  return '暂不支持该流程类型'
}

/* ===== 组装提交数据（字段名与 PC new.vue 保持一致） ===== */
function basePayload() {
  return {
    userId: userStore.userInfo?.userId ?? 1,
    userName:
      userStore.userInfo?.userRealname ||
      userStore.userInfo?.realName ||
      userStore.userInfo?.userName ||
      '',
    approver: form.approver || '',
    ccUsers: [],
    reason: String(form.reason || '').trim()
  }
}

function buildPayload() {
  const t = typeKey.value
  if (t === 'holiday') {
    const paidTypes = ['年假', '婚假', '产假', '陪产假', '调休']
    return {
      ...basePayload(),
      holidayType: form.holidayType,
      days: num(form.days),
      startTime: form.startTime,
      endTime: form.endTime,
      paidLeave: paidTypes.includes(form.holidayType) ? '是' : '否',
      handover: form.handover,
      contactPhone: form.contactPhone
    }
  }
  if (t === 'bursement') {
    return {
      ...basePayload(),
      totalMoney: detailTotal.value,
      allMoney: detailTotal.value,
      invoices: invoiceTotal.value,
      reimbursementDate: form.reimbursementDate,
      subject: form.subject,
      paymentMethod: form.paymentMethod,
      costCenter: form.costCenter,
      payeeAccount: form.payeeAccount,
      details: form.details.map((row) => ({
        expenseDate: row.expenseDate,
        expenseType: row.expenseType,
        descript: String(row.descript || '').trim(),
        detailmoney: num(row.detailmoney),
        invoiceNo: row.invoiceNo,
        invoices: num(row.invoices)
      }))
    }
  }
  if (t === 'evection') {
    return {
      ...basePayload(),
      destination: form.destination,
      traffic: form.traffic,
      stayDays: num(form.stayDays),
      partners: [],
      tripType: form.tripType,
      itinerary: form.itinerary,
      tripCostCenter: form.tripCostCenter,
      bookingRequirement: form.bookingRequirement,
      transportBudget: num(form.transportBudget),
      hotelBudget: num(form.hotelBudget),
      otherTripBudget: num(form.otherTripBudget),
      advanceRequired: form.advanceRequired,
      advanceAmount: num(form.advanceAmount),
      tripDays: tripDays.value,
      tripBudgetTotal: budgetTotal.value,
      money: {
        transportMoney: num(form.transportBudget),
        hotelMoney: num(form.hotelBudget),
        otherMoney: num(form.otherTripBudget),
        totalMoney: budgetTotal.value,
        advanceAmount: form.advanceRequired === '是' ? num(form.advanceAmount) : 0
      }
    }
  }
  if (t === 'overtime') {
    return {
      ...basePayload(),
      overtimeType: form.overtimeType,
      compensationType: form.compensationType,
      startTime: form.startTime,
      endTime: form.endTime,
      overtimeBreakHours: num(form.overtimeBreakHours),
      hours: overtimeHours.value,
      overtimeLocation: form.overtimeLocation,
      overtimeProject: form.overtimeProject,
      transportArrangement: form.transportArrangement,
      mealArrangement: form.mealArrangement,
      overtimeWork: form.overtimeWork
    }
  }
  if (t === 'regular') {
    return {
      ...basePayload(),
      entryDate: form.entryDate,
      regularDate: form.regularDate,
      dept: form.dept,
      position: form.position,
      workSummary: form.workSummary,
      plan: form.plan
    }
  }
  if (t === 'resign') {
    return {
      ...basePayload(),
      resignType: form.resignType,
      leaveDate: form.leaveDate,
      handover: form.handover,
      resignReasonType: form.resignReasonType,
      handoverPerson: form.handoverPerson,
      certificateDelivery: form.certificateDelivery,
      outstandingItems: form.outstandingItems,
      assetReturnItems: form.assetReturnItems,
      personalPhone: form.personalPhone,
      personalEmail: form.personalEmail,
      resignAcknowledged: form.resignAcknowledged,
      noticeDays: noticeDays.value
    }
  }
  return {
    userId: userStore.userInfo?.userId ?? 1,
    userName:
      userStore.userInfo?.userRealname ||
      userStore.userInfo?.realName ||
      userStore.userInfo?.userName ||
      '',
    patchDate: form.patchDate,
    patchType: form.patchType,
    requestedAmTime: form.patchType === 'AM' || form.patchType === 'BOTH' ? form.requestedAmTime : '',
    requestedPmTime: form.patchType === 'PM' || form.patchType === 'BOTH' ? form.requestedPmTime : '',
    patchReasonType: form.patchReasonType,
    reason: String(form.reason || '').trim(),
    ccUsers: [],
    witnessUserId: null,
    evidenceFileIds: []
  }
}

async function submit() {
  if (submitting.value) return
  const message = validateForm()
  if (message) {
    uni.showToast({ title: message, icon: 'none' })
    return
  }
  const api = ADD_API[typeKey.value]
  if (!api) {
    uni.showToast({ title: '暂不支持该流程类型', icon: 'none' })
    return
  }
  submitting.value = true
  try {
    await api(buildPayload())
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
  const normalized = normalizeType(options?.type)
  if (!TYPE_META[normalized]) {
    uni.showToast({ title: '暂不支持的流程类型', icon: 'none' })
    setTimeout(() => uni.navigateBack(), 800)
    return
  }
  typeKey.value = normalized
})

onShow(() => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/login/login' })
  }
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

.ai-input {
  width: 100%;
  height: 150rpx;
  margin-top: 16rpx;
  padding: 18rpx;
  background: #f7f9fd;
  border-radius: 16rpx;
  font-size: 26rpx;
  color: #1f2937;
  line-height: 1.6;
}

.ai-actions {
  margin-top: 18rpx;
  display: flex;
  justify-content: flex-end;
}

.ai-btn {
  padding: 14rpx 34rpx;
  border-radius: 999rpx;
  background: #2f6bff;
  color: #ffffff;
  font-size: 26rpx;
  font-weight: 500;
}

.ai-btn.disabled {
  opacity: 0.55;
}

.ai-hint {
  margin-top: 16rpx;
  padding: 14rpx 18rpx;
  background: #f0f5ff;
  border-radius: 12rpx;
  font-size: 24rpx;
  color: #2f6bff;
  line-height: 1.5;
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

.field-value.readonly {
  color: #6b7280;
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

.field-unit {
  margin-left: 8rpx;
  font-size: 24rpx;
  color: #9aa3b2;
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

.detail-row {
  padding: 18rpx 0;
  border-bottom: 1rpx dashed #eef1f7;
}

.detail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6rpx;
}

.detail-index {
  font-size: 26rpx;
  font-weight: 600;
  color: #2f6bff;
}

.detail-del {
  font-size: 24rpx;
  color: #e0657a;
}

.add-row {
  margin-top: 20rpx;
  height: 72rpx;
  line-height: 72rpx;
  text-align: center;
  border-radius: 14rpx;
  border: 1rpx dashed #2f6bff;
  color: #2f6bff;
  font-size: 26rpx;
}

.chips {
  display: flex;
  flex-wrap: wrap;
  margin-top: 12rpx;
}

.chip {
  display: flex;
  align-items: center;
  margin: 0 24rpx 12rpx 0;
}

.chip-text {
  margin-left: 6rpx;
  font-size: 24rpx;
  color: #4b5563;
}

.checkbox-line {
  display: flex;
  align-items: flex-start;
}

.checkbox-text {
  flex: 1;
  margin-left: 8rpx;
  font-size: 24rpx;
  color: #4b5563;
  line-height: 1.6;
}

.patch-context {
  margin: 16rpx 0;
  padding: 18rpx 20rpx;
  background: #f7f9fd;
  border-radius: 14rpx;
}

.ctx-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 6rpx 0;
}

.ctx-label {
  font-size: 24rpx;
  color: #8a94a6;
}

.ctx-value {
  font-size: 24rpx;
  color: #1f2937;
}

.ctx-msg {
  margin-top: 10rpx;
  padding-top: 10rpx;
  border-top: 1rpx solid #e8edf7;
  font-size: 22rpx;
  color: #8a94a6;
  line-height: 1.5;
}

.ctx-loading {
  padding: 18rpx 0;
  font-size: 24rpx;
  color: #9aa3b2;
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
