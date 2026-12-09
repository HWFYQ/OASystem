package com.oacloud.file.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.oacloud.file.entity.FileList;

import java.util.List;
import java.util.Map;

/**
 * 文件业务接口（继承 IService 获得通用 CRUD）
 */
public interface FileListService extends IService<FileList> {

    /** 分页查询文件列表（用户/文件夹/文件名/回收站条件过滤，展示字段后端组装） */
    IPage<Map<String, Object>> getFilePage(Long current, Long size, Long userId, Long parentPathId, String fileName, Boolean trash);

    /** 某用户的文件列表（Feign 使用） */
    List<Map<String, Object>> getFilesByUser(Long userId);

    /** 移入回收站（is_deleted 置 1） */
    boolean moveToTrash(Long id);

    /** 从回收站恢复 */
    boolean restoreFromTrash(Long id);

    /** 清空回收站（物理删除该用户全部回收站文件） */
    boolean clearTrash(Long userId);
}
