package com.oacloud.task.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.oacloud.common.config.MybatisMetaObjectHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis Plus 配置
 *
 * <p>注册分页插件与审计字段自动填充器，为本服务的所有 Mapper 生效。</p>
 */
// @Configuration：Spring 配置类，其中的 @Bean 方法返回值会被注册进容器
@Configuration
public class MybatisPlusConfig {

    /**
     * MyBatis-Plus 拦截器链：这里只装分页插件，
     * 使 Page&lt;T&gt; 分页查询自动生成 LIMIT 语句与 COUNT 查询。
     */
    @Bean // @Bean：方法返回对象交给 Spring 容器管理
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // 指定数据库方言为 MYSQL，分页插件据此生成正确的分页 SQL
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    /**
     * 审计字段自动填充器（createTime/updateTime），
     * 配合实体类上的 @TableField(fill=...) 生效。
     */
    @Bean
    public MybatisMetaObjectHandler metaObjectHandler() {
        return new MybatisMetaObjectHandler();
    }
}
