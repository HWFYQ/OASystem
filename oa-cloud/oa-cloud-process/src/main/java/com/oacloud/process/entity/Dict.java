package com.oacloud.process.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 字典实体（只读） - 对应 aoa_dict。
 *
 * <p>流程状态/类型名称与颜色由后端读字典返回，前端不硬编码映射。
 * 一张表存所有字典：{@code dict_model} 是分组（如 process_status / process_type），
 * {@code dict_key} 是该分组下的编码，{@code dict_value} 是给用户看的中文名，{@code dict_color} 决定标签颜色。</p>
 */
@Data
// @TableName 指定对应的物理表名；实体类名与表名不一致时必须写
@TableName("aoa_dict")
public class Dict implements Serializable {

    // 序列化版本号
    private static final long serialVersionUID = 1L;

    // value = "dict_id" 是表里的列名；type = IdType.AUTO 表示主键由数据库自增生成
    @TableId(value = "dict_id", type = IdType.AUTO)
    private Long dictId;

    /** 字典分组：process_status（流程状态）/ process_type（流程类型）等 */
    // 相当于"字典分类"：同一个 key 在不同 model 下含义不同（如 key=1 在 process_status 是"待审批"）
    private String dictModel;

    /** 分组内的编码：状态是 1~5，类型是 holiday/bursement 等 */
    // 库里是字符串；Service 读出来后会尝试转成数字给前端下拉用（转不了就原样返回字符串）
    private String dictKey;

    /** 编码对应的中文名，展示给用户 */
    // 例：dict_key=2 → dict_value="审批中"
    private String dictValue;

    /** 标签颜色（十六进制色值或主题色名），前端直接套用 */
    // 例："#409EFF" 表示蓝色标签，前端不再自己判断"这个状态该用什么颜色"
    private String dictColor;

    /** 同组内的排序值，数字小的排在前面 */
    // getDict 返回前按这个字段升序排序，保证下拉框里的顺序稳定
    private Integer sortValue;
}
