package com.oacloud.rdm.sheet.workflow;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 监听字段变更，异步触发 FIELD_CHANGE 规则的自动化。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SheetAutomationListener {

    private final SheetAutomationEngine engine;

    @EventListener
    public void onFieldChanged(SheetFieldChangedEvent event) {
        try {
            engine.onFieldChanged(event.tableCode(), event.recordId(), event.fieldKey(), event.value());
        } catch (Exception e) {
            log.warn("字段变更触发自动化失败 table={} id={} reason={}",
                    event.tableCode(), event.recordId(), e.getMessage());
        }
    }
}
