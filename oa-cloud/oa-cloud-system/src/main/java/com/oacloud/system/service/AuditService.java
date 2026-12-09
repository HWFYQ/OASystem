package com.oacloud.system.service;

import com.oacloud.common.result.PageResult;
import com.oacloud.system.dto.AuditQuery;
import com.oacloud.system.entity.AuditLog;

import java.util.List;
import java.util.Map;

/**
 * 审计日志服务 - 合并登录日志 + 操作日志
 */
public interface AuditService {

    /**
     * 分页查询审计日志
     */
    PageResult<Map<String, Object>> getAuditPage(long current, long size, AuditQuery query);

    Map<String, Object> getOverview(AuditQuery query);

    Map<String, Object> getDetail(Long auditId);

    List<String> getModels();

    byte[] exportCsv(AuditQuery query);

    /**
     * 记录一条审计日志
     */
    boolean addAudit(AuditLog auditLog);

    /**
     * 便捷方法: 记录操作日志
     */
    boolean logOperation(Long userId, String userName, String title, String model,
                         String url, String ip, String browser, String deviceType,
                         Integer status, String extra);

    /**
     * 便捷方法: 记录登录日志
     */
    boolean logLogin(Long userId, String userName, String ip, String browser,
                     String deviceType, Integer status);
}
