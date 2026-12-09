package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmSetupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 立项管理：立项是整个工程业务的枢纽动作
 */
@Tag(name = "立项管理", description = "立项单创建、提交审批、审批通过后生成项目与目标成本")
@RestController
@RequestMapping("/api/rdm/setup")
@RequiredArgsConstructor
public class RdmSetupController {

    private final RdmSetupService setupService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "立项单列表")
    @GetMapping
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) String projectType,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:setup:read");
        return R.ok(setupService.list(requesterId, status, keyword, projectType));
    }

    @Operation(summary = "立项申请导出(CSV)")
    @GetMapping("/export")
    public R<String> export(@RequestParam(required = false) String status,
                            @RequestParam(required = false) String keyword,
                            @RequestParam(required = false) String projectType,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:setup:read");
        return R.ok(setupService.exportCsv(requesterId, status, keyword, projectType));
    }

    @Operation(summary = "立项单详情")
    @GetMapping("/{setupId}")
    public R<Map<String, Object>> detail(@PathVariable Long setupId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:setup:read");
        return R.ok(setupService.detail(setupId));
    }

    @Operation(summary = "创建立项单（含目标成本明细/WBS计划/拟定成员）")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:setup:write");
        Long id = setupService.create(requesterId, params);
        return R.ok(Map.of("setupId", id));
    }

    @Operation(summary = "编辑立项单（仅草稿）")
    @PutMapping("/{setupId}")
    public R<Void> update(@PathVariable Long setupId,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:setup:write");
        setupService.update(requesterId, setupId, params);
        return R.ok();
    }

    @Operation(summary = "删除立项单（仅草稿）")
    @DeleteMapping("/{setupId}")
    public R<Void> remove(@PathVariable Long setupId,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:setup:write");
        setupService.remove(requesterId, setupId);
        return R.ok();
    }

    @Operation(summary = "提交立项审批")
    @PostMapping("/{setupId}/submit")
    public R<Map<String, Object>> submit(@PathVariable Long setupId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:setup:write");
        return R.ok(setupService.submit(requesterId, setupId));
    }

    @Operation(summary = "手动同步审批结果（正常由列表查询自动对账）")
    @PostMapping("/{setupId}/sync")
    public R<Map<String, Object>> sync(@PathVariable Long setupId,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:setup:approve");
        Long projectId = setupService.activate(setupId);
        return R.ok(Map.of("projectId", projectId));
    }
}
