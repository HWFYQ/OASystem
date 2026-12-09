package com.oacloud.ai.service;

import com.oacloud.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * 通用模型调用：按数据库里的 AI 配置构建一次性的 ChatModel 并生成文本。
 *
 * <p>与 {@link AiAssistantService} 内的对话链路共用同一套配置，
 * 但不共享会话历史——供 RAG 问答等「一次性生成」场景复用，避免重复造模型构建代码。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiCompletionService {

    /** AI 运行配置：每次生成都按数据库里的最新配置新建模型客户端，改完配置不用重启 */
    private final AiConfigService aiConfigService;

    /**
     * 生成文本：systemPrompt 给角色与输出约束，userPrompt 是本次问题。
     *
     * @param systemPrompt 系统提示词，null 按空串处理
     * @param userPrompt   用户问题，null 按空串处理
     * @return 模型返回的非空文本
     * @throws BusinessException AI 未配置或模型返回空内容时抛出
     */
    public String complete(String systemPrompt, String userPrompt) {
        AiConfigService.RuntimeConfig config = aiConfigService.runtimeConfig(); // 取数据库里当前生效的 AI 配置
        // 地址、Key、模型任一缺失都视为未配置，直接提示管理员，避免发一个必然失败的请求
        if (!config.ready()) throw new BusinessException("AI 服务尚未完成配置，请联系系统管理员");

        // 每次调用都按当前配置新建请求工厂与 ChatModel，管理员改完配置无需重启服务
        // 连接和读取都用同一个超时秒数，防止模型卡住把业务线程占满
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory(); // 底层 HTTP 请求工厂，用来设超时
        factory.setConnectTimeout(Duration.ofSeconds(config.timeoutSeconds())); // 建连超时：连不上模型服务最多等这么久
        factory.setReadTimeout(Duration.ofSeconds(config.timeoutSeconds())); // 读超时：模型迟迟不返回内容时最多等这么久

        // OpenAI 兼容协议：baseUrl + /chat/completions，API Key 由 OpenAiApi 放进 Authorization 头
        OpenAiApi openAiApi = OpenAiApi.builder() // builder() 起一个构造器，逐项填接口参数
                .baseUrl(config.baseUrl()) // 模型服务的根地址，例如 https://xxx/v1
                .apiKey(config.apiKey()) // 密钥，框架自动加到 Authorization 请求头里
                .completionsPath("/chat/completions") // 补全接口路径，拼在 baseUrl 后面
                .restClientBuilder(RestClient.builder().requestFactory(factory)) // 让底层用上面配好超时的请求工厂
                .build(); // 组装完成，得到接口客户端

        OpenAiChatModel chatModel = OpenAiChatModel.builder() // 再包一层聊天模型，把接口客户端和默认参数绑在一起
                .openAiApi(openAiApi) // 使用上面建好的接口客户端
                .defaultOptions(OpenAiChatOptions.builder() // 默认参数：模型名、随机度、最长输出
                        .model(config.model()) // 用哪个模型，例如 glm-4-flash
                        .temperature(config.temperature()) // 温度，越高回答越发散
                        .maxTokens(config.maxTokens()) // 单次最多生成多少 token
                        .build())
                .build();

        // 组装 system（角色/输出约束）+ user（本次问题）后同步调用；空答案统一转成业务异常
        // 同步调用非流式：一次拿完整答案，适合 RAG 这类「拿到结果再拼回复」的场景
        String answer = ChatClient.builder(chatModel) // 用上面的模型建对话客户端
                .build()
                .prompt() // 开始拼一次请求
                .system(systemPrompt == null ? "" : systemPrompt) // 系统提示词，null 按空串传
                .user(userPrompt == null ? "" : userPrompt) // 用户问题，null 按空串传
                .call() // 真正发出请求并等结果（阻塞）
                .content(); // 取出模型返回的文本正文
        // 空答案按失败处理，调用方就会提示重试，而不是把空白内容写进知识库回答
        if (answer == null || answer.isBlank()) throw new BusinessException("模型返回内容为空");
        return answer; // 返回非空文本给调用方
    }
}
