package com.oacloud.mail.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.mail.entity.Content;
import org.apache.ibatis.annotations.Mapper;

/**
 * 邮件内容 Mapper - aoa_content（content_type='MAIL'）
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface ContentMapper extends BaseMapper<Content> {
}
