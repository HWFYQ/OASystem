package com.oacloud.system.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;

/**
 * 用户实体 - 对应表 aoa_user
 * 字段含 settings(JSON)，使用 String 存储，Service 层用 Hutool JSONUtil 互转
 */
@Data
@TableName("aoa_user")
public class User implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId("user_id")
    private Long userId;

    /** 用户名(登录账号) */
    @NotBlank(message = "用户名不能为空")
    private String userName;

    /** 员工工号 */
    private String employeeNo;

    /** 密码 */
    @NotBlank(message = "密码不能为空")
    private String password;

    /** 真实姓名 */
    private String userRealname;

    /** 性别 */
    private String userSex;

    /** 角色ID */
    private Long roleId;

    /** 部门ID */
    private Long deptId;

    /** 职位ID */
    private Long positionId;

    /** 上级/父用户ID (直属领导) */
    private Long fatherId;

    /** 手机号 */
    private String userMobile;

    /** 公司邮箱 */
    private String companyEmail;

    /** 个人邮箱 */
    private String personalMail;

    /** 座机号码 */
    private String userTel;

    /** 地址 */
    private String userAddress;

    /** 生日 */
    private Date userBirth;

    /** 年龄 */
    private Integer userAge;

    /** 学历 */
    private String userEdu;

    /** 身份证号 */
    private String userIdcard;

    /** 银行账号 */
    private String userBank;

    /** 母亲姓名(密保) */
    private String userMothername;

    /** 密码提示 */
    private String userPasswordhint;

    /** 职级/排序号 */
    private Long userRank;

    /** 用户头像路径 */
    private String userImage;

    /** 用户签名 */
    private String userSign;

    /** 主题偏好 */
    private String userTheme;

    /** 入职时间 */
    private Date userJointime;

    /** 上次登录IP */
    private String userLastip;

    /** 上次登录时间 */
    private Date userLastlogintime;

    /** 是否在职: 1在职 0离职 */
    private Integer userIsoffice;

    /** 注册审核状态: 0待审核 1已通过 2已驳回 */
    private Integer registrationStatus;

    /** INTERN / PROBATION / REGULAR / OUTSOURCED */
    private String employmentType;

    /** PENDING / ACTIVE / SUSPENDED / EXPIRED / DEPARTED */
    private String accountStatus;

    private LocalDate validFrom;

    private LocalDate validUntil;

    /** 实习或试用期导师 */
    private Long mentorId;

    /** 是否来自登录页自助注册 */
    private Integer selfRegistered;

    /** 注册审核人 */
    private Long registrationReviewBy;

    /** 注册审核时间 */
    private Date registrationReviewTime;

    /** 注册审核意见 */
    private String registrationReviewRemark;

    /** 是否留宿: 1是 0否 */
    private Integer userIsstay;

    /** 假期(剩余天数) */
    private Integer holiday;

    /** 薪资 */
    private Double salary;

    /**
     * 用户个性化设置 JSON
     * 例: {"language":"zh-CN","sidebarCollapsed":false,"notify":true}
     */
    private String settings;

    // ===== 非数据库字段(用于展示) =====
    @TableField(exist = false)
    private String deptName;

    @TableField(exist = false)
    private String roleName;

    @TableField(exist = false)
    private String positionName;

    /** 当前生效角色，roleId 继续作为兼容主角色。 */
    @TableField(exist = false)
    private List<Long> roleIds;

    @TableField(exist = false)
    private String token;
}
