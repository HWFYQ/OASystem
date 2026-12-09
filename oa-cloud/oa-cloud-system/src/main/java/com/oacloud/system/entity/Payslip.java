package com.oacloud.system.entity; // 实体类所在包：system模块的entity子包

import com.baomidou.mybatisplus.annotation.IdType;    // IdType: MyBatis-Plus主键生成策略枚举（AUTO自动递增、INPUT手动输入等）
import com.baomidou.mybatisplus.annotation.TableId;  // @TableId: MyBatis-Plus注解，标记主键字段，可指定主键列名和生成策略
import com.baomidou.mybatisplus.annotation.TableName; // @TableName: MyBatis-Plus注解，指定该实体类对应的数据表名
import lombok.Data;                                 // @Data: Lombok注解，自动生成getter/setter/toString/equals/hashCode/无参构造器

import java.io.Serializable;                        // Serializable: Java序列化接口，实体类实现它才能在网络传输/Redis缓存中使用
import java.math.BigDecimal;                        // BigDecimal: Java高精度十进制数类型，财务金额计算必须用它避免浮点误差
import java.time.LocalDateTime;                     // LocalDateTime: Java 8时间API，不含时区的日期时间（比Date推荐）

/**
 * 工资条主表
 */
/* ====== 类注解：Lombok + MyBatis-Plus ====== */
@Data                                                                          // @Data: Lombok复合注解，为所有字段自动生成getter/setter/toString/equals/hashCode/无参构造器
@TableName("aoa_payslip")                                                       // @TableName: 指定实体类对应的数据库表名 "aoa_payslip"
public class Payslip implements Serializable {                                  // implements Serializable: 实现序列化接口，支持微服务间JSON传输和缓存

    private static final long serialVersionUID = 1L;                            // serialVersionUID: 序列化版本号（固定值，防止类结构变化时旧数据反序列化失败）

    /* ====== 主键 ====== */
    @TableId(value = "payslip_id", type = IdType.AUTO)                         // @TableId(value, type): 指定主键列名=payslip_id，生成策略=IdType.AUTO（数据库自增）
    private Long payslipId;                                                     // payslipId: 工资条主键ID，由数据库AUTO_INCREMENT自动生成

    /* ====== 关联员工信息（冗余存储，避免每次查用户表） ====== */
    /** 所属用户ID */
    private Long userId;                                                        // userId: 工资条所属的员工用户ID（aoa_user表的user_id）

    /** 员工工号 */
    private String employeeNo;                                                   // employeeNo: 员工工号（冗余存储，方便按工号查询）

    /** 员工姓名 */
    private String employeeName;                                                 // employeeName: 员工姓名（冗余存储，列表展示时不需要联表）

    /* ====== 工资所属年月 ====== */
    /** 年份 */
    private Integer year;                                                        // year: 工资所属年份（如2026）

    /** 月份 */
    private Integer month;                                                       // month: 工资所属月份（1-12）

    /* ====== 标题 ====== */
    /** 工资条标题，如 2026年04月工资条 */
    private String title;                                                        // title: 工资条标题，保存时由后端自动拼接（年份+"年"+月份+"月工资条"）

    /* ====== 金额合计（由saveOrUpdate方法自动重算） ====== */
    /** 应发合计 */
    private BigDecimal grossAmount;                                              // grossAmount: 应发合计金额（所有itemType=EARN的明细项累加）

    /** 应扣合计 */
    private BigDecimal deductionAmount;                                           // deductionAmount: 应扣合计金额（所有itemType=DEDUCT的明细项累加）

    /** 实发合计 */
    private BigDecimal netAmount;                                                // netAmount: 实发合计金额 = grossAmount - deductionAmount

    /* ====== 发布/已读状态 ====== */
    /** 是否已发布：0 未发布 1 已发布 */
    private Integer published;                                                   // published: 发布状态码（0=未发布，1=已发布）；只有已发布的工资条员工自助查询才能看到

    /** 员工是否已读：0 未读 1 已读 */
    private Integer readFlag;                                                    // readFlag: 员工已读标记（0=未读，1=已读）；员工首次在自助端查看时置1

    /** 员工已读时间 */
    private LocalDateTime readTime;                                              // readTime: 员工首次查看（已读）的时间戳

    /* ====== 审计字段 ====== */
    /** 创建人ID */
    private Long createBy;                                                       // createBy: 创建人用户ID（通常是财务人员的userId）

    /** 创建时间 */
    private LocalDateTime createTime;                                            // createTime: 记录插入数据库的时间

    /** 更新时间 */
    private LocalDateTime updateTime;                                            // updateTime: 记录最近一次更新的时间
}