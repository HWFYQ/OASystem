package com.oacloud.system.dto; // DTO所在包：system模块的dto子包（Data Transfer Object，数据传输对象）

import jakarta.validation.constraints.NotNull;                     // @NotNull: Jakarta Bean Validation注解，标记该字段不能为null，Controller层@Valid时自动校验
import lombok.Data;                                              // @Data: Lombok注解，自动生成getter/setter/toString/equals/hashCode/无参构造器

import java.math.BigDecimal;                                     // BigDecimal: Java高精度十进制数，财务金额字段都用它
import java.time.LocalDate;                                      // LocalDate: Java 8时间API，仅含年月日不含时间

/**
 * 薪酬档案保存 DTO（每次保存插入一条新版本记录）
 */
/* ====== 类注解 ====== */
@Data                                                                          // @Data: Lombok复合注解，为所有字段自动生成getter/setter等
public class SalaryProfileDTO {                                                 // SalaryProfileDTO: Controller→Service的参数载体，保存薪酬档案时前端传入的JSON会被Spring Boot自动反序列化成此对象

    /* ====== 关联员工 ====== */
    /** 员工用户ID */
    @NotNull(message = "请选择员工")                                             // @NotNull(message): 非null校验，Controller上加@Valid时，userId为null会触发校验失败返回400
    private Long userId;                                                        // userId: 要保存薪酬档案的员工用户ID（aoa_user表的user_id）

    /* ====== 薪酬组成 ====== */
    /** 基本工资 */
    private BigDecimal basicSalary;                                              // basicSalary: 基本工资（存null则结算时视为0）

    /** 岗位工资 */
    private BigDecimal postSalary;                                               // postSalary: 岗位工资

    /** 社保缴费基数 */
    private BigDecimal socialBase;                                               // socialBase: 社保缴费基数

    /** 公积金缴费基数 */
    private BigDecimal fundBase;                                                 // fundBase: 公积金缴费基数

    /** 专项附加扣除（每月） */
    private BigDecimal specialDeduction;                                         // specialDeduction: 个税专项附加扣除每月额度

    /* ====== 版本化控制 ====== */
    /** 生效日期 */
    @NotNull(message = "请选择生效日期")                                         // @NotNull(message): 非null校验，生效日期必填
    private LocalDate effectiveFrom;                                             // effectiveFrom: 该条薪酬档案的生效日期（版本化核心：调薪时插新记录+新生效日）

    /* ====== 备注 ====== */
    /** 备注 */
    private String remark;                                                       // remark: 备注（如"2026年度调薪""晋升研发组长"等）
}