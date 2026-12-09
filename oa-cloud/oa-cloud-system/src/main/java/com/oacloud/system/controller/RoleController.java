package com.oacloud.system.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.entity.Position;
import com.oacloud.system.entity.Role;
import com.oacloud.system.entity.SystemMenu;
import com.oacloud.system.service.RoleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 角色、职位、菜单管理 Controller
 * 【关键变更】角色权限 powers 接口不再使用 RolePowerList，改为直接传 菜单ID数组
 */
@Tag(name = "角色权限 / 职位 / 菜单")
@RestController
@RequestMapping({"/api", "/api/system"})
@RequiredArgsConstructor
public class RoleController {

    private final RoleService roleService;
    private final PermissionGuard permissionGuard;

    // ================= 角色 =================
    @Operation(summary = "角色列表")
    @GetMapping("/role/list")
    public R<List<Role>> roleList() {
        return R.ok(roleService.getRoleList());
    }

    @GetMapping("/role/{id}")
    public R<Role> roleDetail(@PathVariable Long id) {
        return R.ok(roleService.getRoleById(id));
    }

    @PostMapping("/role")
    public R<Void> addRole(@RequestBody Role role, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:role:manage");
        return roleService.addRole(role) ? R.ok() : R.fail();
    }

    @PutMapping("/role")
    public R<Void> updateRole(@RequestBody Role role, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:role:manage");
        return roleService.updateRole(role) ? R.ok() : R.fail();
    }

    @DeleteMapping("/role/{id}")
    public R<Void> deleteRole(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:role:manage");
        return roleService.deleteRole(id) ? R.ok() : R.fail();
    }

    /**
     * 查询角色拥有的菜单ID列表 (从 menu_ids JSON 解析返回 Long 数组)
     * 替代原 RolePowerList 返回
     */
    @GetMapping("/role/{id}/powers")
    public R<List<Long>> rolePowers(@PathVariable Long id) {
        return R.ok(roleService.getRoleMenuIds(id));
    }

    /**
     * 查询角色拥有的菜单详情 (menu_ids 关联查 SystemMenu 后返回对象数组)
     * 方便前端直接渲染权限列表
     */
    @GetMapping("/role/{id}/menus")
    public R<List<SystemMenu>> roleMenus(@PathVariable Long id) {
        return R.ok(roleService.getRoleMenus(id));
    }

    /**
     * 保存角色菜单权限
     * @param id 角色ID
     * @param menuIds 菜单ID数组 (JSON array: [1,2,3,10])
     */
    @PostMapping("/role/{id}/powers")
    public R<Void> saveRolePowers(@PathVariable Long id, @RequestBody List<Long> menuIds,
                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:role:manage");
        return roleService.saveRoleMenuIds(id, menuIds) ? R.ok() : R.fail();
    }

    // ================= 职位 =================
    @GetMapping("/position/list")
    public R<List<Map<String, Object>>> positionList() {
        return R.ok(roleService.getPositionList());
    }

    @GetMapping("/position/byDept")
    public R<List<Position>> positionByDept(@RequestParam Long deptId) {
        return R.ok(roleService.getPositionsByDept(deptId));
    }
}
