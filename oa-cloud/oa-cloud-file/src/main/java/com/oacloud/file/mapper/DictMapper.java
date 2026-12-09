package com.oacloud.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.file.entity.Dict;
import org.apache.ibatis.annotations.Mapper;

/**
 * 字典 Mapper - aoa_dict（笔记目录 note_catalog / 笔记类型 note_type）
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface DictMapper extends BaseMapper<Dict> {
}
