package com.oacloud.ai.config;

import com.oacloud.ai.tool.McpOaTools;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MCP Server 装配。
 *
 * <p>先说 MCP 是什么：Model Context Protocol，一个"给 AI 客户端（如 Claude Desktop、IDE 插件）
 * 用标准协议调用外部系统能力"的开放标准。打开这里之后，外部 AI 客户端就能通过 {@code /mcp} 地址
 * 调用本 OA 系统暴露的只读工具（查流程、查待办等），不用为每个客户端单独写对接代码。</p>
 *
 * <p>Spring AI 的 MCP WebMVC starter 负责协议层（{@code /mcp} 的 SSE 与消息端点），
 * 这里只把 {@link McpOaTools} 上标注了 {@code @Tool} 的方法注册成工具回调——
 * 也就是"哪些 Java 方法可以被外部 AI 当成工具调用"。</p>
 *
 * <p>整体由 {@code oa.ai.mcp.enabled} 控制：为 false 时本配置类与
 * {@link McpOaTools} 都不会被创建，服务行为与接入前完全一致。
 * {@code @ConditionalOnProperty} 就是"配置项等于指定值时才装配这个 Bean"的开关注解。</p>
 */
@Configuration
@ConditionalOnProperty(prefix = "oa.ai.mcp", name = "enabled", havingValue = "true")
public class McpServerConfig {

    /** 把 McpOaTools 里标注了工具注解的方法注册成 MCP 可调用的工具。 */
    @Bean
    public MethodToolCallbackProvider oaMcpTools(McpOaTools mcpOaTools) { // 圆括号里的参数是 Spring 注入进来的工具实现类
        // toolObjects 的参数是工具所在的对象，框架会扫描它上面的工具方法
        return MethodToolCallbackProvider.builder() // builder() 起一个构造器，逐步描述要注册哪些工具
                .toolObjects(mcpOaTools) // 指定工具对象：McpOaTools 里带工具注解的方法都会变成可被调用的工具
                .build(); // 组装结束，得到一个工具提供者交给 MCP 协议层使用
    }
}
