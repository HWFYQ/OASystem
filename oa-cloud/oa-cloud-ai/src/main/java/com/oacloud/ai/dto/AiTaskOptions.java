package com.oacloud.ai.dto;

import jakarta.validation.constraints.*;
import java.util.List;

/** 定时任务的附加选项。圆括号里按顺序是：站内通知、是否用记忆、记忆条数、邮件动作、发件账号、收件人、主题、是否已授权发送。 */
public record AiTaskOptions(
        Boolean notifyInApp, // 完成后是否在系统里通知
        Boolean memoryEnabled, // 是否把历史记忆带进这次执行
        @Min(1) @Max(20) Integer memoryCount, // 带入的记忆条数，只能是 1 到 20
        @Pattern(regexp = "NONE|DRAFT|SEND") String deliveryAction, // 邮件动作：不发、存草稿、直接发送
        @Min(0) Long mailAccountId, // 用来发信的邮箱账号编号
        @Size(max = 20) List<@NotBlank @Email @Size(max = 254) String> mailTo, // 收件人，最多 20 个，每个必须是邮箱
        @Size(max = 150) String mailSubject, // 邮件主题，最长 150 字
        Boolean sendAuthorized) { // 用户是否明确允许直接发送
    /** 页面没填选项时使用的默认值。 */
    public static AiTaskOptions defaults() {
        // new 的圆括号顺序和上面字段一致：通知开、记忆开、10 条、不发邮件、无账号、无收件人、空主题、未授权
        return new AiTaskOptions(true, true, 10, "NONE", null, List.of(), "", false);
    }

    /** 把缺省值和互斥项整理成一份可直接保存的选项。 */
    public AiTaskOptions normalized() {
        // 没选邮件动作时按「不发」处理
        String action = deliveryAction == null ? "NONE" : deliveryAction;
        // 只有草稿或直接发送才需要邮箱信息
        boolean usesMail = !"NONE".equals(action);
        // 下面每个参数对应一个字段；不发邮件时，账号、收件人、主题都清空
        return new AiTaskOptions(notifyInApp == null || notifyInApp, memoryEnabled == null || memoryEnabled,
                // memoryCount 没填就给 10 条；action 是上面归一化后的邮件动作
                memoryCount == null ? 10 : memoryCount, action,
                // 不发邮件时账号清空，避免旧账号跟着一起保存
                usesMail ? mailAccountId : null,
                // 收件人去掉首尾空格和重复地址；不发邮件或名单为空时给一个空列表
                !usesMail || mailTo == null ? List.of() : mailTo.stream().map(String::trim).distinct().toList(),
                // 主题同样只在需要发信时保留，并去掉首尾空格
                !usesMail || mailSubject == null ? "" : mailSubject.trim(),
                // 只有动作是直接发送、并且调用方明确授权时，才记为已授权
                "SEND".equals(action) && Boolean.TRUE.equals(sendAuthorized));
    }
}
