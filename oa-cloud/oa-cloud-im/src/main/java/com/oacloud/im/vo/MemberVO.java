package com.oacloud.im.vo;

import lombok.Data;

/**
 * 会话成员展示 VO：成员记录 + 用户表姓名/头像
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class MemberVO {
    /** 成员记录主键 */
    private Long memberId;
    /** 所属会话ID */
    private Long conversationId;
    /** 成员用户ID */
    private Long userId;
    /** 用户账号名 */
    private String userName;
    /** 用户真实姓名 */
    private String realName;
    /** 用户头像 */
    private String avatar;
    /** 成员显示名（入群时快照） */
    private String memberName;
    /** 成员角色：1 群主 / 0 普通成员 */
    private Integer role;
}
