package com.oacloud.attendance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.attendance.entity.AttendanceVerify;
import org.apache.ibatis.annotations.Mapper;

/**
 * 定位未校验核验单 Mapper - aoa_attendance_verify
 * 统一使用 MyBatis Plus 条件构造器，不使用 XML
 */
@Mapper
public interface AttendanceVerifyMapper extends BaseMapper<AttendanceVerify> {
}
