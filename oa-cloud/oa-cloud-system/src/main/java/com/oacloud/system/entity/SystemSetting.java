package com.oacloud.system.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 系统参数与界面个性化配置 - 对应表 aoa_system_setting
 *
 * setting_group 取值：COMMON / UI / LOGIN / AI / SECURITY
 */
@Data
@TableName("aoa_system_setting")
public class SystemSetting implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 参数键（主键） */
    @TableId("setting_key")
    private String settingKey;

    /** 参数值 */
    private String settingValue;

    /** 分组 */
    private String settingGroup;

    /** 参数名称 */
    private String settingName;

    /** 备注 */
    private String remark;

    /** 最后修改人 */
    private Long updateBy;

    /** 最后修改时间 */
    private Date updateTime;
}
