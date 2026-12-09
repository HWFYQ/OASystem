package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.support.ProcessNames;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 待办批量预审与审批意见生成。
 *
 * <p>审批人早上打开待办通常是十几条，逐条点「AI 分析」不现实。本服务把当日待办一次取齐，
 * 先用确定性规则算出金额异常、超期、历史频次这类硬信号，再用一次模型调用统一给出
 * 每条的风险等级、一句话摘要和可直接采用的审批意见，按风险从高到低排好。
 * 一次调用处理全部待办，比逐条调模型省一个数量级的 token。</p>
 *
 * <p>模型只做归纳，不做取数：金额、天数、等待时长、历史次数全部由 SQL 算出后喂进去。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiProcessBatchService {

    /** 单次批审上限：再多会撑爆上下文，也让审批人看不过来 */
    private static final int MAX_BATCH = 20;
    /** 表单内容进提示词前截断，附件与金额明细对判断帮助有限 */
    private static final int MAX_FORM_CHARS = 300;
    /** 流程停留超过该小时数视为积压，进规则信号 */
    private static final long BACKLOG_HOURS = 48;
    /** 大额报销阈值，与制度里的双重审核口径保持一致 */
    private static final double LARGE_AMOUNT = 50000;

    /** 批量预审提示词：一次给多条流程，要求按行输出 JSON，风险等级不得低于规则算出的等级 */
    private static final String BATCH_SYSTEM =
            "你是企业OA系统的审批助理。下面是一批待审批流程。请为每一条给出一句话摘要、风险等级和审批意见。规则："
                    + "1) 只能依据给定事实，不得编造申请人背景、附件或制度条款；"
                    + "2) 风险等级只能是 high、medium、low，且必须与每条给出的「规则风险」一致，不得下调；"
                    + "3) 审批意见要写成审批人可直接采用的一句话，语气中性，例如「金额与近期同类申请接近，材料齐全，同意」；"
                    + "4) 意见不得代替审批人下结论，涉及不确定信息时写「请补充…后再审批」；"
                    + "5) 只输出JSON本身，不要解释，不要使用代码块标记。";

    /** 单条审批意见提示词：同时给出同意与驳回两种措辞，且不得编造事实或制度条款 */
    private static final String COMMENT_SYSTEM =
            "你是企业OA系统的审批助理，为审批人起草审批意见。规则："
                    + "1) 意见要具体到本次申请的关键事实（金额、天数、事由、材料情况），不要空泛；"
                    + "2) 分别给出同意和驳回两种措辞，各自一句话，不超过 60 字；"
                    + "3) 不得编造事实或制度条款，信息不足时在意见里写明需要补充什么；"
                    + "4) 只输出JSON本身，不要解释，不要使用代码块标记。";

    /** 直接查库：批量取待办流程与表单内容 */
    private final JdbcTemplate jdbc;
    /** 业务服务内部客户端：取流程详情与审批记录 */
    private final OaInternalClient client;
    /** 一次性文本生成：一批流程只调一次模型，按 JSON 返回每条摘要与意见 */
    private final AiCompletionService completionService;
    /** 权限校验：批量预审按 process:review 校验 */
    private final PermissionGuard permissionGuard;

    /** 批量预审：取待办 → 逐条算规则信号 → 一次模型归纳 → 按风险排序 */
    public Map<String, Object> batchReview(Long userId, Integer limit) {
        // 权限码 process:review 与流程中心「待我审批」一致，没有该权限直接拒绝
        permissionGuard.require(userId, "process:review");
        // limit 由前端传：没传或非正数时默认 10 条，超过 MAX_BATCH（20）按 20 截断
        int size = limit == null || limit < 1 ? 10 : Math.min(limit, MAX_BATCH);

        List<Map<String, Object>> todo = loadTodo(userId, size);
        // 没有待办就不必调模型：直接返回空结果，省一次 AI 调用
        if (todo.isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            // 键 total：条目数；items：明细列表，这里给空数组
            empty.put("total", 0);
            empty.put("items", List.of());
            // 键 overview：给前端的整体说明，无待办时是一句固定文案
            empty.put("overview", "当前没有待你审批的流程。");
            return empty;
        }

        // 流程服务返回驼峰键（processId），直连表兜底返回下划线键（process_id），两个都要兼容
        List<Brief> briefs = new ArrayList<>();
        for (Map<String, Object> row : todo) {
            Long processId = toLong(first(row, "processId", "process_id"));
            if (processId == null) continue;
            try {
                // 单条详情读失败只跳过这一条，不能让整批预审失败
                briefs.add(loadBrief(processId));
            } catch (Exception exception) {
                log.debug("批量预审跳过流程 processId={}", processId, exception);
            }
        }
        if (briefs.isEmpty()) throw new BusinessException("未能读取待办流程详情，请稍后重试");

        // 每条 Brief 转成一段多行事实清单，拼进下面的提示词
        List<String> lines = new ArrayList<>();
        for (Brief brief : briefs) lines.add(brief.toPrompt());

        // 记开始时间，最后算 durationMs 告诉前端这次 AI 归纳花了多久
        long startedAt = System.currentTimeMillis();
        // 一次调用处理全部待办：提示词里约定输出 JSON，items 的 processId 用来和上面 briefs 对齐
        String raw = completionService.complete(BATCH_SYSTEM,
                "共 " + briefs.size() + " 条待审批流程：\n" + String.join("\n", lines)
                        + "\n请输出JSON：{\"overview\":\"这批待办的整体情况，不超过80字\","
                        + "\"items\":[{\"processId\":编号,\"summary\":\"一句话摘要\","
                        + "\"risk\":\"high|medium|low\",\"opinion\":\"可直接采用的审批意见\"}]}");

        JSONObject parsed = parseObject(raw);
        // 把模型返回的 items 按 processId 收进 Map，方便下面按流程编号回填；模型漏掉的条目不在其中
        Map<Long, JSONObject> decisions = new LinkedHashMap<>();
        if (parsed.get("items") instanceof JSONArray array) {
            for (int index = 0; index < array.size(); index++) {
                if (array.get(index) instanceof JSONObject one) {
                    Long id = toLong(one.get("processId"));
                    if (id != null) decisions.put(id, one);
                }
            }
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (Brief brief : briefs) {
            // 模型没返回这一条时给空对象，下面各项自动退回规则结论
            JSONObject decision = decisions.getOrDefault(brief.processId, new JSONObject());
            Map<String, Object> item = new LinkedHashMap<>();
            // 键统一用前端驼峰命名：processId 编号、processName 标题、processType 流程类型名
            item.put("processId", brief.processId);
            item.put("processName", brief.processName);
            item.put("processType", brief.typeName);
            item.put("applicant", brief.applicant);
            item.put("deptName", brief.deptName);
            // applyTime 可能是 Timestamp，统一转字符串，null 给空串（JSON 里不放 null）
            item.put("applyTime", Objects.toString(brief.applyTime, ""));
            item.put("totalMoney", brief.totalMoney);
            item.put("days", brief.days);
            item.put("waitHours", brief.waitHours);
            // ruleSignals：规则算出的事实依据，既是风险等级的解释，也直接展示给审批人
            item.put("ruleSignals", brief.signals);

            // 模型给的风险词只认 high/medium/low，其它一律用规则风险兜底，避免出现无法排序的值
            String aiRisk = text(decision.get("risk")).toLowerCase();
            String level = List.of("high", "medium", "low").contains(aiRisk) ? aiRisk : brief.ruleRisk();
            item.put("risk", level);
            // riskLabel：前端直接显示的中文等级（高风险/需留意/常规）
            item.put("riskLabel", riskLabel(level));
            // 模型没给摘要时用规则拼一句，保证每条都有内容
            item.put("summary", text(decision.get("summary")).isBlank() ? brief.ruleSummary() : text(decision.get("summary")));
            // opinion：模型起草的审批意见，可能为空，为空时前端只展示规则信号
            item.put("opinion", text(decision.get("opinion")));
            items.add(item);
        }
        // 高风险优先，同级别按等待时长倒序：审批人从上往下处理就是最优顺序
        items.sort(Comparator
                // 第一排序键：按风险权重升序（high=0 排最前，medium=1 次之，low=2 最后）
                .comparingInt((Map<String, Object> item) -> riskWeight(String.valueOf(item.get("risk"))))
                // 第二排序键：同一风险级别内按等待小时数倒序（等得越久越靠前）
                .thenComparing(Comparator.comparingDouble(
                        // 取出 waitHours 转成 double 作为比较值
                        (Map<String, Object> item) -> toDouble(item.get("waitHours"))).reversed()));

        Map<String, Object> result = new LinkedHashMap<>();
        // 键 total：本次实际分析条数；overview：整批概况，模型没给就用高风险条数拼一句
        result.put("total", items.size());
        result.put("overview", text(parsed.get("overview")).isBlank()
                ? "共 " + items.size() + " 条待办，其中高风险 " + countRisk(items, "high") + " 条。" : text(parsed.get("overview")));
        // 键 riskCount：三档各多少条，前端画风险分布；键名必须与 items 里的 risk 取值一致
        result.put("riskCount", Map.of(
                "high", countRisk(items, "high"),     // 高风险条数
                "medium", countRisk(items, "medium"), // 需留意条数
                "low", countRisk(items, "low")));     // 常规条数
        result.put("items", items);
        // durationMs：从取数到模型返回的总耗时，单位毫秒
        result.put("durationMs", System.currentTimeMillis() - startedAt);
        return result;
    }

    /**
     * 批量确认通过：把预审里判定为「常规」的多条流程一次提交审批。
     *
     * <p>AI 分组只是建议，真正执行前必须用同一套确定性规则重新校验每一条：
     * 只要重新判定为需留意或高风险（例如等待时间已超过阈值、期间新增规则信号），
     * 该条立即拒绝并给出原因，不进入批量通过。每条独立处理，成功与失败分别返回。</p>
     */
    public Map<String, Object> batchConfirm(Long userId, List<Long> processIds, String batchOpinion) {
        permissionGuard.require(userId, "process:review");
        if (processIds == null || processIds.isEmpty()) {
            throw new BusinessException("没有需要确认的流程");
        }
        if (processIds.size() > MAX_BATCH) {
            throw new BusinessException("单次最多确认 " + MAX_BATCH + " 条流程");
        }

        // batchNo：批次号由时间戳拼成，用于前端展示和排查日志，不作为库表唯一键
        String batchNo = "BATCH-" + System.currentTimeMillis();
        // 审批人没填意见时用「同意。」兜底，避免提交空意见
        String opinion = batchOpinion == null || batchOpinion.isBlank() ? "同意。" : batchOpinion.trim();
        List<Map<String, Object>> success = new ArrayList<>();
        List<Map<String, Object>> failed = new ArrayList<>();

        // 逐条处理：每条单独 try/catch，一条失败不影响后面的流程，成功与失败分别收进两个列表
        for (Long processId : processIds) {
            Map<String, Object> outcome = new LinkedHashMap<>();
            outcome.put("processId", processId);
            if (processId == null) {
                outcome.put("reason", "流程编号无效");
                failed.add(outcome);
                continue;
            }
            try {
                // 关键：用当前数据重新跑一遍规则，不信任预审时的结论（等待时长可能已经涨上去了）
                Brief brief = loadBrief(processId);
                String risk = brief.ruleRisk();
                // 只有规则判定为 low（常规）才允许批量通过，medium/high 一律拦下并写明原因
                if (!"low".equals(risk)) {
                    // 没有具体信号说明是等待超阈值导致的中风险，用这句话兜底，别把原因空着
                    String signals = brief.signals.isEmpty()
                            ? "等待时长已超过常规阈值"
                            : String.join("；", brief.signals);
                    outcome.put("reason", "重新校验为" + riskLabel(risk) + "，不允许批量通过：" + signals);
                    failed.add(outcome);
                    continue;
                }
                // 以当前用户身份提交审批通过，true 表示同意；失败会抛异常，走下面的 catch
                client.reviewProcess(userId, processId, true, opinion);
                outcome.put("processName", brief.processName);
                outcome.put("opinion", opinion);
                success.add(outcome);
            } catch (Exception exception) {
                log.warn("批量确认跳过流程 processId={}: {}", processId, exception.getMessage());
                outcome.put("reason", exception.getMessage() == null ? "审批提交失败" : exception.getMessage());
                failed.add(outcome);
            }
        }

        // 返回结构固定：total 总条数、successCount/failedCount 成功失败条数，success/failed 是逐条明细
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchNo", batchNo);
        result.put("operatorId", userId);
        result.put("total", processIds.size());
        result.put("successCount", success.size());
        result.put("failedCount", failed.size());
        result.put("success", success);
        result.put("failed", failed);
        return result;
    }

    /**
     * 取待我审批的流程。
     *
     * <p>优先调流程服务，口径与流程中心的待办列表完全一致；流程服务不可用时退回直连
     * 流程表，按「当前审批人是我且在途」筛，只取编号，详情仍由 loadBrief 逐条补齐。</p>
     */
    private List<Map<String, Object>> loadTodo(Long userId, int size) {
        // 首选流程服务的待办接口，口径与流程中心的待办列表完全一致
        try {
            List<Map<String, Object>> list = client.myTodoProcesses(userId, size);
            if (list != null && !list.isEmpty()) return list;
        } catch (Exception exception) {
            log.warn("流程服务不可用，改为直连流程表取待办：{}", exception.getMessage());
        }
        // 兜底：直连 aoa_process 只取流程编号；status_key 的 1/2 是在途与待办状态，只筛当前审批人是我
        // 两个 ? 按顺序对应最后的 userId（当前审批人）和 size（条数上限），按申请时间正序即先到先审
        try {
            return jdbc.queryForList(
                    "SELECT process_id AS processId FROM aoa_process "
                            + "WHERE status_key IN ('1','2') AND current_approver_id = ? "
                            + "ORDER BY apply_time ASC LIMIT ?",
                    userId, size);
        } catch (Exception exception) {
            // 流程服务和流程表都读不到才报错，异常信息直接给前端提示
            throw new BusinessException("读取待办流程失败：" + Objects.toString(exception.getMessage(), "流程表不可读"));
        }
    }

    /** 单条审批意见：同时给同意与驳回两种措辞，前端按审批人实际选择填进意见框 */
    public Map<String, Object> comment(Long userId, Long processId) {
        permissionGuard.require(userId, "process:review");
        // 单条流程同样先跑规则信号，再让模型只在给定事实上措辞
        Brief brief = loadBrief(processId);
        String raw = completionService.complete(COMMENT_SYSTEM,
                "流程信息：\n" + brief.toPrompt()
                        + "\n请输出JSON：{\"passComment\":\"同意时的意见\",\"rejectComment\":\"驳回时的意见\","
                        + "\"needInfo\":\"若信息不足，需要补充什么\",\"points\":[\"审批要点1\",\"审批要点2\"]}");
        JSONObject parsed = parseObject(raw);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("processId", processId);
        result.put("processName", brief.processName);
        // passComment/rejectComment：同意与驳回两种措辞，审批人点哪个按钮前端就取对应那句
        result.put("passComment", text(parsed.get("passComment")));
        result.put("rejectComment", text(parsed.get("rejectComment")));
        // needInfo：信息不足时提示还要补什么材料
        result.put("needInfo", text(parsed.get("needInfo")));
        // points：审批要点数组，模型可能不给，strings 会把空项过滤掉
        result.put("points", strings(parsed.get("points")));
        // 附上规则风险与信号，前端在意见框上方提示注意点
        result.put("risk", brief.ruleRisk());
        result.put("signals", brief.signals);
        return result;
    }

    // ==================== 数据读取 ====================

    /** 读一条流程的完整事实（流程主表 + 申请人 + 部门），再补类型名、近 90 天同类次数与规则信号。 */
    private Brief loadBrief(Long processId) {
        // 三表左连接：aoa_process 流程主表，aoa_user 取真实姓名与登录名，aoa_dept 取部门名
        // 末尾的 ? 是流程编号占位符，执行时用方法参数 processId 填入
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT p.process_id, p.process_type, p.process_name, p.status_key, p.apply_time, "
                        + "p.days, p.hours, p.total_money, p.form_json, u.user_realname, u.user_name, d.dept_name "
                        + "FROM aoa_process p "
                        + "LEFT JOIN aoa_user u ON u.user_id = p.user_id "
                        + "LEFT JOIN aoa_dept d ON d.dept_id = p.dept_id "
                        + "WHERE p.process_id = ?", processId);
        Brief brief = new Brief(row);
        // 类型名统一走 ProcessNames 翻译，避免各处自己写死中文
        brief.typeName = ProcessNames.type(jdbc, brief.processType);
        brief.recentSameType = countRecentSameType(brief);
        applyRules(brief);
        return brief;
    }

    /** 近 90 天同类型申请次数：频繁请假、频繁报销这类信号靠它判断 */
    private int countRecentSameType(Brief brief) {
        try {
            // 三个 ? 依次是申请人编号、流程类型、当前流程编号（<> 即排除这一条自己）
            // DATE_SUB(NOW(), INTERVAL 90 DAY) 取 90 天前的时间点，只看这之后的申请
            Integer count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM aoa_process WHERE user_id=? AND process_type=? AND process_id<>? "
                            + "AND apply_time >= DATE_SUB(NOW(), INTERVAL 90 DAY)",
                    Integer.class, brief.userId, brief.processType, brief.processId);
            return count == null ? 0 : count;
        } catch (Exception exception) {
            // 统计失败按 0 次处理：频次只是参考信号，不能因此让整次预审失败
            return 0;
        }
    }

    // ==================== 规则信号 ====================

    /** 流程简介：带规则算出的等待时长与异常信号 */
    private static class Brief {
        /** 流程主键（oa_process.process_id） */
        final Long processId;
        /** 流程类型编码（如 holiday/expense），用于统计同类近 30 天数量 */
        final String processType;
        /** 流程标题，提示词里用来指代这一条 */
        final String processName;
        /** 发起人用户ID */
        final Long userId;
        /** 发起人真实姓名，方便模型写"张三提交的报销" */
        final String applicant;
        /** 发起人部门名 */
        final String deptName;
        /** 申请时间，原样保留 JDBC 返回类型（Timestamp/LocalDateTime） */
        final Object applyTime;
        /** 已等待天数（由 waitHours 折算，用于大额/超时判断） */
        final Double days;
        /** 已等待小时数，细分到小时便于阈值判断 */
        final Double hours;
        /** 报销金额（仅报销类流程有值，其它为 null） */
        final Double totalMoney;
        /** 表单原始 JSON，规则信号里用来找"金额/天数"等字段 */
        final String formJson;
        /** 从申请时间算到当前的小时数，超 48 小时会打上"积压"信号 */
        final long waitHours;
        /** 规则算出的异常信号列表（如"超时未处理""金额超限"），会原样拼进提示词 */
        final List<String> signals = new ArrayList<>();
        /** 流程类型中文名，由字典补齐，用于展示 */
        String typeName;
        /** 近 30 天同类型流程数量，用来判断"是否常见" */
        int recentSameType;

        /** 把 SQL 查出的下划线字段转成 Brief；申请人为空时退回登录名。 */
        Brief(Map<String, Object> row) {
            processId = toLong(row.get("process_id"));
            processType = str(row.get("process_type"));
            processName = str(row.get("process_name"));
            userId = toLong(row.get("user_id"));
            String real = str(row.get("user_realname"));
            // 真实姓名没维护时用登录名顶上，避免提示词里申请人空白
            applicant = real.isBlank() ? str(row.get("user_name")) : real;
            deptName = str(row.get("dept_name"));
            applyTime = formatTime(row.get("apply_time"));
            days = toDouble(row.get("days"));
            hours = toDouble(row.get("hours"));
            totalMoney = toDouble(row.get("total_money"));
            formJson = str(row.get("form_json"));
            // 等待时长 = 申请时间到现在的小时数，规则信号和排序都依赖它
            waitHours = waitHours(row.get("apply_time"));
        }

        void addSignal(String text) { signals.add(text); }

        /** 由规则信号反推风险等级：有「高」开头信号即高风险，其余信号为中风险，无信号但积压超 48 小时也算中风险。 */
        String ruleRisk() {
            // 信号文案以「高」开头的是硬风险（单笔大额、积压超 4 天）
            if (signals.stream().anyMatch(item -> item.startsWith("高"))) return "high";
            if (!signals.isEmpty()) return "medium";
            return waitHours > BACKLOG_HOURS ? "medium" : "low";
        }

        /** 模型不可用时的一句话摘要，保证列表里每条都有内容 */
        String ruleSummary() {
            StringBuilder builder = new StringBuilder(applicant);
            if (!deptName.isBlank()) builder.append("（").append(deptName).append("）");
            builder.append("提交的").append(typeName).append("：").append(processName);
            if (totalMoney != null && totalMoney > 0) builder.append("，金额 ").append(totalMoney).append(" 元");
            if (days != null && days > 0) builder.append("，时长 ").append(days).append(" 天");
            builder.append("，已等待 ").append(waitHours).append(" 小时");
            return builder.toString();
        }

        /** 把 Brief 拼成提示词里的一条事实清单；模型只依据这里的内容归纳，不自己取数。 */
        String toPrompt() {
            StringBuilder builder = new StringBuilder();
            // 第一行给流程编号：模型回答里要能准确指代"哪一条"，不能让用户自己数
            builder.append("- processId：").append(processId).append('\n');
            // 类型与标题：让模型知道这是什么业务、审批要点该往哪靠
            builder.append("  类型：").append(typeName).append("；标题：").append(processName).append('\n');
            // 申请人姓名
            builder.append("  申请人：").append(applicant);
            // 部门跟在姓名后的括号里，便于判断是否跨部门审批
            if (!deptName.isBlank()) builder.append("（").append(deptName).append("）");
            // 申请时间与已等待时长：超时判断的事实依据
            builder.append("；申请时间：").append(applyTime).append("；已等待 ").append(waitHours).append(" 小时\n");
            // 金额：只有报销/合同类有值，其它类型不输出这一行
            if (totalMoney != null) builder.append("  金额：").append(totalMoney).append(" 元\n");
            // 请假天数：只有请假类有值
            if (days != null) builder.append("  天数：").append(days).append('\n');
            // 加班/时长类小时数：只有该类流程有值
            if (hours != null) builder.append("  小时数：").append(hours).append('\n');
            // 近 90 天同类申请次数：判断"是否异常频繁"
            builder.append("  申请人近90天同类申请：").append(recentSameType).append(" 次\n");
            // 规则信号：后端算好的异常点（如超时、金额超限），没有就写"无"
            builder.append("  规则信号：").append(signals.isEmpty() ? "无" : String.join("；", signals)).append('\n');
            // 规则风险等级：LOW/MEDIUM/HIGH，模型不得低于这个等级
            builder.append("  规则风险：").append(riskWord()).append('\n');
            // 表单 JSON 可能很长，截到 MAX_FORM_CHARS 个字符，避免单条就把上下文占满
            builder.append("  表单：").append(truncate(formJson)).append('\n');
            // 所有行拼成一段文本，直接插入批量预审提示词
            return builder.toString();
        }

        /** 表单文本截断：空内容写「（空）」，超长保留前 300 字并加省略号。 */
        private static String truncate(String value) {
            if (value == null || value.isBlank()) return "（空）";
            return value.length() > MAX_FORM_CHARS ? value.substring(0, MAX_FORM_CHARS) + "…" : value;
        }

        /** 规则风险的中文说法，写进提示词里让模型没有含糊空间 */
        private String riskWord() {
            return switch (ruleRisk()) {
                case "high" -> "高";
                case "medium" -> "中";
                default -> "低";
            };
        }

        /** 申请时间统一成 yyyy-MM-dd HH:mm：Timestamp 原样输出会带一个 T，正文里很显眼 */
        private static String formatTime(Object value) {
            if (value == null) return "";
            try {
                LocalDateTime time = value instanceof java.sql.Timestamp timestamp
                        ? timestamp.toLocalDateTime()
                        : LocalDateTime.parse(value.toString().replace(' ', 'T').length() == 16
                        ? value.toString().replace(' ', 'T') + ":00"
                        : value.toString().replace(' ', 'T'));
                return time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            } catch (Exception exception) {
                return String.valueOf(value);
            }
        }

        /** 申请时间距此刻的小时数，解析失败按 0；未来时间也归 0，避免出现负数等待。 */
        private static long waitHours(Object applyTime) {
            if (applyTime == null) return 0;
            try {
                LocalDateTime start = applyTime instanceof java.sql.Timestamp timestamp
                        ? timestamp.toLocalDateTime()
                        : LocalDateTime.parse(applyTime.toString().replace(' ', 'T'));
                long hours = Duration.between(start, LocalDateTime.now()).toHours();
                return Math.max(0, hours);
            } catch (Exception exception) {
                return 0;
            }
        }

        // 数据库/接口返回的同一列可能是 null、字符串或数字，下面三个方法负责统一转型；
        // 转换失败一律给 null（str 给空串），让上层按"没有这个值"处理，不能因为一条脏数据把整批预审打挂
        private static String str(Object value) { return value == null ? "" : String.valueOf(value).trim(); }

        private static Long toLong(Object value) {
            try { return value == null ? null : Long.parseLong(String.valueOf(value).trim()); }
            catch (Exception exception) { return null; }
        }

        /** 转 Double，用于金额比较/累加；空或非数字返回 null */
        private static Double toDouble(Object value) {
            try { return value == null ? null : Double.parseDouble(String.valueOf(value).trim()); }
            catch (Exception exception) { return null; }
        }
    }

    /** 规则信号在组装 Brief 后统一补齐：金额、时长、积压、频次四类，都是可解释的确定性判断 */
    private void applyRules(Brief brief) {
        if (brief.totalMoney != null && brief.totalMoney > LARGE_AMOUNT) {
            // 50000 元是制度里的双重审核线，与常量 LARGE_AMOUNT 保持一致
            brief.addSignal("高：单笔金额 " + brief.totalMoney + " 元，超过 " + (long) LARGE_AMOUNT + " 元双重审核线");
        }
        if (brief.waitHours > BACKLOG_HOURS * 2) {
            // 超过两天的两倍（即 4 天）仍压在手上，已经不叫等待，叫积压
            brief.addSignal("高：已积压 " + brief.waitHours + " 小时（约 " + (brief.waitHours / 24) + " 天未处理）");
        } else if (brief.waitHours > BACKLOG_HOURS) {
            brief.addSignal("等待已超过 " + BACKLOG_HOURS + " 小时");
        }
        if (brief.recentSameType >= 5) {
            // 5 次是经验阈值：90 天内同类申请到 5 次，审批人通常要看是否拆分或代人提交
            brief.addSignal("近90天同类申请 " + brief.recentSameType + " 次，频次偏高");
        }
        if (brief.days != null && brief.days > 10) {
            // 10 天以上属于长假，需人工确认工作交接安排
            brief.addSignal("申请时长 " + brief.days + " 天，超出常规尺度");
        }
    }

    // ==================== 解析与工具 ====================

    /** 解析模型返回的 JSON：容忍前后多出的说明文字，只截取第一个 { 到最后一个 } 之间的内容。 */
    private JSONObject parseObject(String raw) {
        if (raw == null || raw.isBlank()) throw new BusinessException("模型未返回任何内容");
        String json = raw.trim();
        // 模型偶尔会在 JSON 前后加「好的，结果如下」之类的句子，先截出花括号区间再解析
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start >= 0 && end > start) json = json.substring(start, end + 1);
        try {
            JSONObject object = JSON.parseObject(json);
            if (object == null) throw new BusinessException("解析结果为空");
            return object;
        } catch (Exception exception) {
            // 解析失败时把原文前 300 字写日志，便于判断是提示词问题还是模型跑偏
            log.warn("批量预审结果不是合法 JSON：{}", raw.length() > 300 ? raw.substring(0, 300) : raw);
            throw new BusinessException("AI 返回内容无法解析，请重试");
        }
    }

    /** 把模型返回的数组转成字符串列表并过滤空项；不是数组时返回空列表。 */
    private List<String> strings(Object raw) {
        List<String> out = new ArrayList<>();
        if (!(raw instanceof JSONArray array)) return out;
        for (int index = 0; index < array.size(); index++) {
            String value = text(array.get(index));
            if (!value.isBlank()) out.add(value);
        }
        return out;
    }

    /** 依次尝试多个键名取第一个非空值：流程服务用驼峰、直连 SQL 用下划线，两种都要兼容。 */
    private static Object first(Map<String, Object> row, String... keys) {
        for (String key : keys) {
            Object value = row.get(key);
            if (value != null) return value;
        }
        return null;
    }

    /** 把任意值转成去首尾空格的字符串；null 变成空串，避免后面到处判空（流程服务与直连 SQL 都可能给出 null）。 */
    private static String text(Object value) { return value == null ? "" : String.valueOf(value).trim(); }

    /** 风险排序权重：high=0、medium=1、low=2，数字小的排前面，供 Comparator 升序使用。 */
    private static int riskWeight(String level) {
        return switch (level) {
            case "high" -> 0;
            case "medium" -> 1;
            default -> 2;
        };
    }

    /** 风险等级的中文标签，前端直接展示。 */
    private static String riskLabel(String level) {
        return switch (level) {
            case "high" -> "高风险";
            case "medium" -> "需留意";
            default -> "常规";
        };
    }

    /** 统计某一档风险的条数，用于 riskCount 与概述文案。 */
    private static long countRisk(List<Map<String, Object>> items, String level) {
        return items.stream().filter(item -> level.equals(String.valueOf(item.get("risk")))).count();
    }

    /** 宽松转数字：空值或非数字一律给 0，供排序比较时兜底。 */
    private static double toDouble(Object value) {
        try { return value == null ? 0D : Double.parseDouble(String.valueOf(value)); }
        catch (Exception exception) { return 0D; }
    }

    /** 转 Long：null 或非数字返回 null，让调用方按「没有编号」处理，不用捕异常。 */
    private static Long toLong(Object value) {
        try { return value == null ? null : Long.parseLong(String.valueOf(value).trim()); }
        catch (Exception exception) { return null; }
    }
}
