package com.oacloud.mail.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 外部邮件收取（IMAP 拉取）配置。
 * <p>
 * 与 SMTP 外发是两条独立通道：SMTP 只负责把站内邮件投递到真实邮箱，
 * IMAP 负责把外部邮箱收到的邮件拉回系统收件箱。
 * <p>
 * 配置示例：
 * <pre>
 * oa:
 *   mail:
 *     receive:
 *       enabled: true
 *       cron: "0 0/3 * * * ?"
 *       max-per-account: 20
 *       since-days: 7
 * </pre>
 */
// @Data：Lombok 自动生成 getter/setter
// @Component：注册为 Bean
// @ConfigurationProperties：绑定 oa.mail.receive.* 前缀配置
@Data
@Component
@ConfigurationProperties(prefix = "oa.mail.receive")
public class MailReceiveProperties {

    /** 是否开启定时收信；关闭时只能通过手动接口触发。 */
    private boolean enabled = false;

    /** 拉取周期，默认每 3 分钟一次 */
    private String cron = "0 */3 * * * ?";

    /** 单个账号单次最多拉取的邮件数，避免首次启用时把历史邮件全量灌入 */
    private int maxPerAccount = 20;

    /** 只拉取最近 N 天内的邮件，0 表示不限 */
    private int sinceDays = 7;

    /** 连接 / 读超时（毫秒） */
    private int timeoutMs = 15000;
}
