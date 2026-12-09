package com.oacloud.file.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.oacloud.file.entity.Dict;

import java.util.List;
import java.util.Map;

/**
 * 笔记分类 Service（基于 aoa_dict dict_model='note_catalog'）
 */
public interface CatalogService extends IService<Dict> {

    /** 某用户的笔记目录列表 */
    List<Map<String, Object>> getCatalogsByUser(Long userId);

    /**
     * 分类树（含子分类、每级笔记数量），树结构与统计全部由后端计算
     */
    List<Map<String, Object>> getCatalogTree(Long userId);

    /**
     * 分类ID + 所有子分类ID，用于后端做"按分类过滤笔记"
     */
    List<Long> resolveCatalogIds(Long catalogId);

    /** 保存目录（新增或更新，存 aoa_dict note_catalog） */
    boolean saveCatalog(Map<String, Object> catalogMap);

    /** 按目录ID取字典记录 */
    Dict getByCatalogId(Long catalogId);

    /** 删除目录（其下笔记自动归入未分类） */
    boolean removeCatalogById(Long catalogId);
}
