package com.oacloud.system.service.impl;

import com.oacloud.system.service.WorkspaceOverviewService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 首页工作台概览实现。
 *
 * <p>四张卡片各对应一组独立口径，这里的 SQL 只做聚合、不返回任何人的明细数据：</p>
 * <ul>
 *   <li>在岗员工：在编且账号正常的人数 / 全部账号数，得到占比。</li>
 *   <li>本月打卡：本人当月逐日打卡状态（正常 / 异常 / 未打卡），用于日历点阵图。</li>
 *   <li>待办流程：待我处理、其中已超期、今日已办，并给出今日处理完成率。</li>
 *   <li>未读通知：本人未读通知数 + 近 7 天通知到达量（含归一化比例，供迷你图直接使用）。</li>
 * </ul>
 *
 * <p>所有比例都由后端算好（0~1），前端不做任何统计口径的推演。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkspaceOverviewServiceImpl implements WorkspaceOverviewService {

    /** 考勤正常状态码，与前端既有的“本月打卡”口径保持一致 */
    private static final String ATTEND_STATUS_NORMAL = "10";

    private static final int TREND_DAYS = 7;

    private final JdbcTemplate jdbcTemplate;

    @Override
    public Map<String, Object> overview(Long userId) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("onDuty", onDuty());
        result.put("attend", attend(userId));
        result.put("todo", todo(userId));
        result.put("notice", notice(userId));
        return result;
    }

    /** 在岗员工：占全部账号的比例 */
    private Map<String, Object> onDuty() {
        long onDuty = 0L;
        long total = 0L;
        try {
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT SUM(CASE WHEN user_isoffice = 1 AND account_status = 'ACTIVE' THEN 1 ELSE 0 END) AS onDuty, " +
                            "       COUNT(*) AS total FROM aoa_user");
            onDuty = num(row.get("onDuty"));
            total = num(row.get("total"));
        } catch (Exception e) {
            log.warn("首页概览统计在岗人数失败", e);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("value", onDuty);
        data.put("total", total);
        data.put("ratio", ratio(onDuty, total));
        return data;
    }

    /** 本月打卡：本人当月逐日状态，0=未打卡 1=正常 2=异常 */
    private Map<String, Object> attend(Long userId) {
        YearMonth ym = YearMonth.now();
        int days = ym.lengthOfMonth();
        List<Integer> cells = new ArrayList<>(days);
        for (int i = 0; i < days; i++) cells.add(0);

        int normal = 0;
        int abnormal = 0;
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT DAY(attend_date) AS dayOfMonth, status_key AS statusKey FROM aoa_attends " +
                            "WHERE user_id = ? AND attend_date BETWEEN ? AND ?",
                    userId, ym.atDay(1).toString(), ym.atEndOfMonth().toString());
            for (Map<String, Object> row : rows) {
                int day = (int) num(row.get("dayOfMonth"));
                if (day < 1 || day > days) continue;
                if (ATTEND_STATUS_NORMAL.equals(str(row.get("statusKey")))) {
                    if (cells.get(day - 1) == 0) normal++;
                    cells.set(day - 1, 1);
                } else {
                    abnormal++;
                    cells.set(day - 1, 2);
                }
            }
        } catch (Exception e) {
            log.warn("首页概览统计本月打卡失败 userId={}", userId, e);
        }

        // 分母用“本月已过去的天数”，避免月初被整月天数稀释
        int passed = Math.min(LocalDate.now().getDayOfMonth(), days);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("value", normal);
        data.put("abnormal", abnormal);
        data.put("days", days);
        data.put("passed", passed);
        data.put("cells", cells);
        data.put("ratio", ratio(normal, passed));
        return data;
    }

    /** 待办流程：待处理 / 已超期 / 今日已办 与今日完成率 */
    private Map<String, Object> todo(Long userId) {
        long pending = count("SELECT COUNT(*) FROM aoa_process_task WHERE assignee_id = ? AND status = 'PENDING'", userId);
        long overdue = count("SELECT COUNT(*) FROM aoa_process_task WHERE assignee_id = ? AND status = 'PENDING' " +
                "AND timeout_at IS NOT NULL AND timeout_at < NOW()", userId);
        long doneToday = count("SELECT COUNT(*) FROM aoa_process_task WHERE assignee_id = ? AND status <> 'PENDING' " +
                "AND finish_time >= CURDATE() AND finish_time < DATE_ADD(CURDATE(), INTERVAL 1 DAY)", userId);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("value", pending);
        data.put("overdue", overdue);
        data.put("doneToday", doneToday);
        // 今日处理完成率 = 今日已办 / (今日已办 + 仍待办)
        data.put("ratio", ratio(doneToday, doneToday + pending));
        return data;
    }

    /** 未读通知：未读数 + 近 7 天到达量（原始值与归一化比例） */
    private Map<String, Object> notice(Long userId) {
        long unread = count("SELECT COUNT(DISTINCT source_id) FROM aoa_rel " +
                "WHERE LOWER(rel_type) = 'notice_user' AND target_id = ? " +
                "AND (read_flag = 0 OR read_flag IS NULL)", userId);

        LocalDate today = LocalDate.now();
        LocalDate from = today.minusDays(TREND_DAYS - 1L);
        Map<String, Long> counted = new LinkedHashMap<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT DATE(c.create_time) AS day, COUNT(DISTINCT c.content_id) AS amount " +
                            "FROM aoa_content c JOIN aoa_rel r ON r.source_id = c.content_id " +
                            "WHERE LOWER(r.rel_type) = 'notice_user' AND r.target_id = ? " +
                            "  AND (r.trash_flag = 0 OR r.trash_flag IS NULL) " +
                            "  AND c.create_time >= ? " +
                            "GROUP BY DATE(c.create_time)", userId, from.toString());
            for (Map<String, Object> row : rows) {
                counted.put(str(row.get("day")), num(row.get("amount")));
            }
        } catch (Exception e) {
            log.warn("首页概览统计通知趋势失败 userId={}", userId, e);
        }

        List<Long> trend = new ArrayList<>(TREND_DAYS);
        long max = 0L;
        for (int i = 0; i < TREND_DAYS; i++) {
            Long amount = counted.getOrDefault(from.plusDays(i).toString(), 0L);
            trend.add(amount);
            if (amount > max) max = amount;
        }
        List<Double> ratios = new ArrayList<>(TREND_DAYS);
        for (Long amount : trend) {
            ratios.add(max <= 0 ? 0D : round(amount / (double) max));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("value", unread);
        data.put("trend", trend);
        data.put("ratios", ratios);
        data.put("max", max);
        return data;
    }

    private long count(String sql, Object... args) {
        try {
            Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
            return value == null ? 0L : value;
        } catch (Exception e) {
            log.warn("首页概览聚合查询失败：{}", sql, e);
            return 0L;
        }
    }

    private static long num(Object value) {
        if (value == null) return 0L;
        if (value instanceof Number number) return number.longValue();
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 占比统一保留三位小数，前端直接当 0~1 的进度值用 */
    private static double ratio(long part, long whole) {
        if (whole <= 0) return 0D;
        return round(part / (double) whole);
    }

    private static double round(double value) {
        return Math.round(value * 1000D) / 1000D;
    }
}
