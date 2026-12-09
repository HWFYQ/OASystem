package com.oacloud.system.entity; // 实体类所在包：system模块的entity子包

import com.baomidou.mybatisplus.annotation.IdType;    // IdType: MyBatis-Plus主键生成策略枚举（AUTO数据库自增）
import com.baomidou.mybatisplus.annotation.TableId;  // @TableId: MyBatis-Plus注解，标记主键字段，可指定主键列名和生成策略
import com.baomidou.mybatisplus.annotation.TableName; // @TableName: MyBatis-Plus注解，指定该实体类对应的数据表名
import lombok.Data;                                 // @Data: Lombok注解，自动生成getter/setter/toString/equals/hashCode/无参构造器

import java.io.Serializable;                        // Serializable: Java序列化接口，实体类实现它才能在网络传输/Redis缓存中使用
import java.math.BigDecimal;                        // BigDecimal: Java高精度十进制数，财务金额计算必须用它避免浮点误差
import java.time.LocalDate;                         // LocalDate: Java 8时间API，仅含年月日不含时间
import java.time.LocalDateTime;                     // LocalDateTime: Java 8时间API，含年月日时分秒的日期时间

/**
 * 员工薪酬档案（版本化：调薪插新记录，结算取生效日期最新的记录）
 */
/* ====== 类注解：Lombok + MyBatis-Plus ====== */
@Data                                                                          // @Data: Lombok复合注解，为所有字段自动生成getter/setter/toString/equals/hashCode/无参构造器
@TableName("aoa_salary_profile")                                                 // @TableName: 指定实体类对应的数据库表名 "aoa_salary_profile"
public class SalaryProfile implements Serializable {                             // implements Serializable: 实现序列化接口，支持微服务间JSON传输和缓存

    private static final long serialVersionUID = 1L;                            // serialVersionUID: 序列化版本号（固定值1L，防止类结构变化时反序列化失败）

    /* ====== 主键 ====== */
    @TableId(value = "profile_id", type = IdType.AUTO)                          // @TableId(value, type): 指定主键列名=profile_id，生成策略=IdType.AUTO（数据库自增）
    private Long profileId;                                                      // profileId: 薪酬档案主键ID

    /* ====== 关联员工 ====== */
    /** 员工用户ID */
    private Long userId;                                                         // userId: 该薪酬档案所属员工的用户ID（aoa_user表的user_id）

    /* ====== 薪酬组成（薪资结算的计算基数） ====== */
    /** 基本工资 */
    private BigDecimal basicSalary;                                              // basicSalary: 基本工资（固定部分，通常等于月薪中的基础部分）

    /** 岗位工资 */
    private BigDecimal postSalary;                                               // postSalary: 岗位工资（与岗位级别挂钩，调岗时可能变化）

    /** 社保缴费基数 */
    private BigDecimal socialBase;                                               // socialBase: 社保（养老+医疗+失业）的缴费基数，计算社保个人/单位部分的依据

    /** 公积金缴费基数 */
    private BigDecimal fundBase;                                                 // fundBase: 住房公积金的缴费基数

    /** 专项附加扣除（每月） */
    private BigDecimal specialDeduction;                                         // specialDeduction: 个税专项附加扣除每月额度（子女教育、房贷、赡养老人等累加），计算个税时抵扣

    /* ====== 版本化控制 ====== */
    /** 生效日期 */
    private LocalDate effectiveFrom;                                             // effectiveFrom: 该薪酬档案记录的生效日期；版本化核心字段，调薪时插新记录+新生效日期，结算时取effectiveFrom<=结算月且最新的那条

    /* ====== 备注 + 审计字段 ====== */
    /** 备注（如调薪原因） */
    private String remark;                                                       // remark: 备注说明（如"2026年度调薪"+"晋升技术经理"等）

    /** 创建人ID */
    private Long createBy;                                                       // createBy: 创建人用户ID（通常是HR/财务人员的userId）

    /** 创建时间 */
    private LocalDateTime createTime;                                            // createTime: 记录插入数据库的时间
}