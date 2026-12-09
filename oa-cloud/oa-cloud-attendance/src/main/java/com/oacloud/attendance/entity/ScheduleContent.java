package com.oacloud.attendance.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.SqlCondition;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 日程实体 - 复用精简表 aoa_content (content_type='schedule')
 * 额外字段：地点、URI、提醒 存放到 extra JSON
 */
@Data
@TableName("aoa_content")
public class ScheduleContent implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 内容类型常量 */
    public static final String CONTENT_TYPE = "SCHEDULE";

    /** 主键ID */
    @TableId(value = "content_id", type = IdType.AUTO)
    private Long contentId;

    /** 内容类型 = schedule */
    @TableField(condition = SqlCondition.EQUAL)
    private String contentType = CONTENT_TYPE;

    /** 日程标题 */
    private String title;

    /** 日程描述 / 详细描述 (miaoshu) */
    private String content;

    /** 创建人ID */
    private Long userId;

    /** 部门ID */
    private Long deptId;

    /** 状态key */
    private Integer statusKey;

    /** 类型key */
    private Integer typeKey;

    /** 是否置顶 (TINYINT) */
    private Integer top;

    /** 附件ID数组 JSON */
    private String attachIds;

    /** 扩展字段 JSON：{location, uri, remind, startTime, endTime, scheduleDescribe, miaoshu} */
    private String extra;

    /** 创建时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createTime;

    /** 更新时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updateTime;

    /** 逻辑删除 */
    private Integer isDeleted;

    /* ========== 兼容旧字段别名 ========== */

    /** scheduleId -> contentId */
    public Long getScheduleId() {
        return this.contentId;
    }
    public void setScheduleId(Long scheduleId) {
        this.contentId = scheduleId;
    }

    /** statusId -> statusKey */
    public Long getStatusId() {
        return this.statusKey != null ? this.statusKey.longValue() : null;
    }
    public void setStatusId(Long statusId) {
        this.statusKey = statusId != null ? statusId.intValue() : null;
    }

    /** typeId -> typeKey */
    public Long getTypeId() {
        return this.typeKey != null ? this.typeKey.longValue() : null;
    }
    public void setTypeId(Long typeId) {
        this.typeKey = typeId != null ? typeId.intValue() : null;
    }
}
