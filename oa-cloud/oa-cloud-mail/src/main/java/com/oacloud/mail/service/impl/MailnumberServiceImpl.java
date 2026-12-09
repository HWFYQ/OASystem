package com.oacloud.mail.service.impl;

import com.oacloud.mail.entity.Mailnumber;
import com.oacloud.mail.entity.User;
import com.oacloud.mail.mapper.UserMapper;
import com.oacloud.mail.service.MailnumberService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 邮箱账号实现：账号配置存 aoa_user.settings.accounts JSON，
 * 公司邮箱作为固定内置账号（id=0）始终参与账号列表。
 */
// @Service：注册为业务 Bean；@RequiredArgsConstructor：为 final 字段生成构造器注入
@Service
@RequiredArgsConstructor
public class MailnumberServiceImpl implements MailnumberService {

    /** 用户 Mapper（settings JSON 读写） */
    private final UserMapper userMapper;

    /**
     * 账号列表：内置公司账号 + settings.accounts，统一字段名与默认值，
     * 默认账号口径：有手动默认则手动优先，否则内置公司邮箱为默认。
     */
    @Override
    public List<Map<String, Object>> getAccountsByUser(Long userId) {
        User u = userMapper.selectById(userId);
        List<Map<String, Object>> accounts = extractAccounts(u);

        // 公司邮箱作为固定内置账号（id=0）始终可切换，外部/个人账号仍可继续添加
        Map<String, Object> company = buildCompanyAccount(u);
        boolean hasManualDefault = accounts.stream()
                .anyMatch(a -> Long.valueOf(1L).equals(toLong(a.get("isDefault"))));
        if (company != null) {
            if (hasManualDefault) {
                company.put("isDefault", 0);
            } else {
                company.put("isDefault", 1);
                // 没有手动默认时，统一把手动账号设为非默认，避免前端出现多个默认星标
                for (Map<String, Object> a : accounts) a.put("isDefault", 0);
            }
        }

        List<Map<String, Object>> result = new ArrayList<>();
        if (company != null) result.add(company);
        for (Map<String, Object> a : accounts) {
            Map<String, Object> m = new HashMap<>(a);
            // 统一字段名兼容旧前端
            if (m.get("mailNumberId") == null && a.get("id") != null) {
                m.put("mailNumberId", a.get("id"));
            }
            if (m.get("mailUserId") == null) m.put("mailUserId", userId);
            // 确保新增字段有默认值，前端不用判空
            if (m.get("external") == null) m.put("external", 0);
            if (m.get("smtpHost") == null) m.put("smtpHost", "smtp.qq.com");
            if (m.get("smtpPort") == null) m.put("smtpPort", 465);
            if (m.get("smtpSsl") == null) m.put("smtpSsl", 1);
            if (m.get("imapHost") == null) m.put("imapHost", defaultImapHost(toString(m.get("smtpHost"))));
            if (m.get("imapPort") == null) m.put("imapPort", 993);
            if (m.get("imapSsl") == null) m.put("imapSsl", 1);
            if (m.get("receiveEnabled") == null) m.put("receiveEnabled", 0);
            result.add(m);
        }
        return result;
    }

    @Override
    public Optional<Mailnumber> findAccountById(Long userId, Long accountId) {
        if (userId == null || accountId == null) {
            return Optional.empty();
        }
        // id=0 是内置公司邮箱账号
        if (accountId == 0L) {
            User u = userMapper.selectById(userId);
            Mailnumber company = buildCompanyMailnumber(u);
            return company == null ? Optional.empty() : Optional.of(company);
        }
        User u = userMapper.selectById(userId);
        for (Map<String, Object> a : extractAccounts(u)) {
            Long aid = toLong(a.get("id") != null ? a.get("id") : a.get("mailNumberId"));
            if (accountId.equals(aid)) {
                return Optional.of(toMailnumber(a, userId));
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean save(Mailnumber mailnumber) {
        Long userId = mailnumber.getMailUserId();
        if (userId == null) return false;
        User u = userMapper.selectById(userId);
        Map<String, Object> settings = (u != null && u.getSettings() != null) ? new HashMap<>(u.getSettings()) : new HashMap<>();
        List<Map<String, Object>> accounts = extractAccountsRaw(settings);

        Long newId = mailnumber.getMailNumberId() != null ? mailnumber.getMailNumberId() : System.currentTimeMillis();
        Map<String, Object> acc = new HashMap<>();
        acc.put("id", newId);
        acc.put("mailNumberId", newId);
        acc.put("mailNumberAccount", mailnumber.getMailNumberAccount());
        acc.put("mailNumberPwd", mailnumber.getMailNumberPwd());
        acc.put("mailNumberType", mailnumber.getMailNumberType());
        acc.put("status", mailnumber.getStatus());
        acc.put("mailNumberDes", mailnumber.getMailNumberDes());
        acc.put("external", toExternal(mailnumber.getExternal()));
        acc.put("smtpHost", blankToDefault(mailnumber.getSmtpHost(), "smtp.qq.com"));
        acc.put("smtpPort", mailnumber.getSmtpPort() != null ? mailnumber.getSmtpPort() : 465);
        acc.put("smtpSsl", toIntOrDefault(mailnumber.getSmtpSsl(), 1));
        acc.put("smtpPwd", mailnumber.getSmtpPwd());
        acc.put("imapHost", blankToDefault(mailnumber.getImapHost(), defaultImapHost(mailnumber.getSmtpHost())));
        acc.put("imapPort", mailnumber.getImapPort() != null ? mailnumber.getImapPort() : 993);
        acc.put("imapSsl", toIntOrDefault(mailnumber.getImapSsl(), 1));
        acc.put("receiveEnabled", toIntOrDefault(mailnumber.getReceiveEnabled(), 0));
        boolean isDefault = mailnumber.getIsDefault() != null && mailnumber.getIsDefault() == 1L;
        if (isDefault) {
            // 取消其他默认
            for (Map<String, Object> a : accounts) a.put("isDefault", 0);
        } else if (accounts.isEmpty()) {
            isDefault = true;
        }
        acc.put("isDefault", isDefault ? 1 : 0);
        acc.put("mailUserId", userId);
        accounts.add(acc);
        settings.put("accounts", accounts);
        return updateSettings(userId, settings);
    }

    @Override
    public boolean updateById(Mailnumber mailnumber) {
        Long userId = mailnumber.getMailUserId();
        Long id = mailnumber.getMailNumberId();
        if (userId == null || id == null) return false;
        User u = userMapper.selectById(userId);
        Map<String, Object> settings = (u != null && u.getSettings() != null) ? new HashMap<>(u.getSettings()) : new HashMap<>();
        List<Map<String, Object>> accounts = extractAccountsRaw(settings);
        boolean found = false;
        for (Map<String, Object> a : accounts) {
            Long aid = toLong(a.get("id") != null ? a.get("id") : a.get("mailNumberId"));
            if (aid != null && aid.equals(id)) {
                found = true;
                if (mailnumber.getMailNumberAccount() != null) a.put("mailNumberAccount", mailnumber.getMailNumberAccount());
                if (mailnumber.getMailNumberPwd() != null) a.put("mailNumberPwd", mailnumber.getMailNumberPwd());
                if (mailnumber.getMailNumberType() != null) a.put("mailNumberType", mailnumber.getMailNumberType());
                if (mailnumber.getStatus() != null) a.put("status", mailnumber.getStatus());
                if (mailnumber.getMailNumberDes() != null) a.put("mailNumberDes", mailnumber.getMailNumberDes());
                if (mailnumber.getExternal() != null) a.put("external", toExternal(mailnumber.getExternal()));
                if (mailnumber.getSmtpHost() != null) a.put("smtpHost", mailnumber.getSmtpHost());
                if (mailnumber.getSmtpPort() != null) a.put("smtpPort", mailnumber.getSmtpPort());
                if (mailnumber.getSmtpSsl() != null) a.put("smtpSsl", mailnumber.getSmtpSsl());
                if (mailnumber.getSmtpPwd() != null) a.put("smtpPwd", mailnumber.getSmtpPwd());
                if (mailnumber.getImapHost() != null) a.put("imapHost", mailnumber.getImapHost());
                if (mailnumber.getImapPort() != null) a.put("imapPort", mailnumber.getImapPort());
                if (mailnumber.getImapSsl() != null) a.put("imapSsl", mailnumber.getImapSsl());
                if (mailnumber.getReceiveEnabled() != null) a.put("receiveEnabled", mailnumber.getReceiveEnabled());
                if (mailnumber.getIsDefault() != null) {
                    boolean isDef = mailnumber.getIsDefault() == 1L;
                    if (isDef) {
                        for (Map<String, Object> other : accounts) other.put("isDefault", 0);
                    }
                    a.put("isDefault", isDef ? 1 : 0);
                }
                a.put("mailUserId", userId);
                break;
            }
        }
        if (!found) return false;
        settings.put("accounts", accounts);
        return updateSettings(userId, settings);
    }

    @Override
    public boolean removeById(Long id) {
        // 全表扫描用户找 accounts 里的该 id（OA 场景用户数不大，可以接受）
        List<User> users = userMapper.selectList(null);
        for (User u : users) {
            List<Map<String, Object>> accounts = extractAccounts(u);
            for (Map<String, Object> a : accounts) {
                Long aid = toLong(a.get("id") != null ? a.get("id") : a.get("mailNumberId"));
                if (aid != null && aid.equals(id)) {
                    return removeByIdAndUser(id, u.getUserId());
                }
            }
        }
        return false;
    }

    /**
     * 由于 removeById 接口签名无 userId，我们提供重载给 Controller 直接调用。
     */
    public boolean removeByIdAndUser(Long id, Long userId) {
        if (userId == null || id == null) return false;
        // id=0 是内置公司邮箱，不可删除
        if (id == 0L) return false;
        User u = userMapper.selectById(userId);
        Map<String, Object> settings = (u != null && u.getSettings() != null) ? new HashMap<>(u.getSettings()) : new HashMap<>();
        List<Map<String, Object>> accounts = extractAccountsRaw(settings);
        accounts.removeIf(a -> {
            Long aid = toLong(a.get("id") != null ? a.get("id") : a.get("mailNumberId"));
            return aid != null && aid.equals(id);
        });
        settings.put("accounts", accounts);
        return updateSettings(userId, settings);
    }

    @Override
    public boolean setDefault(Long id, Long userId) {
        if (userId == null || id == null) return false;
        User u = userMapper.selectById(userId);
        Map<String, Object> settings = (u != null && u.getSettings() != null) ? new HashMap<>(u.getSettings()) : new HashMap<>();
        List<Map<String, Object>> accounts = extractAccountsRaw(settings);
        for (Map<String, Object> a : accounts) {
            Long aid = toLong(a.get("id") != null ? a.get("id") : a.get("mailNumberId"));
            if (aid != null && aid.equals(id)) {
                a.put("isDefault", 1);
            } else {
                a.put("isDefault", 0);
            }
        }
        settings.put("accounts", accounts);
        return updateSettings(userId, settings);
    }

    // ===== helpers =====

    private boolean updateSettings(Long userId, Map<String, Object> settings) {
        com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<User> uw = new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<>();
        uw.eq("user_id", userId);
        User u = new User();
        u.setSettings(settings);
        int rows = userMapper.update(u, uw);
        boolean ok = rows > 0;
        if (ok) syncPersonalMail(userId, settings);
        return ok;
    }

    /**
     * 把 settings.accounts 中第一个外部/个人邮箱同步到 aoa_user.personal_mail，
     * 使用户管理、员工信息、通讯录等统一字段都能显示。
     * 没有外部账号时，personal_mail 会被清空。
     */
    private void syncPersonalMail(Long userId, Map<String, Object> settings) {
        String personal = null;
        for (Map<String, Object> a : extractAccountsRaw(settings)) {
            if (toIntOrDefault(toInteger(a.get("external")), 0) == 1) {
                personal = blankToNull(toString(a.get("mailNumberAccount")));
                if (personal != null) break;
            }
        }
        com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<User> uw =
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<>();
        uw.eq("user_id", userId).set("personal_mail", personal);
        userMapper.update(null, uw);
    }

    /**
     * 构建内置公司邮箱账号（id=0），数据来源 aoa_user.company_email，不存 settings。
     */
    private Map<String, Object> buildCompanyAccount(User u) {
        String email = u == null ? null : blankToNull(u.getCompanyEmail());
        if (email == null) return null;
        Map<String, Object> m = new HashMap<>();
        m.put("id", 0L);
        m.put("mailNumberId", 0L);
        m.put("mailNumberAccount", email);
        m.put("mailNumberDes", "公司邮箱");
        m.put("mailNumberType", 1L);
        m.put("status", 1L);
        m.put("mailUserId", u.getUserId());
        m.put("isDefault", 0);
        m.put("external", 0);
        m.put("smtpHost", "smtp.qq.com");
        m.put("smtpPort", 465);
        m.put("smtpSsl", 1);
        m.put("smtpPwd", null);
        m.put("imapHost", "imap.qq.com");
        m.put("imapPort", 993);
        m.put("imapSsl", 1);
        m.put("receiveEnabled", 0);
        return m;
    }

    private Mailnumber buildCompanyMailnumber(User u) {
        String email = u == null ? null : blankToNull(u.getCompanyEmail());
        if (email == null) return null;
        Mailnumber m = new Mailnumber();
        m.setMailNumberId(0L);
        m.setMailUserId(u.getUserId());
        m.setMailNumberAccount(email);
        m.setMailNumberDes("公司邮箱");
        m.setMailNumberType(1L);
        m.setStatus(1L);
        m.setIsDefault(1L);
        m.setExternal(0);
        m.setSmtpHost("smtp.qq.com");
        m.setSmtpPort(465);
        m.setSmtpSsl(1);
        m.setImapHost("imap.qq.com");
        m.setImapPort(993);
        m.setImapSsl(1);
        m.setReceiveEnabled(0);
        return m;
    }

    private String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractAccounts(User u) {
        if (u == null || u.getSettings() == null) return new ArrayList<>();
        Object acc = u.getSettings().get("accounts");
        if (acc == null) return new ArrayList<>();
        try {
            return (List<Map<String, Object>>) acc;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractAccountsRaw(Map<String, Object> settings) {
        if (settings == null) return new ArrayList<>();
        Object acc = settings.get("accounts");
        if (acc == null) return new ArrayList<>();
        try {
            return (List<Map<String, Object>>) acc;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private Mailnumber toMailnumber(Map<String, Object> a, Long userId) {
        Mailnumber m = new Mailnumber();
        m.setMailNumberId(toLong(a.get("id") != null ? a.get("id") : a.get("mailNumberId")));
        m.setMailUserId(userId);
        m.setMailNumberAccount(toString(a.get("mailNumberAccount")));
        m.setMailNumberPwd(toString(a.get("mailNumberPwd")));
        m.setMailNumberType(toLong(a.get("mailNumberType")));
        m.setStatus(toLong(a.get("status")));
        m.setMailNumberDes(toString(a.get("mailNumberDes")));
        m.setIsDefault(toLong(a.get("isDefault")));
        m.setExternal(toIntOrDefault(toInteger(a.get("external")), 0));
        m.setSmtpHost(blankToDefault(toString(a.get("smtpHost")), "smtp.qq.com"));
        m.setSmtpPort(toIntOrDefault(toInteger(a.get("smtpPort")), 465));
        m.setSmtpSsl(toIntOrDefault(toInteger(a.get("smtpSsl")), 1));
        m.setSmtpPwd(toString(a.get("smtpPwd")));
        m.setImapHost(blankToDefault(toString(a.get("imapHost")), defaultImapHost(m.getSmtpHost())));
        m.setImapPort(toIntOrDefault(toInteger(a.get("imapPort")), 993));
        m.setImapSsl(toIntOrDefault(toInteger(a.get("imapSsl")), 1));
        m.setReceiveEnabled(toIntOrDefault(toInteger(a.get("receiveEnabled")), 0));
        return m;
    }

    /** 从 SMTP 域名推导 IMAP 域名：smtp.qq.com → imap.qq.com */
    private String defaultImapHost(String smtpHost) {
        if (smtpHost != null && smtpHost.startsWith("smtp.")) {
            return "imap." + smtpHost.substring("smtp.".length());
        }
        return "imap.qq.com";
    }

    private Long toLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).longValue();
        try { return Long.valueOf(o.toString()); } catch (Exception e) { return null; }
    }

    private Integer toInteger(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.valueOf(o.toString()); } catch (Exception e) { return null; }
    }

    private int toIntOrDefault(Integer v, int def) {
        return v != null ? v : def;
    }

    private int toExternal(Integer v) {
        if (v == null) return 0;
        return (v == 1 || Boolean.TRUE.equals(v)) ? 1 : 0;
    }

    private String toString(Object o) {
        return o == null ? null : o.toString();
    }

    private String blankToDefault(String s, String def) {
        return (s == null || s.isBlank()) ? def : s.trim();
    }
}
