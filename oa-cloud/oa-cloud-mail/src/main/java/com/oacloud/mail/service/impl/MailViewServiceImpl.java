package com.oacloud.mail.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.mail.entity.Content;
import com.oacloud.mail.entity.Rel;
import com.oacloud.mail.entity.User;
import com.oacloud.mail.mapper.ContentMapper;
import com.oacloud.mail.mapper.RelMapper;
import com.oacloud.mail.mapper.UserMapper;
import com.oacloud.mail.service.AttachmentService;
import com.oacloud.mail.service.MailViewService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 邮件视图组装：业务判断与数据加工全部在后端完成，前端只做展示。
 */
// @Service：注册为业务 Bean；@RequiredArgsConstructor：为 final 字段生成构造器注入
@Service
@RequiredArgsConstructor
public class MailViewServiceImpl implements MailViewService {

    /** 邮件主体 Mapper */
    private final ContentMapper contentMapper;
    /** 收/发件关系 Mapper */
    private final RelMapper relMapper;
    /** 用户 Mapper（发件人姓名解析） */
    private final UserMapper userMapper;
    /** 附件信息组装服务 */
    private final AttachmentService attachmentService;

    /** 内容类型常量：邮件 */
    private static final String CT = "MAIL";
    /** 关系类型常量：收件 */
    private static final String RECEIVER = "MAIL_RECIVER";
    /** 关系类型常量：发件 */
    private static final String SENDER = "MAIL_SENDER";
    /** 时间输出格式 */
    private static final DateTimeFormatter TF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** 发件人头像色板（按姓名哈希取色，保证同一人颜色稳定） */
    private static final String[] SENDER_COLORS =
            {"#409EFF", "#67C23A", "#E6A23C", "#F56C6C", "#909399", "#A855F7", "#06B6D4"};

    // ===================== 列表 =====================

    @Override
    public IPage<Map<String, Object>> listMails(Long current, Long size, Long userId, String folder,
                                                String keyword, String filter, String sendStatus, String accountEmail) {
        String f = normalizeFolder(folder);
        String ft = filter == null ? "all" : filter.trim().toLowerCase(Locale.ROOT);
        String st = sendStatus == null ? "all" : sendStatus.trim().toLowerCase(Locale.ROOT);
        // 发送状态：目前库里只有「已发送 / 草稿」两种，failed/sending 无数据 → 直接返回空
        if (!st.isEmpty() && !"all".equals(st) && !"success".equals(st) && !"draft".equals(st)) {
            return emptyPage(current, size);
        }

        // 按当前选中的邮箱账号隔离视图：收件按投递邮箱、发件按发件邮箱，历史无记录的数据归到公司邮箱
        String account = resolveAccount(userId, accountEmail);
        boolean isCompany = isCompanyAccount(userId, account);
        List<Rel> rels = relMapper.selectList(relQuery(f, userId, account, isCompany));
        if ("unread".equals(ft)) {
            rels = rels.stream().filter(r -> r.getReadFlag() == null || r.getReadFlag() == 0).toList();
        }
        if (rels.isEmpty()) return emptyPage(current, size);

        Map<Long, Rel> relByMail = new LinkedHashMap<>();
        for (Rel r : rels) relByMail.putIfAbsent(r.getSourceId(), r);

        QueryWrapper<Content> qw = new QueryWrapper<>();
        qw.eq("content_type", CT).in("content_id", new ArrayList<>(relByMail.keySet()));
        if (!"deleted".equals(f)) qw.eq("is_deleted", 0);
        if ("draft".equals(f)) {
            qw.and(w -> w.eq("status_key", "DRAFT").or().eq("status_key", "0"));
        }
        if ("sent".equals(f)) {
            // 已发送里不显示草稿
            qw.and(w -> w.isNull("status_key").or().ne("status_key", "DRAFT").ne("status_key", "0"));
        }
        if ("draft".equals(st)) {
            qw.and(w -> w.eq("status_key", "DRAFT").or().eq("status_key", "0"));
        } else if ("success".equals(st)) {
            qw.and(w -> w.isNull("status_key").or().ne("status_key", "DRAFT").ne("status_key", "0"));
        }
        if ("attach".equals(ft)) {
            qw.apply("JSON_LENGTH(COALESCE(attach_ids, JSON_ARRAY())) > 0");
        }
        String kw = StringUtils.hasText(keyword) ? keyword.trim() : null;
        if (kw != null) {
            List<Long> senderIds = userMapper.selectList(new QueryWrapper<User>()
                            .like("user_realname", kw).or().like("user_name", kw).or().like("company_email", kw))
                    .stream().map(User::getUserId).filter(Objects::nonNull).toList();
            qw.and(w -> w.like("title", kw)
                    .or().like("content", kw)
                    .or().in(!senderIds.isEmpty(), "user_id", senderIds));
        }
        qw.orderByDesc("create_time");

        Page<Content> page = new Page<>(current == null ? 1 : current, size == null ? 10 : size);
        IPage<Content> p = contentMapper.selectPage(page, qw);

        Map<Long, User> senderMap = userMap(p.getRecords());
        Map<Long, List<Map<String, Object>>> recipients = recipientsInfo(p.getRecords());
        List<Map<String, Object>> records = new ArrayList<>();
        for (Content c : p.getRecords()) {
            records.add(toView(c, relByMail.get(c.getContentId()), senderMap, recipients, userId));
        }
        Page<Map<String, Object>> result = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());
        result.setRecords(records);
        return result;
    }

    // ===================== 详情 =====================

    @Override
    public Map<String, Object> getDetail(Long id, Long userId) {
        if (id == null) return null;
        Content c = contentMapper.selectById(id);
        if (c == null || !CT.equalsIgnoreCase(c.getContentType())) return null;

        Rel rel = null;
        if (userId != null) {
            rel = relMapper.selectOne(new QueryWrapper<Rel>()
                    .eq("rel_type", RECEIVER).eq("source_id", id).eq("target_id", userId).last("LIMIT 1"));
            if (rel == null) {
                rel = relMapper.selectOne(new QueryWrapper<Rel>()
                        .eq("rel_type", SENDER).eq("source_id", id).eq("target_id", userId).last("LIMIT 1"));
            }
        }
        return toView(c, rel, userMap(List.of(c)), recipientsInfo(List.of(c)), userId);
    }

    // ===================== 统计（概览页） =====================

    @Override
    public Map<String, Object> getStats(Long userId, String accountEmail) {
        String account = resolveAccount(userId, accountEmail);
        boolean isCompany = isCompanyAccount(userId, account);
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("inbox", countByFolder(userId, "inbox", account, isCompany));
        stats.put("sent", countByFolder(userId, "sent", account, isCompany));
        stats.put("starred", countByFolder(userId, "starred", account, isCompany));
        stats.put("deleted", countByFolder(userId, "deleted", account, isCompany));
        stats.put("trend", buildTrend(userId, account, isCompany));
        return stats;
    }

    private long countByFolder(Long userId, String folder, String account, boolean isCompany) {
        List<Rel> rels = relMapper.selectList(relQuery(folder, userId, account, isCompany));
        if (rels.isEmpty()) return 0L;
        Set<Long> ids = new HashSet<>();
        for (Rel r : rels) ids.add(r.getSourceId());
        return contentMapper.selectCount(contentQuery(ids, folder));
    }

    private List<Map<String, Object>> buildTrend(Long userId, String account, boolean isCompany) {
        LocalDate today = LocalDate.now();
        List<Map<String, Object>> trend = new ArrayList<>();
        Map<String, Map<String, Long>> buckets = new LinkedHashMap<>();
        for (int i = 6; i >= 0; i--) {
            Map<String, Long> bucket = new HashMap<>();
            bucket.put("inbox", 0L);
            bucket.put("sent", 0L);
            String day = today.minusDays(i).toString();
            buckets.put(day, bucket);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", day);
            row.put("inbox", 0L);
            row.put("sent", 0L);
            trend.add(row);
        }

        if (userId == null) return trend;
        Map<Long, String> direction = new HashMap<>();
        for (Rel r : relMapper.selectList(relQuery("inbox", userId, account, isCompany))) {
            direction.putIfAbsent(r.getSourceId(), "inbox");
        }
        for (Rel r : relMapper.selectList(relQuery("sent", userId, account, isCompany))) {
            direction.putIfAbsent(r.getSourceId(), "sent");
        }
        if (direction.isEmpty()) return trend;

        QueryWrapper<Content> qw = contentQuery(direction.keySet(), "inbox");
        qw.ge("create_time", today.minusDays(6).atStartOfDay()).select("content_id", "create_time");
        for (Content c : contentMapper.selectList(qw)) {
            if (c.getCreateTime() == null) continue;
            Map<String, Long> bucket = buckets.get(c.getCreateTime().toLocalDate().toString());
            if (bucket == null) continue;
            String dir = direction.getOrDefault(c.getContentId(), "inbox");
            bucket.merge(dir, 1L, Long::sum);
        }
        for (Map<String, Object> row : trend) {
            Map<String, Long> bucket = buckets.get(String.valueOf(row.get("date")));
            row.put("inbox", bucket == null ? 0L : bucket.get("inbox"));
            row.put("sent", bucket == null ? 0L : bucket.get("sent"));
        }
        return trend;
    }

    private QueryWrapper<Content> contentQuery(Collection<Long> mailIds, String folder) {
        QueryWrapper<Content> qw = new QueryWrapper<>();
        qw.eq("content_type", CT).in("content_id", new ArrayList<>(mailIds));
        if (!"deleted".equals(folder)) qw.eq("is_deleted", 0);
        if ("draft".equals(folder)) {
            qw.and(w -> w.eq("status_key", "DRAFT").or().eq("status_key", "0"));
        }
        if ("sent".equals(folder)) {
            qw.and(w -> w.isNull("status_key").or().ne("status_key", "DRAFT").ne("status_key", "0"));
        }
        return qw;
    }

    // ===================== 组装 =====================

    private Map<String, Object> toView(Content c, Rel rel, Map<Long, User> senderMap,
                                       Map<Long, List<Map<String, Object>>> recipients, Long userId) {
        Map<String, Object> extra = c.getExtra() == null ? new HashMap<>() : c.getExtra();
        Long id = c.getContentId();
        User sender = senderMap.get(c.getUserId());
        String senderName = sender == null ? null : firstNonBlank(sender.getUserRealname(), sender.getUserName());
        String senderEmail = sender == null ? null : firstNonBlank(sender.getCompanyEmail());
        if (senderName == null) senderName = firstNonBlank((String) extra.get("fromUserName"), "未知发件人");
        if (senderEmail == null) senderEmail = firstNonBlank((String) extra.get("fromEmail"), "");

        List<Map<String, Object>> attachments = attachmentService.buildAttachments(c.getAttachIds());
        List<Map<String, Object>> mailRecipients = recipients == null ? null : recipients.get(id);
        // 群发/抄送场景：以发送时填写的地址为准逐个展示，解析不到内部用户时保留原地址
        List<String> toList = buildAddressList(extra.get("toList"), mailRecipients);
        if (toList.isEmpty()) toList = recipientNames(mailRecipients);
        List<String> ccList = buildAddressList(extra.get("ccList"), mailRecipients);
        if (ccList.isEmpty()) ccList = toStrList(extra.get("ccList"));

        boolean isSentMail = rel != null && SENDER.equalsIgnoreCase(rel.getRelType());
        if (!isSentMail && userId != null && userId.equals(c.getUserId())) isSentMail = true;
        boolean isDraftMail = isDraft(c.getStatusKey());
        boolean hasRead = rel == null
                ? isSentMail
                : (rel.getReadFlag() != null ? rel.getReadFlag() == 1 : isSentMail);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("inMailId", id);
        m.put("pkId", rel != null ? rel.getRelId() : id);
        m.put("subject", StringUtils.hasText(c.getTitle()) ? c.getTitle() : "(无主题)");
        m.put("content", c.getContent() == null ? "" : c.getContent());
        m.put("preview", buildPreview(c.getContent()));
        m.put("sendTime", c.getCreateTime() == null ? "" : TF.format(c.getCreateTime()));
        m.put("senderName", senderName);
        m.put("senderEmail", senderEmail);
        m.put("senderColor", senderColor(senderEmail, senderName));
        m.put("hasRead", hasRead);
        m.put("starred", rel != null && rel.getStarFlag() != null && rel.getStarFlag() == 1);
        m.put("hasAttach", !attachments.isEmpty());
        m.put("isDeleted", rel != null && rel.getTrashFlag() != null && rel.getTrashFlag() == 1);
        m.put("isDraft", isDraftMail);
        m.put("isSent", isSentMail);
        m.put("sendStatus", isDraftMail ? "draft" : "success");
        m.put("toList", toList);
        m.put("toViews", recipientViews(toList));
        m.put("ccViews", recipientViews(ccList));
        m.put("ccList", ccList);
        m.put("attachments", attachments);
        // 兼容旧字段
        m.put("inMailTitle", c.getTitle());
        m.put("inMailContent", c.getContent());
        m.put("inMailCreateTime", m.get("sendTime"));
        m.put("inMailPushUserId", c.getUserId());
        m.put("inMailPushState", extra.get("pushState"));
        m.put("inMailStatus", c.getStatusKey());
        m.put("mailnumberId", extra.get("mailnumberId"));
        m.put("mailMessageId", extra.get("mailMessageId"));
        m.put("inMailUrl", extra.get("inMailUrl"));
        m.put("inMailFileId", extra.get("inMailFileId"));
        m.put("fromEmail", extra.get("fromEmail"));
        // 外部 SMTP 投递结果（{success, failed, errors, finishedAt}），由 SmtpSendService 异步回写
        m.put("externalSent", extra.get("externalSent"));
        return m;
    }

    private String senderColor(String email, String name) {
        String seed = StringUtils.hasText(email) ? email : (StringUtils.hasText(name) ? name : "");
        if (seed.isEmpty()) return SENDER_COLORS[0];
        return SENDER_COLORS[Math.abs(seed.hashCode()) % SENDER_COLORS.length];
    }

    /**
     * 把「姓名 <邮箱>」或纯邮箱拆成可直接渲染的联系人视图：
     * name（姓名）、email（邮箱）、initial（头像字）、color（头像色）。
     * 展示数据与配色由后端统一组装，前端只渲染，不在页面里做字符串解析。
     */
    private List<Map<String, Object>> recipientViews(List<String> addresses) {
        List<Map<String, Object>> views = new ArrayList<>();
        if (addresses == null) return views;
        for (String raw : addresses) {
            String value = raw == null ? "" : raw.trim();
            if (value.isEmpty()) continue;
            String name = value;
            String email = value;
            int lt = value.indexOf('<');
            if (lt > 0 && value.endsWith(">")) {
                name = value.substring(0, lt).trim();
                email = value.substring(lt + 1, value.length() - 1).trim();
            }
            if (name.isEmpty()) name = email;
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("name", name);
            view.put("email", email);
            view.put("initial", name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT));
            view.put("color", senderColor(email, name));
            views.add(view);
        }
        return views;
    }

    private QueryWrapper<Rel> relQuery(String folder, Long userId, String account, boolean isCompany) {
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        switch (folder) {
            case "sent" -> {
                qw.eq("rel_type", SENDER).eq("target_id", userId).eq("trash_flag", 0);
                applySenderAccountFilter(qw, account, isCompany);
            }
            case "starred" -> {
                qw.eq("rel_type", RECEIVER).eq("target_id", userId).eq("star_flag", 1);
                applyReceiverAccountFilter(qw, account, isCompany);
            }
            case "deleted" -> {
                qw.in("rel_type", List.of(RECEIVER, SENDER)).eq("target_id", userId).eq("trash_flag", 1);
                applyMixedAccountFilter(qw, account, isCompany);
            }
            case "draft" -> {
                qw.eq("rel_type", SENDER).eq("target_id", userId).eq("trash_flag", 0);
                applySenderAccountFilter(qw, account, isCompany);
            }
            default -> {
                qw.eq("rel_type", RECEIVER).eq("target_id", userId).eq("trash_flag", 0);
                applyReceiverAccountFilter(qw, account, isCompany);
            }
        }
        return qw;
    }

    /** 已发送/草稿：只保留从当前账号发出的邮件 */
    private void applySenderAccountFilter(QueryWrapper<Rel> qw, String account, boolean isCompany) {
        if (account == null) return;
        String expr = jsonExpr("fromEmail");
        // 必须整体加括号，否则 OR 会绕过用户/文件夹等前置条件
        qw.apply(isCompany ? "(" + expr + " IS NULL OR " + expr + " = {0})" : expr + " = {0}", account);
    }

    /** 收件箱/星标：只保留投递到当前账号的邮件 */
    private void applyReceiverAccountFilter(QueryWrapper<Rel> qw, String account, boolean isCompany) {
        if (account == null) return;
        String expr = jsonExpr("targetEmail");
        qw.apply(isCompany ? "(" + expr + " IS NULL OR " + expr + " = {0})" : expr + " = {0}", account);
    }

    /** 回收站同时含收发两种关系：收件按投递邮箱、发件按发件邮箱 */
    private void applyMixedAccountFilter(QueryWrapper<Rel> qw, String account, boolean isCompany) {
        if (account == null) return;
        String recvExpr = jsonExpr("targetEmail");
        String sendExpr = jsonExpr("fromEmail");
        String recvCond = isCompany ? "(" + recvExpr + " IS NULL OR " + recvExpr + " = {0})" : "(" + recvExpr + " = {0})";
        String sendCond = isCompany ? "(" + sendExpr + " IS NULL OR " + sendExpr + " = {0})" : "(" + sendExpr + " = {0})";
        qw.and(w -> w.apply(recvCond + " AND rel_type = '" + RECEIVER + "'", account)
                      .or().apply(sendCond + " AND rel_type = '" + SENDER + "'", account));
    }

    /** 取 extra JSON 中的字符串字段，extra 为空时结果为 NULL */
    private String jsonExpr(String field) {
        return "JSON_UNQUOTE(JSON_EXTRACT(COALESCE(extra, JSON_OBJECT()), '$." + field + "'))";
    }

    private String normalizeAccount(String accountEmail) {
        return StringUtils.hasText(accountEmail) ? accountEmail.trim() : null;
    }

    /**
     * 解析用于过滤的账号地址。
     * 用户没有公司邮箱时无法判断「哪个是公司邮箱」，此时返回 null 表示不过滤，
     * 避免历史邮件（没有账号标记）在切换账号后整体消失。
     */
    private String resolveAccount(Long userId, String accountEmail) {
        String account = normalizeAccount(accountEmail);
        if (account == null || userId == null) return null;
        User u = userMapper.selectById(userId);
        if (u == null || !StringUtils.hasText(u.getCompanyEmail())) return null;
        return account;
    }

    /** 当前账号是否是该用户的公司邮箱（历史数据没有邮箱标记，统一归到公司邮箱） */
    private boolean isCompanyAccount(Long userId, String account) {
        if (account == null || userId == null) return false;
        User u = userMapper.selectById(userId);
        if (u == null || !StringUtils.hasText(u.getCompanyEmail())) return false;
        return u.getCompanyEmail().trim().equalsIgnoreCase(account);
    }

    private String normalizeFolder(String folder) {
        if (!StringUtils.hasText(folder)) return "inbox";
        String f = folder.trim().toLowerCase(Locale.ROOT);
        return switch (f) {
            case "sent", "starred", "draft", "deleted" -> f;
            default -> "inbox";
        };
    }

    private boolean isDraft(String statusKey) {
        return "DRAFT".equalsIgnoreCase(statusKey) || "0".equals(statusKey);
    }

    /** 正文摘要：去 HTML 标签后截断，供列表展示 */
    private String buildPreview(String html) {
        if (!StringUtils.hasText(html)) return "";
        String text = html.replaceAll("(?s)<[^>]+>", "").replace("&nbsp;", " ").trim();
        return text.length() <= 80 ? text : text.substring(0, 80) + "...";
    }

    private Map<Long, User> userMap(List<Content> mails) {
        if (mails == null || mails.isEmpty()) return Collections.emptyMap();
        Set<Long> ids = new HashSet<>();
        for (Content c : mails) if (c.getUserId() != null) ids.add(c.getUserId());
        if (ids.isEmpty()) return Collections.emptyMap();
        Map<Long, User> map = new HashMap<>();
        for (User u : userMapper.selectBatchIds(ids)) map.put(u.getUserId(), u);
        return map;
    }

    /**
     * 收件人/抄送人信息：mailId -> [{display, email, userName}]。
     * 保留邮箱与登录名，便于把发送时填写的地址还原成系统用户姓名。
     */
    private Map<Long, List<Map<String, Object>>> recipientsInfo(List<Content> mails) {
        if (mails == null || mails.isEmpty()) return Collections.emptyMap();
        List<Long> mailIds = mails.stream().map(Content::getContentId).filter(Objects::nonNull).toList();
        if (mailIds.isEmpty()) return Collections.emptyMap();
        Map<Long, List<Map<String, Object>>> result = new HashMap<>();
        for (Map<String, Object> row : relMapper.listRecipients(mailIds)) {
            Object mailId = row.get("mailId");
            if (!(mailId instanceof Number n)) continue;
            String display = firstNonBlank((String) row.get("userRealname"),
                    (String) row.get("userName"), (String) row.get("companyEmail"));
            if (display == null) continue;
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("display", display);
            info.put("email", (String) row.get("companyEmail"));
            info.put("userName", (String) row.get("userName"));
            result.computeIfAbsent(n.longValue(), key -> new ArrayList<>()).add(info);
        }
        return result;
    }

    /** 兜底展示：关系表里的收件人姓名 */
    private List<String> recipientNames(List<Map<String, Object>> recipients) {
        if (recipients == null || recipients.isEmpty()) return Collections.emptyList();
        List<String> names = new ArrayList<>();
        for (Map<String, Object> row : recipients) {
            String display = (String) row.get("display");
            if (StringUtils.hasText(display)) names.add(display);
        }
        return names;
    }

    /** 邮箱/登录名(小写) -> 显示姓名，用于把发送时填写的地址还原成姓名 */
    private Map<String, String> addressIndex(List<Map<String, Object>> recipients) {
        Map<String, String> index = new HashMap<>();
        if (recipients == null) return index;
        for (Map<String, Object> row : recipients) {
            String display = (String) row.get("display");
            if (!StringUtils.hasText(display)) continue;
            for (Object key : new Object[]{row.get("email"), row.get("userName")}) {
                if (key instanceof String text && StringUtils.hasText(text)) {
                    index.putIfAbsent(text.trim().toLowerCase(Locale.ROOT), display);
                }
            }
        }
        return index;
    }

    /**
     * 收件人/抄送人以发送时填写的地址为准逐个展示：
     * 能关联到系统用户的显示「姓名 <邮箱>」（姓名与地址都要看，便于核对发给谁），
     * 无法关联的外部地址保留原样，避免群发时因部分地址解析不到内部用户而只显示一个人。
     */
    private List<String> buildAddressList(Object stored, List<Map<String, Object>> recipients) {
        List<String> storedList = toStrList(stored);
        if (storedList.isEmpty()) return Collections.emptyList();
        Map<String, String> index = addressIndex(recipients);
        List<String> result = new ArrayList<>();
        for (String address : storedList) {
            String key = normalizeAddress(address);
            String display = key.isEmpty() ? null : index.get(key);
            // 内部联系人显示「姓名 <邮箱>」，外部地址本身已是邮箱则原样展示
            result.add(display != null && !display.equalsIgnoreCase(key) ? display + " <" + key + ">" : address);
        }
        return result;
    }

    private String normalizeAddress(String address) {
        if (!StringUtils.hasText(address)) return "";
        String text = address.trim();
        int left = text.lastIndexOf('<');
        int right = text.lastIndexOf('>');
        if (left >= 0 && right > left) text = text.substring(left + 1, right);
        return text.trim().toLowerCase(Locale.ROOT);
    }

    private IPage<Map<String, Object>> emptyPage(Long current, Long size) {
        Page<Map<String, Object>> p = new Page<>(current == null ? 1 : current, size == null ? 10 : size, 0);
        p.setRecords(new ArrayList<>());
        return p;
    }

    private String firstNonBlank(String... values) {
        if (values == null) return null;
        for (String v : values) {
            if (StringUtils.hasText(v)) return v.trim();
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private List<String> toStrList(Object value) {
        if (value instanceof Collection<?> coll) {
            List<String> list = new ArrayList<>();
            for (Object o : coll) if (o != null) list.add(String.valueOf(o));
            return list;
        }
        return Collections.emptyList();
    }
}
