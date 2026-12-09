package com.oacloud.mail.entity;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 邮件 DTO - 兼容旧前端参数（不直接映射表；实际存 aoa_content content_type='MAIL'）
 */
@Data
public class Inmaillist implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 邮件ID（= aoa_content.content_id） */
    private Long inMailId;

    /** 邮件标题 */
    private String inMailTitle;

    /** 邮件正文 */
    private String inMailContent;

    /** 创建时间（展示字段，后端组装） */
    private Date inMailCreateTime;

    /** 推送状态（0=草稿，落 extra.pushState） */
    private Long inMailPushState;

    /** 发件人用户ID */
    private Long inMailPushUserId;

    /** 邮件状态（数字兼容字段，最终以 statusKey 为准） */
    private Long inMailStatus;

    /** 发送所用邮箱账号ID（落 extra.mailnumberId） */
    private Long mailnumberId;

    /** 本次发送选用的发件邮箱地址。 */
    private String fromEmail;

    /** 附件链接地址（落 extra.inMailUrl） */
    private String inMailUrl;

    /** 附件文件ID（落 extra.inMailFileId） */
    private Long inMailFileId;

    /** 邮件类型（收/发方向，落 typeKey） */
    private Long mailtype;

    /** 外部邮件的 RFC Message-ID（去重与回信用） */
    private String mailMessageId;

    /** 状态 key：SENT / DRAFT（草稿由后端判定后写入，不依赖前端传数字） */
    private String statusKey;

    /** 收件人展示列表（邮箱/姓名），落库到 extra */
    private List<String> toList;

    /** 抄送列表，落库到 extra */
    private List<String> ccList;
}
