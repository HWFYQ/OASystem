package com.oacloud.rdm.sheet.workflow;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 自动化定时调度：每分钟检查一次，命中规则自己的 cron 才执行。
 *
 * <p>只扫 {@code SHEET_*} 规则；老规则由 {@code oa-cloud-system} 的调度器负责，两边不重叠。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SheetAutomationScheduler {

    private final SheetAutomationEngine engine;

    @Scheduled(fixedDelayString = "${oa.sheet.automation.scan-delay-ms:60000}", initialDelayString = "60000")
    public void scan() {
        try {
            Map<String, Object> stat = engine.scan();
            if (Integer.parseInt(String.valueOf(stat.get("ran"))) > 0) {
                log.info("自动化扫描完成：{}", stat);
            }
        } catch (Exception e) {
            log.error("自动化扫描异常", e);
        }
    }
}
