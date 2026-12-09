package com.oacloud.task;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * OA Cloud 任务服务启动类
 *
 * <p>任务管理微服务（端口 8084）：负责任务的发布/接收/进度反馈等，
 * 依赖 oa-cloud-system 验证用户、依赖 oa-cloud-mail 发送任务通知。</p>
 */
// @SpringBootApplication：Spring Boot 应用入口注解（自动装配 + 组件扫描）
@SpringBootApplication
// @EnableDiscoveryClient：注册到 Nacos 注册中心，供网关与其他服务通过服务名调用
@EnableDiscoveryClient
// @EnableFeignClients：扫描 com.oacloud.api 包并注册其中的 Feign 客户端接口，
//   使本服务可以远程调用其他微服务
@EnableFeignClients(basePackages = "com.oacloud.api")
// @MapperScan：扫描 MyBatis Mapper 接口所在包，自动生成代理实现并注册为 Bean
@MapperScan("com.oacloud.task.mapper")
// @ComponentScan：额外扫描公共包 com.oacloud.common（如 PermissionGuard），
//   但排除其中的 config 包（REGEX 正则排除），避免与本项目配置类冲突
@ComponentScan(basePackages = {"com.oacloud.task", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class TaskApplication {

    public static void main(String[] args) {
        SpringApplication.run(TaskApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud Task Service 启动成功!
             Service Port: 8084
             Nacos:        http://localhost:8848/nacos
             Doc API:      http://localhost:8084/doc.html
            =========================================
            """);
    }
}
