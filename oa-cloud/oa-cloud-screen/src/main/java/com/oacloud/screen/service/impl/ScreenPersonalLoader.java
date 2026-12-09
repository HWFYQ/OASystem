package com.oacloud.screen.service.impl;

import com.oacloud.screen.support.ScreenKpi;
import com.oacloud.screen.support.ScreenNames;
import com.oacloud.screen.support.ScreenRange;
import com.oacloud.screen.support.ScreenScope;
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
 * 个人工作台版的数据加载（普通员工 / 实习生等 {@code data_scope=SELF} 的角色）。
 *
 * <p>与运营版的区别不是「同一份数据换个人看」，而是指标本身就换了一套：
 * 运营版看组织运转（部门效率、全员考勤），个人版只看自己的流程、待办、考勤与 AI 用量，
 * 不呈现任何同事维度的排行数据。</p>
 */
// @Component：注册为 Spring Bean（无接口，直接注入使用）
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@Component
@RequiredArgsConstructor
public class ScreenPersonalLoader {

    private static final String RUNNING = "('20','24','25','26','1')";
    private static final String APPROVED = "('21','2')";
    private static final String REJECTED = "('22','3')";
    private static final String AI_MODELS = "('AI工具箱','AI智能体')";
    private static final String OVERTIME_TYPES = "('23','overtime')";

    private final JdbcTemplate jdbcTemplate;

    // ==================== 屏 1 · 我的流程 ====================

    public Map<String, Object> overview(ScreenScope scope, ScreenRange range) {
        ScreenWindow window = ScreenWindow.of(range);
        LocalDateTime from = window.start();
        Long userId = scope.userId();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("generatedAt", LocalDateTime.now().toString());
        result.put("scope", scope.scopeLabel());
        result.put("range", window.toMeta());

        Map<String, Object> head = jdbcTemplate.queryForMap(
                "SELECT " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE user_id = ? AND status_key IN " + RUNNING + ") myRunning, " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE user_id = ? AND status_key IN " + APPROVED + ") myFinished, " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE user_id = ? AND status_key IN " + REJECTED + ") myRejected, " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE user_id = ?) myTotal, " +
                        "(SELECT ROUND(AVG(TIMESTAMPDIFF(HOUR, apply_time, end_time)), 1) FROM aoa_process " +
                        "   WHERE user_id = ? AND status_key IN " + APPROVED + " " +
                        "     AND apply_time IS NOT NULL AND end_time IS NOT NULL) myAvgHours, " +
                        "(SELECT COUNT(*) FROM aoa_process WHERE user_id = ? AND apply_time >= ?) startedInRange",
                userId, userId, userId, userId, userId, userId, from);
        long myRunning = ScreenNames.lng(head.get("myRunning"));
        long myFinished = ScreenNames.lng(head.get("myFinished"));
        long myTotal = ScreenNames.lng(head.get("myTotal"));
        double myAvgHours = ScreenNames.dbl(head.get("myAvgHours"));
        long startedInRange = ScreenNames.lng(head.get("startedInRange"));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("myRunning", myRunning);
        summary.put("myFinished", myFinished);
        summary.put("myRejected", ScreenNames.lng(head.get("myRejected")));
        summary.put("myTotal", myTotal);
        summary.put("myAvgHours", myAvgHours);
        summary.put("startedInRange", startedInRange);
        result.put("summary", summary);
        result.put("kpi", ScreenKpi.list(
                ScreenKpi.of("myRunning", "我发起在审", myRunning, "单"),
                ScreenKpi.of("myFinished", "我已办结", myFinished, "单"),
                ScreenKpi.of("myAvgHours", "我的平均办理", myAvgHours, "小时"),
                ScreenKpi.of("startedInRange", ScreenKpi.ranged(range, "我发起"), startedInRange, "单"),
                ScreenKpi.of("myTotal", "我发起总数", myTotal, "单")));

        // 我发起 / 我办结（按所选时间维度分桶）
        List<Map<String, Object>> startedRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("p.apply_time") + " label, COUNT(*) value " +
                        "FROM aoa_process p WHERE p.user_id = ? AND p.apply_time >= ? GROUP BY label", userId, from);
        List<Map<String, Object>> finishedRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("p.end_time") + " label, COUNT(*) value " +
                        "FROM aoa_process p WHERE p.user_id = ? AND p.status_key IN " + APPROVED + " " +
                        "  AND p.end_time >= ? GROUP BY label", userId, from);
        result.put("trend", window.merge(startedRows, "started", finishedRows, "finished"));

        // 我发起的流程类型分布
        List<Map<String, Object>> types = jdbcTemplate.queryForList(
                "SELECT p.process_type typeKey, MAX(d.dict_value) typeName, COUNT(*) count " +
                        "FROM aoa_process p " +
                        "LEFT JOIN aoa_dict d ON d.dict_model = 'process_type' AND d.dict_key = p.process_type " +
                        "WHERE p.user_id = ? AND p.apply_time >= ? " +
                        "GROUP BY p.process_type ORDER BY count DESC", userId, from);
        result.put("typeDistribution", mergeTypeByName(types));

        // 我发起流程的状态构成
        Map<String, Object> status = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) total, " +
                        " SUM(CASE WHEN status_key IN " + RUNNING + " THEN 1 ELSE 0 END) running, " +
                        " SUM(CASE WHEN status_key IN " + APPROVED + " THEN 1 ELSE 0 END) approved, " +
                        " SUM(CASE WHEN status_key IN " + REJECTED + " THEN 1 ELSE 0 END) rejected " +
                        "FROM aoa_process WHERE user_id = ? AND apply_time >= ?", userId, from);
        long total = ScreenNames.lng(status.get("total"));
        long running = ScreenNames.lng(status.get("running"));
        long approved = ScreenNames.lng(status.get("approved"));
        long rejected = ScreenNames.lng(status.get("rejected"));
        long other = Math.max(total - running - approved - rejected, 0);
        List<Map<String, Object>> statusList = new ArrayList<>();
        statusList.add(item("进行中", running));
        statusList.add(item("已通过", approved));
        statusList.add(item("已驳回", rejected));
        if (other > 0) statusList.add(item("已撤销", other));
        result.put("statusDistribution", statusList);

        // 我最近的流程（大屏滚动列表）
        List<Map<String, Object>> recent = jdbcTemplate.queryForList(
                "SELECT DATE_FORMAT(p.apply_time, '%Y-%m-%d %H:%i') applyTime, " +
                        "  sd.dict_value statusName, p.status_key statusKey, " +
                        "  td.dict_value typeName, p.process_type typeKey " +
                        "FROM aoa_process p " +
                        "LEFT JOIN aoa_dict sd ON sd.dict_model = 'process_status' AND sd.dict_key = p.status_key " +
                        "LEFT JOIN aoa_dict td ON td.dict_model = 'process_type' AND td.dict_key = p.process_type " +
                        "WHERE p.user_id = ? AND p.apply_time >= ? " +
                        "ORDER BY p.apply_time DESC LIMIT 12", userId, from);
        List<Map<String, Object>> recentList = new ArrayList<>();
        for (Map<String, Object> row : recent) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("applyTime", ScreenNames.str(row.get("applyTime")));
            map.put("typeName", ScreenNames.typeName(row.get("typeName"), row.get("typeKey")));
            map.put("statusName", ScreenNames.statusName(row.get("statusName"), row.get("statusKey")));
            recentList.add(map);
        }
        result.put("recentProcesses", recentList);

        // ---- 地区分布：个人版地图仍呈现全公司分布，并高亮我所在的地区 ----
        List<Map<String, Object>> regionRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(NULLIF(d.region, ''), '未分配') region, " +
                        "  (SELECT COUNT(*) FROM aoa_user u2 WHERE u2.dept_id = d.dept_id " +
                        "     AND u2.user_isoffice = 1 AND u2.account_status = 'ACTIVE') headcount, " +
                        "  COUNT(p.process_id) started, " +
                        "  SUM(CASE WHEN p.status_key IN " + RUNNING + " THEN 1 ELSE 0 END) pending, " +
                        "  SUM(CASE WHEN p.status_key IN " + APPROVED + " THEN 1 ELSE 0 END) finished " +
                        "FROM aoa_dept d " +
                        "LEFT JOIN aoa_process p ON p.dept_id = d.dept_id AND p.apply_time >= ? " +
                        "GROUP BY d.dept_id, d.region", from);
        Map<String, Object> region = new LinkedHashMap<>();
        region.put("items", ScreenSeries.regionStats(regionRows));
        region.put("selfRegion", selfRegion(userId));
        result.put("regionDistribution", region);

        // ---- 我发起的各类型状态堆叠：哪一类卡在我这儿 ----
        List<Map<String, Object>> stackRows = jdbcTemplate.queryForList(
                "SELECT MAX(d.dict_value) typeName, p.process_type typeKey, COUNT(*) total, " +
                        "  SUM(CASE WHEN p.status_key IN " + RUNNING + " THEN 1 ELSE 0 END) running, " +
                        "  SUM(CASE WHEN p.status_key IN " + APPROVED + " THEN 1 ELSE 0 END) approved, " +
                        "  SUM(CASE WHEN p.status_key IN " + REJECTED + " THEN 1 ELSE 0 END) rejected " +
                        "FROM aoa_process p " +
                        "LEFT JOIN aoa_dict d ON d.dict_model = 'process_type' AND d.dict_key = p.process_type " +
                        "WHERE p.user_id = ? AND p.apply_time >= ? " +
                        "GROUP BY p.process_type ORDER BY total DESC LIMIT 6", userId, from);
        result.put("typeStack", ScreenSeries.stack(stackRows, "typeName", "typeKey",
                new String[]{"running", "approved", "rejected"},
                new String[]{"在审", "已通过", "已驳回"}));

        // ---- 我的考勤构成（10 正常 / 11 迟到 / 12 早退 / 13 请假 / 14 旷工） ----
        Map<String, Object> myAttend = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) total, " +
                        "  SUM(CASE WHEN status_key = '10' THEN 1 ELSE 0 END) normal, " +
                        "  SUM(CASE WHEN status_key = '11' THEN 1 ELSE 0 END) late, " +
                        "  SUM(CASE WHEN status_key = '12' THEN 1 ELSE 0 END) early, " +
                        "  SUM(CASE WHEN status_key = '13' THEN 1 ELSE 0 END) leaveCount, " +
                        "  SUM(CASE WHEN status_key = '14' THEN 1 ELSE 0 END) absenteeism " +
                        "FROM aoa_attends WHERE user_id = ? AND attend_date >= ?", userId, window.startDate());
        Map<String, Object> attendRow = new LinkedHashMap<>(myAttend);
        attendRow.put("category", "我的打卡");
        result.put("attendComposition", ScreenSeries.stack(List.of(attendRow), "category", "category",
                new String[]{"normal", "late", "early", "leaveCount", "absenteeism"},
                new String[]{"正常", "迟到", "早退", "请假", "旷工"}));

        return result;
    }

    /** 我所在部门的地区：个人版地图上要高亮这个点 */
    private String selfRegion(Long userId) {
        List<String> rows = jdbcTemplate.queryForList(
                "SELECT COALESCE(NULLIF(d.region, ''), '') region FROM aoa_user u " +
                        "LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id WHERE u.user_id = ?",
                String.class, userId);
        return rows.isEmpty() ? "" : ScreenNames.str(rows.get(0));
    }

    // ==================== 屏 2 · 待我审批 ====================

    public Map<String, Object> approval(ScreenScope scope, ScreenRange range) {
        ScreenWindow window = ScreenWindow.of(range);
        LocalDateTime from = window.start();
        Long userId = scope.userId();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("generatedAt", LocalDateTime.now().toString());
        result.put("scope", scope.scopeLabel());
        result.put("range", window.toMeta());

        Map<String, Object> head = jdbcTemplate.queryForMap(
                "SELECT " +
                        "(SELECT COUNT(*) FROM aoa_process_task WHERE assignee_id = ? AND status = 'PENDING') myPending, " +
                        "(SELECT COUNT(*) FROM aoa_process_task WHERE assignee_id = ? AND status = 'PENDING' " +
                        "   AND timeout_at IS NOT NULL AND timeout_at < NOW()) myOverdue, " +
                        "(SELECT COUNT(*) FROM aoa_process_task WHERE assignee_id = ? AND finish_time IS NOT NULL " +
                        "   AND finish_time >= ?) myHandled, " +
                        "(SELECT ROUND(AVG(TIMESTAMPDIFF(HOUR, create_time, finish_time)), 1) FROM aoa_process_task " +
                        "   WHERE assignee_id = ? AND finish_time IS NOT NULL AND create_time IS NOT NULL " +
                        "     AND finish_time >= ?) myAvgHours",
                userId, userId, userId, from, userId, from);
        long myPending = ScreenNames.lng(head.get("myPending"));
        long myOverdue = ScreenNames.lng(head.get("myOverdue"));
        long myHandled = ScreenNames.lng(head.get("myHandled"));
        double myAvgHours = ScreenNames.dbl(head.get("myAvgHours"));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("myPending", myPending);
        summary.put("myOverdue", myOverdue);
        summary.put("myHandled", myHandled);
        summary.put("myAvgHours", myAvgHours);
        result.put("summary", summary);
        result.put("kpi", ScreenKpi.list(
                ScreenKpi.of("myPending", "待我处理", myPending, "单"),
                ScreenKpi.of("myOverdue", "超期未处理", myOverdue, "单"),
                ScreenKpi.of("myHandled", ScreenKpi.ranged(range, "已处理"), myHandled, "单"),
                ScreenKpi.of("myAvgHours", ScreenKpi.ranged(range, "平均审批"), myAvgHours, "小时")));

        // 我的审批时效分布
        Map<String, Object> buckets = jdbcTemplate.queryForMap(
                "SELECT " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, create_time, finish_time) < 4 THEN 1 ELSE 0 END) b1, " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, create_time, finish_time) >= 4  AND TIMESTAMPDIFF(HOUR, create_time, finish_time) < 12 THEN 1 ELSE 0 END) b2, " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, create_time, finish_time) >= 12 AND TIMESTAMPDIFF(HOUR, create_time, finish_time) < 24 THEN 1 ELSE 0 END) b3, " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, create_time, finish_time) >= 24 AND TIMESTAMPDIFF(HOUR, create_time, finish_time) < 72 THEN 1 ELSE 0 END) b4, " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, create_time, finish_time) >= 72 THEN 1 ELSE 0 END) b5 " +
                        "FROM aoa_process_task " +
                        "WHERE assignee_id = ? AND finish_time IS NOT NULL AND create_time IS NOT NULL " +
                        "  AND finish_time >= ?", userId, from);
        List<Map<String, Object>> durationList = new ArrayList<>();
        long[] values = {
                ScreenNames.lng(buckets.get("b1")), ScreenNames.lng(buckets.get("b2")),
                ScreenNames.lng(buckets.get("b3")), ScreenNames.lng(buckets.get("b4")),
                ScreenNames.lng(buckets.get("b5"))
        };
        for (int i = 0; i < ScreenNames.DURATION_BUCKETS.length; i++) {
            durationList.add(item(ScreenNames.DURATION_BUCKETS[i], values[i]));
        }
        result.put("durationDistribution", durationList);

        // 我处理过的流程类型分布
        List<Map<String, Object>> handled = jdbcTemplate.queryForList(
                "SELECT p.process_type typeKey, MAX(d.dict_value) typeName, COUNT(*) count " +
                        "FROM aoa_process_task t " +
                        "JOIN aoa_process p ON p.process_id = t.process_id " +
                        "LEFT JOIN aoa_dict d ON d.dict_model = 'process_type' AND d.dict_key = p.process_type " +
                        "WHERE t.assignee_id = ? AND t.finish_time IS NOT NULL AND t.finish_time >= ? " +
                        "GROUP BY p.process_type ORDER BY count DESC", userId, from);
        result.put("typeHandled", mergeTypeByName(handled));

        // 待我处理的任务（大屏滚动列表）
        List<Map<String, Object>> pending = jdbcTemplate.queryForList(
                "SELECT p.process_name processName, " +
                        "  DATE_FORMAT(t.create_time, '%m-%d %H:%i') arriveTime, " +
                        "  COALESCE(u.user_realname, u.user_name, '未知') applicant, " +
                        "  td.dict_value typeName, p.process_type typeKey, " +
                        "  CASE WHEN t.timeout_at IS NOT NULL AND t.timeout_at < NOW() THEN 1 ELSE 0 END overdue " +
                        "FROM aoa_process_task t " +
                        "JOIN aoa_process p ON p.process_id = t.process_id " +
                        "LEFT JOIN aoa_user u ON u.user_id = p.user_id " +
                        "LEFT JOIN aoa_dict td ON td.dict_model = 'process_type' AND td.dict_key = p.process_type " +
                        "WHERE t.assignee_id = ? AND t.status = 'PENDING' " +
                        "ORDER BY t.create_time DESC LIMIT 12", userId);
        List<Map<String, Object>> pendingList = new ArrayList<>();
        for (Map<String, Object> row : pending) {
            Map<String, Object> map = new LinkedHashMap<>(row);
            map.put("typeName", ScreenNames.typeName(row.get("typeName"), row.get("typeKey")));
            map.put("overdue", ScreenNames.lng(row.get("overdue")) == 1);
            pendingList.add(map);
        }
        result.put("pendingTasks", pendingList);

        // 我的处理量趋势：按所选时间维度分桶
        List<Map<String, Object>> handledRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("finish_time") + " label, COUNT(*) value " +
                        "FROM aoa_process_task " +
                        "WHERE assignee_id = ? AND finish_time IS NOT NULL AND finish_time >= ? " +
                        "GROUP BY label", userId, from);
        result.put("handledTrend", window.aligned(handledRows, "value"));

        // 我的待办积压时长分布
        Map<String, Object> ageRow = jdbcTemplate.queryForMap(
                "SELECT " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, create_time, NOW()) < 4 THEN 1 ELSE 0 END) v1, " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, create_time, NOW()) >= 4  AND TIMESTAMPDIFF(HOUR, create_time, NOW()) < 24 THEN 1 ELSE 0 END) v2, " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, create_time, NOW()) >= 24 AND TIMESTAMPDIFF(HOUR, create_time, NOW()) < 72 THEN 1 ELSE 0 END) v3, " +
                        " SUM(CASE WHEN TIMESTAMPDIFF(HOUR, create_time, NOW()) >= 72 THEN 1 ELSE 0 END) v4 " +
                        "FROM aoa_process_task " +
                        "WHERE assignee_id = ? AND status = 'PENDING' AND create_time IS NOT NULL", userId);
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

    // ==================== 屏 3 · 我的考勤 ====================

    public Map<String, Object> attendance(ScreenScope scope, ScreenRange range) {
        // 考勤按「日期」落库，最小粒度降到天
        ScreenWindow window = ScreenWindow.atLeast(range, ScreenRange.Granularity.DAY);
        LocalDate fromDate = window.startDate();
        Long userId = scope.userId();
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
                        "FROM aoa_attends WHERE user_id = ? AND attend_date >= ?", userId, fromDate);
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
                        "WHERE p.user_id = ? AND p.process_type IN " + OVERTIME_TYPES + " " +
                        "AND p.status_key IN " + APPROVED + " AND p.apply_time >= ?", userId, fromDate);
        double overtimeHours = ScreenNames.round1(ScreenNames.dbl(overtime.get("hours")));
        summary.put("overtimeHours", overtimeHours);
        result.put("summary", summary);
        result.put("kpi", ScreenKpi.list(
                ScreenKpi.of("normalRate", ScreenKpi.ranged(range, "出勤率"), normalRate, "%"),
                ScreenKpi.of("late", "迟到", late, "次"),
                ScreenKpi.of("early", "早退", early, "次"),
                ScreenKpi.of("absenteeism", "旷工", absenteeism, "次"),
                ScreenKpi.of("overtimeHours", ScreenKpi.ranged(range, "加班"), overtimeHours, "小时")));

        // 我的考勤构成（环形图）
        List<Map<String, Object>> statusList = new ArrayList<>();
        statusList.add(item("正常", Math.max(total - late - early - absenteeism, 0)));
        statusList.add(item("迟到", late));
        statusList.add(item("早退", early));
        statusList.add(item("旷工", absenteeism));
        result.put("statusDistribution", statusList);

        // 出勤率趋势（按所选时间维度分桶）
        List<Map<String, Object>> periodRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("attend_date") + " label, COUNT(*) total, " +
                        "  SUM(CASE WHEN status_key = '10' THEN 1 ELSE 0 END) normal " +
                        "FROM aoa_attends " +
                        "WHERE user_id = ? AND attend_date >= ? " +
                        "GROUP BY label ORDER BY label ASC", userId, fromDate);
        List<Map<String, Object>> trendList = new ArrayList<>();
        for (Map<String, Object> row : window.aligned(periodRows, "total", "normal")) {
            long bucketTotal = ScreenNames.lng(row.get("total"));
            Map<String, Object> map = new LinkedHashMap<>(row);
            map.put("normalRate", ScreenNames.round1(bucketTotal == 0 ? 0
                    : ScreenNames.lng(row.get("normal")) * 100.0 / bucketTotal));
            trendList.add(map);
        }
        result.put("trend", trendList);

        // 我最近的考勤记录（滚动列表）
        List<Map<String, Object>> recent = jdbcTemplate.queryForList(
                "SELECT DATE_FORMAT(attend_date, '%Y-%m-%d') label, status_key statusKey " +
                        "FROM aoa_attends WHERE user_id = ? ORDER BY attend_date DESC LIMIT 20", userId);
        List<Map<String, Object>> recentList = new ArrayList<>();
        for (Map<String, Object> row : recent) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("label", ScreenNames.str(row.get("label")));
            map.put("statusName", ScreenNames.attendStatusName(row.get("statusKey")));
            recentList.add(map);
        }
        result.put("recentRecords", recentList);

        // 我的异常考勤趋势：迟到 / 早退 / 旷工
        List<Map<String, Object>> exceptRows = jdbcTemplate.queryForList(
                "SELECT " + window.labelExpr("attend_date") + " label, " +
                        "  SUM(CASE WHEN status_key = '11' THEN 1 ELSE 0 END) late, " +
                        "  SUM(CASE WHEN status_key = '12' THEN 1 ELSE 0 END) early, " +
                        "  SUM(CASE WHEN status_key = '14' THEN 1 ELSE 0 END) absenteeism " +
                        "FROM aoa_attends " +
                        "WHERE user_id = ? AND attend_date >= ? " +
                        "GROUP BY label", userId, fromDate);
        result.put("exceptTrend", window.aligned(exceptRows, "late", "early", "absenteeism"));

        return result;
    }

    // ==================== 屏 4 · 我的 AI 使用 ====================

    public Map<String, Object> ai(ScreenScope scope, ScreenRange range) {
        ScreenWindow window = ScreenWindow.of(range);
        LocalDateTime from = window.start();
        Long userId = scope.userId();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("generatedAt", LocalDateTime.now().toString());
        result.put("scope", scope.scopeLabel());
        result.put("range", window.toMeta());

        Map<String, Object> stat = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) calls, SUM(CASE WHEN status = 1 THEN 1 ELSE 0 END) success, " +
                        "  ROUND(AVG(CAST(extra->>'$.durationMs' AS DECIMAL(12,2))), 0) avgMs " +
                        "FROM aoa_audit WHERE model IN " + AI_MODELS + " AND create_time >= ? AND user_id = ?", from, userId);
        long calls = ScreenNames.lng(stat.get("calls"));
        Map<String, Object> usage = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) asks, COALESCE(SUM(CEIL(CHAR_LENGTH(content) / 1.6)), 0) tokens " +
                        "FROM aoa_ai_message WHERE create_time >= ? AND user_id = ?", from, userId);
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
                        "FROM aoa_audit a WHERE a.model IN " + AI_MODELS + " AND a.user_id = ? " +
                        "  AND a.create_time >= ? GROUP BY label", userId, from);
        result.put("trend", window.aligned(trendRows, "calls"));

        List<Map<String, Object>> capabilityRows = jdbcTemplate.queryForList(
                "SELECT model, " +
                        "  COALESCE(NULLIF(extra->>'$.toolLabel', ''), " +
                        "    CASE WHEN model = 'AI智能体' THEN '智能体任务' " +
                        "         WHEN model = 'AI工具箱' THEN '工具调用' ELSE 'AI对话' END) capability, " +
                        "  COUNT(*) count, SUM(CASE WHEN status = 1 THEN 1 ELSE 0 END) success " +
                        "FROM aoa_audit WHERE model IN " + AI_MODELS + " AND create_time >= ? AND user_id = ? " +
                        "GROUP BY model, capability ORDER BY count DESC LIMIT 10", from, userId);
        List<Map<String, Object>> capabilities = new ArrayList<>();
        for (Map<String, Object> row : ScreenNames.numbers(capabilityRows, "count", "success")) {
            Map<String, Object> map = new LinkedHashMap<>(row);
            map.put("capability", ScreenNames.brief(ScreenNames.str(row.get("capability"))));
            map.put("model", ScreenNames.str(row.get("model")));
            capabilities.add(map);
        }
        result.put("capabilities", capabilities);

        // 各能力的表现：调用量 / 平均耗时 / 成功率
        List<Map<String, Object>> perfRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(NULLIF(extra->>'$.toolLabel', ''), " +
                        "    CASE WHEN model = 'AI智能体' THEN '智能体任务' " +
                        "         WHEN model = 'AI工具箱' THEN '工具调用' ELSE 'AI对话' END) capability, " +
                        "  COUNT(*) calls, " +
                        "  ROUND(AVG(CAST(extra->>'$.durationMs' AS DECIMAL(12,2))), 0) avgMs, " +
                        "  ROUND(SUM(CASE WHEN status = 1 THEN 1 ELSE 0 END) * 100.0 / COUNT(*), 1) successRate " +
                        "FROM aoa_audit WHERE model IN " + AI_MODELS + " AND create_time >= ? AND user_id = ? " +
                        "GROUP BY capability ORDER BY calls DESC LIMIT 8", from, userId);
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
                        "WHERE user_id = ? AND create_time >= ? GROUP BY mode ORDER BY count DESC", userId, from);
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

    // ==================== 与我相关的流程流水 ====================

    public List<Map<String, Object>> stream(ScreenScope scope, int limit) {
        Long userId = scope.userId();
        int size = Math.min(Math.max(limit, 1), 50);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT p.process_id processId, p.process_name processName, " +
                        "  DATE_FORMAT(p.apply_time, '%Y-%m-%d %H:%i') applyTime, " +
                        "  COALESCE(u.user_realname, u.user_name, '未知') applicant, " +
                        "  sd.dict_value statusName, p.status_key statusKey, " +
                        "  td.dict_value typeName, p.process_type typeKey, " +
                        "  CASE WHEN p.user_id = ? THEN '我发起' ELSE '待我审批' END relation " +
                        "FROM aoa_process p " +
                        "LEFT JOIN aoa_user u ON u.user_id = p.user_id " +
                        "LEFT JOIN aoa_dict sd ON sd.dict_model = 'process_status' AND sd.dict_key = p.status_key " +
                        "LEFT JOIN aoa_dict td ON td.dict_model = 'process_type' AND td.dict_key = p.process_type " +
                        "WHERE p.user_id = ? " +
                        "   OR EXISTS (SELECT 1 FROM aoa_process_task t " +
                        "              WHERE t.process_id = p.process_id AND t.assignee_id = ? AND t.status = 'PENDING') " +
                        "ORDER BY p.apply_time DESC LIMIT ?", userId, userId, userId, size);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> map = new LinkedHashMap<>(row);
            map.put("typeName", ScreenNames.typeName(row.get("typeName"), row.get("typeKey")));
            map.put("statusName", ScreenNames.statusName(row.get("statusName"), row.get("statusKey")));
            map.put("processId", ScreenNames.lng(row.get("processId")));
            list.add(map);
        }
        return list;
    }

    // ==================== 工具方法 ====================

    private static Map<String, Object> item(String name, long value) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", name);
        map.put("value", value);
        return map;
    }

    /** 按中文名合并同名流程类型（新旧 process_type 并存） */
    private List<Map<String, Object>> mergeTypeByName(List<Map<String, Object>> rows) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            counts.merge(ScreenNames.typeName(row.get("typeName"), row.get("typeKey")),
                    ScreenNames.lng(row.get("count")), Long::sum);
        }
        List<Map<String, Object>> list = new ArrayList<>();
        counts.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .forEach(entry -> list.add(item(entry.getKey(), entry.getValue())));
        return list;
    }
}
