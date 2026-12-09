package com.oacloud.address;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * OA Cloud 通讯录服务启动类
 *
 * <p>通讯录微服务（端口 8089，context-path /address）：公司/联系人/分享关系管理，
 * 供工作台、其他微服务（Feign AddressClient）查询通讯录数据。</p>
 */
// @SpringBootApplication：Spring Boot 应用入口注解（自动装配 + 组件扫描）
@SpringBootApplication
// @EnableDiscoveryClient：注册到 Nacos 注册中心
@EnableDiscoveryClient
// @EnableFeignClients：启用 com.oacloud.api 下的 Feign 客户端（远程调用其他微服务）
@EnableFeignClients(basePackages = "com.oacloud.api")
// @MapperScan：扫描 MyBatis Mapper 接口包
@MapperScan("com.oacloud.address.mapper")
// @ComponentScan：额外扫描公共包，排除公共 config 避免配置冲突
@ComponentScan(basePackages = {"com.oacloud.address", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class AddressApplication {

    public static void main(String[] args) {
        SpringApplication.run(AddressApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud Address Service 启动成功!
             Service Port: 8089
             Context Path: /address
             Nacos:        http://localhost:8848/nacos
             Doc API:      http://localhost:8089/address/doc.html
            =========================================
            """);
    }
}
