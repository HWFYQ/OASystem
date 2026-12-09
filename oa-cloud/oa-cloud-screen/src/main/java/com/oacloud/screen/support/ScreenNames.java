package com.oacloud.screen.support;

import java.util.Map;

/**
 * 大屏展示用的字典兜底与取值工具。
 *
 * <p>这些「编码 → 中文名」的映射属于业务口径，统一放在后端，前端不做任何映射。</p>
 */
public final class ScreenNames {

    private ScreenNames() {
    }

    /** 历史遗留的英文流程类型 → 中文名（aoa_dict 里查不到这些 key） */
    public static final Map<String, String> LEGACY_TYPE = Map.ofEntries(
            Map.entry("holiday", "请假申请"),
            Map.entry("bursement", "报销申请"),
            Map.entry("evection", "出差申请"),
            Map.entry("overtime", "加班申请"),
            Map.entry("regular", "转正申请"),
            Map.entry("resign", "离职申请"),
            Map.entry("meeting_room", "会议室预定申请单"),
            Map.entry("meetingroom", "会议室预定申请单"));

    /** 历史遗留的流程状态数字 → 中文名 */
    public static final Map<String, String> LEGACY_STATUS = Map.of(
            "1", "审批中",
            "2", "已通过",
            "3", "已驳回");

    /** 会话模式 → 中文名（AI 能力分布） */
    public static final Map<String, String> MODE_NAME = Map.ofEntries(
            Map.entry("CHAT", "智能对话"),
            Map.entry("SUMMARIZE", "文本总结"),
            Map.entry("NOTICE", "通知草拟"),
            Map.entry("MAIL", "邮件草拟"),
            Map.entry("REPORT", "报告草拟"),
            Map.entry("KNOWLEDGE", "制度问答"));

    /** 考勤状态 → 中文名（aoa_attends.status_key） */
    public static final Map<String, String> ATTEND_STATUS = Map.ofEntries(
            Map.entry("10", "正常"),
            Map.entry("11", "迟到"),
            Map.entry("12", "早退"),
            Map.entry("13", "请假"),
            Map.entry("14", "旷工"));

    /** 审批时效分档（个人版「我的时效分布」用） */
    public static final String[] DURATION_BUCKETS = {"4 小时内", "4-12 小时", "12-24 小时", "24-72 小时", "超过 72 小时"};

    /** 流程类型中文名：字典值优先，历史英文 key 走 LEGACY_TYPE 兜底 */
    public static String typeName(Object dictValue, Object typeKey) {
        String name = str(dictValue);
        if (!name.isEmpty()) return name;
        String key = str(typeKey);
        String legacy = LEGACY_TYPE.get(key);
        return legacy != null ? legacy : key;
    }

    /** 流程状态中文名：字典值优先，历史数字编码走 LEGACY_STATUS 兜底 */
    public static String statusName(Object dictValue, Object statusKey) {
        String name = str(dictValue);
        if (!name.isEmpty()) return name;
        return LEGACY_STATUS.getOrDefault(str(statusKey), "未知状态");
    }

    /** 考勤状态中文名（10-14 编码映射） */
    public static String attendStatusName(Object statusKey) {
        return ATTEND_STATUS.getOrDefault(str(statusKey), str(statusKey));
    }

    /** 把 JDBC 返回的数值统一成 Long/Double，避免前端拿到 BigDecimal 这种序列化后不好处理的类型 */
    public static java.util.List<Map<String, Object>> numbers(java.util.List<Map<String, Object>> rows, String... keys) {
        java.util.List<Map<String, Object>> result = new java.util.ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new java.util.LinkedHashMap<>(row);
            for (String key : keys) {
                if (!item.containsKey(key)) continue;
                Object value = item.get(key);
                if (value instanceof Double || value instanceof Float || value instanceof java.math.BigDecimal) {
                    item.put(key, dbl(value));
                } else if (value instanceof Number) {
                    item.put(key, lng(value));
                }
            }
            result.add(item);
        }
        return result;
    }

    /** 取 long：非 Number 一律按 0 处理（SQL 聚合结果可能为 null） */
    public static long lng(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    /** 取 double：非 Number 一律按 0 处理 */
    public static double dbl(Object value) {
        return value instanceof Number number ? number.doubleValue() : 0d;
    }

    /** 取字符串：null 安全，自动去首尾空白 */
    public static String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** 超长文本截断：大屏标签宽度有限，不能把整句提问铺上去 */
    public static String brief(String text) {
        if (text == null || text.isEmpty()) return "未分类";
        return text.length() > 16 ? text.substring(0, 16) + "…" : text;
    }

    /** 保留一位小数（Math.round 四舍五入） */
    public static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
