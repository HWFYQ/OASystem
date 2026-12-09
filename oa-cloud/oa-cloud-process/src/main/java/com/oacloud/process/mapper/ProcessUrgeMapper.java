package com.oacloud.process.mapper;

// MyBatis-Plus 通用 Mapper，提供基础 CRUD
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
// 本 Mapper 操作的实体
import com.oacloud.process.entity.ProcessUrge;
// 标记接口由 MyBatis 生成实现
import org.apache.ibatis.annotations.Mapper;

/**
 * 审批催办 Mapper - aoa_process_urge。
 *
 * <p>每次催办落一条（谁催谁、催办内容、时间），用于统计催办次数与自动催办去重。
 * 继承 {@link BaseMapper} 即有基础 CRUD，无需自定义 SQL。</p>
 */
@Mapper
// 泛型是 ProcessUrge，继承来的方法都作用于 aoa_process_urge 表
public interface ProcessUrgeMapper extends BaseMapper<ProcessUrge> {
    // 空接口：自动催办查"最近一次催办时间"用 selectList + orderByDesc(create_time) + last("LIMIT 1")；
    // 落催办记录用 insert
}
