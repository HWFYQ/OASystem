package com.oacloud.notice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.notice.entity.FileList;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文件 Mapper - aoa_file_list
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD（公告附件信息只读查询）。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface FileListMapper extends BaseMapper<FileList> {
}
