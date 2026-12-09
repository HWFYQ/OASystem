package com.oacloud.system.service;

import com.oacloud.system.entity.Dict;

import java.util.List;
import java.util.Map;

/**
 * 字典服务 - 统一提供 aoa_dict 的查询能力
 * 取代原 SystemStatusList / SystemTypeList / Subject
 */
public interface DictService {

    /**
     * 按模型查询字典 (返回 List<Map>，给各业务下拉框使用)
     * 可用 model: attend_status / process_status / task_status / notice_status
     *             attend_type / process_type / holiday / notice_type / task_type
     *             note_type / schedule_type / subject
     */
    List<Map<String, Object>> getByModel(String model);

    /**
     * 查询全部字典
     */
    List<Map<String, Object>> getAll();

    /**
     * 新增字典
     */
    boolean addDict(Dict dict);

    /**
     * 修改字典
     */
    boolean updateDict(Dict dict);

    /**
     * 删除字典
     */
    boolean deleteDict(Long dictId);
}
