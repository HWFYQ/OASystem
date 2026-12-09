package com.oacloud.rdm.sheet.workflow;

/**
 * 字段变更事件：写适配器成功写入后发布，自动化引擎监听后触发 FIELD_CHANGE 规则。
 *
 * <p>用事件而不是直接注入引擎，是为了避免「引擎 → 适配器 → 引擎」的循环依赖；
 * 引擎内部写操作带 INTERNAL 标记，不会再发事件，避免规则互相点火。</p>
 */
public record SheetFieldChangedEvent(String tableCode, Long recordId, String fieldKey, Object value) {
}
