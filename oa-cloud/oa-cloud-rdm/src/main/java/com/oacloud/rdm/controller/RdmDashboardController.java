package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmApprovalService;
import com.oacloud.rdm.service.RdmDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 经营看板：给老板看的一屏。所有指标后端算好。
 */
@Tag(name = "经营看板", description = "公司级经营总览、项目排行、单项目卡片、需求状态分布")
@RestController
@RequestMapping("/api/rdm/dashboard")
@RequiredArgsConstructor
public class RdmDashboardController {

    private final RdmDashboardService dashboardService;
    private final RdmApprovalService approvalService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "经营总览")
    @GetMapping("/overview")
    public R<Map<String, Object>> overview(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(dashboardService.overview(requesterId));
    }

    @Operation(summary = "项目经营排行")
    @GetMapping("/ranking")
    public R<List<Map<String, Object>>> ranking(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(dashboardService.ranking(requesterId));
    }

    @Operation(summary = "单项目卡片（商务收支 + 研发交付）")
    @GetMapping("/project/{projectId}")
    public R<Map<String, Object>> projectCard(@PathVariable Long projectId,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(dashboardService.projectCard(requesterId, projectId));
    }

    @Operation(summary = "需求状态分布（交付进度饼图）")
    @GetMapping("/requirement-structure")
    public R<List<Map<String, Object>>> requirementStructure(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(dashboardService.requirementStructure(requesterId));
    }

    @Operation(summary = "同步审批结果（触发业务生效动作）")
    @PostMapping("/sync-approval")
    public R<Map<String, Object>> sync(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        int handled = approvalService.sync();
        return R.ok(Map.of("handled", handled));
    }
}
