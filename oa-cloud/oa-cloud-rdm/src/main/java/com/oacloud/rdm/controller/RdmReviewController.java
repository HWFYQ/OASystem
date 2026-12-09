package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 统一评审：设计 / 需求 / 用例 / 发布 / 结项共用。
 *
 * <p>接口刻意不提供"直接改结论"的入口——结论只能由 conclude 按问题项闭环情况算出。</p>
 */
@Tag(name = "研发-统一评审")
@RestController
@RequestMapping("/api/rdm/review")
@RequiredArgsConstructor
public class RdmReviewController {

    private final RdmReviewService reviewService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "评审详情（问题项 + 留痕 + 统计）")
    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable Long id,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:read");
        return R.ok(reviewService.detail(requesterId, id));
    }

    @Operation(summary = "评审对象上的全部评审轮次")
    @GetMapping("/target/{targetType}/{targetId}")
    public R<java.util.List<Map<String, Object>>> listByTarget(@PathVariable String targetType,
                                                               @PathVariable Long targetId,
                                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:read");
        return R.ok(reviewService.listByTarget(requesterId, targetType, targetId));
    }

    @Operation(summary = "提出评审问题")
    @PostMapping("/{id}/items")
    public R<Map<String, Object>> addItem(@PathVariable Long id,
                                          @RequestBody Map<String, Object> params,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        return R.ok(Map.of("itemId", reviewService.addItem(requesterId, id, params)));
    }

    @Operation(summary = "标记问题已处理")
    @PostMapping("/items/{itemId}/resolve")
    public R<Void> resolveItem(@PathVariable Long itemId,
                               @RequestBody(required = false) Map<String, Object> params,
                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        reviewService.resolveItem(requesterId, itemId, p.get("note") == null ? "" : String.valueOf(p.get("note")));
        return R.ok();
    }

    @Operation(summary = "验证通过并关闭问题")
    @PostMapping("/items/{itemId}/close")
    public R<Void> closeItem(@PathVariable Long itemId,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        reviewService.closeItem(requesterId, itemId);
        return R.ok();
    }

    @Operation(summary = "豁免问题（必须填理由）")
    @PostMapping("/items/{itemId}/wave")
    public R<Void> waveItem(@PathVariable Long itemId,
                            @RequestBody Map<String, Object> params,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        reviewService.waveItem(requesterId, itemId, params.get("reason") == null ? "" : String.valueOf(params.get("reason")));
        return R.ok();
    }

    @Operation(summary = "撤回问题项")
    @DeleteMapping("/items/{itemId}")
    public R<Void> removeItem(@PathVariable Long itemId,
                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        reviewService.removeItem(requesterId, itemId);
        return R.ok();
    }

    @Operation(summary = "结束评审（BLOCKER 未清零则拒绝；有遗留项自动记为带条件通过）")
    @PostMapping("/{id}/conclude")
    public R<Map<String, Object>> conclude(@PathVariable Long id,
                                           @RequestBody(required = false) Map<String, Object> params,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        return R.ok(reviewService.conclude(requesterId, id,
                p.get("conclusion") == null ? "PASS" : String.valueOf(p.get("conclusion"))));
    }
}
