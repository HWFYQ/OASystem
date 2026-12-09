package com.oacloud.rdm.sheet.ai;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.sheet.client.AiInternalClient;
import com.oacloud.rdm.sheet.client.RdmInternalClient;
import com.oacloud.rdm.sheet.metadata.SheetAccessService;
import com.oacloud.rdm.sheet.metadata.SheetMetaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * AI 字段执行器：对选中的行调用模型生成字段值。
 *
 * <p>四个必须守住的点：
 * <ol>
 *   <li><b>不碰业务表</b>：生成结果落 {@code sheet_ai_value}（表格层派生数据），
 *       业务表仍然只由 Adapter 写；</li>
 *   <li><b>不重复花钱</b>：输入内容哈希没变就直接用上次结果（缓存 + 已有值双重短路）；</li>
 *   <li><b>不超额度</b>：先算出真正需要调用的行数，再一次性校验额度；</li>
 *   <li><b>不整批失败</b>：单行调用失败只计数并留首条错误，其余行照常完成。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiFieldExecutor {

    private static final String SYSTEM_PROMPT =
            "你是企业研发管理系统的数据助手。严格按要求输出：只给结果本身，不要解释、不要加引号、不要 markdown 标记。";

    private final JdbcTemplate jdbcTemplate;
    private final SheetMetaService meta;
    private final SheetAccessService access;
    private final PermissionGuard permissionGuard;
    private final AiInternalClient aiClient;
    private final AiQuotaService quota;
    private final RdmInternalClient rdmClient;

    /**
     * @param recordIds 要生成的行 id（必填：不从全表兜底，避免一次误操作打光额度）
     * @param force     true = 输入没变也重算；false = 输入变了才重算
     */
    public Map<String, Object> run(Long userId, String tableCode, String fieldKey,
                                   List<Long> recordIds, boolean force) {
        Map<String, Object> table = meta.table(tableCode);
        // AI 字段会读整行内容并写回生成值，按"写数据"要求表级权限，
        // 否则一个私有表可以被别人用 AI 字段把内容"读"出来
        access.requireWrite(table, userId, permissionGuard.permissionCodes(userId));
        long tableId = Long.parseLong(String.valueOf(table.get("table_id")));
        Map<String, Object> field = meta.field(tableId, fieldKey);
        if (field == null) throw new BusinessException("字段不存在：" + fieldKey);
        if (!"AI".equals(str(field.get("field_type")))) {
            throw new BusinessException("该字段不是 AI 字段：" + fieldKey);
        }

        JSONObject cfg = meta.json(field.get("config"));
        String prompt = cfg.getString("prompt");
        if (prompt == null || prompt.isBlank()) throw new BusinessException("AI 字段未配置提示词：" + fieldKey);
        String resultType = cfg.getString("resultType") == null ? "TEXT" : cfg.getString("resultType").toUpperCase();
        int maxInputChars = cfg.getIntValue("maxInputChars") <= 0 ? 1200 : cfg.getIntValue("maxInputChars");

        if (recordIds == null || recordIds.isEmpty()) {
            throw new BusinessException("请先选择要生成的行");
        }
        int maxRows = quota.fieldMaxRows();
        if (recordIds.size() > maxRows) {
            throw new BusinessException("单次最多生成 " + maxRows + " 行，请分页执行");
        }

        JSONObject tableConfig = meta.tableConfig(table);
        String from = tableConfig.getString("from");
        String pk = tableConfig.getString("pk");
        if (from == null || from.isBlank() || pk == null || pk.isBlank()) {
            throw new BusinessException("表配置缺少 from / pk：" + tableCode);
        }

        /* ---------- 输入字段 → SELECT 表达式 ---------- */
        JSONArray inputFields = cfg.getJSONArray("inputFields");
        if (inputFields == null || inputFields.isEmpty()) {
            throw new BusinessException("AI 字段没有配置输入字段：" + fieldKey);
        }
        StringBuilder select = new StringBuilder(pk).append(" AS _id");
        List<String> labels = new ArrayList<>();
        List<String> valueAliases = new ArrayList<>();
        for (int i = 0; i < inputFields.size(); i++) {
            String key = inputFields.getString(i);
            Map<String, Object> f = meta.field(tableId, key);
            if (f == null) continue;
            String expr = str(f.get("source_column"));
            if (expr.isBlank()) continue;   // AI / 无物理列的字段不能当输入
            String alias = "__in" + labels.size();
            select.append(", ").append(expr).append(" AS `").append(alias).append("`");
            labels.add(str(f.get("field_name")));
            valueAliases.add(alias);
            // USER 字段取姓名，否则模型只能看到一串数字 id
            JSONObject fcfg = meta.json(f.get("config"));
            String display = fcfg.getString("displayExpr");
            if ("USER".equals(str(f.get("field_type"))) && display != null && !display.isBlank()) {
                select.append(", ").append(display).append(" AS `").append(alias).append("_name`");
            }
        }
        if (labels.isEmpty()) throw new BusinessException("AI 字段的输入字段都没有对应列：" + fieldKey);

        // 行级可见：MAPPED 表按项目的可见范围再收一层，防止传别人的 recordId 越权生成
        StringBuilder scope = new StringBuilder();
        List<Object> args = new ArrayList<>(recordIds);
        if ("RDM_PROJECT".equals(str(table.get("scope_type")))) {
            List<Long> visible = rdmClient.visibleProjectIds(userId);
            if (visible.isEmpty()) throw new BusinessException("没有可见的研发项目，无法生成");
            String column = tableConfig.getString("projectFilter");
            if (column == null || column.isBlank()) column = "t.project_id";
            scope.append(" AND ").append(column).append(" IN (")
                    .append(String.join(",", visible.stream().map(v -> "?").toList())).append(")");
            args.addAll(visible);
        }
        List<Map<String, Object>> rawRows = jdbcTemplate.queryForList(
                "SELECT " + select + " FROM " + from + " WHERE " + pk + " IN ("
                        + String.join(",", recordIds.stream().map(id -> "?").toList()) + ")" + scope,
                args.toArray());

        /* ---------- 逐行组装 prompt，能命中缓存的先挑出来 ---------- */
        String model = quota.model();
        boolean cacheOn = quota.cacheEnabled();
        Map<Long, String> existsHash = existingHashes(tableCode, fieldKey, recordIds);

        List<Map<String, Object>> pending = new ArrayList<>();   // 需要真实调用
        int cached = 0;
        int skipped = 0;
        for (Map<String, Object> row : rawRows) {
            long recordId = Long.parseLong(String.valueOf(row.get("_id")));
            String inputText = renderInput(labels, valueAliases, row, maxInputChars);
            // 哈希要把提示词算进去：改了提示词，同样的输入也应该重算
            String inputHash = sha256(prompt + "|" + inputText);
            row.put("__hash", inputHash);
            row.put("__record", recordId);
            row.put("__input", inputText);

            if (!force && inputHash.equals(existsHash.get(recordId))) {
                skipped++;
                continue;
            }
            String cacheKey = sha256(tableCode + "|" + fieldKey + "|" + resultType + "|" + model
                    + "|" + prompt + "|" + inputText);
            row.put("__cacheKey", cacheKey);
            String hit = cacheOn ? cacheGet(cacheKey) : null;
            if (hit != null) {
                saveValue(tableCode, recordId, fieldKey, hit, inputHash, cacheKey, model);
                cached++;
            } else {
                pending.add(row);
            }
        }

        /* ---------- 额度校验：只按真正要调用的行数算 ---------- */
        if (!pending.isEmpty()) quota.assertAvailable(userId, pending.size(), AiQuotaService.TYPE_FIELD);

        /* ---------- 调用模型 ---------- */
        int generated = 0;
        int failed = 0;
        int chars = 0;
        String firstError = null;
        for (Map<String, Object> row : pending) {
            try {
                String raw = aiClient.generate(userId, buildSystemPrompt(resultType, cfg),
                        str(row.get("__input")));
                chars += str(row.get("__input")).length() + raw.length();
                String value = normalize(raw, resultType, cfg);
                String cacheKey = str(row.get("__cacheKey"));
                long recordId = (Long) row.get("__record");
                saveValue(tableCode, recordId, fieldKey, value, str(row.get("__hash")), cacheKey, model);
                if (cacheOn) cachePut(cacheKey, tableCode, fieldKey, value, model);
                generated++;
            } catch (Exception e) {
                failed++;
                if (firstError == null) firstError = e.getMessage();
                log.warn("[sheet] AI 字段生成失败 table={} field={} record={} err={}",
                        tableCode, fieldKey, row.get("__record"), e.getMessage());
            }
        }
        quota.record(userId, AiQuotaService.TYPE_FIELD, generated, cached, chars);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tableCode", tableCode);
        out.put("fieldKey", fieldKey);
        out.put("fieldName", str(field.get("field_name")));
        out.put("resultType", resultType);
        out.put("rows", rawRows.size());
        out.put("generated", generated);
        out.put("cached", cached);
        out.put("skipped", skipped);
        out.put("failed", failed);
        out.put("calls", generated);
        out.put("chars", chars);
        out.put("firstError", firstError);
        out.put("model", model);
        out.put("quota", quota.quota(userId));
        log.info("[sheet] AI 字段执行完成 table={} field={} 生成={} 缓存={} 跳过={} 失败={}",
                tableCode, fieldKey, generated, cached, skipped, failed);
        return out;
    }

    /** AI 字段清单（供前端面板选择，不猜字段） */
    public List<Map<String, Object>> fields(String tableCode) {
        return jdbcTemplate.queryForList(
                "SELECT f.field_key, f.field_name, f.config, " +
                        "(SELECT COUNT(*) FROM sheet_ai_value v WHERE v.table_code = t.table_code " +
                        "  AND v.field_key = f.field_key) AS generated " +
                        "FROM sheet_field f JOIN sheet_table t ON t.table_id = f.table_id " +
                        "WHERE t.table_code = ? AND f.field_type = 'AI' AND f.is_deleted = 0 ORDER BY f.sort",
                tableCode);
    }

    /* ==================== 组装 ==================== */

    /** 把一行数据渲染成"字段名：值"清单，超长直接截断（不截断会把 Token 预算吃光） */
    private String renderInput(List<String> labels, List<String> aliases, Map<String, Object> row, int maxChars) {
        StringBuilder sb = new StringBuilder("任务数据：\n");
        for (int i = 0; i < labels.size(); i++) {
            Object value = row.get(aliases.get(i) + "_name");
            if (value == null) value = row.get(aliases.get(i));
            if (value == null || String.valueOf(value).isBlank()) continue;
            sb.append("- ").append(labels.get(i)).append("：").append(value).append('\n');
        }
        String text = sb.toString();
        return text.length() > maxChars ? text.substring(0, maxChars) : text;
    }

    private String buildSystemPrompt(String resultType, JSONObject cfg) {
        StringBuilder sb = new StringBuilder(SYSTEM_PROMPT);
        if ("SELECT".equals(resultType)) {
            JSONArray options = cfg.getJSONArray("options");
            if (options != null) {
                List<String> values = new ArrayList<>();
                for (int i = 0; i < options.size(); i++) values.add(options.getJSONObject(i).getString("value"));
                sb.append(" 只能输出下面其中一个值，不要输出别的字：").append(String.join(" / ", values)).append("。");
            }
        } else if ("NUMBER".equals(resultType)) {
            sb.append(" 只输出一个数字，不要单位、不要文字。");
        }
        return sb.toString();
    }

    /** 结果归一：SELECT 必须落到选项值上，否则前端没法着色 */
    private String normalize(String raw, String resultType, JSONObject cfg) {
        String text = raw == null ? "" : raw.trim();
        text = text.replaceAll("^```[a-zA-Z]*", "").replaceAll("```\\s*$", "").trim();
        text = text.replaceAll("^[\"'“”‘’]+|[\"'“”‘’]+$", "").trim();

        if ("SELECT".equals(resultType)) {
            JSONArray options = cfg.getJSONArray("options");
            if (options != null) {
                for (int i = 0; i < options.size(); i++) {
                    JSONObject o = options.getJSONObject(i);
                    String value = o.getString("value");
                    String label = o.getString("label");
                    String upper = text.toUpperCase();
                    if (upper.equals(String.valueOf(value).toUpperCase())
                            || (label != null && text.contains(label))
                            || upper.contains(String.valueOf(value).toUpperCase())) {
                        return value;
                    }
                }
            }
            return text;
        }
        if ("NUMBER".equals(resultType)) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("-?\\d+(\\.\\d+)?").matcher(text);
            return m.find() ? m.group() : text;
        }
        return text.length() > 200 ? text.substring(0, 200) : text;
    }

    /* ==================== 存取 ==================== */

    private Map<Long, String> existingHashes(String tableCode, String fieldKey, List<Long> recordIds) {
        Map<Long, String> out = new HashMap<>();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT record_id, input_hash FROM sheet_ai_value WHERE table_code = ? AND field_key = ? " +
                        "AND record_id IN (" + String.join(",", recordIds.stream().map(id -> "?").toList()) + ")",
                concat(tableCode, fieldKey, recordIds));
        for (Map<String, Object> row : rows) {
            out.put(Long.parseLong(String.valueOf(row.get("record_id"))), str(row.get("input_hash")));
        }
        return out;
    }

    private void saveValue(String tableCode, long recordId, String fieldKey, String value,
                           String inputHash, String cacheKey, String model) {
        jdbcTemplate.update(
                "INSERT INTO sheet_ai_value(table_code, record_id, field_key, value, input_hash, cache_key, model) " +
                        "VALUES(?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE value = VALUES(value), " +
                        "input_hash = VALUES(input_hash), cache_key = VALUES(cache_key), model = VALUES(model)",
                tableCode, recordId, fieldKey, value, inputHash, cacheKey, model);
    }

    private String cacheGet(String cacheKey) {
        List<String> values = jdbcTemplate.queryForList(
                "SELECT result FROM sheet_ai_cache WHERE cache_key = ?", String.class, cacheKey);
        if (values.isEmpty()) return null;
        jdbcTemplate.update("UPDATE sheet_ai_cache SET hit_count = hit_count + 1, last_hit_time = NOW() " +
                "WHERE cache_key = ?", cacheKey);
        return values.get(0);
    }

    private void cachePut(String cacheKey, String tableCode, String fieldKey, String value, String model) {
        jdbcTemplate.update(
                "INSERT INTO sheet_ai_cache(cache_key, table_code, field_key, result, model) VALUES(?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE result = VALUES(result)", cacheKey, tableCode, fieldKey, value, model);
    }

    private Object[] concat(String a, String b, List<Long> ids) {
        List<Object> args = new ArrayList<>();
        args.add(a);
        args.add(b);
        args.addAll(ids);
        return args.toArray();
    }

    private static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new BusinessException("计算内容哈希失败：" + e.getMessage());
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
