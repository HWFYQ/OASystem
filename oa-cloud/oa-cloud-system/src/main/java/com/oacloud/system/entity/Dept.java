package com.oacloud.system.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 部门实体 - 对应表 aoa_dept
 * 字段: dept_id, dept_name, parent_id, dept_floor, dept_tel, dept_email, manager_id, dept_create, dept_start
 */
@Data
@TableName("aoa_dept")
public class Dept implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId("dept_id")
    private Long deptId;

    /** 部门名称 */
    @TableField("dept_name")
    private String deptName;

    /** 父级部门ID */
    @TableField("parent_id")
    private Long parentId;

    /** 部门层级/楼层 (对应数据库 VARCHAR(50)) */
    @TableField("dept_floor")
    private String deptFloor;

    /** 部门电话 */
    @TableField("dept_tel")
    private String deptTel;

    /** 部门邮箱 */
    @TableField("dept_email")
    private String deptEmail;

    /** 部门经理ID */
    @TableField("manager_id")
    private Long managerId;

    /** 部门创建时间 */
    @TableField("dept_create")
    private Date deptCreate;

    /** 部门成立/开始时间 */
    @TableField("dept_start")
    private Date deptStart;

    // ===== 非数据库字段(用于展示) =====
    @TableField(exist = false)
    private String managerName;

    @TableField(exist = false)
    private String parentName;
}
