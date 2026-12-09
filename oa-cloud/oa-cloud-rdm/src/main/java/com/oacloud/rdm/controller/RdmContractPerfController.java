package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmContractPerfService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 合同履约：变更单与分包付款。
 *
 * <p>权限分三段：看得见（read）、提得单（write）、批得了（approve）。
 * 项目经理能提变更和付款申请，但批准必须落在总监手上——
 * 自己提单自己批，变更单就成了给自己加钱的工具。</p>
 */
@Tag(name = "合同履约", description = "合同变更、分包/采购付款")
@RestController
@RequestMapping("/api/rdm/perf")
@RequiredArgsConstructor
public class RdmContractPerfController {

    private final RdmContractPerfService perfService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "合同履约概览：变更额、分包额、已付、待办")
    @GetMapping("/overview")
    public R<Map<String, Object>> overview(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:read");
        return R.ok(perfService.overview());
    }

    /* ---------- 变更单 ---------- */

    @Operation(summary = "变更单列表")
    @GetMapping("/changes")
    public R<List<Map<String, Object>>> changes(@RequestParam(required = false) Long contractId,
                                                @RequestParam(required = false) Long projectId,
                                                @RequestParam(required = false) String status,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:read");
        return R.ok(perfService.listChanges(contractId, projectId, status));
    }

    @Operation(summary = "发起变更单")
    @PostMapping("/changes")
    public R<Long> createChange(@RequestBody Map<String, Object> params,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:write");
        return R.ok(perfService.createChange(requesterId, params));
    }

    @Operation(summary = "提交审批")
    @PostMapping("/changes/{changeId}/submit")
    public R<Void> submitChange(@PathVariable Long changeId,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:write");
        perfService.submitChange(requesterId, changeId);
        return R.ok();
    }

    @Operation(summary = "审批通过（生效并调整合同额）")
    @PostMapping("/changes/{changeId}/approve")
    public R<Map<String, Object>> approveChange(@PathVariable Long changeId,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:change:approve");
        return R.ok(perfService.approveChange(requesterId, changeId));
    }

    @Operation(summary = "驳回")
    @PostMapping("/changes/{changeId}/reject")
    public R<Void> rejectChange(@PathVariable Long changeId,
                                @RequestParam String reason,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:change:approve");
        perfService.rejectChange(requesterId, changeId, reason);
        return R.ok();
    }

    @Operation(summary = "变更影响预览（审批前看钱怎么动）")
    @GetMapping("/changes/preview")
    public R<Map<String, Object>> previewChange(@RequestParam Long contractId,
                                                @RequestParam BigDecimal amount,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:read");
        return R.ok(perfService.previewChange(contractId, amount));
    }

    /* ---------- 分包 / 采购付款 ---------- */

    @Operation(summary = "分包/采购合同台账（含可付余额）")
    @GetMapping("/subcontracts")
    public R<List<Map<String, Object>>> subcontracts(@RequestParam(required = false) Long projectId,
                                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:read");
        return R.ok(perfService.subcontracts(projectId));
    }

    @Operation(summary = "付款单列表")
    @GetMapping("/payments")
    public R<List<Map<String, Object>>> payments(@RequestParam(required = false) Long contractId,
                                                 @RequestParam(required = false) Long projectId,
                                                 @RequestParam(required = false) String status,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:read");
        return R.ok(perfService.listPayments(contractId, projectId, status));
    }

    @Operation(summary = "付款额度汇总（合同额/已付/可付余额）")
    @GetMapping("/payments/summary")
    public R<Map<String, Object>> paymentSummary(@RequestParam Long contractId,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:read");
        return R.ok(perfService.paymentSummary(contractId));
    }

    @Operation(summary = "发起付款申请")
    @PostMapping("/payments")
    public R<Long> createPayment(@RequestBody Map<String, Object> params,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:write");
        return R.ok(perfService.createPayment(requesterId, params));
    }

    @Operation(summary = "提交审批")
    @PostMapping("/payments/{paymentId}/submit")
    public R<Void> submitPayment(@PathVariable Long paymentId,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:write");
        perfService.submitPayment(requesterId, paymentId);
        return R.ok();
    }

    @Operation(summary = "核准付款金额（不动成本）")
    @PostMapping("/payments/{paymentId}/approve")
    public R<Void> approvePayment(@PathVariable Long paymentId,
                                  @RequestParam(required = false) BigDecimal approveAmount,
                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:payment:approve");
        perfService.approvePayment(requesterId, paymentId, approveAmount);
        return R.ok();
    }

    @Operation(summary = "执行付款（此刻计入项目成本）")
    @PostMapping("/payments/{paymentId}/pay")
    public R<Map<String, Object>> payPayment(@PathVariable Long paymentId,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:payment:approve");
        return R.ok(perfService.payPayment(requesterId, paymentId));
    }

    @Operation(summary = "红冲已付款单据")
    @PostMapping("/payments/{paymentId}/reverse")
    public R<Void> reversePayment(@PathVariable Long paymentId,
                                  @RequestParam String reason,
                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:payment:approve");
        perfService.reversePayment(requesterId, paymentId, reason);
        return R.ok();
    }

    @Operation(summary = "驳回付款申请")
    @PostMapping("/payments/{paymentId}/reject")
    public R<Void> rejectPayment(@PathVariable Long paymentId,
                                 @RequestParam String reason,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:payment:approve");
        perfService.rejectPayment(requesterId, paymentId, reason);
        return R.ok();
    }
}
