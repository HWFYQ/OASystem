package com.oacloud.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.system.entity.Role;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 角色 Mapper
 * 【关键变更】不再操作 aoa_role_power_list，角色菜单权限存储在 aoa_role_.menu_ids(JSON)
 * Service 层使用 Hutool JSONUtil 对 menu_ids 序列化/反序列化
 */
@Mapper
public interface RoleMapper extends BaseMapper<Role> {

    /**
     * 查询角色列表 (按 roleValue 倒序，数值越大权重越高)
     */
    @Select("SELECT * FROM aoa_role_ ORDER BY role_value DESC")
    List<Role> selectRoleList();
}
