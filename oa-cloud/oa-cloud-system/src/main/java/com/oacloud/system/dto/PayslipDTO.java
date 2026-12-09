package com.oacloud.system.dto; // DTO所在包：system模块的dto子包（Data Transfer Object，数据传输对象）

import lombok.Data;                                 // @Data: Lombok注解，自动生成getter/setter/toString/equals/hashCode/无参构造器

import java.math.BigDecimal;                        // BigDecimal: Java高精度十进制数，财务金额计算必须用它避免浮点误差
import java.util.List;                              // List: Java集合接口，有序可重复，这里用于承载多条工资明细项

/**
 * 工资条新增/编辑入参
 */
/* ====== 类注解 ====== */
@Data                                                                          // @Data: Lombok复合注解，为所有字段和内部类的字段自动生成getter/setter等
public class PayslipDTO {                                                       // PayslipDTO: Controller和Service之间的数据传输对象（前端→后端的参数载体）

    /* ====== 工资条主表字段 ====== */
    /** 工资条ID，编辑时必填 */
    private Long payslipId;                                                     // payslipId: 编辑/更新时传已有工资条ID，新增时传null

    /** 员工用户ID */
    private Long userId;                                                        // userId: 工资条所属员工的用户ID（aoa_user表的user_id），新增时必填

    /** 年份 */
    private Integer year;                                                       // year: 工资所属年份（如2026），必填

    /** 月份 */
    private Integer month;                                                      // month: 工资所属月份（1-12），必填

    /** 薪酬项目明细 */
    private List<Item> items;                                                   // items: 工资条的所有薪酬明细项列表（应发项+应扣项都在这里）

    /* ====== 内部类：工资条明细项DTO ====== */
    /* ====== Item: 内部静态类，表示单条工资明细项的数据结构 ====== */
    @Data                                                                      // @Data: Lombok注解，为内部类Item的所有字段也自动生成getter/setter
    public static class Item {                                                  // public static class: 公开静态内部类，不依赖外部DTO实例，可直接new PayslipDTO.Item()
        private Long itemId;                                                   // itemId: 明细项ID（编辑明细时传已有ID，新增明细传null）
        private String itemName;                                                // itemName: 工资项目名称（如"基本工资""项目提成""社保个人"），必填
        private String itemCode;                                                // itemCode: 工资项目业务编码（可选，如BASIC_SALARY）
        private String itemType;                                                // itemType: 项目类型（EARN=应发项，DEDUCT=应扣项），必填
        private BigDecimal amount;                                              // amount: 该明细项的金额（BigDecimal类型，财务精度），必填
        private String remark;                                                  // remark: 备注说明（可选）
        private Integer sortOrder;                                              // sortOrder: 排序序号（可选，不传则保存时按items列表顺序自动填充1,2,3...）
    }
}