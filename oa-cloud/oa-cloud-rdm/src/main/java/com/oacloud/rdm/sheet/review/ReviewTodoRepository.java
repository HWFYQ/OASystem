package com.oacloud.rdm.sheet.review;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 体检建议 → 待办 的只读查询（清单 + 完成率）。
 *
 * <p>单独抽出来是为了让 {@link PlanReviewService}（报告详情/历史）和
 * {@link ReviewTodoService}（转换）共用同一段 SQL。两处各写一份，
 * 改一处忘另一处，界面就会同时出现两套"已转几条"的口径。</p>
 *
 * <p><b>完成率读时实时算，不落库。</b>待办状态活在 {@code aoa_task} 里，
 * 报告是历史快照、不该复制会变的状态：复制了就得同步，同步就有机会不一致，
 * 而且报告分数是"当时那一刻"的结论，不能被后来的待办进度改写。
 * 代价是每次看报告多一次 join 查询（单份报告 ≤8 条，可以接受）。</p>
 */
@Repository
@RequiredArgsConstructor
public class ReviewTodoRepository {

    /**
     * 待办状态归一。收敛成前端能直接用的几种，避免每个界面各写一遍 switch。
     * 取消优先于完成：取消掉又标完成的任务，不该算进完成率。
     */
    private static final String STATE_SQL =
            "CASE WHEN t.task_id IS NULL THEN 'MISSING' " +
            "WHEN IFNULL(t.task_is_cancel, 0) = 1 OR t.status_key = '34' THEN 'CANCELLED' " +
            "WHEN t.status_key = '32' THEN 'DONE' " +
            "WHEN t.status_key = '31' THEN 'DOING' " +
            "WHEN t.status_key = '33' THEN 'PAUSED' " +
            "WHEN t.status_key = '35' THEN 'OVERDUE' " +
            "ELSE 'TODO' END";

    /**
     * 完成时效：只在 state=DONE 时有意义。
     * 没有完成时间的老任务归 UNKNOWN（不猜、不拿截止时间充数），
     * 没有截止日的归 NO_DUE（没有"按期"这个概念，不该进分母）。
     */
    private static final String TIMING_SQL =
            "CASE WHEN t.task_finish_time IS NULL THEN 'UNKNOWN' " +
            "WHEN t.task_end_time IS NULL THEN 'NO_DUE' " +
            "WHEN t.task_finish_time <= t.task_end_time THEN 'ON_TIME' " +
            "ELSE 'LATE' END";

    private final JdbcTemplate jdbcTemplate;

    /**
     * 某份报告已转的待办（含当前状态）。
     *
     * <p>用 LEFT JOIN 而不是 JOIN：待办被物理删除时也要返回（state=MISSING），
     * 否则报告上"已转"的标记会凭空消失，人会以为没转过。</p>
     */
    public List<Map<String, Object>> list(Long reportId) {
        return jdbcTemplate.queryForList(
                "SELECT rt.item_type AS itemType, rt.item_index AS itemIndex, rt.task_id AS taskId, " +
                        "rt.title AS suggestTitle, rt.assignee_id AS assigneeId, rt.due_date AS dueDate, " +
                        "rt.create_time AS createTime, t.task_title AS taskTitle, t.status_key AS statusKey, " +
                        "d.dict_value AS statusLabel, t.task_end_time AS taskEndTime, " +
                        "t.task_finish_time AS taskFinishTime, u.user_realname AS assigneeName, " +
                        STATE_SQL + " AS state, " + TIMING_SQL + " AS finishTiming " +
                        "FROM sheet_review_todo rt " +
                        "LEFT JOIN aoa_task t ON t.task_id = rt.task_id " +
                        "LEFT JOIN aoa_dict d ON d.dict_model = 'task_status' AND d.dict_key = t.status_key " +
                        "LEFT JOIN aoa_user u ON u.user_id = rt.assignee_id " +
                        "WHERE rt.report_id = ? ORDER BY rt.item_type, rt.item_index", reportId);
    }

    /**
     * 完成率。
     *
     * <p>分母 = 已转 - 已取消 - 待办已删。取消掉的待办不该永远拉低完成率，
     * 被删掉的待办也不该算成"没做"。</p>
     *
     * <p>一条都没转时 {@code rate} 返回 null 而不是 0：<b>"完成率 0%" 和 "还没开始落地"
     * 是两件事</b>，混成一个数会让人误以为转了但全都没做。</p>
     */
    public Map<String, Object> progress(List<Map<String, Object>> rows) {
        int done = 0, doing = 0, todo = 0, paused = 0, overdue = 0, cancelled = 0, missing = 0;
        int onTime = 0, late = 0, unknownTime = 0, noDue = 0;
        for (Map<String, Object> row : rows) {
            switch (String.valueOf(row.get("state"))) {
                case "DONE" -> {
                    done++;
                    switch (String.valueOf(row.get("finishTiming"))) {
                        case "ON_TIME" -> onTime++;
                        case "LATE" -> late++;
                        case "NO_DUE" -> noDue++;
                        default -> unknownTime++;
                    }
                }
                case "DOING" -> doing++;
                case "PAUSED" -> paused++;
                case "OVERDUE" -> overdue++;
                case "CANCELLED" -> cancelled++;
                case "MISSING" -> missing++;
                default -> todo++;
            }
        }
        int effective = rows.size() - cancelled - missing;
        // 按期完成率的分母只含有完成时间的已完成任务：
        // 无完成时间(UNKNOWN)和没截止日(NO_DUE)的算不了，塞进去就是把数算错
        int timed = onTime + late;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("turned", rows.size());
        out.put("done", done);
        out.put("doing", doing);
        out.put("todo", todo);
        out.put("paused", paused);
        out.put("overdue", overdue);
        out.put("cancelled", cancelled);
        out.put("missing", missing);
        out.put("effective", Math.max(0, effective));
        out.put("rate", effective <= 0 ? null : Math.round(done * 100f / effective));
        out.put("onTime", onTime);
        out.put("late", late);
        out.put("unknownTime", unknownTime);
        out.put("noDue", noDue);
        out.put("onTimeRate", timed <= 0 ? null : Math.round(onTime * 100f / timed));
        return out;
    }

    /**
     * 批量取多份报告的完成率（历史列表用）。
     *
     * <p>一条 GROUP BY 查询搞定，不做"每份报告查一次"的 N+1（历史最多 30 份）。</p>
     */
    public Map<Long, Map<String, Object>> progressOf(List<Long> reportIds) {
        Map<Long, Map<String, Object>> out = new HashMap<>();
        if (reportIds == null || reportIds.isEmpty()) return out;

        String in = String.join(",", reportIds.stream().map(id -> "?").toList());
        // 内层先归一出 state，外层再聚合：口径表达式只写一遍，改的时候不会漏
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT x.reportId AS reportId, COUNT(*) AS turned, " +
                        "SUM(x.state = 'DONE') AS done, " +
                        "SUM(x.state = 'DONE' AND x.finishTiming = 'ON_TIME') AS onTime, " +
                        "SUM(x.state = 'DONE' AND x.finishTiming = 'LATE') AS late, " +
                        "SUM(x.state = 'CANCELLED') AS cancelled, " +
                        "SUM(x.state = 'MISSING') AS missing " +
                        "FROM (SELECT rt.report_id AS reportId, " + STATE_SQL + " AS state, " +
                        "             " + TIMING_SQL + " AS finishTiming " +
                        "      FROM sheet_review_todo rt LEFT JOIN aoa_task t ON t.task_id = rt.task_id " +
                        "      WHERE rt.report_id IN (" + in + ")) x " +
                        "GROUP BY x.reportId", reportIds.toArray());

        for (Map<String, Object> row : rows) {
            Long reportId = ((Number) row.get("reportId")).longValue();
            int turned = intOf(row.get("turned"));
            int done = intOf(row.get("done"));
            int onTime = intOf(row.get("onTime"));
            int late = intOf(row.get("late"));
            int cancelled = intOf(row.get("cancelled"));
            int missing = intOf(row.get("missing"));
            int effective = turned - cancelled - missing;
            int timed = onTime + late;
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("turned", turned);
            p.put("done", done);
            p.put("cancelled", cancelled);
            p.put("missing", missing);
            p.put("effective", Math.max(0, effective));
            p.put("rate", effective <= 0 ? null : Math.round(done * 100f / effective));
            p.put("onTime", onTime);
            p.put("late", late);
            p.put("onTimeRate", timed <= 0 ? null : Math.round(onTime * 100f / timed));
            out.put(reportId, p);
        }
        return out;
    }

    /** 报告 id 列表（history 里已查出来的行，直接取） */
    public static List<Long> ids(List<Map<String, Object>> rows) {
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object id = row.get("report_id");
            if (id instanceof Number n) ids.add(n.longValue());
        }
        return ids;
    }

    private static int intOf(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }
}
