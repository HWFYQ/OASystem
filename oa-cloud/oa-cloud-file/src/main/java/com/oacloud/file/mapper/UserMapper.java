package com.oacloud.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.file.entity.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户 Mapper - aoa_user
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD（笔记作者姓名解析）。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
