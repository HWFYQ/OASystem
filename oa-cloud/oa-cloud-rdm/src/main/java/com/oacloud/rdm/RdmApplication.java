package com.oacloud.rdm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * OA Cloud 工程项目业务服务启动类
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableScheduling
@EnableFeignClients(basePackages = "com.oacloud.api")
@ComponentScan(basePackages = {"com.oacloud.rdm", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class RdmApplication {

    public static void main(String[] args) {
        SpringApplication.run(RdmApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud Rdm Service 启动成功!
             Service Port: 8094
             Doc API:      http://localhost:8094/doc.html
            =========================================
            """);
    }
}
