package com.oacloud.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI 主模型（文本对话 / 工具调用 / 智能体）的兜底配置。
 *
 * <p>实际运行时以数据库 {@code aoa_system_setting} 中 {@code ai.*} 的配置为准，
 * 这里只在数据库没有对应配置时提供默认值。</p>
 *
 * <p>{@code record} 是 Java 17 的「只读数据类」写法：圆括号里列出的就是我全部字段，
 * 编译器自动生成构造器、getter（名字就是字段名，如 {@code apiKey()}）和 equals/hashCode，
 * 所以下面类体里只需要补一个业务方法 {@link #configured()}。</p>
 */
// prefix 是配置前缀。圆括号里按顺序是：密钥、接口地址、模型名、温度、单次最多生成的 token 数
@ConfigurationProperties(prefix = "oa.ai.model")
public record AiModelProperties(String apiKey, String baseUrl, String model, Double temperature, Integer maxTokens) {
    /** 判断密钥是否已填写，没填就不能调用模型。 */
    public boolean configured() {
        // isBlank 把 null、空串、纯空格都当成没填写
        return apiKey != null && !apiKey.isBlank();
    }
}
