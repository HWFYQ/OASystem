package com.oacloud.system.mapper; // Mapper接口所在包：system模块的mapper子包

import com.baomidou.mybatisplus.core.mapper.BaseMapper; // BaseMapper<T>: MyBatis-Plus通用Mapper接口，内置CRUD方法（insert/deleteById/updateById/selectById/selectList等）
import com.oacloud.system.entity.SalaryTaxBracket;     // SalaryTaxBracket: 个税税率表实体类，BaseMapper泛型参数指定操作类型
import org.apache.ibatis.annotations.Mapper;            // @Mapper: MyBatis注解，标记该接口为Mapper

/**
 * 个税税率表 Mapper
 */
@Mapper                                                                      // @Mapper: 把该接口注册为MyBatis的Mapper Bean
public interface SalaryTaxBracketMapper extends BaseMapper<SalaryTaxBracket> {  // extends BaseMapper<SalaryTaxBracket>: 继承后自动拥有对aoa_salary_tax_bracket表的CRUD能力
                                                                              // 泛型参数<SalaryTaxBracket>: 指定操作的实体类
}