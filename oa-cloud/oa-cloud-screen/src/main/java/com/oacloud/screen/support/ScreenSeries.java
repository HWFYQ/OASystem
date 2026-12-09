package com.oacloud.screen.support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 复合图表结构的组装：地图地区分布、堆叠柱、多序列趋势。
 *
 * <p>这些结构不止一个屏要用（运营总览的组织版与个人版都要画地图和堆叠柱），
 * 集中在这里组装，避免每个 Loader 各拼一份、字段名还对不齐。</p>
 *
 * <p>序列名一律由后端给定，前端只按 {@code name} 渲染，不自己写业务文案。</p>
 */
public final class ScreenSeries {

    private ScreenSeries() {
    }

    /**
     * 地区分布（地图打点用）：多个部门可能同属一个地区，先合并再按流程量排序。
     *
     * @param rows 每行一个部门：region / headcount / started / pending / finished
     */
    public static List<Map<String, Object>> regionStats(List<Map<String, Object>> rows) {
        Map<String, long[]> acc = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            long[] target = acc.computeIfAbsent(name(row.get("region")), key -> new long[4]);
            target[0] += ScreenNames.lng(row.get("headcount"));
            target[1] += ScreenNames.lng(row.get("started"));
            target[2] += ScreenNames.lng(row.get("pending"));
            target[3] += ScreenNames.lng(row.get("finished"));
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map.Entry<String, long[]> entry : acc.entrySet()) {
            long[] value = entry.getValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", entry.getKey());
            item.put("headcount", value[0]);
            item.put("started", value[1]);
            item.put("pending", value[2]);
            item.put("finished", value[3]);
            list.add(item);
        }
        list.sort((a, b) -> Long.compare((Long) b.get("started"), (Long) a.get("started")));
        return list;
    }

    /**
     * 堆叠柱：横轴是分类（如流程类型），每个分类上叠若干条序列。
     *
     * @param rows    每行一个分类，除分类名外还需包含 keys 对应的数值列
     * @param nameKey 字典里的中文名列（可能为 null，交给 {@link ScreenNames#typeName} 兜底）
     * @param keyKey  字典 key 列，用于兜底显示
     */
    public static Map<String, Object> stack(List<Map<String, Object>> rows, String nameKey, String keyKey,
                                            String[] keys, String[] names) {
        List<String> categories = new ArrayList<>();
        Map<String, List<Long>> data = new LinkedHashMap<>();
        for (String key : keys) {
            data.put(key, new ArrayList<>());
        }
        for (Map<String, Object> row : rows) {
            categories.add(ScreenNames.typeName(row.get(nameKey), row.get(keyKey)));
            for (String key : keys) {
                data.get(key).add(ScreenNames.lng(row.get(key)));
            }
        }
        List<Map<String, Object>> series = new ArrayList<>();
        for (int i = 0; i < keys.length; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", keys[i]);
            item.put("name", names[i]);
            item.put("data", data.get(keys[i]));
            series.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("categories", categories);
        result.put("series", series);
        return result;
    }

    /**
     * 多序列趋势：按某个维度（如部门）拆成多条折线。
     * 维度值过多时线条会互相盖住，因此只保留总量 TOP {@code limit} 条，
     * 坐标轴沿用窗口自带的完整标签，缺失的桶补 0。
     *
     * @param rows 每行一个「标签 + 维度 + 数值」：label / {@code nameKey} / value
     */
    public static Map<String, Object> multiSeries(ScreenWindow window, List<Map<String, Object>> rows,
                                                  String nameKey, int limit) {
        Map<String, Long> totals = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            totals.merge(name(row.get(nameKey)), ScreenNames.lng(row.get("value")), Long::sum);
        }
        List<String> picked = new ArrayList<>(totals.keySet());
        picked.sort((a, b) -> Long.compare(totals.get(b), totals.get(a)));
        if (picked.size() > limit) {
            picked = new ArrayList<>(picked.subList(0, limit));
        }

        Map<String, Map<String, Long>> indexed = new LinkedHashMap<>();
        for (String name : picked) {
            indexed.put(name, new LinkedHashMap<>());
        }
        for (Map<String, Object> row : rows) {
            Map<String, Long> target = indexed.get(name(row.get(nameKey)));
            if (target == null) continue;
            target.merge(String.valueOf(row.get("label")), ScreenNames.lng(row.get("value")), Long::sum);
        }

        List<Map<String, Object>> series = new ArrayList<>();
        for (String name : picked) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", name);
            List<Long> data = new ArrayList<>();
            for (String label : window.labels()) {
                data.add(indexed.get(name).getOrDefault(label, 0L));
            }
            item.put("data", data);
            series.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("labels", window.labels());
        result.put("series", series);
        return result;
    }

    /** 维度名兜底：空值统一显示"未分配" */
    private static String name(Object value) {
        String text = ScreenNames.str(value);
        return text.isEmpty() ? "未分配" : text;
    }
}
