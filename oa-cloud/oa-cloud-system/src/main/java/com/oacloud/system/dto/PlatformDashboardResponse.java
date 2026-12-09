package com.oacloud.system.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Platform-governance dashboard data assembled from the system database. */
public record PlatformDashboardResponse(
        LocalDateTime generatedAt,
        int days,
        Overview overview,
        List<DailyLogin> loginTrend,
        List<NameValue> accountDistribution,
        List<NameValue> departmentDistribution,
        List<RecentAudit> recentAudits
) {
    public record Overview(
            long activeUsers,
            long pendingRegistrations,
            long departmentCount,
            long roleCount,
            long menuCount,
            long todayAuditCount,
            long periodLoginCount,
            long periodFailedLoginCount,
            double loginSuccessRate
    ) {}

    public record DailyLogin(LocalDate date, long successCount, long failureCount) {}

    public record NameValue(String name, long value) {}

    public record RecentAudit(
            Long auditId,
            String auditType,
            String userName,
            String title,
            String model,
            String ip,
            Integer status,
            LocalDateTime createTime
    ) {}
}
