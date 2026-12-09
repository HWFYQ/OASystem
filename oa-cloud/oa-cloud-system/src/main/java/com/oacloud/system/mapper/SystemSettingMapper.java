package com.oacloud.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.system.entity.SystemSetting;
import org.apache.ibatis.annotations.Mapper;

/**
 * 系统参数 Mapper - 对应 aoa_system_setting
 */
@Mapper
public interface SystemSettingMapper extends BaseMapper<SystemSetting> {
}
