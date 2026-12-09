package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmApprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 审批总线接口：业务单据 → 统一流程引擎
 */
@Tag(name = "审批总线", description = "业务单据发起审批、审批结果对账")
@RestController
@RequestMapping("/api/rdm/approval")
@RequiredArgsConstructor
public class RdmApprovalController {

    private final RdmApprovalService approvalService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "发起审批（bizType 需在 aoa_biz_form_meta 注册）")
    @PostMapping("/start/{bizType}")
    public R<Map<String, Object>> start(@PathVariable String bizType,
                                        @RequestBody Map<String, Object> params,
                                        @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(approvalService.start(bizType, requesterId, params));
    }

    @Operation(summary = "审批结果对账并触发生效动作")
    @PostMapping("/sync")
    public R<Map<String, Object>> sync(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(Map.of("handled", approvalService.sync()));
    }

    @Operation(summary = "单据类型列表")
    @GetMapping("/meta")
    public R<List<Map<String, Object>>> meta() {
        return R.ok(approvalService.metaList());
    }
}
