package com.oacloud.rdm.sheet.metadata;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.sheet.support.SheetExpressionValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 字段配置（P4a）：字段 CRUD 的校验与落库。
 *
 * <p>这个类最重要的职责是<b>守住 source_column</b>。字段定义里的 source_column 会被直接拼进
 * SELECT，前端一旦能自由填写就等于开放了注入入口。所以这里的规则是：
 * <ol>
 *   <li>来源只有一个——表注册配置 {@code from} 里真实存在的 "别名.列名"，由后端解析后做白名单比对，
 *       前端传什么都要过这道闸；</li>
 *   <li>表达式字段（FORMULA）不接受前端给的 SQL，只接受 whitelist 校验过的表达式，由后端自己包成
 *       {@code (表达式)}；</li>
 *   <li>AI 字段根本没有 source_column，值走 sheet_ai_value。</li>
 * </ol>
 *
 * <p>另外两个连带责任：新增字段要同步进视图的列白名单（否则视图里看不见），删除字段要从所有视图
 * 摘掉（否则白名单残留死 key，前端渲染空列），并清掉它的派生数据。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SheetFieldService {

    /** 界面可配置的字段类型：已实现渲染与查询的那些，没实现的不给配 */
    private static final Set<String> TYPES = Set.of(
            "TEXT", "NUMBER", "DATE", "SELECT", "USER", "PROGRESS", "AI", "FORMULA");
    private static final Set<String> RESULT_TYPES = Set.of("TEXT", "NUMBER", "SELECT");
    private static final Set<String> RESERVED_KEYS = Set.of(
            "_id", "_version", "_color", "_group", "_isGroup");
    private static final Pattern KEY_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{1,40}$");
    private static final Pattern FROM_PATTERN = Pattern.compile(
            "(?:FROM|JOIN)\\s+([A-Za-z0-9_]+)\\s+([A-Za-z0-9_]+)", Pattern.CASE_INSENSITIVE);

    /**
     * 凭据类列一律不可作为字段来源。
     * from 里的 aoa_user 带 password 列——放进来等于给所有人一个"读密码哈希"的列。
     */
    private static final Set<String> SENSITIVE_COLUMNS = Set.of(
            "password", "passwd", "pwd", "salt", "token", "secret", "api_key", "apikey",
            "private_key", "credential", "access_key", "refresh_token");

    private final JdbcTemplate jdbcTemplate;
    private final SheetMetaService meta;
    private final SheetAccessService access;
    private final SheetExpressionValidator validator;

    /*
     * 字段配置是"改表结构"，必须过表级权限：
     * sheet:field:manage 只说明"这个人有改字段的功能权限"，
     * 不说明"他能改这张表"——否则拿到一个全局码就能改别人私有表的列，
     * 以及把某列 perm_codes 改成空来绕过列级保护。
     */
    private Map<String, Object> tableForManage(String tableCode, Long userId, List<String> permCodes) {
        Map<String, Object> table = meta.table(tableCode);
        access.requireManage(table, userId, permCodes);
        return table;
    }

    /* ==================== 读 ==================== */

    /**
     * 字段管理列表：不过滤列权限（表管理员要看得到全部），附带来源列是否仍在白名单里。
     *
     * <p>必须 {@code requireManage} 而不是 {@code requireRead}：这个接口故意跳过列级过滤，
     * 用读权限放行就等于把 {@code perm_codes} 藏起来的列名全列给只读用户看——
     * 列名本身不是数据，但它泄露了"这张表还有哪些你无权看到的列"，也和前端
     * 只有 canManage 才显示入口的行为对不上。接口该和界面同一口径。</p>
     */
    public Map<String, Object> console(Long userId, List<String> permCodes, String tableCode) {
        Map<String, Object> table = tableForManage(tableCode, userId, permCodes);
        long tableId = longOf(table.get("table_id"));
        Set<String> allowed = allowedColumns(table);
        List<Map<String, Object>> fields = jdbcTemplate.queryForList(
                "SELECT field_id, field_key, field_name, group_name, group_sort, field_type, source_column, " +
                        "config, expression, depends, sort, is_primary, is_required, is_writable, perm_codes " +
                        "FROM sheet_field WHERE table_id = ? AND is_deleted = 0 ORDER BY sort, field_id", tableId);

        // 视图引用计数：删字段前得让人知道会影响哪些视图
        Map<String, Integer> usedInViews = viewUsage(tableId);
        for (Map<String, Object> f : fields) {
            String key = str(f.get("field_key"));
            f.put("usedInViews", usedInViews.getOrDefault(key, 0));
            String source = str(f.get("source_column"));
            f.put("sourceValid", source.isBlank() || allowed.contains(source) || "AI".equals(str(f.get("field_type")))
                    || isExpressionType(str(f.get("field_type"))));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tableCode", str(table.get("table_code")));
        out.put("tableName", str(table.get("table_name")));
        out.put("sourceType", str(table.get("source_type")));
        out.put("fields", fields);
        out.put("types", TYPES);
        return out;
    }

    /**
     * 可选的业务列：把表配置 from 里参与的表（主表 + JOIN 表）的真实列全部列出来。
     * 前端只从这份清单里挑，不写 SQL。
     */
    public List<Map<String, Object>> columns(Long userId, List<String> permCodes, String tableCode) {
        // 同 console：这是"加字段时挑源列"的前置接口，只在字段配置界面用，
        // 却会列出物理表的全部列名——读权限放行等于把 perm_codes 藏起来的列又报了一遍
        Map<String, Object> table = tableForManage(tableCode, userId, permCodes);
        long tableId = longOf(table.get("table_id"));
        JSONObject cfg = meta.tableConfig(table);
        String from = cfg.getString("from");
        String pk = cfg.getString("pk");
        if (from == null || from.isBlank()) throw new BusinessException("表未配置文件来源，无法列出列");

        // 已占用的列：同一个 source_column 不允许被两个字段引用（否则两个列显示同一个值）
        Map<String, String> taken = new HashMap<>();
        for (Map<String, Object> f : jdbcTemplate.queryForList(
                "SELECT field_key, source_column FROM sheet_field WHERE table_id = ? AND is_deleted = 0", tableId)) {
            String source = str(f.get("source_column"));
            if (!source.isBlank() && !isExpressionType(str(f.get("field_type")))) {
                taken.put(source, str(f.get("field_key")));
            }
        }

        String pkAlias = pk != null && pk.contains(".") ? pk.substring(0, pk.indexOf('.')) : "";
        List<Map<String, Object>> out = new ArrayList<>();
        Matcher m = FROM_PATTERN.matcher(from);
        while (m.find()) {
            String sourceTable = m.group(1);
            String alias = m.group(2);
            List<Map<String, Object>> cols = jdbcTemplate.queryForList(
                    "SELECT COLUMN_NAME, DATA_TYPE, COLUMN_COMMENT FROM information_schema.columns " +
                            "WHERE table_schema = DATABASE() AND table_name = ? ORDER BY ORDINAL_POSITION",
                    sourceTable);
            for (Map<String, Object> c : cols) {
                String column = str(c.get("COLUMN_NAME"));
                if (sensitive(column)) continue;
                String expr = alias + "." + column;
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("column", column);
                item.put("expr", expr);
                item.put("table", sourceTable);
                item.put("alias", alias);
                item.put("dataType", str(c.get("DATA_TYPE")));
                item.put("comment", str(c.get("COLUMN_COMMENT")));
                item.put("suggestType", suggestType(str(c.get("DATA_TYPE"))));
                item.put("usedBy", taken.get(expr));
                // 只有主表的列能被写回：JOIN 表是展示用的
                item.put("writable", alias.equals(pkAlias));
                out.add(item);
            }
        }
        return out;
    }

    /* ==================== 写 ==================== */

    /**
     * 新增字段。
     *
     * @param viewId 非空时把新字段加进该视图的列白名单（用户正在看的视图里立刻就看得见）
     */
    public Map<String, Object> create(Long userId, List<String> permCodes, String tableCode,
                                      Map<String, Object> body, Long viewId) {
        Map<String, Object> table = tableForManage(tableCode, userId, permCodes);
        long tableId = longOf(table.get("table_id"));

        String key = str(body.get("fieldKey")).trim();
        String name = str(body.get("fieldName")).trim();
        String type = str(body.get("fieldType")).toUpperCase();
        validateKey(key);
        validateName(name);
        if (!TYPES.contains(type)) {
            throw new BusinessException("不支持的字段类型：" + type + "（可选：" + String.join("/", new TreeSet<>(TYPES)) + "）");
        }

        JSONObject config = toConfig(body.get("config"));
        String sourceColumn = resolveSource(table, type, body, config, key, null);
        boolean writable = resolveWritable(table, type, sourceColumn, body);

        Map<String, Object> existing = findByKey(tableId, key);
        if (existing != null && "0".equals(String.valueOf(existing.get("is_deleted")))) {
            throw new BusinessException("字段标识已存在：" + key);
        }

        Object[] args = new Object[]{
                tableId, key, name,
                blankToNull(body.get("groupName")), intOf(body.get("groupSort"), 0),
                type, sourceColumn, config.isEmpty() ? null : config.toJSONString(),
                blankToNull(body.get("expression")), blankToNull(body.get("depends")),
                nextSort(tableId), 0,
                boolInt(body.get("isRequired")),
                writable ? 1 : 0,
                blankToNull(body.get("permCodes"))};
        long fieldId;
        if (existing != null) {
            // 复用软删的行：唯一键是 (table_id, field_key)，不改 key 就会撞键
            fieldId = longOf(existing.get("field_id"));
            jdbcTemplate.update(
                    "UPDATE sheet_field SET field_name = ?, group_name = ?, group_sort = ?, field_type = ?, " +
                            "source_column = ?, config = ?, expression = ?, depends = ?, sort = ?, is_required = ?, " +
                            "is_writable = ?, perm_codes = ?, is_primary = 0, is_deleted = 0 WHERE field_id = ?",
                    name, blankToNull(body.get("groupName")), intOf(body.get("groupSort"), 0), type, sourceColumn,
                    config.isEmpty() ? null : config.toJSONString(), blankToNull(body.get("expression")),
                    blankToNull(body.get("depends")), nextSort(tableId),
                    boolInt(body.get("isRequired")), writable ? 1 : 0,
                    blankToNull(body.get("permCodes")), fieldId);
            // 恢复的字段：旧派生数据可能过期，直接清掉让它重算
            clearDerived(tableCode, key);
        } else {
            jdbcTemplate.update(
                    "INSERT INTO sheet_field(table_id, field_key, field_name, group_name, group_sort, field_type, " +
                            "source_column, config, expression, depends, sort, is_primary, is_required, is_writable, " +
                            "perm_codes) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", args);
            fieldId = lastFieldId(tableId, key);
        }

        if (viewId != null) addToView(viewId, key);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("fieldId", fieldId);
        out.put("fieldKey", key);
        out.put("fieldType", type);
        out.put("sourceColumn", sourceColumn == null ? "" : sourceColumn);
        out.put("writable", writable);
        out.put("restored", existing != null);
        log.info("[sheet] 字段新增 table={} key={} type={} source={}", tableCode, key, type, sourceColumn);
        return out;
    }

    /** 更新：field_key 不可改（改名会断掉视图引用与已有 AI 值），其余可改 */
    public Map<String, Object> update(Long userId, List<String> permCodes, String tableCode, String fieldKey,
                                      Map<String, Object> body) {
        Map<String, Object> table = tableForManage(tableCode, userId, permCodes);
        long tableId = longOf(table.get("table_id"));
        Map<String, Object> field = meta.field(tableId, fieldKey);
        String type = str(field.get("field_type"));
        boolean aiChanged = false;

        String name = body.containsKey("fieldName") ? str(body.get("fieldName")).trim() : str(field.get("field_name"));
        validateName(name);

        JSONObject config = meta.json(field.get("config"));
        if (body.containsKey("config")) {
            // 合并而不是整体替换：前端只提交它认识的键，别把 format / segments 这类旧配置冲掉
            config.putAll(toConfig(body.get("config")));
        }
        String expression = body.containsKey("expression")
                ? blankToNull(body.get("expression")) : blankToNull(field.get("expression"));
        String sourceColumn = str(field.get("source_column"));

        if (!TYPES.contains(type)) {
            // P0 预置的 LOOKUP/ROLLUP 等类型由表注册时配置，界面只允许改展示属性
            config = meta.json(field.get("config"));
            sourceColumn = str(field.get("source_column"));
            expression = blankToNull(field.get("expression"));
        } else if ("FORMULA".equals(type)) {
            // 表达式字段：表达式变了要重新过白名单，并重算 source_column
            // 历史数据里表达式只存在 source_column（expression 列是空的），编辑名称时不能因此报错
            if (expression == null) expression = unwrap(sourceColumn);
            if (expression.isBlank()) throw new BusinessException("公式字段必须填写表达式");
            validator.validate(fieldKey, expression);
            sourceColumn = "(" + expression + ")";
            String resultType = str(config.getString("resultType")).toUpperCase();
            if (!"NUMBER".equals(resultType) && !"TEXT".equals(resultType)) {
                config.put("resultType", "NUMBER");
            }
        } else if ("AI".equals(type)) {
            JSONObject before = meta.json(field.get("config"));
            validateAiConfig(config, table, fieldKey);
            sourceColumn = null;
            aiChanged = !Objects.equals(before.getString("prompt"), config.getString("prompt"))
                    || !Objects.equals(before.getString("resultType"), config.getString("resultType"))
                    || !String.valueOf(before.getJSONArray("inputFields"))
                    .equals(String.valueOf(config.getJSONArray("inputFields")));
        } else if (body.containsKey("sourceColumn")) {
            // 物理列字段：允许换列，但同样要过白名单
            sourceColumn = resolveSource(table, type, body, config, fieldKey, fieldKey);
        }

        int writable;
        if ("AI".equals(type) || "FORMULA".equals(type)) {
            writable = 0;
        } else if (!TYPES.contains(type)) {
            // 预置类型（ROLLUP/LOOKUP）的只读属性由表注册决定，界面不许动
            writable = intOf(field.get("is_writable"), 0);
        } else if (body.containsKey("isWritable")) {
            writable = boolInt(body.get("isWritable"));
        } else {
            writable = intOf(field.get("is_writable"), 1);
        }
        if (writable == 0 && intOf(field.get("is_primary"), 0) == 1) {
            // 主列就是"这条记录叫什么"，只读意味着永远改不了名字，而且表单里连输入框都不给
            throw new BusinessException("主列不能设为只读：它是这条记录在表格里的标识");
        }

        jdbcTemplate.update(
                "UPDATE sheet_field SET field_name = ?, group_name = ?, group_sort = ?, source_column = ?, " +
                        "config = ?, expression = ?, sort = ?, is_required = ?, perm_codes = ?, " +
                        "is_writable = ? WHERE field_id = ?",
                name,
                body.containsKey("groupName") ? blankToNull(body.get("groupName")) : field.get("group_name"),
                body.containsKey("groupSort") ? intOf(body.get("groupSort"), 0) : intOf(field.get("group_sort"), 0),
                sourceColumn,
                config.isEmpty() ? null : config.toJSONString(),
                expression,
                body.containsKey("sort") ? intOf(body.get("sort"), intOf(field.get("sort"), 0)) : intOf(field.get("sort"), 0),
                body.containsKey("isRequired") ? boolInt(body.get("isRequired"))
                        : intOf(field.get("is_required"), 0),
                body.containsKey("permCodes") ? blankToNull(body.get("permCodes")) : field.get("perm_codes"),
                writable,
                longOf(field.get("field_id")));

        if (aiChanged) {
            // 提示词/输入变了，旧结果不再可信：清掉让下次全部重算
            clearDerived(tableCode, fieldKey);
        }
        log.info("[sheet] 字段更新 table={} key={} aiChanged={}", tableCode, fieldKey, aiChanged);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("fieldKey", fieldKey);
        out.put("aiValueCleared", aiChanged);
        return out;
    }

    /** 删除：软删 → 从所有视图摘除 → 清理派生数据 */
    public Map<String, Object> delete(Long userId, List<String> permCodes, String tableCode, String fieldKey) {
        Map<String, Object> table = tableForManage(tableCode, userId, permCodes);
        long tableId = longOf(table.get("table_id"));
        Map<String, Object> field = meta.field(tableId, fieldKey);
        if ("1".equals(String.valueOf(field.get("is_primary")))) {
            throw new BusinessException("主列不能删除：" + fieldKey);
        }
        jdbcTemplate.update("UPDATE sheet_field SET is_deleted = 1 WHERE field_id = ?", longOf(field.get("field_id")));

        int touchedViews = 0;
        for (Map<String, Object> v : jdbcTemplate.queryForList(
                "SELECT view_id, config FROM sheet_view WHERE table_id = ? AND is_deleted = 0", tableId)) {
            JSONObject cfg = meta.json(v.get("config"));
            JSONArray columns = cfg.getJSONArray("columns");
            if (columns == null) continue;
            JSONArray kept = new JSONArray();
            boolean removed = false;
            for (int i = 0; i < columns.size(); i++) {
                Object c = columns.get(i);
                if (fieldKey.equals(columnKey(c))) {
                    removed = true;
                    continue;
                }
                kept.add(c);
            }
            if (removed) {
                cfg.put("columns", kept);
                jdbcTemplate.update("UPDATE sheet_view SET config = ? WHERE view_id = ?",
                        cfg.toJSONString(), v.get("view_id"));
                touchedViews++;
            }
        }
        clearDerived(tableCode, fieldKey);
        log.info("[sheet] 字段删除 table={} key={} 影响视图={}", tableCode, fieldKey, touchedViews);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("fieldKey", fieldKey);
        out.put("touchedViews", touchedViews);
        return out;
    }

    /** 批量调整顺序：前端上移/下移后整体提交，避免并发下逐条算 sort */
    public boolean sort(Long userId, List<String> permCodes, String tableCode, List<Map<String, Object>> items) {
        if (items == null || items.isEmpty()) throw new BusinessException("没有要调整的字段");
        Map<String, Object> table = tableForManage(tableCode, userId, permCodes);
        long tableId = longOf(table.get("table_id"));
        int step = 10;
        int index = 1;
        for (Map<String, Object> item : items) {
            String key = str(item.get("fieldKey"));
            if (key.isBlank()) continue;
            jdbcTemplate.update("UPDATE sheet_field SET sort = ? WHERE table_id = ? AND field_key = ? AND is_deleted = 0",
                    index * step, tableId, key);
            index++;
        }
        return true;
    }

    /* ==================== 校验 ==================== */

    private void validateKey(String key) {
        if (key.isBlank()) throw new BusinessException("字段标识不能为空");
        if (RESERVED_KEYS.contains(key)) throw new BusinessException("字段标识不能使用保留字：" + key);
        if (!KEY_PATTERN.matcher(key).matches()) {
            throw new BusinessException("字段标识只能用「小写字母开头 + 小写字母/数字/下划线」，长度 2~41：" + key);
        }
    }

    private void validateName(String name) {
        if (name.isBlank()) throw new BusinessException("字段名称不能为空");
        if (name.length() > 120) throw new BusinessException("字段名称不能超过 120 字");
    }

    /**
     * 计算并校验 source_column。
     *
     * @param selfKey 编辑时传自己的 key（换列校验要排除自己占用的列）
     */
    private String resolveSource(Map<String, Object> table, String type, Map<String, Object> body,
                                 JSONObject config, String key, String selfKey) {
        if ("AI".equals(type)) {
            validateAiConfig(config, table, key);
            return null;
        }
        if ("FORMULA".equals(type)) {
            String expression = blankToNull(body.get("expression"));
            if (expression == null) throw new BusinessException("公式字段必须填写表达式");
            validator.validate(key, expression);
            String resultType = str(config.getString("resultType")).toUpperCase();
            config.put("resultType", "TEXT".equals(resultType) ? "TEXT" : "NUMBER");
            return "(" + expression + ")";
        }

        String sourceColumn = str(body.get("sourceColumn")).trim();
        if (sourceColumn.isBlank()) throw new BusinessException("请选择来源列");
        Set<String> allowed = allowedColumns(table);
        if (!allowed.contains(sourceColumn)) {
            throw new BusinessException("来源列不在表的可用列里：" + sourceColumn);
        }
        Map<String, Object> owner = columnOwner(table, sourceColumn, selfKey);
        if (owner != null) {
            throw new BusinessException("该列已被字段「" + str(owner.get("field_name")) + "」占用，一个列不能配两个字段");
        }

        if ("SELECT".equals(type)) {
            JSONArray options = config.getJSONArray("options");
            if (options == null || options.isEmpty()) throw new BusinessException("单选字段必须配置选项");
            Set<String> values = new HashSet<>();
            for (int i = 0; i < options.size(); i++) {
                JSONObject o = options.getJSONObject(i);
                String value = o.getString("value");
                String label = o.getString("label");
                if (value == null || value.isBlank()) throw new BusinessException("选项的值不能为空");
                if (label == null || label.isBlank()) throw new BusinessException("选项的显示名不能为空");
                if (!values.add(value)) throw new BusinessException("选项值重复：" + value);
            }
        }
        if ("USER".equals(type)) {
            String display = str(config.getString("displayExpr")).trim();
            if (display.isBlank()) throw new BusinessException("人员字段必须指定姓名来源列（displayExpr）");
            if (!allowed.contains(display)) throw new BusinessException("姓名来源列不在可用列里：" + display);
        }
        return sourceColumn;
    }

    private void validateAiConfig(JSONObject config, Map<String, Object> table, String selfKey) {
        String prompt = str(config.getString("prompt")).trim();
        if (prompt.isBlank()) throw new BusinessException("AI 字段必须填写提示词");
        if (prompt.length() > 500) throw new BusinessException("提示词不能超过 500 字");
        String resultType = str(config.getString("resultType")).toUpperCase();
        if (!RESULT_TYPES.contains(resultType)) {
            throw new BusinessException("AI 结果类型只能是 TEXT / NUMBER / SELECT");
        }
        config.put("resultType", resultType);
        if ("SELECT".equals(resultType)) {
            JSONArray options = config.getJSONArray("options");
            if (options == null || options.size() < 2) throw new BusinessException("单选型 AI 字段至少要两个选项");
            for (int i = 0; i < options.size(); i++) {
                JSONObject o = options.getJSONObject(i);
                if (blankToNull(o.getString("value")) == null) throw new BusinessException("AI 选项值不能为空");
                if (blankToNull(o.getString("label")) == null) throw new BusinessException("AI 选项名不能为空");
            }
        }
        JSONArray inputs = config.getJSONArray("inputFields");
        if (inputs == null || inputs.isEmpty()) throw new BusinessException("AI 字段必须选择输入字段");

        long tableId = longOf(table.get("table_id"));
        List<Map<String, Object>> fields = jdbcTemplate.queryForList(
                "SELECT field_key, field_type, source_column FROM sheet_field WHERE table_id = ? AND is_deleted = 0",
                tableId);
        Map<String, Map<String, Object>> byKey = new HashMap<>();
        for (Map<String, Object> f : fields) byKey.put(str(f.get("field_key")), f);
        for (int i = 0; i < inputs.size(); i++) {
            String key = inputs.getString(i);
            if (key.equals(selfKey)) throw new BusinessException("AI 字段不能把自己作为输入：" + key);
            Map<String, Object> f = byKey.get(key);
            if (f == null) throw new BusinessException("AI 输入字段不存在：" + key);
            if ("AI".equals(str(f.get("field_type")))) {
                throw new BusinessException("AI 字段不能把另一个 AI 字段作为输入：" + key);
            }
            if (str(f.get("source_column")).isBlank()) {
                throw new BusinessException("AI 输入字段没有对应的业务列：" + key);
            }
        }
        int maxChars = config.getIntValue("maxInputChars");
        config.put("maxInputChars", maxChars <= 0 ? 1200 : Math.min(4000, maxChars));
        config.put("cache", !"false".equals(String.valueOf(config.get("cache"))));
    }

    private boolean resolveWritable(Map<String, Object> table, String type, String sourceColumn,
                                    Map<String, Object> body) {
        if ("AI".equals(type) || "FORMULA".equals(type)) return false;
        if (body.containsKey("isWritable") && !"1".equals(String.valueOf(body.get("isWritable")))) return false;
        // 只有主表的列能写回；JOIN 表是展示用，写了也没人接
        String pk = meta.tableConfig(table).getString("pk");
        String pkAlias = pk != null && pk.contains(".") ? pk.substring(0, pk.indexOf('.')) : "";
        return sourceColumn != null && sourceColumn.startsWith(pkAlias + ".");
    }

    /* ==================== 辅助 ==================== */

    /** 白名单：from 里所有参与表的 "别名.列名" */
    private Set<String> allowedColumns(Map<String, Object> table) {
        JSONObject cfg = meta.tableConfig(table);
        String from = cfg.getString("from");
        if (from == null || from.isBlank()) return Set.of();
        Set<String> out = new HashSet<>();
        Matcher m = FROM_PATTERN.matcher(from);
        while (m.find()) {
            String sourceTable = m.group(1);
            String alias = m.group(2);
            List<String> cols = jdbcTemplate.queryForList(
                    "SELECT COLUMN_NAME FROM information_schema.columns " +
                            "WHERE table_schema = DATABASE() AND table_name = ?", String.class, sourceTable);
            for (String c : cols) if (!sensitive(c)) out.add(alias + "." + c);
        }
        return out;
    }

    private Map<String, Object> columnOwner(Map<String, Object> table, String sourceColumn, String selfKey) {
        long tableId = longOf(table.get("table_id"));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT field_key, field_name FROM sheet_field WHERE table_id = ? AND is_deleted = 0 " +
                        "AND source_column = ?", tableId, sourceColumn);
        for (Map<String, Object> row : rows) {
            if (selfKey != null && selfKey.equals(str(row.get("field_key")))) continue;
            return row;
        }
        return null;
    }

    private boolean isExpressionType(String type) {
        return "FORMULA".equals(type) || "ROLLUP".equals(type) || "LOOKUP".equals(type);
    }

    private Map<String, Object> findByKey(long tableId, String key) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT field_id, is_deleted FROM sheet_field WHERE table_id = ? AND field_key = ?", tableId, key);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private long lastFieldId(long tableId, String key) {
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT field_id FROM sheet_field WHERE table_id = ? AND field_key = ?", Long.class, tableId, key);
        if (ids.isEmpty()) throw new BusinessException("字段写入失败：" + key);
        return ids.get(0);
    }

    private int nextSort(long tableId) {
        Integer max = jdbcTemplate.queryForObject(
                "SELECT IFNULL(MAX(sort), 0) FROM sheet_field WHERE table_id = ? AND is_deleted = 0",
                Integer.class, tableId);
        return (max == null ? 0 : max) + 10;
    }

    private Map<String, Integer> viewUsage(long tableId) {
        Map<String, Integer> out = new HashMap<>();
        for (Map<String, Object> v : jdbcTemplate.queryForList(
                "SELECT config FROM sheet_view WHERE table_id = ? AND is_deleted = 0", tableId)) {
            JSONArray columns = meta.json(v.get("config")).getJSONArray("columns");
            if (columns == null) continue;
            for (int i = 0; i < columns.size(); i++) {
                String key = columnKey(columns.get(i));
                if (key != null && !key.isBlank()) out.merge(key, 1, Integer::sum);
            }
        }
        return out;
    }

    /**
     * view.config.columns 有两种历史写法：
     * 建表时写的是 [{"key":"task_name","visible":1}]，看板/甘特视图写的是 ["task_name"]。
     * 统一按这里取值——直接 getJSONObject(i) 会把字符串当 JSON 解析，
     * 报 "offset 1, character t, line 1, column 2"（t 就是 task_name 的首字母）。
     */
    private static String columnKey(Object item) {
        if (item instanceof JSONObject o) return o.getString("key");
        return item == null ? null : String.valueOf(item);
    }

    private void addToView(long viewId, String fieldKey) {
        Map<String, Object> view = meta.view(viewId);
        JSONObject cfg = meta.json(view.get("config"));
        JSONArray columns = cfg.getJSONArray("columns");
        if (columns == null) columns = new JSONArray();
        for (int i = 0; i < columns.size(); i++) {
            if (fieldKey.equals(columnKey(columns.get(i)))) return;
        }
        JSONObject item = new JSONObject();
        item.put("key", fieldKey);
        item.put("visible", 1);
        columns.add(item);
        cfg.put("columns", columns);
        jdbcTemplate.update("UPDATE sheet_view SET config = ? WHERE view_id = ?", cfg.toJSONString(), viewId);
    }

    /** 清派生数据：AI 值 + 缓存条目（字段定义变了，旧结果不可信） */
    private void clearDerived(String tableCode, String fieldKey) {
        jdbcTemplate.update("DELETE FROM sheet_ai_value WHERE table_code = ? AND field_key = ?", tableCode, fieldKey);
        jdbcTemplate.update("DELETE FROM sheet_ai_cache WHERE table_code = ? AND field_key = ?", tableCode, fieldKey);
    }

    private JSONObject toConfig(Object raw) {
        if (raw == null) return new JSONObject();
        if (raw instanceof JSONObject o) return o;
        if (raw instanceof Map<?, ?> m) return new JSONObject((Map<String, Object>) m);
        try {
            return JSONObject.parseObject(String.valueOf(raw));
        } catch (Exception e) {
            throw new BusinessException("字段配置格式不正确");
        }
    }

    /** 剥掉表达式外层括号：历史公式字段只把 "(表达式)" 存在 source_column 里 */
    private static String unwrap(String source) {
        String s = source == null ? "" : source.trim();
        if (s.length() > 1 && s.startsWith("(") && s.endsWith(")")) return s.substring(1, s.length() - 1).trim();
        return s;
    }

    private boolean sensitive(String column) {
        String c = column.toLowerCase();
        if (SENSITIVE_COLUMNS.contains(c)) return true;
        return c.contains("password") || c.contains("secret") || c.contains("private_key")
                || c.endsWith("_token") || c.endsWith("_salt");
    }

    private String suggestType(String dataType) {
        String t = dataType.toLowerCase();
        if (t.contains("int") || t.contains("decimal") || t.contains("double") || t.contains("float")) return "NUMBER";
        if (t.contains("date") || t.contains("time")) return "DATE";
        return "TEXT";
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static long longOf(Object o) {
        return o == null ? 0L : Long.parseLong(String.valueOf(o));
    }

    private static int intOf(Object o, int fallback) {
        try {
            return o == null ? fallback : Integer.parseInt(String.valueOf(o));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /**
     * 布尔/数字混着传都要认。
     *
     * <p>前端传 JSON 布尔是 {@code true}，String.valueOf 得到 "true"，用 {@code "1".equals()} 判断会
     * 静默当成 false——勾了"必填"却没生效，界面上完全看不出来。</p>
     */
    private static int boolInt(Object raw) {
        if (raw == null) return 0;
        if (raw instanceof Boolean b) return b ? 1 : 0;
        if (raw instanceof Number n) return n.intValue() == 0 ? 0 : 1;
        String s = String.valueOf(raw).trim();
        return "1".equals(s) || "true".equalsIgnoreCase(s) ? 1 : 0;
    }

    private static String blankToNull(Object o) {
        String s = o == null ? "" : String.valueOf(o).trim();
        return s.isBlank() ? null : s;
    }
}
