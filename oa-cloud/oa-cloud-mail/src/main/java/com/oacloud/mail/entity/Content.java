package com.oacloud.mail.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 通用内容实体 - 邮件用 aoa_content(content_type='MAIL')
 */
@Data
@TableName(value = "aoa_content", autoResultMap = true)
public class Content implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 内容主键（= 邮件ID），数据库自增 */
    @TableId(value = "content_id", type = IdType.AUTO)
    private Long contentId;

    /** MAIL | NOTICE | DISCUSS | NOTE | ... */
    private String contentType;

    /** 邮件标题 */
    private String title;

    /** 邮件正文 MEDIUMTEXT */
    private String content;

    /** 发件人用户ID (inMailPushUserId) */
    private Long userId;

    private Long deptId;

    /** 邮件状态 key */
    private String statusKey;

    private String typeKey;

    private Integer top;

    /** 附件ID数组 */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Long> attachIds;

    /** 扩展：{mailnumberId, inMailUrl, mailtype, mailMessageId, pushState, inMailFileId} */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> extra;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    private Integer isDeleted;
}
