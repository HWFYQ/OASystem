package com.oacloud.file.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.file.entity.FileList;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文件 Mapper - aoa_file_list
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD，文件的增删查改都走本接口。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface FileListMapper extends BaseMapper<FileList> {
}
