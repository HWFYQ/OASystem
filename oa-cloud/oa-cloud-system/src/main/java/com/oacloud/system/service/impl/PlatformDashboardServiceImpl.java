package com.oacloud.system.service.impl;

import com.oacloud.system.dto.PlatformDashboardResponse;
import com.oacloud.system.service.PlatformDashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PlatformDashboardServiceImpl implements PlatformDashboardService {

    private static final List<Integer> SUPPORTED_RANGES = List.of(7, 14, 30);

    private final JdbcTemplate jdbcTemplate;

    @Override
    public PlatformDashboardResponse getDashboard(int requestedDays) {
        int days = SUPPORTED_RANGES.contains(requestedDays) ? requestedDays : 7;
        LocalDate startDate = LocalDate.now().minusDays(days - 1L);

        PlatformDashboardResponse.Overview overview = loadOverview(startDate);
        return new PlatformDashboardResponse(
                LocalDateTime.now(),
                days,
                overview,
                loadLoginTrend(startDate, days),
                loadAccountDistribution(),
                loadDepartmentDistribution(),
                loadRecentAudits()
        );
    }

    private PlatformDashboardResponse.Overview loadOverview(LocalDate startDate) {
        Map<String, Object> counts = jdbcTemplate.queryForMap(
                "SELECT " +
                        "(SELECT COUNT(*) FROM aoa_user WHERE user_isoffice = 1 AND account_status = 'ACTIVE') activeUsers, " +
                        "(SELECT COUNT(*) FROM aoa_user WHERE self_registered = 1 AND registration_status = 0) pendingRegistrations, " +
                        "(SELECT COUNT(*) FROM aoa_dept) departmentCount, " +
                        "(SELECT COUNT(*) FROM aoa_role_) roleCount, " +
                        "(SELECT COUNT(*) FROM aoa_sys_menu WHERE is_show = 'true') menuCount, " +
                        "(SELECT COUNT(*) FROM aoa_audit WHERE create_time >= CURRENT_DATE) todayAuditCount"
        );
        Map<String, Object> login = jdbcTemplate.queryForMap(
                "SELECT COUNT(*) periodLoginCount, " +
                        "COALESCE(SUM(CASE WHEN status = 0 THEN 1 ELSE 0 END), 0) periodFailedLoginCount " +
                        "FROM aoa_audit WHERE audit_type = 'LOGIN' AND create_time >= ?",
                Date.valueOf(startDate)
        );
        long loginCount = number(login.get("periodLoginCount"));
        long failedLoginCount = number(login.get("periodFailedLoginCount"));
        double successRate = loginCount == 0 ? 0D : Math.round((loginCount - failedLoginCount) * 1000D / loginCount) / 10D;

        return new PlatformDashboardResponse.Overview(
                number(counts.get("activeUsers")),
                number(counts.get("pendingRegistrations")),
                number(counts.get("departmentCount")),
                number(counts.get("roleCount")),
                number(counts.get("menuCount")),
                number(counts.get("todayAuditCount")),
                loginCount,
                failedLoginCount,
                successRate
        );
    }

    private List<PlatformDashboardResponse.DailyLogin> loadLoginTrend(LocalDate startDate, int days) {
        Map<LocalDate, long[]> daily = new LinkedHashMap<>();
        for (int index = 0; index < days; index++) {
            daily.put(startDate.plusDays(index), new long[]{0L, 0L});
        }
        jdbcTemplate.query(
                "SELECT DATE(create_time) auditDate, " +
                        "SUM(CASE WHEN status = 1 THEN 1 ELSE 0 END) successCount, " +
                        "SUM(CASE WHEN status = 0 THEN 1 ELSE 0 END) failureCount " +
                        "FROM aoa_audit WHERE audit_type = 'LOGIN' AND create_time >= ? " +
                        "GROUP BY DATE(create_time) ORDER BY auditDate",
                rs -> {
                    LocalDate date = rs.getDate("auditDate").toLocalDate();
                    if (daily.containsKey(date)) {
                        daily.put(date, new long[]{rs.getLong("successCount"), rs.getLong("failureCount")});
                    }
                },
                Date.valueOf(startDate)
        );

        List<PlatformDashboardResponse.DailyLogin> result = new ArrayList<>(days);
        daily.forEach((date, values) -> result.add(
                new PlatformDashboardResponse.DailyLogin(date, values[0], values[1])));
        return result;
    }

    private List<PlatformDashboardResponse.NameValue> loadAccountDistribution() {
        return jdbcTemplate.query(
                "SELECT account_status statusName, COUNT(*) statusCount FROM aoa_user " +
                        "GROUP BY account_status ORDER BY statusCount DESC",
                (rs, rowNum) -> new PlatformDashboardResponse.NameValue(
                        accountStatusName(rs.getString("statusName")), rs.getLong("statusCount"))
        );
    }

    private List<PlatformDashboardResponse.NameValue> loadDepartmentDistribution() {
        return jdbcTemplate.query(
                "SELECT d.dept_name, COUNT(u.user_id) userCount FROM aoa_dept d " +
                        "LEFT JOIN aoa_user u ON u.dept_id = d.dept_id " +
                        "AND u.user_isoffice = 1 AND u.account_status = 'ACTIVE' " +
                        "GROUP BY d.dept_id, d.dept_name ORDER BY userCount DESC, d.dept_id LIMIT 10",
                (rs, rowNum) -> new PlatformDashboardResponse.NameValue(
                        rs.getString("dept_name"), rs.getLong("userCount"))
        );
    }

    private List<PlatformDashboardResponse.RecentAudit> loadRecentAudits() {
        return jdbcTemplate.query(
                "SELECT audit_id, audit_type, user_name, title, model, ip, status, create_time " +
                        "FROM aoa_audit ORDER BY create_time DESC, audit_id DESC LIMIT 8",
                (rs, rowNum) -> {
                    Timestamp timestamp = rs.getTimestamp("create_time");
                    return new PlatformDashboardResponse.RecentAudit(
                            rs.getLong("audit_id"),
                            rs.getString("audit_type"),
                            rs.getString("user_name"),
                            rs.getString("title"),
                            rs.getString("model"),
                            rs.getString("ip"),
                            rs.getObject("status", Integer.class),
                            timestamp == null ? null : timestamp.toLocalDateTime()
                    );
                }
        );
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private String accountStatusName(String status) {
        if (status == null) return "未知";
        return switch (status.toUpperCase()) {
            case "ACTIVE" -> "正常";
            case "SUSPENDED" -> "已停用";
            case "LOCKED" -> "已锁定";
            case "EXPIRED" -> "已过期";
            default -> status;
        };
    }
}
