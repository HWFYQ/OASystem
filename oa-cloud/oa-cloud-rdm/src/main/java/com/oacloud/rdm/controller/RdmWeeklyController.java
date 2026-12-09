package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmApprovalService;
import com.oacloud.rdm.service.RdmWeeklyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 项目工时周报：填报 → 提交审批 → 审批通过后工时入账。
 */
@Tag(name = "Rdm 工时周报")
@RestController
@RequestMapping("/api/rdm/weekly")
@RequiredArgsConstructor
public class RdmWeeklyController {

    private final RdmWeeklyService weeklyService;
    private final RdmApprovalService approvalService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "周报列表")
    @GetMapping
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                             @RequestParam(required = false) String keyword,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(weeklyService.list(requesterId, status, keyword));
    }

    @Operation(summary = "本人在某时间段的已填工时（周报同步用）")
    @GetMapping("/mine")
    public R<List<Map<String, Object>>> mine(@RequestParam(required = false) String startDate,
                                             @RequestParam(required = false) String endDate,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(weeklyService.mine(requesterId, startDate, endDate));
    }

    @Operation(summary = "周报详情")
    @GetMapping("/{reportId}")
    public R<Map<String, Object>> detail(@PathVariable Long reportId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(weeklyService.detail(reportId));
    }

    @Operation(summary = "创建周报")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Long id = weeklyService.create(requesterId, params);
        return R.ok(Map.of("reportId", id));
    }

    @Operation(summary = "编辑周报（仅草稿）")
    @PutMapping("/{reportId}")
    public R<Void> update(@PathVariable Long reportId,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        weeklyService.update(requesterId, reportId, params);
        return R.ok();
    }

    @Operation(summary = "删除周报（仅草稿）")
    @DeleteMapping("/{reportId}")
    public R<Void> remove(@PathVariable Long reportId,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        weeklyService.remove(requesterId, reportId);
        return R.ok();
    }

    @Operation(summary = "提交周报审批")
    @PostMapping("/{reportId}/submit")
    public R<Map<String, Object>> submit(@PathVariable Long reportId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Map<String, Object> row = weeklyService.detail(reportId);
        if (!"DRAFT".equals(String.valueOf(row.get("status")))) {
            throw new IllegalArgumentException("仅草稿状态的周报可提交");
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("projectId", null);
        params.put("recordId", reportId);
        params.put("title", row.get("report_code") + " 工时周报");
        params.put("amount", row.get("total_hours"));
        params.put("formData", Map.of("recordId", reportId, "reportCode", String.valueOf(row.get("report_code"))));
        return R.ok(approvalService.start("rdm_weekly", requesterId, params));
    }
}
