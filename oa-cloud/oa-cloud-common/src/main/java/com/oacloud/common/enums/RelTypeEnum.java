package com.oacloud.common.enums;

import java.io.Serializable;

/**
 * 关联类型枚举
 * 用于中间表 / 通用关联表的 rel_type 字段，区分关联关系
 */
public enum RelTypeEnum implements Serializable {

    SCHEDULE_USER("SCHEDULE_USER", "日程-用户"),
    TASK_USER("TASK_USER", "任务-用户"),
    NOTICE_USER("NOTICE_USER", "公告-用户"),
    MAIL_RECIVER("MAIL_RECIVER", "邮件-接收人"),
    MAIL_SENDER("MAIL_SENDER", "邮件-发件人"),
    CONTACT_SHARE("CONTACT_SHARE", "通讯录-共享"),
    NOTE_SHARE("NOTE_SHARE", "笔记-共享"),
    LOVE_DISCUSS("LOVE_DISCUSS", "点赞-讨论"),
    LOVE_REPLY("LOVE_REPLY", "点赞-回复"),
    VOTE_USER("VOTE_USER", "投票-用户"),
    PROCESS_REVIEW("PROCESS_REVIEW", "流程-审批人");

    /** 关联关系码，写入通用关联表的 rel_type 字段 */
    private final String code;

    /** 关联关系中文说明 */
    private final String desc;

    RelTypeEnum(String code, String desc) {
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
