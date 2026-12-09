package com.oacloud.mail.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;

import java.io.Serializable;
import java.util.Map;

/**
 * 邮件服务使用的用户实体 - 对应表 aoa_user
 */
@Data
@TableName(value = "aoa_user", autoResultMap = true)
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

    /**
     * 用户个性化设置 JSON / Map
     * 例: {"accounts": [...]}
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> settings;
}
