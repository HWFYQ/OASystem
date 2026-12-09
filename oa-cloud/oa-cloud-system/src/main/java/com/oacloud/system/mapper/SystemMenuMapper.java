package com.oacloud.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.system.entity.SystemMenu;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 系统菜单 Mapper
 */
@Mapper
public interface SystemMenuMapper extends BaseMapper<SystemMenu> {

    /**
     * 查询全部菜单（按层级、排序号排序），新增 perm_code
     */
    @Select("SELECT menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, " +
            "menu_grade, menu_type, is_show, perm_code " +
            "FROM aoa_sys_menu ORDER BY menu_grade, sort_id, menu_id")
    List<SystemMenu> selectAllMenus();

    /**
     * 根据父ID查询子菜单
     */
    @Select("SELECT menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, " +
            "menu_grade, menu_type, is_show, perm_code " +
            "FROM aoa_sys_menu WHERE parent_id = #{parentId} ORDER BY sort_id, menu_id")
    List<SystemMenu> selectByParentId(@Param("parentId") Long parentId);

    /**
     * 根据菜单ID列表批量查询 (用于角色 menu_ids JSON 展开后查询)
     * 使用 ${ids} 直接拼接，ids 由 Service 层预处理为 "1,2,3" 形式避免复杂
     */
    @Select("SELECT menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, " +
            "menu_grade, menu_type, is_show, perm_code " +
            "FROM aoa_sys_menu WHERE menu_id IN (${ids}) ORDER BY sort_id, menu_id")
    List<SystemMenu> selectMenusByIds(@Param("ids") String ids);
}
