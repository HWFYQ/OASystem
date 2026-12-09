package com.oacloud.address.entity;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 通讯录 DTO - 兼容旧前端参数（原 Address/Director）
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class Address implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 联系人ID */
    private Long directorId;

    /** 姓名 */
    private String directorName;

    /** 序号 */
    private Long directorNumber;

    /** 手机号 */
    private Long directorPhone;

    /** 地址 */
    private String directorAddress;

    /** 公司名称（冗余展示字段） */
    private String directorCompany;
    /** 关联公司ID */
    private Long directorCompanyId;

    /** 邮编 */
    private Long directorPostcode;

    /** 邮箱 */
    private String directorEmail;

    /** 创建者用户ID */
    private Long directorUserId;

    /** 联系人职位，对应 aoa_contact.position。 */
    private String position;

    /** 拼音（前端 A-Z 分组用） */
    private String pinyin;

    /** 备注 */
    private String remark;

    /** 关联部门ID */
    private Long deptId;

    /** 关联职位ID */
    private Long positionId;
}
