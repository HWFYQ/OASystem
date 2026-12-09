package com.oacloud.mail.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.oacloud.mail.entity.Content;
import com.oacloud.mail.entity.Inmaillist;
import com.oacloud.mail.entity.Rel;
import com.oacloud.mail.mapper.ContentMapper;
import com.oacloud.mail.service.InmaillistService;
import com.oacloud.mail.service.MailreciverService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 邮件写操作（发送 / 删除）。
 * 列表与详情的组装统一交给 MailViewService，避免业务判断分散。
 */
// @Service：注册为业务 Bean；继承 ServiceImpl 获得 MyBatis-Plus 通用 CRUD
// @RequiredArgsConstructor：为 final 字段生成构造器注入
@Service
@RequiredArgsConstructor
public class InmaillistServiceImpl extends ServiceImpl<ContentMapper, Content> implements InmaillistService {

    /** 收件关系服务（落 MAIL_RECIVER 关系） */
    private final MailreciverService mailreciverService;

    /** 内容类型常量：邮件 */
    private static final String CT = "MAIL";

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long sendMail(Inmaillist mail, Map<Long, String> recipientEmails) {
        // 1. 写 aoa_content
        Content c = new Content();
        c.setContentType(CT);
        c.setTitle(mail.getInMailTitle());
        c.setContent(mail.getInMailContent());
        c.setUserId(mail.getInMailPushUserId());
        // 草稿/已发送状态由后端判定后写入
        String statusKey = mail.getStatusKey() != null ? mail.getStatusKey()
                : (mail.getInMailStatus() != null ? String.valueOf(mail.getInMailStatus()) : "SENT");
        c.setStatusKey(statusKey);
        if (mail.getMailtype() != null) c.setTypeKey(String.valueOf(mail.getMailtype()));

        Map<String, Object> extra = new HashMap<>();
        if (mail.getMailnumberId() != null) extra.put("mailnumberId", mail.getMailnumberId());
        if (mail.getFromEmail() != null) extra.put("fromEmail", mail.getFromEmail());
        if (mail.getInMailUrl() != null) extra.put("inMailUrl", mail.getInMailUrl());
        if (mail.getInMailFileId() != null) extra.put("inMailFileId", mail.getInMailFileId());
        if (mail.getMailMessageId() != null) extra.put("mailMessageId", mail.getMailMessageId());
        if (mail.getInMailPushState() != null) extra.put("pushState", mail.getInMailPushState());
        if (mail.getToList() != null && !mail.getToList().isEmpty()) extra.put("toList", mail.getToList());
        if (mail.getCcList() != null && !mail.getCcList().isEmpty()) extra.put("ccList", mail.getCcList());
        c.setExtra(extra);

        LocalDateTime now = LocalDateTime.now();
        c.setCreateTime(now);
        c.setUpdateTime(now);
        c.setIsDeleted(0);
        if (c.getTop() == null) c.setTop(0);
        this.save(c);

        Long mailId = c.getContentId();

        // 2. 发件人 MAIL_SENDER
        Rel sender = new Rel();
        sender.setRelType("MAIL_SENDER");
        sender.setSourceId(mailId);
        sender.setTargetId(mail.getInMailPushUserId());
        sender.setReadFlag(1);
        sender.setStarFlag(0);
        sender.setTrashFlag(0);
        // 记录这封邮件是从哪个邮箱账号发出的，供「按邮箱账号切换视图」过滤已发送/草稿/回收站
        if (StringUtils.hasText(mail.getFromEmail())) {
            Map<String, Object> senderExtra = new HashMap<>();
            senderExtra.put("fromEmail", mail.getFromEmail().trim());
            sender.setExtra(senderExtra);
        }
        sender.setCreateTime(now);
        mailreciverService.save(sender);

        // 3. 批量收件人 MAIL_RECIVER（草稿可以没有收件人；外部邮箱收件人不落关系表）
        if (recipientEmails != null) {
            for (Map.Entry<Long, String> entry : recipientEmails.entrySet()) {
                Long uid = entry.getKey();
                if (uid == null) continue;
                Rel r = new Rel();
                r.setRelType("MAIL_RECIVER");
                r.setSourceId(mailId);
                r.setTargetId(uid);
                r.setReadFlag(0);
                r.setStarFlag(0);
                r.setTrashFlag(0);
                // 记录这封邮件投递到该用户的哪个邮箱，供「按邮箱账号切换视图」过滤
                String targetEmail = entry.getValue();
                if (StringUtils.hasText(targetEmail)) {
                    Map<String, Object> relExtra = new HashMap<>();
                    relExtra.put("targetEmail", targetEmail.trim());
                    r.setExtra(relExtra);
                }
                r.setCreateTime(now);
                mailreciverService.save(r);
            }
        }
        return mailId;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteMail(Long id, Long userId) {
        // 收件箱使用 MAIL_RECIVER，已发送使用 MAIL_SENDER；删除仅影响当前用户的视图。
        // 同一封邮件对同一用户可能同时存在收件人与发件人关系（例如发给自己），
        // 因此按列表整体移入回收站，避免 selectOne 命中多条导致异常。
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.in("rel_type", "MAIL_RECIVER", "MAIL_SENDER").eq("source_id", id).eq("target_id", userId);
        List<Rel> rels = mailreciverService.list(qw);
        if (rels.isEmpty()) return false;
        for (Rel rel : rels) {
            rel.setTrashFlag(1);
            mailreciverService.updateById(rel);
        }
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean permanentDelete(Long id, Long userId) {
        // 收件箱/已发送统一按关系删除，物理移除当前用户对该邮件的所有视图记录。
        QueryWrapper<Rel> qw = new QueryWrapper<>();
        qw.in("rel_type", "MAIL_RECIVER", "MAIL_SENDER").eq("source_id", id).eq("target_id", userId);
        return mailreciverService.remove(qw);
    }
}
