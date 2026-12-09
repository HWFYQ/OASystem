package com.oacloud.address.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.address.entity.Company;
import org.apache.ibatis.annotations.Mapper;

/**
 * 通讯录公司 Mapper - 对齐 aoa_company
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD。</p>
 */
// @Mapper：标记 MyBatis 映射接口
@Mapper
public interface CompanyMapper extends BaseMapper<Company> {
}
