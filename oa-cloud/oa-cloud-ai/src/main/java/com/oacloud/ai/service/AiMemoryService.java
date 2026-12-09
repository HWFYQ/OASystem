package com.oacloud.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI 会话记忆：跨对话记住用户偏好与常办事项（「我的报销单通常走张总审批」「关注移动办公APP项目成本」）。
 *
 * <p>两个来源：用户显式说「记住…」（MemoryTools 调用）与对话结束后的静默提取（异步、节流）。
 * 注入发生在对话与 Agent 每次运行前——只注入、不代决策；用户可随时查看与删除。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiMemoryService {

    // 记忆类型固定四种：PREFERENCE 偏好、HABIT 习惯、FOCUS 关注点、FACT 事实；类型不认识的一律按偏好存
    private static final Set<String> TYPES = Set.of("PREFERENCE", "HABIT", "FOCUS", "FACT");
    // 每用户最多保留 50 条活跃记忆，写满后淘汰最早插入的一条，防止偏好无限堆积
    private static final int MAX_PER_USER = 50;
    // 每次注入只取最近 8 条，避免把系统提示词撑太长、也避免旧偏好盖过新偏好
    private static final int INJECT_LIMIT = 8;
    // 静默提取节流：同一用户 10 分钟内最多提取一次，减少后台模型调用
    private static final long EXTRACT_INTERVAL_MS = 10 * 60 * 1000L;

    /** 直接读写记忆表 aoa_ai_memory */
    private final JdbcTemplate jdbc;
    /** 序列化：把抽取出的记忆条目转成 JSON 再落库 */
    private final ObjectMapper mapper;
    /** 一次性文本生成：对话结束后静默抽取偏好/习惯 */
    private final AiCompletionService completion;
    /** 提取节流：同用户 10 分钟最多静默提取一次（重启丢失无碍，只是多提取一次） */
    private final Map<Long, Long> lastExtractAt = new ConcurrentHashMap<>();

    /** 注入文本：拼进对话/Agent 系统提示词（空记忆返回空串） */
    public String inject(Long userId) {
        // 只取 is_active=1 的有效记忆，按更新时间倒序最近 8 条；INJECT_LIMIT 是常量，拼接不涉及用户输入
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT memory_type, content FROM aoa_ai_memory WHERE user_id=? AND is_active=1 "
                        + "ORDER BY update_time DESC, memory_id DESC LIMIT " + INJECT_LIMIT, userId);
        if (rows.isEmpty()) return "";
        // 固定前缀告诉模型「用户本次指令优先」，避免旧偏好压过当前要求
        StringBuilder text = new StringBuilder("\n[已知用户偏好，供参考，用户本次指令优先]\n");
        int i = 1;
        // 按 1）2）编号逐条拼接，模型更容易逐条引用；每条结尾换行，避免粘成一句
        for (Map<String, Object> row : rows) {
            text.append(i++).append("）").append(row.get("content")).append("\n");
        }
        return text.toString();
    }

    /** 显式记住（用户说「记住…」时调用） */
    public Long add(Long userId, String type, String content, Long conversationId) {
        String trimmed = content == null ? "" : content.trim();
        // 去首尾空白后为空直接拒绝；超过 500 字截断，避免一条记忆占掉太多提示词预算
        if (trimmed.isEmpty()) throw new IllegalArgumentException("记忆内容不能为空");
        if (trimmed.length() > 500) trimmed = trimmed.substring(0, 500);
        // 类型不在四种枚举里就按 PREFERENCE 存，避免模型传错值导致整条记录查不出来
        String finalType = TYPES.contains(type) ? type : "PREFERENCE";
        // 内容完全相同的记忆不重复存；返回 null 表示「已存在，本次没有新增」
        // 两个 ? 依次是 user_id、content；is_active=1 只比有效记忆，软删过的同一句话可以重新记住
        Integer dup = jdbc.queryForObject(
                "SELECT COUNT(*) FROM aoa_ai_memory WHERE user_id=? AND content=? AND is_active=1",
                Integer.class, userId, trimmed);
        if (dup != null && dup > 0) return null;
        Integer total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM aoa_ai_memory WHERE user_id=? AND is_active=1", Integer.class, userId);
        // 只统计有效记忆：软删的历史记录不占 50 条额度
        if (total != null && total >= MAX_PER_USER) {
            // 已满 50 条就软删最早的一条腾位；子查询再包一层，是因为 MySQL 不允许 UPDATE 直接引用同表子查询
            jdbc.update("UPDATE aoa_ai_memory SET is_active=0, update_time=NOW() WHERE memory_id = "
                    + "(SELECT memory_id FROM (SELECT memory_id FROM aoa_ai_memory WHERE user_id=? AND is_active=1 "
                    + "ORDER BY memory_id ASC LIMIT 1) oldest)", userId);
        }
        // ? 依次是用户、类型、内容、来源会话；source_conversation_id 记下这句话是哪次对话说的，便于追溯
        jdbc.update("INSERT INTO aoa_ai_memory(user_id,memory_type,content,source_conversation_id) VALUES(?,?,?,?)",
                userId, finalType, trimmed, conversationId);
        // 再按 user_id + content 查回刚插入的自增 id；LIMIT 1 保证只取最新一条
        return jdbc.queryForObject("SELECT memory_id FROM aoa_ai_memory WHERE user_id=? AND content=? AND is_active=1 "
                + "ORDER BY memory_id DESC LIMIT 1", Long.class, userId, trimmed);
    }

    /** 用户删除记忆（软删） */
    public void forget(Long userId, Long memoryId) {
        // 软删：只把 is_active 置 0 并更新时间，注入和列表都不再返回，原记录仍可追溯
        jdbc.update("UPDATE aoa_ai_memory SET is_active=0, update_time=NOW() WHERE memory_id=? AND user_id=?",
                memoryId, userId);
    }

    /** 我保存的记忆列表：只列 is_active=1 的有效项，按新→旧最多 100 条，供「我的记忆」页展示与删除。 */
    public Map<String, Object> myMemories(Long userId) {
        // WHERE 带 user_id：按用户隔离，只能看到自己的记忆
        // ? 是 user_id；LIMIT 100 防止「我的记忆」页一次返回过多，按新→旧排序
        List<Map<String, Object>> items = jdbc.queryForList(
                "SELECT memory_id AS memoryId, memory_type AS memoryType, content, create_time AS createTime "
                        + "FROM aoa_ai_memory WHERE user_id=? AND is_active=1 ORDER BY memory_id DESC LIMIT 100", userId);
        // 返回两个键：items 是记忆列表，total 是本次返回条数（最多 100，不是全库总数）
        return Map.of("items", items, "total", items.size());
    }

    /** 对话结束后的静默提取：异步、节流、只提取持久性偏好，提取失败不影响对话 */
    @Async
    public void extractAsync(Long userId, Long conversationId, String userText, String assistantText) {
        // 用户这句话太短（不足 10 字）通常没有可复用信息，直接跳过省一次模型调用
        if (userText == null || userText.length() < 10) return;
        long now = System.currentTimeMillis();
        // 节流 Map 的键是 userId、值是上次提取的毫秒时间戳；10 分钟内重复对话不再调模型
        Long last = lastExtractAt.get(userId);
        if (last != null && now - last < EXTRACT_INTERVAL_MS) return;
        // 先记为「刚提取过」再调模型：即便这次模型调用失败，10 分钟内也不会反复重试烧调用
        lastExtractAt.put(userId, now);
        try {
            // 提示词限定最多 3 条、只输出 JSON 数组，并给出 type/content 字段名，降低解析失败率
            String prompt = "从下面的对话中提取值得长期记住的用户偏好/习惯/关注点（例如：报销单常走某人审批、"
                    + "重点关注某项目成本、习惯每周几看报表）。只提取会跨对话复用的持久信息，"
                    + "一次性任务（如今天的请假、某次查询）不要提取。最多 3 条，没有就输出 []。"
                    + "只输出 JSON 数组，每项 {\"type\":\"PREFERENCE|HABIT|FOCUS|FACT\",\"content\":\"一句话\"}。\n"
                    + "用户：" + clip(userText, 800) + "\nAI回复：" + clip(assistantText, 800);
            String answer = completion.complete("你是记忆提取器，只输出 JSON 数组。", prompt);
            if (answer == null) return;
            String json = answer.trim();
            // 模型偶尔仍会包一层 ```json 代码块，先剥掉再按 JSON 数组解析
            if (json.startsWith("```")) json = json.substring(json.indexOf('\n') + 1, json.lastIndexOf("```")).trim();
            JsonNode node = mapper.readTree(json);
            // 模型返回的不是数组（例如包成对象或加了说明文字）就放弃本次提取，不猜结构
            if (!node.isArray()) return;
            int added = 0;
            for (JsonNode item : node) {
                // 一次最多存 3 条，与提示词里的要求一致
                if (added >= 3) break;
                String content = item.path("content").asText("");
                String type = item.path("type").asText("PREFERENCE");
                // 少于 4 个字的「好」「知道了」不是可复用的偏好，跳过
                if (content.isBlank() || content.length() < 4) continue;
                if (add(userId, type, content, conversationId) != null) added++;
            }
        } catch (Exception e) {
            log.debug("记忆静默提取失败 userId={} err={}", userId, e.getMessage());
        }
    }

    /** 按字符数截断（超长截尾），用于用户/AI 文本进提示词前限制长度，避免上下文超限。 */
    private static String clip(String text, int max) {
        if (text == null) return "";
        return text.length() > max ? text.substring(0, max) : text;
    }
}
