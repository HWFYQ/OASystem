package com.oacloud.ai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.ai.audit.AiAuditService;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.config.OaAiProperties;
import com.oacloud.ai.tool.AssistantWorkTools;
import com.oacloud.ai.tool.OaTools;
import com.oacloud.ai.tool.RdmTools;
import com.oacloud.ai.tool.SystemTools;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * 【演示功能5·智能问答·工具调用执行】AI 执行服务：把大模型决定调用的工具
 * （查待办审批、查考勤打卡、提交流程、审批、准备邮件等，工具实现在 tool 包）真正跑起来，
 * 全程写 aoa_ai_execution / aoa_ai_execution_action 轨迹表，写操作需用户在页面确认后放行。
 */
@Service
public class AiExecutionService {
    /** 写工具名单：模型提议这些工具时不直接执行，先落成待确认动作，等用户点确认再跑。 */
    private static final Set<String> WRITES = Set.of("submitHolidayProcess", "submitExpenseProcess", "reviewTodoProcess", "prepareMail",
            "handleMyAlert", "saveClosureReport", "generateTodayAlerts", "submitLeaveWithNotice",
            "createMeetingReservation", "createOnlineMeeting", "minuteToTasks");
    /** 直接读写执行主表/动作表（aoa_ai_execution / aoa_ai_execution_action） */
    private final JdbcTemplate jdbc;
    /** 权限校验：提交、订阅、停止、确认动作都按 ai:chat 校验归属 */
    private final PermissionGuard permissions;
    /** 对话服务：拼提示词、挂工具箱、真正调用模型 */
    private final AiAssistantService assistant;
    /** 业务服务内部客户端：装配当前用户上下文数据 */
    private final OaInternalClient client;
    /** AI 配置：工具箱开关与条数上限 */
    private final OaAiProperties properties;
    /** 产物服务：模型要求生成文件时落库 */
    private final AiArtifactService artifacts;
    /** 长文档编排：分段生成正文，绕开单次输出上限 */
    private final AiDocumentComposerService composer;
    /** 文档解析：用户上传的附件先抽文本再进提示词 */
    private final AiDocumentParseService documents;
    /** 表格数据：导出 Excel 时的数据源 */
    private final AiTableDataService tables;
    /** 审计服务：每次执行记一条，便于事后追溯 */
    private final AiAuditService audit;
    /** 轨迹服务：把模型调用、工具执行、确认、产物串成可回放的时间轴 */
    private final AiExecutionTraceService traceService;
    /** 剧本服务：相似目标命中历史成功路径时直接复用 */
    private final AiPlaybookService playbookService;
    /** JSON 序列化：动作参数、工具结果、SSE 事件都用它转文本 */
    private final ObjectMapper mapper;
    /** 事务模板：写执行单与动作记录要一起成功或一起回滚 */
    private final TransactionTemplate tx;
    /** 执行线程池（AiScheduleConfig.aiExecutionExecutor）：工具链异步跑，不占请求线程 */
    private final ExecutorService executor;
    /** 正在跑的执行单：键是 executionId，值是线程池任务句柄，用户点「停止」时按它中断 */
    private final Map<String, Future<?>> runningTasks = new ConcurrentHashMap<>();

    // ==================== SSE 实时通道 ====================

    /** 每个执行中的任务一个事件通道：token 缓存（供迟到的订阅者重放）+ 订阅者列表 */
    private static final class Channel {
        final StringBuffer tokens = new StringBuffer();
        final List<org.springframework.web.servlet.mvc.method.annotation.SseEmitter> emitters =
                new java.util.concurrent.CopyOnWriteArrayList<>();
    }

    /** 各执行单的 SSE 事件通道：键是 executionId，客户端断开后通道保留一小段时间以便重连补发 */
    private final Map<String, Channel> channels = new ConcurrentHashMap<>();

    /** 推事件给全部订阅者；发送失败者（客户端已断开）直接从订阅列表移除，避免无效连接越积越多 */
    private void pushEvent(Channel channel, String event, Object data) {
        // 事件数据先序列化成 JSON 字符串，前端拿到后再 parse，避免直接依赖 Java 对象的序列化格式
        String payload = json(data);
        // 逐个订阅者发送；event 是前端 addEventListener 监听的事件名（token/stage/done）
        for (var emitter : channel.emitters) {
            try {
                emitter.send(org.springframework.web.servlet.mvc.method.annotation.SseEmitter.event()
                        .name(event).data(payload));
            } catch (Exception e) {
                // 单个订阅者发送失败不影响其它订阅者，移除该连接后继续循环
                channel.emitters.remove(emitter);
            }
        }
    }

    /** 执行结束：推最终结果（含 toolCalls/actions）并关闭订阅，前端据此收起进度条 */
    private void finishChannel(Long userId, String id) {
        Channel channel = channels.remove(id);
        if (channel == null) return;
        // 通道已从 channels 移除：之后的订阅者会走 subscribe 的"已结束"分支，直接拿最终结果
        try {
            // 重新读库组装最终详情（含 toolCalls/actions/artifacts），保证与刷新页面看到的一致
            Map<String, Object> finalDetail = detail(userId, id);
            for (var emitter : channel.emitters) {
                try {
                    emitter.send(org.springframework.web.servlet.mvc.method.annotation.SseEmitter.event()
                            .name("done").data(json(finalDetail)));
                } catch (Exception ignored) { }
            }
        } catch (Exception ignored) {
        } finally {
            // 收尾必须 complete 所有连接并清空，否则浏览器会一直挂着等事件
            for (var emitter : channel.emitters) {
                try { emitter.complete(); } catch (Exception ignored) { }
            }
            channel.emitters.clear();
        }
    }

    /**
     * 订阅执行进度（SSE）：前端刷新或断线重连时都会走这里。
     *
     * <p>两种情形分开处理：执行已结束的直接推一次 done 并立即关闭；
     * 仍在执行的先把已生成的 token 整体重放一次（打字机效果不会因为重连而丢内容），
     * 再注册为订阅者继续接收后续 token/stage 事件。</p>
     */
    public org.springframework.web.servlet.mvc.method.annotation.SseEmitter subscribe(Long userId, String executionId) {
        requireUser(userId);
        Map<String, Object> exec = owner(userId, executionId, false);
        // 0L 表示不设服务端超时，执行可能持续数分钟，由 done 事件或前端主动断开结束
        var emitter = new org.springframework.web.servlet.mvc.method.annotation.SseEmitter(0L);
        String status = Objects.toString(exec.get("status"), "");
        Channel channel = channels.get(executionId);
        // 非 RUNNING/QUEUED 说明任务已结束，不会再有后续事件，直接补推一次 done 并关闭
        if (!"RUNNING".equals(status) && !"QUEUED".equals(status)) {
            try {
                emitter.send(org.springframework.web.servlet.mvc.method.annotation.SseEmitter.event()
                        .name("done").data(json(detail(userId, executionId))));
            } catch (Exception ignored) { }
            emitter.complete();
            return emitter;
        }
        // 断线重连时把已生成的全部 token 一次性重放，保证打字机内容不因刷新丢失
        if (channel != null && channel.tokens.length() > 0) {
            try {
                emitter.send(org.springframework.web.servlet.mvc.method.annotation.SseEmitter.event()
                        .name("token").data(json(Map.of("t", channel.tokens.toString()))));
            } catch (Exception ignored) { }
        }
        // 注册为订阅者，并挂上完成/超时/异常三种清理回调，任一触发都把自己移出列表
        channel.emitters.add(emitter);
        Runnable cleanup = () -> channel.emitters.remove(emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());
        return emitter;
    }

    /** 手工构造注入：TransactionTemplate 由事务管理器生成，线程池按 Bean 名取 aiExecutionExecutor（与其它异步任务隔离） */
    public AiExecutionService(JdbcTemplate jdbc, PermissionGuard permissions, AiAssistantService assistant,
                              OaInternalClient client, OaAiProperties properties, AiArtifactService artifacts,
                              AiDocumentComposerService composer, AiDocumentParseService documents,
                              AiTableDataService tables, AiAuditService audit, AiExecutionTraceService traceService,
                              AiPlaybookService playbookService, ObjectMapper mapper, PlatformTransactionManager manager,
                              @Qualifier("aiExecutionExecutor") ExecutorService executor) {
        this.jdbc = jdbc; this.permissions = permissions; this.assistant = assistant; this.client = client;
        this.properties = properties; this.artifacts = artifacts; this.composer = composer; this.documents = documents;
        this.tables = tables; this.audit = audit; this.traceService = traceService;
        this.playbookService = playbookService; this.mapper = mapper;
        this.tx = new TransactionTemplate(manager); this.executor = executor;
    }

    /**
     * 【演示功能5·AI 问答·执行入口】前端发送对话 → 创建执行单 → 排队 → 异步跑。
     *
     * 主流程：
     *  ① 校验 requestKey（防重放，前端每次刷新生成新 key）
     *  ② 同一 key 已执行过直接返回历史结果（幂等）
     *  ③ 同一用户同时最多 3 个执行中（并发限流）
     *  ④ 同一会话同时最多 1 个执行中（避免会话消息乱序）
     *  ⑤ 建 aoa_ai_execution 记录（状态 QUEUED），然后 enqueue 丢给线程池异步跑
     *
     * 所有锁都用 FOR UPDATE 行锁 + 事务包裹，防止并发下双执行。
     */
    public Map<String, Object> submit(Long userId, Map<String, Object> request) {
        // 统一身份校验：要有 ai:chat 权限，且账号可用；后续所有落库操作都基于这个身份
        requireUser(userId);
        // requestKey 是前端每次提交生成的随机串，用来做幂等（同一串重复提交只跑一遍）
        String key = Objects.toString(request.get("requestKey"), "");
        // 格式校验：16~80 位字母数字下划线横线；太短容易撞号，太长多半是伪造
        if (!key.matches("[a-zA-Z0-9_-]{16,80}")) throw new BusinessException("缺少有效请求编号，请刷新页面后重试");
        // 用单元素数组当可变容器：lambda 里不能改外部局部变量，新建的执行单编号要带到事务外再入队
        String[] created = { null };
        // 事务内按「锁用户 → 幂等 → 限流 → 建单」顺序执行，任一步抛异常整体回滚
        Map<String, Object> result = tx.execute(status -> {
            // 先锁 aoa_user 本行，把同一用户的提交串行化，避免并发下校验都通过、双双建单
            jdbc.queryForList("SELECT user_id FROM aoa_user WHERE user_id=? FOR UPDATE", userId);
            // 幂等：aoa_ai_execution 里同一 user_id + request_key 已有记录就直接返回历史详情，前端重发不会跑两遍
            var previous = jdbc.queryForList("SELECT execution_id FROM aoa_ai_execution WHERE user_id=? AND request_key=?", userId, key);
            // 命中历史记录：直接返回那次执行的详情（可能已是最终回答），不再新建执行单
            if (!previous.isEmpty()) return detail(userId, previous.get(0).get("execution_id").toString());
            // 并发限流：同一用户在 aoa_ai_execution 里 QUEUED/RUNNING 的执行单达到 3 条就拒绝，3 是产品定的上限
            if (jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution WHERE user_id=? AND status IN ('QUEUED','RUNNING')", Integer.class, userId) >= 3)
                throw new BusinessException("已有3个任务执行中，请稍后再试");
            // 准备会话：没有会话就新建一个，并把本轮用户消息写进 aoa_ai_message，返回会话编号
            Long conversation = assistant.prepareExecution(userId, request);
            // 锁会话行：同一会话的提交串行化，配合下面的 active_key 检查保证"一个会话同时只跑一个任务"
            jdbc.queryForList("SELECT conversation_id FROM aoa_ai_conversation WHERE conversation_id=? FOR UPDATE", conversation);
            // active_key 存的是会话编号，非空即代表该会话已有活跃执行单，这里再查一次挡掉并发提交
            if (jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution WHERE active_key=?", Integer.class, conversation) > 0)
                throw new BusinessException("当前会话已有任务执行中，请等待完成");
            // 执行单主键：UUID，前端后续靠它订阅 SSE、停止、重新生成
            String id = UUID.randomUUID().toString();
            // 取本轮用户消息ID：就是 prepareExecution 刚插入的那条 role=user 消息（同会话同用户取最大 message_id）
            Long userMessageId = jdbc.queryForObject(
                    "SELECT MAX(message_id) FROM aoa_ai_message WHERE conversation_id=? AND user_id=? AND message_role='user'",
                    Long.class, conversation, userId);
            // 模式统一成大写枚举（CHAT/SUMMARIZE/...），缺省 CHAT，避免大小写导致后续权限判断不一致
            String mode = Objects.toString(request.get("mode"), "CHAT").trim().toUpperCase(Locale.ROOT);
            // 上下文对象：下面序列化成 context_json 存进执行单，重新生成时靠它还原原始请求
            Map<String, Object> context = new LinkedHashMap<>();
            // context_json 存两个键：userMessageId 定位本轮用户消息，turns 是本次执行要带给模型的历史轮次快照
            context.put("userMessageId", userMessageId);
            context.put("turns", assistant.executionContext(conversation, userMessageId));
            // 输入正文取用户消息原文；查不到消息（如只传了附件）就退回请求体里的 content
            String input = userMessageId == null ? Objects.toString(request.get("content"), "")
                    : jdbc.queryForObject("SELECT content FROM aoa_ai_message WHERE message_id=?", String.class, userMessageId);
            // 落 aoa_ai_execution：? 依次对应 execution_id、user_id、conversation_id、mode、request_key、
            // active_key（占位会话id，保证同一会话只允许一个活跃执行）、status、input_content、context_json、version_root_id、version_number
            jdbc.update("INSERT INTO aoa_ai_execution(execution_id,user_id,conversation_id,mode,request_key,active_key,status,input_content,context_json,version_root_id,version_number) VALUES(?,?,?,?,?,?,?, ?,?,?,?)",
                    id, userId, conversation, mode, key, conversation, "QUEUED",
                    input, json(context), id, 1);
            // 把新建的执行单编号带出事务：事务提交后才能丢进线程池
            created[0] = id;
            // 先返回一次详情（此时 QUEUED），前端拿到 executionId 立刻就能订阅 SSE
            return detail(userId, id);
        });
        // 事务提交后才丢线程池：异步线程要能读到刚插入的执行单，否则 execute 的状态 CAS 会落空
        if (created[0] != null) {
            // 重新从库里读执行单，拼成模型需要的请求结构（content/mode/conversationId/历史轮次）
            enqueue(userId, created[0], executionRequest(owner(userId, created[0], false)));
            // 再读一次详情：此时状态可能已是 RUNNING，返回给前端的字段更准
            return detail(userId, created[0]);
        }
        // created 为空说明走了幂等分支，result 就是那条历史执行的详情
        return result;
    }

    /**
     * 【演示功能5·AI 问答·执行核心】真正让模型跑起来。
     * 状态从 QUEUED → RUNNING，创建 SSE 通道，然后：
     *
     *  ① 构造工具实例 OaTools / RdmTools / SystemTools / AssistantWorkTools
     *     - 每个工具都挂了 observe 回调（写轨迹表 + 推 SSE stage 事件）
     *     - 写操作（submitHolidayProcess / reviewTodoProcess 等）挂 confirmWrites → propose 进人工确认队列
     *     - cancelWhen 每次工具调用前检查用户是否点了"停止"
     *  ② assistant.executionChatStream 调大模型，流式 token 一边生成一边通过 SSE 打字机效果推给前端
     *  ③ 模型决定调用工具 → OaTools 拦截 → propose → 前端弹出"确认执行" → 用户确认 → decide 放行 → 工具真正执行
     *  ④ 异常处理：取消置 STOPPED，失败置 FAILED（不自动重试，避免重复触发外部写操作）
     */
    private void execute(Long userId, String id, Map<String, Object> request) {
        // 状态 CAS：只有 QUEUED 能改成 RUNNING，防止 enqueue 后被重复执行
        if (jdbc.update("UPDATE aoa_ai_execution SET status='RUNNING',result_json=?,update_time=NOW() WHERE execution_id=? AND status='QUEUED'",
                json(Map.of("stage", "GENERATING")), id) != 1) return;
        // traces = 本次执行的工具调用轨迹，每条写入 aoa_ai_execution_action 并推给前端
        // traces = 本次执行的工具调用轨迹，每调一次工具往里加一条（同时写库并推给前端）
        var traces = new ArrayList<Map<String, Object>>();
        // cancelled 是个动态检查点：线程被中断，或库里状态已不是 QUEUED/RUNNING，就认为用户点了停止
        BooleanSupplier cancelled = () -> Thread.currentThread().isInterrupted() || isStopped(id);
        // 取（或新建）这条执行单的 SSE 通道：token 缓冲 + 订阅者列表，供迟到的订阅者重放
        Channel channel = channels.computeIfAbsent(id, k -> new Channel());
        // observe 回调：每次工具执行完被工具类回调一次，负责写审计、更新轨迹、推 SSE
        java.util.function.Consumer<Map<String, Object>> observe = trace -> {
            // 每次工具调用前先查一次是否已停止，停止就抛取消异常，让上层把执行单置 STOPPED
            if (cancelled.getAsBoolean()) throw new CancellationException("任务已停止");
            // 写审计：userId + 会话ID + 工具轨迹（model 传 null，工具调用不属于某次模型调用）
            audit.logToolCall(userId, ((Number) request.get("conversationId")).longValue(), null, trace);
            // 把本次工具轨迹追加到内存列表，后面统一回传给前端和模型
            traces.add(trace);
            // 中间态落库：result_json 存上 toolCalls，刷新页面也能看到"已经调了哪些工具"
            jdbc.update("UPDATE aoa_ai_execution SET result_json=?,update_time=NOW() WHERE execution_id=? AND status='RUNNING'",
                    json(Map.of("toolCalls", traces, "stage", "GENERATING")), id);
            // 推 SSE stage 事件：前端据此刷新工具调用列表，stage=GENERATING 表示还在生成
            pushEvent(channel, "stage", Map.of("toolCalls", traces, "stage", "GENERATING"));
        };
        // progress 回调：工具开始执行时被调用，把中文标签推给前端显示"AI 正在做什么"
        java.util.function.Consumer<String> progress = label -> {
            // 与 observe 同样的停止检查：用户点了停止就不再往下跑
            if (cancelled.getAsBoolean()) throw new CancellationException("任务已停止");
            // 落库中间态：stage=TOOL + stageLabel（如"查待办审批"），刷新页面也能看到当前阶段
            jdbc.update("UPDATE aoa_ai_execution SET result_json=?,update_time=NOW() WHERE execution_id=? AND status='RUNNING'",
                    json(Map.of("toolCalls", traces, "stage", "TOOL", "stageLabel", label)), id);
            // 推 SSE stage 事件：前端把 stageLabel 显示在进度条上
            pushEvent(channel, "stage", Map.of("toolCalls", traces, "stage", "TOOL", "stageLabel", label));
        };
        // ── 构造工具实例并挂拦截器 ──
        // OaTools 包装：所有 @Tool 方法（查待办/查考勤/提交流程/审批）在真正执行前会先过 confirmWrites，
        // 白名单里的写操作（submitHolidayProcess / reviewTodoProcess 等）会被 propose 拦截进人工确认队列，
        // 用户在前端点"确认执行"后由 decide() 放行；只读工具直接放行。
        OaTools tools = new OaTools(client, permissions, properties, userId, observe)
                // cancelWhen：每次工具调用前先问一句"是否已停止"；onStart：工具开始时推一次进度标签
                .cancelWhen(cancelled).onStart(progress)
                // confirmWrites：写工具（提交流程/审批等）不直接执行，先交给 propose 落成待确认动作
                .confirmWrites((tool, args) -> propose(userId, id, tool, args));
        // 重新生成时 readOnly：不触发任何写操作，只读工具照常跑（适合"再生成一次答案"场景）
        if (Boolean.TRUE.equals(request.get("regeneration"))) tools.readOnly();
        // 研发经营工具箱：同样挂轨迹回调与写操作确认（处理预警、存结项报告都要用户确认）
        RdmTools rdmTools = new RdmTools(client, properties, userId, observe)
                .confirmWrites((tool, args) -> propose(userId, id, tool, args));
        // 系统工具箱：只有工资条、通讯录两个只读工具，不需要确认与轨迹回调
        SystemTools systemTools = new SystemTools(client, properties, userId);
        // ── 真正跑大模型 ──
        // executionChatStream 内部会：拼 system prompt（含模式能力）→ 调 completionService →
        // 模型返回工具调用 → tools/@Tool 注解方法被拦截 → confirmWrites → propose 或直接执行 →
        // 结果喂回模型继续生成 → 最终输出答案文本
        // token lambda 每收到一个流式 token 就推 SSE 给前端实现打字机效果
        try {
            // 异步线程里再校验一次身份：提交时校验过，但排队期间账号可能被停用
            requireUser(userId);
            // 产物/文档/表格工具箱：负责生成文件、解析附件、导出 Excel，同样挂取消、进度、轨迹回调
            var work = new AssistantWorkTools(userId, id, artifacts, client, permissions,
                    (tool, args) -> propose(userId, id, tool, args)).composer(composer).documents(documents).tables(tables)
                    .cancelWhen(cancelled).onStart(progress).observe(observe);
            // 排队期间用户可能已经点了停止，这里再查一次，避免白跑一次模型调用
            if (cancelled.getAsBoolean()) throw new CancellationException("任务已停止");
            // 【Playbook 快路径】命中历史成功经验时，把工具序列作为提示注入，让模型直接复用已验证的路径
            String inputText = String.valueOf(request.get("content"));
            // 按用户输入匹配历史成功剧本：返回 hit（是否命中）、toolSequence（工具序列）、intentKey 等
            Map<String, Object> playbook = playbookService.match(userId, inputText);
            // 默认用原请求；命中剧本时换成增强后的副本，不污染调用方传进来的 Map
            Map<String, Object> effectiveRequest = request;
            if (Boolean.TRUE.equals(playbook.get("hit"))) {
                // 浅拷贝一份再追加提示，原请求保持不变（重试/幂等分支可能还要用）
                effectiveRequest = new LinkedHashMap<>(request);
                // playbookHint 会拼进系统提示词，告诉模型"上次这条路径成功了，照它走"
                effectiveRequest.put("playbookHint", "已有同类任务的成功经验，工具序列为："
                        + playbookService.formatSequence(playbook.get("toolSequence"))
                        + "。优先复用这条路径，不要重新摸索；仍需遵守所有权限与确认规则。");
                // 时间轴 seq=1：记一条"命中经验快路径"，带上意图键与命中次数，便于回放时看清依据
                traceService.add(id, userId, 1, "PLAYBOOK", "命中经验快路径",
                        Map.of("intentKey", playbook.get("intentKey"), "hitCount", playbook.get("hitCount")), 0, null);
            }
            // 时间轴 seq=2：记一条"调用大模型"，detail 里带 mode，方便对照是哪种对话模式
            traceService.add(id, userId, 2, "MODEL", "调用大模型（工具模式）",
                    Map.of("mode", Objects.toString(request.get("mode"), "default")), 0, null);
            // 真正跑模型：内部会拼系统提示词 → 模型决定调哪个工具 → 工具执行结果回灌 → 生成最终回答
            // token 回调每收到一个流式字就追加到通道缓冲并推 SSE，前端据此做打字机效果
            var result = new LinkedHashMap<>(assistant.executionChatStream(userId, effectiveRequest, tools, rdmTools, systemTools, work,
                    token -> {
                        // 先存进通道缓冲：断线重连时能把已经吐出的字整体重放
                        channel.tokens.append(token);
                        // 再推给当前在线订阅者：事件名 token，data 是 {"t": 这段文字}
                        pushEvent(channel, "token", Map.of("t", token));
                    }));
            // 告诉前端这次有没有命中剧本，页面可以显示"复用了历史经验"
            result.put("playbookHit", Boolean.TRUE.equals(playbook.get("hit")));
            // 模型跑完后再查一次停止标记：用户中途点了停止就不落正式回答
            if (cancelled.getAsBoolean()) throw new CancellationException("任务已停止");
            // 清洗编造链接，并把回答文字里的产物名替换成可点击的在线预览链接（新标签页打开）
            if (result.get("content") instanceof String content)
                result.put("content", linkArtifacts(com.oacloud.ai.util.ModelTextSanitizer.clean(
                        correctMeetingFacts(id, content)), userId, id));
            // 把工具轨迹一并放进结果，前端刷新后仍能看到这轮调了哪些工具
            result.put("toolCalls", traces);
            // 有挂起的人工确认动作（status=PENDING）→ 执行单状态 WAITING_CONFIRMATION，
            // 前端会弹出确认按钮；没有挂起就直接 SUCCEEDED
            completeExecution(userId, id, result, pending(id) ? "WAITING_CONFIRMATION" : "SUCCEEDED");
        } catch (CancellationException e) {
            // 用户主动停止：状态置 STOPPED，迟到的模型结果整段丢弃，不写回会话
            fail(id, "已停止生成，未保存迟到的模型结果", "STOPPED");
        } catch (Exception e) {
            // 其它异常一律置 FAILED：远程写操作可能已经发生，绝不自动重试，只提示用户核对
            fail(id, "执行未完成：" + message(e) + "。不会自动重试，请核对执行记录。", "FAILED");
        } finally {
            // 无论成功失败都要收尾：推 done 事件并关闭所有 SSE 连接，否则前端进度条一直转
            finishChannel(userId, id);
        }
    }

    /** 执行结果里的 charts / sources 是 List&lt;Map&gt;，从 Map 里取出时做一次安全转型 */
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> mapList(Object value) {
        // charts/sources 来自历史 result_json，可能是 null、字符串或其它结构，不是 List 就按空列表处理
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object item : list) {
            // 只收 Map 元素，字符串/null 直接跳过，避免下游按 Map 取值时 ClassCastException
            if (item instanceof Map<?, ?> map) rows.add((Map<String, Object>) map);
        }
        return rows;
    }

    /**
     * 收尾落库：把回答正文与 charts/sources 存成会话消息，再把执行单置为最终状态。
     * 先锁会话行再校验状态，保证与用户"确认/删除"操作串行，不会出现状态互相覆盖。
     * 若还有挂起的人工确认动作，状态停在 WAITING_CONFIRMATION，等用户点确认后再由 settle 收敛。
     */
    private void completeExecution(Long userId, String id, Map<String, Object> result, String state) {
        tx.executeWithoutResult(status -> {
            // 锁会话行后重读执行单：与用户的确认/删除操作串行，避免状态互相覆盖
            var row = lockConversation(userId, id);
            // 状态可能已被停止或对账改走，只有仍是 RUNNING 才允许落正式回答（否则直接放弃）
            if (!"RUNNING".equals(row.get("status"))) return;
            // 把回答正文、模型名、图表、数据来源存成一条 assistant 消息，返回消息主键
            Long messageId = assistant.saveExecutionReply(
                    ((Number) row.get("conversation_id")).longValue(), userId,
                    Objects.toString(result.get("content"), ""), Objects.toString(result.get("model"), null),
                    mapList(result.get("charts")), mapList(result.get("sources")));
            // 复制一份结果再补 messageId：不直接改入参，避免调用方拿到被改过的对象
            Map<String, Object> stored = new LinkedHashMap<>(result);
            // 先删掉可能存在的旧 messageId，保证下面 put 的位置和值唯一
            stored.remove("messageId");
            stored.put("messageId", messageId);
            // 落终态：? 依次是 status、result_json、assistant_message_id、execution_id；
            // 同时清空 active_key，释放"该会话允许一个活跃执行"的占用
            jdbc.update("UPDATE aoa_ai_execution SET status=?,active_key=NULL,result_json=?,assistant_message_id=?,update_time=NOW() "
                            + "WHERE execution_id=? AND status='RUNNING'", state, json(stored), messageId, id);
            // 【Trace 回放补齐】回答落库 + 本次生成的产物一起写入时间轴
            List<Map<String, Object>> files = artifacts.list(userId, id);
            // 时间轴 seq=3：记一条"产物生成"，带上消息ID、产物数量与最终状态
            traceService.add(id, userId, 3, "ARTIFACT", "回答落库与产物生成",
                    Map.of("messageId", messageId, "artifacts", files.size(), "state", state), 0,
                    Objects.toString(result.get("model"), null));
            // 时间轴 seq=4：收尾节点，记录这次执行以什么状态结束
            traceService.add(id, userId, 4, "END", "执行结束：" + state, Map.of("state", state), 0, null);
        });
    }

    /**
     * 人工确认闸门：模型想执行写操作时不直接执行，先在这里落一条 PENDING 动作，把参数原样存下来。
     *
     * <p>三条约束：①白名单外或工具总开关关闭时直接拒绝；②同样参数重复提议只返回原动作编号，
     * 不会生成两条待确认（模型有时会重复调用同一工具）；③单次执行最多 5 个待确认动作。
     * 返回文案刻意强调"待确认、尚未执行"，防止模型在回答里谎称已完成。</p>
     */
    public String propose(Long userId, String id, String tool, Map<String, Object> args) {
        // 身份校验：没有 ai:chat 就不能借工具写数据
        requireUser(userId);
        // 先读一次执行单快照（不加锁）：后面的几条前置校验都基于它
        var snapshot = owner(userId, id, false);
        // 执行单已结束（停止/失败/成功）时不再接受新的待确认动作，避免迟到动作复活
        if (!"RUNNING".equals(snapshot.get("status"))) throw new BusinessException("执行已结束");
        // 重新生成（version_number>1）只允许更新回答和文件，不能再提交新的业务写操作，避免重复落地
        if (((Number) snapshot.get("version_number")).intValue() > 1)
            throw new BusinessException("重新生成仅更新回答和文件，不会重新提交业务操作；需要新操作请发送新消息");
        // 工具总开关关闭，或工具不在写白名单里，一律拒绝（挡住模型自创工具名或调用不该调的工具）
        if (!properties.isToolsEnabled() || !WRITES.contains(tool)) throw new BusinessException("此工具不可执行");
        // 邮件先预检：动作只能是 SEND/DRAFT、正文不能为空，并调邮件服务 validate 只校验不发送
        if ("prepareMail".equals(tool)) {
            // 发邮件属于草稿类能力，需要 ai:draft 权限
            permissions.require(userId, "ai:draft");
            // action 只能是 SEND（直接发）或 DRAFT（存草稿），其它值说明模型给错了参数
            if (!Set.of("SEND", "DRAFT").contains(Objects.toString(args.get("action"), ""))) throw new BusinessException("请选择邮件草稿或发送");
            // 正文为空直接拒绝：空邮件发出去没有意义，也容易是模型漏参
            if (Objects.toString(args.get("content"), "").isBlank()) throw new BusinessException("邮件正文不能为空");
            // 复制一份参数再补 authorized=true，只用于远端校验，不写回原参数
            var validation = new LinkedHashMap<>(args);
            validation.put("authorized", true);
            // 调邮件服务 validate：账号可用性、收件人合法性都由远端判定，这里只校验不发送
            client.scheduledMail(userId, "validate", validation);
        }
        return tx.execute(status -> {
            // 事务内重新加锁读执行单，防止上面校验通过后状态被并发改掉
            var execution = owner(userId, id, true);
            // 二次确认仍在 RUNNING，否则回滚（CAS 前移，减少脏写）
            if (!"RUNNING".equals(execution.get("status"))) throw new BusinessException("执行已结束");
            // 会议类操作先校正参会人：模型经常编 userId，以用户原话里提到的真实员工为准
            Map<String, Object> corrected = realParticipants(tool, args, Objects.toString(execution.get("input_content"), ""), userId);
            // 参数原样序列化存库，用户确认时再按同样结构还原，保证"页面看到的参数就是要执行的参数"
            String encoded = json(corrected);
            // 幂等：aoa_ai_execution_action 里同执行单、同工具、参数完全一致时，复用已有动作号不再新建
            var previous = jdbc.queryForList("SELECT action_id,args_json FROM aoa_ai_execution_action WHERE execution_id=? AND tool_name=?", id, tool);
            // 逐条比对 JSON 文本，完全相同就返回原动作号，避免页面上出现两条一样待确认
            for (var row : previous) if (encoded.equals(row.get("args_json"))) return "待确认，尚未执行。操作编号：" + row.get("action_id");
            // 单个执行单最多 5 个待确认动作：再多用户也核不过来，且容易被模型刷屏
            if (jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution_action WHERE execution_id=?", Integer.class, id) >= 5)
                throw new BusinessException("每次最多准备5个待确认操作");
            // 动作主键：UUID，用户点确认时前端回传 actionId
            String action = UUID.randomUUID().toString();
            // 落 aoa_ai_execution_action：? 依次是 action_id、execution_id、user_id、tool_name；status 固定 PENDING 表示待用户确认
            jdbc.update("INSERT INTO aoa_ai_execution_action(action_id,execution_id,user_id,tool_name,args_json,status) VALUES(?,?,?,?,?,'PENDING')",
                    action, id, userId, tool, encoded);
            // 返回给模型的文案：明确"尚未执行"，防止模型在回答里谎称操作已完成
            return "待确认，尚未执行。请用户在页面核对参数并点击确认，不要声称已完成。操作编号：" + action;
        });
    }

    /** 用待确认会议动作的参数校正正文：模型常把时间算错，或在会议还没创建时就报出会议号 */
    private String correctMeetingFacts(String id, String content) {
        // 只认仍待确认的会议动作：已经执行完的会议有真实回执，不需要再校正
        var rows = jdbc.queryForList("SELECT args_json FROM aoa_ai_execution_action WHERE execution_id=? "
                + "AND status='PENDING' AND tool_name IN ('createOnlineMeeting','createMeetingReservation') LIMIT 1", id);
        if (rows.isEmpty()) return content;
        Map<String, Object> args = object(rows.get(0).get("args_json"));
        return com.oacloud.ai.util.MeetingFactCorrector.correct(content,
                Objects.toString(args.get("startTime"), ""), Objects.toString(args.get("endTime"), ""));
    }

    /**
     * 会议类写操作的参会人校正与校验。
     *
     * <p>模型经常自己编 userId（例如把「何雨、成毅」写成 535、536），这里先问库
     * 「用户原话里出现了哪些在职员工的姓名」，用真实编号覆盖模型参数；覆盖不到时
     * 再校验编号是否都存在且在职，不合格就当场拒绝，别等用户点了确认才失败。</p>
     */
    private Map<String, Object> realParticipants(String tool, Map<String, Object> args, String input, Long hostId) {
        if (!"createOnlineMeeting".equals(tool) && !"createMeetingReservation".equals(tool)) return args;
        Map<String, Object> result = args;
        // INSTR 全名匹配，避免 SQL 里拼 LIKE 的通配符；只认在职账号
        if (input != null && !input.isBlank()) {
            List<Long> mentioned = jdbc.queryForList(
                    "SELECT user_id FROM aoa_user WHERE account_status='ACTIVE' AND INSTR(?, user_realname) > 0",
                    Long.class, input);
            // 主持人自己不进参会人列表：建会时 hostUserId 已经是本人
            List<Long> people = mentioned.stream().filter(id -> id != null && !id.equals(hostId)).distinct().toList();
            if (!people.isEmpty()) {
                result = new LinkedHashMap<>(args);
                result.put("participantIds", people);
            }
        }
        // 编号必须真实在职：不存在的一次性列出来，让模型回到通讯录重新查
        if (result.get("participantIds") instanceof List<?> ids && !ids.isEmpty()) {
            List<Long> active = jdbc.queryForList("SELECT user_id FROM aoa_user WHERE account_status='ACTIVE'", Long.class);
            List<Long> unknown = ids.stream()
                    .filter(Number.class::isInstance)
                    .map(Number.class::cast)
                    .map(Number::longValue)
                    .filter(id -> !active.contains(id))
                    .toList();
            if (!unknown.isEmpty()) {
                throw new BusinessException("参会人编号不存在或不是在职账号："
                        + unknown.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining("、"))
                        + "。请先用 searchContacts 按姓名查到真实 userId 再预约");
            }
        }
        return result;
    }

    /** 用户主动停止：置 STOPPED 并取消挂起动作，再中断线程池里的任务（双保险，跨实例也能生效） */
    public Map<String, Object> stop(Long userId, String id) {
        // 身份校验：只能停止属于当前用户的执行单
        requireUser(userId);
        // 事务内把状态 CAS 改成 STOPPED 并作废待确认动作；即使任务在别的实例上跑，那边也会轮询到
        tx.executeWithoutResult(status -> stopLocked(userId, id, "已停止生成，未保存迟到的模型结果"));
        // 再中断本实例线程池里的任务：立即结束模型调用，不用等下一个检查点
        Future<?> task = runningTasks.remove(id);
        // task 为 null 说明任务不在本实例（或已结束），中断跳过即可
        if (task != null) task.cancel(true);
        // 返回停止后的详情，前端据此把按钮切成"已停止"
        return detail(userId, id);
    }

    /**
     * 重新生成：不复用旧执行单，而是以原执行单为父节点新建一个"版本"。
     *
     * <p>几处关键判断：①同一 requestKey 重复提交时，校验是否属于同一版本链、父节点是否一致，
     * 不一致就拒绝，防止把别人的重放请求当成自己的；②原任务还在跑就先要求停止；
     * ③同一版本链里若有 EXECUTING/DELIVERING 的动作（可能已在远端生效），禁止重新生成，
     * 否则会出现"重新生成后旧动作又落地"的错乱；④把版本链里所有 PENDING 动作作废，
     * 明确告知用户这些操作不会再执行。</p>
     */
    public Map<String, Object> regenerate(Long userId, String id, String requestKey) {
        // 身份校验：只能重新生成自己的执行单
        requireUser(userId);
        // requestKey 防重复点击：格式与 submit 一致，前端每次点"重新生成"会换一个新串
        if (requestKey == null || !requestKey.matches("[a-zA-Z0-9_-]{16,80}"))
            throw new BusinessException("缺少有效请求编号，请刷新页面后重试");
        // 同 submit：用单元素数组把新执行单编号带出事务，供事务外入队
        String[] created = { null };
        Map<String, Object> result = tx.execute(status -> {
            // 与 submit 相同先锁用户行，再按会话锁顺序锁原执行单；重放校验与版本号计算都在同一事务里完成
            jdbc.queryForList("SELECT user_id FROM aoa_user WHERE user_id=? FOR UPDATE", userId);
            // 锁会话行并重读原执行单：防止与确认/删除/收尾并发，同时拿到权威状态
            var original = lockConversation(userId, id);
            // 查这个 requestKey 是否已经被用过（可能是重复点击，也可能是伪造重放）
            var duplicate = jdbc.queryForList("SELECT execution_id FROM aoa_ai_execution WHERE user_id=? AND request_key=?", userId, requestKey);
            // requestKey 已被用过：只有"属于同一条版本链 + 父节点就是本次 id"才认作自己的重放，否则拒绝
            if (!duplicate.isEmpty()) {
                // 取出那条已存在的执行单，检查它的版本链根与父节点
                var previous = owner(userId, duplicate.get(0).get("execution_id").toString(), false);
                if (!Objects.equals(previous.get("version_root_id"), original.get("version_root_id"))
                        || !id.equals(metadata(previous).get("parentExecutionId")))
                    throw new BusinessException("请求编号已用于其他操作，请刷新后重试");
                // 确认是自己的重放：直接返回那次执行的结果，不再新建版本
                return detail(userId, previous.get("execution_id").toString());
            }
            // 原任务还在排队或执行，先要求用户停止，否则两份回答会同时写回同一会话
            if (Set.of("QUEUED", "RUNNING").contains(original.get("status").toString()))
                throw new BusinessException("请先停止生成，再重新生成");
            // 缺原始输入或缺历史轮次就没法重建提示词，直接拒绝并让用户发新消息
            if (original.get("input_content") == null || metadata(original).get("turns") == null)
                throw new BusinessException("旧执行记录缺少原始上下文，请发送新消息");
            // 原执行单所属会话：新版本要写回同一个会话，用户看到的是同一个对话
            Long conversationId = ((Number) original.get("conversation_id")).longValue();
            // 会话维度限流：该会话只要还有 QUEUED/RUNNING，就不允许再起一个
            if (jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution WHERE conversation_id=? AND status IN ('QUEUED','RUNNING')",
                    Integer.class, conversationId) > 0) throw new BusinessException("当前会话已有任务执行中，请等待完成");
            // 用户维度限流：与 submit 同一口径，最多 3 个执行中
            if (jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution WHERE user_id=? AND status IN ('QUEUED','RUNNING')",
                    Integer.class, userId) >= 3) throw new BusinessException("已有3个任务执行中，请稍后再试");
            // 原执行单的 context_json：含 turns（历史轮次）、userMessageId、父版本等信息
            Map<String, Object> oldMeta = metadata(original);
            // 版本链根：首次执行的 execution_id 会成为整条链的 root，没有则用当前 id 兜底
            String root = Objects.toString(original.get("version_root_id"), id);
            // 版本链里有 EXECUTING/DELIVERING 的动作说明远端可能已受理，此时重新生成会出现旧动作与新回答错乱
            if (jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution_action a JOIN aoa_ai_execution e ON a.execution_id=e.execution_id "
                    + "WHERE e.version_root_id=? AND a.status IN ('EXECUTING','DELIVERING')", Integer.class, root) > 0)
                throw new BusinessException("业务操作正在执行或回执待确认，请核对完成后再重新生成");
            // 旧版本所有 PENDING 动作统一作废（CANCELLED），用户不会在重新生成后再点到上一版残留的确认
            jdbc.update("UPDATE aoa_ai_execution_action SET status='CANCELLED',result_text='回答已重新生成，此操作已失效且未执行',update_time=NOW() "
                    + "WHERE status='PENDING' AND execution_id IN (SELECT execution_id FROM aoa_ai_execution WHERE version_root_id=?)", root);
            // 旧版本若停在"等待确认"，动作已全部作废，状态一并推进成 SUCCEEDED，避免一直挂在待确认
            jdbc.update("UPDATE aoa_ai_execution SET status='SUCCEEDED',update_time=NOW() WHERE version_root_id=? AND status='WAITING_CONFIRMATION'", root);
            // 版本号取同链最大值 +1；COALESCE 把没有版本号的首条记录兜成 0，保证第一次重新生成得到 2
            int version = jdbc.queryForObject("SELECT COALESCE(MAX(version_number),0)+1 FROM aoa_ai_execution WHERE version_root_id=?",
                    Integer.class, root);
            // 新版本执行单的主键：UUID，与前一条共用同一个版本链根
            String next = UUID.randomUUID().toString();
            // 新执行单继承原输入与上下文，只换 parentExecutionId/versionNumber，requestKey 用本次新的
            Map<String, Object> context = new LinkedHashMap<>(oldMeta);
            // parentExecutionId 指向被重新生成的那一条，回放时能画出"哪一版由谁生成"
            context.put("parentExecutionId", id);
            context.put("versionNumber", version);
            // 落新执行单：字段与 submit 完全一致，只是 version_number=version、version_root_id=root
            jdbc.update("INSERT INTO aoa_ai_execution(execution_id,user_id,conversation_id,mode,request_key,active_key,status,input_content,context_json,version_root_id,version_number) "
                            + "VALUES(?,?,?,?,?,?,?, ?,?,?,?)", next, userId, conversationId, original.get("mode"), requestKey,
                    conversationId, "QUEUED", original.get("input_content"), json(context), root, version);
            // 把新版本编号带出事务，提交后再入队
            created[0] = next;
            // 先返回 QUEUED 详情，前端拿到新的 executionId 立刻订阅 SSE
            return detail(userId, next);
        });
        // 事务提交后重建请求并入队；重建时会自动带上历史操作回执（version_number>1 分支）
        if (created[0] != null) {
            enqueue(userId, created[0], executionRequest(owner(userId, created[0], false)));
            return detail(userId, created[0]);
        }
        // 走的是重放分支，result 就是那条已有执行的详情
        return result;
    }

    /**
     * 投递到线程池异步执行：FutureTask 存进 runningTasks，供"停止"时精确中断；
     * 线程池满时立刻把执行单置 FAILED 并提示用新消息重试（不静默丢任务，避免前端一直转圈）。
     */
    private void enqueue(Long userId, String id, Map<String, Object> safe) {
        // FutureTask 包一层：既能提交给线程池，也能在"停止"时用 cancel(true) 精确中断这个任务
        FutureTask<Void> task = new FutureTask<>(() -> {
            try { execute(userId, id, safe); }
            // 无论成功失败都把自己从运行表里摘掉，避免 runningTasks 里留垃圾
            finally { runningTasks.remove(id); }
            // 无返回值：执行结果都写在库里，不需要 Future 携带
            return null;
        });
        // 先登记再提交：提交瞬间用户就可能点停止，必须先能按 id 找到这个 Future
        runningTasks.put(id, task);
        try { executor.execute(task); }
        catch (RejectedExecutionException exception) {
            // 线程池队列满：立刻把执行单置 FAILED 并提示换新消息，不能静默丢任务让前端一直转圈
            runningTasks.remove(id);
            fail(id, "执行队列已满，请稍后使用新消息重试", "FAILED");
        }
    }

    /**
     * 从库里重建执行请求：重新生成时额外带上历史操作回执，
     * 让模型知道上一版已经执行过哪些写操作，避免重复提交同一件事。
     */
    private Map<String, Object> executionRequest(Map<String, Object> row) {
        var safe = new LinkedHashMap<String, Object>();
        // 从 aoa_ai_execution 行重建请求：content/mode/conversationId 是模型生成所需的最小输入
        safe.put("content", row.get("input_content"));
        safe.put("mode", row.get("mode"));
        safe.put("conversationId", row.get("conversation_id"));
        // contextTurns：提交时存下的历史轮次快照，重新生成时用它还原同一段上下文
        safe.put("contextTurns", metadata(row).get("turns"));
        // version_number>1 即重新生成：标记 regeneration 让工具层只读，并把历史回执带给模型
        if (((Number) row.get("version_number")).intValue() > 1) {
            safe.put("regeneration", true);
            // aoa_ai_execution_action 联 aoa_ai_execution：同版本链下非 PENDING 的动作按更新时间倒序取最近 20 条
            safe.put("operationReceipts", jdbc.queryForList("SELECT a.tool_name,a.args_json,a.status,a.result_text FROM aoa_ai_execution_action a "
                    + "JOIN aoa_ai_execution e ON a.execution_id=e.execution_id WHERE e.version_root_id=? AND a.status<>'PENDING' "
                    + "ORDER BY a.update_time DESC LIMIT 20", row.get("version_root_id")));
        }
        // 返回的 Map 直接喂给 execute，键名与 submit 阶段的请求体保持一致
        return safe;
    }

    /**
     * 用户确认/取消待执行操作，这是"AI 不擅自写数据"的最后一道闸门。
     *
     * <p>实现上刻意把"改状态"和"调远端"分成两段：先在事务里把 PENDING 改成 EXECUTING
     * 并释放行锁，再去做远程调用——绝不跨远程 I/O 持有数据库锁，否则一次慢请求会拖住整条会话。
     * 状态改成 EXECUTING 后即使用户重复点击，第二次也拿不到 PENDING 行，天然幂等。</p>
     *
     * <p>失败语义按工具区分：邮件类超时不代表没发出去，所以置 DELIVERING 等对账而不是 FAILED；
     * 其余工具置 FAILED 并明确提示"系统不会重发"，让用户去业务侧核对。</p>
     */
    public Map<String, Object> decide(Long userId, String id, String actionId, boolean approved) {
        // 身份校验：只能确认自己的执行单下的动作
        requireUser(userId);
        // 事务内只做"状态迁移 + 取参数"：先把 PENDING 抢成 EXECUTING，再放锁去做远程调用
        var action = tx.execute(status -> {
            // 锁会话行并重读执行单：与"停止/删除/重新生成"按同一加锁顺序，避免死锁
            var execution = lockConversation(userId, id);
            // 只有已结束的执行单才允许确认动作（还在生成说明动作还没定下来）
            if (!Set.of("WAITING_CONFIRMATION", "SUCCEEDED", "COMPLETED_WITH_ERRORS").contains(execution.get("status")))
                throw new BusinessException("任务尚未结束或执行异常，不可确认操作");
            // 按 action_id + execution_id + user_id 三条件查并加行锁：顺带挡住越权确认别人的动作
            var actions = jdbc.queryForList("SELECT * FROM aoa_ai_execution_action WHERE action_id=? AND execution_id=? AND user_id=? FOR UPDATE", actionId, id, userId);
            // 查不到说明动作不存在或不属于当前用户，直接拒绝
            if (actions.isEmpty()) throw new BusinessException("操作不存在或无权访问");
            // 取出这一行动作记录（工具名、参数、原状态都在里面）
            var row = actions.get(0);
            // 已经不是 PENDING（已被取消/对账收敛/重复点击）就什么都不做，天然幂等
            if (!"PENDING".equals(row.get("status"))) return null;
            // 用户点了取消：直接把动作标 CANCELLED 并写回执，然后结束
            if (!approved) {
                finishAction(userId, id, actionId, "PENDING", "CANCELLED", "用户已取消，未执行");
                return null;
            }
            // 管理员可能中途关了工具开关，这时不允许再执行任何写操作
            if (!properties.isToolsEnabled()) throw new BusinessException("管理员已关闭工具执行");
            // 执行单的模式决定权限码：SUMMARIZE 需要 ai:summarize，其它生成类（草稿/汇报）需要 ai:draft
            String mode = Objects.toString(execution.get("mode"), "CHAT");
            if (!"CHAT".equals(mode)) permissions.require(userId, "SUMMARIZE".equals(mode) ? "ai:summarize" : "ai:draft");
            // create_time 类型随 JDBC 驱动/配置在 Timestamp 与 LocalDateTime 间变化，禁止强转
            if (localDateTimeOr(row.get("create_time")).isBefore(LocalDateTime.now().minusHours(24)))
                throw new BusinessException("确认已过期，请重新发起任务");
            // CAS 抢锁：只有仍是 PENDING 才改成 EXECUTING；重复点击时第二条拿不到行，天然防重复执行
            jdbc.update("UPDATE aoa_ai_execution_action SET status='EXECUTING',update_time=NOW() WHERE action_id=? AND status='PENDING'", actionId);
            // 把会话编号挂到行上带出事务，后面写回执消息时要用
            row.put("conversation_id", execution.get("conversation_id"));
            return row;
        });
        // action 为 null：动作已被处理（取消/重复点击/过期收敛），直接返回当前详情
        if (action == null) return detail(userId, id);
        try {
            // 远程调用前再校验一次身份：拿到锁到真正执行之间用户可能被停用
            requireUser(userId);
            // 工具名：决定走邮件投递还是走工具分发
            String tool = action.get("tool_name").toString();
            // 参数从 args_json 还原：与 propose 存进去的结构完全一致
            Map<String, Object> args = object(action.get("args_json"));
            // 时间轴 seq=1：记一条"用户确认操作"，带上动作号与已确认的参数
            traceService.add(id, userId, 1, "CONFIRM", "用户确认操作：" + tool,
                    Map.of("actionId", actionId, "args", args), 0, null);
            if ("prepareMail".equals(tool)) {
                // 发邮件：必须有 ai:draft；补上 authorized 与幂等键后调邮件服务真正投递
                permissions.require(userId, "ai:draft");
                args.put("authorized", true);
                // 幂等键由动作号派生：同一动作无论重试多少次，邮件服务只会发一封
                args.put("requestKey", "ai-chat-action-" + actionId);
                var receipt = client.scheduledMail(userId, "deliver", args);
                // 回执交给 mailReceipt 翻译成动作终态（SENT/DRAFT 成功，PENDING 继续等对账）
                mailReceipt(userId, id, actionId, "EXECUTING", receipt);
            } else {
                // 其它写工具：现场建一套工具箱，只挂审计（此时不需要再走确认闸门）
                var tools = new OaTools(client, permissions, properties, userId,
                        trace -> audit.logToolCall(userId, ((Number) action.get("conversation_id")).longValue(), null, trace));
                var rdmTools = new RdmTools(client, properties, userId,
                        trace -> audit.logToolCall(userId, ((Number) action.get("conversation_id")).longValue(), null, trace));
                // 产物工具箱：该动作已确认过，confirmWrites 直接返回"无需二次确认"
                var work = new AssistantWorkTools(userId, id, artifacts, client, permissions, (t, a) -> "无需二次确认");
                // 按工具名把参数还原并调用真实方法，返回给用户看的结果文本
                String answer = dispatch(tools, rdmTools, work, tool, args);
                // 工具轨迹里只要有一条 success=false，就认定这次操作失败
                boolean failed = tools.getTrace().stream().anyMatch(t -> Boolean.FALSE.equals(t.get("success")))
                        || rdmTools.getTrace().stream().anyMatch(t -> Boolean.FALSE.equals(t.get("success")));
                // 失败交给外层 catch 统一收尾（把动作置 FAILED 并写明不会重发）
                if (failed) throw new BusinessException(answer);
                // 时间轴 seq=2：记一条"工具执行完成"，结果正文截断后存库
                traceService.add(id, userId, 2, "EXECUTE", "工具执行完成：" + tool,
                        Map.of("result", clipForTrace(answer)), 0, null);
                // 动作收敛成 SUCCEEDED：写回执消息并让执行单状态往前走
                finishAction(userId, id, actionId, "EXECUTING", "SUCCEEDED", answer);
            }
        } catch (Exception e) {
            if ("prepareMail".equals(action.get("tool_name"))) {
                // 邮件超时不等于没发出去：置 DELIVERING 等对账，绝不用同一个键重发
                jdbc.update("UPDATE aoa_ai_execution_action SET status='DELIVERING',result_text=?,update_time=NOW() WHERE action_id=? AND status='EXECUTING'",
                        "投递回执待核对：" + message(e) + "。系统只查询回执，不会重复发送。", actionId);
            } else finishAction(userId, id, actionId, "EXECUTING", "FAILED",
                    "操作失败或结果不确定：" + message(e) + "。请先核对业务记录，系统不会重发。");
        }
        // 动作收敛后重算执行单状态：全部动作都结束就推进到 SUCCEEDED / COMPLETED_WITH_ERRORS
        settle(id);
        // 返回最新详情，前端据此刷新动作列表与状态
        return detail(userId, id);
    }

    /** 轨迹表里只存前 2000 字，超长追加省略号，避免大段工具输出撑爆表。 */
    private static String clipForTrace(String text) {
        if (text == null) return "";
        return text.length() > 2000 ? text.substring(0, 2000) + "…" : text;
    }

    /** 数据库时间字段类型自适应：不同 JDBC 驱动/配置可能返回 Timestamp、LocalDateTime 或字符串 */
    private LocalDateTime localDateTimeOr(Object value) {
        // JDBC 驱动/配置不同，时间字段可能返回 Timestamp、LocalDateTime、OffsetDateTime 或字符串，逐个适配
        if (value instanceof Timestamp timestamp) return timestamp.toLocalDateTime();
        if (value instanceof LocalDateTime dateTime) return dateTime;
        if (value instanceof java.time.OffsetDateTime offset) return offset.toLocalDateTime();
        String text = Objects.toString(value, "");
        // 取不到值就当"极早时间"：调用方做"是否超时/过期"判断时，不会被误判成已过期
        if (text.isBlank()) return LocalDateTime.MIN;
        try {
            // 字符串常见格式是 "yyyy-MM-dd HH:mm:ss"，换成 ISO 的 T 后截前 19 位，毫秒和时区一律丢弃
            return LocalDateTime.parse(text.replace(" ", "T").substring(0, 19));
        } catch (Exception e) {
            // 解析失败同样返回 MIN：宁可放过期判断，也不要因为格式差异把用户的确认误判成过期
            return LocalDateTime.MIN;
        }
    }

    /** 锁会话行后再重读执行单，保证同一会话内的确认、删除、收尾操作严格串行 */
    private Map<String, Object> lockConversation(Long userId, String id) {
        var snapshot = owner(userId, id, false);
        jdbc.queryForList("SELECT conversation_id FROM aoa_ai_conversation WHERE conversation_id=? AND user_id=? FOR UPDATE", snapshot.get("conversation_id"), userId);
        return owner(userId, id, true);
    }

    /**
     * 把邮件服务的回执翻译成动作终态：
     * SENT/DRAFT 才算成功（DRAFT 明确写"未发送"，避免用户误以为已投递）；
     * PENDING/NOT_FOUND 说明还没定论，保持 DELIVERING 等下一轮对账；其余一律 FAILED。
     */
    private void mailReceipt(Long userId, String id, String actionId, String previous, Map<String, Object> receipt) {
        // 回执 status 由邮件服务定义：SENT 已投递、DRAFT 仅存草稿、PENDING/NOT_FOUND 尚无定论
        String state = Objects.toString(receipt.get("status"), "UNKNOWN");
        switch (state) {
            case "SENT", "DRAFT" -> finishAction(userId, id, actionId, previous, "SUCCEEDED",
                    ("DRAFT".equals(state) ? "邮件草稿已保存，未发送。" : "邮件服务已完成投递（不代表收件人已阅读）。") + json(receipt));
            // 还没拿到最终回执：保持 DELIVERING，等 recover 每分钟用同一幂等键继续查，绝不重发
            case "PENDING", "NOT_FOUND" -> jdbc.update("UPDATE aoa_ai_execution_action SET status='DELIVERING',result_text=?,update_time=NOW() WHERE action_id=? AND status=?",
                    "邮件投递回执待确认，尚不能认定发送成功。" + json(receipt), actionId, previous);
            // 其余状态（FAILED/PARTIAL 等）一律按失败收尾，并写明不会自动重发，让用户去邮箱核对
            default -> finishAction(userId, id, actionId, previous, "FAILED", "邮件未全部成功或结果不确定，请核对邮箱；不会自动重发。" + json(receipt));
        }
    }

    /**
     * 动作终态落库（带 CAS：只有当前状态等于 previous 才更新，防重复收敛）：
     * 成功后还往会话里追加一条"[系统操作回执]"消息，把工具名、参数、真实结果写清楚，
     * 让用户在对话里就能看到这次操作到底做了什么，也是重新生成时给模型的上下文。
     */
    private void finishAction(Long userId, String id, String actionId, String previous, String state, String result) {
        tx.executeWithoutResult(status -> {
            // 锁会话行并重读执行单：与确认/删除/重新生成串行，保证回执只写一次
            var execution = lockConversation(userId, id);
            // aoa_ai_execution_action 的 ? 依次是：新状态、结果文本、action_id、execution_id、原状态
            // 带 status=previous 的 CAS 更新：changed=0 说明动作已被别处收敛（取消/对账），本次不再重复写回执
            int changed = jdbc.update("UPDATE aoa_ai_execution_action SET status=?,result_text=?,update_time=NOW() WHERE action_id=? AND execution_id=? AND status=?",
                    state, result, actionId, id, previous);
            // 被别人先收敛了：直接返回，避免同一动作写两条回执消息
            if (changed == 0) return;
            // 重新读一次动作，拿工具名与已确认参数，拼进回执正文
            var action = jdbc.queryForMap("SELECT tool_name,args_json FROM aoa_ai_execution_action WHERE action_id=?", actionId);
            // 回执消息写清动作号/工具/状态/已确认参数/真实结果，用户在对话里就能核对这次操作做了什么
            String receipt = "[系统操作回执] 操作编号：" + actionId + "；工具：" + action.get("tool_name")
                    + "；状态：" + state + "；已确认参数：" + action.get("args_json") + "；实际结果：" + result;
            // 落 aoa_ai_message，? 依次是 conversation_id、user_id；正文截 12000 字，防止超长结果超出字段上限
            jdbc.update("INSERT INTO aoa_ai_message(conversation_id,user_id,message_role,content) VALUES(?,?,'assistant',?)",
                    execution.get("conversation_id"), userId, receipt.substring(0, Math.min(12000, receipt.length())));
            jdbc.update("UPDATE aoa_ai_conversation SET update_time=NOW() WHERE conversation_id=?", execution.get("conversation_id"));
            // 动作收敛后立刻重算执行单状态，最后一个动作完成时把 WAITING_CONFIRMATION 推进到终态
            settle(id);
        });
    }

    /**
     * 按工具名把存下来的参数重新分发到真实方法——确认闸门放行后的实际执行点。
     * 只支持白名单里的工具，其余抛"不支持此操作"，防止脏数据触发意料外的调用。
     */
    private String dispatch(OaTools tools, RdmTools rdmTools, AssistantWorkTools work, String name, Map<String, Object> args) {
        // 按工具名分发；右侧 text/number/longArg/idList 是把存库的 JSON 参数还原成工具方法需要的类型
        return switch (name) {
            // 提交请假：请假类型、起止时间、天数、事由（缺失由工具自身校验并报错）
            case "submitHolidayProcess" -> tools.submitHolidayProcess(text(args, "holidayType"), text(args, "startTime"), text(args, "endTime"), number(args, "days"), text(args, "reason"));
            // 请假并通知：accountId 从 JSON 数字统一转 Long，recipients 逐项转字符串；缺失时传 null/空列表由工具校验
            case "submitLeaveWithNotice" -> tools.submitLeaveWithNotice(text(args, "holidayType"), text(args, "startTime"), text(args, "endTime"),
                    number(args, "days"), text(args, "reason"),
                    // accountId 可能是 Integer/Long，统一取 longValue；没有则传 null 让工具报"未选发件账号"
                    args.get("accountId") instanceof Number id ? id.longValue() : null,
                    // recipients 存的是 JSON 数组，逐项转成字符串列表；没有收件人给空列表
                    args.get("recipients") instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of(),
                    text(args, "subject"), text(args, "content"));
            // 提交报销：标题、金额、发生日期、说明
            case "submitExpenseProcess" -> tools.submitExpenseProcess(text(args, "subject"), number(args, "totalMoney"), text(args, "reimbursementDate"), text(args, "reason"));
            // 审批待办：流程编号转 Long，approved 按布尔取值（null 由工具按通过处理），意见可空
            case "reviewTodoProcess" -> tools.reviewTodoProcess(Long.valueOf(text(args, "processId")), (Boolean) args.get("approved"), text(args, "opinion"));
            // 处理研发预警：alertId 必须是真实编号，status 只能是 HANDLED/IGNORED
            case "handleMyAlert" -> rdmTools.handleMyAlert(Long.valueOf(text(args, "alertId")), text(args, "status"), text(args, "remark"));
            // 立即生成今日经营预警：无参数，内部按当天数据生成并站内推送
            case "generateTodayAlerts" -> rdmTools.generateTodayAlerts();
            // 保存结项报告草稿：四段内容（总结/收获/教训/遗留问题）都必须来自用户原话
            case "saveClosureReport" -> rdmTools.saveClosureReport(Long.valueOf(text(args, "projectId")), text(args, "title"), text(args, "summary"), text(args, "gain"), text(args, "loss"), text(args, "leftover"));
            // 预约线下会议室：roomId 必须来自查询结果，参会人 ID 列表可为空
            case "createMeetingReservation" -> tools.createMeetingReservation(longArg(args, "roomId"), text(args, "theme"),
                    text(args, "startTime"), text(args, "endTime"), idList(args, "participantIds"));
            // 创建线上会议：不需要会议室，只给主题、起止时间、参会人
            case "createOnlineMeeting" -> tools.createOnlineMeeting(text(args, "theme"),
                    text(args, "startTime"), text(args, "endTime"), idList(args, "participantIds"));
            // 会议纪要转任务：recipes 是任务清单数组，逐条落成公司任务
            case "minuteToTasks" -> work.commitMinuteTasks(args.get("recipes") instanceof List<?> list ? list : List.of());
            // 白名单外或脏数据落到这里，抛业务异常由 decide 捕获后把动作置 FAILED
            default -> throw new BusinessException("不支持此操作");
        };
    }

    /**
     * 执行单详情：把库里分散的结果 JSON、状态、版本信息、产物、待确认动作组装成一个视图对象。
     * canStop / canRegenerate 这两个开关在前端控制按钮是否可点，判断口径集中在这里，
     * 避免前端各写一套规则导致按钮状态和实际后端校验不一致。
     */
    public Map<String, Object> detail(Long userId, String id) {
        // 身份校验：详情里含工具参数与结果，只允许本人查看
        requireUser(userId);
        // 按 execution_id + user_id 读执行单，越权访问会在这里抛"不存在或无权访问"
        var row = owner(userId, id, false);
        // result_json 里是上次推送的中间态（toolCalls/stage），先整体铺开，再用库里的权威字段覆盖
        var result = new LinkedHashMap<>(object(row.get("result_json")));
        // 基础字段：执行单号与所属会话号，前端靠它们做关联与订阅
        result.put("executionId", id); result.put("conversationId", row.get("conversation_id"));
        // 模式（CHAT/SUMMARIZE/...）与状态（QUEUED/RUNNING/SUCCEEDED/...）
        result.put("mode", row.get("mode")); result.put("status", row.get("status"));
        // 失败原因：失败/中断时前端在气泡下方提示，正常执行为空串
        result.put("error", Objects.toString(row.get("error_message"), ""));
        // 创建时间：列表按它排序、前端显示发起时刻
        result.put("createTime", row.get("create_time"));
        // context_json 解析成 Map：含 userMessageId、turns、父执行单、版本号等
        Map<String, Object> meta = metadata(row);
        // 版本链根：没有记录时用自身 id 兜底，保证前端始终拿到一个值
        result.put("versionRootId", Objects.toString(row.get("version_root_id"), id));
        // 版本号：优先取库里的列，老数据没有该列时退回 context 里记的值，再兜底 1
        result.put("versionNumber", row.get("version_number") == null ? meta.getOrDefault("versionNumber", 1) : row.get("version_number"));
        // 父执行单：重新生成时才有值，前端用来显示"由第几版重新生成"
        result.put("parentExecutionId", meta.get("parentExecutionId"));
        // canStop：只有排队/执行中的任务才显示"停止"按钮
        result.put("canStop", Set.of("QUEUED", "RUNNING").contains(row.get("status")));
        // 可重新生成 = 不在运行 + 有原始输入和轮次上下文 + 版本链里没有 EXECUTING/DELIVERING 的动作
        result.put("canRegenerate", !Set.of("QUEUED", "RUNNING").contains(row.get("status"))
                // 条件一：必须有原始输入与历史轮次，否则重建不出提示词
                && row.get("input_content") != null && meta.get("turns") != null
                // 条件二：版本链里不能有正在执行或待回执的动作，否则新旧结果会撞车
                && jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution_action a JOIN aoa_ai_execution e ON a.execution_id=e.execution_id "
                    + "WHERE e.version_root_id=? AND a.status IN ('EXECUTING','DELIVERING')", Integer.class, result.get("versionRootId")) == 0);
        // 本轮用户消息ID：前端把 AI 回答挂在对应提问下方（重新生成时也靠它定位原问题）
        result.put("userMessageId", meta.get("userMessageId"));
        // 这次执行生成的文件产物：前端渲染成可下载/预览的文件卡片
        result.put("artifacts", artifacts.list(userId, id));
        // 动作列表按 create_time、action_id 排序；SQL 用 AS 把下划线列名转成前端直接要的驼峰
        var actions = jdbc.queryForList("SELECT action_id AS actionId,tool_name AS toolName,args_json AS argsJson,status,result_text AS result "
                + "FROM aoa_ai_execution_action WHERE execution_id=? AND user_id=? ORDER BY create_time,action_id", id, userId);
        // argsJson 是字符串，前端需要对象：先 remove 原键再放 args，避免同一个值出现两个键
        for (var action : actions) action.put("args", object(action.remove("argsJson")));
        // 待确认/已执行的动作清单：前端据此渲染确认按钮、执行结果与失败原因
        result.put("actions", actions);
        // 返回给前端的完整视图：中间态 + 权威字段 + 版本信息 + 产物 + 动作
        return result;
    }

    /**
     * 列表查询（前端"我的文件/产物"）：按会话把执行单展开成消息流，再把 AI 生成的产物挂上去
     */
    public List<Map<String, Object>> enrich(Long userId, Long conversation, List<Map<String, Object>> messages) {
        // 一个会话可能有多条执行单（含重新生成的版本），按创建时间+版本号排序，保证展开后的消息顺序稳定
        var runs = jdbc.queryForList("SELECT execution_id,assistant_message_id FROM aoa_ai_execution WHERE user_id=? AND conversation_id=? ORDER BY create_time,version_number,execution_id", userId, conversation);
        // 从原始消息列表的副本开始拼：不改动调用方传进来的集合
        var result = new ArrayList<>(messages);
        for (var run : runs) {
            // 每条执行单都组装成完整详情（含产物、动作、版本信息），前端拿到的就是气泡要渲染的全部字段
            var execution = detail(userId, run.get("execution_id").toString());
            // 找到该执行单对应的助手消息；找不到（消息已删）时后面按用户消息位置插入
            var message = result.stream().filter(m -> run.get("assistant_message_id") != null
                    && Objects.toString(m.get("messageId"), "").equals(run.get("assistant_message_id").toString())).findFirst().orElse(null);
            // localId 供前端列表 key 用（同一会话里执行单与消息混排，不能只靠 messageId）
            execution.put("localId", execution.get("executionId"));
            // 标记角色是 assistant：前端据此决定气泡靠右还是靠左
            execution.put("role", "assistant");
            // 兼容没有正文的中间态记录（如失败/中断），避免前端渲染出 null
            execution.putIfAbsent("content", "");
            // 老数据没有 userMessageId：直接合并进已有助手消息，避免同一回答出现两个气泡
            if (execution.get("userMessageId") == null && message != null) {
                message.putAll(execution);
            } else {
                // 有定位信息：先把旧气泡摘掉，再按提问位置重新插入，保证版本顺序正确
                if (message != null) result.remove(message);
                // 找锚点：优先按用户消息 id，其次按同一版本链，把新版本插在原问题后面
                int anchor = -1;
                for (int index = 0; index < result.size(); index++)
                    if (Objects.equals(Objects.toString(result.get(index).get("messageId"), ""),
                            Objects.toString(execution.get("userMessageId"), "-"))
                            || Objects.equals(result.get(index).get("versionRootId"), execution.get("versionRootId")))
                        anchor = index;
                // 找不到锚点就追加到末尾；anchor+1 表示插在该条消息之后
                result.add(anchor < 0 ? result.size() : anchor + 1, execution);
            }
        }
        // 返回打平后的消息流：用户提问 + AI 回答（含工具轨迹、产物、待确认动作）
        return result;
    }

    /**
     * 删除会话：先锁会话行，再校验"没有在跑的执行单、没有已发出待回执的动作"，
     * 两者任一存在就拒绝删除——避免把正在写的任务连数据一起删掉。
     */
    public void deleteConversation(Long userId, Long conversation) {
        // 身份校验：只能删除自己的会话
        requireUser(userId);
        // 整个删除过程放一个事务：主表与子表要么都删掉，要么都不动
        tx.executeWithoutResult(status -> {
            // 先锁 aoa_ai_conversation 本行，与确认/收尾/重新生成串行，防止删除瞬间还有动作在写
            jdbc.queryForList("SELECT conversation_id FROM aoa_ai_conversation WHERE conversation_id=? AND user_id=? FOR UPDATE", conversation, userId);
            // 有排队/执行中的执行单，或已发出等回执的动作时拒绝删除，避免把可能已在远端生效的记录删掉
            if (jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution WHERE user_id=? AND conversation_id=? AND status IN ('QUEUED','RUNNING')", Integer.class, userId, conversation) > 0
                    || jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution_action a JOIN aoa_ai_execution e ON a.execution_id=e.execution_id WHERE e.conversation_id=? AND e.user_id=? AND a.status IN ('EXECUTING','DELIVERING')", Integer.class, conversation, userId) > 0)
                throw new BusinessException("任务执行中，不可删除会话");
            // 逐个执行单先删产物和动作（子表），再删执行单；FOR UPDATE 防止并发再插入子记录
            for (var run : jdbc.queryForList("SELECT execution_id FROM aoa_ai_execution WHERE user_id=? AND conversation_id=? FOR UPDATE", userId, conversation)) {
                // 先删产物：aoa_ai_artifact 里存着文件二进制，不删会留下孤儿大字段
                jdbc.update("DELETE FROM aoa_ai_artifact WHERE execution_id=?", run.get("execution_id"));
                // 再删动作：待确认/已执行的动作记录跟着执行单一起清掉
                jdbc.update("DELETE FROM aoa_ai_execution_action WHERE execution_id=?", run.get("execution_id"));
            }
            // 子表清完再删执行单本身（外键与数据一致性都靠这个顺序）
            jdbc.update("DELETE FROM aoa_ai_execution WHERE user_id=? AND conversation_id=?", userId, conversation);
            // 最后交给 assistant 删会话与消息，复用会话模块自己的清理逻辑
            assistant.deleteConversation(conversation, userId);
        });
    }

    /**
     * 定时对账与中断恢复（每分钟一次），处理三类"卡住"的数据：
     *
     * <p>①超过 30 分钟仍 QUEUED/RUNNING 的执行单 → INTERRUPTED。进程重启后内存里的
     * Future 已经丢了，不可能再跑完，必须如实标成中断而不是让它永远转圈；
     * 同时把它名下待确认的动作作废，防止用户点确认执行一个已经不存在的任务。</p>
     *
     * <p>②卡在 DELIVERING 的邮件动作 → 用同一个幂等键回查邮件服务的真实回执：
     * 查到结果就按结果收敛；查不到且已超 25 分钟才判 INTERRUPTED，且提示"请自行核对邮箱"。</p>
     *
     * <p>③执行中超 10 分钟、待确认超 24 小时的动作 → 一并收敛，避免状态永久悬挂。</p>
     */
    @Scheduled(fixedDelay = 60000)
    public void recover() {
        // ① aoa_ai_execution：超 30 分钟仍 QUEUED/RUNNING 的置 INTERRUPTED——进程重启后内存 Future 已丢，不可能再跑完
        jdbc.update("UPDATE aoa_ai_execution SET status='INTERRUPTED',active_key=NULL,error_message='执行中断或超时，未自动重试，请核对结果',update_time=NOW() WHERE status IN ('QUEUED','RUNNING') AND update_time<?", Timestamp.valueOf(LocalDateTime.now().minusMinutes(30)));
        // 中断/失败任务名下的 PENDING 动作统一作废，防止用户点确认去执行一个已不存在的任务
        jdbc.update("UPDATE aoa_ai_execution_action SET status='CANCELLED',result_text='所属任务失败或中断，操作未执行',update_time=NOW() "
                + "WHERE status='PENDING' AND execution_id IN (SELECT execution_id FROM aoa_ai_execution WHERE status IN ('FAILED','INTERRUPTED'))");
        // ② 卡在 DELIVERING 的邮件动作每次最多查 50 条：用幂等键 ai-chat-action-<动作id> 回查真实回执，只查不发
        for (var action : jdbc.queryForList("SELECT * FROM aoa_ai_execution_action WHERE status='DELIVERING' ORDER BY update_time LIMIT 50")) {
            // 动作的属主：回查回执与写回执都要带上这个身份
            Long user = ((Number) action.get("user_id")).longValue();
            // 所属执行单号与动作号：定位这条动作、拼幂等键都要用
            String id = action.get("execution_id").toString(), actionId = action.get("action_id").toString();
            try {
                // 用与投递时相同的幂等键回查回执：只查不发，绝不会重复发信
                var receipt = client.scheduledMailStatus(user, "ai-chat-action-" + actionId);
                // 回执状态：SENT/DRAFT/FAILED/PENDING/NOT_FOUND，缺失按 UNKNOWN 处理
                String state = Objects.toString(receipt.get("status"), "UNKNOWN");
                // 已查到最终回执就按结果收敛；仍是 PENDING/NOT_FOUND 则保持投递中，超 25 分钟才判中断
                if (!Set.of("PENDING", "NOT_FOUND").contains(state)) mailReceipt(user, id, actionId, "DELIVERING", receipt);
                else if (localDateTimeOr(action.get("update_time")).isBefore(LocalDateTime.now().minusMinutes(25)))
                    finishAction(user, id, actionId, "DELIVERING", "INTERRUPTED", "长时间未取得最终邮件回执，请核对邮箱，系统不会重发。");
            } catch (Exception ignored) {
                // 回执服务不可用不代表邮件没发出去：超 25 分钟同样判 INTERRUPTED，并提示用户自行核对邮箱
                if (localDateTimeOr(action.get("update_time")).isBefore(LocalDateTime.now().minusMinutes(25)))
                    finishAction(user, id, actionId, "DELIVERING", "INTERRUPTED", "邮件回执服务不可用，结果不确定，请核对邮箱，系统不会重发。");
            }
        }
        // ③ 执行中超 10 分钟、待确认超 24 小时的动作统一收敛：PENDING 的作废，EXECUTING 的判中断
        for (var action : jdbc.queryForList("SELECT * FROM aoa_ai_execution_action WHERE (status='EXECUTING' AND update_time<?) OR (status='PENDING' AND create_time<?) ORDER BY update_time LIMIT 100",
                Timestamp.valueOf(LocalDateTime.now().minusMinutes(10)), Timestamp.valueOf(LocalDateTime.now().minusHours(24)))) {
            // 原状态决定收尾方向：PENDING（用户一直没点）作废，EXECUTING（跑到一半没回来）判中断
            String previous = action.get("status").toString();
            // 用 CAS 收敛：上一行读到的状态作为 previous，别人先改过就自动跳过
            finishAction(((Number) action.get("user_id")).longValue(), action.get("execution_id").toString(), action.get("action_id").toString(), previous,
                    // 状态取两个三元的第一个分支：原状态是 PENDING 就作废（CANCELLED），否则按中断（INTERRUPTED）处理
                    "PENDING".equals(previous) ? "CANCELLED" : "INTERRUPTED",
                    // 文案取两个三元的第二个分支：作废说明「确认过期」，中断说明「结果不确定、系统不会重发」
                    "PENDING".equals(previous) ? "操作确认已过期，未执行" : "操作中断或结果不确定，请先核对业务记录，系统不会重发");
        }
    }

    /**
     * 每秒巡检本地线程池：既清掉已完成的 Future（防 runningTasks 无限增长），
     * 也处理"停止请求落在别的实例上"的情况——本实例靠轮询数据库状态感知后主动中断 worker。
     */
    @Scheduled(fixedDelay = 1000)
    public void cancelStoppedWorkers() {
        // 每秒巡检本实例的 Future：已完成（isDone）的清出 Map，防止 runningTasks 只增不减
        for (var entry : runningTasks.entrySet()) {
            if (entry.getValue().isDone()) { runningTasks.remove(entry.getKey(), entry.getValue()); continue; }
            // 停止请求可能落在别的实例上，这里以库里的状态为准，发现已 STOPPED 就主动取消本实例的 worker
            if (isStopped(entry.getKey())) {
                entry.getValue().cancel(true);
                runningTasks.remove(entry.getKey(), entry.getValue());
            }
        }
    }

    /** 按"执行编号 + 用户"取执行单：既做存在性校验，也顺手挡住越权访问；lock=true 时加行锁 */
    private Map<String, Object> owner(Long userId, String id, boolean lock) {
        // 同时按 execution_id 与 user_id 查：查不到就说明不存在或不属于当前用户，两种情况都按无权访问处理
        // lock=true 时在 SQL 末尾拼 FOR UPDATE，配合事务拿行锁，防止并发改同一执行单
        var rows = jdbc.queryForList("SELECT * FROM aoa_ai_execution WHERE execution_id=? AND user_id=?" + (lock ? " FOR UPDATE" : ""), id, userId);
        // 空结果统一抛业务异常，不返回 null，调用方不用判空
        if (rows.isEmpty()) throw new BusinessException("执行记录不存在或无权访问");
        // 主键查询最多一行，直接取第一条
        return rows.get(0);
    }

    /** 统一身份校验：既要 ai:chat 权限，也要账号处于可用状态（离职/停用账号不能用 AI） */
    private void requireUser(Long userId) {
        // 第一道：必须持有 ai:chat 权限码，没有会被权限守卫直接拒绝
        permissions.require(userId, "ai:chat");
        // 第二道：账号未被停用/离职，避免停用账号继续消耗模型额度与写业务数据
        if (!permissions.isAccountActive(userId)) throw new BusinessException("当前账号不可使用AI助手");
    }

    /**
     * 把回答文字里出现的产物文件名替换成在线预览链接，点击后新标签页打开预览页。
     * 只替换本次执行真实生成的文件（artifacts 表），不碰模型编造的名字。
     */
    private String linkArtifacts(String content, Long userId, String executionId) {
        // 空正文直接返回：没有文字就没有要替换的文件名
        if (content == null || content.isBlank()) return content;
        // 只取本次执行真实生成的产物：模型编造的文件名不在这个列表里，不会被替换成链接
        List<Map<String, Object>> files = artifacts.list(userId, executionId);
        // 在副本上做替换，逐轮把结果往下传
        String result = content;
        for (Map<String, Object> file : files) {
            // 文件名：模型在正文里提到它时，就替换成可点击链接
            String name = Objects.toString(file.get("fileName"), "");
            // 名字为空跳过，避免空字符串匹配到全文任意位置
            if (name.isBlank()) continue;
            // 产物编号：拼下载/预览地址用
            String id = Objects.toString(file.get("artifactId"), "");
            // markdown 链接：[文件名](/ai/artifact/产物编号)，前端路由到预览页
            String link = "[" + name + "](/ai/artifact/" + id + ")";
            // 负向断言跳过已在 [] 或 () 中的文件名，避免二次包裹成 [[xx](url)](url)
            result = result.replaceAll("(?<!\\[)(?<!\\()" + java.util.regex.Pattern.quote(name) + "(?![^\\]]*\\]\\()", link);
        }
        // 返回替换完成的正文
        return result;
    }

    /** 是否还有未收敛的动作：待确认、执行中、投递中任意一种都算 */
    private boolean pending(String id) { return jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution_action WHERE execution_id=? AND status IN ('PENDING','EXECUTING','DELIVERING')", Integer.class, id) > 0; }

    /** 动作全部收敛后把执行单从 WAITING_CONFIRMATION 推进到最终态；有失败/中断则标 COMPLETED_WITH_ERRORS */
    private void settle(String id) {
        // 还有 PENDING/EXECUTING/DELIVERING 的动作就什么都不做，继续停在 WAITING_CONFIRMATION
        if (!pending(id)) {
            // 动作都收敛了：看有没有失败/中断的，有就把执行单标成"完成但有错误"
            boolean errors = jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_execution_action WHERE execution_id=? AND status IN ('FAILED','INTERRUPTED')", Integer.class, id) > 0;
            // 只推进仍停在 WAITING_CONFIRMATION 的执行单，已 SUCCEEDED/STOPPED 的不动（CAS 语义）
            jdbc.update("UPDATE aoa_ai_execution SET status=?,update_time=NOW() WHERE execution_id=? AND status='WAITING_CONFIRMATION'", errors ? "COMPLETED_WITH_ERRORS" : "SUCCEEDED", id);
        }
    }
    /** 失败收尾：只允许从 RUNNING/QUEUED 转出（CAS 语义），顺手把挂起的待确认动作作废 */
    private void fail(String id, String reason, String state) {
        // 一个事务里改执行单 + 作废动作，避免出现"单子失败了、动作还能点"的中间态
        tx.executeWithoutResult(status -> {
            // CAS 更新：只有仍在 RUNNING/QUEUED 才改成失败态；同时清 active_key 释放会话占用、截断错误信息到 1000 字
            int changed = jdbc.update("UPDATE aoa_ai_execution SET status=?,active_key=NULL,error_message=?,update_time=NOW() WHERE execution_id=? AND status IN ('RUNNING','QUEUED')",
                    state, reason.substring(0, Math.min(1000, reason.length())), id);
            // 状态确实变了才作废待确认动作；被别的实例先收敛过（changed=0）就不重复写
            if (changed > 0) jdbc.update("UPDATE aoa_ai_execution_action SET status='CANCELLED',result_text='所属任务失败，操作未执行',update_time=NOW() WHERE execution_id=? AND status='PENDING'", id);
        });
    }

    /** 停止的落库部分：先锁会话保证与确认/删除串行，再 CAS 改成 STOPPED 并作废待确认动作 */
    private void stopLocked(Long userId, String id, String reason) {
        // 先锁会话行：与确认、删除、重新生成按同一加锁顺序，避免并发下互相覆盖
        lockConversation(userId, id);
        // CAS 改成 STOPPED：只有排队/执行中才生效，已结束的任务重复点停止不会回退状态
        int changed = jdbc.update("UPDATE aoa_ai_execution SET status='STOPPED',active_key=NULL,error_message=?,update_time=NOW() WHERE execution_id=? AND user_id=? AND status IN ('QUEUED','RUNNING')",
                reason, id, userId);
        // 停止成功后把待确认动作一并作废，防止用户之后还能点到"确认执行"
        if (changed > 0) jdbc.update("UPDATE aoa_ai_execution_action SET status='CANCELLED',result_text='生成已停止，操作未执行',update_time=NOW() WHERE execution_id=? AND status='PENDING'", id);
    }
    /**
     * 是否已被停止：直接看库里的状态，而不是只看内存标志。
     * 这样即便停止请求被另一台实例接走，本实例的 worker 也能在下次检查点感知并退出。
     */
    private boolean isStopped(String id) {
        // 只查状态列：每次检查点都会调用，越轻越好
        var rows = jdbc.queryForList("SELECT status FROM aoa_ai_execution WHERE execution_id=?", id);
        // 查不到（被删）或状态已不是 QUEUED/RUNNING，都当作已停止，让 worker 尽快退出
        return rows.isEmpty() || !Set.of("QUEUED", "RUNNING").contains(rows.get(0).get("status"));
    }

    /** 读取 context_json（用户消息ID、历史轮次、父执行单等），损坏时返回空 Map 不阻断主流程 */
    private Map<String, Object> metadata(Map<String, Object> row) {
        try {
            Object raw = row.get("context_json");
            return raw == null ? new LinkedHashMap<>() : mapper.readValue(raw.toString(), new TypeReference<>() {});
        } catch (Exception exception) { return new LinkedHashMap<>(); }
    }

    /** 序列化写库，失败即报错——宁可让用户重试，也不写半截记录 */
    private String json(Object value) { try { return mapper.writeValueAsString(value); } catch (Exception e) { throw new BusinessException("执行记录保存失败"); } }

    /** 反序列化读库，格式错误同样报错，避免把坏数据当空配置继续跑 */
    private Map<String, Object> object(Object value) { try { return value == null ? Map.of() : mapper.readValue(value.toString(), new TypeReference<>() {}); } catch (Exception e) { throw new BusinessException("执行记录格式错误"); } }

    /** 从动作参数里取字符串（缺失当空串，配合工具自身的必填校验） */
    private String text(Map<String, Object> args, String key) { return Objects.toString(args.get(key), ""); }

    /** 从动作参数里取数值（缺失返回 null，由工具决定是报错还是自动计算） */
    private Double number(Map<String, Object> args, String key) { return args.get(key) == null ? null : Double.valueOf(args.get(key).toString()); }

    /** 从动作参数里取整型编号（roomId 等必须来自查询结果，缺失返回 null 由工具报错） */
    private Long longArg(Map<String, Object> args, String key) { return args.get(key) == null ? null : Long.valueOf(args.get(key).toString()); }

    /** 从动作参数里取整型列表（participantIds），缺失返回 null 由工具决定是否可选 */
    private List<Long> idList(Map<String, Object> args, String key) {
        return args.get(key) instanceof List<?> list ? list.stream().map(v -> Long.valueOf(v.toString())).toList() : null;
    }

    /** 异常文案截断到 400 字：既要让用户看懂，也要防止超长堆栈把执行记录撑爆 */
    private String message(Exception e) { String value = Objects.toString(e.getMessage(), "服务暂时不可用"); return value.substring(0, Math.min(400, value.length())); }
}