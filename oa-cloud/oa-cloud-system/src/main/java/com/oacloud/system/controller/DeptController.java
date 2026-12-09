package com.oacloud.system.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.entity.Dept;
import com.oacloud.system.service.DeptService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 部门管理 Controller
 */
@Tag(name = "部门管理")
@RestController
@RequestMapping({"/api/dept", "/api/system/dept"})
@RequiredArgsConstructor
public class DeptController {

    private final DeptService deptService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "部门列表")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list() {
        return R.ok(deptService.getDeptList());
    }

    @Operation(summary = "部门详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable Long id) {
        return R.ok(deptService.getDeptDetail(id));
    }

    @Operation(summary = "可选部门经理列表")
    @GetMapping("/managers")
    public R<List<Map<String, Object>>> managers(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:dept:manage");
        return R.ok(deptService.getDepartmentManagers());
    }

    @Operation(summary = "新增部门")
    @PostMapping
    public R<Void> add(@RequestBody Dept dept, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:dept:manage");
        return deptService.addDept(dept) ? R.ok() : R.fail("新增失败");
    }

    @Operation(summary = "更新部门")
    @PutMapping
    public R<Void> update(@RequestBody Dept dept, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:dept:manage");
        return deptService.updateDept(dept) ? R.ok() : R.fail("更新失败");
    }

    @Operation(summary = "删除部门")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:dept:manage");
        return deptService.deleteDept(id) ? R.ok() : R.fail("删除失败");
    }
}
