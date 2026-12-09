package com.oacloud.system.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.system.entity.SystemMenu;
import com.oacloud.system.mapper.SystemMenuMapper;
import com.oacloud.system.service.RoleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 系统菜单管理 Controller (独立 CRUD)
 * 与 RoleController 中的 /api/menu/* 路径并存，互不冲突
 * 路径前缀: /api/system/menu
 */
@Tag(name = "系统菜单管理")
@RestController
@RequestMapping("/api/system/menu")
@RequiredArgsConstructor
public class SystemMenuController {

    private final SystemMenuMapper systemMenuMapper;
    private final RoleService roleService;
    private final PermissionGuard permissionGuard;

    @Operation(summary = "菜单分页")
    @GetMapping("/page")
    public R<PageResult<SystemMenu>> page(@RequestParam(defaultValue = "1") Long current,
                                          @RequestParam(defaultValue = "10") Long size,
                                          @RequestParam(required = false) String menuName) {
        Page<SystemMenu> page = new Page<>(current, size);
        LambdaQueryWrapper<SystemMenu> qw = new LambdaQueryWrapper<>();
        if (menuName != null && !menuName.isBlank()) {
            qw.like(SystemMenu::getMenuName, menuName);
        }
        qw.orderByAsc(SystemMenu::getSortId, SystemMenu::getMenuId);
        var result = systemMenuMapper.selectPage(page, qw);
        return R.ok(PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize()));
    }

    @Operation(summary = "菜单树")
    @GetMapping("/tree")
    public R<List<Map<String, Object>>> tree() {
        return R.ok(roleService.getMenuTree());
    }

    @Operation(summary = "所有菜单(平铺)")
    @GetMapping("/list")
    public R<List<SystemMenu>> list() {
        return R.ok(systemMenuMapper.selectAllMenus());
    }

    @Operation(summary = "菜单详情")
    @GetMapping("/{id}")
    public R<SystemMenu> detail(@PathVariable Long id) {
        return R.ok(systemMenuMapper.selectById(id));
    }

    @Operation(summary = "新增菜单")
    @PostMapping
    public R<Void> add(@RequestBody Map<String, Object> payload,
                       @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:role:manage");
        SystemMenu menu = toSystemMenu(payload);
        return roleService.addMenu(menu) ? R.ok() : R.fail("新增菜单失败");
    }

    @Operation(summary = "修改菜单")
    @PutMapping
    public R<Void> update(@RequestBody Map<String, Object> payload,
                          @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:role:manage");
        SystemMenu menu = toSystemMenu(payload);
        return roleService.updateMenu(menu) ? R.ok() : R.fail("修改菜单失败");
    }

    @Operation(summary = "删除菜单")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id, @RequestHeader("X-User-Id") Long requesterId) {
        permissionGuard.require(requesterId, "system:role:manage");
        return roleService.deleteMenu(id) ? R.ok() : R.fail("删除菜单失败");
    }

    /**
     * 兼容管理页面的展示字段(name/path/type/visible)与实体字段(menuName/menuUrl/menuType/isShow)。
     */
    private SystemMenu toSystemMenu(Map<String, Object> payload) {
        SystemMenu menu = new SystemMenu();
        menu.setMenuId(toLong(valueOf(payload, "menuId", "id")));
        menu.setMenuName(toString(valueOf(payload, "menuName", "name")));
        menu.setMenuIcon(toString(valueOf(payload, "menuIcon", "icon")));
        menu.setMenuUrl(toString(valueOf(payload, "menuUrl", "path")));
        menu.setParentId(toLong(valueOf(payload, "parentId", "parent_id")));
        menu.setSortId(toInteger(valueOf(payload, "sortId", "sortNum", "sort_id")));
        menu.setMenuGrade(toInteger(valueOf(payload, "menuGrade", "level", "menu_grade")));
        menu.setMenuType(toMenuType(valueOf(payload, "menuType", "type", "menu_type")));
        menu.setIsShow(toShowValue(valueOf(payload, "isShow", "visible", "is_show")));
        menu.setPermCode(toString(valueOf(payload, "permCode", "perm_code")));
        return menu;
    }

    private Object valueOf(Map<String, Object> payload, String... keys) {
        for (String key : keys) {
            Object value = payload.get(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private Long toLong(Object value) {
        if (value == null || value.toString().isBlank()) return null;
        return Long.valueOf(value.toString());
    }

    private Integer toInteger(Object value) {
        if (value == null || value.toString().isBlank()) return null;
        return Integer.valueOf(value.toString());
    }

    private String toString(Object value) {
        return value == null ? null : value.toString();
    }

    private String toMenuType(Object value) {
        if (value == null) return null;
        String type = value.toString();
        if ("0".equals(type) || "C".equalsIgnoreCase(type)) return "C";
        if ("2".equals(type) || "B".equalsIgnoreCase(type)) return "B";
        return "M";
    }

    private String toShowValue(Object value) {
        if (value == null) return null;
        String show = value.toString();
        return ("0".equals(show) || "false".equalsIgnoreCase(show)) ? "false" : "true";
    }
}
