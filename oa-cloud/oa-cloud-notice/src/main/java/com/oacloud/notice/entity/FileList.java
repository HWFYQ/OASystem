package com.oacloud.notice.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 文件实体（只读） - 对应 aoa_file_list
 * 公告附件名称/大小/是否可预览由后端组装，前端只渲染。
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射文件表 aoa_file_list
@Data
@TableName("aoa_file_list")
public class FileList implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 文件主键，数据库自增 */
    @TableId(value = "file_id", type = IdType.AUTO)
    private Long fileId;

    /** 文件名（不含后缀） */
    private String fileName;

    /** 文件大小：VARCHAR，可能是字节数字符串，也可能是 "190 KB" 这类已格式化文本 */
    private String fileSize;

    /** 后缀名，如 .pdf */
    private String fileShuffix;

    /** MIME 类型 */
    private String fileType;

    /** 服务器存储路径 */
    private String filePath;

    private Long pathId;

    private Long userId;

    private LocalDateTime uploadTime;

    private Integer isDeleted;

    /** 关联模型：notice/note/discuss/... */
    private String model;

    private Long modelId;
}
