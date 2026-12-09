package com.oacloud.rdm.support.alert;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 钉钉群自定义机器人。
 *
 * <p>钉钉强制安全设置，加签模式下要把 {@code timestamp + "\n" + secret} 做 HmacSHA256
 * 再拼回 URL。漏了这步会一直报 310000 sign not match，而 HTTP 状态码仍是 200。</p>
 */
@Slf4j
@Component
public class DingBotChannel extends AbstractWebhookChannel {

    public DingBotChannel(RdmAlertProperties properties) {
        super(properties);
    }

    @Override
    public String code() {
        return "DING";
    }

    @Override
    public boolean enabled() {
        return properties.dingEnabled();
    }

    @Override
    public void send(String content, List<String> mobiles, boolean mentionAll) {
        Map<String, Object> text = new LinkedHashMap<>();
        text.put("content", content);

        Map<String, Object> at = new LinkedHashMap<>();
        if (mobiles != null && !mobiles.isEmpty()) {
            at.put("atMobiles", mobiles);
        }
        at.put("isAtAll", mentionAll && (mobiles == null || mobiles.isEmpty()));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("msgtype", "text");
        body.put("text", text);
        body.put("at", at);

        postJson(signedUrl(), body);
    }

    /** 配了 secret 就加签，没配就是关键词或 IP 白名单模式 */
    private String signedUrl() {
        String url = properties.getDing().getWebhook();
        String secret = properties.getDing().getSecret();
        if (secret == null || secret.isBlank()) {
            return url;
        }
        try {
            String timestamp = String.valueOf(System.currentTimeMillis());
            String stringToSign = timestamp + "\n" + secret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String sign = URLEncoder.encode(
                    Base64.getEncoder().encodeToString(mac.doFinal(stringToSign.getBytes(StandardCharsets.UTF_8))),
                    StandardCharsets.UTF_8);
            return url + (url.contains("?") ? "&" : "?") + "timestamp=" + timestamp + "&sign=" + sign;
        } catch (Exception e) {
            throw new IllegalStateException("钉钉加签失败：" + e.getMessage(), e);
        }
    }
}
