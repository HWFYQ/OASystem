package com.oacloud.process.mapper;

// MyBatis-Plus 通用 Mapper，提供基础 CRUD
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
// 本 Mapper 操作的实体
import com.oacloud.process.entity.ProcessDefinition;
// 标记接口由 MyBatis 生成实现
import org.apache.ibatis.annotations.Mapper;

/**
 * 流程定义 Mapper - aoa_process_definition。
 *
 * <p>一个业务类型（holiday/bursement…）可能有多个版本，同一时刻只有 status=1 的版本给新建流程使用。
 * 继承 {@link BaseMapper} 即有基础 CRUD，无需自定义 SQL。</p>
 */
@Mapper
// 泛型是 ProcessDefinition，继承来的方法都作用于 aoa_process_definition 表
public interface ProcessDefinitionMapper extends BaseMapper<ProcessDefinition> {
    // 空接口：取某类型当前生效版本（process_type = ? 且 status = 1）用 selectOne + QueryWrapper；
    // 版本历史（process_type = ? 按 version 倒序）用 selectList + orderByDesc，都在 Service 里拼
}
