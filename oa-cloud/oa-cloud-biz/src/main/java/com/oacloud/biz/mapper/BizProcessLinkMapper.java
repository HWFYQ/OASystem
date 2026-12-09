package com.oacloud.biz.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oacloud.biz.entity.BizProcessLink;

/**
 * 单据流程关联 Mapper
 *
 * <p>继承 MyBatis-Plus BaseMapper 获得通用单表 CRUD，
 * 单据与审批流程的绑定/反查都走本接口。</p>
 */
public interface BizProcessLinkMapper extends BaseMapper<BizProcessLink> {
}
