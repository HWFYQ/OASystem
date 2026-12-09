package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmCommissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 项目提成：规则、计提、审批、发放、员工自助。
 *
 * <p>提成是钱，权限分三档：</p>
 * <ul>
 *   <li>{@code rdm:commission:read}：看池与分配（1/14/15/16）；</li>
 *   <li>{@code rdm:commission:manage}：建规则、计提、审批、发放（1/14）；</li>
 *   <li>员工自助：不校验业务码，接口层按 X-User-Id 强过滤，只能看自己的。</li>
 * </ul>
 */
@Tag(name = "项目提成", description = "提成规则、计提、审批、发放到工资条、员工自助查询")
@RestController
@RequestMapping("/api/rdm/commission")
@RequiredArgsConstructor
public class RdmCommissionController {

    private final RdmCommissionService commissionService;
    private final PermissionGuard permissionGuard;

    /* ==================== 规则 ==================== */

    @Operation(summary = "提成规则列表")
    @GetMapping("/rule")
    public R<List<Map<String, Object>>> rules(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:commission:read");
        return R.ok(commissionService.rules());
    }

    @Operation(summary = "保存提成规则（新增或调整，历史池按快照不受影响）")
    @PostMapping("/rule")
    public R<Long> saveRule(@RequestBody Map<String, Object> params,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:commission:manage");
        return R.ok(commissionService.saveRule(requesterId, params));
    }

    /* ==================== 提成池 ==================== */

    @Operation(summary = "提成池列表")
    @GetMapping("/pool")
    public R<List<Map<String, Object>>> pools(@RequestParam(required = false) String period,
                                              @RequestParam(required = false) Long projectId,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:commission:read");
        return R.ok(commissionService.pools(period, projectId));
    }

    @Operation(summary = "计提提成（毛利 → 阶梯 → 池金额 → 按回款率释放 → 个人分配）")
    @PostMapping("/pool/calc")
    public R<Map<String, Object>> calc(@RequestParam Long projectId,
                                       @RequestParam(required = false) String period,
                                       @RequestParam(required = false) Long ruleId,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:commission:manage");
        return R.ok(commissionService.calc(requesterId, projectId, period, ruleId));
    }

    @Operation(summary = "提成分配明细")
    @GetMapping("/pool/{poolId}/allocations")
    public R<List<Map<String, Object>>> allocations(@PathVariable Long poolId,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:commission:read");
        return R.ok(commissionService.allocations(poolId));
    }

    @Operation(summary = "提交审批")
    @PostMapping("/pool/{poolId}/submit")
    public R<Void> submit(@PathVariable Long poolId,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:commission:manage");
        commissionService.submit(requesterId, poolId);
        return R.ok();
    }

    @Operation(summary = "审批通过")
    @PostMapping("/pool/{poolId}/approve")
    public R<Void> approve(@PathVariable Long poolId,
                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:commission:manage");
        commissionService.approve(requesterId, poolId);
        return R.ok();
    }

    @Operation(summary = "作废（已发放不可作废）")
    @PostMapping("/pool/{poolId}/cancel")
    public R<Void> cancel(@PathVariable Long poolId,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:commission:manage");
        commissionService.cancel(requesterId, poolId);
        return R.ok();
    }

    @Operation(summary = "发放到工资条（逐人推进，幂等，失败项可重试）")
    @PostMapping("/pool/{poolId}/payout")
    public R<Map<String, Object>> payout(@PathVariable Long poolId,
                                         @RequestParam(required = false) String payPeriod,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:commission:manage");
        return R.ok(commissionService.payout(requesterId, poolId, payPeriod));
    }

    /* ==================== 员工自助 / 看板 ==================== */

    @Operation(summary = "我的提成（只能看自己的，按登录人强过滤）")
    @GetMapping("/my")
    public R<List<Map<String, Object>>> my(@RequestParam(required = false) String period,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        return R.ok(commissionService.my(requesterId, period));
    }

    @Operation(summary = "提成看板（总额/待发/已发）")
    @GetMapping("/dashboard")
    public R<Map<String, Object>> dashboard(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:commission:read");
        return R.ok(commissionService.dashboard());
    }
}
