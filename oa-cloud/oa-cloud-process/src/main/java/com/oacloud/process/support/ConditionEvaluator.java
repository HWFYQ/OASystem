package com.oacloud.process.support;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.process.entity.Process;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 流程连线条件表达式求值器
 *
 * <p>支持语法：</p>
 * <pre>
 *   单条件：total_money &gt; 5000
 *   与：    days &gt;= 3 &amp;&amp; total_money &gt; 1000
 *   或：    dept_id == 3 || dept_id == 5
 *   括号：  (days &gt; 3 || hours &gt; 8) &amp;&amp; total_money &gt; 5000
 *   取反：  !(dept_id == 3)
 *   字符串：process_type == 'holiday'
 * </pre>
 *
 * <p>取值来源优先级：字面量 → 流程主表字段 → form_json 中的同名 key。</p>
 *
 * <p>解析失败一律返回 false（保守处理，走默认分支），不阻断流程推进。</p>
 */
@Slf4j
@Component
public class ConditionEvaluator {

    /* ==================== 对外入口 ==================== */

    /**
     * 求值条件表达式。空表达式返回 false。
     *
     * @param process 流程实例
     * @param expr    条件表达式
     * @return 条件是否成立
     */
    public boolean eval(Process process, String expr) {
        if (process == null || expr == null || expr.isBlank()) return false; // 没有流程或没有条件：视为不成立，走默认连线
        try {
            return evalOr(process, expr.trim()); // 从优先级最低的“或”层开始递归下降求值
        } catch (Exception ex) {
            log.warn("条件表达式求值失败，expr={}, err={}", expr, ex.getMessage()); // 记下坏表达式便于定位配置问题
            return false; // 解析失败一律 false，不让异常阻断流程推进
        }
    }

    /**
     * 语法校验：返回错误信息，合法时返回 null。
     * 供流程定义保存时提前拦截非法表达式。
     */
    public String validate(String expr) {
        if (expr == null || expr.isBlank()) return null; // 空条件合法：表示无条件直走
        String s = expr.trim(); // 去掉首尾空白，后面按字符下标扫描
        // 括号配平
        int depth = 0; // 当前嵌套深度：遇 '(' +1、遇 ')' -1
        boolean inQuote = false; // 是否正处在字符串字面量内部
        char quote = 0; // 记住是用单引号还是双引号开的头，只有同种引号才能闭合
        for (int i = 0; i < s.length(); i++) { // 从左到右逐字符扫描整条表达式
            char c = s.charAt(i); // 当前字符
            if (inQuote) { // 引号内部：只找配对的引号，其它字符（含括号、运算符）统统不当结构
                if (c == quote) inQuote = false; // 遇到同类引号表示字符串结束
                continue; // 字符串内部不参与括号配平
            }
            if (c == '\'' || c == '"') { inQuote = true; quote = c; continue; } // 记下引号类型，进入字符串内部
            if (c == '(') depth++; // 左括号让嵌套深度 +1
            else if (c == ')') {
                depth--; // 右括号让深度 -1，回到 0 表示这一层闭合
                if (depth < 0) return "括号不匹配：多余的 ')'"; // 深度变负说明右括号多出来一个
            }
        }
        if (inQuote) return "引号未闭合"; // 扫到末尾仍在字符串里，说明少了收尾引号
        if (depth != 0) return "括号不匹配：缺少 ')'"; // 深度没回到 0，说明少写了右括号
        // 是否存在取值为空的非法结构：叶子必须能找到比较运算符
        if (!hasCompare(s)) return "缺少比较运算符（支持 > >= < <= == !=）";
        return null;
    }

    /**
     * 语法校验的辅助方法：递归检查表达式每个叶子节点是否都含比较运算符。
     * 先按 || 拆、再按 && 拆，最后剥括号和取反号，剩下的必须能找到一个比较运算符，
     * 否则像 "days" 这种裸字段名保存后永远无法求值，要在保存时就拦下来。
     */
    private boolean hasCompare(String s) {
        if (splitTopLevel(s, "||").size() > 1) { // 顶层出现 ||：拆成多个“或”分支，每个分支都要合法
            for (String p : splitTopLevel(s, "||")) if (!hasCompare(p)) return false; // 任一分支不合法即整体不合法
            return true;
        }
        if (splitTopLevel(s, "&&").size() > 1) { // 顶层出现 &&：拆成多个“与”条件，逐个递归校验
            for (String p : splitTopLevel(s, "&&")) if (!hasCompare(p)) return false; // 同上，全部分支合法才返回 true
            return true;
        }
        String t = stripParen(s.trim()); // 去掉最外层多余括号再判断
        if (t.startsWith("!")) return hasCompare(t.substring(1)); // 剥掉取反号，继续校验里面的表达式
        return findOperator(t) != null; // 叶子节点必须能找到比较运算符（如 days > 3），否则不合法
    }

    /* ==================== 递归下降 ==================== */

    /**
     * 递归下降求值：优先级 || 最低 → && 次之 → 单目 ! 与括号 → 比较运算符最高。
     * 这三层结构对应数学上的 or/and/not 优先级，保证 "a || b && c" 被解析成 "a || (b && c)"。
     */
    private boolean evalOr(Process p, String e) {
        List<String> parts = splitTopLevel(e, "||"); // 先按顶层 || 切，括号内的 || 不切
        if (parts.size() > 1) { // 切出多段说明这是“或”表达式
            // 或运算：任一分支成立即整体成立，短路返回
            for (String part : parts) {
                if (evalAnd(p, part)) return true; // 某一段成立就整体成立，后面的不再求值
            }
            return false; // 所有分支都不成立
        }
        return evalAnd(p, e); // 没有顶层 ||，交给“与”层继续
    }

    /** 与运算层：按顶层 && 切开后逐个求值，任一为 false 立即返回（短路） */
    private boolean evalAnd(Process p, String e) {
        List<String> parts = splitTopLevel(e, "&&"); // 只在顶层按 && 拆，括号里的 && 不会被切
        if (parts.size() > 1) {
            // 与运算：任一分支不成立即整体不成立，短路返回
            for (String part : parts) {
                if (!evalUnary(p, part)) return false; // 逐段求值，遇到 false 立即结束
            }
            return true; // 所有分段都为 true 才算整体成立
        }
        return evalUnary(p, e); // 没有顶层 &&，往下走单目/比较层
    }

    /** 处理单目取反与冗余括号，剥干净后交给比较运算 */
    private boolean evalUnary(Process p, String e) {
        String s = stripParen(e.trim()); // 先去掉包住整个表达式的多余括号
        // 取反号递归作用在剩余表达式上，支持 !(a > 1) 这类写法
        if (s.startsWith("!")) return !evalUnary(p, s.substring(1)); // 剥掉 ! 后对里面求值再取反
        // 去掉外层括号后仍含逻辑连接符，回退到顶层重新切分
        if (splitTopLevel(s, "||").size() > 1 || splitTopLevel(s, "&&").size() > 1) {
            return evalOr(p, s); // 括号里留有 || / &&：回到“或”层重新解析
        }
        return evalCompare(p, s); // 已经是最小单元（左值 运算符 右值）
    }

    /** 反复剥离最外层冗余括号：(a > 1) -> a > 1 */
    private String stripParen(String s) {
        String cur = s.trim(); // 去掉首尾空白
        while (cur.startsWith("(") && matchingClose(cur) == cur.length() - 1) { // 首字符 '(' 且与最后的 ')' 恰好配对
            cur = cur.substring(1, cur.length() - 1).trim(); // 砍掉这对括号，继续看里面是否还包着一层
        }
        return cur;
    }

    /** 返回与首个 '(' 配对的 ')' 下标，不配对返回 -1 */
    private int matchingClose(String s) {
        int depth = 0; // 括号嵌套深度
        for (int i = 0; i < s.length(); i++) { // 从头往后找
            char c = s.charAt(i);
            if (c == '(') depth++; // 进入下一层
            else if (c == ')') {
                depth--; // 退出一层
                if (depth == 0) return i; // 深度回到 0：这就是与首个 '(' 配对的位置
            }
        }
        return -1; // 扫完都没配对上
    }

    /** 按顶层分隔符切分，忽略括号内与引号内的内容 */
    private List<String> splitTopLevel(String e, String delim) {
        List<String> out = new ArrayList<>(); // 存切分后的各段
        int depth = 0; // 括号深度：>0 表示当前在括号内部，不做切分
        char quote = 0; // 非 0 表示正处在字符串内部
        int start = 0; // 当前这一段的起始下标
        for (int i = 0; i < e.length(); i++) { // 逐字符扫描
            char c = e.charAt(i);
            if (quote != 0) { // 字符串内部：忽略分隔符
                if (c == quote) quote = 0; // 遇到同类引号，字符串结束
                continue;
            }
            if (c == '\'' || c == '"') { quote = c; continue; } // 进入字符串
            if (c == '(') { depth++; continue; } // 进入括号层
            if (c == ')') { depth--; continue; } // 退出括号层
            if (depth == 0 && e.startsWith(delim, i)) { // 只有处于顶层（不在括号/引号内）才当作分隔符
                out.add(e.substring(start, i)); // 把分隔符之前那段收进结果
                i += delim.length() - 1; // 跳过整个分隔符（如 && 是 2 个字符），避免下次循环重复命中
                start = i + 1; // 下一段的起点
            }
        }
        out.add(e.substring(start)); // 收尾：最后一个分隔符之后剩下的那段
        return out;
    }

    /* ==================== 比较 ==================== */

    /**
     * 求单个比较表达式：拆出左右操作数和运算符后做比较。
     * 左右任一为空都返回 false，防止 "days >" 这种残缺表达式误判。
     */
    private boolean evalCompare(Process p, String e) {
        String[] hit = findOperator(e); // 找比较运算符：hit[0]=运算符，hit[1]=左原文，hit[2]=右原文
        if (hit == null) return false; // 找不到运算符（如裸字段名）视为不成立
        String left = hit[1].trim(); // 左操作数原文，如 "total_money"
        String right = hit[2].trim(); // 右操作数原文，如 "5000" 或 "'holiday'"
        if (left.isEmpty() || right.isEmpty()) return false; // 缺左或缺右的残表达式直接判 false
        return compare(token(p, left), token(p, right), hit[0]); // 先把两边解析成具体值，再按运算符比较
    }

    /**
     * 在顶层查找比较运算符，双字符优先避免 '&gt;=' 被 '&gt;' 截断。
     *
     * @return [运算符, 左表达式, 右表达式]，未找到返回 null
     */
    private String[] findOperator(String s) {
        int depth = 0; // 括号深度：只在顶层找运算符，括号里的不算
        char quote = 0; // 非 0 表示在字符串内部，引号里的 > < 等不算运算符
        for (int i = 0; i < s.length(); i++) { // 从左到右扫描
            char c = s.charAt(i);
            if (quote != 0) { // 字符串内部
                if (c == quote) quote = 0; // 引号闭合
                continue;
            }
            if (c == '\'' || c == '"') { quote = c; continue; } // 进入字符串
            if (c == '(') { depth++; continue; } // 进入括号层
            if (c == ')') { depth--; continue; } // 退出括号层
            if (depth != 0) continue; // 括号内部不参与运算符识别
            if (i + 2 <= s.length()) { // 先看两个字符，避免 >=、<= 被单字符规则拆坏
                String two = s.substring(i, i + 2); // 取当前位置及下一个字符
                if (">=".equals(two) || "<=".equals(two) || "==".equals(two) || "!=".equals(two)) { // 四种双字符运算符
                    // 返回 [运算符, 运算符左边的原文, 运算符右边的原文]
                    return new String[]{two, s.substring(0, i), s.substring(i + 2)};
                }
            }
            if (c == '>' || c == '<' || c == '=') { // 单字符运算符，右边从 i+1 开始切
                return new String[]{String.valueOf(c), s.substring(0, i), s.substring(i + 1)};
            }
        }
        return null; // 整条表达式里没有比较运算符
    }

    /**
     * 比较两个值：能转数字就按数字比，都是布尔按布尔比，其余按字符串字典序比。
     * 这种"宽松比较"是为了兼容 form_json 里的值可能是字符串 "3" 而流程字段是数字 3。
     */
    private boolean compare(Object lv, Object rv, String op) {
        if (lv == null && rv == null) { // 左右都是空值
            return "==".equals(op) || "=".equals(op); // 两边都空视为相等：只有等于成立，其余运算符都 false
        }
        if (lv == null || rv == null) { // 只有一边为空
            return "!=".equals(op); // 一边空一边有值：只按“不等于”成立
        }
        Double ln = toDouble(lv); // 左值尝试转数字，转不了为 null
        Double rn = toDouble(rv); // 右值尝试转数字，转不了为 null
        int cmp; // 比较结果：负数=左小，0=相等，正数=左大
        if (ln != null && rn != null) { // 两边都能转数字：按数值大小比
            cmp = Double.compare(ln, rn);
        } else if (lv instanceof Boolean lb && rv instanceof Boolean rb) { // 两边都是布尔：false < true
            cmp = Boolean.compare(lb, rb);
        } else { // 其它情况（字符串等）：按字典序比
            cmp = String.valueOf(lv).compareTo(String.valueOf(rv));
        }
        // 把 cmp（左值相对右值的大小关系）套到具体运算符上；未知运算符一律 false
        return switch (op) {
            case ">" -> cmp > 0;
            case ">=" -> cmp >= 0;
            case "<" -> cmp < 0;
            case "<=" -> cmp <= 0;
            case "==", "=" -> cmp == 0;
            case "!=" -> cmp != 0;
            default -> false;
        };
    }

    /* ==================== 取值 ==================== */

    /**
     * 解析单个操作数（左值或右值）。
     * 顺序很重要：带引号的是字符串字面量，true/false/null 是关键字，纯数字是数值，
     * 剩下的才当作字段名去查——否则 "3" 会被误当成 form_json 里叫 3 的字段。
     */
    private Object token(Process p, String t) {
        String s = t.trim(); // 去掉操作数两侧空白
        if (s.length() >= 2) { // 至少两个字符才可能是带引号的字符串
            char a = s.charAt(0); // 首字符
            char b = s.charAt(s.length() - 1); // 末字符
            if ((a == '\'' && b == '\'') || (a == '"' && b == '"')) { // 首尾是同种引号：字符串字面量
                return s.substring(1, s.length() - 1); // 去掉两层引号，返回里面的内容
            }
        }
        if ("true".equalsIgnoreCase(s)) return Boolean.TRUE; // 布尔字面量 true
        if ("false".equalsIgnoreCase(s)) return Boolean.FALSE; // 布尔字面量 false
        if ("null".equalsIgnoreCase(s)) return null; // null 字面量
        if (isNumeric(s)) return Double.parseDouble(s); // 纯数字：按数值处理，避免 "3" 被当成字段名
        return field(p, s); // 剩下的才当字段名，去流程主表或 form_json 取值
    }

    /**
     * 按字段名取流程实例的值：先匹配流程主表内置字段（含下划线与驼峰两种写法），
     * 都不匹配再到 form_json 里按同名 key 找。
     */
    private Object field(Process p, String name) {
        // 内置字段用 switch 精确匹配；每种字段同时接受下划线（SQL 习惯）与驼峰（Java 习惯）两种写法
        return switch (name) {
            case "total_money", "totalMoney" -> p.getTotalMoney(); // 报销/出差总金额
            case "days" -> p.getDays(); // 请假/出差天数
            case "hours" -> p.getHours(); // 加班时长
            case "dept_id", "deptId" -> p.getDeptId(); // 申请人部门
            case "user_id", "userId" -> p.getUserId(); // 申请人
            case "process_type", "processType" -> p.getProcessType(); // 业务类型（holiday/bursement…）
            case "status_key", "statusKey" -> p.getStatusKey(); // 流程状态 1~5
            case "def_id", "defId" -> p.getDefId(); // 流程定义ID
            default -> fromFormJson(p, name); // 主表没有的字段：去 form_json 里找同名 key
        };
    }

    /** 从 form_json 里按 key 取值；JSON 为空或格式损坏时返回 null，让比较逻辑走 null 分支。 */
    private Object fromFormJson(Process p, String name) {
        String fj = p.getFormJson(); // 表单专属字段整体序列化后的 JSON 字符串
        if (fj == null || fj.isBlank()) return null; // 没有表单数据：直接返回 null，交给 null 比较分支
        try {
            JSONObject obj = JSON.parseObject(fj); // 把 JSON 字符串解析成对象
            return obj == null ? null : obj.get(name); // 解析成功就按字段名取值，解析出 null 也返回 null
        } catch (Exception ignore) {
            return null; // JSON 格式损坏：吞掉异常返回 null，不能让坏数据阻断流程
        }
    }

    /** 判断字符串能否转成数字（决定按数值比较还是按字典序比较） */
    private boolean isNumeric(String s) {
        if (s.isEmpty()) return false; // 空串不是数字
        try {
            Double.parseDouble(s); // 能成功解析就是数字（含整数、小数、负数、科学计数法）
            return true;
        } catch (NumberFormatException e) {
            return false; // 解析失败说明不是数字
        }
    }

    /** 把值尽量转成 Double 用于数值比较；转不了返回 null，由调用方退回字符串比较。 */
    private Double toDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue(); // 本来就是数字类型：直接取 double 值
        if (v instanceof String s && isNumeric(s.trim())) return Double.parseDouble(s.trim()); // 字符串形式数字：转成 Double
        return null; // 其它类型（布尔、日期等）不按数字比较
    }
}