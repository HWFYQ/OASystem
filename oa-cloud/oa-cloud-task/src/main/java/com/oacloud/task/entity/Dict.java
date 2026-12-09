package com.oacloud.task.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 字典实体（只读） - 对应 aoa_dict
 * 任务状态/类型名称与颜色由后端读字典返回，前端不硬编码映射。
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射字典表 aoa_dict
@Data
@TableName("aoa_dict")
public class Dict implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 字典主键，数据库自增 */
    @TableId(value = "dict_id", type = IdType.AUTO)
    private Long dictId;

    /** 字典分组名，如 task_status / task_type */
    private String dictModel;

    /** 字典键（状态/类型的 key 值） */
    private String dictKey;

    /** 字典值（前端显示的中文名称） */
    private String dictValue;

    /** 显示颜色（前端状态标签配色） */
    private String dictColor;

    /** 排序值 */
    private Integer sortValue;
}
