package com.oacloud.rdm.support.alert;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 把一条提醒分发到所有启用的外部通道。
 *
 * <p>通道之间互相独立：企微挂了不影响钉钉，两个都挂也不影响台账落库。
 * 返回结果里带成功通道和失败原因，供 rdm_risk_alert.push_channel / push_error 记录。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AlertPushDispatcher {

    private final List<AlertPushChannel> channels;
    private final RdmAlertProperties properties;

    /** 没有任何外部通道启用时，调用方可以整段跳过，省一次数据库往返 */
    public boolean anyEnabled() {
        return channels.stream().anyMatch(AlertPushChannel::enabled);
    }

    /** 当前启用的通道码，调用方用来算「还缺哪些通道没推」 */
    public List<String> enabledCodes() {
        return channels.stream().filter(AlertPushChannel::enabled)
                .map(AlertPushChannel::code).toList();
    }

    public PushResult push(String content, List<String> mobiles, boolean mentionAll) {
        return push(content, mobiles, mentionAll, null);
    }

    /**
     * onlyCodes 非空时只推这些通道。
     * 补推场景下必须指定：早上企微已推成功、中午新启用钉钉，
     * 不能把企微再发一遍——重复消息比不发更伤机器人。
     */
    public PushResult push(String content, List<String> mobiles, boolean mentionAll, List<String> onlyCodes) {
        PushResult result = new PushResult();
        for (AlertPushChannel channel : channels) {
            if (!channel.enabled()) continue;
            if (onlyCodes != null && !onlyCodes.contains(channel.code())) continue;
            try {
                channel.send(content, mobiles, mentionAll);
                result.succeeded.add(channel.code());
            } catch (Exception e) {
                /* 通道失败只记不抛：一条消息发不出去，不该让预警生成本身回滚 */
                result.failed.add(channel.code());
                result.error = channel.code() + "：" + e.getMessage();
                log.warn("预警推送失败，通道 {}：{}", channel.code(), e.getMessage());
            }
        }
        return result;
    }

    public boolean includeAmount() {
        return properties.isIncludeAmount();
    }

    @Getter
    public static class PushResult {
        private final List<String> succeeded = new ArrayList<>();
        private final List<String> failed = new ArrayList<>();
        private String error;

        public boolean anySuccess() {
            return !succeeded.isEmpty();
        }

        /** 形如 "WECOM,DING"，直接写进 push_channel */
        public String channelCodes() {
            return String.join(",", succeeded);
        }
    }
}
