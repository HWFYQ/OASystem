package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 运维闭环：故障 / 工单 / 告警。
 *
 * <p>这三样是 SDLC 最后一段的日常。过去系统只管"上线了"，上线之后出了事没人管、没人记、
 * 也没人复盘。这里补上的规矩：</p>
 * <ul>
 *   <li>故障四步走：登记 → 缓解 → 恢复 → 闭环，<b>已恢复不算完</b>，
 *       没写根因与解决方案不允许闭环——恢复了不写根因，下次照样踩；</li>
 *   <li>工单要有人接、有始有终，未闭环的工单会卡住部署运维阶段的门禁；</li>
 *   <li>告警必须有人认领，不能只是响过——没人认领的严重告警会在门禁里露出来；</li>
 *   <li>告警可以一键转工单，让"响过"变成"有人处理"。</li>
 * </ul>
 *
 * <p>展示文案与可操作判定全部由后端算，前端只负责渲染。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmOpsService {

    private static final Map<String, String> LEVEL_TEXT =
            Map.of("P0", "P0 致命", "P1", "P1 严重", "P2", "P2 一般", "P3", "P3 轻微");
    private static final Map<String, String> LEVEL_KEY =
            Map.of("P0", "block", "P1", "block", "P2", "warn", "P3", "todo");
    private static final Map<String, String> INC_STATUS_TEXT =
            Map.of("OPEN", "待处理", "MITIGATED", "已缓解", "RESOLVED", "已恢复", "CLOSED", "已闭环");
    private static final Map<String, String> INC_STATUS_KEY =
            Map.of("OPEN", "block", "MITIGATED", "doing", "RESOLVED", "warn", "CLOSED", "pass");
    private static final Map<String, String> TK_STATUS_TEXT =
            Map.of("OPEN", "待处理", "PROCESSING", "处理中", "RESOLVED", "已解决", "CLOSED", "已闭环");
    private static final Map<String, String> TK_STATUS_KEY =
            Map.of("OPEN", "block", "PROCESSING", "doing", "RESOLVED", "warn", "CLOSED", "pass");
    private static final Map<String, String> TK_TYPE_TEXT =
            Map.of("INCIDENT", "故障", "CHANGE", "变更", "PROBLEM", "问题", "REQUEST", "服务请求");
    private static final Map<String, String> AL_LEVEL_TEXT =
            Map.of("CRITICAL", "紧急", "MAJOR", "重要", "MINOR", "次要", "INFO", "提示");
    private static final Map<String, String> AL_LEVEL_KEY =
            Map.of("CRITICAL", "block", "MAJOR", "warn", "MINOR", "doing", "INFO", "todo");
    private static final Map<String, String> AL_STATUS_TEXT =
            Map.of("FIRING", "触发中", "ACKED", "已认领", "RESOLVED", "已恢复");
    private static final Map<String, String> AL_STATUS_KEY =
            Map.of("FIRING", "block", "ACKED", "doing", "RESOLVED", "pass");

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmStageService stages;

    /* ==================== 故障 ==================== */

    public Map<String, Object> incidentPage(Long userId, Map<String, Object> p) {
        Set<Long> ids = visibleIds(userId, p);
        if (ids.isEmpty()) return Map.of("rows", List.of(), "total", 0);
        List<Object> args = new ArrayList<>(ids);
        String ph = String.join(",", Collections.nCopies(ids.size(), "?"));
        StringBuilder sql = new StringBuilder("""
                SELECT i.*, p.project_name, e.env_name, r.version_no,
                       u.user_realname AS owner_name,
                       rv.status AS review_status, rv.conclusion AS review_conclusion
                FROM rdm_incident i
                LEFT JOIN rdm_project p ON p.project_id = i.project_id
                LEFT JOIN rdm_env e ON e.env_id = i.env_id
                LEFT JOIN rdm_release r ON r.release_id = i.release_id
                LEFT JOIN aoa_user u ON u.user_id = i.owner_id
                LEFT JOIN rdm_review rv ON rv.review_id = i.review_id
                WHERE i.project_id IN (""" + ph + ")");
        String status = str(p.get("status"));
        if (!status.isEmpty()) { sql.append(" AND i.status = ?"); args.add(status); }
        String level = str(p.get("level"));
        if (!level.isEmpty()) { sql.append(" AND i.level = ?"); args.add(level); }
        String keyword = str(p.get("keyword"));
        if (!keyword.isEmpty()) {
            sql.append(" AND (i.title LIKE ? OR i.incident_no LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY FIELD(i.status, 'OPEN', 'MITIGATED', 'RESOLVED', 'CLOSED'), i.incident_id DESC");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            String st = str(r.get("status"));
            r.put("levelText", LEVEL_TEXT.getOrDefault(str(r.get("level")), ""));
            r.put("levelKey", LEVEL_KEY.getOrDefault(str(r.get("level")), "todo"));
            r.put("statusText", INC_STATUS_TEXT.getOrDefault(st, st));
            r.put("statusKey", INC_STATUS_KEY.getOrDefault(st, "todo"));
            r.put("durationText", fmtDuration(((Number) r.getOrDefault("duration_min", 0)).intValue()));
            r.put("canMitigate", "OPEN".equals(st));
            r.put("canRecover", "OPEN".equals(st) || "MITIGATED".equals(st));
            r.put("canClose", "RESOLVED".equals(st) || "MITIGATED".equals(st));
            r.put("canRemove", !"CLOSED".equals(st));
        }
        return paged(rows, p);
    }

    public Map<String, Object> incidentDetail(Long userId, Long id) {
        Map<String, Object> i = requireIncident(userId, id);
        Map<String, Object> view = new LinkedHashMap<>(i);
        view.put("tickets", jdbcTemplate.queryForList("""
                SELECT t.ticket_id, t.ticket_no, t.title, t.status, t.ticket_type
                FROM rdm_ops_ticket t WHERE t.incident_id = ? ORDER BY t.ticket_id DESC
                """, id));
        view.put("review", reviewOf(userId, i));
        return view;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long incidentCreate(Long userId, Map<String, Object> p) {
        Long projectId = longOrNull(p.get("projectId"));
        if (projectId == null) throw new BusinessException("请先选择项目");
        scope.requireProject(userId, projectId);
        String title = str(p.get("title"));
        if (title.isEmpty()) throw new BusinessException("请填写故障标题");
        jdbcTemplate.update("""
                INSERT INTO rdm_incident (project_id, title, level, status, env_id, release_id,
                                          find_at, impact, owner_id, create_by)
                VALUES (?,?,?,'OPEN',?,?,NOW(),?,?,?)
                """, projectId, title, strOrDefault(p.get("level"), "P2"),
                longOrNull(p.get("envId")), longOrNull(p.get("releaseId")),
                nullIfBlank(str(p.get("impact"))), longOrNull(p.get("ownerId")), userId);
        Long id = lastId();
        jdbcTemplate.update("UPDATE rdm_incident SET incident_no = CONCAT('INC-', LPAD(?, 5, '0')) WHERE incident_id = ?",
                id, id);
        stages.recheck(userId, projectId);
        return id;
    }

    @Transactional(rollbackFor = Exception.class)
    public void incidentUpdate(Long userId, Long id, Map<String, Object> p) {
        Map<String, Object> i = requireIncident(userId, id);
        if ("CLOSED".equals(str(i.get("status")))) throw new BusinessException("已闭环的故障不能再修改");
        jdbcTemplate.update("""
                UPDATE rdm_incident SET title = IFNULL(?, title), level = IFNULL(?, level),
                       env_id = IFNULL(?, env_id), release_id = IFNULL(?, release_id),
                       impact = IFNULL(?, impact), owner_id = IFNULL(?, owner_id)
                WHERE incident_id = ?
                """, nullIfBlank(str(p.get("title"))), nullIfBlank(str(p.get("level"))),
                longOrNull(p.get("envId")), longOrNull(p.get("releaseId")),
                nullIfBlank(str(p.get("impact"))), longOrNull(p.get("ownerId")), id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void incidentMitigate(Long userId, Long id, String note) {
        Map<String, Object> i = requireIncident(userId, id);
        if (!"OPEN".equals(str(i.get("status")))) throw new BusinessException("只有待处理的故障才能标记已缓解");
        jdbcTemplate.update("""
                UPDATE rdm_incident SET status = 'MITIGATED',
                       solution = CONCAT(IFNULL(solution, ''), IF(IFNULL(solution,'')='','','\n'), '[缓解] ', ?)
                WHERE incident_id = ?
                """, str(note), id);
        stages.recheck(userId, num(i, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void incidentRecover(Long userId, Long id, String note) {
        Map<String, Object> i = requireIncident(userId, id);
        String st = str(i.get("status"));
        if (!"OPEN".equals(st) && !"MITIGATED".equals(st)) throw new BusinessException("该故障不在处理中，不能标记恢复");
        jdbcTemplate.update("""
                UPDATE rdm_incident SET status = 'RESOLVED', recover_at = NOW(),
                       duration_min = TIMESTAMPDIFF(MINUTE, IFNULL(find_at, create_time), NOW()),
                       solution = CONCAT(IFNULL(solution, ''), IF(IFNULL(solution,'')='','','\n'), '[恢复] ', ?)
                WHERE incident_id = ?
                """, str(note), id);
        stages.recheck(userId, num(i, "project_id"));
    }

    /**
     * 闭环：必须写清根因与解决方案。
     * 恢复了就当没事，下次照踩——这条规矩就是不让这么干。
     */
    @Transactional(rollbackFor = Exception.class)
    public void incidentClose(Long userId, Long id, Map<String, Object> p) {
        Map<String, Object> i = requireIncident(userId, id);
        String st = str(i.get("status"));
        if (!"RESOLVED".equals(st) && !"MITIGATED".equals(st)) throw new BusinessException("请先标记恢复再闭环");
        String cause = str(p.get("rootCause"));
        String solution = str(p.get("solution"));
        if (cause.isEmpty()) throw new BusinessException("闭环前必须填写根因分析");
        if (solution.isEmpty()) throw new BusinessException("闭环前必须填写解决方案");
        jdbcTemplate.update("""
                UPDATE rdm_incident SET status = 'CLOSED', close_at = NOW(), root_cause = ?,
                       solution = CONCAT(IFNULL(solution, ''), IF(IFNULL(solution,'')='','','\n'), ?)
                WHERE incident_id = ?
                """, cause, solution, id);
        stages.recheck(userId, num(i, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void incidentRemove(Long userId, Long id) {
        Map<String, Object> i = requireIncident(userId, id);
        if ("CLOSED".equals(str(i.get("status")))) throw new BusinessException("已闭环的故障不允许删除，留着是复盘材料");
        Long projectId = num(i, "project_id");
        jdbcTemplate.update("UPDATE rdm_ops_ticket SET incident_id = NULL WHERE incident_id = ?", id);
        jdbcTemplate.update("DELETE FROM rdm_incident WHERE incident_id = ?", id);
        stages.recheck(userId, projectId);
    }

    /* ==================== 运维工单 ==================== */

    public Map<String, Object> ticketPage(Long userId, Map<String, Object> p) {
        Set<Long> ids = visibleIds(userId, p);
        if (ids.isEmpty()) return Map.of("rows", List.of(), "total", 0);
        List<Object> args = new ArrayList<>(ids);
        String ph = String.join(",", Collections.nCopies(ids.size(), "?"));
        StringBuilder sql = new StringBuilder("""
                SELECT t.*, p.project_name, h.user_realname AS handler_name, b.user_realname AS raise_name,
                       i.incident_no, i.title AS incident_title
                FROM rdm_ops_ticket t
                LEFT JOIN rdm_project p ON p.project_id = t.project_id
                LEFT JOIN aoa_user h ON h.user_id = t.handler_id
                LEFT JOIN aoa_user b ON b.user_id = t.raise_id
                LEFT JOIN rdm_incident i ON i.incident_id = t.incident_id
                WHERE t.project_id IN (""" + ph + ")");
        String status = str(p.get("status"));
        if (!status.isEmpty()) { sql.append(" AND t.status = ?"); args.add(status); }
        String type = str(p.get("ticketType"));
        if (!type.isEmpty()) { sql.append(" AND t.ticket_type = ?"); args.add(type); }
        String keyword = str(p.get("keyword"));
        if (!keyword.isEmpty()) {
            sql.append(" AND (t.title LIKE ? OR t.ticket_no LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY FIELD(t.status, 'OPEN', 'PROCESSING', 'RESOLVED', 'CLOSED'), t.ticket_id DESC");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            String st = str(r.get("status"));
            r.put("statusText", TK_STATUS_TEXT.getOrDefault(st, st));
            r.put("statusKey", TK_STATUS_KEY.getOrDefault(st, "todo"));
            r.put("ticketTypeText", TK_TYPE_TEXT.getOrDefault(str(r.get("ticket_type")), "工单"));
            r.put("priorityText", LEVEL_TEXT.getOrDefault(str(r.get("priority")), ""));
            r.put("priorityKey", LEVEL_KEY.getOrDefault(str(r.get("priority")), "todo"));
            r.put("canStart", "OPEN".equals(st));
            r.put("canResolve", "OPEN".equals(st) || "PROCESSING".equals(st));
            r.put("canClose", "RESOLVED".equals(st));
            r.put("canRemove", !"CLOSED".equals(st));
        }
        return paged(rows, p);
    }

    public Map<String, Object> ticketDetail(Long userId, Long id) {
        Map<String, Object> t = requireTicket(userId, id);
        Map<String, Object> view = new LinkedHashMap<>(t);
        view.put("incident", jdbcTemplate.queryForList("""
                SELECT incident_id, incident_no, title, level, status
                FROM rdm_incident WHERE incident_id = ?
                """, num(t, "incident_id")));
        return view;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long ticketCreate(Long userId, Map<String, Object> p) {
        Long projectId = longOrNull(p.get("projectId"));
        if (projectId == null) throw new BusinessException("请先选择项目");
        scope.requireProject(userId, projectId);
        String title = str(p.get("title"));
        if (title.isEmpty()) throw new BusinessException("请填写工单标题");
        jdbcTemplate.update("""
                INSERT INTO rdm_ops_ticket (project_id, ticket_type, title, description, priority, status,
                                            source, raise_id, handler_id, incident_id, alert_id, due_date)
                VALUES (?,?,?,?,?,'OPEN',?,?,?,?,?,?)
                """, projectId, strOrDefault(p.get("ticketType"), "REQUEST"), title,
                nullIfBlank(str(p.get("description"))), strOrDefault(p.get("priority"), "P2"),
                strOrDefault(p.get("source"), "MANUAL"),
                longOrNull(p.get("raiseId")), longOrNull(p.get("handlerId")),
                longOrNull(p.get("incidentId")), longOrNull(p.get("alertId")),
                nullIfBlank(str(p.get("dueDate"))));
        Long id = lastId();
        jdbcTemplate.update("UPDATE rdm_ops_ticket SET ticket_no = CONCAT('OPS-', LPAD(?, 5, '0')) WHERE ticket_id = ?",
                id, id);
        stages.recheck(userId, projectId);
        return id;
    }

    @Transactional(rollbackFor = Exception.class)
    public void ticketUpdate(Long userId, Long id, Map<String, Object> p) {
        Map<String, Object> t = requireTicket(userId, id);
        if ("CLOSED".equals(str(t.get("status")))) throw new BusinessException("已闭环的工单不能再修改");
        jdbcTemplate.update("""
                UPDATE rdm_ops_ticket SET title = IFNULL(?, title), description = IFNULL(?, description),
                       ticket_type = IFNULL(?, ticket_type), priority = IFNULL(?, priority),
                       handler_id = IFNULL(?, handler_id), incident_id = IFNULL(?, incident_id),
                       due_date = IFNULL(?, due_date)
                WHERE ticket_id = ?
                """, nullIfBlank(str(p.get("title"))), nullIfBlank(str(p.get("description"))),
                nullIfBlank(str(p.get("ticketType"))), nullIfBlank(str(p.get("priority"))),
                longOrNull(p.get("handlerId")), longOrNull(p.get("incidentId")),
                nullIfBlank(str(p.get("dueDate"))), id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void ticketStart(Long userId, Long id) {
        Map<String, Object> t = requireTicket(userId, id);
        if (!"OPEN".equals(str(t.get("status")))) throw new BusinessException("只有待处理的工单才能开始处理");
        jdbcTemplate.update("UPDATE rdm_ops_ticket SET status = 'PROCESSING', handler_id = IFNULL(handler_id, ?) WHERE ticket_id = ?",
                userId, id);
    }

    @Transactional(rollbackFor = Exception.class)
    public void ticketResolve(Long userId, Long id, String note) {
        Map<String, Object> t = requireTicket(userId, id);
        String st = str(t.get("status"));
        if (!"OPEN".equals(st) && !"PROCESSING".equals(st)) throw new BusinessException("该工单不在处理中");
        jdbcTemplate.update("""
                UPDATE rdm_ops_ticket SET status = 'RESOLVED', resolve_at = NOW(),
                       handle_note = CONCAT(IFNULL(handle_note, ''), IF(IFNULL(handle_note,'')='','','\n'), ?)
                WHERE ticket_id = ?
                """, str(note), id);
        stages.recheck(userId, num(t, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void ticketClose(Long userId, Long id) {
        Map<String, Object> t = requireTicket(userId, id);
        if (!"RESOLVED".equals(str(t.get("status")))) throw new BusinessException("工单未解决，不能闭环");
        jdbcTemplate.update("UPDATE rdm_ops_ticket SET status = 'CLOSED', close_at = NOW() WHERE ticket_id = ?", id);
        stages.recheck(userId, num(t, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void ticketRemove(Long userId, Long id) {
        Map<String, Object> t = requireTicket(userId, id);
        if ("CLOSED".equals(str(t.get("status")))) throw new BusinessException("已闭环的工单不允许删除");
        Long projectId = num(t, "project_id");
        jdbcTemplate.update("UPDATE rdm_alert SET ticket_id = NULL WHERE ticket_id = ?", id);
        jdbcTemplate.update("DELETE FROM rdm_ops_ticket WHERE ticket_id = ?", id);
        stages.recheck(userId, projectId);
    }

    /** 告警转工单：让"响过"变成"有人处理" */
    @Transactional(rollbackFor = Exception.class)
    public Long ticketFromAlert(Long userId, Long alertId, Map<String, Object> p) {
        Map<String, Object> a = requireAlert(userId, alertId);
        Long projectId = num(a, "project_id");
        if (projectId == null) throw new BusinessException("该告警未识别到项目，请先补项目再转工单");
        String title = str(p.get("title"));
        if (title.isEmpty()) title = "告警：" + str(a.get("title"));
        jdbcTemplate.update("""
                INSERT INTO rdm_ops_ticket (project_id, ticket_type, title, description, priority, status,
                                            source, raise_id, handler_id, alert_id)
                VALUES (?,'INCIDENT',?,?,?,'OPEN','ALERT',?,?,?)
                """, projectId, title, str(a.get("content")),
                mapAlertLevelToPriority(str(a.get("level"))), userId, longOrNull(p.get("handlerId")), alertId);
        Long id = lastId();
        jdbcTemplate.update("UPDATE rdm_ops_ticket SET ticket_no = CONCAT('OPS-', LPAD(?, 5, '0')) WHERE ticket_id = ?",
                id, id);
        jdbcTemplate.update("UPDATE rdm_alert SET ticket_id = ?, status = 'ACKED', ack_by = ?, ack_at = NOW() WHERE alert_id = ?",
                id, userId, alertId);
        stages.recheck(userId, projectId);
        return id;
    }

    /* ==================== 告警 ==================== */

    public Map<String, Object> alertPage(Long userId, Map<String, Object> p) {
        Set<Long> visible = scope.visibleProjectIds(userId);
        if (visible.isEmpty()) return Map.of("rows", List.of(), "total", 0);
        Set<Long> ids = visible;
        Long projectId = longOrNull(p.get("projectId"));
        if (projectId != null) {
            if (!visible.contains(projectId)) throw new BusinessException("无权访问该项目：" + projectId);
            ids = Set.of(projectId);
        }
        List<Object> args = new ArrayList<>(ids);
        String ph = String.join(",", Collections.nCopies(ids.size(), "?"));
        StringBuilder sql = new StringBuilder("""
                SELECT a.*, p.project_name, u.user_realname AS ack_name
                FROM rdm_alert a
                LEFT JOIN rdm_project p ON p.project_id = a.project_id
                LEFT JOIN aoa_user u ON u.user_id = a.ack_by
                WHERE a.project_id IS NULL OR a.project_id IN (""" + ph + ")");
        String status = str(p.get("status"));
        if (!status.isEmpty()) { sql.append(" AND a.status = ?"); args.add(status); }
        sql.append(" ORDER BY FIELD(a.status, 'FIRING', 'ACKED', 'RESOLVED'), a.alert_id DESC");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            String st = str(r.get("status"));
            r.put("levelText", AL_LEVEL_TEXT.getOrDefault(str(r.get("level")), ""));
            r.put("levelKey", AL_LEVEL_KEY.getOrDefault(str(r.get("level")), "todo"));
            r.put("statusText", AL_STATUS_TEXT.getOrDefault(st, st));
            r.put("statusKey", AL_STATUS_KEY.getOrDefault(st, "todo"));
            r.put("canAck", "FIRING".equals(st));
            r.put("canResolve", "FIRING".equals(st) || "ACKED".equals(st));
            r.put("canToTicket", "FIRING".equals(st) && num(r, "ticket_id") == null
                    && num(r, "project_id") != null);
        }
        return paged(rows, p);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long alertCreate(Long userId, Map<String, Object> p) {
        Long projectId = longOrNull(p.get("projectId"));
        if (projectId != null) scope.requireProject(userId, projectId);
        String title = str(p.get("title"));
        if (title.isEmpty()) throw new BusinessException("请填写告警标题");
        jdbcTemplate.update("""
                INSERT INTO rdm_alert (project_id, source, alert_key, level, title, content, status, fire_at)
                VALUES (?,?,?,?,?,?,'FIRING',NOW())
                """, projectId, strOrDefault(p.get("source"), "MANUAL"),
                nullIfBlank(str(p.get("alertKey"))), strOrDefault(p.get("level"), "MAJOR"),
                title, nullIfBlank(str(p.get("content"))));
        Long id = lastId();
        jdbcTemplate.update("UPDATE rdm_alert SET alert_no = CONCAT('ALR-', LPAD(?, 5, '0')) WHERE alert_id = ?",
                id, id);
        if (projectId != null) stages.recheck(userId, projectId);
        return id;
    }

    @Transactional(rollbackFor = Exception.class)
    public void alertAck(Long userId, Long id) {
        Map<String, Object> a = requireAlert(userId, id);
        if (!"FIRING".equals(str(a.get("status")))) throw new BusinessException("该告警已被认领或已恢复");
        jdbcTemplate.update("UPDATE rdm_alert SET status = 'ACKED', ack_by = ?, ack_at = NOW() WHERE alert_id = ?",
                userId, id);
        if (num(a, "project_id") != null) stages.recheck(userId, num(a, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void alertResolve(Long userId, Long id) {
        Map<String, Object> a = requireAlert(userId, id);
        if ("RESOLVED".equals(str(a.get("status")))) throw new BusinessException("该告警已恢复");
        jdbcTemplate.update("UPDATE rdm_alert SET status = 'RESOLVED', resolve_at = NOW() WHERE alert_id = ?", id);
        if (num(a, "project_id") != null) stages.recheck(userId, num(a, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void alertRemove(Long userId, Long id) {
        Map<String, Object> a = requireAlert(userId, id);
        if ("FIRING".equals(str(a.get("status")))) throw new BusinessException("告警还在响，先认领再删除");
        jdbcTemplate.update("UPDATE rdm_ops_ticket SET alert_id = NULL WHERE alert_id = ?", id);
        jdbcTemplate.update("DELETE FROM rdm_alert WHERE alert_id = ?", id);
        if (num(a, "project_id") != null) stages.recheck(userId, num(a, "project_id"));
    }

    /* ==================== 内部工具 ==================== */

    private Set<Long> visibleIds(Long userId, Map<String, Object> p) {
        Set<Long> visible = scope.visibleProjectIds(userId);
        if (visible.isEmpty()) return Set.of();
        Long projectId = longOrNull(p.get("projectId"));
        if (projectId == null) return visible;
        if (!visible.contains(projectId)) throw new BusinessException("无权访问该项目：" + projectId);
        return Set.of(projectId);
    }

    private Map<String, Object> requireIncident(Long userId, Long id) {
        Map<String, Object> m;
        try {
            m = jdbcTemplate.queryForMap("SELECT * FROM rdm_incident WHERE incident_id = ?", id);
        } catch (Exception e) {
            throw new BusinessException("故障记录不存在：" + id);
        }
        scope.requireProject(userId, num(m, "project_id"));
        return m;
    }

    private Map<String, Object> requireTicket(Long userId, Long id) {
        Map<String, Object> m;
        try {
            m = jdbcTemplate.queryForMap("SELECT * FROM rdm_ops_ticket WHERE ticket_id = ?", id);
        } catch (Exception e) {
            throw new BusinessException("工单不存在：" + id);
        }
        scope.requireProject(userId, num(m, "project_id"));
        return m;
    }

    private Map<String, Object> requireAlert(Long userId, Long id) {
        Map<String, Object> m;
        try {
            m = jdbcTemplate.queryForMap("SELECT * FROM rdm_alert WHERE alert_id = ?", id);
        } catch (Exception e) {
            throw new BusinessException("告警不存在：" + id);
        }
        // 告警可能还没认到项目，此时不做项目权限校验，别把外部推来的告警挡在门外
        Long projectId = num(m, "project_id");
        if (projectId != null) scope.requireProject(userId, projectId);
        return m;
    }

    private Map<String, Object> reviewOf(Long userId, Map<String, Object> row) {
        Long reviewId = num(row, "review_id");
        if (reviewId == null) return Map.of();
        try {
            return jdbcTemplate.queryForMap(
                    "SELECT review_id, round, status, conclusion FROM rdm_review WHERE review_id = ?", reviewId);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Map<String, Object> paged(List<Map<String, Object>> rows, Map<String, Object> p) {
        long size = ((Number) orDefault(p.get("size"), 20)).longValue();
        long current = ((Number) orDefault(p.get("current"), 1)).longValue();
        int total = rows.size();
        int from = (int) Math.min((current - 1) * size, total);
        int to = (int) Math.min(from + size, total);
        return Map.of("rows", rows.subList(from, to), "total", total);
    }

    private String fmtDuration(int minutes) {
        if (minutes <= 0) return "-";
        if (minutes < 60) return minutes + " 分钟";
        return (minutes / 60) + " 小时 " + (minutes % 60) + " 分";
    }

    private String mapAlertLevelToPriority(String level) {
        return switch (level) {
            case "CRITICAL" -> "P0";
            case "MAJOR" -> "P1";
            case "MINOR" -> "P2";
            default -> "P3";
        };
    }

    private Long lastId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private static Long num(Map<String, Object> row, String key) {
        Object v = row.get(key);
        return v == null ? null : ((Number) v).longValue();
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static String strOrDefault(Object v, String def) {
        String s = str(v);
        return s.isEmpty() ? def : s;
    }

    private static Long longOrNull(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        try {
            return ((Number) v).longValue();
        } catch (Exception e) {
            return null;
        }
    }

    private static Object orDefault(Object v, Object def) {
        return v == null || String.valueOf(v).isBlank() ? def : v;
    }

    private static String nullIfBlank(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
