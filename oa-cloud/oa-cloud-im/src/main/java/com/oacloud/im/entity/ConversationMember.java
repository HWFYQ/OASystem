package com.oacloud.im.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * IM 会话成员实体 - 表 aoa_im_conversation_member
 *
 * <p>记录"谁在这个会话里"，并按成员维度保存各自独立的未读数、免打扰等设置，
 * 同一会话不同成员的设置互不影响。</p>
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射会话成员表
@Data
@TableName("aoa_im_conversation_member")
public class ConversationMember {
    /** 成员记录主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long memberId;
    /** 所属会话ID */
    private Long conversationId;
    /** 成员用户ID */
    private Long userId;
    /** 成员显示名（进群时快照，避免频繁查用户表） */
    private String memberName;
    /** 成员角色：1 群主 / 0 普通成员 */
    private Integer role;
    /** 该成员的未读消息数 */
    private Integer unreadCount;
    /** 已读到的消息ID（增量清零未读数的基准） */
    private Long lastReadMessageId;
    /** 是否置顶：1 置顶 */
    // @TableField：实体字段与数据库列名不一致（驼峰转下划线规则外的显式映射）
    @TableField("is_pinned")
    private Integer isPinned;
    /** 是否免打扰 */
    @TableField("is_muted")
    private Integer isMuted;
    /** 是否开启新消息通知 */
    @TableField("is_notification_enabled")
    private Integer isNotificationEnabled;
    /** 入群时间 */
    private LocalDateTime joinedTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
}
