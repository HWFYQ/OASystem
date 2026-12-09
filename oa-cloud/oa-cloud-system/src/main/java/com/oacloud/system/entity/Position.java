package com.oacloud.system.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 职位实体 - 对应表 aoa_position
 * 字段: position_id, name, level, describe, dept_id, create_time
 */
@Data
@TableName("aoa_position")
public class Position implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId("position_id")
    private Long positionId;

    /** 职位名称 */
    private String name;

    /** 职级 */
    private Integer level;

    /**
     * 职位描述。describe 是 MySQL 保留关键字，必须在 MyBatis-Plus 生成的 SQL 中转义。
     */
    @com.baomidou.mybatisplus.annotation.TableField("`describe`")
    private String describe;

    /** 所属部门ID */
    private Long deptId;

    /** 创建时间 */
    private Date createTime;

    // ===== 非数据库字段(用于展示) =====
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private String deptName;
}
