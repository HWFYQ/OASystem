package com.oacloud.screen.support;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 依据用户角色解析「大屏可见范围」。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>取用户当前生效的全部角色，可见范围按 <code>ALL &gt; DEPT_TREE &gt; DEPT &gt; SELF</code>
 *       取最宽的那个（一人多角色时，能看到更多数据的角色优先）。</li>
 *   <li>映射关系：<code>ALL → ORG</code>（全组织运营版）、
 *       <code>DEPT_TREE / DEPT → DEPT</code>（本部门运营版）、
 *       <code>SELF → SELF</code>（个人工作台版）。</li>
 *   <li>查不到用户 / 查不到角色时一律退回 {@code SELF}，遵循最小可见原则。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScreenScopeResolver {

    /** 由宽到窄 */
    private static final List<String> SCOPE_WIDTH = List.of("ALL", "DEPT_TREE", "DEPT", "SELF");

    /** 系统管理员角色编码：全组织数据范围的角色不止它一个，治理屏必须单独认这个 */
    private static final String SYS_ADMIN_CODE = "SYS_ADMIN";

    /** JdbcTemplate：用户/角色/部门树的直接查询（大屏同库直连） */
    private final JdbcTemplate jdbcTemplate;

    /**
     * 解析当前用户的大屏可见范围：查用户信息 + 生效角色 → 取最宽数据范围 → 映射视图类型。
     */
    public ScreenScope resolve(Long userId) {
        String realName = "";
        Long deptId = null;
        String deptName = "";
        try {
            Map<String, Object> user = jdbcTemplate.queryForMap(
                    "SELECT COALESCE(NULLIF(u.user_realname, ''), u.user_name, '') realName, " +
                            " u.dept_id deptId, COALESCE(d.dept_name, '') deptName " +
                            "FROM aoa_user u LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                            "WHERE u.user_id = ?", userId);
            realName = ScreenNames.str(user.get("realName"));
            deptId = user.get("deptId") == null ? null : ScreenNames.lng(user.get("deptId"));
            deptName = ScreenNames.str(user.get("deptName"));
        } catch (Exception e) {
            log.warn("大屏解析用户信息失败，退回个人视角 userId={}", userId, e);
        }

        List<Map<String, Object>> roles = jdbcTemplate.queryForList(
                "SELECT r.role_name roleName, r.role_code roleCode, r.data_scope dataScope " +
                        "FROM aoa_user_role ur JOIN aoa_role_ r ON r.role_id = ur.role_id " +
                        "WHERE ur.user_id = ? AND ur.is_active = 1 " +
                        "  AND (ur.valid_from IS NULL OR ur.valid_from <= CURDATE()) " +
                        "  AND (ur.valid_until IS NULL OR ur.valid_until >= CURDATE()) " +
                        "ORDER BY r.role_id ASC", userId);

        List<String> roleNames = roles.stream()
                .map(r -> ScreenNames.str(r.get("roleName")))
                .filter(s -> !s.isEmpty())
                .toList();

        String dataScope = roles.stream()
                .map(r -> ScreenNames.str(r.get("dataScope")))
                .filter(s -> !s.isEmpty())
                .min(Comparator.comparingInt(s -> {
                    int index = SCOPE_WIDTH.indexOf(s);
                    return index < 0 ? Integer.MAX_VALUE : index;
                }))
                .orElse("SELF");
        if (!SCOPE_WIDTH.contains(dataScope)) dataScope = "SELF";

        String roleName = roleNames.isEmpty() ? "" : roleNames.get(0);
        String roleCode = roles.isEmpty() ? "" : ScreenNames.str(roles.get(0).get("roleCode"));
        // 主角色取「可见范围最宽」的那个，而不是 role_id 最小的
        for (Map<String, Object> row : roles) {
            if (dataScope.equals(ScreenNames.str(row.get("dataScope")))) {
                roleName = ScreenNames.str(row.get("roleName"));
                roleCode = ScreenNames.str(row.get("roleCode"));
                break;
            }
        }

        ScreenScope.View view = switch (dataScope) {
            case "ALL" -> ScreenScope.View.ORG;
            case "DEPT_TREE", "DEPT" -> ScreenScope.View.DEPT;
            default -> ScreenScope.View.SELF;
        };

        // 系统管理员单独判定：人事/财务/行政/公司领导虽同为 ALL，但只给他们看业务运营大屏
        boolean systemAdmin = roles.stream()
                .anyMatch(r -> SYS_ADMIN_CODE.equals(ScreenNames.str(r.get("roleCode"))));

        return new ScreenScope(userId, realName, deptId, deptName, roleName, roleCode,
                roleNames, dataScope, view, systemAdmin);
    }

    /**
     * 部门可见范围内的部门 id（含子部门）。
     *
     * <p>仅 {@code DEPT} 视图需要；{@code ORG} 返回空列表表示不做部门限制。</p>
     */
    public List<Long> resolveDeptIds(Long deptId) {
        if (deptId == null) return List.of();
        try {
            return jdbcTemplate.queryForList(
                    "WITH RECURSIVE sub(id) AS (" +
                            "  SELECT ? " +
                            "  UNION ALL " +
                            "  SELECT d.dept_id FROM aoa_dept d JOIN sub s ON d.parent_id = s.id" +
                            ") SELECT id FROM sub", Long.class, deptId);
        } catch (Exception e) {
            log.warn("大屏解析部门树失败，退化为本部门 deptId={}", deptId, e);
            return List.of(deptId);
        }
    }
}
