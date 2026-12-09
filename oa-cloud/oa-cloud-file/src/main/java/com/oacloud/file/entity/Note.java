package com.oacloud.file.entity;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 笔记 DTO（兼容旧前端参数，不直接映射数据库表；实际存 aoa_content content_type='NOTE'）
 */
@Data
public class Note implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 笔记ID（= aoa_content.content_id） */
    private Long noteId;

    /** 创建时间（展示字段，后端组装） */
    private Date createTime;

    /** 修改时间（展示字段，后端组装） */
    private Date modifyTime;

    /** 所属目录ID（转存 extra.catalogId） */
    private Long catalogId;

    /** 笔记正文 */
    // @NotBlank：Bean Validation 校验注解，正文不能为空/空白
    @NotBlank(message = "笔记内容不能为空")
    private String content;

    /** 笔记标题 */
    @NotBlank(message = "笔记标题不能为空")
    private String title;

    /** 笔记类型ID（转存 typeKey） */
    private Long typeId;

    /** 笔记状态ID（转存 statusKey） */
    private Long statusId;

    /** 笔记显示颜色（转存 extra.note_color） */
    private String noteColor;

    /** 附件文件ID（转存 attachIds） */
    private Long attachmentId;

    /** 作者用户ID */
    private Long userId;

    /** 作者姓名（展示字段，后端补齐） */
    private String author;

    /** 创建人ID（旧字段名，兼容前端） */
    private Long createrId;
}
