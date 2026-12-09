package com.oacloud.process.mapper;

// MyBatis-Plus 通用 Mapper，提供基础 CRUD
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
// 本 Mapper 操作的实体
import com.oacloud.process.entity.ProcessNode;
// 标记接口由 MyBatis 生成实现
import org.apache.ibatis.annotations.Mapper;

/**
 * 流程节点 Mapper - aoa_process_node。
 *
 * <p>节点属于某个流程定义（def_id），节点编码 node_code 在同一套定义内唯一，流程推进时靠它定位。
 * 继承 {@link BaseMapper} 即有基础 CRUD，无需自定义 SQL。</p>
 */
@Mapper
// 泛型是 ProcessNode，继承来的方法都作用于 aoa_process_node 表
public interface ProcessNodeMapper extends BaseMapper<ProcessNode> {
    // 空接口：取某定义下全部节点（def_id = ? 按 sort_order 升序）用 selectList + LambdaQueryWrapper；
    // 按节点编码找节点（def_id + node_code）用 selectOne；删除节点用 deleteById
}
