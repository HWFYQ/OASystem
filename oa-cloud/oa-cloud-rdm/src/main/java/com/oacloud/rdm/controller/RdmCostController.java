package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmCostService;
import com.oacloud.rdm.support.RdmScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 项目成本核算：费率、工时归集、成本流水、间接费分摊、预算执行与毛利。
 *
 * <p>成本与毛利属敏感数据，读接口统一要求 {@code rdm:cost:read}，
 * 写接口要求 {@code rdm:cost:write}，费率维护单独要求 {@code rdm:cost:rate:manage}。</p>
 */
@Tag(name = "成本核算", description = "人力费率、工时归集、成本流水、间接费分摊、预算执行与毛利")
@RestController
@RequestMapping("/api/rdm/cost")
@RequiredArgsConstructor
public class RdmCostController {

    private final RdmCostService costService;
    private final RdmScope scope;
    private final PermissionGuard permissionGuard;

    /* ==================== 费率 ==================== */

    @Operation(summary = "人力费率列表")
    @GetMapping("/rate")
    public R<List<Map<String, Object>>> rates(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:read");
        return R.ok(costService.rates());
    }

    @Operation(summary = "保存人力费率（按人/岗位/角色/部门）")
    @PostMapping("/rate")
    public R<Long> saveRate(@RequestBody Map<String, Object> params,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:rate:manage");
        return R.ok(costService.saveRate(requesterId, params));
    }

    @Operation(summary = "删除人力费率")
    @DeleteMapping("/rate/{rateId}")
    public R<Void> deleteRate(@PathVariable Long rateId,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:rate:manage");
        costService.deleteRate(rateId);
        return R.ok();
    }

    /* ==================== 工时归集 ==================== */

    @Operation(summary = "触发工时归集（不传日期则归集全部未入账工时）")
    @PostMapping("/accrue")
    public R<Map<String, Object>> accrue(@RequestParam(required = false) String from,
                                         @RequestParam(required = false) String to,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:write");
        LocalDate d1 = from == null || from.isBlank() ? null : LocalDate.parse(from);
        LocalDate d2 = to == null || to.isBlank() ? null : LocalDate.parse(to);
        return R.ok(costService.accrueLabor(requesterId, d1, d2));
    }

    /* ==================== 成本流水 ==================== */

    @Operation(summary = "项目成本流水")
    @GetMapping("/ledger")
    public R<List<Map<String, Object>>> ledger(@RequestParam Long projectId,
                                               @RequestParam(required = false) Long subjectId,
                                               @RequestParam(required = false) String period,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:read");
        scope.requireProject(requesterId, projectId);
        return R.ok(costService.ledger(projectId, subjectId, period));
    }

    @Operation(summary = "手工登记成本（外采/云资源/差旅等）")
    @PostMapping("/ledger")
    public R<Long> addLedger(@RequestParam Long projectId,
                             @RequestBody Map<String, Object> params,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:write");
        return R.ok(costService.addLedger(requesterId, projectId, params));
    }

    @Operation(summary = "红冲成本流水（保留原记录，生成反向流水）")
    @PostMapping("/ledger/{ledgerId}/reverse")
    public R<Void> reverse(@PathVariable Long ledgerId,
                           @RequestParam(required = false) String reason,
                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:write");
        costService.reverseLedger(requesterId, ledgerId, reason);
        return R.ok();
    }

    /* ==================== 间接费分摊 ==================== */

    @Operation(summary = "间接费池列表")
    @GetMapping("/pool")
    public R<List<Map<String, Object>>> pools(@RequestParam(required = false) String period,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:read");
        return R.ok(costService.pools(period));
    }

    @Operation(summary = "登记间接费池（管理费/房租/公共资源）")
    @PostMapping("/pool")
    public R<Long> savePool(@RequestBody Map<String, Object> params,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:write");
        return R.ok(costService.savePool(requesterId, params));
    }

    @Operation(summary = "按人工工时占比分摊间接费")
    @PostMapping("/pool/{poolId}/allocate")
    public R<Map<String, Object>> allocate(@PathVariable Long poolId,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:write");
        return R.ok(costService.allocate(requesterId, poolId));
    }

    @Operation(summary = "分摊明细")
    @GetMapping("/pool/{poolId}/allocations")
    public R<List<Map<String, Object>>> allocations(@PathVariable Long poolId,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:read");
        return R.ok(costService.allocations(poolId));
    }

    /* ==================== 分析 ==================== */

    @Operation(summary = "单项目成本分析（预算 vs 实际、挣值、完工估算、毛利）")
    @GetMapping("/analysis/{projectId}")
    public R<Map<String, Object>> analysis(@PathVariable Long projectId,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:read");
        scope.requireProject(requesterId, projectId);
        return R.ok(costService.analysis(projectId));
    }

    @Operation(summary = "全项目成本与毛利概览（含超支预警）")
    @GetMapping("/overview")
    public R<List<Map<String, Object>>> overview(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:cost:read");
        return R.ok(costService.overview());
    }
}
