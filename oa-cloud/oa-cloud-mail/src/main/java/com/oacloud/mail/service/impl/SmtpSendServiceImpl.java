package com.oacloud.mail.service.impl;

import com.oacloud.mail.config.MailSmtpProperties;
import com.oacloud.mail.entity.Content;
import com.oacloud.mail.entity.Mailnumber;
import com.oacloud.mail.mapper.ContentMapper;
import com.oacloud.mail.service.SmtpSendService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 真实 SMTP 外发实现（方案一：每个用户绑定自己的 SMTP 账号）。
 * <p>
 * 频控说明：QQ / 163 对 SMTP 有严格频控（QQ 约每分钟 40 封），超限时表现为
 * {@code 535 authentication failed} 或连接超时。因此这里强制：
 * <ul>
 *   <li>全局单线程串行发送，任何时刻只有一封在飞；</li>
 *   <li>每封之间 sleep {@code intervalMs}；</li>
 *   <li>失败重试前额外加倍等待。</li>
 * </ul>
 * 发送在独立线程完成，不阻塞 HTTP 请求；结果异步回写到 aoa_content.extra.externalSent。
 */
// @Slf4j：Lombok 生成 log 日志对象
@Slf4j
// @Service：注册为业务 Bean
@Service
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class SmtpSendServiceImpl implements SmtpSendService {

    /** 邮箱地址合法性正则（宽松版：账号段@域名.顶级域） */
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");

    /** SMTP 频控/队列配置 */
    private final MailSmtpProperties props;
    /** 邮件主体 Mapper（发送结果回写 extra.externalSent） */
    private final ContentMapper contentMapper;

    /** 单线程串行发送线程池（全局唯一，保证任何时刻只有一封在飞） */
    private ExecutorService executor;

    // @PostConstruct：Bean 初始化回调，容器启动时创建发送线程池
    @jakarta.annotation.PostConstruct
    public void init() {
        // 队列大小由全局配置决定，即使未启用全局账号也保持队列可用（账号级外发走这里）
        this.executor = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(Math.max(1, props.getQueueCapacity())),
                r -> {
                    Thread t = new Thread(r, "oa-mail-smtp-sender");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    // @PreDestroy：Bean 销毁前回调，优雅关闭发送线程池（最多等 30 秒）
    @PreDestroy
    public void destroy() {
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    /** 邮箱地址合法性校验（正则匹配，null/空白返回 false） */
    @Override
    public boolean isValidEmail(String address) {
        if (address == null) {
            return false;
        }
        return EMAIL_PATTERN.matcher(address.trim()).matches();
    }

    /**
     * 普通外发入口（用于用户主动发信）：把邮件丢进单线程队列即返回，不阻塞 HTTP 请求。
     * 账号不支持 SMTP 或队列已满时只记日志——站内信已经写好，外部投递失败不影响主流程。
     */
    @Override
    public void sendAsync(Long mailId, Mailnumber account, List<String> recipients, String subject, String htmlBody) {
        if (recipients == null || recipients.isEmpty()) {
            return;
        }
        final Mailnumber effective = resolveEffectiveAccount(account);
        if (!isExternalAccount(effective)) {
            log.warn("尝试外发但账号未配置 SMTP 或不是外部账号，已忽略外部收件人");
            return;
        }
        List<String> targets = new ArrayList<>(recipients);
        try {
            executor.submit(() -> dispatch(effective, mailId, targets, subject, htmlBody));
        } catch (RejectedExecutionException e) {
            log.error("外发队列已满（capacity={}），本次 {} 封外部邮件未投递，站内信不受影响",
                    props.getQueueCapacity(), targets.size());
        }
    }

    /**
     * 定时任务外发入口：与 sendAsync 的区别是失败必须回写结果。
     * 定时任务无人值守，用户只能靠 delivery_json 判断发没发，所以连"没发出去"也要落记录；
     * 另外定时投递禁止重试（retryAllowed=false），避免任务执行超时。
     */
    @Override
    public void sendScheduledAsync(Long mailId, Mailnumber account, List<String> recipients, String subject, String htmlBody) {
        if (!isExternalAccount(account)) {
            writeBackResult(mailId, 0, recipients.size(), List.of("发件账号SMTP配置无效，未发送"));
            return;
        }
        try {
            executor.submit(() -> dispatch(account, mailId, new ArrayList<>(recipients), subject, htmlBody, false));
        } catch (RejectedExecutionException e) {
            writeBackResult(mailId, 0, recipients.size(), List.of("发信队列已满，未发送"));
        }
    }

    /** 测试账号能否连上 SMTP：给"设置邮箱"页面用，失败只返回 false 不抛异常。 */
    @Override
    public boolean testConnection(Mailnumber account) {
        Mailnumber effective = resolveEffectiveAccount(account);
        if (!isExternalAccount(effective)) {
            return false;
        }
        try {
            JavaMailSenderImpl sender = buildSender(effective);
            // createMimeMessage 会触发 Session 初始化但不会真实连接，发送一封空测试邮件更准；
            // 这里先简单创建 session，若授权码错误会在实际 send 时暴露。
            sender.testConnection();
            return true;
        } catch (Exception e) {
            log.warn("SMTP 连接测试失败 account={}", effective.getMailNumberAccount(), e);
            return false;
        }
    }

    /** 如果账号为空且全局默认账号已启用，则回退到全局默认账号。 */
    private Mailnumber resolveEffectiveAccount(Mailnumber account) {
        if (isExternalAccount(account)) {
            return account;
        }
        // 回退路径：用户没配自己的 SMTP，就用配置文件里的全局账号兜底
        if (props.isEnabled() && StringUtils.hasText(props.getHost()) && StringUtils.hasText(props.getUsername())) {
            Mailnumber fallback = new Mailnumber();
            fallback.setMailNumberAccount(props.getUsername());
            fallback.setMailNumberPwd(props.getPassword());
            fallback.setSmtpHost(props.getHost());
            fallback.setSmtpPort(props.getPort());
            fallback.setSmtpSsl(props.isSslEnable() ? 1 : 0);
            fallback.setExternal(1);
            return fallback;
        }
        return account;
    }

    /** 账号是否具备外发条件：外部标记为 1 且账号、密码、host、port 全部就位。 */
    private boolean isExternalAccount(Mailnumber account) {
        if (account == null) {
            return false;
        }
        if (account.getExternal() == null || account.getExternal() != 1) {
            return false;
        }
        return StringUtils.hasText(account.getMailNumberAccount())
                && StringUtils.hasText(account.getMailNumberPwd())
                && StringUtils.hasText(account.getSmtpHost())
                && account.getSmtpPort() != null && account.getSmtpPort() > 0;
    }

    /**
     * 按账号配置构建 JavaMail 客户端。
     * SSL 与 STARTTLS 是互斥的两条路：465 端口走 SSL，587 端口走 STARTTLS，由端口自动判断。
     */
    private JavaMailSenderImpl buildSender(Mailnumber account) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(account.getSmtpHost().trim());
        sender.setPort(account.getSmtpPort());
        sender.setUsername(account.getMailNumberAccount().trim());
        sender.setPassword(account.getMailNumberPwd());
        sender.setDefaultEncoding("UTF-8");
        sender.setProtocol("smtp");

        Properties p = new Properties();
        p.put("mail.smtp.auth", "true");
        boolean ssl = account.getSmtpSsl() != null && account.getSmtpSsl() == 1;
        p.put("mail.smtp.ssl.enable", String.valueOf(ssl));
        p.put("mail.smtp.starttls.enable", String.valueOf(!ssl && account.getSmtpPort() == 587));
        p.put("mail.smtp.starttls.required", String.valueOf(!ssl && account.getSmtpPort() == 587));
        p.put("mail.smtp.connectiontimeout", props.getTimeoutMs());
        p.put("mail.smtp.timeout", props.getTimeoutMs());
        p.put("mail.smtp.writetimeout", props.getTimeoutMs());
        sender.setJavaMailProperties(p);
        return sender;
    }

    /** 串行逐封发送并在结束后回写结果（普通外发允许重试）。 */
    private void dispatch(Mailnumber account, Long mailId, List<String> targets, String subject, String htmlBody) {
        dispatch(account, mailId, targets, subject, htmlBody, true);
    }

    /**
     * 实际发送循环：逐个收件人发，每个之间强制间隔，最后把成功/失败数量回写。
     *
     * @param retryAllowed 定时任务传 false，普通外发传 true
     */
    private void dispatch(Mailnumber account, Long mailId, List<String> targets, String subject, String htmlBody, boolean retryAllowed) {
        JavaMailSenderImpl sender;
        try {
            sender = buildSender(account);
        } catch (Exception e) {
            log.error("构建 SMTP 客户端失败 account={}", account.getMailNumberAccount(), e);
            writeBackResult(mailId, 0, targets.size(), List.of("SMTP 客户端初始化失败：" + rootMessage(e)));
            return;
        }

        int success = 0;
        int failed = 0;
        List<String> errors = new ArrayList<>();
        for (String to : targets) {
            if (sendOne(sender, account, to, subject, htmlBody, errors, retryAllowed)) {
                success++;
            } else {
                failed++;
            }
            // 每封之间强制间隔，群发时这是规避频控的关键
            sleepQuietly(props.getIntervalMs());
        }
        log.info("外部邮件发送完成 account={} mailId={} 成功={} 失败={}",
                account.getMailNumberAccount(), mailId, success, failed);
        writeBackResult(mailId, success, failed, errors);
    }

    /**
     * 单封发送，失败按 maxRetry 重试。
     * 每次失败后等待双倍间隔——QQ/163 触发频控时立刻重试只会继续失败。
     */
    private boolean sendOne(JavaMailSenderImpl sender, Mailnumber account, String to,
                            String subject, String htmlBody, List<String> errors, boolean retryAllowed) {
        int maxAttempt = retryAllowed ? Math.max(1, props.getMaxRetry()) + 1 : 1;
        for (int attempt = 1; attempt <= maxAttempt; attempt++) {
            try {
                var mime = sender.createMimeMessage();
                MimeMessageHelper helper = new MimeMessageHelper(mime, false, "UTF-8");
                // 发件人显示名用配置的 personal，收件人只有一个（逐封发送而非群发）
                helper.setFrom(account.getMailNumberAccount().trim(), props.getPersonal());
                helper.setTo(to);
                helper.setSubject(subject == null ? "" : subject);
                // 第二个参数 true 表示正文是 HTML，已在服务层做过转义
                helper.setText(htmlBody == null ? "" : htmlBody, true);
                sender.send(mime);
                return true;
            } catch (Exception e) {
                if (attempt >= maxAttempt) {
                    log.error("外部邮件发送失败 to={} account={} attempt={}",
                            to, account.getMailNumberAccount(), attempt, e);
                    errors.add(to + "：" + rootMessage(e));
                } else {
                    log.warn("外部邮件发送异常，准备重试 to={} account={} attempt={} msg={}",
                            to, account.getMailNumberAccount(), attempt, rootMessage(e));
                    sleepQuietly(props.getIntervalMs() * 2L);
                }
            }
        }
        return false;
    }

    /**
     * 回写外发结果到邮件 extra.externalSent。
     * 这是投递状态查询的唯一数据源：ScheduledMailService.status() 会读这个字段判断 SENT/PARTIAL/UNKNOWN。
     */
    private void writeBackResult(Long mailId, int success, int failed, List<String> errors) {
        if (mailId == null) {
            return;
        }
        try {
            Content c = contentMapper.selectById(mailId);
            if (c == null) {
                return;
            }
            // 复制一份再改，避免直接改动缓存里的 Map 引发并发问题
            Map<String, Object> extra = c.getExtra() == null ? new HashMap<>() : new HashMap<>(c.getExtra());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", success);
            result.put("failed", failed);
            result.put("errors", errors);
            result.put("finishedAt", LocalDateTime.now().toString());
            extra.put("externalSent", result);
            c.setExtra(extra);
            c.setUpdateTime(LocalDateTime.now());
            contentMapper.updateById(c);
        } catch (Exception e) {
            log.error("回写外发结果失败 mailId={}", mailId, e);
        }
    }

    private void sleepQuietly(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String rootMessage(Exception e) {
        if (e instanceof MailAuthenticationException) {
            return "SMTP 认证失败，请检查授权码/密码或 SMTP 服务是否已开启";
        }
        String msg = e.getMessage();
        if (msg == null) {
            msg = e.getClass().getSimpleName();
        }
        String lower = msg.toLowerCase();
        if (lower.contains("connect") || lower.contains("connection") || lower.contains("timeout") || lower.contains("refused")) {
            return "SMTP 连接失败，请检查 host/port 或网络/防火墙（云服务器需放行 465 出站）";
        }
        if (e instanceof MailSendException || lower.contains("send") || lower.contains("535") || lower.contains("550")) {
            return "SMTP 发送被拒绝：" + msg;
        }
        return msg.length() > 200 ? msg.substring(0, 200) : msg;
    }
}