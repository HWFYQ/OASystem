package com.oacloud.mail.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.oacloud.mail.entity.Content;
import com.oacloud.mail.entity.Inmaillist;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 邮件写操作服务（列表/详情的读取与组装见 MailViewService）。
 */
public interface InmaillistService extends IService<Content> {

    /**
     * 落库一封站内信（aoa_content + aoa_rel）。
     *
     * @param recipientEmails 系统内部收件人：key=用户ID，value=该封邮件投递到的邮箱地址
     *                        （用于按邮箱账号隔离收件箱视图）；外部邮箱不在此列，由 SMTP 通道单独投递
     * @return 邮件 content_id，失败返回 null
     */
    Long sendMail(Inmaillist mail, Map<Long, String> recipientEmails);

    /**
     * 兼容旧调用方（工资条 Feign 等只传用户 ID 的场景）。
     */
    default Long sendMail(Inmaillist mail, List<Long> reciverIds) {
        Map<Long, String> emails = new LinkedHashMap<>();
        if (reciverIds != null) {
            for (Long id : reciverIds) {
                if (id != null) emails.put(id, null);
            }
        }
        return sendMail(mail, emails);
    }

    boolean deleteMail(Long id, Long userId);

    /**
     * 从回收站彻底删除邮件：物理删除当前用户与该邮件的所有关系记录。
     * 其他用户的关系以及邮件内容不受影响。
     */
    boolean permanentDelete(Long id, Long userId);
}
