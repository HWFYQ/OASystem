package com.oacloud.screen;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * 数据大屏服务。
 *
 * <p>所有 BA 表都在同一个 MySQL 库（oasys）里，因此大屏直接用 JdbcTemplate 跨表聚合，
 * 不需要 Feign 调用其它微服务，也不注册到 Nacos（单机开发模式，网关固定端口直连）。</p>
 *
 * <p>注意：这里刻意排除了 {@code com.oacloud.common.config.*}——那批通用配置类（MybatisPlusConfig 等）
 * 与本服务无关；真正需要复用的是 {@code com.oacloud.common.security.PermissionGuard} 和统一返回 {@code R}。</p>
 */
// @SpringBootApplication：Spring Boot 应用入口注解（自动装配 + 组件扫描）
@SpringBootApplication
// @ComponentScan：扫描本服务 + 公共包（PermissionGuard/R 等），排除公共 config 包避免无关配置生效
@ComponentScan(basePackages = {"com.oacloud.screen", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class ScreenApplication {

    public static void main(String[] args) {
        SpringApplication.run(ScreenApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud Screen Service 启动成功!
             Service Port: 8092
             大屏接口: /api/screen/overview | approval | attendance | ai | stream
            =========================================
            """);
    }
}
