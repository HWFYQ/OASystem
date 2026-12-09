package com.oacloud.im.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.server.standard.ServerEndpointExporter;

/**
 * WebSocket 配置
 *
 * <p>启用 JSR-356（javax.websocket）标准的 @ServerEndpoint 注解式 WebSocket 端点扫描，
 * 否则 {@code ImWebSocketServer} 不会被注册到内嵌 Tomcat。</p>
 */
// @Configuration：Spring 配置类
@Configuration
public class WebSocketConfig {
    /**
     * ServerEndpointExporter：扫描并注册带 @ServerEndpoint 的 WebSocket 端点。
     * 注意：使用外置容器部署时该 Bean 应移除（容器自身会扫描端点）。
     */
    @Bean
    public ServerEndpointExporter serverEndpointExporter() {
        return new ServerEndpointExporter();
    }
}
