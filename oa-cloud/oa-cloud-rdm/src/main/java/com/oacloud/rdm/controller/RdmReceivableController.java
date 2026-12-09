package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmReceivableService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 应收台账：应收、开票、回款核销、账龄、催收、现金流预测。
 *
 * <p>读权限（1/14/15/16）与写权限（1/14）分开：项目经理能看见自己项目欠多少钱，
 * 但开票和核销是财务动作，只给总监。</p>
 */
@Tag(name = "应收台账", description = "应收单、销项发票、回款核销、账龄与催收")
@RestController
@RequestMapping("/api/rdm/receivable")
@RequiredArgsConstructor
public class RdmReceivableController {

    private final RdmReceivableService receivableService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "应收概览：总额、已收、逾期、坏账准备")
    @GetMapping("/overview")
    public R<Map<String, Object>> overview(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:read");
        return R.ok(receivableService.overview());
    }

    @Operation(summary = "应收列表（含账龄分档与可开票余额）")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                             @RequestParam(required = false) Long projectId,
                                             @RequestParam(required = false) Boolean overdueOnly,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:read");
        return R.ok(receivableService.list(status, projectId, overdueOnly));
    }

    @Operation(summary = "按收款计划生成应收（幂等）")
    @PostMapping("/generate")
    public R<Map<String, Object>> generate(@RequestParam(required = false) Long projectId,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:manage");
        return R.ok(receivableService.generateFromPlan(requesterId, projectId));
    }

    @Operation(summary = "手工新增应收单（自动价税分离）")
    @PostMapping
    public R<Long> create(@RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:manage");
        return R.ok(receivableService.create(requesterId, params));
    }

    /* ---------- 开票 ---------- */

    @Operation(summary = "开票（可合并多张应收，受未开票余额约束）")
    @PostMapping("/invoice")
    public R<Map<String, Object>> issueInvoice(@RequestBody Map<String, Object> params,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:manage");
        return R.ok(receivableService.issueInvoice(requesterId, params));
    }

    @Operation(summary = "作废发票（已收款的不许直接作废，须红冲）")
    @PostMapping("/invoice/{invoiceId}/void")
    public R<Void> voidInvoice(@PathVariable Long invoiceId,
                               @RequestParam String reason,
                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:manage");
        receivableService.voidInvoice(requesterId, invoiceId, reason);
        return R.ok();
    }

    @Operation(summary = "发票列表")
    @GetMapping("/invoices")
    public R<List<Map<String, Object>>> invoices(@RequestParam(required = false) Long projectId,
                                                 @RequestParam(required = false) String status,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:read");
        return R.ok(receivableService.invoices(projectId, status));
    }

    @Operation(summary = "发票开票明细")
    @GetMapping("/invoice/{invoiceId}/items")
    public R<List<Map<String, Object>>> invoiceItems(@PathVariable Long invoiceId,
                                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:read");
        return R.ok(receivableService.invoiceItems(invoiceId));
    }

    /* ---------- 回款核销 ---------- */

    @Operation(summary = "待核销回款（已到账未冲应收）")
    @GetMapping("/pending-funds")
    public R<List<Map<String, Object>>> pendingFunds(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:read");
        return R.ok(receivableService.pendingFunds());
    }

    @Operation(summary = "自动核销（按到期日先进先出，冲不完挂预收）")
    @PostMapping("/writeoff/auto")
    public R<Map<String, Object>> autoWriteoff(@RequestParam Long fundId,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:manage");
        return R.ok(receivableService.autoWriteoff(requesterId, fundId));
    }

    @Operation(summary = "手工核销（指定冲哪几张应收，可部分核销）")
    @PostMapping("/writeoff")
    public R<Map<String, Object>> manualWriteoff(@RequestBody Map<String, Object> params,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:manage");
        return R.ok(receivableService.manualWriteoff(requesterId, params));
    }

    @Operation(summary = "应收的核销明细")
    @GetMapping("/{receivableId}/writeoffs")
    public R<List<Map<String, Object>>> writeoffs(@PathVariable Long receivableId,
                                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:read");
        return R.ok(receivableService.writeoffDetails(receivableId));
    }

    /* ---------- 账龄 / 催收 / 预测 ---------- */

    @Operation(summary = "账龄分析 + 坏账准备计提")
    @GetMapping("/aging")
    public R<Map<String, Object>> aging(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:read");
        return R.ok(receivableService.aging());
    }

    @Operation(summary = "催收清单（按 逾期天数 × 未收金额 排优先级）")
    @GetMapping("/dunning")
    public R<List<Map<String, Object>>> dunning(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:read");
        return R.ok(receivableService.dunning());
    }

    @Operation(summary = "现金流预测（未来 N 周到期应收）")
    @GetMapping("/forecast")
    public R<Map<String, Object>> forecast(@RequestParam(defaultValue = "8") int weeks,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:receivable:read");
        return R.ok(receivableService.forecast(weeks));
    }
}
