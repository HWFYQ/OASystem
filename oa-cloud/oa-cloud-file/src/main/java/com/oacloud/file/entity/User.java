package com.oacloud.file.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;

/**
 * 用户实体（只读） - 对应 aoa_user
 * 用于后端解析笔记作者姓名，前端不再兜底显示当前用户名。
 */
@Data
@TableName("aoa_user")
public class User implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 用户主键 */
    @TableId("user_id")
    private Long userId;

    /** 账号名 */
    private String userName;

    /** 真实姓名 */
    private String userRealname;

    /** 公司邮箱 */
    private String companyEmail;

    /** 个人邮箱 */
    private String personalMail;
}
