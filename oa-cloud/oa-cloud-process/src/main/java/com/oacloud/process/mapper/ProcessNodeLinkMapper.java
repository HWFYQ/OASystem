package com.oacloud.process.mapper;

// MyBatis-Plus 通用 Mapper，提供基础 CRUD
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
// 本 Mapper 操作的实体
import com.oacloud.process.entity.ProcessNodeLink;
// 标记接口由 MyBatis 生成实现
import org.apache.ibatis.annotations.Mapper;

/**
 * 流程节点连线 Mapper - aoa_process_node_link。
 *
 * <p>连线决定"这个节点审完后走哪个节点"，condition_expr 非空就是条件分支，is_default=1 是无条件兜底分支。
 * 继承 {@link BaseMapper} 即有基础 CRUD，无需自定义 SQL。</p>
 */
@Mapper
// 泛型是 ProcessNodeLink，继承来的方法都作用于 aoa_process_node_link 表
public interface ProcessNodeLinkMapper extends BaseMapper<ProcessNodeLink> {
    // 空接口：取某定义下全部连线（def_id = ?）用 selectList；
    // 找"从这个节点出发的连线"用 eq(source_node_code) + orderByAsc(sort_order)
}
