package com.oacloud.rdm.sheet.metadata;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 自建表（NATIVE）：建表、加字段、记录增删改。
 *
 * <h3>为什么是物理表，不是 EAV</h3>
 * <p>自建表的每一列落成真实数据库列（{@code c_xxx}），不是塞进一张 k/v 表。原因：
 * 现有 {@link com.oacloud.rdm.sheet.engine.SheetQueryEngine} 的筛选、排序、分页、聚合、分组
 * 全部下推到 SQL，EAV 下"按某列排序取第 2 页"要先 pivot 整表，又慢又容易算错。
 * 代价是加字段要 ALTER TABLE——在建表向导里一次定义清楚，后续加字段走 {@link #addField}。</p>
 *
 * <h3>安全边界</h3>
 * <p>表名和列名<b>从不接受前端传入</b>：只接受 {@code tableCode} / {@code fieldKey}，
 * 校验正则后由服务端拼出物理名（{@code sheet_data_xxx} / {@code c_xxx}）。
 * 所有值一律走参数绑定。这样即使前端被改，也拼不出第二条 SQL。</p>
 *
 * <h3>未支持的类型</h3>
 * <p>LOOKUP / ROLLUP / FORMULA / AI / AUTONO / LINK / FILE 在自建表里没有存储或计算基础
 * （它们要么依赖别的表，要么依赖 AI 与附件服务），建表时直接拒绝并说明，
 * 而不是建一个永远为空的列让人以为功能坏了。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SheetNativeTableService {

    /** 表编码：大写字母开头，允许数字与下划线（与现有 TASK / PLAN 一致） */
    private static final Pattern TABLE_CODE = Pattern.compile("^[A-Z][A-Z0-9_]{1,29}$");
    /** 字段标识：小写开头，强制小写避免 c_a 与 c_A 撞列 */
    private static final Pattern FIELD_KEY = Pattern.compile("^[a-z][a-z0-9_]{0,29}$");
    private static final String DATA_PREFIX = "sheet_data_";
    private static final String COLUMN_PREFIX = "c_";
    private static final Set<String> SYSTEM_COLUMNS =
            Set.of("id", "create_by", "create_time", "update_by", "update_time", "is_deleted");

    /** 支持的类型 → 物理列类型。不支持的类型在 create 时明确报错 */
    private static final Map<String, String> COLUMN_TYPE = Map.of(
            "TEXT", "VARCHAR(1000)",
            "TEXTAREA", "TEXT",
            "NUMBER", "DECIMAL(18,2)",
            "DATE", "DATE",
            "DATETIME", "DATETIME",
            "SELECT", "VARCHAR(64)",
            "MULTI", "VARCHAR(500)",
            "USER", "BIGINT",
            "PROGRESS", "INT");

    private final JdbcTemplate jdbcTemplate;
    private final SheetMetaService meta;
    private final SheetAccessService access;
    private final SheetExcelService excel;
    private final PlatformTransactionManager txManager;

    /* ==================== 建表 ==================== */

    private record FieldDef(String key, String name, String type, boolean required, String column, JSONObject config) {
        /** 物理列类型：create 时已校验 type 一定在 COLUMN_TYPE 里 */
        String sqlType() {
            return COLUMN_TYPE.get(type);
        }
    }

    /**
     * 创建自建表：物理表 + 元数据 + 两个默认视图（表格 / 表单）。
     *
     * <p>DDL 在 MySQL 里是隐式提交的，回滚不了，所以顺序是"先建表、后写元数据"，
     * 元数据失败时把物理表 DROP 掉补偿——否则会留下一张没有元数据、谁也访问不到的孤儿表。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(Long userId, Map<String, Object> body) {
        String tableCode = upper(str(body.get("tableCode")));
        String tableName = str(body.get("tableName")).trim();
        if (!TABLE_CODE.matcher(tableCode).matches()) {
            throw new BusinessException("表编码只能是大写字母开头的大写字母/数字/下划线，2~30 位，如 MEETING");
        }
        if (tableName.isBlank()) throw new BusinessException("表名称不能为空");
        if (tableCodeExists(tableCode)) throw new BusinessException("表编码已存在：" + tableCode);

        List<FieldDef> fields = parseFields(body.get("fields"));
        if (fields.isEmpty()) throw new BusinessException("至少要定义一列");
        if (fields.size() > 40) throw new BusinessException("自建表最多 40 列（再多就该拆表了）");

        String physical = DATA_PREFIX + tableCode.toLowerCase();
        String visibility = resolveVisibility(body.get("visibility"), SheetAccessService.VIS_ORG);
        if (SheetAccessService.VIS_ACL.equals(visibility)) {
            // 建表时就选 ACL 等于创建一张"除了自己谁都看不见"的表，
            // 而用户并不知道自己刚刚配了一个没名单的授权——不如让他先建再授权
            throw new BusinessException("新建时请先选「组织内可见」或「仅自己」，建好后在「授权」里加人再切成「指定人/角色」");
        }
        createPhysical(physical, tableCode, fields);
        try {
            long tableId = insertTable(userId, tableCode, tableName, str(body.get("icon")), physical, visibility);
            insertFields(tableId, fields);
            long gridViewId = insertView(tableId, "GRID", tableName, new JSONObject(), 1, 1);
            JSONObject formCfg = new JSONObject();
            formCfg.put("description", "");
            formCfg.put("submitText", "提交");
            long formViewId = insertView(tableId, "FORM", tableName + " · 表单", formCfg, 0, 2);
            log.info("[sheet] 自建表创建成功 code={} 物理表={} 字段={} 视图={}/{}",
                    tableCode, physical, fields.size(), gridViewId, formViewId);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("tableId", tableId);
            out.put("tableCode", tableCode);
            out.put("tableName", tableName);
            out.put("physicalTable", physical);
            out.put("fieldCount", fields.size());
            out.put("gridViewId", gridViewId);
            out.put("formViewId", formViewId);
            out.put("ownerId", userId);
            out.put("visibility", visibility);
            return out;
        } catch (RuntimeException e) {
            // 补偿：元数据没落成，物理表不能留
            try {
                jdbcTemplate.execute("DROP TABLE IF EXISTS " + physical);
            } catch (Exception dropErr) {
                log.error("[sheet] 建表失败后补偿 DROP 也失败，需人工清理 physical={}", physical, dropErr);
            }
            throw e;
        }
    }

    /** 后续加列：ALTER TABLE 追加物理列 + 写一条字段元数据（改结构，需管理权） */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> addField(Long userId, List<String> permCodes, String tableCode,
                                        Map<String, Object> body) {
        Map<String, Object> table = nativeTableForManage(tableCode, userId, permCodes);
        String physical = str(table.get("source_table"));
        FieldDef f = fieldDef(body, 0);
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sheet_field WHERE table_id = ? AND field_key = ? AND is_deleted = 0",
                Integer.class, table.get("table_id"), f.key());
        if (exists != null && exists > 0) throw new BusinessException("字段已存在：" + f.key());

        jdbcTemplate.execute("ALTER TABLE " + physical + " ADD COLUMN `" + f.column() + "` " + f.sqlType() + " NULL");
        Integer maxSort = jdbcTemplate.queryForObject(
                "SELECT IFNULL(MAX(sort), 0) FROM sheet_field WHERE table_id = ?", Integer.class, table.get("table_id"));
        insertField(((Number) table.get("table_id")).longValue(), f, (maxSort == null ? 0 : maxSort) + 10, false);
        log.info("[sheet] 自建表加列 code={} field={} column={}", tableCode, f.key(), f.column());
        return Map.of("fieldKey", f.key(), "column", f.column(), "fieldType", f.type());
    }

    private List<FieldDef> parseFields(Object raw) {
        List<FieldDef> out = new ArrayList<>();
        if (!(raw instanceof List<?> list)) return out;
        Set<String> keys = new HashSet<>();
        Set<String> columns = new HashSet<>();
        for (int i = 0; i < list.size(); i++) {
            if (!(list.get(i) instanceof Map<?, ?> m)) continue;
            FieldDef f = fieldDef(m, i);
            if (!keys.add(f.key())) throw new BusinessException("字段标识重复：" + f.key());
            if (!columns.add(f.column())) throw new BusinessException("字段标识冲突（大小写）：" + f.key());
            out.add(f);
        }
        return out;
    }

    private FieldDef fieldDef(Map<?, ?> m, int index) {
        String key = str(m.get("fieldKey")).trim().toLowerCase();
        String name = str(m.get("fieldName")).trim();
        String type = upper(str(m.get("fieldType")));
        if (!FIELD_KEY.matcher(key).matches()) {
            throw new BusinessException("第 " + (index + 1) + " 列标识不合法：只能小写字母开头的小写字母/数字/下划线，如 title");
        }
        if (SYSTEM_COLUMNS.contains(key)) throw new BusinessException("列标识与系统列冲突：" + key);
        if (name.isBlank()) throw new BusinessException("第 " + (index + 1) + " 列缺少显示名");
        if (!COLUMN_TYPE.containsKey(type)) {
            throw new BusinessException("不支持的类型：" + type + "（自建表只支持 "
                    + String.join(" / ", new LinkedHashSet<>(COLUMN_TYPE.keySet()))
                    + "；LOOKUP/ROLLUP/FORMULA/LOOKUP/AI/LINK/FILE 需要依赖其他表或外部服务，请用映射表）");
        }
        JSONObject config = m.get("config") instanceof Map<?, ?> cfg
                ? new JSONObject((Map<String, Object>) cfg) : new JSONObject();
        if (("SELECT".equals(type) || "MULTI".equals(type))) {
            Object options = config.get("options");
            if (!(options instanceof List<?> list) || list.isEmpty()) {
                throw new BusinessException("第 " + (index + 1) + " 列是 " + type + "，必须提供 options（可选项）");
            }
        }
        boolean required = Boolean.TRUE.equals(m.get("required")) || "1".equals(str(m.get("required")));
        return new FieldDef(key, name, type, required, COLUMN_PREFIX + key, config);
    }

    private void createPhysical(String physical, String comment, List<FieldDef> fields) {
        StringBuilder ddl = new StringBuilder("CREATE TABLE ").append(physical).append(" (")
                .append("id BIGINT NOT NULL AUTO_INCREMENT,");
        for (FieldDef f : fields) {
            ddl.append('`').append(f.column()).append("` ").append(COLUMN_TYPE.get(f.type())).append(" NULL,");
        }
        ddl.append("create_by BIGINT NULL,")
                .append("create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,")
                .append("update_by BIGINT NULL,")
                .append("update_time DATETIME NULL ON UPDATE CURRENT_TIMESTAMP,")
                .append("is_deleted TINYINT NOT NULL DEFAULT 0,")
                .append("PRIMARY KEY (id)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能表格自建表 ")
                .append(comment).append('\'');
        jdbcTemplate.execute(ddl.toString());
    }

    private long insertTable(Long userId, String tableCode, String tableName, String icon, String physical,
                             String visibility) {
        // config.from 用子查询先滤掉软删行：引擎不必知道"软删"这回事，
        // 它的 SELECT/COUNT/聚合全都自动只看到存活记录
        JSONObject cfg = new JSONObject();
        cfg.put("from", "(SELECT * FROM " + physical + " WHERE is_deleted = 0) t");
        cfg.put("pk", "t.id");
        cfg.put("projectFilter", null);
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO sheet_table(table_code, table_name, source_type, source_table, scope_type, config, " +
                            "icon, status, create_by, owner_id, visibility) " +
                            "VALUES(?,?,'NATIVE',?,NULL,?,?,'ACTIVE',?,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, tableCode);
            ps.setString(2, tableName);
            ps.setString(3, physical);
            ps.setString(4, cfg.toJSONString());
            ps.setString(5, icon == null || icon.isBlank() ? "Grid" : icon);
            ps.setLong(6, userId);
            ps.setLong(7, userId);
            ps.setString(8, visibility);
            return ps;
        }, kh);
        if (kh.getKey() == null) throw new BusinessException("表注册失败");
        return kh.getKey().longValue();
    }

    private void insertFields(long tableId, List<FieldDef> fields) {
        for (int i = 0; i < fields.size(); i++) {
            insertField(tableId, fields.get(i), (i + 1) * 10, i == 0);
        }
    }

    private void insertField(long tableId, FieldDef f, int sort, boolean primary) {
        jdbcTemplate.update(
                "INSERT INTO sheet_field(table_id, field_key, field_name, field_type, source_column, config, " +
                        "sort, is_primary, is_required, is_writable) VALUES(?,?,?,?,?,?,?,?,?,1)",
                tableId, f.key(), f.name(), f.type(), "t." + f.column(),
                f.config().isEmpty() ? null : f.config().toJSONString(),
                sort, primary ? 1 : 0, f.required() ? 1 : 0);
    }

    private long insertView(long tableId, String type, String name, JSONObject config, int isDefault, int sort) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO sheet_view(table_id, view_type, view_name, config, is_personal, is_default, sort) " +
                            "VALUES(?,?,?,?,0,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, tableId);
            ps.setString(2, type);
            ps.setString(3, name);
            ps.setString(4, config.toJSONString());
            ps.setInt(5, isDefault);
            ps.setInt(6, sort);
            return ps;
        }, kh);
        if (kh.getKey() == null) throw new BusinessException("视图创建失败");
        return kh.getKey().longValue();
    }

    /* ==================== 记录增删改 ==================== */

    /** 新增一条记录（表单提交也走这里，保证校验只有一份） */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> insert(Long userId, List<String> permCodes, String tableCode,
                                      Map<String, Object> values) {
        Map<String, Object> table = nativeTableForWrite(tableCode, userId, permCodes);
        return doInsert(userId, table, tableCode, values);
    }

    /**
     * 插入主体：调用方已完成权限校验。
     *
     * <p>批量导入要对整批只校验一次权限，不能让 2000 行触发 2000 次 ACL 查询；
     * 但每行仍要有自己的事务边界——第 37 行格式不对，不该把前 36 行一起回滚。</p>
     */
    Map<String, Object> doInsert(Long userId, Map<String, Object> table, String tableCode,
                                 Map<String, Object> values) {
        String physical = str(table.get("source_table"));
        long tableId = ((Number) table.get("table_id")).longValue();
        List<Map<String, Object>> fields = writableFields(tableId);

        Map<String, Object> cols = new LinkedHashMap<>();
        Map<String, Object> args = new LinkedHashMap<>();
        for (Map<String, Object> f : fields) {
            String key = str(f.get("field_key"));
            Object raw = values == null ? null : values.get(key);
            Object value = convert(f, raw);
            boolean required = "1".equals(str(f.get("is_required")));
            if (value == null && required) {
                throw new BusinessException("「" + str(f.get("field_name")) + "」是必填项");
            }
            if (value == null) continue;
            cols.put(str(f.get("source_column")).replaceFirst("^t\\.", ""), value);
            args.put(key, value);
        }
        if (cols.isEmpty()) throw new BusinessException("请至少填写一项内容");

        StringBuilder names = new StringBuilder("create_by");
        StringBuilder marks = new StringBuilder("?");
        List<Object> params = new ArrayList<>();
        params.add(userId);
        for (Map.Entry<String, Object> e : cols.entrySet()) {
            names.append(", `").append(e.getKey()).append('`');
            marks.append(",?");
            params.add(e.getValue());
        }
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO " + physical + "(" + names + ") VALUES(" + marks + ")",
                    Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
            return ps;
        }, kh);
        if (kh.getKey() == null) throw new BusinessException("记录写入失败");
        long id = kh.getKey().longValue();
        log.info("[sheet] 自建表新增记录 table={} id={} 列数={}", tableCode, id, cols.size());
        return Map.of("recordId", id, "tableCode", tableCode, "filled", args);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> update(Long userId, List<String> permCodes, String tableCode, Long recordId,
                                      String fieldKey, Object value) {
        Map<String, Object> table = nativeTableForWrite(tableCode, userId, permCodes);
        String physical = str(table.get("source_table"));
        Map<String, Object> field = fieldOf(((Number) table.get("table_id")).longValue(), fieldKey);
        String column = str(field.get("source_column")).replaceFirst("^t\\.", "");
        Object converted = convert(field, value);
        if (converted == null && "1".equals(str(field.get("is_required")))) {
            throw new BusinessException("「" + str(field.get("field_name")) + "」是必填项，不能清空");
        }
        int updated = jdbcTemplate.update(
                "UPDATE " + physical + " SET `" + column + "` = ?, update_by = ? WHERE id = ? AND is_deleted = 0",
                converted, userId, recordId);
        if (updated == 0) throw new BusinessException("记录不存在或已删除：" + recordId);
        return Map.of("updated", updated, "recordId", recordId, "field", fieldKey,
                "value", converted == null ? "" : converted);
    }

    /** 软删：物理行留着，查询侧靠 config.from 的子查询自动过滤掉 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> delete(Long userId, List<String> permCodes, String tableCode, Long recordId) {
        Map<String, Object> table = nativeTableForWrite(tableCode, userId, permCodes);
        String physical = str(table.get("source_table"));
        int updated = jdbcTemplate.update(
                "UPDATE " + physical + " SET is_deleted = 1, update_by = ? WHERE id = ? AND is_deleted = 0",
                userId, recordId);
        if (updated == 0) throw new BusinessException("记录不存在或已删除：" + recordId);
        return Map.of("deleted", 1, "recordId", recordId);
    }

    /* ==================== 内部 ==================== */

    /** 内部：只回答"这张自建表存不存在、是不是自建表"，不判权限 */
    private Map<String, Object> nativeTable(String tableCode) {
        Map<String, Object> table = meta.table(str(tableCode).trim().toUpperCase());
        if (!"NATIVE".equals(str(table.get("source_type")))) {
            throw new BusinessException("这不是自建表，不能按自建表写数据：" + tableCode);
        }
        return table;
    }

    private Map<String, Object> nativeTableForRead(String tableCode, Long userId, List<String> permCodes) {
        Map<String, Object> table = nativeTable(tableCode);
        access.requireRead(table, userId, permCodes);
        return table;
    }

    private Map<String, Object> nativeTableForWrite(String tableCode, Long userId, List<String> permCodes) {
        Map<String, Object> table = nativeTable(tableCode);
        access.requireWrite(table, userId, permCodes);
        return table;
    }

    private Map<String, Object> nativeTableForManage(String tableCode, Long userId, List<String> permCodes) {
        Map<String, Object> table = nativeTable(tableCode);
        access.requireManage(table, userId, permCodes);
        return table;
    }

    /** 可见性只接受三个已知值，拼错就报错，不要默默落一个谁都看不懂的值 */
    private String resolveVisibility(Object raw, String fallback) {
        String v = upper(str(raw));
        if (v.isBlank()) return fallback;
        if (!SheetAccessService.VIS_ORG.equals(v)
                && !SheetAccessService.VIS_PRIVATE.equals(v)
                && !SheetAccessService.VIS_ACL.equals(v)) {
            throw new BusinessException("可见性只能是 ORG / PRIVATE / ACL：" + raw);
        }
        return v;
    }

    private List<Map<String, Object>> writableFields(long tableId) {
        return jdbcTemplate.queryForList(
                "SELECT field_key, field_name, field_type, source_column, config, is_required FROM sheet_field " +
                        "WHERE table_id = ? AND is_deleted = 0 AND is_writable = 1 ORDER BY sort, field_id", tableId);
    }

    private Map<String, Object> fieldOf(long tableId, String fieldKey) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT field_key, field_name, field_type, source_column, config, is_required, is_writable " +
                        "FROM sheet_field WHERE table_id = ? AND field_key = ? AND is_deleted = 0", tableId, fieldKey);
        if (rows.isEmpty()) throw new BusinessException("字段不存在：" + fieldKey);
        Map<String, Object> field = rows.get(0);
        if ("0".equals(str(field.get("is_writable")))) throw new BusinessException("该字段只读：" + fieldKey);
        return field;
    }

    /**
     * 值转换：前端一律传字符串/数字，落到强类型列之前在这里收敛。
     * 转换失败要明确说是哪一列、期望什么格式，不要让人对着 500 猜。
     */
    private Object convert(Map<String, Object> field, Object raw) {
        String type = str(field.get("field_type"));
        String name = str(field.get("field_name"));
        if (raw == null) return null;
        String text = raw instanceof String s ? s.trim() : String.valueOf(raw).trim();
        if (text.isEmpty()) return null;
        try {
            return switch (type) {
                case "NUMBER", "PROGRESS" -> new BigDecimal(text);
                case "DATE" -> LocalDate.parse(text);
                case "DATETIME" -> text.length() <= 10 ? text + " 00:00:00" : text;
                case "USER" -> Long.parseLong(text);
                case "MULTI" -> text;
                default -> text;
            };
        } catch (Exception e) {
            throw new BusinessException("「" + name + "」的值格式不对：" + text
                    + ("DATE".equals(type) ? "（应为 yyyy-MM-dd）"
                    : "NUMBER".equals(type) || "PROGRESS".equals(type) ? "（应为数字）"
                    : "USER".equals(type) ? "（应为用户ID）" : ""));
        }
    }

    private boolean tableCodeExists(String tableCode) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sheet_table WHERE table_code = ?", Integer.class, tableCode);
        return count != null && count > 0;
    }

    /* ==================== 表管理：改名 / 可见性 / 删除 / 授权 ==================== */

    /**
     * 改表名、图标、可见性。
     *
     * <p>切到 ACL 时要求至少有一条授权：否则除 owner 与管理员外谁都看不见，
     * 那多半是漏配而不是本意，与其让人发完表才发现在"没人能看"，不如现在就拦住。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> updateMeta(Long userId, List<String> permCodes, String tableCode,
                                          Map<String, Object> body) {
        Map<String, Object> table = nativeTableForManage(tableCode, userId, permCodes);
        long tableId = ((Number) table.get("table_id")).longValue();

        List<String> changed = new ArrayList<>();
        if (body.get("tableName") != null) {
            String name = str(body.get("tableName")).trim();
            if (name.isBlank()) throw new BusinessException("表名称不能为空");
            jdbcTemplate.update("UPDATE sheet_table SET table_name = ? WHERE table_id = ?", name, tableId);
            changed.add("名称");
        }
        if (body.get("icon") != null) {
            String icon = str(body.get("icon")).trim();
            jdbcTemplate.update("UPDATE sheet_table SET icon = ? WHERE table_id = ?",
                    icon.isBlank() ? "Grid" : icon, tableId);
            changed.add("图标");
        }
        if (body.get("visibility") != null) {
            String visibility = resolveVisibility(body.get("visibility"), SheetAccessService.VIS_ORG);
            if (SheetAccessService.VIS_ACL.equals(visibility) && aclCount(tableId) == 0) {
                throw new BusinessException("切到「指定人/角色」前请先添加授权，否则除你和表管理员外没人能看");
            }
            jdbcTemplate.update("UPDATE sheet_table SET visibility = ? WHERE table_id = ?", visibility, tableId);
            changed.add("可见性");
        }
        if (changed.isEmpty()) throw new BusinessException("没有要修改的内容");
        log.info("[sheet] 自建表元数据更新 code={} 项={} by={}", tableCode, changed, userId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tableCode", tableCode);
        out.put("changed", changed);
        return out;
    }

    /**
     * 删除自建表：软删元数据 + 物理表改名归档。
     *
     * <p>不做 DROP。数据是用户一天天填进去的，误删要能救：把物理表改名到
     * {@code _del_时间戳}，元数据软删并把 table_code 改成 {@code __DEL_时间戳}——
     * 编码与物理表名都被释放（可以立刻重建同名表），旧数据还躺在库里等人捞。
     * 真要彻底清，由 DBA 手工 DROP，脚本不替人做这个决定。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> close(Long userId, List<String> permCodes, String tableCode) {
        Map<String, Object> table = nativeTableForManage(tableCode, userId, permCodes);
        long tableId = ((Number) table.get("table_id")).longValue();
        String code = str(table.get("table_code"));
        String physical = str(table.get("source_table"));
        String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));

        String archived = physical + "_del_" + ts;
        if (archived.length() > 60) {
            // 兜底：MySQL 表名上限 64，正常到不了这里，但别让 RENAME 因超长失败
            archived = physical.substring(0, Math.min(physical.length(), 40)) + "_del_" + ts;
        }
        try {
            jdbcTemplate.execute("RENAME TABLE " + physical + " TO " + archived);
        } catch (Exception e) {
            log.warn("[sheet] 归档物理表失败 code={} err={}，仅软删元数据", code, e.getMessage());
            archived = physical;
        }
        jdbcTemplate.update(
                "UPDATE sheet_table SET is_deleted = 1, status = 'CLOSED', " +
                        "table_code = CONCAT(table_code, '__DEL_', ?) WHERE table_id = ?", ts, tableId);
        jdbcTemplate.update("UPDATE sheet_field SET is_deleted = 1 WHERE table_id = ?", tableId);
        jdbcTemplate.update("UPDATE sheet_view SET is_deleted = 1 WHERE table_id = ?", tableId);
        log.info("[sheet] 自建表删除 code={} 归档物理表={} by={}", code, archived, userId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tableCode", code);
        out.put("archivedTable", archived);
        out.put("note", "元数据已删除，物理表保留在库中以便恢复；确认不再需要可手工 DROP");
        return out;
    }

    /* ---------- 表级授权 ---------- */

    /** 授权名单：只有 owner 与表管理员能看 */
    public List<Map<String, Object>> aclList(Long userId, List<String> permCodes, String tableCode) {
        Map<String, Object> table = nativeTableForManage(tableCode, userId, permCodes);
        long tableId = ((Number) table.get("table_id")).longValue();
        return jdbcTemplate.queryForList(
                "SELECT a.acl_id, a.subject_type, a.subject_id, a.can_read, a.can_write, a.create_time, " +
                        "CASE a.subject_type " +
                        "  WHEN 'USER' THEN (SELECT u.user_realname FROM aoa_user u WHERE u.user_id = a.subject_id) " +
                        "  ELSE (SELECT r.role_name FROM aoa_role_ r WHERE r.role_id = a.subject_id) END AS subject_name " +
                        "FROM sheet_table_acl a WHERE a.table_id = ? ORDER BY a.subject_type, a.subject_id",
                tableId);
    }

    /**
     * 授权 / 改授权（同一主体只留一条，重复授权视为修改）。
     *
     * @param body subjectType(USER|ROLE) / subjectId / canRead / canWrite
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> aclGrant(Long userId, List<String> permCodes, String tableCode,
                                        Map<String, Object> body) {
        Map<String, Object> table = nativeTableForManage(tableCode, userId, permCodes);
        long tableId = ((Number) table.get("table_id")).longValue();

        String subjectType = upper(str(body.get("subjectType")));
        if (!"USER".equals(subjectType) && !"ROLE".equals(subjectType)) {
            throw new BusinessException("授权对象类型只能是 USER 或 ROLE");
        }
        Long subjectId = asLong(body.get("subjectId"));
        if (subjectId == null) throw new BusinessException("请选择要授权的人或角色");
        ensureSubject(subjectType, subjectId);

        int canWrite = boolInt(body.get("canWrite"));
        int canRead = boolInt(body.get("canRead"));
        // 能给写就必然能读：不允许出现"能改但看不到"的自相矛盾配置
        if (canWrite == 1) canRead = 1;
        if (canRead == 0 && canWrite == 0) throw new BusinessException("至少要给「可查看」或「可编辑」其中一项");

        jdbcTemplate.update(
                "INSERT INTO sheet_table_acl(table_id, subject_type, subject_id, can_read, can_write, create_by) " +
                        "VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE can_read = ?, can_write = ?",
                tableId, subjectType, subjectId, canRead, canWrite, userId, canRead, canWrite);
        log.info("[sheet] 表级授权 code={} {}={} read={} write={} by={}",
                tableCode, subjectType, subjectId, canRead, canWrite, userId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tableCode", tableCode);
        out.put("subjectType", subjectType);
        out.put("subjectId", subjectId);
        out.put("canRead", canRead == 1);
        out.put("canWrite", canWrite == 1);
        out.put("aclCount", aclCount(tableId));
        return out;
    }

    /** 撤销授权：aclId 必须属于该表，避免拿别的表的 id 来删 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> aclRevoke(Long userId, List<String> permCodes, String tableCode, Long aclId) {
        Map<String, Object> table = nativeTableForManage(tableCode, userId, permCodes);
        long tableId = ((Number) table.get("table_id")).longValue();
        int removed = jdbcTemplate.update(
                "DELETE FROM sheet_table_acl WHERE acl_id = ? AND table_id = ?", aclId, tableId);
        if (removed == 0) throw new BusinessException("授权记录不存在：" + aclId);
        log.info("[sheet] 撤销表级授权 code={} aclId={} by={}", tableCode, aclId, userId);
        return Map.of("removed", removed, "aclCount", aclCount(tableId));
    }

    /** 被授权主体必须真实存在，否则授权名单里会出现一个点不开的空白项 */
    private void ensureSubject(String subjectType, Long subjectId) {
        String sql = "USER".equals(subjectType)
                ? "SELECT COUNT(*) FROM aoa_user WHERE user_id = ?"
                : "SELECT COUNT(*) FROM aoa_role_ WHERE role_id = ?";
        Integer count = jdbcTemplate.queryForObject(sql, Integer.class, subjectId);
        if (count == null || count == 0) {
            throw new BusinessException(("USER".equals(subjectType) ? "用户不存在：" : "角色不存在：") + subjectId);
        }
    }

    private static int boolInt(Object raw) {
        if (raw == null) return 0;
        if (raw instanceof Boolean b) return b ? 1 : 0;
        return "1".equals(String.valueOf(raw)) || "true".equalsIgnoreCase(String.valueOf(raw)) ? 1 : 0;
    }

    /* ==================== 导入 / 导出 ==================== */

    /** 导出上限：再大就不是"导出来看看"，而是数据迁移，该走专门的工具 */
    private static final int EXPORT_LIMIT = 5000;
    private static final int IMPORT_LIMIT = 2000;

    /**
     * 导出为 xlsx。
     *
     * <p>导出的是<b>调用者能看见的列</b>：列级过滤复用 {@code meta.fields} 的同一份规则，
     * 否则一个只被允许看 3 列的人能把整张表导出来——列级权限在导出面前就形同虚设。</p>
     */
    public byte[] exportData(Long userId, List<String> permCodes, String tableCode) {
        Map<String, Object> table = nativeTableForRead(tableCode, userId, permCodes);
        long tableId = ((Number) table.get("table_id")).longValue();
        String physical = str(table.get("source_table"));

        List<Map<String, Object>> fields = meta.fields(tableId, permCodes);
        if (fields.isEmpty()) throw new BusinessException("这张表没有你能导出的字段");

        List<String> headers = new ArrayList<>();
        List<String> cols = new ArrayList<>();
        for (Map<String, Object> f : fields) {
            headers.add(str(f.get("field_name")));
            cols.add(str(f.get("source_column")).replaceFirst("^t\\.", ""));
        }
        // 列名来自元数据（服务端生成的 c_xxx），不是前端输入；反引号防保留字
        String select = cols.stream().distinct().map(c -> "`" + c + "`").collect(Collectors.joining(","));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT " + select + " FROM " + physical +
                        " WHERE is_deleted = 0 ORDER BY id LIMIT " + (EXPORT_LIMIT + 1));
        boolean truncated = rows.size() > EXPORT_LIMIT;
        if (truncated) rows = rows.subList(0, EXPORT_LIMIT);

        List<List<Object>> data = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            List<Object> line = new ArrayList<>(cols.size());
            for (String c : cols) line.add(r.get(c));
            data.add(line);
        }
        log.info("[sheet] 导出自建表 table={} 行数={} 列数={} 截断={}",
                tableCode, data.size(), cols.size(), truncated);
        return excel.write(str(table.get("table_name")), headers, data);
    }

    /**
     * 导入模板：只有表头，必填字段后加 *。
     *
     * <p>不放示例行——用户忘了删就是一条脏数据，而且"示例"总会被当成格式范本照抄。</p>
     */
    public byte[] importTemplate(Long userId, List<String> permCodes, String tableCode) {
        Map<String, Object> table = nativeTableForRead(tableCode, userId, permCodes);
        long tableId = ((Number) table.get("table_id")).longValue();
        List<Map<String, Object>> fields = writableFields(tableId);
        if (fields.isEmpty()) throw new BusinessException("这张表没有可填写的字段");
        List<String> headers = new ArrayList<>();
        for (Map<String, Object> f : fields) {
            headers.add("1".equals(str(f.get("is_required")))
                    ? str(f.get("field_name")) + "*"
                    : str(f.get("field_name")));
        }
        return excel.write(str(table.get("table_name")) + "_导入模板", headers, List.of());
    }

    /**
     * 从 xlsx 导入。
     *
     * <p>表头先按显示名匹配，再按字段标识匹配；匹配不上的列<b>忽略而不是报错</b>——
     * 多带一列备注不该让整份文件导不进来。</p>
     *
     * <p>逐行独立事务：一行失败只损失那一行，并说清是第几条、为什么。</p>
     */
    public Map<String, Object> importData(Long userId, List<String> permCodes, String tableCode,
                                          InputStream in) {
        Map<String, Object> table = nativeTableForWrite(tableCode, userId, permCodes);
        long tableId = ((Number) table.get("table_id")).longValue();
        List<Map<String, Object>> fields = writableFields(tableId);
        if (fields.isEmpty()) throw new BusinessException("这张表没有可填写的字段");

        List<List<String>> rows = excel.read(in);
        if (rows.size() < 2) throw new BusinessException("文件里没有数据行：第一行是表头，从第二行开始是数据");
        if (rows.size() - 1 > IMPORT_LIMIT) {
            throw new BusinessException("一次最多导入 " + IMPORT_LIMIT + " 行，请拆成多个文件");
        }

        Map<String, String> byName = new LinkedHashMap<>();
        Map<String, String> byKey = new LinkedHashMap<>();
        for (Map<String, Object> f : fields) {
            byName.put(str(f.get("field_name")), str(f.get("field_key")));
            byKey.put(str(f.get("field_key")).toUpperCase(), str(f.get("field_key")));
        }
        List<String> head = rows.get(0);
        List<String> mapped = new ArrayList<>(head.size());
        for (String h : head) {
            String clean = str(h).replace("*", "").trim();
            String key = byName.get(clean);
            if (key == null) key = byKey.get(clean.toUpperCase());
            mapped.add(key);
        }
        if (mapped.stream().allMatch(Objects::isNull)) {
            throw new BusinessException("表头没对上任何字段，请先下载模板，按模板表头填写");
        }
        // 必填列不在表头里：与其让每一行各失败一次，不如现在就说明白
        for (Map<String, Object> f : fields) {
            if (!"1".equals(str(f.get("is_required")))) continue;
            if (!mapped.contains(str(f.get("field_key")))) {
                throw new BusinessException("文件缺少必填列：「" + str(f.get("field_name")) + "」");
            }
        }

        TransactionTemplate tx = new TransactionTemplate(txManager);
        int success = 0;
        List<Map<String, Object>> errors = new ArrayList<>();
        for (int i = 1; i < rows.size(); i++) {
            List<String> line = rows.get(i);
            Map<String, Object> values = new LinkedHashMap<>();
            for (int c = 0; c < mapped.size(); c++) {
                String key = mapped.get(c);
                if (key == null || c >= line.size()) continue;
                String v = line.get(c);
                if (v == null || v.isBlank()) continue;
                values.put(key, v);
            }
            try {
                tx.execute(status -> doInsert(userId, table, tableCode, values));
                success++;
            } catch (Exception e) {
                // 只留前 50 条错误：整份文件格式全错时，回 2000 条同样的消息没有意义
                if (errors.size() < 50) errors.add(Map.of("line", i, "message", msgOf(e)));
            }
        }
        log.info("[sheet] 导入自建表 table={} 成功={} 失败={}", tableCode, success, rows.size() - 1 - success);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tableCode", tableCode);
        out.put("total", rows.size() - 1);
        out.put("success", success);
        out.put("failed", rows.size() - 1 - success);
        out.put("errors", errors);
        return out;
    }

    private static String msgOf(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isBlank()) m = e.getClass().getSimpleName();
        return m.length() > 160 ? m.substring(0, 160) : m;
    }

    /* ==================== 给表单/控制器用的只读视图 ==================== */

    /**
     * 自建表列表：只返回当前用户能看到的表，权限位与中文标签都在这里算好。
     *
     * <p>看不见的表连名字都不该出现——否则列表本身就是一份"你有什么秘密"的目录。</p>
     */
    public List<Map<String, Object>> list(Long userId, List<String> permCodes) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT t.table_id, t.table_code, t.table_name, t.source_table, t.icon, t.owner_id, " +
                        "t.visibility, t.create_time, u.user_realname AS owner_name " +
                        "FROM sheet_table t LEFT JOIN aoa_user u ON u.user_id = t.owner_id " +
                        "WHERE t.source_type = 'NATIVE' AND t.is_deleted = 0 ORDER BY t.table_id DESC");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            SheetAccessService.Level lv = access.level(row, userId, permCodes);
            if (lv == SheetAccessService.Level.NONE) continue;
            long tableId = ((Number) row.get("table_id")).longValue();
            String physical = str(row.get("source_table"));

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("tableId", tableId);
            item.put("tableCode", row.get("table_code"));
            item.put("tableName", row.get("table_name"));
            item.put("physicalTable", physical);
            item.put("icon", row.get("icon"));
            item.put("ownerId", row.get("owner_id"));
            item.put("ownerName", row.get("owner_name"));
            item.put("visibility", row.get("visibility"));
            item.put("visibilityLabel", visibilityLabel(str(row.get("visibility"))));
            item.put("level", lv.name());
            item.put("levelLabel", levelLabel(lv));
            item.put("canWrite", lv == SheetAccessService.Level.WRITE || lv == SheetAccessService.Level.MANAGE);
            item.put("canManage", lv == SheetAccessService.Level.MANAGE);
            item.put("createTime", row.get("create_time"));
            item.put("recordCount", countRecords(physical));
            item.put("formViewId", formViewId(tableId));
            item.put("aclCount", aclCount(tableId));
            out.add(item);
        }
        return out;
    }

    /**
     * 记录数。
     *
     * <p>元数据还在、物理表被人工 DROP 掉时不要让整个列表 500：这一行标记 broken 即可，
     * 其他表照常显示。</p>
     */
    private Integer countRecords(String physical) {
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM " + physical + " WHERE is_deleted = 0", Integer.class);
            return count == null ? 0 : count;
        } catch (Exception e) {
            log.warn("[sheet] 自建表物理表不可用 physical={} err={}", physical, e.getMessage());
            return null;
        }
    }

    private int aclCount(long tableId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sheet_table_acl WHERE table_id = ?", Integer.class, tableId);
        return count == null ? 0 : count;
    }

    private static String visibilityLabel(String visibility) {
        return switch (visibility == null ? "" : visibility) {
            case SheetAccessService.VIS_PRIVATE -> "仅自己";
            case SheetAccessService.VIS_ACL -> "指定人/角色";
            default -> "组织内可见";
        };
    }

    private static String levelLabel(SheetAccessService.Level level) {
        return switch (level) {
            case MANAGE -> "可管理";
            case WRITE -> "可编辑";
            case READ -> "只读";
            default -> "不可见";
        };
    }

    /** 该表当前的字段（含类型、必填、选项，字段管理页用） */
    public List<Map<String, Object>> fields(Long userId, List<String> permCodes, String tableCode) {
        Map<String, Object> table = nativeTableForRead(tableCode, userId, permCodes);
        long tableId = ((Number) table.get("table_id")).longValue();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT field_key AS fieldKey, field_name AS fieldName, field_type AS fieldType, " +
                        "is_required AS required, is_primary AS primaryField, is_writable AS writable, " +
                        "perm_codes AS permCodes, config, sort FROM sheet_field " +
                        "WHERE table_id = ? AND is_deleted = 0 ORDER BY sort, field_id", tableId);
        // 选项在后端解析好：前端不该为了渲染一个下拉框去 parse JSON
        for (Map<String, Object> row : rows) {
            JSONObject cfg = meta.json(row.get("config"));
            row.put("options", cfg.get("options"));
            row.remove("config");
        }
        return rows;
    }

    public Long formViewId(long tableId) {
        List<Long> ids = jdbcTemplate.queryForList(
                "SELECT view_id FROM sheet_view WHERE table_id = ? AND view_type = 'FORM' AND is_deleted = 0 " +
                        "ORDER BY sort, view_id LIMIT 1", Long.class, tableId);
        return ids.isEmpty() ? null : ids.get(0);
    }

    /** 供导出/调试查字段配置 */
    public JSONArray optionsOf(Map<String, Object> field) {
        Object cfg = field.get("config");
        JSONObject json = cfg instanceof String s && !s.isBlank() ? JSONObject.parseObject(s) : new JSONObject();
        Object options = json.get("options");
        return options instanceof JSONArray arr ? arr : new JSONArray();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String upper(String s) {
        return s == null ? "" : s.trim().toUpperCase();
    }

    private static Long asLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        try {
            return Long.valueOf(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
