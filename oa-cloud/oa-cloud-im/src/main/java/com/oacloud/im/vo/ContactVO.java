package com.oacloud.im.vo;

import lombok.Data;

/**
 * IM 联系人 VO（BeanPropertyRowMapper 按 SQL 列别名自动装配）
 */
// @Data：Lombok 自动生成 getter/setter 等
@Data
public class ContactVO {
    /** 用户ID */
    private Long userId;
    /** 账号名 */
    private String userName;
    /** 真实姓名 */
    private String realName;
    /** 头像 URL */
    private String avatar;
    /** 在职状态：1 在职可用 / 0 账号已过期 */
    private Integer status;
    /** 所属部门ID */
    private Long deptId;
    /** 所属部门名 */
    private String deptName;
    /** 座机号 */
    private String userTel;
    /** 手机号 */
    private String userMobile;
}
