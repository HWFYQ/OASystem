package com.oacloud.file.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.oacloud.file.entity.FileList;
import com.oacloud.file.mapper.FileListMapper;
import com.oacloud.file.service.FileListService;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 文件业务实现：列表/回收站（is_deleted 标记）+ 兼容旧字段Map组装。
 */
// @Service：注册为业务 Bean；继承 ServiceImpl 获得 MyBatis-Plus 通用 CRUD
@Service
public class FileListServiceImpl extends ServiceImpl<FileListMapper, FileList> implements FileListService {

    /**
     * 分页查询文件列表：按用户/文件夹/文件名过滤；trash=true 查回收站，否则查正常文件。
     */
    @Override
    public IPage<Map<String, Object>> getFilePage(Long current, Long size, Long userId, Long parentPathId, String fileName, Boolean trash) {
        QueryWrapper<FileList> qw = new QueryWrapper<>();
        if (userId != null) qw.eq("user_id", userId);
        if (parentPathId != null) qw.eq("path_id", parentPathId);
        if (fileName != null && !fileName.isEmpty()) qw.like("file_name", fileName);
        // 回收站与正常文件靠 is_deleted 区分
        int delFlag = (trash != null && trash) ? 1 : 0;
        qw.eq("is_deleted", delFlag);
        qw.orderByDesc("upload_time");

        Page<FileList> page = new Page<>(current, size);
        IPage<FileList> p = this.page(page, qw);

        List<Map<String, Object>> records = new ArrayList<>();
        for (FileList f : p.getRecords()) {
            records.add(toMap(f));
        }
        Page<Map<String, Object>> result = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());
        result.setRecords(records);
        return result;
    }

    /** 某用户的正常文件列表（Feign 使用，按上传时间倒序） */
    @Override
    public List<Map<String, Object>> getFilesByUser(Long userId) {
        QueryWrapper<FileList> qw = new QueryWrapper<>();
        qw.eq("user_id", userId).eq("is_deleted", 0).orderByDesc("upload_time");
        List<FileList> list = this.list(qw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (FileList f : list) result.add(toMap(f));
        return result;
    }

    /** 移入回收站（is_deleted 置 1，磁盘文件保留可恢复） */
    @Override
    public boolean moveToTrash(Long id) {
        FileList f = this.getById(id);
        if (f == null) return false;
        f.setIsDeleted(1);
        return this.updateById(f);
    }

    /** 从回收站恢复（is_deleted 置回 0） */
    @Override
    public boolean restoreFromTrash(Long id) {
        FileList f = this.getById(id);
        if (f == null) return false;
        f.setIsDeleted(0);
        return this.updateById(f);
    }

    /** 清空回收站：逐条物理删除该用户所有回收站文件记录（磁盘文件由清理策略另行处理） */
    @Override
    public boolean clearTrash(Long userId) {
        QueryWrapper<FileList> qw = new QueryWrapper<>();
        qw.eq("user_id", userId).eq("is_deleted", 1);
        List<FileList> list = this.list(qw);
        for (FileList f : list) {
            this.removeById(f.getFileId());
        }
        return true;
    }

    /**
     * 转为兼容旧 Controller 返回字段的 Map
     */
    private Map<String, Object> toMap(FileList f) {
        Map<String, Object> m = new HashMap<>();
        m.put("fileId", f.getFileId());
        m.put("fileName", f.getFileName());
        m.put("filePath", f.getFilePath());
        m.put("fileShuffix", f.getFileShuffix());
        m.put("fileSize", f.getFileSize());
        m.put("fileType", f.getFileType());
        m.put("fileUploadTime", f.getUploadTime());
        m.put("fileUser", f.getUserId());
        m.put("fileIsshare", 0L); // 旧字段兼容（分享通过 aoa_rel 查）
        m.put("fileIstrash", f.getIsDeleted() != null && f.getIsDeleted() == 1 ? 1L : 0L);
        m.put("fileParentPath", f.getPathId());
        m.put("content", null); // 文本内容旧字段
        m.put("model", f.getModel());
        m.put("modelId", f.getModelId());
        return m;
    }
}
