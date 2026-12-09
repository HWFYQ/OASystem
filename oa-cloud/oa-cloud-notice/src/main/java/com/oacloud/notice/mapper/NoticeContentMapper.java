package com.oacloud.notice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.notice.entity.NoticeContent;
import org.apache.ibatis.annotations.Mapper;

/**
 * 通知主体 Mapper - 复用精简表 aoa_content (content_type='notice')
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface NoticeContentMapper extends BaseMapper<NoticeContent> {
}
