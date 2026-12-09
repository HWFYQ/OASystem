package com.oacloud.im.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 消息展示 VO：实体字段 + 发送者展示信息 + self 标记（前端按 self 区分左右气泡）
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class MessageVO {
    /** 消息ID */
    private Long messageId;
    /** 所属会话ID */
    private Long conversationId;
    /** 发送人用户ID */
    private Long senderId;
    /** 发送人显示名（真实姓名优先） */
    private String senderName;
    /** 发送人真实姓名 */
    private String senderRealName;
    /** 发送人头像 */
    private String senderAvatar;
    /** 消息类型：1 文本 / 2 图片 / 3 文件 */
    private Integer messageType;
    /** 消息内容（正文或文件 URL） */
    private String content;
    /** 附件文件名 */
    private String fileName;
    /** 附件大小（字节） */
    private Long fileSize;
    /** 发送时间 */
    private LocalDateTime sendTime;
    /** 是否本人发送：1 是 / 0 否 */
    private Integer self;
}
