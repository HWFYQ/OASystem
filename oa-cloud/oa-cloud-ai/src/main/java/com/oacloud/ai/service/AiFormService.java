package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 智能填单 + 合规预审。
 *
 * <p><b>智能填单</b>：把一句自然语言（"帮我请下周三到周五的事假，家里有事"）
 * 转成该流程类型的结构化表单，用户确认后再提交，AI 不直接发起流程。</p>
 *
 * <p><b>合规预审</b>：提交前用规则 + 模型检查表单是否合规（必填缺失、金额异常、
 * 事由含糊、超出制度额度等），把问题列出来让用户先改，减少来回驳回。</p>
 *
 * <p>两者都走文本对话模型（{@link AiCompletionService}），不额外配模型。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiFormService {

    /** 各流程类型可填字段与含义，模型据此产出结构 */
    private static final Map<String, Map<String, String>> FORM_SCHEMA = formSchema();

    /** 请假类型兜底关键词，顺序即优先级（"陪产假"必须先于"产假"判断） */
    private static final Map<String, List<String>> HOLIDAY_TYPE_KEYWORDS = holidayTypeKeywords();

    /**
     * 字段中文标签：识别结果表格的列名统一由后端下发，前端只渲染，不再自己维护一份字段映射。
     * 新增字段时在 formSchema() 加一条的同时，在这里补一条中文名即可。
     * Map.ofEntries + Map.entry 是 JDK9 构造不可变 Map 的工厂写法，一个 entry 就是一组"字段名 → 中文名"。
     */
    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("holidayType", "请假类型"),      // 请假表单：事假/病假/年假等
            Map.entry("startTime", "开始时间"),        // 请假/出差/加班共用：起始时间
            Map.entry("endTime", "结束时间"),          // 请假/出差/加班共用：结束时间
            Map.entry("days", "天数"),                 // 请假/出差：总天数
            Map.entry("contactPhone", "联系电话"),     // 请假：紧急联系人电话
            Map.entry("reason", "事由"),               // 请假/报销/加班：申请理由
            Map.entry("totalMoney", "金额"),           // 报销：报销总额（元）
            Map.entry("subject", "标题"),              // 报销：报销事由标题
            Map.entry("destination", "目的地"),        // 出差：目的地城市
            Map.entry("overtimeType", "加班类型"),     // 加班：工作日/休息日/节假日
            Map.entry("hours", "小时数"),              // 加班：加班时长
            Map.entry("patchDate", "补卡日期"),        // 补卡：需要补卡的日期
            Map.entry("patchSlot", "补卡时段"),        // 补卡：上班卡还是下班卡
            Map.entry("meetingRoom", "会议室"),        // 会议预约：实体会议室名
            Map.entry("meetingTheme", "会议主题"),     // 会议预约：会议主题
            Map.entry("supplyName", "物品名称"),       // 物品领用：申领的物品
            Map.entry("supplyQuantity", "数量"));      // 物品领用：申领数量

    /** 模型可能当成字段值填回来的提示语，精确匹配才清，避免误伤正常内容；Set.of 构造不可变集合 */
    private static final Set<String> PLACEHOLDER_VALUES = Set.of(
            "缺少事由", "缺少请假事由", "缺少信息", "未提供", "未填写", "未知", "待补充", "不详", "N/A");

    /** 一次性文本生成：把用户口语内容抽成表单字段（只出 JSON，不挂工具） */
    private final AiCompletionService completionService;
    /** 权限校验：智能填单按 ai:chat，提交流程仍需 process:create */
    private final PermissionGuard permissionGuard;
    /** 直接查库：读表单字段定义、请假类型等基础数据 */
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    // ==================== 智能填单 ====================

    /**
     * 【演示功能1·AI 智能填单】自然语言描述 → 结构化表单字段。
     * 流程：校验入参 → 拼提示词（字段定义 + 日期对照表 + 相对日期已换算好的原话）→ 调模型 →
     * 解析 JSON 并做四道清洗（字段白名单、剥字段名前缀、清占位词、天数自算）→ 补齐请假类型与联系电话。
     * 返回 fields / missing / note 三块：前端只用 fields 回填，missing 提示用户还缺什么。
     */
    public Map<String, Object> fill(Long userId, Map<String, Object> params) {          //params 是个容器，里面可以塞N个键值对
        //permissonGuare: RBAC 权限校验组件（基于角色的访问控制）
        permissionGuard.require(userId, "ai:form:fill"); //权限码的三段式命名，AI模块 → 表单助手 → 填单

        //text() ：脏数据过滤器（见文件末尾的 text 方法：null 转空串并去掉首尾空格）
        String processType = text(params == null ? null : params.get("processType"));
        String description = text(params == null ? null : params.get("description"));
        if (processType.isBlank()) throw new BusinessException("流程类型不能为空");
        if (description.isBlank()) throw new BusinessException("请描述你要办理的事项");
        if (description.length() > 2000) throw new BusinessException("描述不能超过2000个字符"); //2000超长恶意请求

        Map<String, String> schema = FORM_SCHEMA.get(processType);
        if (schema == null) throw new BusinessException("暂不支持【" + processType + "】类型的智能填单");

        String typeName = typeName(processType);
        LocalDate today = LocalDate.now();
        // 提示词的四条硬约束：只输出 JSON；不许编造金额/日期/人名；识别不出的留空而不是填占位词；
        // 相对日期一律照抄服务端已换算好的结果（模型的日期心算不可靠）
        String system = "你是企业OA系统的表单填写助手。你的任务是把用户的自然语言描述转换成结构化表单数据。"
                + "只输出JSON本身，不要解释，不要使用代码块标记。"
                + "绝不编造用户没说过的金额、日期与人名；关键信息识别不出时留空，并同时写进missing数组。"
                + "留空是指留空字符串，不要把\"缺少事由\"\"未知\"\"待补充\"这类占位文字填进字段值，只在missing和note里说明。"
                + "日期时间一律用yyyy-MM-dd HH:mm:ss格式（例如 2026-10-21 09:00:00），字段说明里标明纯日期的用yyyy-MM-dd。"
                + "用户描述里的中文相对日期（下周三、明天、三天后等）已由系统换算成yyyy-MM-dd的具体日期，"
                + "请直接照抄这些日期，不要做任何日期换算；描述里确实没有日期时才查日期对照表，且严禁使用对照表以外的年份。"
                + "用户没说具体时刻时，开始时间用当天09:00:00，结束时间用当天18:00:00。"
                + "天数按起止日期含首尾计算，例如开始2026-10-21、结束2026-10-23就是3天；只请半天时填0.5。"
                + "事由类字段（reason 等）必须基于用户的描述润色扩写成完整规范的表述，写清事项、原因与必要性（如时间安排、身体状况、工作交接等用户提到的细节），保留用户原意但不许逐字照抄；"
                + "禁止只输出两三个字的短语（如只写\"看病\"\"办事\"是错误的），也禁止在字段值里带上\"请假事由：\"\"事由：\"这类字段名前缀，只输出内容本身；联系电话字段系统会自动填充，不要输出。";
        String user = dateContext(today)
                + "流程类型：" + typeName + "（" + processType + "）\n"                                  // 当前流程的中文名 + 编码
                + "可填字段及含义：\n" + schemaText(schema) + "\n"                                        // 该类型全部可填字段与说明
                + extraRules(processType)                                                                // 分类型的补充规则（目前只有请假有）
                + "用户描述（相对日期已换算成具体日期）：" + resolveRelativeDates(description, today) + "\n" // 用户原话，相对日期已换成具体日期
                + "请输出JSON：{\"fields\":{...}, \"missing\":[\"缺少的关键字段名\"], \"note\":\"一句话说明哪些信息需要用户补充\"}"; // 规定输出结构：回填值 / 待补字段 / 提示语

        long startedAt = System.currentTimeMillis();
        // 一次文本模型调用；原始输出可能带代码块或解释，交给 parseObject 截取 JSON
        String raw = completionService.complete(system, user);
        JSONObject parsed = parseObject(raw);

        Map<String, Object> fields = filterFields(parsed.getJSONObject("fields"), schema);
        // 模型偶尔把字段名连着冒号写进值里（如"请假事由：去医院看病"），剥掉前缀只留内容
        stripLabelPrefixes(fields);
        // 模型偶尔把"缺少事由"这类提示语当值填进来，落进表单就会被误提交，清掉
        dropPlaceholderValues(fields);
        // 天数这类算术不交给模型：起止日期都在时按含首尾确定计算
        Double days = inclusiveDays(fields, schema, description);
        if (days != null) fields.put("days", days);

        List<String> missing = toStringList(parsed.get("missing"));
        String note = textOrEmpty(parsed.get("note"));
        // 模型对"请假类型"过于保守——描述里没直接写出"事假"两个字就留空，
        // 于是"培训""家里有事"这种明确的个人事务反而要用户再补一次，这里按事由兜底
        if (schema.containsKey("holidayType") && text(fields.get("holidayType")).isEmpty()) {
            String inferred = inferHolidayType(description);
            if (!inferred.isEmpty()) {
                fields.put("holidayType", inferred);
                missing.removeIf(m -> m.contains("holidayType") || m.contains("请假类型"));
                if (missing.isEmpty() && note.contains("请假类型")) note = "";
            }
        }
        // 联系电话不交给模型：直接取当前登录用户档案里的手机号，模型输出的任何值（多为编造）一律丢弃
        if (schema.containsKey("contactPhone")) {
            fields.remove("contactPhone");
            String mobile = userMobile(userId);
            if (!mobile.isEmpty()) {
                fields.put("contactPhone", mobile);
                missing.removeIf(m -> m.contains("contactPhone") || m.contains("联系电话") || m.contains("电话"));
                if (missing.isEmpty() && note.contains("联系电话")) note = "";
            }
        }

        // 返回给前端的固定结构：processType/typeName 标识流程；fields 是回填值；
        // fieldLabels 是字段中文名（表格列头）；missing 是还需用户补的字段；note 是一句话提示；durationMs 是本次耗时
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("processType", processType);
        result.put("typeName", typeName);
        result.put("fields", fields);
        result.put("fieldLabels", labelsOf(schema));
        result.put("missing", humanizeMissing(missing));
        result.put("note", note);
        result.put("durationMs", System.currentTimeMillis() - startedAt);
        return result;
    }

    // ==================== 合规预审 ====================

    /**
     * 提交前合规预审：规则 + 模型双层校验，把问题在提交前暴露出来，减少被驳回的次数。
     * 规则层（ruleIssues）先跑：必填缺失、时间倒挂、金额异常这些硬伤不依赖模型也能查；
     * 模型层再补充语义问题（事由是否含糊、是否超出制度额度等）。
     * passed 的判定：没有 high 级问题，且模型没有明确给出 passed=false。
     */
    public Map<String, Object> precheck(Long userId, Map<String, Object> params) {
        // 权限码 ai:form:precheck：预审只读表单、不落库，因此用独立的预审权限而不是提交流程的 process:create
        permissionGuard.require(userId, "ai:form:precheck");

        String processType = text(params == null ? null : params.get("processType"));
        Object formRaw = params == null ? null : params.get("form");
        if (processType.isBlank()) throw new BusinessException("流程类型不能为空");
        Map<String, Object> form = toStringMap(formRaw);
        if (form.isEmpty()) throw new BusinessException("待检查的表单内容为空");

        Map<String, String> schema = FORM_SCHEMA.getOrDefault(processType, Map.of());
        String typeName = typeName(processType);

        // 规则先跑一遍：必填缺失是硬伤，不依赖模型
        List<Map<String, Object>> issues = new ArrayList<>();
        issues.addAll(ruleIssues(processType, form));

        String system = "你是企业OA系统的合规审核助手。请检查一份申请表单是否存在违规或不合规风险，"
                + "只站在审批人角度给出客观问题，不要替申请人美化。"
                + "只输出JSON本身，不要解释，不要使用代码块标记。";
        LocalDate today = LocalDate.now();
        String user = "今天日期：" + today + "（" + weekName(today) + "）。\n"
                + "流程类型：" + typeName + "（" + processType + "）\n"
                + "字段含义：" + (schema.isEmpty() ? "（该类型暂无字段说明）" : schemaText(schema)) + "\n"  // 有字段说明就列出，没有则明确告知"暂无"，避免模型自行猜字段
                + "表单内容：" + JSON.toJSONString(form) + "\n"
                + "请输出JSON：{\"issues\":[{\"level\":\"high|medium|low\",\"field\":\"字段名\",\"message\":\"问题说明\",\"suggestion\":\"修改建议\"}],"  // 每条问题四个展示位：级别/字段/说明/建议
                + "\"summary\":\"一句话结论\",\"passed\":true}";  // summary 是结论、passed 是模型自己的总体判断

        long startedAt = System.currentTimeMillis();
        String raw = completionService.complete(system, user);
        JSONObject parsed = parseObject(raw);
        issues.addAll(toIssueList(parsed.get("issues")));

        // 判定口径：没有 high 级问题才算通过；模型明确返回 passed=false 时只能把结论改严，不能翻成通过
        boolean passed = issues.stream().noneMatch(i -> "high".equals(String.valueOf(i.get("level"))));
        Boolean modelPassed = parsed.getBoolean("passed");
        if (Boolean.FALSE.equals(modelPassed) && passed) passed = false;


        // 返回结构：processType 供前端回显；passed 是总体结论；issues 汇总规则+模型问题；
        // summary 是模型给出的一句话结论；durationMs 是本次预审耗时
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("processType", processType);
        result.put("passed", passed);
        result.put("issues", issues);
        result.put("summary", textOrEmpty(parsed.get("summary")));
        result.put("durationMs", System.currentTimeMillis() - startedAt);
        return result;
    }

    /** 支持的流程类型列表（含中文名、可填字段及其中文标签），供前端下拉与字段说明展示 */
    public List<Map<String, Object>> supportedTypes() {
        List<Map<String, Object>> list = new ArrayList<>();
        // 每个元素是前端下拉的一项：processType 是编码，typeName 是中文名，
        // fields 是该类型可填字段（按 schema 声明顺序），fieldLabels 是字段中文标签
        FORM_SCHEMA.forEach((type, schema) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("processType", type);
            m.put("typeName", typeName(type));
            m.put("fields", List.copyOf(schema.keySet()));
            m.put("fieldLabels", labelsOf(schema));
            list.add(m);
        });
        return list;
    }

    /** 按 schema 顺序取出当前流程类型的字段中文标签，前端「识别结果」表格直接渲染 */
    private static Map<String, String> labelsOf(Map<String, String> schema) {
        // 按 schema 的 key 顺序生成标签；FIELD_LABELS 里漏配的字段直接用英文字段名兜底，不会显示空白
        Map<String, String> labels = new LinkedHashMap<>();
        schema.keySet().forEach(key -> labels.put(key, FIELD_LABELS.getOrDefault(key, key)));
        return labels;
    }

    /** missing 里模型常直接写英文字段名，统一换成中文标签，前端「待补充」提示不再冒英文 */
    private static List<String> humanizeMissing(List<String> missing) {
        List<String> out = new ArrayList<>();
        // FIELD_LABELS 的 key 是英文字段名，逐个替换成中文；模型直接写中文时替换不命中，原样保留
        for (String item : missing) {
            String value = item == null ? "" : item;
            // entrySet() 把 Map 变成可遍历的键值对集合：getKey() 是英文字段名，getValue() 是中文名
            for (Map.Entry<String, String> entry : FIELD_LABELS.entrySet()) {
                value = value.replace(entry.getKey(), entry.getValue());
            }
            out.add(value);
        }
        return out;
    }

    // 规则校验

    /**
     * 规则层校验：按流程类型取必填字段清单，再叠加时间倒挂、金额合理性两条通用规则。
     * 问题都标 source=rule，与模型给出的 source=ai 区分，前端可以分开展示。
     */
    private List<Map<String, Object>> ruleIssues(String processType, Map<String, Object> form) {
        List<Map<String, Object>> issues = new ArrayList<>();
        // 必填清单：Map 的键是字段名（与表单字段同名），值是中文标签（直接拼进提示文案）；
        // 每个 case 只列真正影响审批的字段，default 兜住未登记的类型，至少要求用户填事由
        Map<String, String> required = switch (processType) {
            case "holiday" -> Map.of("holidayType", "请假类型", "startTime", "开始时间", "endTime", "结束时间", "reason", "请假事由");
            case "bursement" -> Map.of("totalMoney", "报销金额", "reason", "报销事由");
            case "evection" -> Map.of("destination", "出差地点", "startTime", "开始时间", "endTime", "结束时间", "reason", "出差事由");
            case "overtime" -> Map.of("startTime", "开始时间", "endTime", "结束时间", "reason", "加班事由");
            case "resign" -> Map.of("reason", "离职原因");
            case "regular" -> Map.of("reason", "转正申请说明");
            default -> Map.of("reason", "事由说明");
        };
        // 逐项查必填：null、空白串、字面量 "0"（前端数字框未填时常见的默认值）都算没填，记 high 级问题
        required.forEach((field, label) -> {
            Object v = form.get(field);
            if (v == null || String.valueOf(v).isBlank() || "0".equals(String.valueOf(v))) {
                issues.add(issue("high", field, "缺少必填项：" + label, "请补充" + label));
            }
        });

        // 时间倒挂
        Object start = form.get("startTime");
        Object end = form.get("endTime");
        if (start != null && end != null) {
            String s = String.valueOf(start).trim();
            String e = String.valueOf(end).trim();
            // 时间是定长的 yyyy-MM-dd HH:mm:ss，字典序等价于时间序，直接 compareTo 即可判断倒挂
            if (!s.isBlank() && !e.isBlank() && s.compareTo(e) > 0) {
                issues.add(issue("high", "endTime", "结束时间早于开始时间", "请检查时间区间"));
            }
        }

        // 金额合理性
        Object money = form.get("totalMoney");
        if (money != null) {
            double value = toDouble(money);
            if (value < 0) {
                issues.add(issue("high", "totalMoney", "报销金额为负数", "请填写正确的金额"));
            } else if (value > 100000) {
                // 10 万元是公司报销制度里"需更高层级审批并附合同"的分界线，超过只提示不拦截
                issues.add(issue("medium", "totalMoney", "单笔金额超过10万元，通常需要更高层级审批与合同附件", "请确认金额并补充附件"));
            }
        }
        return issues;
    }

    /** 组装一条校验问题：level 决定前端颜色（high 红 / medium 橙 / low 灰），source 标记来自规则还是模型 */
    private Map<String, Object> issue(String level, String field, String message, String suggestion) {
        // 键 level/field/message/suggestion 是前端问题列表的四个展示位，source=rule 表示来自规则层
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("level", level);
        m.put("field", field);
        m.put("message", message);
        m.put("suggestion", suggestion);
        m.put("source", "rule");
        return m;
    }

    // ==================== 解析与工具 ====================

    /**
     * 解析模型返回的 JSON：先截取首尾大括号之间的内容（模型常带解释或 ``` 代码块），
     * 再交给 fastjson 解析；失败时把原始输出截断后回传给前端，方便排查是哪一步出的问题。
     */
    private JSONObject parseObject(String raw) {
        if (raw == null || raw.isBlank()) throw new BusinessException("模型未返回任何内容");
        // 取最外层第一个 { 和最后一个 }：即使 JSON 内部还有嵌套对象，也不会被截断
        String json = raw.trim();
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start >= 0 && end > start) json = json.substring(start, end + 1);
        try {
            JSONObject obj = JSON.parseObject(json);
            if (obj == null) throw new BusinessException("解析结果为空");
            return obj;
        } catch (Exception e) {
            // 日志留 300 字、回给前端 120 字：足够定位是哪一步出的问题，又不会把超长原文灌进响应
            log.warn("AI 表单结果不是合法 JSON：{}", raw.length() > 300 ? raw.substring(0, 300) : raw);
            throw new BusinessException("AI 返回内容无法解析，请重试。原始输出："
                    + (raw.length() > 120 ? raw.substring(0, 120) + "…" : raw));
        }
    }

    /**
     * 字段白名单过滤：只保留 schema 里声明过的字段。
     * 一是防止模型塞入未知键污染表单，二是对象/数组类型的值直接丢弃（表单只接受标量）。
     */
    private Map<String, Object> filterFields(JSONObject fields, Map<String, String> schema) {
        // 按 schema 的声明顺序遍历（LinkedHashMap 保证顺序），只收白名单字段，前端表格列序稳定
        Map<String, Object> out = new LinkedHashMap<>();
        if (fields == null) return out;
        for (String key : schema.keySet()) {
            Object v = fields.get(key);
            if (v == null) continue;
            // 对象/数组是模型塞进来的嵌套结构，表单只接受标量，直接跳过而不是转成字符串
            if (v instanceof JSONArray || v instanceof JSONObject) continue;
            out.put(key, v);
        }
        return out;
    }


    /**
     * 把模型返回的问题数组转成标准结构。
     * level 非法值统一降级为 low（宁可提示弱一点，也不要因为脏值让前端渲染崩）；
     * message 为空的问题直接丢弃，避免出现空白条目。
     */
    private List<Map<String, Object>> toIssueList(Object raw) {
        List<Map<String, Object>> list = new ArrayList<>();
        // instanceof 模式匹配：类型不符（模型回的是字符串或对象）直接返回空列表，符合时顺便得到 arr 变量
        if (!(raw instanceof JSONArray arr)) return list;
        for (int i = 0; i < arr.size(); i++) {
            Object item = arr.get(i);
            if (!(item instanceof JSONObject o)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            // field/suggestion 缺失时补空串，前端不用再做 null 判断；source=ai 与规则问题区分来源
            String level = textOrEmpty(o.get("level")).toLowerCase();
            if (!level.equals("high") && !level.equals("medium") && !level.equals("low")) level = "low";
            m.put("level", level);
            m.put("field", textOrEmpty(o.get("field")));
            m.put("message", textOrEmpty(o.get("message")));
            m.put("suggestion", textOrEmpty(o.get("suggestion")));
            m.put("source", "ai");
            String msg = textOrEmpty(o.get("message"));
            if (!msg.isBlank()) list.add(m);
        }
        return list;
    }

    /** 把模型的 missing 数组转成字符串列表，空白项跳过 */
    private List<String> toStringList(Object raw) {
        // 只接受 JSON 数组；模型给字符串或对象时返回空列表，避免强转抛异常
        List<String> out = new ArrayList<>();
        if (!(raw instanceof JSONArray arr)) return out;
        for (int i = 0; i < arr.size(); i++) {
            String s = textOrEmpty(arr.get(i));
            if (!s.isBlank()) out.add(s);
        }
        return out;
    }


    /** 把字段定义拼成"- 字段名：说明"的多行文本，直接嵌进提示词里给模型看 */
    private String schemaText(Map<String, String> schema) {
        StringBuilder sb = new StringBuilder();
        schema.forEach((k, v) -> sb.append("- ").append(k).append("：").append(v).append('\n'));
        return sb.toString();
    }


    /** 把前端传来的表单统一转成 Map：同时兼容 fastjson 的 JSONObject 与普通 Map */
    private Map<String, Object> toStringMap(Object raw) {
        // 键统一转字符串：JSON 的键理论上是字符串，但前端传来的普通 Map 可能带非字符串键
        Map<String, Object> out = new LinkedHashMap<>();
        if (raw instanceof JSONObject o) {
            o.forEach((k, v) -> out.put(String.valueOf(k), v));
        } else if (raw instanceof Map<?, ?> m) {
            m.forEach((k, v) -> out.put(String.valueOf(k), v));
        }
        return out;
    }

    /** 宽松转 double：转不了返回 0，金额校验里 0 不会触发任何告警 */
    private double toDouble(Object v) {
        try {
            return Double.parseDouble(String.valueOf(v).trim());
        } catch (Exception e) {
            return 0D;
        }
    }

    /** 入参取值：null 转空串并去空格，后续统一用 isBlank 判断是否缺失 */
    private String text(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    /** 出参取值：同 text，单独命名以区分"从模型结果里读值"的场景 */
    private String textOrEmpty(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }


    /** 流程类型编码 → 中文名，用于提示词和前端展示 */
    private String typeName(String processType) {
        // 编码与流程定义表一致；新增流程类型时在这里补中文名，漏补则回退显示编码而不是空白
        return switch (processType) {
            case "holiday" -> "请假申请";
            case "bursement" -> "费用报销";
            case "evection" -> "出差申请";
            case "overtime" -> "加班申请";
            case "regular" -> "转正申请";
            case "resign" -> "离职申请";
            case "attendance_patch" -> "考勤补卡";
            case "meeting_room" -> "会议室预约";
            case "office_supplies" -> "办公用品领用";
            default -> processType;
        };
    }

    /** 相对日期区间："下周X到Y"这类第二个星期省略周前缀的写法要先于单个星期处理 */
    private static final Pattern WEEK_RANGE = Pattern.compile(
            "(下下下周|下下周|下周|本周|这周|上上周|上周|周|星期|礼拜)?([一二三四五六日天])\\s*(?:到|至|~|-|—)\\s*(?:周|星期|礼拜)?([一二三四五六日天])");
    /** 单个相对星期：下周三、星期五、这周日 */
    private static final Pattern WEEKDAY = Pattern.compile(
            "(下下下周|下下周|下下星期|下星期|下周|本星期|本周|这周|这个周|上星期|上周|星期|礼拜|周)([一二三四五六日天])");
    /** 三日后、3天之后 */
    private static final Pattern DAYS_LATER = Pattern.compile("([0-9一二三四五六七八九十两]+)天(?:之)?后");
    /** 10月21日到23日、十月二十一号到二十三号（第二段省略了"月"） */
    private static final Pattern MONTH_RANGE = Pattern.compile(
            "([0-9一二三四五六七八九十两]+)月([0-9一二三四五六七八九十两]+)[日号]\\s*(?:到|至|~|-|—)\\s*"
                    + "(?:([0-9一二三四五六七八九十两]+)月)?([0-9一二三四五六七八九十两]+)[日号]");
    /** 10月21日、十月二十一号 */
    private static final Pattern MONTH_DAY = Pattern.compile("([0-9一二三四五六七八九十两]+)月([0-9一二三四五六七八九十两]+)[日号]");

    /**
     * 把描述里的中文相对日期就地换算成 yyyy-MM-dd 后再交给模型。
     *
     * <p>模型的日期心算不可靠（实测"下周三"会算错一天、还会用训练期的年份当今天），
     * 所以换算放在服务端做，模型只负责照抄。</p>
     */
    private String resolveRelativeDates(String text, LocalDate today) {
        if (text == null || text.isBlank()) return text;
        LocalDate monday = mondayOf(today);
        // 替换顺序必须从长到短：先"大后天"再"后天"，否则"大后天"会先被"后天"替换掉，留下一个孤立的"大"字
        String out = text
                .replace("大后天", today.plusDays(3).toString())   // 大后天 = 今天 + 3 天
                .replace("后天", today.plusDays(2).toString())     // 后天 = 今天 + 2 天
                .replace("明天", today.plusDays(1).toString())     // 明天 = 今天 + 1 天
                .replace("明日", today.plusDays(1).toString())     // 明日 = 明天的书面写法，同 +1 天
                .replace("今天", today.toString())                 // 今天 = 当天，直接换成日期
                .replace("今日", today.toString());                // 今日 = 今天的书面写法
        out = replaceByPattern(out, WEEK_RANGE, m -> {
            // 区间写法必须先于单个星期处理：先把"下周X到Y"整体换成起止日期，避免后半段被 WEEKDAY 单独替换
            // 正则分组：group(1)=周前缀（可空）、group(2)=起始星期字、group(3)=结束星期字
            int weekdayFrom = weekdayOf(m.group(2));
            LocalDate first = monday.plusWeeks(weekOffset(m.group(1))).plusDays(weekdayFrom - 1L);
            if (isBareWeek(m.group(1)) && first.isBefore(today)) first = first.plusWeeks(1);  // 裸周（只说"周三"）算出的日期已过去，就顺延到下一周
            // 区间末尾沿用一个周偏移，"下周三到周五"里的"周五"属于同一周
            LocalDate second = first.plusDays(weekdayOf(m.group(3)) - weekdayFrom);
            if (second.isBefore(first)) second = second.plusWeeks(1);
            return first + "到" + second;
        });
        out = replaceByPattern(out, WEEKDAY, m -> {
            LocalDate target = monday.plusWeeks(weekOffset(m.group(1))).plusDays(weekdayOf(m.group(2)) - 1L);
            if (isBareWeek(m.group(1)) && target.isBefore(today)) target = target.plusWeeks(1);  // 裸周且日期已过，同样顺延到下一周
            return target.toString();
        });
        out = replaceByPattern(out, DAYS_LATER, m -> {
            // 中文数字先转整数；识别不了（如"若干天后"）就原样保留，交给模型自己理解
            Integer days = cnNumber(m.group(1));
            return days == null ? m.group() : today.plusDays(days).toString();
        });
        out = replaceByPattern(out, MONTH_RANGE, m -> {
            // 第二段可以省略月份（"10月21日到23日"），省略时沿用前一段的月份
            // 正则分组：group(1)=月、group(2)=日、group(3)=第二段的月（可空）、group(4)=第二段的日
            Integer monthFrom = cnNumber(m.group(1));
            String first = monthDay(monthFrom, cnNumber(m.group(2)), today);
            Integer monthTo = m.group(3) == null ? monthFrom : cnNumber(m.group(3));
            String second = monthDay(monthTo, cnNumber(m.group(4)), today);
            return first == null || second == null ? m.group() : first + "到" + second;
        });
        out = replaceByPattern(out, MONTH_DAY, m -> {
            // 单个日期放最后处理：区间已在上一步整体替换，这里只会命中剩下的"10月21日"
            String resolved = monthDay(cnNumber(m.group(1)), cnNumber(m.group(2)), today);
            return resolved == null ? m.group() : resolved;
        });
        return out;
    }

    /** 解析"M月D日"，今年的日期已过则取下一年 */
    private String monthDay(Integer month, Integer dayOfMonth, LocalDate today) {
        // 月份/日期越界（如"13月""32日"）或该年没有这天（2月30日）时返回 null，调用方保留原话
        if (month == null || dayOfMonth == null || month < 1 || month > 12 || dayOfMonth < 1 || dayOfMonth > 31) {
            return null;
        }
        LocalDate target;
        try {
            target = LocalDate.of(today.getYear(), month, dayOfMonth);
        } catch (Exception e) {
            return null;
        }
        // 用户省略年份时默认指最近一次：年底说"1月5日"应落到明年初，而不是今年的过去日期
        return (target.isBefore(today) ? target.plusYears(1) : target).toString();
    }

    /**
     * 起止日期都在时按"含首尾"确定天数，不交给模型算。
     * 例外：描述里出现"半天""小时"说明不是整天请假，这时尊重模型给出的结果。
     * 返回 null 表示不覆盖模型值。
     */
    private Double inclusiveDays(Map<String, Object> fields, Map<String, String> schema, String description) {
        if (!schema.containsKey("days")) return null;
        if (description.contains("半天") || description.contains("小时")) return null;
        LocalDate start = parseDate(fields.get("startTime"));
        LocalDate end = parseDate(fields.get("endTime"));
        if (start == null || end == null || end.isBefore(start)) return null;
        // 含首尾：10-21 到 10-23 是 3 天，差值要 +1；倒挂和半天的情况已在上面挡掉
        return (double) (end.toEpochDay() - start.toEpochDay() + 1);
    }

    /** 从"yyyy-MM-dd HH:mm:ss"里截取前 10 位解析成日期；格式不符返回 null，由调用方跳过天数计算 */
    private LocalDate parseDate(Object value) {
        // 取前 10 位即可同时兼容"yyyy-MM-dd HH:mm:ss"和纯日期"yyyy-MM-dd"
        String s = text(value);
        if (s.length() < 10) return null;
        try {
            return LocalDate.parse(s.substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }

    /** 周前缀 → 相对本周的周偏移：下下下周=3、下下周=2、下周=1、上周=-1，无前缀=0 */
    private int weekOffset(String prefix) {
        // 必须先判断更长的前缀：startsWith("下") 对"下下周"也成立，顺序反了会把所有写法都算成 1 周
        if (prefix == null) return 0;
        if (prefix.startsWith("下下下")) return 3;
        if (prefix.startsWith("下下")) return 2;
        if (prefix.startsWith("下")) return 1;
        if (prefix.startsWith("上上")) return -2;
        if (prefix.startsWith("上")) return -1;
        return 0;
    }

    /**
     * 判断是否是"裸周"写法（只说"周三"没带本周/下周）。
     * 这种情况如果算出的日期已经过去，要自动顺延到下一周，符合人的口语理解。
     */
    private boolean isBareWeek(String prefix) {
        return prefix == null || "周".equals(prefix) || "星期".equals(prefix) || "礼拜".equals(prefix);
    }

    /** 中文星期字 → 数字（周一=1 ... 周日/周天=7） */
    private int weekdayOf(String ch) {
        // default 覆盖"日""天"：口语里周日/周天都指一周最后一天（ISO 的 7）
        return switch (ch) {
            case "一" -> 1;
            case "二" -> 2;
            case "三" -> 3;
            case "四" -> 4;
            case "五" -> 5;
            case "六" -> 6;
            default -> 7; // 日、天
        };
    }

    /** 取所在周的周一（作为"本周三""下周五"这类相对日期的计算基准） */
    private LocalDate mondayOf(LocalDate date) {
        return date.minusDays(date.getDayOfWeek().getValue() - 1L);
    }

    /**
     * 中文数字转整数，支持"二十一""两"这类写法。
     * 算法：遇"十"把已累积的数乘以 10（"十"单独出现时按 1*10 处理），其余位直接累加。
     */
    private Integer cnNumber(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return null;
        // 纯阿拉伯数字直接转，省去逐字解析；中文写法再走下面循环（"两"按 2 处理）
        if (value.matches("\\d+")) return Integer.parseInt(value);
        // Map.of 一次构造不可变的映射：键是中文数字字符，值是阿拉伯数值（口语里的"两"就是 2）
        Map<Character, Integer> digits = Map.of('一', 1, '二', 2, '两', 2, '三', 3, '四', 4,
                '五', 5, '六', 6, '七', 7, '八', 8, '九', 9);
        int number = 0;
        for (char c : value.toCharArray()) {
            if (c == '十') {
                // "十"表示进位：单独一个"十"按 10，"二十"是 2*10，"二十一"再在后面累加 1
                number = (number == 0 ? 1 : number) * 10;
                continue;
            }
            Integer digit = digits.get(c);
            if (digit == null) return null;
            number += digit;
        }
        return number;
    }

    /** 用正则批量替换文本片段，Matcher.quoteReplacement 防止替换内容里的 $ \ 被当成正则反向引用 */
    private String replaceByPattern(String input, Pattern pattern, Function<Matcher, String> replacer) {
        Matcher matcher = pattern.matcher(input);
        StringBuilder sb = new StringBuilder();
        // 逐段替换：appendReplacement 保留上一处匹配到本处之间的原文，未匹配的尾部由 appendTail 补回
        while (matcher.find()) {
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacer.apply(matcher)));
        }
        return matcher.appendTail(sb).toString();
    }

    /** 相对日期的换算基准：把"本周三、下周五"这类说法变成查表，避免小模型自行推算错位 */
    private String dateContext(LocalDate today) {
        LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1L);
        String[] weekLabel = {"本周", "下周", "下下周", "下下下周"};
        // 对照表只列本周到"下下下周"共 4 周：更远的日期口语里很少出现，列多了只会挤占提示词
        StringBuilder sb = new StringBuilder();
        sb.append("今天是 ").append(today).append("（").append(weekName(today)).append("），")
                .append("明天是 ").append(today.plusDays(1)).append("，后天是 ").append(today.plusDays(2)).append("。\n")
                .append("日期对照表（遇到本周X、下周X、上周X、X天后、X月X日时必须查表取值，不要自行推算）：\n");
        for (int w = 0; w < weekLabel.length; w++) {
            sb.append(weekLabel[w]).append("：");
            for (int d = 0; d < 7; d++) {
                LocalDate day = monday.plusWeeks(w).plusDays(d);
                sb.append(weekName(day)).append(' ').append(day).append(d == 6 ? "\n" : "，");
            }
        }
        return sb.toString();
    }

    /** 星期中文名，供模型换算"下周X"这类相对日期 */
    private String weekName(LocalDate date) {
        // 与 weekdayOf 的默认分支保持一致：周日统一写"周日"，不混用"周天"
        return switch (date.getDayOfWeek()) {
            case MONDAY -> "周一";
            case TUESDAY -> "周二";
            case WEDNESDAY -> "周三";
            case THURSDAY -> "周四";
            case FRIDAY -> "周五";
            case SATURDAY -> "周六";
            case SUNDAY -> "周日";
        };
    }

    /**
     * 各流程类型可填字段定义表：key 是流程类型编码，value 是"字段名 → 字段说明"。
     * 这份定义同时用于三处：拼提示词、做字段白名单过滤、前端下拉展示，改这里就能扩展新类型。
     */
    private static Map<String, Map<String, String>> formSchema() {
        // 用 LinkedHashMap 保证顺序：这个顺序就是前端下拉里流程类型的展示顺序，也是 supportedTypes 的返回顺序
        Map<String, Map<String, String>> all = new LinkedHashMap<>();

        // 请假：holidayType 是固定七选一，提示词里直接列出候选值，避免模型自造假期类型
        Map<String, String> holiday = new LinkedHashMap<>();
        holiday.put("holidayType", "请假类型，必须从这七个值里选一个：事假、病假、年假、婚假、产假、陪产假、调休");
        holiday.put("startTime", "开始时间，yyyy-MM-dd HH:mm:ss");
        holiday.put("endTime", "结束时间，yyyy-MM-dd HH:mm:ss");
        holiday.put("days", "请假天数，数字");
        holiday.put("contactPhone", "联系电话，系统自动填充当前用户手机号，无需输出");
        holiday.put("reason", "请假事由，把用户描述润色扩写成完整规范的一段话，写明请假事项、原因与安排，不要照抄几个字的短语，也不要带\"请假事由：\"这类字段名前缀");
        all.put("holiday", holiday);

        // 报销：字段最少，只要金额、事由和标题，方便模型从一句话里稳定抽取
        Map<String, String> bursement = new LinkedHashMap<>();
        bursement.put("totalMoney", "报销总金额，数字，单位元");
        bursement.put("reason", "报销事由");
        bursement.put("subject", "报销标题");
        all.put("bursement", bursement);

        // 出差：时间按"出发/返回"命名，天数同样由服务端按含首尾计算
        Map<String, String> evection = new LinkedHashMap<>();
        evection.put("destination", "出差目的地");
        evection.put("startTime", "出发时间，yyyy-MM-dd HH:mm:ss");
        evection.put("endTime", "返回时间，yyyy-MM-dd HH:mm:ss");
        evection.put("days", "出差天数，数字");
        evection.put("totalMoney", "预计费用，数字，单位元");
        evection.put("reason", "出差事由");
        all.put("evection", evection);

        // 加班：按小时计，不套用请假的天数规则；overtimeType 给出三种常见口径供模型选
        Map<String, String> overtime = new LinkedHashMap<>();
        overtime.put("overtimeType", "加班类型，如工作日加班/休息日加班/节假日加班");
        overtime.put("startTime", "加班开始时间，yyyy-MM-dd HH:mm:ss");
        overtime.put("endTime", "加班结束时间，yyyy-MM-dd HH:mm:ss");
        overtime.put("hours", "加班小时数，数字");
        overtime.put("reason", "加班事由");
        all.put("overtime", overtime);

        // 转正：只需一段工作总结式说明，其他信息由人事档案带出
        Map<String, String> regular = new LinkedHashMap<>();
        regular.put("reason", "转正申请说明，含试用期工作总结");
        all.put("regular", regular);

        // 离职：结束时间指预计离职日期，只需要到天，不要求具体时刻
        Map<String, String> resign = new LinkedHashMap<>();
        resign.put("reason", "离职原因");
        resign.put("endTime", "预计离职日期，yyyy-MM-dd");
        all.put("resign", resign);

        // 补卡：日期+时段（上班卡/下班卡）就能定位漏卡，原因必填
        Map<String, String> patch = new LinkedHashMap<>();
        patch.put("patchDate", "补卡日期，yyyy-MM-dd");
        patch.put("patchSlot", "补卡时段，如上班卡/下班卡");
        patch.put("reason", "补卡原因");
        all.put("attendance_patch", patch);

        // 会议室：主题、房间、起止时间；时间冲突由会议服务再校验，这里只负责填写
        Map<String, String> meeting = new LinkedHashMap<>();
        meeting.put("meetingRoom", "会议室名称");
        meeting.put("startTime", "开始时间，yyyy-MM-dd HH:mm:ss");
        meeting.put("endTime", "结束时间，yyyy-MM-dd HH:mm:ss");
        meeting.put("meetingTheme", "会议主题");
        all.put("meeting_room", meeting);

        // 办公用品：物品名+数量+用途，数量后端还会按库存再核一次
        Map<String, String> supplies = new LinkedHashMap<>();
        supplies.put("supplyName", "物品名称");
        supplies.put("supplyQuantity", "领用数量，数字");
        supplies.put("reason", "领用用途");
        all.put("office_supplies", supplies);

        return all;
    }

    /**
     * 请假类型兜底表：只在模型把 holidayType 留空时启用。
     *
     * <p>取值必须与前端下拉一致（事假/病假/年假/婚假/产假/陪产假/调休），
     * 顺序即优先级，"陪产假"要排在"产假"前面，否则"陪产"会被"产假"吃掉。</p>
     */
    private static Map<String, List<String>> holidayTypeKeywords() {
        Map<String, List<String>> all = new LinkedHashMap<>();
        // "陪产假"三个字里含"产假"，所以陪产必须排最前，否则整句会被判成产假
        all.put("陪产假", List.of("陪产"));
        // 产假关键词额外覆盖"生育""待产"这类没有直接写"产假"的说法
        all.put("产假", List.of("产假", "生育", "待产"));
        // 病假关键词最具体，要排在年假/事假前，避免"生病住院"被"休假"这类宽词误伤
        all.put("病假", List.of("病假", "生病", "看病", "就医", "住院", "感冒", "发烧", "身体不适",
                "不舒服", "手术", "头疼", "头痛", "牙疼", "扭伤", "骨折"));
        all.put("婚假", List.of("婚假", "结婚", "领证", "登记结婚"));
        all.put("调休", List.of("调休", "补休"));
        all.put("年假", List.of("年假", "带薪假", "休假", "旅游", "旅行", "出去玩"));
        // 事假放最后：它兜底所有个人事务，关键词最宽，放前面会抢走其他类型的匹配
        all.put("事假", List.of("事假", "培训", "学习", "考试", "办事", "私事", "家事", "家里有事",
                "搬家", "陪家人", "接送", "参加"));
        return all;
    }

    /**
     * 清掉被当成字段值的提示语（"缺少事由""未知"等）。
     * 这些词落进表单会被用户误提交，字段留空即可，提示信息由 missing 和 note 承担。
     */
    private void dropPlaceholderValues(Map<String, Object> fields) {
        fields.entrySet().removeIf(e -> e.getValue() instanceof String
                && PLACEHOLDER_VALUES.contains(text(e.getValue())));
    }

    /**
     * 模型偶尔把字段名当前缀写进值里（如"请假事由：去医院"），这里统一剥掉。
     * 正则结构：可选业务词（请假/报销/出差…）+ 事由类词（事由/原因/说明/理由/标题）+ 中英文冒号，冒号前的内容整体丢弃。
     */
    private static final Pattern LABEL_PREFIX = Pattern.compile(
            "^[\\s　]*(?:请假|报销|出差|加班|离职|转正|补卡|领用|申请)?[\\s　]*"
                    + "(?:事由|原因|说明|理由|标题)[\\s　]*[:：][\\s　]*");

    /** 批量剥离所有字符串字段的字段名前缀（如"请假事由：去医院"→"去医院"） */
    private void stripLabelPrefixes(Map<String, Object> fields) {
        fields.replaceAll((key, value) -> value instanceof String s ? stripLabelPrefix(s) : value);  // 三元：字符串才剥前缀，其他类型原样保留
    }

    /** 循环剥离字段名前缀，处理"事由：请假事由：xxx"这种被套了两层的脏值 */
    private String stripLabelPrefix(String value) {
        String out = value.trim();
        // 前缀可能被套两层（"事由：请假事由：xxx"），循环剥干净
        while (true) {
            Matcher matcher = LABEL_PREFIX.matcher(out);
            if (!matcher.find()) return out;
            out = out.substring(matcher.end()).trim();
        }
    }

    /** 当前用户档案手机号：优先 user_mobile，其次 user_tel，都没有返回空串（前端留给用户手填） */
    private String userMobile(Long userId) {
        try {
            // COALESCE(NULLIF(...))：空串视同没有，依次回退 user_mobile → user_tel → 空串；? 是 userId
            String mobile = jdbcTemplate.query(
                    "SELECT COALESCE(NULLIF(user_mobile, ''), NULLIF(user_tel, ''), '') "
                            + "FROM aoa_user WHERE user_id = ?",
                    rs -> rs.next() ? rs.getString(1) : "", userId);
            return mobile == null ? "" : mobile.trim();
        } catch (Exception exception) {
            log.warn("AI 填单读取用户手机号失败 userId={}", userId, exception);
            // 查库失败只记日志并返回空串，填单流程继续，手机号留给用户手填
            return "";
        }
    }

    /** 从描述里推断请假类型，判断不出返回空串 */
    private String inferHolidayType(String description) {
        if (description == null || description.isBlank()) return "";
        // 按 HOLIDAY_TYPE_KEYWORDS 的插入顺序遍历（即优先级），第一个命中的关键词直接定类型
        for (Map.Entry<String, List<String>> entry : HOLIDAY_TYPE_KEYWORDS.entrySet()) {
            for (String keyword : entry.getValue()) {
                if (description.contains(keyword)) return entry.getKey();
            }
        }
        return "";
    }

    /**
     * 分类型的补充识别规则。
     *
     * <p>这类规则不写进字段说明——字段说明里并列的词很容易被模型当成候选值原样填回来
     * （实测{"holidayType":"培训/学习/考试/办事"}），所以单独成句放在用户消息里。</p>
     */
    private String extraRules(String processType) {
        // 目前只有请假需要额外规则；其他类型的字段说明已经够明确，返回空串不污染提示词
        if (!"holiday".equals(processType)) return "";
        return "请假类型必须按事由判断，不要因为描述里没出现\"事假\"两个字就留空："
                + "生病、看病、住院、身体不适填病假；结婚、领证填婚假（参加别人的婚礼不适用婚假，填事假）；"
                + "年假、休假、旅游填年假；生育、待产填产假；陪产填陪产假；调休、补休填调休；"
                + "培训、学习、考试、办事、私事、家里有事等个人事务一律填事假；"
                + "完全看不出事由才留空并写进missing。\n";
    }
}