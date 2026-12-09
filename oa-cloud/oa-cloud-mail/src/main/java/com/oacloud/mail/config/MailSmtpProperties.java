package com.oacloud.mail.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 外部邮件（真实 SMTP 投递）配置。
 * <p>
 * 站内信（aoa_content + aoa_rel）与外部 SMTP 是两条独立通道：
 * 前者负责系统内收件箱 / 未读 / 星标，后者只负责把邮件投递到真实邮箱。
 * 只有 {@code oa.mail.smtp.enabled=true} 时才会创建发信客户端。
 * <p>
 * 配置示例（QQ 邮箱，授权码不是登录密码）：
 * <pre>
 * oa:
 *   mail:
 *     smtp:
 *       enabled: true
 *       host: smtp.qq.com
 *       port: 465
 *       username: xxxxx@qq.com
 *       password: 16位SMTP授权码
 * </pre>
 */
// @Data：Lombok 自动生成 getter/setter
// @Component：注册为 Bean（配合 @ConfigurationProperties 绑定生效）
// @ConfigurationProperties：把 application.yml 中 oa.mail.smtp.* 前缀配置批量绑定到本类字段
@Data
@Component
@ConfigurationProperties(prefix = "oa.mail.smtp")
public class MailSmtpProperties {

    /** 是否开启真实外发；关闭时所有邮件只走站内信。 */
    private boolean enabled = false;

    /** SMTP 服务器地址 */
    private String host = "smtp.qq.com";

    /** 465 = 隐式 SSL，587 = STARTTLS */
    private int port = 465;

    /** 邮箱账号 */
    private String username;

    /** SMTP 授权码（QQ/163 均使用授权码，不是登录密码） */
    private String password;

    /** 发件地址，留空则取 username */
    private String from;

    /** 发件人显示名 */
    private String personal = "OA办公系统";

    /** 465 端口使用 */
    private boolean sslEnable = true;

    /** 587 端口使用 */
    private boolean starttlsEnable = false;

    /** 群发时每封之间的间隔（毫秒），用于规避服务商频控 */
    private long intervalMs = 1500L;

    /** 连接 / 读 / 写超时（毫秒） */
    private int timeoutMs = 10000;

    /** 单封失败后的重试次数 */
    private int maxRetry = 1;

    /** 发信线程池等待队列上限 */
    private int queueCapacity = 500;

    public String getFromAddress() {
        if (from != null && !from.isBlank()) {
            return from.trim();
        }
        return username == null ? "" : username.trim();
    }
}
