package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSON;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmCode;
import com.oacloud.rdm.support.RdmHtml;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 研发过程管理：需求 / 缺陷 / 迭代(Sprint) / 版本发布
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmDevService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmCode code;
    private final RdmRequirementService requirementService;
    /* 缺陷闭环/重开会改变任务的客观约束，任务进度要跟着重算，不能等人再去登记一次 */
    private final RdmTaskBoardService taskBoard;
    private final RdmScope scope;
    private final RdmReviewService review;
    private final RdmStageService stages;

    private static final Map<String, String> REL_STATUS_TEXT =
            Map.of("PLANNING", "待发布", "TESTING", "测试中", "RELEASED", "已发布", "ROLLBACK", "已回滚");
    private static final Map<String, String> REL_STATUS_KEY =
            Map.of("PLANNING", "todo", "TESTING", "doing", "RELEASED", "pass", "ROLLBACK", "warn");
    private static final Map<String, String> REL_CONCLUSION_TEXT =
            Map.of("PASS", "通过", "PASS_WITH_ISSUE", "带条件通过", "REJECT", "不通过");
    private static final Map<String, String> REL_CONCLUSION_KEY =
            Map.of("PASS", "pass", "PASS_WITH_ISSUE", "warn", "REJECT", "block");

    // ============================== 需求 ==============================
    public List<Map<String, Object>> requirements(Long projectId, String status, String keyword) {
        StringBuilder sql = new StringBuilder("""
                SELECT r.*, u.user_realname AS owner_name, i.iter_name,
                       (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id = r.requirement_id) AS task_count
                FROM rdm_requirement r
                LEFT JOIN aoa_user u ON u.user_id = r.owner_id
                LEFT JOIN rdm_iteration i ON i.iteration_id = r.iteration_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND r.project_id = ?"); args.add(projectId); }
        if (status != null && !status.isBlank()) { sql.append(" AND r.status = ?"); args.add(status); }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (r.title LIKE ? OR r.req_code LIKE ?)");
            args.add("%" + keyword + "%"); args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY FIELD(r.status,'DEV','TESTING','REVIEWING','APPROVED','DRAFT','DONE','REJECTED'), r.requirement_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    public Map<String, Object> requirementDetail(Long id) {
        return jdbcTemplate.queryForMap("""
                SELECT r.*, u.user_realname AS owner_name, i.iter_name, p.project_name
                FROM rdm_requirement r
                LEFT JOIN aoa_user u ON u.user_id = r.owner_id
                LEFT JOIN rdm_iteration i ON i.iteration_id = r.iteration_id
                LEFT JOIN rdm_project p ON p.project_id = r.project_id
                WHERE r.requirement_id = ?
                """, id);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createRequirement(Long userId, Map<String, Object> p) {
        String reqCode = code.next("rdm_requirement", "req_code", "REQ", true);
        jdbcTemplate.update("""
                INSERT INTO rdm_requirement (req_code, project_id, iteration_id, title, req_type, priority, source,
                        status, owner_id, plan_finish, description, criteria, create_by)
                VALUES (?,?,?,?,?,?,?, 'DRAFT',?,?,?,?,?)
                """,
                reqCode, lng(p.get("projectId")), lng(p.get("iterationId")), str(p.get("title")),
                str(p.get("reqType")) == null ? "FUNC" : str(p.get("reqType")),
                str(p.get("priority")) == null ? "MEDIUM" : str(p.get("priority")),
                str(p.get("source")) == null ? "INTERNAL" : str(p.get("source")),
                lng(p.get("ownerId")), str(p.get("planFinish")),
                RdmHtml.sanitize(str(p.get("description"))), RdmHtml.sanitize(str(p.get("criteria"))), userId);
        Long requirementId = jdbcTemplate.queryForObject("SELECT requirement_id FROM rdm_requirement WHERE req_code = ?", Long.class, reqCode);
        requirementService.logCreate(requirementId, userId, str(p.get("title")));
        return requirementId;
    }

    /**
     * 编辑需求：按状态收敛可编辑字段（终态只读、评审中只允许改附件），并逐字段留痕。
     * 状态不再从这里改——状态流转统一走 RdmRequirementService 的状态机接口，
     * 避免“直接完成 / 直接批准”绕过评审与测试。
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateRequirement(Long id, Map<String, Object> p, Long userId) {
        Map<String, Object> old = jdbcTemplate.queryForMap("SELECT * FROM rdm_requirement WHERE requirement_id = ?", id);
        String status = str(old.get("status"));
        if (requirementService.isFrozen(status)) {
            throw new BusinessException("已完成/已关闭的需求不可直接编辑，请走变更流程");
        }
        List<String> editable = requirementService.editableFields(status);
        StringBuilder sql = new StringBuilder("UPDATE rdm_requirement SET ");
        List<Object> args = new ArrayList<>();
        boolean first = true;
        for (String field : editable) {
            Object v = p.get(field);
            if (v == null) continue;
            // 正文是富文本，入库前先清洗掉可执行内容
            if ("description".equals(field) || "criteria".equals(field)) {
                v = RdmHtml.sanitize(String.valueOf(v));
            }
            String column = switch (field) {
                case "title" -> "title";
                case "reqType" -> "req_type";
                case "priority" -> "priority";
                case "source" -> "source";
                case "ownerId" -> "owner_id";
                case "iterationId" -> "iteration_id";
                case "planFinish" -> "plan_finish";
                case "description" -> "description";
                case "criteria" -> "criteria";
                case "projectId" -> "project_id";
                default -> null;
            };
            if (column == null) continue;
            if (!first) sql.append(", ");
            sql.append(column).append(" = ?");
            args.add("ownerId".equals(field) || "iterationId".equals(field) || "projectId".equals(field) ? lng(v) : str(v));
            first = false;
        }
        if (first) throw new BusinessException("当前状态（" + status + "）没有可编辑的字段");
        sql.append(" WHERE requirement_id = ?");
        args.add(id);
        jdbcTemplate.update(sql.toString(), args.toArray());
        requirementService.logUpdate(id, userId, old, p, editable);
        refreshIterationProgress(lng(old.get("iteration_id")));
    }

    /** 需求状态流转流水（交付周期分析的数据源）：与新状态不同才记一条 */
    private void logRequirementStage(Long requirementId, String newStatus) {
        if (newStatus == null || newStatus.isBlank()) return;
        try {
            String old = jdbcTemplate.queryForObject(
                    "SELECT to_status FROM rdm_biz_log WHERE biz_type = 'REQUIREMENT' AND log_type = 'STAGE' "
                            + "AND biz_id = ? ORDER BY create_time DESC, log_id DESC LIMIT 1", String.class, requirementId);
            if (newStatus.equals(old)) return;
            jdbcTemplate.update("INSERT INTO rdm_biz_log (biz_type, biz_id, log_type, action, from_status, to_status, create_time) "
                    + "VALUES ('REQUIREMENT',?,'STAGE','STAGE_CHANGE',?,?,NOW())", requirementId, old, newStatus);
        } catch (Exception e) {
            log.warn("记录需求状态流水失败 requirementId={} : {}", requirementId, e.getMessage());
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeRequirement(Long id) {
        jdbcTemplate.update("DELETE FROM rdm_requirement WHERE requirement_id = ?", id);
    }

    // ============================== 缺陷 ==============================
    public List<Map<String, Object>> bugs(Long projectId, String status, String severity, String keyword, Long taskId) {
        StringBuilder sql = new StringBuilder("""
                SELECT b.*, f.user_realname AS found_name, a.user_realname AS assignee_name, i.iter_name,
                       p.project_name AS project_name, tk.task_id, tk.task_name
                FROM rdm_bug b
                LEFT JOIN aoa_user f ON f.user_id = b.found_by
                LEFT JOIN aoa_user a ON a.user_id = b.assignee_id
                LEFT JOIN rdm_iteration i ON i.iteration_id = b.iteration_id
                LEFT JOIN rdm_project p ON p.project_id = b.project_id
                LEFT JOIN rdm_project_task tk ON tk.task_id = b.task_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND b.project_id = ?"); args.add(projectId); }
        if (taskId != null)    { sql.append(" AND b.task_id = ?");    args.add(taskId); }
        if (status != null && !status.isBlank()) { sql.append(" AND b.status = ?"); args.add(status); }
        if (severity != null && !severity.isBlank()) { sql.append(" AND b.severity = ?"); args.add(severity); }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (b.title LIKE ? OR b.bug_code LIKE ?)");
            args.add("%" + keyword + "%"); args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY FIELD(b.status,'NEW','ASSIGNED','FIXED','VERIFIED','CLOSED','REJECTED'), b.bug_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createBug(Long userId, Map<String, Object> p) {
        String bugCode = code.next("rdm_bug", "bug_code", "BUG", true);
        Long projectId = lng(p.get("projectId"));
        Long taskId = lng(p.get("taskId"));
        jdbcTemplate.update("""
                INSERT INTO rdm_bug (bug_code, project_id, iteration_id, title, module_name, severity, status,
                        found_by, assignee_id, found_date, due_date, description, solution, create_by, requirement_id, task_id)
                VALUES (?,?,?,?,?,?, 'NEW',?,?,?,?,?,?,?,?,?)
                """,
                bugCode, projectId, lng(p.get("iterationId")), str(p.get("title")),
                str(p.get("moduleName")),
                str(p.get("severity")) == null ? "MAJOR" : str(p.get("severity")),
                userId, lng(p.get("assigneeId")),
                str(p.get("foundDate")) == null ? new java.sql.Date(System.currentTimeMillis()) : java.sql.Date.valueOf(str(p.get("foundDate"))),
                str(p.get("dueDate")), str(p.get("description")), str(p.get("solution")), userId,
                lng(p.get("requirementId")), taskId);
        Long bugId = jdbcTemplate.queryForObject("SELECT bug_id FROM rdm_bug WHERE bug_code = ?", Long.class, bugCode);
        /* 追溯链：这个缺陷是哪个任务干出来的，与 REQ→DESIGN / REQ→MR 同一张表 */
        if (taskId != null && projectId != null) {
            jdbcTemplate.update("""
                    INSERT IGNORE INTO rdm_trace_link
                      (project_id, source_type, source_id, target_type, target_id, link_type, create_by)
                    VALUES (?,'TASK',?,'BUG',?,'VERIFY',?)
                    """, projectId, taskId, bugId, userId);
        }
        /* 新缺陷本身就是一条未闭环项，挂在任务上就要把任务进度重新算一遍 */
        if (taskId != null) taskBoard.recomputeProgress(taskId);
        return bugId;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateBug(Long id, Map<String, Object> p) {
        Long taskId = lng(p.get("taskId"));
        jdbcTemplate.update("""
                UPDATE rdm_bug SET title = IFNULL(?, title), module_name = IFNULL(?, module_name),
                       severity = IFNULL(?, severity), status = IFNULL(?, status),
                       assignee_id = IFNULL(?, assignee_id), iteration_id = IFNULL(?, iteration_id),
                       due_date = IFNULL(?, due_date), description = IFNULL(?, description),
                       solution = IFNULL(?, solution),
                       task_id = IFNULL(?, task_id),
                       closed_date = CASE WHEN ? IN ('CLOSED','VERIFIED') THEN IFNULL(closed_date, CURDATE())
                                          ELSE NULL END
                WHERE bug_id = ?
                """,
                str(p.get("title")), str(p.get("moduleName")), str(p.get("severity")), str(p.get("status")),
                lng(p.get("assigneeId")), lng(p.get("iterationId")), str(p.get("dueDate")),
                str(p.get("description")), str(p.get("solution")), taskId, str(p.get("status")), id);
        Long linked = taskId != null ? taskId
                : jdbcTemplate.queryForObject("SELECT task_id FROM rdm_bug WHERE bug_id = ?", Long.class, id);
        if (linked != null) taskBoard.recomputeProgress(linked);
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeBug(Long id) {
        jdbcTemplate.update("DELETE FROM rdm_bug WHERE bug_id = ?", id);
    }

    // ============================== 迭代 ==============================
    /**
     * 迭代列表：除基础信息外，一并算出驾驶舱需要的口径——
     * 任务完成量、缺陷总量、时间进度（已过天数占比）、剩余天数、是否逾期，
     * 避免前端拿日期自己算导致口径不一致。
     */
    public List<Map<String, Object>> iterations(Long projectId) {
        StringBuilder sql = new StringBuilder("""
                SELECT i.*, p.project_name,
                       (SELECT COUNT(*) FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id) AS req_count,
                       (SELECT COUNT(*) FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id AND r.status = 'DONE') AS req_done,
                       (SELECT COUNT(*) FROM rdm_bug b WHERE b.iteration_id = i.iteration_id AND b.status NOT IN ('CLOSED','REJECTED')) AS bug_open,
                       (SELECT COUNT(*) FROM rdm_bug b WHERE b.iteration_id = i.iteration_id) AS bug_total,
                       (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id IN
                            (SELECT r.requirement_id FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id)) AS task_count,
                       (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id IN
                            (SELECT r.requirement_id FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id)
                            AND t.status = 'DONE') AS task_done,
                       DATEDIFF(i.end_date, i.start_date) + 1 AS days_total,
                       DATEDIFF(i.end_date, CURDATE()) AS days_left,
                       (i.end_date < CURDATE() AND i.status <> 'DONE') AS overdue,
                       CASE WHEN i.start_date IS NULL OR i.end_date IS NULL OR DATEDIFF(i.end_date, i.start_date) <= 0 THEN 0
                            ELSE LEAST(100, GREATEST(0, ROUND(DATEDIFF(CURDATE(), i.start_date) * 100.0
                                 / DATEDIFF(i.end_date, i.start_date)))) END AS time_progress
                FROM rdm_iteration i
                LEFT JOIN rdm_project p ON p.project_id = i.project_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND i.project_id = ?"); args.add(projectId); }
        sql.append(" ORDER BY FIELD(i.status,'ACTIVE','PLANNING','DONE'), i.start_date DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /**
     * 迭代驾驶舱：一个迭代的"本批交付清单 + 燃尽轨迹"，
     * 让迭代管理页能回答「这批要交付什么、推进到哪、掉了多少」。
     */
    public Map<String, Object> iterationCockpit(Long iterationId) {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("iteration", jdbcTemplate.queryForMap("""
                SELECT i.*, p.project_name,
                       (SELECT COUNT(*) FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id) AS req_count,
                       (SELECT COUNT(*) FROM rdm_requirement r WHERE r.iteration_id = i.iteration_id AND r.status = 'DONE') AS req_done,
                       (SELECT COUNT(*) FROM rdm_bug b WHERE b.iteration_id = i.iteration_id AND b.status NOT IN ('CLOSED','REJECTED')) AS bug_open,
                       DATEDIFF(i.end_date, CURDATE()) AS days_left,
                       (i.end_date < CURDATE() AND i.status <> 'DONE') AS overdue
                FROM rdm_iteration i LEFT JOIN rdm_project p ON p.project_id = i.project_id
                WHERE i.iteration_id = ?
                """, iterationId));
        res.put("requirements", jdbcTemplate.queryForList("""
                SELECT r.requirement_id, r.req_code, r.title, r.status, r.priority, r.plan_finish,
                       u.user_realname AS owner_name,
                       (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id = r.requirement_id) AS task_count,
                       (SELECT COUNT(*) FROM rdm_project_task t WHERE t.requirement_id = r.requirement_id AND t.status = 'DONE') AS task_done,
                       (SELECT COUNT(*) FROM rdm_bug b WHERE b.requirement_id = r.requirement_id AND b.status NOT IN ('CLOSED','REJECTED')) AS bug_open
                FROM rdm_requirement r LEFT JOIN aoa_user u ON u.user_id = r.owner_id
                WHERE r.iteration_id = ?
                ORDER BY FIELD(r.status,'DEV','TESTING','ACCEPTING','REVIEWING','APPROVED','DRAFT','DONE','REJECTED','CLOSED'), r.requirement_id DESC
                """, iterationId));
        res.put("snapshots", jdbcTemplate.queryForList("""
                SELECT snapshot_date, total_items, done_items, remaining_items
                FROM rdm_iteration_snapshot WHERE iteration_id = ? ORDER BY snapshot_date
                """, iterationId));
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createIteration(Long userId, Map<String, Object> p) {
        jdbcTemplate.update("""
                INSERT INTO rdm_iteration (project_id, iter_name, goal, start_date, end_date, status, progress, create_by)
                VALUES (?,?,?,?,?, IFNULL(?,'PLANNING'), 0, ?)
                """,
                lng(p.get("projectId")), str(p.get("iterName")) == null ? "新迭代" : str(p.get("iterName")),
                str(p.get("goal")), str(p.get("startDate")), str(p.get("endDate")),
                str(p.get("status")), userId);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateIteration(Long id, Map<String, Object> p) {
        jdbcTemplate.update("""
                UPDATE rdm_iteration SET iter_name = IFNULL(?, iter_name), goal = IFNULL(?, goal),
                       start_date = IFNULL(?, start_date), end_date = IFNULL(?, end_date),
                       status = IFNULL(?, status)
                WHERE iteration_id = ?
                """,
                str(p.get("iterName")), str(p.get("goal")), str(p.get("startDate")),
                str(p.get("endDate")), str(p.get("status")), id);
        refreshIterationProgress(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeIteration(Long id) {
        jdbcTemplate.update("UPDATE rdm_requirement SET iteration_id = NULL WHERE iteration_id = ?", id);
        jdbcTemplate.update("UPDATE rdm_bug SET iteration_id = NULL WHERE iteration_id = ?", id);
        jdbcTemplate.update("DELETE FROM rdm_iteration WHERE iteration_id = ?", id);
    }

    /** 迭代进度 = 关联需求的完成率 */
    private void refreshIterationProgress(Long iterationId) {
        if (iterationId == null) return;
        try {
            Integer total = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM rdm_requirement WHERE iteration_id = ?", Integer.class, iterationId);
            Integer done = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM rdm_requirement WHERE iteration_id = ? AND status = 'DONE'", Integer.class, iterationId);
            int progress = (total == null || total == 0) ? 0 : Math.round(done * 100.0f / total);
            jdbcTemplate.update("UPDATE rdm_iteration SET progress = ? WHERE iteration_id = ?", progress, iterationId);
        } catch (Exception e) {
            log.debug("迭代进度刷新跳过 {}", iterationId);
        }
    }

    // ============================== 版本发布 ==============================
    public List<Map<String, Object>> releases(Long projectId) {
        StringBuilder sql = new StringBuilder("""
                SELECT r.*, p.project_name, u.user_realname AS publisher_name
                FROM rdm_release r
                LEFT JOIN rdm_project p ON p.project_id = r.project_id
                LEFT JOIN aoa_user u ON u.user_id = r.publisher_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND r.project_id = ?"); args.add(projectId); }
        sql.append(" ORDER BY r.release_date DESC, r.release_id DESC");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createRelease(Long userId, Map<String, Object> p) {
        jdbcTemplate.update("""
                INSERT INTO rdm_release (project_id, version_no, title, env, status, release_date, content, publisher_id, create_by)
                VALUES (?,?,?,?, IFNULL(?,'PLANNING'),?,?,?,?)
                """,
                lng(p.get("projectId")), str(p.get("versionNo")), str(p.get("title")),
                str(p.get("env")) == null ? "PROD" : str(p.get("env")),
                str(p.get("status")), str(p.get("releaseDate")), str(p.get("content")),
                lng(p.get("publisherId")) == null ? userId : lng(p.get("publisherId")), userId);
        Long id = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (str(p.get("versionNo")) != null && lng(p.get("projectId")) != null) {
            jdbcTemplate.update("UPDATE rdm_project SET current_version = ? WHERE project_id = ?",
                    str(p.get("versionNo")), lng(p.get("projectId")));
        }
        return id;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateRelease(Long userId, Long id, Map<String, Object> p) {
        // 发布是受控动作：评审没过不许发布；回滚不受此限——出了事要能马上退
        if ("RELEASED".equals(str(p.get("status")))) {
            requireReleaseReviewPassed(id);
        }
        jdbcTemplate.update("""
                UPDATE rdm_release SET version_no = IFNULL(?, version_no), title = IFNULL(?, title),
                       env = IFNULL(?, env), status = IFNULL(?, status), release_date = IFNULL(?, release_date),
                       content = IFNULL(?, content), publisher_id = IFNULL(?, publisher_id)
                WHERE release_id = ?
                """,
                str(p.get("versionNo")), str(p.get("title")), str(p.get("env")), str(p.get("status")),
                str(p.get("releaseDate")), str(p.get("content")), lng(p.get("publisherId")), id);
        if ("RELEASED".equals(str(p.get("status")))) {
            Map<String, Object> r = jdbcTemplate.queryForMap(
                    "SELECT version_no, project_id FROM rdm_release WHERE release_id = ?", id);
            jdbcTemplate.update("UPDATE rdm_project SET current_version = ? WHERE project_id = ?",
                    r.get("version_no"), r.get("project_id"));
            stages.recheck(userId, lng(r.get("project_id")));
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeRelease(Long id) {
        jdbcTemplate.update("DELETE FROM rdm_release WHERE release_id = ?", id);
    }

    /** 发布详情：评审结论与"能不能发布"都由后端算，前端只渲染 */
    public Map<String, Object> releaseDetail(Long userId, Long releaseId) {
        Map<String, Object> r = requireRelease(userId, releaseId);
        Map<String, Object> view = new LinkedHashMap<>(r);
        String status = safe(r.get("status"));
        Map<String, Object> rv = latestReleaseReview(releaseId);
        String rvStatus = safe(rv.get("status"));
        String conclusion = safe(rv.get("conclusion"));
        view.put("statusText", REL_STATUS_TEXT.getOrDefault(status, status));
        view.put("statusKey", REL_STATUS_KEY.getOrDefault(status, "todo"));
        view.put("review", rv);
        view.put("reviewText", rvStatus.isEmpty() ? "未评审"
                : ("CLOSED".equals(rvStatus) ? REL_CONCLUSION_TEXT.getOrDefault(conclusion, "已评审") : "评审中"));
        view.put("reviewKey", rvStatus.isEmpty() ? "todo"
                : ("CLOSED".equals(rvStatus) ? REL_CONCLUSION_KEY.getOrDefault(conclusion, "todo") : "doing"));
        view.put("reviews", review.listByTarget(userId, "RELEASE", releaseId));
        boolean pending = "PLANNING".equals(status) || "TESTING".equals(status);
        boolean passed = "PASS".equals(conclusion) || "PASS_WITH_ISSUE".equals(conclusion);
        view.put("canReview", pending && (rv.isEmpty() || "CLOSED".equals(rvStatus)));
        view.put("canRelease", pending && passed);
        view.put("canRollback", "RELEASED".equals(status));
        return view;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long startReleaseReview(Long userId, Long releaseId, Map<String, Object> p) {
        Map<String, Object> r = requireRelease(userId, releaseId);
        String status = safe(r.get("status"));
        if (!"PLANNING".equals(status) && !"TESTING".equals(status)) {
            throw new BusinessException("只有待发布或测试中的版本才能发起发布评审");
        }
        if ("OPEN".equals(safe(latestReleaseReview(releaseId).get("status")))) {
            throw new BusinessException("已有发布评审在进行中，请先结束上一轮");
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("reviewType", "RELEASE");
        params.put("targetType", "RELEASE");
        params.put("targetId", releaseId);
        params.put("title", safe(r.get("version_no")) + " 发布评审");
        params.put("reviewerIds", safe(p == null ? null : p.get("reviewerIds")));
        return review.create(userId, lng(r.get("project_id")), params);
    }

    /**
     * 发布评审没过不许发布——沿用 P2「评审卡合并」的规矩，
     * 在版本发布这里就是「评审卡发布」。
     */
    private void requireReleaseReviewPassed(Long releaseId) {
        Map<String, Object> rv = latestReleaseReview(releaseId);
        if (rv.isEmpty()) throw new BusinessException("尚未发起发布评审，不能直接发布");
        if (!"CLOSED".equals(safe(rv.get("status")))) throw new BusinessException("发布评审尚未结束，不能发布");
        String conclusion = safe(rv.get("conclusion"));
        if (!"PASS".equals(conclusion) && !"PASS_WITH_ISSUE".equals(conclusion)) {
            throw new BusinessException("发布评审结论为不通过，不能发布");
        }
    }

    /** 发布记录不存 review_id，按评审对象反查最新一轮 */
    private Map<String, Object> latestReleaseReview(Long releaseId) {
        try {
            return jdbcTemplate.queryForMap("""
                    SELECT review_id, round, status, conclusion FROM rdm_review
                    WHERE target_type = 'RELEASE' AND target_id = ?
                    ORDER BY round DESC, review_id DESC LIMIT 1
                    """, releaseId);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Map<String, Object> requireRelease(Long userId, Long releaseId) {
        Map<String, Object> r;
        try {
            r = jdbcTemplate.queryForMap("SELECT * FROM rdm_release WHERE release_id = ?", releaseId);
        } catch (Exception e) {
            throw new BusinessException("发布记录不存在：" + releaseId);
        }
        scope.requireProject(userId, lng(r.get("project_id")));
        return r;
    }

    private String safe(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    /** 研发看板汇总：需求/缺陷/迭代/发布统计 */
    public Map<String, Object> summary(Long projectId) {
        Map<String, Object> res = new java.util.LinkedHashMap<>();
        String cond = projectId == null ? "" : " WHERE project_id = " + projectId;
        String and = projectId == null ? " AND 1=1" : " AND project_id = " + projectId;
        res.put("reqTotal", count("SELECT COUNT(*) FROM rdm_requirement" + cond));
        res.put("reqDone", count("SELECT COUNT(*) FROM rdm_requirement WHERE status = 'DONE'" + and));
        res.put("reqDoing", count("SELECT COUNT(*) FROM rdm_requirement WHERE status IN ('DEV','TESTING','APPROVED')" + and));
        res.put("bugTotal", count("SELECT COUNT(*) FROM rdm_bug" + cond));
        res.put("bugOpen", count("SELECT COUNT(*) FROM rdm_bug WHERE status NOT IN ('CLOSED','REJECTED')" + and));
        res.put("bugBlocker", count("SELECT COUNT(*) FROM rdm_bug WHERE severity = 'BLOCKER' AND status NOT IN ('CLOSED','REJECTED')" + and));
        res.put("iterActive", count("SELECT COUNT(*) FROM rdm_iteration WHERE status = 'ACTIVE'" + and));
        res.put("releaseTotal", count("SELECT COUNT(*) FROM rdm_release" + cond));
        res.put("bugBySeverity", jdbcTemplate.queryForList(
                "SELECT severity, COUNT(*) AS cnt FROM rdm_bug" + (projectId == null ? "" : " WHERE project_id = " + projectId)
                        + " GROUP BY severity"));
        res.put("reqByStatus", jdbcTemplate.queryForList(
                "SELECT status, COUNT(*) AS cnt FROM rdm_requirement" + (projectId == null ? "" : " WHERE project_id = " + projectId)
                        + " GROUP BY status"));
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

    private BigDecimal dec(Object v) {
        try { return v == null || String.valueOf(v).isBlank() ? null : new BigDecimal(String.valueOf(v)); }
        catch (NumberFormatException e) { return null; }
    }

    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
