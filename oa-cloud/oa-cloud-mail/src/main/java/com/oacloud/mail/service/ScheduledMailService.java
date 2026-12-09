package com.oacloud.mail.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.security.PermissionGuard;
import com.oacloud.mail.controller.ScheduledMailController.Request;
import com.oacloud.mail.entity.Inmaillist;
import com.oacloud.mail.entity.Mailnumber;
import com.oacloud.mail.entity.User;
import com.oacloud.mail.mapper.ContentMapper;
import com.oacloud.mail.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.HtmlUtils;
import org.springframework.util.StringUtils;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 定时/AI 邮件投递服务：校验权限与账号 → 立即投递（发信或存草稿）→ requestKey 幂等与状态查询。
 *
 * <p>这是 AI 定时任务与 AI 对话里"发邮件"动作的落地点。三条核心约束：
 * ① 幂等：同一个 requestKey 重复调用只会返回首次结果，且内容不同则直接报错；
 * ② 站内优先：收件人是本公司员工时写站内信，只有外部收件人才走 SMTP；
 * ③ 事务后发送：SMTP 在事务提交后异步触发，避免"库回滚了但信已发出"。</p>
 */
// @Service：注册为业务 Bean；@RequiredArgsConstructor：为 final 字段生成构造器注入
@Service
@RequiredArgsConstructor
public class ScheduledMailService {
    /** JdbcTemplate：收件人姓名等跨表查询 */
    private final JdbcTemplate jdbc;
    /** 权限守卫（ai:chat / ai:draft + 账号可用性） */
    private final PermissionGuard permissions;
    /** 邮箱账号服务 */
    private final MailnumberService accounts;
    /** 站内信写服务 */
    private final InmaillistService mailService;
    /** 外部 SMTP 外发服务 */
    private final SmtpSendService smtp;
    /** 用户 Mapper */
    private final UserMapper users;
    /** 邮件内容 Mapper */
    private final ContentMapper contents;
    /** Jackson：投递结果序列化 */
    private final ObjectMapper mapper;

    /** 统一前置校验：AI 能力 + 草稿能力 + 账号未停用，三者缺一不可。 */
    private void requireUser(Long userId) {
        permissions.require(userId, "ai:chat");
        permissions.require(userId, "ai:draft");
        // mail:sent is a menu code, not an aoa_permission business capability.
        if (!permissions.isAccountActive(userId)) throw new BusinessException("账号不可用");
    }

    /** 当前用户可用的发件账号列表：附带是否已配置 SMTP，前端据此提示"能否发外部邮件"。 */
    public List<Map<String, Object>> accounts(Long userId) {
        requireUser(userId);
        List<Map<String, Object>> result = new ArrayList<>();
        for (var raw : accounts.getAccountsByUser(userId)) {
            Long id = Long.valueOf(String.valueOf(raw.get("mailNumberId")));
            // 逐个回查账号详情，找不到的直接跳过（可能已被删除）
            var account = accounts.findAccountById(userId, id).orElse(null);
            if (account == null) continue;
            result.add(Map.of("id", id, "address", account.getMailNumberAccount(),
                    "description", Objects.toString(account.getMailNumberDes(), ""),
                    "external", Integer.valueOf(1).equals(account.getExternal()), "smtpReady", smtpReady(account)));
        }
        return result;
    }

    /**
     * 收件人联想：按邮箱前缀搜索在职员工的 company_email。
     * 空前缀直接返回空，避免用户一打开下拉就把全公司邮箱拉出来。
     */
    public List<Map<String, Object>> recipients(Long userId, String prefix) {
        requireUser(userId);
        String query = prefix == null ? "" : prefix.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return List.of();
        if (query.length() > 254 || query.chars().anyMatch(Character::isISOControl))
            throw new BusinessException("邮箱搜索前缀不合法，最多254个字符");
        // Treat SQL wildcard characters as literal mailbox characters.
        // 把 % 和 _ 转义成字面量，防止用户输入 % 就匹配出全部邮箱
        String pattern = query.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        // 只取在职、且在有效期内（valid_from/valid_until）的账号，按邮箱去重取一个姓名
        return jdbc.query("SELECT LOWER(TRIM(company_email)) AS address, "
                        + "COALESCE(MIN(NULLIF(TRIM(user_realname),'')), MIN(user_name), '') AS name "
                        + "FROM aoa_user WHERE company_email IS NOT NULL AND TRIM(company_email) != '' "
                        + "AND user_isoffice=1 AND UPPER(account_status)='ACTIVE' "
                        + "AND (valid_from IS NULL OR valid_from <= CURRENT_DATE) "
                        + "AND (valid_until IS NULL OR valid_until >= CURRENT_DATE) "
                        + "AND LOWER(TRIM(company_email)) LIKE ? ESCAPE '!' "
                        + "GROUP BY LOWER(TRIM(company_email)) ORDER BY address LIMIT 50",
                (rs, rowNum) -> Map.<String, Object>of("address", rs.getString("address"), "name", rs.getString("name")), pattern);
    }

    /** 只做校验不投递：供 AI 侧在生成草稿前先确认账号/收件人可用。 */
    public void validate(Long userId, Request request) { validated(userId, request); }

    /**
     * 校验并解析投递计划（内部/外部收件人分组）。
     * 返回 Plan 而不是直接投递，是为了让 deliver 和 validate 共用同一套规则。
     */
    private Plan validated(Long userId, Request request) {
        requireUser(userId);
        if (!Set.of("SEND", "DRAFT").contains(request.action())) throw new BusinessException("不支持的邮件操作");
        // 主题做长度和换行符校验，防止通过换行注入额外邮件头
        if (!StringUtils.hasText(request.subject()) || request.subject().length() > 150
                || request.subject().contains("\r") || request.subject().contains("\n")) throw new BusinessException("邮件主题不合法");
        // 账号必须属于当前用户，防止拿别人的账号发信
        Mailnumber account = accounts.findAccountById(userId, request.accountId())
                .orElseThrow(() -> new BusinessException("发件账号不存在或不属于当前用户"));
        if (!smtp.isValidEmail(account.getMailNumberAccount())) throw new BusinessException("发件账号地址不合法");
        List<String> targets = request.recipients() == null ? List.of()
                : request.recipients().stream().map(String::trim).map(s -> s.toLowerCase(Locale.ROOT)).distinct().toList();
        if (targets.size() > 20 || targets.stream().anyMatch(s -> !smtp.isValidEmail(s))) throw new BusinessException("收件邮箱格式不正确，最多20个");
        boolean send = "SEND".equals(request.action());
        // 自动发送是无人值守动作，必须显式授权且至少有一个收件人
        if (send && (!Boolean.TRUE.equals(request.authorized()) || targets.isEmpty()))
            throw new BusinessException("自动发信需明确授权并指定收件人");
        Map<Long, String> internal = new LinkedHashMap<>();
        List<String> external = new ArrayList<>();
        // 只有真正发送时才需要区分内外部；草稿不需要投递，跳过查询
        if (send) for (String address : targets) {
            // 公司邮箱和个人邮箱都参与匹配，命中即视为内部员工
            List<User> matches = users.selectList(new QueryWrapper<User>().and(q -> q.eq("company_email", address).or().eq("personal_mail", address)));
            // 一个地址匹配到多个账号说明通讯录有脏数据，宁可报错也不乱发
            if (matches.size() > 1) throw new BusinessException("收件邮箱匹配多个账号，请先修正通讯录");
            if (matches.isEmpty()) external.add(address);
            else internal.put(matches.get(0).getUserId(), address);
        }
        // 有外部收件人就必须有可用 SMTP，否则发送必然失败，提前拦住
        if (!external.isEmpty() && !smtpReady(account)) throw new BusinessException("外部收件人需要已配置SMTP服务器、端口和授权码的发件账号");
        return new Plan(account, targets, internal, external);
    }

    /**
     * 立即投递：幂等校验 → 校验计划 → 写站内信 → 记录投递状态 → 事务提交后异步外发。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> deliver(Long userId, Request request) {
        requireUser(userId);
        // requestKey 必须是三种已知前缀之一（定时任务/对话动作/组合动作），且正文不能空
        if (request.requestKey() == null || !request.requestKey().matches("ai-scheduled-run-[0-9]+|ai-chat-action-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}|ai-combo-[0-9]+-[0-9]+")
                || !StringUtils.hasText(request.content())) throw new BusinessException("缺少执行编号或邮件正文");
        // The owner row serializes duplicate HTTP requests before any side effect is committed.
        // 对用户行加锁：把同一用户的并发投递串行化，避免两次请求同时越过幂等检查
        jdbc.queryForList("SELECT user_id FROM aoa_user WHERE user_id=? FOR UPDATE", userId);
        String hash = fingerprint(request);
        var existing = jdbc.queryForList("SELECT request_hash FROM aoa_mail_scheduled_delivery WHERE user_id=? AND request_key=?", userId, request.requestKey());
        if (!existing.isEmpty()) {
            // 同一个 key 但内容变了：说明调用方逻辑有问题，直接拒绝而不是覆盖
            if (!hash.equals(existing.get(0).get("request_hash"))) throw new BusinessException("同一执行编号不能修改邮件内容或收件人");
            // 完全相同的重试：返回首次结果，不重复发送
            return status(userId, request.requestKey());
        }
        Plan plan = validated(userId, request);
        boolean draft = "DRAFT".equals(request.action());
        // 正文做 HTML 转义并把换行转成 <br>，防止邮件内容里的标签被执行
        String html = "<div>" + HtmlUtils.htmlEscape(request.content()).replace("\n", "<br>") + "</div>";
        Inmaillist mail = new Inmaillist();
        mail.setInMailPushUserId(userId);
        mail.setMailnumberId(request.accountId());
        mail.setFromEmail(plan.account().getMailNumberAccount());
        mail.setInMailTitle(request.subject().trim());
        mail.setInMailContent(html);
        mail.setToList(plan.targets());
        mail.setStatusKey(draft ? "DRAFT" : "SENT");
        // 站内信先落库；内部收件人在这里就完成投递
        Long mailId = mailService.sendMail(mail, draft ? Map.of() : plan.internal());
        if (mailId == null) throw new BusinessException("邮件保存失败");
        // 三种最终状态：草稿 / 纯内部（已送达）/ 含外部（待 SMTP 回执）
        String state = draft ? "DRAFT" : plan.external().isEmpty() ? "SENT" : "PENDING";
        jdbc.update("INSERT INTO aoa_mail_scheduled_delivery(user_id,request_key,request_hash,mail_id,delivery_state,create_time) VALUES (?,?,?,?,?,NOW())",
                userId, request.requestKey(), hash, mailId, state);
        if (!draft && !plan.external().isEmpty()) {
            // 注册事务同步回调：只有事务真正提交后才发外部邮件，回滚则一封信都不会发出去
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() {
                    smtp.sendScheduledAsync(mailId, plan.account(), plan.external(), request.subject(), html);
                }
            });
        }
        return Map.of("mailId", mailId, "status", state, "requestKey", request.requestKey());
    }

    /**
     * 查询投递状态。PENDING 时会尝试从邮件内容里读 SMTP 回执，
     * 超过 20 分钟还没回执则判为 UNKNOWN（不假装成功）。
     */
    public Map<String, Object> status(Long userId, String key) {
        requireUser(userId);
        var rows = jdbc.queryForList("SELECT mail_id,delivery_state,create_time FROM aoa_mail_scheduled_delivery WHERE user_id=? AND request_key=?", userId, key);
        if (rows.isEmpty()) return Map.of("status", "NOT_FOUND", "requestKey", key);
        var row = rows.get(0);
        Long mailId = ((Number) row.get("mail_id")).longValue();
        String state = String.valueOf(row.get("delivery_state"));
        if ("PENDING".equals(state)) {
            // 外部投递结果由 SMTP 服务异步写回 content.extra.externalSent
            var content = contents.selectById(mailId);
            Object receipt = content == null || content.getExtra() == null ? null : content.getExtra().get("externalSent");
            if (receipt instanceof Map<?, ?> result) {
                int failed = result.get("failed") instanceof Number count ? count.intValue() : -1;
                int success = result.get("success") instanceof Number count ? count.intValue() : -1;
                // 全成功=SENT，部分成功=PARTIAL，全失败=UNKNOWN
                state = failed == 0 && success > 0 ? "SENT" : failed > 0 && success > 0 ? "PARTIAL" : "UNKNOWN";
            } else {
                Object created = row.get("create_time");
                LocalDateTime time = created instanceof java.sql.Timestamp stamp ? stamp.toLocalDateTime() : (LocalDateTime) created;
                // 20 分钟还没回执，视为状态不可知，避免前端一直转圈
                if (time.isBefore(LocalDateTime.now().minusMinutes(20))) state = "UNKNOWN";
            }
            // 状态一旦从 PENDING 变化就落库，避免每次都重复推算
            if (!"PENDING".equals(state)) jdbc.update("UPDATE aoa_mail_scheduled_delivery SET delivery_state=? WHERE user_id=? AND request_key=? AND delivery_state='PENDING'", state, userId, key);
        }
        return Map.of("mailId", mailId, "status", state, "requestKey", key);
    }

    /**
     * 请求指纹：把关键字段序列化后算 SHA-256。
     * 用途是区分"同一请求的重试"和"同一 key 但内容被改"。
     */
    private String fingerprint(Request request) {
        try {
            byte[] bytes = mapper.writeValueAsBytes(List.of(request.accountId(), request.action(), request.subject(),
                    request.recipients() == null ? List.of() : request.recipients(), Boolean.TRUE.equals(request.authorized()), request.content()));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) { throw new BusinessException("邮件执行数据不合法"); }
    }

    /** 账号是否具备外发能力：外发标记 + SMTP 地址 + 端口 + 密码四项齐全。 */
    private boolean smtpReady(Mailnumber account) {
        return Integer.valueOf(1).equals(account.getExternal()) && StringUtils.hasText(account.getSmtpHost())
                && account.getSmtpPort() != null && account.getSmtpPort() > 0 && StringUtils.hasText(account.getMailNumberPwd());
    }

    /** 投递计划：账号 + 全部收件人 + 内部收件人（userId→邮箱）+ 外部收件人邮箱。 */
    private record Plan(Mailnumber account, List<String> targets, Map<Long, String> internal, List<String> external) { }
}