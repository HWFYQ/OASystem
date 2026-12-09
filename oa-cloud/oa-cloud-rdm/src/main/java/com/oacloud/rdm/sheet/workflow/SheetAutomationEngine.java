package com.oacloud.rdm.sheet.workflow;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.api.mail.MailClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.sheet.adapter.SheetWriteAdapter;
import com.oacloud.rdm.sheet.metadata.SheetAccessService;
import com.oacloud.rdm.sheet.metadata.SheetMetaService;
import com.oacloud.rdm.sheet.support.SheetExpressionValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 自动化 DAG 引擎（P2）。
 *
 * <p>与老引擎的关系：老引擎（{@code oa-cloud-system}）继续跑流程/考勤/会议/库存规则；
 * 本引擎只处理 {@code SHEET_*} 前缀的规则，规则头复用 {@code aoa_automation_rule}，
 * 流程编排落在 {@code aoa_automation_node}。</p>
 *
 * <p>执行模型：线性节点链 + goto 跳转（分支）；
 * 只允许向后跳，向前跳仅 ITERATOR 允许，且有步数上限，防死循环。</p>
 *
 * <p>三条硬约束：
 * <ol>
 *   <li>写操作一律走 {@link SheetWriteAdapter}（业务校验口径只有一份），不直接 UPDATE 业务表；</li>
 *   <li>表达式（条件/公式）一律过 {@link SheetExpressionValidator} 白名单；</li>
 *   <li>每一步都留痕（{@code aoa_automation_run} + {@code aoa_automation_node_run}），失败可查可重放。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SheetAutomationEngine {

    /** goto 大于等于此值视为结束 */
    private static final int END = 999;
    private static final int MAX_STEPS = 50;

    /** 自动化自身引发的写入不再回调，避免规则互相点火造成递归 */
    private static final ThreadLocal<Boolean> INTERNAL = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private final JdbcTemplate jdbcTemplate;
    private final SheetMetaService meta;
    private final SheetAccessService access;
    private final PermissionGuard permissionGuard;
    private final SheetExpressionValidator validator;
    private final List<SheetWriteAdapter> adapters;
    private final MailClient mailClient;

    /* ==================== 入口 ==================== */

    /** 定时扫描：按规则自己的 cron 命中后才执行 */
    public Map<String, Object> scan() {
        List<Map<String, Object>> rules = jdbcTemplate.queryForList(
                "SELECT * FROM aoa_automation_rule WHERE is_deleted=0 AND enabled=1 AND trigger_type='SHEET_SCAN'");
        LocalDateTime now = LocalDateTime.now();
        int ran = 0;
        int hit = 0;
        for (Map<String, Object> rule : rules) {
            String cron = meta.json(rule.get("trigger_config")).getString("cron");
            if (cron != null && !cron.isBlank() && !CronMatcher.matches(cron, now)) continue;
            try {
                Map<String, Object> r = runRule(longOf(rule.get("rule_id")), Map.of());
                ran++;
                hit += intOf(r.get("targetCount"));
            } catch (Exception e) {
                log.warn("自动化规则执行失败 ruleId={} reason={}", rule.get("rule_id"), e.getMessage());
            }
        }
        return Map.of("ran", ran, "hit", hit, "at", now.toString());
    }

    /** 字段变更触发：由写适配器在成功写入后回调 */
    public void onFieldChanged(String tableCode, Long recordId, String fieldKey, Object value) {
        if (INTERNAL.get()) return;
        List<Map<String, Object>> rules = jdbcTemplate.queryForList(
                "SELECT * FROM aoa_automation_rule WHERE is_deleted=0 AND enabled=1 " +
                        "AND trigger_type='SHEET_FIELD_CHANGE'");
        for (Map<String, Object> rule : rules) {
            JSONObject cfg = meta.json(rule.get("trigger_config"));
            if (!tableCode.equalsIgnoreCase(cfg.getString("table"))) continue;
            if (!fieldKey.equalsIgnoreCase(cfg.getString("field"))) continue;
            JSONArray to = cfg.getJSONArray("to");
            if (to != null && !to.isEmpty() && !to.contains(String.valueOf(value))) continue;
            try {
                runRule(longOf(rule.get("rule_id")), Map.of("recordId", recordId));
            } catch (Exception e) {
                log.warn("字段变更触发失败 ruleId={} reason={}", rule.get("rule_id"), e.getMessage());
            }
        }
    }

    /** 执行一条规则（手动执行与定时执行共用） */
    public Map<String, Object> runRule(Long ruleId, Map<String, Object> triggerCtx) {
        Map<String, Object> rule = jdbcTemplate.queryForMap(
                "SELECT * FROM aoa_automation_rule WHERE rule_id=?", ruleId);
        String triggerType = str(rule.get("trigger_type"));
        if (!triggerType.startsWith("SHEET_")) {
            throw new BusinessException("不是智能表格规则，请在系统管理的自动化里执行：" + triggerType);
        }
        JSONObject triggerCfg = meta.json(rule.get("trigger_config"));
        // 字段变更规则靠"改了哪一行"定位目标，手动执行没有行上下文。
        // 以前这里会让 loadTargets 抛异常、落一条 FAIL 运行记录，
        // 在日志页看起来像功能坏了，其实只是触发方式不对——直接说明白，且不落记录。
        if ("SHEET_FIELD_CHANGE".equals(triggerType) && triggerCtx.get("recordId") == null) {
            throw new BusinessException("规则「" + str(rule.get("rule_name")) + "」由字段变更触发，"
                    + "手动执行没有具体记录可处理；请在表格里把该字段改成配置值来触发");
        }
        Long runId = newRun(ruleId, triggerType);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("runId", runId);
        try {
            List<Map<String, Object>> nodes = jdbcTemplate.queryForList(
                    "SELECT * FROM aoa_automation_node WHERE rule_id=? AND enabled=1 ORDER BY sort", ruleId);
            if (nodes.isEmpty()) {
                finishRun(runId, "SKIP", 0, "没有可执行的节点");
                out.put("status", "SKIP");
                out.put("targetCount", 0);
                return out;
            }
            String tableCode = triggerCfg.getString("table");
            List<Map<String, Object>> targets = loadTargets(triggerType, triggerCfg, triggerCtx, tableCode,
                    ruleActorId(rule));
            int acted = 0;
            for (Map<String, Object> row : targets) {
                if (executeChain(ruleId, runId, rule, nodes, tableCode, row)) acted++;
            }
            finishRun(runId, "SUCCESS", targets.size(), null);
            out.put("status", "SUCCESS");
            out.put("targetCount", targets.size());
            out.put("acted", acted);
        } catch (Exception e) {
            // 带上异常对象打完整栈：error_msg 会被截断，日志才是唯一能看到全文的地方
            log.warn("自动化规则执行异常 ruleId={}", ruleId, e);
            // 存根因而不是 e.getMessage()：后者前面是一大段 SQL 原文，
            // 写进 1000 字符的 error_msg 会把真正的原因（在 cause 链末端）挤掉
            finishRun(runId, "FAIL", 0, rootMessage(e));
            out.put("status", "FAIL");
            out.put("error", e.getMessage());
        }
        statRule(ruleId, out);
        return out;
    }

    /* ==================== 节点链 ==================== */

    private boolean executeChain(Long ruleId, Long runId, Map<String, Object> rule,
                                 List<Map<String, Object>> nodes, String tableCode,
                                 Map<String, Object> row) {
        Long actorId = longOf(rule.get("create_by"));
        if (actorId == null || actorId == 0) actorId = 1L;
        String targetKey = tableCode + ":" + row.get("_id");
        boolean acted = false;
        int idx = 0;
        int steps = 0;

        while (idx < nodes.size() && steps++ < MAX_STEPS) {
            Map<String, Object> node = nodes.get(idx);
            Long nodeId = longOf(node.get("node_id"));
            String type = str(node.get("node_type"));
            int sort = intOf(node.get("sort"));
            JSONObject cfg = meta.json(node.get("config"));

            // 幂等：默认同一 rule+node+target 只成功执行一次（节点可配 repeat=true 关闭去重）
            if (!cfg.getBooleanValue("repeat", false) && alreadyDone(ruleId, nodeId, targetKey)) {
                saveNodeRun(ruleId, runId, node, targetKey, "SKIP",
                        Map.of("row", row), Map.of("reason", "该对象已执行过，本次跳过"), 0, null);
                idx++;
                continue;
            }

            long t0 = System.currentTimeMillis();
            Map<String, Object> res;
            try {
                res = switch (type) {
                    case "CONDITION" -> evalCondition(cfg, tableCode, row);
                    case "UPDATE_ROW" -> doUpdateRow(cfg, tableCode, row, actorId);
                    case "NOTIFY" -> doNotify(cfg, rule, row, actorId);
                    case "TODO" -> doTodo(cfg, rule, row);
                    case "HTTP" -> doHttp(cfg, row);
                    case "LOG" -> Map.of("status", "SUCCESS", "output", Map.of("logged", true));
                    case "ITERATOR" -> Map.of("status", "SUCCESS", "output",
                            Map.of("note", "ITERATOR 本期按单行执行，集合展开待 P2 后半段"));
                    default -> throw new BusinessException("不支持的节点类型：" + type);
                };
            } catch (Exception e) {
                saveNodeRun(ruleId, runId, node, targetKey, "FAIL", Map.of("row", row),
                        Map.of(), (int) (System.currentTimeMillis() - t0), rootMessage(e));
                return acted;
            }
            saveNodeRun(ruleId, runId, node, targetKey, str(res.get("status")), Map.of("row", row),
                    res.get("output"), (int) (System.currentTimeMillis() - t0), null);
            if (!"UPDATE_ROW".equals(type) && !"NOTIFY".equals(type)
                    && !"TODO".equals(type) && !"HTTP".equals(type)) {
                // 条件/日志节点不算"产生动作"
            } else {
                acted = true;
            }

            Object go = res.get("goto");
            if (go == null) {
                idx++;
                continue;
            }
            int gotoSort = intOf(go);
            if (gotoSort >= END) return acted;
            int nextIdx = indexOfSort(nodes, gotoSort);
            if (nextIdx < 0) return acted;
            if (nextIdx <= idx && !"ITERATOR".equals(type)) {
                log.warn("节点跳转非法（只允许向后）ruleId={} sort={} -> {}", ruleId, sort, gotoSort);
                return acted;
            }
            idx = nextIdx;
        }
        return acted;
    }

    private int indexOfSort(List<Map<String, Object>> nodes, int sort) {
        for (int i = 0; i < nodes.size(); i++) {
            if (intOf(nodes.get(i).get("sort")) == sort) return i;
        }
        return -1;
    }

    /* ==================== 节点实现 ==================== */

    private Map<String, Object> evalCondition(JSONObject cfg, String tableCode, Map<String, Object> row) {
        boolean matched = false;
        int gotoSort = END;

        JSONObject expr = cfg.getJSONObject("expr");
        if (expr != null && expr.getString("sql") != null) {
            String sql = expr.getString("sql");
            validator.validate("condition", sql);
            Object id = row.get("_id");
            Boolean v = jdbcTemplate.queryForObject(
                    "SELECT (" + sql + ") FROM " + fromOf(tableCode) + " WHERE " + pkOf(tableCode) + " = ?",
                    Boolean.class, id);
            if (Boolean.TRUE.equals(v)) {
                matched = true;
                gotoSort = expr.getIntValue("goto", END);
            }
        } else {
            JSONArray branches = cfg.getJSONArray("branches");
            if (branches != null) {
                for (int i = 0; i < branches.size(); i++) {
                    JSONObject b = branches.getJSONObject(i);
                    if (matchWhen(b.getJSONObject("when"), row)) {
                        matched = true;
                        gotoSort = b.getIntValue("goto", END);
                        break;
                    }
                }
            }
        }
        if (!matched) {
            JSONObject els = cfg.getJSONObject("else");
            gotoSort = els == null ? END : els.getIntValue("goto", END);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", matched ? "SUCCESS" : "SKIP");
        out.put("goto", gotoSort);
        out.put("output", Map.of("matched", matched));
        return out;
    }

    private boolean matchWhen(JSONObject when, Map<String, Object> row) {
        if (when == null || when.getString("field") == null) return false;
        Object actual = row.get(when.getString("field"));
        Object expect = when.get("value");
        String op = when.getString("operator") == null ? "eq" : when.getString("operator");
        switch (op) {
            case "eq" -> { return eq(actual, expect); }
            case "ne" -> { return !eq(actual, expect); }
            case "gt" -> { return cmp(actual, expect) > 0; }
            case "gte" -> { return cmp(actual, expect) >= 0; }
            case "lt" -> { return cmp(actual, expect) < 0; }
            case "lte" -> { return cmp(actual, expect) <= 0; }
            case "contains" -> { return actual != null && String.valueOf(actual).contains(String.valueOf(expect)); }
            case "in" -> {
                if (expect instanceof JSONArray arr) {
                    for (int i = 0; i < arr.size(); i++) if (eq(actual, arr.get(i))) return true;
                }
                return false;
            }
            case "isnull" -> { return actual == null || String.valueOf(actual).isBlank(); }
            case "notnull" -> { return actual != null && !String.valueOf(actual).isBlank(); }
            default -> throw new BusinessException("不支持的条件运算符：" + op);
        }
    }

    private boolean eq(Object a, Object b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        if (a instanceof Number na && b instanceof Number nb) {
            return new BigDecimal(na.toString()).compareTo(new BigDecimal(nb.toString())) == 0;
        }
        return String.valueOf(a).equals(String.valueOf(b));
    }

    private int cmp(Object a, Object b) {
        if (a == null) a = 0;
        if (b == null) b = 0;
        return new BigDecimal(String.valueOf(a)).compareTo(new BigDecimal(String.valueOf(b)));
    }

    /** 改记录：走 Adapter，业务校验只有一份 */
    private Map<String, Object> doUpdateRow(JSONObject cfg, String tableCode,
                                            Map<String, Object> row, Long actorId) {
        String table = cfg.getString("table") == null ? tableCode : cfg.getString("table");
        String targetField = cfg.getString("target");
        Object id = targetField == null ? row.get("_id") : row.get(targetField);
        if (id == null) throw new BusinessException("UPDATE_ROW 目标记录缺失：" + targetField);
        String field = cfg.getString("field");
        Object value = cfg.get("value");
        INTERNAL.set(true);
        try {
            Map<String, Object> r = adapterOf(table).update(
                    actorId, Long.parseLong(String.valueOf(id)), field, value);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "SUCCESS");
            out.put("output", r);
            return out;
        } finally {
            INTERNAL.set(false);
        }
    }

    /** 站内信通知：失败只告警，不阻断链路（留痕为准） */
    private Map<String, Object> doNotify(JSONObject cfg, Map<String, Object> rule,
                                         Map<String, Object> row, Long actorId) {
        List<Long> to = resolveUsers(cfg.get("to"), row);
        List<Long> cc = cfg.get("cc") == null ? List.of() : resolveUsers(cfg.get("cc"), row);
        List<Long> all = new ArrayList<>(to);
        for (Long c : cc) if (!all.contains(c)) all.add(c);
        String title = render(cfg.getString("title") == null ? str(rule.get("rule_name")) : cfg.getString("title"), row);
        String content = render(cfg.getString("content"), row);

        boolean sent = false;
        String fail = null;
        if (all.isEmpty()) {
            fail = "没有可通知的对象（字段为空）";
        } else {
            try {
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("inMailTitle", title);
                params.put("inMailContent", content);
                params.put("inMailPushUserId", actorId);
                params.put("reciverIds", all.stream().map(String::valueOf).toList());
                mailClient.sendMail(params);
                sent = true;
            } catch (Exception e) {
                fail = e.getMessage();
                log.warn("自动化通知发送失败 title={} reason={}", title, fail);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("output", Map.of("to", all, "title", title, "content", content, "sent", sent,
                "error", fail == null ? "" : fail));
        return out;
    }

    /** 待办：写 aoa_task（注入"我的工作台"），type_key=305 临时任务、status_key=30 未开始 */
    private Map<String, Object> doTodo(JSONObject cfg, Map<String, Object> rule, Map<String, Object> row) {
        List<Long> users = resolveUsers(cfg.get("to"), row);
        String title = render(cfg.getString("title") == null ? str(rule.get("rule_name")) : cfg.getString("title"), row);
        int dueDays = cfg.getIntValue("dueInDays", 3);
        int n = 0;
        for (Long uid : users) {
            n += jdbcTemplate.update(
                    "INSERT INTO aoa_task(task_title, task_describe, task_user_id, type_key, status_key, " +
                            "task_publish_time, task_end_time, task_is_cancel, tick) VALUES(?,?,?,'305','30',NOW()," +
                            "DATE_ADD(CURDATE(), INTERVAL ? DAY),0,0)",
                    title, "由自动化规则「" + str(rule.get("rule_name")) + "」生成", uid, dueDays);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SUCCESS");
        out.put("output", Map.of("to", users, "title", title, "created", n));
        return out;
    }

    /** 外部 HTTP：留痕优先，超时 5 秒 */
    private Map<String, Object> doHttp(JSONObject cfg, Map<String, Object> row) {
        String url = cfg.getString("url");
        if (url == null || url.isBlank()) throw new BusinessException("HTTP 节点未配置 url");
        String body = render(cfg.getString("body") == null ? "{}" : cfg.getString("body"), row);
        String method = cfg.getString("method") == null ? "POST" : cfg.getString("method").toUpperCase();
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json");
            if ("GET".equals(method)) builder.GET();
            else builder.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            HttpResponse<String> resp = HttpClient.newHttpClient()
                    .send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", resp.statusCode() < 400 ? "SUCCESS" : "FAIL");
            out.put("output", Map.of("code", resp.statusCode(), "body", abbreviate(resp.body())));
            return out;
        } catch (Exception e) {
            throw new BusinessException("HTTP 节点调用失败：" + e.getMessage());
        }
    }

    /** 收件人：字段名（取行内 USER/NUMBER 值）或 project_manager（项目负责人） */
    private List<Long> resolveUsers(Object to, Map<String, Object> row) {
        if (to == null) return List.of();
        String key = String.valueOf(to);
        if ("project_manager".equals(key)) {
            Object projectId = row.get("project_id");
            if (projectId == null) return List.of();
            List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT manager_user_id FROM rdm_project WHERE project_id=? AND manager_user_id IS NOT NULL",
                    Long.class, Long.parseLong(String.valueOf(projectId)));
            return ids;
        }
        Object v = row.get(key);
        if (v == null) return List.of();
        try {
            return List.of(Long.parseLong(String.valueOf(v)));
        } catch (NumberFormatException e) {
            return List.of();
        }
    }

    /** ${field} 占位符替换（只替换行内字段，不做任何业务推断） */
    private String render(String tpl, Map<String, Object> row) {
        if (tpl == null) return "";
        String out = tpl;
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (e.getKey().startsWith("_")) continue;
            out = out.replace("${" + e.getKey() + "}", e.getValue() == null ? "" : String.valueOf(e.getValue()));
        }
        return out;
    }

    /* ==================== 取值 ==================== */

    /** 规则执行身份：建规则的人；历史数据没记 create_by 时兜底 1 号（系统管理员） */
    private Long ruleActorId(Map<String, Object> rule) {
        Long id = longOf(rule.get("create_by"));
        return id == null || id == 0 ? 1L : id;
    }

    /** 取候选行：SCAN 按条件扫描，FIELD_CHANGE 只取触发的那一行 */
    private List<Map<String, Object>> loadTargets(String triggerType, JSONObject cfg,
                                                  Map<String, Object> ctx, String tableCode, Long actorId) {
        Map<String, Object> table = meta.table(tableCode);
        // 规则是建规则的人配的，就用他的身份跑：他看不到的表，规则也不该读到
        access.requireRead(table, actorId, permissionGuard.permissionCodes(actorId));
        JSONObject tableCfg = meta.tableConfig(table);
        long tableId = longOf(table.get("table_id"));
        List<Map<String, Object>> fields = meta.fields(tableId, List.of());
        if (fields.isEmpty()) throw new BusinessException("表没有字段：" + tableCode);

        List<String> selects = new ArrayList<>();
        selects.add(tableCfg.getString("pk") + " AS `_id`");
        for (Map<String, Object> f : fields) {
            String expr = str(f.get("source_column"));
            // AI 字段没有物理列（值存在 sheet_ai_value），拼进 SELECT 会变成 " AS `ai_summary`"，
            // 直接语法错。查询引擎 SheetQueryEngine.selectExprs 也是跳过，这里保持同一口径：
            // 规则里引用 AI 字段时取到 null，条件自然不成立。
            if (expr.isBlank()) continue;
            validator.validate(str(f.get("field_key")), expr);
            selects.add(expr + " AS `" + str(f.get("field_key")) + "`");
        }
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();

        if ("SHEET_FIELD_CHANGE".equals(triggerType)) {
            Object id = ctx.get("recordId");
            if (id == null) throw new BusinessException("字段变更触发缺少 recordId");
            where.append(" AND ").append(tableCfg.getString("pk")).append(" = ?");
            args.add(id);
        } else {
            JSONArray filters = cfg.getJSONArray("filters");
            if (filters != null) {
                for (int i = 0; i < filters.size(); i++) {
                    JSONObject f = filters.getJSONObject(i);
                    Map<String, Object> field = fields.stream()
                            .filter(x -> str(f.getString("field")).equals(str(x.get("field_key"))))
                            .findFirst().orElse(null);
                    if (field == null) continue;
                    String expr = str(field.get("source_column"));
                    if (expr.isBlank()) {
                        // 空表达式拼进 WHERE 会变成 "AND  = ?"，既是语法错，
                        // 更危险的是若被跳过就等于筛选条件消失、命中全部行
                        throw new BusinessException("规则筛选用到了没有物理列的字段：" + f.getString("field")
                                + "（AI 字段的值在 sheet_ai_value，不能下推到 SQL）");
                    }
                    String op = f.getString("operator") == null ? "eq" : f.getString("operator");
                    switch (op) {
                        case "eq" -> { where.append(" AND ").append(expr).append(" = ?"); args.add(f.get("value")); }
                        case "ne" -> { where.append(" AND ").append(expr).append(" <> ?"); args.add(f.get("value")); }
                        case "gte" -> { where.append(" AND ").append(expr).append(" >= ?"); args.add(f.get("value")); }
                        case "lte" -> { where.append(" AND ").append(expr).append(" <= ?"); args.add(f.get("value")); }
                        case "contains" -> { where.append(" AND INSTR(").append(expr).append(", ?) > 0"); args.add(f.get("value")); }
                        default -> log.warn("自动化暂不支持的筛选运算符：{}", op);
                    }
                }
            }
        }
        String sql = "SELECT " + String.join(", ", selects) + " FROM " + tableCfg.getString("from") + where;
        int limit = cfg.getIntValue("limit", 50);
        sql += " LIMIT " + Math.min(500, Math.max(1, limit));
        return jdbcTemplate.queryForList(sql, args.toArray());
    }

    private String fromOf(String tableCode) {
        return meta.tableConfig(meta.table(tableCode)).getString("from");
    }

    private String pkOf(String tableCode) {
        return meta.tableConfig(meta.table(tableCode)).getString("pk");
    }

    private SheetWriteAdapter adapterOf(String tableCode) {
        return adapters.stream()
                .filter(a -> a.tableCode().equalsIgnoreCase(tableCode))
                .findFirst()
                .orElseThrow(() -> new BusinessException("该表没有可用的写入适配器：" + tableCode));
    }

    /* ==================== 留痕 ==================== */

    private Long newRun(Long ruleId, String triggerType) {
        jdbcTemplate.update(
                "INSERT INTO aoa_automation_run(rule_id, trigger_type, status, start_time) VALUES(?,?, 'RUNNING', NOW())",
                ruleId, triggerType);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private void finishRun(Long runId, String status, int targets, String error) {
        jdbcTemplate.update(
                "UPDATE aoa_automation_run SET status=?, target_count=?, end_time=NOW(), " +
                        "cost_ms=TIMESTAMPDIFF(MICROSECOND, start_time, NOW())/1000, error_msg=? WHERE run_id=?",
                status, targets, abbreviate(error), runId);
    }

    private void saveNodeRun(Long ruleId, Long runId, Map<String, Object> node, String targetKey,
                             String status, Object input, Object output, int cost, String error) {
        jdbcTemplate.update(
                "INSERT INTO aoa_automation_node_run(rule_id, run_id, node_id, node_type, node_name, " +
                        "target_key, status, input, output, cost_ms, error_msg) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                ruleId, runId, longOf(node.get("node_id")), str(node.get("node_type")),
                str(node.get("node_name")), targetKey, status,
                JSONObject.toJSONString(input), JSONObject.toJSONString(output), cost, abbreviate(error));
    }

    private boolean alreadyDone(Long ruleId, Long nodeId, String targetKey) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_automation_node_run WHERE rule_id=? AND node_id=? " +
                        "AND target_key=? AND status='SUCCESS'", Integer.class, ruleId, nodeId, targetKey);
        return n != null && n > 0;
    }

    /** 沿用老引擎的统计字段，保持 aoa_automation_rule 一处口径 */
    private void statRule(Long ruleId, Map<String, Object> out) {
        // 统计写回失败不能盖掉真实执行结果：列长不够时抛的 Data too long
        // 会把原本的失败原因顶掉，日志页上只剩一句看不出所以然的报错
        try {
            jdbcTemplate.update(
                    "UPDATE aoa_automation_rule SET last_run_time=NOW(), last_run_result=?, " +
                            "run_count=IFNULL(run_count,0)+1, hit_count=IFNULL(hit_count,0)+? WHERE rule_id=?",
                    abbreviate(JSONObject.toJSONString(out)), intOf(out.get("targetCount")), ruleId);
        } catch (Exception e) {
            log.warn("规则统计写回失败 ruleId={} reason={}", ruleId, e.getMessage());
        }
    }

    /**
     * 取最内层异常原因。
     * JdbcTemplate 的 SQL 异常消息是 "PreparedStatementCallback; bad SQL grammar [整条 SQL];
     * nested exception is ..." —— 前面全是 SQL 原文，有用的那半句（比如
     * "... near 'AS `ai_summary`' at line 1"）在末尾，直接写进 1000 字符的 error_msg 就被截没了。
     */
    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        String msg = t.getMessage();
        return msg == null || msg.isBlank() ? t.getClass().getSimpleName() : msg;
    }

    private static String abbreviate(String s) {
        if (s == null) return null;
        return s.length() > 900 ? s.substring(0, 900) + "…" : s;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static Long longOf(Object o) {
        return o == null ? null : Long.parseLong(String.valueOf(o));
    }

    private static int intOf(Object o) {
        return o == null ? 0 : Integer.parseInt(String.valueOf(o));
    }
}
