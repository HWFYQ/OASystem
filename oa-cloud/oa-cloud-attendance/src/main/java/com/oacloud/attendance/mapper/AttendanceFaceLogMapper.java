package com.oacloud.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.attendance.entity.AttendanceFaceLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 人脸校验流水 Mapper
 * 统一使用 MyBatis Plus 条件构造器，不使用 XML
 */
@Mapper
public interface AttendanceFaceLogMapper extends BaseMapper<AttendanceFaceLog> {
}
