package com.oacloud.attendance.dto;

import com.oacloud.attendance.entity.AttendanceSetting;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Administrator attendance overview assembled from persisted rules and punch records. */
public record AttendanceAdminOverview(
        LocalDateTime generatedAt,
        int days,
        AttendanceSetting setting,
        String updatedByName,
        long affectedUsers,
        TodaySummary today,
        List<DailyTrend> trend,
        List<RecentRecord> recentRecords,
        List<Map<String, Object>> absentWarnings
) {
    public record TodaySummary(
            boolean workday,
            long expectedUsers,
            long checkedInUsers,
            long checkedOutUsers,
            long lateUsers,
            long earlyLeaveUsers,
            long uncheckedUsers,
            long absentUsers
    ) {}

    public record DailyTrend(
            LocalDate date,
            long participants,
            long normalUsers,
            long lateUsers,
            long earlyLeaveUsers
    ) {}

    public record RecentRecord(
            Long attendsId,
            Long userId,
            String userName,
            String realName,
            String departmentName,
            LocalDate attendDate,
            String amTime,
            String pmTime,
            Integer amStatusKey,
            Integer pmStatusKey
    ) {}
}
