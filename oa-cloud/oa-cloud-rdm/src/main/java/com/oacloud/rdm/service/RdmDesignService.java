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
 * 设计文档：SDLC 第三阶段，也是开源研发工具的集体空白区。
 *
 * <p>设计文档不是"上传一个 Word"，它是可校验的业务对象：</p>
 * <ul>
 *   <li>分类型：架构 / 概要 / 详细 / 接口 / 数据库 / 界面；</li>
 *   <li>有版本：改版留快照，可回溯；</li>
 *   <li>可追溯：与需求用 rdm_trace_link 建立 COVER 关系，需求覆盖率由此计算；</li>
 *   <li>有评审：审批结论来自 rdm_review，而不是人工点状态；</li>
 *   <li>评审通过后自动登记为设计阶段产出物（rdm_deliverable）。</li>
 * </ul>
 *
 * <p>状态机：DRAFT --发起评审--> REVIEWING --评审通过--> APPROVED / 评审不通过--> REJECTED；
 * APPROVED 后正文冻结，要改必须升版本。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmDesignService {

    /** 设计类型（顺序即下拉顺序） */
    private static final List<String> TYPE_ORDER = List.of("ARCH", "HLD", "LLD", "API", "DB", "UI", "OTHER");
    private static final Map<String, String> TYPE_NAME = Map.of(
            "ARCH", "架构设计", "HLD", "概要设计", "LLD", "详细设计",
            "API", "接口设计", "DB", "数据库设计", "UI", "界面设计", "OTHER", "其他");
    /** 已审批：正文冻结 */
    private static final String FROZEN = "APPROVED";

    private static final Map<String, String> STATUS_TEXT = Map.of(
            "DRAFT", "草稿", "REVIEWING", "评审中", "APPROVED", "已审批", "REJECTED", "已驳回", "OBSOLETE", "已作废");
    /** 前端配色用的短码，颜色类名也由后端给，前端不做状态推断 */
    private static final Map<String, String> STATUS_KEY = Map.of(
            "DRAFT", "todo", "REVIEWING", "doing", "APPROVED", "pass", "REJECTED", "block", "OBSOLETE", "skip");
    private static final Map<String, String> CONCLUSION_TEXT = Map.of(
            "PASS", "通过", "PASS_WITH_ISSUE", "带条件通过", "REJECT", "不通过");
    private static final Map<String, String> CONCLUSION_KEY = Map.of(
            "PASS", "pass", "PASS_WITH_ISSUE", "warn", "REJECT", "block");

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmReviewService review;
    private final RdmStageService stages;

    /* ==================== 查询 ==================== */

    /** 设计类型下拉：文案在后端，前端只渲染 */
    public List<Map<String, Object>> types() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String code : TYPE_ORDER) {
            out.add(Map.of("code", code, "name", TYPE_NAME.get(code)));
        }
        return out;
    }

    public Map<String, Object> page(Long userId, Map<String, Object> p) {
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
                SELECT d.*, u.user_realname AS owner_name, p.project_name,
                       (SELECT COUNT(*) FROM rdm_trace_link l
                          WHERE l.source_type = 'REQ' AND l.target_type = 'DESIGN'
                            AND l.target_id = d.design_id) AS req_count,
                       rv.status AS review_status, rv.conclusion AS review_conclusion
                FROM rdm_design d
                LEFT JOIN aoa_user u ON u.user_id = d.owner_id
                LEFT JOIN rdm_project p ON p.project_id = d.project_id
                LEFT JOIN rdm_review rv ON rv.review_id = d.review_id
                WHERE d.project_id IN (""" + ph + ")");

        String type = str(p.get("designType"));
        if (!type.isEmpty()) {
            sql.append(" AND d.design_type = ?");
            args.add(type);
        }
        String status = str(p.get("status"));
        if (!status.isEmpty()) {
            sql.append(" AND d.status = ?");
            args.add(status);
        }
        String keyword = str(p.get("keyword"));
        if (!keyword.isEmpty()) {
            sql.append(" AND (d.title LIKE ? OR d.design_code LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY d.design_id DESC");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            String docStatus = str(r.get("status"));
            r.put("designTypeName", TYPE_NAME.getOrDefault(str(r.get("design_type")), "其他"));
            r.put("statusText", STATUS_TEXT.getOrDefault(docStatus, docStatus));
            r.put("statusKey", STATUS_KEY.getOrDefault(docStatus, "todo"));
            r.put("reviewText", reviewText(r));
            r.put("reviewKey", reviewKey(r));
            // 按钮能不能点，由后端判定，前端只控制显示
            r.put("canEdit", !FROZEN.equals(docStatus));
            r.put("canReview", !FROZEN.equals(docStatus) && !"REVIEWING".equals(docStatus) && !"OBSOLETE".equals(docStatus));
            r.put("canObsolete", FROZEN.equals(docStatus));
            r.put("canRemove", "DRAFT".equals(docStatus) || "REJECTED".equals(docStatus) || "OBSOLETE".equals(docStatus));
        }
        // 分页在内存做：设计文档量级很小，避免再写一条 count SQL
        long size = ((Number) orDefault(p.get("size"), 20)).longValue();
        long current = ((Number) orDefault(p.get("current"), 1)).longValue();
        int total = rows.size();
        int from = (int) Math.min((current - 1) * size, total);
        int to = (int) Math.min(from + size, total);
        return Map.of("rows", rows.subList(from, to), "total", total);
    }

    public Map<String, Object> detail(Long userId, Long designId) {
        Map<String, Object> d = requireDesign(userId, designId);
        Map<String, Object> view = new LinkedHashMap<>(d);
        view.put("designTypeName", TYPE_NAME.getOrDefault(str(d.get("design_type")), "其他"));
        view.put("versions", versionsOf(designId));
        view.put("requirements", linkedReqOf(designId));
        view.put("review", reviewOf(userId, d));
        view.put("canEdit", !FROZEN.equals(str(d.get("status"))));
        view.put("canReview", !"REVIEWING".equals(str(d.get("status"))) && !FROZEN.equals(str(d.get("status"))));
        return view;
    }

    /** 可关联的需求：同项目内尚未被本设计覆盖的需求 */
    public List<Map<String, Object>> linkableRequirements(Long userId, Long designId) {
        Map<String, Object> d = requireDesign(userId, designId);
        return jdbcTemplate.queryForList("""
                SELECT r.requirement_id, r.req_code, r.title, r.status
                FROM rdm_requirement r
                WHERE r.project_id = ? AND NOT EXISTS (
                      SELECT 1 FROM rdm_trace_link l WHERE l.source_type = 'REQ' AND l.source_id = r.requirement_id
                        AND l.target_type = 'DESIGN' AND l.target_id = ?)
                ORDER BY r.req_code, r.requirement_id
                """, num(d, "project_id"), designId);
    }

    /* ==================== 编辑 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public Long create(Long userId, Map<String, Object> p) {
        Long projectId = longOrNull(p.get("projectId"));
        if (projectId == null) throw new BusinessException("请先选择项目");
        scope.requireProject(userId, projectId);
        String title = str(p.get("title"));
        if (title.isEmpty()) throw new BusinessException("请填写设计标题");
        String type = strOrDefault(p.get("designType"), "ARCH");
        if (!TYPE_NAME.containsKey(type)) throw new BusinessException("设计类型非法：" + type);

        Long stageId = stageIdOf(projectId);
        jdbcTemplate.update("""
                INSERT INTO rdm_design (project_id, title, design_type, content, file_id, version, status,
                                        owner_id, stage_id, remark, create_by)
                VALUES (?,?,?,?,?,?,'DRAFT',?,?,?,?)
                """, projectId, title, type, str(p.get("content")), longOrNull(p.get("fileId")),
                strOrDefault(p.get("version"), "V1.0"), longOrNull(p.get("ownerId")), stageId,
                nullIfBlank(str(p.get("remark"))), userId);
        Long id = lastId();
        jdbcTemplate.update("UPDATE rdm_design SET design_code = CONCAT('DES-', LPAD(?, 5, '0')) WHERE design_id = ?",
                id, id);
        return id;
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(Long userId, Long designId, Map<String, Object> p) {
        Map<String, Object> d = requireDesign(userId, designId);
        if (FROZEN.equals(str(d.get("status")))) {
            throw new BusinessException("该设计已审批，正文已冻结；如需修改请先作废并升版本");
        }
        String title = str(p.get("title"));
        if (title.isEmpty()) throw new BusinessException("请填写设计标题");
        String type = strOrDefault(p.get("designType"), str(d.get("design_type")));
        if (!TYPE_NAME.containsKey(type)) throw new BusinessException("设计类型非法：" + type);
        String newVersion = strOrDefault(p.get("version"), str(d.get("version")));
        String oldVersion = str(d.get("version"));

        // 升版本：先把旧内容存快照，保证任何一版都能回溯
        if (!newVersion.equals(oldVersion)) {
            jdbcTemplate.update("""
                    INSERT INTO rdm_design_version (design_id, version, content, file_id, change_note, create_by)
                    VALUES (?,?,?,?,?,?)
                    """, designId, oldVersion, d.get("content"), num(d, "file_id"),
                    nullIfBlank(str(p.get("changeNote"))), userId);
        }
        jdbcTemplate.update("""
                UPDATE rdm_design SET title = ?, design_type = ?, content = ?, file_id = ?, version = ?,
                       owner_id = ?, remark = ?
                WHERE design_id = ?
                """, title, type, str(p.get("content")), longOrNull(p.get("fileId")), newVersion,
                longOrNull(p.get("ownerId")), nullIfBlank(str(p.get("remark"))), designId);
        syncDeliverable(designId);
    }

    /** 作废：撤销审批痕迹，门禁立刻感知 */
    @Transactional(rollbackFor = Exception.class)
    public void obsolete(Long userId, Long designId, String reason) {
        Map<String, Object> d = requireDesign(userId, designId);
        if (str(reason).isEmpty()) throw new BusinessException("作废必须填写原因");
        jdbcTemplate.update("UPDATE rdm_design SET status = 'OBSOLETE', remark = ? WHERE design_id = ?",
                reason, designId);
        jdbcTemplate.update("UPDATE rdm_deliverable SET status = 'REJECTED' WHERE biz_type = 'DESIGN' AND biz_id = ?",
                designId);
        stages.recheck(userId, num(d, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void remove(Long userId, Long designId) {
        Map<String, Object> d = requireDesign(userId, designId);
        // 审批过的设计留着评审证据，不允许直接抹掉
        if (FROZEN.equals(str(d.get("status")))) {
            throw new BusinessException("已审批的设计不能直接删除，请先作废");
        }
        Long projectId = num(d, "project_id");
        // 评审留痕依附于设计对象，设计没了就一并清理，避免留下查不到的孤儿记录
        for (Long reviewId : jdbcTemplate.queryForList(
                "SELECT review_id FROM rdm_review WHERE target_type = 'DESIGN' AND target_id = ?",
                Long.class, designId)) {
            jdbcTemplate.update("DELETE FROM rdm_review_log WHERE review_id = ?", reviewId);
            jdbcTemplate.update("DELETE FROM rdm_review_item WHERE review_id = ?", reviewId);
            jdbcTemplate.update("DELETE FROM rdm_review WHERE review_id = ?", reviewId);
        }
        jdbcTemplate.update("DELETE FROM rdm_design_version WHERE design_id = ?", designId);
        jdbcTemplate.update("DELETE FROM rdm_deliverable WHERE biz_type = 'DESIGN' AND biz_id = ?", designId);
        jdbcTemplate.update("""
                DELETE FROM rdm_trace_link WHERE target_type = 'DESIGN' AND target_id = ?
                """, designId);
        jdbcTemplate.update("DELETE FROM rdm_design WHERE design_id = ?", designId);
        stages.recheck(userId, projectId);
    }

    /* ==================== 需求关联（追溯链） ==================== */

    @Transactional(rollbackFor = Exception.class)
    public void linkRequirement(Long userId, Long designId, Long reqId) {
        Map<String, Object> d = requireDesign(userId, designId);
        Long projectId = num(d, "project_id");
        Integer ok = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_requirement WHERE requirement_id = ? AND project_id = ?",
                Integer.class, reqId, projectId);
        if (ok == null || ok == 0) throw new BusinessException("需求不属于该项目，不能关联");

        jdbcTemplate.update("""
                INSERT IGNORE INTO rdm_trace_link (project_id, source_type, source_id, target_type, target_id, link_type, create_by)
                VALUES (?,'REQ',?,'DESIGN',?,'COVER',?)
                """, projectId, reqId, designId, userId);
        stages.recheck(userId, projectId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void unlinkRequirement(Long userId, Long designId, Long reqId) {
        Map<String, Object> d = requireDesign(userId, designId);
        Long projectId = num(d, "project_id");
        jdbcTemplate.update("""
                DELETE FROM rdm_trace_link WHERE project_id = ? AND source_type = 'REQ' AND source_id = ?
                  AND target_type = 'DESIGN' AND target_id = ?
                """, projectId, reqId, designId);
        stages.recheck(userId, projectId);
    }

    /* ==================== 评审 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public Long startReview(Long userId, Long designId, Map<String, Object> p) {
        Map<String, Object> d = requireDesign(userId, designId);
        String status = str(d.get("status"));
        if ("REVIEWING".equals(status)) throw new BusinessException("该设计正在评审中，请先结束上一轮评审");
        if (FROZEN.equals(status)) throw new BusinessException("该设计已审批，无需再评审");

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("reviewType", "DESIGN");
        params.put("targetType", "DESIGN");
        params.put("targetId", designId);
        params.put("title", d.get("title") + " 设计评审");
        params.put("reviewerIds", str(p.get("reviewerIds")));
        Long reviewId = review.create(userId, num(d, "project_id"), params);
        jdbcTemplate.update("UPDATE rdm_design SET status = 'REVIEWING', review_id = ? WHERE design_id = ?",
                reviewId, designId);
        return reviewId;
    }

    /* ==================== 内部工具 ==================== */

    private Map<String, Object> requireDesign(Long userId, Long designId) {
        Map<String, Object> d;
        try {
            d = jdbcTemplate.queryForMap("SELECT * FROM rdm_design WHERE design_id = ?", designId);
        } catch (Exception e) {
            throw new BusinessException("设计文档不存在：" + designId);
        }
        scope.requireProject(userId, num(d, "project_id"));
        return d;
    }

    private List<Map<String, Object>> versionsOf(Long designId) {
        return jdbcTemplate.queryForList("""
                SELECT v.*, u.user_realname AS create_name
                FROM rdm_design_version v LEFT JOIN aoa_user u ON u.user_id = v.create_by
                WHERE v.design_id = ? ORDER BY v.version_id DESC
                """, designId);
    }

    private List<Map<String, Object>> linkedReqOf(Long designId) {
        return jdbcTemplate.queryForList("""
                SELECT r.requirement_id, r.req_code, r.title, r.status
                FROM rdm_trace_link l JOIN rdm_requirement r ON r.requirement_id = l.source_id
                WHERE l.source_type = 'REQ' AND l.target_type = 'DESIGN' AND l.target_id = ?
                ORDER BY r.req_code, r.requirement_id
                """, designId);
    }

    private Map<String, Object> reviewOf(Long userId, Map<String, Object> d) {
        Long reviewId = num(d, "review_id");
        if (reviewId == null) return Map.of();
        try {
            return review.detail(userId, reviewId);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Long stageIdOf(Long projectId) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT stage_id FROM rdm_stage WHERE project_id = ? AND stage_code = 'DESIGN'",
                    Long.class, projectId);
        } catch (Exception e) {
            return null;
        }
    }

    private String reviewText(Map<String, Object> r) {
        String st = str(r.get("review_status"));
        if (st.isEmpty()) return "未评审";
        if (!"CLOSED".equals(st)) return "评审中";
        return CONCLUSION_TEXT.getOrDefault(str(r.get("review_conclusion")), "已评审");
    }

    private String reviewKey(Map<String, Object> r) {
        String st = str(r.get("review_status"));
        if (st.isEmpty()) return "todo";
        if (!"CLOSED".equals(st)) return "doing";
        return CONCLUSION_KEY.getOrDefault(str(r.get("review_conclusion")), "todo");
    }

    /** 标题/附件变更后同步产出物，避免产出物与文档脱节 */
    private void syncDeliverable(Long designId) {
        Map<String, Object> d;
        try {
            d = jdbcTemplate.queryForMap("SELECT * FROM rdm_design WHERE design_id = ?", designId);
        } catch (Exception e) {
            return;
        }
        jdbcTemplate.update("""
                UPDATE rdm_deliverable SET name = ?, file_id = ? WHERE biz_type = 'DESIGN' AND biz_id = ?
                """, d.get("title"), num(d, "file_id"), designId);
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
