package com.oacloud.process.mapper;

// MyBatis-Plus 通用 Mapper，提供基础 CRUD
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
// 本 Mapper 操作的实体
import com.oacloud.process.entity.ProcessTask;
// 标记接口由 MyBatis 生成实现
import org.apache.ibatis.annotations.Mapper;

/**
 * 审批任务实例 Mapper - aoa_process_task。
 *
 * <p>一条记录 = 某流程某节点上某个审批人的待办；会签/或签节点会一次生成多条。
 * 继承 {@link BaseMapper} 即有基础 CRUD，无需自定义 SQL。</p>
 */
@Mapper
// 泛型是 ProcessTask，所以继承来的方法都作用于 aoa_process_task 表
public interface ProcessTaskMapper extends BaseMapper<ProcessTask> {
    // 空接口：待办列表（assignee_id = 我 且 status = 'PENDING'）用 LambdaQueryWrapper 在 Service 里拼条件即可
    // 超时扫描（timeout_at < 现在 且 status = 'PENDING'）同理，用 QueryWrapper 的 lt/eq 组合
}
