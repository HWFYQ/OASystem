package com.oacloud.biz;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * OA Cloud 业务单据总线服务启动类
 *
 * <p>单据总线（端口 8093）：把"项目/采购/报销"等各式业务单据统一建模为 BizForm，
 * 并注册到流程引擎发起审批。单据类型在 aoa_biz_form_meta 注册表声明，避免硬编码。</p>
 */
// @SpringBootApplication：Spring Boot 应用入口注解（自动装配 + 组件扫描）
@SpringBootApplication
// @EnableDiscoveryClient：注册到 Nacos 注册中心
@EnableDiscoveryClient
// @EnableFeignClients：启用 com.oacloud.api 下的 Feign 远程调用客户端
@EnableFeignClients(basePackages = "com.oacloud.api")
// @MapperScan：扫描 MyBatis Mapper 接口包
@MapperScan("com.oacloud.biz.mapper")
// @ComponentScan：额外扫描公共包（权限守卫等），排除公共 config 避免配置冲突
@ComponentScan(basePackages = {"com.oacloud.biz", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class BizApplication {

    public static void main(String[] args) {
        SpringApplication.run(BizApplication.class, args);
        System.out.println("""
            =========================================
             OA Cloud Biz Service 启动成功!
             Service Port: 8093
             Doc API:      http://localhost:8093/doc.html
            =========================================
            """);
    }
}
