package com.oacloud.ai.tool;

import com.alibaba.fastjson2.JSON;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.service.AiArtifactService;
import com.oacloud.ai.service.AiDocumentComposerService;
import com.oacloud.ai.service.AiDocumentParseService;
import com.oacloud.ai.service.AiTableDataService;
import com.oacloud.common.security.PermissionGuard;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.BooleanSupplier;

/**
 * AI 执行任务（后台 Agent 跑多步任务）专用的工具箱。
 *
 * <p>与 {@link OaTools} 的区别：这里的调用绑定到某一次 executionId，可统计调用次数、
 * 支持取消、可生成产物文件。身份与审批回调只由构造器传入，模型无法通过参数伪造。</p>
 *
 * <p>每次任务 new 一个实例，因此 observer/calls/cancellation 都是"本次执行"级状态。</p>
 */
public class AssistantWorkTools {
    /** 当前登录人：所有工具调用都以此人身份鉴权 */
    private final Long userId;
    /** 本次执行ID：产物落库、文件归属都挂在这上面 */
    private final String executionId;
    /** 产物服务：生成 docx/xlsx/csv/txt/md 并落库供下载 */
    private final AiArtifactService artifacts;
    /** 业务服务内部客户端：发件账号、收件人候选、通讯录 */
    private final OaInternalClient client;
    /** 权限守卫：文件与邮件工具统一校验 ai:draft */
    private final PermissionGuard permissions;
    /** 写操作确认回调：交给上层生成"待确认"操作，工具本身不直接发信 */
    private final BiFunction<String, Map<String, Object>, String> confirmation;
    /** 调用观察者：每次工具调用推一条轨迹给前端展示进度 */
    private Consumer<Map<String, Object>> observer = trace -> {};
    /** 已调用次数：超过上限即中断，防止模型在同一任务里反复刷工具 */
    private int calls;
    /** 取消判定：用户点停止后，工具执行前/后都会检查 */
    private BooleanSupplier cancellation = () -> false;
    /** 工具开始回调：前端显示"正在生成文件/正在查通讯录"之类的提示 */
    private Consumer<String> started = label -> {};

    /** 构造器注入：身份与审批回调一次性确定，后续链式方法只挂观察者与取消判定 */
    public AssistantWorkTools(Long userId, String executionId, AiArtifactService artifacts, OaInternalClient client,
                              PermissionGuard permissions, BiFunction<String, Map<String, Object>, String> confirmation) {
        this.userId = userId;
        this.executionId = executionId;
        this.artifacts = artifacts;
        this.client = client;
        this.permissions = permissions;
        this.confirmation = confirmation;
    }

    /** 长文档分段编排服务（可选注入；未注入时 writeDocument 不可用） */
    private AiDocumentComposerService composer;

    /** 可选注入长文档编排服务（链式）；未注入时 writeDocument 会提示服务不可用，而不是抛空指针。 */
    public AssistantWorkTools composer(AiDocumentComposerService composer) {
        this.composer = composer;
        return this;
    }

    /** 文档解析服务（可选注入；用于对话中引用已上传文档） */
    private AiDocumentParseService documents;

    /** 可选注入文档解析服务（链式）；未注入时 parseDocument 会提示解析服务不可用。 */
    public AssistantWorkTools documents(AiDocumentParseService documents) {
        this.documents = documents;
        return this;
    }

    /** 挂载调用观察者（链式调用） */
    public AssistantWorkTools observe(Consumer<Map<String, Object>> observer) {
        this.observer = observer;
        return this;
    }

    /** 挂载取消判定（链式调用），传 null 视为永不取消 */
    public AssistantWorkTools cancelWhen(BooleanSupplier cancellation) {
        this.cancellation = cancellation == null ? () -> false : cancellation;
        return this;
    }

    /** 挂载"工具开始"回调（链式调用） */
    public AssistantWorkTools onStart(Consumer<String> started) {
        this.started = started;
        return this;
    }

    /**
     * 工具执行统一包装：取消检查 → 计数限流（最多 12 次）→ 执行 → 轨迹上报。
     *
     * <p>取消异常原样抛出（由上层终止整个任务）；其他异常转成文案返回给模型，
     * 让模型能换策略继续，而不是整段执行崩掉。轨迹里的 pending 表示"已生成待确认操作、尚未真实执行"。</p>
     */
    private String execute(String name, String label, Supplier<String> operation) {
        long startedAt = System.nanoTime();
        boolean success = false;
        String result;
        try {
            if (cancellation.getAsBoolean()) throw new java.util.concurrent.CancellationException("任务已停止");
            this.started.accept(label);
            if (++calls > 12) throw new IllegalArgumentException("本次文件与邮件工具调用已达上限，请结束本次回答");
            result = operation.get();
            if (cancellation.getAsBoolean()) throw new java.util.concurrent.CancellationException("任务已停止");
            success = true;
        } catch (java.util.concurrent.CancellationException exception) {
            // 取消不是失败：原样抛给上层，让任务落到「已停止」而不是「失败」，轨迹也不补记
            throw exception;
        } catch (Exception e) { result = "工具执行失败：" + Objects.toString(e.getMessage(), "服务不可用"); }
        // pending 靠返回文本前缀「待确认」识别，因此确认回调必须返回以「待确认」开头的文案
        // 轨迹字段：name 工具英文名、label 中文动作名、success 是否执行成功、pending 是否只生成了待确认操作、
        // durationMs 本次耗时（纳秒差除以 1_000_000 换成毫秒）、summary 前端展示用的一句话
        // summary 的三元先判成败：失败直接给错误文案，成功再分「待确认」「已返回结果」两种
        observer.accept(Map.of("name", name, "label", label, "success", success,
                "pending", result.startsWith("待确认"), "durationMs", (System.nanoTime() - startedAt) / 1_000_000,
                "summary", success ? result.startsWith("待确认") ? "待用户确认，尚未执行" : "工具已返回结果" : result));
        return result;
    }

    /** 导出真实业务数据为 xlsx/csv：按数据源查业务系统组装行列，落库成文件后返回文件编号与文件名。 */
    @Tool(description = "导出真实业务数据为Excel/CSV（推荐用于「导出考勤/任务/待办/公告」这类请求）。"
            + "你只需指定数据源、查询条件和想要的列名，后端直接查业务系统拿真实数据组装表格，不要自己编造数据行。"
            + "source 支持：ATTENDANCE（考勤明细，可传 year/month）、ATTENDANCE_STATS（考勤统计，含姓名/部门/迟到次数，可传 year/month）、"
            + "TASKS（我的任务）、TODO（我的待办）、NOTICES（公告）。"
            + "columns 填用户明确要求的中文列名数组；用户没指定就填空数组用默认列。"
            + "生成后回答里说明文件已生成即可，禁止写任何下载链接。")
    public String exportDataToSheet(@ToolParam(description = "文件名，不含扩展名") String name,
                                    @ToolParam(description = "xlsx 或 csv") String format,
                                    @ToolParam(description = "数据源：ATTENDANCE/ATTENDANCE_STATS/TASKS/TODO/NOTICES") String source,
                                    @ToolParam(description = "查询条件JSON。考勤统计必须写清月份：上个月填 {\"period\":\"LAST_MONTH\"}，本月填 {\"period\":\"THIS_MONTH\"}，"
                                            + "指定月份填 {\"year\":2026,\"month\":10}；用户说「所有人/全员/全公司」时额外加 \"scope\":\"ALL\"（仅人事部可用，后端会校验权限，"
                                            + "非人事部调用会被拒绝）；只查自己不要加 scope；无条件填 {}") Map<String, Object> params,
                                    @ToolParam(description = "用户要求的中文列名数组，如 [\"姓名\",\"部门\",\"迟到次数\"]；未指定填空数组") List<String> columns) {
        return execute("exportDataToSheet", "导出业务数据", () -> {
            if (tables == null) throw new com.oacloud.common.exception.BusinessException("数据导出服务暂不可用");
            // 数据源只认 5 个枚举、列名为空时用默认列头；查不到数据会直接报错，不会生成只有表头的空表
            List<List<String>> rows = tables.rows(userId, source, params, columns);
            // 返回 artifactId（文件编号）、fileName、size，模型只能引用这个真实编号
            return JSON.toJSONString(artifacts.create(userId, executionId, name, format, "", rows));
        });
    }

    /** 表格数据自动回填服务（可选注入；未注入时 exportDataToSheet 不可用） */
    private AiTableDataService tables;

    /** 可选注入表格数据服务（链式）；未注入时 exportDataToSheet 会提示数据导出服务不可用。 */
    public AssistantWorkTools tables(AiTableDataService tables) {
        this.tables = tables;
        return this;
    }

    /**
     * 生成办公文件：把参数交给产物服务落库，返回真实文件编号与下载信息，模型只能据此声称「已生成」。
     * 内部先用格式白名单过滤，再写产物表；返回 JSON 含 artifactId（文件编号）、fileName、size。
     * 表格格式要求表头加至少一行真实数据，避免生成只有表头的空表。
     */
    @Tool(description = "实际生成可下载的办公文件，仅当用户要求文件时调用。支持docx、xlsx、csv、txt、md；不能生成PDF、不能控制本地电脑。正文和表格必须来自用户资料或已成功查询的数据，不能编造。表格首行为表头。返回真实文件编号后才能声称文件已生成，不要编造URL。")
    public String generateOfficeFile(@ToolParam(description = "文件名称，不含路径") String name,
                                    @ToolParam(description = "docx、xlsx、csv、txt、md之一") String format,
                                    @ToolParam(description = "文档正文；表格格式填空字符串") String content,
                                    @ToolParam(description = "xlsx/csv的二维字符串数组，首行为表头，后面必须跟真实数据行；文档格式填空数组") List<List<String>> rows) {
        return execute("generateOfficeFile", "生成办公文件", () -> {
            // 防止模型只传表头导致空表：导出业务数据应改用 exportDataToSheet
            // 条件一：format（null 转空串、统一转小写）属于 xlsx/csv；条件二：rows 为空或不足 2 行（1 行表头 + 至少 1 行数据）
            if (Set.of("xlsx", "csv").contains(Objects.toString(format, "").toLowerCase(Locale.ROOT))
                    && (rows == null || rows.size() < 2))
                throw new com.oacloud.common.exception.BusinessException(
                        "表格只有表头没有数据行，禁止生成空表。如果是导出业务数据（考勤/任务/待办/公告），请改用 exportDataToSheet 工具");
            // 格式白名单在产物服务里（txt/md/csv/docx/xlsx/pptx）；PPT 走单独的 generatePpt，不在这里拼 pptx
            return JSON.toJSONString(artifacts.create(userId, executionId, name, format, content, rows));
        });
    }

    /** 读取本人已上传文档的解析文本：documentId 必须是本人上传后解析出的编号，不属于自己会报错。 */
    @Tool(description = "读取用户已上传并解析的文档内容（PDF/Word/Excel/图片）。当用户说「我上传的文档」「刚才那份合同/发票」"
            + "并给出 documentId 时调用，返回提取的文字供后续分析，不得编造文档内容。documentId 来自文档解析页面上传后的返回结果。")
    public String parseDocument(@ToolParam(description = "文档ID，来自文档解析页面上传后的 documentId") String documentId) {
        return execute("parseDocument", "读取文档内容", () -> {
            if (documents == null) throw new com.oacloud.common.exception.BusinessException("文档解析服务暂不可用");
            // 上传解析时已截到 10 万字（上限 100000 字符），这里原样返回，不再二次改写
            return documents.contentOf(userId, documentId);
        });
    }

    /** 把会议纪要拆成行动项，交给确认回调生成待确认操作；用户点确认前不会真正创建任务。 */
    @Tool(description = "把会议纪要拆解成行动项任务，经用户确认后创建。传入纪要原文，系统提取每条行动项；"
            + "recipes 是 [{title,description,receiverIds,endTime}] 的结构化数组，来自纪要与通讯录的真实数据，不得编造负责人。"
            + "调用后返回待确认操作，用户确认后才真正建任务。")
    public String minuteToTasks(@ToolParam(description = "会议纪要原文") String minutes,
                                @ToolParam(description = "行动项数组，每项含 title、description、receiverIds（用户ID数字数组）、endTime（yyyy-MM-dd HH:mm）") List<Map<String, Object>> recipes) {
        // Map.of 不允许 null：纪要为空时放空串、行动项为空时放空列表，确认卡片里再让用户补充
        return confirmation.apply("minuteToTasks", Map.of("minutes", minutes == null ? "" : minutes,
                "recipes", recipes == null ? List.of() : recipes));
    }

    /** 用户确认后真正创建任务：由 AiExecutionService.dispatch 调用，不暴露给模型直接调用 */
    public String commitMinuteTasks(List<?> recipes) {
        if (recipes.isEmpty()) throw new com.oacloud.common.exception.BusinessException("没有可创建的行动项");
        int created = 0;
        // 模型可能把用户ID写成字符串，逐个转 Long，转不动的直接丢弃，不让一条脏数据卡住整批
        for (Object item : recipes) {
            if (!(item instanceof Map<?, ?> recipe)) continue;
            String title = Objects.toString(recipe.get("title"), "").strip();
            if (title.isEmpty()) continue;
            String description = Objects.toString(recipe.get("description"), "");
            String endTime = Objects.toString(recipe.get("endTime"), "");
            List<Long> receiverIds = new ArrayList<>();
            if (recipe.get("receiverIds") instanceof List<?> ids) for (Object id : ids) {
                try { receiverIds.add(Long.valueOf(String.valueOf(id))); } catch (NumberFormatException ignored) {}
            }
            client.createTask(userId, title, description, endTime, receiverIds);
            created++;
        }
        // 一条都没建出来时抛错，避免前端提示「已创建 0 个任务」
        if (created == 0) throw new com.oacloud.common.exception.BusinessException("行动项均不合法，未创建任务");
        return "已创建 " + created + " 个任务";
    }

    /** 写长文档并生成 docx：按大纲逐章生成正文后落库，绕开单次输出长度限制，返回文件产物信息。 */
    @Tool(description = "写一份完整的长文档并生成可下载的 Word（.docx），适合报告、方案、总结等需要多章节的正式文书。"
            + "只需传入写作主题与必须包含的真实素材（可以是已查询的数据），系统会自动拆分章节逐段生成，不受单次输出长度限制。"
            + "内容不得编造用户未提供的具体事实。返回真实文件编号后才能声称已生成。")
    public String writeDocument(@ToolParam(description = "文件名称，不含扩展名") String name,
                                @ToolParam(description = "写作主题与素材：用户原话需求，以及已查询到的真实数据；不要编造事实") String topic) {
        return execute("writeDocument", "撰写长文档", () -> {
            if (composer == null) throw new com.oacloud.common.exception.BusinessException("长文档生成服务暂不可用");
            // 正文由 composer 分段拼好（累计超过 9 万字会截断），这里只负责把正文落成 docx
            String content = composer.compose(topic);
            return JSON.toJSONString(artifacts.create(userId, executionId, name, "docx", content, null));
        });
    }

    /** 生成 pptx 演示文稿：slides 由模型给结构化页面，POI 渲染成文件，返回文件编号/文件名/大小。 */
    @Tool(description = "生成可下载的 PowerPoint 演示文稿（.pptx），仅当用户明确要求 PPT/幻灯片/演示文稿时调用。"
            + "slides 是幻灯片结构数组，每页含 title（标题，不超过200字）和 bullets（要点字符串数组，最多20条）；"
            + "内容必须来自用户原话或已成功查询的真实数据，不得编造。返回真实文件编号后才能声称已生成，不要编造下载链接。")
    public String generatePpt(@ToolParam(description = "文件名，不含路径和扩展名") String name,
                              @ToolParam(description = "幻灯片数组，每页结构 {\"title\":\"标题\",\"bullets\":[\"要点1\",\"要点2\"]}，最多50页") List<Map<String, Object>> slides) {
        // 页数（50）、每页标题字数（200）、要点条数（20）的上限由产物服务校验，超限直接报错而不静默截断
        return execute("generatePpt", "生成演示文稿",
                () -> JSON.toJSONString(artifacts.create(userId, executionId, name, "pptx", "", null, slides)));
    }

    /**
     * 查询本人可用发件账号：模型不得替用户挑账号，只能把候选交回给用户确认。
     * 内部走 OaInternalClient.scheduledMailAccounts，返回 JSON 数组（账号ID、邮箱、显示名）。
     */
    @Tool(description = "仅当用户要求邮件操作时查询本人可用发件账号，不得替用户选择账号。")
    public String queryMyMailAccounts() {
        return execute("queryMyMailAccounts", "查询发件账号", () -> {
            permissions.require(userId, "ai:draft");
            return JSON.toJSONString(client.scheduledMailAccounts(userId));
        });
    }

    /**
     * 按前缀查企业邮箱候选：用于锁定用户明确指定的收件人，不能据此擅自推断收件人。
     * 返回 JSON 数组（realName/deptName/companyEmail），模型只能从中挑用户明确点名的人。
     */
    @Tool(description = "按用户提供的邮箱前缀查询企业邮箱候选，不能据此擅自确定收件人。")
    public String findMailRecipients(String prefix) {
        return execute("findMailRecipients", "查找收件人", () -> {
            permissions.require(userId, "ai:draft");
            return JSON.toJSONString(client.scheduledMailRecipients(userId, prefix));
        });
    }

    /**
     * 组装邮件参数并交给确认回调：只生成待确认操作，真正发送由用户在页面点确认。
     * 内部先校验 ai:draft 权限和收件人是否在通讯录，再交给上层渲染确认卡片；
     * args 键为 accountId/recipients/subject/content/action，确认文案以「待确认」开头。
     */
    @Tool(description = "准备邮件草稿或发送操作，必须是用户明确要求且已给出发件账号、收件人、主题和正文。此工具只创建待确认操作，不会发送邮件；用户需要在页面确认。邮件是可选操作，普通任务不要调用。")
    public String prepareMail(@ToolParam(description = "本人发件账号真实ID") Long accountId,
                              @ToolParam(description = "用户明确指定的完整收件邮箱数组") List<String> recipients,
                              String subject, String content,
                              @ToolParam(description = "SEND或DRAFT。用户要求「发/发送/发一份/通知」都是SEND；只有用户明确说「存草稿」「先不要发」「写好别发」才用DRAFT，禁止默认选DRAFT。") String action) {
        // 确认卡片（待确认操作）的入参：accountId 发件账号、recipients 收件邮箱、subject 主题、content 正文、action 发送方式
        // 用 LinkedHashMap 而不是 Map.of：保留插入顺序，确认卡片字段展示顺序固定
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("accountId", accountId);                                    // 发件账号真实ID，必须来自 queryMyMailAccounts
        args.put("recipients", recipients == null ? List.of() : recipients); // 收件邮箱数组；null 换成空列表（Map 值不能为 null）
        args.put("subject", subject);                                        // 邮件主题，用户原话
        args.put("content", content);                                        // 邮件正文
        args.put("action", action);                                          // SEND 直接发 / DRAFT 存草稿
        return execute("prepareMail", "准备邮件操作", () -> {
            permissions.require(userId, "ai:draft");
            // 收件人必须在公司通讯录中：用户只给姓名/职位时模型必须先查 searchContacts，
            // 防止凭姓名/职位拼凑出 zhangsan@company.com 这类不存在的地址
            requireKnownRecipients(recipients);
            return confirmation.apply("prepareMail", args);
        });
    }

    /** 校验收件邮箱都在公司通讯录中（登录用户可见的联系人范围），查不到即拒绝并提示先查通讯录 */
    private void requireKnownRecipients(List<String> recipients) {
        if (recipients == null || recipients.isEmpty()) {
            throw new com.oacloud.common.exception.BusinessException("缺少收件邮箱：请先调用 searchContacts 查询真实邮箱，或让用户明确给出邮箱地址");
        }
        // 通讯录按登录用户可见范围返回（最多 200 人），邮箱统一去空格转小写后再比，避免大小写差异误判
        Set<String> known = new HashSet<>();
        try {
            for (Map<String, Object> contact : client.mailContacts(userId)) {
                Object email = contact.get("companyEmail");
                if (email != null) known.add(String.valueOf(email).trim().toLowerCase());
            }
        } catch (Exception e) {
            throw new com.oacloud.common.exception.BusinessException("通讯录服务暂不可用，无法核实收件邮箱，暂不准备邮件。请稍后重试");
        }
        // 任一收件人不在通讯录就整封拒绝，宁可让模型重查一次，也不能把邮件发给编造地址
        for (String recipient : recipients) {
            if (recipient == null || !known.contains(recipient.trim().toLowerCase())) {
                throw new com.oacloud.common.exception.BusinessException("收件人「" + recipient + "」不在公司通讯录中，可能是编造的地址："
                        + "请调用 searchContacts 查询真实邮箱后重试，或让用户确认收件人");
            }
        }
    }
}
