package com.oacloud.ai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableAsync;

/** 启动 AI 服务，并打开异步执行。 */
// @EnableAsync 让文档解析、批量摘要等长任务走线程池，不阻塞请求线程
@EnableAsync
@SpringBootApplication
// 扫描 com.oacloud.ai 包里带配置绑定注解的类，把配置文件里的值填进去
@ConfigurationPropertiesScan("com.oacloud.ai")
// 圆括号里是扫描规则：basePackages 指定要扫描的包，excludeFilters 排除公共模块自己的配置类，避免和本服务冲突
@ComponentScan(basePackages = {"com.oacloud.ai", "com.oacloud.common"},
        // excludeFilters 是排除规则：type=REGEX 表示按正则匹配，pattern 指定 common.config 包下的类不扫描
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com.oacloud.common.config.*"))
public class AiApplication {
    /** 程序入口。 */
    public static void main(String[] args) {
        // run 的两个参数：第一个是启动类，第二个是命令行传入的参数
        SpringApplication.run(AiApplication.class, args);
        // 主线程交给 Spring 后由容器管理生命周期，这里无需手动关闭上下文
    }
}
