package com.oacloud.process.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 流程节点连线 Entity - aoa_process_node_link
 * 描述节点之间的走向与条件分支，如 total_money > 5000 走总经理。
 */
@Data
// 表名与类名不同，必须用 @TableName 指定
@TableName("aoa_process_node_link")
public class ProcessNodeLink implements Serializable {

    // 序列化版本号
    private static final long serialVersionUID = 1L;

    // 主键：link_id 由数据库自增
    @TableId(value = "link_id", type = IdType.AUTO)
    private Long linkId;

    // 属于哪一套流程定义（aoa_process_definition.def_id），一个定义下的一组连线构成审批拓扑
    private Long defId;

    /** 来源节点编码 */
    // 例："manager"；审批通过后从这里出发去找下一条连线。
    // 库里的列名就是 source_node_code：MyBatis-Plus 默认按"驼峰转下划线"把 sourceNodeCode 映射过去，所以不用写 @TableField
    private String sourceNodeCode;

    /** 目标节点编码 */
    // 例："hr"；条件成立时流程推进到这个节点
    private String targetNodeCode;

    /** 条件表达式 */
    // 为空表示无条件直走；非空例："total_money > 5000"、"days >= 3 && dept_id == 2"
    // 由 ConditionEvaluator 解析求值（支持 || && ! 括号与 > >= < <= == !=）
    private String conditionExpr;

    /** 是否默认分支（无条件兜底） */
    // 1 = 所有条件都不成立时走这条；同一来源节点最多一条默认分支，防止走到两个地方
    private Integer isDefault;

    // 同一来源节点有多条连线时的判定顺序，数字小的先判断；默认分支一般放最后
    private Integer sortOrder;
}
