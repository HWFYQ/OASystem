package com.oacloud.common.util;

import java.util.Set;

/**
 * 请假带薪口径：按请假类型自动判定，不采纳表单手填值。
 * 带薪：年假/婚假/产假/陪产假/调休；无薪：事假/病假及其它。
 */
public final class LeaveTypeSupport {

    private static final Set<String> PAID_TYPES = Set.of(
            "年假", "婚假", "产假", "陪产假", "调休",
            "annual", "marriage", "maternity", "paternity", "compoff", "comp", "调休假");

    private LeaveTypeSupport() {
    }

    public static boolean isPaid(String holidayType) {
        return PAID_TYPES.contains(holidayType == null ? "" : holidayType.trim());
    }

    public static String paidType(String holidayType) {
        return isPaid(holidayType) ? "PAID" : "UNPAID";
    }
}
