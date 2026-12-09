package com.oacloud.rdm.sheet.support;

import com.oacloud.common.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 字段表达式安全校验（LOOKUP / ROLLUP / FORMULA 都是"受控 SQL 表达式"）。
 *
 * <p>为什么不用完整 AST 求值器：这些表达式既要出现在 SELECT，也要能进 WHERE / ORDER BY，
 * 交给数据库算才能保证"筛选、排序、展示"三处口径一致；省掉的部分由本校验器补齐——
 * 表达式只能由管理员在元数据里配置，且必须过白名单才允许拼进 SQL。</p>
 *
 * <p>拦什么：语句注入（分号/注释）、危险关键字、非白名单函数、括号不配对。</p>
 */
@Component
public class SheetExpressionValidator {

    private static final Set<String> FORBIDDEN = Set.of(
            "INSERT", "UPDATE", "DELETE", "DROP", "ALTER", "CREATE", "TRUNCATE", "REPLACE", "RENAME",
            "GRANT", "REVOKE", "UNION", "EXEC", "EXECUTE", "SHUTDOWN", "PROCEDURE", "TRIGGER",
            "HANDLER", "LOAD_FILE", "OUTFILE", "DUMPFILE", "SLEEP", "BENCHMARK", "LOCK", "UNLOCK",
            "SET", "CALL", "DO"  // 注意：不含 SELECT / FROM / WHERE —— 子查询是允许的
    );

    private static final Set<String> ALLOWED_FUNCTIONS = Set.of(
            "IFNULL", "COALESCE", "IF", "NULLIF", "CAST",
            "COUNT", "SUM", "AVG", "MAX", "MIN", "ROUND", "ABS", "FLOOR", "CEIL", "CEILING",
            "DATEDIFF", "DATE_ADD", "DATE_SUB", "DATE_FORMAT", "CURDATE", "NOW", "YEAR", "MONTH", "DAY",
            "CONCAT", "INSTR", "LEFT", "RIGHT", "LENGTH", "UPPER", "LOWER", "TRIM", "SUBSTRING"
    );

    private static final Pattern FUNCTION = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*\\s*\\(");

    /** 校验不通过直接抛业务异常，绝不静默放行 */
    public void validate(String fieldKey, String expr) {
        if (expr == null || expr.isBlank()) return;

        if (expr.contains(";") || expr.contains("--") || expr.contains("/*") || expr.contains("*/")
                || expr.contains("#") || expr.contains("\\")) {
            throw new BusinessException("字段表达式含非法字符：" + fieldKey);
        }

        // 去掉字符串字面量后再做关键字/括号判断，避免把 'a)b' 当成括号
        String stripped = expr.replaceAll("'(?:[^']|'')*'", "''").replaceAll("\"(?:[^\"]|\"\")*\"", "\"\"");
        String upper = stripped.toUpperCase();

        for (String kw : FORBIDDEN) {
            if (containsWord(upper, kw)) {
                throw new BusinessException("字段表达式含禁止关键字 " + kw + "：" + fieldKey);
            }
        }

        Matcher m = FUNCTION.matcher(stripped);
        while (m.find()) {
            String fn = m.group().replaceAll("\\s*\\(", "").toUpperCase();
            if (!ALLOWED_FUNCTIONS.contains(fn)) {
                throw new BusinessException("字段表达式使用了未授权函数 " + fn + "：" + fieldKey);
            }
        }

        int depth = 0;
        for (char c : stripped.toCharArray()) {
            if (c == '(') depth++;
            else if (c == ')') depth--;
            if (depth < 0) break;
        }
        if (depth != 0) throw new BusinessException("字段表达式括号不配对：" + fieldKey);
    }

    private boolean containsWord(String upper, String word) {
        int idx = 0;
        while ((idx = upper.indexOf(word, idx)) >= 0) {
            boolean left = idx == 0 || !isWordChar(upper.charAt(idx - 1));
            int end = idx + word.length();
            boolean right = end >= upper.length() || !isWordChar(upper.charAt(end));
            if (left && right) return true;
            idx = end;
        }
        return false;
    }

    private boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }
}
