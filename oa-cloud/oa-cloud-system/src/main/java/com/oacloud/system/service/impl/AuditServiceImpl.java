package com.oacloud.system.service.impl;

import cn.hutool.core.date.DateUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oacloud.common.exception.BusinessException;
import com.oacloud.common.enums.AuditTypeEnum;
import com.oacloud.common.result.PageResult;
import com.oacloud.system.dto.AuditQuery;
import com.oacloud.system.entity.AuditLog;
import com.oacloud.system.mapper.AuditMapper;
import com.oacloud.system.service.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 审计日志服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditServiceImpl implements AuditService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_EXPORT_ROWS = 10_000;
    private static final Set<String> AUDIT_TYPES = Set.of("LOGIN", "OPERATION");
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AuditMapper auditMapper;

    @Override
    public PageResult<Map<String, Object>> getAuditPage(long current, long size, AuditQuery query) {
        long normalizedCurrent = Math.max(current, 1);
        long normalizedSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        var result = auditMapper.selectAuditPage(new Page<AuditLog>(normalizedCurrent, normalizedSize), normalize(query));
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public Map<String, Object> getOverview(AuditQuery query) {
        Map<String, Object> stored = auditMapper.selectAuditOverview(normalize(query));
        Map<String, Object> result = stored == null ? new LinkedHashMap<>() : new LinkedHashMap<>(stored);
        long total = number(result.get("total"));
        long success = number(result.get("successCount"));
        result.put("total", total);
        result.put("successCount", success);
        result.put("failureCount", number(result.get("failureCount")));
        result.put("loginCount", number(result.get("loginCount")));
        result.put("operationCount", number(result.get("operationCount")));
        result.put("todayCount", number(result.get("todayCount")));
        result.put("userCount", number(result.get("userCount")));
        result.put("successRate", total == 0 ? 0 : Math.round(success * 1000.0 / total) / 10.0);
        return result;
    }

    @Override
    public Map<String, Object> getDetail(Long auditId) {
        if (auditId == null || auditId <= 0) throw new BusinessException("审计日志 ID 无效");
        Map<String, Object> detail = auditMapper.selectAuditDetail(auditId);
        if (detail == null || detail.isEmpty()) throw new BusinessException("审计日志不存在");
        return detail;
    }

    @Override
    public List<String> getModels() {
        return auditMapper.selectAuditModels();
    }

    @Override
    public byte[] exportCsv(AuditQuery query) {
        List<Map<String, Object>> rows = auditMapper.selectAuditExport(normalize(query), MAX_EXPORT_ROWS + 1);
        if (rows.size() > MAX_EXPORT_ROWS) {
            throw new BusinessException("导出结果超过 10000 条，请缩小筛选范围后重试");
        }
        StringBuilder csv = new StringBuilder("\uFEFF日志ID,发生时间,类型,结果,用户ID,用户名,真实姓名,部门,操作内容,模块,请求地址,IP地址,浏览器,设备,扩展信息\r\n");
        for (Map<String, Object> row : rows) {
            appendRow(csv,
                    row.get("auditId"), formatTime(row.get("createTime")), typeName(row.get("auditType")),
                    number(row.get("status")) == 1 ? "成功" : "失败", row.get("userId"), row.get("userName"),
                    row.get("userRealname"), row.get("deptName"), row.get("title"), row.get("model"),
                    row.get("url"), row.get("ip"), row.get("browser"), row.get("deviceType"), row.get("extra"));
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private AuditQuery normalize(AuditQuery query) {
        if (query == null) return new AuditQuery(null, null, null, null, null, null, null);
        Long userId = query.userId();
        if (userId != null && userId <= 0) throw new BusinessException("用户 ID 必须大于 0");
        String type = trim(query.auditType());
        if (type != null) {
            type = type.toUpperCase(Locale.ROOT);
            if (!AUDIT_TYPES.contains(type)) throw new BusinessException("审计类型无效");
        }
        Integer status = query.status();
        if (status != null && status != 0 && status != 1) throw new BusinessException("操作结果无效");
        String model = limited(trim(query.model()), 100, "模块名称不能超过 100 个字符");
        String keyword = limited(trim(query.keyword()), 100, "搜索关键词不能超过 100 个字符");
        if (query.startTime() != null && query.endTime() != null) {
            if (query.endTime().isBefore(query.startTime())) throw new BusinessException("结束时间不能早于开始时间");
            if (Duration.between(query.startTime(), query.endTime()).toDays() > 366) {
                throw new BusinessException("单次查询时间范围不能超过 366 天");
            }
        }
        return new AuditQuery(userId, type, status, model, keyword, query.startTime(), query.endTime());
    }

    private void appendRow(StringBuilder target, Object... values) {
        for (int index = 0; index < values.length; index++) {
            if (index > 0) target.append(',');
            target.append(csvCell(values[index]));
        }
        target.append("\r\n");
    }

    private String csvCell(Object value) {
        String text = value == null ? "" : String.valueOf(value);
        if (!text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0) text = "'" + text;
        return '"' + text.replace("\"", "\"\"") + '"';
    }

    private String formatTime(Object value) {
        if (value instanceof Timestamp timestamp) return timestamp.toLocalDateTime().format(DATE_TIME_FORMATTER);
        if (value instanceof LocalDateTime dateTime) return dateTime.format(DATE_TIME_FORMATTER);
        if (value instanceof Date date) return DATE_TIME_FORMATTER.format(date.toInstant().atZone(java.time.ZoneId.systemDefault()));
        return value == null ? "" : String.valueOf(value);
    }

    private String typeName(Object value) {
        return "LOGIN".equals(String.valueOf(value)) ? "登录日志" : "操作日志";
    }

    private long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String limited(String value, int max, String message) {
        if (value != null && value.length() > max) throw new BusinessException(message);
        return value;
    }

    @Override
    public boolean addAudit(AuditLog auditLog) {
        if (auditLog.getCreateTime() == null) {
            auditLog.setCreateTime(new Date());
        }
        return auditMapper.insert(auditLog) > 0;
    }

    @Override
    public boolean logOperation(Long userId, String userName, String title, String model,
                                String url, String ip, String browser, String deviceType,
                                Integer status, String extra) {
        try {
            AuditLog audit = new AuditLog();
            audit.setAuditType(AuditTypeEnum.OPERATION.getCode());
            audit.setUserId(userId);
            audit.setUserName(userName);
            audit.setTitle(title);
            audit.setModel(model);
            audit.setUrl(url);
            audit.setIp(ip);
            audit.setBrowser(browser);
            audit.setDeviceType(deviceType);
            audit.setStatus(status == null ? 1 : status);
            audit.setExtra(extra);
            audit.setCreateTime(DateUtil.date());
            return auditMapper.insert(audit) > 0;
        } catch (Exception e) {
            log.warn("保存操作审计日志失败", e);
            return false;
        }
    }

    @Override
    public boolean logLogin(Long userId, String userName, String ip, String browser,
                            String deviceType, Integer status) {
        try {
            AuditLog audit = new AuditLog();
            audit.setAuditType(AuditTypeEnum.LOGIN.getCode());
            audit.setUserId(userId);
            audit.setUserName(userName);
            audit.setTitle(status != null && status == 1 ? "登录成功" : "登录失败");
            audit.setModel("system");
            audit.setUrl("/api/user/login");
            audit.setIp(ip);
            audit.setBrowser(browser);
            audit.setDeviceType(deviceType);
            audit.setStatus(status == null ? 1 : status);
            audit.setCreateTime(DateUtil.date());
            return auditMapper.insert(audit) > 0;
        } catch (Exception e) {
            log.warn("保存登录审计日志失败", e);
            return false;
        }
    }
}
