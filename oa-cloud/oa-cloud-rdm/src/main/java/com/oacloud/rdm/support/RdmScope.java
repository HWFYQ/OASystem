package com.oacloud.rdm.support;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 项目数据范围。
 *
 * <p>核心约定：项目挂在项目小组（aoa_dept 子节点）上，rdm_project.team_id 就是 dept_id，
 * 因此可以直接复用 PermissionGuard 的部门树可见范围，无需另造一套项目权限体系。</p>
 *
 * <ul>
 *   <li>data_scope = ALL：全部项目；</li>
 *   <li>data_scope = DEPT_TREE：本小组及子孙小组的项目 + 自己作为成员参与的项目（跨组借调）；</li>
 *   <li>data_scope = SELF：仅自己作为成员参与的项目。</li>
 * </ul>
 *
 * <p>以上是"看得见"的口径。"能改"另有一套，两者不要混用：</p>
 * <ul>
 *   <li>研发部经理（持有 rdm:project:manage）：全公司项目可见、可操作；</li>
 *   <li>项目经理：看得见的项目很多，但只能操作自己负责的项目（见 {@link #requireOperable}）；</li>
 *   <li>普通成员：一律只读。</li>
 * </ul>
 *
 * <p>另：台账"我参与的"页签口径比可见范围更宽——只要在 rdm_project_member 里挂了任何角色
 * （含商务主管 COMMERCIAL）都算参与，与"我负责的"（项目负责人）是两回事。</p>
 */
@Component
@RequiredArgsConstructor
public class RdmScope {

    private final PermissionGuard permissionGuard;
    private final JdbcTemplate jdbcTemplate;

    /** 全量项目管理权限：研发部经理（研发中心总监）专用，跨部门对所有项目都能操作 */
    public static final String MANAGE_ALL_PERMISSION = "rdm:project:manage";

    /** 当前用户可查看的项目 ID 集合 */
    public Set<Long> visibleProjectIds(Long userId) {
        if (userId == null) return Set.of();
        // 研发部经理看全公司项目：不给全量，他就只能在自己部门树里管事，"所有权限"无从谈起
        if (canManageAllProjects(userId)) return allProjectIds();
        String scope = permissionGuard.dataScope(userId);
        Set<Long> result = new HashSet<>();
        if ("ALL".equals(scope)) {
            result.addAll(allProjectIds());
            return result;
        }
        if (!"SELF".equals(scope)) {
            Set<Long> depts = permissionGuard.visibleDeptIds(userId);
            if (!depts.isEmpty()) {
                String ph = placeholders(depts.size());
                List<Object> args = new ArrayList<>(depts);
                result.addAll(jdbcTemplate.query(
                        "SELECT project_id FROM rdm_project WHERE team_id IN (" + ph + ")",
                        (rs, row) -> rs.getLong(1), args.toArray()));
            }
        }
        // 跨组参与：项目成员关系始终生效
        result.addAll(memberProjectIds(userId));
        return result;
    }

    public Set<Long> allProjectIds() {
        return new HashSet<>(jdbcTemplate.query("SELECT project_id FROM rdm_project",
                (rs, row) -> rs.getLong(1)));
    }

    public Set<Long> memberProjectIds(Long userId) {
        if (userId == null) return Set.of();
        return new HashSet<>(jdbcTemplate.query(
                "SELECT project_id FROM rdm_project_member WHERE user_id = ? AND status = 1",
                (rs, row) -> rs.getLong(1), userId));
    }

    /** 是否拥有全量项目管理权限（研发部经理） */
    public boolean canManageAllProjects(Long userId) {
        return permissionGuard.hasPermission(userId, MANAGE_ALL_PERMISSION);
    }

    /**
     * 是否为该项目负责人。
     *
     * <p>口径（两处只要命中一处就算）：项目的 manager_user_id 是自己，
     * 或成员表里给自己登记的角色是 PROJECT_MANAGER。
     * 只认一处的话，历史数据里"经理字段"与"成员角色"不一致的项目会把真正的负责人挡在外面。</p>
     */
    public boolean isProjectOwner(Long userId, Long projectId) {
        if (userId == null || projectId == null) return false;
        Integer asManager = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_project WHERE project_id = ? AND manager_user_id = ?",
                Integer.class, projectId, userId);
        if (asManager != null && asManager > 0) return true;
        Integer asMember = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_project_member WHERE project_id = ? AND user_id = ? " +
                        "AND role_code = 'PROJECT_MANAGER' AND status = 1",
                Integer.class, projectId, userId);
        return asMember != null && asMember > 0;
    }

    /** 本人担任负责人的项目 ID 集合（列表打标用，避免逐项目查库） */
    public Set<Long> ownedProjectIds(Long userId) {
        if (userId == null) return Set.of();
        Set<Long> ids = new HashSet<>(jdbcTemplate.query(
                "SELECT project_id FROM rdm_project WHERE manager_user_id = ?",
                (rs, row) -> rs.getLong(1), userId));
        ids.addAll(jdbcTemplate.query(
                "SELECT project_id FROM rdm_project_member WHERE user_id = ? " +
                        "AND role_code = 'PROJECT_MANAGER' AND status = 1",
                (rs, row) -> rs.getLong(1), userId));
        return ids;
    }

    /**
     * 能否操作该项目（写）：研发部经理全量放行，其余人只能动自己负责的项目。
     *
     * <p>只读场景仍走 requireProject，能看见 ≠ 能改。</p>
     */
    public boolean canOperateProject(Long userId, Long projectId) {
        if (userId == null || projectId == null) return false;
        if (canManageAllProjects(userId)) return true;
        return isProjectOwner(userId, projectId);
    }

    /** 项目可见性校验，不可见直接抛业务异常 */
    public void requireProject(Long userId, Long projectId) {
        if (projectId == null) throw new BusinessException("项目ID不能为空");
        if (!visibleProjectIds(userId).contains(projectId)) {
            throw new BusinessException("无权访问该项目：" + projectId);
        }
    }

    /** 写操作校验：先保证看得见，再要求是自己负责的项目（研发部经理不受限） */
    public void requireOperable(Long userId, Long projectId) {
        requireProject(userId, projectId);
        if (canManageAllProjects(userId)) return;
        if (!isProjectOwner(userId, projectId)) {
            throw new BusinessException("只能操作自己负责的项目：" + projectId);
        }
    }

    /** 能否查看成本与毛利（敏感数据） */
    public boolean canSeeCost(Long userId) {
        return permissionGuard.hasPermission(userId, "rdm:cost:read");
    }

    /** 指定用户可见的部门（项目小组）集合，用于立项单等按小组归属过滤 */
    public Set<Long> visibleDeptIds(Long userId) {
        if (userId == null) return Set.of();
        return permissionGuard.visibleDeptIds(userId);
    }

    /** data_scope 是否为全公司 */
    public boolean isAllScope(Long userId) {
        return "ALL".equals(permissionGuard.dataScope(userId));
    }

    /** 项目状态是否允许录入成本/计量（仅在建及之后） */
    public boolean isCostOpen(String status) {
        return status != null && Set.of("ACTIVE", "SUSPENDED", "DONE", "SETTLING", "CLOSED").contains(status);
    }

    public String projectStatus(Long projectId) {
        try {
            return jdbcTemplate.queryForObject("SELECT status FROM rdm_project WHERE project_id = ?",
                    String.class, projectId);
        } catch (Exception e) {
            return null;
        }
    }

    private String placeholders(int n) {
        return String.join(",", java.util.Collections.nCopies(n, "?"));
    }
}
