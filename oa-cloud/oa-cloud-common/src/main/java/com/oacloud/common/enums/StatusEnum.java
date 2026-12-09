package com.oacloud.common.enums;

import java.io.Serializable;

/**
 * 通用状态枚举 (显式 getter/构造器)
 */
public enum StatusEnum implements Serializable {

    ENABLED(1, "启用"),
    DISABLED(0, "禁用"),
    DELETED(-1, "已删除");

    /** 状态码：1 启用 / 0 禁用 / -1 已删除（软删除标记） */
    private final Integer code;

    /** 状态中文说明 */
    private final String desc;

    StatusEnum(Integer code, String desc) {
        this.code = code;
        this.desc = desc;
    }

    public Integer getCode() {
        return code;
    }

    public String getDesc() {
        return desc;
    }
}
