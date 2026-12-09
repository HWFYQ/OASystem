package com.oacloud.im.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * IM 会话实体 - 表 aoa_im_conversation
 *
 * <p>会话是聊天的顶层容器：私聊(type=1)与群聊(type=2)统一存这张表，
 * 冗余最后一条消息摘要字段（会话列表展示用，避免连表聚合）。</p>
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射会话表
@Data
@TableName("aoa_im_conversation")
public class Conversation {
    /** 会话主键，数据库自增 */
    // @TableId(type = IdType.AUTO)：主键映射 + 自增策略
    @TableId(type = IdType.AUTO)
    private Long conversationId;
    /** 会话类型：1 私聊 / 2 群聊 */
    private Integer type;
    /** 会话名称（私聊为对方姓名，群聊为群名） */
    private String name;
    /** 会话头像 URL（群聊用） */
    private String avatar;
    /** 最后一条消息ID（冗余，加速会话列表） */
    private Long lastMessageId;
    /** 最后一条消息摘要（冗余，列表直接展示） */
    private String lastMessageContent;
    /** 最后一条消息时间（会话列表排序依据） */
    private LocalDateTime lastMessageTime;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
}
