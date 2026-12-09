package com.oacloud.process.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.oacloud.common.config.MybatisMetaObjectHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis Plus 配置：注册分页插件与公共字段自动填充。
 *
 * <p>不配分页插件时，Mapper 上的分页参数会被忽略，查出来永远是全表——列表页数据量一大就会明显变卡。</p>
 */
// @Configuration：标记这是一个配置类，Spring 启动时会读取里面的 @Bean 方法并把返回值注册进容器
@Configuration
public class MybatisPlusConfig {

    /**
     * MyBatis-Plus 总拦截器：可以挂多个内部插件，这里只挂分页。
     *
     * @return 已装好 MySQL 方言分页插件的拦截器
     */
    // @Bean：把这个方法的返回值注册成 Spring 容器里的一个对象（Bean），
    // MyBatis-Plus 启动时会自动找这个类型的 Bean 并应用其中的插件
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        // new MybatisPlusInterceptor()：创建一个空的总拦截器，内部插件要一个个 add 进去
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        // addInnerInterceptor：往总拦截器里挂一个内部插件。
        // PaginationInnerInterceptor 负责把「第几页、每页多少条」翻译成 MySQL 的 LIMIT；
        // 括号里的 DbType.MYSQL 告诉它按 MySQL 方言拼 SQL（不同数据库分页语法不一样，如 Oracle 用 ROWNUM）
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));
        // 返回装配好的拦截器，交给 Spring 保管
        return interceptor;
    }

    /**
     * 公共字段自动填充器：新增时自动写入 create_time/create_by，更新时自动写入 update_time/update_by，
     * 业务代码里就不用手工给这些字段赋值。
     */
    @Bean
    public MybatisMetaObjectHandler metaObjectHandler() {
        // new MybatisMetaObjectHandler()：公共模块里写好的填充器实现，
        // 它实现了 MyBatis-Plus 的 MetaObjectHandler，insertFill/updateFill 两个回调里写填充逻辑
        return new MybatisMetaObjectHandler();
    }
}
