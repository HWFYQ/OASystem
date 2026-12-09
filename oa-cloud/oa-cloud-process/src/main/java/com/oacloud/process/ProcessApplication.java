package com.oacloud.process;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * OA Cloud 流程审批服务启动类。
 *
 * <p>本服务负责请假/报销/出差等所有审批流程的发起、流转、抄送与分析，端口 8083，上下文路径 /process。</p>
 */
// @SpringBootApplication：这是一个 Spring Boot 应用的入口标记。它本身是三个注解的组合：
//   @Configuration（本类可定义 Bean）、@EnableAutoConfiguration（按依赖自动装配，如 Web、MyBatis-Plus）、
//   @ComponentScan（默认扫本类所在包及子包下的 @Component/@Service/@RestController 等）
@SpringBootApplication
// @EnableDiscoveryClient：把本服务注册到 Nacos 注册中心，其它服务（网关、AI 服务）才能按服务名找到它并调用
@EnableDiscoveryClient
// @EnableFeignClients：打开 Feign 远程调用，basePackages 指定去哪里找 @FeignClient 接口。
// 这些接口（邮件、通知、AI 服务等）统一定义在公共模块 com.oacloud.api 下，所以这里指 com.oacloud.api
@EnableFeignClients(basePackages = "com.oacloud.api")
// @MapperScan：告诉 MyBatis-Plus 去哪找 Mapper 接口。
// 本服务的 Mapper 在 com.oacloud.process.mapper 下；扫描后会为每个接口生成实现类并注册成 Bean
@MapperScan("com.oacloud.process.mapper")
// @EnableScheduling：打开定时任务能力。本服务的自动催办、审批超时扫描都是 @Scheduled 方法，
// 不加这个注解那些方法永远不会被触发
@EnableScheduling
// @ComponentScan：在上面 @SpringBootApplication 默认扫描（com.oacloud.process）之外，再补扫公共模块 com.oacloud.common，
// 因为统一返回体 R、权限校验 PermissionGuard 等都在那里。
// 但要用 excludeFilters 排除 com.oacloud.common.config 包下的配置类——那是给别的服务用的数据源/MyBatis 配置，
// 混进来会和本服务的配置冲突（例如两个 SqlSessionFactory）
@ComponentScan(basePackages = {"com.oacloud.process", "com.oacloud.common"},
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class ProcessApplication {

    /** 程序入口：启动 Spring 容器，随后打印一份便于排查的启动信息。 */
    public static void main(String[] args) {
        // SpringApplication.run(启动类.class, 命令行参数)：创建并启动 Spring 容器。
        // 这一行执行完，上面那些注解才开始生效，端口 8083 才开始监听
        SpringApplication.run(ProcessApplication.class, args);
        // System.out.println：直接往控制台打印。这里用文本块（三个双引号包裹）原样输出多行，
        // 作用只是启动后给人看一眼关键信息（端口、上下文路径、注册中心、接口文档地址），不参与任何业务逻辑
        System.out.println("""
            =========================================
             OA Cloud Process Service 启动成功!
             Service Port: 8083
             Context Path: /process
             Nacos:        http://localhost:8848/nacos
             Doc API:      http://localhost:8083/process/doc.html
            =========================================
            """);
    }
}
