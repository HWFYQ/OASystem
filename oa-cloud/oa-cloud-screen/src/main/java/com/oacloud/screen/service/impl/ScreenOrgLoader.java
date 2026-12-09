package com.oacloud.screen.service.impl;

import com.oacloud.screen.support.ScreenKpi;
import com.oacloud.screen.support.ScreenNames;
import com.oacloud.screen.support.ScreenRange;
import com.oacloud.screen.support.ScreenScope;
import com.oacloud.screen.support.ScreenScopeResolver;
import com.oacloud.screen.support.ScreenSeries;
import com.oacloud.screen.support.ScreenWindow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 组织运营版 / 部门运营版的数据加载。
 *
 * <p>两个视图共用同一套版式与字段，差别只在数据范围：
 * {@code ORG} 统计全公司，{@code DEPT} 只统计本部门（含子部门）的人与流程。</p>
 */
// @Component：注册为 Spring Bean（无接口，直接注入使用）
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@Component
@RequiredArgsConstructor
public class ScreenOrgLoader {

    /** 进行中：审批中 20 / 待经理 24 / 待人事 25 / 待财务 26，历史值 1 */
    private static final String RUNNING = "('20','24','25','26','1')";
    /** 已通过：21，历史值 2 */
    private static final String APPROVED = "('21','2')";
    /** 已驳回：22，历史值 3 */
    private static final String REJECTED = "('22','3')";
    private static final String AI_MODELS = "('AI工具箱','AI智能体')";
    /** 加班申请：新 key 23，历史 key overtime */
    private static final String OVERTIME_TYPES = "('23','overtime')";

    private final JdbcTemplate jdbcTemplate;
    private final ScreenScopeResolver scopeResolver;

    // ==================== 屏 1 · 运营总览 ====================

    public Map<String, Object> overview(ScreenScope scope, ScreenRange range) {
        ScreenWindow window = ScreenWindow.of(range);
        LocalDateTime from = window.start();
        String dept = deptFilter(scope, "dept_id");
        String procDept = deptFilter(scope, "p.dept_id");
        String attendUser = userFilter(scope, "user_id");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("generatedAt", LocalDateTime.now().toString());
        result.put("scope", scope.scopeLabel());
        result.put("range", window.toMeta());

        Map<String, Object> head = jdbcTemplate.queryForMap(
                "SELECT " +
                        "(SELECT COUNT(*) FROM aoa_user WHERE user_isoffice = 1 AND account_status = 'ACTIVE' AND " + dept + ") headcount, " +
                        "(SELECT COUNT(DISTINCT user_id) FROM aoa_attends WHERE attend_date >= ? AND " + attendUser + ") attended, " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE status_key IN " + RUNNING + " AND " + dept + ") pendingProcess, " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE apply_time >= ? AND " + dept + ") started, " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE status_key IN " + APPROVED + " AND end_time >= ? AND " + dept + ") finished",
                window.startDate(), from, from);
        long headcount = ScreenNames.lng(head.get("headcount"));
        long attended = ScreenNames.lng(head.get("attended"));
        long pendingProcess = ScreenNames.lng(head.get("pendingProcess"));
        long started = ScreenNames.lng(head.get("started"));
        long finished = ScreenNames.lng(head.get("finished"));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("headcount", headcount);
        summary.put("attended", attended);
        summary.put("attendRate", ScreenNames.round1(headcount == 0 ? 0 : attended * 100.0 / headcount));
        summary.put("pendingProcess", pendingProcess);
        summary.put("started", started);
        summary.put("finished", finished);
        result.put("summary", summary);
        result.put("kpi", ScreenKpi.list(
                ScreenKpi.of("headcount", "在岗人数", headcount, "人"),
                ScreenKpi.of("attendRate", ScreenKpi.ranged(range, "打卡率"), summary.get("attendRate"), "%"),
                ScreenKpi.of("pendingProcess", "在审流程", pendingProcess, "单"),
                ScreenKpi.of("started", ScreenKpi.ranged(range, "发起"), started, "单")));

        List<Map<String, Object>> startedRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("p.apply_time") + " label, COUNT(*) value " +
                        "FROM aoa_process p WHERE p.apply_time >= ? AND " + procDept + " GROUP BY label", from);
        List<Map<String, Object>> finishedRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("p.end_time") + " label, COUNT(*) value " +
                        "FROM aoa_process p WHERE p.status_key IN " + APPROVED + " " +
                        "AND p.end_time >= ? AND " + procDept + " GROUP BY label", from);
        result.put("trend", window.merge(startedRows, "started", finishedRows, "finished"));

        List<Map<String, Object>> types = jdbcTemplate.queryForList(
                "SELECT p.process_type typeKey, MAX(d.dict_value) typeName, COUNT(*) count " +
                        "FROM aoa_process p " +
                        "LEFT JOIN aoa_dict d ON d.dict_model = 'process_type' AND d.dict_key = p.process_type " +
                        "WHERE p.apply_time >= ? AND " + procDept + " " +
                        "GROUP BY p.process_type ORDER BY count DESC", from);
        result.put("typeDistribution", mergeByName(types));

        Map<String, Object> statusRow = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) total, " +
                        " SUM(CASE WHEN status_key IN " + RUNNING + " THEN 1 ELSE 0 END) running, " +
                        " SUM(CASE WHEN status_key IN " + APPROVED + " THEN 1 ELSE 0 END) approved, " +
                        " SUM(CASE WHEN status_key IN " + REJECTED + " THEN 1 ELSE 0 END) rejected " +
                        "FROM aoa_process WHERE apply_time >= ? AND " + dept, from);
        long statusTotal = ScreenNames.lng(statusRow.get("total"));
        long statusRunning = ScreenNames.lng(statusRow.get("running"));
        long statusApproved = ScreenNames.lng(statusRow.get("approved"));
        long statusRejected = ScreenNames.lng(statusRow.get("rejected"));
        long revoked = Math.max(statusTotal - statusRunning - statusApproved - statusRejected, 0);
        List<Map<String, Object>> statusList = new ArrayList<>();
        statusList.add(item("进行中", statusRunning));
        statusList.add(item("已通过", statusApproved));
        statusList.add(item("已驳回", statusRejected));
        if (revoked > 0) statusList.add(item("已撤销", revoked));
        result.put("statusDistribution", statusList);

        List<Map<String, Object>> deptRank = jdbcTemplate.queryForList(
                "SELECT dept.dept_name deptName, COUNT(*) finishedCount, " +
                        "  ROUND(AVG(TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time)), 1) avgHours " +
                        "FROM aoa_process p " +
                        "JOIN aoa_dept dept ON dept.dept_id = p.dept_id " +
                        "WHERE p.status_key IN " + APPROVED + " AND p.apply_time IS NOT NULL AND p.end_time IS NOT NULL " +
                        "  AND p.end_time >= ? AND " + deptFilter(scope, "dept.dept_id") + " " +
                        "GROUP BY dept.dept_id, dept.dept_name " +
                        "ORDER BY avgHours ASC, finishedCount DESC LIMIT 8", from);
        List<Map<String, Object>> rankList = new ArrayList<>();
        for (Map<String, Object> row : deptRank) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("deptName", defaultName(ScreenNames.str(row.get("deptName")), "未分配"));
            item.put("finishedCount", ScreenNames.lng(row.get("finishedCount")));
            item.put("avgHours", ScreenNames.dbl(row.get("avgHours")));
            rankList.add(item);
        }
        result.put("deptEfficiency", rankList);

        // ---- 地区分布：地图按部门所在地区聚合，同地区的多个部门合并成一点 ----
        List<Map<String, Object>> regionRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(NULLIF(d.region, ''), '未分配') region, " +
                        "  (SELECT COUNT(*) FROM aoa_user u WHERE u.dept_id = d.dept_id " +
                        "     AND u.user_isoffice = 1 AND u.account_status = 'ACTIVE') headcount, " +
                        "  COUNT(p.process_id) started, " +
                        "  SUM(CASE WHEN p.status_key IN " + RUNNING + " THEN 1 ELSE 0 END) pending, " +
                        "  SUM(CASE WHEN p.status_key IN " + APPROVED + " THEN 1 ELSE 0 END) finished " +
                        "FROM aoa_dept d " +
                        "LEFT JOIN aoa_process p ON p.dept_id = d.dept_id AND p.apply_time >= ? " +
                        "WHERE " + deptFilter(scope, "d.dept_id") + " " +
                        "GROUP BY d.dept_id, d.region", from);
        Map<String, Object> region = new LinkedHashMap<>();
        region.put("items", ScreenSeries.regionStats(regionRows));
        region.put("selfRegion", "");
        result.put("regionDistribution", region);

        // ---- 部门横向排行：人数 + 流程量 + 在审量，一眼看出哪个部门最忙 ----
        List<Map<String, Object>> rankRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(d.dept_name, '未分配') deptName, COALESCE(NULLIF(d.region, ''), '未分配') region, " +
                        "  (SELECT COUNT(*) FROM aoa_user u WHERE u.dept_id = d.dept_id " +
                        "     AND u.user_isoffice = 1 AND u.account_status = 'ACTIVE') headcount, " +
                        "  (SELECT COUNT(*) FROM aoa_process p WHERE p.dept_id = d.dept_id AND p.apply_time >= ?) started, " +
                        "  (SELECT COUNT(*) FROM aoa_process p WHERE p.dept_id = d.dept_id " +
                        "     AND p.status_key IN " + RUNNING + ") pending " +
                        "FROM aoa_dept d WHERE " + deptFilter(scope, "d.dept_id") + " " +
                        "ORDER BY started DESC, headcount DESC LIMIT 8", from);
        result.put("deptRank", ScreenNames.numbers(rankRows, "headcount", "started", "pending"));

        // ---- 部门办结量趋势：只留总量 TOP 4，部门多了线条会互相盖住 ----
        List<Map<String, Object>> deptTrendRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("p.end_time") + " label, dept.dept_name deptName, COUNT(*) value " +
                        "FROM aoa_process p JOIN aoa_dept dept ON dept.dept_id = p.dept_id " +
                        "WHERE p.status_key IN " + APPROVED + " AND p.end_time >= ? " +
                        "  AND " + deptFilter(scope, "dept.dept_id") + " " +
                        "GROUP BY label, dept.dept_id, dept.dept_name", from);
        result.put("deptTrend", ScreenSeries.multiSeries(window, deptTrendRows, "deptName", 4));

        // ---- 各流程类型的状态堆叠：哪一类积压最多 ----
        List<Map<String, Object>> stackRows = jdbcTemplate.queryForList(
                "SELECT MAX(d.dict_value) typeName, p.process_type typeKey, COUNT(*) total, " +
                        "  SUM(CASE WHEN p.status_key IN " + RUNNING + " THEN 1 ELSE 0 END) running, " +
                        "  SUM(CASE WHEN p.status_key IN " + APPROVED + " THEN 1 ELSE 0 END) approved, " +
                        "  SUM(CASE WHEN p.status_key IN " + REJECTED + " THEN 1 ELSE 0 END) rejected " +
                        "FROM aoa_process p " +
                        "LEFT JOIN aoa_dict d ON d.dict_model = 'process_type' AND d.dict_key = p.process_type " +
                        "WHERE p.apply_time >= ? AND " + procDept + " " +
                        "GROUP BY p.process_type ORDER BY total DESC LIMIT 6", from);
        result.put("typeStack", ScreenSeries.stack(stackRows, "typeName", "typeKey",
                new String[]{"running", "approved", "rejected"},
                new String[]{"在审", "已通过", "已驳回"}));

        // ---- 各部门考勤状态构成（10 正常 / 11 迟到 / 12 早退 / 13 请假 / 14 旷工） ----
        List<Map<String, Object>> attendRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(d.dept_name, '未分配') deptName, COUNT(*) total, " +
                        "  SUM(CASE WHEN a.status_key = '10' THEN 1 ELSE 0 END) normal, " +
                        "  SUM(CASE WHEN a.status_key = '11' THEN 1 ELSE 0 END) late, " +
                        "  SUM(CASE WHEN a.status_key = '12' THEN 1 ELSE 0 END) early, " +
                        "  SUM(CASE WHEN a.status_key = '13' THEN 1 ELSE 0 END) leaveCount, " +
                        "  SUM(CASE WHEN a.status_key = '14' THEN 1 ELSE 0 END) absenteeism " +
                        "FROM aoa_attends a " +
                        "JOIN aoa_user u ON u.user_id = a.user_id " +
                        "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                        "WHERE a.attend_date >= ? AND " + userFilter(scope, "a.user_id") + " " +
                        "GROUP BY d.dept_id, d.dept_name ORDER BY total DESC LIMIT 6", window.startDate());
        result.put("attendComposition", ScreenSeries.stack(attendRows, "deptName", "deptName",
                new String[]{"normal", "late", "early", "leaveCount", "absenteeism"},
                new String[]{"正常", "迟到", "早退", "请假", "旷工"}));

        return result;
    }

    // ==================== 屏 2 · 审批专项 ====================

    public Map<String, Object> approval(ScreenScope scope, ScreenRange range) {
        ScreenWindow window = ScreenWindow.of(range);
        LocalDateTime from = window.start();
        String dept = deptFilter(scope, "dept_id");
        String procDept = deptFilter(scope, "p.dept_id");
        String assignee = userFilter(scope, "t.assignee_id");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("generatedAt", LocalDateTime.now().toString());
        result.put("scope", scope.scopeLabel());
        result.put("range", window.toMeta());

        Map<String, Object> head = jdbcTemplate.queryForMap(
                "SELECT " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE status_key IN " + RUNNING + " AND " + dept + ") backlog, " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE status_key IN " + APPROVED + " AND end_time >= ? AND " + dept + ") approved, " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE status_key IN " + REJECTED + " AND end_time >= ? AND " + dept + ") rejected, " +
                        "(SELECT COUNT(*) FROM aoa_process_task t WHERE t.status = 'PENDING' " +
                        "   AND t.timeout_at IS NOT NULL AND t.timeout_at < NOW() AND " + assignee + ") overdueTasks, " +
                        "(SELECT COUNT(DISTINCT t.assignee_id) FROM aoa_process_task t WHERE t.status = 'PENDING' AND " + assignee + ") waitingApprovers, " +
                        "(SELECT ROUND(AVG(TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time)), 1) FROM aoa_process p " +
                        "   WHERE p.status_key IN " + APPROVED + " AND p.apply_time IS NOT NULL AND p.end_time IS NOT NULL " +
                        "     AND p.end_time >= ? AND " + procDept + ") avgHours",
                from, from, from);
        long approved = ScreenNames.lng(head.get("approved"));
        long rejected = ScreenNames.lng(head.get("rejected"));
        long closed = approved + rejected;
        long backlog = ScreenNames.lng(head.get("backlog"));
        long overdueTasks = ScreenNames.lng(head.get("overdueTasks"));
        double avgHours = ScreenNames.dbl(head.get("avgHours"));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("backlog", backlog);
        summary.put("avgHours", avgHours);
        summary.put("overdueTasks", overdueTasks);
        summary.put("rejectRate", ScreenNames.round1(closed == 0 ? 0 : rejected * 100.0 / closed));
        summary.put("waitingApprovers", ScreenNames.lng(head.get("waitingApprovers")));
        summary.put("approved", approved);
        summary.put("rejected", rejected);
        result.put("summary", summary);
        result.put("kpi", ScreenKpi.list(
                ScreenKpi.of("backlog", "待办积压", backlog, "单"),
                ScreenKpi.of("avgHours", ScreenKpi.ranged(range, "平均审批"), avgHours, "小时"),
                ScreenKpi.of("overdueTasks", "超期任务", overdueTasks, "个"),
                ScreenKpi.of("rejectRate", ScreenKpi.ranged(range, "驳回率"), summary.get("rejectRate"), "%")));

        List<Map<String, Object>> heat = jdbcTemplate.queryForList(
                "SELECT dept.dept_name deptName, " +
                        "  SUM(CASE WHEN TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time) < 4 THEN 1 ELSE 0 END) b1, " +
                        "  SUM(CASE WHEN TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time) >= 4  AND TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time) < 12 THEN 1 ELSE 0 END) b2, " +
                        "  SUM(CASE WHEN TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time) >= 12 AND TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time) < 24 THEN 1 ELSE 0 END) b3, " +
                        "  SUM(CASE WHEN TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time) >= 24 AND TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time) < 72 THEN 1 ELSE 0 END) b4, " +
                        "  SUM(CASE WHEN TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time) >= 72 THEN 1 ELSE 0 END) b5, " +
                        "  COUNT(*) total " +
                        "FROM aoa_process p JOIN aoa_dept dept ON dept.dept_id = p.dept_id " +
                        "WHERE p.status_key IN " + APPROVED + " AND p.apply_time IS NOT NULL AND p.end_time IS NOT NULL " +
                        "  AND p.end_time >= ? AND " + deptFilter(scope, "dept.dept_id") + " " +
                        "GROUP BY dept.dept_id, dept.dept_name ORDER BY total DESC LIMIT 8", from);
        result.put("heatmap", ScreenNames.numbers(heat, "b1", "b2", "b3", "b4", "b5", "total"));

        List<Map<String, Object>> funnel = jdbcTemplate.queryForList(
                "SELECT p.process_type typeKey, MAX(d.dict_value) typeName, COUNT(*) total, " +
                        "  SUM(CASE WHEN p.status_key IN " + RUNNING + " THEN 1 ELSE 0 END) running, " +
                        "  SUM(CASE WHEN p.status_key IN " + APPROVED + " THEN 1 ELSE 0 END) approved, " +
                        "  SUM(CASE WHEN p.status_key IN " + REJECTED + " THEN 1 ELSE 0 END) rejected " +
                        "FROM aoa_process p " +
                        "LEFT JOIN aoa_dict d ON d.dict_model = 'process_type' AND d.dict_key = p.process_type " +
                        "WHERE p.apply_time >= ? AND " + procDept + " " +
                        "GROUP BY p.process_type ORDER BY total DESC LIMIT 8", from);
        Map<String, long[]> funnelAgg = new LinkedHashMap<>();
        for (Map<String, Object> row : funnel) {
            long[] acc = funnelAgg.computeIfAbsent(
                    ScreenNames.typeName(row.get("typeName"), row.get("typeKey")), key -> new long[4]);
            acc[0] += ScreenNames.lng(row.get("running"));
            acc[1] += ScreenNames.lng(row.get("approved"));
            acc[2] += ScreenNames.lng(row.get("rejected"));
            acc[3] += ScreenNames.lng(row.get("total"));
        }
        List<Map<String, Object>> funnelList = new ArrayList<>();
        funnelAgg.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue()[3], a.getValue()[3]))
                .forEach(entry -> {
                    long[] v = entry.getValue();
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("name", entry.getKey());
                    item.put("running", v[0]);
                    item.put("approved", v[1]);
                    item.put("rejected", v[2]);
                    item.put("total", v[3]);
                    funnelList.add(item);
                });
        result.put("funnel", funnelList);

        List<Map<String, Object>> top = jdbcTemplate.queryForList(
                "SELECT t.assignee_id approverId, " +
                        "  COALESCE(MAX(u.user_realname), MAX(u.user_name), CONCAT('用户', t.assignee_id)) approverName, " +
                        "  MAX(d.dept_name) deptName, COUNT(*) handled, " +
                        "  ROUND(AVG(TIMESTAMPDIFF(HOUR, t.create_time, t.finish_time)), 1) avgHours " +
                        "FROM aoa_process_task t " +
                        "JOIN aoa_user u ON u.user_id = t.assignee_id " +
                        "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                        "WHERE t.finish_time IS NOT NULL AND t.create_time IS NOT NULL " +
                        "  AND t.finish_time >= ? AND " + assignee + " " +
                        "GROUP BY t.assignee_id " +
                        "ORDER BY handled DESC, avgHours ASC LIMIT 10", from);
        result.put("topApprovers", ScreenNames.numbers(top, "approverId", "handled", "avgHours"));

        // 各流程类型的平均办理时长：哪一类流程最卡，一眼看出来
        List<Map<String, Object>> typeRows = jdbcTemplate.queryForList(
                "SELECT p.process_type typeKey, MAX(d.dict_value) typeName, COUNT(*) total, " +
                        "  ROUND(AVG(TIMESTAMPDIFF(HOUR, p.apply_time, p.end_time)), 1) avgHours " +
                        "FROM aoa_process p " +
                        "LEFT JOIN aoa_dict d ON d.dict_model = 'process_type' AND d.dict_key = p.process_type " +
                        "WHERE p.status_key IN " + APPROVED + " AND p.apply_time IS NOT NULL AND p.end_time IS NOT NULL " +
                        "  AND p.end_time >= ? AND " + procDept + " " +
                        "GROUP BY p.process_type ORDER BY avgHours DESC LIMIT 8", from);
        List<Map<String, Object>> typeEfficiency = new ArrayList<>();
        for (Map<String, Object> row : typeRows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", ScreenNames.typeName(row.get("typeName"), row.get("typeKey")));
            item.put("total", ScreenNames.lng(row.get("total")));
            item.put("avgHours", ScreenNames.dbl(row.get("avgHours")));
            typeEfficiency.add(item);
        }
        result.put("typeEfficiency", typeEfficiency);

        // 待办积压时长分布：存量在审流程已经卡了多久
        Map<String, Object> ageRow = jdbcTemplate.queryForMap(
                "SELECT " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, apply_time, NOW()) < 4 THEN 1 ELSE 0 END) v1, " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, apply_time, NOW()) >= 4  AND TIMESTAMPDIFF(HOUR, apply_time, NOW()) < 24 THEN 1 ELSE 0 END) v2, " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, apply_time, NOW()) >= 24 AND TIMESTAMPDIFF(HOUR, apply_time, NOW()) < 72 THEN 1 ELSE 0 END) v3, " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, apply_time, NOW()) >= 72 THEN 1 ELSE 0 END) v4 " +
                        "FROM aoa_process WHERE status_key IN " + RUNNING +
                        "  AND apply_time IS NOT NULL AND " + dept);
        result.put("pendingAge", pendingAge(ageRow));

        return result;
    }

    /** 待办积压时长分布：分档口径属于业务规则，放在后端，前端不拆桶 */
    private List<Map<String, Object>> pendingAge(Map<String, Object> row) {
        long[] values = {
                ScreenNames.lng(row.get("v1")), ScreenNames.lng(row.get("v2")),
                ScreenNames.lng(row.get("v3")), ScreenNames.lng(row.get("v4"))
        };
        String[] names = {"4 小时内", "4-24 小时", "1-3 天", "3 天以上"};
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < names.length; i++) list.add(item(names[i], values[i]));
        return list;
    }

    // ==================== 屏 3 · 考勤专项 ====================

    public Map<String, Object> attendance(ScreenScope scope, ScreenRange range) {
        // 考勤按「日期」落库，最小粒度降到天
        ScreenWindow window = ScreenWindow.atLeast(range, ScreenRange.Granularity.DAY);
        LocalDate fromDate = window.startDate();
        String dept = deptFilter(scope, "dept_id");
        String attendUser = userFilter(scope, "user_id");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("generatedAt", LocalDateTime.now().toString());
        result.put("scope", scope.scopeLabel());
        result.put("range", window.toMeta());

        Map<String, Object> stat = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) total, " +
                        " SUM(CASE WHEN status_key = '10' THEN 1 ELSE 0 END) normal, " +
                        " SUM(CASE WHEN status_key = '11' THEN 1 ELSE 0 END) late, " +
                        " SUM(CASE WHEN status_key = '12' THEN 1 ELSE 0 END) early, " +
                        " SUM(CASE WHEN status_key = '14' THEN 1 ELSE 0 END) absenteeism " +
                        "FROM aoa_attends WHERE attend_date >= ? AND " + attendUser, fromDate);
        long total = ScreenNames.lng(stat.get("total"));
        long late = ScreenNames.lng(stat.get("late"));
        long early = ScreenNames.lng(stat.get("early"));
        long absenteeism = ScreenNames.lng(stat.get("absenteeism"));
        double normalRate = ScreenNames.round1(total == 0 ? 0 : ScreenNames.lng(stat.get("normal")) * 100.0 / total);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("normalRate", normalRate);
        summary.put("late", late);
        summary.put("early", early);
        summary.put("absenteeism", absenteeism);
        summary.put("records", total);
        Map<String, Object> overtime = jdbcTemplate.queryForMap(
                "SELECT COALESCE(SUM(p.hours), 0) hours FROM aoa_process p " +
                        "WHERE p.process_type IN " + OVERTIME_TYPES + " AND p.status_key IN " + APPROVED + " " +
                        "AND p.apply_time >= ? AND " + dept, fromDate);
        double overtimeHours = ScreenNames.round1(ScreenNames.dbl(overtime.get("hours")));
        summary.put("overtimeHours", overtimeHours);
        Map<String, Object> todayRow = jdbcTemplate.queryForMap(
                "SELECT COUNT(DISTINCT user_id) count FROM aoa_attends WHERE attend_date = ? AND " + attendUser,
                LocalDate.now());
        summary.put("todayChecked", ScreenNames.lng(todayRow.get("count")));
        result.put("summary", summary);
        result.put("kpi", ScreenKpi.list(
                ScreenKpi.of("normalRate", ScreenKpi.ranged(range, "出勤率"), normalRate, "%"),
                ScreenKpi.of("late", "迟到", late, "次"),
                ScreenKpi.of("early", "早退", early, "次"),
                ScreenKpi.of("absenteeism", "旷工", absenteeism, "次"),
                ScreenKpi.of("overtimeHours", ScreenKpi.ranged(range, "加班"), overtimeHours, "小时")));

        List<Map<String, Object>> deptRows = jdbcTemplate.queryForList(
                "SELECT d.dept_name deptName, COUNT(*) total, " +
                        "  SUM(CASE WHEN a.status_key = '10' THEN 1 ELSE 0 END) normal " +
                        "FROM aoa_attends a " +
                        "JOIN aoa_user u ON u.user_id = a.user_id " +
                        "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                        "WHERE a.attend_date >= ? AND " + userFilter(scope, "a.user_id") + " " +
                        "GROUP BY d.dept_id, d.dept_name ORDER BY total DESC LIMIT 8", fromDate);
        List<Map<String, Object>> deptRank = new ArrayList<>();
        for (Map<String, Object> row : deptRows) {
            long deptTotal = ScreenNames.lng(row.get("total"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("deptName", defaultName(ScreenNames.str(row.get("deptName")), "未分配"));
            item.put("total", deptTotal);
            item.put("normalRate", ScreenNames.round1(deptTotal == 0 ? 0 : ScreenNames.lng(row.get("normal")) * 100.0 / deptTotal));
            deptRank.add(item);
        }
        deptRank.sort((a, b) -> Double.compare(ScreenNames.dbl(b.get("normalRate")), ScreenNames.dbl(a.get("normalRate"))));
        result.put("deptAttendance", deptRank);

        List<Map<String, Object>> periodRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("attend_date") + " label, COUNT(*) total, " +
                        "  SUM(CASE WHEN status_key = '10' THEN 1 ELSE 0 END) normal " +
                        "FROM aoa_attends " +
                        "WHERE attend_date >= ? AND " + attendUser + " " +
                        "GROUP BY label ORDER BY label ASC", fromDate);
        List<Map<String, Object>> trendList = new ArrayList<>();
        for (Map<String, Object> row : window.aligned(periodRows, "total", "normal")) {
            long bucketTotal = ScreenNames.lng(row.get("total"));
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("normalRate", ScreenNames.round1(bucketTotal == 0 ? 0
                    : ScreenNames.lng(row.get("normal")) * 100.0 / bucketTotal));
            trendList.add(item);
        }
        result.put("trend", trendList);

        // 异常考勤趋势：迟到 / 早退 / 旷工随时间维度的变化，配合出勤率看异常集中在哪
        List<Map<String, Object>> exceptRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("attend_date") + " label, " +
                        "  SUM(CASE WHEN status_key = '11' THEN 1 ELSE 0 END) late, " +
                        "  SUM(CASE WHEN status_key = '12' THEN 1 ELSE 0 END) early, " +
                        "  SUM(CASE WHEN status_key = '14' THEN 1 ELSE 0 END) absenteeism " +
                        "FROM aoa_attends " +
                        "WHERE attend_date >= ? AND " + attendUser + " " +
                        "GROUP BY label", fromDate);
        result.put("exceptTrend", window.aligned(exceptRows, "late", "early", "absenteeism"));

        // 各部门加班时长排行（加班走 aoa_process 的加班申请）
        List<Map<String, Object>> overtimeRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(d.dept_name, '未分配') deptName, " +
                        "  COALESCE(SUM(p.hours), 0) hours, COUNT(*) count " +
                        "FROM aoa_process p " +
                        "JOIN aoa_user u ON u.user_id = p.user_id " +
                        "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                        "WHERE p.process_type IN " + OVERTIME_TYPES + " AND p.status_key IN " + APPROVED + " " +
                        "  AND p.apply_time >= ? AND " + deptFilter(scope, "u.dept_id") + " " +
                        "GROUP BY d.dept_id, d.dept_name ORDER BY hours DESC LIMIT 8", fromDate);
        result.put("deptOvertime", ScreenNames.numbers(overtimeRows, "hours", "count"));

        return result;
    }

    // ==================== 屏 4 · AI 使用监控 ====================

    public Map<String, Object> ai(ScreenScope scope, ScreenRange range) {
        ScreenWindow window = ScreenWindow.of(range);
        LocalDateTime from = window.start();
        String auditUser = userFilter(scope, "user_id");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("generatedAt", LocalDateTime.now().toString());
        result.put("scope", scope.scopeLabel());
        result.put("range", window.toMeta());

        Map<String, Object> stat = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) calls, SUM(CASE WHEN status = 1 THEN 1 ELSE 0 END) success, " +
                        "  ROUND(AVG(CAST(extra->>'$.durationMs' AS DECIMAL(12,2))), 0) avgMs " +
                        "FROM aoa_audit WHERE model IN " + AI_MODELS + " AND create_time >= ? AND " + auditUser, from);
        long calls = ScreenNames.lng(stat.get("calls"));
        Map<String, Object> usage = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) asks, COALESCE(SUM(CEIL(CHAR_LENGTH(content) / 1.6)), 0) tokens " +
                        "FROM aoa_ai_message WHERE create_time >= ? AND " + userFilter(scope, "user_id"), from);
        long asks = ScreenNames.lng(usage.get("asks"));
        double successRate = ScreenNames.round1(calls == 0 ? 0 : ScreenNames.lng(stat.get("success")) * 100.0 / calls);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("calls", calls);
        summary.put("asks", asks);
        summary.put("successRate", successRate);
        summary.put("avgMs", ScreenNames.lng(stat.get("avgMs")));
        summary.put("tokens", ScreenNames.lng(usage.get("tokens")));
        summary.put("tokensEstimated", true);
        result.put("summary", summary);
        result.put("kpi", ScreenKpi.list(
                ScreenKpi.of("calls", ScreenKpi.ranged(range, "AI 调用"), calls, "次"),
                ScreenKpi.stateful("successRate", "成功率", successRate, "%",
                        calls > 0 && successRate < 80 ? "danger" : "ok"),
                ScreenKpi.of("avgMs", "平均响应", summary.get("avgMs"), "ms"),
                ScreenKpi.of("tokens", ScreenKpi.ranged(range, "Token 消耗"), summary.get("tokens"), ""),
                ScreenKpi.of("asks", ScreenKpi.ranged(range, "提问"), asks, "条")));

        List<Map<String, Object>> trendRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("a.create_time") + " label, COUNT(*) calls " +
                        "FROM aoa_audit a WHERE a.model IN " + AI_MODELS + " AND a.create_time >= ? " +
                        "  AND " + userFilter(scope, "a.user_id") + " GROUP BY label", from);
        result.put("trend", window.aligned(trendRows, "calls"));

        List<Map<String, Object>> capabilityRows = jdbcTemplate.queryForList(
                "SELECT model, " +
                        "  COALESCE(NULLIF(extra->>'$.toolLabel', ''), " +
                        "    CASE WHEN model = 'AI智能体' THEN '智能体任务' " +
                        "         WHEN model = 'AI工具箱' THEN '工具调用' ELSE 'AI对话' END) capability, " +
                        "  COUNT(*) count, SUM(CASE WHEN status = 1 THEN 1 ELSE 0 END) success " +
                        "FROM aoa_audit WHERE model IN " + AI_MODELS + " AND create_time >= ? AND " + auditUser + " " +
                        "GROUP BY model, capability ORDER BY count DESC LIMIT 10", from);
        List<Map<String, Object>> capabilities = new ArrayList<>();
        for (Map<String, Object> row : ScreenNames.numbers(capabilityRows, "count", "success")) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("capability", ScreenNames.brief(ScreenNames.str(row.get("capability"))));
            item.put("model", ScreenNames.str(row.get("model")));
            capabilities.add(item);
        }
        result.put("capabilities", capabilities);

        // 各能力的表现：调用量 / 平均耗时 / 成功率，前端按这三个字段直接渲染
        List<Map<String, Object>> perfRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(NULLIF(extra->>'$.toolLabel', ''), " +
                        "    CASE WHEN model = 'AI智能体' THEN '智能体任务' " +
                        "         WHEN model = 'AI工具箱' THEN '工具调用' ELSE 'AI对话' END) capability, " +
                        "  COUNT(*) calls, " +
                        "  ROUND(AVG(CAST(extra->>'$.durationMs' AS DECIMAL(12,2))), 0) avgMs, " +
                        "  ROUND(SUM(CASE WHEN status = 1 THEN 1 ELSE 0 END) * 100.0 / COUNT(*), 1) successRate " +
                        "FROM aoa_audit WHERE model IN " + AI_MODELS + " AND create_time >= ? AND " + auditUser + " " +
                        "GROUP BY capability ORDER BY calls DESC LIMIT 8", from);
        List<Map<String, Object>> capabilityPerf = new ArrayList<>();
        for (Map<String, Object> row : perfRows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("capability", ScreenNames.brief(ScreenNames.str(row.get("capability"))));
            item.put("calls", ScreenNames.lng(row.get("calls")));
            item.put("avgMs", ScreenNames.lng(row.get("avgMs")));
            item.put("successRate", ScreenNames.dbl(row.get("successRate")));
            capabilityPerf.add(item);
        }
        result.put("capabilityPerf", capabilityPerf);

        List<Map<String, Object>> modeRows = jdbcTemplate.queryForList(
                "SELECT mode, COUNT(*) count FROM aoa_ai_conversation " +
                        "WHERE " + userFilter(scope, "user_id") + " AND create_time >= ? " +
                        "GROUP BY mode ORDER BY count DESC", from);
        List<Map<String, Object>> modes = new ArrayList<>();
        for (Map<String, Object> row : modeRows) {
            String key = ScreenNames.str(row.get("mode"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", ScreenNames.MODE_NAME.getOrDefault(key, key));
            item.put("value", ScreenNames.lng(row.get("count")));
            modes.add(item);
        }
        // 占比在后端算好：前端只渲染，不自己除以总数
        long modeTotal = modes.stream().mapToLong(m -> ScreenNames.lng(m.get("value"))).sum();
        for (Map<String, Object> item : modes) {
            long value = ScreenNames.lng(item.get("value"));
            item.put("percent", ScreenNames.round1(modeTotal == 0 ? 0 : value * 100.0 / modeTotal));
        }
        result.put("modes", modes);

        return result;
    }

    // ==================== 实时审批流水 ====================

    public List<Map<String, Object>> stream(ScreenScope scope, int limit) {
        int size = Math.min(Math.max(limit, 1), 50);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT p.process_id processId, p.process_name processName, " +
                        "  DATE_FORMAT(p.apply_time, '%Y-%m-%d %H:%i') applyTime, " +
                        "  COALESCE(u.user_realname, u.user_name, '未知') applicant, " +
                        "  d.dept_name deptName, " +
                        "  sd.dict_value statusName, sd.dict_color statusColor, p.status_key statusKey, " +
                        "  td.dict_value typeName, p.process_type typeKey " +
                        "FROM aoa_process p " +
                        "LEFT JOIN aoa_user u ON u.user_id = p.user_id " +
                        "LEFT JOIN aoa_dept d ON d.dept_id = p.dept_id " +
                        "LEFT JOIN aoa_dict sd ON sd.dict_model = 'process_status' AND sd.dict_key = p.status_key " +
                        "LEFT JOIN aoa_dict td ON td.dict_model = 'process_type' AND td.dict_key = p.process_type " +
                        "WHERE " + deptFilter(scope, "p.dept_id") + " " +
                        "ORDER BY p.apply_time DESC LIMIT ?", size);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("typeName", ScreenNames.typeName(row.get("typeName"), row.get("typeKey")));
            item.put("statusName", ScreenNames.statusName(row.get("statusName"), row.get("statusKey")));
            item.put("processId", ScreenNames.lng(row.get("processId")));
            list.add(item);
        }
        return list;
    }

    // ==================== 数据范围过滤 ====================

    /** 流程 / 用户表按部门过滤：ORG 恒真，DEPT 限定本部门及子部门 */
    private String deptFilter(ScreenScope scope, String deptColumn) {
        if (scope.isOrg()) return " 1=1 ";
        List<Long> ids = scopeResolver.resolveDeptIds(scope.deptId());
        if (ids.isEmpty()) return " 1=0 ";
        return deptColumn + " IN (" + join(ids) + ") ";
    }

    /** 考勤 / 审计 / 任务表按「人」过滤：本部门（含子部门）的人 */
    private String userFilter(ScreenScope scope, String userColumn) {
        if (scope.isOrg()) return " 1=1 ";
        List<Long> ids = scopeResolver.resolveDeptIds(scope.deptId());
        if (ids.isEmpty()) return " 1=0 ";
        return userColumn + " IN (SELECT u.user_id FROM aoa_user u WHERE u.dept_id IN (" + join(ids) + ")) ";
    }

    private static String join(List<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ids.get(i));
        }
        return sb.toString();
    }

    /** 按中文名合并同名流程类型（新旧 process_type 并存） */
    private List<Map<String, Object>> mergeByName(List<Map<String, Object>> rows) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            counts.merge(ScreenNames.typeName(row.get("typeName"), row.get("typeKey")),
                    ScreenNames.lng(row.get("count")), Long::sum);
        }
        List<Map<String, Object>> list = new ArrayList<>();
        counts.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .forEach(entry -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("name", entry.getKey());
                    item.put("value", entry.getValue());
                    list.add(item);
                });
        return list;
    }

    private String defaultName(String value, String fallback) {
        return value.isEmpty() ? fallback : value;
    }

    private static Map<String, Object> item(String name, long value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", name);
        map.put("value", value);
        return map;
    }
}
