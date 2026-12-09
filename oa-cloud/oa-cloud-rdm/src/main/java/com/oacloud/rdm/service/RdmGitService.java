package com.oacloud.rdm.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 代码仓库集成（只读浏览 + 源码归档进文件管理）。
 *
 * <p>设计原则：本系统<b>不托管代码</b>，代码仍然在 Gitee/GitHub/Gitea 上，
 * 这里只做三件事：看（分支/提交/文件树/文件内容）、拉（下载源码包）、存（归档进 aoa_file_list）。
 * 全程是"系统主动调 API"，不需要公网 IP，不需要额外服务器。</p>
 *
 * <p>源码内容只用于在线查看，不落库（rdm_code_archive 只存归档 zip 的文件引用）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmGitService {

    private final JdbcTemplate jdbcTemplate;

    /** 归档文件落盘目录，需与文件服务 UPLOAD_DIR 指向同一处（默认 ./data/files） */
    @Value("${rdm.file.dir:./data/files}")
    private String fileDir;

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmm");
    private static final int MAX_ARCHIVE_MB = 200;

    /* ==================== 仓库配置 ==================== */

    public List<Map<String, Object>> repos(Long projectId) {
        List<Map<String, Object>> list = projectId == null
                ? jdbcTemplate.queryForList("SELECT * FROM rdm_git_repo ORDER BY project_id, repo_id")
                : jdbcTemplate.queryForList("SELECT * FROM rdm_git_repo WHERE project_id = ? ORDER BY repo_id", projectId);
        // 令牌不往前端送：这个接口只要登录就能调，原样返回等于把仓库访问令牌
        // 明文丢给浏览器。页面只用来判断「有没有配」，给个布尔就够。
        list.forEach(r -> {
            Object token = r.remove("access_token");
            r.put("has_token", token != null && !String.valueOf(token).isBlank());
        });
        return list;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long saveRepo(Map<String, Object> p) {
        Object id = p.get("repoId");
        String repoKey = str(p.get("repoKey"));
        if (repoKey == null || !repoKey.contains("/")) {
            throw new BusinessException("仓库标识格式应为 owner/repo，如 oasys/oa-core");
        }
        Long projectId = p.get("projectId") == null ? null : Long.valueOf(String.valueOf(p.get("projectId")));
        String platform = str(p.get("platform")) == null ? "GITEE" : str(p.get("platform"));
        String apiBase = str(p.get("apiBase")) == null ? defaultApi(platform) : str(p.get("apiBase"));
        String branch = str(p.get("defaultBranch")) == null ? defaultBranch(platform) : str(p.get("defaultBranch"));

        if (id != null && !String.valueOf(id).isBlank()) {
            jdbcTemplate.update("""
                    UPDATE rdm_git_repo SET project_id = ?, platform = ?, repo_key = ?, repo_name = ?, repo_url = ?,
                           api_base = ?, default_branch = ?, access_token = IFNULL(?, access_token), status = IFNULL(?, status)
                    WHERE repo_id = ?
                    """, projectId, platform, repoKey, str(p.get("repoName")), str(p.get("repoUrl")),
                    apiBase, branch, str(p.get("accessToken")), str(p.get("status")),
                    Long.valueOf(String.valueOf(id)));
            return Long.valueOf(String.valueOf(id));
        }
        jdbcTemplate.update("""
                INSERT INTO rdm_git_repo (project_id, platform, repo_key, repo_name, repo_url, api_base,
                        default_branch, access_token, status, create_by)
                VALUES (?,?,?,?,?,?,?,?,'ENABLED',?)
                """, projectId, platform, repoKey, str(p.get("repoName")), str(p.get("repoUrl")),
                apiBase, branch, str(p.get("accessToken")), p.get("createBy"));
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteRepo(Long repoId) {
        jdbcTemplate.update("DELETE FROM rdm_git_repo WHERE repo_id = ?", repoId);
    }

    /** 连通性测试：拉取仓库基本信息 */
    public Map<String, Object> testRepo(Long repoId) {
        Map<String, Object> repo = repoRow(repoId);
        JSONObject info = getJson(repo, "/repos/" + repo.get("repo_key"), Map.of());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("connected", true);
        res.put("fullName", info.getString("full_name"));
        res.put("defaultBranch", info.getString("default_branch"));
        res.put("description", info.getString("description"));
        res.put("updatedAt", info.getString("updated_at"));
        return res;
    }

    /* ==================== 浏览 ==================== */

    /** 分支与标签 */
    public Map<String, Object> refs(Long repoId) {
        Map<String, Object> repo = repoRow(repoId);
        JSONArray branches = getArray(repo, "/repos/" + repo.get("repo_key") + "/branches", Map.of("per_page", "100"));
        JSONArray tags = getArray(repo, "/repos/" + repo.get("repo_key") + "/tags", Map.of("per_page", "100"));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("branches", branches.stream().map(o -> {
            JSONObject b = (JSONObject) o;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", b.getString("name"));
            m.put("sha", b.getJSONObject("commit") == null ? null : b.getJSONObject("commit").getString("sha"));
            return m;
        }).toList());
        res.put("tags", tags.stream().map(o -> {
            JSONObject t = (JSONObject) o;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", t.getString("name"));
            m.put("sha", t.getJSONObject("commit") == null ? null : t.getJSONObject("commit").getString("sha"));
            return m;
        }).toList());
        return res;
    }

    /** 提交历史 */
    public List<Map<String, Object>> commits(Long repoId, String ref, int limit) {
        Map<String, Object> repo = repoRow(repoId);
        String branch = ref == null || ref.isBlank() ? String.valueOf(repo.get("default_branch")) : ref;
        JSONArray arr = getArray(repo, "/repos/" + repo.get("repo_key") + "/commits",
                Map.of("sha", branch, "per_page", String.valueOf(Math.min(Math.max(limit, 1), 100))));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Object o : arr) {
            JSONObject c = (JSONObject) o;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sha", c.getString("sha"));
            m.put("message", c.getJSONObject("commit") == null ? "" : c.getJSONObject("commit").getString("message"));
            JSONObject author = c.getJSONObject("commit") == null ? null : c.getJSONObject("commit").getJSONObject("author");
            m.put("author", author == null ? "" : author.getString("name"));
            m.put("date", author == null ? null : author.getString("date"));
            JSONObject stats = c.getJSONObject("stats");
            m.put("additions", stats == null ? null : stats.getInteger("additions"));
            m.put("deletions", stats == null ? null : stats.getInteger("deletions"));
            list.add(m);
        }
        return list;
    }

    /**
     * 单个提交详情（含改动文件与增删行数）。用于代码度量：作者贡献、模块改动热点。
     * Gitee/GitHub 的 commits 列表接口一般不带 stats，需要逐条取详情。
     */
    public JSONObject commitDetail(Long repoId, String sha) {
        Map<String, Object> repo = repoRow(repoId);
        try {
            return getJson(repo, "/repos/" + repo.get("repo_key") + "/commits/" + sha, Map.of());
        } catch (Exception e) {
            log.warn("取提交详情失败 repo={} sha={} : {}", repoId, sha, e.getMessage());
            return null;
        }
    }

    /** 目录树（文件/子目录列表） */
    public List<Map<String, Object>> tree(Long repoId, String ref, String path) {
        Map<String, Object> repo = repoRow(repoId);
        String branch = ref == null || ref.isBlank() ? String.valueOf(repo.get("default_branch")) : ref;
        JSONArray arr = getArray(repo, "/repos/" + repo.get("repo_key") + "/contents/" + encodePath(path),
                Map.of("ref", branch));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Object o : arr) {
            JSONObject f = (JSONObject) o;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", f.getString("name"));
            m.put("path", f.getString("path"));
            m.put("type", f.getString("type"));       // file / dir
            m.put("size", f.getLong("size"));
            m.put("sha", f.getString("sha"));
            list.add(m);
        }
        // 目录在前，文件在后，各自按名称排序
        list.sort((a, b) -> {
            int d = typeRank(a).compareTo(typeRank(b));
            return d != 0 ? d : String.valueOf(a.get("name")).compareTo(String.valueOf(b.get("name")));
        });
        return list;
    }

    /** 单个源文件内容（在线查看，不落库） */
    public Map<String, Object> blob(Long repoId, String ref, String path) {
        Map<String, Object> repo = repoRow(repoId);
        String branch = ref == null || ref.isBlank() ? String.valueOf(repo.get("default_branch")) : ref;
        JSONObject body = getJson(repo, "/repos/" + repo.get("repo_key") + "/contents/" + encodePath(path),
                Map.of("ref", branch));
        String content = body.getString("content");
        String text = "";
        if (content != null) {
            try {
                text = new String(Base64.getMimeDecoder().decode(content.replaceAll("\\s", "")), StandardCharsets.UTF_8);
            } catch (Exception e) {
                log.warn("源码内容解码失败 {}: {}", path, e.getMessage());
                text = "（内容过大或编码异常，请用归档下载查看）";
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("path", path);
        res.put("name", body.getString("name"));
        res.put("size", body.getLong("size"));
        res.put("sha", body.getString("sha"));
        res.put("content", text);
        return res;
    }

    /* ==================== 归档到文件管理 ==================== */

    /**
     * 把某个分支/Tag 的源码打包成 zip，存进文件管理（aoa_file_list），
     * 之后在「文件管理」和「项目文档」里都能看到并下载。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> archive(Long repoId, String ref, String refType, Long userId) {
        Map<String, Object> repo = repoRow(repoId);
        String branch = ref == null || ref.isBlank() ? String.valueOf(repo.get("default_branch")) : ref;
        String repoKey = String.valueOf(repo.get("repo_key"));
        String simple = repoKey.contains("/") ? repoKey.substring(repoKey.lastIndexOf('/') + 1) : repoKey;

        byte[] zip = downloadArchive(repo, branch);
        if (zip.length > MAX_ARCHIVE_MB * 1024L * 1024) {
            throw new BusinessException("源码包超过 " + MAX_ARCHIVE_MB + " MB，请改用单独目录下载或清理仓库大文件");
        }

        String name = simple + "-" + branch.replaceAll("[^a-zA-Z0-9._-]", "_") + "-" + LocalDateTime.now().format(TS);
        String stored = UUID.randomUUID() + ".zip";
        Path target = Paths.get(fileDir, stored);
        try {
            File dir = new File(fileDir);
            if (!dir.exists()) dir.mkdirs();
            Files.write(target, zip);
        } catch (Exception e) {
            throw new BusinessException("源码包写入失败: " + e.getMessage());
        }

        // 写入文件管理（与 aoa_file_list 同库，和 Task/Notice 服务同样的做法）
        jdbcTemplate.update("""
                INSERT INTO aoa_file_list (file_name, file_size, file_shuffix, file_type, file_path,
                        path_id, user_id, upload_time, is_deleted, model, model_id)
                VALUES (?,?,'.zip','application/zip',?,NULL,?,NOW(),0,'RDM_CODE',?)
                """, name, String.valueOf(zip.length), target.toAbsolutePath().toString(), userId,
                repo.get("project_id"));
        Long fileId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

        jdbcTemplate.update("""
                INSERT INTO rdm_code_archive (project_id, repo_id, ref_type, ref_name, commit_sha,
                        file_id, file_name, file_size, create_by)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, repo.get("project_id"), repoId, refType == null ? "BRANCH" : refType, branch,
                headSha(repo, branch), fileId, name + ".zip", String.valueOf(zip.length), userId);

        Long archiveId = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        // 同时挂一条项目文档，便于在项目维度检索源码包
        jdbcTemplate.update("""
                INSERT INTO rdm_project_doc (project_id, doc_name, file_id, category, remark, create_by)
                VALUES (?,?,?,'CODE',?,?)
                """, repo.get("project_id"), name + ".zip", fileId,
                "源码归档 " + repoKey + "@" + branch, userId);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("archiveId", archiveId);
        res.put("fileId", fileId);
        res.put("fileName", name + ".zip");
        res.put("fileSize", zip.length);
        res.put("ref", branch);
        return res;
    }

    /** 归档历史 */
    public List<Map<String, Object>> archives(Long projectId, Long repoId) {
        StringBuilder sql = new StringBuilder("""
                SELECT a.*, p.project_name, r.repo_key, r.repo_name
                FROM rdm_code_archive a
                LEFT JOIN rdm_project p ON p.project_id = a.project_id
                LEFT JOIN rdm_git_repo r ON r.repo_id = a.repo_id
                WHERE 1 = 1
                """);
        List<Object> args = new ArrayList<>();
        if (projectId != null) { sql.append(" AND a.project_id = ?"); args.add(projectId); }
        if (repoId != null) { sql.append(" AND a.repo_id = ?"); args.add(repoId); }
        sql.append(" ORDER BY a.archive_id DESC LIMIT 100");
        return jdbcTemplate.queryForList(sql.toString(), args.toArray());
    }

    /* ==================== HTTP（Gitee / GitHub / Gitea） ==================== */

    private Map<String, Object> repoRow(Long repoId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT * FROM rdm_git_repo WHERE repo_id = ?", repoId);
        if (rows.isEmpty()) throw new BusinessException("仓库配置不存在");
        Map<String, Object> repo = rows.get(0);
        if (!"ENABLED".equals(String.valueOf(repo.get("status")))) throw new BusinessException("仓库已停用");
        return repo;
    }

    private String urlOf(Map<String, Object> repo, String path, Map<String, String> query) {
        StringBuilder sb = new StringBuilder(String.valueOf(repo.get("api_base"))).append(path);
        List<String> qs = new ArrayList<>();
        Object token = repo.get("access_token");
        // Gitee/Gitea 用 access_token 查询参数，GitHub 用 Bearer 头
        if (token != null && !String.valueOf(token).isBlank() && !"GITHUB".equals(String.valueOf(repo.get("platform")))) {
            qs.add("access_token=" + enc(String.valueOf(token)));
        }
        query.forEach((k, v) -> { if (v != null && !v.isBlank()) qs.add(k + "=" + enc(v)); });
        if (!qs.isEmpty()) sb.append('?').append(String.join("&", qs));
        return sb.toString();
    }

    private HttpClient client() {
        return HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    private HttpRequest.Builder requestOf(Map<String, Object> repo, String url) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .header("User-Agent", "oa-system");
        Object token = repo.get("access_token");
        String t = token == null ? "" : String.valueOf(token).trim();
        if (!t.isBlank()) {
            // GitHub 走 Bearer，Gitee / Gitea 走 token 前缀。
            // 之前只处理了 GitHub 分支，导致 Gitee 仓库即使配了令牌也一直匿名请求，
            // 匿名额度很快被限流成 403，看起来就像"令牌没用"。
            if ("GITHUB".equals(String.valueOf(repo.get("platform")))) {
                b.header("Authorization", "Bearer " + t);
            } else {
                b.header("Authorization", "token " + t);
            }
        }
        return b;
    }

    private String http(Map<String, Object> repo, String path, Map<String, String> query) {
        try {
            HttpResponse<String> resp = client().send(
                    requestOf(repo, urlOf(repo, path, query)).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() >= 400) {
                int code = resp.statusCode();
                String body = resp.body() == null ? "" : resp.body();
                if (code == 401 || code == 403) {
                    Object token = repo.get("access_token");
                    boolean hasToken = token != null && !String.valueOf(token).isBlank();
                    String reason = hasToken
                            ? "令牌被拒绝，检查令牌是否有效、是否勾了 repo 只读权限"
                            : "该仓库没有配置访问令牌，Gitee / GitHub 对匿名调用限流很严"
                                    + "（返回 Rate Limit Exceeded 就是被限流了）";
                    throw new BusinessException("调用代码仓库失败（HTTP " + code + "）：" + reason
                            + "。请到「仓库配置」里补一个只读令牌。");
                }
                throw new BusinessException("Git 接口返回 " + code + "："
                        + body.substring(0, Math.min(200, body.length())));
            }
            return resp.body();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("访问代码仓库失败: " + e.getMessage());
        }
    }

    private JSONObject getJson(Map<String, Object> repo, String path, Map<String, String> query) {
        return JSON.parseObject(http(repo, path, query));
    }

    private JSONArray getArray(Map<String, Object> repo, String path, Map<String, String> query) {
        String body = http(repo, path, query);
        try {
            return JSON.parseArray(body);
        } catch (Exception e) {
            JSONObject o = JSON.parseObject(body);
            if (o != null && o.getJSONArray("data") != null) return o.getJSONArray("data");
            throw new BusinessException("Git 接口返回格式异常");
        }
    }

    /** 下载源码包（zip），自动跟随 302 */
    private byte[] downloadArchive(Map<String, Object> repo, String ref) {
        String path = "/repos/" + repo.get("repo_key") + "/zipball";
        if ("GITHUB".equals(String.valueOf(repo.get("platform")))) {
            path = "/repos/" + repo.get("repo_key") + "/zipball";
        }
        try {
            HttpResponse<byte[]> resp = client().send(
                    requestOf(repo, urlOf(repo, path, Map.of("ref", ref))).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() >= 400) {
                throw new BusinessException("源码包下载失败，状态码 " + resp.statusCode() + "（请检查令牌权限或分支名）");
            }
            return resp.body();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("源码包下载失败: " + e.getMessage());
        }
    }

    private String headSha(Map<String, Object> repo, String ref) {
        try {
            JSONArray arr = getArray(repo, "/repos/" + repo.get("repo_key") + "/commits",
                    Map.of("sha", ref, "per_page", "1"));
            return arr.isEmpty() ? null : ((JSONObject) arr.get(0)).getString("sha");
        } catch (Exception e) {
            return null;
        }
    }

    /* ==================== 工具 ==================== */

    private static String defaultApi(String platform) {
        return switch (String.valueOf(platform).toUpperCase()) {
            case "GITHUB" -> "https://api.github.com";
            case "GITEA" -> "http://localhost:3000/api/v1";
            default -> "https://gitee.com/api/v5";
        };
    }

    private static String defaultBranch(String platform) {
        return "GITHUB".equals(String.valueOf(platform).toUpperCase()) ? "main" : "master";
    }

    private static String encodePath(String path) {
        if (path == null || path.isBlank()) return "";
        return java.util.Arrays.stream(path.split("/"))
                .map(RdmGitService::enc)
                .reduce((a, b) -> a + "/" + b).orElse("");
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static Integer typeRank(Map<String, Object> m) {
        return "dir".equals(m.get("type")) ? 0 : 1;
    }

    private static String str(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }
}
