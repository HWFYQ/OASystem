package com.oacloud.system.controller;

import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.audit.AuditClientInfo;
import com.oacloud.system.audit.AuditClientInfoResolver;
import com.oacloud.system.dto.AuditQuery;
import com.oacloud.system.service.AuditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 审计日志 Controller（平台治理）
 */
@Tag(name = "审计日志")
@RestController
@RequestMapping({"/api/system"})
@RequiredArgsConstructor
public class AuditController {

    private final AuditService auditService;
    private final PermissionGuard permissionGuard;
    private final AuditClientInfoResolver auditClientInfoResolver;

    @Operation(summary = "审计日志分页")
    @GetMapping("/audit/page")
    public R<PageResult<Map<String, Object>>> page(@RequestParam(defaultValue = "1") long current,
                                                   @RequestParam(defaultValue = "20") long size,
                                                   @RequestParam(required = false) Long userId,
                                                   @RequestParam(required = false) String auditType,
                                                   @RequestParam(required = false) Integer status,
                                                   @RequestParam(required = false) String model,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
                                                   @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
                                                   @RequestHeader("X-User-Id") Long requesterId) {
        requireRead(requesterId);
        return R.ok(auditService.getAuditPage(current, size,
                query(userId, auditType, status, model, keyword, startTime, endTime)));
    }

    @Operation(summary = "审计统计概览")
    @GetMapping("/audit/overview")
    public R<Map<String, Object>> overview(@RequestParam(required = false) Long userId,
                                           @RequestParam(required = false) String auditType,
                                           @RequestParam(required = false) Integer status,
                                           @RequestParam(required = false) String model,
                                           @RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
                                           @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        requireRead(requesterId);
        return R.ok(auditService.getOverview(query(userId, auditType, status, model, keyword, startTime, endTime)));
    }

    @Operation(summary = "审计日志详情")
    @GetMapping("/audit/{auditId}")
    public R<Map<String, Object>> detail(@PathVariable Long auditId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        requireRead(requesterId);
        return R.ok(auditService.getDetail(auditId));
    }

    @Operation(summary = "审计筛选选项")
    @GetMapping("/audit/options")
    public R<Map<String, List<String>>> options(@RequestHeader("X-User-Id") Long requesterId) {
        requireRead(requesterId);
        return R.ok(Map.of("models", auditService.getModels()));
    }

    @Operation(summary = "导出审计日志 CSV")
    @GetMapping("/audit/export")
    public void export(@RequestParam(required = false) Long userId,
                       @RequestParam(required = false) String auditType,
                       @RequestParam(required = false) Integer status,
                       @RequestParam(required = false) String model,
                       @RequestParam(required = false) String keyword,
                       @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
                       @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
                       @RequestHeader("X-User-Id") Long requesterId,
                       HttpServletRequest request,
                       HttpServletResponse response) throws IOException {
        requireRead(requesterId);
        byte[] content = auditService.exportCsv(query(userId, auditType, status, model, keyword, startTime, endTime));
        String name = "审计日志-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".csv";
        String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
        response.setContentLength(content.length);
        response.getOutputStream().write(content);
        AuditClientInfo client = auditClientInfoResolver.resolve(request);
        auditService.logOperation(requesterId, null, "导出审计日志", "audit", request.getRequestURI(),
                client.ip(), client.browser(), client.deviceType(), 1,
                "{\"format\":\"CSV\",\"bytes\":" + content.length + "}");
    }

    private AuditQuery query(Long userId, String auditType, Integer status, String model, String keyword,
                             LocalDateTime startTime, LocalDateTime endTime) {
        return new AuditQuery(userId, auditType, status, model, keyword, startTime, endTime);
    }

    private void requireRead(Long requesterId) {
        permissionGuard.require(requesterId, "system:audit:read");
    }
}
