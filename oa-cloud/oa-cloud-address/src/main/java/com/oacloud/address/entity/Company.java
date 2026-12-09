package com.oacloud.address.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 通讯录公司实体 - 对应表 aoa_company
 * 外部合作公司（客户/供应商等），联系人 aoa_contact.company_id 关联
 */
// @Data：Lombok 自动生成 getter/setter 等；@TableName：映射公司表 aoa_company
@Data
@TableName("aoa_company")
public class Company implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 公司主键，数据库自增 */
    @TableId(value = "company_id", type = IdType.AUTO)
    private Long companyId;

    /** 公司名称 */
    private String companyName;

    /** 公司类型/行业：软件开发公司、贸易销售公司、咨询服务公司、制造企业、文化传媒公司等 */
    private String industry;

    /** 公司地址 */
    private String address;

    /** 备注 */
    private String remark;

    /** 创建人 */
    private Long userId;

    /** 创建时间 */
    private LocalDateTime createTime;
}
