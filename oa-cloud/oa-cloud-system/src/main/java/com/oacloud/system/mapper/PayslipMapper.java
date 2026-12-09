package com.oacloud.system.mapper; // Mapper接口所在包：system模块的mapper子包

import com.baomidou.mybatisplus.core.mapper.BaseMapper; // BaseMapper<T>: MyBatis-Plus通用Mapper接口，内置CRUD方法（insert/deleteById/updateById/selectById等），extends它即可免写单表SQL
import com.oacloud.system.entity.Payslip;               // Payslip: 工资条主表实体类，BaseMapper泛型参数指定该Mapper操作的实体类型
import org.apache.ibatis.annotations.Mapper;            // @Mapper: MyBatis注解，标记该接口为Mapper，Spring Boot启动时自动扫描注册为Bean

/**
 * 工资条主表 Mapper
 */
/* ====== 接口注解 ====== */
@Mapper                                                                      // @Mapper: 把该接口注册为MyBatis的Mapper Bean（也可在启动类加@MapperScan批量扫描）
public interface PayslipMapper extends BaseMapper<Payslip> {                   // extends BaseMapper<Payslip>: 继承后自动拥有对aoa_payslip表的CRUD能力，无需手写XML
                                                                              // 泛型参数<Payslip>: 指定操作的实体类，MyBatis-Plus据此推断表名和字段映射
}