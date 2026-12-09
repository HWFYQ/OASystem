package com.oacloud.rdm.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.service.RdmTestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 测试管理：用例库 / 测试计划 / 执行记录（失败可转缺陷）
 */
@Tag(name = "测试管理", description = "测试用例库、测试计划、用例执行与失败转缺陷")
@RestController
@RequestMapping("/api/rdm/test")
@RequiredArgsConstructor
public class RdmTestController {

    private final RdmTestService testService;
    private final PermissionGuard permissionGuard;

    // ---------------- 用例库 ----------------
    @Operation(summary = "用例列表")
    @GetMapping("/cases")
    public R<List<Map<String, Object>>> cases(@RequestParam(required = false) Long projectId,
                                              @RequestParam(required = false) String keyword,
                                              @RequestParam(required = false) String moduleName,
                                              @RequestParam(required = false) String priority,
                                              @RequestParam(required = false) String status,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(testService.cases(projectId, keyword, moduleName, priority, status));
    }

    @Operation(summary = "新增用例")
    @PostMapping("/cases")
    public R<Map<String, Object>> createCase(@RequestBody Map<String, Object> params,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        return R.ok(Map.of("caseId", testService.createCase(requesterId, params)));
    }

    @Operation(summary = "修改用例")
    @PutMapping("/cases/{id}")
    public R<Map<String, Object>> updateCase(@PathVariable Long id, @RequestBody Map<String, Object> params,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        testService.updateCase(id, params);
        return R.ok(Map.of("caseId", id));
    }

    @Operation(summary = "删除用例")
    @DeleteMapping("/cases/{id}")
    public R<Map<String, Object>> deleteCase(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        testService.deleteCase(id);
        return R.ok(Map.of("deleted", 1));
    }

    // ---------------- 测试计划 ----------------
    @Operation(summary = "计划列表")
    @GetMapping("/plans")
    public R<List<Map<String, Object>>> plans(@RequestParam(required = false) Long projectId,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(testService.plans(projectId));
    }

    @Operation(summary = "新建计划")
    @PostMapping("/plans")
    public R<Map<String, Object>> createPlan(@RequestBody Map<String, Object> params,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        return R.ok(Map.of("planId", testService.createPlan(requesterId, params)));
    }

    @Operation(summary = "修改计划")
    @PutMapping("/plans/{id}")
    public R<Map<String, Object>> updatePlan(@PathVariable Long id, @RequestBody Map<String, Object> params,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        testService.updatePlan(id, params);
        return R.ok(Map.of("planId", id));
    }

    @Operation(summary = "删除计划")
    @DeleteMapping("/plans/{id}")
    public R<Map<String, Object>> deletePlan(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        testService.deletePlan(id);
        return R.ok(Map.of("deleted", 1));
    }

    @Operation(summary = "计划关联用例")
    @PostMapping("/plans/{id}/cases")
    public R<Map<String, Object>> linkCases(@PathVariable Long id, @RequestBody Map<String, Object> params,
                                            @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        List<Long> caseIds = ((List<?>) params.getOrDefault("caseIds", List.of()))
                .stream().map(v -> Long.valueOf(String.valueOf(v))).toList();
        return R.ok(Map.of("linked", testService.linkCases(id, caseIds)));
    }

    @Operation(summary = "移除计划中的用例")
    @DeleteMapping("/plans/{id}/cases/{caseId}")
    public R<Map<String, Object>> unlinkCase(@PathVariable Long id, @PathVariable Long caseId,
                                             @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:write");
        testService.unlinkCase(id, caseId);
        return R.ok(Map.of("removed", 1));
    }

    @Operation(summary = "计划用例与执行结果")
    @GetMapping("/plans/{id}/cases")
    public R<List<Map<String, Object>>> planCases(@PathVariable Long id,
                                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(testService.planCases(id));
    }

    // ---------------- 执行 ----------------
    @Operation(summary = "记录执行结果（失败可 createBug=true 自动转缺陷）")
    @PostMapping("/plans/{id}/executions")
    public R<Map<String, Object>> execute(@PathVariable Long id, @RequestBody Map<String, Object> params,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        // 执行用例属于测试动作，用测试权限，不必为测试岗开放整个项目的写权限
        permissionGuard.require(requesterId, "rdm:requirement:test");
        return R.ok(testService.execute(requesterId, id, params));
    }

    @Operation(summary = "测试小结")
    @GetMapping("/summary")
    public R<Map<String, Object>> summary(@RequestParam(required = false) Long projectId,
                                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "rdm:project:read");
        return R.ok(testService.summary(projectId));
    }
}
