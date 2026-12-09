package com.oacloud.ai.tool;

import com.alibaba.fastjson2.JSON;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.service.AiProcessBatchService;
import com.oacloud.ai.service.AnomalyDetectService;
import com.oacloud.ai.service.GlobalSearchService;
import com.oacloud.ai.service.MeetingScheduleService;
import com.oacloud.ai.service.ProcessMiningService;
import com.oacloud.ai.service.WorkSummaryService;
import com.oacloud.ai.util.ChineseMeetingTimeParser;
import com.oacloud.common.security.PermissionGuard;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * 工作洞察工具箱：周报汇总、批量预审、空闲排期、流程效率、全局搜索、异常检测。
 *
 * <p>大多数能力是「只读 + 强推理」，可安全挂载到定时任务链路；只有用户明确要求直接预约时
 * 才走 {@link #bookCommonFreeSlot} 创建会议，该工具在定时只读链路中会被禁用。</p>
 *
 * <p>身份由构造器注入，不通过方法参数传入，模型无法指定查别人的数据。</p>
 */
public class WorkInsightTools {

    /** 当前登录人：由服务端注入，所有查询都按他的数据范围裁剪，模型无法指定查别人 */
    private final Long userId;
    /** 周报/工作汇报汇总 */
    private final WorkSummaryService summaries;
    /** 流程批量预审 */
    private final AiProcessBatchService batches;
    /** 会议空闲时段与预约 */
    private final MeetingScheduleService schedules;
    /** 流程效率分析 */
    private final ProcessMiningService mining;
    /** 全站搜索（制度、资料、记录） */
    private final GlobalSearchService search;
    /** 工作异常检测 */
    private final AnomalyDetectService anomalies;
    /** 业务服务内部客户端：补查通讯录、部门成员等基础数据 */
    private final OaInternalClient client;
    /** 权限校验：每个工具在服务内部再校验一次权限码 */
    private final PermissionGuard permissionGuard;
    /** 是否允许写操作：false（定时任务只读链路）时预约会议等工具会被护栏拦下 */
    private final boolean allowWrite;
    /** 写操作确认回调：非 null 时建会不直接落库，先交上层落成待确认动作，等用户点确认再执行 */
    private BiFunction<String, Map<String, Object>, String> confirmation;
    /** 本轮用户原话：模型漏传时间时用它兜底解析中文时段，避免把下午的会约到早上 */
    private String userText;
    /** 本次调用轨迹，与其它工具箱一起合并给前端展示 */
    private final List<Map<String, Object>> trace = new ArrayList<>();

    /** 带秒的时间：会议服务端按 LocalDateTime 解析，提交时必须带秒 */
    private static final DateTimeFormatter SECOND = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 构造器注入当前登录人身份与各下游服务；allowWrite 为 false（定时任务链路）时只允许只读工具。 */
    public WorkInsightTools(Long userId, WorkSummaryService summaries, AiProcessBatchService batches,
                            MeetingScheduleService schedules, ProcessMiningService mining,
                            GlobalSearchService search, AnomalyDetectService anomalies,
                            OaInternalClient client, PermissionGuard permissionGuard, boolean allowWrite) {
        this.userId = userId;
        this.summaries = summaries;
        this.batches = batches;
        this.schedules = schedules;
        this.mining = mining;
        this.search = search;
        this.anomalies = anomalies;
        this.client = client;
        this.permissionGuard = permissionGuard;
        this.allowWrite = allowWrite;
    }

    /**
     * 开启写操作人工确认：传入回调后，预约会议不再直接落库，
     * 而是把「工具名 + 参数」交给上层落成待确认记录，用户点确认后才真正创建。
     */
    public WorkInsightTools confirmWrites(BiFunction<String, Map<String, Object>, String> confirmation) {
        this.confirmation = confirmation;
        return this;
    }

    /** 注入本轮用户原话：模型没传时间时，工具从这里解析「今天下午3点到四点」 */
    public WorkInsightTools userText(String userText) {
        this.userText = userText;
        return this;
    }

    /** 取本次调用的轨迹快照：每条含 name/label/success/durationMs/summary，由上层合并后随回答展示。 */
    public List<Map<String, Object>> getTrace() {
        return List.copyOf(trace);
    }

    /** 统一包装：执行成功与否都留一条轨迹，异常转成文案回给模型，让它能换策略而不是整段崩掉 */
    private String execute(String name, String label, Supplier<String> operation) {
        // 纳秒计时，结束时换算成毫秒写入 durationMs，前端靠它显示每个工具耗时
        long startedAt = System.nanoTime();
        // 先按失败记，只有 operation 正常返回才改成 true，异常路径不会漏记
        boolean success = false;
        String result;
        try {
            result = operation.get();
            success = true;
        } catch (Exception exception) {
            result = "工具执行失败：" + Objects.toString(exception.getMessage(), "服务不可用");
        }
        // 键名与 OaTools/RdmTools 保持一致（name/label/success/durationMs/summary），前端才能合并进同一个 toolCalls 列表
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", name);
        item.put("label", label);
        item.put("success", success);
        item.put("durationMs", (System.nanoTime() - startedAt) / 1_000_000);
        // 三元的两个分支：成功写固定文案（不把整段结果塞进轨迹），失败直接写异常文案
        item.put("summary", success ? "工具已返回结果" : result);
        trace.add(item);
        return result;
    }

    /**
     * 汇总指定周期的工作数据并生成周报正文，返回「标题（统计区间）+ 正文」的文本。
     * 内部调用 WorkSummaryService.generate：模型生成失败时正文降级为模板拼接，仍能返回内容；
     * userId 固定取构造器注入的登录人，模型无法指定查谁。
     */
    @Tool(description = "自动汇总本人本周或本月的工作数据（考勤、任务、流程、会议、审批量）并生成周报正文。"
            + "用户说「写周报」「生成月报」「本周做了什么」时调用，不要自己编造工作内容。"
            + "period 取 THIS_WEEK、LAST_WEEK、THIS_MONTH、LAST_MONTH，用户没说就按 THIS_WEEK。"
            + "返回的 content 就是可直接使用的周报正文。")
    public String generateWeeklyReport(
            @ToolParam(description = "统计周期：THIS_WEEK/LAST_WEEK/THIS_MONTH/LAST_MONTH，默认 THIS_WEEK") String period) {
        return execute("generateWeeklyReport", "汇总工作周报", () -> {
            // 下游返回 title（报表标题）、range（统计区间文案）、content（正文，模型失败时是模板兜底）
            Map<String, Object> result = summaries.generate(userId, period);
            // 拼成「【标题（统计区间）】+ 空行 + 正文」：标题与区间来自下游统计，正文是模型生成或模板兜底
            return "【" + result.get("title") + "（" + result.get("range") + "）】\n\n"
                    + result.get("content");
        });
    }

    /**
     * 批量预审待办：返回整体概况、风险分级计数和逐条建议（含流程信息、规则信号、可直接采用的审批意见）。
     * 内部由 AiProcessBatchService 按规则逐条打分后从高风险到低风险排序，整体转 JSON 文本交给模型复述；
     * 只读本人待办，不落任何审批结果。
     */
    @Tool(description = "批量预审当前用户的待办审批：一次分析多条，给出每条的风险等级、一句话摘要和可直接采用的审批意见，"
            + "按风险从高到低排序。用户说「帮我看看今天的待办」「有哪些要重点关注的审批」时调用。"
            + "只做建议，不执行审批动作。")
    public String batchReviewTodo(
            @ToolParam(description = "最多分析几条，默认10，上限20") Integer limit) {
        // 返回 JSON：overview 整体概况、byLevel 分级计数、items 明细（processId/riskLevel/summary/suggestion）
        // 条数由下游兜底：limit 为空按 10 条、超过 20 条按 20 条截断；items 已按风险从高到低排好
        return execute("batchReviewTodo", "批量预审待办", () -> JSON.toJSONString(batches.batchReview(userId, limit)));
    }

    /**
     * 为单条流程起草审批意见：返回同意与驳回两种措辞、风险等级和审批要点，只出文字不执行审批。
     * 内部复用批量预审同一套规则服务，按 processId 取单条数据；编号不存在或不属于本人时下游报错；
     * 返回 JSON 文本，模型只能转述，不能说「已审批」。
     */
    @Tool(description = "为单条流程起草审批意见，同时给出同意与驳回两种措辞。"
            + "processId 必须来自 queryMyTodoProcesses 或 batchReviewTodo 的真实返回，严禁编造编号。"
            + "只生成文字，不代表已经审批。")
    public String draftApprovalComment(
            @ToolParam(description = "流程编号，必须是真实存在的编号") Long processId) {
        // 返回 JSON 含 approve/reject 两种措辞、riskLevel 与审批要点；processId 非本人待办时下游抛错，由 execute 转成失败文案
        return execute("draftApprovalComment", "起草审批意见",
                () -> JSON.toJSONString(batches.comment(userId, processId)));
    }

    /**
     * 只计算参会人的共同空闲时段，返回最多 5 个候选时段和已占用会议，不创建会议。
     * 内部由 MeetingScheduleService 读会议与会议室占用后做区间求交，按日期从早到晚取前 5 个候选；
     * 返回 JSON 文本，模型只能转述时段，不能说「已预约」。
     */
    @Tool(description = "只查找参会人的共同空闲时间并给出可选会议时段，不创建会议。"
            + "用户只说「什么时候有空」「找段时间」时调用。"
            + "participantIds 必须是真实用户ID（先用 searchContacts 或 searchDeptMembers 查）；"
            + "dateFrom/dateTo 为 yyyy-MM-dd，用户说「下周三」时按今天换算成绝对日期。"
            + "用户明确说「直接帮我约」「预约下来」时改用 bookCommonFreeSlot。")
    public String findCommonFreeSlot(
            @ToolParam(description = "参会人用户ID数组，可空", required = false) List<Long> participantIds,
            @ToolParam(description = "起始日期 yyyy-MM-dd，可空（默认明天）", required = false) String dateFrom,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可空（默认起始日后6天）", required = false) String dateTo,
            @ToolParam(description = "会议时长（分钟），默认60", required = false) Integer durationMinutes,
            @ToolParam(description = "指定会议室编号，可空", required = false) Long roomId) {
        // 时长、日期为空时由排期服务补默认值（60 分钟、明天起 7 天），这里原样透传，不重复校验
        // 下游返回 candidates（候选时段，含 date/startTime/endTime/roomAvailable）与 busyMeetings（占用的会议）
        return execute("findCommonFreeSlot", "查找共同空闲时段",
                () -> JSON.toJSONString(schedules.suggest(userId, participantIds, dateFrom, dateTo, durationMinutes, roomId)));
    }

    /**
     * 预约会议：先确定时段（用户原话里写明的时段优先），核对参会人该时段确实空闲，再走确认闸门。
     * 这是本工具箱唯一的写操作：定时任务链路（allowWrite=false）直接拒绝，并额外校验 meeting:assistant 权限；
     * 回执里的会议编号/会议号来自会议服务真实返回，模型只能据此说「已预约」。
     */
    @Tool(description = "按用户指定的时段预约会议：核对参会人该时段确实空闲后真正创建（线上会议或指定会议室）。"
            + "用户明确说「直接帮我约」「帮我预约下来」「就这个时间帮我建会」时调用；只说「找时间」时仍用 findCommonFreeSlot。"
            + "用户原话里写了时段（如「今天下午3点到4点」「明天上午十点」）时，必须换算成 24 小时制的 "
            + "startTime/endTime（yyyy-MM-dd HH:mm:ss）一并传入，禁止省略，也禁止把「下午3点」原样传进来。"
            + "theme 必须是用户原话里的会议主题；participantIds 必须是真实用户ID。"
            + "只有用户只说「帮我约个时间」、完全没给时段时才省略 startTime/endTime，由工具按共同空闲时段安排。"
            + "roomId 为空时创建线上会议并生成会议号；指定 roomId 时创建线下会议室预约。"
            + "工具返回「待确认…操作编号」时原样转述；只有本工具返回会议编号或会议号后才能告诉用户预约成功。")
    public String bookCommonFreeSlot(
            @ToolParam(description = "会议主题，必须来自用户原话") String theme,
            @ToolParam(description = "参会人用户ID数组，可空", required = false) List<Long> participantIds,
            @ToolParam(description = "起始日期 yyyy-MM-dd，可空（默认明天）", required = false) String dateFrom,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可空（默认起始日后6天）", required = false) String dateTo,
            @ToolParam(description = "会议时长（分钟），默认60", required = false) Integer durationMinutes,
            @ToolParam(description = "会议室编号，可空；为空则创建线上会议", required = false) Long roomId,
            @ToolParam(description = "用户指定的开始时间 yyyy-MM-dd HH:mm 或 yyyy-MM-dd HH:mm:ss，可空", required = false)
            String startTime,
            @ToolParam(description = "用户指定的结束时间，格式同上，可空", required = false) String endTime) {
        return execute("bookCommonFreeSlot", "预约共同空闲会议", () -> {
            // 定时任务等只读链路禁止建会，提示用户回到对话里明确要求预约
            if (!allowWrite) return "当前是定时只读执行，不能创建会议；请在对话中明确要求预约后重试。";
            // 主题为空建出来的会议无法辨认，先拦下而不是用「未命名会议」兜底
            if (theme == null || theme.isBlank()) return "缺少会议主题，请向用户确认会议主题后再预约。";
            // 建会属于写操作，权限与会议模块保持一致；无权限时 require 抛错，由 execute 转成失败文案回给模型
            permissionGuard.require(userId, "meeting:assistant");

            // 时间口径优先级：用户原话解析 > 模型传入参数；两者都没有才退回「第一个候选」。
            // 模型经常只说要预约却漏传时间，若直接取候选就会把「下午3点」的会约成当天最早的空档。
            ChineseMeetingTimeParser.Range said = ChineseMeetingTimeParser.parse(userText, LocalDate.now());
            LocalDateTime wantedStart = null;
            LocalDateTime wantedEnd = null;
            String scanFrom = dateFrom;
            String scanTo = dateTo;
            Integer duration = durationMinutes;
            if (said != null) {
                wantedStart = said.start();
                wantedEnd = said.end();
                // 原话写明日期就只扫那一天：用户要今天下午的会，不能拿别的日子的空档顶替
                scanFrom = said.date().toString();
                scanTo = scanFrom;
                duration = said.minutes();
            } else if (startTime != null && !startTime.isBlank() && endTime != null && !endTime.isBlank()) {
                wantedStart = parseMeetingMoment(startTime);
                wantedEnd = parseMeetingMoment(endTime);
                if (wantedStart == null || wantedEnd == null) {
                    return "无法识别 startTime/endTime 的格式，未创建会议。请按 yyyy-MM-dd HH:mm:ss 传入。";
                }
                scanFrom = wantedStart.toLocalDate().toString();
                scanTo = scanFrom;
                // 按用户给的起止时刻反算会议时长（分钟取整），后续校验与扫候选都用这个时长
                duration = (int) Duration.between(wantedStart, wantedEnd).toMinutes();
            }
            if (wantedStart != null) {
                if (!wantedEnd.isAfter(wantedStart)) return "结束时间必须晚于开始时间，未创建会议。";
                // 约一个已经过去的时刻没有意义：明确告知，而不是照旧建一场没人能参加的会
                if (wantedStart.isBefore(LocalDateTime.now())) {
                    return "所选时间 " + wantedStart.format(SECOND) + " 已经过去，未创建会议。请与用户确认要预约哪一天。";
                }
            }

            // 复用查空闲的同一套规则：只有没给时段时才枚举候选，指定了时段就直接校验那一段
            String start;
            String end;
            if (wantedStart != null) {
                // 用户写明的时段必须真的空闲：不空闲就不建会，绝不静默改到别的时段
                start = wantedStart.format(SECOND);
                end = wantedEnd.format(SECOND);
                Map<String, Object> check = schedules.checkSlot(userId, participantIds, wantedStart, wantedEnd, roomId);
                if (!Boolean.TRUE.equals(check.get("available"))) {
                    return "所选时段 " + start + " 至 " + end + " 与参会人的已有安排冲突，未创建会议。"
                            + conflictText(check) + "请与用户确认改约哪个时段。";
                }
            } else {
                Map<String, Object> suggestion = schedules.suggest(userId, participantIds, scanFrom, scanTo,
                        duration, roomId);
                // instanceof 模式匹配：candidates 绑定为「候选时段」列表；为空说明扫描范围内没有共同空闲窗口
                if (!(suggestion.get("candidates") instanceof List<?> candidates) || candidates.isEmpty()) {
                    return "没有找到所有人共同空闲的时间段，未创建会议。可放宽日期范围或改用更短时长。";
                }
                // 用户确实没给时段：取第一个候选（扫描时已按日期从早到晚），优先读带秒的 start/end
                // 第一个候选必须是 Map 才能按键取值，格式异常就放弃建会，不猜测时间
                if (!(candidates.get(0) instanceof Map<?, ?> slot)) {
                    return "排期结果格式异常，未创建会议。";
                }
                start = Objects.toString(slot.get("start"), "");
                end = Objects.toString(slot.get("end"), "");
                // start/end 是带秒的完整时刻；为空说明下游没给，退回只有分钟的 startTime/endTime 再补秒
                if (start.isBlank() || end.isBlank()) {
                    start = normalizeTime(Objects.toString(slot.get("startTime"), ""));
                    end = normalizeTime(Objects.toString(slot.get("endTime"), ""));
                }
            }

            // 组装会议表单：roomId 为空走线上会议（服务端生成会议号），非空走会议室预约
            Map<String, Object> form = new LinkedHashMap<>();
            if (roomId == null) {
                form.put("meetingMode", "ONLINE");
            } else {
                form.put("roomId", roomId);
            }
            form.put("theme", theme.trim());
            // 其余字段与会议页面表单一致：主持人固定为本人，起止时间统一用带秒的字符串
            form.put("hostUserId", userId);
            form.put("startTime", start);
            form.put("endTime", end);
            // 参会人可空：为空时不写这个键，建会服务按「只有主持人」处理
            if (participantIds != null && !participantIds.isEmpty()) {
                form.put("participantIds", participantIds);
            }

            // 建会与其它写操作一致地走人工确认：动作名沿用建会工具名，用户在卡片上核对参数后才真正落库
            // 动作名按会议形态二选一：roomId 为空走线上会议 createOnlineMeeting，非空走会议室预约 createMeetingReservation
            String action = roomId == null ? "createOnlineMeeting" : "createMeetingReservation";
            // 没有确认链路（非执行链路的普通对话）才直接建会
            if (confirmation == null) return createMeeting(form, roomId);
            // 确认前把权威参数写进回给模型的文案：模型只能照抄这里的时刻，不能自己换算
            // 参会人数用三元兜底：form 里没有 participantIds 键时按 0 人展示，避免文案出现 null
            return "预约参数已确定并送入待确认：主题「" + theme.trim() + "」，时间 " + start + " 至 " + end
                    + "，参会人 " + (form.get("participantIds") instanceof List<?> list ? list.size() : 0) + " 人。"
                    + confirmation.apply(action, form);
        });
    }

    /** 真正创建会议并拼回执：确认后执行，或没有确认链路的普通对话直接执行 */
    private String createMeeting(Map<String, Object> form, Long roomId) {
        // 会议服务字段命名不统一（驼峰与下划线并存），两个键都兼容取值
        Map<String, Object> created = client.createMeeting(userId, form);
        Object meetingId = created.get("meetingId") != null ? created.get("meetingId") : created.get("meeting_id");
        Object meetingNo = created.get("meetingNo") != null ? created.get("meetingNo") : created.get("meeting_no");
        // 回执带上会议编号或会议号，模型只能凭这里真实返回的编号告诉用户「已预约」
        StringBuilder builder = new StringBuilder(roomId == null ? "线上会议创建成功" : "会议室预约创建成功");
        if (meetingNo != null) builder.append("，会议号 ").append(meetingNo);
        if (meetingId != null) builder.append("，会议编号 ").append(meetingId);
        builder.append("，主题：").append(form.get("theme"))
                .append("，时间：").append(form.get("startTime")).append(" 至 ").append(form.get("endTime"))
                .append("，参会人 ").append(form.get("participantIds") instanceof List<?> list ? list.size() : 0)
                .append(" 人。");
        return builder.toString();
    }

    /** 冲突说明：列出与参会人冲突的会议，会议室被占时单独点一句，供模型如实转述 */
    private static String conflictText(Map<String, Object> check) {
        StringBuilder builder = new StringBuilder();
        if (check.get("conflicts") instanceof List<?> conflicts && !conflicts.isEmpty()) {
            List<String> parts = new ArrayList<>();
            for (Object item : conflicts) {
                // 单条冲突不是 Map 就跳过，一条脏数据不影响其它冲突的展示
                if (!(item instanceof Map<?, ?> one)) continue;
                parts.add(Objects.toString(one.get("theme"), "已有会议") + "（"
                        + Objects.toString(one.get("startTime"), "") + " 至 "
                        + Objects.toString(one.get("endTime"), "") + "）");
            }
            if (!parts.isEmpty()) builder.append("冲突会议：").append(String.join("、", parts)).append("；");
        }
        if (Boolean.TRUE.equals(check.get("roomConflict"))) builder.append("该时段会议室已被占用；");
        return builder.toString();
    }

    /** 把 yyyy-MM-dd HH:mm[:ss] 解析成时刻；无法解析返回 null，由调用方提示模型改格式 */
    private static LocalDateTime parseMeetingMoment(String text) {
        String normalized = normalizeTime(text);
        try {
            // LocalDateTime.parse 要求 ISO 的 T 分隔（2026-12-08T15:00:00），先把空格换成 T 再解析
            return LocalDateTime.parse(normalized.replace(' ', 'T'));
        } catch (Exception exception) {
            return null;
        }
    }


    /**
     * 输出流程效率分析文本：最慢节点、高驳回率类型、超期积压及优化动作；无权限时返回提示而不是报错。
     * 内部由 ProcessMiningService 聚合流程实例与节点耗时，文本已按「结论 → 证据 → 建议」排好；
     * 权限在服务内校验，未授权时返回一句说明，模型照实转述。
     */
    @Tool(description = "分析审批流程的运行效率：找出最慢的节点、驳回率高的流程类型、超期积压情况，"
            + "并给出可执行的优化动作。用户问「审批为什么这么慢」「流程哪里卡住了」「流程效率怎么样」时调用。"
            + "需要流程分析权限，无权限会返回明确提示。")
    public String analyzeProcessEfficiency() {
        // 无权限时 mining 返回的是提示文案而不是异常，所以这里仍走成功轨迹，模型按文案解释原因
        return execute("analyzeProcessEfficiency", "分析流程效率", () -> mining.brief(userId));
    }

    /**
     * 全站搜索并按相关度返回前 20 条：逐条给模块、标题、摘要，知识库语义命中的额外标注相似度。
     * 内部由 GlobalSearchService 并发查各模块并统一排序，items 最多 20 条，total 是全部命中数；
     * 返回已编号的纯文本，模型可直接按编号引用。
     */
    @Tool(description = "全站搜索：用同一个关键词搜知识库（制度与审批案例）、公告、任务、流程、会议、文件、笔记，"
            + "按相关度排序返回。知识库额外做语义召回，关键词与原文写法不同也能找到，这类结果标注「语义相似」。"
            + "用户问「之前那份XX在哪」「有没有关于XX的规定/记录」时调用。关键词至少两个字。")
    public String searchEnterprise(
            @ToolParam(description = "搜索关键词，至少两个字") String keyword) {
        return execute("searchEnterprise", "全站搜索", () -> {
            // 返回结构 total 全部命中数、items 前 20 条（moduleName/title/snippet/matchType/similarity），按相关度排序
            // total 是全部命中数，items 只取前 20 条；逐条编号方便模型在回答里指明引用的是哪一条
            Map<String, Object> result = search.search(userId, keyword, 20);
            StringBuilder builder = new StringBuilder("共找到 " + result.get("total") + " 条：\n");
            Object items = result.get("items");
            // instanceof 模式匹配：items 是命中列表，list 是绑定后的变量
            if (items instanceof List<?> list) {
                int index = 1;
                // entry 是这一轮取到的命中项（一条记录转成的 Map）；不是 Map 的脏数据直接跳过
                for (Object entry : list) {
                    if (!(entry instanceof Map<?, ?> item)) continue;
                    builder.append(index++).append(". [").append(item.get("moduleName")).append("] ")
                            .append(item.get("title"));
                    // 标注语义命中：让模型能说清"这条是按意思找到的"，而不是声称标题里含关键词
                    if ("相似".equals(item.get("matchType"))) {
                        builder.append("（语义相似 ").append(item.get("similarity")).append("）");
                    }
                    String snippet = Objects.toString(item.get("snippet"), "");
                    if (!snippet.isBlank()) builder.append(" —— ").append(snippet);
                    builder.append('\n');
                }
            }
            return builder.toString();
        });
    }

    /**
     * 扫描本人近期办公异常，返回 total、byLevel 分级计数和按严重程度排序的明细（含依据与处理建议）。
     * 内部由 AnomalyDetectService 跑重复报销、大额支出、连续迟到等规则，只读本人数据；
     * 返回 JSON 文本，未命中时 items 为空，模型应如实说「未发现异常」。
     */
    @Tool(description = "扫描本人近期的办公异常：重复报销、大额支出、连续迟到、任务逾期、审批积压、频繁请假，"
            + "按严重程度排序并给出处理建议。用户问「我有什么风险」「有没有需要注意的事」时调用。")
    public String detectWorkAnomalies() {
        // 返回 JSON：total 异常条数、byLevel 分级计数、items 明细（type/level/evidence/suggestion）；空列表表示未发现问题
        return execute("detectWorkAnomalies", "扫描办公异常", () -> JSON.toJSONString(anomalies.detect(userId)));
    }

    /** 统一时间格式，方便把用户选中的 09:30 与排期候选精确到秒的时间比较 */
    private static String normalizeTime(String value) {
        // 候选时间统一到 yyyy-MM-dd HH:mm:ss；用户输入常只到分钟（长度 16），补「:00」再比较
        String text = Objects.toString(value, "").trim().replace('T', ' ');
        if (text.length() == 16) return text + ":00";
        return text;
    }
}
