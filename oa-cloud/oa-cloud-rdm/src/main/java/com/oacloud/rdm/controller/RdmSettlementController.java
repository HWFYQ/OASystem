package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmSettlementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 项目结项决算。
 *
 * <p>编制（manage）与批准（approve）分开：项目经理能编、能提交，
 * 但冻结账面这件事必须总监点头。</p>
 */
@Tag(name = "项目决算", description = "结项检查、决算快照、质保金台账")
@RestController
@RequestMapping("/api/rdm/settlement")
@RequiredArgsConstructor
public class RdmSettlementController {

    private final RdmSettlementService settlementService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "决算单列表")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) Long projectId,
                                             @RequestParam(required = false) String status,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:read");
        return R.ok(settlementService.list(projectId, status));
    }

    @Operation(summary = "决算单详情（含质保金台账）")
    @GetMapping("/{settlementId}")
    public R<Map<String, Object>> detail(@PathVariable Long settlementId,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:read");
        return R.ok(settlementService.detail(settlementId));
    }

    @Operation(summary = "结项检查（阻断项 / 提醒项）")
    @GetMapping("/precheck")
    public R<Map<String, Object>> precheck(@RequestParam Long projectId,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:read");
        return R.ok(settlementService.precheck(projectId));
    }

    @Operation(summary = "决算试算（不改数据）")
    @GetMapping("/preview")
    public R<Map<String, Object>> preview(@RequestParam Long projectId,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:read");
        return R.ok(settlementService.preview(projectId));
    }

    @Operation(summary = "生成决算草稿")
    @PostMapping
    public R<Long> create(@RequestParam Long projectId,
                          @RequestParam(required = false) String remark,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:manage");
        return R.ok(settlementService.create(requesterId, projectId, remark));
    }

    @Operation(summary = "重算草稿")
    @PostMapping("/{settlementId}/recalc")
    public R<Void> recalc(@PathVariable Long settlementId,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:manage");
        settlementService.recalc(requesterId, settlementId);
        return R.ok();
    }

    @Operation(summary = "提交审批")
    @PostMapping("/{settlementId}/submit")
    public R<Void> submit(@PathVariable Long settlementId,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:manage");
        settlementService.submit(requesterId, settlementId);
        return R.ok();
    }

    @Operation(summary = "批准决算（冻结项目账面）")
    @PostMapping("/{settlementId}/approve")
    public R<Map<String, Object>> approve(@PathVariable Long settlementId,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:approve");
        return R.ok(settlementService.approve(requesterId, settlementId));
    }

    @Operation(summary = "驳回决算")
    @PostMapping("/{settlementId}/reject")
    public R<Void> reject(@PathVariable Long settlementId,
                          @RequestParam String reason,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:approve");
        settlementService.reject(requesterId, settlementId, reason);
        return R.ok();
    }

    @Operation(summary = "撤销已生效决算（解冻项目）")
    @PostMapping("/{settlementId}/revoke")
    public R<Void> revoke(@PathVariable Long settlementId,
                          @RequestParam String reason,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:approve");
        settlementService.revoke(requesterId, settlementId, reason);
        return R.ok();
    }

    @Operation(summary = "质保金台账")
    @GetMapping("/retentions")
    public R<List<Map<String, Object>>> retentions(@RequestParam(required = false) Long settlementId,
                                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:read");
        return R.ok(settlementService.retentions(settlementId));
    }

    @Operation(summary = "释放质保金（须已到期）")
    @PostMapping("/retentions/{retentionId}/release")
    public R<Void> releaseRetention(@PathVariable Long retentionId,
                                    @RequestParam(required = false)
                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate releaseDate,
                                    @RequestParam(required = false) String remark,
                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:settlement:manage");
        settlementService.releaseRetention(requesterId, retentionId, releaseDate, remark);
        return R.ok();
    }
}
