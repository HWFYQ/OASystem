package com.oacloud.address.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.address.entity.Contact;
import org.apache.ibatis.annotations.Mapper;

/**
 * 联系人 Mapper - 对应 aoa_contact
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD，联系人增删改查都走本接口。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface ContactMapper extends BaseMapper<Contact> {
}
