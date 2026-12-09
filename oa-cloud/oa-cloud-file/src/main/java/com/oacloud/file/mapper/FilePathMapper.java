package com.oacloud.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.file.entity.FilePath;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文件夹 Mapper - aoa_file_path（树形结构）
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD，文件夹树由 Service 组装。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface FilePathMapper extends BaseMapper<FilePath> {
}
