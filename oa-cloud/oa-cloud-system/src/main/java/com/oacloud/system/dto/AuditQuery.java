package com.oacloud.system.dto;

import java.time.LocalDateTime;

/** Server-side audit query criteria shared by paging, overview and export. */
public record AuditQuery(
        Long userId,
        String auditType,
        Integer status,
        String model,
        String keyword,
        LocalDateTime startTime,
        LocalDateTime endTime
) {
}
