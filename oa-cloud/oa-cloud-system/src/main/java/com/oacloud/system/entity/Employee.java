package com.oacloud.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("aoa_employee")
public class Employee implements Serializable {

    @TableId(value = "employee_id", type = IdType.AUTO)
    private Long employeeId;
    /** 登录用户名 */
    private String username;
    /** 员工工号 */
    private String employeeNo;
    private String realName;
    private String gender;
    /** 出生日期 */
    private LocalDate birthDate;
    private String mobile;
    /** 公司邮箱 */
    private String companyEmail;
    /** 个人邮箱 */
    private String personalMail;
    /** 家庭住址 */
    private String homeAddress;
    /** 身份证号 */
    private String idCard;
    /** HR_IMPORT / SELF_REGISTER / ACCOUNT_SYNC */
    private String source;
    private Long deptId;
    private Long positionId;
    private LocalDate hireDate;
    /** INTERN / PROBATION / REGULAR / OUTSOURCED */
    private String employmentType;
    /** PRE_ENTRY / ACTIVE / CONVERTED / ENDED */
    private String employmentStatus;
    private LocalDate employmentStart;
    private LocalDate employmentEnd;
    private Long mentorId;
    /** PENDING / APPROVED / REJECTED */
    private String status;
    private Long submittedBy;
    private LocalDateTime submitTime;
    private Long reviewedBy;
    private LocalDateTime reviewTime;
    private String reviewRemark;

    /** 关联的登录账号 aoa_user.user_id（仅查询返回，非表字段） */
    @TableField(exist = false)
    private Long userId;

    @TableField(exist = false)
    private String deptName;
    @TableField(exist = false)
    private String positionName;
    @TableField(exist = false)
    private String submitterName;
    @TableField(exist = false)
    private String reviewerName;
    @TableField(exist = false)
    private String mentorName;
}
