package com.oacloud.notice;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * OA Cloud 通知公告服务启动类
 *
 * <p>通知公告微服务（端口 8085）：公告发布/已读管理，部分只读接口对外开放（网关白名单），
 * 供首页公告栏、其他微服务（Feign NoticeClient）调用。</p>
 */
// @SpringBootApplication：Spring Boot 应用入口注解（自动装配 + 组件扫描）
@SpringBootApplication
// @EnableDiscoveryClient：注册到 Nacos 注册中心
@EnableDiscoveryClient
// @EnableFeignClients：启用 com.oacloud.api 下的 Feign 客户端
@EnableFeignClients(basePackages = "com.oacloud.api")
// @MapperScan：扫描 MyBatis Mapper 接口包
@MapperScan("com.oacloud.notice.mapper")
// @ComponentScan：额外扫描公共包（含 PermissionGuard），排除公共 config 避免配置冲突
@ComponentScan(basePackages = {"com.oacloud.notice", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class NoticeApplication {

    public static void main(String[] args) {
        SpringApplication.run(NoticeApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud Notice Service 启动成功!
             Service Port: 8085
             Nacos:        http://localhost:8848/nacos
             Doc API:      http://localhost:8085/doc.html
            =========================================
            """);
    }
}
