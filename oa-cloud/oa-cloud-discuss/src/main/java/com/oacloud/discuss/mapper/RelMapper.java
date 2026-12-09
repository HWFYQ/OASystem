package com.oacloud.discuss.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.discuss.entity.Rel;
import org.apache.ibatis.annotations.Mapper;

/**
 * 通用关系 Mapper - aoa_rel（点赞 LOVE_*、投票 VOTE_USER）
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface RelMapper extends BaseMapper<Rel> {
}
