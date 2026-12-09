package com.oacloud.rdm.support.alert;

import java.util.List;

/**
 * 预警推送通道。
 *
 * <p>台账（rdm_risk_alert）是事实来源，通道只是通知。所以通道失败一律不向调用方抛异常，
 * 失败的通道要能单独坏、不影响其它通道，也不能让一条发不出去的消息把预警生成整个回滚掉。</p>
 */
public interface AlertPushChannel {

    /** INBOX / WECOM / DING */
    String code();

    /** 是否已配置可用。没配 webhook 就是关的，不算错误 */
    boolean enabled();

    /**
     * 发一条提醒。
     *
     * @param markdown 正文（已脱敏，由调用方决定带不带金额）
     * @param mobiles  需要 @ 的手机号，可为空
     * @param mentionAll 是否 @所有人，谨慎使用
     */
    void send(String markdown, List<String> mobiles, boolean mentionAll);
}
