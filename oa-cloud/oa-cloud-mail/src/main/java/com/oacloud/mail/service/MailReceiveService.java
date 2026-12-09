package com.oacloud.mail.service;

import com.oacloud.mail.entity.Mailnumber;

import java.util.List;

/**
 * 外部邮件收取：用 IMAP 把外部邮箱收到的邮件拉回系统收件箱。
 *
 * <p>落库方式与站内信保持一致（aoa_content + aoa_rel），因此收件箱、
 * 未读、星标、按邮箱账号切换视图等能力对外部邮件同样生效。
 * 外部发件人不是系统用户，content.user_id 留空，发件人信息写入
 * content.extra.{fromEmail, fromUserName}。
 */
public interface MailReceiveService {

    /**
     * 拉取指定用户的指定邮箱账号。
     *
     * @param userId    系统用户ID
     * @param accountId 邮箱账号ID（settings.accounts[].id）
     */
    ReceiveResult receive(Long userId, Long accountId);

    /** 遍历所有用户下开启收信的账号，逐个拉取（定时任务调用） */
    List<ReceiveResult> receiveAll();

    /** 测试 IMAP 连接是否可用（账号编辑页「测试收信」用） */
    boolean testConnection(Mailnumber account);
}
