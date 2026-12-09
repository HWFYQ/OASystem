package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 统一评审引擎：设计 / 需求 / 用例 / 发布 / 结项 共用。
 *
 * <p>核心规则（这一条不遵守，评审就退化成会签）：</p>
 * <ul>
 *   <li><b>结论由问题项驱动</b>：severity=BLOCKER 的问题项必须全部 CLOSED/WAVED，才允许结束评审；</li>
 *   <li><b>结论由系统判定</b>：还有非阻塞项没闭环时，用户选"通过"也会被自动记为"带条件通过"，
 *       不允许把遗留问题标成干净通过；</li>
 *   <li><b>每一步留痕</b>：创建/提问题/处理/关闭/豁免/结论全部进 rdm_review_log。</li>
 * </ul>
 *
 * <p>评审结束后按 review_type 联动业务对象（目前接入 DESIGN，后续接 REQ/CASE/RELEASE 时在此扩展）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmReviewService {

    /** 严重程度；BLOCKER 才卡结论，其余不卡但影响结论口径 */
    private static final Set<String> SEVERITIES = Set.of("BLOCKER", "MAJOR", "MINOR", "SUGGEST");
    /** 未闭环：提出后还没被确认关闭（豁免也算闭环，但要有理由） */
    private static final String UNCLOSED = "OPEN','RESOLVED";

    private static final Map<String, String> ITEM_STATUS_TEXT =
            Map.of("OPEN", "待处理", "RESOLVED", "已处理", "CLOSED", "已关闭", "WAVED", "已豁免");
    private static final Map<String, String> ITEM_STATUS_KEY =
            Map.of("OPEN", "block", "RESOLVED", "doing", "CLOSED", "pass", "WAVED", "skip");
    private static final Map<String, String> SEVERITY_TEXT =
            Map.of("BLOCKER", "阻塞", "MAJOR", "重要", "MINOR", "一般", "SUGGEST", "建议");
    private static final Map<String, String> SEVERITY_KEY =
            Map.of("BLOCKER", "block", "MAJOR", "warn", "MINOR", "doing", "SUGGEST", "todo");
    private static final Map<String, String> CONCLUSION_TEXT =
            Map.of("PASS", "通过", "PASS_WITH_ISSUE", "带条件通过", "REJECT", "不通过");
    private static final Map<String, String> CONCLUSION_KEY =
            Map.of("PASS", "pass", "PASS_WITH_ISSUE", "warn", "REJECT", "block");

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmStageService stages;

    /* ==================== 查询 ==================== */

    public Map<String, Object> detail(Long userId, Long reviewId) {
        Map<String, Object> review = requireReview(userId, reviewId);
        Map<String, Object> view = new LinkedHashMap<>(review);
        Map<String, Object> stats = statsOf(reviewId);
        boolean open = "OPEN".equals(review.get("status"));
        view.put("items", itemsOf(reviewId));
        view.put("logs", logsOf(reviewId));
        view.put("stats", stats);
        view.put("conclusionText", CONCLUSION_TEXT.getOrDefault(str(review.get("conclusion")), ""));
        view.put("conclusionKey", CONCLUSION_KEY.getOrDefault(str(review.get("conclusion")), "todo"));
        // 能不能提问题、能不能结束评审，都由后端说了算
        view.put("canAddItem", open);
        view.put("canConclude", open && ((Number) stats.get("openBlocker")).intValue() == 0);
        return view;
    }

    /** 某个业务对象上的全部评审轮次 */
    public List<Map<String, Object>> listByTarget(Long userId, String targetType, Long targetId) {
        Long projectId = projectIdOf(targetType, targetId);
        scope.requireProject(userId, projectId);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT r.*, (SELECT COUNT(*) FROM rdm_review_item i WHERE i.review_id = r.review_id) AS item_count
                FROM rdm_review r
                WHERE r.target_type = ? AND r.target_id = ?
                ORDER BY r.round DESC, r.review_id DESC
                """, targetType, targetId);
        for (Map<String, Object> r : rows) {
            String c = str(r.get("conclusion"));
            r.put("conclusionText", CONCLUSION_TEXT.getOrDefault(c, ""));
            r.put("conclusionKey", CONCLUSION_KEY.getOrDefault(c, "todo"));
            r.put("statusText", "CLOSED".equals(str(r.get("status"))) ? "已结束" : "评审中");
        }
        return rows;
    }

    private List<Map<String, Object>> itemsOf(Long reviewId) {
        List<Map<String, Object>> items = jdbcTemplate.queryForList("""
                SELECT i.*, b.user_realname AS raise_name, h.user_realname AS handler_name
                FROM rdm_review_item i
                LEFT JOIN aoa_user b ON b.user_id = i.raise_by
                LEFT JOIN aoa_user h ON h.user_id = i.handler_id
                WHERE i.review_id = ?
                ORDER BY FIELD(i.severity, 'BLOCKER', 'MAJOR', 'MINOR', 'SUGGEST'), i.item_id
                """, reviewId);
        for (Map<String, Object> it : items) {
            String status = str(it.get("status"));
            String severity = str(it.get("severity"));
            it.put("statusText", ITEM_STATUS_TEXT.getOrDefault(status, status));
            it.put("statusKey", ITEM_STATUS_KEY.getOrDefault(status, "todo"));
            it.put("severityText", SEVERITY_TEXT.getOrDefault(severity, severity));
            it.put("severityKey", SEVERITY_KEY.getOrDefault(severity, "todo"));
            it.put("canResolve", "OPEN".equals(status));
            it.put("canClose", "RESOLVED".equals(status));
            it.put("canWave", "OPEN".equals(status) || "RESOLVED".equals(status));
        }
        return items;
    }

    private List<Map<String, Object>> logsOf(Long reviewId) {
        return jdbcTemplate.queryForList("""
                SELECT l.*, u.user_realname AS operator_name
                FROM rdm_review_log l LEFT JOIN aoa_user u ON u.user_id = l.operator_id
                WHERE l.review_id = ? ORDER BY l.log_id DESC
                """, reviewId);
    }

    /** 问题项统计：各类数量 + 未闭环的 BLOCKER 数（决定能不能结束评审） */
    private Map<String, Object> statsOf(Long reviewId) {
        Map<String, Object> s = new LinkedHashMap<>();
        for (String sv : List.of("BLOCKER", "MAJOR", "MINOR", "SUGGEST")) {
            s.put(sv, count("SELECT COUNT(*) FROM rdm_review_item WHERE review_id = ? AND severity = ?", reviewId, sv));
        }
        s.put("openBlocker", count("SELECT COUNT(*) FROM rdm_review_item WHERE review_id = ? " +
                "AND severity = 'BLOCKER' AND status IN ('" + UNCLOSED + "')", reviewId));
        s.put("openTotal", count("SELECT COUNT(*) FROM rdm_review_item WHERE review_id = ? " +
                "AND status IN ('" + UNCLOSED + "')", reviewId));
        return s;
    }

    /* ==================== 评审生命周期 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public Long create(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireProject(userId, projectId);
        String reviewType = str(p.get("reviewType"));
        if (reviewType.isEmpty()) throw new BusinessException("评审类型不能为空");
        String targetType = strOrDefault(p.get("targetType"), reviewType);
        Long targetId = longOrNull(p.get("targetId"));
        String title = str(p.get("title"));
        if (title.isEmpty()) throw new BusinessException("评审主题不能为空");

        int round = count("SELECT COUNT(*) FROM rdm_review WHERE project_id = ? AND review_type = ? " +
                "AND target_type = ? AND target_id = ?", projectId, reviewType, targetType, targetId) + 1;

        jdbcTemplate.update("""
                INSERT INTO rdm_review (project_id, review_type, target_type, target_id, title, round,
                                        status, reviewer_ids, review_at, create_by)
                VALUES (?,?,?,?,?,?,'OPEN',?,NOW(),?)
                """, projectId, reviewType, targetType, targetId, title, round,
                str(p.get("reviewerIds")), userId);
        Long id = lastId();
        addLog(id, "CREATE", userId, "发起第 " + round + " 轮评审");
        return id;
    }

    /** 结束评审：BLOCKER 必须清零，否则不许结束 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> conclude(Long userId, Long reviewId, String want) {
        Map<String, Object> review = requireReview(userId, reviewId);
        if ("CLOSED".equals(review.get("status"))) throw new BusinessException("该评审已结束");

        int blocker = count("SELECT COUNT(*) FROM rdm_review_item WHERE review_id = ? " +
                "AND severity = 'BLOCKER' AND status IN ('" + UNCLOSED + "')", reviewId);
        if (blocker > 0) {
            throw new BusinessException("仍有 " + blocker + " 项阻塞问题未关闭，不允许结束评审");
        }
        int remain = count("SELECT COUNT(*) FROM rdm_review_item WHERE review_id = ? " +
                "AND status IN ('" + UNCLOSED + "')", reviewId);

        // 结论由系统判定：有遗留就只能是带条件通过，用户想标干净通过也不行
        String conclusion;
        if ("REJECT".equalsIgnoreCase(want)) {
            conclusion = "REJECT";
        } else if (remain > 0) {
            conclusion = "PASS_WITH_ISSUE";
        } else {
            conclusion = "PASS";
        }

        jdbcTemplate.update("""
                UPDATE rdm_review SET status = 'CLOSED', conclusion = ?, closed_at = NOW()
                WHERE review_id = ?
                """, conclusion, reviewId);
        addLog(reviewId, "CONCLUDE", userId,
                "结论：" + conclusion + "（遗留未闭环问题 " + remain + " 项）");

        Long projectId = num(review, "project_id");
        String targetType = str(review.get("target_type"));
        Long targetId = num(review, "target_id");
        if (targetId != null) {
            switch (targetType) {
                case "DESIGN" -> afterDesignReview(userId, projectId, targetId, reviewId, conclusion);
                case "RELEASE" -> afterReleaseReview(userId, projectId, targetId, reviewId, conclusion);
                case "CLOSURE" -> afterClosureReview(userId, projectId, targetId, reviewId, conclusion);
                default -> {
                    // MR 的后置处理由 RdmMrService 自己做（要卡合并），这里不动
                }
            }
        }
        stages.recheck(userId, projectId);
        return Map.of("conclusion", conclusion, "remain", remain);
    }

    /** 发布评审结束后的联动：产出物留痕。状态流转不在这里，发布动作由 RdmDevService 卡 */
    private void afterReleaseReview(Long userId, Long projectId, Long releaseId, Long reviewId, String conclusion) {
        boolean pass = "PASS".equals(conclusion) || "PASS_WITH_ISSUE".equals(conclusion);
        if (!pass) return;
        if (count("SELECT COUNT(*) FROM rdm_deliverable WHERE biz_type = 'RELEASE' AND biz_id = ?", releaseId) > 0) {
            return;
        }
        Map<String, Object> r = releaseOf(releaseId);
        Long stageId = stageIdOf(projectId, "DEPLOY");
        jdbcTemplate.update("""
                INSERT INTO rdm_deliverable
                  (project_id, stage_id, deliverable_type, name, biz_type, biz_id,
                   owner_id, status, is_mandatory, remark, create_by)
                VALUES (?,?,'DEPLOY_SHEET',?,'RELEASE',?,?,'APPROVED',1,?,?)
                """, projectId, stageId,
                str(r.get("version_no")) + " " + str(r.get("title")), releaseId,
                num(r, "publisher_id"), "发布评审：" + reviewId + " 结论 " + conclusion, userId);
        addLog(reviewId, "DELIVERABLE", userId, "已自动登记为部署阶段产出物");
    }

    /** 结项评审结束后的联动：结项报告状态 + 产出物留痕 */
    private void afterClosureReview(Long userId, Long projectId, Long closureId, Long reviewId, String conclusion) {
        boolean pass = "PASS".equals(conclusion) || "PASS_WITH_ISSUE".equals(conclusion);
        jdbcTemplate.update("UPDATE rdm_closure SET status = ? WHERE closure_id = ?",
                pass ? "APPROVED" : "REJECTED", closureId);
        if (!pass) return;
        if (count("SELECT COUNT(*) FROM rdm_deliverable WHERE biz_type = 'CLOSURE' AND biz_id = ?", closureId) > 0) {
            return;
        }
        Long stageId = stageIdOf(projectId, "CLOSURE");
        jdbcTemplate.update("""
                INSERT INTO rdm_deliverable
                  (project_id, stage_id, deliverable_type, name, biz_type, biz_id,
                   owner_id, status, is_mandatory, remark, create_by)
                VALUES (?,?,'CLOSURE_REPORT',?,'CLOSURE',?,?,'APPROVED',1,?,?)
                """, projectId, stageId, "结项/复盘报告", closureId,
                null, "结项评审：" + reviewId + " 结论 " + conclusion, userId);
        addLog(reviewId, "DELIVERABLE", userId, "已自动登记为结项阶段产出物");
    }

    /** 设计评审结束后的联动：设计状态 + 自动登记产出物 */
    private void afterDesignReview(Long userId, Long projectId, Long designId, Long reviewId, String conclusion) {
        boolean pass = "PASS".equals(conclusion) || "PASS_WITH_ISSUE".equals(conclusion);
        jdbcTemplate.update(
                "UPDATE rdm_design SET status = ?, review_id = ?, approve_at = IF(?, NOW(), NULL) WHERE design_id = ?",
                pass ? "APPROVED" : "REJECTED", reviewId, pass, designId);
        if (!pass) return;

        // 产出物自动留痕：结构化记录(rdm_design) + 附件 + 审批痕迹(评审记录)，缺一不算有效产出
        if (count("SELECT COUNT(*) FROM rdm_deliverable WHERE biz_type = 'DESIGN' AND biz_id = ?", designId) > 0) {
            return;
        }
        Map<String, Object> d = designOf(designId);
        Long stageId = null;
        try {
            stageId = jdbcTemplate.queryForObject(
                    "SELECT stage_id FROM rdm_stage WHERE project_id = ? AND stage_code = 'DESIGN'",
                    Long.class, projectId);
        } catch (Exception e) {
            stageId = null;
        }
        jdbcTemplate.update("""
                INSERT INTO rdm_deliverable
                  (project_id, stage_id, deliverable_type, name, biz_type, biz_id, file_id,
                   owner_id, status, is_mandatory, remark, create_by)
                VALUES (?,?,'ARCH',?,'DESIGN',?,?,?,'APPROVED',1,?,?)
                """, projectId, stageId, d.get("title"), designId, num(d, "file_id"),
                num(d, "owner_id"), "设计评审：" + reviewId + " 结论 " + conclusion, userId);
        addLog(reviewId, "DELIVERABLE", userId, "已自动登记为设计阶段产出物");
    }

    private Map<String, Object> releaseOf(Long releaseId) {
        try {
            return jdbcTemplate.queryForMap(
                    "SELECT version_no, title, publisher_id FROM rdm_release WHERE release_id = ?", releaseId);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Long stageIdOf(Long projectId, String stageCode) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT stage_id FROM rdm_stage WHERE project_id = ? AND stage_code = ?",
                    Long.class, projectId, stageCode);
        } catch (Exception e) {
            return null;
        }
    }

    /* ==================== 问题项 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public Long addItem(Long userId, Long reviewId, Map<String, Object> p) {
        requireOpen(reviewId);
        String content = str(p.get("content"));
        if (content.isEmpty()) throw new BusinessException("问题内容不能为空");
        String severity = strOrDefault(p.get("severity"), "MAJOR");
        if (!SEVERITIES.contains(severity)) throw new BusinessException("严重程度取值非法：" + severity);

        jdbcTemplate.update("""
                INSERT INTO rdm_review_item (review_id, content, severity, status, raise_by, handler_id, due_date)
                VALUES (?,?,?,'OPEN',?,?,?)
                """, reviewId, content, severity, userId, longOrNull(p.get("handlerId")), dateOrNull(p.get("dueDate")));
        Long id = lastId();
        addLog(reviewId, "ADD_ITEM", userId, "提出 " + severity + " 问题：" + content);
        return id;
    }

    /** 处理人标记已处理，需经验证人确认后关闭 */
    @Transactional(rollbackFor = Exception.class)
    public void resolveItem(Long userId, Long itemId, String note) {
        Map<String, Object> item = requireItem(userId, itemId);
        if (!"OPEN".equals(item.get("status"))) throw new BusinessException("该问题项已处理，无需重复操作");
        jdbcTemplate.update("""
                UPDATE rdm_review_item SET status = 'RESOLVED', handle_note = ?, handle_at = NOW(),
                       handler_id = IFNULL(handler_id, ?)
                WHERE item_id = ?
                """, note, userId, itemId);
        addLog(num(item, "review_id"), "RESOLVE", userId, "处理完成：" + note);
    }

    @Transactional(rollbackFor = Exception.class)
    public void closeItem(Long userId, Long itemId) {
        Map<String, Object> item = requireItem(userId, itemId);
        if (!"RESOLVED".equals(item.get("status"))) throw new BusinessException("只有已处理的问题项才能关闭");
        jdbcTemplate.update("UPDATE rdm_review_item SET status = 'CLOSED' WHERE item_id = ?", itemId);
        addLog(num(item, "review_id"), "CLOSED", userId,
                "验证通过并关闭：" + String.valueOf(item.get("content")));
    }

    /** 豁免：接受风险不处理，必须写理由，否则没人敢滥用 */
    @Transactional(rollbackFor = Exception.class)
    public void waveItem(Long userId, Long itemId, String reason) {
        Map<String, Object> item = requireItem(userId, itemId);
        if ("CLOSED".equals(item.get("status"))) throw new BusinessException("该问题项已关闭");
        if (str(reason).isEmpty()) throw new BusinessException("豁免必须填写理由");
        jdbcTemplate.update("UPDATE rdm_review_item SET status = 'WAVED', handle_note = ?, handle_at = NOW() WHERE item_id = ?",
                reason, itemId);
        addLog(num(item, "review_id"), "WAVE", userId, "豁免：" + reason);
    }

    @Transactional(rollbackFor = Exception.class)
    public void removeItem(Long userId, Long itemId) {
        Map<String, Object> item = requireItem(userId, itemId);
        jdbcTemplate.update("DELETE FROM rdm_review_item WHERE item_id = ?", itemId);
        addLog(num(item, "review_id"), "REMOVE_ITEM", userId, "撤回问题：" + String.valueOf(item.get("content")));
    }

    /* ==================== 内部工具 ==================== */

    private Map<String, Object> requireReview(Long userId, Long reviewId) {
        Map<String, Object> review;
        try {
            review = jdbcTemplate.queryForMap("""
                    SELECT r.*, (SELECT GROUP_CONCAT(u.user_realname SEPARATOR '、') FROM aoa_user u
                                  WHERE FIND_IN_SET(u.user_id, IFNULL(r.reviewer_ids, ''))) AS reviewer_names
                    FROM rdm_review r WHERE r.review_id = ?
                    """, reviewId);
        } catch (Exception e) {
            throw new BusinessException("评审不存在：" + reviewId);
        }
        scope.requireProject(userId, num(review, "project_id"));
        return review;
    }

    private void requireOpen(Long reviewId) {
        String status;
        try {
            status = jdbcTemplate.queryForObject("SELECT status FROM rdm_review WHERE review_id = ?",
                    String.class, reviewId);
        } catch (Exception e) {
            throw new BusinessException("评审不存在：" + reviewId);
        }
        if ("CLOSED".equals(status)) throw new BusinessException("评审已结束，不能再提问题");
    }

    private Map<String, Object> requireItem(Long userId, Long itemId) {
        Map<String, Object> item;
        try {
            item = jdbcTemplate.queryForMap("SELECT * FROM rdm_review_item WHERE item_id = ?", itemId);
        } catch (Exception e) {
            throw new BusinessException("问题项不存在：" + itemId);
        }
        requireReview(userId, num(item, "review_id"));
        return item;
    }

    private Map<String, Object> designOf(Long designId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM rdm_design WHERE design_id = ?", designId);
        } catch (Exception e) {
            throw new BusinessException("设计文档不存在：" + designId);
        }
    }

    /**
     * 评审对象 → 所属项目。
     * 新增评审对象类型（发布、结项……）时在这里补一条分支即可，评审引擎本身不用动。
     */
    private Long projectIdOf(String targetType, Long targetId) {
        String sql = switch (targetType) {
            case "DESIGN" -> "SELECT project_id FROM rdm_design WHERE design_id = ?";
            case "MR" -> "SELECT project_id FROM rdm_merge_request WHERE mr_id = ?";
            case "RELEASE" -> "SELECT project_id FROM rdm_release WHERE release_id = ?";
            case "CLOSURE" -> "SELECT project_id FROM rdm_closure WHERE closure_id = ?";
            default -> null;
        };
        if (sql == null) throw new BusinessException("暂未接入的评审对象类型：" + targetType);
        try {
            return jdbcTemplate.queryForObject(sql, Long.class, targetId);
        } catch (Exception e) {
            throw new BusinessException("评审对象不存在：" + targetId);
        }
    }

    private void addLog(Long reviewId, String action, Long operatorId, String remark) {
        jdbcTemplate.update("INSERT INTO rdm_review_log (review_id, action, operator_id, remark) VALUES (?,?,?,?)",
                reviewId, action, operatorId, remark == null ? "" : (remark.length() > 400 ? remark.substring(0, 400) : remark));
    }

    private Long lastId() {
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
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

    private static Object dateOrNull(Object v) {
        String s = str(v);
        return s.isEmpty() ? null : s;
    }

    /** 供其他服务按类型取评审历史，避免各处拼 SQL */
    public List<String> recentConclusions(Long projectId, String reviewType) {
        List<String> out = new ArrayList<>();
        for (Map<String, Object> row : jdbcTemplate.queryForList(
                "SELECT conclusion FROM rdm_review WHERE project_id = ? AND review_type = ? AND status = 'CLOSED'",
                projectId, reviewType)) {
            out.add(String.valueOf(row.get("conclusion")));
        }
        return out;
    }
}
