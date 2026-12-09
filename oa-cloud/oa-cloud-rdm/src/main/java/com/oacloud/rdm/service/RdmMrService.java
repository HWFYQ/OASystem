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
 * 合并请求（MR）：SDLC 第四阶段「编码」的过程载体。
 *
 * <p>过去的编码阶段只有一堆提交记录，看不出代码是怎么进主干的。MR 补上这个过程，
 * 并且把「评审卡合并」做成硬约束：</p>
 * <ul>
 *   <li>MR 走的是 P1 那套统一评审引擎（rdm_review，review_type='CODE'），
 *       结论同样由 BLOCKER 问题项全部闭环驱动；</li>
 *   <li>没有通过的评审结论，不允许标记已合并——想直接往主干合，系统这里过不去；</li>
 *   <li>外部平台（Gitee/GitHub/Gitea）的 MR 也能登记进来，用 external_id 关联。</li>
 * </ul>
 *
 * <p>MR 与需求/任务/缺陷的关系走 rdm_trace_link，与需求覆盖率同一条追溯链。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmMrService {

    private static final Map<String, String> STATUS_TEXT =
            Map.of("OPEN", "待合并", "MERGED", "已合并", "CLOSED", "已关闭");
    private static final Map<String, String> STATUS_KEY =
            Map.of("OPEN", "doing", "MERGED", "pass", "CLOSED", "skip");
    private static final Map<String, String> CONCLUSION_TEXT =
            Map.of("PASS", "评审通过", "PASS_WITH_ISSUE", "带条件通过", "REJECT", "评审不通过");
    private static final Map<String, String> CONCLUSION_KEY =
            Map.of("PASS", "pass", "PASS_WITH_ISSUE", "warn", "REJECT", "block");

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmReviewService review;
    private final RdmStageService stages;

    /* ==================== 查询 ==================== */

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
                SELECT m.*, r.repo_name, a.user_realname AS author_name, p.project_name,
                       rv.status AS review_status, rv.conclusion AS review_conclusion, rv.round AS review_round,
                       (SELECT COUNT(*) FROM rdm_trace_link l
                          WHERE l.source_type = 'REQ' AND l.target_type = 'MR' AND l.target_id = m.mr_id) AS req_count
                FROM rdm_merge_request m
                LEFT JOIN rdm_git_repo r ON r.repo_id = m.repo_id
                LEFT JOIN aoa_user a ON a.user_id = m.author_id
                LEFT JOIN rdm_project p ON p.project_id = m.project_id
                LEFT JOIN rdm_review rv ON rv.review_id = m.review_id
                WHERE m.project_id IN (""" + ph + ")");

        String status = str(p.get("status"));
        if (!status.isEmpty()) {
            sql.append(" AND m.status = ?");
            args.add(status);
        }
        String keyword = str(p.get("keyword"));
        if (!keyword.isEmpty()) {
            sql.append(" AND (m.title LIKE ? OR m.mr_no LIKE ? OR m.source_branch LIKE ?)");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
            args.add("%" + keyword + "%");
        }
        sql.append(" ORDER BY FIELD(m.status, 'OPEN', 'MERGED', 'CLOSED'), m.mr_id DESC");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            decorate(r);
        }
        long size = ((Number) orDefault(p.get("size"), 20)).longValue();
        long current = ((Number) orDefault(p.get("current"), 1)).longValue();
        int total = rows.size();
        int from = (int) Math.min((current - 1) * size, total);
        int to = (int) Math.min(from + size, total);
        return Map.of("rows", rows.subList(from, to), "total", total);
    }

    public Map<String, Object> detail(Long userId, Long mrId) {
        Map<String, Object> m = requireMr(userId, mrId);
        // MR 表只存了 review_id，评审状态要取出来才能算出展示用的结论
        Long rvId = num(m, "review_id");
        if (rvId != null) {
            try {
                Map<String, Object> rv = jdbcTemplate.queryForMap(
                        "SELECT status, conclusion FROM rdm_review WHERE review_id = ?", rvId);
                m.put("review_status", rv.get("status"));
                m.put("review_conclusion", rv.get("conclusion"));
            } catch (Exception e) {
                log.warn("评审记录缺失 mrId={} reviewId={}", mrId, rvId);
            }
        }
        decorate(m);
        Map<String, Object> view = new LinkedHashMap<>(m);
        Long projectId = num(m, "project_id");
        view.put("requirements", jdbcTemplate.queryForList("""
                SELECT r.requirement_id, r.req_code, r.title, r.status
                FROM rdm_trace_link l JOIN rdm_requirement r ON r.requirement_id = l.source_id
                WHERE l.source_type = 'REQ' AND l.target_type = 'MR' AND l.target_id = ?
                ORDER BY r.req_code, r.requirement_id
                """, mrId));
        view.put("review", reviewOf(userId, m));
        view.put("reviews", review.listByTarget(userId, "MR", mrId));
        view.put("linkable", jdbcTemplate.queryForList("""
                SELECT r.requirement_id, r.req_code, r.title
                FROM rdm_requirement r
                WHERE r.project_id = ? AND NOT EXISTS (
                      SELECT 1 FROM rdm_trace_link l WHERE l.source_type = 'REQ' AND l.source_id = r.requirement_id
                        AND l.target_type = 'MR' AND l.target_id = ?)
                ORDER BY r.req_code, r.requirement_id
                """, projectId, mrId));
        return view;
    }

    /** 行上的展示文案与可操作判定，全部由后端算，前端只负责渲染 */
    private void decorate(Map<String, Object> r) {
        String status = str(r.get("status"));
        r.put("statusText", STATUS_TEXT.getOrDefault(status, status));
        r.put("statusKey", STATUS_KEY.getOrDefault(status, "todo"));
        String conclusion = str(r.get("review_conclusion"));
        r.put("reviewText", "CLOSED".equals(str(r.get("review_status")))
                ? CONCLUSION_TEXT.getOrDefault(conclusion, "已评审")
                : ("OPEN".equals(str(r.get("review_status"))) ? "评审中" : "未评审"));
        r.put("reviewKey", "CLOSED".equals(str(r.get("review_status")))
                ? CONCLUSION_KEY.getOrDefault(conclusion, "todo")
                : ("OPEN".equals(str(r.get("review_status"))) ? "doing" : "todo"));

        boolean open = "OPEN".equals(status);
        boolean reviewed = "PASS".equals(conclusion) || "PASS_WITH_ISSUE".equals(conclusion);
        boolean reviewDone = "CLOSED".equals(str(r.get("review_status")));
        r.put("canReview", open && (num(r, "review_id") == null || reviewDone));
        r.put("canMerge", open && reviewed);
        r.put("canClose", open);
        r.put("canRemove", !"MERGED".equals(status));
    }

    /* ==================== 编辑 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public Long create(Long userId, Map<String, Object> p) {
        Long projectId = longOrNull(p.get("projectId"));
        if (projectId == null) throw new BusinessException("请先选择项目");
        scope.requireProject(userId, projectId);
        String title = str(p.get("title"));
        if (title.isEmpty()) throw new BusinessException("请填写 MR 标题");
        String source = strOrDefault(p.get("sourceBranch"), "");
        String target = strOrDefault(p.get("targetBranch"), "master");
        if (source.isEmpty()) throw new BusinessException("请填写源分支");

        jdbcTemplate.update("""
                INSERT INTO rdm_merge_request
                  (project_id, repo_id, title, description, source_branch, target_branch, status,
                   author_id, reviewer_ids, external_id, external_url,
                   commit_count, files_changed, additions, deletions, create_by)
                VALUES (?,?,?,?,?,?,'OPEN',?,?,?,?,?,?,?,?,?)
                """, projectId, longOrNull(p.get("repoId")), title, nullIfBlank(str(p.get("description"))),
                source, target, longOrNull(p.get("authorId")), nullIfBlank(str(p.get("reviewerIds"))),
                nullIfBlank(str(p.get("externalId"))), nullIfBlank(str(p.get("externalUrl"))),
                intOrZero(p.get("commitCount")), intOrZero(p.get("filesChanged")),
                intOrZero(p.get("additions")), intOrZero(p.get("deletions")), userId);
        Long id = lastId();
        jdbcTemplate.update("UPDATE rdm_merge_request SET mr_no = CONCAT('MR-', LPAD(?, 5, '0')) WHERE mr_id = ?", id, id);
        return id;
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(Long userId, Long mrId, Map<String, Object> p) {
        Map<String, Object> m = requireMr(userId, mrId);
        if ("MERGED".equals(str(m.get("status")))) throw new BusinessException("已合并的 MR 不能再修改");
        String title = str(p.get("title"));
        if (title.isEmpty()) throw new BusinessException("请填写 MR 标题");
        jdbcTemplate.update("""
                UPDATE rdm_merge_request SET title = ?, description = ?, source_branch = ?, target_branch = ?,
                       repo_id = ?, author_id = ?, reviewer_ids = ?,
                       external_id = ?, external_url = ?,
                       commit_count = ?, files_changed = ?, additions = ?, deletions = ?
                WHERE mr_id = ?
                """, title, nullIfBlank(str(p.get("description"))),
                strOrDefault(p.get("sourceBranch"), str(m.get("source_branch"))),
                strOrDefault(p.get("targetBranch"), str(m.get("target_branch"))),
                longOrNull(p.get("repoId")), longOrNull(p.get("authorId")), nullIfBlank(str(p.get("reviewerIds"))),
                nullIfBlank(str(p.get("externalId"))), nullIfBlank(str(p.get("externalUrl"))),
                intOrZero(p.get("commitCount")), intOrZero(p.get("filesChanged")),
                intOrZero(p.get("additions")), intOrZero(p.get("deletions")), mrId);
    }

    /* ==================== 评审卡合并 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public Long startReview(Long userId, Long mrId, Map<String, Object> p) {
        Map<String, Object> m = requireMr(userId, mrId);
        if (!"OPEN".equals(str(m.get("status")))) throw new BusinessException("只有待合并的 MR 才能发起评审");
        Long exist = num(m, "review_id");
        if (exist != null) {
            String st = jdbcTemplate.queryForObject("SELECT status FROM rdm_review WHERE review_id = ?",
                    String.class, exist);
            if ("OPEN".equals(st)) throw new BusinessException("该 MR 已有评审在进行中，请先结束上一轮");
        }

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("reviewType", "CODE");
        params.put("targetType", "MR");
        params.put("targetId", mrId);
        params.put("title", m.get("title") + " 代码评审");
        params.put("reviewerIds", strOrDefault(p.get("reviewerIds"), str(m.get("reviewer_ids"))));
        Long reviewId = review.create(userId, num(m, "project_id"), params);
        jdbcTemplate.update("UPDATE rdm_merge_request SET review_id = ? WHERE mr_id = ?", reviewId, mrId);
        return reviewId;
    }

    /**
     * 合并：评审没过就是不让合。
     * 哪怕在外部 Git 平台上已经点了合并，系统这里也不认——没有评审结论不许标已合并。
     */
    @Transactional(rollbackFor = Exception.class)
    public void merge(Long userId, Long mrId) {
        Map<String, Object> m = requireMr(userId, mrId);
        if ("MERGED".equals(str(m.get("status")))) throw new BusinessException("该 MR 已合并");
        Long reviewId = num(m, "review_id");
        if (reviewId == null) throw new BusinessException("该 MR 尚未发起评审，不能直接合并");

        Map<String, Object> rv = jdbcTemplate.queryForMap(
                "SELECT status, conclusion FROM rdm_review WHERE review_id = ?", reviewId);
        if (!"CLOSED".equals(str(rv.get("status")))) throw new BusinessException("评审尚未结束，不能合并");
        String conclusion = str(rv.get("conclusion"));
        if (!"PASS".equals(conclusion) && !"PASS_WITH_ISSUE".equals(conclusion)) {
            throw new BusinessException("评审结论为" + CONCLUSION_TEXT.getOrDefault(conclusion, conclusion) + "，不能合并");
        }
        // conclude 已经卡过一道，这里再复查一次，防止有人直接改库绕过
        int blocker = count("SELECT COUNT(*) FROM rdm_review_item WHERE review_id = ? " +
                "AND severity = 'BLOCKER' AND status IN ('OPEN', 'RESOLVED')", reviewId);
        if (blocker > 0) throw new BusinessException("仍有 " + blocker + " 项阻塞问题未闭环，不能合并");

        jdbcTemplate.update("UPDATE rdm_merge_request SET status = 'MERGED', merge_at = NOW() WHERE mr_id = ?", mrId);
        stages.recheck(userId, num(m, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void close(Long userId, Long mrId, String reason) {
        Map<String, Object> m = requireMr(userId, mrId);
        if ("MERGED".equals(str(m.get("status")))) throw new BusinessException("已合并的 MR 不能关闭");
        if (str(reason).isEmpty()) throw new BusinessException("关闭 MR 必须填写原因");
        jdbcTemplate.update("UPDATE rdm_merge_request SET status = 'CLOSED' WHERE mr_id = ?", mrId);
        jdbcTemplate.update("UPDATE rdm_merge_request SET description = CONCAT(IFNULL(description, ''), '\n[关闭] ', ?) WHERE mr_id = ?",
                reason, mrId);
        stages.recheck(userId, num(m, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void remove(Long userId, Long mrId) {
        Map<String, Object> m = requireMr(userId, mrId);
        if ("MERGED".equals(str(m.get("status")))) throw new BusinessException("已合并的 MR 不允许删除，留着是证据");
        Long projectId = num(m, "project_id");
        Long reviewId = num(m, "review_id");
        if (reviewId != null) {
            jdbcTemplate.update("DELETE FROM rdm_review_log WHERE review_id = ?", reviewId);
            jdbcTemplate.update("DELETE FROM rdm_review_item WHERE review_id = ?", reviewId);
            jdbcTemplate.update("DELETE FROM rdm_review WHERE review_id = ?", reviewId);
        }
        jdbcTemplate.update("DELETE FROM rdm_trace_link WHERE target_type = 'MR' AND target_id = ?", mrId);
        jdbcTemplate.update("DELETE FROM rdm_merge_request WHERE mr_id = ?", mrId);
        stages.recheck(userId, projectId);
    }

    /* ==================== 追溯链 ==================== */

    @Transactional(rollbackFor = Exception.class)
    public void linkRequirement(Long userId, Long mrId, Long reqId) {
        Map<String, Object> m = requireMr(userId, mrId);
        Long projectId = num(m, "project_id");
        Integer ok = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_requirement WHERE requirement_id = ? AND project_id = ?",
                Integer.class, reqId, projectId);
        if (ok == null || ok == 0) throw new BusinessException("需求不属于该项目，不能关联");
        jdbcTemplate.update("""
                INSERT IGNORE INTO rdm_trace_link (project_id, source_type, source_id, target_type, target_id, link_type, create_by)
                VALUES (?,'REQ',?,'MR',?,'COVER',?)
                """, projectId, reqId, mrId, userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void unlinkRequirement(Long userId, Long mrId, Long reqId) {
        Map<String, Object> m = requireMr(userId, mrId);
        jdbcTemplate.update("""
                DELETE FROM rdm_trace_link WHERE project_id = ? AND source_type = 'REQ' AND source_id = ?
                  AND target_type = 'MR' AND target_id = ?
                """, num(m, "project_id"), reqId, mrId);
    }

    /* ==================== 内部工具 ==================== */

    private Map<String, Object> requireMr(Long userId, Long mrId) {
        Map<String, Object> m;
        try {
            m = jdbcTemplate.queryForMap("SELECT * FROM rdm_merge_request WHERE mr_id = ?", mrId);
        } catch (Exception e) {
            throw new BusinessException("合并请求不存在：" + mrId);
        }
        scope.requireProject(userId, num(m, "project_id"));
        return m;
    }

    private Map<String, Object> reviewOf(Long userId, Map<String, Object> m) {
        Long reviewId = num(m, "review_id");
        if (reviewId == null) return Map.of();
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

    private static int intOrZero(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return 0;
        try {
            return ((Number) v).intValue();
        } catch (Exception e) {
            return 0;
        }
    }

    private static Object orDefault(Object v, Object def) {
        return v == null || String.valueOf(v).isBlank() ? def : v;
    }

    private static String nullIfBlank(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
