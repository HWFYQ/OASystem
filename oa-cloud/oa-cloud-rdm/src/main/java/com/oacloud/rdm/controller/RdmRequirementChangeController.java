package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmApprovalService;
import com.oacloud.rdm.service.RdmRequirementChangeService;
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
 * 需求变更单：需求进入开发/测试/完成后，改正文与计划必须走变更审批。
 */
@Tag(name = "研发-需求变更")
@RestController
@RequestMapping("/api/rdm/requirement-changes")
@RequiredArgsConstructor
public class RdmRequirementChangeController {

    private final RdmRequirementChangeService changeService;
    private final RdmApprovalService approvalService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "变更单列表（可按需求/状态过滤）")
    @GetMapping
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) Long requirementId,
                                             @RequestParam(required = false) String status,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        // 惰性对账：评审人在流程中心审批的变更单，这里也要把结果同步回来
        approvalService.sync();
        return R.ok(changeService.list(requirementId, status));
    }

    @Operation(summary = "变更单详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable Long id,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        return R.ok(changeService.detail(id));
    }

    @Operation(summary = "新建变更单（草稿，记录变更前快照）")
    @PostMapping
    public R<Map<String, Object>> create(@RequestParam Long requirementId,
                                         @RequestBody Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:change");
        if (params.get("reason") == null || String.valueOf(params.get("reason")).isBlank()) {
            throw new IllegalArgumentException("请填写变更原因");
        }
        Long changeId = changeService.create(requirementId, requesterId, params);
        return R.ok(Map.of("changeId", changeId));
    }

    @Operation(summary = "提交变更审批（产品负责人 → 技术负责人）")
    @PostMapping("/{id}/submit")
    public R<Map<String, Object>> submit(@PathVariable Long id,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:change");
        return R.ok(changeService.submit(id, requesterId));
    }

    @Operation(summary = "审批变更单（通过则当场把内容写回需求）")
    @PostMapping("/{id}/review")
    public R<Void> review(@PathVariable Long id,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:review");
        boolean pass = !"reject".equalsIgnoreCase(String.valueOf(params.get("result")));
        changeService.review(id, requesterId, pass,
                params.get("advice") == null ? "" : String.valueOf(params.get("advice")));
        return R.ok();
    }

    @Operation(summary = "作废草稿变更单")
    @PostMapping("/{id}/cancel")
    public R<Void> cancel(@PathVariable Long id,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:change");
        changeService.cancel(id, requesterId);
        return R.ok();
    }
}
