package com.oacloud.task.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.task.entity.TaskRel;
import org.apache.ibatis.annotations.Mapper;

/**
 * 任务接收人/通用关系 Mapper - 精简表 aoa_rel
 *
 * <p>继承 BaseMapper 获得通用 CRUD，任务接收人的增删查都走本接口
 * （rel_type='TASK_USER'，source_id=任务ID，target_id=接收人用户ID）。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface TaskRelMapper extends BaseMapper<TaskRel> {
}
