package com.oacloud.process.mapper;

// BaseMapper 是 MyBatis-Plus 提供的通用 Mapper 父接口，里面已经写好了单表增删改查的全部方法
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
// 这个 Mapper 操作哪张表，就把它对应的实体类泛型传进去
import com.oacloud.process.entity.Process;
// @Mapper 是 MyBatis 的注解，标记"这个接口要由 MyBatis 生成实现类"
import org.apache.ibatis.annotations.Mapper;

/**
 * 流程统一 Mapper - 精简表 aoa_process。
 *
 * <p>使用 MyBatis Plus 条件构造器，不使用 XML。</p>
 *
 * <p>继承 {@link BaseMapper} 后即自动拥有 selectById / selectList / insert / updateById /
 * deleteById / selectPage 等基础增删改查，所以本接口不需要写任何方法；
 * 带筛选条件的列表查询由 Service 用 QueryWrapper 拼条件后调用这些现成方法。</p>
 */
// @Mapper 让 MyBatis 在启动时为这个接口生成实现类并注册成 Bean（启动类上的 @MapperScan 也能达到同样效果，二者有一个就够）
@Mapper
// extends BaseMapper<Process>：泛型 Process 决定本 Mapper 默认操作 aoa_process 表，
// 继承来的方法（selectById、insert、updateById…）都会自动拼上这张表
public interface ProcessMapper extends BaseMapper<Process> {
    // 接口体是空的：所有能力都来自 BaseMapper。
    // 若将来需要复杂联表 SQL，可以在这里加自定义方法 + 在 resources/mapper 下配对应 XML，
    // 或者用 @Select 注解直接写 SQL；目前列表查询用 QueryWrapper 就能覆盖，所以不需要
}
