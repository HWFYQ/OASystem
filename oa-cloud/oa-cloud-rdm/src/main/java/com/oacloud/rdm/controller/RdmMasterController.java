package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmMasterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 主数据：往来单位、物料、成本科目与字典选项
 */
@Tag(name = "主数据", description = "往来单位、物料、成本科目、字典选项")
@RestController
@RequestMapping("/api/rdm/master")
@RequiredArgsConstructor
public class RdmMasterController {

    private final RdmMasterService masterService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "往来单位列表")
    @GetMapping("/partners")
    public R<List<Map<String, Object>>> partners(@RequestParam(required = false) String type,
                                                 @RequestParam(required = false) String keyword,
                                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(masterService.partners(type, keyword));
    }

    @Operation(summary = "新增往来单位")
    @PostMapping("/partners")
    public R<Map<String, Object>> createPartner(@RequestBody Map<String, Object> params,
                                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:write");
        return R.ok(Map.of("partnerId", masterService.createPartner(params, requesterId)));
    }

    @Operation(summary = "修改往来单位")
    @PutMapping("/partners/{partnerId}")
    public R<Void> updatePartner(@PathVariable Long partnerId,
                                 @RequestBody Map<String, Object> params,
                                 @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:contract:write");
        masterService.updatePartner(partnerId, params);
        return R.ok();
    }

    @Operation(summary = "成本科目")
    @GetMapping("/subjects")
    public R<List<Map<String, Object>>> subjects(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:budget:read");
        return R.ok(masterService.subjects());
    }

    @Operation(summary = "字典选项（下拉枚举，后端统一提供）")
    @GetMapping("/options")
    public R<Map<String, Object>> options(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(masterService.options());
    }
}
