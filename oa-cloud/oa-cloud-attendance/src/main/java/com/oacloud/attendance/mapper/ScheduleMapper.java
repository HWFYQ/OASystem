package com.oacloud.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.attendance.entity.ScheduleContent;
import org.apache.ibatis.annotations.Mapper;

/**
 * 日程管理 Mapper - 复用精简表 aoa_content (content_type='schedule')
 * 统一使用 MyBatis Plus 条件构造器，不使用 XML
 */
@Mapper
public interface ScheduleMapper extends BaseMapper<ScheduleContent> {
}
