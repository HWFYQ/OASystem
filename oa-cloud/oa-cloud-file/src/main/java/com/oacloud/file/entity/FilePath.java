package com.oacloud.file.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 文件夹实体 - 对应新表 aoa_file_path（树形）
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射文件夹表 aoa_file_path
@Data
@TableName("aoa_file_path")
public class FilePath implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 路径id */
    @TableId(value = "path_id", type = IdType.AUTO)
    private Long pathId;

    /** 路径/文件夹名称 */
    private String pathName;

    /** 父路径id（根为null或0） */
    private Long parentId;

    /** 所属用户id */
    private Long pathUser;

    /** 所属部门id */
    private Long pathDept;

    /** 层级深度（根=1） */
    private Integer depth;

    /** 是否删除 0=正常 1=删除 */
    private Integer isDeleted;

    /** 创建时间 */
    private LocalDateTime createTime;
}
