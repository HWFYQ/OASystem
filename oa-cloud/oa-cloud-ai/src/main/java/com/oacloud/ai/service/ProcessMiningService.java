package com.oacloud.ai.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.support.ProcessNames;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 流程效率分析（AI 解读）。
 *
 * <p>流程模块的 bottleneckAnalysis 已经把各节点停留时长、类型耗时、驳回率这些指标算准了，
 * 摆在那里的问题是「数字看懂了，不知道该改什么」。本服务把统计结果当作事实输入模型，
 * 要求它指出卡点成因、给出可执行的调整动作，并且必须引用具体指标，不许泛泛而谈。</p>
 *
 * <p>统计一律复用流程模块的口径（按 X-User-Id 走权限校验），AI 侧不重算，
 * 否则同一份数据在瓶颈页和 AI 回答里出现两个数字，比没有分析更糟。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProcessMiningService {

    // 系统提示词把输出格式钉死为 JSON：字段名与下面 parseObject/list 的解析键一一对应，
    // 避免模型自由发挥导致前端拿不到 verdict/findings/actions
    private static final String SYSTEM_PROMPT =
            "你是企业流程优化顾问。下面是审批流程的真实运行统计（各节点平均停留时长、各类型耗时与驳回率、"
                    + "超期占比、慢流程清单）。请做三件事："
                    + "1) 判断整体健康度并说明依据，必须引用具体数字；"
                    + "2) 指出最值得改的 2 到 3 个卡点，说明它为什么拖慢流程，不要罗列所有问题；"
                    + "3) 每条卡点给一个可执行动作（谁来做、做什么、预期改善哪个指标）。"
                    + "不得编造统计里没有的数据，样本量太小时要明确说结论不可靠。"
                    + "只输出JSON本身，不要解释，不要使用代码块标记。";

    /** 业务服务内部客户端：取流程运行统计（节点停留、耗时、驳回率） */
    private final OaInternalClient client;
    /** 一次性文本生成：只把统计数字交给模型解读，不挂工具 */
    private final AiCompletionService completionService;
    /** 权限校验：流程分析需要 process:analysis:bottleneck 权限 */
    private final PermissionGuard permissionGuard;
    /** 直接查库：补查流程类型字典等统计接口没覆盖的明细 */
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    /** 完整分析：统计 + AI 解读，返回给前端一次渲染 */
    public Map<String, Object> analyze(Long userId) {
        permissionGuard.require(userId, "process:analysis:bottleneck");
        Map<String, Object> stats = client.processBottleneck(userId);
        // 统计接口没返回数据就直说取不到，不拿空数据让模型编
        if (stats == null || stats.isEmpty()) throw new BusinessException("暂时取不到流程统计数据");
        // 原地把 byType 里的类型码换成中文名，前端展示和后面拼提示词用的都是同一份数据
        translateTypes(stats.get("byType"));

        // summary 是全局指标，取已办结/在途两个数用于判断样本量
        Map<String, Object> summary = asMap(stats.get("summary"));
        long finished = number(summary.get("totalFinished"));
        long pending = number(summary.get("totalPending"));

        Map<String, Object> result = new LinkedHashMap<>();
        // stats 原样回传：前端图表和 AI 文案引用同一份数字，避免两处对不上
        result.put("stats", stats);
        // 已办结少于 5 条时统计波动太大，直接给「样本不足」，不让模型硬下结论
        if (finished < 5) {
            result.put("ai", Map.of(
                    "verdict", "样本不足，暂不下结论",
                    "health", "unknown",
                    "findings", List.of(),
                    "actions", List.of(),
                    "notice", "已办结流程仅 " + finished + " 条，统计波动大，建议积累到 5 条以上再看趋势"));
            result.put("sampleEnough", false);
            return result;
        }

        // 提示词按「总量 → 按类型 → 按节点 → 规则建议」组织，模型先看整体再看局部；
        // 其中「超过 48 小时」是流程模块的超期口径（两个工作日），直接引用它的 timeoutRate
        // byType 每行的键：type 类型中文名、count 单量、avgHours 平均耗时、rejectedRate 驳回率；
        // byStage 每行的键：stage 节点名、count 单量、avgHours 停留时长、timeoutRate 超期占比
        String prompt = "统计时间点：" + Objects.toString(stats.get("updateTime"), "") + "\n"   // 数据快照时间，模型据此说明"截至何时"
                + "- 已办结 " + finished + " 条，在途 " + pending + " 条\n"                     // 总量：办结/在途，给模型一个规模感
                + "- 平均耗时 " + summary.get("avgTotalHours") + " 小时，中位数 " + summary.get("medianTotalHours")
                + " 小时，最长 " + summary.get("maxTotalHours") + " 小时\n"                      // 耗时分布：平均/中位/最长，避免平均值被极端值带偏
                + "- 超过 48 小时的占比：" + summary.get("timeoutRate") + "%\n"                  // 超期率：48 小时是流程模块的超期口径
                + "- 最慢节点：" + summary.get("slowestStage") + "\n"                            // 最慢节点：模型定位卡点时优先引用它
                // 按类型统计：type 类型名、count 单量、avgHours 平均耗时、rejectedRate 驳回率
                + "按流程类型：\n" + lines((List<?>) stats.get("byType"), "type", "count", "avgHours", "rejectedRate")
                // 按节点统计：stage 节点名、count 单量、avgHours 停留时长、timeoutRate 超期占比
                + "按审批节点：\n" + lines((List<?>) stats.get("byStage"), "stage", "count", "avgHours", "timeoutRate")
                // 已有规则建议：后端算好的启发式结论，模型可以采纳或修正
                + "已有规则建议：\n" + suggestionLines(stats.get("suggestions"))
                // 输出约束：固定 JSON 骨架，verdict 一句话结论、health 健康度、findings 卡点、actions 改进动作
                + "\n请输出JSON：{\"verdict\":\"一句话结论\",\"health\":\"good|warning|critical\","
                + "\"findings\":[{\"title\":\"卡点标题\",\"detail\":\"成因与影响，引用数字\",\"level\":\"high|medium|low\"}],"
                + "\"actions\":[{\"action\":\"具体动作\",\"owner\":\"建议由谁负责\",\"expected\":\"预期改善的指标\"}]}";

        // 记下模型调用耗时，前端可以显示「AI 思考了多久」
        long startedAt = System.currentTimeMillis();
        // 解析可能失败（模型偶尔会附带解释文字），parseObject 会先裁出 JSON，失败则抛业务异常
        // complete(系统提示词, 用户内容)：第 1 个参数定角色与输出格式，第 2 个参数是本轮流程统计数据
        JSONObject parsed = parseObject(completionService.complete(SYSTEM_PROMPT, prompt));

        Map<String, Object> ai = new LinkedHashMap<>();
        ai.put("verdict", text(parsed.get("verdict")));
        String health = text(parsed.get("health")).toLowerCase();
        // health 只认 good/warning/critical，模型给了别的值就降级成 warning，保证前端样式不炸
        ai.put("health", List.of("good", "warning", "critical").contains(health) ? health : "warning");
        // 两个数组各按固定键取值：findings 取标题/成因/级别，actions 取动作/负责人/预期指标
        ai.put("findings", list(parsed.get("findings"), "title", "detail", "level"));
        ai.put("actions", list(parsed.get("actions"), "action", "owner", "expected"));
        ai.put("durationMs", System.currentTimeMillis() - startedAt);

        result.put("ai", ai);
        result.put("sampleEnough", true);
        return result;
    }

    /** 定时任务/对话里只要一段文字结论时用这个，省掉前端渲染结构 */
    public String brief(Long userId) {
        Map<String, Object> analysis = analyze(userId);
        Map<String, Object> ai = asMap(analysis.get("ai"));
        // verdict 放首行；findings 逐条接「- 标题：成因」，actions 最后单独一段，对话里可直接念给用户
        StringBuilder builder = new StringBuilder(Objects.toString(ai.get("verdict"), ""));
        Object findings = ai.get("findings");
        if (findings instanceof List<?> list) {
            // 每条 finding 拼成「- 标题：成因」；三个键由 analyze() 里的 list() 归一化，缺字段是空串不会 NPE
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> item) {
                    builder.append("\n- ").append(item.get("title")).append("：").append(item.get("detail"));
                }
            }
        }
        Object actions = ai.get("actions");
        if (actions instanceof List<?> list && !list.isEmpty()) {
            builder.append("\n建议动作：");
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> item) {
                    builder.append("\n· ").append(item.get("action"))
                            .append("（").append(item.get("owner")).append("）");
                }
            }
        }
        return builder.toString();
    }

    // ==================== 提示词组装 ====================

    /**
     * 把按类型统计里的类型码翻成中文名。
     *
     * <p>流程模块返回的 type 是库里原值，既有 20 至 26 的数字编码，也有 holiday、
     * bursement 这类英文键，直接摆到页面上没人看得懂，模型也会把编码当结论写进解读里。
     * 翻好后再补一个 typeCode 保留原值，便于前端排错。</p>
     */
    @SuppressWarnings("unchecked")
    private void translateTypes(Object raw) {
        if (!(raw instanceof List<?> rows)) return;
        for (Object entry : rows) {
            if (!(entry instanceof Map<?, ?> row)) continue;
            Map<String, Object> item = (Map<String, Object>) row;
            String code = text(item.get("type"));
            if (code.isBlank()) continue;
            item.put("typeCode", code);
            // ProcessNames.type 先查字典、再查内置英文键映射，最后回退原值，所以数字编码和 bursement 都能翻
            item.put("type", ProcessNames.type(jdbc, code));
        }
    }

    /** 把统计列表压成短行，只保留判断需要的四列，避免把整张表塞进上下文 */
    private String lines(List<?> rows, String... keys) {
        if (rows == null || rows.isEmpty()) return "  （无数据）\n";
        StringBuilder builder = new StringBuilder();
        int limit = Math.min(rows.size(), 8);
        // 每类最多 8 行：太多会挤占上下文，模型反而抓不住重点
        for (int index = 0; index < limit; index++) {
            if (!(rows.get(index) instanceof Map<?, ?> row)) continue;
            builder.append("  · ");
            // keys 由调用方按展示顺序传入（如 type/count/avgHours），逐个拼成 key=value，null 值跳过
            for (String key : keys) {
                Object value = row.get(key);
                if (value == null) continue;
                builder.append(key).append("=").append(value).append("  ");
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    /** 把流程模块已有的规则建议拼成「标题：说明」短行；没有建议时写（无），让模型知道这里确实为空而不是漏传。 */
    private String suggestionLines(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) return "  （无）\n";
        StringBuilder builder = new StringBuilder();
        for (Object entry : list) {
            if (entry instanceof Map<?, ?> item) {
                // 每条规则建议拼「标题：说明」；title/detail 缺失时拼出空串，模型仍能看出这里有一条建议
                builder.append("  · ").append(item.get("title")).append("：").append(item.get("detail")).append('\n');
            }
        }
        return builder.toString();
    }

    // ==================== 解析工具 ====================

    /**
     * 从模型回复中取出 JSON 对象：先裁掉代码块标记和前后解释，只保留第一个 { 到最后一个 } 的内容。
     * 解析失败记日志并抛业务异常，由上层提示用户重试，不让半截 JSON 流到前端。
     */
    private JSONObject parseObject(String raw) {
        if (raw == null || raw.isBlank()) throw new BusinessException("模型未返回任何内容");
        String json = raw.trim();
        // 模型可能返回 ```json ... ``` 或带一句说明，截取最外层花括号之间的部分再解析
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start >= 0 && end > start) json = json.substring(start, end + 1);
        try {
            JSONObject object = JSON.parseObject(json);
            if (object == null) throw new BusinessException("解析结果为空");
            return object;
        } catch (Exception exception) {
            // 日志只截前 300 字，避免把整段模型回复刷进日志
            log.warn("流程效率解读不是合法 JSON：{}", raw.length() > 300 ? raw.substring(0, 300) : raw);
            throw new BusinessException("AI 返回内容无法解析，请重试");
        }
    }

    /** 把 AI 返回的数组按固定键取成字符串列表：缺字段补空串，首个键为空（没有标题/动作）的条目直接丢弃，避免前端空卡片。 */
    private List<Map<String, Object>> list(Object raw, String... keys) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (!(raw instanceof JSONArray array)) return list;
        for (int index = 0; index < array.size(); index++) {
            if (!(array.get(index) instanceof JSONObject object)) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            for (String key : keys) item.put(key, text(object.get(key)));
            // 首键是 title/action，为空说明这条没有实际内容，不放进结果
            if (!String.valueOf(item.get(keys[0])).isBlank()) list.add(item);
        }
        return list;
    }

    /** 把 Object 安全转成 Map，类型不符时返回空 Map，省去调用方到处判空。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object raw) {
        return raw instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    /** 统计数字可能是 Integer/Long/String，统一转 long，转不动按 0 处理。 */
    private long number(Object value) {
        if (value instanceof Number number) return number.longValue();
        try { return Long.parseLong(String.valueOf(value).trim()); }
        catch (Exception exception) { return 0L; }
    }

    /** 把模型返回的任意值转成去首尾空白的字符串；null 转空串，供 verdict/findings/actions 各字段统一取文本。 */
    private String text(Object value) { return value == null ? "" : String.valueOf(value).trim(); }
}
