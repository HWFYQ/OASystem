package com.oacloud.system.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.api.mail.MailClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.service.AutomationRuleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 自动化规则实现。
 *
 * <p>规则 = 触发条件（trigger）+ 动作（action）。定时器每 5 分钟扫描一次启用中的规则，
 * 命中对象按 {@code target_key} 去重，冷却期内不会重复打扰同一个人。</p>
 *
 * <p>动作失败只记日志并继续处理下一条，不让一条脏数据中断整轮扫描。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutomationRuleServiceImpl implements AutomationRuleService {

    private static final String P_READ = "automation:rule:read";
    private static final String P_CREATE = "automation:rule:create";
    private static final String P_UPDATE = "automation:rule:update";
    private static final String P_DELETE = "automation:rule:delete";
    private static final String P_RUN = "automation:rule:run";

    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;
    private final MailClient mailClient;

    /* ==================== 规则 CRUD ==================== */

    @Override
    public PageResult<Map<String, Object>> page(Long userId, Long current, Long size,
                                                String keyword, String triggerType, Integer enabled) {
        permissionGuard.require(userId, P_READ);
        long cur = Math.max(1, current == null ? 1 : current);
        long ps = Math.min(Math.max(1, size == null ? 10 : size), 100);

        StringBuilder where = new StringBuilder("WHERE is_deleted=0");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND rule_name LIKE ?");
            args.add("%" + keyword.trim() + "%");
        }
        if (triggerType != null && !triggerType.isBlank()) {
            where.append(" AND trigger_type=?");
            args.add(triggerType.trim());
        }
        if (enabled != null) {
            where.append(" AND enabled=?");
            args.add(enabled);
        }
        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_automation_rule " + where, Long.class, args.toArray());
        args.add((cur - 1) * ps);
        args.add(ps);
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
                "SELECT rule_id AS ruleId, rule_name AS ruleName, trigger_type AS triggerType, " +
                        "trigger_config AS triggerConfig, action_type AS actionType, action_config AS actionConfig, " +
                        "enabled, remark, last_run_time AS lastRunTime, last_run_result AS lastRunResult, " +
                        "run_count AS runCount, hit_count AS hitCount, create_by AS createBy, " +
                        "create_time AS createTime, update_time AS updateTime " +
                        "FROM aoa_automation_rule " + where + " ORDER BY update_time DESC LIMIT ?,?", args.toArray());
        return PageResult.of(enrich(records), total == null ? 0L : total, cur, ps);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Long userId, Map<String, Object> params) {
        permissionGuard.require(userId, P_CREATE);
        String ruleName = str(params.get("ruleName"));
        String triggerType = str(params.get("triggerType"));
        String actionType = str(params.get("actionType"));
        if (ruleName.isBlank() || triggerType.isBlank() || actionType.isBlank()) {
            throw new BusinessException("规则名称、触发条件、执行动作必填");
        }
        if (!TRIGGER_LABELS.containsKey(triggerType)) {
            throw new BusinessException("不支持的触发条件：" + triggerType);
        }
        if (!ACTION_LABELS.containsKey(actionType)) {
            throw new BusinessException("不支持的执行动作：" + actionType);
        }
        jdbcTemplate.update(
                "INSERT INTO aoa_automation_rule(rule_name, trigger_type, trigger_config, action_type, " +
                        "action_config, enabled, remark, create_by) VALUES(?,?,?,?,?,?,?,?)",
                ruleName, triggerType, toJson(params.get("triggerConfig")), actionType,
                toJson(params.get("actionConfig")),
                params.get("enabled") == null ? 0 : (toBool(params.get("enabled")) ? 1 : 0),
                str(params.get("remark")), userId);
        Long ruleId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return detail(ruleId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> update(Long userId, Long ruleId, Map<String, Object> params) {
        permissionGuard.require(userId, P_UPDATE);
        Map<String, Object> exist = findById(ruleId);
        if (exist == null) throw new BusinessException("规则不存在");

        String ruleName = params.containsKey("ruleName") ? str(params.get("ruleName")) : str(exist.get("rule_name"));
        String triggerType = params.containsKey("triggerType") ? str(params.get("triggerType")) : str(exist.get("trigger_type"));
        String actionType = params.containsKey("actionType") ? str(params.get("actionType")) : str(exist.get("action_type"));
        if (!TRIGGER_LABELS.containsKey(triggerType)) throw new BusinessException("不支持的触发条件：" + triggerType);
        if (!ACTION_LABELS.containsKey(actionType)) throw new BusinessException("不支持的执行动作：" + actionType);

        Object triggerConfig = params.containsKey("triggerConfig") ? toJson(params.get("triggerConfig"))
                : str(exist.get("trigger_config"));
        Object actionConfig = params.containsKey("actionConfig") ? toJson(params.get("actionConfig"))
                : str(exist.get("action_config"));
        Integer enabled = params.containsKey("enabled") ? (toBool(params.get("enabled")) ? 1 : 0)
                : toInt(exist.get("enabled"));
        String remark = params.containsKey("remark") ? str(params.get("remark")) : str(exist.get("remark"));

        jdbcTemplate.update(
                "UPDATE aoa_automation_rule SET rule_name=?, trigger_type=?, trigger_config=?, action_type=?, " +
                        "action_config=?, enabled=?, remark=? WHERE rule_id=? AND is_deleted=0",
                ruleName, triggerType, triggerConfig, actionType, actionConfig, enabled, remark, ruleId);
        return detail(ruleId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long userId, Long ruleId) {
        permissionGuard.require(userId, P_DELETE);
        int rows = jdbcTemplate.update(
                "UPDATE aoa_automation_rule SET is_deleted=1 WHERE rule_id=? AND is_deleted=0", ruleId);
        if (rows == 0) throw new BusinessException("规则不存在");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> toggle(Long userId, Long ruleId, boolean enabled) {
        permissionGuard.require(userId, P_UPDATE);
        int rows = jdbcTemplate.update(
                "UPDATE aoa_automation_rule SET enabled=? WHERE rule_id=? AND is_deleted=0",
                enabled ? 1 : 0, ruleId);
        if (rows == 0) throw new BusinessException("规则不存在");
        return detail(ruleId);
    }

    @Override
    public Map<String, Object> run(Long userId, Long ruleId) {
        permissionGuard.require(userId, P_RUN);
        Map<String, Object> rule = findById(ruleId);
        if (rule == null) throw new BusinessException("规则不存在");
        return executeRule(rule);
    }

    @Override
    public List<Map<String, Object>> logs(Long userId, Long ruleId, Integer limit) {
        permissionGuard.require(userId, P_READ);
        int max = limit == null ? 50 : Math.min(Math.max(limit, 1), 200);
        return jdbcTemplate.queryForList(
                "SELECT log_id AS logId, rule_id AS ruleId, target_key AS targetKey, " +
                        "target_desc AS targetDesc, action_type AS actionType, status, message, " +
                        "create_time AS createTime FROM aoa_automation_rule_log " +
                        "WHERE rule_id=? ORDER BY create_time DESC LIMIT ?", ruleId, max);
    }

    /* ==================== 定时扫描 ==================== */

    @Override
    public Map<String, Object> runEnabledRules() {
        // SHEET_ 前缀的规则由研发服务内的表格内核（已并入 oa-cloud-rdm）DAG 引擎负责，这里跳过，避免两边各跑一遍
        List<Map<String, Object>> rules = jdbcTemplate.queryForList(
                "SELECT * FROM aoa_automation_rule WHERE is_deleted=0 AND enabled=1 " +
                        "AND trigger_type NOT LIKE 'SHEET\\_%' ORDER BY rule_id");
        int hit = 0;
        int failed = 0;
        for (Map<String, Object> rule : rules) {
            try {
                Map<String, Object> one = executeRule(rule);
                hit += toInt(one.get("executed"));
                failed += toInt(one.get("failed"));
            } catch (Exception e) {
                failed++;
                log.warn("自动化规则执行异常 ruleId={} reason={}", rule.get("rule_id"), e.getMessage());
            }
        }
        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("ruleCount", rules.size());
        stat.put("hit", hit);
        stat.put("failed", failed);
        return stat;
    }

    /**
     * 执行单条规则：查命中对象 → 逐个执行动作 → 写日志 → 更新规则统计。
     */
    private Map<String, Object> executeRule(Map<String, Object> rule) {
        Long ruleId = toLong(rule.get("rule_id"));
        String triggerType = str(rule.get("trigger_type"));
        String actionType = str(rule.get("action_type"));
        JSONObject triggerConfig = parseObj(rule.get("trigger_config"));
        JSONObject actionConfig = parseObj(rule.get("action_config"));

        List<Map<String, Object>> targets;
        try {
            targets = switch (triggerType) {
                case "PROCESS_OVERDUE" -> findOverdueTasks(triggerConfig);
                case "ATTENDANCE_ANOMALY" -> findAttendanceAnomaly(triggerConfig);
                case "MEETING_UPCOMING" -> findUpcomingMeetings(triggerConfig);
                case "SUPPLY_LOW_STOCK" -> findLowStockSupplies(triggerConfig);
                case "BUG_OVERDUE" -> findOverdueBugs(triggerConfig);
                case "ITER_STALLED" -> findStalledIterations(triggerConfig);
                default -> Collections.emptyList();
            };
        } catch (Exception e) {
            log.warn("规则命中查询失败 ruleId={} trigger={} reason={}", ruleId, triggerType, e.getMessage());
            targets = Collections.emptyList();
        }

        int executed = 0;
        int skipped = 0;
        int failed = 0;
        for (Map<String, Object> target : targets) {
            String targetKey = str(target.get("targetKey"));
            try {
                if (recentlyDone(ruleId, targetKey, triggerConfig.getIntValue("cooldownHours") > 0
                        ? triggerConfig.getIntValue("cooldownHours") : 24)) {
                    skipped++;
                    continue;
                }
                String message = doAction(actionType, actionConfig, target, rule);
                writeLog(ruleId, targetKey, str(target.get("targetDesc")), actionType, "SUCCESS", message);
                executed++;
            } catch (Exception e) {
                failed++;
                writeLog(ruleId, targetKey, str(target.get("targetDesc")), actionType, "FAIL",
                        e.getMessage() == null ? "执行失败" : e.getMessage());
                log.warn("规则动作执行失败 ruleId={} target={} reason={}", ruleId, targetKey, e.getMessage());
            }
        }

        String result = "命中 " + targets.size() + " 条，执行 " + executed + " 条，跳过 " + skipped + " 条，失败 " + failed + " 条";
        jdbcTemplate.update(
                "UPDATE aoa_automation_rule SET last_run_time=NOW(), last_run_result=?, " +
                        "run_count=run_count+1, hit_count=hit_count+? WHERE rule_id=?",
                result, executed, ruleId);

        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("ruleId", ruleId);
        stat.put("ruleName", str(rule.get("rule_name")));
        stat.put("triggerType", triggerType);
        stat.put("actionType", actionType);
        stat.put("matched", targets.size());
        stat.put("executed", executed);
        stat.put("skipped", skipped);
        stat.put("failed", failed);
        stat.put("result", result);
        return stat;
    }

    /* ==================== 触发条件：查命中对象 ==================== */

    /** 流程超时未审批：任务仍 PENDING 且流程未结束，等待超过阈值小时 */
    private List<Map<String, Object>> findOverdueTasks(JSONObject cfg) {
        int hours = cfg.getIntValue("hours") > 0 ? cfg.getIntValue("hours") : 24;
        int limit = cfg.getIntValue("limit") > 0 ? cfg.getIntValue("limit") : 50;
        String processType = cfg.getString("processType");

        StringBuilder sql = new StringBuilder(
                "SELECT t.task_id AS taskId, t.process_id AS processId, t.assignee_id AS assigneeId, " +
                        "t.node_name AS nodeName, t.create_time AS createTime, t.timeout_at AS timeoutAt, " +
                        "p.process_name AS processName, p.user_id AS applicantId, p.process_type AS processType, " +
                        "TIMESTAMPDIFF(HOUR, COALESCE(t.timeout_at, t.create_time), NOW()) AS waitedHours " +
                        "FROM aoa_process_task t JOIN aoa_process p ON p.process_id = t.process_id " +
                        "WHERE t.status='PENDING' AND p.end_time IS NULL AND t.assignee_id IS NOT NULL " +
                        "AND ((t.timeout_at IS NOT NULL AND t.timeout_at < NOW()) " +
                        "     OR (t.timeout_at IS NULL AND t.create_time IS NOT NULL " +
                        "         AND t.create_time < DATE_SUB(NOW(), INTERVAL ? HOUR)))");
        List<Object> args = new ArrayList<>();
        args.add(hours);
        if (processType != null && !processType.isBlank()) {
            sql.append(" AND p.process_type=?");
            args.add(processType);
        }
        sql.append(" ORDER BY t.create_time LIMIT ?");
        args.add(limit);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        List<Map<String, Object>> targets = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> t = new LinkedHashMap<>(row);
            t.put("targetKey", "TASK:" + row.get("taskId"));
            t.put("targetDesc", "流程《" + row.get("processName") + "》·" + row.get("nodeName")
                    + "·已等待 " + row.get("waitedHours") + " 小时");
            t.put("notifyUserIds", List.of(toLong(row.get("assigneeId"))));
            targets.add(t);
        }
        return targets;
    }

    /** 考勤异常：统计窗口内出现迟到/早退/缺卡的用户，异常天数达到阈值即命中 */
    private List<Map<String, Object>> findAttendanceAnomaly(JSONObject cfg) {
        int days = cfg.getIntValue("days") > 0 ? cfg.getIntValue("days") : 7;
        int threshold = cfg.getIntValue("threshold") > 0 ? cfg.getIntValue("threshold") : 3;
        int limit = cfg.getIntValue("limit") > 0 ? cfg.getIntValue("limit") : 50;

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT a.user_id AS userId, COUNT(*) AS anomalyDays, " +
                        "MIN(a.attend_date) AS statStartDate, MAX(a.attend_date) AS statEndDate " +
                        "FROM aoa_attends a " +
                        "WHERE a.user_id IS NOT NULL AND a.attend_date >= DATE_SUB(CURDATE(), INTERVAL ? DAY) " +
                        "AND ((a.am_status_key IS NOT NULL AND a.am_status_key NOT IN ('0','')) " +
                        "  OR (a.pm_status_key IS NOT NULL AND a.pm_status_key NOT IN ('0',''))) " +
                        "GROUP BY a.user_id HAVING COUNT(*) >= ? ORDER BY anomalyDays DESC LIMIT ?",
                days, threshold, limit);

        List<Map<String, Object>> targets = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> t = new LinkedHashMap<>(row);
            t.put("targetKey", "ATT:" + row.get("userId") + ":" + row.get("statEndDate"));
            t.put("targetDesc", "用户 " + row.get("userId") + " 近 " + days + " 天内考勤异常 "
                    + row.get("anomalyDays") + " 天");
            t.put("notifyUserIds", List.of(toLong(row.get("userId"))));
            t.put("thresholdDays", threshold);
            targets.add(t);
        }
        return targets;
    }

    /** 会议即将开始：开始前 N 分钟内的会议 */
    private List<Map<String, Object>> findUpcomingMeetings(JSONObject cfg) {
        int minutesBefore = cfg.getIntValue("minutesBefore") > 0 ? cfg.getIntValue("minutesBefore") : 15;
        int limit = cfg.getIntValue("limit") > 0 ? cfg.getIntValue("limit") : 50;

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT m.meeting_id AS meetingId, m.theme, m.start_time AS startTime, m.end_time AS endTime, " +
                        "m.host_user_id AS hostUserId, m.participant_ids AS participantIds, " +
                        "r.room_name AS roomName " +
                        "FROM aoa_meeting m LEFT JOIN aoa_meeting_room r ON r.meeting_room_id = m.room_id " +
                        "WHERE m.is_deleted=0 AND m.status='PLANNED' " +
                        "AND m.start_time > NOW() AND m.start_time <= DATE_ADD(NOW(), INTERVAL ? MINUTE) " +
                        "ORDER BY m.start_time LIMIT ?", minutesBefore, limit);

        List<Map<String, Object>> targets = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            List<Long> userIds = new ArrayList<>();
            Long host = toLong(row.get("hostUserId"));
            if (host != null) userIds.add(host);
            for (Long pid : parseLongArray(row.get("participantIds"))) {
                if (!userIds.contains(pid)) userIds.add(pid);
            }
            Map<String, Object> t = new LinkedHashMap<>(row);
            t.put("targetKey", "MEET:" + row.get("meetingId") + ":" + row.get("startTime"));
            t.put("targetDesc", "《" + row.get("theme") + "》" + row.get("startTime")
                    + " · " + (row.get("roomName") == null ? "未指定会议室" : row.get("roomName")));
            t.put("notifyUserIds", userIds);
            targets.add(t);
        }
        return targets;
    }

    /** 办公用品库存不足：库存低于安全库存（或自定义阈值） */
    private List<Map<String, Object>> findLowStockSupplies(JSONObject cfg) {
        int threshold = cfg.getIntValue("threshold");
        int limit = cfg.getIntValue("limit") > 0 ? cfg.getIntValue("limit") : 20;

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT supply_id AS supplyId, supply_name AS supplyName, unit, " +
                        "stock_quantity AS stockQuantity, minimum_stock AS minimumStock " +
                        "FROM aoa_office_supply " +
                        "WHERE is_deleted=0 AND stock_quantity <= GREATEST(minimum_stock, ?) " +
                        "ORDER BY stock_quantity LIMIT ?", threshold, limit);

        List<Map<String, Object>> targets = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> t = new LinkedHashMap<>(row);
            t.put("targetKey", "SUPPLY:" + row.get("supplyId") + ":" + java.time.LocalDate.now());
            t.put("targetDesc", row.get("supplyName") + " 剩余 " + row.get("stockQuantity")
                    + (row.get("unit") == null ? "" : row.get("unit")) + "（安全库存 "
                    + row.get("minimumStock") + "）");
            t.put("notifyUserIds", Collections.emptyList());
            targets.add(t);
        }
        return targets;
    }

    /** 缺陷超期未处理：要求解决日期已过 N 天仍未关闭（研发域，数据在 rdm_bug） */
    private List<Map<String, Object>> findOverdueBugs(JSONObject cfg) {
        int days = cfg.getIntValue("days") > 0 ? cfg.getIntValue("days") : 3;
        String severity = cfg.getString("severity");
        int limit = cfg.getIntValue("limit") > 0 ? cfg.getIntValue("limit") : 20;

        String sql = "SELECT b.bug_id AS bugId, b.bug_code AS bugCode, b.title, b.severity, b.due_date AS dueDate, " +
                "b.assignee_id AS assigneeId, b.project_id AS projectId, p.project_name AS projectName " +
                "FROM rdm_bug b LEFT JOIN rdm_project p ON p.project_id = b.project_id " +
                "WHERE b.status NOT IN ('CLOSED','VERIFIED','REJECTED') " +
                "AND b.due_date IS NOT NULL AND b.due_date < DATE_SUB(CURDATE(), INTERVAL ? DAY)" +
                (severity == null || severity.isBlank() ? "" : " AND b.severity = ?") +
                " ORDER BY b.due_date LIMIT ?";
        List<Object> args = new ArrayList<>();
        args.add(days);
        if (severity != null && !severity.isBlank()) args.add(severity);
        args.add(limit);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, args.toArray());

        List<Map<String, Object>> targets = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> t = new LinkedHashMap<>(row);
            t.put("targetKey", "BUG:" + row.get("bugId"));
            t.put("targetDesc", "【" + row.get("bugCode") + "】" + row.get("title")
                    + " · 要求解决 " + row.get("dueDate") + " 已超期");
            t.put("notifyUserIds", row.get("assigneeId") == null ? Collections.emptyList()
                    : List.of(((Number) row.get("assigneeId")).longValue()));
            targets.add(t);
        }
        return targets;
    }

    /** 迭代停滞：连续 N 天剩余工作量无变化（数据源 rdm_iteration_snapshot） */
    private List<Map<String, Object>> findStalledIterations(JSONObject cfg) {
        int days = cfg.getIntValue("days") > 0 ? cfg.getIntValue("days") : 3;
        int limit = cfg.getIntValue("limit") > 0 ? cfg.getIntValue("limit") : 10;

        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT i.iteration_id AS iterationId, i.iter_name AS iterName, i.project_id AS projectId,
                       p.project_name AS projectName, i.end_date AS endDate,
                       (SELECT owner_id FROM rdm_project_member m
                         WHERE m.project_id = i.project_id AND m.role_code = 'PROJECT_MANAGER' LIMIT 1) AS managerId,
                       (SELECT COUNT(*) FROM rdm_iteration_snapshot s
                         WHERE s.iteration_id = i.iteration_id
                           AND s.snapshot_date >= DATE_SUB(CURDATE(), INTERVAL ? DAY)) AS snapDays,
                       (SELECT COUNT(DISTINCT s.remaining_items) FROM rdm_iteration_snapshot s
                         WHERE s.iteration_id = i.iteration_id
                           AND s.snapshot_date >= DATE_SUB(CURDATE(), INTERVAL ? DAY)) AS distinctRemain
                FROM rdm_iteration i LEFT JOIN rdm_project p ON p.project_id = i.project_id
                WHERE i.status IN ('ACTIVE','RUNNING')
                ORDER BY i.start_date LIMIT ?
                """, days, days, limit);

        List<Map<String, Object>> targets = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            int snapDays = row.get("snapDays") == null ? 0 : ((Number) row.get("snapDays")).intValue();
            int distinct = row.get("distinctRemain") == null ? 0 : ((Number) row.get("distinctRemain")).intValue();
            if (snapDays < days || distinct > 1) continue;   // 有推进就不算停滞
            Map<String, Object> t = new LinkedHashMap<>(row);
            t.put("targetKey", "ITER:" + row.get("iterationId") + ":" + java.time.LocalDate.now());
            t.put("targetDesc", "迭代《" + row.get("iterName") + "》连续 " + snapDays + " 天剩余工作量无变化");
            t.put("notifyUserIds", row.get("managerId") == null ? Collections.emptyList()
                    : List.of(((Number) row.get("managerId")).longValue()));
            targets.add(t);
        }
        return targets;
    }

    /* ==================== 动作执行 ==================== */

    private String doAction(String actionType, JSONObject cfg, Map<String, Object> target, Map<String, Object> rule) {
        return switch (actionType) {
            case "URGE" -> doUrge(cfg, target, rule);
            case "NOTIFY" -> doNotify(cfg, target, rule);
            case "WARN" -> doWarn(cfg, target);
            default -> "仅记录日志，未执行实际动作";
        };
    }

    /** 催办：写 aoa_process_urge + 流程催办次数 +1 + 站内信 */
    private String doUrge(JSONObject cfg, Map<String, Object> target, Map<String, Object> rule) {
        Long processId = toLong(target.get("processId"));
        Long assigneeId = toLong(target.get("assigneeId"));
        if (processId == null || assigneeId == null) throw new BusinessException("催办对象缺失");

        Long fromUserId = toLong(rule.get("create_by"));
        if (fromUserId == null) fromUserId = 1L;
        String processName = str(target.get("processName"));
        String content = String.format("【自动化催办】流程《%s》在「%s」节点已等待 %s 小时，请尽快审批。",
                processName.isBlank() ? "未命名流程" : processName,
                str(target.get("nodeName")), str(target.get("waitedHours")));

        jdbcTemplate.update(
                "INSERT INTO aoa_process_urge(process_id, from_user_id, to_user_id, content, create_time) " +
                        "VALUES(?,?,?,?,NOW())", processId, fromUserId, assigneeId, content);
        jdbcTemplate.update(
                "UPDATE aoa_process SET urge_count=COALESCE(urge_count,0)+1 WHERE process_id=?", processId);

        sendMail(fromUserId, List.of(assigneeId), "【催办提醒】" + (processName.isBlank() ? "流程待审批" : processName),
                content, cfg);
        return "已催办审批人 " + assigneeId + "：" + content;
    }

    /** 站内信通知 */
    private String doNotify(JSONObject cfg, Map<String, Object> target, Map<String, Object> rule) {
        List<Long> userIds = toLongList(target.get("notifyUserIds"));
        Long fromUserId = toLong(rule.get("create_by"));
        if (fromUserId == null) fromUserId = 1L;
        if (userIds.isEmpty()) {
            // 没有明确对象（如库存预警）时，通知规则创建人自己
            userIds = List.of(fromUserId);
        }
        String title = cfg.getString("title") == null || cfg.getString("title").isBlank()
                ? "【系统提醒】" + str(rule.get("rule_name")) : cfg.getString("title");
        String content = "规则「" + str(rule.get("rule_name")) + "」命中：" + str(target.get("targetDesc"));
        sendMail(fromUserId, userIds, title, content, cfg);
        return "已通知 " + userIds.size() + " 人：" + content;
    }

    /** 考勤预警：写 aoa_attendance_warning */
    private String doWarn(JSONObject cfg, Map<String, Object> target) {
        Long userId = toLong(target.get("userId"));
        if (userId == null) throw new BusinessException("预警对象缺失");
        int days = toInt(target.get("anomalyDays"));
        int threshold = toInt(target.get("thresholdDays"));
        if (threshold <= 0) threshold = 3;
        jdbcTemplate.update(
                "INSERT INTO aoa_attendance_warning(user_id, absent_days, threshold_days, stat_start_date, " +
                        "stat_end_date, notice_sent) VALUES(?,?,?,?,?,0) " +
                        "ON DUPLICATE KEY UPDATE absent_days=VALUES(absent_days), threshold_days=VALUES(threshold_days)",
                userId, days, threshold, target.get("statStartDate"), target.get("statEndDate"));
        return "已生成考勤预警：用户 " + userId + " 异常 " + days + " 天（阈值 " + threshold + "）";
    }

    /** 站内信发送失败不影响动作本身（记录已落库），只记日志 */
    private void sendMail(Long fromUserId, List<Long> toUserIds, String title, String content, JSONObject cfg) {
        if (cfg.containsKey("notify") && !cfg.getBooleanValue("notify")) return;
        try {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("inMailTitle", title);
            params.put("inMailContent", content);
            params.put("inMailPushUserId", fromUserId);
            params.put("reciverIds", toUserIds.stream().map(String::valueOf).toList());
            mailClient.sendMail(params);
        } catch (Exception e) {
            log.warn("自动化规则站内信发送失败 title={} reason={}", title, e.getMessage());
        }
    }

    /* ==================== 日志与去重 ==================== */

    private boolean recentlyDone(Long ruleId, String targetKey, int cooldownHours) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_automation_rule_log WHERE rule_id=? AND target_key=? " +
                        "AND create_time > DATE_SUB(NOW(), INTERVAL ? HOUR)",
                Integer.class, ruleId, targetKey, cooldownHours);
        return count != null && count > 0;
    }

    private void writeLog(Long ruleId, String targetKey, String targetDesc,
                          String actionType, String status, String message) {
        jdbcTemplate.update(
                "INSERT INTO aoa_automation_rule_log(rule_id, target_key, target_desc, action_type, status, message) " +
                        "VALUES(?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE status=VALUES(status), message=VALUES(message), create_time=NOW()",
                ruleId, targetKey, truncate(targetDesc, 250), actionType, status, truncate(message, 480));
    }

    /* ==================== 元数据 ==================== */

    private static final Map<String, String> TRIGGER_LABELS = new LinkedHashMap<>();
    private static final Map<String, String> ACTION_LABELS = new LinkedHashMap<>();

    static {
        TRIGGER_LABELS.put("PROCESS_OVERDUE", "流程超时未审批");
        TRIGGER_LABELS.put("ATTENDANCE_ANOMALY", "考勤异常");
        TRIGGER_LABELS.put("MEETING_UPCOMING", "会议即将开始");
        TRIGGER_LABELS.put("SUPPLY_LOW_STOCK", "办公用品库存不足");
        TRIGGER_LABELS.put("BUG_OVERDUE", "缺陷超期未处理");
        TRIGGER_LABELS.put("ITER_STALLED", "迭代进度停滞");

        ACTION_LABELS.put("URGE", "自动催办");
        ACTION_LABELS.put("NOTIFY", "站内信通知");
        ACTION_LABELS.put("WARN", "生成考勤预警");
        ACTION_LABELS.put("LOG", "仅记录日志");
    }

    @Override
    public Map<String, Object> options() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("triggers", List.of(
                triggerOption("PROCESS_OVERDUE", List.of(
                        param("hours", "超时小时数", "number", 24),
                        param("cooldownHours", "同一对象冷却小时数", "number", 24),
                        param("processType", "流程类型（留空表示全部）", "text", ""),
                        param("limit", "单次最多处理条数", "number", 50))),
                triggerOption("ATTENDANCE_ANOMALY", List.of(
                        param("days", "统计窗口天数", "number", 7),
                        param("threshold", "异常天数阈值", "number", 3),
                        param("cooldownHours", "同一对象冷却小时数", "number", 24),
                        param("limit", "单次最多处理条数", "number", 50))),
                triggerOption("MEETING_UPCOMING", List.of(
                        param("minutesBefore", "提前提醒分钟数", "number", 15),
                        param("cooldownHours", "同一对象冷却小时数", "number", 24),
                        param("limit", "单次最多处理条数", "number", 50))),
                triggerOption("SUPPLY_LOW_STOCK", List.of(
                        param("threshold", "库存阈值（低于安全库存时提醒）", "number", 0),
                        param("cooldownHours", "同一对象冷却小时数", "number", 24),
                        param("limit", "单次最多处理条数", "number", 20))),
                triggerOption("BUG_OVERDUE", List.of(
                        param("days", "超期天数（要求解决日期已过 N 天）", "number", 3),
                        param("severity", "严重等级（留空表示全部，如 BLOCKER）", "text", ""),
                        param("cooldownHours", "同一对象冷却小时数", "number", 24),
                        param("limit", "单次最多处理条数", "number", 20))),
                triggerOption("ITER_STALLED", List.of(
                        param("days", "连续停滞天数", "number", 3),
                        param("cooldownHours", "同一对象冷却小时数", "number", 24),
                        param("limit", "单次最多处理条数", "number", 10)))));
        result.put("actions", List.of(
                actionOption("URGE", "写入催办记录并站内信提醒审批人", List.of(
                        param("notify", "同时发送站内信", "switch", true))),
                actionOption("NOTIFY", "给命中对象发送站内信", List.of(
                        param("notify", "发送站内信", "switch", true),
                        param("title", "站内信标题（留空用规则名）", "text", ""))),
                actionOption("WARN", "写入考勤预警记录", List.of()),
                actionOption("LOG", "只写执行日志，用于验证规则是否命中", List.of())));
        return result;
    }

    private static Map<String, Object> triggerOption(String value, List<Map<String, Object>> params) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("value", value);
        m.put("label", TRIGGER_LABELS.getOrDefault(value, value));
        m.put("params", params);
        return m;
    }

    private static Map<String, Object> actionOption(String value, String desc, List<Map<String, Object>> params) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("value", value);
        m.put("label", ACTION_LABELS.getOrDefault(value, value));
        m.put("description", desc);
        m.put("params", params);
        return m;
    }

    private static Map<String, Object> param(String key, String label, String type, Object def) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        m.put("type", type);
        m.put("default", def);
        return m;
    }

    /* ==================== 私有方法 ==================== */

    private Map<String, Object> findById(Long ruleId) {
        List<Map<String, Object>> list = jdbcTemplate.queryForList(
                "SELECT * FROM aoa_automation_rule WHERE rule_id=? AND is_deleted=0", ruleId);
        return list.isEmpty() ? null : list.get(0);
    }

    private Map<String, Object> detail(Long ruleId) {
        List<Map<String, Object>> list = jdbcTemplate.queryForList(
                "SELECT rule_id AS ruleId, rule_name AS ruleName, trigger_type AS triggerType, " +
                        "trigger_config AS triggerConfig, action_type AS actionType, action_config AS actionConfig, " +
                        "enabled, remark, last_run_time AS lastRunTime, last_run_result AS lastRunResult, " +
                        "run_count AS runCount, hit_count AS hitCount, create_by AS createBy, " +
                        "create_time AS createTime, update_time AS updateTime " +
                        "FROM aoa_automation_rule WHERE rule_id=?", ruleId);
        return enrich(list).get(0);
    }

    private List<Map<String, Object>> enrich(List<Map<String, Object>> records) {
        for (Map<String, Object> row : records) {
            row.put("triggerConfig", parseObj(row.get("triggerConfig")));
            row.put("actionConfig", parseObj(row.get("actionConfig")));
            row.put("enabled", toInt(row.get("enabled")) == 1);
            row.put("triggerLabel", TRIGGER_LABELS.getOrDefault(str(row.get("triggerType")), str(row.get("triggerType"))));
            row.put("actionLabel", ACTION_LABELS.getOrDefault(str(row.get("actionType")), str(row.get("actionType"))));
        }
        return records;
    }

    private JSONObject parseObj(Object value) {
        if (value == null) return new JSONObject();
        try {
            return JSON.parseObject(value.toString());
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private String toJson(Object value) {
        if (value == null) return "{}";
        if (value instanceof String s) return s.isBlank() ? "{}" : s;
        return JSON.toJSONString(value);
    }

    private List<Long> parseLongArray(Object value) {
        if (value == null) return new ArrayList<>();
        try {
            JSONArray arr = JSON.parseArray(value.toString());
            List<Long> result = new ArrayList<>();
            for (int i = 0; i < arr.size(); i++) result.add(arr.getLong(i));
            return result;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    @SuppressWarnings("unchecked")
    private List<Long> toLongList(Object value) {
        if (value == null) return new ArrayList<>();
        if (value instanceof List<?> list) {
            List<Long> result = new ArrayList<>();
            for (Object o : list) {
                Long l = toLong(o);
                if (l != null) result.add(l);
            }
            return result;
        }
        return parseLongArray(value);
    }

    private boolean toBool(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean b) return b;
        if (value instanceof Number n) return n.intValue() == 1;
        return "true".equalsIgnoreCase(value.toString()) || "1".equals(value.toString());
    }

    private Long toLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.longValue();
        try {
            return Long.valueOf(value.toString());
        } catch (Exception e) {
            return null;
        }
    }

    private int toInt(Object value) {
        if (value == null) return 0;
        if (value instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(value.toString());
        } catch (Exception e) {
            return 0;
        }
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
