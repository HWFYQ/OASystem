package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmCode;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 项目工时周报：填报 → 提交审批 → 审批通过后工时正式入账(rdm_worklog)。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmWeeklyService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmCode code;

    public List<Map<String, Object>> list(Long userId, String status, String keyword) {
        StringBuilder sql = new StringBuilder("""
                SELECT w.*, u.user_realname AS user_name, d.dept_name AS dept_name
                FROM rdm_weekly_report w
                LEFT JOIN aoa_user u ON u.user_id = w.user_id
                LEFT JOIN aoa_dept d ON d.dept_id = w.dept_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        // 本人或下属部门可见
        sql.append(" AND (w.user_id = ? OR w.dept_id IN (SELECT dept_id FROM aoa_dept))");
        args.add(userId);
        if (status != null && !status.isBlank()) {
            sql.append(" AND w.status = ?");
            args.add(status);
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (w.report_code LIKE ? OR u.user_realname LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY w.report_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    public Map<String, Object> detail(Long reportId) {
        Map<String, Object> w = jdbcTemplate.queryForMap("""
                SELECT w.*, u.user_realname AS user_name, d.dept_name AS dept_name
                FROM rdm_weekly_report w
                LEFT JOIN aoa_user u ON u.user_id = w.user_id
                LEFT JOIN aoa_dept d ON d.dept_id = w.dept_id
                WHERE w.report_id = ?
                """, reportId);
        if (w.get("items_json") != null) {
            try {
                w.put("items", JSON.parseArray(String.valueOf(w.get("items_json"))));
            } catch (Exception ignored) {
            }
        }
        return w;
    }

    /** 本人某时间段已填报的工时（供周报"同步任务"） */
    public List<Map<String, Object>> mine(Long userId, String start, String end) {
        StringBuilder sql = new StringBuilder("""
                SELECT wl.project_id, p.project_name, wl.work_date, wl.hours, wl.content
                FROM rdm_worklog wl
                LEFT JOIN rdm_project p ON p.project_id = wl.project_id
                WHERE wl.user_id = ?
                """);
        List<Object> args = new ArrayList<>();
        args.add(userId);
        if (start != null && !start.isBlank()) { sql.append(" AND wl.work_date >= ?"); args.add(start); }
        if (end != null && !end.isBlank()) { sql.append(" AND wl.work_date <= ?"); args.add(end); }
        sql.append(" ORDER BY wl.work_date, wl.project_id");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(Long userId, Map<String, Object> p) {
        String reportCode = code.next("rdm_weekly_report", "report_code", "GZ", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_weekly_report (report_code, user_id, dept_id, week_start, week_end, workdays,
                        total_hours, summary, next_plan, remark, items_json, status, create_by)
                VALUES (?,?,?,?,?,?,?,?,?,?,?, 'DRAFT', ?)
                """,
                reportCode, userId, lng(p.get("deptId")), str(p.get("weekStart")), str(p.get("weekEnd")),
                intVal(p.get("workdays")), dec(p.get("totalHours")),
                str(p.get("summary")), str(p.get("nextPlan")), str(p.get("remark")),
                p.get("items") == null ? null : JSON.toJSONString(p.get("items")), userId);
        return jdbcTemplate.queryForObject("SELECT report_id FROM rdm_weekly_report WHERE report_code = ?", Long.class, reportCode);
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(Long userId, Long reportId, Map<String, Object> p) {
        requireDraft(reportId);
        jdbcTemplate.update("""
                UPDATE rdm_weekly_report SET dept_id = IFNULL(?, dept_id), week_start = IFNULL(?, week_start),
                       week_end = IFNULL(?, week_end), workdays = IFNULL(?, workdays), total_hours = IFNULL(?, total_hours),
                       summary = IFNULL(?, summary), next_plan = IFNULL(?, next_plan), remark = IFNULL(?, remark),
                       items_json = IFNULL(?, items_json)
                WHERE report_id = ?
                """,
                lng(p.get("deptId")), str(p.get("weekStart")), str(p.get("weekEnd")),
                intVal(p.get("workdays")), dec(p.get("totalHours")),
                str(p.get("summary")), str(p.get("nextPlan")), str(p.get("remark")),
                p.get("items") == null ? null : JSON.toJSONString(p.get("items")), reportId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void remove(Long userId, Long reportId) {
        requireDraft(reportId);
        jdbcTemplate.update("DELETE FROM rdm_weekly_report WHERE report_id = ?", reportId);
    }

    /** 审批通过：工时明细正式写入项目工时台账 */
    @Transactional(rollbackFor = Exception.class)
    public void approve(Long reportId) {
        Map<String, Object> w = jdbcTemplate.queryForMap(
                "SELECT status, user_id, items_json FROM rdm_weekly_report WHERE report_id = ?", reportId);
        jdbcTemplate.update("UPDATE rdm_weekly_report SET status = 'APPROVED' WHERE report_id = ?", reportId);
        Object itemsJson = w.get("items_json");
        if (itemsJson == null || !"APPROVING".equals(String.valueOf(w.get("status")))) return;
        try {
            @SuppressWarnings("rawtypes")
            List<Map> items = JSON.parseArray(String.valueOf(itemsJson), Map.class);
            for (Map it : items) {
                if (it.get("projectId") == null) continue;
                jdbcTemplate.update("""
                        INSERT INTO rdm_worklog (project_id, user_id, work_date, hours, content, create_by)
                        VALUES (?,?,?,?,?,?)
                        """, lng(it.get("projectId")), w.get("user_id"), str(it.get("workDate")),
                        dec(it.get("hours")), str(it.get("content")), w.get("user_id"));
            }
            log.info("周报 {} 工时已入账", reportId);
        } catch (Exception e) {
            log.warn("周报工时入账失败 reportId={}", reportId, e);
        }
    }

    private void requireDraft(Long reportId) {
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM rdm_weekly_report WHERE report_id = ?", String.class, reportId);
        if (!"DRAFT".equals(status)) {
            throw new BusinessException("仅草稿状态的周报可编辑/删除");
        }
    }

    private Long lng(Object v) {
        try { return v == null || String.valueOf(v).isBlank() ? null : Long.valueOf(String.valueOf(v)); }
        catch (NumberFormatException e) { return null; }
    }

    private Integer intVal(Object v) {
        try { return v == null || String.valueOf(v).isBlank() ? null : Integer.valueOf(String.valueOf(v)); }
        catch (NumberFormatException e) { return null; }
    }

    private BigDecimal dec(Object v) {
        try { return v == null || String.valueOf(v).isBlank() ? null : new BigDecimal(String.valueOf(v)); }
        catch (NumberFormatException e) { return null; }
    }

    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
