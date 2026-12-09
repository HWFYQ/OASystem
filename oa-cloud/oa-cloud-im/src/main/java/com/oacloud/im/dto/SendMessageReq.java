package com.oacloud.im.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 发送消息请求 DTO（HTTP 发消息入口，与 WebSocket 通道共用同一落库逻辑）
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class SendMessageReq {
    /** 目标会话ID，不能为 null */
    @NotNull
    private Long conversationId;
    /** 消息类型：1 文本 / 2 图片 / 3 文件（缺省按文本处理） */
    private Integer messageType;
    /** 消息内容（正文或文件 URL），不能为空/空白 */
    @NotBlank
    private String content;
    /** 附件文件名（文件消息用，可空） */
    private String fileName;
    /** 附件大小（字节，可空） */
    private Long fileSize;
}
