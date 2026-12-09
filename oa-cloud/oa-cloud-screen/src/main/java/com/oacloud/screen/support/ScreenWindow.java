package com.oacloud.screen.support;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 把 {@link ScreenRange} 翻译成查询能直接用的三样东西：
 * 起始时刻、SQL 分组表达式、补齐空洞后的坐标轴标签。
 *
 * <p>为什么要多这一层：不同维度下趋势图该按小时、按天还是按月是业务口径，
 * 属于后端职责。前端拿到的永远是「长度固定、无空洞」的序列，只管画。</p>
 *
 * <p>用法：</p>
 * <pre>{@code
 * ScreenWindow w = ScreenWindow.of(range);
 * String sql = "SELECT " + w.labelExpr("p.apply_time") + " label, COUNT(*) started " +
 *              "FROM aoa_process p WHERE p.apply_time >= ? GROUP BY label";
 * List<Map<String, Object>> rows = jdbc.queryForList(sql, w.start());
 * return w.aligned(rows, "started");   // 按 labels() 补齐，缺失补 0
 * }</pre>
 */
public final class ScreenWindow {

    /** 趋势图最少展示的桶数：凌晨只有一两个点的话图会很空，往前补齐 */
    private static final int MIN_BUCKETS = 6;

    /** 时间维度（实时/今日/本周/本月/本年） */
    private final ScreenRange range;
    /** 最终生效粒度（维度默认粒度与最小粒度取较粗者） */
    private final ScreenRange.Granularity granularity;
    /** 窗口起点（含） */
    private final LocalDateTime start;
    /** 窗口终点（= 生成时刻） */
    private final LocalDateTime end;
    /** 补齐空洞后的坐标轴标签序列 */
    private final List<String> labels;

    private ScreenWindow(ScreenRange range, ScreenRange.Granularity minGranularity, LocalDateTime now) {
        this.range = range;
        this.granularity = range.granularity().coarser(minGranularity);
        this.end = now;
        this.start = expand(range.startOf(now), now, this.granularity);
        this.labels = buildLabels(this.start, now, this.granularity);
    }

    /** 默认粒度：由维度自身决定（实时/今日按小时，本周/本月按天，本年按月） */
    public static ScreenWindow of(ScreenRange range) {
        return new ScreenWindow(range, ScreenRange.Granularity.HOUR, LocalDateTime.now());
    }

    /**
     * 指定最小粒度：考勤按「日期」落库，没有小时概念，
     * 传 {@code DAY} 即可把实时/今日自动降级成按天统计。
     */
    public static ScreenWindow atLeast(ScreenRange range, ScreenRange.Granularity minGranularity) {
        return new ScreenWindow(range, minGranularity, LocalDateTime.now());
    }

    public ScreenRange range() {
        return range;
    }

    public ScreenRange.Granularity granularity() {
        return granularity;
    }

    /** 窗口起始时刻（含），直接作为 SQL 的 {@code >= ?} 参数 */
    public LocalDateTime start() {
        return start;
    }

    /** 窗口起始日期，用于 attend_date 这类 DATE 列 */
    public LocalDate startDate() {
        return start.toLocalDate();
    }

    public LocalDateTime end() {
        return end;
    }

    /** 完整坐标轴标签，正序 */
    public List<String> labels() {
        return labels;
    }

    /** SQL 里把时间列格式化成标签的表达式，格式与 {@link #labels()} 完全一致 */
    public String labelExpr(String column) {
        return "DATE_FORMAT(" + column + ", '" + pattern() + "')";
    }

    /**
     * 把按标签分组的查询结果对齐到 {@link #labels()}：缺失的桶补 0，
     * 保证前端拿到的序列长度与坐标轴一致。
     */
    public List<Map<String, Object>> aligned(List<Map<String, Object>> rows, String... keys) {
        Map<String, Map<String, Object>> indexed = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            indexed.put(String.valueOf(row.get("label")), row);
        }
        List<Map<String, Object>> list = new ArrayList<>(labels.size());
        for (String label : labels) {
            Map<String, Object> source = indexed.get(label);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", label);
            for (String key : keys) {
                item.put(key, ScreenNames.lng(source == null ? null : source.get(key)));
            }
            list.add(item);
        }
        return list;
    }

    /**
     * 合并两条单值序列，例如「发起量按 apply_time 分桶」+「办结量按 end_time 分桶」。
     * 两条序列各自GROUP BY 自己的时间列，最后在这里对齐到同一条坐标轴上。
     */
    public List<Map<String, Object>> merge(List<Map<String, Object>> first, String firstName,
                                           List<Map<String, Object>> second, String secondName) {
        Map<String, long[]> acc = new LinkedHashMap<>();
        for (String label : labels) acc.put(label, new long[2]);
        accumulate(acc, first, 0);
        accumulate(acc, second, 1);
        List<Map<String, Object>> list = new ArrayList<>(labels.size());
        for (Map.Entry<String, long[]> entry : acc.entrySet()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", entry.getKey());
            item.put(firstName, entry.getValue()[0]);
            item.put(secondName, entry.getValue()[1]);
            list.add(item);
        }
        return list;
    }

    private static void accumulate(Map<String, long[]> acc, List<Map<String, Object>> rows, int slot) {
        if (rows == null) return;
        for (Map<String, Object> row : rows) {
            long[] target = acc.get(String.valueOf(row.get("label")));
            if (target != null) target[slot] = ScreenNames.lng(row.get("value"));
        }
    }

    /** 下发给前端的时间范围说明，前端不自己拼文案 */
    public Map<String, Object> toMeta() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("key", range.key());
        map.put("label", range.label());
        map.put("hint", range.hint());
        map.put("granularity", granularity.name().toLowerCase(Locale.ROOT));
        map.put("start", start.toString());
        map.put("end", end.toString());
        return map;
    }

    // ==================== 内部计算 ====================

    private String pattern() {
        return switch (granularity) {
            case HOUR -> "%H:00";
            case DAY -> "%m-%d";
            case MONTH -> "%Y-%m";
        };
    }

    /** 桶太少时把起点往前推，保证图形不至于只有零星几个点 */
    private static LocalDateTime expand(LocalDateTime rawStart, LocalDateTime now,
                                        ScreenRange.Granularity granularity) {
        LocalDateTime cursor = truncate(rawStart, granularity);
        int count = 0;
        LocalDateTime probe = cursor;
        while (!probe.isAfter(now) && count < MIN_BUCKETS) {
            count++;
            probe = step(probe, granularity);
        }
        LocalDateTime start = cursor;
        for (int i = count; i < MIN_BUCKETS; i++) {
            start = minus(start, granularity);
        }
        return start;
    }

    private static List<String> buildLabels(LocalDateTime start, LocalDateTime now,
                                            ScreenRange.Granularity granularity) {
        List<String> list = new ArrayList<>();
        LocalDateTime cursor = truncate(start, granularity);
        while (!cursor.isAfter(now) && list.size() <= 400) {
            list.add(format(cursor, granularity));
            cursor = step(cursor, granularity);
        }
        return list;
    }

    private static LocalDateTime truncate(LocalDateTime time, ScreenRange.Granularity granularity) {
        return switch (granularity) {
            case HOUR -> time.truncatedTo(ChronoUnit.HOURS);
            case DAY -> time.toLocalDate().atStartOfDay();
            case MONTH -> LocalDate.of(time.getYear(), time.getMonth(), 1).atStartOfDay();
        };
    }

    private static LocalDateTime step(LocalDateTime time, ScreenRange.Granularity granularity) {
        return switch (granularity) {
            case HOUR -> time.plusHours(1);
            case DAY -> time.plusDays(1);
            case MONTH -> time.plusMonths(1);
        };
    }

    private static LocalDateTime minus(LocalDateTime time, ScreenRange.Granularity granularity) {
        return switch (granularity) {
            case HOUR -> time.minusHours(1);
            case DAY -> time.minusDays(1);
            case MONTH -> time.minusMonths(1);
        };
    }

    private static String format(LocalDateTime time, ScreenRange.Granularity granularity) {
        return switch (granularity) {
            case HOUR -> String.format("%02d:00", time.getHour());
            case DAY -> String.format("%02d-%02d", time.getMonthValue(), time.getDayOfMonth());
            case MONTH -> String.format("%04d-%02d", time.getYear(), time.getMonthValue());
        };
    }
}
