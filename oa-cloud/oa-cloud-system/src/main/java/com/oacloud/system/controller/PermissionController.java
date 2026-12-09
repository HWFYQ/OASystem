package com.oacloud.system.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.dto.PermissionTestRunRequest;
import com.oacloud.system.service.PermissionTestService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/system/permission")
@RequiredArgsConstructor
public class PermissionController {

    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;
    private final PermissionTestService permissionTestService;

    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:role:manage");
        return R.ok(jdbcTemplate.queryForList(
                "SELECT permission_id AS permissionId, permission_code AS permissionCode, " +
                        "permission_name AS permissionName, module, description FROM aoa_permission " +
                        "ORDER BY module, permission_id"));
    }

    @GetMapping("/role/{roleId}")
    public R<List<String>> rolePermissions(@PathVariable Long roleId,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:role:manage");
        return R.ok(jdbcTemplate.query(
                "SELECT p.permission_code FROM aoa_role_permission rp " +
                        "JOIN aoa_permission p ON p.permission_id = rp.permission_id " +
                        "WHERE rp.role_id = ? ORDER BY p.permission_code",
                (rs, rowNum) -> rs.getString(1), roleId));
    }

    @PutMapping("/role/{roleId}")
    @Transactional(rollbackFor = Exception.class)
    public R<Void> saveRolePermissions(@PathVariable Long roleId,
                                       @RequestBody List<String> permissionCodes,
                                       @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:role:manage");
        jdbcTemplate.update("DELETE FROM aoa_role_permission WHERE role_id = ?", roleId);
        if (permissionCodes != null) {
            for (String code : permissionCodes.stream().filter(value -> value != null && !value.isBlank()).distinct().toList()) {
                jdbcTemplate.update(
                        "INSERT INTO aoa_role_permission(role_id, permission_id) " +
                                "SELECT ?, permission_id FROM aoa_permission WHERE permission_code = ?",
                        roleId, code);
            }
        }
        return R.ok();
    }

    /**
     * 权限测试页的运行时快照。角色和权限均从 PermissionGuard 的同一套规则读取，
     * 因此多角色有效期和实习生最小权限限制会与实际业务接口保持一致。
     */
    @GetMapping("/test/overview")
    public R<Map<String, Object>> testOverview(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:permission:test");
        return R.ok(permissionTestService.overview(requesterId));
    }

    /** 返回可选择的角色和已登记权限码，避免前端自行拼接或猜测权限数据。 */
    @GetMapping("/test/catalog")
    public R<Map<String, Object>> testCatalog(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:permission:test");
        return R.ok(permissionTestService.catalog(requesterId));
    }

    /** 对当前登录人的某一权限码进行服务端判定。 */
    @GetMapping("/test/check")
    public R<Map<String, Object>> checkCurrentPermission(@RequestParam String permissionCode,
                                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:permission:test");
        return R.ok(permissionTestService.checkCurrentPermission(requesterId, permissionCode));
    }

    /** 按角色检查其配置的操作权限，不受当前登录人自身业务权限影响。 */
    @GetMapping("/test/role-check")
    public R<Map<String, Object>> checkRolePermission(@RequestParam Long roleId,
                                                        @RequestParam String permissionCode,
                                                        @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:permission:test");
        return R.ok(permissionTestService.checkRolePermission(roleId, permissionCode));
    }

    /** 批量执行当前账号审计或角色权限矩阵，判定原因随结果一并返回。 */
    @PostMapping("/test/run")
    public R<Map<String, Object>> runTest(@RequestBody PermissionTestRunRequest request,
                                           @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:permission:test");
        return R.ok(permissionTestService.run(request, requesterId));
    }

    /**
     * 无副作用的受保护操作，用来验证按钮隐藏以外，后端权限拦截同样生效。
     */
    @PostMapping("/test/action/{action}")
    public R<Map<String, Object>> testAction(@PathVariable String action,
                                              @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:permission:test");
        return R.ok(permissionTestService.runAction(action, requesterId));
    }
}
