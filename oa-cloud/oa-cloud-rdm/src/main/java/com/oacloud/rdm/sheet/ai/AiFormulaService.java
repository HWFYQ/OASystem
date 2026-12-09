package com.oacloud.rdm.sheet.ai;

import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.sheet.client.AiInternalClient;
import com.oacloud.rdm.sheet.support.SheetExpressionValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 自然语言 → 公式表达式。
 *
 * <p>模型只负责"翻译"，不负责"放行"：生成的表达式必须过 {@link SheetExpressionValidator}
 * 的白名单校验才算通过，没通过就把校验错误回给模型重试<b>一次</b>（多试只会多花钱，
 * 而且模型反复改同一个错通常越改越偏）。</p>
 *
 * <p>结果不自动落库：表达式会进 SQL 的 SELECT/WHERE，必须由人看一眼再保存。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiFormulaService {

    private static final String SYSTEM_PROMPT =
            "你是 MySQL 表达式生成器。你只输出一行可以直接拼进 SELECT 的表达式，不输出任何解释、不输出 SQL 语句。";

    /** 与 SheetExpressionValidator.ALLOWED_FUNCTIONS 保持一致，模型看到的就是真实放行范围 */
    private static final String FUNCTIONS =
            "IFNULL, COALESCE, IF, NULLIF, CAST, COUNT, SUM, AVG, MAX, MIN, ROUND, ABS, FLOOR, CEIL, CEILING, "
                    + "DATEDIFF, DATE_ADD, DATE_SUB, DATE_FORMAT, CURDATE, NOW, YEAR, MONTH, DAY, "
                    + "CONCAT, INSTR, LEFT, RIGHT, LENGTH, UPPER, LOWER, TRIM, SUBSTRING";

    private final JdbcTemplate jdbcTemplate;
    private final AiInternalClient aiClient;
    private final AiQuotaService quota;
    private final SheetExpressionValidator validator;

    public Map<String, Object> generate(Long userId, String tableCode, String naturalLanguage) {
        if (naturalLanguage == null || naturalLanguage.isBlank()) {
            throw new BusinessException("请用一句话描述你要算的东西");
        }
        Map<String, Object> table = table(tableCode);
        List<Map<String, Object>> fields = fields(tableCode);
        if (fields.isEmpty()) throw new BusinessException("表没有可引用字段：" + tableCode);

        String prompt = buildPrompt(str(table.get("table_name")), fields, naturalLanguage);
        String model = quota.model();

        quota.assertAvailable(userId, 1, AiQuotaService.TYPE_FORMULA);
        String first = clean(aiClient.generate(userId, SYSTEM_PROMPT, prompt));
        String error = check(first);
        int attempts = 1;
        String expression = first;

        if (error != null) {
            // 只重试一次：带上错误信息让模型自己纠偏，仍不过就如实返回失败
            quota.assertAvailable(userId, 1, AiQuotaService.TYPE_FORMULA);
            attempts = 2;
            String retry = prompt + "\n\n你上一次输出的是：\n" + first + "\n它没有通过校验：" + error
                    + "\n请按校验要求修正，只输出修正后的那一行表达式。";
            expression = clean(aiClient.generate(userId, SYSTEM_PROMPT, retry));
            error = check(expression);
        }

        quota.record(userId, AiQuotaService.TYPE_FORMULA, attempts, 0, prompt.length() + expression.length());
        log.info("[sheet] AI 生成公式 table={} valid={} attempts={}", tableCode, error == null, attempts);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tableCode", tableCode);
        out.put("expression", expression);
        out.put("valid", error == null);
        out.put("error", error);
        out.put("attempts", attempts);
        out.put("model", model);
        out.put("calls", attempts);
        out.put("quota", quota.quota(userId));
        return out;
    }

    /* ==================== 内部 ==================== */

    /** 过白名单；返回 null 表示通过 */
    private String check(String expression) {
        try {
            validator.validate("__ai_formula__", expression);
            return null;
        } catch (BusinessException e) {
            return e.getMessage();
        }
    }

    private String buildPrompt(String tableName, List<Map<String, Object>> fields, String requirement) {
        StringBuilder sb = new StringBuilder();
        sb.append("表：").append(tableName).append('\n');
        sb.append("可用的列（只能说这些列，右边是可以直接写进表达式的 SQL 片段）：\n");
        for (Map<String, Object> f : fields) {
            String column = str(f.get("source_column"));
            if (column.isBlank()) continue;
            sb.append("- ").append(str(f.get("field_name"))).append("（").append(str(f.get("field_type")))
                    .append("）：").append(column).append('\n');
        }
        sb.append("可用函数（其它函数一律不允许）：").append(FUNCTIONS).append('\n');
        sb.append("硬性要求：\n");
        sb.append("1. 只输出一行 MySQL 表达式，不要 SELECT/FROM/WHERE，不要分号，不要 markdown 代码块；\n");
        sb.append("2. 可能为空的列用 IFNULL 或 CASE 兜底，做除法前先判断分母不为 0；\n");
        sb.append("3. 整个表达式用一层括号包住，便于直接拼进 SELECT；\n");
        sb.append("4. 不要引用未列出的列，不要出现子查询以外的表名。\n");
        sb.append("示例（逾期天数）：(CASE WHEN t.status <> 'DONE' AND t.plan_end IS NOT NULL AND t.plan_end < CURDATE() ")
                .append("THEN DATEDIFF(CURDATE(), t.plan_end) ELSE 0 END)\n");
        sb.append("需求：").append(requirement);
        return sb.toString();
    }

    /** 清洗模型输出：去 markdown、去分号、合并换行、补一层括号 */
    private String clean(String raw) {
        String text = raw == null ? "" : raw.trim();
        text = text.replaceAll("(?s)^```[a-zA-Z]*", "").replaceAll("(?s)```\\s*$", "").trim();
        text = text.replaceAll("\\s+", " ");
        if (text.regionMatches(true, 0, "SELECT ", 0, 7)) text = text.substring(7).trim();
        while (text.endsWith(";")) text = text.substring(0, text.length() - 1).trim();
        if (!text.startsWith("(") && !text.isBlank()) text = "(" + text + ")";
        return text;
    }

    private Map<String, Object> table(String tableCode) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT table_id, table_code, table_name FROM sheet_table WHERE table_code = ? AND is_deleted = 0",
                tableCode);
        if (rows.isEmpty()) throw new BusinessException("表不存在：" + tableCode);
        return rows.get(0);
    }

    private List<Map<String, Object>> fields(String tableCode) {
        return jdbcTemplate.queryForList(
                "SELECT f.field_key, f.field_name, f.field_type, f.source_column FROM sheet_field f " +
                        "JOIN sheet_table t ON t.table_id = f.table_id " +
                        "WHERE t.table_code = ? AND f.is_deleted = 0 ORDER BY f.sort", tableCode);
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
