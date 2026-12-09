package com.oacloud.system.entity; // 实体类所在包：system模块的entity子包

import com.baomidou.mybatisplus.annotation.IdType;    // IdType: MyBatis-Plus主键生成策略枚举（AUTO数据库自增）
import com.baomidou.mybatisplus.annotation.TableId;  // @TableId: MyBatis-Plus注解，标记主键字段，可指定主键列名和生成策略
import com.baomidou.mybatisplus.annotation.TableName; // @TableName: MyBatis-Plus注解，指定该实体类对应的数据表名
import lombok.Data;                                 // @Data: Lombok注解，自动生成getter/setter/toString/equals/hashCode/无参构造器

import java.io.Serializable;                        // Serializable: Java序列化接口，实体类实现它才能在网络传输/Redis缓存中使用
import java.math.BigDecimal;                        // BigDecimal: Java高精度十进制数，财务金额计算必须用它避免浮点误差

/**
 * 工资条薪酬项目明细
 */
/* ====== 类注解：Lombok + MyBatis-Plus ====== */
@Data                                                                          // @Data: Lombok复合注解，为所有字段自动生成getter/setter/toString/equals/hashCode/无参构造器
@TableName("aoa_payslip_item")                                                  // @TableName: 指定实体类对应的数据库表名 "aoa_payslip_item"
public class PayslipItem implements Serializable {                              // implements Serializable: 实现序列化接口，支持微服务间JSON传输和缓存

    private static final long serialVersionUID = 1L;                            // serialVersionUID: 序列化版本号（固定值1L，防止类结构变化时反序列化失败）

    /* ====== 主键 ====== */
    @TableId(value = "item_id", type = IdType.AUTO)                             // @TableId(value, type): 指定主键列名=item_id，生成策略=IdType.AUTO（数据库自增）
    private Long itemId;                                                         // itemId: 明细项主键ID，由数据库AUTO_INCREMENT自动生成

    /* ====== 关联主表 ====== */
    /** 工资条ID */
    private Long payslipId;                                                      // payslipId: 关联的工资条主表ID（aoa_payslip表的payslip_id），多对一外键

    /* ====== 明细项基本信息 ====== */
    /** 项目名称，如基本工资、岗位工资 */
    private String itemName;                                                     // itemName: 工资项目的显示名称（如"基本工资""岗位工资""社保个人""项目提成"）

    /** 项目编码，如 BASIC_SALARY */
    private String itemCode;                                                     // itemCode: 工资项目的业务编码（如BASIC_SALARY、POST_SALARY、SOCIAL_PERSONAL、PROJECT_COMMISSION），可选

    /** 项目类型：EARN 应发 / DEDUCT 应扣 */
    private String itemType;                                                     // itemType: 项目类型枚举（EARN=应发项增加实发工资，DEDUCT=应扣项减少实发工资）

    /** 金额 */
    private BigDecimal amount;                                                   // amount: 该明细项的金额（BigDecimal类型，保证财务精度）

    /** 说明/取数配置 */
    private String remark;                                                       // remark: 备注说明（如取数来源、计算说明等）

    /** 排序号 */
    private Integer sortOrder;                                                   // sortOrder: 排序序号（用于按固定顺序展示明细项，saveOrUpdate时会根据items传入顺序自动填充）

    /* ====== 幂等 + 业务溯源字段 ====== */
    /** 幂等键：COMMISSION:{allocId}，唯一索引防重复发放 */
    private String bizKey;                                                       // bizKey: 幂等键（如"COMMISSION:rdmAlloc_12345"），唯一索引防重复发放，网络重试不会重复加钱

    /** 来源类型：RDM_COMMISSION 等，人工录入为空 */
    private String sourceType;                                                   // sourceType: 工资项来源类型（RDM_COMMISSION=项目管理模块提成发放，人工录入=null/空）

    /** 来源单据ID */
    private Long sourceId;                                                       // sourceId: 来源业务单据ID（如RDM项目提成分配单ID），实现跨模块溯源
}