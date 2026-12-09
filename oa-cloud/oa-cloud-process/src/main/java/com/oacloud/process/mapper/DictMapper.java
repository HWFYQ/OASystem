package com.oacloud.process.mapper;

// MyBatis-Plus 通用 Mapper，提供基础 CRUD
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
// 本 Mapper 操作的实体
import com.oacloud.process.entity.Dict;
// 标记接口由 MyBatis 生成实现
import org.apache.ibatis.annotations.Mapper;

/**
 * 字典 Mapper - aoa_dict。
 *
 * <p>只读为主：按 dict_model（如 process_status）+ dict_key 取中文名与颜色。
 * 继承 {@link BaseMapper} 即有基础 CRUD，无需自定义 SQL。</p>
 */
@Mapper
// 泛型是 Dict，继承来的 selectList 等方法都作用于 aoa_dict 表
public interface DictMapper extends BaseMapper<Dict> {
    // 空接口：查某个分组下全部字典项用 selectList(new QueryWrapper<Dict>().eq("dict_model", model))，
    // 查单个编码用 selectOne(...)，都在 ProcessServiceImpl 里拼条件，不需要写 SQL
}
