package com.oacloud.rdm.sheet.review;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.sheet.ai.AiQuotaService;
import com.oacloud.rdm.sheet.client.AiInternalClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.*;

/**
 * 计划体检 AI 版：在规则体检之上叠一层"诊断"。
 *
 * <p>三条口径，缺一条这套东西就不可信：
 * <ol>
 *   <li><b>AI 不参与评分</b>。分数只由确定性规则算（逾期、门禁、燃尽、资源、计划缺失），
 *       同一份计划任何时候体检都是同一个分。AI 只给根因、行动建议、规则看不见的风险——
 *       一旦让模型参与打分，分数就会随提示词和温度漂移，这分数就没人认了。</li>
 *   <li><b>规则先跑，AI 是附加层</b>。AI 不可用（没配 Key / 额度用完 / 超时 / 返回不是 JSON）时，
 *       返回的仍然是完整可用的规则报告，只多一个 {@code aiMode} 说明为什么没有 AI 部分，
 *       绝不编一段假洞察凑数。</li>
 *   <li><b>只留结构化痕迹</b>。AI 结论存进报告 {@code metrics.ai}，检查项表保持"确定性事实"的纯度，
 *       不把模型输出混进问题计数。</li>
 * </ol>
 *
 * <p>另外复用 AI 字段那套内容哈希缓存：同一份计划（按规则结果指纹）反复体检不重复花钱。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlanAiReviewService {

    private static final int MAX_TASKS_IN_PROMPT = 40;
    private static final int MAX_CHARS = 6000;
    private static final String SYSTEM_PROMPT =
            "你是研发项目管理专家，擅长从任务排期、进度和门禁状态里找问题根因。"
                    + "你只输出一个 JSON 对象，不输出解释、不输出 markdown 代码块、不输出多余文字。";

    private final PlanReviewService reviewService;
    private final AiInternalClient aiClient;
    private final AiQuotaService quota;
    private final JdbcTemplate jdbcTemplate;

    /**
     * @param useAi false = 只跑规则版（与 /plan/review 等价）
     */
    public Map<String, Object> review(Long userId, Long projectId, boolean useAi) {
        // 规则版先跑并落库：AI 挂了这份报告依然成立
        Map<String, Object> rule = reviewService.review(userId, projectId);
        Map<String, Object> out = new LinkedHashMap<>(rule);

        if (!useAi) {
            out.put("aiMode", "RULE_ONLY");
            String reason = "本次按规则版执行，未消耗 AI 额度";
            out.put("aiReason", reason);
            markAiReason(rule, reason);
            return out;
        }
        if (!quota.enabled()) {
            out.put("aiMode", "OFF");
            String reason = "未启用 AI（ai.enable / ai.apiKey 未配置），已按规则版完成体检";
            out.put("aiReason", reason);
            markAiReason(rule, reason);
            return out;
        }
        try {
            quota.assertAvailable(userId, 1, AiQuotaService.TYPE_PLAN);
        } catch (BusinessException e) {
            out.put("aiMode", "QUOTA");
            String reason = e.getMessage() + "；已按规则版完成体检";
            out.put("aiReason", reason);
            markAiReason(rule, reason);
            return out;
        }

        Long pid = toLong(rule.get("projectId"));
        Long reportId = toLong(rule.get("reportId"));
        Map<String, Object> project = project(pid);
        List<Map<String, Object>> tasks = tasks(pid);
        List<Map<String, Object>> stages = stages(pid);
        Prompt prompt = buildPrompt(project, tasks, stages, rule);
        String promptText = prompt.text();
        String model = quota.model();
        String cacheKey = sha256(pid + "|" + fingerprint(rule) + "|" + model);

        boolean cached = false;
        JSONObject ai;
        try {
            String hit = cacheGet(cacheKey);
            String raw;
            if (hit != null) {
                raw = hit;
                cached = true;
                // 缓存命中也要记账，否则"命中率"这个数就没了
                quota.record(userId, AiQuotaService.TYPE_PLAN, 0, 1, 0);
            } else {
                raw = aiClient.generate(userId, SYSTEM_PROMPT, promptText);
                quota.record(userId, AiQuotaService.TYPE_PLAN, 1, 0, promptText.length() + raw.length());
            }
            ai = parse(raw);
            if (ai == null) throw new BusinessException("AI 返回的结构无法识别");
            if (!cached) cachePut(cacheKey, ai.toJSONString(), model);
        } catch (Exception e) {
            log.warn("[sheet] 计划体检 AI 部分失败 projectId={} err={}", pid, e.getMessage());
            String reason = "AI 诊断失败（" + e.getMessage() + "），已按规则版返回";
            out.put("aiMode", "ERROR");
            out.put("aiReason", reason);
            markAiReason(rule, reason);
            return out;
        }

        // 存进报告：mode 标记为 AI 版，AI 结论整体落 metrics.ai
        JSONObject metrics = rule.get("metrics") instanceof JSONObject m ? m : new JSONObject();
        JSONObject stored = new JSONObject();
        stored.put("summary", ai.getString("summary"));
        stored.put("model", model);
        stored.put("cached", cached);
        stored.put("rootCauses", ai.getJSONArray("rootCauses"));
        stored.put("actions", ai.getJSONArray("actions"));
        stored.put("hiddenRisks", ai.getJSONArray("hiddenRisks"));
        stored.put("createTime", LocalDate.now().toString());
        // 计划太大时 prompt 会被截断，模型看到的是"能代表问题的那部分"，
        // 这件事必须让人看得见，否则会把"模型没提"当成"确实没问题"
        stored.put("taskTruncated", prompt.truncated());
        metrics.put("ai", stored);
        try {
            jdbcTemplate.update(
                    "UPDATE sheet_plan_review SET mode = 'AI', metrics = ?, ai_reason = NULL WHERE report_id = ?",
                    metrics.toJSONString(), reportId);
        } catch (Exception e) {
            log.warn("[sheet] AI 体检结果写回报告失败 reportId={} err={}", reportId, e.getMessage());
        }

        out.put("mode", "AI");
        out.put("aiMode", "AI");
        out.put("aiReason", null);
        out.put("aiTruncated", prompt.truncated());
        out.put("metrics", metrics);
        out.put("ai", stored);
        log.info("[sheet] 计划体检 AI 完成 projectId={} reportId={} cached={} 根因={} 建议={}",
                pid, reportId, cached, sizeOf(stored.getJSONArray("rootCauses")),
                sizeOf(stored.getJSONArray("actions")));
        return out;
    }

    /* ==================== 组装 prompt ==================== */

    private Prompt buildPrompt(Map<String, Object> project, List<Map<String, Object>> tasks,
                               List<Map<String, Object>> stages, Map<String, Object> rule) {
        boolean truncated = false;
        StringBuilder sb = new StringBuilder();
        sb.append("项目：").append(str(project.get("project_name")))
                .append("（").append(str(project.get("plan_start_date"))).append(" ~ ")
                .append(str(project.get("plan_end_date"))).append("）\n");
        sb.append("今天：").append(LocalDate.now()).append("\n\n");

        JSONObject metrics = rule.get("metrics") instanceof JSONObject m ? m : new JSONObject();
        sb.append("体检指标：时间进度 ").append(metrics.get("timeProgress")).append("%，完成进度 ")
                .append(metrics.get("doneProgress")).append("%，进度缺口 ").append(metrics.get("gap"))
                .append(" 个百分点；任务 ").append(metrics.get("taskTotal")).append(" 个（未完成 ")
                .append(metrics.get("taskOpen")).append(" 个，逾期 ").append(metrics.get("overdue"))
                .append(" 个）；门禁未通过阶段 ").append(metrics.get("gateBlocked")).append(" 个\n\n");

        sb.append("阶段状态：\n");
        for (Map<String, Object> s : stages) {
            sb.append("- ").append(str(s.get("stage_name"))).append("：").append(stageLabel(str(s.get("status"))))
                    .append("（计划 ").append(str(s.get("plan_start"))).append(" ~ ")
                    .append(str(s.get("plan_end"))).append("）\n");
        }
        sb.append('\n');

        sb.append("未完成任务（最多 ").append(MAX_TASKS_IN_PROMPT).append(" 条）：\n");
        int count = 0;
        for (Map<String, Object> t : tasks) {
            if ("DONE".equals(str(t.get("status")))) continue;
            if (count++ >= MAX_TASKS_IN_PROMPT) {
                sb.append("- …（其余未完成省略）\n");
                truncated = true;
                break;
            }
            sb.append("- ").append(str(t.get("task_name")))
                    .append(" | ").append(taskLabel(str(t.get("status"))))
                    .append(" ").append(t.get("progress") == null ? 0 : t.get("progress")).append("%")
                    .append(" | 计划 ").append(str(t.get("plan_start"))).append(" ~ ").append(str(t.get("plan_end")))
                    .append(" | 负责人 ").append(str(t.get("owner_name")).isBlank() ? "未指派" : str(t.get("owner_name")))
                    .append('\n');
        }
        sb.append('\n');

        sb.append("规则体检已确认的问题（这些是事实，不要在输出里复述）：\n");
        Object checks = rule.get("checks");
        if (checks instanceof List<?> list) {
            for (Object c : list) {
                if (!(c instanceof Map<?, ?> g)) continue;
                sb.append("- [").append(str(g.get("severity"))).append("] ").append(str(g.get("label")))
                        .append("：").append(str(g.get("count"))).append(" 项\n");
            }
        }
        sb.append('\n');

        sb.append("请输出 JSON，结构如下（不要输出其它内容）：\n");
        sb.append("{\"summary\":\"一句话总体判断，50 字内\",");
        sb.append("\"rootCauses\":[{\"title\":\"根因\",\"evidence\":\"支撑证据，要引用上面的任务名或阶段名\",\"severity\":\"BLOCKER|MAJOR|MINOR\"}],");
        sb.append("\"actions\":[{\"priority\":\"P0|P1|P2\",\"action\":\"具体动作\",\"target\":\"针对的任务/阶段/人\",\"dueHint\":\"建议时限\"}],");
        sb.append("\"hiddenRisks\":[{\"title\":\"规则没覆盖的风险\",\"detail\":\"为什么是风险\",\"severity\":\"BLOCKER|MAJOR|MINOR\",\"suggestion\":\"怎么办\"}]}\n");
        sb.append("约束：rootCauses 最多 3 条，actions 最多 5 条，hiddenRisks 最多 3 条；每条不超过 60 字；");
        sb.append("只说上面数据能支撑的事，不要编造任务名、人名或日期；找不到根因就返回空数组。");

        String text = sb.toString();
        if (text.length() > MAX_CHARS) {
            return new Prompt(text.substring(0, MAX_CHARS), true);
        }
        return new Prompt(text, truncated);
    }

    /** prompt 文本 + 是否因为长度/条数上限省略了内容 */
    private record Prompt(String text, boolean truncated) {
    }

    /**
     * 记下"这次为什么没有 AI 结论"。
     *
     * <p>之前这个原因只活在 HTTP 响应里，事后翻历史只看到 mode=RULE，
     * 分不清是没配 Key、额度用完还是模型超时——出问题时恰恰最想知道这个。</p>
     */
    private void markAiReason(Map<String, Object> rule, String reason) {
        Object id = rule.get("reportId");
        if (id == null) return;
        try {
            jdbcTemplate.update("UPDATE sheet_plan_review SET ai_reason = ? WHERE report_id = ?",
                    truncate(reason, 255), Long.valueOf(String.valueOf(id)));
        } catch (Exception e) {
            log.warn("[sheet] 降级原因落库失败 reportId={} err={}", id, e.getMessage());
        }
    }

    /* ==================== 解析与归一 ==================== */

    /** 模型输出容错：剥 markdown、截取首个 { 到末个 }，字段缺失的条目直接丢弃 */
    private JSONObject parse(String raw) {
        String text = raw == null ? "" : raw.trim();
        text = text.replaceAll("(?s)^```[a-zA-Z]*", "").replaceAll("(?s)```\\s*$", "").trim();
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) return null;
        JSONObject obj;
        try {
            obj = JSONObject.parseObject(text.substring(start, end + 1));
        } catch (Exception e) {
            return null;
        }
        if (obj == null) return null;

        JSONObject out = new JSONObject();
        out.put("summary", truncate(str(obj.getString("summary")), 120));
        out.put("rootCauses", normalize(obj.getJSONArray("rootCauses"), 3,
                List.of("title", "evidence"), List.of("severity")));
        out.put("actions", normalize(obj.getJSONArray("actions"), 5,
                List.of("action"), List.of("priority", "target", "dueHint")));
        out.put("hiddenRisks", normalize(obj.getJSONArray("hiddenRisks"), 3,
                List.of("title", "detail"), List.of("severity", "suggestion")));
        return out;
    }

    private JSONArray normalize(JSONArray raw, int limit, List<String> required, List<String> optional) {
        JSONArray out = new JSONArray();
        if (raw == null) return out;
        for (int i = 0; i < raw.size() && out.size() < limit; i++) {
            JSONObject item = raw.getJSONObject(i);
            if (item == null) continue;
            boolean ok = true;
            for (String key : required) {
                if (str(item.getString(key)).isBlank()) {
                    ok = false;
                    break;
                }
            }
            if (!ok) continue;
            JSONObject clean = new JSONObject();
            for (String key : required) clean.put(key, truncate(str(item.getString(key)), 160));
            for (String key : optional) {
                String value = str(item.getString(key));
                if (value.isBlank()) continue;
                clean.put(key, "severity".equals(key) ? severity(value) : truncate(value, 120));
            }
            out.add(clean);
        }
        return out;
    }

    /** 严重度收敛到三档，模型给 HIGH/严重 之类也不能漏进来 */
    private String severity(String raw) {
        String v = raw.toUpperCase();
        if (v.contains("BLOCK") || v.contains("HIGH") || v.contains("严重") || v.contains("阻塞")) return "BLOCKER";
        if (v.contains("MAJOR") || v.contains("MEDIUM") || v.contains("中")) return "MAJOR";
        return "MINOR";
    }

    /* ==================== 数据与缓存 ==================== */

    private Map<String, Object> project(Long projectId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT project_id, project_name, plan_start_date, plan_end_date, status " +
                        "FROM rdm_project WHERE project_id = ?", projectId);
        return rows.isEmpty() ? Map.of() : rows.get(0);
    }

    private List<Map<String, Object>> tasks(Long projectId) {
        return jdbcTemplate.queryForList(
                "SELECT t.task_id, t.task_name, t.status, t.progress, t.plan_start, t.plan_end, " +
                        "uo.user_realname AS owner_name FROM rdm_project_task t " +
                        "LEFT JOIN aoa_user uo ON uo.user_id = t.owner_id " +
                        "WHERE t.project_id = ? AND IFNULL(t.archived, 0) = 0 ORDER BY t.plan_end, t.task_id",
                projectId);
    }

    private List<Map<String, Object>> stages(Long projectId) {
        return jdbcTemplate.queryForList(
                "SELECT stage_id, stage_name, status, plan_start, plan_end FROM rdm_stage " +
                        "WHERE project_id = ? ORDER BY seq", projectId);
    }

    /** 规则结果的指纹：规则没变、计划没变，就不要重复花钱 */
    private String fingerprint(Map<String, Object> rule) {
        StringBuilder sb = new StringBuilder();
        sb.append(rule.get("score")).append('|');
        Object checks = rule.get("checks");
        if (checks instanceof List<?> list) {
            for (Object c : list) {
                if (!(c instanceof Map<?, ?> g)) continue;
                sb.append(g.get("checkType")).append(':').append(g.get("count")).append(':')
                        .append(g.get("severity")).append(';');
                Object items = g.get("items");
                if (items instanceof List<?> rows) {
                    for (Object r : rows) {
                        if (r instanceof Map<?, ?> m) sb.append(m.get("detail")).append(',');
                    }
                }
            }
        }
        return sb.toString();
    }

    private String cacheGet(String key) {
        List<String> values = jdbcTemplate.queryForList(
                "SELECT result FROM sheet_ai_cache WHERE cache_key = ?", String.class, key);
        return values.isEmpty() ? null : values.get(0);
    }

    private void cachePut(String key, String result, String model) {
        jdbcTemplate.update(
                "INSERT INTO sheet_ai_cache(cache_key, table_code, field_key, result, model) " +
                        "VALUES(?,?,?,?,?) ON DUPLICATE KEY UPDATE result = VALUES(result)",
                key, "PLAN_REVIEW", "ai_diagnosis", result, model);
    }

    /* ==================== 小工具 ==================== */

    private static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new BusinessException("计算缓存键失败：" + e.getMessage());
        }
    }

    private static int sizeOf(JSONArray array) {
        return array == null ? 0 : array.size();
    }

    private static String truncate(String text, int limit) {
        String s = text == null ? "" : text.trim();
        return s.length() > limit ? s.substring(0, limit) : s;
    }

    private static String taskLabel(String status) {
        return switch (status) {
            case "NOT_STARTED" -> "未开始";
            case "IN_PROGRESS", "DOING" -> "进行中";
            case "SUSPENDED" -> "已挂起";
            case "DONE" -> "已完成";
            default -> status;
        };
    }

    private static String stageLabel(String status) {
        return switch (status) {
            case "PASSED" -> "准出通过";
            case "BLOCKED" -> "门禁未通过";
            case "NOT_STARTED" -> "未开始";
            case "DOING" -> "进行中";
            default -> status;
        };
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static Long toLong(Object o) {
        return o == null ? null : Long.parseLong(String.valueOf(o));
    }
}
