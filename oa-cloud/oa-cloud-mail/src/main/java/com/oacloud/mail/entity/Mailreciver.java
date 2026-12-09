package com.oacloud.mail.entity;

import lombok.Data;

import java.io.Serializable;

/**
 * 收件人关系 DTO - 兼容旧参数（实际存 aoa_rel MAIL_RECIVER）
 */
@Data
public class Mailreciver implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 收件关系主键（= aoa_rel.rel_id） */
    private Long pkId;

    /** 已读标记：0 未读 / 1 已读 */
    private Long read;

    /** 星标标记：0 未星标 / 1 已星标 */
    private Long starred;

    /** 回收站标记：0 正常 / 1 已删除 */
    private Long trash;
}
