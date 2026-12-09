package com.oacloud.address.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 通讯录实体 - 对应新表 aoa_contact
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射联系人表 aoa_contact
@Data
@TableName("aoa_contact")
public class Contact implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 联系人主键，数据库自增 */
    @TableId(value = "contact_id", type = IdType.AUTO)
    private Long contactId;

    /** 创建者用户ID */
    private Long userId;

    /** 姓名 */
    private String name;

    /** 公司（冗余名称，展示用） */
    private String company;

    /** 关联公司ID（aoa_company） */
    private Long companyId;

    /** 职位 */
    private String position;

    /** 手机 */
    private String mobile;

    /** 电话 */
    private String telephone;

    /** 邮箱 */
    private String email;

    /** 地址 */
    private String address;

    /** QQ */
    private String qq;

    /** 拼音（用于A-Z分组） */
    private String pinyin;

    /** 备注 */
    private String remark;

    /** 创建时间 */
    private LocalDateTime createTime;
}
