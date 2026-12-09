package com.oacloud.file.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.oacloud.file.entity.Content;

import java.util.List;
import java.util.Map;

/**
 * 笔记 Service（Content content_type='NOTE'）
 */
public interface NoteService extends IService<Content> {

    /**
     * 笔记分页：分类过滤（含子分类）、关键字（标题/正文）、排序、展示字段组装全部在后端完成
     */
    IPage<Map<String, Object>> getNotePage(Long current, Long size, Long userId, List<Long> catalogIds, String keyword);

    /** 笔记列表（按用户 + 分类 + 关键字过滤） */
    List<Map<String, Object>> getNotesByUser(Long userId, List<Long> catalogIds, String keyword);

    /** 笔记详情（字段同列表，供前端直接渲染） */
    Map<String, Object> getNoteDetail(Long id);

    /** 保存笔记（Map 入参兼容入口） */
    boolean saveNote(Map<String, Object> noteMap);

    /**
     * 兼容原 Note 实体对象保存
     */
    boolean saveNote(Content note);
}
