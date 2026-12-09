package com.oacloud.file.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 通用内容实体 - 对应新表 aoa_content（笔记用 content_type='NOTE'）
 */
@Data
@TableName(value = "aoa_content", autoResultMap = true)
public class Content implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 内容id */
    @TableId(value = "content_id", type = IdType.AUTO)
    private Long contentId;

    /** 内容类型：MAIL|NOTICE|DISCUSS|NOTE|NOTEPAPER|SCHEDULE|PLAN|REPLY|COMMENT|POLL_TITLE */
    private String contentType;

    /** 标题 */
    private String title;

    /** 内容正文 MEDIUMTEXT */
    private String content;

    /** 用户id */
    private Long userId;

    /** 部门id */
    private Long deptId;

    /** 状态 key（对应字典） */
    private String statusKey;

    /** 类型 key（对应字典 note_type id） */
    private String typeKey;

    /** 是否置顶 1=置顶 0=否 */
    private Integer top;

    /** 附件ID列表 JSON 数组 [fileId1, fileId2...] */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Long> attachIds;

    /** 扩展字段 JSON：笔记存 {catalogId, note_color, ...} */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private java.util.Map<String, Object> extra;

    /** 开始时间（业务通用） */
    private LocalDateTime startTime;

    /** 结束时间 */
    private LocalDateTime endTime;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 是否删除 0=正常 1=删除 */
    private Integer isDeleted;
}
