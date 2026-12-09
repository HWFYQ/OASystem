package com.oacloud.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.system.entity.UserRole;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface UserRoleMapper extends BaseMapper<UserRole> {

    @Select("SELECT role_id FROM aoa_user_role WHERE user_id = #{userId} AND is_active = 1 " +
            "AND (valid_from IS NULL OR valid_from <= CURRENT_DATE) " +
            "AND (valid_until IS NULL OR valid_until >= CURRENT_DATE) ORDER BY role_id")
    List<Long> selectEffectiveRoleIds(@Param("userId") Long userId);

    @Delete("DELETE FROM aoa_user_role WHERE user_id = #{userId}")
    int deleteByUserId(@Param("userId") Long userId);
}
