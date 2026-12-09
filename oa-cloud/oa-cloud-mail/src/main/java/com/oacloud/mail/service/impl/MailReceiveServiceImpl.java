package com.oacloud.mail.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.oacloud.mail.config.MailReceiveProperties;
import com.oacloud.mail.entity.Content;
import com.oacloud.mail.entity.Mailnumber;
import com.oacloud.mail.entity.Rel;
import com.oacloud.mail.entity.User;
import com.oacloud.mail.mapper.ContentMapper;
import com.oacloud.mail.mapper.RelMapper;
import com.oacloud.mail.mapper.UserMapper;
import com.oacloud.mail.service.MailReceiveService;
import com.oacloud.mail.service.MailnumberService;
import com.oacloud.mail.service.MailreciverService;
import com.oacloud.mail.service.ReceiveResult;
import jakarta.mail.Address;
import jakarta.mail.BodyPart;
import jakarta.mail.FetchProfile;
import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeUtility;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.ReceivedDateTerm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/**
 * IMAP 收信实现。
 *
 * <p>只读取不改动服务端状态：以 READ_ONLY 打开 INBOX、关闭时不回写已读标记，
 * 避免影响用户在真实邮箱客户端里的未读状态。重复邮件靠 Message-ID 去重。
 */
// @Slf4j：Lombok 生成 log 日志对象
@Slf4j
// @Service：注册为业务 Bean
@Service
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@RequiredArgsConstructor
public class MailReceiveServiceImpl implements MailReceiveService {

    /** 内容类型常量：邮件主体 */
    private static final String CT = "MAIL";
    /** 关系类型常量：收件关系 */
    private static final String RECEIVER = "MAIL_RECIVER";
    /** 收到的外部邮件状态 key */
    private static final String STATUS_RECEIVED = "RECEIVED";

    /** IMAP 收信配置（窗口天数/超时等） */
    private final MailReceiveProperties props;
    /** 邮箱账号服务（取账号 IMAP 配置） */
    private final MailnumberService mailnumberService;
    /** 收件关系服务 */
    private final MailreciverService mailreciverService;
    /** 邮件主体 Mapper */
    private final ContentMapper contentMapper;
    /** 收件关系 Mapper */
    private final RelMapper relMapper;
    /** 用户 Mapper（系统内收件人识别） */
    private final UserMapper userMapper;

    // ===================== 对外接口 =====================

    @Override
    public ReceiveResult receive(Long userId, Long accountId) {
        ReceiveResult result = new ReceiveResult();
        result.setUserId(userId);
        result.setAccountId(accountId);

        Optional<Mailnumber> opt = mailnumberService.findAccountById(userId, accountId);
        if (opt.isEmpty()) {
            result.setMessage("邮箱账号不存在");
            return result;
        }
        Mailnumber acc = opt.get();
        result.setEmail(acc.getMailNumberAccount());
        if (!isReceivable(acc)) {
            result.setMessage("该账号未开启收信或未配置 IMAP 服务器/授权码");
            return result;
        }

        Store store = null;
        Folder inbox = null;
        try {
            store = connect(acc);
            inbox = store.getFolder("INBOX");
            inbox.open(Folder.READ_ONLY);

            Message[] messages = searchRecent(inbox);
            FetchProfile fp = new FetchProfile();
            fp.add(FetchProfile.Item.ENVELOPE);
            fp.add(FetchProfile.Item.CONTENT_INFO);
            fp.add(FetchProfile.Item.FLAGS);
            if (messages.length > 0) {
                inbox.fetch(messages, fp);
            }

            int scanned = 0;
            int saved = 0;
            for (Message m : messages) {
                scanned++;
                if (saved >= Math.max(1, props.getMaxPerAccount())) {
                    break;
                }
                if (saveAsMail(m, userId, acc)) {
                    saved++;
                }
            }
            result.setSuccess(true);
            result.setScanned(scanned);
            result.setFetched(saved);
            result.setMessage("扫描 " + scanned + " 封，新增 " + saved + " 封");
        } catch (Exception e) {
            log.warn("[mail-receive] 拉取失败 userId={} account={} : {}",
                    userId, acc.getMailNumberAccount(), e.getMessage());
            result.setMessage("IMAP 拉取失败：" + e.getMessage());
        } finally {
            closeQuietly(inbox, store);
        }
        return result;
    }

    @Override
    public List<ReceiveResult> receiveAll() {
        List<ReceiveResult> results = new ArrayList<>();
        List<User> users = userMapper.selectList(null);
        for (User u : users) {
            if (u == null || u.getUserId() == null || u.getSettings() == null) {
                continue;
            }
            Object raw = u.getSettings().get("accounts");
            if (!(raw instanceof List<?> list)) {
                continue;
            }
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> m)) {
                    continue;
                }
                Long accountId = toLong(m.get("id") != null ? m.get("id") : m.get("mailNumberId"));
                if (accountId == null || toLong(m.get("receiveEnabled")) == null
                        || toLong(m.get("receiveEnabled")) != 1L) {
                    continue;
                }
                results.add(receive(u.getUserId(), accountId));
            }
        }
        return results;
    }

    @Override
    public boolean testConnection(Mailnumber account) {
        if (account == null || !StringUtils.hasText(account.getImapHost())
                || !StringUtils.hasText(account.getMailNumberAccount())
                || !StringUtils.hasText(account.getMailNumberPwd())) {
            return false;
        }
        Store store = null;
        Folder inbox = null;
        try {
            store = connect(account);
            inbox = store.getFolder("INBOX");
            inbox.open(Folder.READ_ONLY);
            return true;
        } catch (Exception e) {
            log.warn("[mail-receive] IMAP 连接测试失败 {} : {}", account.getMailNumberAccount(), e.getMessage());
            return false;
        } finally {
            closeQuietly(inbox, store);
        }
    }

    // ===================== IMAP 连接 =====================

    private Store connect(Mailnumber acc) throws Exception {
        boolean ssl = acc.getImapSsl() == null || acc.getImapSsl() == 1;
        String host = acc.getImapHost().trim();
        int port = acc.getImapPort() != null && acc.getImapPort() > 0
                ? acc.getImapPort() : (ssl ? 993 : 143);

        Properties p = new Properties();
        p.put("mail.store.protocol", ssl ? "imaps" : "imap");
        p.put("mail.imap.ssl.enable", String.valueOf(ssl));
        p.put("mail.imap.port", String.valueOf(port));
        p.put("mail.imap.connectiontimeout", props.getTimeoutMs());
        p.put("mail.imap.timeout", props.getTimeoutMs());
        // 143 明文端口尝试 STARTTLS，993 已由 SSL 覆盖
        p.put("mail.imap.starttls.enable", String.valueOf(!ssl));
        p.put("mail.imap.starttls.required", String.valueOf(!ssl));

        Session session = Session.getInstance(p);
        Store store = session.getStore(ssl ? "imaps" : "imap");
        store.connect(host, port, acc.getMailNumberAccount().trim(), acc.getMailNumberPwd());
        return store;
    }

    private boolean isReceivable(Mailnumber acc) {
        if (acc.getExternal() == null || acc.getExternal() != 1) {
            return false;
        }
        if (acc.getReceiveEnabled() == null || acc.getReceiveEnabled() != 1) {
            return false;
        }
        return StringUtils.hasText(acc.getImapHost())
                && StringUtils.hasText(acc.getMailNumberAccount())
                && StringUtils.hasText(acc.getMailNumberPwd());
    }

    /** 只取最近 N 天的邮件，按时间倒序（新的在前） */
    private Message[] searchRecent(Folder inbox) throws Exception {
        Message[] all;
        if (props.getSinceDays() > 0) {
            Date since = Date.from(LocalDate.now().minusDays(props.getSinceDays())
                    .atStartOfDay(ZoneId.systemDefault()).toInstant());
            all = inbox.search(new ReceivedDateTerm(ComparisonTerm.GE, since));
        } else {
            all = inbox.getMessages();
        }
        if (all == null || all.length == 0) {
            return new Message[0];
        }
        List<Message> list = new ArrayList<>(List.of(all));
        list.sort(Comparator.comparingLong(this::mailTime).reversed());
        return list.toArray(new Message[0]);
    }

    private long mailTime(Message m) {
        try {
            Date d = m.getSentDate();
            if (d == null) {
                d = m.getReceivedDate();
            }
            return d == null ? 0L : d.getTime();
        } catch (Exception e) {
            return 0L;
        }
    }

    private void closeQuietly(Folder folder, Store store) {
        try {
            if (folder != null && folder.isOpen()) {
                folder.close(false);
            }
        } catch (Exception ignore) {
            // 关闭失败不影响结果
        }
        try {
            if (store != null) {
                store.close();
            }
        } catch (Exception ignore) {
            // 关闭失败不影响结果
        }
    }

    // ===================== 解析与落库 =====================

    /** 解析并落库一封邮件，已存在则返回 false */
    private boolean saveAsMail(Message m, Long userId, Mailnumber acc) throws Exception {
        String messageId = firstHeader(m, "Message-ID");
        if (StringUtils.hasText(messageId) && existsForUser(messageId, userId)) {
            return false;
        }

        String subject = decodeText(m.getSubject());
        if (!StringUtils.hasText(subject)) {
            subject = "(无主题)";
        }
        String fromAddress = "";
        String fromName = "";
        Address[] froms = m.getFrom();
        if (froms != null && froms.length > 0 && froms[0] instanceof InternetAddress ia) {
            fromAddress = ia.getAddress() == null ? "" : ia.getAddress().trim();
            fromName = decodeText(ia.getPersonal());
        }
        String body = extractBody(m);
        LocalDateTime mailTime = toLocalDateTime(mailTime(m));
        LocalDateTime now = LocalDateTime.now();
        String targetEmail = acc.getMailNumberAccount() == null ? "" : acc.getMailNumberAccount().trim();

        Content c = new Content();
        c.setContentType(CT);
        c.setTitle(subject);
        c.setContent(body);
        // 外部发件人不是系统用户，user_id 留空，展示信息走 extra
        c.setUserId(null);
        c.setStatusKey(STATUS_RECEIVED);
        c.setTop(0);
        c.setIsDeleted(0);
        Map<String, Object> extra = new HashMap<>();
        extra.put("fromEmail", fromAddress);
        extra.put("fromUserName", StringUtils.hasText(fromName) ? fromName : fromAddress);
        extra.put("mailMessageId", messageId);
        extra.put("toEmail", targetEmail);
        extra.put("externalReceived", true);
        extra.put("receivedAt", now.toString());
        extra.put("hasAttach", hasAttachment(m));
        c.setExtra(extra);
        c.setCreateTime(mailTime);
        c.setUpdateTime(now);
        contentMapper.insert(c);

        Rel r = new Rel();
        r.setRelType(RECEIVER);
        r.setSourceId(c.getContentId());
        r.setTargetId(userId);
        r.setReadFlag(0);
        r.setStarFlag(0);
        r.setTrashFlag(0);
        // 记录投递到哪个邮箱，与站内信一致，供「按邮箱账号切换视图」过滤
        Map<String, Object> relExtra = new HashMap<>();
        relExtra.put("targetEmail", targetEmail);
        r.setExtra(relExtra);
        r.setCreateTime(mailTime);
        mailreciverService.save(r);
        return true;
    }

    /** Message-ID + 用户维度去重：同一封邮件不会重复进入同一用户的收件箱 */
    private boolean existsForUser(String messageId, Long userId) {
        QueryWrapper<Content> qw = new QueryWrapper<>();
        qw.eq("content_type", CT)
                .apply("JSON_UNQUOTE(JSON_EXTRACT(extra, '$.mailMessageId')) = {0}", messageId);
        List<Content> exists = contentMapper.selectList(qw);
        if (exists.isEmpty()) {
            return false;
        }
        List<Long> ids = new ArrayList<>();
        for (Content c : exists) {
            if (c.getContentId() != null) {
                ids.add(c.getContentId());
            }
        }
        if (ids.isEmpty()) {
            return false;
        }
        Long count = relMapper.selectCount(new QueryWrapper<Rel>()
                .eq("rel_type", RECEIVER).in("source_id", ids).eq("target_id", userId));
        return count != null && count > 0;
    }

    // ===================== 邮件内容解析 =====================

    /** 优先取 text/html，没有则把纯文本包成 HTML */
    private String extractBody(Part part) throws Exception {
        if (part.isMimeType("text/*")) {
            Object content = part.getContent();
            String text = content == null ? "" : String.valueOf(content);
            return part.isMimeType("text/html") ? text : textToHtml(text);
        }
        if (part.isMimeType("multipart/*")) {
            Object content = part.getContent();
            if (!(content instanceof Multipart multipart)) {
                return "";
            }
            String plain = null;
            String nested = null;
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart bp = multipart.getBodyPart(i);
                if (Part.ATTACHMENT.equalsIgnoreCase(bp.getDisposition())) {
                    continue;
                }
                if (bp.isMimeType("text/html")) {
                    return String.valueOf(bp.getContent());
                }
                if (bp.isMimeType("text/plain") && plain == null) {
                    plain = String.valueOf(bp.getContent());
                } else if (bp.isMimeType("multipart/*") && nested == null) {
                    nested = extractBody(bp);
                }
            }
            if (StringUtils.hasText(plain)) {
                return textToHtml(plain);
            }
            return nested == null ? "" : nested;
        }
        return "";
    }

    private boolean hasAttachment(Message m) throws Exception {
        if (!m.isMimeType("multipart/*")) {
            return false;
        }
        Object content = m.getContent();
        if (!(content instanceof Multipart multipart)) {
            return false;
        }
        for (int i = 0; i < multipart.getCount(); i++) {
            BodyPart bp = multipart.getBodyPart(i);
            if (Part.ATTACHMENT.equalsIgnoreCase(bp.getDisposition())
                    || Part.INLINE.equalsIgnoreCase(bp.getDisposition())) {
                return true;
            }
        }
        return false;
    }

    private String textToHtml(String text) {
        String escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<div style=\"white-space:pre-wrap;word-break:break-word;\">" + escaped + "</div>";
    }

    private String decodeText(String raw) {
        if (raw == null) {
            return "";
        }
        try {
            return MimeUtility.decodeText(raw).trim();
        } catch (Exception e) {
            return raw.trim();
        }
    }

    private String firstHeader(Message m, String name) throws Exception {
        String[] headers = m.getHeader(name);
        if (headers == null || headers.length == 0) {
            return null;
        }
        return headers[0].trim();
    }

    private LocalDateTime toLocalDateTime(long millis) {
        if (millis <= 0) {
            return LocalDateTime.now();
        }
        return LocalDateTime.ofInstant(new Date(millis).toInstant(), ZoneId.systemDefault());
    }

    private Long toLong(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.valueOf(o.toString());
        } catch (Exception e) {
            return null;
        }
    }
}
