package com.oacloud.rdm.sheet.metadata;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 表格元数据：表注册 / 字段定义 / 视图配置。
 *
 * <p>元数据是表格内核唯一的"配置源"：读 SQL 由它拼装，列权限由它过滤，
 * 前端拿到的 columns 直接决定渲染什么——前端不做任何业务判断。</p>
 */
@Service
@RequiredArgsConstructor
public class SheetMetaService {

    private final JdbcTemplate jdbcTemplate;
    private final SheetAccessService access;

    /**
     * 当前用户可见的表。
     *
     * <p>先取启用中的表，再按表级权限过滤——过滤放在 Java 而不是 SQL，
     * 是因为 ACL 判定要拼"本人 + 我的角色"，写成 SQL 会变成一堆 OR 且难以复用同一份规则。</p>
     */
    public List<Map<String, Object>> tables(Long userId, List<String> permCodes) {
        List<Map<String, Object>> all = jdbcTemplate.queryForList(
                "SELECT table_id, table_code, table_name, source_type, source_table, adapter_bean, scope_type, icon, " +
                        "owner_id, visibility FROM sheet_table " +
                        "WHERE is_deleted = 0 AND status = 'ACTIVE' ORDER BY table_id");
        return access.filterReadable(all, userId, permCodes);
    }

    public Map<String, Object> table(String tableCode) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM sheet_table WHERE table_code = ? AND is_deleted = 0", tableCode);
        if (rows.isEmpty()) throw new BusinessException("表不存在：" + tableCode);
        return rows.get(0);
    }

    /**
     * 取表 + 校验读权限。
     *
     * <p>对外入口（Controller / 表单 / 引擎）一律走这个，而不是 {@link #table(String)}：
     * 后者只回答"表存不存在"，回答不了"你能不能看"，容易漏校验。</p>
     */
    public Map<String, Object> tableFor(String tableCode, Long userId, List<String> permCodes) {
        Map<String, Object> table = table(tableCode);
        access.requireRead(table, userId, permCodes);
        return table;
    }

    public Map<String, Object> table(long tableId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM sheet_table WHERE table_id = ? AND is_deleted = 0", tableId);
        if (rows.isEmpty()) throw new BusinessException("表不存在：" + tableId);
        return rows.get(0);
    }

    /** 表配置：{"from":"... JOIN ...","pk":"t.task_id","projectFilter":"t.project_id"} */
    public JSONObject tableConfig(Map<String, Object> table) {
        return json(table.get("config"));
    }

    /**
     * 字段列表（已按列级权限过滤）。
     * perm_codes 为空 = 所有人可见；否则用户必须命中其中一个权限码。
     */
    public List<Map<String, Object>> fields(long tableId, List<String> userPermCodes) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT field_id, field_key, field_name, group_name, group_sort, field_type, source_column, " +
                        "config, expression, depends, sort, is_primary, is_required, is_writable, perm_codes " +
                        "FROM sheet_field WHERE table_id = ? AND is_deleted = 0 ORDER BY sort, field_id", tableId);
        List<Map<String, Object>> visible = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            if (fieldVisible(row, userPermCodes)) visible.add(row);
        }
        return visible;
    }

    public Map<String, Object> field(long tableId, String fieldKey) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM sheet_field WHERE table_id = ? AND field_key = ? AND is_deleted = 0",
                tableId, fieldKey);
        if (rows.isEmpty()) throw new BusinessException("字段不存在：" + fieldKey);
        return rows.get(0);
    }

    /** 视图列表：共享视图 + 本人个人视图 */
    public List<Map<String, Object>> views(long tableId, Long userId) {
        return jdbcTemplate.queryForList(
                "SELECT view_id, table_id, view_type, view_name, is_personal, owner_id, is_default, sort " +
                        "FROM sheet_view WHERE table_id = ? AND is_deleted = 0 " +
                        "AND (is_personal = 0 OR owner_id = ?) ORDER BY sort, view_id",
                tableId, userId);
    }

    public Map<String, Object> view(long viewId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT * FROM sheet_view WHERE view_id = ? AND is_deleted = 0", viewId);
        if (rows.isEmpty()) throw new BusinessException("视图不存在：" + viewId);
        return rows.get(0);
    }

    private boolean fieldVisible(Map<String, Object> field, List<String> userPermCodes) {
        Object raw = field.get("perm_codes");
        if (raw == null || String.valueOf(raw).isBlank()) return true;
        if (userPermCodes == null || userPermCodes.isEmpty()) return false;
        for (String code : String.valueOf(raw).split(",")) {
            if (code.isBlank()) continue;
            if (userPermCodes.contains(code.trim())) return true;
        }
        return false;
    }

    public JSONObject json(Object raw) {
        if (raw == null) return new JSONObject();
        if (raw instanceof JSONObject o) return o;
        String text = String.valueOf(raw);
        if (text.isBlank()) return new JSONObject();
        try {
            return JSON.parseObject(text);
        } catch (Exception e) {
            return new JSONObject();
        }
    }
}
