package com.oacloud.mail;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * OA Cloud 邮件服务启动类
 *
 * <p>邮件微服务（端口 8087）：站内信 + 外部邮箱（SMTP 发送 / IMAP 收取）双轨，
 * 定时任务自动拉取外部邮件进收件箱。</p>
 */
// @SpringBootApplication：Spring Boot 应用入口注解（自动装配 + 组件扫描）
@SpringBootApplication
// @EnableDiscoveryClient：注册到 Nacos 注册中心
@EnableDiscoveryClient
// @EnableScheduling：开启 Spring 定时任务（MailReceiveTask 定时拉信依赖此开关）
@EnableScheduling
// @EnableFeignClients：启用 com.oacloud.api 下的 Feign 客户端
@EnableFeignClients(basePackages = "com.oacloud.api")
// @MapperScan：扫描 MyBatis Mapper 接口包
@MapperScan("com.oacloud.mail.mapper")
// @ComponentScan：额外扫描公共包，排除公共 config 避免配置冲突
@ComponentScan(basePackages = {"com.oacloud.mail", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class MailApplication {

    public static void main(String[] args) {
        SpringApplication.run(MailApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud Mail Service 启动成功!
             Service Port: 8087
             Nacos:        http://localhost:8848/nacos
             Doc API:      http://localhost:8087/doc.html
            =========================================
            """);
    }
}
