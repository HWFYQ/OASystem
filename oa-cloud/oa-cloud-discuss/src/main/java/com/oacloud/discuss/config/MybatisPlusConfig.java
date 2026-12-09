package com.oacloud.discuss.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.oacloud.common.config.MybatisMetaObjectHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis Plus 配置
 *
 * <p>注册分页插件与审计字段自动填充器。</p>
 */
// @Configuration：Spring 配置类
@Configuration
public class MybatisPlusConfig {

    /**
     * 分页插件：指定 MySQL 方言，分页查询自动生成 LIMIT/COUNT。
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        return interceptor;
    }

    /**
     * 审计字段自动填充器（createTime/updateTime，配合实体 @TableField(fill=...)）。
     */
    @Bean
    public MybatisMetaObjectHandler metaObjectHandler() {
        return new MybatisMetaObjectHandler();
    }
}
