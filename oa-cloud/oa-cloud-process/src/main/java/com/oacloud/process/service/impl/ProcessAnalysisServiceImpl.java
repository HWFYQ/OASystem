package com.oacloud.process.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.process.service.ProcessAnalysisService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 流程瓶颈分析实现。
 *
 * 数据来源：
 *  - aoa_process.apply_time / end_time / days / hours / status_key / process_type / review_flow
 *  - review_flow 数组中每条审批记录含 time（必须），可选 stage / node
 *
 * 兼容策略：
 *  - 旧数据 review_flow 可能没有 stage，按顺序编号为"节点1 / 节点2..."
 *  - 旧状态码 21=已通过、22=已驳回、23=待审批与新状态码 4=驳回、5=完成 并存，统一视为结束
 *
 * <p>整体思路：一次查出所有带审批轨迹的流程 → 把每条流程的 review_flow 拆成"每个节点等了多久" →
 * 分别按类型、按节点聚合出平均/中位数/最长/超时占比 → 据此生成瓶颈结论与优化建议。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessAnalysisServiceImpl implements ProcessAnalysisService {

    /** 直接查库：统计类查询用聚合 SQL 比走实体更直接 */
    private final JdbcTemplate jdbcTemplate;

    // 超过该时长（小时）视为整体超期流程
    private static final double OVERALL_TIMEOUT_HOURS = 48;
    // 单个节点停留超过该时长视为节点拥堵
    private static final double NODE_TIMEOUT_HOURS = 24;

    /** review_flow 里 time 字段的格式，解析失败的时间按"无时间"处理（跳过该段） */
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 流程瓶颈分析：把已完结流程按"整个流程耗时"和"单个节点停留时长"两维度聚合，
     * 输出汇总、按类型、按节点三段统计，外加最慢流程 TOP10 和文字建议。
     */
    @Override
    public Map<String, Object> bottleneckAnalysis() {
        // 只取有审批轨迹的流程：review_flow 为空就没法拆节点耗时
        // JSON_LENGTH 是 MySQL 的 JSON 函数，返回数组元素个数；> 0 表示至少有一条审批记录
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                // 第 1 段：整单基础字段 + 审批轨迹 JSON，后面拆节点全靠 review_flow
                "SELECT process_id, process_type, process_name, apply_time, end_time, status_key, review_flow " +
                        // 第 2 段：主表，一行 = 一个流程实例
                        "FROM aoa_process " +
                        // 第 3 段：只要带审批轨迹的（NULL 和空数组都排除），否则算不出节点耗时
                        "WHERE review_flow IS NOT NULL AND JSON_LENGTH(review_flow) > 0 " +
                        // 第 4 段：按申请时间倒序，保证结果顺序稳定
                        "ORDER BY apply_time DESC");

        // finished：已结束流程（有 end_time 或状态是终态）；pending：仍在流转；nodeDurations：所有节点耗时打平到一个列表
        List<ProcessDuration> finished = new ArrayList<>();
        List<ProcessDuration> pending = new ArrayList<>();
        List<NodeDuration> nodeDurations = new ArrayList<>();

        for (Map<String, Object> row : rows) {
            // 把一行流程记录解析成"总耗时 + 每个节点的耗时"
            ProcessDuration pd = parseProcess(row);
            // 分桶：已结束的参与平均/中位/驳回率统计，在途的只用于条数
            if (pd.finished) {
                finished.add(pd);
            } else {
                pending.add(pd);
            }
            // 节点维度不区分流程是否结束，在途流程的已发生节点同样计入拥堵统计
            nodeDurations.addAll(pd.nodeDurations);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        // LinkedHashMap 保证返回给前端的键顺序稳定，便于人工比对
        result.put("summary", buildSummary(finished, pending, nodeDurations)); // 顶部汇总卡片
        result.put("byType", buildByType(finished));                          // 按流程类型聚合
        result.put("byStage", buildByStage(nodeDurations));                   // 按审批节点聚合
        result.put("slowProcesses", buildSlowProcesses(finished));            // 最慢流程 TOP10
        result.put("suggestions", buildSuggestions(finished, nodeDurations)); // 文字优化建议
        // 更新时间用于前端显示"统计于何时"，避免用户误以为数据实时刷新
        result.put("updateTime", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        return result;
    }

    /**
     * 审批时长趋势：按天 + 按流程类型统计"平均审批小时数"与"流程条数"，供前端画折线。
     *
     * @param processType 流程类型，为空表示全部类型
     * @param startDate   起始日期 yyyy-MM-dd，为空默认近 30 天
     * @param endDate     结束日期 yyyy-MM-dd，为空默认今天；早于起始日期时按起始日期处理
     */
    @Override
    public Map<String, Object> trend(String processType, String startDate, String endDate) {
        // 两个日期都做兜底解析，前端传错格式不会让接口报错
        LocalDate start = parseDate(startDate, LocalDate.now().minusDays(30)); // 默认近 30 天
        LocalDate end = parseDate(endDate, LocalDate.now());                    // 默认今天
        if (end.isBefore(start)) end = start; // 起止颠倒时把结束拉到起始，保证区间不为空

        StringBuilder sql = new StringBuilder(
                // 第 1 段：按天取日期，并按类型汇总条数；date / count / avgHours 都是给前端用的列别名
                "SELECT DATE(apply_time) date, process_type, COUNT(*) count, " +
                        // 第 2 段：TIMESTAMPDIFF(SECOND, 开始, 结束) 得秒数；COALESCE 让在途流程用 NOW() 当结束时间；/3600 换成小时
                        "  AVG(TIMESTAMPDIFF(SECOND, apply_time, COALESCE(end_time, NOW())))/3600 avgHours " +
                        // 第 3 段：主表
                        "FROM aoa_process " +
                        // 第 4 段：区间过滤，两个 ? 依次对应 args 里的 start、end（yyyy-MM-dd 字符串）
                        "WHERE apply_time IS NOT NULL AND DATE(apply_time) BETWEEN ? AND ?");
        // args 与 SQL 里的 ? 一一对应：先放起止日期，后面若加了类型条件再追加一个
        List<Object> args = new ArrayList<>(Arrays.asList(start.toString(), end.toString()));
        // 前端指定了类型才追加过滤，参数也同步补一个，保证 ? 数量与 args 一致
        if (processType != null && !processType.isBlank()) {
            sql.append(" AND process_type = ?"); // 第三个 ? 对应 processType
            args.add(processType);
        }
        // 按"天 + 类型"分组：同一天同一类型合成一个点，date 是上面 SELECT 里的列别名
        sql.append(" GROUP BY DATE(apply_time), process_type ORDER BY date"); // date 升序，折线按时间从左到右

        // 执行聚合 SQL，args 按顺序填充占位符
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        // 先在内存里铺满区间内每一天：数据库只返回有数据的日期，缺失的天要补 0，折线才不会断开
        List<String> dates = new ArrayList<>();
        LocalDate cursor = start;
        while (!cursor.isAfter(end)) { // 从 start 逐日推进到 end（闭区间）
            dates.add(cursor.toString()); // 存 yyyy-MM-dd，作为前端 x 轴刻度
            cursor = cursor.plusDays(1);
        }

        // key 是流程类型，value 是该类型逐日的平均小时 / 条数（长度与 dates 一致，下标对应）
        Map<String, List<Double>> series = new LinkedHashMap<>();
        Map<String, List<Integer>> countSeries = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            String type = str(row.get("process_type")); // 分组键之一：流程类型
            String date = str(row.get("date"));          // 分组键之二：DATE(apply_time) 得到的当天
            // 下标对齐：两个列表都按 dates 的顺序铺满（长度 = 区间天数），
            // 所以 dates.indexOf(date) 得到的就是"这一天"在该类型折线数组里的位置
            series.computeIfAbsent(type, k -> initList(dates.size(), 0.0)).set(dates.indexOf(date),
                    roundHours(row.get("avgHours"))); // 该类型首次出现时先造一条全 0 的等长折线
            countSeries.computeIfAbsent(type, k -> initList(dates.size(), 0)).set(dates.indexOf(date),
                    ((Number) row.get("count")).intValue()); // count 是 SQL 里 COUNT(*) 的别名
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dates", dates);              // x 轴：区间内每一天（含无数据的天）
        result.put("avgHoursSeries", series);    // 每个类型一条平均耗时折线
        result.put("countSeries", countSeries);  // 每个类型一条流程条数折线
        return result;
    }

    /* =============== 私有方法 =============== */

    /**
     * 解析一条流程记录：从 review_flow 逐条算"上一条审批到这一条之间隔了多久"，
     * 同时算出整单总耗时，并判定是否已结束、是否被驳回。
     */
    private ProcessDuration parseProcess(Map<String, Object> row) {
        Long id = ((Number) row.get("process_id")).longValue(); // 主键，最慢流程列表里用来定位
        String type = str(row.get("process_type"));             // 流程类型码，按类型聚合时作分组键
        Date apply = toDate(row.get("apply_time"));             // 申请时间，第一个节点的计时起点
        Date end = toDate(row.get("end_time"));                 // 结束时间，可能为空
        Integer status = toInt(row.get("status_key"));          // 状态码，兼容新旧两套编码
        // 有结束时间或状态已是终态，都算结束（老数据常常只改状态不写 end_time）
        boolean finished = end != null || isTerminalStatus(status);
        boolean rejected = isRejectedStatus(status); // 是否驳回，只影响按类型的驳回率

        JSONArray flow = parseReviewFlow(row.get("review_flow")); // 审批轨迹数组，元素形如 {time, stage, node}
        List<NodeDuration> nodes = new ArrayList<>();              // 拆出来的节点耗时，一条流程可能有多个
        // prev 记录"上一次动作的时间"，第一次用申请时间，这样第一个节点的等待时长 = 首个审批时间 - 申请时间
        Date prev = apply;
        Date lastAction = apply; // 最后一个动作时间，end_time 缺失时当结束时间用
        for (int i = 0; i < flow.size(); i++) { // 按审批顺序逐条推进
            JSONObject item = flow.getJSONObject(i);
            Date time = parseTime(item.getString("time")); // 这条审批动作的发生时间（必填）
            // 缺时间或没申请时间的记录无法算间隔，直接跳过（不影响其它段）
            if (time == null || prev == null) continue;
            // 毫秒差转秒，Math.max(0, ...) 防止时间倒挂（脏数据）算出负数
            long seconds = Math.max(0, (time.getTime() - prev.getTime()) / 1000);
            String stage = item.getString("stage");   // 新数据才有的节点名
            String nodeName = item.getString("node"); // 更早的字段名，作为 stage 的备选
            nodes.add(new NodeDuration(id, type, stageName(stage, nodeName, i), seconds, time)); // 记一条节点耗时
            prev = time;       // 下一段从这次动作时间开始计时
            lastAction = time; // 记最后一次动作，end_time 缺失时拿它当结束时间
        }

        long totalSeconds = 0; // 整单耗时（秒），没有申请时间时保持 0
        if (apply != null) {   // 有申请时间才算得出来总耗时
            // 已结束优先用 end_time；没写 end_time 的用最后审批动作时间兜底
            Date finishTime = end != null ? end : (finished ? lastAction : new Date());
            if (finishTime == null) finishTime = new Date(); // 兜底：连最后动作都没有就用当前时间
            totalSeconds = Math.max(0, (finishTime.getTime() - apply.getTime()) / 1000); // 结束 - 申请，转秒
        }
        return new ProcessDuration(id, type, finished, rejected, totalSeconds, nodes); // 打包成单条流程统计结果
    }

    /** 节点名称兜底：优先 stage，其次 node，都没有就按序号叫"审批节点N"（老数据没有节点名） */
    private String stageName(String stage, String nodeName, int index) {
        if (stage != null && !stage.isBlank()) return stage;      // 新数据：直接用 stage
        if (nodeName != null && !nodeName.isBlank()) return nodeName; // 老数据：退回 node 字段
        return "审批节点" + (index + 1); // 两者都没有：按数组下标编成"审批节点1/2/3..."
    }

    /** 汇总卡片：已办/在途条数、平均/中位/最长耗时、超期占比、最慢节点 */
    private Map<String, Object> buildSummary(List<ProcessDuration> finished,
                                              List<ProcessDuration> pending,
                                              List<NodeDuration> nodeDurations) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalFinished", finished.size()); // 已办结条数（分母，各项均值都基于它）
        summary.put("totalPending", pending.size());   // 在途条数，只计数不参与均值
        // 平均耗时 = 所有已办结流程 totalSeconds 求和 / 条数，再 /3600 换成小时并保留两位；
        // 空集合时直接给 0，避免 avg 里除零
        summary.put("avgTotalHours", finished.isEmpty() ? 0 : round(avg(finished.stream()
                .mapToLong(p -> p.totalSeconds).toArray()) / 3600.0));
        // 中位数：秒数组排序后取中间值（偶数取中间两个的平均），再 /3600 换小时；比平均值抗极端值
        summary.put("medianTotalHours", finished.isEmpty() ? 0 : round(median(finished.stream()
                .mapToLong(p -> p.totalSeconds).toArray()) / 3600.0));
        // 最长耗时 = 秒数组最大值 /3600；单位小时
        summary.put("maxTotalHours", finished.isEmpty() ? 0 : round(max(finished.stream()
                .mapToLong(p -> p.totalSeconds).toArray()) / 3600.0)); // 最长单条耗时

        // 阈值以小时配置（48h），这里乘 3600 换成秒再与 totalSeconds 比较
        long timeoutCount = finished.stream().filter(p -> p.totalSeconds > OVERALL_TIMEOUT_HOURS * 3600).count();
        // 超时率 = 超期条数 / 已办结条数 * 100，percent 内部保留一位小数；分母为 0 时返回 0
        summary.put("timeoutRate", finished.isEmpty() ? 0 : percent(timeoutCount, finished.size()));

        // 按节点分组求各自平均时长，取最大的那个作为"最慢节点"
        Map<String, List<NodeDuration>> byStage = nodeDurations.stream()
                .collect(Collectors.groupingBy(n -> n.stage)); // 分组键就是节点名
        // max 比较的是"该节点全部停留时长的平均值"，返回平均最长的那个节点
        String slowestStage = byStage.entrySet().stream()
                .max(Comparator.comparingDouble(e -> avg(e.getValue().stream().mapToLong(n -> n.seconds).toArray())))
                .map(Map.Entry::getKey).orElse("—"); // 完全没有节点数据时给占位符
        summary.put("slowestStage", slowestStage);
        return summary;
    }

    /** 按流程类型聚合：条数、平均/中位/最长耗时、驳回率，按平均耗时从慢到快排序 */
    private List<Map<String, Object>> buildByType(List<ProcessDuration> finished) {
        Map<String, List<ProcessDuration>> byType = finished.stream()
                .collect(Collectors.groupingBy(p -> p.type)); // 分组键 = 流程类型码
        List<Map<String, Object>> list = new ArrayList<>(); // 每种类型一行
        byType.forEach((type, list2) -> {                   // list2 = 该类型下的所有已办结流程
            long[] totals = list2.stream().mapToLong(p -> p.totalSeconds).toArray(); // 该类型全部耗时（秒）
            long rejected = list2.stream().filter(p -> p.rejected).count();          // 该类型被驳回的条数
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("type", type);            // 类型码，前端映射成中文
            item.put("count", list2.size());   // 该类型已办结条数
            item.put("avgHours", round(avg(totals) / 3600.0));         // 平均耗时，秒转小时
            item.put("medianHours", round(median(totals) / 3600.0));   // 中位耗时，抗极端值
            item.put("maxHours", round(max(totals) / 3600.0));         // 最长耗时
            item.put("rejectedRate", percent(rejected, list2.size())); // 驳回率（百分数，保留一位小数）
            list.add(item);
        });
        // 降序：平均耗时长的排前面，最慢的类型一眼可见
        list.sort((a, b) -> Double.compare((Double) b.get("avgHours"), (Double) a.get("avgHours")));
        return list;
    }

    /** 按节点聚合：该节点的处理条数、平均/中位/最长停留、超时占比，按平均停留降序 */
    private List<Map<String, Object>> buildByStage(List<NodeDuration> nodeDurations) {
        Map<String, List<NodeDuration>> byStage = nodeDurations.stream()
                .collect(Collectors.groupingBy(n -> n.stage)); // 分组键 = 节点名
        List<Map<String, Object>> list = new ArrayList<>(); // 每个节点一行
        byStage.forEach((stage, list2) -> {                 // list2 = 该节点下的全部停留记录
            long[] seconds = list2.stream().mapToLong(n -> n.seconds).toArray(); // 该节点全部停留时长（秒）
            // 节点停留超过 NODE_TIMEOUT_HOURS 记一次"拥堵"
            long timeout = list2.stream().filter(n -> n.seconds > NODE_TIMEOUT_HOURS * 3600).count();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("stage", stage);        // 节点名
            item.put("count", list2.size()); // 经过该节点的次数
            item.put("avgHours", round(avg(seconds) / 3600.0));         // 平均停留（秒→小时，两位小数）
            item.put("medianHours", round(median(seconds) / 3600.0));   // 中位停留（抗极端值）
            item.put("maxHours", round(max(seconds) / 3600.0));         // 最长停留（最差体验）
            item.put("timeoutRate", percent(timeout, list2.size()));    // 超时占比 = 超 24h 次数 / 该节点总数
            list.add(item);
        });
        // 平均停留降序，最堵的节点排最前
        list.sort((a, b) -> Double.compare((Double) b.get("avgHours"), (Double) a.get("avgHours")));
        return list;
    }

    /** 最慢流程 TOP10：只挑总耗时超过整体阈值的，按耗时从长到短取前 10 条 */
    private List<Map<String, Object>> buildSlowProcesses(List<ProcessDuration> finished) {
        return finished.stream()
                .filter(p -> p.totalSeconds > OVERALL_TIMEOUT_HOURS * 3600) // 只留超过整体阈值的
                .sorted(Comparator.comparingLong(p -> -p.totalSeconds))      // 取负号，实现从长到短
                .limit(10)                                                   // 只取前 10 条
                .map(p -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("processId", p.id);                            // 流程 id，前端可跳转详情
                    item.put("type", p.type);                               // 类型码
                    item.put("totalHours", round(p.totalSeconds / 3600.0)); // 秒转小时，保留两位
                    return item;
                }).collect(Collectors.toList()); // 收集成列表返回给前端
    }

    /**
     * 生成文字建议：样本不足 → 提示先攒数据；否则按"最慢节点 / 整体超期 / 类型驳回率"三类问题给建议，
     * 都没问题时返回一条"运转健康"。
     */
    private List<Map<String, Object>> buildSuggestions(List<ProcessDuration> finished,
                                                        List<NodeDuration> nodeDurations) {
        List<Map<String, Object>> suggestions = new ArrayList<>();
        if (finished.isEmpty()) {
            suggestions.add(suggest("info", "样本不足", "当前审批样本量较少，待积累更多流程后再看瓶颈。"));
            return suggestions;
        }

        // ① 最慢节点：平均停留超过 24 小时才提示
        Map<String, List<NodeDuration>> byStage = nodeDurations.stream()
                .collect(Collectors.groupingBy(n -> n.stage));
        Optional<Map.Entry<String, List<NodeDuration>>> slowest = byStage.entrySet().stream()
                .max(Comparator.comparingDouble(e -> avg(e.getValue().stream().mapToLong(n -> n.seconds).toArray())));
        // 有节点数据才继续判断，否则跳过 ①
        if (slowest.isPresent()) {
            String stage = slowest.get().getKey(); // 最慢节点名
            // 该节点平均停留（秒 → 小时）
            double avgHours = avg(slowest.get().getValue().stream().mapToLong(n -> n.seconds).toArray()) / 3600.0;
            // 该节点里超过 24 小时的次数，用于算超时占比
            // 该节点里超过 24 小时的次数，用于算超时占比
            long timeoutCount = slowest.get().getValue().stream()
                    .filter(n -> n.seconds > NODE_TIMEOUT_HOURS * 3600).count();
            if (avgHours > NODE_TIMEOUT_HOURS) { // 只有平均超过 24h 才值得提示，否则算正常
                suggestions.add(suggest("warning", stage + " 是最慢节点",
                        // 占位符对应：%.1f ← avgHours（平均小时）；%.0f ← 超时占比；%% 是转义后的百分号字面量
                        String.format("平均停留 %.1f 小时，超时占比 %.0f%%；建议对该节点启用自动催办或缩短超时阈值。",
                                avgHours, percent(timeoutCount, slowest.get().getValue().size()))));
            }
        }

        // ② 整体超期：超过 48 小时才办结的流程占比
        long overallTimeout = finished.stream().filter(p -> p.totalSeconds > OVERALL_TIMEOUT_HOURS * 3600).count(); // 超期条数
        if (overallTimeout > 0) {
            suggestions.add(suggest("warning", "全流程超期占比偏高",
                    // 占位符对应：%.0f ← 超期率；%.0f ← 阈值 48（小时）；%% 是百分号字面量
                    String.format("%.0f%% 的流程超过 %.0f 小时未完结；建议检查驳回率、转办链路和节点超时策略。",
                            percent(overallTimeout, finished.size()), OVERALL_TIMEOUT_HOURS)));
        }

        // ③ 分类型驳回率：样本至少 3 条、驳回率超过 30% 才提示，避免小样本误报
        Map<String, List<ProcessDuration>> byType = finished.stream().collect(Collectors.groupingBy(p -> p.type)); // 按类型分组
        byType.forEach((type, list) -> {
            long rejected = list.stream().filter(p -> p.rejected).count(); // 该类型被驳回条数
            // 两个条件同时满足才提示：样本 >= 3 条防止小样本误报，驳回率 > 30% 才算偏高
            if (list.size() >= 3 && percent(rejected, list.size()) > 30) {
                suggestions.add(suggest("warning", type + " 驳回率偏高",
                        // 占位符对应：%.0f ← 驳回率；%% 是百分号字面量
                        String.format("%.0f%% 被驳回，常见原因是材料不全或金额超标；可在提交时加入 AI 合规预审。",
                                percent(rejected, list.size()))));
            }
        });

        // 三类问题都没命中 → 给一条正向结论，避免前端建议区空白
        if (suggestions.isEmpty()) {
            suggestions.add(suggest("success", "流程运转健康",
                    "当前审批时长、驳回率、节点拥堵均在合理范围内，继续保持。"));
        }
        return suggestions;
    }

    /** 统一建议项结构：level(info/warning/success) + title + detail，前端按 level 上色 */
    private Map<String, Object> suggest(String level, String title, String detail) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("level", level);   // 提示级别：info 蓝 / warning 黄 / success 绿
        item.put("title", title);   // 一句话结论
        item.put("detail", detail); // 具体数据与建议
        return item;
    }

    /* =============== 工具方法 =============== */

    /** 是否终态：4 驳回 / 5 完成（新编码），21 通过 / 22 驳回 / 23 撤销（旧编码） */
    private boolean isTerminalStatus(Integer status) {
        return status != null && (status == 4 || status == 5 || status == 21 || status == 22 || status == 23);
    }

    /** 是否被驳回：只认 4 与旧编码 22，通过/完成不算 */
    private boolean isRejectedStatus(Integer status) {
        return status != null && (status == 4 || status == 22);
    }

    /** 把 review_flow 的 JSON 文本解析成数组；解析失败给空数组，让这条流程降级为"无节点数据" */
    private JSONArray parseReviewFlow(Object value) {
        if (value == null) return new JSONArray();
        try {
            return JSON.parseArray(value.toString());
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    /** 各种时间类型统一转 java.util.Date（JDBC 可能给 Timestamp、LocalDateTime 或字符串） */
    private Date toDate(Object value) {
        if (value == null) return null;
        if (value instanceof Date) return (Date) value; // 含 java.sql.Date，直接用
        // java.sql.Timestamp 是 Date 的子类，但这里显式判断一下更清晰
        if (value instanceof java.sql.Timestamp) return new Date(((java.sql.Timestamp) value).getTime());
        if (value instanceof LocalDateTime) {
            // LocalDateTime 没有时区信息，按服务器默认时区转成瞬间
            return Date.from(((LocalDateTime) value).atZone(ZoneId.systemDefault()).toInstant());
        }
        try {
            // 兜底：字符串按 "yyyy-MM-dd HH:mm:ss" 解析
            return java.sql.Timestamp.valueOf(value.toString());
        } catch (Exception e) {
            return null;
        }
    }

    /** 解析 review_flow 里 "yyyy-MM-dd HH:mm:ss" 的时间串；格式不对返回 null（上层跳过该段） */
    private Date parseTime(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            LocalDateTime ldt = LocalDateTime.parse(text, DATE_FMT);
            return Date.from(ldt.atZone(ZoneId.systemDefault()).toInstant());
        } catch (Exception e) {
            return null;
        }
    }

    /** 转 Integer：数字直接用，字符串尝试解析，失败给 null（不抛异常，统计接口不能因一条脏数据失败） */
    private Integer toInt(Object value) {
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).intValue();
        try {
            return Integer.valueOf(value.toString());
        } catch (Exception e) {
            return null;
        }
    }

    /** 解析 yyyy-MM-dd 日期，失败或为空时用调用方给的兜底日期 */
    private LocalDate parseDate(String text, LocalDate fallback) {
        if (text == null || text.isBlank()) return fallback;
        try {
            return LocalDate.parse(text);
        } catch (Exception e) {
            return fallback;
        }
    }

    /** 任意值转去空格的字符串，null 变成空串 */
    private String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** 求平均值，空数组返回 0 */
    private double avg(long[] arr) {
        if (arr.length == 0) return 0;
        long sum = 0;
        for (long v : arr) sum += v;
        return (double) sum / arr.length;
    }

    /** 求中位数：先排序，奇数个取中间，偶数个取中间两个的平均 */
    private double median(long[] arr) {
        if (arr.length == 0) return 0;
        // clone 一份再排序，避免改到调用方传进来的数组
        long[] copy = arr.clone();
        Arrays.sort(copy);
        int mid = copy.length / 2;
        if (copy.length % 2 == 0) {
            return (copy[mid - 1] + copy[mid]) / 2.0;
        }
        return copy[mid];
    }

    /** 求最大值，空数组返回 0 */
    private long max(long[] arr) {
        if (arr.length == 0) return 0;
        long m = arr[0];
        for (long v : arr) if (v > m) m = v;
        return m;
    }

    /** 四舍五入保留两位小数（用 BigDecimal 而不是 Math.round，避免二进制浮点误差） */
    private double round(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** 把 SQL 的 AVG 结果安全转成小时数：不是数字就按 0 处理 */
    private double roundHours(Object value) {
        if (value == null) return 0;
        if (value instanceof Number) return round(((Number) value).doubleValue());
        return 0;
    }

    /** 求百分比并保留一位小数；total 为 0 时返回 0，避免除零 */
    private double percent(long part, long total) {
        if (total == 0) return 0;
        return BigDecimal.valueOf(part * 100.0 / total).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    /** 造一个长度为 size、每个元素都是 defaultValue 的列表（用于补齐没有数据的日期） */
    private <T> List<T> initList(int size, T defaultValue) {
        List<T> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) list.add(defaultValue);
        return list;
    }

    /* =============== 内部类 =============== */

    /** 单条流程的统计结果：总耗时 + 是否结束 + 是否驳回 + 拆出来的各节点耗时 */
    private static class ProcessDuration {
        final Long id;                                // 流程主键
        final String type;                            // 流程类型码
        final boolean finished;                       // 是否已办结
        final boolean rejected;                       // 是否被驳回
        final long totalSeconds;                      // 整单耗时（秒）
        final List<NodeDuration> nodeDurations;       // 拆出来的各节点耗时

        ProcessDuration(Long id, String type, boolean finished, boolean rejected, long totalSeconds,
                        List<NodeDuration> nodeDurations) {
            this.id = id;
            this.type = type;
            this.finished = finished;
            this.rejected = rejected;
            this.totalSeconds = totalSeconds;
            this.nodeDurations = nodeDurations;
        }
    }

    /** 某流程在某个节点上停留了多久（seconds = 上一次动作到这次动作的间隔） */
    private static class NodeDuration {
        final Long processId;   // 所属流程主键
        final String type;      // 流程类型码
        final String stage;     // 节点名（stage / node / "审批节点N"）
        final long seconds;     // 在该节点停留的秒数
        final Date actionTime;  // 该节点动作发生的时间

        NodeDuration(Long processId, String type, String stage, long seconds, Date actionTime) {
            this.processId = processId;
            this.type = type;
            this.stage = stage;
            this.seconds = seconds;
            this.actionTime = actionTime;
        }
    }
}
