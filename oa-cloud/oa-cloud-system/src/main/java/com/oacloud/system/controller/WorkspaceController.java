package com.oacloud.system.controller;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.dto.PlatformDashboardResponse;
import com.oacloud.system.service.PlatformDashboardService;
import com.oacloud.system.service.WorkspaceOverviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工作台公共统计 Controller
 *
 * 首页工作台是所有登录角色都会访问的页面，这里的接口只返回聚合数字，
 * 不需要 system:user:read 等平台治理权限，避免业务角色（部门经理/普通员工/公司领导）
 * 一打开首页就提示“权限不足”。
 */
@Tag(name = "工作台统计")
@RestController
@RequestMapping({"/api/system/workspace"})
@RequiredArgsConstructor
public class WorkspaceController {

    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;
    private final PlatformDashboardService platformDashboardService;
    private final WorkspaceOverviewService workspaceOverviewService;

    @Operation(summary = "平台治理工作台")
    @GetMapping("/platform")
    public R<PlatformDashboardResponse> platform(@RequestParam(defaultValue = "7") int days,
                                                  @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:home:read");
        return R.ok(platformDashboardService.getDashboard(days));
    }

    @Operation(summary = "工作台汇总统计")
    @GetMapping("/summary")
    public R<Map<String, Object>> summary(@RequestHeader("X-User-Id") Long requesterId) {
        if (!permissionGuard.isAccountActive(requesterId)) {
            throw new BusinessException("当前账号不可用");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("onDutyEmployees", countOnDutyEmployees());
        return R.ok(result);
    }

    @Operation(summary = "首页概览（四张统计卡数值与迷你图数据）")
    @GetMapping("/overview")
    public R<Map<String, Object>> overview(@RequestHeader("X-User-Id") Long requesterId) {
        if (!permissionGuard.isAccountActive(requesterId)) {
            throw new BusinessException("当前账号不可用");
        }
        // 只返回当前登录人自己的口径（打卡 / 待办 / 通知），不做跨人数据暴露
        return R.ok(workspaceOverviewService.overview(requesterId));
    }

    @Operation(summary = "成员目录（选人控件使用，返回全公司在职成员）")
    @GetMapping("/users")
    public R<Map<String, Object>> users(@RequestHeader("X-User-Id") Long requesterId) {
        if (!permissionGuard.isAccountActive(requesterId)) {
            throw new BusinessException("当前账号不可用");
        }
        // 业务要求：任务发布人选人全公司可见，后端不再按 data_scope 隔离。
        String sql =
                "SELECT u.user_id AS userId, u.user_name AS userName, u.user_realname AS userRealname, " +
                        "u.dept_id AS deptId, u.position_id AS positionId, d.dept_name AS deptName " +
                        "FROM aoa_user u LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id " +
                        "WHERE u.user_isoffice = 1 AND u.account_status = 'ACTIVE' " +
                        "ORDER BY u.dept_id, u.user_id";
        List<Map<String, Object>> members = jdbcTemplate.query(sql, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", rs.getLong("userId"));
            row.put("userName", rs.getString("userName"));
            row.put("userRealname", rs.getString("userRealname"));
            row.put("deptId", rs.getObject("deptId"));
            row.put("positionId", rs.getObject("positionId"));
            row.put("deptName", rs.getString("deptName"));
            return row;
        });
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("members", members);
        return R.ok(result);
    }

    @Operation(summary = "当前登录人权限码")
    @GetMapping("/permissions")
    public R<List<String>> permissions(@RequestHeader("X-User-Id") Long requesterId) {
        if (!permissionGuard.isAccountActive(requesterId)) {
            throw new BusinessException("当前账号不可用");
        }
        // 只返回调用者自己的权限码，用于前端按钮显隐，天然无越权风险。
        return R.ok(permissionGuard.permissionCodes(requesterId));
    }

    /** 在岗成员总数：仅返回数字，不暴露任何用户明细。 */
    private Long countOnDutyEmployees() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM aoa_user WHERE user_isoffice = 1 AND account_status = 'ACTIVE'",
                Long.class);
        return count == null ? 0L : count;
    }
}
