package com.oacloud.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.attendance.entity.RelEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 通用关系 Mapper - 精简表 aoa_rel
 * 用于日程参与人(SCHEDULE_USER)、通知已读(NOTICE_USER)、任务接收人(TASK_USER)
 */
@Mapper
public interface RelMapper extends BaseMapper<RelEntity> {
}
