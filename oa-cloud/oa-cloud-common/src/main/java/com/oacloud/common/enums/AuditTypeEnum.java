package com.oacloud.common.enums;

import java.io.Serializable;

/**
 * 审计日志类型枚举
 * 对应 aoa_audit.audit_type 字段
 */
public enum AuditTypeEnum implements Serializable {

    LOGIN("LOGIN", "登录日志"),
    OPERATION("OPERATION", "操作日志");

    /** 存入 aoa_audit.audit_type 的类型码 */
    private final String code;

    /** 类型的中文说明 */
    private final String desc;

    AuditTypeEnum(String code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public String getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }
}
