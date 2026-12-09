package com.oacloud.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * OA Cloud 网关服务启动类
 *
 * <p>网关是整个微服务集群的统一入口（端口 8080），前端所有请求都先打到网关，
 * 由网关根据路由规则把 /api/xxx 转发到对应的后端微服务（system/notice/process 等），
 * 并在转发前做统一的鉴权过滤（见 {@link com.oacloud.gateway.filter.AuthGlobalFilter}）。</p>
 */
// @SpringBootApplication：Spring Boot 应用入口注解，等于 @Configuration + @EnableAutoConfiguration + @ComponentScan 三者组合，
//   会自动装配 WebFlux（网关基于响应式模型）、Nacos 发现客户端等组件
@SpringBootApplication
// @EnableDiscoveryClient：开启服务注册与发现，把网关自身注册到 Nacos 注册中心，
//   这样网关才能通过服务名（如 lb://oa-cloud-system）负载均衡地转发请求
@EnableDiscoveryClient
public class GatewayApplication {

    public static void main(String[] args) {
        // 启动 Spring 容器，加载 application.yml 中的路由配置（各 /api/** 路径到微服务的映射）
        SpringApplication.run(GatewayApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud Gateway 启动成功!
             API Gateway: http://localhost:8080
             Nacos:       http://localhost:8848/nacos
            =========================================
            """);
    }
}
