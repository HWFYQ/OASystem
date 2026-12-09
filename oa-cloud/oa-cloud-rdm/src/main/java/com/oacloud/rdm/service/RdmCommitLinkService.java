package com.oacloud.rdm.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 提交联动 + 发布自动同步。
 *
 * <p>无公网方案：定时任务主动轮询 Gitee 开放 API（默认 5 分钟），
 * 把提交缓存到本地，解析 message 中的 {@code #REQ-n} / {@code #BUG-n} 建立关联；
 * message 含 fix/修复 关键字引用缺陷时，自动把 NEW/ASSIGNED 缺陷推进到 FIXED。</p>
 *
 * <p>发布自动同步：选定 Tag（可指定上一个 Tag 作为起点），
 * 自动生成两次 Tag 之间的提交变更清单并写入发布记录。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmCommitLinkService {

    private final JdbcTemplate jdbcTemplate;
    private final RdmGitService gitService;

    /** #REQ-12 / #bug3 / #REQ_12 等 */
    private static final Pattern REF = Pattern.compile("#(REQ|BUG)\\s*[-_]?\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern FIX_WORD = Pattern.compile("(?i)\\b(fix|fixes|fixed|resolve|resolves)\\b|修复");

    /* ==================== 定时同步 ==================== */

    @Scheduled(fixedDelayString = "${rdm.commit.sync-delay-ms:300000}", initialDelay = 20000)
    public void syncAll() {
        List<Map<String, Object>> repos = jdbcTemplate.queryForList(
                "SELECT repo_id FROM rdm_git_repo WHERE status = 'ENABLED'");
        for (Map<String, Object> r : repos) {
            try {
                syncRepo(((Number) r.get("repo_id")).longValue());
            } catch (Exception e) {
                log.warn("提交同步失败 repo={}: {}", r.get("repo_id"), e.getMessage());
            }
        }
    }

    /** 手动/定时同步单个仓库：拉最近 30 条提交，入库并解析关联 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> syncRepo(Long repoId) {
        List<Map<String, Object>> commits = gitService.commits(repoId, null, 30);
        int inserted = 0;
        int refs = 0;
        int autoFixed = 0;
        for (Map<String, Object> c : commits) {
            String sha = String.valueOf(c.get("sha"));
            String message = str(c.get("message"));
            String author = str(c.get("author"));
            LocalDateTime time = parseTime(str(c.get("date")));

            int n = jdbcTemplate.update("""
                    INSERT INTO rdm_commit (repo_id, sha, author_name, message, commit_time)
                    VALUES (?,?,?,?,?)
                    ON DUPLICATE KEY UPDATE message = VALUES(message), author_name = VALUES(author_name),
                                            commit_time = VALUES(commit_time), synced_at = NOW()
                    """, repoId, sha, author, message, time);
            inserted += Math.max(n, 0);

            if (message == null) continue;
            boolean isFix = FIX_WORD.matcher(message).find();
            Matcher m = REF.matcher(message);
            while (m.find()) {
                String type = m.group(1).toUpperCase();
                long refId;
                try { refId = Long.parseLong(m.group(2)); } catch (NumberFormatException e) { continue; }
                // 引用的需求/缺陷必须存在，避免脏关联
                String table = "REQ".equals(type) ? "rdm_requirement" : "rdm_bug";
                String idCol = "REQ".equals(type) ? "requirement_id" : "bug_id";
                Integer exists = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM " + table + " WHERE " + idCol + " = ?", Integer.class, refId);
                if (exists == null || exists == 0) continue;

                String autoAction = null;
                if ("BUG".equals(type) && isFix) {
                    autoFixed += jdbcTemplate.update(
                            "UPDATE rdm_bug SET status = 'FIXED' WHERE bug_id = ? AND status IN ('NEW','ASSIGNED')", refId);
                    autoAction = "BUG_AUTOFIX";
                }
                refs += jdbcTemplate.update("""
                        INSERT IGNORE INTO rdm_commit_ref (repo_id, sha, ref_type, ref_id, auto_action)
                        VALUES (?,?,?,?,?)
                        """, repoId, sha, type, refId, autoAction);
            }
        }
        return Map.of("commits", commits.size(), "inserted", inserted, "refs", refs, "autoFixed", autoFixed);
    }

    /* ==================== 关联查询 ==================== */

    /** 需求/缺陷详情的「关联提交」：引用了该编号的所有提交（跨仓库） */
    public List<Map<String, Object>> commitsFor(String refType, Long refId) {
        String type = "REQ".equalsIgnoreCase(refType) ? "REQ" : "BUG";
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT cr.ref_type, cr.ref_id, cr.auto_action,
                       c.sha, c.author_name, c.message, c.commit_time,
                       r.repo_name, r.repo_key, r.repo_url
                FROM rdm_commit_ref cr
                JOIN rdm_commit c  ON c.repo_id = cr.repo_id AND c.sha = cr.sha
                JOIN rdm_git_repo r ON r.repo_id = cr.repo_id
                WHERE cr.ref_type = ? AND cr.ref_id = ?
                ORDER BY c.commit_time DESC
                """, type, refId);
    }

    /* ==================== 发布自动同步 ==================== */

    /** 仓库 Tag 列表 */
    public List<Map<String, Object>> tags(Long repoId) {
        Map<String, Object> refs = gitService.refs(repoId);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> tags = (List<Map<String, Object>>) refs.get("tags");
        return tags == null ? List.of() : tags;
    }

    /** 预览：两次 Tag 之间的提交（previousTag 为空则取该 Tag 最近 50 条） */
    public List<Map<String, Object>> previewNote(Long repoId, String tag, String previousTag) {
        List<Map<String, Object>> commits = gitService.commits(repoId, tag, 100);
        if (previousTag != null && !previousTag.isBlank()) {
            String baseSha = findTagSha(repoId, previousTag);
            if (baseSha != null) {
                List<Map<String, Object>> cut = new ArrayList<>();
                for (Map<String, Object> c : commits) {
                    if (baseSha.equals(String.valueOf(c.get("sha")))) break;
                    cut.add(c);
                }
                commits = cut;
            }
        }
        return commits.size() > 50 ? commits.subList(0, 50) : commits;
    }

    /** 从 Tag 生成发布记录：版本号取 Tag，发布说明自动生成变更清单 */
    @Transactional(rollbackFor = Exception.class)
    public Long createReleaseFromTag(Long userId, Map<String, Object> p) {
        Long repoId = Long.valueOf(String.valueOf(p.get("repoId")));
        String tag = str(p.get("tag"));
        String previousTag = str(p.get("previousTag"));
        String env = str(p.get("env")) == null ? "PROD" : str(p.get("env"));
        String title = str(p.get("title"));
        Long projectId = p.get("projectId") == null ? null : Long.valueOf(String.valueOf(p.get("projectId")));

        Map<String, Object> repo = jdbcTemplate.queryForMap(
                "SELECT * FROM rdm_git_repo WHERE repo_id = ?", repoId);
        if (projectId == null) projectId = ((Number) repo.get("project_id")).longValue();

        List<Map<String, Object>> commits = previewNote(repoId, tag, previousTag);
        String content = buildNote(commits);
        if (content.length() > 1900) content = content.substring(0, 1900) + "\n…（更多提交见代码仓库）";

        // 同项目同版本号幂等：已存在则更新说明
        Integer dup = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_release WHERE project_id = ? AND version_no = ?", Integer.class, projectId, tag);
        if (dup != null && dup > 0) {
            jdbcTemplate.update("""
                    UPDATE rdm_release SET content = ?, repo_id = ?, tag_name = ?, title = IFNULL(?, title)
                    WHERE project_id = ? AND version_no = ?
                    """, content, repoId, tag, title, projectId, tag);
            return jdbcTemplate.queryForObject(
                    "SELECT release_id FROM rdm_release WHERE project_id = ? AND version_no = ?", Long.class, projectId, tag);
        }
        jdbcTemplate.update("""
                INSERT INTO rdm_release (project_id, version_no, title, env, status, release_date, content,
                        publisher_id, create_by, repo_id, tag_name)
                VALUES (?,?,?,?,'PLANNING',CURDATE(),?,?,?,?,?)
                """, projectId, tag, title == null ? "发布 " + tag : title, env, content, userId, userId,
                repoId, tag);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private String buildNote(List<Map<String, Object>> commits) {
        StringBuilder sb = new StringBuilder("【自动生成的变更清单】\n");
        if (commits.isEmpty()) return sb.append("（两个 Tag 之间没有提交）").toString();
        int bugFixes = 0;
        for (Map<String, Object> c : commits) {
            String sha = String.valueOf(c.get("sha"));
            String message = String.valueOf(c.get("message")).split("\n")[0];
            // gitService.commits() 返回的键是 author，不是 author_name：
            // 之前这里取不到值，生成的清单每条都成了「null: xxx」
            Object author = c.get("author_name") != null ? c.get("author_name") : c.get("author");
            sb.append("• ").append(sha, 0, Math.min(7, sha.length())).append(' ')
              .append(author == null ? "未知" : author).append(": ").append(message).append('\n');
            if (FIX_WORD.matcher(message).find() && REF.matcher(message).find()) bugFixes++;
        }
        sb.append("共 ").append(commits.size()).append(" 个提交");
        if (bugFixes > 0) sb.append("，其中修复类提交 ").append(bugFixes).append(" 个");
        return sb.toString();
    }

    private String findTagSha(Long repoId, String tagName) {
        return tags(repoId).stream()
                .filter(t -> tagName.equals(String.valueOf(t.get("name"))))
                .map(t -> String.valueOf(t.get("sha"))).findFirst().orElse(null);
    }

    private LocalDateTime parseTime(String iso) {
        if (iso == null || iso.isBlank()) return null;
        try { return OffsetDateTime.parse(iso).toLocalDateTime(); }
        catch (Exception e) { try { return LocalDateTime.parse(iso.replace('T', ' ').substring(0, 19)); }
                              catch (Exception e2) { return null; } }
    }

    private String str(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }
}
