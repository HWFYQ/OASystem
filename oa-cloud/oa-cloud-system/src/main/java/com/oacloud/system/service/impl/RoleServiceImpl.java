package com.oacloud.system.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.system.entity.Position;
import com.oacloud.system.entity.Role;
import com.oacloud.system.entity.SystemMenu;
import com.oacloud.system.mapper.PositionMapper;
import com.oacloud.system.mapper.RoleMapper;
import com.oacloud.system.mapper.SystemMenuMapper;
import com.oacloud.system.service.RoleService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 角色权限服务实现
 * 【关键改动】不再操作 aoa_role_power_list，直接读写 aoa_role_.menu_ids(JSON)
 */
@Service
@RequiredArgsConstructor
public class RoleServiceImpl implements RoleService {

    private static final Set<String> BUILT_IN_ROLE_CODES = Set.of(
            "SYS_ADMIN", "COMPANY_LEADER", "DEPT_MANAGER", "EMPLOYEE",
            "HR_SPECIALIST", "FINANCE", "ADMIN_SPECIALIST", "INTERN"
    );

    private final RoleMapper roleMapper;
    private final PositionMapper positionMapper;
    private final SystemMenuMapper systemMenuMapper;

    // ================= 角色 =================

    @Override
    public List<Role> getRoleList() {
        return roleMapper.selectRoleList();
    }

    @Override
    public Role getRoleById(Long roleId) {
        return roleMapper.selectById(roleId);
    }

    @Override
    public boolean addRole(Role role) {
        if (role.getCreateTime() == null) {
            role.setCreateTime(new Date());
        }
        if (StrUtil.isBlank(role.getRoleType())) role.setRoleType("FUNCTIONAL");
        if (!"FUNCTIONAL".equalsIgnoreCase(role.getRoleType())) {
            throw new BusinessException("新增角色只能作为功能角色，核心角色由系统内置");
        }
        role.setRoleType("FUNCTIONAL");
        return roleMapper.insert(role) > 0;
    }

    @Override
    public boolean updateRole(Role role) {
        Role existing = role.getRoleId() == null ? null : roleMapper.selectById(role.getRoleId());
        if (existing == null) throw new BusinessException("角色不存在");
        if (StrUtil.isBlank(role.getRoleType())) role.setRoleType(existing.getRoleType());
        if (!Objects.equals(existing.getRoleType(), role.getRoleType())) {
            throw new BusinessException("内置角色类型不能修改");
        }
        if (BUILT_IN_ROLE_CODES.contains(existing.getRoleCode())
                && !Objects.equals(existing.getRoleCode(), role.getRoleCode())) {
            throw new BusinessException("内置角色编码不能修改");
        }
        return roleMapper.updateById(role) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteRole(Long roleId) {
        Role role = roleMapper.selectById(roleId);
        if (role == null) throw new BusinessException("角色不存在");
        if (BUILT_IN_ROLE_CODES.contains(role.getRoleCode())) {
            throw new BusinessException("内置核心角色和标准功能角色不能删除");
        }
        return roleMapper.deleteById(roleId) > 0;
    }

    @Override
    public List<Long> getRoleMenuIds(Long roleId) {
        Role role = roleMapper.selectById(roleId);
        if (role == null || StrUtil.isBlank(role.getMenuIds())) {
            return new ArrayList<>();
        }
        // 使用 Hutool JSONUtil 解析 JSON 数组字符串为 List<Long>
        try {
            return JSONUtil.toList(role.getMenuIds(), Long.class);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    @Override
    public List<SystemMenu> getRoleMenus(Long roleId) {
        List<Long> menuIds = getRoleMenuIds(roleId);
        if (CollUtil.isEmpty(menuIds)) {
            return new ArrayList<>();
        }
        // 拼接 "1,2,3" 形式给 Mapper ${ids} 使用
        String idsStr = menuIds.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));
        return systemMenuMapper.selectMenusByIds(idsStr);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean saveRoleMenuIds(Long roleId, List<Long> menuIdList) {
        Role role = new Role();
        role.setRoleId(roleId);
        // 使用 Hutool JSONUtil 将 List<Long> 序列化为 JSON 字符串
        role.setMenuIds(JSONUtil.toJsonStr(menuIdList == null ? new ArrayList<>() : menuIdList));
        return roleMapper.updateById(role) > 0;
    }

    // ================= 职位 =================

    @Override
    public List<Map<String, Object>> getPositionList() {
        return positionMapper.selectPositionList();
    }

    @Override
    public List<Position> getPositionsByDept(Long deptId) {
        return positionMapper.selectByDeptId(deptId);
    }

    // ================= 系统菜单 =================

    @Override
    public List<SystemMenu> getAllMenus() {
        return systemMenuMapper.selectAllMenus();
    }

    @Override
    public List<Map<String, Object>> getMenuTree() {
        List<SystemMenu> all = systemMenuMapper.selectAllMenus();
        return buildMenuTree(all);
    }

    @Override
    public boolean addMenu(SystemMenu menu) {
        prepareMenu(menu, false);
        return systemMenuMapper.insert(menu) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateMenu(SystemMenu menu) {
        if (menu.getMenuId() == null || systemMenuMapper.selectById(menu.getMenuId()) == null) {
            throw new BusinessException("菜单不存在");
        }
        prepareMenu(menu, true);
        boolean updated = systemMenuMapper.updateById(menu) > 0;
        if (updated) {
            updateChildGrades(menu.getMenuId(), menu.getMenuGrade());
        }
        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteMenu(Long menuId) {
        if (menuId == null || systemMenuMapper.selectById(menuId) == null) {
            throw new BusinessException("菜单不存在");
        }

        List<Long> menuIds = new ArrayList<>();
        collectMenuIds(menuId, menuIds);
        Set<Long> deletedIds = new HashSet<>(menuIds);

        // 菜单 ID 存在于角色 JSON 中，删除后同步剔除，避免角色保留失效权限。
        for (Role role : roleMapper.selectRoleList()) {
            List<Long> roleMenuIds = getRoleMenuIds(role.getRoleId());
            List<Long> remainingIds = roleMenuIds.stream()
                    .filter(id -> !deletedIds.contains(id))
                    .collect(Collectors.toList());
            if (remainingIds.size() != roleMenuIds.size()) {
                role.setMenuIds(JSONUtil.toJsonStr(remainingIds));
                roleMapper.updateById(role);
            }
        }

        for (int index = menuIds.size() - 1; index >= 0; index--) {
            systemMenuMapper.deleteById(menuIds.get(index));
        }
        return true;
    }

    // ================= 私有工具 =================

    /**
     * 基于 parentId 构建菜单树
     */
    private List<Map<String, Object>> buildMenuTree(List<SystemMenu> all) {
        if (CollUtil.isEmpty(all)) return new ArrayList<>();

        Map<Long, List<SystemMenu>> childrenByParent = all.stream()
                .collect(Collectors.groupingBy(m -> m.getParentId() == null ? 0L : m.getParentId()));

        List<Map<String, Object>> roots = new ArrayList<>();
        // 第一层: parentId = 0 或 null
        for (SystemMenu menu : all) {
            Long pid = menu.getParentId() == null ? 0L : menu.getParentId();
            if (pid == 0L) {
                roots.add(buildNode(menu, childrenByParent));
            }
        }
        return roots;
    }

    private Map<String, Object> buildNode(SystemMenu menu, Map<Long, List<SystemMenu>> childrenMap) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("menuId", menu.getMenuId());
        node.put("name", menu.getMenuName());
        node.put("path", menu.getMenuUrl());
        node.put("icon", menu.getMenuIcon());
        node.put("sortId", menu.getSortId());
        node.put("menuGrade", menu.getMenuGrade());
        node.put("menuType", menu.getMenuType());
        node.put("isShow", menu.getIsShow());
        node.put("permCode", menu.getPermCode());
        node.put("parentId", menu.getParentId());

        List<SystemMenu> children = childrenMap.getOrDefault(menu.getMenuId(), new ArrayList<>());
        if (CollUtil.isNotEmpty(children)) {
            List<Map<String, Object>> childList = new ArrayList<>();
            for (SystemMenu c : children) {
                childList.add(buildNode(c, childrenMap));
            }
            node.put("children", childList);
        }
        return node;
    }

    private void prepareMenu(SystemMenu menu, boolean updating) {
        if (StrUtil.isBlank(menu.getMenuName())) {
            throw new BusinessException("菜单名称不能为空");
        }
        menu.setMenuName(menu.getMenuName().trim());
        if (menu.getParentId() == null) {
            menu.setParentId(0L);
        }
        if (updating && wouldCreateCycle(menu.getMenuId(), menu.getParentId())) {
            throw new BusinessException("父菜单不能选择自身或其子菜单");
        }

        if (menu.getParentId() == 0) {
            menu.setMenuGrade(1);
        } else {
            SystemMenu parent = systemMenuMapper.selectById(menu.getParentId());
            if (parent == null) {
                throw new BusinessException("父菜单不存在");
            }
            menu.setMenuGrade((parent.getMenuGrade() == null ? 0 : parent.getMenuGrade()) + 1);
        }
        if (menu.getSortId() == null) {
            menu.setSortId(0);
        }
        if (!Arrays.asList("C", "M", "B").contains(menu.getMenuType())) {
            throw new BusinessException("菜单类型无效");
        }
        if (!"true".equalsIgnoreCase(menu.getIsShow()) && !"false".equalsIgnoreCase(menu.getIsShow())) {
            menu.setIsShow("true");
        } else {
            menu.setIsShow(menu.getIsShow().toLowerCase());
        }
    }

    private void collectMenuIds(Long parentId, List<Long> ids) {
        ids.add(parentId);
        for (SystemMenu child : systemMenuMapper.selectByParentId(parentId)) {
            collectMenuIds(child.getMenuId(), ids);
        }
    }

    private boolean wouldCreateCycle(Long menuId, Long parentId) {
        Long currentId = parentId;
        while (currentId != null && currentId != 0) {
            if (menuId.equals(currentId)) {
                return true;
            }
            SystemMenu current = systemMenuMapper.selectById(currentId);
            if (current == null) {
                return false;
            }
            currentId = current.getParentId();
        }
        return false;
    }

    private void updateChildGrades(Long parentId, Integer parentGrade) {
        for (SystemMenu child : systemMenuMapper.selectByParentId(parentId)) {
            int grade = (parentGrade == null ? 0 : parentGrade) + 1;
            if (!Objects.equals(child.getMenuGrade(), grade)) {
                SystemMenu update = new SystemMenu();
                update.setMenuId(child.getMenuId());
                update.setMenuGrade(grade);
                systemMenuMapper.updateById(update);
            }
            updateChildGrades(child.getMenuId(), grade);
        }
    }
}
