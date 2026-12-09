package com.oacloud.task.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.task.entity.Task;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 任务 Mapper - 精简表 aoa_task
 *
 * <p>继承 MyBatis-Plus 的 BaseMapper 后自动获得单表 CRUD（insert/selectById/updateById 等），
 * 自定义 SQL 用注解写在方法上。</p>
 */
// @Mapper：标记 MyBatis 映射接口，配合启动类的 @MapperScan 生成代理实现
@Mapper
public interface TaskMapper extends BaseMapper<Task> {

    /**
     * 查询任务发布人姓名（跨表取 aoa_user.user_realname）
     *
     * @param userId 发布人用户ID，#{...} 为预编译参数占位符，防 SQL 注入
     */
    // @Select：注解式 SQL，直接内联查询语句
    @Select("SELECT user_realname FROM aoa_user WHERE user_id = #{userId} LIMIT 1")
    String selectPublisherName(@Param("userId") Long userId);
}
