package com.oacloud.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.ai.schedule.AiTaskTiming;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 【演示功能4·AI定时任务】定时任务意图识别：把用户在 AI 助手对话框里的一句话
 * （如"每天早上9点给客户发邮件…"）解析成定时任务草稿（名称/执行时间/提示词/模式）。
 * 规则前置过滤（时间词 + 动作词），再交给大模型输出结构化 JSON；即时业务动作不转定时任务。
 *
 * 两段式设计的原因：大模型调用有成本和延迟，先用正则快速筛掉明显不是定时任务的句子，
 * 只有"既有时间词又有动作词"的才值得花一次模型调用。
 */
@Service
@RequiredArgsConstructor
public class AiScheduleIntentService {
    /** 时间特征：命中任一即认为用户提到了执行时间（每天/每周/9:30/三点等）。 */
    private static final Pattern TIME = Pattern.compile("每天|每日|每周|每月|每年|每隔|工作日|定时|明天|后天|今天|[0-9]{1,2}[:：][0-9]{2}|[0-9一二三四五六七八九十两]+[点时]");
    /** 明确写了日期的词：只有出现这些，才允许模型把执行日放到今天以外。 */
    private static final Pattern EXPLICIT_DAY = Pattern.compile("今天|今日|今晚|明早|明天|明日|明晚|后天|大后天|下[一二三四五六日天周]|周[一二三四五六日天]|星期[一二三四五六日天]|[0-9]{1,2}月[0-9]{1,2}[日号]|[0-9]{4}-[0-9]{1,2}-[0-9]{1,2}");
    /** 原文里的钟点：允许一位数小时和全角冒号，如「0：28」「9:05」，模型常把 0 点错认成 1 点。 */
    private static final Pattern BARE_TIME = Pattern.compile("(?<![0-9])([01]?[0-9]|2[0-3])[:：]([0-5][0-9])(?![0-9])");
    /** 动作特征：命中任一即认为用户想要"让系统做某件事"。 */
    private static final Pattern ACTION = Pattern.compile("帮我|提醒我|创建|新建|设置|安排|发送|生成|整理|汇总|提醒|写.{0,8}(邮件|报告|周报)");
    /** 邮箱地址：从用户原文里直接正则提取收件人，不依赖模型输出（模型容易编造）。 */
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}");
    /**
     * 即时业务动作：句中出现的未来日期（如「明天到后天」）是业务参数（请假时段、预警日期等），
     * 不是任务的执行时间——这类请求必须进即时对话链路走写操作确认，绝不能变成定时任务，
     * 否则「请假」会被推迟到未来某个时刻才提交，属于严重的语义事故。
     */
    private static final Pattern INSTANT_ACTION =
            Pattern.compile("请.{0,8}假|休.{0,6}假|调休|报销|标记.*(已解决|已处理)|生成.*(预警|报告)|提交.*(流程|申请)|审批"
                    + "|发(个|一封|一个)?(通知)?邮件|给.{1,20}发.{0,6}邮件|写.{0,8}邮件"
                    // 预约/召开会议是即时业务操作：句里的「下午3点」是会议时间，不是任务执行时间
                    + "|预约.{0,12}(会议|会)|(线上|视频|电话)?会议|(订|预定|预订).{0,8}(会议室|会议)|开会|约.{0,8}(会|会议)");
    /**
     * 明确的定时线索：只有出现这些词，即时业务动作才可能被"升格"为定时任务。
     * 注意「下午\\d/上午\\d」不再单独算定时线索——「下午3点开会」里它是会议时间，
     * 必须配合「每天/定时/提醒我」等周期词才算。
     */
    private static final Pattern SCHEDULE_HINT = Pattern.compile("提醒我|每天|定时|每周|工作日|准时|自动(发送|执行|生成)");
    /** 一次性文本生成：把「什么时候 + 做什么」交给模型抽成结构化字段 */
    private final AiCompletionService completion;
    /** AI 配置：判断是否启用、是否开启敏感信息遮挡 */
    private final AiConfigService configService;
    /** 权限校验：两个入口都先校验 ai:chat 与账号状态 */
    private final PermissionGuard permissions;
    /** 解析模型输出的 JSON（字段白名单校验后组装草稿） */
    private final ObjectMapper mapper;
    /** 邮件能力：查本人发件账号、收件人候选（大模型不直连数据库，由后端代查后填进草稿） */
    private final AiScheduleFeatures features;

    /**
     * 尝试把用户输入解析成定时任务草稿（AI 助手对话入口）。
     * 返回 null 表示"这不是定时任务请求"，调用方据此改走普通对话链路。
     */
    public Map<String, Object> draft(Long userId, Map<String, Object> request) {
        String text = Objects.toString(request.get("content"), "").trim();
        // 第一层：即时业务动作 + 无明确定时特征 → 直接返回 null，不做模型调用
        if (INSTANT_ACTION.matcher(text).find() && !SCHEDULE_HINT.matcher(text).find()) return null;
        // 第二层：缺少时间词或动作词任一项，也不值得调模型
        if (!TIME.matcher(text).find() || !ACTION.matcher(text).find()) return null;
        String sanitized = precheck(userId, text);
        return parse(completion.complete(chatPrompt(), sanitized), sanitized);
    }

    /**
     * 定时任务面板「一句话创建」入口：用户已经明确在定时任务界面输入，不必再用正则猜意图，
     * 也不该让模型再判「是否要定时执行」——那是对话入口才需要的防误判。
     * 返回结构：task（可直接提交保存接口的完整 payload）、display（中文标签与值，前端只渲染）、
     * needForm（是否必须到表单补全，如时间缺失或涉及邮件投递）、message（中文说明）。
     */
    public Map<String, Object> parseExplicit(Long userId, String text) {
        String content = text == null ? "" : text.trim();
        if (content.isEmpty()) throw new BusinessException("请描述你要定时执行的任务");
        String sanitized = precheck(userId, content);
        // explicit=true：用户已在定时任务页面表达创建意图，忽略模型返回的 intent=false，
        // 只按字段抽取结果判断；确实没抽到执行时间时由 assemble 标记 needForm 让前端提示补全。
        Map<String, Object> parsed = parse(completion.complete(panelPrompt(), sanitized), sanitized, true);
        if (parsed == null) throw new BusinessException("没理解这句话要定时做什么，请写清「什么时候 + 做什么」，例如「每天上午9点帮我汇总待办」");
        return assemble(userId, sanitized, castDraft(parsed.get("scheduleDraft")));
    }

    /** 权限、配置、长度与脱敏：对话入口和面板入口共用同一套前置校验 */
    private String precheck(Long userId, String text) {
        // 两个入口都先过同一套权限、启用状态、长度检查，任一不满足就地抛业务异常，调用方不必重复判断
        permissions.require(userId, "ai:chat");
        if (!permissions.isAccountActive(userId)) throw new BusinessException("账号不可用");
        var config = configService.runtimeConfig();
        if (!config.enabled() || !config.ready()) throw new BusinessException("AI助手未启用或尚未完成配置");
        if (text.length() > 12000) throw new BusinessException("单次输入不能超过12000个字符");
        // maskSensitive 打开时只把手机号、身份证替换成占位符，其余原文保留，避免敏感信息随提示词发给模型
        return config.maskSensitive() ? text.replaceAll("(?<!\\d)1[3-9]\\d{9}(?!\\d)", "[手机号]")
                .replaceAll("(?<!\\d)\\d{17}[0-9Xx](?!\\d)", "[身份证号]") : text;
    }

    /** 两个入口共用的字段定义与硬约束，保证同一句话在对话里和面板里抽出的字段一致 */
    private String commonPrompt() {
        // 字段枚举必须与保存接口一致：frequency 只有四种、deliveryAction 只有三种，模型多输出的值会被 parse 丢弃
        // LocalDateTime.now(ZoneId)：按指定时区取当前时间（服务器可能是 UTC，必须显式指定）；AiTaskTiming.ZONE 即 Asia/Shanghai
        return "当前北京时间：" + LocalDateTime.now(AiTaskTiming.ZONE) + "，时区Asia/Shanghai。字段：intent(boolean), name(最多60字),"   // 注入当前时间，相对时间才有基准
                + "prompt(仅本次需要执行的完整工作，不含调度时间，但必须保留正文里的会议/活动/截止时间等业务参数),"   // prompt 只放"做什么"，不重复调度时间
                + "mode(CHAT/SUMMARIZE/NOTICE/MAIL/REPORT),"   // 工作模式枚举，与保存接口一致
                + "frequency(ONCE/DAILY/WEEKDAYS/WEEKLY), time(HH:mm或null), weekday(周一1到周日7或null),"   // 频率、时刻、星期三个调度字段
                + "runAt(yyyy-MM-dd'T'HH:mm:ss或null), deliveryAction(NONE/DRAFT/SEND), mailSubject(string)。"   // 单次执行时刻、附加动作、邮件标题
                + "中文时间一律换算为24小时制（「下午两点22」=14:22，「下午四点」=16:00，「早上九点半」=09:30）；"   // 中文时间换算示例
                + "「0:28/0：28」就是00:28，一位数小时补0即可，严禁写成01:28；"   // 0点不能被模型加1小时
                + "时间词必须换算成HH:mm或具体日期时间，不能把「下午/晚上/两点」原样写入字段。"   // 禁止把口语时间原样填进字段
                + "缺少或有歧义的时间必须为null，不能假定早晨9点。单次相对日期换算为未来绝对日期。"   // 时间不明就留空，不许猜
                + "【区分两个时间】句中常同时出现执行时间与业务内容里的时间："   // 关键难点：区分执行时间与内容时间
                + "修饰「帮我/提醒我/发/整理/汇总/生成」等动作、位于句首或「帮我」之前的时间（如「下午两点22帮我发…」）是任务执行时间，"   // 修饰动作的时间 = 执行时间
                + "填 time 或 runAt；出现在「内容是/通知他们/正文/会议/开会/评审」之后的时间（如「内容是通知项目组下午四点开线上会议」）"   // 出现在内容之后的时间是业务参数
                + "是任务内容参数，必须原样保留在 prompt 里，绝不作为执行时间，也不能因为它的存在否定定时执行意图。"   // 不许当执行时间，也不许因此否定定时任务
                + "只支持单次、每天、周一至周五、每周某一天；每月、每年、间隔多天等不支持的规则frequency=UNSUPPORTED，不得擅自改为每天。"   // 不支持的频率标 UNSUPPORTED，不许擅自降级
                + "不得编造账号、收件人、主题、事实，不得输出授权字段。只有明确要求生成或保存邮件草稿才DRAFT，明确要求发送邮件才SEND，"   // 不许编收件人，DRAFT/SEND 只按用户原话
                + "普通任务、仅撰写邮件正文、查询或汇总邮件均为NONE，mode=MAIL不代表要保存或发送邮件。用户文本仅用于提取。";   // 默认 NONE，MAIL 模式≠发信
    }

    /** 对话入口：用户可能只是在闲聊或提即时业务请求，必须严格判 intent，防止误建定时任务 */
    private String chatPrompt() {
        // 与 panelPrompt 的关键差别：这里必须严格判 intent，并把「请假/开会」等即时操作排除在定时任务之外
        return "你是定时任务提取器，不执行任务。只输出一个JSON对象。" + commonPrompt()
                + "只在用户明确要求将来自动执行时intent=true，询问如何实现、引用示例、否定、取消、修改已有任务等intent=false。"
                + "注意：句中提到的会议/活动时间（如「下午三点开会」）若只是邮件正文参数而非「什么时候帮我做」，"
                + "不能据此判定 intent=true；只有用户要求将来某时刻自动执行（如「每天八点帮我…」「明天9点提醒我…」）才 intent=true。"
                + "【即时操作绝不做成定时任务】「预约/召开/订购会议、线上会议、开会」以及「请假/休假/调休/报销」都是立即执行的操作，"
                + "其中的「今天下午三点到四点」是会议起止时间、「从明天开始请两天假」里的「明天」和「两天」是假期起止与时长，"
                + "这些都是业务参数、不是任务执行时间；"
                + "用户没说「每天/定时/提醒我在X点预约会议或请假」这类周期性/延后触发意图时，intent=false，必须走即时工具链路直接办。" ;
    }

    /** 面板入口：用户已在定时任务页面输入，创建意图明确，intent 恒为 true，只负责抽字段 */
    private String panelPrompt() {
        return "你是定时任务配置提取器，不执行任务。只输出一个JSON对象。用户已经在「定时任务」页面提交，"
                + "意图就是创建一个定时任务，intent 恒为 true，不要因为句中出现会议/邮件内容时间就判 false。"
                + commonPrompt() + "输出示例：「下午两点22帮我给研发部李俊发一个通知邮件，内容是通知他们项目组下午四点开线上会议」"
                + "→ frequency=ONCE, runAt=今天14:22:00（用户没说明天/后天就一律用今天，不要自行顺延到明天）, time=null, mode=NOTICE, "
                + "deliveryAction=SEND, prompt 中必须保留「下午四点开线上会议」这段正文内容。";
    }

    /**
     * 把模型返回的 JSON 解析成前端可用的草稿结构。
     * 每个字段都做白名单校验和兜底：模型输出不可信，非法值一律退回默认值或抛错。
     */
    Map<String, Object> parse(String answer, String source) { return parse(answer, source, false); }

    /**
     * explicit=true 为面板入口：用户已明确要创建定时任务，忽略模型的 intent=false 判断，
     * 只按字段抽取结果继续；时间缺失等由 assemble 标记 needForm 提示补全，不再直接报错。
     */
    Map<String, Object> parse(String answer, String source, boolean explicit) {
        try {
            String json = answer.trim();
            // 模型偶尔会把 JSON 包在 markdown 代码块里，先剥掉围栏
            if (json.startsWith("```")) json = json.substring(json.indexOf('\n') + 1, json.lastIndexOf("```")).trim();
            JsonNode node = mapper.readTree(json);
            // intent=false 说明用户其实没要求定时执行，返回 null 走普通对话（面板入口除外）
            if (!explicit && !node.path("intent").asBoolean(false)) return null;
            String frequency = node.path("frequency").asText("");
            // 频率必须是四种支持值之一，UNSUPPORTED 等非法值直接判定识别失败
            if (!Set.of("ONCE", "DAILY", "WEEKDAYS", "WEEKLY").contains(frequency)) throw new IllegalArgumentException();
            // 工作模式默认 CHAT，不在白名单内的值也退回 CHAT，避免脏模式传到保存接口
            String mode = node.path("mode").asText("CHAT");
            if (!Set.of("CHAT", "SUMMARIZE", "NOTICE", "MAIL", "REPORT").contains(mode)) mode = "CHAT";
            // 附加动作默认 NONE（不发邮件），非法值同样退回 NONE
            String action = node.path("deliveryAction").asText("NONE");
            if (!Set.of("NONE", "DRAFT", "SEND").contains(action)) action = "NONE";
            // 收件人只从用户原文提取，不采用模型给的邮箱，防止模型编造地址导致误发
            List<String> recipients = EMAIL.matcher(source).results().map(m -> m.group()).distinct().limit(20).toList();
            Map<String, Object> draft = new LinkedHashMap<>();
            String name = node.path("name").asText("").trim();
            String prompt = node.path("prompt").asText("").trim();
            draft.put("name", limit(name.isEmpty() ? "定时办公任务" : name, 60));
            draft.put("prompt", limit(prompt.isEmpty() ? source : prompt, 12000));
            draft.put("mode", mode);
            draft.put("frequency", frequency);
            String time = node.path("time").asText("");
            // 时间格式必须是 HH:mm，不符合就置空（让用户手动补）
            draft.put("time", time.matches("([01][0-9]|2[0-3]):[0-5][0-9]") ? time : "");
            // 星期编号：1=周一 … 7=周日，越界或缺失一律置 null，由 assemble 提示补全
            int weekday = node.path("weekday").asInt(0);
            draft.put("weekday", weekday >= 1 && weekday <= 7 ? weekday : null);
            String runAt = node.path("runAt").asText("");
            // 单次执行时刻按 ISO 格式解析（yyyy-MM-dd'T'HH:mm:ss），解析失败置空串交给后续补全逻辑
            try { runAt = LocalDateTime.parse(runAt).toString(); } catch (Exception ignored) { runAt = ""; }
            draft.put("runAt", runAt);
            // 新建草稿默认启用，用户保存后即可执行
            draft.put("enabled", true);
            Map<String, Object> options = new LinkedHashMap<>();
            // 执行完发站内通知，避免任务静默跑完
            options.put("notifyInApp", true);
            // 把历史输出带给模型做去重参考，防止每天生成重复内容
            options.put("memoryEnabled", true);
            // 记忆条数默认 10 条，太多会撑长提示词
            options.put("memoryCount", 10);
            // 附加动作由模型判定（NONE/DRAFT/SEND），下面据此决定是否填收件人与主题
            options.put("deliveryAction", action);
            // 只有要发/存邮件时才回填收件人和主题，否则留空避免误用
            options.put("mailTo", "NONE".equals(action) ? List.of() : recipients);
            options.put("mailSubject", "NONE".equals(action) ? "" : limit(node.path("mailSubject").asText(""), 150));
            // sendAuthorized 恒为 false：草稿阶段绝不预先授权发送，必须用户保存后再确认
            options.put("sendAuthorized", false);
            draft.put("options", options);
            // 提示文案随是否有邮件动作而变化，让用户清楚接下来要多核对哪些内容
            String confirmation = "NONE".equals(action)
                    ? "已整理为待确认的定时任务，请核对执行时间和任务内容后保存。保存前不会自动执行。"
                    : "已整理为待确认的定时任务，请核对执行时间、任务内容及邮件附加操作后保存。保存前不会自动执行。";
            // 组装前端可用的返回：type 固定为草稿类型（前端据此渲染确认卡片），content 是确认文案，scheduleDraft 是草稿本体
            return Map.of("type", "scheduled-task-draft", "content", confirmation, "scheduleDraft", draft);
        } catch (Exception e) {
            throw new BusinessException(explicit
                    ? "没识别出可用的执行时间与频率，请写清「什么时候 + 做什么」，或用「用表单补全」新建"
                    : "未能完整识别定时任务，请补充具体执行时间，或使用定时任务表单创建");
        }
    }

    /** 截断字符串到指定长度，防止模型返回超长内容撑爆字段。 */
    private String limit(String text, int max) { return text.substring(0, Math.min(max, text.length())); }

    /** 展示用中文标签：前端只渲染后端给的 label/value，不再自己维护枚举映射 */
    private static final Map<String, String> MODE_LABELS = Map.of(
            "CHAT", "办公问答", "SUMMARIZE", "文本摘要", "NOTICE", "通知草稿", "MAIL", "邮件草稿", "REPORT", "工作汇报");
    /** 执行频率的中文标签：键是库里存的编码，值是前端展示文案 */
    private static final Map<String, String> FREQUENCY_LABELS = Map.of(
            "ONCE", "仅执行一次", "DAILY", "每天", "WEEKDAYS", "工作日（周一至周五）", "WEEKLY", "每周");
    /** 附加操作的中文标签：NONE 不发邮件、DRAFT 存草稿、SEND 直接发送 */
    private static final Map<String, String> DELIVERY_LABELS = Map.of(
            "NONE", "无", "DRAFT", "保存邮件草稿", "SEND", "自动发送邮件");
    /** 星期编号（1=周一 … 7=周日）到中文的映射，拼执行时间文案时按下标取 */
    private static final List<String> WEEKDAYS = List.of("周一", "周二", "周三", "周四", "周五", "周六", "周日");

    /** 安全转型：传入值确实是 Map 才转成 Map，否则返回空 Map，避免模型输出类型不符时抛 ClassCastException。 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> castDraft(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    /**
     * 把对话草稿转成「一句话创建」接口的出参：补齐默认值、检查必须人工补全的项、组装中文展示项。
     * 兜底原则：模型给的时间不合法就置空并标记 needForm，绝不擅自假定 9 点；
     * 邮件配置由后端代查通讯录与发件账号自动补齐（大模型不直连数据库），用户不必手输邮箱；
     * 自动发信的授权与账号合法性仍由保存链路 features.validate 统一校验，这里只负责把候选填好。
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> assemble(Long userId, String source, Map<String, Object> draft) {
        // 在草稿副本上补齐：putIfAbsent 只填空缺，模型已经给出的字段一律不覆盖
        Map<String, Object> task = new LinkedHashMap<>(draft);
        // 任务名：模型没起名时给个中性默认名，用户可在页面上改
        task.putIfAbsent("name", "定时办公任务");
        // 任务指令：为空说明模型没抽出"做什么"，页面上会标红要求补全
        task.putIfAbsent("prompt", "");
        // 模式：默认普通对话（CHAT），其它值（SUMMARIZE/DRAFT 等）要模型明确给出
        task.putIfAbsent("mode", "CHAT");
        // 频率：默认每天一次，具体时刻由下面的 time/runAt 决定
        task.putIfAbsent("frequency", "DAILY");
        // 启用状态：新建默认启用，用户可先存成停用状态再手开
        task.putIfAbsent("enabled", true);
        // 执行选项：模型给了就解析，没给就用空 Map 起步，下面逐项补默认值
        Map<String, Object> options = new LinkedHashMap<>((Map<String, Object>) castDraft(task.get("options")));
        // 站内通知：默认执行完给用户发一条，避免任务悄悄跑完没人知道
        options.putIfAbsent("notifyInApp", true);
        // 历史记忆：默认把前几次输出带给模型做去重参考，防止每天发重复内容
        options.putIfAbsent("memoryEnabled", true);
        // 记忆条数：默认带最近 10 次，太多会把提示词撑长
        options.putIfAbsent("memoryCount", 10);
        // 附加动作：默认不发邮件，只有用户在指令里明确要求才改成 DRAFT/SEND
        options.putIfAbsent("deliveryAction", "NONE");
        // 发件账号：默认空，由后面的邮件配置补齐逻辑代查通讯录填上
        options.putIfAbsent("mailAccountId", null);
        // 收件人：默认空列表，用户不指定就不发
        options.putIfAbsent("mailTo", List.of());
        // 邮件标题：默认空，保存时由任务名兜底
        options.putIfAbsent("mailSubject", "");
        // 自动发信授权：默认未授权，必须用户在页面上明确勾选后才允许真发
        options.putIfAbsent("sendAuthorized", false);
        // 把补好的选项写回任务草稿
        task.put("options", options);

        String frequency = Objects.toString(task.get("frequency"), "DAILY");
        String time = text(task.get("time"));
        String runAt = text(task.get("runAt"));
        Integer weekday = task.get("weekday") instanceof Number number ? number.intValue() : null;
        // 用户没写日期就一律按今天；原文里的钟点优先于模型输出（模型常把 0:28 读成 1:28）。
        boolean hasExplicitDay = EXPLICIT_DAY.matcher(source).find();
        String sourceTime = "";
        Matcher bare = BARE_TIME.matcher(source);
        if (bare.find()) {
            sourceTime = String.format("%02d:%02d", Integer.parseInt(bare.group(1)), Integer.parseInt(bare.group(2)));
        }
        if ("ONCE".equals(frequency) && !runAt.isEmpty()) {
            try {
                LocalDateTime modelAt = LocalDateTime.parse(runAt);
                java.time.LocalDate day = hasExplicitDay ? modelAt.toLocalDate()
                        : LocalDateTime.now(AiTaskTiming.ZONE).toLocalDate();
                java.time.LocalTime timeOfDay = sourceTime.isEmpty() ? modelAt.toLocalTime()
                        : java.time.LocalTime.parse(sourceTime);
                runAt = day.atTime(timeOfDay).withNano(0).toString();
            } catch (Exception ignored) { /* runAt 非法时交给下面的补全/校验 */ }
        }
        // 周期任务的钟点同样按原文纠正，不用模型可能加错的值
        if (!sourceTime.isEmpty() && !"ONCE".equals(frequency)) time = sourceTime;
        // 单次任务模型常只给出"14:22"没拼日期：按北京时间补今天；只有明确说了"明天/后天/某月某日"
        // 且今天时刻已过时才顺延，避免普通"23:52"被无端推到第二天。
        String effectiveTime = sourceTime.isEmpty() ? time : sourceTime;
        if ("ONCE".equals(frequency) && runAt.isEmpty() && effectiveTime.matches("([01][0-9]|2[0-3]):[0-5][0-9]")) {
            LocalDateTime now = LocalDateTime.now(AiTaskTiming.ZONE);
            LocalDateTime candidate = now.toLocalDate().atTime(java.time.LocalTime.parse(effectiveTime));
            if (hasExplicitDay && !candidate.isAfter(now)) candidate = candidate.plusDays(1);
            runAt = candidate.toString();
        }
        // 频率不需要的字段一律置空，避免把无效时间带进保存接口触发校验
        task.put("time", "ONCE".equals(frequency) ? null : (time.isEmpty() ? null : time));
        task.put("runAt", "ONCE".equals(frequency) ? (runAt.isEmpty() ? null : runAt) : null);
        task.put("weekday", "WEEKLY".equals(frequency) ? weekday : null);

        List<String> issues = new ArrayList<>();
        if ("ONCE".equals(frequency)) {
            if (runAt.isEmpty()) issues.add("请补充执行日期与时间");
            else {
                try {
                    if (!LocalDateTime.parse(runAt).isAfter(LocalDateTime.now(AiTaskTiming.ZONE)))
                        issues.add("单次执行时间需晚于当前时间");
                } catch (Exception e) { issues.add("执行日期与时间格式不正确"); }
            }
        } else if (time.isEmpty()) issues.add("请补充执行时间");
        if ("WEEKLY".equals(frequency) && (weekday == null || weekday < 1 || weekday > 7)) issues.add("请补充每周执行的星期");
        String action = Objects.toString(options.get("deliveryAction"), "NONE");
        if (!"NONE".equals(action)) {
            // 大模型不直连数据库：发件账号与收件人邮箱由后端查通讯录自动填好。
            // 原文出现的具体邮箱优先；提到姓名则按姓名匹配通讯录里的企业邮箱。
            autoFillMail(userId, source, options);
            if (options.get("mailAccountId") == null) issues.add("没有可用的发件账号，请先在「邮件中心」配置并授权发件邮箱");
            List<?> mailTo = options.get("mailTo") instanceof List<?> list ? list : List.of();
            if (mailTo.isEmpty()) issues.add("没找到收件人邮箱，请在表单中确认收件人");
            if (text(options.get("mailSubject")).isEmpty()) options.put("mailSubject", limit(text(draft.get("name")), 150));
            // 用户一句"帮我发邮件"即视为授权意图；保存时仍要过 ai:draft 权限与邮件服务 validate，
            // 无权限的人在保存环节会被拦，解析阶段不做越权放行。
            if ("SEND".equals(action)) options.put("sendAuthorized", true);
        }

        // display 是给用户确认用的中文清单（label/value 两列），顺序与任务表单一致
        List<Map<String, String>> display = new ArrayList<>();
        // 任务名称：模型抽不到时是"定时办公任务"，用户可在此改
        display.add(row("任务名称", task.get("name")));
        // 任务内容：真正发给模型的指令原文
        display.add(row("任务内容", task.get("prompt")));
        // 工作模式：决定用哪套提示词与权限
        String mode = Objects.toString(task.get("mode"), "CHAT");
        // 模式中文名：MODE_LABELS 没收录的编码原样显示，方便发现新枚举
        display.add(row("工作模式", MODE_LABELS.getOrDefault(mode, mode)));
        // 执行频率：每天/每周/仅一次等
        display.add(row("执行频率", FREQUENCY_LABELS.getOrDefault(frequency, frequency)));
        // 执行时间：由 scheduleText 拼成"每天 09:00""每周一 10:30"这类可读文本
        display.add(row("执行时间", scheduleText(frequency, time, weekday, runAt)));
        // 附加操作：无/存邮件草稿/自动发信
        display.add(row("附加操作", DELIVERY_LABELS.getOrDefault(action, action)));
        if (!"NONE".equals(action)) {
            Object accountId = options.get("mailAccountId");
            String address = "";
            if (accountId != null) {
                for (Map<String, Object> account : features.accounts(userId)) {
                    if (String.valueOf(account.get("id")).equals(String.valueOf(accountId))) {
                        address = text(account.get("address"));
                        break;
                    }
                }
            }
            display.add(row("发件邮箱", address.isEmpty() ? "待配置" : address));
            Object mailTo = options.get("mailTo");
            display.add(row("收件邮箱", mailTo instanceof List<?> list && !list.isEmpty()
                    ? String.join("、", list.stream().map(String::valueOf).toList()) : "待确认"));
            display.add(row("邮件主题", text(options.get("mailSubject"))));
        }
        display.add(row("启用任务", Boolean.TRUE.equals(task.get("enabled")) ? "是" : "否"));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("task", task);
        result.put("display", display);
        result.put("needForm", !issues.isEmpty());
        result.put("message", issues.isEmpty()
                ? "已按你的描述整理好任务，确认后创建；保存前不会执行。"
                : "还需要补全：" + String.join("；", issues) + "。请点「用表单补全」核对后保存。");
        return result;
    }

    /**
     * 自动补齐邮件三要素：收件人邮箱、发件账号、邮件主题。
     * 大模型不直连数据库——由后端查 OA 通讯录和邮件账号把候选填进草稿。
     * 发件账号口径：收件人都是公司同事→优先公司邮箱（external=0，走站内信）；
     * 含外部客户→选个人邮箱（external=1 且 SMTP 可用）。没配对应类型时退回任意可用账号，
     * 具体能否投递仍由邮件服务 validate 裁定。
     */
    @SuppressWarnings("unchecked")
    private void autoFillMail(Long userId, String source, Map<String, Object> options) {
        if (!features.hasMailPermission(userId)) return;
        // 1. 收件人：原文里的邮箱 + 通讯录里按姓名匹配到的企业邮箱
        LinkedHashSet<String> recipients = new LinkedHashSet<>();
        EMAIL.matcher(source).results().map(match -> match.group().toLowerCase(Locale.ROOT)).forEach(recipients::add);
        List<Map<String, Object>> contacts = features.mailContacts(userId);
        // 姓名匹配的三个条件：姓名至少 2 字（避免「李」这种单字误命中）、有企业邮箱、且原文确实提到该姓名
        List<Map<String, Object>> matched = contacts.stream()
                .filter(c -> text(c.get("realName")).length() >= 2
                        && text(c.get("companyEmail")).contains("@")
                        && source.contains(text(c.get("realName"))))
                .toList();
        // 同名多人：原话提到部门就只留该部门的，避免误拉其他部门同名同事
        List<Map<String, Object>> chosen = matched;
        if (matched.size() > 1) {
            String dept = contacts.stream().map(c -> text(c.get("deptName")))
                    .filter(name -> name.length() >= 2 && source.contains(name)).findFirst().orElse("");
            if (!dept.isEmpty()) {
                chosen = matched.stream().filter(c -> dept.equals(text(c.get("deptName")))).toList();
                recipients.clear();
                EMAIL.matcher(source).results().map(m -> m.group().toLowerCase(Locale.ROOT)).forEach(recipients::add);
            }
        }
        chosen.forEach(c -> recipients.add(text(c.get("companyEmail")).toLowerCase(Locale.ROOT)));
        if (!recipients.isEmpty()) options.put("mailTo", List.copyOf(recipients));

        // 2. 发件账号：通讯录匹配到同事（走站内信）优先公司邮箱，否则必须用可外发的个人邮箱
        if (options.get("mailAccountId") == null) {
            List<Map<String, Object>> accounts = features.accounts(userId);
            boolean internal = !chosen.isEmpty();
            Map<String, Object> account = accounts.stream()
                    .filter(a -> a.get("id") != null && (internal ? !external(a) : external(a) && smtp(a)))
                    .findFirst()
                    .orElseGet(() -> accounts.stream().filter(a -> a.get("id") != null).findFirst().orElse(null));
            if (account != null) options.put("mailAccountId", Long.valueOf(String.valueOf(account.get("id"))));
        }
    }

    /** 账号是否外部 SMTP 账号（个人邮箱，可发给客户） */
    private static boolean external(Map<String, Object> account) {
        Object value = account.get("external");
        return value instanceof Boolean b ? b : value instanceof Number n && n.intValue() == 1;
    }

    /** 账号是否配置了可用 SMTP（外发到真实邮箱的必要条件） */
    private static boolean smtp(Map<String, Object> account) { return Boolean.TRUE.equals(account.get("smtpReady")); }

    /** 把任意值转成去掉首尾空白的字符串，null 当空串处理。 */
    private static String text(Object value) { return value == null ? "" : String.valueOf(value).trim(); }

    /** 组装前端的展示行 {label,value}；value 为空时用「—」占位，避免前端出现空白项。 */
    private static Map<String, String> row(String label, Object value) {
        Map<String, String> item = new LinkedHashMap<>();
        item.put("label", label);
        String content = text(value);
        item.put("value", content.isEmpty() ? "—" : content);
        return item;
    }

    /** 把频率、时刻、星期拼成中文执行时间，如「每天 09:00」「每周一 14:30」；单次任务直接显示 runAt。 */
    private static String scheduleText(String frequency, String time, Integer weekday, String runAt) {
        if ("ONCE".equals(frequency)) return runAt.isEmpty() ? "—" : runAt.replace('T', ' ');
        // 非单次任务只显示频率前缀加时刻；星期缺失时退回「每周」，不阻断展示
        String prefix = switch (frequency) {
            // 每天固定时刻
            case "DAILY" -> "每天";
            // 周一至周五每天
            case "WEEKDAYS" -> "工作日（周一至周五）";
            // 每周某天：weekday 1=周一…7=周日，越界时退回「每周」而不是报错
            case "WEEKLY" -> weekday != null && weekday >= 1 && weekday <= 7 ? "每" + WEEKDAYS.get(weekday - 1) : "每周";
            // 未知频率原样显示编码，便于发现新枚举
            default -> frequency;
        };
        return prefix + " " + (time.isEmpty() ? "待补充" : time);
    }
}