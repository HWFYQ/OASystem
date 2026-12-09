package com.oacloud.mail.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.oacloud.common.result.PageResult;
import com.oacloud.common.result.R;
import com.oacloud.mail.entity.Content;
import com.oacloud.mail.entity.Inmaillist;
import com.oacloud.mail.entity.Mailnumber;
import com.oacloud.mail.entity.Rel;
import com.oacloud.mail.entity.User;
import com.oacloud.mail.service.InmaillistService;
import com.oacloud.mail.service.MailnumberService;
import com.oacloud.mail.service.MailreciverService;
import com.oacloud.mail.service.MailReceiveService;
import com.oacloud.mail.service.MailViewService;
import com.oacloud.mail.service.ReceiveResult;
import com.oacloud.mail.service.SmtpSendService;
import com.oacloud.mail.mapper.RelMapper;
import com.oacloud.mail.mapper.UserMapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 邮件管理 Controller - 适配新精简表
 * 路径保持 /api/mail 不变
 */
// @Tag：Swagger 接口分组标签
@Tag(name = "邮件管理", description = "收件箱、发件箱、星标、已删除、发送邮件、删除")
// @RestController：返回 JSON；@RequestMapping 支持两个前缀（兼容旧路径 /api/mail/mail）
@RestController
@RequestMapping({"/api/mail", "/api/mail/mail"})
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
// @Validated：开启方法级参数校验
@Validated
public class MailController {

    /** 站内邮件主体业务（落 aoa_content） */
    private final InmaillistService inmaillistService;
    /** 收件关系业务（已读/星标/删除标记） */
    private final MailreciverService mailreciverService;
    /** 邮箱账号业务 */
    private final MailnumberService mailnumberService;
    /** 邮件视图服务（各文件夹列表/统计的组装） */
    private final MailViewService mailViewService;
    /** 外部 SMTP 真实外发服务 */
    private final SmtpSendService smtpSendService;
    /** 外部 IMAP 收信服务 */
    private final MailReceiveService mailReceiveService;
    /** 通用关系表 Mapper（MAIL_RECIVER 收件关系） */
    private final RelMapper relMapper;
    /** 用户 Mapper（收件人解析） */
    private final UserMapper userMapper;

    // ======== 邮件基本 CRUD ========

    @Operation(summary = "根据ID获取邮件详情")
    @GetMapping("/{id}")
    public R<Map<String, Object>> getById(@PathVariable Long id, @RequestParam(required = false) Long userId) {
        // 收件人、附件、已读/星标/草稿等业务判断全部由后端组装，前端只渲染
        Map<String, Object> detail = mailViewService.getDetail(id, userId);
        if (detail == null) {
            return R.fail("邮件不存在");
        }
        return R.ok(detail);
    }

    @Operation(summary = "更新邮件")
    @PutMapping
    public R<Void> update(@RequestBody Inmaillist mail) {
        Content c = inmaillistService.getById(mail.getInMailId());
        if (c == null) return R.fail("邮件不存在");
        if (mail.getInMailTitle() != null) c.setTitle(mail.getInMailTitle());
        if (mail.getInMailContent() != null) c.setContent(mail.getInMailContent());
        if (mail.getInMailPushUserId() != null) c.setUserId(mail.getInMailPushUserId());
        if (mail.getInMailStatus() != null) c.setStatusKey(String.valueOf(mail.getInMailStatus()));
        if (mail.getMailtype() != null) c.setTypeKey(String.valueOf(mail.getMailtype()));
        Map<String, Object> extra = c.getExtra() != null ? new HashMap<>(c.getExtra()) : new HashMap<>();
        if (mail.getMailnumberId() != null) extra.put("mailnumberId", mail.getMailnumberId());
        if (mail.getInMailUrl() != null) extra.put("inMailUrl", mail.getInMailUrl());
        if (mail.getInMailFileId() != null) extra.put("inMailFileId", mail.getInMailFileId());
        if (mail.getMailMessageId() != null) extra.put("mailMessageId", mail.getMailMessageId());
        if (mail.getInMailPushState() != null) extra.put("pushState", mail.getInMailPushState());
        c.setExtra(extra);
        c.setUpdateTime(java.time.LocalDateTime.now());
        return inmaillistService.updateById(c) ? R.ok() : R.fail("更新邮件失败");
    }

    // ======== 视图 ========

    @Operation(summary = "收件箱")
    @GetMapping("/inbox")
    public R<PageResult<Map<String, Object>>> inbox(@RequestParam(defaultValue = "1") Long current,
                                                    @RequestParam(defaultValue = "10") Long size,
                                                    @RequestParam Long userId,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(required = false) String filter,
                                                    @RequestParam(required = false) String accountEmail) {
        IPage<Map<String, Object>> page = mailViewService.listMails(current, size, userId, "inbox", keyword, filter, null, accountEmail);
        return R.ok(PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize()));
    }

    @Operation(summary = "发件箱")
    @GetMapping("/sent")
    public R<PageResult<Map<String, Object>>> sent(@RequestParam(defaultValue = "1") Long current,
                                                   @RequestParam(defaultValue = "10") Long size,
                                                   @RequestParam Long userId,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) String filter,
                                                   @RequestParam(required = false) String sendStatus,
                                                   @RequestParam(required = false) String accountEmail) {
        IPage<Map<String, Object>> page = mailViewService.listMails(current, size, userId, "sent", keyword, filter, sendStatus, accountEmail);
        return R.ok(PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize()));
    }

    @Operation(summary = "星标邮件")
    @GetMapping("/starred")
    public R<PageResult<Map<String, Object>>> starred(@RequestParam(defaultValue = "1") Long current,
                                                      @RequestParam(defaultValue = "10") Long size,
                                                      @RequestParam Long userId,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(required = false) String filter,
                                                      @RequestParam(required = false) String accountEmail) {
        IPage<Map<String, Object>> page = mailViewService.listMails(current, size, userId, "starred", keyword, filter, null, accountEmail);
        return R.ok(PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize()));
    }

    @Operation(summary = "已删除/回收站")
    @GetMapping("/deleted")
    public R<PageResult<Map<String, Object>>> deleted(@RequestParam(defaultValue = "1") Long current,
                                                      @RequestParam(defaultValue = "10") Long size,
                                                      @RequestParam Long userId,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(required = false) String filter,
                                                      @RequestParam(required = false) String accountEmail) {
        IPage<Map<String, Object>> page = mailViewService.listMails(current, size, userId, "deleted", keyword, filter, null, accountEmail);
        return R.ok(PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize()));
    }

    @Operation(summary = "草稿箱")
    @GetMapping("/draft")
    public R<PageResult<Map<String, Object>>> draft(@RequestParam(defaultValue = "1") Long current,
                                                    @RequestParam(defaultValue = "10") Long size,
                                                    @RequestParam Long userId,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(required = false) String filter,
                                                    @RequestParam(required = false) String sendStatus,
                                                    @RequestParam(required = false) String accountEmail) {
        IPage<Map<String, Object>> page = mailViewService.listMails(current, size, userId, "draft", keyword, filter, sendStatus, accountEmail);
        return R.ok(PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize()));
    }

    // ======== 动作 ========

    @Operation(summary = "邮件统计（各文件夹数量 + 近7天收发趋势，后端计算）")
    @GetMapping("/stats")
    public R<Map<String, Object>> stats(@RequestParam(required = false) Long userId,
                                        @RequestParam(required = false) String accountEmail) {
        return R.ok(mailViewService.getStats(userId, accountEmail));
    }

    @Operation(summary = "发送邮件")
    @PostMapping("/send")
    public R<Void> send(@RequestBody Map<String, Object> params) {
        Inmaillist mail = new Inmaillist();
        mail.setInMailTitle((String) params.get("inMailTitle"));
        mail.setInMailContent((String) params.get("inMailContent"));
        mail.setInMailPushUserId(params.get("inMailPushUserId") != null ? Long.valueOf(params.get("inMailPushUserId").toString()) : null);
        mail.setInMailStatus(toLongOrNull(params.get("inMailStatus")));
        mail.setMailnumberId(params.get("mailnumberId") != null ? Long.valueOf(params.get("mailnumberId").toString()) : null);
        mail.setFromEmail((String) params.get("fromEmail"));
        mail.setInMailUrl((String) params.get("inMailUrl"));
        mail.setInMailFileId(params.get("inMailFileId") != null ? Long.valueOf(params.get("inMailFileId").toString()) : null);
        mail.setMailtype(params.get("mailtype") != null ? Long.valueOf(params.get("mailtype").toString()) : null);
        mail.setMailMessageId((String) params.get("mailMessageId"));
        if (params.get("inMailPushState") != null) mail.setInMailPushState(Long.valueOf(params.get("inMailPushState").toString()));

        // 草稿判定由后端完成：statusKey=DRAFT / pushState=0 都视为草稿，草稿允许没有收件人
        boolean draft = isDraftParam(params.get("inMailStatus")) || isDraftParam(params.get("inMailPushState"));
        mail.setStatusKey(draft ? "DRAFT" : (mail.getInMailStatus() != null ? String.valueOf(mail.getInMailStatus()) : "SENT"));
        mail.setToList(toStrList(params.get("toList")));
        mail.setCcList(toStrList(params.get("ccList")));

        // ===== 双轨分流 =====
        // 命中系统用户的收件人 → 站内信（aoa_content + aoa_rel，承担收件箱/未读/星标）
        // 命中不了但格式合法的邮箱 → 当前选中账号的 SMTP 真实外发（异步串行，带频控）
        List<String> rawToList = toStrList(params.get("reciverIds"));
        if (rawToList.isEmpty()) {
            rawToList = mail.getToList();
        }
        List<String> rawCcList = mail.getCcList();

        Map<Long, String> internalTargets = new LinkedHashMap<>();
        List<String> externalTo = new ArrayList<>();
        List<String> externalCc = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        splitRecipients(rawToList, internalTargets, externalTo, unknown);
        splitRecipients(rawCcList, internalTargets, externalCc, unknown);

        List<String> externalAll = new ArrayList<>(externalTo);
        externalAll.addAll(externalCc);

        // 草稿不校验收件人、不触发外发
        if (!draft) {
            if (!unknown.isEmpty()) {
                return R.fail("以下收件人既不是系统用户也不是合法邮箱：" + String.join("、", unknown));
            }
            if (internalTargets.isEmpty() && externalAll.isEmpty()) {
                return R.fail("未找到可接收邮件的内部用户，请选择系统中的用户邮箱");
            }
        }

        // 根据选中的邮箱账号决定外发通道
        Long mailnumberId = mail.getMailnumberId();
        Mailnumber account = null;
        if (mailnumberId != null) {
            account = mailnumberService.findAccountById(mail.getInMailPushUserId(), mailnumberId).orElse(null);
        }

        // 草稿不校验 SMTP；非草稿且存在外部邮箱时，必须选中外部 SMTP 账号
        if (!draft && !externalAll.isEmpty()) {
            if (account == null || account.getExternal() == null || account.getExternal() != 1) {
                return R.fail("收件人包含外部邮箱（" + String.join("、", externalAll)
                        + "），请先在「邮箱账号」中选择或绑定一个外部 SMTP 账号");
            }
            if (!StringUtils.hasText(account.getSmtpHost()) || account.getSmtpPort() == null) {
                return R.fail("当前账号未配置 SMTP 服务器/端口，请编辑账号补充 SMTP 信息");
            }
            if (!StringUtils.hasText(account.getMailNumberPwd())) {
                return R.fail("当前账号未填写 SMTP 授权码/密码，无法外发");
            }
        }

        Long mailId = inmaillistService.sendMail(mail, draft ? Map.of() : internalTargets);
        if (mailId == null) {
            return R.fail("发送邮件失败");
        }

        if (!draft && !externalAll.isEmpty()) {
            smtpSendService.sendAsync(mailId, account, dedup(externalAll), mail.getInMailTitle(), mail.getInMailContent());
        }
        return R.ok();
    }

    /**
     * 收件人分流：能匹配到系统用户的进站内信，其余合法邮箱进 SMTP 外发，
     * 两者都不是的记为无法识别，由调用方决定是否报错。
     *
     * @param internalTargets 收集「用户ID -> 投递到该用户的邮箱地址」，用于按邮箱账号隔离视图
     */
    private void splitRecipients(List<String> rawList, Map<Long, String> internalTargets,
                                 List<String> external, List<String> unknown) {
        for (String raw : rawList) {
            String address = normalizeAddress(raw);
            if (address.isEmpty()) {
                continue;
            }
            RecipientMatch match = resolveRecipient(address);
            if (match != null) {
                internalTargets.putIfAbsent(match.userId, match.email);
            } else if (smtpSendService.isValidEmail(address)) {
                external.add(address);
            } else {
                unknown.add(address);
            }
        }
    }

    /** 收件人匹配结果：用户 ID + 该地址对应投递到用户的哪个邮箱 */
    private static class RecipientMatch {
        final Long userId;
        final String email;

        RecipientMatch(Long userId, String email) {
            this.userId = userId;
            this.email = email;
        }
    }

    /** 去掉 "张三 <a@b.com>" 这类展示格式，只保留邮箱地址。 */
    private String normalizeAddress(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        int left = value.lastIndexOf('<');
        int right = value.lastIndexOf('>');
        if (left >= 0 && right > left) {
            value = value.substring(left + 1, right).trim();
        }
        return value;
    }

    private List<String> dedup(List<String> list) {
        return new ArrayList<>(new LinkedHashSet<>(list));
    }

    private Long toLongOrNull(Object value) {
        if (value == null) return null;
        String text = String.valueOf(value).trim();
        return text.matches("\\d+") ? Long.valueOf(text) : null;
    }

    private boolean isDraftParam(Object value) {
        if (value == null) return false;
        String text = String.valueOf(value).trim();
        return "DRAFT".equalsIgnoreCase(text) || "0".equals(text);
    }

    private List<String> toStrList(Object value) {
        if (!(value instanceof Collection<?> values)) return Collections.emptyList();
        List<String> list = new ArrayList<>();
        for (Object v : values) {
            if (v != null && String.valueOf(v).trim().length() > 0) list.add(String.valueOf(v).trim());
        }
        return list;
    }

    /**
     * 解析收件人：返回用户 ID 以及该地址对应投递到这个用户的哪个邮箱。
     * 依次按「公司邮箱 / 登录名 / 个人邮箱」匹配，命中哪个邮箱就以哪个邮箱作为投递地址，
     * 这样收件箱可以按邮箱账号分别展示。
     * 匹配不到返回 null，交由 splitRecipients 判定是否走 SMTP 外发。
     * 同时兼容旧版直接提交数字 ID 的调用方（如工资条 Feign 调用）。
     */
    private RecipientMatch resolveRecipient(Object recipient) {
        if (recipient == null) {
            return null;
        }
        if (recipient instanceof Number number) {
            return matchByUserId(number.longValue());
        }
        String identifier = String.valueOf(recipient).trim();
        if (identifier.isEmpty()) {
            return null;
        }
        if (identifier.matches("\\d+")) {
            return matchByUserId(Long.valueOf(identifier));
        }
        int leftBracket = identifier.lastIndexOf('<');
        int rightBracket = identifier.lastIndexOf('>');
        if (leftBracket >= 0 && rightBracket > leftBracket) {
            identifier = identifier.substring(leftBracket + 1, rightBracket).trim();
        }
        // 用列表取第一条，避免同邮箱存在多条用户记录时 selectOne 抛 TooManyResultsException
        List<User> byCompany = userMapper.selectList(new QueryWrapper<User>()
                .eq("company_email", identifier).last("LIMIT 1"));
        if (!byCompany.isEmpty()) {
            return new RecipientMatch(byCompany.get(0).getUserId(), byCompany.get(0).getCompanyEmail());
        }
        List<User> byName = userMapper.selectList(new QueryWrapper<User>()
                .eq("user_name", identifier).last("LIMIT 1"));
        if (!byName.isEmpty()) {
            return new RecipientMatch(byName.get(0).getUserId(), byName.get(0).getCompanyEmail());
        }
        List<User> byPersonal = userMapper.selectList(new QueryWrapper<User>()
                .eq("personal_mail", identifier).last("LIMIT 1"));
        if (!byPersonal.isEmpty()) {
            return new RecipientMatch(byPersonal.get(0).getUserId(), byPersonal.get(0).getPersonalMail());
        }
        return null;
    }

    /** 按用户 ID 匹配（旧调用方），默认投递到公司邮箱 */
    private RecipientMatch matchByUserId(Long userId) {
        if (userId == null) return null;
        User u = userMapper.selectById(userId);
        if (u == null) return null;
        return new RecipientMatch(userId, u.getCompanyEmail());
    }

    @Operation(summary = "删除邮件")
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id, @RequestParam Long userId) {
        return inmaillistService.deleteMail(id, userId) ? R.ok() : R.fail("删除邮件失败");
    }

    @Operation(summary = "标记已读")
    @PutMapping("/reciver/{pkId}/read")
    public R<Void> markAsRead(@PathVariable Long pkId) {
        return mailreciverService.markAsRead(pkId) ? R.ok() : R.fail("标记已读失败");
    }

    @Operation(summary = "星标/取消星标")
    @PutMapping("/reciver/{pkId}/star")
    public R<Void> toggleStar(@PathVariable Long pkId, @RequestParam Boolean starred) {
        return mailreciverService.toggleStar(pkId, starred) ? R.ok() : R.fail("星标设置失败");
    }

    @Operation(summary = "从回收站彻底删除邮件（删除当前用户与该邮件的关系）")
    @DeleteMapping("/{id}/permanent")
    public R<Void> permanentDelete(@PathVariable Long id, @RequestParam Long userId) {
        return inmaillistService.permanentDelete(id, userId) ? R.ok() : R.fail("删除失败");
    }

    @Operation(summary = "批量彻底删除邮件")
    @PostMapping("/batch-permanent-delete")
    public R<Void> batchPermanentDelete(@RequestBody Map<String, Object> params) {
        List<?> ids = params.get("ids") instanceof List ? (List<?>) params.get("ids") : null;
        Object userIdObj = params.get("userId");
        Long userId = userIdObj instanceof Number ? ((Number) userIdObj).longValue() : null;
        if (ids == null || ids.isEmpty()) return R.fail("请选择邮件");
        if (userId == null) return R.fail("缺少用户ID");
        for (Object id : ids) {
            inmaillistService.permanentDelete(Long.valueOf(id.toString()), userId);
        }
        return R.ok();
    }

    @Operation(summary = "收件人永久删除（单条关系）")
    @DeleteMapping("/reciver/{pkId}")
    public R<Void> permanentDeleteReciver(@PathVariable Long pkId) {
        return mailreciverService.permanentDelete(pkId) ? R.ok() : R.fail("删除失败");
    }

    // ======== 前端 API 路径/方法 兼容层（POST + reciver vs recivers 多拼写兜底）========
    @Operation(summary = "[兼容]标记已读 - POST /reciver/${pkId}/read 及复数拼写")
    @PostMapping({"/reciver/{pkId}/read", "/recivers/{pkId}/read"})
    public R<Void> markAsReadCompat(@PathVariable Long pkId) { return markAsRead(pkId); }

    @Operation(summary = "[兼容]星标切换 - POST /mail/star?pkId&starred")
    @PostMapping("/star")
    public R<Void> toggleStarByQuery(@RequestParam Long pkId, @RequestParam(required = false) Boolean starred) {
        return mailreciverService.toggleStar(pkId, Boolean.TRUE.equals(starred)) ? R.ok() : R.fail("星标设置失败");
    }

    @Operation(summary = "[兼容]通用分页（folder=draft/starred/deleted）")
    @GetMapping("/page")
    public R<PageResult<Map<String, Object>>> page(@RequestParam(defaultValue = "1") Long current,
                                                    @RequestParam(defaultValue = "10") Long size,
                                                    @RequestParam(required = false) Long userId,
                                                    @RequestParam(required = false) String type,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(required = false) String filter,
                                                    @RequestParam(required = false) String sendStatus,
                                                    @RequestParam(required = false) String accountEmail) {
        if (userId == null) userId = -1L;
        // 文件夹归属、筛选、排序、分页全部由后端处理
        IPage<Map<String, Object>> page = mailViewService.listMails(current, size, userId, type, keyword, filter, sendStatus, accountEmail);
        return R.ok(PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize()));
    }

    @Operation(summary = "[兼容]邮箱账号列表 /mail/account/list")
    @GetMapping("/account/list")
    public R<List<Map<String, Object>>> accountList(@RequestParam(required = false) Long userId) {
        return R.ok(mailnumberService.getAccountsByUser(userId == null ? -1L : userId));
    }

    // ======== 邮箱账号管理 ========

    @Operation(summary = "获取用户邮箱账号列表")
    @GetMapping("/accounts")
    public R<List<Map<String, Object>>> getAccounts(@RequestParam Long userId) {
        return R.ok(mailnumberService.getAccountsByUser(userId));
    }

    @Operation(summary = "新增邮箱账号")
    @PostMapping("/account")
    public R<Void> addAccount(@RequestBody Mailnumber mailnumber) {
        return mailnumberService.save(mailnumber) ? R.ok() : R.fail("新增邮箱账号失败");
    }

    @Operation(summary = "更新邮箱账号")
    @PutMapping("/account")
    public R<Void> updateAccount(@RequestBody Mailnumber mailnumber) {
        return mailnumberService.updateById(mailnumber) ? R.ok() : R.fail("更新邮箱账号失败");
    }

    @Operation(summary = "删除邮箱账号")
    @DeleteMapping("/account/{id}")
    public R<Void> deleteAccount(@PathVariable Long id) {
        return mailnumberService.removeById(id) ? R.ok() : R.fail("删除邮箱账号失败");
    }

    @Operation(summary = "设置默认账号")
    @PutMapping("/account/{id}/default")
    public R<Void> setDefault(@PathVariable Long id, @RequestParam Long userId) {
        return mailnumberService.setDefault(id, userId) ? R.ok() : R.fail("设置默认邮箱账号失败");
    }

    @Operation(summary = "测试邮箱账号 SMTP 连接")
    @PostMapping("/account/{id}/test")
    public R<String> testAccount(@PathVariable Long id, @RequestParam Long userId) {
        Optional<Mailnumber> account = mailnumberService.findAccountById(userId, id);
        if (account.isEmpty()) {
            return R.fail("账号不存在");
        }
        if (account.get().getExternal() == null || account.get().getExternal() != 1) {
            return R.fail("该账号不是外部 SMTP 账号");
        }
        return smtpSendService.testConnection(account.get())
                ? R.ok("SMTP 连接成功")
                : R.fail("SMTP 连接失败，请检查授权码、host/port 或网络/防火墙");
    }

    @Operation(summary = "测试邮箱账号 IMAP 收信连接")
    @PostMapping("/account/{id}/testReceive")
    public R<String> testReceive(@PathVariable Long id, @RequestParam Long userId) {
        Optional<Mailnumber> account = mailnumberService.findAccountById(userId, id);
        if (account.isEmpty()) {
            return R.fail("账号不存在");
        }
        return mailReceiveService.testConnection(account.get())
                ? R.ok("IMAP 连接成功")
                : R.fail("IMAP 连接失败，请检查 IMAP 服务器/端口/授权码，并确认邮箱已开启 IMAP 服务");
    }

    @Operation(summary = "手动收取外部邮件（IMAP 拉取进收件箱）")
    @PostMapping("/receive/pull")
    public R<ReceiveResult> pullMail(@RequestParam Long userId, @RequestParam Long accountId) {
        ReceiveResult result = mailReceiveService.receive(userId, accountId);
        return result.isSuccess() ? R.ok(result) : R.fail(result.getMessage());
    }

    @Operation(summary = "邮件未读数统计")
    @GetMapping("/unreadCount")
    public R<Long> getUnreadCount(@RequestParam Long userId,
                                  @RequestParam(required = false) String accountEmail) {
        try {
            com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Rel> qw =
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Rel>()
                    .eq(Rel::getRelType, "MAIL_RECIVER")
                    .eq(Rel::getTargetId, userId)
                    .eq(Rel::getReadFlag, 0)
                    .eq(Rel::getTrashFlag, 0);
            String account = StringUtils.hasText(accountEmail) ? accountEmail.trim() : null;
            User u = account == null ? null : userMapper.selectById(userId);
            // 用户没有公司邮箱时无法判断账号归属，不做过滤，避免未读数整体清零
            if (account != null && u != null && StringUtils.hasText(u.getCompanyEmail())) {
                boolean isCompany = u.getCompanyEmail().trim().equalsIgnoreCase(account);
                String expr = "JSON_UNQUOTE(JSON_EXTRACT(COALESCE(extra, JSON_OBJECT()), '$.targetEmail'))";
                qw.apply(isCompany ? "(" + expr + " IS NULL OR " + expr + " = {0})" : expr + " = {0}", account);
            }
            return R.ok(relMapper.selectCount(qw));
        } catch (Exception e) {
            return R.ok(0L);
        }
    }
}
