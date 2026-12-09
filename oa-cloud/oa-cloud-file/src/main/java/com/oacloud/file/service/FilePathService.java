package com.oacloud.file.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.oacloud.file.entity.FilePath;

import java.util.List;
import java.util.Map;

/**
 * 文件夹业务接口（继承 IService 获得通用 CRUD）
 */
public interface FilePathService extends IService<FilePath> {

    /** 用户文件夹列表（可按父文件夹过滤，层级/计数后端组装） */
    List<Map<String, Object>> getPathsByUser(Long userId, Long parentId);
}
