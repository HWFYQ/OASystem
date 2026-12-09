package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmApprovalService;
import com.oacloud.rdm.service.RdmContractService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 合同、签证变更、计量、结算、资金：工程业务的「钱」主线
 */
@Tag(name = "合同与结算", description = "合同台账、签证变更、计量报量、结算、资金收付")
@RestController
@RequestMapping("/api/rdm")
@RequiredArgsConstructor
public class RdmContractController {

    private final RdmContractService contractService;
    private final RdmApprovalService approvalService;
    private final PermissionGuard permissionGuard;

    /* ==================== 合同 ==================== */

    @Operation(summary = "合同台账")
    @GetMapping("/contracts")
    public R<List<Map<String, Object>>> contracts(@RequestParam(required = false) Long projectId,
                                                  @RequestParam(required = false) String type,
                                                  @RequestParam(required = false) String status,
                                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:read");
        return R.ok(contractService.contracts(requesterId, projectId, type, status));
    }

    @Operation(summary = "起草合同")
    @PostMapping("/contracts")
    public R<Map<String, Object>> createContract(@RequestBody Map<String, Object> params,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:write");
        Long id = contractService.createContract(requesterId, params);
        return R.ok(Map.of("contractId", id));
    }

    @Operation(summary = "修改合同")
    @PutMapping("/contracts")
    public R<Void> updateContract(@RequestBody Map<String, Object> params,
                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:write");
        contractService.updateContract(params);
        return R.ok();
    }

    @Operation(summary = "提交合同审批")
    @PostMapping("/contracts/{contractId}/submit")
    public R<Map<String, Object>> submitContract(@PathVariable Long contractId,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:write");
        Map<String, Object> contracts = contractService.contracts(requesterId, null, null, null).stream()
                .filter(c -> contractId.equals(((Number) c.get("contract_id")).longValue()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("合同不存在"));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("projectId", contracts.get("project_id"));
        params.put("recordId", contractId);
        params.put("title", contracts.get("contract_name") + " 合同审批");
        params.put("amount", contracts.get("amount"));
        params.put("formData", Map.of("contractId", contractId, "contractName", contracts.get("contract_name")));
        return R.ok(approvalService.start("rdm_contract", requesterId, params));
    }

    /* ==================== 签证变更 ==================== */


    /* ==================== 资金 ==================== */

    @Operation(summary = "资金台账（收付款计划与执行）")
    @GetMapping("/funds")
    public R<List<Map<String, Object>>> funds(@RequestParam(required = false) Long projectId,
                                              @RequestParam(required = false) String direction,
                                              @RequestParam(required = false) String status,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:fund:read");
        return R.ok(contractService.funds(requesterId, projectId, direction, status));
    }

    @Operation(summary = "登记资金计划/付款申请")
    @PostMapping("/funds")
    public R<Map<String, Object>> createFund(@RequestBody Map<String, Object> params,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:fund:write");
        Long id = contractService.createFund(requesterId, params);
        return R.ok(Map.of("fundId", id));
    }

    @Operation(summary = "提交付款审批")
    @PostMapping("/funds/{fundId}/submit")
    public R<Map<String, Object>> submitFund(@PathVariable Long fundId,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:fund:write");
        Map<String, Object> row = contractService.funds(requesterId, null, null, null).stream()
                .filter(f -> fundId.equals(((Number) f.get("fund_id")).longValue()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("资金单不存在"));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("projectId", row.get("project_id"));
        params.put("recordId", fundId);
        params.put("title", row.get("fund_code") + " 付款申请");
        params.put("amount", row.get("amount"));
        params.put("formData", Map.of("fundId", fundId, "direction", row.get("direction")));
        return R.ok(approvalService.start("rdm_fund_pay", requesterId, params));
    }

    @Operation(summary = "收付执行（财务）")
    @PostMapping("/funds/{fundId}/settle")
    public R<Void> settleFund(@PathVariable Long fundId,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:fund:pay");
        contractService.markFundPaid(fundId);
        return R.ok();
    }

    @Operation(summary = "资金概览（应收/已收/应付/已付）")
    @GetMapping("/fund-summary")
    public R<Map<String, Object>> fundSummary(@RequestParam(required = false) Long projectId,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:fund:read");
        return R.ok(contractService.fundSummary(requesterId, projectId));
    }

    @Operation(summary = "到期提醒（合同到期/应收未收）")
    @GetMapping("/reminders")
    public R<List<Map<String, Object>>> reminders(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(contractService.reminders(requesterId));
    }
}
