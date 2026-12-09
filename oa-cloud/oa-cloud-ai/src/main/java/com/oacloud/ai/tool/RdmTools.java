package com.oacloud.ai.tool;

import com.alibaba.fastjson2.JSON;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.config.OaAiProperties;
import com.oacloud.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 研发经营工具箱：AI 可调用的项目经营能力（查询为主，写操作需人工确认）。
 *
 * <p>与 {@link OaTools} 同一套约定：不做 Spring Bean，每次对话按当前用户
 * new 一个实例，用户身份由构造器传入——模型无法指定查别人的数据；
 * 数据可见范围由 rdm 服务按 X-User-Id 正常鉴权过滤，AI 不绕过任何权限。
 *
 * <p>查询能力：项目台账、项目详情、经营驾驶舱、项目毛利、经营预警、提成。
 * 写操作有三个：生成今日预警、处理预警、保存结项报告草稿，均挂
 * OaTools 同款 confirmWrites 人工确认；权限码仍由 rdm 后端校验。
 */
@Slf4j
public class RdmTools {

    /** 结果里不展示的大字段 */
    // List.of 构造不可变列表；键名包含任一片段（如 form_json、attach_url、password）就在 briefMap 里整列丢弃
    private static final List<String> SKIP_KEY_PARTS =
            List.of("json", "attach", "file", "profile", "password");

    /** 业务服务内部客户端：研发经营数据（项目、驾驶舱、预警、提成）都从 rdm 服务取 */
    private final OaInternalClient client;
    /** AI 配置：控制单次返回条数与工具箱开关 */
    private final OaAiProperties properties;
    /** 当前登录人：下游 rdm 服务按他的数据权限裁剪，模型无法指定查别人 */
    private final Long userId;
    /** 审计回调：调用后把轨迹交给上层写 aoa_audit，null 表示不审计 */
    private final Consumer<Map<String, Object>> auditListener;
    /** 本次对话的工具调用轨迹，供前端展示与答案溯源 */
    private final List<Map<String, Object>> trace = new ArrayList<>();
    /** 本轮对话可下发的图表（数据取自接口原始行，不经过模型转述） */
    private final List<Map<String, Object>> charts = new ArrayList<>();
    /** 写操作确认回调：非 null 时写工具先交给上层落成待确认动作 */
    private java.util.function.BiFunction<String, Map<String, Object>, String> confirmation;

    /** 简化构造器：不需要审计回调时传 null。 */
    public RdmTools(OaInternalClient client, OaAiProperties properties, Long userId) {
        this(client, properties, userId, null);
    }

    /** 写操作确认：与 OaTools.confirmWrites 同一约定，未挂载时写操作直接执行 */
    public RdmTools confirmWrites(java.util.function.BiFunction<String, Map<String, Object>, String> confirmation) {
        this.confirmation = confirmation;
        return this;
    }

    /** 写操作统一入口：有确认回调就只交出「工具名 + 参数」等用户确认，没有（如定时任务）就直接执行。 */
    private String write(String name, Map<String, Object> args, java.util.function.Supplier<String> action) {
        // 三元：没有确认回调（定时任务等）直接执行 action；有回调则只交出「工具名 + 参数」，等用户点确认
        return confirmation == null ? action.get() : confirmation.apply(name, args);
    }

    /** 完整构造器：userId 由服务端注入，rdm 接口按它鉴权，模型无法指定查别人的数据。 */
    public RdmTools(OaInternalClient client, OaAiProperties properties, Long userId,
                    Consumer<Map<String, Object>> auditListener) {
        this.client = client;
        this.properties = properties;
        this.userId = userId;
        this.auditListener = auditListener;
    }

    /** 本次对话实际发生的工具调用，调用方与 OaTools 的轨迹合并展示 */
    public List<Map<String, Object>> getTrace() {
        return List.copyOf(trace);
    }

    /** 本次对话可渲染的图表（由接口原始数据推导，最多 2 张） */
    public List<Map<String, Object>> getCharts() {
        return List.copyOf(charts);
    }

    /** 尝试把一批原始行转成图表，转不出来就跳过 */
    private void chart(String title, List<Map<String, Object>> rows) {
        if (charts.size() >= 2) return;
        // spec 由前端直接渲染：柱状图为 {kind:"bar",title,categories,series}，饼图为 {kind:"pie",title,data:[{name,value}]}
        Map<String, Object> spec = com.oacloud.ai.service.AiChartCollector.build(title, rows);
        if (spec != null) charts.add(spec);
    }

    // ==================== 只读能力 ====================

    /** 查询当前用户有权限查看的项目台账，返回 projectId 等基本字段。 */
    @Tool(description = "查询当前用户有权查看的项目台账（研发经营）。"
            + "返回项目编号、名称、状态、合同额等。"
            + "当用户问「我有哪些项目」「项目台账」「在做什么项目」时调用。"
            + "返回的 projectId 可用于查询项目详情。")
    public String queryMyProjects() {
        return execute("queryMyProjects", "查项目台账", () -> {
            // userId 由构造器注入（当前用户），size 由 maxRows() 限制，避免一次拉回整张台账
            List<Map<String, Object>> rows = client.rdmProjects(userId, maxRows());
            return render("我可见的项目", rows);
        });
    }

    /** 查询单个项目的经营详情（合同额/成本/毛利等），序列化前先裁掉大字段。 */
    @Tool(description = "查询单个研发项目的完整详情，含合同额、成本、毛利等经营概要。"
            + "必须先通过 queryMyProjects 拿到真实 projectId，禁止猜测编号。"
            + "当用户问「XX项目的成本/毛利/合同额」「项目详情」时调用。")
    public String queryProjectDetail(
            @ToolParam(description = "项目编号 projectId，必须是 queryMyProjects 返回的真实编号") Long projectId) {
        return execute("queryProjectDetail", "查项目详情",
                () -> {
                    if (projectId == null) throw new BusinessException("缺少项目编号，请先查项目台账获取真实编号");
                    Map<String, Object> detail = client.rdmProjectDetail(userId, projectId);
                    // 详情可能带表单/附件原始 JSON，briefMap 先裁掉大字段再序列化，节省提示词
                    return "项目详情（" + projectId + "）：\n" + JSON.toJSONString(briefMap(detail));
                });
    }

    /** 查询经营驾驶舱总览（合同毛利/回款/逾期/提成负债/健康分），并附已算好的月度环比。 */
    @Tool(description = "查询经营驾驶舱总览：合同毛利、回款、逾期、提成负债等核心经营指标与健康分。"
            + "属于全公司经营数据，用户问「公司经营怎么样」「驾驶舱」「毛利多少」「回款情况」时调用。")
    public String queryCockpitOverview() {
        return execute("queryCockpitOverview", "查经营驾驶舱", () -> {
            Map<String, Object> overview = client.rdmCockpitOverview(userId);
            // memberCount 是研发项目成员数（rdm_project_member 去重），不是全公司员工数——
            // 模型曾把它转述成「员工数量18人、人均收入37万」。从 JSON 剔除，且明文不给数字（给了就会被拿来除合同额）。
            overview.remove("memberCount");
            // 附环比：取本月与上月趋势，AI 侧算好百分比（模型自己算数不可靠），直接给结论
            String trendText = monthOverMonth();
            return "经营驾驶舱总览：\n" + JSON.toJSONString(briefMap(overview))
                    + "\n口径说明（回答中涉及成员/人均时，请原样引用下面这句话，禁止自行计算或改写）：\n"
                    + "「研发项目成员规模请到研发驾驶舱页面查看（仅统计加入研发项目的成员，不代表全公司员工数量；"
                    + "本系统没有人均收入统计口径，合同总额不是员工收入，禁止用合同总额除以任何人数计算人均）」\n"
                    + (trendText.isEmpty() ? "" : "月度环比（本月 vs 上月，已算好，回答时优先引用）：\n" + trendText);
        });
    }

    /** 本月 vs 上月的成本/回款/新增应收环比明文；趋势数据不可用时返回空串（不阻断总览）
     * <p>环比口径：GET /api/rdm/cockpit/trend?months=2，接口返回 labels（月份标签）与
     * cost/received/revenue 三条等长金额数组（单位元）；labels 的最后两个点就是「上月 → 本月」。</p>
     * <p>百分比 =（本月 − 上月）/ |上月| × 100，保留一位小数并带正负号（如「+3.2%」是涨、
     * 「-1.5%」是跌）；上月为 0 时百分比无意义（会算出 Infinity），改报「持平」或「上月无数据，本月 X」。</p>
     * <p>为什么由 AI 侧算好：小模型自己算百分比不可靠，直接给结论让它照读，避免编出环比数字。</p>
     * <p>接口异常或点数不足两点时返回空串，总览照常输出，不让趋势缺失拖垮整条查询。</p>
     */
    private String monthOverMonth() {
        try {
            Map<String, Object> trend = client.rdmCockpitTrend(userId, 2);
            // 少于两个点说明系统还没有完整的上月数据：宁可不给结论，也不编一个环比
            if (!(trend.get("labels") instanceof List<?> labels) || labels.size() < 2) return "";
            StringBuilder text = new StringBuilder();
            // 三个指标对应驾驶舱的三个口径：成本、回款、新增应收，各取最后两点交给 appendDelta
            appendDelta(text, "成本", last2(trend.get("cost")));
            appendDelta(text, "回款", last2(trend.get("received")));
            appendDelta(text, "新增应收", last2(trend.get("revenue")));
            return text.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** 取时间序列最后两个点（上月、本月），不足两个点返回空列表。 */
    @SuppressWarnings("unchecked")
    private static List<Number> last2(Object series) {
        if (!(series instanceof List<?> list) || list.size() < 2) return List.of();
        return List.of((Number) list.get(list.size() - 2), (Number) list.get(list.size() - 1));
    }

    /** 计算并追加一行环比 */
    private static void appendDelta(StringBuilder text, String label, List<Number> pair) {
        if (pair.size() < 2) return;
        double prev = pair.get(0).doubleValue();
        double curr = pair.get(1).doubleValue();
        String delta;
        // 上月为 0 时百分比没有意义（会算出 Infinity），只报告本月金额或「持平」
        if (prev == 0) {
            delta = curr == 0 ? "持平" : "上月无数据，本月 " + formatMoney(curr);
        } else {
            // 环比公式：（本月 − 上月）/ |上月| × 100，取绝对值避免上月为负时方向算反
            double pct = (curr - prev) / Math.abs(prev) * 100;
            delta = String.format("%+.1f%%（上月 %s → 本月 %s）", pct, formatMoney(prev), formatMoney(curr));
        }
        text.append("- ").append(label).append("：").append(delta).append("\n");
    }

    /** 金额显示：超过 1 万元折算成「万」，否则按整数元，让回答里的金额更易读。 */
    private static String formatMoney(double value) {
        if (Math.abs(value) >= 10000) return String.format("%.1f万", value / 10000);
        return String.format("%.0f元", value);
    }

    /** 查询各项目毛利贡献列表并生成毛利图表，返回项目、合同毛利、成本、健康度。 */
    @Tool(description = "查询各项目的毛利贡献列表（驾驶舱口径），返回项目、合同毛利、成本、健康度。"
            + "当用户问「哪个项目最赚钱」「项目毛利排名」「各项目健康度」时调用。")
    public String queryProjectProfits() {
        return execute("queryProjectProfits", "查项目毛利列表", () -> {
            List<Map<String, Object>> rows = client.rdmCockpitProjects(userId, maxRows());
            // 图表数据直接取接口原始行，不经过模型转述（模型只负责文字解读）
            chart("项目毛利贡献", rows);
            return render("项目毛利贡献", rows);
        });
    }

    /** 查询经营预警汇总与我的待处理明细，返回可直接用于处理的 alertId。 */
    @Tool(description = "查询经营预警：返回汇总（我的待处理数量/涉及金额/今日全公司生成数）和我的待处理预警明细列表（含 alertId 编号、标题、金额）。"
            + "当用户问「我的预警」「经营预警」「有什么风险提醒」时调用；"
            + "处理预警前必须先调本工具获取真实 alertId。")
    public String queryMyAlerts() {
        return execute("queryMyAlerts", "查经营预警", () -> {
            Map<String, Object> summary = client.rdmAlertSummary(userId);
            // PENDING 是预警状态码（待处理）：只拉待处理明细，已处理/已忽略不在本工具返回
            List<Map<String, Object>> pending = client.rdmMyAlerts(userId, "PENDING", maxRows());
            chart("待处理预警分布", pending);
            StringBuilder text = new StringBuilder("经营预警汇总：");
            // entrySet() 把 Map 变成可遍历的键值对集合；entry.getKey() 是字段名、entry.getValue() 是值，拼成「键=值；」
            for (Map.Entry<String, Object> entry : briefMap(summary).entrySet()) {
                text.append(entry.getKey()).append("=").append(entry.getValue()).append("；");
            }
            text.append("\n我的待处理预警明细（处理预警必须使用下面列出的编号，禁止编造编号）：\n");
            if (pending.isEmpty()) {
                text.append("（无待处理预警）");
            } else {
                int i = 1;
                for (Map<String, Object> row : pending) {
                    // 接口字段兼容 snake_case（alert_id）与 camelCase（alertId），统一取出编号
                    Object id = row.getOrDefault("alert_id", row.get("alertId"));
                    text.append(i++).append("）编号 ").append(id)
                            .append(" 【").append(row.getOrDefault("alert_level", "")).append("】")
                            .append(row.getOrDefault("title", ""))
                            .append("，涉及金额 ").append(row.getOrDefault("amount", 0))
                            .append(" 元\n");
                }
            }
            return text.toString();
        });
    }

    /** 写操作：确认后立即生成今日经营预警并站内推送（与 08:30 定时任务同源）。 */
    @Tool(description = "立即生成今日经营预警（含站内推送），与每天 08:30 的定时任务同源。"
            + "仅当用户明确说「生成今日预警」「刷新预警」时调用。需要 rdm:alert:generate 权限。")
    public String generateTodayAlerts() {
        // 外层 write 先走人工确认：未确认只返回「待确认…」，确认后 execute 才真正生成并记轨迹
        // Map.of() 构造不可变空 Map：本工具没有入参，但确认链路要求统一传一份 args
        return write("generateTodayAlerts", Map.of(), () ->
                execute("generateTodayAlerts", "生成经营预警", () -> {
                    Map<String, Object> data = client.rdmAlertGenerate(userId);
                    return "今日经营预警已生成：" + JSON.toJSONString(briefMap(data));
                }));
    }

    /** 查询当前用户名下的提成池（计提金额与状态），返回提成列表。 */
    @Tool(description = "查询当前用户的提成池（我名下的项目提成计提与状态）。"
            + "当用户问「我的提成」「佣金发了没有」「提成多少」时调用。")
    public String queryMyCommission() {
        return execute("queryMyCommission", "查我的提成", () -> {
            List<Map<String, Object>> rows = client.rdmMyCommission(userId, maxRows());
            return render("我的提成池", rows);
        });
    }

    // ==================== 写操作（挂 confirmWrites，权限码由 rdm 后端校验） ====================

    /** 写操作：把一条预警标记为已解决（HANDLED）或忽略（IGNORED），确认后返回处理回执。 */
    @Tool(description = "处理一条经营预警：标记为已解决（HANDLED）或忽略（IGNORED）。"
            + "调用前必须先调 queryMyAlerts 获取真实的 alertId；用户没有明确给出编号时，先查询再操作，"
            + "严禁猜测或编造编号（例如 1、2）。"
            + "仅当用户明确说「处理掉」「标记解决」「忽略这条预警」时调用。")
    public String handleMyAlert(
            @ToolParam(description = "预警编号 alertId，必须来自 queryMyAlerts 返回或用户原话") Long alertId,
            @ToolParam(description = "处理结果：HANDLED 已解决，IGNORED 忽略") String status,
            @ToolParam(description = "处理备注，必须来自用户原话，不得编造") String remark) {
        return execute("handleMyAlert", "处理经营预警", () -> {
            if (alertId == null) throw new BusinessException("缺少预警编号，请先查我的预警获取真实编号");
            // 状态码只接受 HANDLED/IGNORED，先归一成大写再传后端，避免大小写导致接口不认
            boolean valid = "HANDLED".equalsIgnoreCase(status) || "IGNORED".equalsIgnoreCase(status);
            if (!valid) throw new BusinessException("处理结果只能是 HANDLED（已解决）或 IGNORED（忽略）");
            String normalized = status.toUpperCase();
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("alertId", alertId);
            args.put("status", normalized);
            args.put("remark", remark == null ? "" : remark.trim());
            // 校验放在确认之前，避免让用户确认一条注定失败的写操作
            return write("handleMyAlert", args, () -> {
                client.rdmAlertHandle(userId, alertId, normalized, remark);
                // 回执文案的三元：HANDLED 说「已解决」，IGNORED 说「忽略」
                return ("已将预警 " + alertId + " 标记为 " + ("HANDLED".equals(normalized) ? "已解决" : "忽略")
                        + (remark == null || remark.isBlank() ? "" : "，备注：" + remark.trim()) + "。");
            });
        });
    }

    /** 写操作：保存结项报告草稿（四段内容），返回草稿编号，不发起评审、不归档。 */
    @Tool(description = "保存项目结项报告草稿（总结/收获/教训/遗留问题四段）。"
            + "必须先用 queryProjectDetail 拿到真实 projectId；四段内容必须来自用户原话或项目真实数据，"
            + "严禁编造项目事实。保存的是草稿（DRAFT），不发起评审、不归档——这两步需要用户到结项页面手动操作。")
    public String saveClosureReport(
            @ToolParam(description = "项目编号 projectId，必须来自 queryMyProjects/queryProjectDetail") Long projectId,
            @ToolParam(description = "报告标题，用户未指定时用「项目结项报告」") String title,
            @ToolParam(description = "项目总结；用户未说可传空字符串") String summary,
            @ToolParam(description = "项目收获；用户未说可传空字符串") String gain,
            @ToolParam(description = "教训与不足；用户未说可传空字符串") String loss,
            @ToolParam(description = "遗留问题；用户未说可传空字符串") String leftover) {
        return execute("saveClosureReport", "保存结项报告", () -> {
            // 没有真实项目编号就拒绝：结项报告必须挂在真实项目上，不能凭模型编造
            if (projectId == null) throw new BusinessException("缺少项目编号，请先查项目台账获取真实编号");
            // 组装提交给 rdm 服务的参数本体（顺序与页面表单一致，便于排查）
            Map<String, Object> params = new LinkedHashMap<>();
            // 项目编号：来自 queryProjectDetail 的真实编号
            params.put("projectId", projectId);
            // 用户没给标题时用固定名，方便在结项列表里识别
            params.put("title", isBlank(title) ? "项目结项报告" : title.trim());
            // 第一段：项目总结（做了什么事、达成什么结果），未填按空串
            params.put("summary", summary == null ? "" : summary.trim());
            // 第二段：项目收获（经验、可复用的方法），未填按空串
            params.put("gain", gain == null ? "" : gain.trim());
            // 第三段：教训与不足，未填按空串
            params.put("loss", loss == null ? "" : loss.trim());
            // 第四段：遗留问题（需要后续跟进的事项），未填按空串
            params.put("leftover", leftover == null ? "" : leftover.trim());
            return write("saveClosureReport", params, () -> {
                // 只落草稿（DRAFT）；评审、归档要用户到结项页面手动操作，AI 不越权
                Map<String, Object> created = client.rdmClosureSave(userId, params);
                Object closureId = created.get("closureId");
                return "结项报告草稿已保存（编号 " + closureId + "，项目 " + projectId
                        + "），当前为草稿状态；发起评审和归档请到结项归档页面操作。";
            });
        });
    }

    // ==================== 执行包装 ====================

    /**
     * RDM 工具统一执行外壳：限制单轮 12 次调用、异常降级成文字、记录轨迹并回调审计。
     * 写操作由 write() 确认后才真正落到这个执行外壳里。
     */
    private String execute(String name, String label, java.util.function.Supplier<String> action) {
        long startedAt = System.nanoTime();
        String result;
        boolean success;
        try {
            // 单轮最多 12 次调用，防止模型反复查询把上下文撑爆（与 OaTools 同一上限）
            if (trace.size() >= 12) throw new BusinessException("本次工具调用已达12次上限，请总结已有结果");
            result = action.get();
            success = true;
        } catch (Exception exception) {
            log.warn("AI 工具 {} 执行失败 userId={}", name, userId, exception);
            result = exception.getMessage() == null || exception.getMessage().isBlank()
                    ? "服务暂时不可用" : exception.getMessage();
            success = false;
        }
        // trace 项：name/label/args/success/summary/durationMs；RDM 工具不记入参，args 固定空串
        Map<String, Object> item = new LinkedHashMap<>();
        // 工具方法名：前端按它找图标与中文名
        item.put("name", name);
        // 中文标签：进度条与轨迹里显示这个
        item.put("label", label);
        // 入参固定空串：研发经营类工具含项目金额等敏感参数，不落轨迹
        item.put("args", "");
        // 是否成功：失败时前端标红
        item.put("success", success);
        // 结果摘要：超 200 字截断加省略号，轨迹里只看结论
        item.put("summary", result.length() > 200 ? result.substring(0, 200) + "…" : result);
        // 耗时毫秒：nanoTime 差值除 1_000_000，用于观察慢工具
        item.put("durationMs", (System.nanoTime() - startedAt) / 1_000_000);
        // 加进本轮轨迹：返回给前端的 toolCalls 就是这份列表
        trace.add(item);
        // 有审计监听就同步记一条 aoa_audit（没注入说明调用方不需要审计）
        if (auditListener != null) {
            try {
                auditListener.accept(item);
            } catch (Exception exception) {
                // 审计失败只记日志，绝不能因为埋点失败影响工具本身的返回
                log.warn("AI 工具审计监听失败 userId={} tool={}", userId, name, exception);
            }
        }
        return result;
    }

    // ==================== 结果裁剪 ====================

    /** 空判断：null 与纯空白都算空；模型可能传空格，不能让空格混过必填校验。 */
    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** 单次返回最大行数，取自配置 oa.ai.tool-max-rows（默认 10），防止一次查询塞爆提示词。 */
    private int maxRows() {
        return Math.max(1, properties.getToolMaxRows());
    }

    /** 把结果行渲染成「序号. 键=值」文本，超出上限时截断并注明剩余条数。
     * <p>格式为什么这样定：模型读逐行「序号. 键=值」比读 JSON 稳，不会把两行粘成一条；
     * 序号让模型能引用「第 2 条」，不必复述长编号。</p>
     * <p>行数上限取 maxRows()（oa.ai.tool-max-rows，默认 10），超出只报剩余条数，
     * 让模型知道还有数据，必要时可加条件再查。</p>
     */
    private String render(String title, List<Map<String, Object>> rows) {
        // 空列表也返回一句话：空串会让模型以为工具调用失败而重复查询
        if (rows == null || rows.isEmpty()) return title + "：无记录";
        int limit = Math.min(rows.size(), maxRows());
        StringBuilder builder = new StringBuilder();
        // 「共 N 条」是接口返回的真实条数，可能大于下面展示的行数
        if (!title.isBlank()) builder.append(title).append("（共 ").append(rows.size()).append(" 条）");
        for (int index = 0; index < limit; index++) {
            builder.append("\n").append(index + 1).append(". ").append(briefLine(rows.get(index)));
        }
        // 超出上限只报「另有 N 条未展示」：让模型知道还有数据，必要时加条件再查
        if (rows.size() > limit) {
            builder.append("\n...另有 ").append(rows.size() - limit).append(" 条未展示");
        }
        return builder.toString();
    }

    /** Map 裁剪：跳过大字段，保留原结构给模型读 JSON
     * <p>与 OaTools 的 brief 不同，这里保留 Map 结构（只裁值），因为详情/总览是嵌套 JSON，
     * 压平成「键=值」会丢掉层级，模型就分不清「合同额」属于哪个项目。</p>
     * <p>跳过的列由 SKIP_KEY_PARTS 决定（json/attach/file/profile/password）；
     * 字符串超 300 字符截断，避免一段长文本占满提示词。</p>
     */
    private Map<String, Object> briefMap(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            // entry 是这一轮取到的键值对：getKey() 是字段名（列名），getValue() 是该列的值
            String key = entry.getKey();
            Object value = entry.getValue();
            // 空值直接跳过：输出 null 会被模型当成真实取值复述
            if (value == null) continue;
            // 大字段与敏感字段（密码）整列丢弃，判断依据是 key 名片段
            if (key != null && SKIP_KEY_PARTS.stream()
                    .anyMatch(part -> key.toLowerCase().contains(part.toLowerCase()))) {
                continue;
            }
            String text = String.valueOf(value);
            // 300 字符是详情 JSON 的量级：再长基本是表单原文或附件地址，截断即可
            if (text.length() > 300) text = text.substring(0, 300) + "…";
            out.put(key, value instanceof String ? text : value);
        }
        return out;
    }

    /** 单行转「键=值」摘要
     * <p>先过 briefMap 再拼文本：这样大字段和空值在列表里也被裁掉，渲染与详情共用一套裁剪规则。</p>
     * <p>值再截到 60 字符：列表行只需能区分同类记录，长文本留在详情里看。</p>
     */
    private String briefLine(Map<String, Object> row) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, Object> entry : briefMap(row).entrySet()) {
            // entry 是裁剪后的一个键值对，逐个拼成「键=值」，多个字段用中文逗号分隔
            if (builder.length() > 0) builder.append("，");
            String text = String.valueOf(entry.getValue());
            // 60 字符足够辨认一条记录，再长会把一行撑成一段
            if (text.length() > 60) text = text.substring(0, 60) + "…";
            builder.append(entry.getKey()).append("=").append(text);
        }
        return builder.toString();
    }
}
