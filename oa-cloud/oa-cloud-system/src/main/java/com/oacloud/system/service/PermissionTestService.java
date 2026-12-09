package com.oacloud.system.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.dto.PermissionTestRunRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 权限测试领域服务。测试页只负责选择测试范围和展示结果，所有授权判断、
 * 参数边界、判定依据和演练操作均在服务端完成。
 */
@Service
@RequiredArgsConstructor
public class PermissionTestService {

    private static final int MAX_ROLES = 8;
    private static final int MAX_PERMISSIONS = 20;
    private static final Map<String, String> ACTION_PERMISSIONS = Map.of(
            "user-maintenance", "system:user:write",
            "role-maintenance", "system:role:manage",
            "dept-maintenance", "system:dept:manage");

    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;
    private final AuditService auditService;

    public Map<String, Object> overview(Long userId) {
        List<Long> roleIds = permissionGuard.effectiveRoleIds(userId);
        Map<String, Object> user = queryUser(userId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("userId", userId);
        result.put("userName", user == null ? null : user.get("userName"));
        result.put("userRealname", user == null ? null : user.get("userRealname"));
        result.put("accountActive", permissionGuard.isAccountActive(userId));
        result.put("dataScope", permissionGuard.dataScope(userId));
        result.put("permissions", permissionGuard.permissionCodes(userId));
        result.put("roles", queryRoles(roleIds));
        return result;
    }

    public Map<String, Object> catalog(Long userId) {
        List<Map<String, Object>> permissions = queryAllPermissions();
        List<Map<String, Object>> roles = queryAllRoles();
        List<Map<String, Object>> actions = new ArrayList<>();
        Map<String, String> actionNames = Map.of(
                "user-maintenance", "用户维护接口",
                "role-maintenance", "角色授权接口",
                "dept-maintenance", "部门维护接口");
        ACTION_PERMISSIONS.forEach((key, code) -> {
            Map<String, Object> action = new LinkedHashMap<>();
            action.put("key", key);
            action.put("name", actionNames.get(key));
            action.put("permissionCode", code);
            action.put("available", permissionGuard.hasPermission(userId, code));
            actions.add(action);
        });

        List<String> modules = permissions.stream()
                .map(item -> String.valueOf(item.get("module")))
                .distinct()
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("permissions", permissions);
        result.put("roles", roles);
        result.put("modules", modules);
        result.put("actions", actions);
        result.put("limits", Map.of("maxRoles", MAX_ROLES, "maxPermissions", MAX_PERMISSIONS));
        return result;
    }

    public Map<String, Object> checkCurrentPermission(Long userId, String permissionCode) {
        String code = normalizeCode(permissionCode);
        Map<String, Object> permission = queryPermission(code);
        List<Map<String, Object>> roles = queryRoles(permissionGuard.effectiveRoleIds(userId));
        List<Map<String, Object>> grantingRoles = grantingRoles(roles, List.of(code)).getOrDefault(code, List.of());
        boolean granted = permissionGuard.hasPermission(userId, code);

        Map<String, Object> result = basePermissionResult(code, permission);
        result.put("granted", granted);
        result.put("reason", currentUserReason(permission, roles, grantingRoles, granted));
        result.put("evidence", Map.of(
                "accountActive", permissionGuard.isAccountActive(userId),
                "effectiveRoles", roles,
                "grantedByRoles", grantingRoles));
        return result;
    }

    public Map<String, Object> checkRolePermission(Long roleId, String permissionCode) {
        if (roleId == null) throw new BusinessException("请选择测试角色");
        String code = normalizeCode(permissionCode);
        Map<String, Object> role = queryRole(roleId);
        if (role == null) throw new BusinessException("所选角色不存在");
        Map<String, Object> permission = queryPermission(code);
        boolean granted = permission != null && hasRolePermission(roleId, code);

        Map<String, Object> result = basePermissionResult(code, permission);
        result.put("role", role);
        result.put("granted", granted);
        result.put("reason", permission == null ? "权限码未在系统登记" :
                granted ? "角色已直接授予该权限" : "角色未配置该权限");
        result.put("evidence", Map.of("directRoleGrant", granted, "role", role));
        return result;
    }

    public Map<String, Object> run(PermissionTestRunRequest request, Long userId) {
        if (request == null) throw new BusinessException("测试配置不能为空");
        String targetType = request.getTargetType() == null ? "" :
                request.getTargetType().trim().toUpperCase(Locale.ROOT);
        if (!"CURRENT_USER".equals(targetType) && !"ROLE_MATRIX".equals(targetType)) {
            throw new BusinessException("不支持的测试场景");
        }

        List<String> permissionCodes = normalizeCodes(request.getPermissionCodes());
        if (permissionCodes.isEmpty()) throw new BusinessException("请至少选择一个权限点");
        if (permissionCodes.size() > MAX_PERMISSIONS) {
            throw new BusinessException("单次最多测试 " + MAX_PERMISSIONS + " 个权限点");
        }
        List<Map<String, Object>> permissions = queryPermissions(permissionCodes);
        ensureAllPermissionsExist(permissionCodes, permissions);

        Map<String, Object> result = "CURRENT_USER".equals(targetType)
                ? runCurrentUser(userId, permissionCodes, permissions)
                : runRoleMatrix(request.getRoleIds(), permissionCodes, permissions);
        result.put("runId", "PT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT));
        result.put("executedAt", OffsetDateTime.now().toString());
        result.put("targetType", targetType);

        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        auditService.logOperation(userId, null, "执行权限测试", "permission-test",
                "/api/system/permission/test/run", null, null, null, 1,
                "targetType=" + targetType + ", checks=" + summary.get("totalChecks"));
        return result;
    }

    public Map<String, Object> runAction(String action, Long userId) {
        String permissionCode = ACTION_PERMISSIONS.get(action);
        if (permissionCode == null) throw new BusinessException("未知的权限演练操作");
        permissionGuard.require(userId, permissionCode);
        auditService.logOperation(userId, null, "权限测试操作演练", "permission-test",
                "/api/system/permission/test/action/" + action, null, null, null, 1,
                "permissionCode=" + permissionCode);
        return Map.of("action", action, "permissionCode", permissionCode,
                "message", "后端权限校验通过，未执行数据变更");
    }

    private Map<String, Object> runCurrentUser(Long userId, List<String> codes,
                                                List<Map<String, Object>> permissions) {
        List<Map<String, Object>> roles = queryRoles(permissionGuard.effectiveRoleIds(userId));
        Map<String, List<Map<String, Object>>> grants = grantingRoles(roles, codes);
        boolean accountActive = permissionGuard.isAccountActive(userId);
        Map<String, Object> user = queryUser(userId);
        String subjectKey = "USER:" + userId;

        Map<String, Object> subject = new LinkedHashMap<>();
        subject.put("subjectKey", subjectKey);
        subject.put("subjectType", "USER");
        subject.put("subjectId", userId);
        subject.put("subjectName", user == null ? String.valueOf(userId) :
                displayName(user.get("userRealname"), user.get("userName")));
        subject.put("accountActive", accountActive);
        subject.put("dataScope", permissionGuard.dataScope(userId));
        subject.put("roles", roles);

        Map<String, Map<String, Object>> permissionMap = permissions.stream().collect(
                Collectors.toMap(item -> String.valueOf(item.get("permissionCode")), Function.identity()));
        List<Map<String, Object>> decisions = new ArrayList<>();
        for (String code : codes) {
            List<Map<String, Object>> granting = grants.getOrDefault(code, List.of());
            boolean granted = permissionGuard.hasPermission(userId, code);
            Map<String, Object> decision = decision(subjectKey, code, granted,
                    currentUserReason(permissionMap.get(code), roles, granting, granted));
            decision.put("evidence", Map.of(
                    "accountActive", accountActive,
                    "effectiveRoles", roles,
                    "grantedByRoles", granting));
            decisions.add(decision);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("subjects", List.of(subject));
        result.put("permissions", orderPermissions(codes, permissions));
        result.put("decisions", decisions);
        result.put("summary", summarize(1, codes.size(), decisions));
        return result;
    }

    private Map<String, Object> runRoleMatrix(List<Long> requestedRoleIds, List<String> codes,
                                               List<Map<String, Object>> permissions) {
        List<Long> roleIds = requestedRoleIds == null ? List.of() : requestedRoleIds.stream()
                .filter(id -> id != null && id > 0)
                .distinct()
                .toList();
        if (roleIds.isEmpty()) throw new BusinessException("请至少选择一个测试角色");
        if (roleIds.size() > MAX_ROLES) throw new BusinessException("单次最多对比 " + MAX_ROLES + " 个角色");

        List<Map<String, Object>> roles = queryRoles(roleIds);
        if (roles.size() != roleIds.size()) throw new BusinessException("测试配置中包含不存在的角色");
        Map<Long, Map<String, Object>> roleMap = roles.stream().collect(Collectors.toMap(
                item -> ((Number) item.get("roleId")).longValue(), Function.identity()));
        List<Map<String, Object>> orderedRoles = roleIds.stream().map(roleMap::get).toList();
        Set<String> directGrants = roleGrantKeys(roleIds, codes);

        List<Map<String, Object>> subjects = new ArrayList<>();
        List<Map<String, Object>> decisions = new ArrayList<>();
        for (Map<String, Object> role : orderedRoles) {
            Long roleId = ((Number) role.get("roleId")).longValue();
            String subjectKey = "ROLE:" + roleId;
            Map<String, Object> subject = new LinkedHashMap<>(role);
            subject.put("subjectKey", subjectKey);
            subject.put("subjectType", "ROLE");
            subject.put("subjectId", roleId);
            subject.put("subjectName", role.get("roleName"));
            subjects.add(subject);
            for (String code : codes) {
                boolean granted = directGrants.contains(grantKey(roleId, code));
                Map<String, Object> decision = decision(subjectKey, code, granted,
                        granted ? "角色已直接授予该权限" : "角色未配置该权限");
                decision.put("evidence", Map.of("directRoleGrant", granted, "role", role));
                decisions.add(decision);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("subjects", subjects);
        result.put("permissions", orderPermissions(codes, permissions));
        result.put("decisions", decisions);
        result.put("summary", summarize(subjects.size(), codes.size(), decisions));
        return result;
    }

    private Map<String, Object> summarize(int subjectCount, int permissionCount,
                                          List<Map<String, Object>> decisions) {
        long granted = decisions.stream().filter(item -> Boolean.TRUE.equals(item.get("granted"))).count();
        int total = decisions.size();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("subjectCount", subjectCount);
        summary.put("permissionCount", permissionCount);
        summary.put("totalChecks", total);
        summary.put("grantedCount", granted);
        summary.put("deniedCount", total - granted);
        summary.put("grantRate", total == 0 ? 0 : Math.round(granted * 100.0 / total));
        return summary;
    }

    private Map<String, Object> decision(String subjectKey, String code, boolean granted, String reason) {
        Map<String, Object> decision = new LinkedHashMap<>();
        decision.put("subjectKey", subjectKey);
        decision.put("permissionCode", code);
        decision.put("granted", granted);
        decision.put("reason", reason);
        return decision;
    }

    private String currentUserReason(Map<String, Object> permission, List<Map<String, Object>> roles,
                                     List<Map<String, Object>> grantingRoles, boolean granted) {
        if (permission == null) return "权限码未在系统登记";
        if (granted) {
            String names = grantingRoles.stream().map(role -> String.valueOf(role.get("roleName")))
                    .collect(Collectors.joining("、"));
            return names.isBlank() ? "权限守卫判定为已授权" : "由角色「" + names + "」授予";
        }
        return roles.isEmpty() ? "当前账号没有生效角色" : "当前生效角色均未授予该权限";
    }

    private Map<String, Object> basePermissionResult(String code, Map<String, Object> permission) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("permissionCode", code);
        result.put("registered", permission != null);
        result.put("permission", permission);
        return result;
    }

    private List<String> normalizeCodes(List<String> values) {
        if (values == null) return List.of();
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) codes.add(value.trim());
        }
        return new ArrayList<>(codes);
    }

    private String normalizeCode(String value) {
        if (value == null || value.isBlank()) throw new BusinessException("权限码不能为空");
        return value.trim();
    }

    private void ensureAllPermissionsExist(List<String> codes, List<Map<String, Object>> permissions) {
        Set<String> existing = permissions.stream().map(item -> String.valueOf(item.get("permissionCode")))
                .collect(Collectors.toSet());
        List<String> missing = codes.stream().filter(code -> !existing.contains(code)).toList();
        if (!missing.isEmpty()) throw new BusinessException("包含未登记的权限码：" + String.join("、", missing));
    }

    private List<Map<String, Object>> orderPermissions(List<String> codes, List<Map<String, Object>> permissions) {
        Map<String, Map<String, Object>> index = permissions.stream().collect(Collectors.toMap(
                item -> String.valueOf(item.get("permissionCode")), Function.identity()));
        return codes.stream().map(index::get).toList();
    }

    private Map<String, List<Map<String, Object>>> grantingRoles(List<Map<String, Object>> roles,
                                                                  List<String> codes) {
        if (roles.isEmpty() || codes.isEmpty()) return Map.of();
        List<Long> roleIds = roles.stream().map(item -> ((Number) item.get("roleId")).longValue()).toList();
        Set<String> keys = roleGrantKeys(roleIds, codes);
        Map<String, List<Map<String, Object>>> result = new LinkedHashMap<>();
        for (String code : codes) {
            List<Map<String, Object>> granted = roles.stream()
                    .filter(role -> keys.contains(grantKey(((Number) role.get("roleId")).longValue(), code)))
                    .toList();
            result.put(code, granted);
        }
        return result;
    }

    private Set<String> roleGrantKeys(List<Long> roleIds, List<String> codes) {
        if (roleIds.isEmpty() || codes.isEmpty()) return Set.of();
        String rolePlaceholders = placeholders(roleIds.size());
        String codePlaceholders = placeholders(codes.size());
        List<Object> args = new ArrayList<>(roleIds);
        args.addAll(codes);
        return new LinkedHashSet<>(jdbcTemplate.query(
                "SELECT rp.role_id, p.permission_code FROM aoa_role_permission rp " +
                        "JOIN aoa_permission p ON p.permission_id = rp.permission_id " +
                        "WHERE rp.role_id IN (" + rolePlaceholders + ") " +
                        "AND p.permission_code IN (" + codePlaceholders + ")",
                (rs, rowNum) -> grantKey(rs.getLong(1), rs.getString(2)), args.toArray()));
    }

    private boolean hasRolePermission(Long roleId, String code) {
        return Boolean.TRUE.equals(jdbcTemplate.query(
                "SELECT EXISTS(SELECT 1 FROM aoa_role_permission rp " +
                        "JOIN aoa_permission p ON p.permission_id = rp.permission_id " +
                        "WHERE rp.role_id = ? AND p.permission_code = ?)",
                rs -> rs.next() && rs.getBoolean(1), roleId, code));
    }

    private String grantKey(Long roleId, String code) {
        return roleId + "\u0000" + code;
    }

    private Map<String, Object> queryUser(Long userId) {
        return jdbcTemplate.query(
                "SELECT user_id, user_name, user_realname FROM aoa_user WHERE user_id = ?",
                rs -> {
                    if (!rs.next()) return null;
                    Map<String, Object> user = new LinkedHashMap<>();
                    user.put("userId", rs.getLong("user_id"));
                    user.put("userName", rs.getString("user_name"));
                    user.put("userRealname", rs.getString("user_realname"));
                    return user;
                }, userId);
    }

    private List<Map<String, Object>> queryAllPermissions() {
        return jdbcTemplate.query(
                "SELECT permission_id, permission_code, permission_name, module, description " +
                        "FROM aoa_permission ORDER BY module, permission_id",
                (rs, rowNum) -> permissionRow(rs.getLong("permission_id"), rs.getString("permission_code"),
                        rs.getString("permission_name"), rs.getString("module"), rs.getString("description")));
    }

    private List<Map<String, Object>> queryPermissions(List<String> codes) {
        return jdbcTemplate.query(
                "SELECT permission_id, permission_code, permission_name, module, description " +
                        "FROM aoa_permission WHERE permission_code IN (" + placeholders(codes.size()) + ")",
                (rs, rowNum) -> permissionRow(rs.getLong("permission_id"), rs.getString("permission_code"),
                        rs.getString("permission_name"), rs.getString("module"), rs.getString("description")),
                codes.toArray());
    }

    private Map<String, Object> queryPermission(String code) {
        return jdbcTemplate.query(
                "SELECT permission_id, permission_code, permission_name, module, description " +
                        "FROM aoa_permission WHERE permission_code = ?",
                rs -> rs.next() ? permissionRow(rs.getLong("permission_id"), rs.getString("permission_code"),
                        rs.getString("permission_name"), rs.getString("module"), rs.getString("description")) : null,
                code);
    }

    private Map<String, Object> permissionRow(Long id, String code, String name, String module, String description) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("permissionId", id);
        row.put("permissionCode", code);
        row.put("permissionName", name);
        row.put("module", module);
        row.put("description", description);
        return row;
    }

    private List<Map<String, Object>> queryAllRoles() {
        return jdbcTemplate.query(
                "SELECT role_id, role_name, role_code, data_scope FROM aoa_role_ ORDER BY role_id",
                (rs, rowNum) -> roleRow(rs.getLong("role_id"), rs.getString("role_name"),
                        rs.getString("role_code"), rs.getString("data_scope")));
    }

    private List<Map<String, Object>> queryRoles(List<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) return List.of();
        return jdbcTemplate.query(
                "SELECT role_id, role_name, role_code, data_scope FROM aoa_role_ " +
                        "WHERE role_id IN (" + placeholders(roleIds.size()) + ") ORDER BY role_id",
                (rs, rowNum) -> roleRow(rs.getLong("role_id"), rs.getString("role_name"),
                        rs.getString("role_code"), rs.getString("data_scope")),
                roleIds.toArray());
    }

    private Map<String, Object> queryRole(Long roleId) {
        return jdbcTemplate.query(
                "SELECT role_id, role_name, role_code, data_scope FROM aoa_role_ WHERE role_id = ?",
                rs -> rs.next() ? roleRow(rs.getLong("role_id"), rs.getString("role_name"),
                        rs.getString("role_code"), rs.getString("data_scope")) : null,
                roleId);
    }

    private Map<String, Object> roleRow(Long id, String name, String code, String scope) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("roleId", id);
        row.put("roleName", name);
        row.put("roleCode", code);
        row.put("dataScope", scope);
        return row;
    }

    private String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    private String displayName(Object realName, Object userName) {
        String preferred = realName == null ? "" : realName.toString().trim();
        return preferred.isEmpty() ? String.valueOf(userName) : preferred;
    }
}
