package com.oacloud.ai.tool;

import com.alibaba.fastjson2.JSON;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.config.OaAiProperties;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.time.LocalDate;
import java.util.function.Consumer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;

/**
 * OA 工具箱：AI 可调用的办公能力（Spring AI Function Calling）。
 *
 * <p>设计要点：
 * <ol>
 *   <li><b>不做 Spring Bean</b>：每次对话按当前用户 new 一个实例，
 *       用户身份由构造器传入而非方法参数，模型无法指定查别人的数据。</li>
 *   <li><b>只做数据搬运，不做业务判断</b>：真正的业务规则仍在各业务服务，
 *       这里通过内部接口调用，AI 不绕过任何校验。</li>
 *   <li><b>写操作先校验权限</b>：提交流程校验 {@code process:create}，审批校验 {@code process:review}。</li>
 *   <li><b>全程留痕</b>：每次调用写入 {@link #getTrace()}，返回给前端做「AI 做了什么」可视化。</li>
 * </ol>
 */
@Slf4j
public class OaTools {

    /** 结果里不展示的大字段（表单/附件原始 JSON，塞进提示词纯浪费 token） */
    private static final List<String> SKIP_KEY_PARTS = List.of("json", "attach", "file", "proFile");

    /** 带时分的时间格式，用于流程提交时间、会议时段等展示 */
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /** 只带日期的格式，请假/报销等只要日期的参数用它 */
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    /** 会议服务端 findConflicts/createMeeting 用 LocalDateTime.parse，必须带秒 */
    private static final DateTimeFormatter SECOND = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 业务服务内部客户端：所有工具的取数都走它，AI 不直连业务库 */
    private final OaInternalClient client;
    /** 权限守卫：写操作（提交流程、审批）调用前按权限码校验 */
    private final PermissionGuard permissionGuard;
    /** AI 配置：控制单次返回的条数等工具行为 */
    private final OaAiProperties properties;
    /** 当前登录人：构造器注入，模型无法指定操作他人数据 */
    private final Long userId;
    /** 审计回调：每次工具调用后把轨迹交给上层写 aoa_audit，null 表示不审计 */
    private final Consumer<Map<String, Object>> auditListener;
    /** 本次对话的工具调用轨迹，返回给前端做「AI 做了什么」展示 */
    private final List<Map<String, Object>> trace = new ArrayList<>();
    /** 本轮对话可下发的图表（数据取自接口原始行，不经过模型转述） */
    private final List<Map<String, Object>> charts = new ArrayList<>();
    /** 只读模式开关：定时任务等无人值守场景置 true，写工具一律被护栏拦下 */
    private boolean readOnly;
    /** 写操作确认回调：非 null 时写工具不直接执行，先交给上层落成待确认动作 */
    private BiFunction<String, Map<String, Object>, String> confirmation;
    /** 取消判定：用户点「停止生成」后，下一次工具调用前抛 CancellationException 中断 */
    private BooleanSupplier cancellation = () -> false;
    /** 工具开始执行时的进度回调，用来把中文标签推给前端（默认什么都不做） */
    private Consumer<String> started = label -> {};

    /**
     * 开启写操作人工确认：传入回调后，所有写工具不再直接执行，
     * 而是把「工具名 + 参数」交给回调，由上层（对话服务）落成待确认记录，等用户点确认再真正执行。
     */
    public OaTools confirmWrites(BiFunction<String, Map<String, Object>, String> confirmation) {
        this.confirmation = confirmation;
        return this;
    }

    /** 写操作统一入口：有确认回调就走确认闸门，没有就直接执行 */
    private String write(String name, Map<String, Object> args, Supplier<String> action) {
        return confirmation == null ? action.get() : confirmation.apply(name, args);
    }

    /**
     * 供其它工具箱复用同一确认通道：把写操作交上层落成待确认动作。
     * 没有挂确认回调时返回 null，调用方据此直接执行。
     */
    public String proposeWrite(String name, Map<String, Object> args) {
        return confirmation == null ? null : confirmation.apply(name, args);
    }

    /** 护栏拒绝：预期内的策略拦截（如定时任务只读），不是工具故障，不该拖垮整个任务 */
    public static class GuardReject extends BusinessException {
        public GuardReject(String message) { super(message); }
    }

    /** 切到只读模式（定时任务等无人值守场景用）：写工具一律被护栏拦下 */
    public OaTools readOnly() {
        this.readOnly = true;
        return this;
    }

    /** 注入取消判定：用户点「停止生成」后，下一次工具调用前就会抛出 CancellationException 中断 */
    public OaTools cancelWhen(BooleanSupplier cancellation) {
        this.cancellation = cancellation == null ? () -> false : cancellation;
        return this;
    }

    /** 注入进度回调：每次工具开始执行时把中文标签推给前端，让用户看到"AI 正在做什么" */
    public OaTools onStart(Consumer<String> started) {
        this.started = started;
        return this;
    }

    /** 主动检查是否已被取消（长循环里可主动调用） */
    public void ensureActive() {
        if (cancellation.getAsBoolean()) throw new java.util.concurrent.CancellationException("任务已停止");
    }

    /** 简化构造器：不关心审计的场景直接传 null */
    public OaTools(OaInternalClient client, PermissionGuard permissionGuard,
                   OaAiProperties properties, Long userId) {
        this(client, permissionGuard, properties, userId, null);
    }

    /** 完整构造器：userId 由服务端注入，模型只能以当前登录用户身份操作，无法越权查询他人数据 */
    public OaTools(OaInternalClient client, PermissionGuard permissionGuard,
                   OaAiProperties properties, Long userId,
                   Consumer<Map<String, Object>> auditListener) {
        this.client = client;
        this.permissionGuard = permissionGuard;
        this.properties = properties;
        this.userId = userId;
        this.auditListener = auditListener;
    }

    /** 本次对话实际发生的工具调用，供前端展示执行过程 */
    public List<Map<String, Object>> getTrace() {
        return List.copyOf(trace);
    }

    /** 本次对话可渲染的图表（由接口原始数据推导，最多 2 张） */
    public List<Map<String, Object>> getCharts() {
        return List.copyOf(charts);
    }

    /** 尝试把一批原始行转成图表，转不出来（列不够/非数值）就跳过，最多 2 张
     * <p>spec 结构（前端直接渲染）：柱状图 {kind:"bar",title,categories:[...],series:[{name,data:[...]}]}，
     * 饼图 {kind:"pie",title,data:[{name,value}]}；里面的数字全部取自接口原始行，模型不参与。</p>
     * <p>最多 2 张：一轮回答再多的图会盖过文字结论，前端卡片区也只留两块。</p>
     */
    private void chart(String title, List<Map<String, Object>> rows) {
        if (charts.size() >= 2) return;
        Map<String, Object> spec = com.oacloud.ai.service.AiChartCollector.build(title, rows);
        if (spec != null) charts.add(spec);
    }

    // ==================== 只读能力 ====================

    /** 查询「我待办」的审批流程列表，返回可继续审批的流程编号。 */
    @Tool(description = "查询当前登录用户待审批的流程（我待办的）。"
            + "返回流程编号、名称、类型、申请人、提交时间和状态。"
            + "当用户问「我有几个待办」「待我审批的事」「谁的流程等我处理」时调用。"
            + "返回的流程编号 processId 可用于后续审批。")
    public String queryMyTodoProcesses() {
        return execute("queryMyTodoProcesses", "查待办审批", "", () -> {
            // userId 由构造器注入（当前登录用户），size 由 maxRows() 控制，避免一次拉回过多数据
            List<Map<String, Object>> rows = client.myTodoProcesses(userId, maxRows());
            return render("待我审批的流程", rows);
        });
    }

    /** 查询「我发起」的流程列表，返回 processId 与真实总条数。 */
    @Tool(description = "查询当前登录用户发起的（我申请的）流程，返回流程编号、名称、类型、提交时间与状态。"
            + "当用户问「我申请了多少条流程」「我发起了什么流程」「我申请过哪些假/报销」时调用。"
            + "返回的 processId 可用于后续催办、撤回或查看详情。")
    public String queryMyStartedProcesses() {
        return execute("queryMyStartedProcesses", "查我发起的流程", "", () -> {
            // 用足够大的 size 取全量，render 才能给出真实总数（页面显示 17 条，工具不能只拿 maxRows 条）
            List<Map<String, Object>> rows = client.myStartedProcesses(userId, 500);
            if (rows.isEmpty()) return "我发起的流程：无记录";
            return "我发起的流程共 " + rows.size() + " 条。明细如下：" + render("", rows);
        });
    }

    /** 按年月查询当前用户的考勤打卡记录；年月缺省或月份越界时回退到当前年月。 */
    @Tool(description = "查询当前登录用户指定年月的考勤打卡记录。"
            + "当用户问「我这个月考勤怎么样」「有没有迟到」「打卡记录」时调用。"
            + "年份或月份缺失时按当前时间推断。")
    public String queryMyAttendance(
            // @ToolParam 是参数级声明：description 说明参数含义与格式，模型据此决定怎么传参
            @ToolParam(description = "年份，四位数字，例如 2026") Integer year,
            @ToolParam(description = "月份，1 到 12") Integer month) {
        return execute("queryMyAttendance", "查考勤打卡", "year=" + year + ",month=" + month, () -> {
            // 模型可能只给年份或月份：缺省时用服务器当前年月补，月份越界也回退到当前月
            LocalDate now = LocalDate.now();
            int y = year == null ? now.getYear() : year;
            int m = month == null || month < 1 || month > 12 ? now.getMonthValue() : month;
            List<Map<String, Object>> rows = client.monthAttendance(userId, y, m);
            return y + "年" + m + "月考勤：" + (rows.isEmpty() ? "无打卡记录" : render("", rows));
        });
    }

    /** 查询当前用户可见的公告通知，返回标题、类型、发布部门与时间。 */
    @Tool(description = "查询当前用户可见的公司公告通知列表。"
            + "当用户问「最近有什么公告」「公司通知」「有什么新消息」时调用。"
            + "返回公告标题、类型、发布部门与发布时间。")
    public String queryNotices() {
        return execute("queryNotices", "查公司公告", "", () -> {
            List<Map<String, Object>> rows = client.noticeList(userId, maxRows());
            return render("公告通知", rows);
        });
    }

    /** 查询分配给当前用户的任务列表，并尝试生成任务分布图。 */
    @Tool(description = "查询当前登录用户收到的任务（我接收的任务）。"
            + "当用户问「我的任务」「待办任务」「分配给我的工作」时调用。"
            + "注意：这是任务协作模块，与流程审批是两回事。")
    public String queryMyTasks() {
        // 下面的 () -> { ... } 是 Lambda 表达式：把"取任务数据并渲染成文字"这段逻辑当成参数传给 execute。
        // execute 负责统一的护栏/异常处理/轨迹记录，Lambda 里只写这一个工具自己要做的事。
        return execute("queryMyTasks", "查我的任务", "", () -> {
            List<Map<String, Object>> rows = client.myReceivedTasks(userId, maxRows());
            // 图表数据直接取接口原始行，不经过模型转述
            chart("我的任务分布", rows);
            return render("我收到的任务", rows);
        });
    }

    // ==================== 会议预约 ====================

    // 查询可预约的会议室列表（编号/名称/位置/容量）
    // @Tool 把 Java 方法暴露给模型，由 LLM 自主选择工具
    /** 返回可预约会议室（roomId/名称/位置/容量），预约前必须先用它拿真实 roomId。 */
    @Tool(description = "查询可预约的会议室列表（编号/名称/位置/容量）。"
            + "当用户要预约会议室、安排会议、问有哪些会议室时，必须先调用本工具拿到真实会议室编号，"
            + "严禁凭空编造会议室编号或名称。")
    public String listMeetingRooms() {
        return execute("listMeetingRooms", "查会议室", "", () -> {
            // 走内部接口取会议室：userId 决定可见范围，返回的 roomId 是后续预约/查冲突的唯一凭据
            List<Map<String, Object>> rows = client.meetingRooms(userId);
            return render("可预约会议室", rows);
        });
    }

    /** 查询指定会议室在某时间段是否被占用，返回冲突会议列表或「空闲」结论。
     * <p>内部实现：GET /api/system/meetings/conflicts?roomId=&startTime=&endTime=，
     * 起止时间统一按 yyyy-MM-dd HH:mm:ss 传（会议服务端 LocalDateTime.parse，缺秒会解析失败）。</p>
     * <p>参数：roomId 必须来自 listMeetingRooms；起止时间支持 yyyy-MM-dd HH:mm 与纯日期
     * （纯日期补 00:00），结束早于开始会直接报错。</p>
     * <p>返回结构：空闲时一句话；被占用时先给「已有 N 个会议占用」再逐行列出冲突会议（最多 20 条）。</p>
     * <p>权限：只读，沿用会议模块可见范围；不写库、不改任何预约状态。</p>
     */
    @Tool(description = "查询指定会议室在某一时间段的占用/冲突情况。"
            + "roomId 必须来自 listMeetingRooms 的真实返回；预约前应先用本工具确认时间段空闲。")
    public String checkMeetingRoomConflicts(
            @ToolParam(description = "会议室编号，来自 listMeetingRooms") Long roomId,
            @ToolParam(description = "开始时间，格式 yyyy-MM-dd HH:mm 或 yyyy-MM-dd HH:mm:ss") String startTime,
            @ToolParam(description = "结束时间，同上") String endTime) {
        return execute("checkMeetingRoomConflicts", "查会议室占用", "roomId=" + roomId, () -> {
            // roomId 为空说明模型跳过了 listMeetingRooms：直接拒绝，避免拿编造编号去查
            if (roomId == null) throw new BusinessException("缺少会议室编号：请先调用 listMeetingRooms 查询");
            LocalDateTime[] range = meetingRange(startTime, endTime);
            // 用 SECOND 而不是 DATE_TIME：冲突接口按带秒格式解析，截断到分钟可能查错时间段
            List<Map<String, Object>> rows = client.meetingConflicts(userId, roomId,
                    range[0].format(SECOND), range[1].format(SECOND));
            if (rows.isEmpty()) return "该会议室在该时间段空闲，没有冲突会议。";
            // 有冲突时不下「能不能约」的结论，只列占用会议，让模型建议换时间或换会议室
            return "该时间段已有 " + rows.size() + " 个会议占用，建议换时间或换会议室：\n" + render("", rows);
        });
    }

    /** 写操作：校验 meeting:assistant 权限并预约线下会议室，返回创建回执或「待确认…」。 */
    @Tool(description = "以当前登录用户身份预约会议室（创建会议）。"
            + "仅在用户明确表达预约意图且信息完整时调用；roomId 必须来自 listMeetingRooms，"
            + "缺主题或时间时先向用户追问，严禁编造。"
            + "工具返回「待确认…操作编号」时原样转述给用户，严禁声称预约已完成。")
    public String createMeetingReservation(
            @ToolParam(description = "会议室编号，来自 listMeetingRooms 的真实返回") Long roomId,
            @ToolParam(description = "会议主题，必须来自用户原话，不得编造") String theme,
            @ToolParam(description = "开始时间，格式 yyyy-MM-dd HH:mm 或 yyyy-MM-dd HH:mm:ss") String startTime,
            @ToolParam(description = "结束时间，同上") String endTime,
            @ToolParam(description = "参会人真实 userId 数组，可选；用户给姓名时必须先用 searchContacts 查询并逐字使用返回的 userId，禁止自造数字", required = false)
            List<Long> participantIds) {
        return execute("createMeetingReservation", "预约会议室",
                "roomId=" + roomId + ",theme=" + theme + ",start=" + startTime + ",end=" + endTime, () -> {
                    // online=false：线下预约，roomId 必填；这里只组装表单，真正创建要等用户确认
                    Map<String, Object> form = meetingForm(roomId, false, theme, startTime, endTime, participantIds);
                    return write("createMeetingReservation", form, () -> doCreateMeeting(form));
                });
    }

    /** 按主题关键词与日期范围查询会议预约记录，只返回列表、不触发邮件。
     * <p>内部实现：GET /api/system/meetings/page?current=1&size=，keyword/startDate/endDate
     * 为空时客户端不拼该参数，日期按 yyyy-MM-dd 传；返回条数最多 maxRows（默认 10）。</p>
     * <p>返回结构：render 成「序号. 字段=值」文本；无命中时给一句「没有找到…」，方便模型直接转述。</p>
     * <p>权限：只读，只查当前用户可见的预约记录；不写库、不发邮件。</p>
     */
    @Tool(description = "查询会议预约记录（可按主题关键词与日期范围过滤）。"
            + "当用户问「我的会议」「会议室预约记录」「预约了哪些会议室」时调用；"
            + "查询结果直接在回答中列出，严禁再调用邮件工具发送。")
    public String queryMyMeetings(
            @ToolParam(description = "主题关键词，可选", required = false) String keyword,
            @ToolParam(description = "开始日期 yyyy-MM-dd，可选", required = false) String startDate,
            @ToolParam(description = "结束日期 yyyy-MM-dd，可选", required = false) String endDate) {
        // 第三个参数只用于轨迹展示：关键词为空就不拼进 args，免得界面出现 keyword=null
        return execute("queryMyMeetings", "查会议预约记录",
                keyword == null || keyword.isBlank() ? "" : "keyword=" + keyword, () -> {
                    // 三个过滤条件都可空：null/空白交给客户端跳过，不拼成空参数
                    List<Map<String, Object>> rows = client.meetingPage(userId, keyword, startDate, endDate, maxRows());
                    if (rows.isEmpty()) return "没有找到符合条件的会议预约记录。";
                    // 只回文本：@Tool 描述里已明确禁止模型再调邮件工具转发查询结果
                    return render("会议预约记录", rows);
                });
    }

    /** 按部门名关键词匹配部门并返回成员 userId 名单；零命中或多命中时列出候选让模型追问。 */
    @Tool(description = "按部门名称查询部门在职成员名单（userId、姓名、职位）。"
            + "当用户以部门指代会议参与人（如「人事部所有成员」「技术部全员」）时调用，"
            + "从结果中解析出参与人 userId 列表传给会议工具；"
            + "部门名匹配不到时会列出全部部门，请用更准确的全名重新调用或向用户确认。")
    public String searchDeptMembers(
            @ToolParam(description = "部门名称或名称关键词，如「人事部」「研发」") String deptName) {
        return execute("searchDeptMembers", "查部门成员",
                "deptName=" + (deptName == null ? "" : deptName), () -> {
                    if (deptName == null || deptName.isBlank()) {
                        throw new BusinessException("缺少部门名称：请向用户确认是哪个部门");
                    }
                    String keyword = deptName.trim();
                    List<Map<String, Object>> depts = client.deptList(userId);
                    // 先按「部门名包含关键词」过滤：只有唯一命中才查成员，否则列出候选让模型追问
                    List<Map<String, Object>> matched = depts.stream()
                            .filter(row -> Objects.toString(field(row, "deptName", "dept_name"), "").contains(keyword))
                            .toList();
                    if (matched.size() == 1) return renderDeptMembers(matched.get(0));
                    StringBuilder builder = new StringBuilder();
                    if (matched.isEmpty()) {
                        builder.append("没有找到名称包含「").append(keyword).append("」的部门，现有部门：");
                        for (Map<String, Object> dept : depts) {
                            builder.append("\n- ").append(field(dept, "deptName", "dept_name"))
                                    .append("（deptId=").append(field(dept, "deptId", "dept_id")).append("）");
                        }
                        builder.append("\n请用准确部门全名重新调用本工具，或向用户确认是哪个部门。");
                    } else {
                        builder.append("名称包含「").append(keyword).append("」的部门有 ")
                                .append(matched.size()).append(" 个，请向用户确认是哪一个：");
                        for (Map<String, Object> dept : matched) {
                            builder.append("\n- ").append(field(dept, "deptName", "dept_name"))
                                    .append("（deptId=").append(field(dept, "deptId", "dept_id")).append("）");
                        }
                    }
                    return builder.toString();
                });
    }

    /** 渲染单个部门的成员名单：userId + 姓名 + 职位，供模型拼 participantIds
     * <p>内部实现：deptId 取自 searchDeptMembers 命中的部门行，再 GET
     * /api/system/user/deptMembers?deptId=，接口本身会带上所有下级部门的在职成员（最多 200 人）。</p>
     * <p>返回结构：首行「部门「X」及其所有下级部门共 N 名在职成员」，随后逐行
     * 「序号. userId=…，姓名，部门：…，职位：…」；超过 100 行只列前 100 并注明总人数。</p>
     * <p>权限：只读，可见范围由内部接口按 X-User-Id 过滤；不写库。</p>
     */
    private String renderDeptMembers(Map<String, Object> dept) {
        // deptId 兼容 deptId/dept_id 两种命名；内部接口只认 Long，转失败会抛异常由 execute 兜底
        Long deptId = Long.valueOf(field(dept, "deptId", "dept_id").toString());
        List<Map<String, Object>> rows = client.usersByDept(userId, deptId);
        String deptName = Objects.toString(field(dept, "deptName", "dept_name"), "");
        if (rows.isEmpty()) return "部门「" + deptName + "」暂无在职成员。";
        StringBuilder builder = new StringBuilder("部门「").append(deptName)
                .append("」及其所有下级部门共 ").append(rows.size())
                .append(" 名在职成员（userId 即参会人 participantIds）：");
        // 名单最多列 100 人：超过一次会议的合理规模，其余只报总数，避免提示词被名单撑爆
        int limit = Math.min(rows.size(), 100);
        // 逐行给「userId=…」而不是表格：模型要从文本里抠数字拼 participantIds，等号格式最不容易漏读
        for (int i = 0; i < limit; i++) {
            Map<String, Object> row = rows.get(i);
            builder.append("\n").append(i + 1).append(". userId=").append(field(row, "userId", "user_id"))
                    .append("，").append(field(row, "userRealname", "user_realname", "realName"))
                    .append("，部门：").append(field(row, "deptName", "dept_name"))
                    .append("，职位：").append(field(row, "positionName", "position_name"));
        }
        if (rows.size() > limit) builder.append("\n...共 ").append(rows.size()).append(" 人，已列出前 ").append(limit);
        return builder.toString();
    }

    /** 行字段兼容读取：内部接口字段命名不统一（userId/user_id），按顺序取第一个非空值 */
    private static Object field(Map<String, Object> row, String... keys) {
        // 候选名按调用方给的顺序试，命中即返回；全不命中返回空串，避免调用方 NPE
        for (String key : keys) {
            Object value = row.get(key);
            if (value != null) return value;
        }
        return "";
    }

    /** 会议表单校验与构建（预约写操作共用）：online=true 为线上会议（roomId 必须为空），否则 roomId 必填 */
    private Map<String, Object> meetingForm(Long roomId, boolean online, String theme, String startTime, String endTime,
                                            List<Long> participantIds) {
        if (online && roomId != null) {
            throw new BusinessException("线上会议不占会议室，roomId 应为空");
        }
        if (!online && roomId == null) {
            throw new BusinessException("缺少会议室编号：请先调用 listMeetingRooms 查询真实会议室，严禁编造；若用户要的是线上会议请改用 createOnlineMeeting");
        }
        if (isBlank(theme)) {
            throw new BusinessException("缺少会议主题，请先向用户确认");
        }
        // 预约会议要求 meeting:assistant 权限；权限不足抛业务异常，execute 会转成提示回给模型
        permissionGuard.require(userId, "meeting:assistant");
        LocalDateTime[] range = meetingRange(startTime, endTime);
        Map<String, Object> form = new LinkedHashMap<>();
        // 线上/线下二选一：线上只传 meetingMode=ONLINE（不占会议室），线下传真实 roomId（入口已校验必填）
        if (online) {
            form.put("meetingMode", "ONLINE");
        } else {
            form.put("roomId", roomId);
        }
        form.put("theme", theme.trim());
        form.put("hostUserId", userId);
        form.put("startTime", range[0].format(SECOND));
        form.put("endTime", range[1].format(SECOND));
        // 空参会人不传这个键：服务端按「只有主持人」处理，传空数组反而可能建出一场没人收到邀请的会议
        if (participantIds != null && !participantIds.isEmpty()) form.put("participantIds", participantIds);
        return form;
    }

    /** 真正创建会议预约（确认后执行）：只负责调用内部接口并拼一句人话回执
     * <p>内部实现：POST /api/system/meetings，body 即 meetingForm 组好的 roomId/theme/hostUserId/
     * startTime/endTime/participantIds；服务端再做一次冲突检测与 meeting:assistant 校验。</p>
     * <p>返回结构：一句话回执（会议编号、主题、起止时间），供模型原样转述。</p>
     * <p>写操作：只在用户点确认后由 write() 调到，此处不重复校验权限，也不再二次确认。</p>
     */
    private String doCreateMeeting(Map<String, Object> form) {
        Map<String, Object> created = client.createMeeting(userId, form);
        // 会议编号兼容两种命名：不同版本会议服务分别返回 meetingId / meeting_id
        Object meetingId = created.get("meetingId") != null
                ? created.get("meetingId") : created.get("meeting_id");
        // 回执里的时间直接取表单字符串：与提交给服务端的值完全一致，避免二次格式化产生歧义
        return "会议室预约创建成功" + (meetingId != null ? "，会议编号 " + meetingId : "")
                + "，主题：" + form.get("theme")
                + "，时间：" + form.get("startTime") + " 至 " + form.get("endTime") + "。";
    }

    /** 写操作：创建线上会议（不占会议室、免审批），返回会议号与邀请人数。 */
    @Tool(description = "以当前登录用户身份创建线上会议：不占会议室、免审批、创建即生效，"
            + "系统自动生成会议号并给参会人写邀请。"
            + "用户说「线上会议」「视频会议」或未指定实体会议室时用本工具；预约线下会议室才用 createMeetingReservation。"
            + "缺主题或时间时先向用户追问，严禁编造。"
            + "工具返回「待确认…操作编号」时原样转述给用户，严禁声称会议已创建。")
    public String createOnlineMeeting(
            @ToolParam(description = "会议主题，必须来自用户原话，不得编造") String theme,
            @ToolParam(description = "开始时间，格式 yyyy-MM-dd HH:mm 或 yyyy-MM-dd HH:mm:ss") String startTime,
            @ToolParam(description = "结束时间，同上") String endTime,
            @ToolParam(description = "参会人真实 userId 数组；部门指代先用 searchDeptMembers，姓名指代必须先用 searchContacts 查询并逐字使用返回的 userId，禁止自造数字", required = false)
            List<Long> participantIds) {
        return execute("createOnlineMeeting", "创建线上会议",
                "theme=" + theme + ",start=" + startTime + ",end=" + endTime, () -> {
                    // online=true 且 roomId 传 null：meetingForm 会填 meetingMode=ONLINE，不校验会议室
                    Map<String, Object> form = meetingForm(null, true, theme, startTime, endTime, participantIds);
                    return write("createOnlineMeeting", form, () -> doCreateOnlineMeeting(form));
                });
    }

    /** 真正创建线上会议（确认后执行）：回执带会议号，参会人邀请由服务端写入
     * <p>内部实现：与线下预约同一个 POST /api/system/meetings，靠 form 里的
     * meetingMode=ONLINE 区分；不占会议室，因此无需冲突检测。</p>
     * <p>返回结构：一句话回执，含会议号（meetingNo）、会议编号（meetingId）、主题、
     * 起止时间与邀请人数。</p>
     * <p>写操作：由 write() 在用户确认后调用；服务端仍会校验登录态与会议权限。</p>
     */
    private String doCreateOnlineMeeting(Map<String, Object> form) {
        Map<String, Object> created = client.createMeeting(userId, form);
        // meetingNo 是报给用户的会议号（进会凭证），meetingId 是库内主键，两个都可能缺省
        Object meetingId = created.get("meetingId") != null
                ? created.get("meetingId") : created.get("meeting_id");
        Object meetingNo = created.get("meetingNo") != null
                ? created.get("meetingNo") : created.get("meeting_no");
        // 邀请人数只统计本次传入的参会人，不承诺服务端是否另外加了主持人
        int count = form.get("participantIds") instanceof List<?> list ? list.size() : 0;
        return "线上会议创建成功" + (meetingNo != null ? "，会议号 " + meetingNo : "")
                + (meetingId != null ? "（会议编号 " + meetingId + "）" : "")
                + "，主题：" + form.get("theme")
                + "，时间：" + form.get("startTime") + " 至 " + form.get("endTime")
                + "，已向 " + count + " 名参会人发送邀请。";
    }

    /** 校验起止时间先后并返回规范化后的时间对（预约与冲突查询共用） */
    private LocalDateTime[] meetingRange(String startTime, String endTime) {
        LocalDateTime start = parseMeetingTime(startTime, "开始");
        LocalDateTime end = parseMeetingTime(endTime, "结束");
        if (end.isBefore(start)) throw new BusinessException("结束时间早于开始时间，请向用户确认");
        return new LocalDateTime[]{start, end};
    }

    /**
     * 解析单个会议时间，按格式从宽到严依次尝试：
     * 带秒 → 不带秒 → 纯日期（补 00:00）。都不匹配就抛业务异常并提示可用格式，
     * 让模型知道该向用户追问，而不是继续瞎猜。
     */
    private LocalDateTime parseMeetingTime(String value, String field) {
        String text = value == null ? "" : value.trim().replace('T', ' ');
        if (text.isEmpty()) throw new BusinessException("缺少" + field + "时间，请先向用户确认");
        try {
            return LocalDateTime.parse(text, SECOND);
        } catch (Exception ignored) {
            // 继续尝试 HH:mm 或纯日期
        }
        LocalDateTime time = parseDateTime(text);
        if (time == null) {
            throw new BusinessException(field + "时间格式无法识别，请使用 yyyy-MM-dd HH:mm 或 yyyy-MM-dd HH:mm:ss");
        }
        return time;
    }

    // ==================== 写操作 ====================

    /** 写操作：把请假表单提交为 holiday 类型流程，返回流程编号并进入审批。
     * <p>内部实现：holidayForm 校验并组装表单（类型/起止/天数/事由），doSubmitHoliday 再
     * POST /api/process，processType=holiday 决定走请假模板。</p>
     * <p>参数默认值：days 不填时按起止日期算自然日（首尾都算），时间支持 yyyy-MM-dd HH:mm 与纯日期。</p>
     * <p>权限：process:create（在 holidayForm 里校验），权限不足时不会走到确认闸门。</p>
     * <p>返回结构：一句话回执，含流程编号、请假类型、起止区间与天数。</p>
     * <p>写操作：挂 confirmWrites 人工确认，未确认只返回「待确认…操作编号」，不落库。</p>
     */
    @Tool(description = "以当前登录用户身份提交一条请假申请流程，提交后进入审批。"
            + "仅在用户明确表达请假意图且信息完整时调用；"
            + "缺少请假类型、起止时间或事由时不要调用本工具，先向用户追问。"
            + "事由要基于用户原话润色成正式完整的书面表述，但不得编造原话里没有的具体事实。")
    public String submitHolidayProcess(
            @ToolParam(description = "请假类型，例如：事假、病假、年假、调休、婚假、产假") String holidayType,
            @ToolParam(description = "开始时间，格式 yyyy-MM-dd HH:mm 或 yyyy-MM-dd") String startTime,
            @ToolParam(description = "结束时间，格式 yyyy-MM-dd HH:mm 或 yyyy-MM-dd") String endTime,
            @ToolParam(description = "请假天数；不填则按起止日期自动计算") Double days,
            @ToolParam(description = "请假事由，基于用户原话润色成正式、完整、通顺的书面表述，例如「家里有事」写成「因家中有事需要处理，申请事假两天」；不得编造原话里没有的具体事实") String reason) {
        return execute("submitHolidayProcess", "提交请假",
                "holidayType=" + holidayType + ",start=" + startTime + ",end=" + endTime, () -> {
                    // days 允许不填：holidayForm 会按起止日期算自然日（含首尾），模型不用自己算天数
                    Map<String, Object> form = holidayForm(holidayType, startTime, endTime, days, reason);
                    // 先建表单再进确认闸门：参数不合法时在确认之前就报错，不让用户确认一条注定失败的申请
                    return write("submitHolidayProcess", form, () -> doSubmitHoliday(form));
                });
    }

    /** 请假表单校验与构建（原子工具与组合动作共用） */
    private Map<String, Object> holidayForm(String holidayType, String startTime, String endTime, Double days, String reason) {
        if (isBlank(holidayType) || isBlank(startTime) || isBlank(endTime)) {
            throw new BusinessException("请假类型、开始时间、结束时间均为必填，请先向用户确认");
        }
        if (isBlank(reason)) {
            throw new BusinessException("缺少请假事由，请先向用户确认");
        }
        // 提交流程要求 process:create 权限；权限不足抛业务异常，execute 会把它降级成文字回给模型
        permissionGuard.require(userId, "process:create");

        LocalDateTime start = parseDateTime(startTime);
        LocalDateTime end = parseDateTime(endTime);
        if (start == null || end == null) {
            throw new BusinessException("时间格式无法识别，请使用 yyyy-MM-dd HH:mm 或 yyyy-MM-dd");
        }
        if (end.isBefore(start)) {
            throw new BusinessException("结束时间早于开始时间，请向用户确认");
        }
        // 用户没填天数时按自然日算：起止日期相差天数 + 1（首尾两天都算），如 6-1 到 6-3 为 3 天
        double realDays = days != null && days > 0
                ? days
                : ChronoUnit.DAYS.between(start.toLocalDate(), end.toLocalDate()) + 1;

        Map<String, Object> form = new LinkedHashMap<>();
        // 字段名与流程服务请假模板一一对应：holidayType 类型、startTime/endTime 起止、days 天数、reason 事由
        form.put("holidayType", holidayType.trim());
        form.put("startTime", start.format(DATE_TIME));
        form.put("endTime", end.format(DATE_TIME));
        form.put("days", realDays);
        form.put("reason", reason.trim());
        form.put("processName", "请假申请-" + holidayType.trim());
        // dateRange 是给回执和流程列表看的可读区间；真实起止仍以 startTime/endTime 为准
        form.put("dateRange", start.format(DATE_TIME) + " 至 " + end.format(DATE_TIME));
        return form;
    }

    /** 真正提交请假流程（组合动作复用；不再经过确认包装） */
    private String doSubmitHoliday(Map<String, Object> form) {
        // processType=holiday 让流程服务走请假模板；返回的 processId 用于回答用户
        Map<String, Object> created = client.createProcess(userId, "holiday", form);
        // 流程编号兼容 processId / id 两种返回命名：流程服务不同版本字段名不一致
        Object processId = created.get("processId") != null ? created.get("processId") : created.get("id");
        return "请假申请已提交成功，流程编号 " + processId
                + "，类型：" + form.get("holidayType")
                + "，时间：" + form.get("dateRange")
                + "，共 " + form.get("days") + " 天，已进入审批流程。";
    }

    /**
     * 组合动作：提交请假流程并给指定收件人发一封告知邮件——一次确认代替两次写操作。
     * 第二步（邮件）失败时如实报告部分成功：请假已提交但邮件未发出，不静默、不重试。
     */
    @Tool(description = "提交请假申请流程并给指定收件人发一封告知邮件（如通知项目经理或同事），一次确认完成两步。"
            + "仅当用户明确说「请假并通知XX」「帮我请假同时邮件告知」时调用；"
            + "发件账号ID与收件邮箱必须来自用户明确提供或查询发件账号的结果，缺了先追问，严禁编造。")
    public String submitLeaveWithNotice(
            @ToolParam(description = "请假类型，例如：事假、病假、年假、调休") String holidayType,
            @ToolParam(description = "开始时间，格式 yyyy-MM-dd HH:mm 或 yyyy-MM-dd") String startTime,
            @ToolParam(description = "结束时间，格式 yyyy-MM-dd HH:mm 或 yyyy-MM-dd") String endTime,
            @ToolParam(description = "请假天数；不填则自动计算") Double days,
            @ToolParam(description = "请假事由，基于用户原话润色成正式完整的书面表述，不得编造原话里没有的具体事实") String reason,
            @ToolParam(description = "本人发件账号真实ID") Long accountId,
            @ToolParam(description = "收件邮箱数组，必须来自用户明确指定") List<String> recipients,
            @ToolParam(description = "邮件主题，默认可用「请假告知-姓名」") String subject,
            @ToolParam(description = "邮件正文，基于用户原话润色成正式通顺的书面表述，注明请假类型与起止时间，不得编造原话里没有的具体事实") String content) {
        // 入口即校验收件人：用户只给姓名/职位时必须先查通讯录拿真实邮箱，防止模型编造
        if (accountId == null) {
            throw new BusinessException("缺少本人发件账号ID：请先调用 queryMyMailAccounts 查询，或让用户到邮件模块确认发件账号");
        }
        if (recipients == null || recipients.isEmpty()) {
            throw new BusinessException("缺少收件邮箱：用户只给姓名或职位时，先调用 searchContacts 查询真实邮箱，禁止编造邮箱地址");
        }
        for (String recipient : recipients) {
            if (recipient == null || !recipient.matches("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")) {
                throw new BusinessException("收件人「" + recipient + "」不是邮箱地址：请调用 searchContacts 查询真实邮箱后重试");
            }
        }
        Map<String, Object> form;
        try {
            form = holidayForm(holidayType, startTime, endTime, days, reason);
        } catch (BusinessException e) {
            return execute("submitLeaveWithNotice", "请假并通知", "", () -> { throw e; });
        }
        // 待确认动作的参数快照：用户点确认后按这份参数重放，所以请假表单与邮件参数要全部带上
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("holidayType", form.get("holidayType"));
        args.put("startTime", form.get("startTime"));
        args.put("endTime", form.get("endTime"));
        args.put("days", form.get("days"));
        args.put("reason", form.get("reason"));
        args.put("accountId", accountId);
        args.put("recipients", recipients == null ? List.of() : recipients);
        args.put("subject", subject);
        args.put("content", content);
        return write("submitLeaveWithNotice", args, () -> {
            // 第零步：先核实收件人在通讯录中——邮件参数注定失败就不要提交请假，避免部分成功
            try {
                if (accountId == null || recipients == null || recipients.isEmpty()) {
                    throw new BusinessException("缺少发件账号或收件人，无法发送告知邮件");
                }
                Set<String> known = new HashSet<>();
                for (Map<String, Object> contact : client.mailContacts(userId)) {
                    Object email = contact.get("companyEmail");
                    if (email != null) known.add(String.valueOf(email).trim().toLowerCase());
                }
                for (String recipient : recipients) {
                    if (recipient == null || !known.contains(recipient.trim().toLowerCase())) {
                        throw new BusinessException("收件人「" + recipient + "」不在公司通讯录中");
                    }
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                throw new BusinessException("通讯录服务暂不可用，无法核实收件邮箱，本次组合动作未执行");
            }
            // 第一步：提交请假（失败则整体失败，不发生任何副作用的一部分）
            String holidayResult = doSubmitHoliday(form);
            // 第二步：发送告知邮件；失败不回滚请假（跨服务无法回滚），如实报告部分成功
            try {
                Map<String, Object> mail = new LinkedHashMap<>();
                mail.put("accountId", accountId);
                mail.put("recipients", recipients);
                mail.put("subject", isBlank(subject) ? "请假告知" : subject.trim());
                mail.put("content", content);
                mail.put("action", "SEND");
                mail.put("authorized", true);
                mail.put("requestKey", "ai-combo-" + userId + "-" + System.currentTimeMillis());
                client.scheduledMail(userId, "deliver", mail);
                return holidayResult + " 告知邮件已发送至 " + String.join("、", recipients) + "。";
            } catch (Exception e) {
                return holidayResult + " 但告知邮件发送失败：" + e.getMessage() + "。请自行通知相关人员，系统不会重发。";
            }
        });
    }

    /** 写操作：提交报销流程（bursement 类型），返回流程编号并进入审批。 */
    @Tool(description = "以当前登录用户身份提交一条费用报销流程，提交后进入审批。"
            + "仅在用户明确要求报销且信息完整时调用；"
            + "缺少事由、金额时不要调用本工具，先向用户追问。严禁编造金额与事由。")
    public String submitExpenseProcess(
            @ToolParam(description = "报销事由/标题，必须来自用户原话") String subject,
            @ToolParam(description = "报销总金额，单位元，正数") Double totalMoney,
            @ToolParam(description = "费用发生日期，格式 yyyy-MM-dd") String reimbursementDate,
            @ToolParam(description = "报销说明或备注，可为空") String reason) {
        return execute("submitExpenseProcess", "提交报销",
                "subject=" + subject + ",totalMoney=" + totalMoney, () -> {
                    if (isBlank(subject)) throw new BusinessException("报销事由不能为空，请先向用户确认");
                    if (totalMoney == null || totalMoney <= 0) {
                        throw new BusinessException("报销金额必须为正数，请先向用户确认");
                    }
                    // 报销与请假共用 process:create 权限，没有权限就不该走到确认弹窗
                    permissionGuard.require(userId, "process:create");

                    // 字段名与报销模板对齐：subject 事由、totalMoney 金额、reason 备注（空值存空串，不存 null）
                    Map<String, Object> form = new LinkedHashMap<>();
                    form.put("subject", subject.trim());
                    form.put("totalMoney", totalMoney);
                    form.put("reason", reason == null ? "" : reason.trim());
                    if (!isBlank(reimbursementDate)) form.put("reimbursementDate", reimbursementDate.trim());
                    form.put("processName", "费用报销-" + subject.trim());

                    return write("submitExpenseProcess", form, () -> {
                    // processType=bursement 是流程服务里报销模板的编码（不是拼写错误），决定走报销表单
                    Map<String, Object> created = client.createProcess(userId, "bursement", form);
                    Object processId = created.get("processId") != null ? created.get("processId") : created.get("id");
                    return "报销申请已提交成功，流程编号 " + processId
                            + "，事由：" + subject.trim()
                            + "，金额：" + totalMoney + " 元，已进入审批流程。";
                    });
                });
    }

    /** 写操作：对待办流程做通过/驳回审批，返回审批结果回执。 */
    @Tool(description = "对当前登录用户待审批的流程执行审批（通过或驳回）。"
            + "必须先通过 queryMyTodoProcesses 拿到真实流程编号，禁止猜测编号。"
            + "仅当用户明确说出「同意」「通过」「驳回」「不同意」等审批意见时才调用；"
            + "用户只是询问流程情况时不要调用。"
            + "严禁代替用户决定审批结果。")
    public String reviewTodoProcess(
            @ToolParam(description = "流程编号 processId，必须是 queryMyTodoProcesses 返回的真实编号") Long processId,
            @ToolParam(description = "是否通过：true 通过，false 驳回") Boolean approved,
            @ToolParam(description = "审批意见；用户未明确说明时可留空") String opinion) {
        // 工具标签按审批结果二选一：通过显示「审批通过」，其余（驳回/未填）显示「审批驳回」
        return execute("reviewTodoProcess", approved == null || approved ? "审批通过" : "审批驳回",
                "processId=" + processId, () -> {
                    if (processId == null) {
                        throw new BusinessException("缺少流程编号，请先用查待办获取真实编号，不要猜测");
                    }
                    if (approved == null) {
                        throw new BusinessException("审批结果不明确，需用户明确说通过或驳回");
                    }
                    // 审批要求 process:review 权限，防止 AI 代替无审批权的用户操作流程
                    permissionGuard.require(userId, "process:review");

                    // Map.of 是构造不可变 Map 的工厂写法，这里给出三组「参数名→值」键值对交给确认闸门；
                    // 审批意见为空时归一成空串，避免确认记录里出现 null
                    return write("reviewTodoProcess", Map.of("processId", processId, "approved", approved,
                            "opinion", opinion == null ? "" : opinion.trim()), () -> {
                    client.reviewProcess(userId, processId, approved,
                            opinion == null ? "" : opinion.trim());
                    return (approved ? "已通过" : "已驳回") + "流程 " + processId
                            + (opinion == null || opinion.isBlank() ? "" : "，审批意见：" + opinion.trim());
                    });
                });
    }

    /** 查询单个流程的完整详情（表单 + 审批记录），返回原始 JSON 供模型做摘要/风险分析。
     * <p>内部实现：GET /api/process/{processId}?userId=，X-User-Id 让流程服务按本人权限
     * 判断这条流程能不能看（无权时由客户端抛业务异常，execute 转成文字回给模型）。</p>
     * <p>返回结构：接口 data 原样序列化成 JSON，含申请表单各字段与逐节点审批记录，不做裁剪——
     * 审批摘要要按字段名判断金额、天数等关键项，压平会丢结构。</p>
     * <p>权限：只读，只能看本人可见的流程；不写库、不改变流程状态。</p>
     */
    @Tool(description = "获取单个流程的完整详情（申请表单、审批记录、当前状态），"
            + "仅用于 AI 审批摘要、合规预审、风险分析。")
    public String getProcessDetail(
            @ToolParam(description = "流程编号 processId，必须是真实存在的编号") Long processId) {
        return execute("getProcessDetail", "查询流程详情",
                "processId=" + processId, () -> {
                    if (processId == null) throw new BusinessException("缺少流程编号");
                    Map<String, Object> detail = client.getProcessDetail(userId, processId);
                    // 详情走 JSON 而不走 render：表单字段名和层级不固定，压平成「键=值」会让模型分不清
                    // 「金额」和「金额说明」，也看不到审批节点的先后顺序
                    return JSON.toJSONString(detail);
                });
    }

    // ==================== 执行包装：统一记录轨迹 ====================

    /**
     * 所有工具的统一执行外壳：负责取消检查、次数上限、只读护栏、异常转人话、轨迹记录与审计回调。
     *
     * <p>三类异常区别对待：取消异常必须原样抛出（否则 SSE 流不会停）；
     * 护栏拒绝只算"这条路走不通"，把原因回给模型让它换个思路继续；
     * 其余异常一律降级成文字结果，不让单个工具故障打断整轮对话。</p>
     */
    private String execute(String name, String label, String args, Supplier<String> action) {
        long startedAt = System.nanoTime();
        String result;
        boolean success;
        boolean guard = false;
        try {
            if (cancellation.getAsBoolean()) throw new java.util.concurrent.CancellationException("任务已停止");
            started.accept(label);
            // 单轮最多 12 次工具调用，防止模型反复查询把提示词和响应时间撑爆
            if (trace.size() >= 12) throw new BusinessException("本次工具调用已达12次上限，请总结已有结果");
            // 只读模式下拦下全部写工具：新增写工具时要同步加进这份名单
            if (readOnly && List.of("submitHolidayProcess", "submitExpenseProcess", "reviewTodoProcess",
                    "submitLeaveWithNotice", "createMeetingReservation", "createOnlineMeeting").contains(name)) {
                // 拒绝但要给模型留活路：告诉它走不了写通道，用手头数据继续把任务做完
                throw new GuardReject("本次执行仅可查询数据，不可自动提交或审批流程；请基于已查询到的信息继续完成任务");
            }
            // 真正执行工具（action 里包着具体方法调用与参数）
            result = action.get();
            // 工具跑完后再查一次取消标记：用户这期间点了停止，就不要把结果交给模型
            if (cancellation.getAsBoolean()) throw new java.util.concurrent.CancellationException("任务已停止");
            // 走到这里没有异常，标记本次调用成功
            success = true;
        } catch (java.util.concurrent.CancellationException exception) {
            // 取消异常原样往上抛：上层要据此把执行单置 STOPPED，不能当成普通失败
            throw exception;
        } catch (GuardReject exception) {
            // 护栏拒绝（只读模式/未确认写操作/超出次数）：只记 info，不当作故障
            log.info("AI 工具 {} 被护栏拒绝 userId={}", name, userId);
            // 拒绝原因回给模型，让它换个方式继续完成任务
            result = exception.getMessage();
            // 标记未执行成功，但不是报错
            success = false;
            // 单独标记 guard，前端显示"已拦截"而不是"执行失败"
            guard = true;
        } catch (Exception exception) {
            // 业务异常/网络异常：记 warn 并把最内层原因回给模型，便于它纠正参数重试
            log.warn("AI 工具 {} 执行失败 userId={}", name, userId, exception);
            result = rootMessage(exception);
            success = false;
        }
        // trace 项：name/label/args/success/guard/pending/summary/durationMs，前端据此展示执行过程
        Map<String, Object> item = new LinkedHashMap<>();
        // 工具方法名：前端按它匹配图标与展示名
        item.put("name", name);
        // 中文标签：如"查询我的待办"，进度条与轨迹里显示这个
        item.put("label", label);
        // 调用参数（JSON 文本）：让用户能看到 AI 到底传了什么，null 归一成空串
        item.put("args", args == null ? "" : args);
        // 是否成功：失败时前端标红，模型也会据此换策略
        item.put("success", success);
        // 被护栏拒绝的标记：前端显示"已拦截"而不是"执行失败"
        if (guard) item.put("guard", true);
        // pending：写操作只走到确认闸门、还没真正执行，前端据此显示「待确认」而不是「已完成」
        item.put("pending", success && result.startsWith("待确认"));
        // 摘要只留前 200 字：轨迹面板放不下全文；模型拿到的仍是完整 result，不受这刀影响
        item.put("summary", result.length() > 200 ? result.substring(0, 200) + "…" : result);
        // durationMs 由纳秒差换算成毫秒，前端用它显示每个工具耗时
        item.put("durationMs", (System.nanoTime() - startedAt) / 1_000_000);
        trace.add(item);
        if (auditListener != null) {
            try {
                auditListener.accept(item);
            } catch (java.util.concurrent.CancellationException exception) {
                throw exception;
            } catch (Exception exception) {
                log.warn("AI 工具审计监听失败 userId={} tool={}", userId, name, exception);
            }
        }
        return result;
    }

    // ==================== 结果裁剪 ====================

    /** 单次返回的最大行数，防止一次查询把几千条记录塞进提示词 */
    private int maxRows() {
        // 配置项 oa.ai.tool-max-rows 默认 10 条；至少返回 1 条，避免配置成 0 时什么都查不到
        return Math.max(1, properties.getToolMaxRows());
    }

    /** 把结果行渲染成"序号. 键=值"的紧凑文本：超出上限的截断并注明剩余条数
     * <p>格式为什么这样定：模型读「序号. 键=值」比读 JSON 稳——不会因为缺引号或逗号把两行
     * 粘成一条，也不会把嵌套结构读错；序号让模型能说「第 2 条」而不必复述长编号。</p>
     * <p>行数上限取 maxRows()（配置 oa.ai.tool-max-rows，默认 10）；超出部分只报剩余条数，
     * 让模型知道还有数据、需要时可加条件再查，而不是以为就这么多。</p>
     */
    private String render(String title, List<Map<String, Object>> rows) {
        // 空列表也返回一句话：模型看到空串会以为工具执行失败，进而重复调用
        if (rows == null || rows.isEmpty()) return title + "：无记录";
        int limit = Math.min(rows.size(), maxRows());
        StringBuilder builder = new StringBuilder();
        // 标题后的「共 N 条」是接口返回的真实条数，可能大于下面展示的行数，别让模型把两者当同一个数
        if (!title.isBlank()) builder.append(title).append("（共 ").append(rows.size()).append(" 条）");
        for (int index = 0; index < limit; index++) {
            builder.append("\n").append(index + 1).append(". ").append(brief(rows.get(index)));
        }
        if (rows.size() > limit) {
            builder.append("\n...另有 ").append(rows.size() - limit).append(" 条未展示");
        }
        return builder.toString();
    }

    /** 单行转「键=值」摘要，跳过空值与大字段，超长值截断
     * <p>为什么要裁：一行里塞进表单 JSON 或附件地址纯属浪费 token，还会让模型把 URL 当结论；
     * key 名命中 SKIP_KEY_PARTS（json/attach/file/proFile）即整列丢弃，不是截断而是不展示。</p>
     * <p>值截断到 60 字符：列表只需看个大概，完整内容留给 getProcessDetail 这类详情工具。</p>
     */
    private String brief(Map<String, Object> row) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            Object value = entry.getValue();
            // 空值不输出「key=null」：模型会把 null 当成真实取值复述出去
            if (value == null) continue;
            String key = entry.getKey();
            // 大字段整列跳过，判断依据是 key 名片段而不是值的内容
            if (key != null && SKIP_KEY_PARTS.stream()
                    .anyMatch(part -> key.toLowerCase().contains(part.toLowerCase()))) {
                continue;
            }
            String text = String.valueOf(value);
            // 60 字符足够区分同一字段的不同取值，再长反而看不出重点
            if (text.length() > 60) text = text.substring(0, 60) + "…";
            if (builder.length() > 0) builder.append("，");
            builder.append(key).append("=").append(text);
        }
        return builder.toString();
    }

    /** 宽松解析时间：先按 yyyy-MM-dd HH:mm，失败再按 yyyy-MM-dd 补零点，都不行返回 null 交由调用方报错 */
    private LocalDateTime parseDateTime(String value) {
        String text = value.trim();
        try {
            return LocalDateTime.parse(text, DATE_TIME);
        } catch (Exception ignored) {
            // 继续尝试纯日期
        }
        try {
            return LocalDate.parse(text, DATE).atStartOfDay();
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 空判断：null 与纯空白都算空；工具参数允许模型传空格，不能让空格混过必填校验。 */
    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** 统一取异常文案：消息为空时给一句兜底提示，避免把 null 回给模型 */
    private String rootMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? "服务暂时不可用" : message;
    }
}