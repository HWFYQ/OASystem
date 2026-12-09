package com.oacloud.system.mapper; // Mapper接口所在包：system模块的mapper子包

import com.baomidou.mybatisplus.core.mapper.BaseMapper; // BaseMapper<T>: MyBatis-Plus通用Mapper接口，内置CRUD方法（insert/deleteById/updateById/selectById/selectList/selectPage等）
import com.oacloud.system.entity.SalaryProfile;        // SalaryProfile: 员工薪酬档案实体类，BaseMapper泛型参数指定操作类型
import org.apache.ibatis.annotations.Mapper;            // @Mapper: MyBatis注解，标记该接口为Mapper

/**
 * 员工薪酬档案 Mapper
 */
@Mapper                                                                      // @Mapper: 把该接口注册为MyBatis的Mapper Bean
public interface SalaryProfileMapper extends BaseMapper<SalaryProfile> {         // extends BaseMapper<SalaryProfile>: 继承后自动拥有对aoa_salary_profile表的CRUD能力
                                                                              // 泛型参数<SalaryProfile>: 指定操作的实体类，MyBatis-Plus据此推断表名和字段映射
}