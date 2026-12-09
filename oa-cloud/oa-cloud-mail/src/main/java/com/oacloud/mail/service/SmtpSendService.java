package com.oacloud.mail.service;

import com.oacloud.mail.entity.Mailnumber;

import java.util.List;

/**
 * 外部邮件发送服务（真实 SMTP 投递）。
 * <p>
 * 与站内信（aoa_content + aoa_rel）平行的一条通道，只负责把邮件投递到系统外的真实邮箱。
 * 每个用户绑定自己的 SMTP 账号（Mailnumber），写信切换账号即切换发信通道。
 */
public interface SmtpSendService {

    /** 是否为合法的邮箱地址（用于判定收件人该走站内信还是 SMTP）。 */
    boolean isValidEmail(String address);

    /**
     * 异步批量外发。串行单线程 + 每封间隔，避免触发服务商频控。
     * 发送结果会回写到 aoa_content.extra.externalSent，不阻塞当前请求。
     *
     * @param mailId     站内信落库的邮件 ID，用于回写结果
     * @param account    当前选中的 SMTP 账号；为 null 时若全局默认账号已启用则使用全局默认
     * @param recipients 外部收件邮箱（已去重）
     * @param subject    主题
     * @param htmlBody   正文（HTML）
     */
    void sendAsync(Long mailId, Mailnumber account, List<String> recipients, String subject, String htmlBody);

    /** 定时/AI 组合指令通道的外发（与 sendAsync 同链路，供 ScheduledMailService 调用） */
    void sendScheduledAsync(Long mailId, Mailnumber account, List<String> recipients, String subject, String htmlBody);

    /**
     * 测试账号 SMTP 连接是否可用。
     */
    boolean testConnection(Mailnumber account);
}
