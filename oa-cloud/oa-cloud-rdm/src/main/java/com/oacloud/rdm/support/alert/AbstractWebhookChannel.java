package com.oacloud.rdm.support.alert;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * Webhook 通道的公共部分：发 JSON、读 errcode、把失败翻译成人能看懂的话。
 *
 * <p>用 JDK 自带的 HttpClient，不额外引依赖。这条链路只在每天 08:30 跑一次，
 * 不需要连接池也不需要重试编排，简单比强大重要。</p>
 */
@Slf4j
abstract class AbstractWebhookChannel implements AlertPushChannel {

    protected final ObjectMapper objectMapper = new ObjectMapper();
    protected final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    protected final RdmAlertProperties properties;

    protected AbstractWebhookChannel(RdmAlertProperties properties) {
        this.properties = properties;
    }

    /**
     * POST 一个 JSON，并把企微/钉钉的 errcode 校验掉。
     *
     * <p>两家都用 {@code {"errcode":0,"errmsg":"ok"}} 这种结构，所以能共用。
     * 注意 HTTP 200 不等于发送成功——限流、key 失效都是 200 + 非 0 errcode。</p>
     */
    protected void postJson(String url, Map<String, Object> body) {
        try {
            String json = objectMapper.writeValueAsString(body);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(properties.getTimeoutMs()))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("HTTP " + response.statusCode() + "：" + brief(response.body()));
            }
            JsonNode node = objectMapper.readTree(response.body());
            int errcode = node.path("errcode").asInt(0);
            if (errcode != 0) {
                /* 45009 是限流，提醒运维是 20 条/分钟打满了，而不是配置写错了 */
                String hint = errcode == 45009 ? "（触发限流，单机器人 20 条/分钟）" : "";
                throw new IllegalStateException("errcode " + errcode + hint + "："
                        + node.path("errmsg").asText(""));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("推送被中断", e);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("推送异常：" + describe(e), e);
        }
    }

    /**
     * 连不上时 {@code getMessage()} 常常是 null（ConnectException、ConnectTimeoutException 都是），
     * 只记 null 等于没记。退化成类名，至少能看出是连不上还是超时。
     */
    private static String describe(Exception e) {
        if (e instanceof java.net.ConnectException) return "连不上（ConnectException）";
        if (e instanceof java.net.http.HttpConnectTimeoutException) return "连接超时";
        if (e instanceof java.net.http.HttpTimeoutException) return "请求超时";
        String msg = e.getMessage();
        return (msg == null || msg.isBlank()) ? e.getClass().getSimpleName() : msg;
    }

    private static String brief(String body) {
        if (body == null) return "";
        return body.length() > 200 ? body.substring(0, 200) + "..." : body;
    }
}
