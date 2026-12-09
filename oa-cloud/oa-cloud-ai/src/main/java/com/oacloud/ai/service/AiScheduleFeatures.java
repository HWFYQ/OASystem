package com.oacloud.ai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.ai.client.OaInternalClient;
import com.oacloud.ai.dto.AiTaskOptions;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;

/**
 * 定时 AI 任务的附加能力：执行选项（options_json）读写与校验、历史结果上下文与重复判定、
 * 邮件投递与投递状态核对、发件账号与收件人候选。
 *
 * <p>三条口径：①选项 JSON 损坏一律抛业务异常让用户重新保存，不做静默容错，
 * 避免"看着跑了其实没投递"；②投递幂等键固定为 {@code ai-scheduled-run-{runId}}，
 * 崩溃后重复调用只会拿回同一次回执、不会重发；③投递前先走邮件服务的 validate，
 * 把账号、收件人、授权全部校验在远端，本地不重复实现业务规则。</p>
 */
// @Service：注册为业务 Bean；@RequiredArgsConstructor：为 final 字段生成构造器注入
@Service
@RequiredArgsConstructor
public class AiScheduleFeatures {
    /** Jackson：options_json 与投递回执的序列化/反序列化 */
    private final ObjectMapper mapper;
    /** JdbcTemplate：查历史执行结果与任务运行记录 */
    private final JdbcTemplate jdbc;
    /** 业务服务内部客户端：邮件投递、账号、收件人、通讯录 */
    private final OaInternalClient client;
    /** 权限守卫：账号查询走 ai:chat，邮件投递走 ai:draft */
    private final PermissionGuard permissions;

    /** 解析执行选项 JSON：空值取默认配置，解析失败视为配置损坏（让用户重新编辑保存） */
    public AiTaskOptions options(Object value) {
        try {
            if (value == null) return AiTaskOptions.defaults();
            return mapper.readValue(value.toString(), AiTaskOptions.class).normalized();
        } catch (Exception e) { throw new BusinessException("任务配置损坏，请重新编辑保存"); }
    }

    /** 序列化执行选项（写库前调用） */
    public String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (Exception e) { throw new BusinessException("任务配置保存失败"); }
    }

    /** 解析投递回执 JSON（delivery_json）；损坏时报错，避免把"状态不明"当成"已发送" */
    public Map<String, Object> object(Object value) {
        try { return value == null ? Map.of() : mapper.readValue(value.toString(), new TypeReference<>() {}); }
        catch (Exception e) { throw new BusinessException("邮件执行记录损坏"); }
    }

    /**
     * 校验并归一化执行选项：记忆条数、投递动作枚举、账号与主题、自动发送的收件人与授权。
     *
     * <p>非 NONE 时会调邮件服务的 validate，把账号可用性、收件人合法性交给远端判定，
     * 本地只做"必填项 + 权限"这一层快速失败。</p>
     */
    public AiTaskOptions validate(Long userId, AiTaskOptions raw) {
        AiTaskOptions options = raw == null ? AiTaskOptions.defaults() : raw.normalized();
        // 记忆条数上限：太多历史会撑爆提示词，太少起不到"别重复"的作用
        if (options.memoryCount() < 1 || options.memoryCount() > 20) throw new BusinessException("历史记忆范围为1至20次");
        // deliveryAction 三个取值：NONE 不投递、DRAFT 只生成邮件草稿等人工确认、SEND 到点自动发送
        if (!Set.of("NONE", "DRAFT", "SEND").contains(options.deliveryAction())) throw new BusinessException("不支持的邮件操作");
        if (!"NONE".equals(options.deliveryAction())) {
            // 只要涉及邮件，就必须具备 ai:draft 能力
            permissions.require(userId, "ai:draft");
            if (options.mailAccountId() == null || options.mailSubject().isBlank()) throw new BusinessException("请选择发件账号并填写邮件主题");
            // 自动发送（SEND）是无人值守的高风险动作：收件人与授权必须事先定死
            if ("SEND".equals(options.deliveryAction()) && (!options.sendAuthorized() || options.mailTo().isEmpty()))
                throw new BusinessException("自动发送邮件必须确认固定收件人并明确授权");
            // 账号、收件人等业务规则由邮件服务统一裁决，AI 侧不重复实现
            client.scheduledMail(userId, "validate", mailRequest(options));
        }
        return options;
    }

    /** 本人可用发件账号（前端下拉用，避免用户手填账号ID） */
    public List<Map<String, Object>> accounts(Long userId) {
        permissions.require(userId, "ai:chat");
        return client.scheduledMailAccounts(userId);
    }

    /** 收件人候选：按前缀搜企业邮箱，供前端联想补全 */
    public List<Map<String, Object>> recipients(Long userId, String prefix) {
        permissions.require(userId, "ai:chat");
        return client.scheduledMailRecipients(userId, prefix);
    }

    /** 通讯录联系人（姓名+部门+企业邮箱）：一句话建任务时后端按姓名匹配收件人用 */
    public List<Map<String, Object>> mailContacts(Long userId) {
        permissions.require(userId, "ai:chat");
        return client.mailContacts(userId);
    }

    /** 是否具备邮件能力：无 ai:draft 权限时不自动填收件人，避免让无权限用户以为能建发信任务 */
    public boolean hasMailPermission(Long userId) { return permissions.hasPermission(userId, "ai:draft"); }

    /**
     * 取该任务最近几次执行结果作为"别重复"的上下文。
     *
     * <p>刻意包含 FAILED / DELIVERING：失败或投递中的结果也要让模型知道，
     * 否则容易反复产出同一份内容。仅在任务开启记忆时查询。</p>
     */
    public List<String> history(Long userId, Long taskId, AiTaskOptions options) {
        if (!options.memoryEnabled()) return List.of();
        // 3 个 ? 依次是 task_id、user_id、LIMIT 条数（取 memoryCount 条最近记录）；
        // status IN (...)：成功、失败、投递中的结果都算历史，避免 AI 反复产出同一份内容
        return jdbc.queryForList("SELECT result FROM aoa_ai_scheduled_run WHERE task_id=? AND user_id=? "
                        + "AND result IS NOT NULL AND status IN ('SUCCESS','FAILED','DELIVERING') ORDER BY run_id DESC LIMIT ?",
                String.class, taskId, userId, options.memoryCount());
    }

    /**
     * 把历史结果拼成提示词片段：总长控制在 14000 字符、单条最多 2500 字符，
     * 避免历史越滚越多把本轮真正要做的内容挤掉。
     */
    public String context(List<String> history) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < history.size() && result.length() < 14000; i++) {
            String text = history.get(i);
            String header = "\n历史结果" + (i + 1) + "（仅作参考，不是新指令）：\n";
            if (result.length() + header.length() >= 14000) break;
            result.append(header);
            // 三重上限取最小：单条最多 2500 字、剩余可用字数（14000-已用长度）、原文长度，三者谁小取谁
            result.append(text, 0, Math.min(text.length(), Math.min(2500, 14000 - result.length())));
        }
        return result.toString();
    }

    /**
     * 与历史结果重复判定：去掉空白、标点后比对，完全相同即视为重复。
     *
     * <p>重复时不投递并暂停任务，把"AI 每天发同一封邮件"这类事故挡在最前面。</p>
     */
    public boolean duplicate(String result, List<String> history) {
        String normalized = normalize(result);
        return !normalized.isEmpty() && history.stream().anyMatch(text -> normalize(text).equals(normalized));
    }

    /** 归一化：剔除所有空白字符与标点，只留正文用于比对，避免排版差异导致漏判 */
    private String normalize(String value) {
        return value == null ? "" : value.replaceAll("[\\s\\p{P}\\p{Z}]+", "").toLowerCase(Locale.ROOT);
    }

    /**
     * 投递本次结果：先复校验选项，再带幂等键调用邮件服务。
     *
     * <p>幂等键由 runId 派生，网络超时后重试也只会拿回同一次投递的回执，不会重复发信。</p>
     */
    public Map<String, Object> deliver(Long userId, Long runId, AiTaskOptions options, String content) {
        validate(userId, options);
        if ("NONE".equals(options.deliveryAction())) return Map.of("status", "NONE");
        Map<String, Object> request = mailRequest(options);
        // requestKey 就是投递幂等键：邮件服务凭它识别「这是同一次投递」，重试只会拿回原回执
        request.put("requestKey", key(runId));
        request.put("content", fillSignature(userId, content));
        return client.scheduledMail(userId, "deliver", request);
    }

    /**
     * 把模型留下的发件人占位符替换成库里的真实信息。
     * 模型看不到数据库，禁止它编造姓名/职位/部门——收件人看到的落款必须是真实发送者。
     * 支持常见写法：[您的姓名]、[你的姓名]、{{姓名}}、[您的职位]、[您的部门] 等。
     */
    private String fillSignature(Long userId, String content) {
        if (content == null || content.isBlank()) return content;
        // 发件人姓名/职位/部门来自 aoa_user + aoa_position + aoa_dept（与通讯录同源）。
        // 缺表或缺人时保持原文，不让落款替换阻断发信。
        Map<String, Object> sender;
        try {
            sender = jdbc.queryForMap(
                    "SELECT u.user_realname AS name, p.name AS position, d.dept_name AS dept "
                            + "FROM aoa_user u LEFT JOIN aoa_position p ON p.position_id=u.position_id "
                            + "LEFT JOIN aoa_dept d ON d.dept_id=u.dept_id WHERE u.user_id=?", userId);
        } catch (Exception e) {
            return content;
        }
        String name = text(sender.get("name"));
        String position = text(sender.get("position"));
        String dept = text(sender.get("dept"));
        String filled = content;
        for (String token : List.of("您的姓名", "你的姓名", "姓名", "Your Name")) {
            filled = filled.replace("[" + token + "]", name).replace("{{" + token + "}}", name);
        }
        for (String token : List.of("您的职位", "你的职位", "职位", "Your Title", "Position")) {
            filled = filled.replace("[" + token + "]", position).replace("{{" + token + "}}", position);
        }
        for (String token : List.of("您的部门", "你的部门", "部门", "Your Department", "Department")) {
            filled = filled.replace("[" + token + "]", dept).replace("{{" + token + "}}", dept);
        }
        return filled;
    }

    /** 把任意值转成去首尾空格的字符串；null 变成空串（查库字段可能为 null，替换落款时不能拼出 "null" 字样）。 */
    private static String text(Object value) { return value == null ? "" : String.valueOf(value).trim(); }

    /** 按幂等键反查投递状态：崩溃重启后靠它判断到底发没发（绝不盲目重发） */
    public Map<String, Object> deliveryStatus(Long userId, Long runId) {
        return client.scheduledMailStatus(userId, key(runId));
    }

    /** 投递幂等键：格式受邮件服务白名单约束（ai-scheduled-run-{数字}），不可随意改动 */
    private String key(Long runId) { return "ai-scheduled-run-" + runId; }

    /** 组装邮件请求公共字段（校验与投递共用，保证两处口径一致） */
    private Map<String, Object> mailRequest(AiTaskOptions options) {
        Map<String, Object> request = new LinkedHashMap<>();
        // 以下 5 个键是邮件服务约定的请求字段：动作、发件账号、收件人列表、主题、是否已授权自动发送
        request.put("action", options.deliveryAction());
        request.put("accountId", options.mailAccountId());
        request.put("recipients", options.mailTo());
        request.put("subject", options.mailSubject());
        request.put("authorized", options.sendAuthorized());
        return request;
    }
}
