package com.oacloud.system.mapper; // Mapper接口所在包：system模块的mapper子包

import com.baomidou.mybatisplus.core.mapper.BaseMapper; // BaseMapper<T>: MyBatis-Plus通用Mapper接口，内置CRUD方法（insert/deleteById/updateById/selectById/selectList/selectPage等），extends即可免写单表SQL
import com.oacloud.system.entity.PayslipItem;           // PayslipItem: 工资条明细实体类，BaseMapper泛型参数指定该Mapper操作的实体类型
import org.apache.ibatis.annotations.Mapper;            // @Mapper: MyBatis注解，标记该接口为Mapper，Spring Boot启动时自动扫描注册为Bean

/**
 * 工资条明细 Mapper
 */
/* ====== 接口注解 ====== */
@Mapper                                                                      // @Mapper: 把该接口注册为MyBatis的Mapper Bean
public interface PayslipItemMapper extends BaseMapper<PayslipItem> {           // extends BaseMapper<PayslipItem>: 继承后自动拥有对aoa_payslip_item表的CRUD能力
                                                                              // 泛型参数<PayslipItem>: 指定操作的实体类，MyBatis-Plus据此推断表名和字段映射
}