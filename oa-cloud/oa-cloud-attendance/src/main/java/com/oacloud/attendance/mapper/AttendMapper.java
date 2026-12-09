package com.oacloud.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.attendance.entity.Attend;
import org.apache.ibatis.annotations.Mapper;

/**
 * 考勤打卡 Mapper - 精简表 aoa_attends
 * 统一使用 MyBatis Plus 条件构造器，不使用 XML
 */
@Mapper
public interface AttendMapper extends BaseMapper<Attend> {
}
