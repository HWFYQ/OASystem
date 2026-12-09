package com.oacloud.rdm.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 迭代效能度量：每日快照 → 燃尽图 / 迭代速率 / 完成日预测。
 *
 * <p>口径：迭代工作量 = 迭代内需求数 + 这些需求下的任务数，完成态为 DONE。
 * 每天 00:10 自动快照一次（{@code rdm.metrics.snapshot-cron} 可配），
 * 当天重复执行按 upsert 覆盖，不会产生重复行。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmMetricsService {

    private final JdbcTemplate jdbcTemplate;

    private static final String ACTIVE = "('ACTIVE','RUNNING','PLANNING')";

    /* ==================== 每日快照 ==================== */

    @Scheduled(cron = "${rdm.metrics.snapshot-cron:0 10 0 * * *}")
    public void snapshotDaily() {
        int n = snapshotAll(LocalDate.now());
        log.info("迭代每日快照完成，{} 个迭代", n);
    }

    /** 对所有未结束的迭代生成指定日期的快照 */
    public int snapshotAll(LocalDate date) {
        List<Map<String, Object>> iters = jdbcTemplate.queryForList(
                "SELECT iteration_id FROM rdm_iteration WHERE status IN " + ACTIVE);
        for (Map<String, Object> it : iters) {
            snapshot(((Number) it.get("iteration_id")).longValue(), date);
        }
        return iters.size();
    }

    /** 单个迭代的某日快照（upsert，幂等） */
    public void snapshot(Long iterationId, LocalDate date) {
        Map<String, Object> m = jdbcTemplate.queryForMap("""
                SELECT
                  (SELECT COUNT(*) FROM rdm_requirement r WHERE r.iteration_id = ?)
                  + (SELECT COUNT(*) FROM rdm_project_task t
                     WHERE t.requirement_id IN (SELECT r.requirement_id FROM rdm_requirement r WHERE r.iteration_id = ?)) AS total_items,
                  (SELECT COUNT(*) FROM rdm_requirement r WHERE r.iteration_id = ? AND r.status = 'DONE')
                  + (SELECT COUNT(*) FROM rdm_project_task t
                     WHERE t.requirement_id IN (SELECT r.requirement_id FROM rdm_requirement r WHERE r.iteration_id = ?)
                       AND t.status = 'DONE') AS done_items
                """, iterationId, iterationId, iterationId, iterationId);
        int total = nvl(m.get("total_items"));
        int done = nvl(m.get("done_items"));
        jdbcTemplate.update("""
                INSERT INTO rdm_iteration_snapshot (iteration_id, snapshot_date, total_items, done_items, remaining_items)
                VALUES (?,?,?,?,?)
                ON DUPLICATE KEY UPDATE total_items = VALUES(total_items), done_items = VALUES(done_items),
                                        remaining_items = VALUES(remaining_items)
                """, iterationId, date, total, done, Math.max(total - done, 0));
    }

    /* ==================== 燃尽图 ==================== */

    public Map<String, Object> burndown(Long iterationId) {
        Map<String, Object> iter = jdbcTemplate.queryForMap(
                "SELECT i.*, p.project_name FROM rdm_iteration i LEFT JOIN rdm_project p ON p.project_id = i.project_id WHERE i.iteration_id = ?",
                iterationId);
        List<Map<String, Object>> snaps = jdbcTemplate.queryForList("""
                SELECT snapshot_date, total_items, done_items, remaining_items
                FROM rdm_iteration_snapshot WHERE iteration_id = ? ORDER BY snapshot_date
                """, iterationId);

        LocalDate start = toDate(iter.get("start_date"));
        LocalDate end = toDate(iter.get("end_date"));
        LocalDate today = LocalDate.now();
        int total = snaps.isEmpty() ? 0 : nvl(snaps.get(0).get("total_items"));
        int remaining = snaps.isEmpty() ? 0 : nvl(snaps.get(snaps.size() - 1).get("remaining_items"));

        // 理想线：起始日 total → 结束日 0
        List<Map<String, Object>> ideal = new ArrayList<>();
        if (start != null && end != null && !end.isBefore(start)) {
            long days = ChronoUnit.DAYS.between(start, end);
            for (long d = 0; d <= days; d++) {
                LocalDate day = start.plusDays(d);
                if (day.isAfter(today)) break;
                ideal.add(Map.of("date", day.toString(),
                        "value", Math.round(total * (1.0 - (double) d / Math.max(days, 1)))));
            }
        }

        // 近 7 天日均燃尽速度
        double rate = 0;
        int stalledDays = 0;
        if (snaps.size() >= 2) {
            int last = nvl(snaps.get(snaps.size() - 1).get("remaining_items"));
            int base = snaps.size() >= 8 ? nvl(snaps.get(snaps.size() - 8).get("remaining_items"))
                                         : nvl(snaps.get(0).get("remaining_items"));
            long span = snaps.size() >= 8 ? 7 : Math.max(snaps.size() - 1, 1);
            rate = (double) (base - last) / span;
            stalledDays = 0;
            for (int i = snaps.size() - 1; i > 0; i--) {
                if (nvl(snaps.get(i).get("remaining_items")) == last) stalledDays++;
                else break;
            }
        }

        String forecastDate = null;
        boolean onTrack = true;
        if (remaining > 0 && rate > 0.0001) {
            LocalDate f = today.plusDays((long) Math.ceil(remaining / rate));
            forecastDate = f.toString();
            onTrack = end == null || !f.isAfter(end);
        } else if (remaining > 0) {
            onTrack = false;
        }

        Map<String, Object> out = new HashMap<>(iter);
        out.put("snapshots", snaps);
        out.put("ideal", ideal);
        out.put("total", total);
        out.put("remaining", remaining);
        out.put("burnRate", Math.round(rate * 100.0) / 100.0);
        out.put("stalledDays", stalledDays);
        out.put("forecastDate", forecastDate);
        out.put("onTrack", onTrack);
        out.put("overdue", end != null && today.isAfter(end) && remaining > 0);
        return out;
    }

    /* ==================== 迭代速率 ==================== */

    public List<Map<String, Object>> velocity(Long projectId) {
        StringBuilder sql = new StringBuilder("""
                SELECT i.iteration_id, i.iter_name, i.start_date, i.end_date, i.status, i.progress,
                       p.project_name,
                       (SELECT COUNT(*) FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id) AS req_total,
                       (SELECT COUNT(*) FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id AND r.status = 'DONE') AS req_done,
                       (SELECT COUNT(*) FROM rdm_bug b WHERE b.iteration_id = i.iteration_id) AS bug_total,
                       (SELECT COUNT(*) FROM rdm_bug b WHERE b.iteration_id = i.iteration_id AND b.status IN ('CLOSED','VERIFIED')) AS bug_closed
                FROM rdm_iteration i LEFT JOIN rdm_project p ON p.project_id = i.project_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND i.project_id = ?"); args.add(projectId); }
        sql.append(" ORDER BY i.start_date DESC LIMIT 8");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            LocalDate s = toDate(r.get("start_date"));
            LocalDate e = toDate(r.get("end_date"));
            long days = (s != null && e != null) ? Math.max(ChronoUnit.DAYS.between(s, e), 1) : 14;
            int done = nvl(r.get("req_done")) + nvl(r.get("bug_closed"));
            Map<String, Object> m = new HashMap<>(r);
            m.put("delivered", done);
            m.put("perWeek", Math.round(done * 7.0 / days * 10.0) / 10.0);
            out.add(m);
        }
        return out;
    }

    /* ==================== 缺陷收敛 ==================== */

    /**
     * 缺陷收敛曲线：每日新增 / 累计新增 / 累计关闭 / 未关闭存量，
     * 并按近 7 天关闭速度预测「收敛日」（存量清零的日期）。
     */
    public Map<String, Object> convergence(Long projectId, int days) {
        int span = days <= 0 ? 30 : Math.min(days, 90);
        String cond = projectId == null ? "" : " AND project_id = " + projectId;

        Map<String, Object> out = new HashMap<>();
        List<Map<String, Object>> newRows = jdbcTemplate.queryForList(
                "SELECT DATE(create_time) d, COUNT(*) c FROM rdm_bug "
                        + "WHERE create_time >= DATE_SUB(CURDATE(), INTERVAL ? DAY)" + cond + " GROUP BY DATE(create_time)", span);
        List<Map<String, Object>> closedRows = jdbcTemplate.queryForList(
                "SELECT closed_date d, COUNT(*) c FROM rdm_bug "
                        + "WHERE closed_date IS NOT NULL AND closed_date >= DATE_SUB(CURDATE(), INTERVAL ? DAY)" + cond
                        + " GROUP BY closed_date", span);

        Map<String, Integer> newMap = new HashMap<>(), closeMap = new HashMap<>();
        newRows.forEach(r -> newMap.put(String.valueOf(r.get("d")), nvl(r.get("c"))));
        closedRows.forEach(r -> closeMap.put(String.valueOf(r.get("d")), nvl(r.get("c"))));

        LocalDate from = LocalDate.now().minusDays(span - 1L);
        List<Map<String, Object>> points = new ArrayList<>();
        int cumNew = 0, cumClosed = 0;
        for (int i = 0; i < span; i++) {
            LocalDate d = from.plusDays(i);
            cumNew += newMap.getOrDefault(d.toString(), 0);
            cumClosed += closeMap.getOrDefault(d.toString(), 0);
            Map<String, Object> p = new HashMap<>();
            p.put("date", d.toString());
            p.put("newCount", newMap.getOrDefault(d.toString(), 0));
            p.put("closedCount", closeMap.getOrDefault(d.toString(), 0));
            p.put("cumNew", cumNew);
            p.put("cumClosed", cumClosed);
            p.put("open", Math.max(cumNew - cumClosed, 0));
            points.add(p);
        }

        Integer openNow = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_bug WHERE status NOT IN ('CLOSED','VERIFIED','REJECTED')" + cond, Integer.class);
        int closed7 = 0;
        for (int i = Math.max(0, points.size() - 7); i < points.size(); i++) closed7 += nvl(points.get(i).get("closedCount"));
        double rate = closed7 / 7.0;

        out.put("points", points);
        out.put("openNow", openNow == null ? 0 : openNow);
        out.put("closeRate", Math.round(rate * 100.0) / 100.0);
        out.put("forecastDate", (openNow != null && openNow > 0 && rate > 0.0001)
                ? LocalDate.now().plusDays((long) Math.ceil(openNow / rate)).toString() : null);
        out.put("converged", openNow != null && openNow == 0);
        out.put("worsening", closed7 == 0 && openNow != null && openNow > 0);
        return out;
    }

    /* ==================== 需求交付周期 ==================== */

    /** 阶段中文名与顺序 */
    private static final List<String> STAGES = List.of("DRAFT", "REVIEWING", "APPROVED", "DEV", "TESTING", "DONE");
    private static final Map<String, String> STAGE_LABELS = Map.of(
            "DRAFT", "草稿", "REVIEWING", "评审中", "APPROVED", "已批准", "DEV", "开发中",
            "TESTING", "测试中", "DONE", "已完成");
    private static final Map<String, String> TRANSITION_LABELS = Map.of(
            "DRAFT->REVIEWING", "待评审（草稿停留）", "REVIEWING->APPROVED", "评审耗时",
            "APPROVED->DEV", "排期等待（批准→开发）", "DEV->TESTING", "开发耗时",
            "TESTING->DONE", "测试验收耗时");

    /**
     * 交付周期分析：把需求从创建到完成拆成各阶段耗时，找出卡在哪一环。
     * 计算方式：以阶段流水为基础，相邻两条流水的时间差即该阶段耗时。
     */
    public Map<String, Object> cycle(Long projectId) {
        String cond = projectId == null ? "" : " AND r.project_id = " + projectId;
        List<Map<String, Object>> legs = jdbcTemplate.queryForList("""
                SELECT l.biz_id AS requirement_id,
                       COALESCE(l.from_status, 'DRAFT') AS from_status,
                       l.to_status,
                       TIMESTAMPDIFF(HOUR,
                         COALESCE((SELECT MAX(p.create_time) FROM rdm_biz_log p
                                    WHERE p.biz_type = 'REQUIREMENT' AND p.log_type = 'STAGE'
                                      AND p.biz_id = l.biz_id AND p.create_time < l.create_time),
                                   r.create_time),
                         l.create_time) / 24.0 AS days
                FROM rdm_biz_log l
                JOIN rdm_requirement r ON r.requirement_id = l.biz_id
                WHERE l.biz_type = 'REQUIREMENT' AND l.log_type = 'STAGE'""" + cond);

        Map<String, List<Double>> bucket = new LinkedHashMap<>();
        for (Map<String, Object> leg : legs) {
            String key = leg.get("from_status") + "->" + leg.get("to_status");
            bucket.computeIfAbsent(key, k -> new ArrayList<>())
                    .add(leg.get("days") == null ? 0 : ((Number) leg.get("days")).doubleValue());
        }

        List<Map<String, Object>> stages = new ArrayList<>();
        double totalAvg = 0;
        for (Map.Entry<String, List<Double>> e : bucket.entrySet()) {
            double avg = e.getValue().stream().mapToDouble(Double::doubleValue).average().orElse(0);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", e.getKey());
            m.put("label", TRANSITION_LABELS.getOrDefault(e.getKey(), e.getKey()));
            m.put("avgDays", Math.round(avg * 10.0) / 10.0);
            m.put("samples", e.getValue().size());
            stages.add(m);
            totalAvg += avg;
        }
        stages.sort((a, b) -> Double.compare((Double) b.get("avgDays"), (Double) a.get("avgDays")));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stages", stages);
        out.put("bottleneck", stages.isEmpty() ? null : stages.get(0).get("label"));
        out.put("bottleneckDays", stages.isEmpty() ? 0 : stages.get(0).get("avgDays"));
        out.put("avgTotalDays", Math.round(totalAvg * 10.0) / 10.0);
        out.put("sampleSize", legs.size());

        // 已完成需求的端到端周期
        List<Map<String, Object>> done = jdbcTemplate.queryForList("""
                SELECT r.requirement_id, r.title, TIMESTAMPDIFF(HOUR, r.create_time, l.create_time) / 24.0 AS days
                FROM rdm_requirement r
                JOIN rdm_biz_log l ON l.biz_id = r.requirement_id AND l.biz_type = 'REQUIREMENT'
                     AND l.log_type = 'STAGE' AND l.to_status = 'DONE'
                WHERE 1 = 1""" + cond + " ORDER BY days DESC LIMIT 8");
        out.put("slowest", done);
        out.put("stageOrder", STAGES);
        out.put("stageLabels", STAGE_LABELS);
        return out;
    }

    /* ==================== 工具 ==================== */

    private static int nvl(Object o) { return o == null ? 0 : ((Number) o).intValue(); }

    private static LocalDate toDate(Object o) {
        if (o == null) return null;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        String s = String.valueOf(o);
        return s.length() >= 10 ? LocalDate.parse(s.substring(0, 10)) : null;
    }
}
