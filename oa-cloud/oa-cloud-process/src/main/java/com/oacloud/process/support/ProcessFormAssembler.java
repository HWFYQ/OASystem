package com.oacloud.process.support;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.process.entity.Process;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 流程表单展示装配器。
 *
 * 之前前端把“字段 key -> 中文标签”“每种流程类型展示哪些字段”“空值如何渲染”
 * 全部硬编码在页面里，这里统一移到后端：后端返回 [{key,label,display}]，前端只渲染。
 */
@Component
public class ProcessFormAssembler {

    /** 单据类型注册表：新增单据类型只需插一条 aoa_biz_form_meta，无需改动本类的硬编码 */
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    /** 只有一个依赖，直接手写构造器注入（不用 Lombok，是为了让这个类不依赖注解处理） */
    public ProcessFormAssembler(org.springframework.jdbc.core.JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate; // 查 aoa_biz_form_meta 用，可能为 null（单测里不注入）
    }

    /**
     * 单据类型注册表优先：返回该类型的字段列表与标签映射。
     * 查不到（例如老流程类型未注册）时回退到硬编码，保证向后兼容。
     */
    private MetaForm loadMeta(String type) {
        // 类型为空或没注入 JdbcTemplate 时直接回退，不让装配流程因注册表缺失而失败
        if (type.isBlank() || jdbcTemplate == null) return null;
        try {
            // biz_type = ? 对应入参 type；status = 1 只取启用中的配置
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT main_fields FROM aoa_biz_form_meta WHERE biz_type = ? AND status = 1", type);
            Object raw = row.get("main_fields"); // main_fields 是 JSON 文本，形如 [{key,label},...]
            if (raw == null) return null;        // 没配字段清单 → 交给调用方走硬编码
            @SuppressWarnings("rawtypes")
            List<Map> fields = JSON.parseArray(String.valueOf(raw), Map.class); // 解析成 key/label 对象数组
            if (fields.isEmpty()) return null;   // 空数组同样视为没配
            List<String> keys = new ArrayList<>();          // 字段顺序 = 详情页展示顺序
            Map<String, String> labels = new LinkedHashMap<>(); // key → 中文标签，顺序与 keys 一致
            for (Map<String, Object> f : fields) {          // 逐个字段拆出 key 与 label
                String key = String.valueOf(f.get("key"));  // 字段英文名，必须存在
                keys.add(key);
                // label 缺失时用 key 自身顶替，保证前端不会出现空标题
                labels.put(key, String.valueOf(f.get("label") == null ? key : f.get("label")));
            }
            return new MetaForm(keys, labels); // 打包给 toFormList 用
        } catch (Exception e) {
            return null; // 查不到记录（EmptyResultDataAccessException）或 JSON 非法，一律回退硬编码
        }
    }

    /** 登记表解析结果：fields 决定"显示哪些字段"，labels 决定"字段显示成什么中文名" */
    private record MetaForm(List<String> fields, Map<String, String> labels) {}

    /** 字段 key -> 中文标签 */
    private static final Map<String, String> FORM_LABEL = new LinkedHashMap<>();
    /** 各流程类型的主字段列表（详情页只显示最核心的字段，空值自动跳过） */
    private static final Map<String, List<String>> MAIN_FIELDS_BY_TYPE = new LinkedHashMap<>();
    /** 兜底主字段：类型未匹配到时也尽量只展示通用核心字段 */
    private static final List<String> DEFAULT_MAIN_FIELDS = List.of(
            // 第 1 行：各类型的"主题/类型"类字段——报销科目、请假类型、加班类型、出差目的地、会议室与主题
            "subject", "holidayType", "overtimeType", "destination", "meetingRoom", "meetingTheme",
            // 第 2 行：公文类与收文类的时间/单位字段
            "documentTitle", "sourceOrganization", "receivedDate", "issueDate", "issuingDept",
            // 第 3 行：通用时间区间与汇报周期（请假/出差/加班/会议室/工作汇报共用）
            "startTime", "endTime", "reportStartDate", "reportEndDate", "reportPeriod",
            // 第 4 行：办公用品、补卡与通用收尾字段（金额、说明）
            "supplyName", "supplyQuantity", "patchDate", "patchSlot", "totalMoney", "reason");
    /** 属于流程控制信息、不属于“申请内容”的字段 */
    // 下面 15 个 key 是引擎/前端自己用的，透给用户看只会造成困惑，所以在装配时统一过滤：
    //   userId / userName / deptId            —— 发起人身份，页面顶部已有，不必在明细里重复
    //   processType / processName / processId —— 流程类型与实例标识，属于路由信息
    //   processUserId                         —— 当前处理人，会随流转变化，不是申请内容
    //   processStatus / statusKey / status    —— 流程状态，页面用状态标签展示，不在字段表里
    //   attachId / proFileId                  —— 附件句柄，前端按 id 另行拉取，不直接展示
    //   currentApproverId / currentApproverStage —— 当前审批人与节点，属于审批中间态
    //   opinion / applicant                   —— 审批意见与申请人字段，由审批轨迹区单独渲染
    private static final Set<String> FORM_BLACKLIST = Set.of(
            "userId", "userName", "deptId", "processType", "processName", "processId", // 发起人 + 流程标识
            "processUserId", "processStatus", "statusKey", "attachId", "proFileId",    // 处理人 + 状态 + 附件句柄
            "currentApproverId", "currentApproverStage", "status", "opinion", "applicant"); // 审批中间态与意见

    static {
        // 下面按"通用 → 各单据类型"分组登记字段 key 的中文名，一行一个 key；
        // 新增字段时在对应分组末尾追加一行即可，没登记到的 key 前端会退回显示英文 key（见 toFormList）
        // 通用 / 审批设置
        FORM_LABEL.put("approver", "审批人");
        FORM_LABEL.put("ccUsers", "抄送人");
        FORM_LABEL.put("reason", "原因/说明");
        // 请假
        FORM_LABEL.put("holidayType", "请假类型");
        FORM_LABEL.put("days", "请假天数");
        FORM_LABEL.put("startTime", "开始时间");
        FORM_LABEL.put("endTime", "结束时间");
        FORM_LABEL.put("paidLeave", "是否带薪");
        FORM_LABEL.put("handover", "工作交接");
        FORM_LABEL.put("contactPhone", "联系电话");
        // 报销
        FORM_LABEL.put("totalMoney", "报销金额");
        FORM_LABEL.put("reimbursementDate", "报销日期");
        FORM_LABEL.put("subject", "报销科目");
        FORM_LABEL.put("invoices", "发票张数");
        FORM_LABEL.put("paymentMethod", "支付方式");
        FORM_LABEL.put("costCenter", "项目/成本中心");
        FORM_LABEL.put("payeeAccount", "收款账户");
        FORM_LABEL.put("details", "报销明细");
        FORM_LABEL.put("expenseDate", "发生日期");
        FORM_LABEL.put("expenseType", "费用类别");
        FORM_LABEL.put("descript", "费用说明");
        FORM_LABEL.put("detailmoney", "明细金额");
        FORM_LABEL.put("invoiceNo", "发票号码");
        // 出差
        FORM_LABEL.put("destination", "出差目的地");
        FORM_LABEL.put("tripType", "出差类型");
        FORM_LABEL.put("tripDays", "出差天数");
        FORM_LABEL.put("traffic", "交通工具");
        FORM_LABEL.put("stayDays", "住宿天数");
        FORM_LABEL.put("partners", "同行人员");
        FORM_LABEL.put("itinerary", "行程安排");
        FORM_LABEL.put("tripCostCenter", "项目/成本中心");
        FORM_LABEL.put("bookingRequirement", "预订需求");
        FORM_LABEL.put("transportBudget", "交通预算");
        FORM_LABEL.put("hotelBudget", "住宿预算");
        FORM_LABEL.put("otherTripBudget", "其他预算");
        FORM_LABEL.put("tripBudgetTotal", "预算合计");
        FORM_LABEL.put("advanceRequired", "是否借款");
        FORM_LABEL.put("advanceAmount", "借款金额");
        // 加班
        FORM_LABEL.put("overtimeType", "加班类型");
        FORM_LABEL.put("hours", "加班时长");
        FORM_LABEL.put("compensationType", "补偿方式");
        FORM_LABEL.put("overtimeBreakHours", "休息时长");
        FORM_LABEL.put("overtimeLocation", "加班地点");
        FORM_LABEL.put("overtimeProject", "关联项目/任务");
        FORM_LABEL.put("transportArrangement", "交通安排");
        FORM_LABEL.put("mealArrangement", "餐食安排");
        FORM_LABEL.put("overtimeWork", "工作内容");
        // 转正
        FORM_LABEL.put("entryDate", "入职日期");
        FORM_LABEL.put("regularDate", "转正日期");
        FORM_LABEL.put("dept", "部门");
        FORM_LABEL.put("position", "职位");
        FORM_LABEL.put("workSummary", "工作总结");
        FORM_LABEL.put("plan", "工作计划");
        // 离职
        FORM_LABEL.put("resignType", "离职类型");
        FORM_LABEL.put("leaveDate", "离职日期");
        FORM_LABEL.put("resignReasonType", "离职原因类别");
        FORM_LABEL.put("noticeDays", "通知期");
        FORM_LABEL.put("handoverPerson", "工作交接人");
        FORM_LABEL.put("certificateDelivery", "证明送达方式");
        FORM_LABEL.put("outstandingItems", "未结事项");
        FORM_LABEL.put("assetReturnItems", "资产归还");
        FORM_LABEL.put("personalPhone", "个人联系电话");
        FORM_LABEL.put("personalEmail", "个人邮箱");
        FORM_LABEL.put("resignAcknowledged", "离职确认");
        // 工作汇报
        FORM_LABEL.put("reportPeriod", "汇报周期");
        FORM_LABEL.put("reportStartDate", "开始日期");
        FORM_LABEL.put("reportEndDate", "结束日期");
        FORM_LABEL.put("workContent", "工作内容");
        FORM_LABEL.put("workPlan", "工作计划");
        FORM_LABEL.put("workPlanSummary", "计划总结");
        FORM_LABEL.put("reportIssues", "问题/协调事项");
        FORM_LABEL.put("reportRemark", "备注");
        // 会议室预定
        FORM_LABEL.put("meetingRoom", "会议室");
        FORM_LABEL.put("attendeeCount", "参会人数");
        FORM_LABEL.put("meetingTheme", "会议主题");
        FORM_LABEL.put("meetingHost", "主持人");
        FORM_LABEL.put("meetingReminder", "提醒方式");
        FORM_LABEL.put("meetingParticipants", "参会人员");
        FORM_LABEL.put("meetingDescription", "会议说明");
        FORM_LABEL.put("meetingRemark", "备注");
        FORM_LABEL.put("meetingRoomLocation", "会议室位置");
        // 办公用品领用
        FORM_LABEL.put("supplyName", "用品名称");
        FORM_LABEL.put("supplyQuantity", "领用数量");
        FORM_LABEL.put("receiveDate", "领用日期");
        FORM_LABEL.put("supplyCategory", "用途类别");
        FORM_LABEL.put("supplyReason", "领用原因");
        FORM_LABEL.put("supplyRemark", "备注");
        FORM_LABEL.put("supplyReceiveDate", "领用日期");
        FORM_LABEL.put("supplyUseType", "使用类型");
        FORM_LABEL.put("supplyReceiveMethod", "领取方式");
        // 公文发文
        FORM_LABEL.put("documentTitle", "公文标题");
        FORM_LABEL.put("documentNumber", "发文字号");
        FORM_LABEL.put("mainRecipient", "主送单位");
        FORM_LABEL.put("copyRecipient", "抄送单位");
        FORM_LABEL.put("outgoingTemplate", "发文模板");
        FORM_LABEL.put("documentPrefix", "字号前缀");
        FORM_LABEL.put("documentYear", "年份");
        FORM_LABEL.put("documentSequence", "序号");
        FORM_LABEL.put("documentSecurity", "密级");
        FORM_LABEL.put("documentUrgency", "紧急程度");
        FORM_LABEL.put("documentOpenType", "公开类型");
        FORM_LABEL.put("issueDate", "发文日期");
        FORM_LABEL.put("issuingDept", "发文部门");
        FORM_LABEL.put("documentNote", "备注");
        FORM_LABEL.put("documentBody", "正文");
        // 公文收文
        FORM_LABEL.put("sourceOrganization", "来文单位");
        FORM_LABEL.put("receivedDate", "收文日期");
        FORM_LABEL.put("incomingType", "收文类型");
        FORM_LABEL.put("incomingReceiveDept", "接收部门");
        FORM_LABEL.put("incomingHandler", "经办人");
        FORM_LABEL.put("leadershipInstruction", "领导批示");
        FORM_LABEL.put("handlingResult", "办理结果");
        FORM_LABEL.put("handlingDeadline", "办理期限");
        FORM_LABEL.put("contentSummary", "内容摘要");
        FORM_LABEL.put("incomingRemark", "备注");
        // 考勤补卡
        FORM_LABEL.put("patchDate", "补卡日期");
        FORM_LABEL.put("patchSlot", "补卡时段");
        FORM_LABEL.put("patchType", "补卡范围");
        FORM_LABEL.put("requestedAmTime", "实际上班时间");
        FORM_LABEL.put("requestedPmTime", "实际下班时间");
        FORM_LABEL.put("patchReasonType", "补卡原因");
        FORM_LABEL.put("witness", "证明人");
        FORM_LABEL.put("originalAmTime", "原上班记录");
        FORM_LABEL.put("originalPmTime", "原下班记录");
        FORM_LABEL.put("originalAmStatus", "原上班状态");
        FORM_LABEL.put("originalPmStatus", "原下班状态");
        FORM_LABEL.put("attendanceRule", "适用考勤规则");
        FORM_LABEL.put("evidenceFiles", "证明材料");
        FORM_LABEL.put("fileName", "文件");
        FORM_LABEL.put("fileSize", "大小");
        // 便签
        FORM_LABEL.put("notepaperTitle", "标题");
        FORM_LABEL.put("notepaperContent", "内容");
        FORM_LABEL.put("title", "标题");
        FORM_LABEL.put("content", "内容");

        // 各类型主字段：List.of 里的顺序就是详情页展示顺序，字段取不到值时会被跳过
        // 排序原则：先"申请主体（类型/对象）"→ 再"时间区间"→ 再"金额/天数等量化信息"→ 最后"说明 + 审批人/抄送人"，
        // 与纸质单据的填写顺序一致，审批人从上往下扫一遍就能判断该不该批
        // 请假：类型 → 起止时间 → 天数 → 带薪与否 → 交接与联系方式
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_HOLIDAY, List.of(
                "holidayType", "startTime", "endTime", "days", "paidLeave", "handover", "contactPhone", "reason")); // 类型/起止/天数/带薪/交接/电话/说明
        // 报销：科目与金额放最前（审批第一眼要看的），然后是日期、发票、支付方式，最后是成本中心/账户/明细
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_BURSEMENT, List.of(
                "subject", "totalMoney", "reimbursementDate", "invoices", "paymentMethod", // 科目/金额/日期/发票张数/支付方式
                "costCenter", "payeeAccount", "details", "reason", "approver", "ccUsers")); // 成本中心/收款账户/明细/说明/审批人/抄送人
        // 出差：行程信息 → 预算信息 → 借款信息 → 说明与审批人，字段最多所以分 3 行排列
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_EVECTION, List.of(
                "tripType", "destination", "startTime", "endTime", "tripDays", "stayDays", "traffic", // 类型/目的地/起止/出差天数/住宿天数/交通
                "partners", "itinerary", "tripCostCenter", "bookingRequirement", "transportBudget",   // 同行人/行程/成本中心/预订需求/交通预算
                "hotelBudget", "otherTripBudget", "tripBudgetTotal", "advanceRequired", "advanceAmount", // 住宿预算/其他预算/预算合计/是否借款/借款额
                "reason", "approver", "ccUsers")); // 说明/审批人/抄送人
        // 加班：类型与补偿方式 → 时间与时长 → 地点/项目/后勤 → 工作内容
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_OVERTIME, List.of(
                "overtimeType", "compensationType", "startTime", "endTime", "overtimeBreakHours", "hours", // 加班类型/补偿方式/起止/休息时长/加班时长
                "overtimeLocation", "overtimeProject", "transportArrangement", "mealArrangement",          // 加班地点/关联项目/交通安排/餐食安排
                "overtimeWork", "reason", "approver", "ccUsers")); // 工作内容/说明/审批人/抄送人
        // 转正：入职日期 → 转正日期 → 职位 → 工作总结（审批依据）
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_REGULAR, List.of(
                "entryDate", "regularDate", "position", "workSummary", "reason", "approver", "ccUsers")); // 入职/转正日期/职位/总结/说明/审批人/抄送人
        // 离职：离职类型与日期 → 通知期与交接人 → 证明送达/未结事项/资产归还 → 个人联系方式
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_RESIGN, List.of(
                "resignType", "leaveDate", "resignReasonType", "noticeDays", "handoverPerson",          // 类型/离职日期/原因类别/通知期/交接人
                "certificateDelivery", "reason", "handover", "outstandingItems", "assetReturnItems",     // 证明送达/说明/工作交接/未结事项/资产归还
                "personalPhone", "personalEmail", "resignAcknowledged", "approver", "ccUsers"));         // 个人电话/邮箱/离职确认/审批人/抄送人
        // 工作汇报：周期与起止日期 → 本期做了什么 → 遇到的问题 → 下期计划
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_WORK_REPORT, List.of(
                "reportPeriod", "reportStartDate", "reportEndDate", "workContent", "workIssues", "workPlan", "reason", "approver")); // 周期/起止/内容/问题/计划/说明/审批人
        // 会议室预定：先定位"哪间会议室、什么主题、谁主持"，再看时间与人数（便于排期冲突判断）
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_MEETING_ROOM, List.of(
                "meetingRoom", "meetingTheme", "meetingHost", "startTime", "endTime", "attendeeCount", "reason", "approver")); // 会议室/主题/主持/起止/人数/说明/审批人
        // 办公用品领用：领什么、多少、什么类别、怎么用、哪天领
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_OFFICE_SUPPLIES, List.of(
                "supplyName", "supplyQuantity", "supplyCategory", "supplyUseType", "supplyReceiveDate", "reason", "approver", "ccUsers")); // 名称/数量/类别/使用类型/领取日期/说明/审批人/抄送人
        // 公文发文：标题与字号（公文规范要求）→ 发文部门与日期 → 密级与紧急程度
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_OFFICIAL_OUTGOING, List.of(
                "documentTitle", "documentNumber", "issuingDept", "issueDate", "documentSecurity", "documentUrgency", "reason", "approver")); // 标题/字号/发文部门/发文日期/密级/紧急程度/说明/审批人
        // 公文收文：标题与来文单位 → 收文日期与类型 → 内容摘要与经办人
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_OFFICIAL_INCOMING, List.of(
                "documentTitle", "sourceOrganization", "receivedDate", "incomingType", "contentSummary", "incomingHandler", "reason", "approver")); // 标题/来文单位/收文日期/类型/摘要/经办人/说明/审批人
        // 考勤补卡：补哪天哪一段 → 原打卡记录与状态（对比用）→ 实际打卡时间 → 原因/证明人
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_ATTENDANCE_PATCH, List.of(
                "patchDate", "patchSlot", "originalAmTime", "originalAmStatus", "originalPmTime",           // 补卡日期/时段/上午原时间/上午原状态/下午原时间
                "originalPmStatus", "requestedAmTime", "requestedPmTime", "patchReasonType",                 // 下午原状态/实际上班/实际下班/补卡原因
                "reason", "witness", "evidenceFiles", "attendanceRule", "ccUsers"));                        // 说明/证明人/证明材料/考勤规则/抄送人
        // 便签：没有业务字段，只留"说明 + 审批人 + 抄送人"
        MAIN_FIELDS_BY_TYPE.put(Process.TYPE_NOTEPAPER, List.of("reason", "approver", "ccUsers")); // 说明/审批人/抄送人
    }

    /**
     * 把 form_json 装配成可直接渲染的字段列表（不带节点权限，全部按只读输出）。
     *
     * @param processType 流程类型（英文码或字典 key）
     * @param form        解析后的表单
     * @return [{key, label, value, display, permission}]
     */
    public List<Map<String, Object>> toFormList(String processType, Map<String, Object> form) {
        return toFormList(processType, form, null);
    }

    /**
     * 把 form_json 装配成可直接渲染的字段列表，并应用节点级表单权限。
     *
     * @param processType 流程类型（英文码或字典 key）
     * @param form        解析后的表单
     * @param permission  节点 form_permission，形如 {"money":"edit","reason":"hide"}，
     *                    取值 read 只读 / edit 可编辑 / hide 隐藏；为空表示全部只读
     * @return [{key, label, value, display, permission}]，hide 的字段不会出现在结果里
     */
    public List<Map<String, Object>> toFormList(String processType, Map<String, Object> form,
                                                Map<String, String> permission) {
        if (form == null || form.isEmpty()) return new ArrayList<>(); // 空表单直接返回空列表，前端显示"暂无内容"
        String type = processType == null ? "" : processType.trim(); // null 归一成空串，避免下面 NPE
        // 单据类型注册表优先，未注册的老类型回退硬编码
        MetaForm meta = loadMeta(type);
        // 字段清单：注册表 > 各类型硬编码 > 通用兜底
        List<String> fields = meta != null ? meta.fields()
                : MAIN_FIELDS_BY_TYPE.getOrDefault(type, DEFAULT_MAIN_FIELDS);
        // 标签映射：注册表自带就用它的，否则用类里的 FORM_LABEL
        Map<String, String> labels = meta != null ? meta.labels() : FORM_LABEL;
        List<Map<String, Object>> list = new ArrayList<>();
        for (String key : fields) {
            if (!form.containsKey(key)) continue;   // 表单里压根没这个 key，跳过
            Object value = form.get(key);
            if (isEmpty(value)) continue;           // 有 key 但值为空（null/空串/0），不占位
            if (FORM_BLACKLIST.contains(key)) continue; // 流程控制字段不属于申请内容

            // 节点权限：形如 {"money":"edit","reason":"hide"}，没配到就是 null
            String perm = permission == null ? null : permission.get(key);
            if (perm != null) perm = perm.trim().toLowerCase(Locale.ROOT); // 统一小写，容忍 "EDIT" 这类写法
            // 权限只有三种合法值，语义对应前端表现：
            //   read —— 显示且只读，输入框 disabled（默认值，配置缺失/脏值都落这里）
            //   edit —— 显示且可编辑，输入框可输入（审批人需要补填字段时用）
            //   hide —— 不返回，前端拿不到这个字段，页面上完全不出现
            if (!"read".equals(perm) && !"edit".equals(perm) && !"hide".equals(perm)) {
                perm = "read";
            }
            if ("hide".equals(perm)) continue; // hide：直接跳过，结果里没有这个 key，页面自然不渲染

            Map<String, Object> item = new LinkedHashMap<>(); // 顺序固定，便于前端按序渲染
            item.put("key", key);                             // 字段英文 key，前端回填表单时用
            item.put("label", labels.getOrDefault(key, key)); // 中文标签，没有时退回显示 key
            item.put("value", value);                         // 原始值，编辑态回填用（可能是数组/对象）
            item.put("display", display(value));              // 展示文本，只读态直接显示这段字符串
            item.put("permission", perm);                     // read / edit，前端据此决定是否禁用输入框
            list.add(item);
        }
        return list;
    }

    /** 解析节点 form_permission JSON 为 {字段: read|edit|hide} */
    public Map<String, String> parsePermission(String formPermissionJson) {
        Map<String, String> out = new LinkedHashMap<>();
        if (formPermissionJson == null || formPermissionJson.isBlank()) return out;
        try {
            JSONObject obj = JSON.parseObject(formPermissionJson); // 形如 {"money":"edit","reason":"hide"}
            if (obj == null) return out;
            for (Map.Entry<String, Object> e : obj.entrySet()) {
                Object v = e.getValue();
                if (v == null) continue; // 值为空视为没配置
                String s = String.valueOf(v).trim().toLowerCase(Locale.ROOT); // 归一成小写再比对
                // 只收 read/edit/hide 三种合法取值，其它忽略
                if ("read".equals(s) || "edit".equals(s) || "hide".equals(s)) {
                    out.put(e.getKey(), s);
                }
            }
        } catch (Exception ignore) {
            // 配置非法时按"无权限配置"处理，不影响流程
        }
        return out;
    }

    /** 空值判定：null / 空串 / 0 / false / 空数组 / 空对象 都算空 */
    // 这里判"空"不是为了校验，而是决定该字段要不要出现在详情页：
    // 返回 true 的字段会被 toFormList 跳过，页面上既不显示标签也不显示占位
    public boolean isEmpty(Object value) {
        if (value == null) return true;                                  // 没值，页面不显示该行
        if (value instanceof String s) return s.trim().isEmpty();        // 纯空白串也算空
        if (value instanceof Boolean b) return !b;                        // false 视为"未勾选"，按空处理
        if (value instanceof Number n) return n.doubleValue() == 0D;      // 数值 0 视为未填写
        if (value instanceof Collection<?> c) return c.isEmpty();         // 空集合 / 空数组
        if (value instanceof Map<?, ?> m) return m.isEmpty();             // 空对象
        return false;                                                     // 其余类型一律当作有值
    }

    /** 把数组 / 对象 / 标量统一渲染成展示文案（空值统一 "-"） */
    public String display(Object value) {
        if (isEmpty(value)) return "-"; // 空值统一显示短横线，避免表格出现空白格
        if (value instanceof Collection<?> collection) {
            List<String> parts = new ArrayList<>();
            for (Object item : collection) {
                if (item == null) continue;                                    // 数组里的 null 元素直接跳过
                if (item instanceof Map<?, ?> map) parts.add(joinMap(map));     // 明细行是对象，压平成 k=v
                else parts.add(String.valueOf(item));                           // 简单数组直接转字符串
            }
            // 全是 null 元素的数组会得到空 parts，这里也要退回 "-"，不能返回空串
            return parts.isEmpty() ? "-" : String.join("； ", parts); // 多个元素用中文分号隔开
        }
        if (value instanceof Map<?, ?> map) {
            String text = joinMap(map);   // 对象走压平逻辑
            return text.isEmpty() ? "-" : text; // 所有子字段都为空时同样显示 "-"
        }
        return String.valueOf(value); // 标量直接转文本（数字/日期/布尔）
    }

    @SuppressWarnings("unchecked")
    /** 把嵌套 Map 压平成 "k1=v1, k2=v2" 一行文本，详情页表格里放不下层级结构时用它展示 */
    private String joinMap(Map<?, ?> map) {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (isEmpty(e.getValue())) continue; // 明细里的空字段不输出，减少噪音
            String key = String.valueOf(e.getKey());
            // 键尽量翻译成中文标签，翻不到就保留原始 key
            parts.add(FORM_LABEL.getOrDefault(key, key) + ": " + e.getValue());
        }
        return String.join(" / ", parts); // 同一行内多个键值用 " / " 分隔
    }
}
