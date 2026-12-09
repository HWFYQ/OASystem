package com.oacloud.system.entity; // 实体类所在包：system模块的entity子包

import com.baomidou.mybatisplus.annotation.IdType;    // IdType: MyBatis-Plus主键生成策略枚举（AUTO数据库自增）
import com.baomidou.mybatisplus.annotation.TableId;  // @TableId: MyBatis-Plus注解，标记主键字段
import com.baomidou.mybatisplus.annotation.TableName; // @TableName: MyBatis-Plus注解，指定该实体类对应的数据表名
import lombok.Data;                                 // @Data: Lombok注解，自动生成getter/setter/toString/equals/hashCode/无参构造器

import java.io.Serializable;                        // Serializable: Java序列化接口，实体类实现它才能在网络传输/缓存中使用
import java.math.BigDecimal;                        // BigDecimal: Java高精度十进制数，税率和金额下限/上限都用它存

/**
 * 个税税率表（按月度应纳税所得额，超额累进）
 */
/* ====== 类注解 ====== */
@Data                                                                          // @Data: Lombok复合注解，为所有字段自动生成getter/setter等
@TableName("aoa_salary_tax_bracket")                                            // @TableName: 指定实体类对应的数据库表名 "aoa_salary_tax_bracket"
public class SalaryTaxBracket implements Serializable {                        // implements Serializable: 实现序列化接口

    private static final long serialVersionUID = 1L;                            // serialVersionUID: 序列化版本号

    /* ====== 主键 ====== */
    @TableId(value = "bracket_id", type = IdType.AUTO)                          // @TableId: 指定主键列名=bracket_id，生成策略=IdType.AUTO
    private Long bracketId;                                                      // bracketId: 税率档主键ID

    /* ====== 档位定义 ====== */
    /** 档位序号 */
    private Integer bracketOrder;                                                // bracketOrder: 档位序号（1=最低档，2=次低档...，结算时从小到大遍历找适用档）

    /** 下限（不含） */
    private BigDecimal minAmount;                                                // minAmount: 该档适用的应纳税所得额下限（不含），如3000表示超过3000元才进入此档

    /** 上限（含），NULL 为不封顶 */
    private BigDecimal maxAmount;                                                // maxAmount: 该档适用的应纳税所得额上限（含），最后一档存null表示"不封顶"

    /** 税率 */
    private BigDecimal rate;                                                     // rate: 该档适用的税率（如0.10表示10%）

    /** 速算扣除数 */
    private BigDecimal quickDeduction;                                           // quickDeduction: 速算扣除数，简化超额累进计算用（应纳税额=应纳税所得额×rate - quickDeduction）
}