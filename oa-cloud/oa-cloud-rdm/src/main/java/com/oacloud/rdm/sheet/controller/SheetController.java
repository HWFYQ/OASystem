package com.oacloud.rdm.sheet.controller;

import com.alibaba.fastjson2.JSONObject;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.sheet.adapter.SheetWriteAdapter;
import com.oacloud.rdm.sheet.engine.SheetQueryEngine;
import com.oacloud.rdm.sheet.metadata.SheetAccessService;
import com.oacloud.rdm.sheet.metadata.SheetMetaService;
import com.oacloud.rdm.sheet.metadata.SheetNativeTableService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 智能表格对外接口。
 *
 * <p>前端只消费结果：columns 决定渲染什么、rows 已是展示结构、aggregates/groups 已算好。
 * 所有权限、可见范围、状态映射、表达式校验都在后端完成。</p>
 */
@Tag(name = "智能表格", description = "元数据、字段、视图与记录查询/更新")
@RestController
@RequestMapping("/api/rdm/sheet")
@RequiredArgsConstructor
public class SheetController {

    /** 允许前端保存的视图配置键：只放行展示相关配置，避免把元数据配置写坏 */
    private static final Set<String> EDITABLE_VIEW_KEYS = Set.of(
            "filters", "sorts", "columns", "group_by", "group_field",
            "row_color", "row_height", "gantt", "kanban");

    private final SheetMetaService meta;
    private final SheetQueryEngine engine;
    private final PermissionGuard permissionGuard;
    private final JdbcTemplate jdbcTemplate;
    private final List<SheetWriteAdapter> adapters;
    private final SheetNativeTableService nativeService;
    private final SheetAccessService access;

    @Operation(summary = "可见的表列表（已按表级权限过滤）")
    @GetMapping("/tables")
    public R<List<Map<String, Object>>> tables(@RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        return R.ok(meta.tables(userId, permissionGuard.permissionCodes(userId)));
    }

    @Operation(summary = "表的字段定义（已按列级权限过滤，含列分组用于多级表头）")
    @GetMapping("/tables/{code}/fields")
    public R<List<Map<String, Object>>> fields(@PathVariable String code,
                                               @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        List<String> permCodes = permissionGuard.permissionCodes(userId);
        Map<String, Object> table = meta.tableFor(code, userId, permCodes);
        return R.ok(meta.fields(Long.parseLong(String.valueOf(table.get("table_id"))), permCodes));
    }

    @Operation(summary = "表的视图列表（共享 + 我的）")
    @GetMapping("/tables/{code}/views")
    public R<List<Map<String, Object>>> views(@PathVariable String code,
                                              @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        Map<String, Object> table = meta.tableFor(code, userId, permissionGuard.permissionCodes(userId));
        return R.ok(meta.views(Long.parseLong(String.valueOf(table.get("table_id"))), userId));
    }

    @Operation(summary = "按视图查询记录（后端算好展示结构，前端只渲染）")
    @PostMapping("/views/{viewId}/records")
    public R<Map<String, Object>> records(@PathVariable Long viewId,
                                          @RequestBody(required = false) Map<String, Object> body,
                                          @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:read");
        Map<String, Object> req = body == null ? Map.of() : body;
        return R.ok(engine.query(userId, permissionGuard.permissionCodes(userId), viewId, req));
    }

    @Operation(summary = "保存视图配置（筛选/排序/字段显隐/分组/行填色）")
    @PatchMapping("/views/{viewId}")
    public R<Boolean> saveView(@PathVariable Long viewId,
                               @RequestBody Map<String, Object> body,
                               @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:view:manage");
        Map<String, Object> view = meta.view(viewId);
        // 视图属于某张表，改动会落在所有能看到这张表的人眼里，
        // 所以要先确认他能看到这张表；私有表不该被别人改视图
        access.requireRead(meta.table(((Number) view.get("table_id")).longValue()), userId,
                permissionGuard.permissionCodes(userId));
        if ("1".equals(String.valueOf(view.get("is_personal")))
                && !String.valueOf(userId).equals(String.valueOf(view.get("owner_id")))) {
            throw new BusinessException("只能修改自己的个人视图");
        }
        JSONObject cfg = meta.json(view.get("config"));
        for (String key : EDITABLE_VIEW_KEYS) {
            if (body.containsKey(key)) cfg.put(key, body.get(key));
        }
        int updated = jdbcTemplate.update(
                "UPDATE sheet_view SET config = ? WHERE view_id = ?", cfg.toJSONString(), viewId);
        return R.ok(updated > 0);
    }

    @Operation(summary = "更新记录的单个字段（映射表经 Adapter 校验；自建表走原生表服务）")
    @PatchMapping("/records/{id}")
    public R<Map<String, Object>> update(@PathVariable Long id,
                                         @RequestBody Map<String, Object> body,
                                         @RequestHeader("X-User-Id") Long userId) {
        String tableCode = String.valueOf(body.get("table"));
        if (isNative(tableCode)) {
            permissionGuard.require(userId, "sheet:record:write");
            return R.ok(nativeService.update(userId, permissionGuard.permissionCodes(userId), tableCode, id,
                    String.valueOf(body.get("field")), body.get("value")));
        }
        SheetWriteAdapter adapter = adapterOf(tableCode);
        return R.ok(adapter.update(userId, id, String.valueOf(body.get("field")), body.get("value")));
    }

    @Operation(summary = "批量更新：多选后改状态 / 改负责人（逐条走校验）")
    @PostMapping("/records/batch")
    public R<Map<String, Object>> batchUpdate(@RequestBody Map<String, Object> body,
                                              @RequestHeader("X-User-Id") Long userId) {
        Object raw = body.get("ids");
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new BusinessException("请选择要修改的记录");
        }
        List<Long> ids = list.stream().map(o -> Long.valueOf(String.valueOf(o))).toList();
        String tableCode = String.valueOf(body.get("table"));
        String field = String.valueOf(body.get("field"));
        if (isNative(tableCode)) {
            permissionGuard.require(userId, "sheet:record:write");
            List<String> permCodes = permissionGuard.permissionCodes(userId);
            // 逐条调用而不是一条 SQL 批量改：与映射表口径一致，任意一条失败时能说清是哪条
            int updated = 0;
            for (Long id : ids) {
                Object n = nativeService.update(userId, permCodes, tableCode, id, field, body.get("value"))
                        .get("updated");
                updated += n instanceof Number num ? num.intValue() : 0;
            }
            return R.ok(Map.of("updated", updated, "requested", ids.size(), "field", field,
                    "value", body.get("value") == null ? "" : body.get("value")));
        }
        SheetWriteAdapter adapter = adapterOf(tableCode);
        return R.ok(adapter.batchUpdate(userId, ids, field, body.get("value")));
    }

    /** 自建表没有 Adapter：它的数据本来就在本系统里，写入规则由原生表服务管 */
    private boolean isNative(String tableCode) {
        return "NATIVE".equals(String.valueOf(meta.table(tableCode).get("source_type")));
    }

    private SheetWriteAdapter adapterOf(String tableCode) {
        return adapters.stream()
                .filter(a -> a.tableCode().equalsIgnoreCase(tableCode))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("没有可用的写入适配器：" + tableCode));
    }
}
