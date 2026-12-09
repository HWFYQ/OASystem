package com.oacloud.biz.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis Plus 分页插件
 *
 * <p>注册分页拦截器，使 Page&lt;T&gt; 分页查询自动生成 LIMIT 语句与 COUNT 查询。</p>
 */
// @Configuration：Spring 配置类，@Bean 方法返回值注册进容器
@Configuration
public class MybatisPlusConfig {

    /**
     * MyBatis-Plus 拦截器链：装载数据库方言为 MySQL 的分页插件。
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // PaginationInnerInterceptor：分页内部插件，指定 MySQL 方言
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }
}
