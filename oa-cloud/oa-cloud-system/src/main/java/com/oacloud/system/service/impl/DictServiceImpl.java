package com.oacloud.system.service.impl;

import com.oacloud.system.entity.Dict;
import com.oacloud.system.mapper.DictMapper;
import com.oacloud.system.service.DictService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 字典服务实现
 */
@Service
@RequiredArgsConstructor
public class DictServiceImpl implements DictService {

    private final DictMapper dictMapper;

    @Override
    public List<Map<String, Object>> getByModel(String model) {
        return dictMapper.selectByModel(model);
    }

    @Override
    public List<Map<String, Object>> getAll() {
        return dictMapper.selectAll();
    }

    @Override
    public boolean addDict(Dict dict) {
        return dictMapper.insert(dict) > 0;
    }

    @Override
    public boolean updateDict(Dict dict) {
        return dictMapper.updateById(dict) > 0;
    }

    @Override
    public boolean deleteDict(Long dictId) {
        return dictMapper.deleteById(dictId) > 0;
    }
}
