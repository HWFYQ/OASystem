package com.oacloud.system.entity; // 实体类所在包：system模块的entity子包

import com.baomidou.mybatisplus.annotation.IdType;    // IdType: MyBatis-Plus主键生成策略枚举（AUTO数据库自增）
import com.baomidou.mybatisplus.annotation.TableId;  // @TableId: MyBatis-Plus注解，标记主键字段
import com.baomidou.mybatisplus.annotation.TableName; // @TableName: MyBatis-Plus注解，指定该实体类对应的数据表名
import lombok.Data;                                 // @Data: Lombok注解，自动生成getter/setter/toString/equals/hashCode/无参构造器

import java.io.Serializable;                        // Serializable: Java序列化接口，实体类实现它才能在网络传输/缓存中使用
import java.math.BigDecimal;                        // BigDecimal: Java高精度十进制数，用于存储比例/金额参数值

/**
 * 薪酬缴费参数（键值式）
 */
/* ====== 类注解 ====== */
@Data                                                                          // @Data: Lombok复合注解，为所有字段自动生成getter/setter等
@TableName("aoa_salary_param")                                                  // @TableName: 指定实体类对应的数据库表名 "aoa_salary_param"
public class SalaryParam implements Serializable {                              // implements Serializable: 实现序列化接口

    private static final long serialVersionUID = 1L;                            // serialVersionUID: 序列化版本号

    /* ====== 主键 ====== */
    @TableId(value = "param_id", type = IdType.AUTO)                            // @TableId: 指定主键列名=param_id，生成策略=IdType.AUTO（数据库自增）
    private Long paramId;                                                        // paramId: 参数主键ID

    /* ====== 键值式参数（key=paramCode, value=paramValue） ====== */
    /** 参数编码，如 SOCIAL_PENSION_RATE */
    private String paramCode;                                                    // paramCode: 参数唯一编码（如SOCIAL_PENSION_RATE=养老保险个人缴费比例、FUND_RATE=公积金比例）

    /** 参数名称 */
    private String paramName;                                                    // paramName: 参数的中文显示名称（如"养老保险个人比例"）

    /** 参数值（比例或金额） */
    private BigDecimal paramValue;                                               // paramValue: 参数值（比例存如0.08表示8%，固定金额存如300）

    /** 说明 */
    private String remark;                                                       // remark: 参数说明（如"养老个人缴费比例8%"）
}