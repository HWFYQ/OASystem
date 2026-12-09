package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 代码度量：作者贡献、模块改动热点、提交活跃度。
 *
 * <p>数据源是提交同步（RdmCommitLinkService）拉回来的 rdm_commit，
 * 再逐条调 Git 详情接口补齐改动文件与增删行数（rdm_commit_file），
 * 每天凌晨补一次，只补没补过的（additions IS NULL）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmCodeMetricsService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmGitService gitService;

    private static final int BATCH = 40;

    /* ==================== 采集：补齐改动明细 ==================== */

    @Scheduled(cron = "${rdm.metrics.enrich-cron:0 30 1 * * *}")
    public void enrichDaily() {
        log.info("提交改动明细补齐：{} 条", enrichCommitDetails());
    }

    /** 给还没统计过改动行数的提交补详情（幂等，最多 BATCH 条） */
    public int enrichCommitDetails() {
        List<Map<String, Object>> pendings = jdbcTemplate.queryForList("""
                SELECT id, repo_id, sha FROM rdm_commit
                WHERE additions IS NULL AND sha NOT LIKE 'demo%'
                ORDER BY commit_time DESC LIMIT ?
                """, BATCH);
        int done = 0;
        for (Map<String, Object> row : pendings) {
            if (enrichOne(((Number) row.get("repo_id")).longValue(), String.valueOf(row.get("sha")))) done++;
        }
        return done;
    }

    private boolean enrichOne(Long repoId, String sha) {
        JSONObject detail = gitService.commitDetail(repoId, sha);
        if (detail == null) return false;
        JSONArray files = detail.getJSONArray("files");
        JSONObject stats = detail.getJSONObject("stats");
        int add = 0, del = 0;
        if (files != null) {
            for (Object o : files) {
                JSONObject f = (JSONObject) o;
                int a = f.getIntValue("additions"), d = f.getIntValue("deletions");
                add += a;
                del += d;
                String path = f.getString("filename");
                if (path == null) continue;
                jdbcTemplate.update("""
                        INSERT INTO rdm_commit_file (repo_id, sha, file_path, module_name, additions, deletions, change_type, commit_time)
                        VALUES (?,?,?,?,?,?,?,(SELECT commit_time FROM rdm_commit WHERE sha = ?))
                        ON DUPLICATE KEY UPDATE additions = VALUES(additions), deletions = VALUES(deletions)
                        """, repoId, sha, path, moduleOf(path), a, d, f.getString("status"), sha);
            }
        }
        if (stats != null && files == null) {
            add = stats.getIntValue("additions");
            del = stats.getIntValue("deletions");
        }
        jdbcTemplate.update("UPDATE rdm_commit SET additions = ?, deletions = ?, files_changed = ? WHERE sha = ?",
                add, del, files == null ? null : files.size(), sha);
        return true;
    }

    /** 从文件路径推断模块：取前两级目录（如 oa-web-frontend/src/views → oa-web-frontend/src） */
    private static String moduleOf(String path) {
        String[] seg = path.split("/");
        if (seg.length <= 1) return "根目录";
        if (seg.length == 2) return seg[0];
        return seg[0] + "/" + seg[1];
    }

    /* ==================== 查询：度量 ==================== */

    /**
     * 提交类型分布：按提交信息前缀归类。
     *
     * <p>看的不是「谁写了多少」，而是这段投入里需求、缺陷、重构各占几成。
     * 前缀沿用约定式提交（Conventional Commits），不含前缀的归到 other。</p>
     */
    public List<Map<String, Object>> typeStats(Long projectId, int days) {
        String repoCond = repoCond(projectId);
        return jdbcTemplate.queryForList("""
                SELECT CASE
                         WHEN message LIKE 'feat%'     THEN 'feat'
                         WHEN message LIKE 'fix%'      THEN 'fix'
                         WHEN message LIKE 'refactor%' THEN 'refactor'
                         WHEN message LIKE 'perf%'     THEN 'perf'
                         WHEN message LIKE 'test%'     THEN 'test'
                         WHEN message LIKE 'docs%'     THEN 'docs'
                         WHEN message LIKE 'chore%'    THEN 'chore'
                         ELSE 'other'
                       END AS type,
                       COUNT(*) AS commits,
                       IFNULL(SUM(additions + deletions), 0) AS churn
                FROM rdm_commit
                WHERE commit_time >= DATE_SUB(NOW(), INTERVAL ? DAY)""" + repoCond + """
                GROUP BY type ORDER BY commits DESC
                """, days);
    }

    /** 作者贡献：提交数、新增行、删除行、净增行、改动文件数 */
    public List<Map<String, Object>> authorStats(Long projectId, int days) {
        String repoCond = repoCond(projectId);
        return jdbcTemplate.queryForList("""
                SELECT author_name AS author, COUNT(*) AS commits,
                       IFNULL(SUM(additions),0) AS additions, IFNULL(SUM(deletions),0) AS deletions,
                       IFNULL(SUM(additions),0) - IFNULL(SUM(deletions),0) AS netLines,
                       IFNULL(SUM(files_changed),0) AS filesChanged,
                       MAX(commit_time) AS lastCommit
                FROM rdm_commit
                WHERE commit_time >= DATE_SUB(NOW(), INTERVAL ? DAY)""" + repoCond + """
                GROUP BY author_name ORDER BY commits DESC, additions DESC LIMIT 12
                """, days);
    }

    /** 模块改动热点：改动次数与改动量，找出最不稳定的模块 */
    public List<Map<String, Object>> hotspot(Long projectId, int days) {
        String repoCond = repoCond(projectId);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT module_name AS module, COUNT(*) AS changes,
                       IFNULL(SUM(additions + deletions),0) AS churn,
                       COUNT(DISTINCT sha) AS commits
                FROM rdm_commit_file
                WHERE commit_time >= DATE_SUB(NOW(), INTERVAL ? DAY)""" + repoCond + """
                GROUP BY module_name ORDER BY churn DESC LIMIT 10
                """, days);
        if (rows.isEmpty()) {
            // 没有文件明细时退化到按仓库统计，避免页面空白
            return jdbcTemplate.queryForList("""
                    SELECT r.repo_name AS module, COUNT(*) AS changes,
                           IFNULL(SUM(c.additions + c.deletions),0) AS churn, COUNT(*) AS commits
                    FROM rdm_commit c JOIN rdm_git_repo r ON r.repo_id = c.repo_id
                    WHERE c.commit_time >= DATE_SUB(NOW(), INTERVAL ? DAY)""" + repoCond + """
                    GROUP BY r.repo_name ORDER BY churn DESC LIMIT 10
                    """, days);
        }
        return rows;
    }

    /** 提交活跃度：按天/按周的提交数与改动量 */
    public List<Map<String, Object>> activity(Long projectId, int days) {
        String repoCond = repoCond(projectId);
        int span = Math.min(Math.max(days, 7), 90);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT DATE(commit_time) d, COUNT(*) commits, IFNULL(SUM(additions + deletions),0) churn
                FROM rdm_commit
                WHERE commit_time >= DATE_SUB(CURDATE(), INTERVAL ? DAY)""" + repoCond + """
                GROUP BY DATE(commit_time)
                """, span);
        Map<String, Map<String, Object>> map = new HashMap<>();
        rows.forEach(r -> map.put(String.valueOf(r.get("d")), r));
        List<Map<String, Object>> out = new ArrayList<>();
        LocalDate from = LocalDate.now().minusDays(span - 1L);
        for (int i = 0; i < span; i++) {
            LocalDate d = from.plusDays(i);
            Map<String, Object> hit = map.get(d.toString());
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("date", d.toString());
            p.put("commits", hit == null ? 0 : ((Number) hit.get("commits")).intValue());
            p.put("churn", hit == null ? 0 : ((Number) hit.get("churn")).longValue());
            out.add(p);
        }
        return out;
    }

    public Map<String, Object> overview(Long projectId, int days) {
        String repoCond = repoCond(projectId);
        Map<String, Object> m = jdbcTemplate.queryForMap("""
                SELECT COUNT(*) totalCommits, COUNT(DISTINCT author_name) authors,
                       IFNULL(SUM(additions),0) additions, IFNULL(SUM(deletions),0) deletions
                FROM rdm_commit WHERE commit_time >= DATE_SUB(NOW(), INTERVAL ? DAY)""" + repoCond, days);
        Map<String, Object> out = new HashMap<>(m);
        Integer files = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM rdm_commit_file
                WHERE commit_time >= DATE_SUB(NOW(), INTERVAL ? DAY)""" + repoCond(projectId), Integer.class, days);
        out.put("changedFiles", files == null ? 0 : files);
        return out;
    }

    private static String repoCond(Long projectId) {
        return projectId == null ? "" : " AND repo_id IN (SELECT repo_id FROM rdm_git_repo WHERE project_id = " + projectId + ")";
    }

    /* ==================== 提交列表与详情（读本库，不依赖 Git 实时接口） ==================== */

    /**
     * 按仓库翻提交：作者、关键词、时间范围都可筛。
     *
     * <p>这里查的是同步进库的 rdm_commit，不是现调 Git——仓库没配令牌、或者外网不通时，
     * 提交历史仍然能翻，只是不会有新数据。要新数据用手动同步。</p>
     */
    public Map<String, Object> commitPage(Long repoId, String author, String keyword,
                                          String from, String to, int page, int size) {
        StringBuilder where = new StringBuilder(" WHERE repo_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(repoId);
        if (author != null && !author.isBlank()) {
            where.append(" AND author_name = ?");
            args.add(author);
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND message LIKE ?");
            args.add("%" + keyword.trim() + "%");
        }
        if (from != null && !from.isBlank()) {
            where.append(" AND commit_time >= ?");
            args.add(from);
        }
        if (to != null && !to.isBlank()) {
            where.append(" AND commit_time < DATE_ADD(?, INTERVAL 1 DAY)");
            args.add(to);
        }

        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_commit" + where, Long.class, args.toArray());
        int limit = Math.min(Math.max(size, 1), 100);
        int offset = Math.max(0, (Math.max(page, 1) - 1) * limit);
        args.add(limit);
        args.add(offset);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, repo_id, sha, author_name, message, commit_time,
                       additions, deletions, files_changed
                FROM rdm_commit""" + where + """
                 ORDER BY commit_time DESC, id DESC LIMIT ? OFFSET ?
                """, args.toArray());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", total == null ? 0 : total);
        out.put("page", Math.max(page, 1));
        out.put("size", limit);
        out.put("rows", rows);
        return out;
    }

    /** 单次提交的改动文件清单：数据来自 enrich 落库的 rdm_commit_file */
    public Map<String, Object> commitDetail(Long repoId, String sha) {
        List<Map<String, Object>> head = jdbcTemplate.queryForList(
                "SELECT * FROM rdm_commit WHERE repo_id = ? AND sha = ?", repoId, sha);
        if (head.isEmpty()) return Map.of("commit", Map.of(), "files", List.of());
        List<Map<String, Object>> files = jdbcTemplate.queryForList("""
                SELECT file_path, module_name, additions, deletions, change_type
                FROM rdm_commit_file WHERE repo_id = ? AND sha = ?
                ORDER BY (IFNULL(additions,0) + IFNULL(deletions,0)) DESC, file_path
                """, repoId, sha);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("commit", head.get(0));
        out.put("files", files);
        return out;
    }
}
