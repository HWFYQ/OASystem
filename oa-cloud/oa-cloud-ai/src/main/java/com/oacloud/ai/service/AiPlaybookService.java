package com.oacloud.ai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Pattern;

/**
 * 创新点2·经验快路径：把成功执行过的"意图 → 工具序列 → 参数模板"沉淀为 Playbook，
 * 高频同类任务直接命中，跳过完整模型推理，降低成本与延迟。
 *
 * <p>命中后返回的是"建议路径"，不是直接执行——写操作仍必须走原来的
 * aoa_ai_execution_action 确认闸门，AI 不会因此获得额外权限。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiPlaybookService {

    /** 直接读写剧本表（aoa_ai_playbook），统计每个意图被使用/成功的次数 */
    private final JdbcTemplate jdbc;
    /** 序列化：把工具调用参数与结果存成 JSON 片段 */
    private final ObjectMapper mapper;
    /** 权限校验：剧本推荐按 ai:chat 校验 */
    private final PermissionGuard permissionGuard;

    /** 非文字字符（标点、空白、符号）：提取意图键前先把它们统一换成空格 */
    private static final Pattern NON_WORD = Pattern.compile("[^\\u4e00-\\u9fa5a-zA-Z0-9]+");

    /** 从用户输入提取意图键：取前两个有意义词 + 动作词 */
    public String intentKey(String input) {
        // NON_WORD 把标点、空白、英文符号统一替换成空格：口语「帮我查一下报销！」清洗后只剩能参与比对的词
        String cleaned = NON_WORD.matcher(Objects.toString(input, "")).replaceAll(" ").trim();
        // 清洗后为空说明用户只发了标点或空白，没有可沉淀的意图，返回空键让调用方按「未命中」处理
        if (cleaned.isBlank()) return "";
        // 按空白切词，忽略语序靠后的修饰语，避免同一意图因尾巴不同而分裂成多条经验
        String[] words = cleaned.split("\\s+");
        StringBuilder key = new StringBuilder();
        // 只取前 3 个词、统一小写，用冒号拼成键（如 "帮我:查一下:报销:"），让同一说法的输入落到同一个 intent_key
        for (int i = 0; i < Math.min(3, words.length); i++) key.append(words[i].toLowerCase()).append(':');
        return key.toString();
    }

    /** 命中经验：返回工具序列模板与历史成功率 */
    public Map<String, Object> match(Long userId, String input) {
        // permissionGuard.require：权限校验组件，没有 ai:chat 权限直接抛异常（不是返回布尔），调用方无需再判断
        permissionGuard.require(userId, "ai:chat");
        String key = intentKey(input);
        if (key.isBlank()) return Map.of("hit", false);
        // 匹配条件只有 intent_key 完全相等：不做模糊或语义匹配，宁可未命中也别套错经验
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT playbook_id,tool_sequence,answer_template,hit_count,success_count,intent_sample "
                        + "FROM aoa_ai_playbook WHERE intent_key=?", key);
        // 查不到就直接告诉对话主流程未命中，由它回退到完整模型推理，这里不抛异常
        if (rows.isEmpty()) return Map.of("hit", false, "intentKey", key);
        Map<String, Object> row = rows.get(0);
        // 命中即累加 hit_count 并记录最近使用者，用于「热门经验」排序
        // playbook_id 是唯一键；last_user_id 记的是本次使用者，update_time 取数据库当前时间
        jdbc.update("UPDATE aoa_ai_playbook SET hit_count=hit_count+1,last_user_id=?,update_time=NOW() WHERE playbook_id=?",
                userId, row.get("playbook_id"));
        Map<String, Object> result = new LinkedHashMap<>();
        // 键 hit：true 表示命中快路径，前端据此展示「已复用经验」标记
        result.put("hit", true);
        // 键 intentKey：本次实际使用的意图键，排查时能确认命中的是哪条经验
        result.put("intentKey", key);
        // 键 toolSequence：解析后的工具序列模板（工具名 + 参数模板），交给执行端按原顺序复用
        result.put("toolSequence", parseList(row.get("tool_sequence")));
        // 键 answerTemplate：历史成功回答的模板，模型可在它基础上改写，不必从零组织语言
        result.put("answerTemplate", Objects.toString(row.get("answer_template"), ""));
        // 上面查到的 hit_count 是累加前的旧值，+1 把本次命中算进去
        result.put("hitCount", ((Number) row.get("hit_count")).intValue() + 1);
        // 键 successCount：这条经验累计成功次数，成功率 = successCount / hitCount，用于判断经验可不可信
        result.put("successCount", row.get("success_count"));
        // 键 sample：当初沉淀这条经验时用户的原话，命中后展示给用户确认是不是同一类请求
        result.put("sample", Objects.toString(row.get("intent_sample"), ""));
        return result;
    }

    /** 沉淀经验：Agent 成功完成后调用，工具序列和回答模板取自本次运行 */
    public void learn(Long userId, String input, List<Map<String, Object>> toolCalls, String answer) {
        // 这次执行没有工具调用，就没有「工具序列」可沉淀，直接放弃（只沉淀纯回答的模板意义不大）
        if (toolCalls == null || toolCalls.isEmpty()) return;
        String key = intentKey(input);
        // 意图键为空（用户只发了标点/空白）同样无法归类，不写入经验表
        if (key.isBlank()) return;
        try {
            List<Map<String, Object>> sequence = new ArrayList<>();
            for (Map<String, Object> call : toolCalls) {
                // 每条经验步骤只留工具名和参数模板：具体值（金额、日期）不固化，复用时由当前请求重新填
                Map<String, Object> step = new LinkedHashMap<>();
                // 键 tool：工具英文名，复用时按它分发到对应工具方法
                step.put("tool", Objects.toString(call.get("tool"), ""));
                // args 不能是 null（下游按 Map 解析），没有参数就给空对象
                step.put("args", call.get("args") == null ? Map.of() : call.get("args"));
                sequence.add(step);
            }
            // tool_sequence 存 [{"tool":"工具名","args":{...}}] 的 JSON；answer_template 截 4000 字
            // ON DUPLICATE KEY 依赖 intent_key 唯一索引：同一意图只累加 success_count 并覆盖模板，不堆重复行
            jdbc.update("INSERT INTO aoa_ai_playbook(intent_key,intent_sample,tool_sequence,answer_template,last_user_id) "
                            + "VALUES(?,?,?,?,?) ON DUPLICATE KEY UPDATE "
                            + "success_count=success_count+1,last_user_id=VALUES(last_user_id),update_time=NOW()",
                    key, clip(input, 300), toJson(sequence), clip(answer, 4000), userId);
        } catch (Exception e) {
            log.debug("沉淀 Playbook 失败 key={}: {}", key, e.getMessage());
        }
    }

    /** 把工具序列格式化成给模型看的提示文本 */
    public String formatSequence(Object raw) {
        // 库里存的是 JSON 文本，先解析回工具步骤列表；解析失败得到空列表，下面走「无工具调用」兜底
        List<Map<String, Object>> sequence = parseList(raw);
        // 空序列说明这条经验只沉淀了回答模板、没有可复用动作，给模型一句明确说明而不是空白
        if (sequence.isEmpty()) return "（无工具调用）";
        StringBuilder sb = new StringBuilder();
        // 经验序列格式是「1. 工具名 2. 工具名」的编号串：只写工具名不写参数，模型据此复现执行顺序
        for (int i = 0; i < sequence.size(); i++) {
            sb.append(i + 1).append(". ").append(Objects.toString(sequence.get(i).get("tool"), "?"));
        }
        return sb.toString();
    }

    /** 热门经验列表（答辩演示用） */
    public Map<String, Object> list(Long userId, int limit) {
        // 热门经验列表同样要求 ai:chat 权限，无权限直接抛异常
        permissionGuard.require(userId, "ai:chat");
        // 一次最多返回 30 条，避免 limit 参数把经验列表拉空
        int size = Math.max(1, Math.min(limit, 30));
        // LIMIT 拼的是上面钳制后的整数 size（不是用户原串），没有注入风险；按命中次数、成功次数倒序取热门经验
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT intent_key AS intentKey,intent_sample AS sample,hit_count AS hitCount,"
                        + "success_count AS successCount,tool_sequence AS toolSequence,update_time AS updateTime "
                        + "FROM aoa_ai_playbook ORDER BY hit_count DESC,success_count DESC LIMIT " + size);
        for (Map<String, Object> row : rows) row.put("toolSequence", parseList(row.get("toolSequence")));
        return Map.of("items", rows);
    }

    /** 把库里存的 tool_sequence JSON 文本解析回 List<Map>；旧数据或手工改坏时返回空列表，不影响对话主流程。 */
    private List<Map<String, Object>> parseList(Object raw) {
        try {
            if (raw == null) return List.of();
            // 库里存的是 TEXT，这里按 List<Map> 反序列化；历史上存过非数组内容时由下面的 catch 兜成空列表
            return mapper.readValue(String.valueOf(raw), new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) { return List.of(); }
    }

    /** 把经验对象序列化成 JSON 文本写库；序列化失败退化成 []，宁可少存也不能让沉淀异常影响对话。 */
    private String toJson(Object value) {
        try { return mapper.writeValueAsString(value); } catch (Exception e) { return "[]"; }
    }

    /** 按最大字数截断文本（intent_sample 传 300、answer_template 传 4000），防止模型话多撑爆字段。 */
    private static String clip(String text, int max) {
        return text == null ? "" : (text.length() > max ? text.substring(0, max) : text);
    }
}
