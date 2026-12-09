package com.oacloud.rdm.service;

import com.oacloud.api.mail.MailClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 研发业务站内信通知。
 *
 * <p>统一走邮件服务的站内信（inMail*），与流程待办通知同一通道，用户在「邮件/站内信」里看到。
 * 通知是旁路：发送失败只记日志，绝不影响业务流转（邮件服务不可用时研发流程照常走）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RdmNotifyService {

    private final MailClient mailClient;

    @Value("${oa.rdm.notify.enabled:true}")
    private boolean enabled;

    /**
     * 发送站内信
     *
     * @param from   发起人（不会收到自己发的通知）
     * @param to     接收人
     * @param title  标题
     * @param content 正文
     */
    public void send(Long from, Collection<Long> to, String title, String content) {
        if (!enabled) return;
        List<String> ids = new ArrayList<>();
        if (to != null) {
            for (Long uid : to) {
                if (uid == null) continue;
                if (from != null && from.equals(uid)) continue;
                String s = String.valueOf(uid);
                if (!ids.contains(s)) ids.add(s);
            }
        }
        if (ids.isEmpty()) return;
        try {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("inMailTitle", title);
            params.put("inMailContent", content);
            if (from != null) params.put("inMailPushUserId", from);
            params.put("reciverIds", ids);
            mailClient.sendMail(params);
        } catch (Exception e) {
            log.warn("研发站内信发送失败（业务已生效）title={} to={} reason={}", title, ids, e.getMessage());
        }
    }
}
