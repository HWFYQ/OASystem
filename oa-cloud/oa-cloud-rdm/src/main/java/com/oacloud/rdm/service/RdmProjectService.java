package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmCode;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 项目主数据：项目台账、项目成员、目标成本。
 *
 * <p>所有汇总口径（已发生成本、进度、毛利）一律后端算好，前端只渲染。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmProjectService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmCode code;
    private final RdmBaselineService baseline;
    /* 任务增删改都会改变权重与完成率，统一交给进度引擎重算（含父链） */
    private final RdmTaskBoardService taskBoard;

    /* ==================== 项目台账 ==================== */

    public List<Map<String, Object>> list(Long userId, String status, String keyword, String view, String priority) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return List.of();
        /* 逾期基准：优先取生效基线里的计划完成日，没冻结过基线才回退当前计划。
           不这样，改一下 plan_end_date 就能把逾期洗掉 */
        String baselineEnd = "COALESCE((SELECT b.plan_end_date FROM rdm_baseline b"
                + " WHERE b.project_id = p.project_id AND b.status = 'ACTIVE' LIMIT 1), p.plan_end_date)";
        StringBuilder sql = new StringBuilder("""
                SELECT p.project_id, p.project_code, p.project_name, p.project_type, p.status, p.priority,
                       p.team_id, d.dept_name AS team_name, p.owner_partner_id, pa.partner_name AS owner_name,
                       p.region, p.contract_amount, p.target_cost_total,
                       p.plan_start_date, p.plan_end_date, p.manager_user_id, u.user_realname AS manager_name,
                       p.create_time,
                       (COALESCE((SELECT b.plan_end_date FROM rdm_baseline b
                                   WHERE b.project_id = p.project_id AND b.status = 'ACTIVE' LIMIT 1),
                                 p.plan_end_date) < CURDATE()
                          AND p.status NOT IN ('DONE','CLOSED','ARCHIVED','SETTLING','LOST')) AS overdue,
                       (SELECT b.plan_end_date FROM rdm_baseline b
                         WHERE b.project_id = p.project_id AND b.status = 'ACTIVE' LIMIT 1) AS baseline_end_date
                FROM rdm_project p
                LEFT JOIN aoa_dept d ON d.dept_id = p.team_id
                LEFT JOIN rdm_partner pa ON pa.partner_id = p.owner_partner_id
                LEFT JOIN aoa_user u ON u.user_id = p.manager_user_id
                WHERE p.project_id IN (%s)
                """.formatted(placeholders(ids.size())));
        List<Object> args = new ArrayList<>(ids);
        if (status != null && !status.isBlank()) {
            sql.append(" AND p.status = ?");
            args.add(status);
        }
        if (priority != null && !priority.isBlank()) {
            sql.append(" AND p.priority = ?");
            args.add(priority);
        }
        if ("ACTIVE".equals(view)) {
            sql.append(" AND p.status = 'ACTIVE'");
        } else if ("OVERDUE".equals(view)) {
            sql.append(" AND ").append(baselineEnd)
               .append(" < CURDATE() AND p.status NOT IN ('DONE','CLOSED','ARCHIVED','SETTLING','LOST')");
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (p.project_name LIKE ? OR p.project_code LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY FIELD(p.status,'ACTIVE','SUSPENDED','SIGNED','WON','BIDDING','LEAD','DONE','SETTLING','CLOSED','ARCHIVED'), p.project_id DESC");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        boolean seeCost = scope.canSeeCost(userId);
        boolean manageAll = scope.canManageAllProjects(userId);
        Set<Long> owned = scope.ownedProjectIds(userId);
        rows.removeIf(row -> switch (view == null || view.isBlank() ? "ALL" : view) {
            /* "我负责的"与操作权限同一口径：经理字段或成员角色命中其一即可，
               避免两处数据不一致时页签和按钮给出相反的结论 */
            case "MINE" -> !owned.contains(((Number) row.get("project_id")).longValue());
            /* "我参与的"更宽：成员表里挂了任何角色都算（含商务主管 COMMERCIAL），与"负责"是两回事 */
            case "PART" -> !isMember(((Number) row.get("project_id")).longValue(), userId);
            default -> false;
        });
        for (Map<String, Object> row : rows) {
            Long pid = ((Number) row.get("project_id")).longValue();
            BigDecimal cost = actualCost(pid);
            row.put("actualCost", cost);
            row.put("progressPercent", progressPercent(pid));
            // 能不能改由后端定：研发部经理全量放行，其他人只对自负责项目有操作权
            row.put("canOperate", manageAll || owned.contains(pid));
            row.put("canManageAll", manageAll);
            // 成本与毛利只在有 rdm:cost:read 时下发，前端不做任何判断
            row.put("costVisible", seeCost);
            if (seeCost) {
                BigDecimal income = nvl((BigDecimal) row.get("contract_amount"));
                row.put("income", income);
                row.put("grossProfit", income.subtract(cost));
                BigDecimal rate = income.compareTo(BigDecimal.ZERO) > 0
                        ? income.subtract(cost).divide(income, 4, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO;
                row.put("grossProfitRate", rate.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP));
            }
        }
        return rows;
    }

    private boolean isMember(Long projectId, Long userId) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_project_member WHERE project_id = ? AND user_id = ? AND status = 1",
                Integer.class, projectId, userId);
        return n != null && n > 0;
    }

    public Map<String, Object> detail(Long userId, Long projectId) {
        // 详情本身是只读视图：能看见就能进，能不能改由下面的 canOperate 字段告诉前端
        scope.requireProject(userId, projectId);
        Map<String, Object> p = jdbcTemplate.queryForMap(
                "SELECT p.*, d.dept_name AS team_name, pa.partner_name AS owner_name, u.user_realname AS manager_name, " +
                "su.user_realname AS suspend_owner_name, " +
                "(SELECT b.plan_end_date FROM rdm_baseline b WHERE b.project_id = p.project_id " +
                "AND b.status = 'ACTIVE' LIMIT 1) AS baseline_end_date " +
                "FROM rdm_project p LEFT JOIN aoa_dept d ON d.dept_id = p.team_id " +
                "LEFT JOIN rdm_partner pa ON pa.partner_id = p.owner_partner_id " +
                "LEFT JOIN aoa_user u ON u.user_id = p.manager_user_id " +
                "LEFT JOIN aoa_user su ON su.user_id = p.suspend_owner_id WHERE p.project_id = ?", projectId);
        p.put("members", members(projectId));
        p.put("budget", budget(projectId));
        p.put("budgetTotal", budgetTotal(projectId));
        p.put("actualCost", actualCost(projectId));
        p.put("costBySubject", costBySubject(projectId));
        p.put("receivedAmount", fundSum(projectId, "IN", true));
        p.put("paidAmount", fundSum(projectId, "OUT", true));
        p.put("receivableAmount", fundSum(projectId, "IN", false));
        p.put("progressPercent", progressPercent(projectId));
        if (scope.canSeeCost(userId)) {
            BigDecimal income = nvl((BigDecimal) p.get("contract_amount"));
            BigDecimal cost = (BigDecimal) p.get("actualCost");
            p.put("income", income);
            p.put("grossProfit", income.subtract(cost));
        } else {
            p.remove("actualCost");
            p.remove("costBySubject");
        }
        p.put("canOperate", scope.canOperateProject(userId, projectId));
        p.put("canManageAll", scope.canManageAllProjects(userId));
        return p;
    }

    /**
     * 挂起四要素：原因、恢复条件、责任人、搁置成本。
     *
     * <p>挂起是处置手段，不是「不管了」。缺了这四项，项目就成了没人认领的僵尸——
     * 三个月后没人说得清为什么停的、什么条件下能恢复、已经沉了多少成本。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateSuspendInfo(Long userId, Long projectId, Map<String, Object> params) {
        scope.requireOperable(userId, projectId);
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM rdm_project WHERE project_id = ?", String.class, projectId);
        if (!"SUSPENDED".equals(status)) {
            throw new BusinessException("只有挂起状态的项目才需要登记挂起信息");
        }
        String reason = str(params.get("suspendReason"));
        String resume = str(params.get("resumeCondition"));
        if (reason == null || reason.isBlank()) throw new BusinessException("挂起原因不能为空");
        if (resume == null || resume.isBlank()) throw new BusinessException("恢复条件不能为空");

        jdbcTemplate.update("""
                UPDATE rdm_project SET suspend_reason = ?, resume_condition = ?, suspend_owner_id = ?,
                       suspend_cost = ?, suspend_at = IFNULL(suspend_at, NOW())
                WHERE project_id = ?
                """, reason, resume,
                params.get("suspendOwnerId") == null
                        ? userId
                        : Long.valueOf(String.valueOf(params.get("suspendOwnerId"))),
                dec(params.get("suspendCost")), projectId);
        log(projectId, "SUSPEND", "登记挂起信息（原因/恢复条件/责任人/搁置成本）", userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(Long userId, Map<String, Object> params) {
        String projectCode = code.next("rdm_project", "project_code", "P" + java.time.LocalDate.now().getYear() + "-", true);
        Long teamId = lng(params.get("teamId"));
        if (teamId == null) throw new BusinessException("必须指定承担项目的小组");
        jdbcTemplate.update("""
                INSERT INTO rdm_project (project_code, project_name, project_type, status, team_id, owner_partner_id,
                                        region, address, contract_amount, plan_start_date, plan_end_date, description, create_by)
                VALUES (?,?,?,'LEAD',?,?,?,?,?,?,?,?,?)
                """,
                projectCode, str(params.get("projectName")), str(params.get("projectType")),
                teamId, lng(params.get("ownerPartnerId")), str(params.get("region")), str(params.get("address")),
                dec(params.get("contractAmount")), str(params.get("planStartDate")), str(params.get("planEndDate")),
                str(params.get("description")), userId);
        return jdbcTemplate.queryForObject("SELECT project_id FROM rdm_project WHERE project_code = ?", Long.class, projectCode);
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(Long userId, Long projectId, Map<String, Object> params) {
        scope.requireOperable(userId, projectId);
        Map<String, Object> before = jdbcTemplate.queryForMap(
                "SELECT plan_start_date, plan_end_date FROM rdm_project WHERE project_id = ?", projectId);
        jdbcTemplate.update("""
                UPDATE rdm_project SET project_name = IFNULL(?, project_name), project_type = IFNULL(?, project_type),
                       team_id = IFNULL(?, team_id), owner_partner_id = IFNULL(?, owner_partner_id),
                       region = IFNULL(?, region), address = IFNULL(?, address),
                       contract_amount = IFNULL(?, contract_amount), plan_start_date = IFNULL(?, plan_start_date),
                       plan_end_date = IFNULL(?, plan_end_date), description = IFNULL(?, description),
                       task_done_need_dlv = IFNULL(?, task_done_need_dlv)
                WHERE project_id = ?
                """,
                str(params.get("projectName")), str(params.get("projectType")), lng(params.get("teamId")),
                lng(params.get("ownerPartnerId")), str(params.get("region")), str(params.get("address")),
                params.get("taskDoneNeedDlv") == null ? null
                        : Integer.valueOf(String.valueOf(params.get("taskDoneNeedDlv"))),
                dec(params.get("contractAmount")), str(params.get("planStartDate")), str(params.get("planEndDate")),
                str(params.get("description")), projectId);

        /* 计划日期一改就留一版基线：改期不留痕，逾期天数也就跟着被洗掉了 */
        Map<String, Object> after = jdbcTemplate.queryForMap(
                "SELECT plan_start_date, plan_end_date FROM rdm_project WHERE project_id = ?", projectId);
        if (!String.valueOf(before.get("plan_start_date")).equals(String.valueOf(after.get("plan_start_date")))
                || !String.valueOf(before.get("plan_end_date")).equals(String.valueOf(after.get("plan_end_date")))) {
            freezeBaseline(projectId, userId, "CHANGE", "计划日期变更，自动冻结新基线");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(Long userId, Long projectId, String status) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("UPDATE rdm_project SET status = ? WHERE project_id = ?", status, projectId);
        syncTaskStatusOnProjectStatus(projectId, status);
        String actionName = switch (status) {
            case "SUSPENDED" -> "暂停";
            case "DONE" -> "完成";
            case "CLOSED" -> "终止";
            case "ARCHIVED" -> "归档";
            case "ACTIVE" -> "复工/启动";
            default -> "状态变更为 " + status;
        };
        log(projectId, "STATUS", actionName, userId);
    }

    /** 冻结计划基线：项目计划一变就留一版，逾期天数才不会跟着被改掉（实现见 RdmBaselineService） */
    @Transactional(rollbackFor = Exception.class)
    public void freezeBaseline(Long projectId, Long userId, String source, String reason) {
        baseline.freeze(projectId, userId, source, reason);
    }

    /**
     * 项目状态变了任务要跟着走：项目挂起时没人干活，任务却还在每天累积逾期天数，
     * 等于让执行人为项目级决策背锅。只动进行中的任务，未开始的保持原样，
     * 恢复时原样放回进行中。
     */
    private void syncTaskStatusOnProjectStatus(Long projectId, String status) {
        if ("SUSPENDED".equals(status)) {
            jdbcTemplate.update("UPDATE rdm_project_task SET status = 'SUSPENDED' WHERE project_id = ? AND status = 'IN_PROGRESS'", projectId);
        } else if ("ACTIVE".equals(status)) {
            jdbcTemplate.update("UPDATE rdm_project_task SET status = 'IN_PROGRESS' WHERE project_id = ? AND status = 'SUSPENDED'", projectId);
        }
    }

    /** 批量状态操作（归档/终止/暂停/完成），返回实际更新的数量 */
    @Transactional(rollbackFor = Exception.class)
    public int batchStatus(Long userId, List<Long> projectIds, String action) {
        if (projectIds == null || projectIds.isEmpty()) throw new BusinessException("未选择项目");
        String status = switch (action) {
            case "ARCHIVE" -> "ARCHIVED";
            case "TERMINATE" -> "CLOSED";
            case "PAUSE" -> "SUSPENDED";
            case "COMPLETE" -> "DONE";
            default -> throw new BusinessException("不支持的操作: " + action);
        };
        int n = 0;
        for (Long pid : projectIds) {
            // 批量操作逐个校验：勾了别人负责的项目不能顺带一起改掉
            scope.requireOperable(userId, pid);
            jdbcTemplate.update("UPDATE rdm_project SET status = ? WHERE project_id = ?", status, pid);
            syncTaskStatusOnProjectStatus(pid, status);
            log(pid, "STATUS", "批量" + (action.equals("ARCHIVE") ? "归档" : action.equals("TERMINATE") ? "终止"
                    : action.equals("PAUSE") ? "暂停" : "完成"), userId);
            n++;
        }
        return n;
    }

    /** 项目台账导出（CSV，含 BOM 便于 Excel 打开） */
    public String exportCsv(Long userId, String status, String keyword, String view, String priority) {
        List<Map<String, Object>> rows = list(userId, status, keyword, view, priority);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("项目编号,项目名称,优先级,项目状态,进度,项目经理,承担小组,对方单位,计划开始,计划结束,是否逾期\n");
        for (Map<String, Object> r : rows) {
            sb.append(csv(r.get("project_code"))).append(',')
              .append(csv(r.get("project_name"))).append(',')
              .append(csv(r.get("priority"))).append(',')
              .append(csv(r.get("status"))).append(',')
              .append(r.get("progressPercent")).append("%,")
              .append(csv(r.get("manager_name"))).append(',')
              .append(csv(r.get("team_name"))).append(',')
              .append(csv(r.get("owner_name"))).append(',')
              .append(csv(r.get("plan_start_date"))).append(',')
              .append(csv(r.get("plan_end_date"))).append(',')
              .append(Boolean.TRUE.equals(r.get("overdue")) ? "是" : "否")
              .append('\n');
        }
        return sb.toString();
    }

    private String csv(Object v) {
        if (v == null) return "";
        String s = String.valueOf(v).replace("\"", "\"\"");
        return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s + "\"" : s;
    }

    /* ==================== WBS 任务 / 里程碑 ==================== */

    /** WBS 树：阶段为根、任务挂阶段下；里程碑单独走 milestones()。
     *  stageId 非空时只取挂在该生命周期阶段下的任务（任务管理随阶段切换的口径） */
    public List<Map<String, Object>> tasks(Long projectId, Long stageId) {
        String stageCond = stageId == null ? "" : " AND t.stage_id = ?";
        Object[] args = stageId == null ? new Object[]{projectId} : new Object[]{projectId, stageId};
        List<Map<String, Object>> all = jdbcTemplate.queryForList("""
                SELECT t.*, u.user_realname AS owner_name,
                       r.req_code, r.title AS requirement_title
                FROM rdm_project_task t LEFT JOIN aoa_user u ON u.user_id = t.owner_id
                LEFT JOIN rdm_requirement r ON r.requirement_id = t.requirement_id
                WHERE t.project_id = ?""" + stageCond + """
                 ORDER BY t.sort_no, t.task_id
                """, args);
        Map<Long, Map<String, Object>> byId = new LinkedHashMap<>();
        for (Map<String, Object> t : all) byId.put(((Number) t.get("task_id")).longValue(), t);
        List<Map<String, Object>> roots = new ArrayList<>();
        for (Map<String, Object> t : all) {
            Object parentId = t.get("parent_id");
            Map<String, Object> parent = parentId == null ? null : byId.get(((Number) parentId).longValue());
            if (parent != null) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children = (List<Map<String, Object>>) parent
                        .computeIfAbsent("children", k -> new ArrayList<Map<String, Object>>());
                children.add(t);
            } else if (!"MILESTONE".equals(t.get("task_type"))) {
                roots.add(t);
            }
        }
        return roots;
    }

    public List<Map<String, Object>> milestones(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT t.*, u.user_realname AS owner_name
                FROM rdm_project_task t LEFT JOIN aoa_user u ON u.user_id = t.owner_id
                WHERE t.project_id = ? AND t.task_type = 'MILESTONE' ORDER BY t.plan_end
                """, projectId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long addTask(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireOperable(userId, projectId);
        String name = str(p.get("taskName"));
        if (name == null || name.isBlank()) throw new BusinessException("任务名称不能为空");
        String type = str(p.get("taskType"));
        String status = str(p.get("status")) == null ? "NOT_STARTED" : str(p.get("status"));
        /* 新建即完成没有任何过程数据，完成日期也无从判断，这类记录一进来就是脏数据 */
        if ("DONE".equals(status)) {
            throw new BusinessException("新建任务不能直接标记为已完成，请先创建再通过更新进度完成");
        }
        jdbcTemplate.update("""
                INSERT INTO rdm_project_task (project_id, parent_id, task_type, task_name, priority, status, progress,
                        owner_id, assigner_id, estimated_hours, plan_start, plan_end, sort_no, description,
                        requirement_id, create_by, stage_id)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?, '0', ?, ?, ?, ?)
                """,
                projectId, lng(p.get("parentId")),
                type == null || type.isBlank() ? "TASK" : type,
                name, str(p.get("priority")) == null ? "MEDIUM" : str(p.get("priority")),
                status,
                dec(p.get("progress")) == null ? BigDecimal.ZERO : dec(p.get("progress")),
                lng(p.get("ownerId")), lng(p.get("assignerId")), dec(p.get("estimatedHours")),
                str(p.get("planStart")), str(p.get("planEnd")),
                str(p.get("description")), lng(p.get("requirementId")), userId, lng(p.get("stageId")));
        Long taskId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        /* 需求分解出来的任务，追溯链上记一笔 REQ→TASK，与 REQ→DESIGN / REQ→MR 同一套 */
        Long reqId = lng(p.get("requirementId"));
        if (reqId != null) {
            jdbcTemplate.update("""
                    INSERT IGNORE INTO rdm_trace_link
                      (project_id, source_type, source_id, target_type, target_id, link_type, create_by)
                    VALUES (?,'REQ',?,'TASK',?,'DECOMPOSE',?)
                    """, projectId, reqId, taskId, userId);
        }
        log(projectId, "TASK", "新增任务: " + name, userId);
        /* 新任务会改变父任务的权重与完成率，父链整体重算 */
        Object parentId = p.get("parentId");
        if (lng(parentId) != null) taskBoard.recomputeSubtree(lng(parentId));
        else taskBoard.recomputeProgress(taskId);
        return taskId;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateTask(Long userId, Long projectId, Long taskId, Map<String, Object> p) {
        scope.requireOperable(userId, projectId);
        Map<String, Object> db = jdbcTemplate.queryForMap(
                "SELECT * FROM rdm_project_task WHERE task_id = ? AND project_id = ?", taskId, projectId);
        /* 与任务看板、表格视图同一口径：标完成必须进度到 100，
           否则就是「已完成但进度 45%」的假完成，逾期判定会被它洗白 */
        String newStatus = str(p.get("status")) == null ? str(db.get("status")) : str(p.get("status"));
        BigDecimal newProgress = dec(p.get("progress")) == null
                ? (db.get("progress") == null ? null : new BigDecimal(String.valueOf(db.get("progress"))))
                : dec(p.get("progress"));
        if ("DONE".equals(newStatus) && (newProgress == null || newProgress.compareTo(BigDecimal.valueOf(100)) < 0)) {
            throw new BusinessException("进度未到 100% 不能标记为已完成（当前 "
                    + (newProgress == null ? 0 : newProgress) + "%）");
        }
        /* 项目详情页改的进度同样是自评值，生效多少仍由客观约束决定 */
        jdbcTemplate.update("""
                UPDATE rdm_project_task SET task_name = IFNULL(?, task_name), priority = IFNULL(?, priority),
                       status = IFNULL(?, status), progress = IFNULL(?, progress),
                       manual_progress = IFNULL(?, manual_progress), owner_id = IFNULL(?, owner_id),
                       assigner_id = IFNULL(?, assigner_id), estimated_hours = IFNULL(?, estimated_hours),
                       actual_cost = IFNULL(?, actual_cost),
                       archived = IFNULL(?, archived), attachments = IFNULL(?, attachments),
                       plan_start = IFNULL(?, plan_start), plan_end = IFNULL(?, plan_end),
                       actual_end = IFNULL(?, actual_end), description = IFNULL(?, description),
                       requirement_id = IF(? = 1, ?, requirement_id),
                       /* 阶段归属可改，传 null 就是解绑——改完阶段进度与门禁都按新归属重算 */
                       stage_id = IF(? = 1, ?, stage_id)
                WHERE task_id = ?
                """,
                str(p.get("taskName")), str(p.get("priority")), str(p.get("status")), dec(p.get("progress")),
                dec(p.get("progress")),
                lng(p.get("ownerId")), lng(p.get("assignerId")), dec(p.get("estimatedHours")),
                dec(p.get("actualCost")),
                lng(p.get("archived")), str(p.get("attachments")),
                str(p.get("planStart")), str(p.get("planEnd")),
                str(p.get("actualEnd")), str(p.get("description")),
                p.containsKey("requirementId") ? 1 : 0, lng(p.get("requirementId")),
                p.containsKey("stageId") ? 1 : 0, lng(p.get("stageId")), taskId);
        if ("DONE".equals(str(p.get("status"))) && db.get("actual_end") == null) {
            jdbcTemplate.update("UPDATE rdm_project_task SET actual_end = CURDATE() WHERE task_id = ?", taskId);
        }
        /* 工时/负责人/进度都可能变，统一走进度引擎重算（含父链） */
        taskBoard.recomputeSubtree(taskId);
        log(projectId, "TASK", "更新任务: " + (str(p.get("taskName")) == null ? db.get("task_name") : str(p.get("taskName"))), userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteTask(Long userId, Long projectId, Long taskId) {
        scope.requireOperable(userId, projectId);
        Map<String, Object> db = jdbcTemplate.queryForMap(
                "SELECT * FROM rdm_project_task WHERE task_id = ? AND project_id = ?", taskId, projectId);
        Long parentId = (Long) db.get("parent_id");
        jdbcTemplate.update("DELETE FROM rdm_project_task WHERE parent_id = ?", taskId);
        jdbcTemplate.update("DELETE FROM rdm_project_task WHERE task_id = ?", taskId);
        if (parentId != null) taskBoard.recomputeSubtree(parentId);
        log(projectId, "TASK", "删除任务: " + db.get("task_name"), userId);
    }

    /* ==================== 项目动态 ==================== */

    public List<Map<String, Object>> logs(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT l.*, l.content AS detail, l.operator_id AS create_by, u.user_realname AS create_name
                FROM rdm_biz_log l LEFT JOIN aoa_user u ON u.user_id = l.operator_id
                WHERE l.biz_type = 'PROJECT' AND l.project_id = ? ORDER BY l.log_id DESC LIMIT 50
                """, projectId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void log(Long projectId, String action, String detail, Long userId) {
        jdbcTemplate.update("INSERT INTO rdm_biz_log (biz_type, biz_id, project_id, log_type, action, content, operator_id) "
                        + "VALUES ('PROJECT',?,?,'OPERATE',?,?,?)",
                projectId, projectId, action, detail, userId);
    }

    /* ==================== 工时记录 ==================== */

    public List<Map<String, Object>> worklogs(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT w.*, u.user_realname, t.task_name
                FROM rdm_worklog w
                LEFT JOIN aoa_user u ON u.user_id = w.user_id
                LEFT JOIN rdm_project_task t ON t.task_id = w.task_id
                WHERE w.project_id = ? ORDER BY w.work_date DESC, w.log_id DESC LIMIT 200
                """, projectId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void addWorklog(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("""
                INSERT INTO rdm_worklog (project_id, task_id, user_id, work_date, hours, content, create_by)
                VALUES (?,?,?,?,?,?,?)
                """,
                projectId, lng(p.get("taskId")), lng(p.get("userId")),
                str(p.get("workDate")), dec(p.get("hours")) == null ? BigDecimal.ZERO : dec(p.get("hours")),
                str(p.get("content")), userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteWorklog(Long userId, Long projectId, Long logId) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("DELETE FROM rdm_worklog WHERE log_id = ? AND project_id = ?", logId, projectId);
    }

    /** 资源负载: 近30天各成员工时合计 */
    public List<Map<String, Object>> workload(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT w.user_id, u.user_realname, d.dept_name,
                       IFNULL(SUM(w.hours), 0) AS total_hours,
                       COUNT(*) AS entry_count,
                       MAX(w.work_date) AS last_work_date
                FROM rdm_worklog w
                LEFT JOIN aoa_user u ON u.user_id = w.user_id
                LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id
                WHERE w.project_id = ? AND w.work_date >= DATE_SUB(CURDATE(), INTERVAL 30 DAY)
                GROUP BY w.user_id, u.user_realname, d.dept_name
                ORDER BY total_hours DESC
                """, projectId);
    }

    /* ==================== 风险/问题 ==================== */

    public List<Map<String, Object>> issues(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT i.*, u.user_realname AS owner_name
                FROM rdm_project_issue i LEFT JOIN aoa_user u ON u.user_id = i.owner_id
                WHERE i.project_id = ?
                ORDER BY FIELD(i.status,'OPEN','HANDLING','RESOLVED'), FIELD(i.level,'HIGH','MEDIUM','LOW'), i.issue_id DESC
                """, projectId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void addIssue(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("""
                INSERT INTO rdm_project_issue (project_id, issue_type, title, level, status, owner_id,
                        plan_resolve_date, resolved_date, description, create_by)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                """,
                projectId, str(p.get("issueType")) == null ? "ISSUE" : str(p.get("issueType")),
                str(p.get("title")), str(p.get("level")) == null ? "MEDIUM" : str(p.get("level")),
                str(p.get("status")) == null ? "OPEN" : str(p.get("status")),
                lng(p.get("ownerId")), str(p.get("planResolveDate")),
                "RESOLVED".equals(str(p.get("status"))) ? str(p.get("resolvedDate")) : null,
                str(p.get("description")), userId);
        log(projectId, "ISSUE", "登记" + ("RISK".equals(str(p.get("issueType"))) ? "风险" : "问题") + ": " + p.get("title"), userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateIssue(Long userId, Long projectId, Long issueId, Map<String, Object> p) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("""
                UPDATE rdm_project_issue SET title = IFNULL(?, title), level = IFNULL(?, level),
                       status = IFNULL(?, status), owner_id = IFNULL(?, owner_id),
                       plan_resolve_date = IFNULL(?, plan_resolve_date), resolved_date = IFNULL(?, resolved_date),
                       description = IFNULL(?, description)
                WHERE issue_id = ? AND project_id = ?
                """,
                str(p.get("title")), str(p.get("level")), str(p.get("status")), lng(p.get("ownerId")),
                str(p.get("planResolveDate")), str(p.get("resolvedDate")), str(p.get("description")),
                issueId, projectId);
        log(projectId, "ISSUE", "更新风险/问题: " + (str(p.get("title")) == null ? "#" + issueId : str(p.get("title"))), userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteIssue(Long userId, Long projectId, Long issueId) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("DELETE FROM rdm_project_issue WHERE issue_id = ? AND project_id = ?", issueId, projectId);
    }

    /* ==================== 项目文档 ==================== */

    public List<Map<String, Object>> docs(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT doc.*, u.user_realname AS create_name
                FROM rdm_project_doc doc LEFT JOIN aoa_user u ON u.user_id = doc.create_by
                WHERE doc.project_id = ? ORDER BY doc.doc_id DESC
                """, projectId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void addDoc(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireOperable(userId, projectId);
        if (str(p.get("docName")) == null || str(p.get("docName")).isBlank())
            throw new BusinessException("文档名称不能为空");
        jdbcTemplate.update("INSERT INTO rdm_project_doc (project_id, doc_name, category, remark, create_by) VALUES (?,?,?,?,?)",
                projectId, str(p.get("docName")), str(p.get("category")) == null ? "OTHER" : str(p.get("category")),
                str(p.get("remark")), userId);
        log(projectId, "DOC", "登记文档: " + p.get("docName"), userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDoc(Long userId, Long projectId, Long docId) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("DELETE FROM rdm_project_doc WHERE doc_id = ? AND project_id = ?", docId, projectId);
    }

    /* ==================== 验收交付 ==================== */

    public List<Map<String, Object>> acceptances(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT a.*, u.user_realname AS create_name
                FROM rdm_project_acceptance a LEFT JOIN aoa_user u ON u.user_id = a.create_by
                WHERE a.project_id = ? ORDER BY a.accept_date DESC, a.accept_id DESC
                """, projectId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void addAcceptance(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("""
                INSERT INTO rdm_project_acceptance (project_id, name, category, accept_date, result, participants, remark, create_by)
                VALUES (?,?,?,?,?,?,?,?)
                """,
                projectId, str(p.get("name")), str(p.get("category")) == null ? "STAGE" : str(p.get("category")),
                str(p.get("acceptDate")), str(p.get("result")) == null ? "PENDING" : str(p.get("result")),
                str(p.get("participants")), str(p.get("remark")), userId);
        log(projectId, "ACCEPT", "登记验收: " + p.get("name"), userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateAcceptance(Long userId, Long projectId, Long acceptId, Map<String, Object> p) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("""
                UPDATE rdm_project_acceptance SET name = IFNULL(?, name), category = IFNULL(?, category),
                       accept_date = IFNULL(?, accept_date), result = IFNULL(?, result),
                       participants = IFNULL(?, participants), remark = IFNULL(?, remark)
                WHERE accept_id = ? AND project_id = ?
                """,
                str(p.get("name")), str(p.get("category")), str(p.get("acceptDate")), str(p.get("result")),
                str(p.get("participants")), str(p.get("remark")), acceptId, projectId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteAcceptance(Long userId, Long projectId, Long acceptId) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("DELETE FROM rdm_project_acceptance WHERE accept_id = ? AND project_id = ?", acceptId, projectId);
    }

    /* ==================== 复盘报告 ==================== */

    public Map<String, Object> review(Long projectId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT r.*, u.user_realname AS create_name FROM rdm_project_review r " +
                        "LEFT JOIN aoa_user u ON u.user_id = r.create_by WHERE r.project_id = ?", projectId);
        return rows.isEmpty() ? Map.of() : rows.get(0);
    }

    @Transactional(rollbackFor = Exception.class)
    public void saveReview(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireOperable(userId, projectId);
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_project_review WHERE project_id = ?", Integer.class, projectId);
        if (exists != null && exists > 0) {
            jdbcTemplate.update("""
                    UPDATE rdm_project_review SET summary = IFNULL(?, summary), profit_review = IFNULL(?, profit_review),
                           lessons = IFNULL(?, lessons), improvement = IFNULL(?, improvement),
                           rating = IFNULL(?, rating)
                    WHERE project_id = ?
                    """,
                    str(p.get("summary")), str(p.get("profitReview")), str(p.get("lessons")),
                    str(p.get("improvement")), lng(p.get("rating")), projectId);
        } else {
            jdbcTemplate.update("""
                    INSERT INTO rdm_project_review (project_id, summary, profit_review, lessons, improvement, rating, create_by)
                    VALUES (?,?,?,?,?,?,?)
                    """,
                    projectId, str(p.get("summary")), str(p.get("profitReview")), str(p.get("lessons")),
                    str(p.get("improvement")), lng(p.get("rating")), userId);
        }
        log(projectId, "REVIEW", "更新复盘报告", userId);
    }

    /* ==================== 项目成员 ==================== */

    public List<Map<String, Object>> members(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT m.member_id, m.project_id, m.user_id, m.role_code, m.status, m.join_time,
                       u.user_realname, u.dept_id, d.dept_name, p.name AS position_name
                FROM rdm_project_member m
                LEFT JOIN aoa_user u ON u.user_id = m.user_id
                LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id
                LEFT JOIN aoa_position p ON p.position_id = u.position_id
                WHERE m.project_id = ? ORDER BY m.member_id
                """, projectId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void addMember(Long userId, Long projectId, Map<String, Object> params) {
        scope.requireOperable(userId, projectId);
        Long memberUserId = lng(params.get("userId"));
        String roleCode = str(params.get("roleCode"));
        if (memberUserId == null || roleCode == null) throw new BusinessException("成员与角色不能为空");
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_project_member WHERE project_id = ? AND user_id = ? AND role_code = ?",
                Integer.class, projectId, memberUserId, roleCode);
        if (exists != null && exists > 0) throw new BusinessException("该成员已具有此角色");
        jdbcTemplate.update(
                "INSERT INTO rdm_project_member (project_id, user_id, role_code, status, join_time) VALUES (?,?,?,1,NOW())",
                projectId, memberUserId, roleCode);
        if ("PROJECT_MANAGER".equals(roleCode)) {
            jdbcTemplate.update("UPDATE rdm_project SET manager_user_id = ? WHERE project_id = ?", memberUserId, projectId);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeMember(Long userId, Long projectId, Long memberId) {
        scope.requireOperable(userId, projectId);
        jdbcTemplate.update("UPDATE rdm_project_member SET status = 0, exit_time = NOW() WHERE member_id = ? AND project_id = ?",
                memberId, projectId);
    }

    /* ==================== 目标成本 ==================== */

    /**
     * 预算与执行对比。
     *
     * <p>预算常编在一级科目（人力成本），成本流水可能记在二级科目（开发人力）。
     * 所以实际发生额必须把<b>子科目一起汇总</b>上来，否则会显示"预算 180 万、实际 0"。</p>
     */
    public List<Map<String, Object>> budget(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT b.budget_id, b.project_id, b.subject_id, s.subject_name, s.parent_id, b.amount, b.remark,
                       b.version, b.status, b.change_reason,
                       IFNULL((SELECT SUM(l.amount) FROM rdm_cost_ledger l
                               WHERE l.project_id = b.project_id AND l.status = 'NORMAL'
                                 AND l.subject_id IN (SELECT c.subject_id FROM rdm_cost_subject c
                                                      WHERE c.subject_id = b.subject_id OR c.parent_id = b.subject_id)), 0) AS actual_amount
                FROM rdm_budget b LEFT JOIN rdm_cost_subject s ON s.subject_id = b.subject_id
                WHERE b.project_id = ? ORDER BY s.sort_order
                """, projectId);
    }

    /**
     * 编制/调整目标成本：整体覆盖，版本号递增，留下调整原因。
     *
     * <p>不做增量合并——预算是"一版一版"的东西，增量改容易改出总数对不上。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void saveBudget(Long userId, Long projectId, List<Map<String, Object>> items, String changeReason) {
        scope.requireOperable(userId, projectId);
        Integer current = jdbcTemplate.queryForObject(
                "SELECT IFNULL(MAX(version), 0) FROM rdm_budget WHERE project_id = ?", Integer.class, projectId);
        int version = (current == null ? 0 : current) + 1;
        jdbcTemplate.update("DELETE FROM rdm_budget WHERE project_id = ?", projectId);
        BigDecimal total = BigDecimal.ZERO;
        if (items != null) {
            for (Map<String, Object> it : items) {
                BigDecimal amount = dec(it.get("amount"));
                if (amount == null) continue;
                jdbcTemplate.update("""
                        INSERT INTO rdm_budget (project_id, subject_id, amount, remark, create_by,
                                                version, status, change_reason, effective_date)
                        VALUES (?,?,?,?,?,?, 'APPROVED', ?, CURDATE())
                        """,
                        projectId, lng(it.get("subjectId")), amount, str(it.get("remark")), userId,
                        version, changeReason);
                total = total.add(amount);
            }
        }
        jdbcTemplate.update("UPDATE rdm_project SET target_cost_total = ? WHERE project_id = ?", total, projectId);
    }

    public BigDecimal budgetTotal(Long projectId) {
        BigDecimal v = jdbcTemplate.queryForObject("SELECT IFNULL(SUM(amount),0) FROM rdm_budget WHERE project_id = ?",
                BigDecimal.class, projectId);
        return v == null ? BigDecimal.ZERO : v;
    }

    /* ==================== 汇总口径（后端算） ==================== */

    public BigDecimal actualCost(Long projectId) {
        /* 红冲后原流水置 REVERSED、反向流水为 NORMAL，只累加 NORMAL 才能体现净额 */
        BigDecimal v = jdbcTemplate.queryForObject(
                "SELECT IFNULL(SUM(amount),0) FROM rdm_cost_ledger WHERE project_id = ? AND status = 'NORMAL'",
                BigDecimal.class, projectId);
        return v == null ? BigDecimal.ZERO : v;
    }

    /**
     * 项目进度 = 各阶段客观进度的平均。
     *
     * <p>阶段进度由门禁结论和产出物审批算出（RdmStageService.compute 算完落库），
     * 不采信手工填的数字。原来取的是迭代进度平均，而迭代进度是手填的——
     * 填 100% 就显示 100%，跟实际干到哪一步没有关系。</p>
     *
     * <p>还没初始化生命周期的项目退回迭代进度：总比显示 0% 强，
     * 但这类项目本身就该先补生命周期。</p>
     */
    public BigDecimal progressPercent(Long projectId) {
        BigDecimal byStage = jdbcTemplate.queryForObject(
                "SELECT IFNULL(ROUND(AVG(progress)),0) FROM rdm_stage WHERE project_id = ? AND status <> 'SKIPPED'",
                BigDecimal.class, projectId);
        if (byStage != null && byStage.compareTo(BigDecimal.ZERO) > 0) return byStage;
        BigDecimal v = jdbcTemplate.queryForObject(
                "SELECT IFNULL(ROUND(AVG(progress)),0) FROM rdm_iteration WHERE project_id = ?",
                BigDecimal.class, projectId);
        return v == null ? BigDecimal.ZERO : v;
    }

    /**
     * 成本构成：只按一级科目汇总，子科目的金额向上归并。
     * 原来按全量科目平铺，父子都被统计一次，合计会翻倍。
     */
    public List<Map<String, Object>> costBySubject(Long projectId) {
        return jdbcTemplate.queryForList("""
                SELECT s.subject_name, IFNULL(SUM(l.amount), 0) AS amount
                FROM rdm_cost_subject s
                LEFT JOIN rdm_cost_ledger l ON l.status = 'NORMAL' AND l.project_id = ?
                     AND l.subject_id IN (SELECT c.subject_id FROM rdm_cost_subject c
                                          WHERE c.subject_id = s.subject_id OR c.parent_id = s.subject_id)
                WHERE s.parent_id IS NULL AND s.status = 1
                GROUP BY s.subject_id, s.subject_name, s.sort_order ORDER BY s.sort_order
                """, projectId);
    }

    /** 资金汇总：actual=true 已收付，false 未收付（应收/应付） */
    public BigDecimal fundSum(Long projectId, String direction, boolean actual) {
        String sql = actual
                ? "SELECT IFNULL(SUM(amount),0) FROM rdm_fund WHERE project_id = ? AND direction = ? AND status IN ('RECEIVED','PAID')"
                : "SELECT IFNULL(SUM(amount),0) FROM rdm_fund WHERE project_id = ? AND direction = ? AND status IN ('PLANNED','APPROVING')";
        BigDecimal v = jdbcTemplate.queryForObject(sql, BigDecimal.class, projectId, direction);
        return v == null ? BigDecimal.ZERO : v;
    }

    /* ==================== 工具 ==================== */

    public String placeholders(int n) {
        return String.join(",", java.util.Collections.nCopies(n, "?"));
    }

    public String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    public Long lng(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        return Long.valueOf(String.valueOf(o));
    }

    public BigDecimal dec(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        try {
            return new BigDecimal(String.valueOf(o));
        } catch (Exception e) {
            return null;
        }
    }

    public BigDecimal nvl(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    public Map<String, Object> emptyMap() {
        return new LinkedHashMap<>();
    }
}
