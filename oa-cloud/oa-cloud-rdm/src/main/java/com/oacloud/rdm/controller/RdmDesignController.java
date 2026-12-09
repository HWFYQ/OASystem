package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmDesignService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 设计文档：SDLC 第三阶段。
 *
 * <p>对外只下发算好的结论（类型中文名、评审状态、需求覆盖数），前端不做业务判断。</p>
 */
@Tag(name = "研发-设计文档")
@RestController
@RequestMapping("/api/rdm/design")
@RequiredArgsConstructor
public class RdmDesignController {

    private final RdmDesignService designService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "设计类型下拉")
    @GetMapping("/types")
    public R<List<Map<String, Object>>> types(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:read");
        return R.ok(designService.types());
    }

    @Operation(summary = "设计文档列表（可按项目/类型/状态/关键字筛选）")
    @GetMapping
    public R<Map<String, Object>> list(@RequestParam Map<String, Object> params,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:read");
        return R.ok(designService.page(requesterId, params));
    }

    @Operation(summary = "设计详情（含版本、关联需求、评审记录）")
    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable Long id,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:read");
        return R.ok(designService.detail(requesterId, id));
    }

    @Operation(summary = "同项目内可关联的需求")
    @GetMapping("/{id}/linkable-requirements")
    public R<List<Map<String, Object>>> linkable(@PathVariable Long id,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:read");
        return R.ok(designService.linkableRequirements(requesterId, id));
    }

    @Operation(summary = "新建设计文档")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        return R.ok(Map.of("designId", designService.create(requesterId, params)));
    }

    @Operation(summary = "修改设计文档（升版本会留快照）")
    @PutMapping("/{id}")
    public R<Void> update(@PathVariable Long id,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        designService.update(requesterId, id, params);
        return R.ok();
    }

    @Operation(summary = "作废设计文档（需填原因，门禁立即感知）")
    @PostMapping("/{id}/obsolete")
    public R<Void> obsolete(@PathVariable Long id,
                            @RequestBody(required = false) Map<String, Object> params,
                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        designService.obsolete(requesterId, id, p.get("reason") == null ? "" : String.valueOf(p.get("reason")));
        return R.ok();
    }

    @Operation(summary = "删除设计文档（草稿态）")
    @DeleteMapping("/{id}")
    public R<Void> remove(@PathVariable Long id,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        designService.remove(requesterId, id);
        return R.ok();
    }

    @Operation(summary = "关联需求（建立追溯关系）")
    @PostMapping("/{id}/requirement")
    public R<Void> linkRequirement(@PathVariable Long id,
                                   @RequestBody Map<String, Object> params,
                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        designService.linkRequirement(requesterId, id,
                Long.valueOf(String.valueOf(params.get("requirementId"))));
        return R.ok();
    }

    @Operation(summary = "取消需求关联")
    @DeleteMapping("/{id}/requirement/{reqId}")
    public R<Void> unlinkRequirement(@PathVariable Long id,
                                     @PathVariable Long reqId,
                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        designService.unlinkRequirement(requesterId, id, reqId);
        return R.ok();
    }

    @Operation(summary = "发起设计评审")
    @PostMapping("/{id}/review")
    public R<Map<String, Object>> startReview(@PathVariable Long id,
                                              @RequestBody(required = false) Map<String, Object> params,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:design:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        return R.ok(Map.of("reviewId", designService.startReview(requesterId, id, p)));
    }
}
