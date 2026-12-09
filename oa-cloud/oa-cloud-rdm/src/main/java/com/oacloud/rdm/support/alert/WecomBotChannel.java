package com.oacloud.rdm.support.alert;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 企业微信群机器人。
 *
 * <p>用 text 而不是 markdown：企微的 markdown 消息不支持 @人，
 * 要精准提醒到责任人只能用 text + mentioned_mobile_list。
 * 排版靠换行和符号，不靠语法。</p>
 */
@Slf4j
@Component
public class WecomBotChannel extends AbstractWebhookChannel {

    public WecomBotChannel(RdmAlertProperties properties) {
        super(properties);
    }

    @Override
    public String code() {
        return "WECOM";
    }

    @Override
    public boolean enabled() {
        return properties.wecomEnabled();
    }

    @Override
    public void send(String content, List<String> mobiles, boolean mentionAll) {
        Map<String, Object> text = new LinkedHashMap<>();
        text.put("content", content);
        if (mobiles != null && !mobiles.isEmpty()) {
            text.put("mentioned_mobile_list", mobiles);
        } else if (mentionAll) {
            text.put("mentioned_mobile_list", List.of("@all"));
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("msgtype", "text");
        body.put("text", text);

        postJson(properties.getWecom().getWebhook(), body);
    }
}
