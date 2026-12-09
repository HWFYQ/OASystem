package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.ai.audit.AiAuditService;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.config.OaAiProperties;
import com.oacloud.ai.tool.OaTools;
import com.oacloud.ai.tool.RdmTools;
import com.oacloud.ai.tool.SystemTools;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 智能体（Agent）：用户只给一个目标，AI 自己规划步骤、循环调用工具、
 * 根据观察结果反思，直到完成任务或达到步数上限。
 *
 * <p>采用 ReAct 循环（Thought → Action → Observation）：
 * <ol>
 *   <li>每轮把「目标 + 已执行步骤的结果」交给模型，要求它只输出一个 JSON 决策</li>
 *   <li>后端解析决策：调用工具 / 检索知识库 / 结束任务</li>
 *   <li>把工具返回的观察结果追加进记录，进入下一轮</li>
 *   <li>达到步数上限时让模型基于已有记录收尾，而不是凭空编造</li>
 * </ol>
 * 每一步的思考、动作、观察都会返回给前端展示，执行过程对用户透明。</p>
 *
 * <p>安全约束：写工具（提交请假 / 报销、审批）默认禁用，需请求显式带
 * {@code allowWrite=true}；即使开启，工具内部仍会校验 {@code process:create} / {@code process:review}。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAgentService {

    // 任务目标最长 500 字：原文会整段进提示词，太长既挤占模型上下文，也拖慢响应
    private static final int MAX_GOAL = 500;
    // 写工具白名单：这些工具会改业务数据（提交请假/报销、审批、处理预警、存结项），必须显式 allowWrite 才放行
    private static final Set<String> WRITE_TOOLS =
            Set.of("submitHolidayProcess", "submitExpenseProcess", "reviewTodoProcess",
                    "handleMyAlert", "saveClosureReport");

    // 工具英文名 → 中文展示名：执行轨迹和审计里用中文展示，避免把方法名直接抛给用户
    // Map.ofEntries 是构造不可变 Map 的工厂写法，每个 Map.entry 是一组「键 = 值」；这里键是工具英文名、值是中文展示名
    private static final Map<String, String> TOOL_LABELS = Map.ofEntries(
            Map.entry("queryMyTodoProcesses", "查待办审批"),   // 待办：待我审批的流程列表
            Map.entry("queryMyAttendance", "查考勤打卡"),      // 考勤：按年/月查本人打卡记录
            Map.entry("queryNotices", "查公司公告"),          // 公告：已发布的公司公告
            Map.entry("queryMyTasks", "查我的任务"),          // 任务：我收到的任务
            Map.entry("getProcessDetail", "查询流程详情"),     // 流程：单条流程的表单字段与审批记录
            Map.entry("searchKnowledge", "检索制度知识库"),    // 知识库：用自然语言问题检索制度片段
            Map.entry("submitHolidayProcess", "提交请假"),     // 请假：写操作，需 allowWrite
            Map.entry("submitExpenseProcess", "提交报销"),     // 报销：写操作，需 allowWrite
            Map.entry("reviewTodoProcess", "审批流程"),        // 审批：写操作，需 allowWrite
            Map.entry("queryMyProjects", "查项目台账"),        // 项目：我可见的项目列表
            Map.entry("queryProjectDetail", "查项目详情"),     // 项目：单项目的合同额/成本/毛利
            Map.entry("queryCockpitOverview", "查经营驾驶舱"), // 驾驶舱：毛利/回款/逾期/健康分总览
            Map.entry("queryProjectProfits", "查项目毛利"),    // 项目：各项目毛利贡献排名
            Map.entry("queryMyAlerts", "查经营预警"),          // 预警：我的待处理与涉及金额
            Map.entry("queryMyCommission", "查我的提成"),      // 提成：仅本人可见的提成池
            Map.entry("queryMyPayslips", "查我的工资条"),      // 工资条：仅本人已发布的
            Map.entry("handleMyAlert", "处理经营预警"),        // 预警：写操作，需 allowWrite
            Map.entry("saveClosureReport", "保存结项报告"));   // 结项：写操作，只存草稿不归档

    // 每轮都注入的系统提示词：规定只输出一个 JSON 决策、列出可用工具及参数格式，
    // 同时写明「不得编造观察」「写操作需用户明确要求」等安全与收尾约束
    private static final String SYSTEM_PROMPT =
            // 人物设定：告诉模型自己在跑"思考→行动→观察"循环，而不是一问一答
            "你是一个 OA 办公智能体，通过「思考 → 行动 → 观察」的循环完成用户交给你的任务。\n"
                    // 输出格式总约束：每轮只能吐一个 JSON，便于后端解析
                    + "每一轮你必须只输出一个 JSON 对象，不要输出任何其他文字，格式二选一：\n"
                    // 形态一：要调工具 —— thought 说明理由，tool 放工具名，args 放参数对象
                    + "1) 需要调用工具：{\"thought\":\"为什么这么做\",\"action\":\"tool\",\"tool\":\"工具名\",\"args\":{参数}}\n"
                    // 形态二：收尾 —— answer 就是要给用户的最终结论
                    + "2) 任务完成或无法继续：{\"thought\":\"为什么\",\"action\":\"finish\",\"answer\":\"给用户的最终结论\"}\n"
                    // 下面逐条列出可用工具与参数，模型只能从这份清单里选
                    + "可用工具：\n"
                    // 查待审批流程（只读，无参数）
                    + "- queryMyTodoProcesses：查我待审批的流程，无参数\n"
                    // 查考勤（只读，年/月两个参数）
                    + "- queryMyAttendance：查考勤，args {\"year\":2026,\"month\":10}\n"
                    // 查公告（只读，无参数）
                    + "- queryNotices：查公司公告，无参数\n"
                    // 查任务（只读，无参数）
                    + "- queryMyTasks：查我收到的任务，无参数\n"
                    // 查单条流程详情（只读，processId 必须来自待办查询结果）
                    + "- getProcessDetail：查单条流程完整详情（表单字段、审批记录），args {\"processId\":123}\n"
                    // 查制度知识库（只读，question 是自然语言问题）
                    + "- searchKnowledge：检索公司制度知识库，args {\"question\":\"年假怎么算\"}\n"
                    // 提交请假（写操作，走待确认闸门）
                    + "- submitHolidayProcess：提交请假（写操作），args {\"holidayType\":\"事假\",\"startTime\":\"2026-10-09\",\"endTime\":\"2026-10-09\",\"days\":1,\"reason\":\"家里有事\"}\n"
                    // 提交报销（写操作，金额与日期必须来自用户原话）
                    + "- submitExpenseProcess：提交报销（写操作），args {\"subject\":\"打车费\",\"totalMoney\":86,\"reimbursementDate\":\"2026-10-08\",\"reason\":\"\"}\n"
                    // 审批流程（写操作，approved 决定通过还是驳回）
                    + "- reviewTodoProcess：审批流程（写操作），args {\"processId\":123,\"approved\":true,\"opinion\":\"同意\"}\n"
                    // 查项目台账（只读），返回的 projectId 供后面查详情
                    + "- queryMyProjects：查我可见的项目台账，无参数；返回的 projectId 用于查详情\n"
                    // 查单项目经营详情（只读）
                    + "- queryProjectDetail：查单项目详情（合同额/成本/毛利），args {\"projectId\":1}\n"
                    // 查经营驾驶舱总览（只读）
                    + "- queryCockpitOverview：查经营驾驶舱总览（毛利/回款/逾期/健康分），无参数\n"
                    // 查项目毛利排名（只读）
                    + "- queryProjectProfits：查各项目毛利贡献排名，无参数\n"
                    // 查经营预警汇总（只读）
                    + "- queryMyAlerts：查经营预警汇总（我的待处理/涉及金额），无参数\n"
                    // 查提成池（只读，仅本人）
                    + "- queryMyCommission：查我的提成池，无参数\n"
                    // 查工资条（只读，仅本人已发布）
                    + "- queryMyPayslips：查我的工资条（仅本人已发布的），无参数\n"
                    // 处理预警（写操作，status 只接受 HANDLED/IGNORED）
                    + "- handleMyAlert：处理经营预警（写操作），args {\"alertId\":1,\"status\":\"HANDLED\",\"remark\":\"已修复\"}，status 只能 HANDLED 或 IGNORED\n"
                    // 存结项报告草稿（写操作，不评审不归档）
                    + "- saveClosureReport：保存结项报告草稿（写操作），args {\"projectId\":1,\"title\":\"结项报告\",\"summary\":\"...\",\"gain\":\"...\",\"loss\":\"...\",\"leftover\":\"...\"}\n"
                    // 权限不足时的说话方式：要指出缺哪个权限码，不要笼统敷衍
                    + "注意：工具返回「权限不足：权限码」时，在结论中说明该数据需要管理员授予对应权限，不要笼统说无法获取。\n"
                    // 再次强调格式：裸 JSON，不许包代码块，不许加解释
                    + "输出格式硬性要求：只输出一个裸 JSON 对象——禁止 markdown 代码块（```）、禁止任何解释文字或前后缀；\n"
                    // 字段级约束：action 只有两个取值，工具名与参数各有固定键
                    + "action 字段只能是 \"tool\" 或 \"finish\"；调用工具时工具名放在 \"tool\" 字段、参数放在 \"args\" 对象里。\n"
                    // 行为规则分条列出，逐条对应后端的安全与效率要求
                    + "规则：\n"
                    + "1) 每轮只调用一个工具，看到结果后再决定下一步；\n"
                    // 禁止幻觉：结论必须有工具结果支撑
                    + "2) 严禁编造观察结果，结论必须来自工具返回；\n"
                    // 避免重复查询浪费步数
                    + "3) 已经拿到的信息不要重复查询；\n"
                    // 写操作的门槛：用户明确要求 + 参数来自原话
                    + "4) 写操作只有用户在目标里明确要求时才可调用，且参数必须来自用户原话；\n"
                    // 审批摘要类任务的固定两步：先查流程再查制度
                    + "4.1) 目标里出现「审批摘要/合规预审/风险分析」时，必须先 getProcessDetail 查真实流程，"
                    + "再 searchKnowledge 查相关制度，两步都拿到结果后才能 finish；不得只查流程详情就下结论；\n"
                    // 信息不足就说明缺什么，不许硬凑
                    + "5) 信息不足就用 finish 说明缺什么，不要硬凑；\n"
                    // 步数有限（执行层限 12 次工具调用），临近上限要收尾
                    + "6) 步数有限，接近上限时优先收尾给出已有结论。";

    /** 直接查库：读设置项（ai.agent.*）、写执行轨迹 */
    private final JdbcTemplate jdbcTemplate;
    /** 权限守卫：智能体入口校验 ai:agent:run，各工具再按自身权限码校验 */
    private final PermissionGuard permissionGuard;
    /** 业务服务内部客户端：工具实际取数走它 */
    private final OaInternalClient oaInternalClient;
    /** AI 配置：控制工具结果返回条数等行为 */
    private final OaAiProperties oaAiProperties;
    /** AI 运行配置（地址/密钥/模型），每轮按当前配置新建模型客户端 */
    private final AiConfigService aiConfigService;
    /** 一次性文本生成（不需要多轮工具的场景） */
    private final AiCompletionService completionService;
    /** 用户长期记忆：注入系统提示词，让智能体记住偏好 */
    private final com.oacloud.ai.service.AiMemoryService memoryService;
    /** 制度知识库检索：合规预审类任务要先查制度依据 */
    private final AiKnowledgeService knowledgeService;
    /** 审计落库：每次智能体执行记一条，管理员可筛选查看 */
    private final AiAuditService aiAuditService;

    /** 执行一次智能体任务 */
    public Map<String, Object> run(Long userId, Map<String, Object> params) {
        // ai:agent:run 是智能体专属权限：它会连续调用多个工具，比普通对话更敏感，单独校验
        permissionGuard.require(userId, "ai:agent:run");
        // 总开关放在 aoa_system_setting 的 AI 分组里，运维可一键停用智能体而不必发版
        if (!boolSetting("ai.agent.enabled", true)) throw new BusinessException("AI 智能体未启用");
        return runBody(userId, params, false);
    }

    /** 系统事件触发（内部调用）：跳过用户权限校验与启用开关，强制只读——AI 分析结果供人决策，不代行操作 */
    public Map<String, Object> runInternal(Long userId, Map<String, Object> params) {
        return runBody(userId, params, true);
    }

    /** 智能体主流程：校验目标 → 按需预加载 → 逐步「问模型/解析决策/执行工具」→ 落审计并返回完整轨迹。 */
    private Map<String, Object> runBody(Long userId, Map<String, Object> params, boolean internal) {
        // 目标原文要进提示词，空目标和超长目标都在入口拦住，避免白花一次模型调用
        String goal = text(params == null ? null : params.get("goal"));
        if (goal.isBlank()) throw new BusinessException("请输入任务目标");
        if (goal.length() > MAX_GOAL) throw new BusinessException("任务目标不能超过500个字符");
        // allowWrite 默认 false：写操作必须由前端显式传 true 才开启；internal（系统事件触发）永远只读
        boolean allowWrite = !internal && Boolean.parseBoolean(String.valueOf(params.getOrDefault("allowWrite", false)));

        AiConfigService.RuntimeConfig config = aiConfigService.runtimeConfig();
        // 每次执行都现取运行时配置（模型名、温度等），管理端改完下一轮对话立即生效，不用重启服务
        // 最大步数从 aoa_system_setting 的 AI 分组读，没配置默认 6 步，防止小模型无限循环烧 token
        int maxSteps = intSetting("ai.agent.maxSteps", 6);
        // 三个工具集按业务域拆开：OaTools 流程/考勤/公告，RdmTools 经营数据，SystemTools 工资条。
        // 构造时绑定当前 userId，工具内部只查这个用户有权看的数据；回调把每次调用写进审计
        OaTools tools = new OaTools(oaInternalClient, permissionGuard, oaAiProperties, userId,
                trace -> aiAuditService.logToolCall(userId, null, config.model(), trace));
        RdmTools rdmTools = new RdmTools(oaInternalClient, oaAiProperties, userId,
                trace -> aiAuditService.logToolCall(userId, null, config.model(), trace));
        SystemTools systemTools = new SystemTools(oaInternalClient, oaAiProperties, userId);

        // steps 给前端渲染执行轨迹卡片；transcript 是回灌给模型的纯文本记录（步骤号 + 观察结果）
        List<Map<String, Object>> steps = new ArrayList<>();
        StringBuilder transcript = new StringBuilder();
        // status 先按最坏情况 MAX_STEPS 放着，只有模型真的 finish 才改 DONE，出错则改 FAILED
        String status = "MAX_STEPS";
        String answer = "";
        // 开始时间只用于最后算总耗时：审计 extra 和返回体里的 durationMs 都取这个差值
        long startedAt = System.currentTimeMillis();

        // 审批摘要这类任务必须同时看到流程详情与制度依据。小模型经常只查详情就 finish，
        // 所以把这两步做成后端预加载：模型仍可继续调用其它工具，但拿到的观察记录一定完整。
        // 触发条件用中文关键词判断：目标里出现这三个词就认为需要审批级分析，宁可多查一次也不漏制度依据
        if (goal.contains("审批摘要") || goal.contains("合规预审") || goal.contains("风险分析")) {
            try {
                // 从目标原话里抠流程编号；抠不到就跳过预加载，把判断交给模型
                Long processId = extractProcessId(goal);
                if (processId != null) {
                    String detail = act(tools, rdmTools, systemTools, userId,
                            new Decision("tool", "getProcessDetail", "processId=" + processId, "",
                                    "审批分析前先读取真实流程详情", Map.of("processId", processId)), allowWrite);
                    // 预加载结果也写进 transcript，模型下一轮就能直接看到真实流程与制度片段
                    transcript.append("步骤0 调用 getProcessDetail，参数 processId=").append(processId)
                            .append("\n观察结果：").append(clip(detail)).append("\n\n");
                    // 制度检索不经过模型，直接把命中片段拼进记录，避免模型自行编造制度条款
                    String policy = knowledgeService.searchSnippets(userId, "审批 出差 请假 报销 加班 制度 合规要求");
                    transcript.append("步骤0 调用 searchKnowledge，参数 question=审批 出差 请假 报销 加班 制度 合规要求")
                            .append("\n观察结果：").append(clip(policy)).append("\n\n");
                }
            } catch (Exception exception) {
                log.warn("审批分析预加载失败 userId={}", userId, exception);
                // 预加载失败不终止任务，把失败原因当观察写进记录，模型可以改用工具重新查
                transcript.append("步骤0 预加载失败：").append(clip(rootMessage(exception))).append("\n\n");
            }
        }

        // 主循环：一轮 = 一次模型决策 + 一次工具执行，最多跑 maxSteps 轮
        for (int index = 1; index <= maxSteps; index++) {
            Decision decision = null;
            String raw = "";
            boolean modelFailed = false;
            // 解析失败自动重试一次：小模型格式漂移（字段改名/带代码栅栏/截断）是常态，
            // 带着错误样本提醒一次大多能修正，两次都失败才终止
            for (int attempt = 0; attempt < 2 && decision == null; attempt++) {
                // 第二次尝试时把上次的原始输出（截断后）回给模型当错误样本，比单纯重问更容易让它纠正格式
                String repair = attempt == 0 ? ""
                        : "\n你上一次的输出无法解析：" + clip(raw)
                        + "\n请重新输出：只输出一个裸 JSON 对象，禁止 markdown 代码块与任何解释文字，"
                        + "action 只能是 \"tool\" 或 \"finish\"，工具名放 \"tool\" 字段，参数放 \"args\" 对象。";
                try {
                    // 系统提示词临时拼上「今天」和用户记忆（偏好/称呼）；不给日期模型无法把「明天」换算成具体日期。
                    // buildPrompt 的最后一个参数是剩余可执行步数 = 总步数 - 当前轮次 + 1
                    // 这一次模型调用同时产出「下一步决策」：系统提示词管输出格式与安全规则，用户提示词管当前进度
                    raw = completionService.complete(SYSTEM_PROMPT
                                    + "\n今天是 " + java.time.LocalDate.now() + "，相对日期（明天/后天/下周）以今天为基准换算成绝对日期。\n"
                                    + memoryService.inject(userId),
                            buildPrompt(goal, transcript.toString(), allowWrite, maxSteps - index + 1) + repair);
                } catch (Exception exception) {
                    modelFailed = true;
                    answer = "智能体调用模型失败：" + rootMessage(exception);
                    break;
                }
                decision = parse(raw);
                // 解析失败 decision 仍是 null，外层 for 会带着这次原始输出再试一次
            }
            // 模型本身调不通（超时/鉴权/额度）：直接失败，不再重试
            if (modelFailed) {
                status = "FAILED";
                break;
            }
            // 两次都解析不出 JSON：终止任务，并把原始输出留在 answer 和步骤里，方便前端与日志排查
            if (decision == null) {
                status = "FAILED";
                answer = "智能体输出了无法解析的决策，已终止。原始输出：" + clip(raw);
                steps.add(step(index, "invalid", "", "", "", clip(raw), false, 0));
                break;
            }
            // finish：模型认为信息够了，answer 就是最终结论，这一轮不再执行工具
            if (decision.finish()) {
                answer = decision.answer();
                steps.add(step(index, "finish", decision.tool(), "", decision.thought(),
                        decision.answer(), true, 0));
                status = "DONE";
                break;
            }
            // 单步耗时用纳秒计时再换算成毫秒，避免毫秒时钟精度不够
            // 这里只统计工具执行（含下游 HTTP），不含模型思考时间
            long stepStarted = System.nanoTime();
            String observation = act(tools, rdmTools, systemTools, userId, decision, allowWrite);
            long durationMs = (System.nanoTime() - stepStarted) / 1_000_000;
            // 写工具被开关拦下、或工具返回「失败：…」时，这一步标记为不成功，前端轨迹卡片会标红
            boolean writeBlocked = WRITE_TOOLS.contains(decision.tool()) && !allowWrite;
            steps.add(step(index, "tool", decision.tool(), decision.argsText(), decision.thought(),
                    observation, !writeBlocked && !observation.startsWith("失败"), durationMs));
            // 观察结果截到 800 字再回灌，防止多轮之后 transcript 把模型上下文撑爆
            transcript.append("步骤").append(index).append(" 调用 ").append(decision.tool())
                    .append("，参数 ").append(decision.argsText())
                    .append("\n观察结果：").append(clip(observation)).append("\n\n");
            // 走到最后一轮还没 finish：不再让模型继续决策，改为基于已有记录收尾，避免它接着幻想
            if (index == maxSteps) {
                status = "MAX_STEPS";
                answer = summarize(goal, transcript.toString());
            }
        }

        // 审计记状态、步数、写权限、实际工具调用次数与总耗时，方便事后追溯这次智能体做了什么
        boolean success = "DONE".equals(status);
        aiAuditService.logAgentRun(userId, goal, config.model(), success, Map.of(
                // 键 goal：目标原文（入口已限 500 字），审计里能直接看到用户让 AI 做什么
                "goal", goal,
                // 键 status：DONE/MAX_STEPS/FAILED 三态，区分「完成」「步数用尽」「异常终止」
                "status", status,
                // 键 steps：前端轨迹条数，包含 finish 那一轮，不等于真实工具调用次数
                "steps", steps.size(),
                // 键 allowWrite：本次是否开启写操作，事后追责时先看这个值
                "allowWrite", allowWrite,
                // 键 toolCalls：真实执行过的工具调用数（被写开关拒绝的尝试也计入）
                "toolCalls", tools.getTrace().size(),
                // 键 durationMs：从进入 runBody 到落审计的总耗时，单位毫秒
                "durationMs", System.currentTimeMillis() - startedAt,
                // 键 model：本次使用的模型名，便于对比不同模型的成功率
                "model", config.model()));

        // 返回结构：steps 给前端画人看的执行轨迹，toolCalls 是带参数/成败的原始工具调用明细，用途不同不能合并
        Map<String, Object> result = new LinkedHashMap<>();
        // 键 goal：回显任务目标，前端用作结果页标题
        result.put("goal", goal);
        // 键 status：前端按三态决定展示「已完成/步数用尽/失败」的标签颜色
        result.put("status", status);
        // 键 answer：给用户的最终结论；失败时是错误说明，MAX_STEPS 时是模型基于记录的收尾
        result.put("answer", answer);
        // 键 steps：人看的轨迹卡片，每轮一条
        result.put("steps", steps);
        // 键 toolCalls：机器看的原始调用明细，含参数、成败、耗时，供审计与排查
        result.put("toolCalls", tools.getTrace());
        result.put("allowWrite", allowWrite);
        result.put("model", config.model());
        // 键 durationMs：总耗时，前端展示「本次执行 N 秒」
        result.put("durationMs", System.currentTimeMillis() - startedAt);
        return result;
    }

    /** 拼本轮用户提示词：目标 + 写权限 + 剩余步数 + 已执行记录，让模型知道现在能做什么、还剩几步。 */
    private String buildPrompt(String goal, String transcript, boolean allowWrite, int remaining) {
        // 写权限必须显式告诉模型，否则它会尝试调用被后端拒绝的写工具，白白浪费一步
        // 记录为空时明确写「尚未执行」，避免模型误以为前面漏看了步骤
        return "今天是 " + LocalDate.now() + "。\n"
                + "任务目标：" + goal + "\n"
                + "写操作权限：" + (allowWrite ? "允许提交与审批" : "禁止提交与审批，只能查询并给出方案") + "\n"
                + "剩余可执行步数：" + remaining + "\n"
                + (transcript.isBlank() ? "尚未执行任何步骤。\n" : "已执行步骤：\n" + transcript)
                + "请输出下一步的 JSON 决策。";
    }

    /** 执行一步动作：工具调用或知识库检索 */
    private String act(OaTools tools, RdmTools rdmTools, SystemTools systemTools,
                       Long userId, Decision decision, boolean allowWrite) {
        String tool = decision.tool();
        Map<String, Object> args = decision.args();
        // 写工具再拦一次：模型即使无视提示词硬调，也执行不了，只能拿到这句拒绝继续推理
        if (WRITE_TOOLS.contains(tool) && !allowWrite) {
            return "拒绝执行：本次任务未开启写操作权限。请改为给出方案，等用户确认后再执行。";
        }
        try {
            // 按工具名分发：args 来自模型 JSON，可能缺字段或类型不对，
            // 所以统一用 asInt/asLong/asDouble/asBool 转换，转不出来传 null 由工具自己校验报错
            // 流程/考勤/公告/任务类工具走 OaTools，知识库检索直接调 AiKnowledgeService，
            // 经营数据与预警处理走 RdmTools，工资条走 SystemTools；写工具已在上面拦过
            String result = switch (tool) {
                // 查待审批流程（只读，无参数）
                case "queryMyTodoProcesses" -> tools.queryMyTodoProcesses();
                // 查考勤（只读，year/month 缺省由工具自己兜）
                case "queryMyAttendance" -> tools.queryMyAttendance(
                        asInt(args.get("year")), asInt(args.get("month")));
                // 查公告列表（只读）
                case "queryNotices" -> tools.queryNotices();
                // 查我收到的任务（只读）
                case "queryMyTasks" -> tools.queryMyTasks();
                // 查单条流程详情（只读，processId 必须是真实编号）
                case "getProcessDetail" -> tools.getProcessDetail(asLong(args.get("processId")));
                // 提交请假（写操作，参数已在上面过白名单，这里做类型转换）
                case "submitHolidayProcess" -> tools.submitHolidayProcess(
                        text(args.get("holidayType")), text(args.get("startTime")),
                        text(args.get("endTime")), asDouble(args.get("days")), text(args.get("reason")));
                // 提交报销（写操作，金额转 Double、日期转字符串）
                case "submitExpenseProcess" -> tools.submitExpenseProcess(
                        text(args.get("subject")), asDouble(args.get("totalMoney")),
                        text(args.get("reimbursementDate")), text(args.get("reason")));
                // 审批流程（写操作，approved 决定通过/驳回）
                case "reviewTodoProcess" -> tools.reviewTodoProcess(
                        asLong(args.get("processId")), asBool(args.get("approved")), text(args.get("opinion")));
                // 知识库检索（只读）：直接调服务拿片段，不走 OaTools
                case "searchKnowledge" -> knowledgeService.searchSnippets(userId, text(args.get("question")));
                // 查项目台账（只读）
                case "queryMyProjects" -> rdmTools.queryMyProjects();
                // 查单项目经营详情（只读，projectId 来自台账）
                case "queryProjectDetail" -> rdmTools.queryProjectDetail(asLong(args.get("projectId")));
                // 查经营驾驶舱总览（只读，需经营查看权限）
                case "queryCockpitOverview" -> rdmTools.queryCockpitOverview();
                // 查项目毛利排名（只读）
                case "queryProjectProfits" -> rdmTools.queryProjectProfits();
                // 查我的经营预警（只读）
                case "queryMyAlerts" -> rdmTools.queryMyAlerts();
                // 查我的提成池（只读，仅本人）
                case "queryMyCommission" -> rdmTools.queryMyCommission();
                // 查我的工资条（只读，仅本人已发布）
                case "queryMyPayslips" -> systemTools.queryMyPayslips();
                // 处理预警（写操作，status 只接受 HANDLED/IGNORED）
                case "handleMyAlert" -> rdmTools.handleMyAlert(
                        asLong(args.get("alertId")), text(args.get("status")), text(args.get("remark")));
                // 存结项报告草稿（写操作，四段内容原样透传）
                case "saveClosureReport" -> rdmTools.saveClosureReport(
                        asLong(args.get("projectId")), text(args.get("title")), text(args.get("summary")),
                        text(args.get("gain")), text(args.get("loss")), text(args.get("leftover")));
                // 未知工具：把可用工具名回给模型，让它下一轮选对
                default -> "未知工具：" + tool + "。可用工具：" + String.join("、", TOOL_LABELS.keySet());
            };
            // 工具返回空时给一句占位说明，避免前端卡片空白、模型误以为没执行过
            return result == null || result.isBlank() ? "（工具未返回任何内容）" : result;
        } catch (Exception exception) {
            // 工具内部异常（权限不足、下游 500 等）转成观察结果交回模型，让它决定换方案还是收尾
            log.warn("智能体执行工具失败 userId={} tool={}", userId, tool, exception);
            return "失败：" + rootMessage(exception);
        }
    }

    /** 解析模型输出的 JSON 决策；解析不出来返回 null（调用方重试一次后终止） */
    private Decision parse(String raw) {
        String json = extractJson(raw);
        if (json == null) return null;
        try {
            // JSON.parseObject 把模型输出转成 Map；下面字段全靠 get，缺字段当空串处理
            Map<?, ?> map = JSON.parseObject(json, Map.class);
            String action = text(map.get("action"));
            String thought = text(map.get("thought"));
            // 两种都当结束：action 明确写 finish，或者只给了 answer 没给工具名（小模型常见的偷懒写法）
            if ("finish".equalsIgnoreCase(action) || map.containsKey("answer") && toolOf(map).isBlank()) {
                return new Decision("finish", "", "", text(map.get("answer")), thought, Map.of());
            }
            // 工具名和参数都做别名兼容：小模型常把 tool 写成 toolName、把 args 写成 arguments
            String tool = toolOf(map);
            if (tool.isBlank()) return null;
            Map<String, Object> args = argsOf(map);
            return new Decision("tool", tool, JSON.toJSONString(args), "", thought, args);
        } catch (Exception exception) {
            return null;
        }
    }

    /** 工具名兼容：小模型会把 tool 写成 queryTool/toolName 等别名 */
    private String toolOf(Map<?, ?> map) {
        // 按优先级依次尝试，命中第一个非空值就返回；全空时返回空串，由 parse 判为无效决策
        for (String key : List.of("tool", "queryTool", "toolName", "tool_name", "name")) {
            String value = text(map.get(key));
            if (!value.isBlank()) return value;
        }
        return "";
    }

    /** 参数兼容：args / arguments / params */
    private Map<String, Object> argsOf(Map<?, ?> map) {
        // 只接受 Map 类型的参数对象：模型若把参数写成字符串或数组，按「无参数」处理，让工具报缺参
        for (String key : List.of("args", "arguments", "params")) {
            Object value = map.get(key);
            if (value instanceof Map<?, ?> argsMap) return castMap(argsMap);
        }
        return Map.of();
    }

    /**
     * 从模型输出里抠出 JSON 对象：容忍 markdown 代码栅栏与前后解释文字；
     * 引号感知地配对花括号，输出被 maxTokens 截断时按深度补齐右括号再试。
     */
    private String extractJson(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String text = raw.trim();
        // 先剥掉 markdown 代码栅栏：去掉首行 ``` 和末尾 ```，只留中间的 JSON 主体
        if (text.startsWith("```")) {
            int lineEnd = text.indexOf('\n');
            if (lineEnd < 0) return null;
            text = text.substring(lineEnd + 1);
            int fence = text.lastIndexOf("```");
            if (fence >= 0) text = text.substring(0, fence);
            text = text.trim();
        }
        int start = text.indexOf('{');
        if (start < 0) return null;
        // 从第一个 { 开始做引号感知的花括号配对：字符串里的 {} 和转义引号都不能计入深度
        boolean inString = false;
        int depth = 0;
        for (int index = start; index < text.length(); index++) {
            char character = text.charAt(index);
            if (inString) {
                if (character == '\\') index++;
                else if (character == '"') inString = false;
            } else if (character == '"') {
                inString = true;
            } else if (character == '{') {
                depth++;
            } else if (character == '}') {
                depth--;
                if (depth == 0) return text.substring(start, index + 1);
            }
        }
        if (depth > 0) {
            // 截断兜底：字符串截在半截时闭合引号，再按未配对深度补右括号
            StringBuilder fixed = new StringBuilder(text.substring(start));
            if (inString) fixed.append('"');
            fixed.append("}".repeat(Math.min(depth, 8)));
            return fixed.toString();
        }
        // 一个完整对象都没配对成功（例如只输出了半句解释），返回 null 让调用方触发重试
        return null;
    }

    /** 达到步数上限时，让模型基于真实执行记录收尾，而不是让它继续幻想 */
    private String summarize(String goal, String transcript) {
        try {
            // 这是本次任务最后一次模型调用：只做总结、不再调工具；
            // transcript 每步已在拼装时截到 800 字（见 clip），提示词长度不会随轮次无限膨胀
            return completionService.complete(
                    "你是办公助理，需要依据已有的执行记录给用户一个诚实的结论：已经确认了什么、还没做什么、下一步建议。"
                            + "只陈述记录里真实发生的事，不得编造未执行过的动作。",
                    "任务目标：" + goal + "\n\n执行记录：\n" + transcript + "\n请给出结论。");
        } catch (Exception exception) {
            // 收尾模型也调不通时给固定文案，保证前端一定有结论可展示，不把异常抛给用户
            return "已达到最大步数，任务未全部完成。";
        }
    }

    /** 把单步结果组装成前端轨迹卡片：轮次、动作、工具中文名、参数、思考、观察、成败、耗时。 */
    private Map<String, Object> step(int index, String action, String tool, String args,
                                     String thought, String observation, boolean success, long durationMs) {
        // 用 LinkedHashMap 保证字段顺序稳定，前端按固定顺序渲染卡片
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("index", index);
        item.put("action", action);
        item.put("tool", tool);
        // 没有登记中文名的工具直接显示英文名，避免前端出现 null
        item.put("toolLabel", TOOL_LABELS.getOrDefault(tool, tool));
        item.put("args", args);
        item.put("thought", thought);
        // 观察结果同样截到 800 字，避免单条长文本把轨迹卡片撑爆
        item.put("observation", clip(observation));
        item.put("success", success);
        item.put("durationMs", durationMs);
        return item;
    }

    /** 一次读出 aoa_system_setting 里 AI 分组的全部配置，供下面各开关方法按 key 取值。 */
    private Map<String, String> settings() {
        // 只查 setting_group='AI' 的行，避免每次判断开关都扫全表；
        // 拉取器把每行收成 setting_key → setting_value 的 Map
        return jdbcTemplate.query(
                "SELECT setting_key, setting_value FROM aoa_system_setting WHERE setting_group = 'AI'",
                rs -> {
                    Map<String, String> values = new LinkedHashMap<>();
                    while (rs.next()) values.put(rs.getString(1), rs.getString(2));
                    return values;
                });
    }

    /** 读布尔开关：没配置或空串时用调用方给的默认值，配置缺失不应让功能整体不可用。 */
    private boolean boolSetting(String key, boolean fallback) {
        String value = settings().get(key);
        // Boolean.parseBoolean 只把 "true"（忽略大小写）当 true，其它非空值一律 false；只有空值才用默认值
        return value == null || value.isBlank() ? fallback : Boolean.parseBoolean(value.trim());
    }

    /** 读整型配置（如最大步数）：缺失、空值或不是数字都回退默认值，避免配置写错把智能体卡死。 */
    private int intSetting(String key, int fallback) {
        try {
            // settings().get 可能返回 null，Integer.parseInt(null) 会抛异常，正好由 catch 统一回落默认值
            return Integer.parseInt(settings().get(key));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    /** 把 JSON 反序列化出的 Map<?,?> 强转成 Map<String,Object>：键本来就来自 JSON 字符串，只做类型层面的转换。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Map<?, ?> source) {
        // 泛型擦除后键类型无法在运行时校验，这里只做编译期类型收敛，键来自 JSON 字符串本身是安全的
        return (Map<String, Object>) source;
    }

    // 下面几个 asXxx 负责把模型给的参数转成 Java 类型：缺失或格式不对统一返回 null，由工具侧校验并报错
    /** 把模型参数转成 Integer（如考勤年份、月份）；类型不匹配就返回 null，由工具自己报「参数缺失」。 */
    private Integer asInt(Object value) {
        if (value == null) return null;
        // 数字类型直接 intValue；字符串只接受纯整数写法，带小数点的字符串会解析失败按缺失处理
        if (value instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 把模型参数转成 Long（流程号/预警号可能超过 int 范围，统一按 long 解析避免截断）；转不出来返回 null。 */
    private Long asLong(Object value) {
        if (value == null) return null;
        // 数字类型直接 longValue；字符串走 Long.parseLong，非法格式返回 null 而不是抛给上层
        if (value instanceof Number number) return number.longValue();
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 从「请对流程 1100 进行…」之类目标里取真实流程编号，取不到就交给模型自己判断 */
    private Long extractProcessId(String goal) {
        if (goal == null || goal.isBlank()) return null;
        Matcher matcher = Pattern.compile("(?:流程|processId)\\D{0,12}(\\d{1,18})", Pattern.CASE_INSENSITIVE)
                .matcher(goal);
        return matcher.find() ? asLong(matcher.group(1)) : null;
    }

    /** 把模型给的数字参数转成 Double：本身是数字直接取，字符串解析失败返回 null（表示参数不可用）。 */
    private Double asDouble(Object value) {
        if (value == null) return null;
        if (value instanceof Number number) return number.doubleValue();
        try {
            return Double.parseDouble(String.valueOf(value).trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 把模型参数转成布尔：兼容 true/1/是/通过 和 false/0/否/驳回，认不出来返回 null。 */
    private Boolean asBool(Object value) {
        if (value == null) return null;
        if (value instanceof Boolean flag) return flag;
        String text = String.valueOf(value).trim();
        if (text.equalsIgnoreCase("true") || text.equals("1") || text.equals("是") || text.equals("通过")) return true;
        if (text.equalsIgnoreCase("false") || text.equals("0") || text.equals("否") || text.equals("驳回")) return false;
        return null;
    }

    /** 观察结果统一截到 800 字：既控制回灌提示词的长度，也避免前端轨迹卡片被长文本撑爆。 */
    private String clip(String value) {
        if (value == null) return "";
        String text = value.trim();
        return text.length() > 800 ? text.substring(0, 800) + "…" : text;
    }

    /** 取异常里能给用户看的那句话；消息为空时兜底成「服务暂时不可用」，不把堆栈抛给前端。 */
    private String rootMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? "服务暂时不可用" : message;
    }

    /** 把任意值转成去空格字符串，null 当空串（决策里的参数文本、观察结果都用它收口）。 */
    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** 模型一轮输出的决策：action=tool 时看 tool/args，action=finish 时看 answer。 */
    private record Decision(String action, String tool, String argsText, String answer,
                            String thought, Map<String, Object> args) {
        boolean finish() { return "finish".equalsIgnoreCase(action); }
    }
}
