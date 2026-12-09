package com.oacloud.rdm.service;

import com.oacloud.rdm.support.RdmCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 测试管理：用例库 / 测试计划 / 计划用例执行（失败可一键转缺陷）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmTestService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmCode code;

    // ============================== 用例库 ==============================
    public List<Map<String, Object>> cases(Long projectId, String keyword, String moduleName, String priority, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT c.*, p.project_name, u.user_realname AS create_name,
                       (SELECT e.result FROM rdm_test_execution e WHERE e.case_id = c.case_id ORDER BY e.executed_time DESC LIMIT 1) AS last_result
                FROM rdm_test_case c
                LEFT JOIN rdm_project p ON p.project_id = c.project_id
                LEFT JOIN aoa_user u ON u.user_id = c.create_by
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND c.project_id = ?"); args.add(projectId); }
        if (moduleName != null && !moduleName.isBlank()) { sql.append(" AND c.module_name = ?"); args.add(moduleName); }
        if (priority != null && !priority.isBlank()) { sql.append(" AND c.priority = ?"); args.add(priority); }
        if (status != null && !status.isBlank()) { sql.append(" AND c.status = ?"); args.add(status); }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (c.title LIKE ? OR c.case_code LIKE ? OR c.module_name LIKE ?)");
            args.add("%" + keyword + "%"); args.add("%" + keyword + "%"); args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY FIELD(c.priority,'P0','P1','P2','P3'), c.case_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createCase(Long userId, Map<String, Object> p) {
        String caseCode = code.next("rdm_test_case", "case_code", "TC", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_test_case (case_code, project_id, iteration_id, module_name, title, case_type, priority,
                        precondition, steps, expected, status, create_by)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                caseCode, lng(p.get("projectId")), lng(p.get("iterationId")), str(p.get("moduleName")),
                str(p.get("title")),
                str(p.get("caseType")) == null ? "FUNC" : str(p.get("caseType")),
                str(p.get("priority")) == null ? "P1" : str(p.get("priority")),
                str(p.get("precondition")), str(p.get("steps")), str(p.get("expected")),
                str(p.get("status")) == null ? "REVIEWED" : str(p.get("status")), userId);
        return jdbcTemplate.queryForObject("SELECT case_id FROM rdm_test_case WHERE case_code = ?", Long.class, caseCode);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateCase(Long id, Map<String, Object> p) {
        jdbcTemplate.update("""
                UPDATE rdm_test_case SET project_id = IFNULL(?, project_id), iteration_id = IFNULL(?, iteration_id),
                       module_name = IFNULL(?, module_name), title = IFNULL(?, title), case_type = IFNULL(?, case_type),
                       priority = IFNULL(?, priority), precondition = IFNULL(?, precondition), steps = IFNULL(?, steps),
                       expected = IFNULL(?, expected), status = IFNULL(?, status)
                WHERE case_id = ?
                """,
                lng(p.get("projectId")), lng(p.get("iterationId")), str(p.get("moduleName")), str(p.get("title")),
                str(p.get("caseType")), str(p.get("priority")), str(p.get("precondition")), str(p.get("steps")),
                str(p.get("expected")), str(p.get("status")), id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteCase(Long id) {
        jdbcTemplate.update("DELETE FROM rdm_test_execution WHERE case_id = ?", id);
        jdbcTemplate.update("DELETE FROM rdm_test_plan_case WHERE case_id = ?", id);
        jdbcTemplate.update("DELETE FROM rdm_test_case WHERE case_id = ?", id);
    }

    // ============================== 测试计划 ==============================
    public List<Map<String, Object>> plans(Long projectId) {
        StringBuilder sql = new StringBuilder("""
                SELECT t.*, p.project_name, u.user_realname AS owner_name,
                       (SELECT COUNT(*) FROM rdm_test_plan_case pc WHERE pc.plan_id = t.plan_id) AS case_count,
                       (SELECT COUNT(*) FROM rdm_test_execution e WHERE e.plan_id = t.plan_id AND e.result = 'PASS') AS pass_count,
                       (SELECT COUNT(*) FROM rdm_test_execution e WHERE e.plan_id = t.plan_id AND e.result = 'FAIL') AS fail_count
                FROM rdm_test_plan t
                LEFT JOIN rdm_project p ON p.project_id = t.project_id
                LEFT JOIN aoa_user u ON u.user_id = t.owner_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND t.project_id = ?"); args.add(projectId); }
        sql.append(" ORDER BY FIELD(t.status,'RUNNING','PLANNING','DONE'), t.plan_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createPlan(Long userId, Map<String, Object> p) {
        jdbcTemplate.update("""
                INSERT INTO rdm_test_plan (project_id, iteration_id, plan_name, owner_id, start_date, end_date, status, remark, create_by)
                VALUES (?,?,?,?,?,?,?,?,?)
                """,
                lng(p.get("projectId")), lng(p.get("iterationId")), str(p.get("planName")),
                lng(p.get("ownerId")), str(p.get("startDate")), str(p.get("endDate")),
                str(p.get("status")) == null ? "RUNNING" : str(p.get("status")),
                str(p.get("remark")), userId);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updatePlan(Long id, Map<String, Object> p) {
        jdbcTemplate.update("""
                UPDATE rdm_test_plan SET plan_name = IFNULL(?, plan_name), owner_id = IFNULL(?, owner_id),
                       start_date = IFNULL(?, start_date), end_date = IFNULL(?, end_date),
                       status = IFNULL(?, status), remark = IFNULL(?, remark)
                WHERE plan_id = ?
                """,
                str(p.get("planName")), lng(p.get("ownerId")), str(p.get("startDate")), str(p.get("endDate")),
                str(p.get("status")), str(p.get("remark")), id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deletePlan(Long id) {
        jdbcTemplate.update("DELETE FROM rdm_test_execution WHERE plan_id = ?", id);
        jdbcTemplate.update("DELETE FROM rdm_test_plan_case WHERE plan_id = ?", id);
        jdbcTemplate.update("DELETE FROM rdm_test_plan WHERE plan_id = ?", id);
    }

    /** 计划关联用例 */
    @Transactional(rollbackFor = Exception.class)
    public int linkCases(Long planId, List<Long> caseIds) {
        int n = 0;
        for (Long caseId : caseIds) {
            Integer exists = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM rdm_test_plan_case WHERE plan_id = ? AND case_id = ?", Integer.class, planId, caseId);
            if (exists != null && exists > 0) continue;
            n += jdbcTemplate.update("INSERT INTO rdm_test_plan_case (plan_id, case_id, sort_no) VALUES (?,?,0)", planId, caseId);
        }
        return n;
    }

    @Transactional(rollbackFor = Exception.class)
    public void unlinkCase(Long planId, Long caseId) {
        jdbcTemplate.update("DELETE FROM rdm_test_execution WHERE plan_id = ? AND case_id = ?", planId, caseId);
        jdbcTemplate.update("DELETE FROM rdm_test_plan_case WHERE plan_id = ? AND case_id = ?", planId, caseId);
    }

    /** 计划下的用例及其最新执行结果 */
    public List<Map<String, Object>> planCases(Long planId) {
        return jdbcTemplate.queryForList("""
                SELECT c.case_id, c.case_code, c.title, c.module_name, c.priority, c.case_type, c.steps, c.expected,
                       e.result, e.actual, e.executed_time, e.bug_id,
                       u.user_realname AS executor_name
                FROM rdm_test_plan_case pc
                JOIN rdm_test_case c ON c.case_id = pc.case_id
                LEFT JOIN rdm_test_execution e ON e.exec_id = (
                        SELECT e2.exec_id FROM rdm_test_execution e2
                        WHERE e2.plan_id = pc.plan_id AND e2.case_id = pc.case_id
                        ORDER BY e2.executed_time DESC LIMIT 1)
                LEFT JOIN aoa_user u ON u.user_id = e.executor_id
                WHERE pc.plan_id = ?
                ORDER BY FIELD(c.priority,'P0','P1','P2','P3'), c.case_id
                """, planId);
    }

    /**
     * 记录执行结果；失败且 createBug=true 时自动创建缺陷并回写 bug_id
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> execute(Long userId, Long planId, Map<String, Object> p) {
        Long caseId = lng(p.get("caseId"));
        String result = str(p.get("result")) == null ? "PASS" : str(p.get("result"));
        Long bugId = null;
        if ("FAIL".equals(result) && Boolean.parseBoolean(String.valueOf(p.get("createBug")))) {
            Map<String, Object> c = jdbcTemplate.queryForMap("SELECT * FROM rdm_test_case WHERE case_id = ?", caseId);
            String bugCode = code.next("rdm_bug", "bug_code", "BUG", true);
            String desc = String.format("【测试执行失败自动转缺陷】\n用例：%s\n模块：%s\n预期：%s\n实际：%s",
                    str(c.get("title")), str(c.get("module_name")), str(c.get("expected")), str(p.get("actual")));
            // 缺陷回挂需求：用例挂在哪个需求上，自动转的缺陷就属于哪个需求
            Long requirementId = lng(c.get("requirement_id"));
            jdbcTemplate.update("""
                    INSERT INTO rdm_bug (bug_code, project_id, title, module_name, severity, status, found_by,
                            found_date, description, create_by, requirement_id)
                    VALUES (?,?,?,?,?, 'NEW',?,?,?,?,?)
                    """, bugCode, lng(c.get("project_id")), str(c.get("title")), str(c.get("module_name")),
                    "MAJOR", userId, new java.sql.Date(System.currentTimeMillis()), desc, userId, requirementId);
            bugId = jdbcTemplate.queryForObject("SELECT bug_id FROM rdm_bug WHERE bug_code = ?", Long.class, bugCode);
        }
        jdbcTemplate.update("""
                INSERT INTO rdm_test_execution (plan_id, case_id, executor_id, result, actual, bug_id)
                VALUES (?,?,?,?,?,?)
                """, planId, caseId, userId, result, str(p.get("actual")), bugId);
        return Map.of("bugId", bugId == null ? 0 : bugId);
    }

    /** 看板小结：用例总数、按结果统计、按模块分布 */
    public Map<String, Object> summary(Long projectId) {
        String cond = projectId == null ? "" : " WHERE project_id = " + projectId;
        String and = projectId == null ? " AND 1=1" : " AND project_id = " + projectId;
        Map<String, Object> res = new java.util.LinkedHashMap<>();
        res.put("caseTotal", count("SELECT COUNT(*) FROM rdm_test_case" + cond));
        res.put("planRunning", count("SELECT COUNT(*) FROM rdm_test_plan WHERE status = 'RUNNING'" + and));
        res.put("execTotal", count("SELECT COUNT(*) FROM rdm_test_execution"));
        res.put("passCount", count("SELECT COUNT(*) FROM rdm_test_execution e JOIN rdm_test_case c ON c.case_id = e.case_id"
                + (projectId == null ? "" : " WHERE c.project_id = " + projectId)));
        res.put("byResult", jdbcTemplate.queryForList(
                "SELECT e.result, COUNT(*) AS cnt FROM rdm_test_execution e JOIN rdm_test_case c ON c.case_id = e.case_id"
                        + (projectId == null ? "" : " WHERE c.project_id = " + projectId) + " GROUP BY e.result"));
        res.put("byModule", jdbcTemplate.queryForList(
                "SELECT module_name, COUNT(*) AS cnt FROM rdm_test_case" + cond + " GROUP BY module_name ORDER BY cnt DESC"));
        return res;
    }

    private Integer count(String sql) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class);
        return n == null ? 0 : n;
    }

    private Long lng(Object v) {
        try { return v == null || String.valueOf(v).isBlank() ? null : Long.valueOf(String.valueOf(v)); }
        catch (NumberFormatException e) { return null; }
    }

    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
