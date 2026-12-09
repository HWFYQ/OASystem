package com.oacloud.api.ai;

import com.oacloud.common.result.R;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.Map;

/**
 * AI 服务 Feign 接口（供其它微服务做一次性文本生成，如 Agent 自动催办）。
 *
 * <p>注意：这里走的是 <code>/api/ai/internal/generate</code>，它只做一次补全、<b>不落会话记录</b>，
 * 避免把系统自动产生的文本塞进用户自己的 AI 对话历史里。</p>
 */
// @FeignClient：声明式远程调用客户端
//   name = 目标服务名 oa-cloud-ai（Nacos 服务发现）
//   path = 目标服务 context-path /ai
@FeignClient(name = "oa-cloud-ai", path = "/ai")
public interface AiClient {

    /**
     * 一次性文本生成
     *
     * @param userId 调用身份（用于权限与配额归属；@RequestHeader 显式写入 X-User-Id 请求头，
     *               因 Feign 服务间调用不会自动透传请求头）
     * @param request { systemPrompt, userPrompt }
     * @return 生成的文本内容
     */
    // @PostMapping：映射 HTTP POST 请求；@RequestBody 把参数序列化为 JSON 请求体
    @PostMapping("/api/ai/internal/generate")
    R<Map<String, Object>> generate(@RequestHeader("X-User-Id") Long userId,
                                    @RequestBody Map<String, Object> request);
}
