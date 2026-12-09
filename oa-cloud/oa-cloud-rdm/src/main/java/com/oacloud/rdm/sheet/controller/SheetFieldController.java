package com.oacloud.rdm.sheet.controller;

import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.rdm.sheet.metadata.SheetFieldService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 字段配置接口（P4a）。
 *
 * <p>路径刻意与 {@link SheetController#fields} 分开：那个是"按列权限过滤后的可见字段"，给表格渲染用；
 * 这里是"管理员看全部字段并改配置"，权限码与数据口径都不一样，混成一个接口必然打架。</p>
 */
@Tag(name = "智能表格字段配置", description = "字段增删改、排序、可选业务列")
@RestController
@RequestMapping("/api/rdm/sheet/field-config/{code}")
@RequiredArgsConstructor
public class SheetFieldController {

    private final SheetFieldService fieldService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "字段配置列表（含主列、软删标记与视图引用数）")
    @GetMapping
    public R<Map<String, Object>> console(@PathVariable String code,
                                          @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:field:manage");
        return R.ok(fieldService.console(userId, permissionGuard.permissionCodes(userId), code));
    }

    @Operation(summary = "可选的业务列（来源是表配置 from 的真实列，前端只挑不写 SQL）")
    @GetMapping("/columns")
    public R<List<Map<String, Object>>> columns(@PathVariable String code,
                                                @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:field:manage");
        return R.ok(fieldService.columns(userId, permissionGuard.permissionCodes(userId), code));
    }

    @Operation(summary = "新增字段（可选同步进某个视图的列白名单）")
    @PostMapping
    public R<Map<String, Object>> create(@PathVariable String code,
                                         @RequestParam(required = false) Long viewId,
                                         @RequestBody Map<String, Object> body,
                                         @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:field:manage");
        return R.ok(fieldService.create(userId, permissionGuard.permissionCodes(userId), code, body, viewId));
    }

    @Operation(summary = "更新字段（标识不可改；改 AI 提示词会清空历史生成值）")
    @PutMapping("/{fieldKey}")
    public R<Map<String, Object>> update(@PathVariable String code,
                                         @PathVariable String fieldKey,
                                         @RequestBody Map<String, Object> body,
                                         @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:field:manage");
        return R.ok(fieldService.update(userId, permissionGuard.permissionCodes(userId), code, fieldKey, body));
    }

    @Operation(summary = "删除字段（主列不可删；软删并从所有视图摘除）")
    @DeleteMapping("/{fieldKey}")
    public R<Map<String, Object>> delete(@PathVariable String code,
                                         @PathVariable String fieldKey,
                                         @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:field:manage");
        return R.ok(fieldService.delete(userId, permissionGuard.permissionCodes(userId), code, fieldKey));
    }

    @Operation(summary = "批量调整字段顺序")
    @PatchMapping("/sort")
    public R<Boolean> sort(@PathVariable String code,
                           @RequestBody List<Map<String, Object>> items,
                           @RequestHeader("X-User-Id") Long userId) {
        permissionGuard.require(userId, "sheet:field:manage");
        return R.ok(fieldService.sort(userId, permissionGuard.permissionCodes(userId), code, items));
    }
}
