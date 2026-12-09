package com.oacloud.mail.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 文件实体（只读） - 对应 aoa_file_list
 * 邮件详情需要展示附件真实名称/大小，邮件服务与文件服务共用同一个库，
 * 因此这里直接查询，不再让前端逐个调用文件服务。
 */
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

    /** 后缀名，如 .png */
    private String fileShuffix;

    /** MIME 类型 */
    private String fileType;

    /** 服务器存储路径 */
    private String filePath;

    private Long pathId;

    private Long userId;

    private LocalDateTime uploadTime;

    private Integer isDeleted;

    /** 关联模型：mail/note/discuss/... */
    private String model;

    private Long modelId;
}
