package com.oacloud.system;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * OA Cloud 系统服务启动类
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.oacloud.api")
@EnableScheduling
@MapperScan("com.oacloud.system.mapper")
@ComponentScan(basePackages = {"com.oacloud.system", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class SystemApplication {

    public static void main(String[] args) {
        SpringApplication.run(SystemApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud System Service 启动成功!
             Service Port: 8081
             Nacos:        http://localhost:8848/nacos
             Doc API:      http://localhost:8081/doc.html
            =========================================
            """);
    }
}
