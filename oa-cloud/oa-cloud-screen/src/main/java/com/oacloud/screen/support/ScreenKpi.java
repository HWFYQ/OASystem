package com.oacloud.screen.support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 顶部 KPI 卡片的下发格式。
 *
 * <p>卡片的标题常常带着时间范围（「本月发起」「今日打卡率」），这是业务口径而非排版细节，
 * 所以 key / label / value / unit 全部由后端给。前端不认识具体指标名，
 * 只按 key 套图标与配色，也不做任何二次计算。</p>
 */
public final class ScreenKpi {

    private ScreenKpi() {
    }

    /** 无状态指标（state 默认 normal） */
    public static Map<String, Object> of(String key, String label, Object value, String unit) {
        return stateful(key, label, value, unit, "normal");
    }

    /**
     * 带状态的指标。
     *
     * <p>「成功率低于 80% 要标红」这类阈值判断属于业务规则，所以在后端判定成
     * {@code normal/ok/warn/danger}，前端只做状态到配色的映射。</p>
     */
    public static Map<String, Object> stateful(String key, String label, Object value, String unit, String state) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("key", key);
        map.put("label", label);
        map.put("value", value);
        map.put("unit", unit == null ? "" : unit);
        map.put("state", state);
        return map;
    }

    /** 百分比类指标：统一在此保留一位小数，避免各处重复 round */
    public static Map<String, Object> percent(String key, String label, double value) {
        return of(key, label, ScreenNames.round1(value), "%");
    }

    /** 把多个指标卡片聚合成一屏的 KPI 列表 */
    @SafeVarargs
    public static List<Map<String, Object>> list(Map<String, Object>... items) {
        List<Map<String, Object>> list = new ArrayList<>(items.length);
        for (Map<String, Object> item : items) list.add(item);
        return list;
    }

    /** 「本月」+「打卡率」→「本月打卡率」 */
    public static String ranged(ScreenRange range, String suffix) {
        return range.shortLabel() + suffix;
    }
}
