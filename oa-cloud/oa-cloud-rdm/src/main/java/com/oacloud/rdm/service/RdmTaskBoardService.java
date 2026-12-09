package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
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
import java.util.stream.Collectors;

/**
 * 项目任务看板:
 * 跨项目执行明细列表 / WBS 树数据源 / 任务进度履历 / 批量指派与归档。
 * 列表口径全部在后端计算（含已耗工时、逾期标记），前端只渲染。
 */
@Service
@RequiredArgsConstructor
public class RdmTaskBoardService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final PermissionGuard guard;

    /* ==================== 项目选择器 ==================== */

    public List<Map<String, Object>> projects(Long userId) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return List.of();
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
        return jdbcTemplate.queryForList(
                "SELECT project_id, project_code, project_name, team_id FROM rdm_project " +
                        "WHERE project_id IN (" + in + ") ORDER BY project_id");
    }

    /* ==================== 执行明细列表 ==================== */

    public List<Map<String, Object>> list(Long userId, Long projectId, String tab, String keyword,
                                          String status, String priority, Long ownerId, Long parentTaskId) {
        StringBuilder sql = new StringBuilder();
        List<Object> args = new ArrayList<>();
        buildListQuery(userId, projectId, tab, keyword, status, priority, ownerId, parentTaskId, sql, args);
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /** 分页版本：结构与其他 RDM 分页接口一致 { records, total } */
    public Map<String, Object> page(Long userId, Long projectId, String tab, String keyword,
                                    String status, String priority, Long ownerId, Long parentTaskId,
                                    long current, long size) {
        StringBuilder sql = new StringBuilder();
        List<Object> args = new ArrayList<>();
        buildListQuery(userId, projectId, tab, keyword, status, priority, ownerId, parentTaskId, sql, args);
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM (" + sql + ") x", Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add(Math.max(0, (current - 1) * size));
        List<Map<String, Object>> records = jdbcTemplate.queryForList(sql + " LIMIT ? OFFSET ?", pageArgs.toArray());
        return Map.of("records", records, "total", total != null ? total : 0L);
    }

    /** 列表查询拼装：list/page 共用 */
    private void buildListQuery(Long userId, Long projectId, String tab, String keyword,
                                String status, String priority, Long ownerId, Long parentTaskId,
                                StringBuilder sql, List<Object> args) {
        Set<Long> ids = scope.visibleProjectIds(userId);
        if (ids.isEmpty()) return;
        String in = ids.stream().map(String::valueOf).collect(Collectors.joining(","));

        sql.append("""
                SELECT t.task_id, t.project_id, p.project_name, p.project_code, t.parent_id,
                       pt.task_name AS parent_name, t.task_type, t.task_name, t.priority, t.status,
                       t.stage_id, s.stage_name,
                       t.progress, t.manual_progress, t.progress_source, t.progress_note,
                       t.owner_id, u.user_realname AS owner_name,
                       t.assigner_id, au.user_realname AS assigner_name,
                       t.estimated_hours, t.actual_cost, t.archived, t.plan_start, t.plan_end, t.description, t.attachments,
                       t.create_time, cu.user_realname AS create_name,
                       COALESCE((SELECT SUM(h.hours) FROM rdm_biz_log h WHERE h.biz_type = 'TASK' AND h.log_type = 'PROGRESS' AND h.biz_id = t.task_id), 0) AS consumed_hours,
                       COALESCE((SELECT COUNT(*) FROM rdm_bug b WHERE b.task_id = t.task_id), 0) AS bug_count,
                       COALESCE((SELECT COUNT(*) FROM rdm_deliverable d WHERE d.biz_type = 'TASK' AND d.biz_id = t.task_id), 0) AS deliverable_count,
                       /* 有子任务就不能手改进度：前端据此锁住滑块，后端也会拒 */
                       COALESCE((SELECT COUNT(*) FROM rdm_project_task c WHERE c.parent_id = t.task_id), 0) AS child_count,
                       /* 挂起是项目级决策，任务跟着挂起后不该继续每天累积逾期天数 */
                       (t.plan_end < CURDATE() AND t.status NOT IN ('DONE', 'SUSPENDED')) AS overdue
                FROM rdm_project_task t
                JOIN rdm_project p ON p.project_id = t.project_id
                LEFT JOIN rdm_project_task pt ON pt.task_id = t.parent_id
                LEFT JOIN rdm_stage s ON s.stage_id = t.stage_id
                LEFT JOIN aoa_user u ON u.user_id = t.owner_id
                LEFT JOIN aoa_user au ON au.user_id = t.assigner_id
                LEFT JOIN aoa_user cu ON cu.user_id = t.create_by
                WHERE t.project_id IN (""" + in + ")");

        if (projectId != null) { sql.append(" AND t.project_id = ?"); args.add(projectId); }
        switch (tab == null || tab.isBlank() ? "ALL" : tab) {
            case "MINE"       -> sql.append(" AND t.owner_id = ").append(userId);
            case "ASSIGNED"   -> sql.append(" AND t.assigner_id = ").append(userId);
            case "UNFINISHED" -> sql.append(" AND t.status <> 'DONE'");
            case "ACTIVE"     -> sql.append(" AND t.status = 'IN_PROGRESS'");
            case "DONE"       -> sql.append(" AND t.status = 'DONE'");
            case "OVERDUE"    -> sql.append(" AND t.plan_end < CURDATE() AND t.status NOT IN ('DONE', 'SUSPENDED')");
            case "UNARCHIVED" -> sql.append(" AND t.archived = 0");
            case "ARCHIVED"   -> sql.append(" AND t.archived = 1");
            default -> { }
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND t.task_name LIKE ?"); args.add("%" + keyword + "%");
        }
        if (status != null && !status.isBlank())   { sql.append(" AND t.status = ?");   args.add(status); }
        if (priority != null && !priority.isBlank()){ sql.append(" AND t.priority = ?"); args.add(priority); }
        if (ownerId != null)                       { sql.append(" AND t.owner_id = ?"); args.add(ownerId); }
        if (parentTaskId != null) {
            sql.append(" AND (t.task_id = ? OR t.parent_id = ?)");
            args.add(parentTaskId); args.add(parentTaskId);
        }
        sql.append(" ORDER BY t.project_id, t.sort_no, t.task_id");
    }

    /* ==================== 进度履历 ==================== */

    /** 记录一次进度更新: 履历落库 + 回写任务进度/状态 + 阶段进度自动汇总 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> recordProgress(Long userId, Long taskId, Map<String, Object> p) {
        Map<String, Object> db = jdbcTemplate.queryForMap(
                "SELECT task_id, project_id, task_name, parent_id, status, owner_id FROM rdm_project_task WHERE task_id = ?", taskId);
        Long projectId = ((Number) db.get("project_id")).longValue();
        scope.requireProject(userId, projectId);

        /* 项目维护者（项目经理/总监）可以代成员登记；普通成员只能登记自己负责的任务 */
        if (!guard.hasPermission(userId, "rdm:project:write")) {
            Object owner = db.get("owner_id");
            Long ownerId = owner == null ? null : ((Number) owner).longValue();
            if (ownerId == null || !ownerId.equals(userId)) {
                throw new BusinessException("只能登记自己负责的任务进度");
            }
        }

        /* 父任务的进度是子任务汇总出来的，手改它就和子任务对不上了——直接堵死，指回子任务 */
        int childCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_project_task WHERE parent_id = ?", Integer.class, taskId);
        if (childCount > 0) {
            throw new BusinessException("这是父任务，进度由 " + childCount
                    + " 个子任务按工时加权汇总，请在子任务上登记");
        }

        BigDecimal progress = dec(p.get("progress"));
        if (progress == null) progress = BigDecimal.ZERO;
        if (progress.compareTo(BigDecimal.valueOf(100)) > 0) progress = BigDecimal.valueOf(100);

        /* 先落自评值：它只是输入，生效多少由客观约束说了算 */
        jdbcTemplate.update("UPDATE rdm_project_task SET manual_progress = ? WHERE task_id = ?", progress, taskId);
        jdbcTemplate.update("""
                INSERT INTO rdm_biz_log (biz_type, biz_id, project_id, log_type, action, progress, hours, content, operator_id)
                VALUES ('TASK',?,?,'PROGRESS','PROGRESS',?,?,?,?)
                """, taskId, projectId, progress, dec(p.get("hours")), str(p.get("remark")), userId);
        Long logId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        recomputeUp(taskId);
        Map<String, Object> after = detail(taskId);

        /* 履历要能解释：登记 100 却生效 90，原因得写在同一条记录里 */
        BigDecimal eff = after.get("progress") == null ? BigDecimal.ZERO
                : new BigDecimal(String.valueOf(after.get("progress")));
        String note = str(after.get("progress_note"));
        jdbcTemplate.update("""
                UPDATE rdm_biz_log SET progress = ?,
                       content = CONCAT(IFNULL(content, ''), ?)
                WHERE log_id = ?
                """, eff,
                (note == null || note.isBlank() || eff.compareTo(progress) == 0) ? ""
                        : "（生效 " + eff.stripTrailingZeros().toPlainString() + "%：" + note + "）",
                logId);

        log(projectId, "TASK", "登记进度: " + db.get("task_name") + " 自评 " + progress
                + "% → 生效 " + eff.stripTrailingZeros().toPlainString() + "%", userId);
        return after;
    }

    public List<Map<String, Object>> history(Long taskId) {
        return jdbcTemplate.queryForList("""
                SELECT l.*, l.biz_id AS task_id, l.content AS remark, l.operator_id AS create_by,
                       u.user_realname AS create_name
                FROM rdm_biz_log l LEFT JOIN aoa_user u ON u.user_id = l.operator_id
                WHERE l.biz_type = 'TASK' AND l.log_type = 'PROGRESS' AND l.biz_id = ?
                ORDER BY l.log_id DESC
                """, taskId);
    }

    /* ==================== 批量操作 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public int batchArchive(Long userId, List<Long> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) return 0;
        checkScope(userId, taskIds);
        String in = taskIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        return jdbcTemplate.update("UPDATE rdm_project_task SET archived = 1 WHERE task_id IN (" + in + ")");
    }

    @Transactional(rollbackFor = Exception.class)
    public int batchAssign(Long userId, List<Long> taskIds, Long ownerId, Long assignerId) {
        if (taskIds == null || taskIds.isEmpty()) return 0;
        checkScope(userId, taskIds);
        String in = taskIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        return jdbcTemplate.update(
                "UPDATE rdm_project_task SET owner_id = COALESCE(?, owner_id), assigner_id = COALESCE(?, assigner_id) " +
                        "WHERE task_id IN (" + in + ")", ownerId, assignerId);
    }

    /**
     * 批量归入阶段：历史任务没有阶段归属（阶段名与生命周期阶段名对不上，无法自动推断），
     * 只能让项目经理按项目批量指一次——指完，这些任务产出的东西才会进对应阶段的清单。
     */
    @Transactional(rollbackFor = Exception.class)
    public int batchSetStage(Long userId, List<Long> taskIds, Long stageId) {
        if (taskIds == null || taskIds.isEmpty()) return 0;
        checkScope(userId, taskIds);
        String in = taskIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        List<Long> projectIds = jdbcTemplate.queryForList(
                "SELECT DISTINCT project_id FROM rdm_project_task WHERE task_id IN (" + in + ")", Long.class);
        if (stageId != null) {
            Integer ok = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM rdm_stage WHERE stage_id = ? AND project_id IN (" +
                            projectIds.stream().map(String::valueOf).collect(Collectors.joining(",")) + ")",
                    Integer.class, stageId);
            if (ok == null || ok == 0) throw new BusinessException("所选阶段不属于这些任务所在的项目");
        }
        int n = jdbcTemplate.update("UPDATE rdm_project_task SET stage_id = ? WHERE task_id IN (" + in + ")", stageId);
        if (!projectIds.isEmpty()) {
            log(projectIds.get(0), "TASK", "批量归入阶段：" + n + " 个任务 → " + (stageId == null ? "解除归属" : "#" + stageId), userId);
        }
        return n;
    }

    private void checkScope(Long userId, List<Long> taskIds) {
        String in = taskIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        List<Long> projectIds = jdbcTemplate.queryForList(
                "SELECT DISTINCT project_id FROM rdm_project_task WHERE task_id IN (" + in + ")", Long.class);
        for (Long pid : projectIds) scope.requireProject(userId, pid);
    }

    /* ==================== 附件 ==================== */

    /**
     * 任务附件列表。文件名与大小来自 aoa_file_list（同库直读）。
     * file_name 有冗余列兜底：文件中心清理后，这里仍能看出这个任务曾经挂过什么。
     */
    public List<Map<String, Object>> files(Long taskId) {
        return jdbcTemplate.queryForList("""
                SELECT f.id, f.file_id AS fileId, f.category, f.create_time AS createTime,
                       COALESCE(f.file_name, l.file_name) AS fileName,
                       l.file_size AS fileSize, l.file_shuffix AS suffix,
                       u.user_realname AS uploadName
                FROM rdm_task_file f
                LEFT JOIN aoa_file_list l ON l.file_id = f.file_id
                LEFT JOIN aoa_user u ON u.user_id = f.upload_by
                WHERE f.task_id = ? ORDER BY f.id
                """, taskId);
    }

    /**
     * 挂载附件：fileId 来自文件中心 /api/file/upload 的返回，这里只做关联，不收二进制。
     * 返回更新后的列表，前端直接覆盖，不用再发一次查询。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> addFile(Long userId, Long taskId, Long fileId, String category) {
        if (fileId == null) throw new BusinessException("缺少文件ID");
        Long projectId = projectIdOf(taskId);
        scope.requireProject(userId, projectId);
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_task_file WHERE task_id = ? AND file_id = ?",
                Integer.class, taskId, fileId);
        if (exists != null && exists > 0) throw new BusinessException("该文件已挂在该任务下");
        String name = jdbcTemplate.queryForList(
                "SELECT file_name FROM aoa_file_list WHERE file_id = ?", String.class, fileId)
                .stream().findFirst().orElse(null);
        String cat = (category == null || category.isBlank()) ? "DOC" : category;
        jdbcTemplate.update(
                "INSERT INTO rdm_task_file (task_id, file_id, file_name, category, upload_by) VALUES (?,?,?,?,?)",
                taskId, fileId, name, cat, userId);
        log(projectId, "FILE", "任务上传附件：" + (name == null ? String.valueOf(fileId) : name), userId);
        return files(taskId);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<Map<String, Object>> removeFile(Long userId, Long taskId, Long fileId) {
        Long projectId = projectIdOf(taskId);
        scope.requireProject(userId, projectId);
        int n = jdbcTemplate.update(
                "DELETE FROM rdm_task_file WHERE task_id = ? AND file_id = ?", taskId, fileId);
        if (n > 0) log(projectId, "FILE", "任务移除附件：" + fileId, userId);
        return files(taskId);
    }

    /* ==================== 工具 ==================== */

    public Map<String, Object> detail(Long taskId) {
        return jdbcTemplate.queryForMap("""
                SELECT t.*, p.project_name, p.project_code, u.user_realname AS owner_name,
                       au.user_realname AS assigner_name, pt.task_name AS parent_name,
                       s.stage_name,
                       COALESCE((SELECT SUM(h.hours) FROM rdm_biz_log h WHERE h.biz_type = 'TASK' AND h.log_type = 'PROGRESS' AND h.biz_id = t.task_id), 0) AS consumed_hours
                FROM rdm_project_task t
                JOIN rdm_project p ON p.project_id = t.project_id
                LEFT JOIN aoa_user u ON u.user_id = t.owner_id
                LEFT JOIN aoa_user au ON u.user_id = t.assigner_id
                LEFT JOIN rdm_project_task pt ON pt.task_id = t.parent_id
                LEFT JOIN rdm_stage s ON s.stage_id = t.stage_id
                WHERE t.task_id = ?
                """, taskId);
    }

    /* ==================== 任务关联（需求 / 缺陷 / 产出物 / 阶段） ==================== */

    /**
     * 一个任务的上下游全景：需求来源、关联缺陷、产出物、所属阶段。
     *
     * <p>任务过去是个孤岛——干完活要跑到项目详情找阶段登记产出物，缺陷和任务也互不认识。
     * 这里把四条线一次查出来，前端一屏能看到"这个活从哪来、交了什么、出了什么问题"。</p>
     */
    public Map<String, Object> relations(Long taskId) {
        Map<String, Object> task = detail(taskId);
        Long projectId = ((Number) task.get("project_id")).longValue();
        Map<String, Object> view = new LinkedHashMap<>(task);

        Object reqId = task.get("requirement_id");
        view.put("requirement", reqId == null ? null : jdbcTemplate.queryForMap("""
                SELECT requirement_id, req_code, title, status, priority
                FROM rdm_requirement WHERE requirement_id = ?
                """, ((Number) reqId).longValue()));

        view.put("bugs", jdbcTemplate.queryForList("""
                SELECT b.bug_id, b.bug_code, b.title, b.status, b.severity, b.assignee_id,
                       u.user_realname AS assignee_name
                FROM rdm_bug b LEFT JOIN aoa_user u ON u.user_id = b.assignee_id
                WHERE b.task_id = ? ORDER BY b.bug_id DESC
                """, taskId));

        view.put("deliverables", jdbcTemplate.queryForList("""
                SELECT d.deliverable_id, d.name, d.deliverable_type, d.status, d.file_id, d.file_ids,
                       d.submit_at, d.approve_at, d.approve_remark, f.file_name
                FROM rdm_deliverable d LEFT JOIN aoa_file_list f ON f.file_id = d.file_id
                WHERE d.biz_type = 'TASK' AND d.biz_id = ? ORDER BY d.deliverable_id DESC
                """, taskId));

        Object stageId = task.get("stage_id");
        view.put("stage", stageId == null ? null : jdbcTemplate.queryForMap("""
                SELECT stage_id, stage_name, stage_code, status FROM rdm_stage WHERE stage_id = ?
                """, ((Number) stageId).longValue()));

        /* 进度构成：这个进度是怎么来的——子任务汇总 / 自评被缺陷或产出物卡住 */
        Map<String, Object> breakdown = new LinkedHashMap<>();
        breakdown.put("manualProgress", task.get("manual_progress"));
        breakdown.put("progress", task.get("progress"));
        breakdown.put("progressSource", task.get("progress_source"));
        breakdown.put("progressNote", task.get("progress_note"));
        breakdown.put("children", jdbcTemplate.queryForList("""
                SELECT task_id, task_name, progress, status, estimated_hours
                FROM rdm_project_task WHERE parent_id = ? ORDER BY sort_no, task_id
                """, taskId));
        breakdown.put("openBugs", jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM rdm_bug WHERE task_id = ? AND status NOT IN ('CLOSED', 'REJECTED')
                """, Integer.class, taskId));
        breakdown.put("approvedDeliverables", jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM rdm_deliverable WHERE biz_type = 'TASK' AND biz_id = ? AND status = 'APPROVED'
                """, Integer.class, taskId));
        breakdown.put("needDeliverable", needDeliverable(projectId));
        view.put("progressBreakdown", breakdown);

        /* 可选阶段：只给本项目下的，避免把别项目的阶段挂上来 */
        view.put("stageOptions", jdbcTemplate.queryForList("""
                SELECT stage_id, stage_name, stage_code, status FROM rdm_stage
                WHERE project_id = ? ORDER BY seq
                """, projectId));
        return view;
    }

    /**
     * 设置任务所属阶段。产出物按它归到项目详情的阶段清单——
     * 所以阶段必须是本项目下的，传 null 表示解绑（回到"跨阶段/未归属"）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> setStage(Long userId, Long taskId, Long stageId) {
        Map<String, Object> db = jdbcTemplate.queryForMap(
                "SELECT task_id, project_id, task_name FROM rdm_project_task WHERE task_id = ?", taskId);
        Long projectId = ((Number) db.get("project_id")).longValue();
        // 与项目台账同一口径：改任务的阶段归属属于改项目数据，只有负责人或研发部经理能做
        scope.requireOperable(userId, projectId);
        if (stageId != null) {
            Integer ok = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM rdm_stage WHERE stage_id = ? AND project_id = ?",
                    Integer.class, stageId, projectId);
            if (ok == null || ok == 0) throw new BusinessException("阶段不属于该项目，不能挂到这个任务上");
        }
        jdbcTemplate.update("UPDATE rdm_project_task SET stage_id = ? WHERE task_id = ?", stageId, taskId);
        log(projectId, "TASK", "任务「" + str(db.get("task_name")) + "」" +
                (stageId == null ? "解除阶段归属" : "归入阶段 #" + stageId), userId);
        return detail(taskId);
    }

    /* ==================== 进度引擎 ==================== */

    /** 客观约束没满足时的进度上限：留 10% 给收尾，也让"被卡住"一眼看得出来 */
    private static final BigDecimal LIMITED_CAP = BigDecimal.valueOf(90);

    /**
     * 重算任务进度并沿父链一直算到根。
     *
     * <p>口径只有两条：<b>叶子任务</b>用自评值，但要过客观约束（未闭环缺陷 / 产出物未审批）；
     * <b>非叶子任务</b>用子任务按预估工时加权——没填工时的按 1 计，
     * 不能让"没估工时"变成"权重为 0 凭空消失"。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void recomputeProgress(Long taskId) {
        recomputeUp(taskId);
    }

    /** 自下而上：先算自己，再算父，一直算到根（WBS 三级也能层层对齐） */
    private void recomputeUp(Long taskId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT task_id, project_id, parent_id, status, manual_progress
                FROM rdm_project_task WHERE task_id = ?
                """, taskId);
        if (rows.isEmpty()) return;
        Map<String, Object> t = rows.get(0);
        applyProgress(t);
        Object parent = t.get("parent_id");
        if (parent != null) recomputeUp(((Number) parent).longValue());
    }

    /** 整棵子树重算：叶子先算完，父才算，避免父用到子任务的上一次旧值 */
    @Transactional(rollbackFor = Exception.class)
    public void recomputeSubtree(Long taskId) {
        for (Long child : jdbcTemplate.queryForList(
                "SELECT task_id FROM rdm_project_task WHERE parent_id = ?", Long.class, taskId)) {
            recomputeSubtree(child);
        }
        recomputeUp(taskId);
    }

    private void applyProgress(Map<String, Object> t) {
        Long taskId = ((Number) t.get("task_id")).longValue();
        Long projectId = ((Number) t.get("project_id")).longValue();
        List<Map<String, Object>> children = jdbcTemplate.queryForList(
                "SELECT progress, estimated_hours FROM rdm_project_task WHERE parent_id = ?", taskId);

        BigDecimal eff;
        String source;
        String note;
        if (!children.isEmpty()) {
            double wsum = 0, psum = 0;
            for (Map<String, Object> c : children) {
                Object eh = c.get("estimated_hours");
                double w = eh == null ? 1 : Math.max(1, ((Number) eh).doubleValue());
                double pg = c.get("progress") == null ? 0 : ((Number) c.get("progress")).doubleValue();
                wsum += w;
                psum += w * pg;
            }
            eff = BigDecimal.valueOf(wsum > 0 ? psum / wsum : 0);
            source = "ROLLUP";
            note = "由 " + children.size() + " 个子任务按工时加权汇总";
        } else {
            Object mp = t.get("manual_progress");
            BigDecimal manual = mp == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(mp));
            List<String> blockers = new ArrayList<>();

            int openBugs = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM rdm_bug WHERE task_id = ? AND status NOT IN ('CLOSED', 'REJECTED')
                    """, Integer.class, taskId);
            if (openBugs > 0) blockers.add(openBugs + " 个缺陷未闭环");

            if (needDeliverable(projectId)) {
                int approved = jdbcTemplate.queryForObject("""
                        SELECT COUNT(*) FROM rdm_deliverable
                        WHERE biz_type = 'TASK' AND biz_id = ? AND status = 'APPROVED'
                        """, Integer.class, taskId);
                if (approved == 0) blockers.add("需一件产出物审批通过");
            }

            if (!blockers.isEmpty() && manual.compareTo(LIMITED_CAP) > 0) {
                eff = LIMITED_CAP;
                source = "LIMITED";
                note = String.join("；", blockers) + "，上限 90%";
            } else {
                eff = manual;
                source = "MANUAL";
                note = blockers.isEmpty() ? null : String.join("；", blockers);
            }
        }
        eff = eff.setScale(2, RoundingMode.HALF_UP);
        if (eff.compareTo(BigDecimal.ZERO) < 0) eff = BigDecimal.ZERO;
        if (eff.compareTo(BigDecimal.valueOf(100)) > 0) eff = BigDecimal.valueOf(100);

        String status = nextStatus(str(t.get("status")), eff);
        jdbcTemplate.update("""
                UPDATE rdm_project_task SET progress = ?, progress_source = ?, progress_note = ?, status = ?,
                       actual_end = IF(? = 'DONE' AND actual_end IS NULL, CURDATE(), actual_end)
                WHERE task_id = ?
                """, eff, source, note, status, status, taskId);
    }

    /** 只有生效进度到 100 才算完成；挂起是项目级决策，不跟着进度自动解除 */
    private String nextStatus(String cur, BigDecimal eff) {
        if ("SUSPENDED".equals(cur)) return cur;
        if (eff.compareTo(BigDecimal.valueOf(100)) >= 0) return "DONE";
        if (eff.compareTo(BigDecimal.ZERO) > 0) return "IN_PROGRESS";
        return "NOT_STARTED".equals(cur) ? cur : "IN_PROGRESS";
    }

    /** 项目开关：纯事务性项目（压根没有产出物这回事）可以关掉这条卡控 */
    private boolean needDeliverable(Long projectId) {
        Integer v = jdbcTemplate.queryForObject(
                "SELECT task_done_need_dlv FROM rdm_project WHERE project_id = ?", Integer.class, projectId);
        return v == null || v != 0;
    }

    /** 任务所属项目：附件等子资源按项目口径校验可见性 */
    private Long projectIdOf(Long taskId) {
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT project_id FROM rdm_project_task WHERE task_id = ?", Long.class, taskId);
        if (ids.isEmpty()) throw new BusinessException("任务不存在：" + taskId);
        return ids.get(0);
    }

    private void log(Long projectId, String action, String detail, Long userId) {
        jdbcTemplate.update("INSERT INTO rdm_biz_log (biz_type, biz_id, project_id, log_type, action, content, operator_id) "
                        + "VALUES ('PROJECT',?,?,'OPERATE',?,?,?)",
                projectId, projectId, action, detail, userId);
    }

    private String str(Object v) { return v == null ? null : String.valueOf(v); }

    private Long lng(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        return Long.valueOf(String.valueOf(v));
    }

    private BigDecimal dec(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        try { return new BigDecimal(String.valueOf(v)); } catch (NumberFormatException e) { return null; }
    }
}
