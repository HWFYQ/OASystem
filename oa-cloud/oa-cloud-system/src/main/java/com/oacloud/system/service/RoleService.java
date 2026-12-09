package com.oacloud.system.service;

import com.oacloud.system.entity.Position;
import com.oacloud.system.entity.Role;
import com.oacloud.system.entity.SystemMenu;

import java.util.List;
import java.util.Map;

/**
 * 角色权限服务
 * 【关键变更】不再使用 aoa_role_power_list，菜单ID存储在 aoa_role_.menu_ids(JSON) 字段
 */
public interface RoleService {

    // ================= 角色 =================
    List<Role> getRoleList();

    Role getRoleById(Long roleId);

    boolean addRole(Role role);

    boolean updateRole(Role role);

    boolean deleteRole(Long roleId);

    /**
     * 查询角色关联的菜单ID列表 (从 menu_ids JSON 解析)
     * 返回 List<Long> 菜单ID数组
     */
    List<Long> getRoleMenuIds(Long roleId);

    /**
     * 查询角色关联的菜单明细 (解析 menu_ids JSON 后查 aoa_sys_menu)
     */
    List<SystemMenu> getRoleMenus(Long roleId);

    /**
     * 保存角色菜单权限
     * @param roleId 角色ID
     * @param menuIdList 菜单ID数组 (前端传 Long 数组即可)
     */
    boolean saveRoleMenuIds(Long roleId, List<Long> menuIdList);

    // ================= 职位 =================
    List<Map<String, Object>> getPositionList();

    List<Position> getPositionsByDept(Long deptId);

    // ================= 系统菜单 =================
    List<SystemMenu> getAllMenus();

    /**
     * 返回菜单树结构
     */
    List<Map<String, Object>> getMenuTree();

    boolean addMenu(SystemMenu menu);

    boolean updateMenu(SystemMenu menu);

    boolean deleteMenu(Long menuId);
}
