package com.oacloud.notice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.notice.entity.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户 Mapper - aoa_user
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD（发布人姓名等只读查询）。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
