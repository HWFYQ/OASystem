package com.oacloud.notice.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 用户实体（只读） - 对应 aoa_user
 * 用于后端组装公告发布人姓名，前端不再兜底显示"系统"。
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：只读映射用户表 aoa_user
@Data
@TableName("aoa_user")
public class User implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 用户主键 */
    @TableId("user_id")
    private Long userId;

    /** 用户名(登录账号) */
    private String userName;

    /** 真实姓名 */
    private String userRealname;

    /** 公司邮箱 */
    private String companyEmail;

    /** 个人邮箱 */
    private String personalMail;

    /** 员工工号 */
    private String employeeNo;

    /** 部门ID */
    private Long deptId;
}
