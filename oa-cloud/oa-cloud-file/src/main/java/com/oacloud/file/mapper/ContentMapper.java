package com.oacloud.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.file.entity.Content;
import org.apache.ibatis.annotations.Mapper;

/**
 * 通用内容 Mapper - aoa_content（笔记用 content_type='NOTE'）
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface ContentMapper extends BaseMapper<Content> {
}
