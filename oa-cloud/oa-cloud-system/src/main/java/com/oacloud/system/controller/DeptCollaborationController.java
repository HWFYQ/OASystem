package com.oacloud.system.controller;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 跨部门协作授权管理
 *
 * 默认按 data_scope 隔离：部门经理只能给本部门（含子部门）派活。
 * 这里提供显式授权，让 A 部门可以给 B 部门派活，用于临时项目组等协同场景。
 * 授权带有效期，到期自动失效，不会永久放宽数据范围。
 */
@Tag(name = "跨部门协作授权")
@RestController
@RequestMapping("/api/system/dept-collaboration")
@RequiredArgsConstructor
public class DeptCollaborationController {

    private final JdbcTemplate jdbcTemplate;
    private final PermissionGuard permissionGuard;

    private static final String LIST_SQL =
            "SELECT c.collab_id AS collabId, c.from_dept_id AS fromDeptId, f.dept_name AS fromDeptName, " +
                    "c.to_dept_id AS toDeptId, t.dept_name AS toDeptName, c.biz_type AS bizType, " +
                    "c.direction AS direction, " +
                    "c.start_date AS startDate, c.end_date AS endDate, c.status AS status, " +
                    "c.remark AS remark, c.create_time AS createTime " +
                    "FROM aoa_dept_collaboration c " +
                    "LEFT JOIN aoa_dept f ON f.dept_id = c.from_dept_id " +
                    "LEFT JOIN aoa_dept t ON t.dept_id = c.to_dept_id " +
                    "ORDER BY c.status DESC, c.collab_id DESC";

    @Operation(summary = "协作授权列表")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:collab:manage");
        return R.ok(jdbcTemplate.query(LIST_SQL, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("collabId", rs.getLong("collabId"));
            row.put("fromDeptId", rs.getObject("fromDeptId"));
            row.put("fromDeptName", rs.getString("fromDeptName"));
            row.put("toDeptId", rs.getObject("toDeptId"));
            row.put("toDeptName", rs.getString("toDeptName"));
            row.put("bizType", rs.getString("bizType"));
            String direction = rs.getString("direction");
            row.put("direction", direction == null || direction.isBlank() ? "ONE_WAY" : direction);
            row.put("startDate", rs.getString("startDate"));
            row.put("endDate", rs.getString("endDate"));
            row.put("status", rs.getInt("status"));
            row.put("remark", rs.getString("remark"));
            row.put("createTime", rs.getTimestamp("createTime"));
            return row;
        }));
    }

    @Operation(summary = "新增协作授权")
    @PostMapping
    public R<Void> add(@RequestBody Map<String, Object> body, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:collab:manage");
        Long fromDeptId = toLong(body.get("fromDeptId"));
        Long toDeptId = toLong(body.get("toDeptId"));
        validate(fromDeptId, toDeptId);
        String direction = normalizeDirection(body.get("direction"));
        if (exists(fromDeptId, toDeptId, null)) throw new BusinessException("该协作关系已存在");
        if (existsBothWay(fromDeptId, toDeptId)) throw new BusinessException("已存在双向协作授权，无需重复添加");
        jdbcTemplate.update(
                "INSERT INTO aoa_dept_collaboration (from_dept_id, to_dept_id, biz_type, direction, start_date, end_date, status, remark, create_by) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                fromDeptId, toDeptId,
                strOr(body.get("bizType"), "TASK"),
                direction,
                toStr(body.get("startDate")), toStr(body.get("endDate")),
                intOr(body.get("status"), 1),
                toStr(body.get("remark")), requesterId);
        return R.ok();
    }

    @Operation(summary = "修改协作授权")
    @PutMapping
    public R<Void> update(@RequestBody Map<String, Object> body, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:collab:manage");
        Long collabId = toLong(body.get("collabId"));
        if (collabId == null) throw new BusinessException("缺少协作ID");
        Long fromDeptId = toLong(body.get("fromDeptId"));
        Long toDeptId = toLong(body.get("toDeptId"));
        validate(fromDeptId, toDeptId);
        String direction = normalizeDirection(body.get("direction"));
        if (exists(fromDeptId, toDeptId, collabId)) throw new BusinessException("该协作关系已存在");
        if (existsBothWay(fromDeptId, toDeptId, collabId)) throw new BusinessException("已存在双向协作授权，无需重复添加");
        jdbcTemplate.update(
                "UPDATE aoa_dept_collaboration SET from_dept_id = ?, to_dept_id = ?, biz_type = ?, direction = ?, " +
                        "start_date = ?, end_date = ?, status = ?, remark = ?, update_time = NOW() WHERE collab_id = ?",
                fromDeptId, toDeptId,
                strOr(body.get("bizType"), "TASK"),
                direction,
                toStr(body.get("startDate")), toStr(body.get("endDate")),
                intOr(body.get("status"), 1),
                toStr(body.get("remark")), collabId);
        return R.ok();
    }

    @Operation(summary = "启停协作授权")
    @PutMapping("/{id}/status")
    public R<Void> changeStatus(@PathVariable Long id,
                                @RequestBody(required = false) Map<String, Object> body,
                                @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:collab:manage");
        int status = body == null ? 1 : intOr(body.get("status"), 1);
        jdbcTemplate.update("UPDATE aoa_dept_collaboration SET status = ?, update_time = NOW() WHERE collab_id = ?",
                status, id);
        return R.ok();
    }

    @Operation(summary = "删除协作授权")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:collab:manage");
        jdbcTemplate.update("DELETE FROM aoa_dept_collaboration WHERE collab_id = ?", id);
        return R.ok();
    }

    private void validate(Long fromDeptId, Long toDeptId) {
        if (fromDeptId == null || toDeptId == null) throw new BusinessException("请选择授权部门与目标部门");
        if (fromDeptId.equals(toDeptId)) throw new BusinessException("同一部门无需协作授权");
    }

    private boolean exists(Long fromDeptId, Long toDeptId, Long excludeId) {
        if (fromDeptId == null || toDeptId == null) return false;
        Integer count;
        if (excludeId == null) {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM aoa_dept_collaboration WHERE from_dept_id = ? AND to_dept_id = ?",
                    Integer.class, fromDeptId, toDeptId);
        } else {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM aoa_dept_collaboration WHERE from_dept_id = ? AND to_dept_id = ? AND collab_id <> ?",
                    Integer.class, fromDeptId, toDeptId, excludeId);
        }
        return count != null && count > 0;
    }

    /**
     * 反向已存在双向授权时，再正向加一条单向没有意义，直接提示。
     */
    private boolean existsBothWay(Long fromDeptId, Long toDeptId) {
        return existsBothWay(fromDeptId, toDeptId, null);
    }

    private boolean existsBothWay(Long fromDeptId, Long toDeptId, Long excludeId) {
        if (fromDeptId == null || toDeptId == null) return false;
        Integer count;
        if (excludeId == null) {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM aoa_dept_collaboration " +
                            "WHERE from_dept_id = ? AND to_dept_id = ? AND direction = 'BOTH'",
                    Integer.class, toDeptId, fromDeptId);
        } else {
            count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM aoa_dept_collaboration " +
                            "WHERE from_dept_id = ? AND to_dept_id = ? AND direction = 'BOTH' AND collab_id <> ?",
                    Integer.class, toDeptId, fromDeptId, excludeId);
        }
        return count != null && count > 0;
    }

    private String normalizeDirection(Object value) {
        String s = toStr(value);
        return "BOTH".equalsIgnoreCase(s) ? "BOTH" : "ONE_WAY";
    }

    private Long toLong(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        if (s.isEmpty()) return null;
        try {
            return Long.valueOf(s);
        } catch (Exception e) {
            return null;
        }
    }

    private String toStr(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private String strOr(Object value, String fallback) {
        String s = toStr(value);
        return s == null ? fallback : s;
    }

    private int intOr(Object value, int fallback) {
        if (value == null) return fallback;
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
