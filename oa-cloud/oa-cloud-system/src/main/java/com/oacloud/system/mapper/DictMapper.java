package com.oacloud.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.system.entity.Dict;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 字典 Mapper - 对应 aoa_dict
 * 取代原 aoa_status_list / aoa_type_list / aoa_subject
 */
@Mapper
public interface DictMapper extends BaseMapper<Dict> {

    /**
     * 按字典模型查询 (用于各业务下拉框)
     */
    @Select("SELECT dict_id as dictId, dict_model as dictModel, dict_key as dictKey, " +
            "dict_value as dictValue, dict_color as dictColor, sort_value as sortValue, extra " +
            "FROM aoa_dict WHERE dict_model = #{model} ORDER BY sort_value, dict_id")
    List<Map<String, Object>> selectByModel(@Param("model") String model);

    /**
     * 查询全部字典 (按模型分组排序)
     */
    @Select("SELECT dict_id as dictId, dict_model as dictModel, dict_key as dictKey, " +
            "dict_value as dictValue, dict_color as dictColor, sort_value as sortValue, extra " +
            "FROM aoa_dict ORDER BY dict_model, sort_value, dict_id")
    List<Map<String, Object>> selectAll();
}
