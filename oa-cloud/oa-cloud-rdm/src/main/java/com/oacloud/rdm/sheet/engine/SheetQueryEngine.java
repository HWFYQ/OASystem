package com.oacloud.rdm.sheet.engine;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.rdm.sheet.client.RdmInternalClient;
import com.oacloud.rdm.sheet.metadata.SheetAccessService;
import com.oacloud.rdm.sheet.metadata.SheetMetaService;
import com.oacloud.rdm.sheet.support.SheetExpressionValidator;
import com.oacloud.rdm.sheet.support.SheetStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 视图查询引擎：元数据 → SQL → 展示结构。
 *
 * <p>铁律：
 * <ol>
 *   <li>SQL 片段只来自元数据（管理员配置），用户输入一律走参数绑定，绝不拼值；</li>
 *   <li>显示值、状态中文、颜色、聚合、行颜色全部在这里算好，前端只渲染；</li>
 *   <li><b>分组计数是全量计数</b>，与当前页无关（"组头 5 条记录"必须是全量）；</li>
 *   <li>行级可见范围由业务服务判定（RdmInternalClient），本服务不复制这套逻辑。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SheetQueryEngine {

    private static final Set<String> NUMERIC = Set.of("NUMBER", "PROGRESS", "ROLLUP", "FORMULA");
    /** 分组字段为空值时的桶 */
    private static final String EMPTY_KEY = "__empty__";

    private final JdbcTemplate jdbcTemplate;
    private final SheetMetaService meta;
    private final SheetAccessService access;
    private final RdmInternalClient rdmClient;
    private final SheetExpressionValidator validator;

    /**
     * 按视图查询。
     *
     * @param req filters(List) / sorts(List) / page / size / keyword / aggregate(List) / groupSize
     */
    public Map<String, Object> query(Long userId, List<String> permCodes, long viewId, Map<String, Object> req) {
        Map<String, Object> view = meta.view(viewId);
        long tableId = longOf(view.get("table_id"));
        Map<String, Object> table = meta.table(tableId);
        // 读数据的唯一入口，表级权限必须在这里拦：Controller 上漏一处，这里仍然兜得住
        access.requireRead(table, userId, permCodes);
        String tableCode = str(table.get("table_code"));
        JSONObject tableConfig = meta.tableConfig(table);
        String from = tableConfig.getString("from");
        String pk = tableConfig.getString("pk");
        if (from == null || from.isBlank() || pk == null || pk.isBlank()) {
            throw new BusinessException("表配置缺少 from / pk：" + table.get("table_code"));
        }

        JSONObject viewConfig = meta.json(view.get("config"));
        String groupField = resolveGroupField(viewConfig, str(view.get("view_type")));

        /* 字段隐藏：视图 config.columns 是白名单/黑名单，分组字段必须保留 */
        List<Map<String, Object>> fields = filterVisible(meta.fields(tableId, permCodes), viewConfig, groupField);
        if (fields.isEmpty()) throw new BusinessException("该表没有可见字段");
        // 表达式字段（LOOKUP/ROLLUP/FORMULA）拼进 SQL 前必须过白名单；
        // AI 字段没有 SQL 列（值在 sheet_ai_value），不参与校验也不拼进 SELECT
        for (Map<String, Object> f : fields) {
            if (str(f.get("source_column")).isBlank()) continue;
            validator.validate(str(f.get("field_key")), str(f.get("source_column")));
        }

        /* ---------- WHERE ---------- */
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        appendScope(where, args, table, tableConfig, userId);
        appendFilters(where, args, fields, req.get("filters"));
        appendKeyword(where, args, fields, req.get("keyword"));

        /* ---------- ORDER BY ---------- */
        String orderBy = buildOrderBy(fields, req.get("sorts"), viewConfig);

        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + from + where, Long.class, args.toArray());

        Map<String, Object> result = new LinkedHashMap<>();
        // 列级 is_writable 只说明"这个字段设计上可写"，能不能写这张表还要看表级权限；
        // 只读用户不该看到可编辑单元格——点一下报 403 比直接禁用更差
        result.put("columns", columns(fields, access.canWrite(table, userId, permCodes)));
        result.put("config", viewConfig);
        result.put("aggregates", aggregates(fields, from, where, args, req.get("aggregate")));
        result.put("total", total == null ? 0 : total);

        /* ---------- 分组 / 看板 ---------- */
        if (groupField != null && findField(fields, groupField) != null) {
            Map<String, Object> groupDef = findField(fields, groupField);
            if (isAiField(groupDef)) {
                throw new BusinessException("AI 字段不支持分组：" + groupField + "（值不在业务表里，无法下推到 SQL）");
            }
            result.putAll(grouped(fields, from, pk, where, args, orderBy, groupField, viewConfig, req, tableCode));
            return result;
        }

        /* ---------- 平铺分页 ---------- */
        long page = req.get("page") == null ? 1 : Math.max(1, longOf(req.get("page")));
        long size = req.get("size") == null ? 50 : Math.min(500, Math.max(1, longOf(req.get("size"))));
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((page - 1) * size);
        String sql = "SELECT " + String.join(", ", selectExprs(fields, pk)) + " FROM " + from
                + where + orderBy + " LIMIT ? OFFSET ?";
        List<Map<String, Object>> rows = toRows(fields, jdbcTemplate.queryForList(sql, pageArgs.toArray()),
                viewConfig, null, tableCode);
        result.put("rows", rows);
        result.put("page", page);
        result.put("size", size);
        return result;
    }

    /* ==================== 分组查询 ==================== */

    /**
     * 分组查询：一次桶查询拿全量计数，一次窗口函数查询拿每组前 N 条。
     * 使用 MySQL 8 的 ROW_NUMBER() OVER (PARTITION BY …)，避免"每组一条 SQL"的 N+1。
     */
    private Map<String, Object> grouped(List<Map<String, Object>> fields, String from, String pk,
                                        StringBuilder where, List<Object> args, String orderBy,
                                        String groupField, JSONObject viewConfig, Map<String, Object> req,
                                        String tableCode) {
        Map<String, Object> f = findField(fields, groupField);
        String expr = str(f.get("source_column"));
        String type = str(f.get("field_type"));
        JSONObject cfg = meta.json(f.get("config"));
        String nameExpr = "USER".equals(type) ? cfg.getString("displayExpr") : null;

        long perGroup = req.get("groupSize") == null ? 20 : Math.min(200, Math.max(1, longOf(req.get("groupSize"))));

        /* 1) 桶：全量计数，与分页无关 */
        StringBuilder bucket = new StringBuilder("SELECT ").append(expr).append(" AS k, COUNT(*) AS c");
        if (nameExpr != null && !nameExpr.isBlank()) bucket.append(", MAX(").append(nameExpr).append(") AS n");
        bucket.append(" FROM ").append(from).append(where).append(" GROUP BY ").append(expr);
        List<Map<String, Object>> buckets = jdbcTemplate.queryForList(bucket.toString(), args.toArray());

        Map<String, Map<String, Object>> groupMap = new LinkedHashMap<>();
        for (Map<String, Object> b : buckets) {
            String key = keyOf(b.get("k"));
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("key", key);
            g.put("count", longOf(b.get("c")));
            g.put("label", labelOf(type, cfg, key, b.get("n")));
            if ("SELECT".equals(type)) g.put("colorToken", optionColor(cfg, key, SheetStatus.colorToken(key)));
            g.put("rows", new ArrayList<Map<String, Object>>());
            groupMap.put(key, g);
        }

        /* 2) 每组前 N 条 */
        String innerOrder = orderBy.isEmpty() ? pk : orderBy.substring(" ORDER BY ".length());
        String inner = "SELECT " + String.join(", ", selectExprs(fields, pk))
                + ", ROW_NUMBER() OVER (PARTITION BY " + expr + " ORDER BY " + innerOrder + ") AS _rn"
                + " FROM " + from + where;
        List<Object> limitArgs = new ArrayList<>(args);
        limitArgs.add(perGroup);
        List<Map<String, Object>> rawRows = jdbcTemplate.queryForList(
                "SELECT * FROM (" + inner + ") x WHERE x._rn <= ? ORDER BY x._rn", limitArgs.toArray());

        List<Map<String, Object>> rows = toRows(fields, rawRows, viewConfig, groupField, tableCode);
        for (Map<String, Object> row : rows) {
            Map<String, Object> g = groupMap.get(String.valueOf(row.get("_group")));
            if (g != null) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> list = (List<Map<String, Object>>) g.get("rows");
                list.add(row);
            }
        }

        /* 3) 桶顺序：单选字段按 options 顺序并补齐空桶，其它类型按数据顺序 */
        List<Map<String, Object>> groups = new ArrayList<>();
        Set<String> consumed = new java.util.HashSet<>();
        if ("SELECT".equals(type) && cfg.getJSONArray("options") != null) {
            JSONArray options = cfg.getJSONArray("options");
            for (int i = 0; i < options.size(); i++) {
                JSONObject o = options.getJSONObject(i);
                String key = String.valueOf(o.get("value"));
                Map<String, Object> g = groupMap.get(key);
                if (g == null) {
                    g = new LinkedHashMap<>();
                    g.put("key", key);
                    g.put("count", 0L);
                    g.put("label", o.getString("label"));
                    g.put("colorToken", o.getString("colorToken"));
                    g.put("rows", new ArrayList<Map<String, Object>>());
                }
                groups.add(g);
                consumed.add(key);
            }
        }
        for (Map.Entry<String, Map<String, Object>> e : groupMap.entrySet()) {
            if (!consumed.contains(e.getKey())) groups.add(e.getValue());
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rows", rows);
        result.put("groups", groups);
        result.put("groupBy", Map.of("field", groupField, "type", type));
        result.put("groupSize", perGroup);
        result.put("page", 1);
        result.put("size", perGroup);
        return result;
    }

    private String resolveGroupField(JSONObject viewConfig, String viewType) {
        if ("KANBAN".equals(viewType)) {
            String f = viewConfig.getString("group_field");
            return f == null || f.isBlank() ? null : f;
        }
        JSONObject gb = viewConfig.getJSONObject("group_by");
        if (gb != null && gb.getString("field") != null && !gb.getString("field").isBlank()) {
            return gb.getString("field");
        }
        String legacy = viewConfig.getString("group_field");
        return legacy == null || legacy.isBlank() ? null : legacy;
    }

    /**
     * 视图级字段显隐（对应飞书"字段管理 · 6 隐藏"）。
     * config.columns 支持两种写法：["key1","key2"]（白名单）或 [{key,visible:false}]（黑名单）。
     * 分组字段永远保留——否则看板/分组会因找不到分组列而退化成平铺。
     */
    private List<Map<String, Object>> filterVisible(List<Map<String, Object>> fields,
                                                    JSONObject viewConfig, String keep) {
        Object raw = viewConfig.get("columns");
        if (!(raw instanceof JSONArray arr) || arr.isEmpty()) return fields;
        Set<String> shown = new LinkedHashSet<>();
        Set<String> hidden = new HashSet<>();
        for (int i = 0; i < arr.size(); i++) {
            Object item = arr.get(i);
            String key = null;
            boolean visible = true;
            if (item instanceof JSONObject o) {
                key = o.getString("key");
                visible = o.getBooleanValue("visible", true);
            } else if (item != null) {
                key = String.valueOf(item);
            }
            if (key == null || key.isBlank()) continue;
            if (visible) shown.add(key);
            else hidden.add(key);
        }
        if (keep != null && !keep.isBlank()) {
            shown.add(keep);
            hidden.remove(keep);
        }
        if (shown.isEmpty()) {
            return fields.stream().filter(f -> !hidden.contains(str(f.get("field_key")))).toList();
        }
        return fields.stream().filter(f -> shown.contains(str(f.get("field_key")))).toList();
    }

    private String labelOf(String type, JSONObject cfg, String key, Object rawName) {
        if (EMPTY_KEY.equals(key)) return "未分组";
        if (rawName != null && !String.valueOf(rawName).isBlank()) return String.valueOf(rawName);
        if ("SELECT".equals(type)) {
            String label = optionLabel(cfg, key);
            return label != null ? label : SheetStatus.label(key);
        }
        return key;
    }

    private String keyOf(Object raw) {
        return raw == null || String.valueOf(raw).isBlank() ? EMPTY_KEY : String.valueOf(raw);
    }

    /* ==================== 组装细节 ==================== */

    private List<String> selectExprs(List<Map<String, Object>> fields, String pk) {
        List<String> selects = new ArrayList<>();
        selects.add(pk + " AS _id");
        for (Map<String, Object> f : fields) {
            String key = str(f.get("field_key"));
            // AI 字段没有物理列，值在 sheet_ai_value，查询后单独回填
            if (str(f.get("source_column")).isBlank()) continue;
            selects.add(str(f.get("source_column")) + " AS `" + key + "`");
            if ("USER".equals(str(f.get("field_type")))) {
                String display = meta.json(f.get("config")).getString("displayExpr");
                if (display != null && !display.isBlank()) {
                    selects.add(display + " AS `" + key + "__name`");
                }
            }
        }
        return selects;
    }

    /** 行级可见：只过滤 MAPPED 到研发项目的表，其它表保持开放 */
    private void appendScope(StringBuilder where, List<Object> args, Map<String, Object> table,
                             JSONObject cfg, Long userId) {
        if (!"RDM_PROJECT".equals(str(table.get("scope_type")))) return;
        List<Long> ids = rdmClient.visibleProjectIds(userId);
        String column = cfg.getString("projectFilter");
        if (column == null || column.isBlank()) column = "t.project_id";
        if (ids.isEmpty()) {
            where.append(" AND 1=0");
            return;
        }
        where.append(" AND ").append(column).append(" IN (")
                .append(String.join(",", ids.stream().map(i -> "?").toList())).append(")");
        args.addAll(ids);
    }

    private void appendFilters(StringBuilder where, List<Object> args,
                               List<Map<String, Object>> fields, Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) return;
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m)) continue;
            String key = str(m.get("field"));
            String op = str(m.get("operator")).toLowerCase();
            Object value = m.get("value");
            Map<String, Object> f = findField(fields, key);
            if (f == null) continue;
            String expr = str(f.get("source_column"));
            if (expr.isBlank()) {
                // AI 字段的值在 sheet_ai_value，下推不到 WHERE；宁可明确报错，也不静默返回错结果
                throw new BusinessException("AI 字段暂不支持筛选：" + key + "（值不在业务表里）");
            }
            switch (op) {
                case "eq" -> { where.append(" AND ").append(expr).append(" = ?"); args.add(value); }
                case "ne" -> { where.append(" AND ").append(expr).append(" <> ?"); args.add(value); }
                case "gt" -> { where.append(" AND ").append(expr).append(" > ?"); args.add(value); }
                case "gte" -> { where.append(" AND ").append(expr).append(" >= ?"); args.add(value); }
                case "lt" -> { where.append(" AND ").append(expr).append(" < ?"); args.add(value); }
                case "lte" -> { where.append(" AND ").append(expr).append(" <= ?"); args.add(value); }
                case "contains" -> { where.append(" AND INSTR(").append(expr).append(", ?) > 0"); args.add(value); }
                case "in", "nin" -> {
                    if (!(value instanceof List<?> vals) || vals.isEmpty()) continue;
                    where.append(" AND ").append(expr).append(op.equals("in") ? " IN (" : " NOT IN (")
                            .append(String.join(",", vals.stream().map(v -> "?").toList())).append(")");
                    args.addAll(vals);
                }
                case "between" -> {
                    if (!(value instanceof List<?> vals) || vals.size() < 2) continue;
                    where.append(" AND ").append(expr).append(" BETWEEN ? AND ?");
                    args.add(vals.get(0));
                    args.add(vals.get(1));
                }
                case "isnull" -> where.append(" AND ").append(expr).append(" IS NULL");
                case "notnull" -> where.append(" AND ").append(expr).append(" IS NOT NULL");
                default -> log.warn("[sheet] 忽略未知筛选运算符: {}", op);
            }
        }
    }

    /** 关键字：打在主列上，用 INSTR 避免 LIKE 里的百分号被误解析 */
    private void appendKeyword(StringBuilder where, List<Object> args,
                               List<Map<String, Object>> fields, Object keyword) {
        if (keyword == null || String.valueOf(keyword).isBlank()) return;
        Map<String, Object> primary = fields.stream()
                .filter(f -> "1".equals(String.valueOf(f.get("is_primary")))).findFirst().orElse(null);
        if (primary == null) return;
        where.append(" AND INSTR(").append(str(primary.get("source_column"))).append(", ?) > 0");
        args.add(String.valueOf(keyword));
    }

    private String buildOrderBy(List<Map<String, Object>> fields, Object raw, JSONObject viewConfig) {
        List<Object> sorts = new ArrayList<>();
        if (raw instanceof List<?> list) sorts.addAll(list);
        if (sorts.isEmpty() && viewConfig.get("sorts") instanceof List<?> list) sorts.addAll(list);
        List<String> parts = new ArrayList<>();
        for (Object item : sorts) {
            if (!(item instanceof Map<?, ?> m)) continue;
            Map<String, Object> f = findField(fields, str(m.get("field")));
            if (f == null) continue;
            // AI 字段排不了序（值不在业务表），配置里残留的排序项直接跳过而不是拼坏 SQL
            if (str(f.get("source_column")).isBlank()) continue;
            String order = "desc".equalsIgnoreCase(str(m.get("order"))) ? "DESC" : "ASC";
            parts.add(str(f.get("source_column")) + " " + order);
        }
        return parts.isEmpty() ? "" : " ORDER BY " + String.join(", ", parts);
    }

    private Map<String, Object> aggregates(List<Map<String, Object>> fields, String from,
                                           StringBuilder where, List<Object> args, Object raw) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + from + where, Long.class, args.toArray()));
        if (!(raw instanceof List<?> keys) || keys.isEmpty()) return result;
        List<String> selects = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (Object key : keys) {
            Map<String, Object> f = findField(fields, String.valueOf(key));
            if (f == null || !NUMERIC.contains(str(f.get("field_type")))) continue;
            String expr = str(f.get("source_column"));
            String alias = String.valueOf(key);
            selects.add("IFNULL(SUM(" + expr + "),0) AS `" + alias + "__sum`");
            selects.add("IFNULL(AVG(" + expr + "),0) AS `" + alias + "__avg`");
            labels.add(alias);
        }
        if (labels.isEmpty()) return result;
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT " + String.join(", ", selects) + " FROM " + from + where, args.toArray());
        for (String key : labels) {
            Map<String, Object> agg = new LinkedHashMap<>();
            agg.put("sum", row.get(key + "__sum"));
            agg.put("avg", row.get(key + "__avg"));
            result.put(key, agg);
        }
        return result;
    }

    /* ==================== 展示结构 ==================== */

    private List<Map<String, Object>> toRows(List<Map<String, Object>> fields,
                                             List<Map<String, Object>> rawRows,
                                             JSONObject viewConfig, String groupField, String tableCode) {
        // 当前页的 AI 字段值一次捞回，避免每行一次查询
        Map<String, String> aiValues = aiValues(tableCode, fields, rawRows);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> raw : rawRows) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("_id", raw.get("_id"));
            row.put("_version", 1);
            for (Map<String, Object> f : fields) {
                String key = str(f.get("field_key"));
                if (isAiField(f)) raw.put(key, aiValues.get(str(raw.get("_id")) + "|" + key));
                row.put(key, cell(f, raw));
            }
            String color = rowColor(viewConfig, raw);
            if (color != null) row.put("_color", color);
            if (groupField != null) row.put("_group", keyOf(raw.get(groupField)));
            rows.add(row);
        }
        return rows;
    }

    private Object cell(Map<String, Object> f, Map<String, Object> raw) {
        String key = str(f.get("field_key"));
        JSONObject cfg = meta.json(f.get("config"));
        // ROLLUP 一律按数值渲染；FORMULA 看配置的结果类型，避免"0"和"0.00"两边打架
        String type = switch (str(f.get("field_type"))) {
            case "ROLLUP" -> "NUMBER";
            case "FORMULA" -> "NUMBER".equalsIgnoreCase(cfg.getString("resultType")) ? "NUMBER" : "TEXT";
            // AI 字段按配置的结果类型渲染：TEXT 原样、NUMBER 数值、SELECT 走选项映射（含颜色）
            case "AI" -> "NUMBER".equalsIgnoreCase(cfg.getString("resultType")) ? "NUMBER"
                    : "SELECT".equalsIgnoreCase(cfg.getString("resultType")) ? "SELECT" : "TEXT";
            default -> str(f.get("field_type"));
        };
        Object value = raw.get(key);
        Map<String, Object> cell = new LinkedHashMap<>();

        switch (type) {
            case "SELECT" -> {
                String v = value == null ? "" : String.valueOf(value);
                cell.put("value", v);
                String label = optionLabel(cfg, v);
                cell.put("label", label != null ? label : SheetStatus.label(v));
                cell.put("colorToken", optionColor(cfg, v, SheetStatus.colorToken(v)));
                return cell;
            }
            case "USER" -> {
                cell.put("id", value);
                cell.put("name", raw.get(key + "__name"));
                return cell;
            }
            case "PROGRESS" -> {
                double pct = value == null ? 0 : new BigDecimal(String.valueOf(value)).doubleValue();
                cell.put("value", pct);
                cell.put("label", Math.round(pct) + "%");
                cell.put("segments", cfg.get("segments"));
                return cell;
            }
            case "DATE" -> {
                cell.put("value", value == null ? null : String.valueOf(value));
                return cell;
            }
            case "NUMBER" -> {
                cell.put("value", value == null ? 0 : new BigDecimal(String.valueOf(value)));
                return cell;
            }
            default -> {
                cell.put("value", value == null ? null : String.valueOf(value));
                return cell;
            }
        }
    }

    private String optionLabel(JSONObject cfg, String value) {
        JSONArray options = cfg.getJSONArray("options");
        if (options == null) return null;
        for (int i = 0; i < options.size(); i++) {
            JSONObject o = options.getJSONObject(i);
            if (value.equals(String.valueOf(o.get("value")))) return o.getString("label");
        }
        return null;
    }

    private String optionColor(JSONObject cfg, String value, String fallback) {
        JSONArray options = cfg.getJSONArray("options");
        if (options == null) return fallback;
        for (int i = 0; i < options.size(); i++) {
            JSONObject o = options.getJSONObject(i);
            if (value.equals(String.valueOf(o.get("value")))) {
                String c = o.getString("colorToken");
                return c == null ? fallback : c;
            }
        }
        return fallback;
    }

    /** 行填色：规则来自视图配置，命中即着色，前端不判断 */
    private String rowColor(JSONObject viewConfig, Map<String, Object> raw) {
        JSONObject rule = viewConfig.getJSONObject("row_color");
        if (rule == null) return null;
        String field = rule.getString("field");
        JSONArray rules = rule.getJSONArray("rules");
        if (field == null || rules == null) return null;
        String actual = raw.get(field) == null ? "" : String.valueOf(raw.get(field));
        for (int i = 0; i < rules.size(); i++) {
            JSONObject r = rules.getJSONObject(i);
            if (actual.equals(String.valueOf(r.get("value")))) {
                String token = r.getString("colorToken");
                return token == null ? "default" : token;
            }
        }
        return null;
    }

    private List<Map<String, Object>> columns(List<Map<String, Object>> fields, boolean tableWritable) {
        List<Map<String, Object>> columns = new ArrayList<>();
        for (Map<String, Object> f : fields) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("key", str(f.get("field_key")));
            c.put("name", str(f.get("field_name")));
            c.put("type", str(f.get("field_type")));
            c.put("group", f.get("group_name"));
            c.put("groupSort", f.get("group_sort"));
            c.put("editable", tableWritable && "1".equals(String.valueOf(f.get("is_writable"))));
            c.put("options", meta.json(f.get("config")).get("options"));
            c.put("segments", meta.json(f.get("config")).get("segments"));
            if (isAiField(f)) {
                // AI 字段只读、不能筛选排序：把限制告诉前端，别让人点了没反应
                c.put("ai", true);
                c.put("filterable", false);
                c.put("sortable", false);
                c.put("resultType", meta.json(f.get("config")).getString("resultType"));
            }
            columns.add(c);
        }
        return columns;
    }

    private Map<String, Object> findField(List<Map<String, Object>> fields, String key) {
        return fields.stream().filter(f -> key.equals(str(f.get("field_key")))).findFirst().orElse(null);
    }

    /** AI 字段：值在 sheet_ai_value，没有业务表的物理列 */
    private boolean isAiField(Map<String, Object> f) {
        return f != null && "AI".equals(str(f.get("field_type")));
    }

    /**
     * 批量取当前页的 AI 字段值。
     *
     * <p>一次 IN 查询搞定，不做"每行一次"的 N+1；
     * 没生成过的行不在结果里，前端显示空即可。</p>
     */
    private Map<String, String> aiValues(String tableCode, List<Map<String, Object>> fields,
                                        List<Map<String, Object>> rawRows) {
        List<String> aiKeys = fields.stream().filter(this::isAiField)
                .map(f -> str(f.get("field_key"))).toList();
        if (aiKeys.isEmpty() || rawRows.isEmpty()) return Map.of();

        List<Object> args = new ArrayList<>();
        args.add(tableCode);
        args.addAll(aiKeys);
        List<String> idPlaceholders = new ArrayList<>();
        for (Map<String, Object> raw : rawRows) {
            Object id = raw.get("_id");
            if (id == null) continue;
            idPlaceholders.add("?");
            args.add(id);
        }
        if (idPlaceholders.isEmpty()) return Map.of();

        Map<String, String> out = new HashMap<>();
        List<Map<String, Object>> values = jdbcTemplate.queryForList(
                "SELECT record_id, field_key, value FROM sheet_ai_value WHERE table_code = ? " +
                        "AND field_key IN (" + String.join(",", aiKeys.stream().map(k -> "?").toList()) + ") " +
                        "AND record_id IN (" + String.join(",", idPlaceholders) + ")", args.toArray());
        for (Map<String, Object> v : values) {
            out.put(str(v.get("record_id")) + "|" + str(v.get("field_key")), str(v.get("value")));
        }
        return out;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static long longOf(Object o) {
        return o == null ? 0L : Long.parseLong(String.valueOf(o));
    }
}
