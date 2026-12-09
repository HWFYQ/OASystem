package com.oacloud.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.system.dto.AuditQuery;
import com.oacloud.system.entity.AuditLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/**
 * 审计日志 Mapper - 对应 aoa_audit
 * 合并 aoa_user_log + aoa_user_login_record
 */
@Mapper
public interface AuditMapper extends BaseMapper<AuditLog> {

    /**
     * 分页查询审计日志 (含用户真实姓名)
     */
    IPage<Map<String, Object>> selectAuditPage(Page<AuditLog> page,
                                               @Param("query") AuditQuery query);

    Map<String, Object> selectAuditDetail(@Param("auditId") Long auditId);

    Map<String, Object> selectAuditOverview(@Param("query") AuditQuery query);

    List<String> selectAuditModels();

    List<Map<String, Object>> selectAuditExport(@Param("query") AuditQuery query,
                                                 @Param("limit") int limit);
}
