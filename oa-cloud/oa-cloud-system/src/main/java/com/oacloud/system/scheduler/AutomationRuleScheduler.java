package com.oacloud.system.scheduler;

import com.oacloud.system.service.AutomationRuleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 第 4 期 · 自动化规则定时扫描。
 *
 * <p>每 5 分钟执行一次所有启用中的规则；单条规则异常不影响其它规则。
 * 只有 {@code enabled=1} 的规则会被扫描，所以默认不会有任何打扰。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AutomationRuleScheduler {

    private final AutomationRuleService automationRuleService;

    @Scheduled(fixedDelayString = "${oa.automation.scan-delay-ms:300000}", initialDelay = 60000)
    public void scan() {
        try {
            Map<String, Object> stat = automationRuleService.runEnabledRules();
            int hit = stat.get("hit") == null ? 0 : ((Number) stat.get("hit")).intValue();
            if (hit > 0) {
                log.info("自动化规则扫描完成：{}", stat);
            }
        } catch (Exception e) {
            log.error("自动化规则扫描异常", e);
        }
    }
}
