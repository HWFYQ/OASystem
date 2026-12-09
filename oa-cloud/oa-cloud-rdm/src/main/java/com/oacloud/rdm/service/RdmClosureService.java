package com.oacloud.rdm.service;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.support.RdmScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 结项归档：SDLC 最后一站。
 *
 * <p>过去项目结束就是没人再管了。这里把收尾做成一件正经事：</p>
 * <ul>
 *   <li>结项报告要写总结、经验、教训、遗留问题——不是走个过场；</li>
 *   <li>结项评审复用 P1 的统一评审引擎（review_type='CLOSURE'），
 *       结论由 BLOCKER 清零驱动，不让人直接点通过；</li>
 *   <li>评审卡归档：结项评审没过，不许归档（延续 P2 评审卡合并的规矩）；</li>
 *   <li>归档是真实动作——把审批过的产出物一并落为 ARCHIVED，项目才算收好摊子。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmClosureService {

    private static final Map<String, String> STATUS_TEXT =
            Map.of("DRAFT", "草稿", "REVIEWING", "评审中", "APPROVED", "已通过", "REJECTED", "已驳回", "ARCHIVED", "已归档");
    private static final Map<String, String> STATUS_KEY =
            Map.of("DRAFT", "todo", "REVIEWING", "doing", "APPROVED", "pass", "REJECTED", "block", "ARCHIVED", "pass");
    private static final Map<String, String> DLV_TEXT =
            Map.of("DRAFT", "草稿", "SUBMITTED", "待审批", "APPROVED", "已审批", "REJECTED", "已驳回", "ARCHIVED", "已归档");
    private static final Map<String, String> DLV_KEY =
            Map.of("DRAFT", "todo", "SUBMITTED", "doing", "APPROVED", "pass", "REJECTED", "block", "ARCHIVED", "pass");

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmReviewService review;
    private final RdmStageService stages;

    /** 项目结项视图：报告 + 评审 + 产出物归档情况 */
    public Map<String, Object> detail(Long userId, Long projectId) {
        scope.requireProject(userId, projectId);
        Map<String, Object> c = findByProject(projectId);
        Map<String, Object> view = new LinkedHashMap<>();

        String status = c == null ? "DRAFT" : str(c.get("status"));
        view.put("projectId", projectId);
        view.put("closureId", c == null ? null : c.get("closure_id"));
        view.put("closureNo", c == null ? null : c.get("closure_no"));
        view.put("title", c == null ? "" : str(c.get("title")));
        view.put("summary", c == null ? "" : str(c.get("summary")));
        view.put("gain", c == null ? "" : str(c.get("gain")));
        view.put("loss", c == null ? "" : str(c.get("loss")));
        view.put("leftover", c == null ? "" : str(c.get("leftover")));
        view.put("closureDate", c == null ? null : c.get("closure_date"));
        view.put("archiveAt", c == null ? null : c.get("archive_at"));
        view.put("status", status);
        view.put("statusText", STATUS_TEXT.getOrDefault(status, status));
        view.put("statusKey", STATUS_KEY.getOrDefault(status, "todo"));

        Long reviewId = c == null ? null : num(c, "review_id");
        view.put("review", reviewId == null ? Map.of() : reviewDetailOf(userId, reviewId));
        view.put("reviews", reviewId == null ? List.of() : review.listByTarget(userId, "CLOSURE", num(c, "closure_id")));

        // 归档前把家底摊开：哪些产出物还没归档，一眼看得见
        List<Map<String, Object>> dlvs = jdbcTemplate.queryForList("""
                SELECT d.deliverable_id, d.deliverable_type, d.name, d.status, d.biz_type, d.biz_id,
                       s.stage_code, s.stage_name, s.seq
                FROM rdm_deliverable d
                LEFT JOIN rdm_stage s ON s.stage_id = d.stage_id
                WHERE d.project_id = ?
                ORDER BY s.seq, d.deliverable_id
                """, projectId);
        for (Map<String, Object> d : dlvs) {
            String ds = str(d.get("status"));
            d.put("statusText", DLV_TEXT.getOrDefault(ds, ds));
            d.put("statusKey", DLV_KEY.getOrDefault(ds, "todo"));
        }
        view.put("deliverables", dlvs);
        view.put("deliverableDone", dlvs.stream()
                .filter(d -> "ARCHIVED".equals(str(d.get("status")))).count());

        // 按钮能不能点，由后端判定
        boolean archived = "ARCHIVED".equals(status);
        boolean reviewing = "REVIEWING".equals(status);
        String reviewStatus = "";
        if (reviewId != null) {
            try {
                reviewStatus = str(jdbcTemplate.queryForObject(
                        "SELECT status FROM rdm_review WHERE review_id = ?", String.class, reviewId));
            } catch (Exception e) {
                reviewStatus = "";
            }
        }
        view.put("canEdit", !archived && !reviewing);
        view.put("canReview", !archived && !reviewing && (reviewId == null || "CLOSED".equals(reviewStatus)));
        view.put("canArchive", "APPROVED".equals(status));
        return view;
    }

    /** 保存结项报告（一个项目一份，没有就建） */
    @Transactional(rollbackFor = Exception.class)
    public Long save(Long userId, Map<String, Object> p) {
        Long projectId = longOrNull(p.get("projectId"));
        if (projectId == null) throw new BusinessException("请先选择项目");
        scope.requireProject(userId, projectId);
        Map<String, Object> exist = findByProject(projectId);
        if (exist != null && "ARCHIVED".equals(str(exist.get("status")))) {
            throw new BusinessException("已归档的结项报告不能再改");
        }

        String title = str(p.get("title"));
        if (exist == null) {
            jdbcTemplate.update("""
                    INSERT INTO rdm_closure (project_id, title, summary, gain, loss, leftover, status, create_by)
                    VALUES (?,?,?,?,?,?,'DRAFT',?)
                    """, projectId, title.isEmpty() ? null : title,
                    nullIfBlank(str(p.get("summary"))), nullIfBlank(str(p.get("gain"))),
                    nullIfBlank(str(p.get("loss"))), nullIfBlank(str(p.get("leftover"))), userId);
            Long id = lastId();
            jdbcTemplate.update("UPDATE rdm_closure SET closure_no = CONCAT('CLO-', LPAD(?, 5, '0')) WHERE closure_id = ?",
                    id, id);
            return id;
        }
        Long id = num(exist, "closure_id");
        jdbcTemplate.update("""
                UPDATE rdm_closure SET title = IFNULL(?, title), summary = IFNULL(?, summary),
                       gain = IFNULL(?, gain), loss = IFNULL(?, loss), leftover = IFNULL(?, leftover)
                WHERE closure_id = ?
                """, nullIfBlank(title), nullIfBlank(str(p.get("summary"))),
                nullIfBlank(str(p.get("gain"))), nullIfBlank(str(p.get("loss"))),
                nullIfBlank(str(p.get("leftover"))), id);
        return id;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long startReview(Long userId, Long projectId, Map<String, Object> p) {
        scope.requireProject(userId, projectId);
        Map<String, Object> c = findByProject(projectId);
        if (c == null) throw new BusinessException("请先填写结项报告");
        if ("ARCHIVED".equals(str(c.get("status")))) throw new BusinessException("已归档的项目不能再评审");
        if ("REVIEWING".equals(str(c.get("status")))) throw new BusinessException("已有结项评审在进行中");
        Long exist = num(c, "review_id");
        if (exist != null) {
            String st = jdbcTemplate.queryForObject("SELECT status FROM rdm_review WHERE review_id = ?",
                    String.class, exist);
            if ("OPEN".equals(st)) throw new BusinessException("已有结项评审在进行中，请先结束上一轮");
        }

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("reviewType", "CLOSURE");
        params.put("targetType", "CLOSURE");
        params.put("targetId", num(c, "closure_id"));
        params.put("title", strOrDefault(p.get("title"), "结项评审"));
        params.put("reviewerIds", str(p.get("reviewerIds")));
        Long reviewId = review.create(userId, projectId, params);
        jdbcTemplate.update("UPDATE rdm_closure SET review_id = ?, status = 'REVIEWING' WHERE closure_id = ?",
                reviewId, num(c, "closure_id"));
        return reviewId;
    }

    /**
     * 归档：结项评审没过就是不许归档。
     * 归档同时把审批过的产出物一并落为 ARCHIVED——项目收摊子，产出物也要收好。
     */
    @Transactional(rollbackFor = Exception.class)
    public void archive(Long userId, Long projectId) {
        scope.requireProject(userId, projectId);
        Map<String, Object> c = findByProject(projectId);
        if (c == null) throw new BusinessException("请先填写结项报告");
        if ("ARCHIVED".equals(str(c.get("status")))) throw new BusinessException("该项目已归档");
        Long reviewId = num(c, "review_id");
        if (reviewId == null) throw new BusinessException("尚未发起结项评审，不能归档");

        Map<String, Object> rv = jdbcTemplate.queryForMap(
                "SELECT status, conclusion FROM rdm_review WHERE review_id = ?", reviewId);
        if (!"CLOSED".equals(str(rv.get("status")))) throw new BusinessException("结项评审尚未结束，不能归档");
        String conclusion = str(rv.get("conclusion"));
        if (!"PASS".equals(conclusion) && !"PASS_WITH_ISSUE".equals(conclusion)) {
            throw new BusinessException("结项评审结论为不通过，不能归档");
        }
        int blocker = count("SELECT COUNT(*) FROM rdm_review_item WHERE review_id = ? " +
                "AND severity = 'BLOCKER' AND status IN ('OPEN', 'RESOLVED')", reviewId);
        if (blocker > 0) throw new BusinessException("仍有 " + blocker + " 项阻塞问题未闭环，不能归档");

        jdbcTemplate.update("""
                UPDATE rdm_closure SET status = 'ARCHIVED', archive_at = NOW(),
                       closure_date = IFNULL(closure_date, CURDATE())
                WHERE closure_id = ?
                """, num(c, "closure_id"));
        int archived = jdbcTemplate.update(
                "UPDATE rdm_deliverable SET status = 'ARCHIVED' WHERE project_id = ? AND status = 'APPROVED'",
                projectId);
        log.info("结项归档 projectId={} 产出物归档 {} 条", projectId, archived);
        stages.recheck(userId, projectId);
    }

    /* ==================== 内部工具 ==================== */

    private Map<String, Object> findByProject(Long projectId) {
        try {
            return jdbcTemplate.queryForMap("SELECT * FROM rdm_closure WHERE project_id = ?", projectId);
        } catch (Exception e) {
            return null;
        }
    }

    private Map<String, Object> reviewDetailOf(Long userId, Long reviewId) {
        try {
            return review.detail(userId, reviewId);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private int count(String sql, Object... args) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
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

    private static String nullIfBlank(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
