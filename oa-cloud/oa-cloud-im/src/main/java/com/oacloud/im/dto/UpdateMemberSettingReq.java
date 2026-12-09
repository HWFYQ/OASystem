package com.oacloud.im.dto;

import lombok.Data;

/**
 * 更新会话成员设置请求 DTO（置顶/免打扰/通知开关，按成员维度独立生效）
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class UpdateMemberSettingReq {
    /** 是否置顶：1 置顶 / 0 取消（null 表示不修改该项） */
    private Integer isPinned;
    /** 是否免打扰（null 表示不修改该项） */
    private Integer isMuted;
    /** 是否开启通知（null 表示不修改该项） */
    private Integer isNotificationEnabled;
}
