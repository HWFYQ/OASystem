package com.oacloud.task.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.task.entity.Dict;
import org.apache.ibatis.annotations.Mapper;

/**
 * 字典 Mapper - aoa_dict
 *
 * <p>继承 BaseMapper 获得通用 CRUD，按 dict_model（task_status/task_type）查询字典项。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface DictMapper extends BaseMapper<Dict> {
}
