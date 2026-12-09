package com.oacloud.file.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.oacloud.file.entity.FilePath;
import com.oacloud.file.mapper.FilePathMapper;
import com.oacloud.file.service.FilePathService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 文件夹业务实现：按用户/父文件夹查询未删除文件夹（树形结构前端按 parentId 渲染）。
 */
// @Service：注册为业务 Bean；继承 ServiceImpl 获得 MyBatis-Plus 通用 CRUD
@Service
public class FilePathServiceImpl extends ServiceImpl<FilePathMapper, FilePath> implements FilePathService {

    /** 用户文件夹列表：按层级与名称排序，parentId 为空时查全部层级 */
    @Override
    public List<Map<String, Object>> getPathsByUser(Long userId, Long parentId) {
        QueryWrapper<FilePath> qw = new QueryWrapper<>();
        if (userId != null) qw.eq("path_user", userId);
        if (parentId != null) {
            qw.eq("parent_id", parentId);
        }
        qw.eq("is_deleted", 0).orderByAsc("depth").orderByAsc("path_name");
        List<FilePath> list = this.list(qw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (FilePath p : list) {
            Map<String, Object> m = new HashMap<>();
            m.put("pathId", p.getPathId());
            m.put("pathName", p.getPathName());
            m.put("parentId", p.getParentId());
            m.put("pathUser", p.getPathUser());
            m.put("pathDept", p.getPathDept());
            m.put("depth", p.getDepth());
            m.put("createTime", p.getCreateTime());
            result.add(m);
        }
        return result;
    }
}
