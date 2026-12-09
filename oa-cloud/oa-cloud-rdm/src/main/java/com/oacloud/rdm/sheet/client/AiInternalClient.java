package com.oacloud.rdm.sheet.client;

import com.oacloud.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 调用 {@code oa-cloud-ai} 的一次性文本生成接口。
 *
 * <p>为什么走 HTTP 而不是复用 Spring AI 客户端：模型配置（ai.*）只归 AI 服务管，
 * 表格服务不该自己再建一套模型连接——否则"改一次配置要改两个地方"，
 * 而且 Key 会散落到多个服务的进程里。</p>
 *
 * <p>不创建会话、不落 ai_message：AI 字段与公式生成是系统调用，
 * 混进用户的对话历史只会让人困惑。</p>
 */
@Slf4j
@Component
public class AiInternalClient {

    private final String aiUrl;
    private final RestClient restClient;

    public AiInternalClient(@Value("${oa.sheet.ai-url}") String aiUrl) {
        this.aiUrl = aiUrl;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        // 模型推理慢，读超时给足；单次调用超时由 AI 服务自己的 ai.timeoutSeconds 兜底
        factory.setReadTimeout(Duration.ofSeconds(90));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /** 生成文本；AI 服务未配置/超时/返回空都抛业务异常，调用方负责降级 */
    public String generate(Long userId, String systemPrompt, String userPrompt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("systemPrompt", systemPrompt);
        body.put("userPrompt", userPrompt);
        try {
            Map<?, ?> resp = restClient.post()
                    .uri(aiUrl + "/api/ai/internal/generate")
                    .header("X-User-Id", String.valueOf(userId))
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            if (resp == null) throw new BusinessException("AI 服务未返回内容");
            Object data = resp.get("data");
            if (!(data instanceof Map<?, ?> m) || m.get("text") == null) {
                Object msg = resp.get("msg");
                throw new BusinessException(msg == null ? "AI 服务返回格式异常" : String.valueOf(msg));
            }
            return String.valueOf(m.get("text"));
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("[sheet] 调用 AI 服务失败 userId={} err={}", userId, e.getMessage());
            throw new BusinessException("AI 调用失败：" + e.getMessage());
        }
    }

    /**
     * 登记事件触发（幂等）：AI 服务侧异步执行 Agent 分析，本调用毫秒级返回。
     * AI 服务不可用时返回 false——触发是锦上添花，绝不能影响预警生成主流程。
     */
    public boolean registerTrigger(Long userId, String type, String bizKey, String title, Map<String, Object> payload) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        body.put("bizKey", bizKey);
        body.put("title", title);
        body.put("payload", payload == null ? Map.of() : payload);
        try {
            Map<?, ?> resp = restClient.post()
                    .uri(aiUrl + "/api/ai/internal/triggers")
                    .header("X-User-Id", String.valueOf(userId))
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            return resp != null && Boolean.TRUE.equals(resp.get("success"));
        } catch (Exception e) {
            log.warn("[alert] 登记事件触发失败 bizKey={} err={}", bizKey, e.getMessage());
            return false;
        }
    }
}
