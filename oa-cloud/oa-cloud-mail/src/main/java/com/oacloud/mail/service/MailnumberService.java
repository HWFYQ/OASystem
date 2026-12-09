package com.oacloud.mail.service;

import com.oacloud.mail.entity.Mailnumber;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 邮箱账号服务：账号配置存 aoa_user.settings.accounts JSON（不单独建表）。
 */
public interface MailnumberService {

    /** 用户邮箱账号列表（含 SMTP/IMAP 配置摘要） */
    List<Map<String, Object>> getAccountsByUser(Long userId);

    /**
     * 根据用户 ID 和账号 ID 读取单个账号配置（含 SMTP 授权信息）。
     * 账号实际存储在 aoa_user.settings.accounts JSON 中。
     */
    Optional<Mailnumber> findAccountById(Long userId, Long accountId);

    /** 新增邮箱账号（写入 settings.accounts JSON） */
    boolean save(Mailnumber mailnumber);

    /** 更新邮箱账号配置 */
    boolean updateById(Mailnumber mailnumber);

    /** 删除邮箱账号 */
    boolean removeById(Long id);

    /** 设为默认账号（其余账号自动取消默认） */
    boolean setDefault(Long id, Long userId);
}
