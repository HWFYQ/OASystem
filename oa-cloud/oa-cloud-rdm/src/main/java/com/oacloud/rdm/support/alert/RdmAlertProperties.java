package com.oacloud.rdm.support.alert;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 经营预警推送配置。
 *
 * <p>默认 {@code channel=none}，只写站内台账。外部群机器人要显式打开才生效——
 * 一条摘要发错群、发给错的人，比不发出去更难收拾。</p>
 *
 * <p>webhook 地址里带着机器人 key，拿到就能往群里发消息，
 * 所以一律走环境变量，不写在代码和仓库里。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "oa.rdm.alert")
public class RdmAlertProperties {

    /** none（只落台账）/ wecom / ding / both */
    private String channel = "none";

    /**
     * 群里是否带金额。默认 false。
     * 预警金额是项目经营数据，推到群里等于全组可见，默认脱敏。
     */
    private boolean includeAmount = false;

    /** 单次 HTTP 超时，秒 */
    private int timeoutMs = 5000;

    private Wecom wecom = new Wecom();
    private Ding ding = new Ding();

    @Data
    public static class Wecom {
        /** https://qyapi.weixin.qq.com/cgi-bin/webhook/send?key=xxx */
        private String webhook = "";
    }

    @Data
    public static class Ding {
        /** https://oapi.dingtalk.com/robot/send?access_token=xxx */
        private String webhook = "";
        /** 安全设置选"加签"时必填，选了"关键词"或"IP 白名单"可以留空 */
        private String secret = "";
    }

    public boolean wecomEnabled() {
        return ("wecom".equalsIgnoreCase(channel) || "both".equalsIgnoreCase(channel))
                && notBlank(wecom.getWebhook());
    }

    public boolean dingEnabled() {
        return ("ding".equalsIgnoreCase(channel) || "both".equalsIgnoreCase(channel))
                && notBlank(ding.getWebhook());
    }

    private static boolean notBlank(String v) {
        return v != null && !v.isBlank();
    }
}
