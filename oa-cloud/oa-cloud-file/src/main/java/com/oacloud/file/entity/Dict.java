package com.oacloud.file.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 字典实体 - 对应新表 aoa_dict
 * 笔记分类用：dict_model='note_catalog', dict_key=分类ID（字符串数字）, dict_value=分类名, extra={parentId, userId}
 * 笔记类型用：dict_model='note_type'
 */
@Data
@TableName("aoa_dict")
public class Dict implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 字典模型（如 note_catalog / note_type） */
    private String dictModel;

    /** 字典 key（分类id） */
    private String dictKey;

    /** 字典值（分类名） */
    private String dictValue;

    /** 字典颜色 */
    private String dictColor;
}
