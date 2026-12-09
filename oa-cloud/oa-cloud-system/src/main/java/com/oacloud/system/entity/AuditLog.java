package com.oacloud.system.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 审计日志实体 - 对应表 aoa_audit
 * 合并了 aoa_user_log(操作日志) + aoa_user_login_record(登录日志) 两张表
 *
 * audit_type 取值 (对应 AuditTypeEnum):
 *   LOGIN     - 登录日志
 *   OPERATION - 操作日志
 */
@Data
@TableName("aoa_audit")
public class AuditLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId("audit_id")
    private Long auditId;

    /** 审计类型: LOGIN / OPERATION */
    private String auditType;

    /** 操作用户ID */
    private Long userId;

    /** 操作用户名(冗余) */
    private String userName;

    /** 标题/操作描述 */
    private String title;

    /** 所属模块 */
    private String model;

    /** 请求URL */
    private String url;

    /** IP地址 */
    private String ip;

    /** 浏览器信息 */
    private String browser;

    /** 设备类型 */
    private String deviceType;

    /** 操作状态: 1成功 0失败 */
    private Integer status;

    /** 扩展信息 JSON (请求参数/返回结果等) */
    private String extra;

    /** 创建时间(操作发生时间) */
    private Date createTime;
}
