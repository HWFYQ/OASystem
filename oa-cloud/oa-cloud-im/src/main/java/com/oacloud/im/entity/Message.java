package com.oacloud.im.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * IM 消息实体 - 表 aoa_im_message
 *
 * <p>所有聊天消息（文本/图片/文件）统一存这张表，发送即落库 + WebSocket 推送，
 * 历史消息靠 conversationId 分页回溯。</p>
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射消息表
@Data
@TableName("aoa_im_message")
public class Message {
    /** 消息主键，数据库自增 */
    @TableId(type = IdType.AUTO)
    private Long messageId;
    /** 所属会话ID */
    private Long conversationId;
    /** 发送人用户ID */
    private Long senderId;
    /** 发送人显示名（发送时快照） */
    private String senderName;
    /** 发送人头像（发送时快照） */
    private String senderAvatar;
    /** 消息类型：1 文本 / 2 图片 / 3 文件 */
    private Integer messageType;
    /** 消息内容（文本正文或文件 URL） */
    private String content;
    /** 附件文件名（文件消息用） */
    private String fileName;
    /** 附件大小（字节） */
    private Long fileSize;
    /** 发送时间 */
    private LocalDateTime sendTime;
    /** 逻辑删除标记：0 正常 / 1 已撤回删除 */
    // @TableLogic：开启 MyBatis-Plus 逻辑删除，deleteById 只会把该字段置 1，查询自动过滤
    @TableField("is_deleted")
    @TableLogic
    private Integer isDeleted;
}
