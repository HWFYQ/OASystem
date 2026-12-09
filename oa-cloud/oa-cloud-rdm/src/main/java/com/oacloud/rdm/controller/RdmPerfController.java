package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmPerfService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 考核台账：只出数据，不算分。
 *
 * <p>评分留给管理层人工评议——系统自动算分并挂钩薪酬，第一后果一定是大家一起改数据。</p>
 */
@Tag(name = "研发-考核台账")
@RestController
@RequestMapping("/api/rdm")
@RequiredArgsConstructor
public class RdmPerfController {

    private final RdmPerfService perfService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "个人考核台账：按执行人聚合，含豁免后计入数")
    @GetMapping("/perf/owner")
    public R<List<Map<String, Object>>> byOwner(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(perfService.byOwner(requesterId));
    }

    @Operation(summary = "考核洞察：趋势/认定率/豁免率/排行，只出数据不算分")
    @GetMapping("/perf/insight")
    public R<Map<String, Object>> insight(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(perfService.insight(requesterId));
    }

    @Operation(summary = "部门考核台账：同一套口径按部门聚合")
    @GetMapping("/perf/dept")
    public R<List<Map<String, Object>>> byDept(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(perfService.byDept(requesterId));
    }

    @Operation(summary = "个人逾期明细：逐条列出是否豁免、为什么豁免")
    @GetMapping("/perf/detail")
    public R<List<Map<String, Object>>> detail(@RequestParam Long ownerId,
                                               @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(perfService.detail(requesterId, ownerId));
    }

    /** 根因是豁免的唯一依据，所以留认定人和时间 */
    @Operation(summary = "认定逾期根因")
    @PostMapping("/tasks/{id}/root-cause")
    public R<Void> rootCause(@PathVariable Long id,
                             @RequestBody(required = false) Map<String, Object> params,
                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        Map<String, Object> p = params == null ? Map.of() : params;
        perfService.setRootCause(requesterId, id,
                p.get("cause") == null ? null : String.valueOf(p.get("cause")),
                p.get("note") == null ? null : String.valueOf(p.get("note")));
        return R.ok();
    }
}
