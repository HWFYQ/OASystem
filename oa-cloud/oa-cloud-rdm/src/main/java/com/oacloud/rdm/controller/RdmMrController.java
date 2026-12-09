package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmMrService;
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

import java.util.Map;

/**
 * 合并请求：编码阶段的过程载体。
 *
 * <p>对外只下发算好的结论（评审状态、能否合并），前端不做业务判断。</p>
 */
@Tag(name = "研发-合并请求")
@RestController
@RequestMapping("/api/rdm/mr")
@RequiredArgsConstructor
public class RdmMrController {

    private final RdmMrService mrService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "合并请求列表（可按项目/状态/关键字筛选）")
    @GetMapping
    public R<Map<String, Object>> list(@RequestParam Map<String, Object> params,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:mr:read");
        return R.ok(mrService.page(requesterId, params));
    }

    @Operation(summary = "合并请求详情（含代码评审、关联需求）")
    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable Long id,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:mr:read");
        return R.ok(mrService.detail(requesterId, id));
    }

    @Operation(summary = "登记合并请求")
    @PostMapping
    public R<Map<String, Object>> create(@RequestBody Map<String, Object> params,
                                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:mr:write");
        return R.ok(Map.of("mrId", mrService.create(requesterId, params)));
    }

    @Operation(summary = "修改合并请求（已合并的不能再改）")
    @PutMapping("/{id}")
    public R<Void> update(@PathVariable Long id,
                          @RequestBody Map<String, Object> params,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:mr:write");
        mrService.update(requesterId, id, params);
        return R.ok();
    }

    @Operation(summary = "发起代码评审（走统一评审引擎）")
    @PostMapping("/{id}/review")
    public R<Map<String, Object>> startReview(@PathVariable Long id,
                                              @RequestBody(required = false) Map<String, Object> params,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:mr:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        return R.ok(Map.of("reviewId", mrService.startReview(requesterId, id, p)));
    }

    @Operation(summary = "标记已合并（评审未通过会拒绝）")
    @PostMapping("/{id}/merge")
    public R<Void> merge(@PathVariable Long id,
                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:mr:write");
        mrService.merge(requesterId, id);
        return R.ok();
    }

    @Operation(summary = "关闭合并请求（需填原因）")
    @PostMapping("/{id}/close")
    public R<Void> close(@PathVariable Long id,
                         @RequestBody Map<String, Object> params,
                         @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:mr:write");
        mrService.close(requesterId, id, params.get("reason") == null ? "" : String.valueOf(params.get("reason")));
        return R.ok();
    }

    @Operation(summary = "删除合并请求（已合并的不允许删）")
    @DeleteMapping("/{id}")
    public R<Void> remove(@PathVariable Long id,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:mr:write");
        mrService.remove(requesterId, id);
        return R.ok();
    }

    @Operation(summary = "关联需求（建立追溯关系）")
    @PostMapping("/{id}/requirement")
    public R<Void> linkRequirement(@PathVariable Long id,
                                   @RequestBody Map<String, Object> params,
                                   @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:mr:write");
        mrService.linkRequirement(requesterId, id, Long.valueOf(String.valueOf(params.get("requirementId"))));
        return R.ok();
    }

    @Operation(summary = "取消需求关联")
    @DeleteMapping("/{id}/requirement/{reqId}")
    public R<Void> unlinkRequirement(@PathVariable Long id,
                                     @PathVariable Long reqId,
                                     @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:mr:write");
        mrService.unlinkRequirement(requesterId, id, reqId);
        return R.ok();
    }
}
