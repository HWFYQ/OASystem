package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmDevService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 研发过程管理：需求 / 缺陷 / 迭代 / 版本发布
 */
@Tag(name = "RDM 研发过程")
@RestController
@RequestMapping("/api/rdm/dev")
@RequiredArgsConstructor
public class RdmDevController {

    private final RdmDevService devService;
    private final PermissionGuard permissionGuard;

    // ------------------------------ 需求 ------------------------------
    @Operation(summary = "需求列表")
    @GetMapping("/requirements")
    public R<List<Map<String, Object>>> requirements(@RequestParam(required = false) Long projectId,
                                                     @RequestParam(required = false) String status,
                                                     @RequestParam(required = false) String keyword,
                                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        return R.ok(devService.requirements(projectId, status, keyword));
    }

    @Operation(summary = "需求详情")
    @GetMapping("/requirements/{id}")
    public R<Map<String, Object>> requirementDetail(@PathVariable Long id,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:read");
        return R.ok(devService.requirementDetail(id));
    }

    @Operation(summary = "新增需求")
    @PostMapping("/requirements")
    public R<Map<String, Object>> createRequirement(@RequestBody Map<String, Object> params,
                                                    @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:write");
        return R.ok(Map.of("requirementId", devService.createRequirement(requesterId, params)));
    }

    @Operation(summary = "编辑需求（含状态流转）")
    @PutMapping("/requirements/{id}")
    public R<Void> updateRequirement(@PathVariable Long id,
                                     @RequestBody Map<String, Object> params,
                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:write");
        devService.updateRequirement(id, params, requesterId);
        return R.ok();
    }

    @Operation(summary = "删除需求")
    @DeleteMapping("/requirements/{id}")
    public R<Void> removeRequirement(@PathVariable Long id,
                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:requirement:write");
        devService.removeRequirement(id);
        return R.ok();
    }

    // ------------------------------ 缺陷 ------------------------------
    @Operation(summary = "缺陷列表")
    @GetMapping("/bugs")
    public R<List<Map<String, Object>>> bugs(@RequestParam(required = false) Long projectId,
                                             @RequestParam(required = false) String status,
                                             @RequestParam(required = false) String severity,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) Long taskId,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:bug:read");
        return R.ok(devService.bugs(projectId, status, severity, keyword, taskId));
    }

    @Operation(summary = "登记缺陷")
    @PostMapping("/bugs")
    public R<Map<String, Object>> createBug(@RequestBody Map<String, Object> params,
                                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:bug:write");
        return R.ok(Map.of("bugId", devService.createBug(requesterId, params)));
    }

    @Operation(summary = "处理缺陷（指派/修复/验证/关闭）")
    @PutMapping("/bugs/{id}")
    public R<Void> updateBug(@PathVariable Long id,
                             @RequestBody Map<String, Object> params,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:bug:write");
        /* 缺陷闭环权分离：置为 VERIFIED/CLOSED 是测试的职责（rdm:bug:close）。
           开发持 bug:write 只能走到 FIXED（已修复待验证），谁修谁关等于没有第二双眼睛 */
        String status = params.get("status") == null ? null : String.valueOf(params.get("status"));
        if ("VERIFIED".equalsIgnoreCase(status) || "CLOSED".equalsIgnoreCase(status)) {
            permissionGuard.require(requesterId, "rdm:bug:close");
        }
        devService.updateBug(id, params);
        return R.ok();
    }

    @Operation(summary = "删除缺陷")
    @DeleteMapping("/bugs/{id}")
    public R<Void> removeBug(@PathVariable Long id,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:bug:write");
        devService.removeBug(id);
        return R.ok();
    }

    // ------------------------------ 迭代 ------------------------------
    @Operation(summary = "迭代列表")
    @GetMapping("/iterations")
    public R<List<Map<String, Object>>> iterations(@RequestParam(required = false) Long projectId,
                                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(devService.iterations(projectId));
    }

    @Operation(summary = "迭代驾驶舱：迭代信息 + 本批需求清单 + 燃尽快照")
    @GetMapping("/iterations/{id}/cockpit")
    public R<Map<String, Object>> iterationCockpit(@PathVariable Long id,
                                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(devService.iterationCockpit(id));
    }

    @Operation(summary = "新增迭代")
    @PostMapping("/iterations")
    public R<Map<String, Object>> createIteration(@RequestBody Map<String, Object> params,
                                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:write");
        return R.ok(Map.of("iterationId", devService.createIteration(requesterId, params)));
    }

    @Operation(summary = "编辑迭代")
    @PutMapping("/iterations/{id}")
    public R<Void> updateIteration(@PathVariable Long id,
                                   @RequestBody Map<String, Object> params,
                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:write");
        devService.updateIteration(id, params);
        return R.ok();
    }

    @Operation(summary = "删除迭代")
    @DeleteMapping("/iterations/{id}")
    public R<Void> removeIteration(@PathVariable Long id,
                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:write");
        devService.removeIteration(id);
        return R.ok();
    }

    // ------------------------------ 版本发布 ------------------------------
    @Operation(summary = "版本发布列表")
    @GetMapping("/releases")
    public R<List<Map<String, Object>>> releases(@RequestParam(required = false) Long projectId,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:release:read");
        return R.ok(devService.releases(projectId));
    }

    @Operation(summary = "登记版本发布")
    @PostMapping("/releases")
    public R<Map<String, Object>> createRelease(@RequestBody Map<String, Object> params,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:release:write");
        return R.ok(Map.of("releaseId", devService.createRelease(requesterId, params)));
    }

    @Operation(summary = "编辑发布（发布/回滚会同步项目当前版本）")
    @PutMapping("/releases/{id}")
    public R<Void> updateRelease(@PathVariable Long id,
                                 @RequestBody Map<String, Object> params,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:release:write");
        devService.updateRelease(requesterId, id, params);
        return R.ok();
    }

    @Operation(summary = "删除发布记录")
    @DeleteMapping("/releases/{id}")
    public R<Void> removeRelease(@PathVariable Long id,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:release:write");
        devService.removeRelease(id);
        return R.ok();
    }

    @Operation(summary = "发布详情（含发布评审结论与可操作判定）")
    @GetMapping("/releases/{id}/detail")
    public R<Map<String, Object>> releaseDetail(@PathVariable Long id,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:release:read");
        return R.ok(devService.releaseDetail(requesterId, id));
    }

    @Operation(summary = "发起发布评审（走统一评审引擎）")
    @PostMapping("/releases/{id}/review")
    public R<Map<String, Object>> startReleaseReview(@PathVariable Long id,
                                                     @RequestBody(required = false) Map<String, Object> params,
                                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:release:write");
        return R.ok(Map.of("reviewId", devService.startReleaseReview(requesterId, id, params)));
    }

    @Operation(summary = "研发看板汇总")
    @GetMapping("/summary")
    public R<Map<String, Object>> summary(@RequestParam(required = false) Long projectId,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:iteration:read");
        return R.ok(devService.summary(projectId));
    }
}
