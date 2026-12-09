package com.oacloud.file;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * OA Cloud 文件笔记服务启动类
 *
 * <p>文件笔记微服务（端口 8086）：网盘文件（上传/下载/预览/分享/收藏/回收站）+ 个人笔记。</p>
 */
// @SpringBootApplication：Spring Boot 应用入口注解（自动装配 + 组件扫描）
@SpringBootApplication
// @EnableDiscoveryClient：注册到 Nacos 注册中心
@EnableDiscoveryClient
// @EnableFeignClients：启用 com.oacloud.api 下的 Feign 客户端
@EnableFeignClients(basePackages = "com.oacloud.api")
// @MapperScan：扫描 MyBatis Mapper 接口包
@MapperScan("com.oacloud.file.mapper")
// @ComponentScan：额外扫描公共包（权限守卫等），排除公共 config 避免配置冲突
@ComponentScan(basePackages = {"com.oacloud.file", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class FileApplication {

    public static void main(String[] args) {
        SpringApplication.run(FileApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud File & Note Service 启动成功!
             Service Port: 8086
             Nacos:        http://localhost:8848/nacos
             Doc API:      http://localhost:8086/doc.html
            =========================================
            """);
    }
}
