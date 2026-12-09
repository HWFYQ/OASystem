package com.oacloud.process.mapper;

// MyBatis-Plus 通用 Mapper，提供基础 CRUD
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
// 本 Mapper 操作的实体
import com.oacloud.process.entity.ProcessCc;
// 标记接口由 MyBatis 生成实现
import org.apache.ibatis.annotations.Mapper;

/**
 * 流程抄送 Mapper - aoa_process_cc。
 *
 * <p>一条记录 = 某个流程抄送给某个人；已读状态就记在这一行上。
 * 继承 {@link BaseMapper} 即有基础 CRUD，无需自定义 SQL。</p>
 */
@Mapper
// 泛型是 ProcessCc，继承来的 selectPage/selectCount 等方法都作用于 aoa_process_cc 表
public interface ProcessCcMapper extends BaseMapper<ProcessCc> {
    // 空接口：抄送我的分页（user_id = 我）、未读计数（user_id = 我 且 is_read = 0）、
    // 标记已读（updateById）都在 Service 里用条件构造器与现成方法完成
}
