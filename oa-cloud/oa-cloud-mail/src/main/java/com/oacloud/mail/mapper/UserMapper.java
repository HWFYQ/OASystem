package com.oacloud.mail.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.mail.entity.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户 Mapper - aoa_user（收件人解析与 settings 账号 JSON 读写）
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface UserMapper extends BaseMapper<User> {
}
