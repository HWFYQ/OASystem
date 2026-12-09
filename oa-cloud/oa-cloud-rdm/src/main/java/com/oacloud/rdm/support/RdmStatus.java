package com.oacloud.rdm.support;

import java.util.Map;

import static java.util.Map.entry;

/**
 * 研发模块各业务对象的状态文案与语义色。
 *
 * <p>各业务表的状态值五花八门（DRAFT / OPEN / FIRING / RELEASED……），
 * 展示文案统一从这里出，前端不做映射。语义色只有四种：</p>
 * <ul>
 *   <li>pass —— 成了；</li>
 *   <li>warn —— 成了但带着尾巴（带条件通过、已缓解）；</li>
 *   <li>block —— 出事了（已回滚、告警中、不通过）；</li>
 *   <li>todo —— 还没走到那一步。</li>
 * </ul>
 */
public final class RdmStatus {

    private RdmStatus() {
    }

    private static final Map<String, String> TEXT = Map.ofEntries(
            entry("DRAFT", "草稿"), entry("NEW", "新建"), entry("OPEN", "待处理"),
            entry("PLANNING", "计划中"), entry("TESTING", "测试中"), entry("RUNNING", "进行中"),
            entry("REVIEWING", "评审中"), entry("SUBMITTED", "待审批"), entry("PENDING", "待校验"),
            entry("APPROVED", "已审批"), entry("PASS", "通过"), entry("PASS_WITH_ISSUE", "带条件通过"),
            entry("CONDITIONAL", "有条件通过"), entry("REVIEWED", "已评审"),
            entry("DONE", "已完成"), entry("MERGED", "已合并"), entry("SUCCESS", "成功"),
            entry("RESOLVED", "已解决"), entry("VERIFIED", "已验证"), entry("FIXED", "已修复"),
            entry("CLOSED", "已关闭"), entry("RELEASED", "已发布"),
            entry("ACTIVE", "可用"), entry("ENABLED", "已启用"), entry("ARCHIVED", "已归档"),
            entry("HANDLED", "已处理"),
            entry("REJECTED", "已驳回"), entry("REJECT", "不通过"), entry("FAIL", "未通过"),
            entry("FAILED", "失败"), entry("ROLLBACK", "已回滚"), entry("BLOCKED", "受阻"),
            entry("ASSIGNED", "已指派"), entry("FIRING", "告警中"),
            entry("ACKED", "已认领"), entry("MITIGATED", "已缓解"), entry("RECOVERED", "已恢复"));

    private static final Map<String, String> KEY = Map.ofEntries(
            entry("PASS", "pass"), entry("APPROVED", "pass"), entry("DONE", "pass"),
            entry("MERGED", "pass"), entry("SUCCESS", "pass"), entry("RESOLVED", "pass"),
            entry("VERIFIED", "pass"), entry("FIXED", "pass"), entry("RELEASED", "pass"),
            entry("ACTIVE", "pass"), entry("ENABLED", "pass"), entry("ARCHIVED", "pass"),
            entry("REVIEWED", "pass"), entry("CONDITIONAL", "pass"), entry("HANDLED", "pass"),
            entry("PASS_WITH_ISSUE", "warn"), entry("ACKED", "warn"),
            entry("MITIGATED", "warn"), entry("RECOVERED", "warn"),
            entry("REJECTED", "block"), entry("REJECT", "block"), entry("FAIL", "block"),
            entry("FAILED", "block"), entry("ROLLBACK", "block"), entry("BLOCKED", "block"),
            entry("FIRING", "block"));

    /** 状态中文文案；没登记过的状态值原样返回，免得界面上出现空白 */
    public static String text(String status) {
        if (status == null || status.isEmpty()) return "-";
        return TEXT.getOrDefault(status, status);
    }

    /** 语义色，取值 pass / warn / block / todo */
    public static String key(String status) {
        if (status == null || status.isEmpty()) return "todo";
        return KEY.getOrDefault(status, "todo");
    }
}
