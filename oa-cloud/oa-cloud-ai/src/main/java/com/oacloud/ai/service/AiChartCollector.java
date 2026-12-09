package com.oacloud.ai.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 问答图表的「结构化数据」构建器。
 *
 * <p>核心原则：<b>图表里的每个数字都来自业务接口返回的原始行，模型不参与生成</b>。
 * 小模型（glm-4-flash）抄数字进图表几乎必然失真，此前的「人均收入」问题就是这么来的。</p>
 *
 * <p>用法：工具方法拿到 {@code List<Map>} 后调用 {@link #build}，得到的 spec 存进工具实例的
 * 图表列表（与 {@code trace} 同款），随工具实例一起被对话链路取走。
 * 不用 ThreadLocal：Spring AI 的工具执行可能落在 Reactor 的其他线程，线程变量取不到。</p>
 */
public final class AiChartCollector {

    /** 图表最多展示的类别数（柱状图）；超出按首个指标取前 N-1，其余合并为「其他」 */
    private static final int MAX_CATEGORIES = 8;
    /** 饼图类别上限（再多就看不清） */
    private static final int MAX_PIE_SLICES = 6;

    /** 数值字段名里出现这些片段就跳过（主键、序号、时间戳不是度量值） */
    private static final List<String> SKIP_NUMBER_PARTS = List.of("id", "seq", "time", "date", "count", "total_");
    /** 分类字段名优先级（从上到下匹配） */
    private static final List<String> NAME_PARTS = List.of("name", "title", "status", "label", "type", "category");

    /** 纯静态工具类，禁止实例化。 */
    private AiChartCollector() {
    }

    /**
     * 从原始行推断一张图：一个分类字段（名称/状态类）+ 一到两个数值字段 → 柱状图；
     * 单一指标且类别很少时改饼图。推导不出来时返回 {@code null}（不生成图表）。
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> build(String title, List<Map<String, Object>> rows) {
        // 少于两行数据没有对比意义（饼图至少两片、柱状图至少两根），直接不生成图表
        if (rows == null || rows.size() < 2) return null;
        try {
            // 两步定轴：pickCategoryKey 挑分类列（横轴/饼图切片名），pickValueKeys 挑 1~2 个数值列（纵轴指标）
            String categoryKey = pickCategoryKey(rows);
            List<String> valueKeys = pickValueKeys(rows, categoryKey);
            if (categoryKey == null || valueKeys.isEmpty()) return null;

            // 按类别聚合：明细列表（每行一条记录）合并成「类别 → 合计」，台账列表（每行唯一）保持原值
            Map<String, double[]> aggregated = new LinkedHashMap<>();
            for (Map<String, Object> row : rows) {
                String category = shortText(row.get(categoryKey));
                if (category == null) continue;
                // computeIfAbsent：该类别第一次出现时放入 {0,0} 的累加容器，之后直接取回同一个数组
                // double[2] 两个下标就是两个指标：sums[0] 累计第一个指标、sums[1] 累计第二个指标
                double[] sums = aggregated.computeIfAbsent(category, key -> new double[2]);
                sums[0] += number(row.get(valueKeys.get(0)));
                if (valueKeys.size() > 1) sums[1] += number(row.get(valueKeys.get(1)));
            }
            // 聚合后只剩一个类别时画出来只有一根柱子/一片饼，同样没有对比价值
            if (aggregated.size() < 2) return null;

            // 类别过多时按第一个指标取前 N-1，其余合并为「其他」，避免静默丢数据
            List<String> names = new ArrayList<>(aggregated.keySet());
            if (names.size() > MAX_CATEGORIES) {
                // 按第一个指标降序排：Double.compare(右, 左) 把大的放前面，即取金额/数量最高的几类
                names.sort((left, right) -> Double.compare(aggregated.get(right)[0], aggregated.get(left)[0]));
                double[] others = new double[2];
                // subList(MAX_CATEGORIES-1, size) 是超出上限的尾部类别：留下前 7 类，其余的合计成「其他」一格
                for (String extra : names.subList(MAX_CATEGORIES - 1, names.size())) {
                    double[] sums = aggregated.remove(extra);
                    others[0] += sums[0];
                    others[1] += sums[1];
                }
                aggregated.put("其他", others);
                names = new ArrayList<>(aggregated.keySet());
            }

            List<Double> first = new ArrayList<>();
            // 三元的两支：有第二个指标就新建集合装它的值；只有一个指标时置 null，后面据此判断要不要画第二条系列
            List<Double> second = valueKeys.size() > 1 ? new ArrayList<>() : null;
            for (String name : names) {
                double[] sums = aggregated.get(name);
                first.add(round(sums[0]));
                if (second != null) second.add(round(sums[1]));
            }

            // 单一数值 + 少量类别 → 饼图更直观（如任务状态、预警级别分布）
            // 三个条件同时成立才画饼图：second==null 表示只有一个指标、类别数不超过 6 片、
            // looksCategorical 表示分类列是状态/级别这类枚举值（名称类字段做成饼图会碎成几十片）
            boolean pie = second == null && names.size() <= MAX_PIE_SLICES && looksCategorical(rows, categoryKey);
            // 键 kind/title/data（饼图）与 categories/series（柱状图）是前端图表组件约定的协议字段
            Map<String, Object> chart = new LinkedHashMap<>();
            // 三元：满足饼图条件就用 pie，否则用 bar（前端按 kind 选图表组件）
            chart.put("kind", pie ? "pie" : "bar");
            // 三元：标题为空/null 时兜底显示「数据概览」，否则用调用方传的标题
            chart.put("title", title == null || title.isBlank() ? "数据概览" : title);

            if (pie) {
                // 饼图用 [{name:类别, value:数值}] 的切片数组，每个切片对应一个类别
                List<Map<String, Object>> slices = new ArrayList<>();
                for (int index = 0; index < names.size(); index++) {
                    Map<String, Object> slice = new LinkedHashMap<>();
                    slice.put("name", names.get(index));
                    slice.put("value", first.get(index));
                    slices.add(slice);
                }
                chart.put("data", slices);
                return chart;
            }

            chart.put("categories", names);
            List<Map<String, Object>> series = new ArrayList<>();
            series.add(seriesItem(fieldLabel(valueKeys.get(0)), first));
            if (second != null) series.add(seriesItem(fieldLabel(valueKeys.get(1)), second));
            chart.put("series", series);
            return chart;
        } catch (Exception ignored) {
            // 图表只是锦上添花，推导失败就当没有，绝不影响工具返回
            return null;
        }
    }

    /** 分类轴：优先名称类字段，其次状态类字段，最后取第一个短文本字段 */
    private static String pickCategoryKey(List<Map<String, Object>> rows) {
        // 按 NAME_PARTS 的先后顺序找：先 name/title（真正的名称），再 status/label/type（状态标签），
        // 最后 category；同一优先级下取行 Map 里靠前的字段，保证同一批数据每次推断结果一致
        for (String part : NAME_PARTS) {
            for (String key : rows.get(0).keySet()) {
                if (key != null && key.toLowerCase().contains(part) && isShortText(rows, key)) return key;
            }
        }
        // 没有任何命名字段时退而求其次：取第一个短文本列当分类轴（长文本如事由不适合放横轴）
        for (String key : rows.get(0).keySet()) {
            if (isShortText(rows, key)) return key;
        }
        return null;
    }

    /** 数值轴：排除主键/序号/时间类字段 */
    private static List<String> pickValueKeys(List<Map<String, Object>> rows, String categoryKey) {
        // 只按第一行的列顺序挑，最多两个指标：图例超过两个放不下，柱状图也会挤得看不清
        List<String> keys = new ArrayList<>();
        for (String key : rows.get(0).keySet()) {
            if (key == null || key.equals(categoryKey)) continue;
            String lower = key.toLowerCase();
            // 跳过 id/seq/time/date：主键、序号、时间戳相加没有业务含义；
            // 跳过 count/total_：上游可能已是汇总值，再求和会重复计算
            if (SKIP_NUMBER_PARTS.stream().anyMatch(lower::contains)) continue;
            // 整列每一行都是数字才算指标；有一行是"暂无"这类文本就放弃该列，避免被当成 0 参与合计
            boolean numeric = rows.stream().map(row -> row.get(key))
                    .filter(java.util.Objects::nonNull)
                    .allMatch(value -> value instanceof Number);
            if (numeric) keys.add(key);
            if (keys.size() >= 2) break;
        }
        return keys;
    }

    /** 判断某一列是否适合当分类轴。 */
    private static boolean isShortText(List<Map<String, Object>> rows, String key) {
        // 24 个字符以内且非空才算「短文本」：名称/状态一般不超过这个长度，长句（事由、描述）不适合当分类轴；
        // 至少要有两行满足（总行数不足两行时要求全部），避免只有首行有值就选中该列
        long matched = rows.stream().map(row -> row.get(key))
                .filter(value -> value instanceof CharSequence && !value.toString().isBlank())
                .filter(value -> value.toString().length() <= 24)
                .count();
        return matched >= Math.min(2, rows.size());
    }

    /** 类别值重复率高（状态类字段）才适合做饼图 */
    private static boolean looksCategorical(List<Map<String, Object>> rows, String key) {
        // 统计去重后的类别数：状态/级别这类字段大量重复，去重后远少于行数；
        // 名称类字段几乎一行一个值，做成饼图会碎成几十片，所以那种只给柱状图
        Set<String> distinct = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            String value = shortText(row.get(key));
            if (value != null) distinct.add(value);
        }
        // 重复率门槛：去重数不超过行数的一半（至少允许 2 类），用来近似判断「这列是枚举而非名称」
        return distinct.size() <= Math.max(2, rows.size() / 2);
    }

    /** 组装柱状图的一条序列。 */
    private static Map<String, Object> seriesItem(String name, List<Double> data) {
        // series 每一项代表一条指标：name 是图例名，data 与 categories 一一对应
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", name);
        item.put("data", data);
        return item;
    }

    /** 取分类显示名。 */
    private static String shortText(Object value) {
        if (!(value instanceof CharSequence sequence)) return null;
        String text = sequence.toString().trim();
        if (text.isEmpty()) return null;
        // 分类名超过 12 个字符就截断加省略号，避免图例和坐标轴被长名称挤爆
        return text.length() > 12 ? text.substring(0, 12) + "…" : text;
    }

    /** 把单元格转成 double。 */
    private static double number(Object value) {
        // BigDecimal 单独判断：它也是 Number，但先转 double 再算能少一次装箱，金额口径不受影响
        if (value instanceof BigDecimal decimal) return decimal.doubleValue();
        if (value instanceof Number number) return number.doubleValue();
        // 非数字（null、空串）按 0 计，只影响当前单元格，不拖垮整张图
        return 0D;
    }

    /** 保留两位小数，避免气泡里出现 1234567.8900000000001 这种浮点噪声 */
    private static double round(double value) {
        return Math.round(value * 100D) / 100D;
    }

    /** 业务字段名 → 图表里显示的中文名（命中不了就沿用原字段名） */
    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("revenue", "合同额"),          // 经营口径收入
            Map.entry("cost", "成本"),               // 项目/部门成本
            Map.entry("grossProfit", "毛利"),        // 收入减成本
            Map.entry("profit", "毛利"),             // 部分接口直接叫 profit
            Map.entry("budget", "预算"),             // 预算金额
            Map.entry("budgetUsage", "预算使用率"),  // 已用预算占比（百分数）
            Map.entry("contractAmount", "合同额"),   // 合同口径金额
            Map.entry("receivedAmount", "回款额"),   // 实际回款
            Map.entry("amount", "金额"),             // 通用金额字段
            Map.entry("score", "评分"),              // 绩效/满意度分数
            Map.entry("total", "合计"),              // 汇总值
            Map.entry("salary", "金额"));            // 工资类接口统一显示金额

    /** 字段名转展示名：优先中文映射，否则把驼峰拆开 */
    private static String fieldLabel(String key) {
        if (key == null || key.isBlank()) return "数值";
        String mapped = FIELD_LABELS.get(key);
        // 常见业务字段走上面的中文映射；没收录的才把驼峰拆成单词当图例名
        if (mapped != null) return mapped;
        String text = key.replace('_', ' ').replaceAll("([a-z])([A-Z])", "$1 $2").trim();
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
