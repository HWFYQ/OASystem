package com.oacloud.rdm.sheet.workflow;

import java.time.LocalDateTime;

/**
 * 极简 cron 匹配器：够用就好，不引 Quartz。
 *
 * <p>支持 5 段（分 时 日 月 周）与 6 段（秒 分 时 日 月 周，忽略秒）；
 * 每段支持星号、数字、逗号列表、星号斜杠加步长（如 星号斜杠5）、区间（如 1-5）。</p>
 *
 * <p>周字段：0=周日（与 Quartz 的 1=周日不同，这里按 Java 的 DayOfWeek 取模 7）。</p>
 */
public final class CronMatcher {

    private CronMatcher() {
    }

    public static boolean matches(String cron, LocalDateTime time) {
        if (cron == null || cron.isBlank()) return false;
        String[] parts = cron.trim().split("\\s+");
        if (parts.length != 5 && parts.length != 6) return false;
        int off = parts.length == 6 ? 1 : 0;
        int dow = time.getDayOfWeek().getValue() % 7;
        return match(parts[off], time.getMinute(), 0, 59)
                && match(parts[off + 1], time.getHour(), 0, 23)
                && match(parts[off + 2], time.getDayOfMonth(), 1, 31)
                && match(parts[off + 3], time.getMonthValue(), 1, 12)
                && match(parts[off + 4], dow, 0, 6);
    }

    private static boolean match(String field, int value, int min, int max) {
        if ("*".equals(field) || "?".equals(field)) return true;
        for (String seg : field.split(",")) {
            if (seg.startsWith("*/")) {
                int step = Integer.parseInt(seg.substring(2));
                if (step > 0 && (value - min) % step == 0) return true;
                continue;
            }
            if (seg.contains("-")) {
                String[] range = seg.split("-");
                if (value >= Integer.parseInt(range[0]) && value <= Integer.parseInt(range[1])) return true;
                continue;
            }
            if (Integer.parseInt(seg) == value) return true;
        }
        return false;
    }
}
