package com.oacloud.common.security;

import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Database-backed RBAC and data-scope checks.
 *
 * Identity still comes from X-User-Id because gateway authentication is intentionally
 * unchanged for this project. These checks enforce business permissions after identity
 * has been supplied by the caller.
 *
 * <p>数据库支撑的 RBAC 权限与数据范围校验组件：用户身份由网关解析 JWT 后透传
 * （X-User-Id 请求头），本类只负责"这个人能不能做这件事"的判定，包括：</p>
 * <ul>
 *   <li>功能权限：用户 → 角色（主角色 + 临时角色）→ 权限码（aoa_role_permission / aoa_permission）</li>
 *   <li>数据范围：ALL / DEPT_TREE / DEPT / SELF 四级，另支持部门间协作授权（跨部门派活）</li>
 *   <li>特殊限制：实习生（INTERN）身份禁用部分敏感权限</li>
 * </ul>
 */
// @Component：注册为 Spring Bean，各微服务的 Service 直接注入使用
// @RequiredArgsConstructor：Lombok 注解，为所有 final 字段生成构造器，实现构造器注入
@Component
@RequiredArgsConstructor
public class PermissionGuard {

    /** 实习生（employment_type=INTERN）一律禁用的敏感权限码集合 */
    private static final Set<String> INTERN_DENIED_PERMISSIONS = Set.of(
            "task:create", "file:share", "ai:draft"
    );

    /** Spring JDBC 模板，本类所有权限/范围查询都直接走它（无需经过 MyBatis） */
    private final JdbcTemplate jdbcTemplate;

    /**
     * 权限断言：用户不具备指定权限码时直接抛业务异常（权限不足），中断当前操作。
     */
    public void require(Long userId, String permissionCode) {
        if (!hasPermission(userId, permissionCode)) {
            throw new BusinessException("权限不足：" + permissionCode);
        }
    }

    /**
     * 判断用户是否持有指定权限码。
     * 判定链：实习生降权检查 → 解析生效角色 → 查角色-权限关联表是否存在该权限码。
     */
    public boolean hasPermission(Long userId, String permissionCode) {
        // 参数不完整直接判无权限
        if (userId == null || permissionCode == null || permissionCode.isBlank()) return false;
        // 实习生身份命中禁用清单则一律拒绝
        if (isIntern(userId) && INTERN_DENIED_PERMISSIONS.contains(permissionCode)) return false;
        List<Long> roleIds = effectiveRoleIds(userId);
        if (roleIds.isEmpty()) return false;
        // 动态拼 IN 占位符（?, ?, ...），配合参数化查询防止 SQL 注入
        String placeholders = String.join(",", roleIds.stream().map(ignored -> "?").toList());
        List<Object> args = new ArrayList<>();
        args.add(permissionCode);
        args.addAll(roleIds);
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_role_permission rp " +
                        "JOIN aoa_permission p ON p.permission_id = rp.permission_id " +
                        "WHERE p.permission_code = ? AND rp.role_id IN (" + placeholders + ")",
                Integer.class,
                args.toArray());
        return count != null && count > 0;
    }

    /**
     * 当前用户生效的全部权限码。
     * 与 {@link #hasPermission} 使用同一套角色解析（含实习生降权、临时角色有效期），
     * 返回结果只用于前端做按钮级显隐，真正的拦截仍以后端 require() 为准。
     */
    public List<String> permissionCodes(Long userId) {
        List<Long> roleIds = effectiveRoleIds(userId);
        if (roleIds.isEmpty()) return List.of();
        String placeholders = String.join(",", roleIds.stream().map(ignored -> "?").toList());
        List<String> permissions = jdbcTemplate.query(
                "SELECT DISTINCT p.permission_code FROM aoa_role_permission rp " +
                        "JOIN aoa_permission p ON p.permission_id = rp.permission_id " +
                        "WHERE rp.role_id IN (" + placeholders + ") " +
                        "ORDER BY p.permission_code",
                // 行映射器：每行取第一列（permission_code）转成 String
                (rs, rowNum) -> rs.getString(1),
                roleIds.toArray());
        // 实习生剔除敏感权限，保证前后端口径一致
        if (isIntern(userId)) permissions.removeIf(INTERN_DENIED_PERMISSIONS::contains);
        return permissions;
    }

    /**
     * 解析用户当前"生效"的全部角色ID：
     * 主角色（aoa_user.role_id）+ 临时角色（aoa_user_role，需启用且在有效期内），
     * 用 LinkedHashSet 去重并保持稳定顺序。
     */
    public List<Long> effectiveRoleIds(Long userId) {
        if (userId == null) return List.of();
        LinkedHashSet<Long> roles = new LinkedHashSet<>();
        // 主角色：直接挂在用户表上的角色
        List<Long> primary = jdbcTemplate.query(
                "SELECT role_id FROM aoa_user WHERE user_id = ? AND role_id IS NOT NULL",
                (rs, rowNum) -> rs.getLong(1), userId);
        roles.addAll(primary);
        // 临时角色：is_active=1 且当天在 [valid_from, valid_until] 有效期内
        List<Long> assigned = jdbcTemplate.query(
                "SELECT role_id FROM aoa_user_role WHERE user_id = ? AND is_active = 1 " +
                        "AND (valid_from IS NULL OR valid_from <= CURRENT_DATE) " +
                        "AND (valid_until IS NULL OR valid_until >= CURRENT_DATE)",
                (rs, rowNum) -> rs.getLong(1), userId);
        roles.addAll(assigned);
        return new ArrayList<>(roles);
    }

    /**
     * 用户的数据范围（取其所有角色中最大的范围）：
     * ALL（全公司）&gt; DEPT_TREE（本部门及子孙）&gt; DEPT（仅本部门）&gt; SELF（仅本人）。
     * 无角色时兜底为 SELF。
     */
    public String dataScope(Long userId) {
        List<Long> roleIds = effectiveRoleIds(userId);
        if (roleIds.isEmpty()) return "SELF";
        String placeholders = String.join(",", roleIds.stream().map(ignored -> "?").toList());
        List<String> scopes = jdbcTemplate.query(
                "SELECT data_scope FROM aoa_role_ WHERE role_id IN (" + placeholders + ")",
                (rs, rowNum) -> rs.getString(1), roleIds.toArray());
        // 按范围从大到小判定，命中即返回
        if (scopes.contains("ALL")) return "ALL";
        if (scopes.contains("DEPT_TREE")) return "DEPT_TREE";
        if (scopes.contains("DEPT")) return "DEPT";
        return "SELF";
    }

    /**
     * 判断当前用户能否看到/操作目标用户的数据：
     * 本人恒可看；再按请求者的数据范围逐级判定（ALL / DEPT / DEPT_TREE）。
     */
    public boolean canAccessUser(Long requesterId, Long targetUserId) {
        if (requesterId == null || targetUserId == null) return false;
        // 自己的数据自己可见
        if (Objects.equals(requesterId, targetUserId)) return true;
        String scope = dataScope(requesterId);
        // ALL 范围可见全公司任何人
        if ("ALL".equals(scope)) return true;
        Long requesterDept = userDept(requesterId);
        Long targetDept = userDept(targetUserId);
        // 任一方没有部门归属则按不可见处理
        if (requesterDept == null || targetDept == null) return false;
        // DEPT：仅同部门可见
        if ("DEPT".equals(scope)) return Objects.equals(requesterDept, targetDept);
        // DEPT_TREE：本部门树（含协作授权部门）可见
        if ("DEPT_TREE".equals(scope)) return visibleDeptIds(requesterId).contains(targetDept);
        return false;
    }

    /**
     * 当前用户可下发任务的部门集合：
     * ALL = 全公司；DEPT_TREE = 本部门及子孙部门 + 跨部门协作授权的部门（含子孙）；DEPT = 仅同部门；SELF = 空集。
     */
    public Set<Long> visibleDeptIds(Long userId) {
        if (userId == null) return Set.of();
        String scope = dataScope(userId);
        // ALL：全部部门；SELF：一个部门都不能派活
        if ("ALL".equals(scope)) return allDeptIds();
        if ("SELF".equals(scope)) return Set.of();
        Long deptId = userDept(userId);
        if (deptId == null) return Set.of();
        // 基础集合 = 本部门及子孙部门
        Set<Long> result = new HashSet<>(deptTreeIds(deptId));
        // DEPT_TREE 范围额外叠加跨部门协作授权的部门
        if ("DEPT_TREE".equals(scope)) result.addAll(collaborationDeptIds(deptId));
        return result;
    }

    /**
     * 通过 aoa_dept_collaboration 授权给该部门的协作部门（含目标部门的子孙部门）。
     * 只在有效期内且启用状态才生效，用于临时项目组这类有时限的场景。
     * direction = BOTH 时反向生效：B 被授权给 A 的同时，A 也可给 B 派活。
     */
    public Set<Long> collaborationDeptIds(Long deptId) {
        if (deptId == null) return Set.of();
        // 第一段：from_dept_id = 我方，取被授权的 to_dept_id；
        // 第二段（UNION）：direction=BOTH 时反向也生效
        List<Long> granted = jdbcTemplate.query(
                "SELECT to_dept_id FROM aoa_dept_collaboration " +
                        "WHERE from_dept_id = ? AND status = 1 " +
                        "AND (start_date IS NULL OR start_date <= CURRENT_DATE) " +
                        "AND (end_date IS NULL OR end_date >= CURRENT_DATE) " +
                        "UNION " +
                        "SELECT from_dept_id FROM aoa_dept_collaboration " +
                        "WHERE to_dept_id = ? AND direction = 'BOTH' AND status = 1 " +
                        "AND (start_date IS NULL OR start_date <= CURRENT_DATE) " +
                        "AND (end_date IS NULL OR end_date >= CURRENT_DATE)",
                (rs, rowNum) -> rs.getLong(1), deptId, deptId);
        // 协作范围同样向下穿透到对方的子孙部门
        Set<Long> result = new HashSet<>();
        for (Long target : granted) result.addAll(deptTreeIds(target));
        return result;
    }

    /**
     * 全公司所有部门ID集合（ALL 数据范围用）。
     */
    public Set<Long> allDeptIds() {
        return new HashSet<>(jdbcTemplate.query("SELECT dept_id FROM aoa_dept",
                (rs, rowNum) -> rs.getLong(1)));
    }

    /**
     * 返回指定部门及其所有子孙部门的 ID 集合（包含自身）。
     *
     * <p>实现：一次性取全量 (dept_id, parent_id)，在内存中建"父→子"映射后
     * 从目标部门开始 BFS 广度优先遍历，避免多层级 SQL 递归查询。</p>
     */
    public Set<Long> deptTreeIds(Long deptId) {
        if (deptId == null) return Set.of();
        List<long[]> pairs = jdbcTemplate.query(
                "SELECT dept_id, parent_id FROM aoa_dept",
                (rs, rowNum) -> new long[]{rs.getLong("dept_id"), rs.getLong("parent_id")});
        // 构建 parentId -> 子部门ID集合 的邻接表
        Map<Long, Set<Long>> parentToChildren = new HashMap<>();
        for (long[] pair : pairs) {
            parentToChildren.computeIfAbsent(pair[1], k -> new HashSet<>()).add(pair[0]);
        }
        // BFS：从目标部门逐层向下收集子孙部门；result 同时承担去重（防环）职责
        Set<Long> result = new HashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(deptId);
        while (!queue.isEmpty()) {
            Long current = queue.poll();
            // add 返回 false 说明已访问过，跳过，防止环形数据导致死循环
            if (current == null || !result.add(current)) continue;
            Set<Long> children = parentToChildren.get(current);
            if (children != null) queue.addAll(children);
        }
        return result;
    }

    /**
     * 判断用户是否为实习生（aoa_user.employment_type = INTERN，忽略大小写）。
     */
    public boolean isIntern(Long userId) {
        String type = jdbcTemplate.query(
                "SELECT employment_type FROM aoa_user WHERE user_id = ?",
                rs -> rs.next() ? rs.getString(1) : null, userId);
        return "INTERN".equalsIgnoreCase(type);
    }

    /**
     * 判断账号当前是否可用：在职状态 + 账号状态 ACTIVE + 账号有效期覆盖今天。
     * 任一条件不满足即视为不可用。
     */
    public boolean isAccountActive(Long userId) {
        return Boolean.TRUE.equals(jdbcTemplate.query(
                "SELECT user_isoffice, account_status, valid_from, valid_until FROM aoa_user WHERE user_id = ?",
                rs -> {
                    // 用户不存在直接判不可用
                    if (!rs.next()) return false;
                    Date from = rs.getDate("valid_from");
                    Date until = rs.getDate("valid_until");
                    LocalDate today = LocalDate.now();
                    // 三重校验：在职、账号 ACTIVE、账号有效期（空值表示不限制）
                    return rs.getInt("user_isoffice") == 1
                            && "ACTIVE".equalsIgnoreCase(rs.getString("account_status"))
                            && (from == null || !today.isBefore(from.toLocalDate()))
                            && (until == null || !today.isAfter(until.toLocalDate()));
                }, userId));
    }

    /**
     * 查询用户所属部门ID，无部门时返回 null。
     */
    public Long userDept(Long userId) {
        return jdbcTemplate.query("SELECT dept_id FROM aoa_user WHERE user_id = ?",
                rs -> rs.next() ? rs.getObject(1, Long.class) : null, userId);
    }
}
