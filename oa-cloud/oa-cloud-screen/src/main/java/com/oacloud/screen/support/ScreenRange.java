package com.oacloud.screen.support;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 大屏时间维度（顶部的「实时/今日/本周/本月/本年」筛选）。
 *
 * <p>可选项由 {@code /api/screen/profile} 的 {@code ranges} 字段下发，
 * 前端只渲染 key + label，不自己写死文案、也不自己换算时间窗口 ——
 * 窗口边界与趋势粒度全部在 {@link ScreenWindow} 里由后端计算。</p>
 */
public enum ScreenRange {

    REALTIME("realtime", "实时", "近 12 小时", "最近 12 小时", Granularity.HOUR),
    TODAY("today", "今日", "今日", "今日零时起", Granularity.HOUR),
    WEEK("week", "本周", "本周", "本周一零时起", Granularity.DAY),
    MONTH("month", "本月", "本月", "本月 1 日起", Granularity.DAY),
    YEAR("year", "本年", "本年", "本年 1 月起", Granularity.MONTH);

    /**
     * 趋势图粒度，按粗细递增（{@link #coarser} 依赖这个顺序）。
     */
    public enum Granularity {
        HOUR, DAY, MONTH;

        /** 取两者中较粗的粒度 */
        public Granularity coarser(Granularity other) {
            return compareTo(other) >= 0 ? this : other;
        }
    }

    /** 前端筛选器使用的 key（realtime/today/week/month/year） */
    private final String key;
    /** 完整标签（筛选器显示文案） */
    private final String label;
    /** 短前缀，用于拼 KPI 标题（如「本月」） */
    private final String shortLabel;
    /** 时间窗口提示文案 */
    private final String hint;
    /** 趋势图粒度 */
    private final Granularity granularity;

    ScreenRange(String key, String label, String shortLabel, String hint, Granularity granularity) {
        this.key = key;
        this.label = label;
        this.shortLabel = shortLabel;
        this.hint = hint;
        this.granularity = granularity;
    }

    /** 缺省按「本月」，与改造前的口径最接近 */
    public static ScreenRange parse(String value) {
        if (value == null || value.isBlank()) return MONTH;
        String text = value.trim().toLowerCase(Locale.ROOT);
        for (ScreenRange range : values()) {
            if (range.key.equals(text) || range.name().equalsIgnoreCase(text)) return range;
        }
        return MONTH;
    }

    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    public String hint() {
        return hint;
    }

    /** 短前缀，用于拼 KPI 标题（「本月」+「发起」→「本月发起」） */
    public String shortLabel() {
        return shortLabel;
    }

    public Granularity granularity() {
        return granularity;
    }

    /** 该维度在给定时刻下的自然起点（含），交给 {@link ScreenWindow} 进一步换算 */
    public LocalDateTime startOf(LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        return switch (this) {
            case REALTIME -> now.minusHours(11);
            case TODAY -> today.atStartOfDay();
            case WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay();
            case MONTH -> today.withDayOfMonth(1).atStartOfDay();
            case YEAR -> today.withDayOfYear(1).atStartOfDay();
        };
    }

    /** 下发给前端的一个筛选项 */
    public Map<String, Object> toOption() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("key", key);
        map.put("label", label);
        map.put("hint", hint);
        return map;
    }
}
