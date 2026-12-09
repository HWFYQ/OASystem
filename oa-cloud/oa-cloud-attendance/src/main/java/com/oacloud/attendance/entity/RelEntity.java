package com.oacloud.attendance.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 通用关系表 aoa_rel - 用于日程参与人 (SCHEDULE_USER)、通知已读(NOTICE_USER)、任务接收人(TASK_USER)
 * 日程参与人：rel_type='SCHEDULE_USER', source_id=content_id(schedule), target_id=user_id
 */
@Data
@TableName("aoa_rel")
public class RelEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 日程参与人 */
    public static final String TYPE_SCHEDULE_USER = "SCHEDULE_USER";
    /** 通知已读 */
    public static final String TYPE_NOTICE_USER = "NOTICE_USER";
    /** 任务接收人 */
    public static final String TYPE_TASK_USER = "TASK_USER";

    /** 主键 */
    @TableId(value = "rel_id", type = IdType.AUTO)
    private Long relId;

    /** 关系类型：SCHEDULE_USER / NOTICE_USER / TASK_USER */
    private String relType;

    /** 源ID：schedule/content_id / task_id / notice/content_id */
    private Long sourceId;

    /** 目标ID：user_id */
    private Long targetId;

    /** 是否已读（通知用） */
    private Integer readFlag;

    /** 是否星标 */
    private Integer starFlag;

    /** 是否回收站 */
    private Integer trashFlag;

    /** 状态key（任务接收人独立状态等） */
    private Integer statusKey;

    /** 排序值 */
    private Integer sortValue;

    /** 扩展 JSON */
    private String extra;

    /** 创建时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createTime;
}
