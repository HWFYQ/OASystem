package com.oacloud.mail.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 通用关系实体
 *  MAIL_RECIVER: source=content_id(mail), target=userId, read/star/trash flag
 *  MAIL_SENDER:  source=content_id(mail), target=userId (发件人)
 */
@Data
@TableName(value = "aoa_rel", autoResultMap = true)
public class Rel implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关系记录主键，数据库自增 */
    @TableId(value = "rel_id", type = IdType.AUTO)
    private Long relId;

    /** MAIL_RECIVER / MAIL_SENDER */
    private String relType;

    /** 邮件 content_id */
    private Long sourceId;

    /** 用户ID */
    private Long targetId;

    /** 已读标记 */
    private Integer readFlag;

    /** 星标标记 */
    private Integer starFlag;

    /** 垃圾桶标记 */
    private Integer trashFlag;

    private String statusKey;

    private Integer sortValue;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> extra;

    private LocalDateTime createTime;
}
