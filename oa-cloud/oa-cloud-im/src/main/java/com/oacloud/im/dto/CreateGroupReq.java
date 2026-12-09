package com.oacloud.im.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * 创建群聊请求 DTO
 *
 * <p>Bean Validation 校验注解保证请求合法性，校验失败由全局异常处理器返回 400。</p>
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class CreateGroupReq {
    /** 群名称，不能为空/空白 */
    // @NotBlank：校验注解，仅适用于 String 且拒绝 null、空串、纯空白
    @NotBlank
    private String name;
    /** 初始群成员用户ID列表，不能为空集合 */
    // @NotEmpty：校验注解，集合不能为 null 也不能为空集合
    @NotEmpty
    private List<Long> userIds;
}
