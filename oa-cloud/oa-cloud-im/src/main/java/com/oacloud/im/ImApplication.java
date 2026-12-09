package com.oacloud.im;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * OA Cloud 即时通讯服务启动类
 *
 * <p>IM 微服务：会话/消息管理 + WebSocket 实时推送（{@link com.oacloud.im.websocket.ImWebSocketServer}），
 * 支持私聊、群聊、消息已读等能力。</p>
 */
// @SpringBootApplication：Spring Boot 应用入口注解（自动装配 + 组件扫描）
@SpringBootApplication
// @MapperScan：扫描 MyBatis Mapper 接口包，自动生成代理实现并注册为 Bean
@MapperScan("com.oacloud.im.mapper")
public class ImApplication {
    public static void main(String[] args) {
        // 启动 Spring 容器（同时激活内嵌 Tomcat 与 WebSocket 容器）
        SpringApplication.run(ImApplication.class, args);
    }
}
