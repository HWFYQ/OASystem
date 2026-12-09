package com.oacloud.file.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 通用关系实体 - 对应新表 aoa_rel
 * 文件分享 rel_type='FILE_SHARE'，笔记分享 rel_type='NOTE_SHARE'
 */
@Data
@TableName(value = "aoa_rel", autoResultMap = true)
public class Rel implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 关系记录主键，数据库自增 */
    @TableId(value = "rel_id", type = IdType.AUTO)
    private Long relId;

    /** 关系类型（大写字串） */
    private String relType;

    /** 源ID（如 file_id / content_id(note)） */
    private Long sourceId;

    /** 目标ID（如 user_id） */
    private Long targetId;

    /** 已读标记 */
    private Integer readFlag;

    /** 星标标记 */
    private Integer starFlag;

    /** 垃圾桶标记 */
    private Integer trashFlag;

    /** 状态 key */
    private String statusKey;

    /** 排序值 */
    private Integer sortValue;

    /** 扩展 JSON */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> extra;

    /** 创建时间 */
    private LocalDateTime createTime;
}
