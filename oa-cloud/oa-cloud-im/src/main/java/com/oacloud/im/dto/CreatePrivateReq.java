package com.oacloud.im.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 创建私聊请求 DTO（与目标用户建立一对一会话，已存在则直接复用）
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class CreatePrivateReq {
    /** 私聊对方用户ID，不能为 null */
    // @NotNull：校验注解，字段不能为 null
    @NotNull
    private Long targetUserId;
}
