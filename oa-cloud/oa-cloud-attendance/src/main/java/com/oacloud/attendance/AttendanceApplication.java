package com.oacloud.attendance;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * OA Cloud 考勤日程服务启动类
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableScheduling
@EnableFeignClients(basePackages = "com.oacloud.api")
@MapperScan("com.oacloud.attendance.mapper")
@ComponentScan(basePackages = {"com.oacloud.attendance", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class AttendanceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AttendanceApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud Attendance Service 启动成功!
             Service Port: 8082
             Context-Path: /attendance
             Nacos:        http://localhost:8848/nacos
             Doc API:      http://localhost:8082/attendance/doc.html
            =========================================
            """);
    }
}
