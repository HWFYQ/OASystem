package com.oacloud.im.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会话展示 VO（会话列表项）：实体字段 + 当前用户的成员设置 + 单聊对方信息
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class ConversationVO {
    /** 会话ID */
    private Long conversationId;
    /** 会话类型：1 私聊 / 2 群聊 */
    private Integer type;
    /** 会话名（Service 层把单聊替换为对方真实姓名） */
    private String name;
    /** 会话头像（单聊为对方头像） */
    private String avatar;
    /** 最后一条消息ID */
    private Long lastMessageId;
    /** 最后一条消息摘要 */
    private String lastMessageContent;
    /** 最后一条消息时间（列表排序依据） */
    private LocalDateTime lastMessageTime;
    /** 当前用户在该会话的未读数 */
    private Integer unreadCount;
    /** 当前用户是否置顶 */
    private Integer isPinned;
    /** 当前用户是否免打扰 */
    private Integer isMuted;
    /** 当前用户是否开启通知 */
    private Integer isNotificationEnabled;
    /** 单聊对方账号名 */
    private String targetName;
    /** 单聊对方真实姓名 */
    private String targetRealName;
    /** 单聊对方头像 */
    private String targetAvatar;
    /** 单聊对方用户ID（跳转个人资料用） */
    private Long targetUserId;
}
