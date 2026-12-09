package com.oacloud.mail.task;

import com.oacloud.mail.config.MailReceiveProperties;
import com.oacloud.mail.service.MailReceiveService;
import com.oacloud.mail.service.ReceiveResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 定时从外部邮箱拉取新邮件进入系统收件箱。
 *
 * <p>只处理开启了「收信」开关的账号（settings.accounts[].receiveEnabled=1），
 * 未开启的账号不会被扫描，避免给没配 IMAP 的用户刷错误日志。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MailReceiveTask {

    /** IMAP 收信配置（开关/拉取窗口） */
    private final MailReceiveProperties props;
    /** IMAP 收信服务 */
    private final MailReceiveService mailReceiveService;

    /**
     * 定时扫描入口：cron 从配置读取（缺省每 3 分钟），总开关关闭时直接返回。
     */
    // @Scheduled：Spring 定时任务注解，cron 表达式支持配置覆盖
    @Scheduled(cron = "${oa.mail.receive.cron:0 */3 * * * ?}")
    public void scan() {
        if (!props.isEnabled()) {
            return;
        }
        try {
            List<ReceiveResult> results = mailReceiveService.receiveAll();
            int fetched = results.stream().mapToInt(ReceiveResult::getFetched).sum();
            int failed = (int) results.stream().filter(r -> !r.isSuccess()).count();
            if (fetched > 0 || failed > 0) {
                log.info("[mail-receive] 定时收信完成：账号 {} 个，新增 {} 封，失败 {} 个",
                        results.size(), fetched, failed);
            }
        } catch (Exception e) {
            log.warn("[mail-receive] 定时收信异常：{}", e.getMessage());
        }
    }
}
