package com.oacloud.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 助手扩展配置（与 ai.* 数据库配置互补：这里是部署级开关，不进数据库）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "oa.ai")
public class OaAiProperties {

    /**
     * 是否启用 OA 工具箱（Function Calling）。
     * 关闭后走原有纯对话链路，工具箱出问题时可一键回退。
     */
    private boolean toolsEnabled = true;

    /** 工具结果返回的最大条数（工具结果会拼进提示词，条数过多会挤占上下文） */
    private int toolMaxRows = 10;

    /** MCP Server 配置：默认关闭，开启后把 OA 只读能力暴露给外部 MCP 客户端 */
    private Mcp mcp = new Mcp();

    /** MCP Server 的开关与身份配置。 */
    @Data
    public static class Mcp {
        /** 是否启用 MCP Server */
        private boolean enabled = false;
        /** MCP 没有登录态，以该用户身份执行工具调用 */
        private Long userId = 1L;
    }
}
