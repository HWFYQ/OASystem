package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.api.process.ProcessClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.rdm.support.RdmCode;
import com.oacloud.rdm.support.RdmHtml;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 需求管理：状态机闭环 + 评审（接流程中心）+ 提测 + 验收 + 操作留痕 + 附件。
 *
 * <p>状态机（严格口径，不做“直接完成”）：</p>
 * <pre>
 *   DRAFT/REJECTED --提交评审--> REVIEWING --流程通过--> APPROVED --开始开发--> DEV
 *   DEV --提交测试(须有用例)--> TESTING --测试通过--> ACCEPTING --验收通过--> DONE
 *   任一环节不通过可打回；需求还可 CLOSED（不实现，需填原因）
 * </pre>
 *
 * <p>评审走流程中心：发起 rdm_req_review 流程（产品负责人 → 技术负责人串行），
 * 评审结论由 RdmApprovalService 对账同步，同时本服务落 rdm_requirement_review 留痕。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmRequirementService {

    private static final String BIZ_TYPE = "rdm_req_review";

    /** 终态：不允许再编辑正文 */
    private static final List<String> FROZEN = List.of("DONE", "CLOSED");

    /** 看板列：主流程七列 + 一个终态合并列 */
    private static final List<String> BOARD_COLUMNS =
            List.of("DRAFT", "REVIEWING", "APPROVED", "DEV", "TESTING", "ACCEPTING", "DONE", "OTHER");
    private static final Map<String, String> BOARD_NAME = Map.ofEntries(
            Map.entry("DRAFT", "草稿"), Map.entry("REVIEWING", "评审中"), Map.entry("APPROVED", "已批准"),
            Map.entry("DEV", "开发中"), Map.entry("TESTING", "测试中"), Map.entry("ACCEPTING", "待验收"),
            Map.entry("DONE", "已完成"), Map.entry("OTHER", "已拒绝/已关闭"));
    private static final List<String> OTHER_STATUS = List.of("REJECTED", "CLOSED");

    /** 评论里 @ 人：中文姓名或英文账号，从 @ 后面一直取到空格/标点为止 */
    private static final Pattern AT_PATTERN =
            Pattern.compile("@([\\u4e00-\\u9fa5]{2,10}|[A-Za-z][A-Za-z0-9_]{1,19})");

    /** 批量操作时静默通知：一次批几十条，逐条发通知等于刷屏 */
    private static final ThreadLocal<Boolean> SILENT = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private final JdbcTemplate jdbcTemplate;
    private final ProcessClient processClient;
    private final RdmCode code;
    private final RdmNotifyService notify;

    /* ==================== 查询 ==================== */

    public List<Map<String, Object>> page(String scope, Long projectId, String status, String keyword,
                                          Long userId, long current, long size) {
        StringBuilder sql = new StringBuilder("""
                SELECT r.*, u.user_realname AS owner_name, i.iter_name, p.project_name,
                       (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id = r.requirement_id) AS task_count,
                       (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id = r.requirement_id AND t.status = 'DONE') AS task_done,
                       (SELECT COUNT(*) FROM rdm_test_case c WHERE c.requirement_id = r.requirement_id) AS case_count,
                       (SELECT COUNT(*) FROM rdm_test_case c WHERE c.requirement_id = r.requirement_id
                            AND (SELECT e.result FROM rdm_test_execution e WHERE e.case_id = c.case_id
                                 ORDER BY e.exec_id DESC LIMIT 1) = 'PASS') AS case_pass,
                       (SELECT COUNT(*) FROM rdm_bug b WHERE b.requirement_id = r.requirement_id) AS bug_total,
                       (SELECT COUNT(*) FROM rdm_bug b WHERE b.requirement_id = r.requirement_id AND b.status <> 'CLOSED') AS bug_open
                FROM rdm_requirement r
                LEFT JOIN aoa_user u ON u.user_id = r.owner_id
                LEFT JOIN rdm_iteration i ON i.iteration_id = r.iteration_id
                LEFT JOIN rdm_project p ON p.project_id = r.project_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        appendFilter(sql, args, scope, projectId, status, keyword, userId);
        sql.append(" ORDER BY FIELD(r.status,'DEV','TESTING','ACCEPTING','REVIEWING','APPROVED','DRAFT','DONE','REJECTED','CLOSED'), r.requirement_id DESC");
        sql.append(" LIMIT ? OFFSET ?");
        args.add(size);
        args.add(Math.max(0, (current - 1) * size));
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /**
     * 列表/看板/闭环看板共用的筛选条件。
     * 三处各写一份迟早漏改一处，出现"闭环看板里缺了几条需求"这种说不清的问题。
     */
    private void appendFilter(StringBuilder sql, List<Object> args, String scope, Long projectId, String status,
                              String keyword, Long userId) {
        if (projectId != null) { sql.append(" AND r.project_id = ?"); args.add(projectId); }
        if (status != null && !status.isBlank()) { sql.append(" AND r.status = ?"); args.add(status); }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (r.title LIKE ? OR r.req_code LIKE ?)");
            args.add("%" + keyword + "%"); args.add("%" + keyword + "%");
        }
        if (scope != null && userId != null) {
            switch (scope) {
                case "mine" -> { sql.append(" AND r.owner_id = ?"); args.add(userId); }
                case "created" -> { sql.append(" AND r.create_by = ?"); args.add(userId); }
                case "review" -> sql.append(" AND EXISTS (SELECT 1 FROM rdm_requirement_review v " +
                        "WHERE v.requirement_id = r.requirement_id AND v.reviewer_id = " + userId +
                        " AND v.status = 'PENDING' AND v.round = r.review_round)");
                case "test" -> { sql.append(" AND r.status = 'TESTING' AND r.tester_id = ?"); args.add(userId); }
                case "accept" -> { sql.append(" AND r.status = 'ACCEPTING' AND r.create_by = ?"); args.add(userId); }
                default -> { }
            }
        }
    }

    /* ==================== 闭环看板与需求健康度 ==================== */

    /** 需求 → 任务 → 用例 → 缺陷，一条链上的四个环节，一次查出来 */
    private static final String CLOSURE_SELECT = """
            SELECT r.requirement_id, r.req_code, r.title, r.status, r.priority, r.plan_finish, r.owner_id,
                   u.user_realname AS owner_name, p.project_name, i.iter_name,
                   (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id = r.requirement_id) AS task_total,
                   (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id = r.requirement_id AND t.status = 'DONE') AS task_done,
                   (SELECT COUNT(*) FROM rdm_test_case c WHERE c.requirement_id = r.requirement_id) AS case_total,
                   /* 用例进度按"最近一次执行结果"算：多数需求不会单建测试计划，
                      卡在 plan_id 上的话，用例环节会永远显示 0 */
                   (SELECT COUNT(*) FROM rdm_test_case c WHERE c.requirement_id = r.requirement_id
                        AND (SELECT e.result FROM rdm_test_execution e WHERE e.case_id = c.case_id
                             ORDER BY e.exec_id DESC LIMIT 1) = 'PASS') AS case_pass,
                   (SELECT COUNT(*) FROM rdm_test_case c WHERE c.requirement_id = r.requirement_id
                        AND (SELECT e.result FROM rdm_test_execution e WHERE e.case_id = c.case_id
                             ORDER BY e.exec_id DESC LIMIT 1) = 'BLOCKED') AS case_block,
                   (SELECT COUNT(*) FROM rdm_bug b WHERE b.requirement_id = r.requirement_id) AS bug_total,
                   (SELECT COUNT(*) FROM rdm_bug b WHERE b.requirement_id = r.requirement_id AND b.status <> 'CLOSED') AS bug_open,
                   (SELECT COUNT(*) FROM rdm_bug b WHERE b.requirement_id = r.requirement_id AND b.status <> 'CLOSED'
                        AND b.severity IN ('BLOCKER', 'CRITICAL')) AS bug_open_major,
                   DATEDIFF(CURDATE(), r.plan_finish) AS overdue_days
            FROM rdm_requirement r
            LEFT JOIN aoa_user u ON u.user_id = r.owner_id
            LEFT JOIN rdm_iteration i ON i.iteration_id = r.iteration_id
            LEFT JOIN rdm_project p ON p.project_id = r.project_id
            WHERE 1 = 1
            """;

    /** onlyId 非空时只取这一条（详情页用），否则按筛选条件取一批 */
    private List<Map<String, Object>> closureRows(String scope, Long projectId, String keyword, Long userId, Long onlyId) {
        StringBuilder sql = new StringBuilder(CLOSURE_SELECT);
        List<Object> args = new ArrayList<>();
        if (onlyId != null) {
            sql.append(" AND r.requirement_id = ?");
            args.add(onlyId);
        } else {
            appendFilter(sql, args, scope, projectId, null, keyword, userId);
        }
        sql.append(" ORDER BY FIELD(r.status,'DEV','TESTING','ACCEPTING','REVIEWING','APPROVED','DRAFT','DONE','REJECTED','CLOSED'), r.requirement_id DESC");
        sql.append(" LIMIT 300");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /**
     * 闭环看板：每条需求把"任务做完没、用例过没、缺陷关没"摆在一起。
     * 分开看都还行（任务 80%、用例 90%），摆一起才看得出卡在哪一环。
     */
    public Map<String, Object> closureBoard(String scope, Long projectId, String keyword, Long userId) {
        List<Map<String, Object>> rows = closureRows(scope, projectId, keyword, userId, null);
        List<Map<String, Object>> items = new ArrayList<>();
        int risk = 0, warn = 0, scoreSum = 0;
        for (Map<String, Object> row : rows) {
            Map<String, Object> health = healthOf(row);
            String level = str(health.get("level"));
            if ("RISK".equals(level)) risk++;
            else if ("WARN".equals(level)) warn++;
            scoreSum += (Integer) health.get("score");
            row.put("health", health);
            items.add(row);
        }
        int taskTotal = 0, taskDone = 0, caseTotal = 0, casePass = 0, bugTotal = 0, bugClosed = 0;
        for (Map<String, Object> row : rows) {
            taskTotal += num(row.get("task_total")); taskDone += num(row.get("task_done"));
            caseTotal += num(row.get("case_total")); casePass += num(row.get("case_pass"));
            bugTotal += num(row.get("bug_total"));
            bugClosed += num(row.get("bug_total")) - num(row.get("bug_open"));
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total", rows.size());
        summary.put("risk", risk);
        summary.put("warn", warn);
        summary.put("avgScore", rows.isEmpty() ? 0 : Math.round(scoreSum * 1.0 / rows.size()));
        summary.put("task", Map.of("total", taskTotal, "done", taskDone));
        summary.put("case", Map.of("total", caseTotal, "pass", casePass));
        summary.put("bug", Map.of("total", bugTotal, "closed", bugClosed));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("items", items);
        res.put("summary", summary);
        return res;
    }

    private static final Map<String, String> HEALTH_LABEL = Map.of(
            "HEALTHY", "健康", "WATCH", "关注", "WARN", "预警", "RISK", "风险");

    /**
     * 健康度：100 分起扣，扣分项逐条列出来。
     * 分数本身不重要，重要的是能一眼看到"扣分是因为超期、阻塞还是缺陷太多"——
     * 只给个分数，用户还得自己猜为什么。
     */
    private Map<String, Object> healthOf(Map<String, Object> row) {
        String status = str(row.get("status"));
        boolean finished = "DONE".equals(status) || "CLOSED".equals(status);
        int taskTotal = num(row.get("task_total"));
        int taskDone = num(row.get("task_done"));
        int caseBlock = num(row.get("case_block"));
        int bugTotal = num(row.get("bug_total"));
        int bugOpen = num(row.get("bug_open"));
        int bugOpenMajor = num(row.get("bug_open_major"));
        int overdue = num(row.get("overdue_days"));

        int score = 100;
        List<Map<String, String>> reasons = new ArrayList<>();
        // 终态需求不再算超期：已经交付的东西挂在列表里天天扣分没意义
        if (!finished && overdue > 0) {
            int d = Math.min(30, overdue * 2);
            score -= d;
            reasons.add(Map.of("label", "超期", "detail", "已超期 " + overdue + " 天", "deduction", String.valueOf(d)));
        }
        if (bugOpenMajor > 0) {
            int d = Math.min(24, bugOpenMajor * 8);
            score -= d;
            reasons.add(Map.of("label", "阻塞", "detail", bugOpenMajor + " 个致命/严重缺陷未闭环", "deduction", String.valueOf(d)));
        }
        if (bugOpen > 0) {
            int d = Math.min(20, bugOpen * 4);
            score -= d;
            reasons.add(Map.of("label", "遗留缺陷", "detail", bugOpen + " 个未闭环", "deduction", String.valueOf(d)));
        }
        if (caseBlock > 0) {
            score -= 10;
            reasons.add(Map.of("label", "测试受阻", "detail", caseBlock + " 条用例被阻塞", "deduction", "10"));
        }
        // 缺陷密度要有任务做参照才算得出来；一个任务都没有时算什么都不成立，直接跳过
        double density = taskTotal > 0 ? bugTotal * 1.0 / taskTotal : -1;
        if (density >= 0.5) {
            score -= 10;
            reasons.add(Map.of("label", "缺陷密集", "detail", String.format("%.1f", density) + " 个缺陷/任务", "deduction", "10"));
        }
        if (!finished && ("DEV".equals(status) || "TESTING".equals(status)) && taskTotal > 0 && taskDone == 0) {
            score -= 10;
            reasons.add(Map.of("label", "长期停滞", "detail", "已排期开发但任务无一完成", "deduction", "10"));
        }
        score = Math.max(0, Math.min(100, score));
        String level = score >= 85 ? "HEALTHY" : score >= 70 ? "WATCH" : score >= 50 ? "WARN" : "RISK";

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("score", score);
        res.put("level", level);
        res.put("levelLabel", HEALTH_LABEL.get(level));
        res.put("overdueDays", finished ? 0 : Math.max(0, overdue));
        res.put("density", density < 0 ? null : Math.round(density * 10) / 10.0);
        res.put("reasons", reasons);
        return res;
    }

    /** 详情聚合：主信息 + 评审记录 + 附件 + 日志 + 统计 */
    public Map<String, Object> detail(Long id) {
        Map<String, Object> res = new LinkedHashMap<>();
        Map<String, Object> req = jdbcTemplate.queryForMap("""
                SELECT r.*, u.user_realname AS owner_name, t.user_realname AS tester_name,
                       i.iter_name, p.project_name, p.product_owner_id, p.manager_user_id,
                       po.user_realname AS product_owner_name, au.user_realname AS accept_name
                FROM rdm_requirement r
                LEFT JOIN aoa_user u ON u.user_id = r.owner_id
                LEFT JOIN aoa_user t ON t.user_id = r.tester_id
                LEFT JOIN aoa_user au ON au.user_id = r.accept_by
                LEFT JOIN rdm_iteration i ON i.iteration_id = r.iteration_id
                LEFT JOIN rdm_project p ON p.project_id = r.project_id
                LEFT JOIN aoa_user po ON po.user_id = p.product_owner_id
                WHERE r.requirement_id = ?
                """, id);
        res.put("requirement", req);
        res.put("reviews", jdbcTemplate.queryForList("""
                SELECT v.*, u.user_realname AS reviewer_name
                FROM rdm_requirement_review v LEFT JOIN aoa_user u ON u.user_id = v.reviewer_id
                WHERE v.requirement_id = ? ORDER BY v.round DESC, v.review_id
                """, id));
        res.put("files", files(id));
        res.put("logs", logs(id, 50));
        res.put("caseExecs", caseExecs(id));
        res.put("bugs", bugs(id));
        res.put("bugStats", bugStats(id));
        res.put("comments", comments(id));
        List<Map<String, Object>> closure = closureRows(null, null, null, null, id);
        res.put("closure", closure.isEmpty() ? null : closure.get(0));
        res.put("health", closure.isEmpty() ? null : healthOf(closure.get(0)));
        res.put("children", children(id));
        res.put("childrenStats", childrenStats(id));
        res.put("parent", parentBrief(lng(req.get("parent_id"))));
        res.put("stats", stats(id));
        res.put("canEdit", editableFields(String.valueOf(req.get("status"))));
        return res;
    }

    public Map<String, Object> stats(Long id) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("taskTotal", count("SELECT COUNT(*) FROM rdm_project_task WHERE requirement_id = ?", id));
        s.put("taskDone", count("SELECT COUNT(*) FROM rdm_project_task WHERE requirement_id = ? AND status = 'DONE'", id));
        s.put("bugTotal", count("SELECT COUNT(*) FROM rdm_bug WHERE requirement_id = ?", id));
        s.put("bugOpen", count("SELECT COUNT(*) FROM rdm_bug WHERE requirement_id = ? AND status NOT IN ('CLOSED','VERIFIED')", id));
        List<Map<String, Object>> execs = caseExecs(id);
        s.put("caseTotal", execs.size());
        s.put("casePass", execs.stream().filter(r -> "PASS".equals(str(r.get("result")))).count());
        s.put("caseFail", execs.stream().filter(r -> "FAIL".equals(str(r.get("result")))).count());
        s.put("caseBlock", execs.stream().filter(r -> "BLOCKED".equals(str(r.get("result")))).count());
        s.put("caseUnexec", execs.stream().filter(r -> r.get("result") == null).count());
        return s;
    }

    /**
     * 需求关联用例及其执行结果。
     *
     * <p>口径：只认本需求测试计划（test_plan_id）内的执行记录。用例在别的计划里跑过不算，
     * 否则提测前/其他计划的历史结果会被当成这次的测试结果，导致「测试通过」被误放行。</p>
     */
    public List<Map<String, Object>> caseExecs(Long id) {
        Long planId = queryLong("SELECT test_plan_id FROM rdm_requirement WHERE requirement_id = ?", id);
        if (planId == null) {
            // 尚未提测：只列用例，结果一律视为未执行
            return jdbcTemplate.queryForList("""
                    SELECT c.case_id, c.case_code, c.title, c.module_name, c.priority,
                           NULL AS result, NULL AS executed_time, NULL AS bug_id, NULL AS executor_name
                    FROM rdm_test_case c
                    WHERE c.requirement_id = ?
                    ORDER BY FIELD(c.priority,'P0','P1','P2','P3'), c.case_id
                    """, id);
        }
        return jdbcTemplate.queryForList("""
                SELECT c.case_id, c.case_code, c.title, c.module_name, c.priority,
                       e.result, e.executed_time, e.bug_id, u.user_realname AS executor_name
                FROM rdm_test_case c
                LEFT JOIN rdm_test_execution e ON e.exec_id = (
                        SELECT e2.exec_id FROM rdm_test_execution e2
                        WHERE e2.case_id = c.case_id AND e2.plan_id = ?
                        ORDER BY e2.executed_time DESC LIMIT 1)
                LEFT JOIN aoa_user u ON u.user_id = e.executor_id
                WHERE c.requirement_id = ?
                ORDER BY FIELD(c.priority,'P0','P1','P2','P3'), c.case_id
                """, planId, id);
    }

    /** 需求关联缺陷 */
    public List<Map<String, Object>> bugs(Long id) {
        return jdbcTemplate.queryForList("""
                SELECT b.bug_id, b.bug_code, b.title, b.severity, b.status, b.module_name,
                       b.found_date, b.closed_date, a.user_realname AS assignee_name, f.user_realname AS found_name
                FROM rdm_bug b
                LEFT JOIN aoa_user a ON a.user_id = b.assignee_id
                LEFT JOIN aoa_user f ON f.user_id = b.found_by
                WHERE b.requirement_id = ?
                ORDER BY FIELD(b.status,'NEW','ASSIGNED','FIXED','REJECTED','VERIFIED','CLOSED'), b.bug_id DESC
                """, id);
    }

    /**
     * 需求缺陷闭环统计。只有 CLOSED 才算闭环——
     * VERIFIED（修好待验收）还不算，很多人把"修完"当"闭环"，结果验收时一堆问题。
     */
    public Map<String, Object> bugStats(Long id) {
        int total = count("SELECT COUNT(*) FROM rdm_bug WHERE requirement_id = ?", id);
        int closed = count("SELECT COUNT(*) FROM rdm_bug WHERE requirement_id = ? AND status = 'CLOSED'", id);
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("total", total);
        s.put("closed", closed);
        s.put("open", total - closed);
        s.put("rate", total == 0 ? null : Math.round(closed * 100.0 / total));
        s.put("bySeverity", jdbcTemplate.queryForList("""
                SELECT severity, COUNT(*) AS total,
                       SUM(CASE WHEN status = 'CLOSED' THEN 1 ELSE 0 END) AS closed
                FROM rdm_bug WHERE requirement_id = ? GROUP BY severity
                """, id));
        return s;
    }

    /* ==================== 评论 ==================== */

    public List<Map<String, Object>> comments(Long id) {
        return jdbcTemplate.queryForList("""
                SELECT c.*, u.user_realname AS create_name
                FROM rdm_requirement_comment c
                LEFT JOIN aoa_user u ON u.user_id = c.create_by
                WHERE c.requirement_id = ? ORDER BY c.comment_id DESC
                """, id);
    }

    /**
     * 发评论，顺带把 @ 到的人通知出去。
     * 只按真实姓名精确匹配——按昵称/拼音匹配会 @ 错人，比不 @ 更尴尬。
     */
    @Transactional(rollbackFor = Exception.class)
    public Long addComment(Long id, Long userId, Map<String, Object> p) {
        String content = p.get("content") == null ? null : String.valueOf(p.get("content")).trim();
        if (content == null || content.isBlank()) throw new BusinessException("评论内容不能为空");
        if (content.length() > 1000) throw new BusinessException("评论最多 1000 字");

        List<Long> atIds = new ArrayList<>();
        Matcher m = AT_PATTERN.matcher(content);
        while (m.find()) {
            Long at = userIdByName(m.group(1));
            if (at != null && !at.equals(userId) && !atIds.contains(at)) atIds.add(at);
        }
        jdbcTemplate.update("""
                INSERT INTO rdm_requirement_comment (requirement_id, content, at_user_ids, create_by)
                VALUES (?,?,?,?)
                """, id, content,
                atIds.isEmpty() ? null : atIds.stream().map(String::valueOf).collect(Collectors.joining(",")),
                userId);
        if (!atIds.isEmpty()) {
            Map<String, Object> req = jdbcTemplate.queryForMap(
                    "SELECT req_code, title FROM rdm_requirement WHERE requirement_id = ?", id);
            notify.send(userId, atIds, "【需求评论】" + str(req.get("title")),
                    "有人在需求 " + str(req.get("req_code")) + " 的评论里 @ 了你：" + content);
        }
        Long commentId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        logAction(id, "COMMENT", null, null, content, userId, atIds.isEmpty() ? null : "评论并 @ 了 " + atIds.size() + " 人");
        return commentId;
    }

    /* ==================== 批量操作 ==================== */

    /**
     * 批量操作。逐条走各自的校验与状态机，不是一条 UPDATE 批量改状态——
     * 批量最容易出的事就是绕过规则，所以批量里每条都要过一遍单条的所有门槛。
     * 成功的提交、失败的记原因，不做"一条失败全部回滚"。
     */
    public Map<String, Object> batch(List<Long> ids, String action, Map<String, Object> p, Long userId) {
        if (ids == null || ids.isEmpty()) throw new BusinessException("请先选择需求");
        if (ids.size() > 200) throw new BusinessException("一次最多处理 200 条");
        List<Map<String, Object>> errors = new ArrayList<>();
        int ok = 0;
        SILENT.set(true);
        try {
            for (Long id : ids) {
                String code = null;
                try {
                    code = jdbcTemplate.queryForObject(
                            "SELECT req_code FROM rdm_requirement WHERE requirement_id = ?", String.class, id);
                    switch (action) {
                        case "ASSIGN" -> {
                            Long ownerId = lng(p.get("ownerId"));
                            if (ownerId == null) throw new BusinessException("未指定负责人");
                            batchUpdate(id, userId, "owner_id", ownerId);
                        }
                        case "PRIORITY" -> {
                            String priority = p.get("priority") == null ? null : String.valueOf(p.get("priority"));
                            if (priority == null || priority.isBlank()) throw new BusinessException("未指定优先级");
                            batchUpdate(id, userId, "priority", priority);
                        }
                        case "submitReview" -> submitReview(id, userId);
                        case "startDev" -> startDev(id, userId);
                        case "submitTest" -> submitTest(id, userId, p);
                        default -> throw new BusinessException("不支持的批量操作：" + action);
                    }
                    ok++;
                } catch (Exception e) {
                    errors.add(Map.of("requirementId", id, "reqCode", code == null ? "" : code,
                            "reason", e.getMessage() == null ? "处理失败" : e.getMessage()));
                }
            }
        } finally {
            // 一定要清：线程池会复用线程，残留静默标记会让后续单条操作也不发通知
            SILENT.remove();
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", ok);
        res.put("fail", errors.size());
        res.put("errors", errors);
        return res;
    }

    /**
     * 批量改字段：终态需求不允许被批量动，逐条留痕。
     * 不加事务注解——它只被 batch 内部调用，同类调用本来就不走代理，
     * 单条 UPDATE 自身原子，加了反而是假的。
     */
    private void batchUpdate(Long id, Long userId, String column, Object value) {
        Map<String, Object> req = requireRow(id);
        if (isFrozen(str(req.get("status")))) throw new BusinessException("已完成/已关闭的需求不可直接修改，请走变更流程");
        jdbcTemplate.update("UPDATE rdm_requirement SET " + column + " = ? WHERE requirement_id = ?", value, id);
        String field = "owner_id".equals(column) ? "ownerId" : "priority";
        logChange(id, userId, field, str(req.get(column)), str(value), "批量操作");
    }

    /* ==================== 父子需求 ==================== */

    /** 子需求列表（父需求看拆分出来的活儿） */
    public List<Map<String, Object>> children(Long id) {
        return jdbcTemplate.queryForList("""
                SELECT r.requirement_id, r.req_code, r.title, r.status, r.priority, r.owner_id, r.plan_finish,
                       u.user_realname AS owner_name,
                       (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id = r.requirement_id) AS task_count,
                       (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id = r.requirement_id
                            AND t.status = 'DONE') AS task_done
                FROM rdm_requirement r
                LEFT JOIN aoa_user u ON u.user_id = r.owner_id
                WHERE r.parent_id = ?
                ORDER BY FIELD(r.status,'DEV','TESTING','ACCEPTING','REVIEWING','APPROVED','DRAFT','DONE','REJECTED','CLOSED'), r.requirement_id
                """, id);
    }

    /** 父需求简要信息（子需求详情页要能回到父需求） */
    private Map<String, Object> parentBrief(Long parentId) {
        if (parentId == null) return null;
        try {
            return jdbcTemplate.queryForMap(
                    "SELECT requirement_id, req_code, title, status FROM rdm_requirement WHERE requirement_id = ?", parentId);
        } catch (Exception e) {
            return null;
        }
    }

    /** 父需求进度：子需求完成了几个 */
    public Map<String, Object> childrenStats(Long id) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("total", count("SELECT COUNT(*) FROM rdm_requirement WHERE parent_id = ?", id));
        s.put("done", count("SELECT COUNT(*) FROM rdm_requirement WHERE parent_id = ? AND status = 'DONE'", id));
        return s;
    }

    /**
     * 把父需求拆成子需求。只允许两层，再往下就变成任务了——
     * 需求拆到第三层基本没人看得懂，任务才是那个粒度。
     */
    @Transactional(rollbackFor = Exception.class)
    public Long createChild(Long parentId, Map<String, Object> p, Long userId) {
        Map<String, Object> parent = requireRow(parentId);
        if (lng(parent.get("parent_id")) != null) throw new BusinessException("子需求不能再拆分，再往下请用任务");
        if (isFrozen(str(parent.get("status")))) throw new BusinessException("已完成/已关闭的需求不能再拆分，请走变更流程");
        String reqCode = code.next("rdm_requirement", "req_code", "REQ", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_requirement (req_code, project_id, iteration_id, title, req_type, priority, source,
                        status, owner_id, plan_finish, description, criteria, create_by, parent_id)
                VALUES (?,?,?,?,?,?,?, 'DRAFT',?,?,?,?,?,?)
                """,
                reqCode, lng(parent.get("project_id")),
                p.get("iterationId") == null ? lng(parent.get("iteration_id")) : lng(p.get("iterationId")),
                str(p.get("title")),
                str(p.get("reqType")) == null ? "FUNC" : str(p.get("reqType")),
                str(p.get("priority")) == null ? "MEDIUM" : str(p.get("priority")),
                str(p.get("source")) == null ? "INTERNAL" : str(p.get("source")),
                lng(p.get("ownerId")), str(p.get("planFinish")),
                RdmHtml.sanitize(str(p.get("description"))), RdmHtml.sanitize(str(p.get("criteria"))),
                userId, parentId);
        Long childId = jdbcTemplate.queryForObject(
                "SELECT requirement_id FROM rdm_requirement WHERE req_code = ?", Long.class, reqCode);
        logCreate(childId, userId, str(p.get("title")));
        logAction(parentId, "SPLIT", null, null, str(p.get("title")), userId, "拆出子需求");
        return childId;
    }

    /** 看板：按状态分列，卡片带进展，最多 300 条防止一次拉爆 */
    public Map<String, Object> board(String scope, Long projectId, String keyword, Long userId) {
        List<Map<String, Object>> rows = page(scope, projectId, null, keyword, userId, 1, 300);
        List<Map<String, Object>> columns = new ArrayList<>();
        for (String code : BOARD_COLUMNS) {
            boolean other = "OTHER".equals(code);
            List<Map<String, Object>> items = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                String st = str(r.get("status"));
                if (other ? OTHER_STATUS.contains(st) : code.equals(st)) items.add(r);
            }
            Map<String, Object> col = new LinkedHashMap<>();
            col.put("code", code);
            col.put("name", BOARD_NAME.getOrDefault(code, code));
            col.put("items", items);
            columns.add(col);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("columns", columns);
        res.put("total", rows.size());
        return res;
    }

    /* ==================== 状态机 ==================== */

    /**
     * 提交评审：创建评审单 → 启动 rdm_req_review 流程（产品负责人 → 技术负责人）。
     * 评审人由流程引擎按项目成员角色解析，不允许“直接通过”。
     */
    /**
     * 注意：这里不开启事务。单据 INSERT 必须先提交，流程服务才能 UPDATE 同一行
     * （否则流程侧会卡在本事务的行锁上，直到 Communications link failure）。
     */
    public Map<String, Object> submitReview(Long id, Long userId) {
        Map<String, Object> req = requireRow(id);
        String status = str(req.get("status"));
        if (!"DRAFT".equals(status) && !"REJECTED".equals(status)) {
            throw new BusinessException("仅草稿或已驳回的需求可以提交评审，当前状态：" + status);
        }
        int round = req.get("review_round") == null ? 0 : ((Number) req.get("review_round")).intValue();
        round += 1;

        Long projectId = lng(req.get("project_id"));
        String title = str(req.get("title"));
        Long bizId = createBizForm(userId, req);
        Map<String, Object> startResult;
        try {
            startResult = startReviewProcess(bizId, req, userId, projectId);
        } catch (Exception e) {
            // 流程未起来，撤掉已建的单据，避免留下孤儿评审单
            jdbcTemplate.update("DELETE FROM aoa_biz_form WHERE biz_id = ?", bizId);
            throw e;
        }
        Long processId = lng(startResult.get("processId"));

        // 登记两位评审人（产品负责人 / 技术负责人），结论与意见由对账与详情页审批回写
        Long productOwner = resolveProjectUser(projectId, "PRODUCT_OWNER");
        Long techLead = resolveProjectUser(projectId, "TECH_LEAD");
        saveReviewer(id, round, productOwner, "PRODUCT_OWNER", processId);
        saveReviewer(id, round, techLead, "TECH_LEAD", processId);

        jdbcTemplate.update("UPDATE rdm_requirement SET status = 'REVIEWING', review_round = ?, review_process_id = ? WHERE requirement_id = ?",
                round, processId, id);
        logAction(id, "REVIEW", "status", status, "REVIEWING", userId, "提交评审，第 " + round + " 轮");
        notifyUsers(req, List.of(productOwner, techLead), userId, "待评审：" + str(req.get("title")),
                "申请人 " + userName(userId) + " 提交了需求评审（第 " + round + " 轮），请在需求详情页或流程中心「待我审批」处理。");
        return Map.of("requirementId", id, "processId", processId, "round", round);
    }

    /**
     * 评审（详情页入口）：先落流程审批，再按本轮结论推进需求状态。
     */
    @Transactional(rollbackFor = Exception.class)
    public void review(Long id, Long userId, boolean pass, String comment) {
        Map<String, Object> req = requireRow(id);
        if (!"REVIEWING".equals(str(req.get("status")))) throw new BusinessException("需求不在评审中，无法评审");
        Integer round = req.get("review_round") == null ? 1 : ((Number) req.get("review_round")).intValue();
        Long processId = lng(req.get("review_process_id"));

        // 只取本轮本人尚未评审的记录：同一人兼任产品负责人与技术负责人时，两个节点要分别审
        Map<String, Object> mine = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_requirement_review WHERE requirement_id = ? AND round = ? AND reviewer_id = ? AND status = 'PENDING' ORDER BY review_id",
                id, round, userId).stream().findFirst().orElse(null);
        if (mine == null) throw new BusinessException("你不是本轮评审人，或本轮你已评审完毕");

        if (processId != null) {
            // 先推进流程再落业务状态：流程失败则整个评审失败，避免两头不一致
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("result", pass ? "pass" : "reject");
            params.put("advice", comment == null ? "" : comment);
            R<Void> r = processClient.reviewProcessAs(userId, processId, params);
            if (r == null || r.getCode() == null || r.getCode() != 200) {
                throw new BusinessException("流程审批失败" + (r == null ? "" : "：" + r.getMsg()));
            }
        }

        jdbcTemplate.update("UPDATE rdm_requirement_review SET status = ?, comment = ?, review_time = NOW() WHERE review_id = ?",
                pass ? "PASS" : "REJECT", comment, lng(mine.get("review_id")));

        if (!pass) {
            rejectByReview(id, userId, comment);
            notifyUsers(req, List.of(lng(req.get("create_by")), lng(req.get("owner_id"))), userId,
                    "评审驳回：" + str(req.get("title")),
                    userName(userId) + " 驳回了需求评审，原因：" + comment + "。请修改后重新提交评审。");
            return;
        }
        Integer pending = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_requirement_review WHERE requirement_id = ? AND round = ? AND status = 'PENDING'",
                Integer.class, id, round);
        if (pending != null && pending == 0) {
            jdbcTemplate.update("UPDATE rdm_requirement SET status = 'APPROVED', stage = 'PLANNED' WHERE requirement_id = ?", id);
            logAction(id, "REVIEW", "status", "REVIEWING", "APPROVED", userId, "本轮评审全部通过");
            notifyUsers(req, List.of(lng(req.get("create_by")), lng(req.get("owner_id"))), userId,
                    "评审通过：" + str(req.get("title")),
                    "本轮评审全部通过，需求已批准，可开始排期与开发。最后评审意见：" + comment);
        } else {
            logAction(id, "REVIEW", null, null, null, userId, "评审通过，等待其余评审人：" + comment);
        }
    }

    /** 开始开发 */
    @Transactional(rollbackFor = Exception.class)
    public void startDev(Long id, Long userId) {
        Map<String, Object> req = requireRow(id);
        requireStatus(req, "APPROVED", "仅已批准的需求可以开始开发");
        if (req.get("owner_id") == null) throw new BusinessException("请先指定负责人再开始开发");
        jdbcTemplate.update("UPDATE rdm_requirement SET status = 'DEV', stage = 'DEVELOPING' WHERE requirement_id = ?", id);
        logAction(id, "UPDATE", "status", "APPROVED", "DEV", userId, "开始开发");
        logStage(id, "DEV", userId);
        notifyUsers(req, List.of(lng(req.get("create_by"))), userId, "开始开发：" + str(req.get("title")),
                "需求已进入开发，负责人 " + userName(lng(req.get("owner_id"))) + "。");
    }

    /**
     * 提交测试：必须有用例。可选新建测试计划，用例自动回挂需求。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> submitTest(Long id, Long userId, Map<String, Object> p) {
        Map<String, Object> req = requireRow(id);
        requireStatus(req, "DEV", "仅开发中的需求可以提交测试");
        Long testerId = lng(p.get("testerId"));
        if (testerId == null) throw new BusinessException("请指定测试负责人");

        List<Long> caseIds = parseIds(p.get("caseIds"));
        if (!caseIds.isEmpty()) {
            for (Long caseId : caseIds) {
                jdbcTemplate.update("UPDATE rdm_test_case SET requirement_id = ? WHERE case_id = ?", id, caseId);
            }
        }
        int caseCount = count("SELECT COUNT(*) FROM rdm_test_case WHERE requirement_id = ?", id);
        if (caseCount == 0) {
            throw new BusinessException("该需求还没有测试用例，请先编写用例再提测");
        }

        Long planId = lng(p.get("planId"));
        if (planId == null) {
            String planName = p.get("planName") == null
                    ? str(req.get("req_code")) + " " + str(req.get("title")) + " 测试计划"
                    : str(p.get("planName"));
            jdbcTemplate.update("""
                    INSERT INTO rdm_test_plan (project_id, iteration_id, plan_name, owner_id, start_date, end_date, status, remark, create_by)
                    VALUES (?,?,?,?,CURDATE(),?, 'RUNNING', ?, ?)
                    """, lng(req.get("project_id")), lng(req.get("iteration_id")), planName, testerId,
                    str(p.get("expectFinish")), str(p.get("remark")), userId);
            planId = jdbcTemplate.queryForObject(
                    "SELECT plan_id FROM rdm_test_plan WHERE plan_name = ? ORDER BY plan_id DESC LIMIT 1", Long.class, planName);
            List<Long> linked = caseIds.isEmpty()
                    ? jdbcTemplate.queryForList("SELECT case_id FROM rdm_test_case WHERE requirement_id = ?", Long.class, id)
                    : caseIds;
            int sort = 1;
            for (Long caseId : linked) {
                jdbcTemplate.update("INSERT INTO rdm_test_plan_case (plan_id, case_id, sort_no) VALUES (?,?,?)", planId, caseId, sort++);
            }
        }

        jdbcTemplate.update("UPDATE rdm_requirement SET status = 'TESTING', stage = 'TESTING', tester_id = ?, test_plan_id = ? WHERE requirement_id = ?",
                testerId, planId, id);
        logAction(id, "TEST", "status", "DEV", "TESTING", userId,
                "提测：" + caseCount + " 条用例，测试负责人 " + testerId + "，" + str(p.get("remark")));
        logStage(id, "TESTING", userId);
        notifyUsers(req, List.of(testerId, lng(req.get("owner_id"))), userId, "待测试：" + str(req.get("title")),
                userName(userId) + " 提交了测试，" + caseCount + " 条用例已纳入测试计划 #" + planId + "。说明：" + str(p.get("remark")));
        return Map.of("planId", planId, "caseCount", caseCount);
    }

    /**
     * 测试结果：通过转待验收，不通过打回开发。
     * 严格口径——用例必须全部执行且全部通过才允许「测试通过」。
     */
    @Transactional(rollbackFor = Exception.class)
    public void testResult(Long id, Long userId, boolean pass, String remark) {
        Map<String, Object> req = requireRow(id);
        requireStatus(req, "TESTING", "需求不在测试中");
        if (pass) {
            List<Map<String, Object>> execs = caseExecs(id);
            if (execs.isEmpty()) {
                throw new BusinessException("该需求没有关联测试用例，无法测试通过");
            }
            long unexec = execs.stream().filter(r -> r.get("result") == null).count();
            long notPass = execs.stream().filter(r -> r.get("result") != null
                    && !"PASS".equals(str(r.get("result")))).count();
            if (unexec > 0 || notPass > 0) {
                throw new BusinessException(String.format(
                        "还有 %d 条用例未执行、%d 条未通过，不能测试通过。请先到「测试管理」执行完本需求的用例。",
                        unexec, notPass));
            }
            jdbcTemplate.update("UPDATE rdm_requirement SET status = 'ACCEPTING', stage = 'ACCEPTING', test_pass_at = NOW() WHERE requirement_id = ?", id);
            logAction(id, "TEST", "status", "TESTING", "ACCEPTING", userId, "测试通过：" + remark);
            notifyUsers(req, List.of(lng(req.get("create_by")), lng(req.get("owner_id"))), userId,
                    "测试通过，待验收：" + str(req.get("title")),
                    userName(userId) + " 完成测试，全部用例通过，请提出人验收。"
                            + (remark == null || remark.isBlank() ? "" : "备注：" + remark));
        } else {
            jdbcTemplate.update("UPDATE rdm_requirement SET status = 'DEV', stage = 'DEVELOPING' WHERE requirement_id = ?", id);
            logAction(id, "TEST", "status", "TESTING", "DEV", userId, "测试不通过，打回开发：" + remark);
            logStage(id, "DEV", userId);
            notifyUsers(req, List.of(lng(req.get("owner_id"))), userId, "测试打回：" + str(req.get("title")),
                    userName(userId) + " 判定测试不通过，需求已打回开发。原因：" + remark);
        }
    }

    /**
     * 验收：通过置 DONE，不通过打回开发。
     *
     * @param fileIds 验收附件（category=ACCEPT）
     * @param force   存在未关闭缺陷时仍强制验收（前端二次确认后置 true）
     */
    @Transactional(rollbackFor = Exception.class)
    public void accept(Long id, Long userId, boolean pass, String remark, List<Long> fileIds, boolean force) {
        Map<String, Object> req = requireRow(id);
        requireStatus(req, "ACCEPTING", "需求不在待验收状态");
        if (pass) {
            int bugOpen = count("SELECT COUNT(*) FROM rdm_bug WHERE requirement_id = ? AND status NOT IN ('CLOSED','VERIFIED')", id);
            if (bugOpen > 0 && !force) {
                throw new BusinessException("该需求还有 " + bugOpen + " 个缺陷未关闭，请先关闭缺陷；确认遗留可接受的再强制验收");
            }
            jdbcTemplate.update("UPDATE rdm_requirement SET status = 'DONE', stage = 'RELEASED', accept_by = ?, accept_time = NOW() WHERE requirement_id = ?",
                    userId, id);
            for (Long fileId : fileIds) {
                jdbcTemplate.update("INSERT IGNORE INTO rdm_requirement_file (requirement_id, file_id, file_name, category, upload_by) VALUES (?,?,?,'ACCEPT',?)",
                        id, fileId, fileName(fileId), userId);
            }
            if (!fileIds.isEmpty()) {
                jdbcTemplate.update("UPDATE rdm_requirement SET attachment_count = (SELECT COUNT(*) FROM rdm_requirement_file WHERE requirement_id = ?) WHERE requirement_id = ?", id, id);
                logAction(id, "FILE", "attachment", null, fileIds.size() + " 个验收附件", userId, "上传验收附件");
            }
            logAction(id, "ACCEPT", "status", "ACCEPTING", "DONE", userId,
                    "验收通过：" + remark + (bugOpen > 0 ? "（遗留未关闭缺陷 " + bugOpen + " 个，强制验收）" : ""));
            logStage(id, "DONE", userId);
            notifyUsers(req, List.of(lng(req.get("create_by")), lng(req.get("owner_id")), lng(req.get("tester_id"))), userId,
                    "验收通过：" + str(req.get("title")),
                    userName(userId) + " 已验收通过，需求完成。" + (remark == null || remark.isBlank() ? "" : "结论：" + remark));
        } else {
            jdbcTemplate.update("UPDATE rdm_requirement SET status = 'DEV', stage = 'DEVELOPING' WHERE requirement_id = ?", id);
            logAction(id, "ACCEPT", "status", "ACCEPTING", "DEV", userId, "验收不通过，打回开发：" + remark);
            notifyUsers(req, List.of(lng(req.get("owner_id")), lng(req.get("tester_id"))), userId,
                    "验收打回：" + str(req.get("title")),
                    userName(userId) + " 验收不通过，需求已打回开发。原因：" + remark);
        }
    }

    /** 关闭（不实现），需填原因 */
    @Transactional(rollbackFor = Exception.class)
    public void close(Long id, Long userId, String reason) {
        Map<String, Object> req = requireRow(id);
        String status = str(req.get("status"));
        if ("DONE".equals(status) || "CLOSED".equals(status)) throw new BusinessException("已完成/已关闭的需求无需再关闭");
        jdbcTemplate.update("UPDATE rdm_requirement SET status = 'CLOSED', close_reason = ? WHERE requirement_id = ?",
                reason == null ? "CANCEL" : reason, id);
        logAction(id, "CLOSE", "status", status, "CLOSED", userId, "关闭原因：" + reason);
        notifyUsers(req, List.of(lng(req.get("create_by")), lng(req.get("owner_id"))), userId,
                "需求关闭：" + str(req.get("title")),
                userName(userId) + " 关闭了该需求，原因：" + closeReasonLabel(reason));
    }

    /* ==================== 附件 ==================== */

    public List<Map<String, Object>> files(Long id) {
        return jdbcTemplate.queryForList("""
                SELECT f.*, l.file_name AS origin_name, l.file_size, l.file_type, l.file_path
                FROM rdm_requirement_file f
                LEFT JOIN aoa_file_list l ON l.file_id = f.file_id
                WHERE f.requirement_id = ? ORDER BY f.id
                """, id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void addFile(Long id, Long fileId, String fileName, String category, Long userId) {
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_requirement_file WHERE requirement_id = ? AND file_id = ?", Integer.class, id, fileId);
        if (exists != null && exists > 0) throw new BusinessException("该附件已关联该需求");
        jdbcTemplate.update("INSERT INTO rdm_requirement_file (requirement_id, file_id, file_name, category, upload_by) VALUES (?,?,?,?,?)",
                id, fileId, fileName, category == null ? "DOC" : category, userId);
        jdbcTemplate.update("UPDATE rdm_requirement SET attachment_count = (SELECT COUNT(*) FROM rdm_requirement_file WHERE requirement_id = ?) WHERE requirement_id = ?", id, id);
        logAction(id, "FILE", "attachment", null, fileName, userId, "上传附件：" + (category == null ? "DOC" : category));
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeFile(Long id, Long fileId, Long userId) {
        jdbcTemplate.update("DELETE FROM rdm_requirement_file WHERE requirement_id = ? AND file_id = ?", id, fileId);
        jdbcTemplate.update("UPDATE rdm_requirement SET attachment_count = (SELECT COUNT(*) FROM rdm_requirement_file WHERE requirement_id = ?) WHERE requirement_id = ?", id, id);
        logAction(id, "FILE", "attachment", String.valueOf(fileId), null, userId, "移除附件");
    }

    /* ==================== 日志 ==================== */

    public List<Map<String, Object>> logs(Long id, int limit) {
        return jdbcTemplate.queryForList("""
                SELECT l.*, l.biz_id AS requirement_id, l.field_name AS field, l.content AS remark,
                       u.user_realname AS operator_name
                FROM rdm_biz_log l LEFT JOIN aoa_user u ON u.user_id = l.operator_id
                WHERE l.biz_type = 'REQUIREMENT' AND l.log_type = 'OPERATE' AND l.biz_id = ?
                ORDER BY l.log_id DESC LIMIT ?
                """, id, limit);
    }

    /** 创建需求留痕 */
    public void logCreate(Long id, Long userId, String title) {
        logAction(id, "CREATE", null, null, title, userId, "创建需求");
    }

    /** 变更单生效留痕：把改动的每个字段单独记一条 */
    public void logChange(Long id, Long userId, String field, String oldValue, String newValue, String remark) {
        logAction(id, "CHANGE", field, oldValue, newValue, userId, remark);
    }

    /** 记录一次字段变更（含 diff） */
    public void logUpdate(Long id, Long userId, Map<String, Object> oldRow, Map<String, Object> params, List<String> fields) {
        for (String f : fields) {
            Object nv = params.get(f);
            if (nv == null) continue;
            Object ov = oldRow.get(toColumn(f));
            String ns = nv == null ? null : String.valueOf(nv);
            String os = ov == null ? null : String.valueOf(ov);
            if (ns != null && ns.equals(os)) continue;
            logAction(id, "UPDATE", f, os, ns, userId, null);
        }
    }

    /** 状态决定哪些字段还能改：终态只读、评审中只允许改附件 */
    public List<String> editableFields(String status) {
        return switch (status == null ? "" : status) {
            case "DRAFT", "REJECTED" -> List.of("title", "reqType", "priority", "source", "ownerId",
                    "iterationId", "planFinish", "description", "criteria", "projectId");
            case "APPROVED" -> List.of("ownerId", "iterationId", "planFinish");
            case "DEV", "TESTING" -> List.of("planFinish", "criteria", "ownerId");
            case "REVIEWING", "ACCEPTING" -> List.of();
            default -> List.of();
        };
    }

    public boolean isFrozen(String status) {
        return FROZEN.contains(status);
    }

    /* ==================== 流程对账回调 ==================== */

    /** 流程终审通过（由 RdmApprovalService 对账调用） */
    @Transactional(rollbackFor = Exception.class)
    public void onReviewApproved(Long requirementId) {
        try {
            Map<String, Object> req = jdbcTemplate.queryForMap("SELECT * FROM rdm_requirement WHERE requirement_id = ?", requirementId);
            if (!"REVIEWING".equals(str(req.get("status")))) return;
            syncReviewComments(requirementId);
            jdbcTemplate.update("UPDATE rdm_requirement SET status = 'APPROVED', stage = 'PLANNED' WHERE requirement_id = ?", requirementId);
            logAction(requirementId, "REVIEW", "status", "REVIEWING", "APPROVED", null, "流程终审通过");
        } catch (Exception e) {
            log.warn("需求评审通过同步失败 requirementId={} : {}", requirementId, e.getMessage());
        }
    }

    /** 流程驳回（由 RdmApprovalService 对账调用） */
    @Transactional(rollbackFor = Exception.class)
    public void onReviewRejected(Long requirementId) {
        try {
            Map<String, Object> req = jdbcTemplate.queryForMap("SELECT * FROM rdm_requirement WHERE requirement_id = ?", requirementId);
            if (!"REVIEWING".equals(str(req.get("status")))) return;
            syncReviewComments(requirementId);
            jdbcTemplate.update("UPDATE rdm_requirement SET status = 'REJECTED' WHERE requirement_id = ?", requirementId);
            logAction(requirementId, "REVIEW", "status", "REVIEWING", "REJECTED", null, "流程评审驳回");
        } catch (Exception e) {
            log.warn("需求评审驳回同步失败 requirementId={} : {}", requirementId, e.getMessage());
        }
    }

    /** 把流程任务的审批意见回写到评审记录（流程中心审批时的留痕） */
    private void syncReviewComments(Long requirementId) {
        try {
            Long processId = jdbcTemplate.queryForObject(
                    "SELECT review_process_id FROM rdm_requirement WHERE requirement_id = ?", Long.class, requirementId);
            if (processId == null) return;
            List<Map<String, Object>> tasks = jdbcTemplate.queryForList(
                    "SELECT assignee_id, result, advice, finish_time FROM aoa_process_task WHERE process_id = ? AND status <> 'PENDING'", processId);
            for (Map<String, Object> t : tasks) {
                Long reviewer = lng(t.get("assignee_id"));
                if (reviewer == null) continue;
                String result = "REJECT".equalsIgnoreCase(str(t.get("result"))) || "reject".equals(str(t.get("result")))
                        ? "REJECT" : "PASS";
                jdbcTemplate.update("""
                        UPDATE rdm_requirement_review SET status = ?, comment = IFNULL(?, comment), review_time = IFNULL(?, NOW())
                        WHERE requirement_id = ? AND reviewer_id = ? AND status = 'PENDING'
                        """, result, str(t.get("advice")), t.get("finish_time"), requirementId, reviewer);
            }
        } catch (Exception e) {
            log.warn("同步评审意见失败 requirementId={} : {}", requirementId, e.getMessage());
        }
    }

    private void rejectByReview(Long requirementId, Long userId, String comment) {
        jdbcTemplate.update("UPDATE rdm_requirement SET status = 'REJECTED' WHERE requirement_id = ?", requirementId);
        logAction(requirementId, "REVIEW", "status", "REVIEWING", "REJECTED", userId, "评审驳回：" + comment);
    }

    /* ==================== 工具 ==================== */

    private Map<String, Object> requireRow(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT * FROM rdm_requirement WHERE requirement_id = ?", id);
        if (rows.isEmpty()) throw new BusinessException("需求不存在：" + id);
        return rows.get(0);
    }

    private void requireStatus(Map<String, Object> req, String expect, String msg) {
        if (!expect.equals(str(req.get("status")))) throw new BusinessException(msg + "，当前状态：" + req.get("status"));
    }

    /** 调用流程中心启动评审流程（单据已提交，流程侧可安全回写） */
    private Map<String, Object> startReviewProcess(Long bizId, Map<String, Object> req, Long userId, Long projectId) {
        Map<String, Object> startParams = new LinkedHashMap<>();
        startParams.put("bizType", BIZ_TYPE);
        startParams.put("bizId", bizId);
        startParams.put("projectId", projectId);
        startParams.put("userId", userId);
        startParams.put("title", str(req.get("req_code")) + " " + str(req.get("title")) + " 需求评审");
        startParams.put("amount", BigDecimal.ZERO);
        startParams.put("formData", Map.of(
                "requirementId", req.get("requirement_id"),
                "reqCode", str(req.get("req_code")),
                "title", str(req.get("title"))));
        R<Map<String, Object>> r = processClient.startBizProcess(startParams);
        if (r == null || r.getData() == null) {
            throw new BusinessException("发起需求评审流程失败" + (r == null ? "" : "：" + r.getMsg()));
        }
        return r.getData();
    }

    private Long createBizForm(Long userId, Map<String, Object> req) {
        String bizCode = code.next("aoa_biz_form", "biz_code", "RVR", false);
        jdbcTemplate.update("""
                INSERT INTO aoa_biz_form (biz_type, biz_code, title, amount, status, project_id, applicant_id, dept_id, form_data, version, create_by)
                VALUES (?,?,?,0,'APPROVING',?,?,(SELECT dept_id FROM aoa_user WHERE user_id = ?),?,0,?)
                """, BIZ_TYPE, bizCode,
                str(req.get("req_code")) + " " + str(req.get("title")) + " 需求评审",
                lng(req.get("project_id")), userId, userId,
                JSON.toJSONString(Map.of("requirementId", req.get("requirement_id"),
                        "reqCode", str(req.get("req_code")), "title", str(req.get("title")))), userId);
        return jdbcTemplate.queryForObject("SELECT biz_id FROM aoa_biz_form WHERE biz_code = ?", Long.class, bizCode);
    }

    private void saveReviewer(Long requirementId, int round, Long reviewerId, String role, Long processId) {
        if (reviewerId == null) {
            log.warn("需求 {} 未解析到 {} 评审人，跳过登记", requirementId, role);
            return;
        }
        jdbcTemplate.update("""
                INSERT INTO rdm_requirement_review (requirement_id, round, reviewer_id, reviewer_role, status, process_id)
                VALUES (?,?,?,?, 'PENDING', ?)
                """, requirementId, round, reviewerId, role, processId);
    }

    /** 与流程引擎同口径解析项目角色（用于登记评审人） */
    private Long resolveProjectUser(Long projectId, String role) {
        if (projectId == null) return null;
        try {
            if ("PRODUCT_OWNER".equals(role)) {
                Long owner = queryLong("SELECT product_owner_id FROM rdm_project WHERE project_id = ?", projectId);
                return owner != null ? owner : queryLong("SELECT user_id FROM rdm_project_member WHERE project_id = ? " +
                        "AND role_code = 'PRODUCT_OWNER' AND status = 1 ORDER BY member_id LIMIT 1", projectId);
            }
            Long tech = queryLong("SELECT user_id FROM rdm_project_member WHERE project_id = ? " +
                    "AND role_code = 'TECH_LEAD' AND status = 1 ORDER BY member_id LIMIT 1", projectId);
            if (tech != null) return tech;
            Long chief = queryLong("SELECT user_id FROM rdm_project_member WHERE project_id = ? " +
                    "AND role_code = 'CHIEF_ENGINEER' AND status = 1 ORDER BY member_id LIMIT 1", projectId);
            if (chief != null) return chief;
            Long manager = queryLong("SELECT manager_user_id FROM rdm_project WHERE project_id = ?", projectId);
            if (manager != null) return manager;
            List<Long> directors = jdbcTemplate.queryForList(
                    "SELECT ur.user_id FROM aoa_user_role ur JOIN aoa_role_ r ON r.role_id = ur.role_id " +
                            "WHERE r.role_code = 'RD_DIRECTOR' ORDER BY ur.user_id LIMIT 1", Long.class);
            return directors.isEmpty() ? null : directors.get(0);
        } catch (Exception e) {
            log.warn("解析项目角色失败 projectId={} role={} : {}", projectId, role, e.getMessage());
            return null;
        }
    }

    /** 需求相关站内信（统一拼上需求编号/标题与入口链接） */
    private void notifyUsers(Map<String, Object> req, List<Long> to, Long from, String title, String content) {
        if (Boolean.TRUE.equals(SILENT.get())) {
            // 批量操作：一批 10 条需求会给评审人发 20 条通知，等于把人淹了
            log.debug("批量操作中，跳过通知：{}", title);
            return;
        }
        notify.send(from, to, "【需求】" + title, String.format("需求：%s %s%n%s%n入口：/rdm/requirement",
                str(req.get("req_code")), str(req.get("title")), content));
    }

    private String userName(Long userId) {
        if (userId == null) return "系统";
        String name = queryLong0("SELECT user_realname FROM aoa_user WHERE user_id = ?", userId);
        return name == null ? "用户" + userId : name;
    }

    /** 按真实姓名找用户：@ 提醒只认姓名精确匹配，宁可漏 @ 也不能 @ 错人 */
    private Long userIdByName(String name) {
        if (name == null || name.isBlank()) return null;
        return queryLong("SELECT user_id FROM aoa_user WHERE user_realname = ? LIMIT 1", name);
    }

    private String fileName(Long fileId) {
        String name = queryLong0("SELECT file_name FROM aoa_file_list WHERE file_id = ?", fileId);
        return name == null ? "附件" + fileId : name;
    }

    private String closeReasonLabel(String reason) {
        if (reason == null) return "已取消";
        return switch (reason) {
            case "DUPLICATE" -> "重复需求";
            case "POSTPONE" -> "延期处理";
            case "NOT_DO" -> "不予实现";
            default -> "已取消";
        };
    }

    /** 查询单个字符串，无结果返回 null */
    private String queryLong0(String sql, Object... args) {
        try {
            return jdbcTemplate.queryForObject(sql, String.class, args);
        } catch (Exception e) {
            return null;
        }
    }

    private void logAction(Long id, String action, String field, String oldValue, String newValue, Long userId, String remark) {
        jdbcTemplate.update("""
                INSERT INTO rdm_biz_log (biz_type, biz_id, log_type, action, field_name, old_value, new_value, operator_id, content)
                VALUES ('REQUIREMENT',?,'OPERATE',?,?,?,?,?,?)
                """, id, action, field, oldValue, newValue, userId, remark);
    }

    private void logStage(Long id, String toStatus, Long userId) {
        try {
            String from = jdbcTemplate.queryForObject(
                    "SELECT to_status FROM rdm_biz_log WHERE biz_type = 'REQUIREMENT' AND log_type = 'STAGE' AND biz_id = ? "
                            + "ORDER BY create_time DESC, log_id DESC LIMIT 1",
                    String.class, id);
            if (toStatus.equals(from)) return;
            jdbcTemplate.update("INSERT INTO rdm_biz_log (biz_type, biz_id, log_type, action, from_status, to_status, create_time, operator_id) "
                            + "VALUES ('REQUIREMENT',?,'STAGE','STAGE_CHANGE',?,?,NOW(),?)",
                    id, from, toStatus, userId);
        } catch (Exception e) {
            log.warn("记录需求状态流水失败 requirementId={} : {}", id, e.getMessage());
        }
    }

    /** 各种聚合子查询的结果转成 int，NULL 当 0 */
    private int num(Object o) {
        if (o == null) return 0;
        if (o instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private int count(String sql, Object... args) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private Long queryLong(String sql, Object... args) {
        try {
            return jdbcTemplate.queryForObject(sql, Long.class, args);
        } catch (Exception e) {
            return null;
        }
    }

    private List<Long> parseIds(Object raw) {
        if (raw == null) return List.of();
        List<Long> ids = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                Long v = lng(o);
                if (v != null) ids.add(v);
            }
        } else if (raw instanceof String s && !s.isBlank()) {
            for (String part : s.split(",")) {
                Long v = lng(part.trim());
                if (v != null) ids.add(v);
            }
        } else {
            Long v = lng(raw);
            if (v != null) ids.add(v);
        }
        return ids;
    }

    /** 驼峰字段 → 表列名 */
    private String toColumn(String field) {
        StringBuilder sb = new StringBuilder();
        for (char c : field.toCharArray()) {
            if (Character.isUpperCase(c)) sb.append('_').append(Character.toLowerCase(c));
            else sb.append(c);
        }
        return sb.toString();
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private Long lng(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        String s = String.valueOf(o).trim();
        if (s.isEmpty()) return null;
        try {
            return Long.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Date now() {
        return new Date();
    }
}
