package com.oacloud.discuss.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 字典实体（只读） - 对应 aoa_dict
 * 讨论区类型/状态名称与颜色由后端从字典读取返回，前端不硬编码。
 */
@Data
@TableName("aoa_dict")
public class Dict implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 字典主键，数据库自增 */
    @TableId(value = "dict_id", type = IdType.AUTO)
    private Long dictId;

    /** 字典分组名 */
    private String dictModel;

    /** 字典键 */
    private String dictKey;

    /** 字典值（前端显示的中文名称） */
    private String dictValue;

    /** 显示颜色 */
    private String dictColor;
}
