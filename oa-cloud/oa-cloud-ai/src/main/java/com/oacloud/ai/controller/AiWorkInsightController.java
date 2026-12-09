package com.oacloud.ai.controller;

import com.oacloud.ai.service.AiProcessBatchService;
import com.oacloud.ai.service.AnomalyDetectService;
import com.oacloud.ai.service.DecisionIngestService;
import com.oacloud.ai.service.GlobalSearchService;
import com.oacloud.ai.service.MeetingScheduleService;
import com.oacloud.ai.service.ProcessMiningService;
import com.oacloud.ai.service.WorkSummaryService;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 工作洞察：周报汇总、批量预审、空闲排期、流程效率、全站搜索、异常检测。
 *
 * <p>这一组接口让前端页面不必每次都绕一圈对话：点按钮直接出结果，
 * 与 AI 助手里调同名工具走的是同一套服务，口径一致。</p>
 *
 * <p>参数注解说明：{@code @RequestHeader("X-User-Id")} 从请求头取网关注入的当前用户ID；
 * {@code @RequestParam} 取 URL 问号后面的查询参数（如 /search?keyword=xx）；
 * {@code @PathVariable} 取路径里 {} 占位的值（如 /process/{processId}/comment 的 processId）；
 * {@code @RequestBody} 取请求体 JSON。</p>
 */
@Tag(name = "AI 工作洞察", description = "周报汇总、批量预审、空闲排期、流程效率、全站搜索、异常检测")
@Slf4j
@RestController
@RequestMapping("/api/ai/work")
@RequiredArgsConstructor
public class AiWorkInsightController {

    /** 业务服务：每个字段对应一块洞察能力，由构造器注入（类上有 @RequiredArgsConstructor） */
    private final WorkSummaryService summaryService;              // 周报/工作汇报汇总
    private final AiProcessBatchService batchService;              // 流程批量预审
    private final MeetingScheduleService scheduleService;          // 会议空闲时段与预约
    private final ProcessMiningService miningService;              // 流程效率分析
    private final GlobalSearchService searchService;               // 全站（制度/资料）搜索
    private final AnomalyDetectService anomalyService;             // 工作异常检测
    private final DecisionIngestService decisionIngestService;     // 会议纪要转任务
    private final com.oacloud.ai.service.AiArtifactService artifactService;        // 导出产物（Excel/PPT 等）下载
    private final com.oacloud.ai.service.AiWorkPlanService workPlanService;        // AI 工作计划
    private final com.oacloud.ai.service.AiExecutionTraceService traceService;     // 执行轨迹回放
    private final com.oacloud.ai.service.AiPlaybookService playbookService;        // 场景剧本
    private final com.oacloud.ai.service.AiProactiveService proactiveService;      // 事件触发的主动任务
    /** 直接查库：少量只读统计（如可选周期）不走业务服务，避免多做一层转发 */
    private final JdbcTemplate jdbc;
    /** 权限校验：本控制器每个接口都按权限码拦截 */
    private final PermissionGuard permissionGuard;

    // ==================== 周报 ====================

    /** 下拉框数据源：固定返回本周/上周/本月/上月四项，顺序就是前端展示顺序，不读当前用户数据。 */
    @Operation(summary = "可选的统计周期列表，供前端渲染下拉框")
    @GetMapping("/summary/periods")
    public R<List<Map<String, Object>>> periods() {
        // 四个编码与 WorkSummaryService.resolve 一一对应；resolve 遇到未知编码会兜底成本周
        return R.ok(List.of(
                summaryService.periodInfo("THIS_WEEK"),
                summaryService.periodInfo("LAST_WEEK"),
                summaryService.periodInfo("THIS_MONTH"),
                summaryService.periodInfo("LAST_MONTH")));
    }

    /** 只查库出统计卡片，不调模型；需 ai:summary:weekly，权限点未装配时退回 ai:chat。period 取下方四项之一。 */
    @Operation(summary = "周报统计：只出数据卡片，不调模型")
    @GetMapping("/summary")
    public R<Map<String, Object>> summary(@RequestHeader("X-User-Id") Long userId,
                                          @RequestParam(defaultValue = "THIS_WEEK") String period) {
        return R.ok(summaryService.collect(userId, period));
    }

    /** 会真正调一次模型组织语言，比 /summary 慢；body 可省略，省略时按本周生成。 */
    @Operation(summary = "生成周报正文：统计 + AI 组织语言")
    @PostMapping("/summary/generate")
    public R<Map<String, Object>> generate(@RequestHeader("X-User-Id") Long userId,
                                           @RequestBody(required = false) Map<String, Object> body) {
        // body.period 是 periods() 里的周期编码；不传时按本周，拼错时 resolve 同样兜底成本周
        String period = body == null ? "THIS_WEEK" : String.valueOf(body.getOrDefault("period", "THIS_WEEK"));
        return R.ok(summaryService.generate(userId, period));
    }

    /**
     * 导出 Word：正文优先用前端传回的 content（省一次模型调用），只有缺正文时才按 period 现生成。
     * 落 aoa_ai_artifact 表（二进制 + 预览 HTML 一起存），返回 artifactId 供前端去下载；权限同周报。
     */
    @Operation(summary = "把已生成的周报正文导出为 Word（前端传回标题与正文，不重复调模型）")
    @PostMapping("/summary/docx")
    public R<Map<String, Object>> exportDocx(@RequestHeader("X-User-Id") Long userId,
                                             @RequestBody Map<String, Object> body) {
        // body 的键：title（导出文件名）、content（前端已生成的正文）、period（缺正文时按它现生成）
        summaryService.requireAccess(userId);
        String title = str(body.get("title"));
        String content = str(body.get("content"));
        // 前端正常会把已生成的正文传回来，省掉一次模型调用；
        // 直接带周期调这个接口时（脚本、外部系统）就按周期现生成一份，别让它只报一个「正文不能为空」
        if (content == null || content.isBlank()) {
            String period = str(body.get("period"));
            Map<String, Object> generated = summaryService.generate(userId, period == null || period.isBlank() ? "THIS_WEEK" : period);
            content = str(generated.get("content"));
            if (title == null || title.isBlank()) title = str(generated.get("title"));
        }
        if (content == null || content.isBlank()) throw new IllegalArgumentException("周报正文不能为空");
        // 三元：标题为空时用默认名「工作周报」，否则用前端给的标题
        String name = title == null || title.isBlank() ? "工作周报" : title;
        // 文件名做一次清洗：去掉路径分隔符与 Windows 非法字符，避免落盘/下载时出错
        name = name.replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        return R.ok(artifactService.createForPage(userId, name, "docx", content));
    }

    // ==================== 批量预审 ====================

    /** 只读预审，不改流程状态；需 process:review，limit 是本次最多看多少条待办，不传由服务端定。 */
    @Operation(summary = "批量预审待办：按风险排序，附可直接采用的审批意见")
    @GetMapping("/batch-review")
    public R<Map<String, Object>> batchReview(@RequestHeader("X-User-Id") Long userId,
                                              @RequestParam(required = false) Integer limit) {
        return R.ok(batchService.batchReview(userId, limit));
    }

    /** 写操作：真的会逐条通过审批，需 process:review；服务端不信前端结论、重新判一次风险并逐条回报。 */
    @Operation(summary = "批量确认通过：后端逐条重新校验风险，仅仍判定为常规的流程可批量通过")
    @PostMapping("/batch-confirm")
    public R<Map<String, Object>> batchConfirm(@RequestHeader("X-User-Id") Long userId,
                                                @RequestBody Map<String, Object> body) {
        // body 的键：processIds（流程编号列表，单批最多 20 条）、opinion（可选，为空时服务端用「同意。」）
        java.util.List<Long> ids = new java.util.ArrayList<>();
        // processIds 在不同版本前端里可能是 [1,2]，也可能是 ["1","2"]，统一按字符串再转数字
        Object raw = body == null ? null : body.get("processIds");
        if (raw instanceof List<?> list) {
            for (Object one : list) {
                try {
                    ids.add(Long.valueOf(String.valueOf(one)));
                } catch (NumberFormatException ignored) {
                    // 非法编号直接跳过，不中断整批审批
                }
            }
        }
        // opinion 可以不传；为 null 时由服务端用它默认的审批措辞
        String opinion = body == null || body.get("opinion") == null ? null : String.valueOf(body.get("opinion"));
        return R.ok(batchService.batchConfirm(userId, ids, opinion));
    }

    /** 需 process:review；只生成同意/驳回两套措辞和审批要点，不写库也不审批，前端可改完再提交。 */
    @Operation(summary = "起草单条流程的审批意见（同意 / 驳回两种措辞）")
    @PostMapping("/process/{processId}/comment")
    public R<Map<String, Object>> comment(@RequestHeader("X-User-Id") Long userId,
                                          @Parameter(description = "流程ID") @PathVariable Long processId) {
        return R.ok(batchService.comment(userId, processId));
    }

    // ==================== 空闲排期 ====================

    /**
     * 需 meeting:assistant；只算候选时段，不写日历也不占会议室，参会人里一定包含调用者本人。
     * body 可省略：时长默认 60 分钟（夹在 15–480 之间），日期区间默认从明天起 6 天。
     */
    @Operation(summary = "查找共同空闲时段：给出参会人都能参加的前几个候选时间")
    @PostMapping("/free-slot")
    public R<Map<String, Object>> freeSlot(@RequestHeader("X-User-Id") Long userId,
                                           @RequestBody(required = false) Map<String, Object> body) {
        // body 可省略：null 时换成空 Map，后面 params.get(...) 一律返回 null，交给服务端默认值
        Map<String, Object> params = body == null ? Map.of() : body;
        // 日期按 yyyy-MM-dd 传；服务端缺省明天起 6 天，跨度最多只扫 14 天
        // 参会人列表：前端可能传 [1,2] 或 ["1","2"]，统一交给 ids() 转成数字并丢掉非法值
        List<Long> participantIds = ids(params.get("participantIds"));
        // 时长和会议室只认 JSON 数字；传成字符串等其它类型一律当没传（null 交给服务端默认）
        // `x instanceof Number number ? number.intValue() : null` 是「类型判断 + 取值」的简写：
        // 先确认取到的是数字类型，是就直接调 intValue()/longValue() 转成 int/long，不是就返回 null
        Integer duration = params.get("durationMinutes") instanceof Number number ? number.intValue() : null;
        Long roomId = params.get("roomId") instanceof Number number ? number.longValue() : null;
        // suggest 的参数顺序：发起人、参会人、开始日期、结束日期、时长(分钟)、会议室编号
        return R.ok(scheduleService.suggest(userId, participantIds,
                str(params.get("dateFrom")), str(params.get("dateTo")), duration, roomId));
    }

    // ==================== 流程效率 ====================

    /**
     * 需 process:analysis:bottleneck 权限；已办结流程不足 5 条时只回统计和「样本不足」提示，不调模型。
     */
    @Operation(summary = "流程效率分析：统计 + AI 解读卡点与优化动作")
    @GetMapping("/efficiency")
    public R<Map<String, Object>> efficiency(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(miningService.analyze(userId));
    }

    // ==================== 全站搜索 ====================

    /**
     * 需 ai:chat；关键词少于 2 个字直接报错，避免全表模糊匹配。
     * limit 是返回条数上限（默认 30），返回里 total 是命中总数、returned 才是实际条数。
     */
    @Operation(summary = "全站搜索：知识库/公告/任务/流程/会议/文件/笔记")
    @GetMapping("/search")
    public R<Map<String, Object>> search(@RequestHeader("X-User-Id") Long userId,
                                         @RequestParam String keyword,
                                         @RequestParam(required = false) Integer limit) {
        return R.ok(searchService.search(userId, keyword, limit));
    }

    // ==================== 异常检测 ====================

    /** 需 ai:chat；只读扫描，但会把命中的异常去重后写进通知表，写通知失败只记日志、不影响返回。 */
    @Operation(summary = "办公异常扫描：重复报销、大额支出、连续迟到、任务逾期、审批积压、频繁请假")
    @GetMapping("/anomalies")
    public R<Map<String, Object>> anomalies(@RequestHeader("X-User-Id") Long userId) {
        Map<String, Object> result = anomalyService.detect(userId);
        // 扫描结果落通知表：这样刷新/重登后仍能在通知中心看到，不再"刷新就没了"
        try {
            Object raw = result.get("items");
            if (raw instanceof List<?> list && !list.isEmpty()) {
                for (Object one : list) {
                    if (!(one instanceof Map<?, ?> item)) continue;
                    String title = Objects.toString(item.get("title"), Objects.toString(item.get("detail"), "办公异常提醒"));
                    String key = "ANOMALY:" + Objects.toString(item.get("type"), "") + ":"
                            + Objects.toString(item.get("refId"), "");
                    // 通知表 aoa_ai_task_notification：task_id 固定 NULL，run_id 用「ANOMALY:类型:业务编号」做同一条异常的幂等键
                    // INSERT ... SELECT ... WHERE NOT EXISTS：同一用户已有同 run_id 的未读通知就跳过，避免每次刷新重复提醒
                    // 占位符顺序：user_id、run_id、title，再是去重判断用的 user_id、run_id；affected>0 才说明这次新登记
                    int affected = jdbc.update("INSERT INTO aoa_ai_task_notification(user_id,task_id,run_id,title,status,conversation_id,create_time) "
                                    + "SELECT ?,NULL,?,?,'PENDING',NULL,NOW() FROM DUAL "
                                    + "WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_task_notification WHERE user_id=? AND run_id=? AND read_flag=0)",
                            userId, key, title, userId, key);
                    if (affected > 0) log.info("异常扫描落通知 userId={} key={}", userId, key);
                }
            }
        } catch (Exception e) {
            log.warn("异常扫描落通知失败 userId={}: {}", userId, e.getMessage());
        }
        return R.ok(result);
    }

    // ==================== 创新1：事件触发的主动任务 ====================

    /**
     * 需 ai:proactive:view；等不到 48 小时的待办不算积压，扫到符合条件的才登记并异步起分析。
     * 会写库（登记事件），返回本次登记条数；没有新事件时 registered 为 0。
     */
    @Operation(summary = "扫描我名下的主动事件（超时待办/BLOCK预警），AI 自动生成处理意见")
    @PostMapping("/proactive/scan")
    public R<Map<String, Object>> proactiveScan(@RequestHeader("X-User-Id") Long userId) {
        return R.ok(proactiveService.scanMyEvents(userId));
    }

    /** 需 ai:proactive:view；只读分页，page 从 1 开始，实际数据在分析登记时就已经生成好。 */
    @Operation(summary = "我的 AI 主动分析列表")
    @GetMapping("/proactive/list")
    public R<Map<String, Object>> proactiveList(@RequestHeader("X-User-Id") Long userId,
                                                 @RequestParam(defaultValue = "1") Integer page) {
        return R.ok(proactiveService.list(userId, page));
    }

    // ==================== 创新2：经验快路径 ====================

    /**
     * 需 ai:chat；body.input 是用户这句原话，按它算意图键去查经验。
     * 命中会顺手把该条经验的命中次数 +1（写库），没命中返回 hit=false。
     */
    @Operation(summary = "查询同类任务的成功经验（意图命中则给出工具序列建议）")
    @PostMapping("/playbook/match")
    public R<Map<String, Object>> playbookMatch(@RequestHeader("X-User-Id") Long userId,
                                                 @RequestBody Map<String, Object> body) {
        return R.ok(playbookService.match(userId, str(body.get("input"))));
    }

    /** 需 ai:chat；只读，按命中次数倒序取，limit 不传默认 10、最多 30。 */
    @Operation(summary = "热门经验列表")
    @GetMapping("/playbook/list")
    public R<Map<String, Object>> playbookList(@RequestHeader("X-User-Id") Long userId,
                                               @RequestParam(defaultValue = "10") Integer limit) {
        return R.ok(playbookService.list(userId, limit));
    }

    // ==================== 创新3：执行 Trace 回放 ====================

    /**
     * 只读回放：executionId 是提交对话时返回的编号，服务端按当前用户过滤，
     * 查别人的或已删除的会抛「执行记录不存在」。
     */
    @Operation(summary = "执行时间轴回放：模型/工具/确认/产物串成一条链")
    @GetMapping("/execution/{executionId}/trace")
    public R<Map<String, Object>> executionTrace(@RequestHeader("X-User-Id") Long userId,
                                                  @PathVariable String executionId) {
        return R.ok(traceService.timeline(userId, executionId));
    }

    /** 只读，给我最近跑过的执行做回放入口；limit 是条数，不传默认 20。 */
    @Operation(summary = "可回放的执行记录列表")
    @GetMapping("/execution/traces")
    public R<Map<String, Object>> executionTraces(@RequestHeader("X-User-Id") Long userId,
                                                  @RequestParam(defaultValue = "20") Integer limit) {
        return R.ok(traceService.recent(userId, limit));
    }

    // ==================== 创新4：统一工作编排 ====================

    /**
     * 需 ai:chat；当天已经生成过就直接回缓存（fromCache=true），refresh=true 才跳过缓存重算（要调模型，慢）。
     */
    @Operation(summary = "今天该做什么：聚合待办/任务/预警/会议并 AI 排优先级")
    @GetMapping("/today")
    public R<Map<String, Object>> today(@RequestHeader("X-User-Id") Long userId,
                                        @RequestParam(defaultValue = "false") Boolean refresh) {
        // Boolean.TRUE.equals(refresh) 而不是直接 refresh：refresh 可能为 null，这样写既防 null 拆箱异常，又把 null 当 false
        return R.ok(workPlanService.today(userId, Boolean.TRUE.equals(refresh)));
    }

    // ==================== 审批案例回灌（管理动作） ====================

    /** 管理动作：控制器自己先校验 ai:knowledge:manage，再把近期已定案的审批结论写进知识库（写库）。 */
    @Operation(summary = "手动触发审批结论回灌知识库（管理员）")
    @PostMapping("/decision/ingest")
    public R<Map<String, Object>> ingest(@RequestHeader("X-User-Id") Long userId) {
        // 权限在这里拦住：回灌是管理员动作，越权由 PermissionGuard 直接抛业务异常
        permissionGuard.require(userId, "ai:knowledge:manage");
        return R.ok(decisionIngestService.ingestRecent());    }

    // ==================== 参数解析 ====================

    /**
     * 参会人可能是 [1,2] 也可能是 ["1","2"]，统一转成数字，非法值直接丢掉。
     *
     * <p>下面这串是 Java 的 Stream 流式写法，从左到右读就是它做的事：
     * {@code list.stream()} 把列表变成流 → {@code .map(...)} 逐项转换（这里把每项转成数字，转不动的给 null）
     * → {@code .filter(Objects::nonNull)} 丢掉 null（即非法值） → {@code .toList()} 收集回新列表。</p>
     */
    private List<Long> ids(Object raw) {
        // 不是列表（null、字符串等）就当没传，返回空列表，调用方按"没指定参会人"处理
        if (!(raw instanceof List<?> list)) return List.of();
        return list.stream()
                .map(item -> {
                    // Long.parseLong 遇到 "abc" 这类会抛异常，这里捕获后返回 null，交给下一步过滤掉
                    // 不直接抛出，是因为一个非法值不该让整批参会人全部作废
                    try { return Long.parseLong(String.valueOf(item).trim()); }
                    catch (Exception exception) { return null; }
                })
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    /** 取请求体里的字符串并去掉首尾空格；null 原样返回 null，调用方据此判断「前端没传」。 */
    private String str(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }
}
