package com.oacloud.ai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

/**
 * 创新点4·统一工作编排：把流程待办、我的任务、研发待办、会议、AI 主动任务
 * 汇成"今天该做什么"，由 AI 排优先级并生成执行计划。
 *
 * <p>数据从哪里来：全部走现有内部接口（与业务列表同一口径），AI 只做排序与组织语言，
 * 不直接碰业务表、不替用户做决定。结果按用户+日期落库，同一天重复请求直接复用。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiWorkPlanService {

    /** 直接读写工作安排缓存与相关业务表（安排当日结果按用户+日期落库） */
    private final JdbcTemplate jdbc;
    /** 序列化：把模型 JSON 解析成对象、把安排结果存成 JSON */
    private final ObjectMapper mapper;
    /** 业务服务内部客户端：取待办、任务、日程等原始数据 */
    private final OaInternalClient client;
    /** 一次性文本生成：只用来让模型排优先级，不挂工具 */
    private final AiCompletionService completion;
    /** 权限校验：按 ai:chat 校验后返回本人安排 */
    private final PermissionGuard permissionGuard;

    // 固定系统提示词：规定优先级只有三档、只依据给定数据、每条建议不超 20 字、只输出 JSON，
    // 模型只负责排序和组织语言，不接触业务表
    private static final String SYSTEM =
            "你是企业OA的工作编排助理。根据给定的待办清单，按「紧急且重要 > 紧急 > 重要 > 普通」排优先级，"
            + "给出今天建议的处理顺序。规则：1) 只能依据给定数据，不得编造；2) 优先级只能是 high/medium/low；"
            + "3) 每条给出不超过20字的处理建议；4) 只输出JSON，不要解释，不要代码块标记。";

    /** 生成/获取今日工作安排 */
    public Map<String, Object> today(Long userId, boolean refresh) {
        // ai:chat 是对话基础权限：能聊天就能看自己的今日编排，不额外要求管理权限
        permissionGuard.require(userId, "ai:chat");
        LocalDate today = LocalDate.now();
        // refresh=true 是用户手动点「刷新」，跳过缓存直接重算；false 时先看当天有没有生成过
        if (!refresh) {
            // plan_json 是上次生成的条目 JSON 文本，item_count/source_count 供前端展示统计；
            // ? 依次对应 user_id 和 plan_date（java.sql.Date 只保留年月日）
            List<Map<String, Object>> cached = jdbc.queryForList(
                    "SELECT plan_json,summary,item_count,source_count,update_time FROM aoa_ai_work_plan "
                            + "WHERE user_id=? AND plan_date=?", userId, java.sql.Date.valueOf(today));
            if (!cached.isEmpty()) {
                Map<String, Object> row = cached.get(0);
                // 命中缓存原样返回，fromCache=true 让前端提示「今日计划已生成」，避免误解成刚算的
                // 缓存返回的字段与实时计算保持一致，前端两条路径共用一套渲染逻辑
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("items", parseList(row.get("plan_json")));
                result.put("summary", Objects.toString(row.get("summary"), ""));
                result.put("itemCount", row.get("item_count"));
                result.put("sourceCount", row.get("source_count"));
                result.put("updateTime", row.get("update_time"));
                result.put("fromCache", true);
                return result;
            }
        }

        // 四个数据源并行拉取，每个独立容错：某个服务没启动或慢，不拖垮整体
        // 固定 4 个线程对应下面 4 个数据源，finally 里 shutdownNow 回收，避免每次刷新都泄漏线程
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<List<Map<String, Object>>>> futures = List.of(
                    // 每个源最多取 20 条，会议只看今天起的 5 场：既控制提示词长度，也避免拉全量拖慢接口
                    pool.submit(() -> safeFetch(() -> client.myTodoProcesses(userId, 20))),
                    pool.submit(() -> safeFetch(() -> client.myReceivedTasks(userId, 20))),
                    pool.submit(() -> safeFetch(() -> client.rdmMyAlerts(userId, null, 20))),
                    pool.submit(() -> safeFetch(() -> client.meetingPage(userId, null, today.toString(), null, 5)))
            );
            List<Map<String, Object>> items = new ArrayList<>();
            int sourceCount = 0;
            // routes 的下标必须和上面 futures 一一对应：[中文来源名, 类型标记, 前端点击时跳转的路由]
            String[][] routes = {
                    {"流程待办", "process", "/process/myTodo"},
                    {"我的任务", "task", "/task/received"},
                    {"研发预警", "alert", "/rdm/alert"},
                    {"近期会议", "meeting", "/system/meetings"}
            };
            for (int i = 0; i < futures.size(); i++) {
                try {
                    // 单个源最多等 8 秒，超时就当这个源今天没有数据，不能让它拖住整个接口
                    List<Map<String, Object>> rows = futures.get(i).get(8, TimeUnit.SECONDS);
                    // collect 返回 1/0 表示该源有没有数据，累加成 sourceCount 供前端展示「覆盖了几个来源」
                    sourceCount += collect(rows, routes[i][0], routes[i][1], routes[i][2], items);
                } catch (Exception e) {
                    log.debug("数据源[{}]超时或不可用：{}", routes[i][0], e.getMessage());
                }
            }
            return buildPlan(userId, today, items, sourceCount, refresh);
        } finally {
            pool.shutdownNow();
        }
    }

    /** 组装计划：规则兜底 → AI 排序 → 落库 */
    private Map<String, Object> buildPlan(Long userId, LocalDate today, List<Map<String, Object>> items,
                                          int sourceCount, boolean refresh) {

        if (items.isEmpty()) {
            // 一个源都没取到也要返回完整字段，前端直接渲染「今天没有待办」；空结果不入库，下次请求会重新拉
            return Map.of("items", List.of(), "summary", "今天没有待处理的工作安排。",
                    "itemCount", 0, "sourceCount", sourceCount, "fromCache", false);
        }

        // 规则兜底：AI 排序失败时，至少按来源类型和截止时间把高优的排前面
        rankByRule(items);
        String summary = "共 " + items.size() + " 项待办，建议先处理高优先级事项。";
        try {
            // 把每条待办压成一行「序号. [来源] 标题；截止/时间」，序号就是后面模型回传的 index
            // 模型只回序号、优先级和建议，标题/时间等事实仍用本地数据，避免被改写
            StringBuilder prompt = new StringBuilder();
            for (int i = 0; i < items.size(); i++) {
                Map<String, Object> item = items.get(i);
                prompt.append(i + 1).append(". [").append(item.get("source")).append("] ")
                        .append(item.get("title")).append("；截止/时间：")
                        .append(Objects.toString(item.get("time"), "未标注")).append("\n");
            }
            String raw = completion.complete(SYSTEM,
                    "今天是 " + today + "，待办清单：\n" + prompt
                            + "\n请输出JSON：{\"summary\":\"一句话重点，不超过60字\","
                            + "\"items\":[{\"index\":序号,\"priority\":\"high|medium|low\",\"advice\":\"处理建议\"}]}");
            // 只要求模型回 summary 和每条待办的 priority/advice，条目本身仍用本地数据，避免模型改写事实
            // parseObject 会先剥掉模型可能带的代码块/前后说明；解析失败返回空 Map，summary 保留上面的规则文案
            Map<String, Object> ai = parseObject(raw);
            summary = Objects.toString(ai.get("summary"), summary);
            if (ai.get("items") instanceof List<?> list) {
                for (Object one : list) {
                    if (!(one instanceof Map<?, ?> decision)) continue;
                    // index 从 1 开始，转成 list 下标要 -1；越界的直接丢，防止模型乱填改到别的条目
                    int index = Integer.parseInt(String.valueOf(decision.get("index"))) - 1;
                    if (index < 0 || index >= items.size()) continue;
                    Map<String, Object> item = items.get(index);
                    if (decision.get("priority") != null) item.put("priority", String.valueOf(decision.get("priority")));
                    if (decision.get("advice") != null) item.put("advice", String.valueOf(decision.get("advice")));
                }
            }
            // high=0、medium=1、其余=2：按优先级重排；模型没给优先级的保持规则算出的值
            items.sort(Comparator.comparingInt(i -> "high".equals(i.get("priority")) ? 0
                    : "medium".equals(i.get("priority")) ? 1 : 2));
        } catch (Exception e) {
            log.warn("工作编排 AI 排序失败，使用规则兜底：{}", e.getMessage());
        }

        String planJson = toJson(items);
        // 同一用户同一天只留一条：ON DUPLICATE KEY UPDATE 覆盖旧计划并刷新 update_time；
        // ? 依次是 user_id、plan_date、plan_json、summary、item_count、source_count。
        // summary 入库前截到 500 字，页面只展示一句话，不存整段模型输出；
        // ON DUPLICATE KEY 依赖 (user_id, plan_date) 唯一索引，没有索引就会重复插入多条今日计划
        jdbc.update("INSERT INTO aoa_ai_work_plan(user_id,plan_date,plan_json,summary,item_count,source_count) "
                        + "VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE plan_json=VALUES(plan_json),"
                        + "summary=VALUES(summary),item_count=VALUES(item_count),source_count=VALUES(source_count),update_time=NOW()",
                userId, java.sql.Date.valueOf(today), planJson, clip(summary, 500), items.size(), sourceCount);
        return Map.of("items", items, "summary", summary, "itemCount", items.size(),
                "sourceCount", sourceCount, "fromCache", false); // items 条目、summary 一句话总结、itemCount/sourceCount 统计数、fromCache=false 表示本次实时计算
    }

    /** 单个数据源容错：失败返回空列表，不影响其他源 */
    private List<Map<String, Object>> safeFetch(java.util.function.Supplier<List<Map<String, Object>>> supplier) {
        try {
            return supplier.get();
        } catch (Exception e) {
            // 下游 503、超时、鉴权失败都在这里被吃掉，该源按「今天没有待办」参与后续编排
            return List.of();
        }
    }

    /** 把内部接口返回的行归一成统一条目 */
    private int collect(List<Map<String, Object>> rows, String source, String type, String route, List<Map<String, Object>> items) {
        if (rows == null || rows.isEmpty()) return 0;
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            // source 中文来源名（卡片分组标题）、type 类型标记（前端区分卡片类型）、route 点击后跳转的前端路由
            item.put("source", source);
            item.put("type", type);
            item.put("route", route);
            // refId 是来源表主键：前端点卡片时用 type+refId 回查详情，四类来源的字段名不同，按顺序试
            item.put("refId", first(row, "processId", "taskId", "alertId", "meetingId", "id"));
            // 标题按来源试不同字段；四类都取不到时用「待处理事项」，避免卡片显示 null
            item.put("title", Objects.toString(first(row, "processName", "taskTitle", "title", "theme", "subject"), "待处理事项"));
            // 时间同样按来源试 endTime/taskEndTime/applyTime 等字段，都取不到就留空，前端会显示「未标注」
            item.put("time", Objects.toString(first(row, "endTime", "taskEndTime", "applyTime", "createTime", "startTime"), ""));
            // 默认中优先级 + 通用建议，等 AI 或 rankByRule 覆盖
            item.put("priority", "medium");
            item.put("advice", "查看并处理");
            items.add(item);
        }
        return 1;
    }

    /** 规则排序兜底：AI 不可用时也能给出优先级——预警直接 high，有明确截止时间的任务也按 high，其余 medium。 */
    private void rankByRule(List<Map<String, Object>> items) {
        for (Map<String, Object> item : items) {
            String type = String.valueOf(item.get("type"));
            // 预警（alert）本身就是异常信号，不用再看截止时间，直接置 high
            if ("alert".equals(type)) item.put("priority", "high");
            // 时间字段长度 >= 10 视为带完整日期（如 2026-12-07 10:00），说明有截止要求，提到 high
            else if ("task".equals(type) && Objects.toString(item.get("time"), "").length() >= 10)
                item.put("priority", "high");
        }
    }

    /** 按候选字段名顺序取第一个非空值：四类数据源字段名不同（processId/taskId/alertId/meetingId…），逐个试。 */
    private Object first(Map<String, Object> row, String... keys) {
        // 参数 keys 是调用方按来源给的候选字段名；都取不到返回 null，由调用方决定占位文案
        for (String key : keys) if (row.get(key) != null) return row.get(key);
        return null;
    }

    /** 从模型输出里截取第一个 { 到最后一个 } 再反序列化；失败返回空 Map，调用方继续用规则排序结果。 */
    private Map<String, Object> parseObject(String raw) {
        try {
            // 模型常在 JSON 前后带说明文字或 ```json 栅栏，按首尾花括号截出主体，再交给 Jackson
            String json = raw == null ? "" : raw.trim();
            int start = json.indexOf('{'), end = json.lastIndexOf('}');
            if (start >= 0 && end > start) json = json.substring(start, end + 1);
            // 反序列化目标是 Map：summary 是字符串、items 是数组；字段缺失由调用方 get 后判空
            return mapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    /** 把库里 plan_json 反序列化成条目列表；缓存脏了或格式不认就返回空列表，让前端显示无数据而不是报错。 */
    private List<Map<String, Object>> parseList(Object raw) {
        try {
            if (raw == null) return List.of();
            // plan_json 正常是 JSON 数组文本；旧版本格式或被手工改坏时由下面的 catch 兜成空列表
            return mapper.readValue(String.valueOf(raw), new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    /** 条目列表转 JSON 存进 plan_json；序列化失败退化成 []，宁可缓存空也不能让保存异常打断今天的计划。 */
    private String toJson(Object value) {
        // 正常写出 JSON 数组文本存 plan_json；写失败退化成 [] 也不能中断今天的计划保存
        try { return mapper.writeValueAsString(value); } catch (Exception e) { return "[]"; }
    }

    /** 摘要按最大字数截断（入库处传 500），防止模型话多把字段撑爆。 */
    private static String clip(String text, int max) {
        return text == null ? "" : (text.length() > max ? text.substring(0, max) : text);
    }
}
