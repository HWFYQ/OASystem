package com.oacloud.common.enums;

import java.io.Serializable;

/**
 * 内容类型通用枚举
 * 用于区分内容关联的业务模块类型
 */
public enum ContentType implements Serializable {

    MAIL("MAIL", "邮件"),
    NOTICE("NOTICE", "公告"),
    DISCUSS("DISCUSS", "讨论"),
    NOTE("NOTE", "笔记"),
    NOTEPAPER("NOTEPAPER", "便签"),
    SCHEDULE("SCHEDULE", "日程"),
    PLAN("PLAN", "计划"),
    REPLY("REPLY", "回复"),
    COMMENT("COMMENT", "评论"),
    POLL_TITLE("POLL_TITLE", "投票");

    /** 类型码，写入通用关联表/附件表的 content_type 字段 */
    private final String code;

    /** 类型中文说明 */
    private final String desc;

    ContentType(String code, String desc) {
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
