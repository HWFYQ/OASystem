package com.oacloud.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.ai.audit.AiAuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 事件触发器：业务事件（如 BLOCK 级经营预警）登记后由 Agent 自动分析，结果推给责任人。
 *
 * <p>幂等靠 (trigger_type, biz_key) 唯一键：同一事件重复推送只分析一次。
 * Agent 以预警接收人的身份运行、强制只读——AI 起草的是「处理意见」，决定权在人。
 * 通知复用 aoa_ai_task_notification：task_id 固定 0、run_id 取负的 triggerId（与真实 runId 恒为正不冲突）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiTriggerService {

    /** 事件类型：研发 BLOCK 级预警（与 ai:proactive 扫描登记的类型一致） */
    private static final String TYPE_ALERT_BLOCK = "ALERT_BLOCK";
    /** payload_json 入库前的最大字符数：事件详情太长会撑爆表字段，超出截断 */
    private static final int MAX_PAYLOAD = 4000;
    /** 分析结果入库前的最大字符数：AI 结论可能很长，只留前 6000 字供列表回看 */
    private static final int MAX_RESULT = 6000;

    /** 直接读写事件表 aoa_ai_trigger 与通知表（任务通知复用同一张表） */
    private final JdbcTemplate jdbc;
    /** 序列化：payload 与 AI 分析结果都以 JSON 存库 */
    private final ObjectMapper mapper;
    /** 智能体服务：每条事件交给它以只读方式分析并给处理意见 */
    private final AiAgentService agentService;
    /** 审计服务：事件分析结果同样留痕，管理员可查 */
    private final AiAuditService auditService;

    /** 事件登记（幂等）：已存在同类型同业务键的记录时返回 null */
    public Long register(Long userId, String type, String bizKey, String title, Map<String, Object> payload) {
        try {
            // 写 aoa_ai_trigger：? 依次是 trigger_type 事件类型、biz_key 业务唯一键、user_id 接收人、title 标题（截 200 字）、payload_json 事件详情
            // status 固定 PENDING 等异步/定时分析；create_time 取数据库时间，避免各节点时钟不一致
            jdbc.update("INSERT INTO aoa_ai_trigger(trigger_type,biz_key,user_id,title,payload_json,status,create_time) "
                            + "VALUES(?,?,?,?,?,'PENDING',NOW())",
                    type, bizKey, userId, clip(title, 200), toJson(payload));
            // 回查 trigger_id 返回给调用方：同一业务键只有一条记录，查到即本次登记成功的编号
            return jdbc.queryForObject("SELECT trigger_id FROM aoa_ai_trigger WHERE trigger_type=? AND biz_key=?",
                    Long.class, type, bizKey);
        } catch (Exception e) {
            // 撞 (trigger_type,biz_key) 唯一键说明事件已登记过：返回 null 让上游跳过，保证同一事件只分析一次
            log.debug("触发事件重复登记 type={} bizKey={}", type, bizKey);
            return null;
        }
    }

    /** 登记并立即异步分析（rdm 推送入口调用） */
    public void registerAndProcess(Long userId, String type, String bizKey, String title, Map<String, Object> payload) {
        Long triggerId = register(userId, type, bizKey, title, payload);
        // register 返回 null 表示该业务键已登记过，直接结束，不重复调模型也不重复推通知
        if (triggerId == null) return;
        processOne(triggerId);
    }

    /** 供异步调用的公开包装 */
    public void processPendingById(Long triggerId) {
        // 异步线程需要一个 public 入口，processOne 仍是 private，避免外部绕过状态检查直接调用
        processOne(triggerId);
    }

    /**
     * 处理单条触发：Agent 只读分析 → 存结果 → 发通知
     *
     * <p>去重靠 status='PENDING' 查询 + 先占 RUNNING；失败也落 FAILED 并推送通知，避免事件静默消失。</p>
     */
    private void processOne(Long triggerId) {
        // status='PENDING' 是去重闸门：RUNNING/DONE/FAILED 的事件查不到，自然不会被二次处理
        // SELECT * 是为了一次取出后面要用的 user_id、title、payload_json 三列；? 是 triggerId
        Map<String, Object> trigger = jdbc.queryForMap(
                "SELECT * FROM aoa_ai_trigger WHERE trigger_id=? AND status='PENDING'", triggerId);
        // 库里 BIGINT 读出来可能是 Long 也可能是 BigInteger，先统一当 Number 再取 long，避免强转失败
        Long userId = ((Number) trigger.get("user_id")).longValue();
        String title = String.valueOf(trigger.get("title"));
        // 先占位成 RUNNING，配合上面的 PENDING 条件防止并发重复处理
        jdbc.update("UPDATE aoa_ai_trigger SET status='RUNNING',update_time=NOW() WHERE trigger_id=?", triggerId);
        try {
            Map<String, Object> payload = fromJson(trigger.get("payload_json"));
            // 提示词按「标题 + 详情 + 固定要求」三段拼：要求里限定 200 字、必须给原因/动作/是否上报，避免回答发散
            String goal = "分析以下 BLOCK 级经营预警并起草处理意见。\n"
                    + "预警标题：" + title + "\n"
                    + "预警详情：" + trigger.get("payload_json") + "\n"
                    + "要求：先用工具查询关联项目/业务的当前数据核实情况，再输出不超过200字的处理意见，"
                    + "包含三部分：原因判断、建议的下一步动作、是否需要上级关注。你只有查询权限，禁止提交任何写操作。";
            Map<String, Object> params = new LinkedHashMap<>();
            // 键 goal：交给 runInternal 的分析目标原文，AI 只按这段目标调用只读工具
            params.put("goal", goal);
            // 提示词里写明「只有查询权限」：AI 只起草处理意见，真正的写操作仍走人工确认闸门
            Map<String, Object> result = agentService.runInternal(userId, params);
            String answer = String.valueOf(result.getOrDefault("answer", ""));
            // 回答正文与工具步骤一起存 result_json，前端详情页据此展示分析过程
            // 成功落 DONE：result_json 存 answer 正文与 steps 工具轨迹；? 依次是结果 JSON 和 triggerId
            jdbc.update("UPDATE aoa_ai_trigger SET status='DONE',result_json=?,update_time=NOW() WHERE trigger_id=?",
                    toJson(Map.of("answer", answer, "steps", result.getOrDefault("steps", List.of()))), triggerId);
            publishNotification(userId, triggerId, title);
            // 审计标题加 [trigger] 前缀便于和手工发起的智能体区分；成败取 runInternal 返回的 status
            auditService.logAgentRun(userId, "[trigger] " + title,
                    String.valueOf(result.getOrDefault("model", "")), "DONE".equals(result.get("status")),
                    Map.of("triggerId", triggerId, "type", TYPE_ALERT_BLOCK));
        } catch (Exception e) {
            log.warn("触发分析失败 triggerId={}: {}", triggerId, e.getMessage());
            // 失败也落 FAILED 并推通知：事件不会永远停在 RUNNING，用户能看到「分析失败」而不是一直等
            jdbc.update("UPDATE aoa_ai_trigger SET status='FAILED',result_json=?,update_time=NOW() WHERE trigger_id=?",
                    toJson(Map.of("error", String.valueOf(e.getMessage()))), triggerId);
            publishNotification(userId, triggerId, title);
        }
    }

    /** 定时兜底：rdm 推送丢失或服务重启期间登记的 PENDING 事件每 5 分钟补跑一次 */
    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000)
    public void sweepPending() {
        // fixedDelay=300000 毫秒即上轮结束后隔 5 分钟再跑；initialDelay=60000 让服务启动 1 分钟后再扫，避开启动高峰
        // 每轮最多补 5 条、只看近 2 天：积压时不会一次跑太久，也不会翻出过期很久的事件
        List<Long> pending = jdbc.queryForList(
                "SELECT trigger_id FROM aoa_ai_trigger WHERE status='PENDING' AND create_time>NOW() - INTERVAL 2 DAY LIMIT 5",
                Long.class);
        for (Long id : pending) {
            try {
                processOne(id);
            } catch (Exception e) {
                log.warn("触发兜底扫描失败 triggerId={}: {}", id, e.getMessage());
            }
        }
    }

    /** 我的触发分析记录（含结果全文） */
    public Map<String, Object> list(Long userId, int page) {
        // 页码夹在 1~100000：Math.max(1,...) 防 0/负数，Math.min(...,100000) 防超大页码算出巨大 OFFSET
        int safePage = Math.max(1, Math.min(page, 100000));
        // 每页固定 20 条，OFFSET 由页码换算，页码上限 100000 防止负数或超大偏移
        List<Map<String, Object>> items = jdbc.queryForList(
                "SELECT trigger_id AS triggerId,trigger_type AS triggerType,title,status,result_json AS result,"
                        + "create_time AS createTime FROM aoa_ai_trigger WHERE user_id=? "
                        + "ORDER BY trigger_id DESC LIMIT 20 OFFSET ?",
                userId, (safePage - 1) * 20);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM aoa_ai_trigger WHERE user_id=?", Long.class, userId);
        // 键 items 是本页记录、total 是总条数（供前端算页数）；三元处理 COUNT 理论上的 null，兜底成 0
        return Map.of("items", items, "total", total == null ? 0 : total);
    }

    /** 单条详情（点通知查看分析全文） */
    public Map<String, Object> detail(Long userId, Long triggerId) {
        return jdbc.queryForMap("SELECT trigger_id AS triggerId,trigger_type AS triggerType,biz_key AS bizKey,"
                + "title,status,result_json AS result,create_time AS createTime FROM aoa_ai_trigger "
                + "WHERE trigger_id=? AND user_id=?", triggerId, userId);
    }

    /** 给预警接收人投一条「分析完成」通知；同一触发只投一次，重复插入撞唯一键时只记 debug 日志。 */
    private void publishNotification(Long userId, Long triggerId, String title) {
        try {
            // run_id 取负的 triggerId：UNIQUE 去重同时避免与真实任务 runId（恒为正）冲突；task_id=0 标识触发器通知
            jdbc.update("INSERT INTO aoa_ai_task_notification(user_id,task_id,run_id,title,status,create_time) "
                            + "VALUES(?,0,?,?,'SUCCESS',NOW())",
                    userId, -triggerId, clip("AI 已完成 BLOCK 预警分析：" + title, 150));
        } catch (Exception e) {
            log.debug("触发通知重复或失败 triggerId={}", triggerId);
        }
    }

    /** 把对象序列化成 JSON 文本；序列化失败返回 "{}"（降级），调用方不用处理异常。 */
    private String toJson(Object value) {
        try {
            String text = mapper.writeValueAsString(value == null ? Map.of() : value);
            // 入参 payload 落库限 4000 字；分析结果（带 answer 的 Map）放宽到 6000 字，避免处理意见被截断
            return clip(text, value instanceof Map<?, ?> m && m.containsKey("answer") ? MAX_RESULT : MAX_PAYLOAD);
        } catch (Exception e) {
            return "{}";
        }
    }

    /** 反序列化 payload_json；为空或 JSON 损坏时返回空 Map（降级），让分析至少能带着标题继续跑。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> fromJson(Object value) {
        try {
            return value == null ? Map.of() : mapper.readValue(String.valueOf(value), Map.class);
        } catch (Exception e) {
            // 解析失败不抛错：payload 只是补充信息，缺了也能按标题分析
            return new LinkedHashMap<>();
        }
    }

    /** 按字符数截断标题/摘要，max 是与表字段长度对齐的上限，超长部分直接丢掉。 */
    private static String clip(String text, int max) {
        if (text == null) return "";
        return text.length() > max ? text.substring(0, max) : text;
    }
}
