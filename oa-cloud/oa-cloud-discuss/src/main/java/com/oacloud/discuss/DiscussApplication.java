package com.oacloud.discuss;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * OA Cloud 讨论服务启动类
 *
 * <p>讨论区微服务（端口 8088，context-path /discuss）：讨论帖/回复/投票管理，
 * 含点赞、置顶、投票统计等社交化协作功能。</p>
 */
// @SpringBootApplication：Spring Boot 应用入口注解（自动装配 + 组件扫描）
@SpringBootApplication
// @EnableDiscoveryClient：注册到 Nacos 注册中心
@EnableDiscoveryClient
// @EnableFeignClients：启用 com.oacloud.api 下的 Feign 客户端
@EnableFeignClients(basePackages = "com.oacloud.api")
// @MapperScan：扫描 MyBatis Mapper 接口包
@MapperScan("com.oacloud.discuss.mapper")
// @ComponentScan：额外扫描公共包，排除公共 config 避免配置冲突
@ComponentScan(basePackages = {"com.oacloud.discuss", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class DiscussApplication {

    public static void main(String[] args) {
        SpringApplication.run(DiscussApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud Discuss Service 启动成功!
             Service Port: 8088
             Context Path: /discuss
             Nacos:        http://localhost:8848/nacos
             Doc API:      http://localhost:8088/discuss/doc.html
            =========================================
            """);
    }
}
