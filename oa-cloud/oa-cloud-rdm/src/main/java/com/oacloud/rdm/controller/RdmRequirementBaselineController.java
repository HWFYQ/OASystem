package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmRequirementBaselineService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 需求基线：冻结"答应做哪些需求"，事后能看清哪些是中途插队的。
 */
@Tag(name = "研发-需求基线")
@RestController
@RequestMapping("/api/rdm/requirement-baselines")
@RequiredArgsConstructor
public class RdmRequirementBaselineController {

    private final RdmRequirementBaselineService baselineService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "基线列表")
    @GetMapping
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) Long projectId,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:baseline");
        return R.ok(baselineService.list(projectId));
    }

    @Operation(summary = "建立基线（冻结当前需求范围）")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> params,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:baseline");
        return R.ok(baselineService.create(params, requesterId));
    }

    @Operation(summary = "基线详情（含冻结明细）")
    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable Long id,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:baseline");
        return R.ok(baselineService.detail(id));
    }

    @Operation(summary = "基线与当前对比（新增/删除/改动字段）")
    @GetMapping("/{id}/compare")
    public R<Map<String, Object>> compare(@PathVariable Long id,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:baseline");
        return R.ok(baselineService.compare(id));
    }
}