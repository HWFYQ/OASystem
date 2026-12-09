package com.oacloud.rdm.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * 部署运维：SDLC 第六阶段。
 *
 * <p>过去的部署阶段只有一条「版本发布记录」，等于什么都没管。这里补上两件事：</p>
 * <ul>
 *   <li><b>环境是资产</b>：开发/测试/预发/生产各自登记，发布单才知道往哪儿发；</li>
 *   <li><b>部署要留痕</b>：每一次上线都有开始、结束、耗时、结果与操作人，失败要回滚。</li>
 * </ul>
 *
 * <p>外部事件（Git 平台 / CI）一律先进 rdm_webhook_event 留痕，识别不了也不静默丢弃，
 * 记为 IGNORED 并写明原因——事后排查"到底有没有推过来"时这条记录最有用。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmDeployService {

    private static final Map<String, String> DEPLOY_TEXT =
            Map.of("RUNNING", "进行中", "SUCCESS", "成功", "FAILED", "失败", "ROLLBACK", "已回滚");
    private static final Map<String, String> DEPLOY_KEY =
            Map.of("RUNNING", "doing", "SUCCESS", "pass", "FAILED", "block", "ROLLBACK", "warn");
    private static final Map<String, String> ENV_TEXT =
            Map.of("ACTIVE", "正常", "INACTIVE", "停用", "MAINTAIN", "维护中");
    private static final Map<String, String> ENV_KEY =
            Map.of("ACTIVE", "pass", "INACTIVE", "skip", "MAINTAIN", "warn");
    private static final Map<String, String> EVENT_TEXT =
            Map.of("RECEIVED", "已接收", "PROCESSED", "已处理", "IGNORED", "已忽略", "FAILED", "处理失败");
    private static final Map<String, String> EVENT_KEY =
            Map.of("RECEIVED", "todo", "PROCESSED", "pass", "IGNORED", "skip", "FAILED", "block");

    private final JdbcTemplate jdbcTemplate;
    private final RdmScope scope;
    private final RdmStageService stages;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /* ==================== 环境 ==================== */

    public List<Map<String, Object>> envList(Long userId, Long projectId) {
        scope.requireProject(userId, projectId);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT e.*, (SELECT COUNT(*) FROM rdm_deploy d WHERE d.env_id = e.env_id) AS deploy_count,
                       (SELECT COUNT(*) FROM rdm_deploy d
                          WHERE d.env_id = e.env_id AND d.status = 'SUCCESS') AS success_count
                FROM rdm_env e WHERE e.project_id = ?
                ORDER BY e.sort_no, e.env_id
                """, projectId);
        for (Map<String, Object> r : rows) {
            r.put("statusText", ENV_TEXT.getOrDefault(str(r.get("status")), ""));
            r.put("statusKey", ENV_KEY.getOrDefault(str(r.get("status")), "todo"));
        }
        return rows;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long envCreate(Long userId, Map<String, Object> p) {
        Long projectId = longOrNull(p.get("projectId"));
        if (projectId == null) throw new BusinessException("请先选择项目");
        scope.requireProject(userId, projectId);
        String code = strOrDefault(p.get("envCode"), "DEV").toUpperCase();
        String name = str(p.get("envName"));
        if (name.isEmpty()) name = defaultEnvName(code);
        jdbcTemplate.update("""
                INSERT INTO rdm_env (project_id, env_code, env_name, host_url, status, sort_no, remark, create_by)
                VALUES (?,?,?,?,?,?,?,?)
                """, projectId, code, name, nullIfBlank(str(p.get("hostUrl"))),
                strOrDefault(p.get("status"), "ACTIVE"), intOrZero(p.get("sortNo")),
                nullIfBlank(str(p.get("remark"))), userId);
        return lastId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void envUpdate(Long userId, Long envId, Map<String, Object> p) {
        requireEnv(userId, envId);
        jdbcTemplate.update("""
                UPDATE rdm_env SET env_name = ?, host_url = ?, status = ?, sort_no = ?, remark = ?
                WHERE env_id = ?
                """, strOrDefault(p.get("envName"), ""), nullIfBlank(str(p.get("hostUrl"))),
                strOrDefault(p.get("status"), "ACTIVE"), intOrZero(p.get("sortNo")),
                nullIfBlank(str(p.get("remark"))), envId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void envRemove(Long userId, Long envId) {
        Map<String, Object> e = requireEnv(userId, envId);
        if (((Number) e.getOrDefault("deploy_count", 0)).intValue() > 0) {
            throw new BusinessException("该环境已有部署记录，不能删除（留着才是上线证据）");
        }
        jdbcTemplate.update("DELETE FROM rdm_env WHERE env_id = ?", envId);
    }

    /* ==================== 部署记录 ==================== */

    public Map<String, Object> deployPage(Long userId, Map<String, Object> p) {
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
                SELECT d.*, e.env_name, e.env_code, p.project_name, u.user_realname AS operator_name,
                       r.version_no
                FROM rdm_deploy d
                LEFT JOIN rdm_env e ON e.env_id = d.env_id
                LEFT JOIN rdm_project p ON p.project_id = d.project_id
                LEFT JOIN aoa_user u ON u.user_id = d.operator_id
                LEFT JOIN rdm_release r ON r.release_id = d.release_id
                WHERE d.project_id IN (""" + ph + ")");

        String envId = str(p.get("envId"));
        if (!envId.isEmpty()) {
            sql.append(" AND d.env_id = ?");
            args.add(envId);
        }
        String status = str(p.get("status"));
        if (!status.isEmpty()) {
            sql.append(" AND d.status = ?");
            args.add(status);
        }
        sql.append(" ORDER BY d.deploy_id DESC");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            String st = str(r.get("status"));
            r.put("statusText", DEPLOY_TEXT.getOrDefault(st, st));
            r.put("statusKey", DEPLOY_KEY.getOrDefault(st, "todo"));
            r.put("canFinish", "RUNNING".equals(st));
            r.put("canRollback", "SUCCESS".equals(st));
            r.put("canRemove", !"RUNNING".equals(st));
        }
        long size = ((Number) orDefault(p.get("size"), 20)).longValue();
        long current = ((Number) orDefault(p.get("current"), 1)).longValue();
        int total = rows.size();
        int from = (int) Math.min((current - 1) * size, total);
        int to = (int) Math.min(from + size, total);
        return Map.of("rows", rows.subList(from, to), "total", total);
    }

    /** 登记一次上线：状态 RUNNING，结束时要回报结果 */
    @Transactional(rollbackFor = Exception.class)
    public Long deployCreate(Long userId, Map<String, Object> p) {
        Long projectId = longOrNull(p.get("projectId"));
        if (projectId == null) throw new BusinessException("请先选择项目");
        scope.requireProject(userId, projectId);
        Long envId = longOrNull(p.get("envId"));
        if (envId == null) throw new BusinessException("请选择部署环境");
        Integer ok = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rdm_env WHERE env_id = ? AND project_id = ?",
                Integer.class, envId, projectId);
        if (ok == null || ok == 0) throw new BusinessException("该环境不属于所选项目");

        jdbcTemplate.update("""
                INSERT INTO rdm_deploy (project_id, env_id, release_id, title, commit_sha, status,
                                        operator_id, start_time, create_by)
                VALUES (?,?,?,?,?,'RUNNING',?,NOW(),?)
                """, projectId, envId, longOrNull(p.get("releaseId")),
                nullIfBlank(str(p.get("title"))), nullIfBlank(str(p.get("commitSha"))),
                longOrNull(p.get("operatorId")), userId);
        Long id = lastId();
        jdbcTemplate.update("UPDATE rdm_deploy SET deploy_no = CONCAT('DEP-', LPAD(?, 5, '0')) WHERE deploy_id = ?",
                id, id);
        return id;
    }

    /** 回报结果：只有成功/失败两种结束态，不做"差不多成功" */
    @Transactional(rollbackFor = Exception.class)
    public void deployFinish(Long userId, Long deployId, String result, String logText) {
        Map<String, Object> d = requireDeploy(userId, deployId);
        if (!"RUNNING".equals(str(d.get("status")))) throw new BusinessException("该部署已结束，不能重复回报");
        if (!"SUCCESS".equals(result) && !"FAILED".equals(result)) {
            throw new BusinessException("结果只能是 SUCCESS 或 FAILED");
        }
        jdbcTemplate.update("""
                UPDATE rdm_deploy SET status = ?, finish_time = NOW(),
                       duration_sec = TIMESTAMPDIFF(SECOND, IFNULL(start_time, create_time), NOW()),
                       log_text = ?, operator_id = IFNULL(operator_id, ?)
                WHERE deploy_id = ?
                """, result, nullIfBlank(str(logText)), userId, deployId);
        stages.recheck(userId, num(d, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void deployRollback(Long userId, Long deployId, String reason) {
        Map<String, Object> d = requireDeploy(userId, deployId);
        if (!"SUCCESS".equals(str(d.get("status")))) throw new BusinessException("只有成功的部署才能回滚");
        jdbcTemplate.update("""
                UPDATE rdm_deploy SET status = 'ROLLBACK',
                       log_text = CONCAT(IFNULL(log_text, ''), '\n[回滚] ', ?)
                WHERE deploy_id = ?
                """, str(reason), deployId);
        stages.recheck(userId, num(d, "project_id"));
    }

    @Transactional(rollbackFor = Exception.class)
    public void deployRemove(Long userId, Long deployId) {
        Map<String, Object> d = requireDeploy(userId, deployId);
        if ("RUNNING".equals(str(d.get("status")))) throw new BusinessException("部署进行中，请先回报结果再删除");
        jdbcTemplate.update("DELETE FROM rdm_deploy WHERE deploy_id = ?", deployId);
        stages.recheck(userId, num(d, "project_id"));
    }

    /* ==================== 外部事件 ==================== */

    public Map<String, Object> eventPage(Long userId, Map<String, Object> p) {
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
                SELECT w.*, p.project_name, r.repo_name
                FROM rdm_webhook_event w
                LEFT JOIN rdm_project p ON p.project_id = w.project_id
                LEFT JOIN rdm_git_repo r ON r.repo_id = w.repo_id
                WHERE w.project_id IS NULL OR w.project_id IN (""" + ph + ")");
        String type = str(p.get("eventType"));
        if (!type.isEmpty()) {
            sql.append(" AND w.event_type = ?");
            args.add(type);
        }
        sql.append(" ORDER BY w.event_id DESC LIMIT 200");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        for (Map<String, Object> r : rows) {
            String st = str(r.get("result"));
            r.put("resultText", EVENT_TEXT.getOrDefault(st, st));
            r.put("resultKey", EVENT_KEY.getOrDefault(st, "todo"));
        }
        return Map.of("rows", rows, "total", rows.size());
    }

    /**
     * 接收外部事件：不管能不能处理，先落一条留痕。
     * 识别到仓库就记为已处理，识别不到记为已忽略——绝不静默丢弃。
     */
    @Transactional(rollbackFor = Exception.class)
    public Long receive(String source, String eventType, String payload, String deliveryId) {
        String summary = eventType + " 事件";
        String message = "";
        Long projectId = null;
        Long repoId = null;
        String result = "RECEIVED";

        try {
            JsonNode root = objectMapper.readTree(payload == null ? "{}" : payload);
            String fullName = extractRepoFullName(root);
            summary = buildSummary(eventType, root);
            if (fullName != null && !fullName.isEmpty()) {
                Map<String, Object> repo = findRepo(fullName);
                if (repo != null) {
                    repoId = num(repo, "repo_id");
                    projectId = num(repo, "project_id");
                    result = "PROCESSED";
                } else {
                    result = "IGNORED";
                    message = "未登记的仓库：" + fullName;
                }
            } else {
                result = "IGNORED";
                message = "报文里没有找到仓库标识";
            }
        } catch (Exception e) {
            result = "FAILED";
            message = "报文解析失败：" + e.getMessage();
            log.warn("webhook 解析失败 source={} type={}", source, eventType, e);
        }

        jdbcTemplate.update("""
                INSERT INTO rdm_webhook_event (project_id, repo_id, source, event_type, delivery_id,
                                               summary, payload, result, message)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, projectId, repoId, source, eventType,
                deliveryId == null || deliveryId.isBlank() ? null : deliveryId,
                summary, payload, result, message);
        // 不主动刷门禁：时间轴每次都会重算，外部事件没有用户上下文，硬刷反而会踩权限校验
        return lastId();
    }

    private String extractRepoFullName(JsonNode root) {
        JsonNode repo = root.path("repository");
        if (repo.isMissingNode() || repo.isNull()) repo = root.path("project");
        if (repo.isMissingNode() || repo.isNull()) return null;
        String name = repo.path("full_name").asText(null);
        if (name != null && !name.isEmpty()) return name;
        String path = repo.path("path_with_namespace").asText(null);
        if (path != null && !path.isEmpty()) return path;
        String owner = repo.path("owner").path("username").asText("");
        String simple = repo.path("name").asText("");
        if (!simple.isEmpty()) return owner.isEmpty() ? simple : owner + "/" + simple;
        return null;
    }

    private String buildSummary(String eventType, JsonNode root) {
        if ("PUSH".equalsIgnoreCase(eventType)) {
            int n = root.path("commits").size();
            String ref = root.path("ref").asText("").replace("refs/heads/", "").replace("refs/tags/", "");
            String msg = root.path("head_commit").path("message").asText("");
            if (msg.isEmpty()) msg = root.path("commits").path(0).path("message").asText("");
            if (msg.length() > 100) msg = msg.substring(0, 100);
            return "推送 " + n + " 个提交到 " + ref + (msg.isEmpty() ? "" : "：" + msg.trim());
        }
        if ("MR".equalsIgnoreCase(eventType) || "PULL_REQUEST".equalsIgnoreCase(eventType)) {
            JsonNode pr = root.path("pull_request");
            if (pr.isMissingNode()) pr = root.path("merge_request");
            String title = pr.path("title").asText("");
            String action = root.path("action").asText("");
            return "合并请求" + (action.isEmpty() ? "" : " " + action) + (title.isEmpty() ? "" : "：" + title);
        }
        if ("TAG".equalsIgnoreCase(eventType)) {
            return "打标签 " + root.path("ref").asText("").replace("refs/tags/", "");
        }
        return eventType + " 事件";
    }

    private Map<String, Object> findRepo(String fullName) {
        try {
            return jdbcTemplate.queryForMap("SELECT repo_id, project_id FROM rdm_git_repo WHERE repo_key = ?", fullName);
        } catch (Exception e) {
            return null;
        }
    }

    /* ==================== 内部工具 ==================== */

    private Map<String, Object> requireEnv(Long userId, Long envId) {
        Map<String, Object> e;
        try {
            e = jdbcTemplate.queryForMap("SELECT * FROM rdm_env WHERE env_id = ?", envId);
        } catch (Exception ex) {
            throw new BusinessException("环境不存在：" + envId);
        }
        scope.requireProject(userId, num(e, "project_id"));
        return e;
    }

    private Map<String, Object> requireDeploy(Long userId, Long deployId) {
        Map<String, Object> d;
        try {
            d = jdbcTemplate.queryForMap("SELECT * FROM rdm_deploy WHERE deploy_id = ?", deployId);
        } catch (Exception ex) {
            throw new BusinessException("部署记录不存在：" + deployId);
        }
        scope.requireProject(userId, num(d, "project_id"));
        return d;
    }

    private String defaultEnvName(String code) {
        return Map.of("DEV", "开发环境", "TEST", "测试环境", "UAT", "预发环境", "PROD", "生产环境")
                .getOrDefault(code, code);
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
