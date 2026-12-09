package com.oacloud.notice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.notice.entity.NoticeRel;
import org.apache.ibatis.annotations.Mapper;

/**
 * 通知已读关联 Mapper - 精简表 aoa_rel (NOTICE_USER)
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD，已读/未读记录读写都走本接口。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface NoticeRelMapper extends BaseMapper<NoticeRel> {
}
