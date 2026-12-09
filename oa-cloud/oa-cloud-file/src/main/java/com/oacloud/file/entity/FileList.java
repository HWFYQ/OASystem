package com.oacloud.file.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 文件实体 - 对应新表 aoa_file_list
 * model/model_id：实现"附件通用索引"
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射文件表 aoa_file_list
@Data
@TableName("aoa_file_list")
public class FileList implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 文件id */
    @TableId(value = "file_id", type = IdType.AUTO)
    private Long fileId;

    /** 文件名字 */
    @NotBlank(message = "文件名不能为空")
    private String fileName;

    /** 文件大小 — 存VARCHAR兼容两种格式：
     *   1) SQL旧模拟数据带单位格式化展示(如 "190 KB"、"4.9 MB")
     *   2) 新上传接口写入纯字节数字符串(如 "194560")
     *  前端 formatSize 统一识别后展示，避免 JDBC 取 ResultSet 时把字符串转 Long 失败
     */
    private String fileSize;

    /** 文件后缀名 */
    private String fileShuffix;

    /** 文件类型 */
    private String fileType;

    /** 文件存储路径 */
    private String filePath;

    /** 所属文件夹 path_id */
    private Long pathId;

    /** 上传用户id */
    private Long userId;

    /** 上传时间 */
    private LocalDateTime uploadTime;

    /** 是否删除 0=正常 1=删除(回收站) */
    private Integer isDeleted;

    /** 关联模型：mail/note/discuss/... */
    private String model;

    /** 关联模型ID */
    private Long modelId;

    // ======== 兼容旧 Controller 字段的临时 getter/setter（逻辑层做适配即可，Controller 返回 Map 时映射） ========
    // 旧字段: fileUploadTime, fileUser, fileIsshare, fileIstrash, fileParentPath, content
    // 这些通过 Controller 返回 Map 时手动组装，不需要在 Entity 里硬加 @TableField(exist=false)
}
