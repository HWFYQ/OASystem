package com.oacloud.mail.entity;

import lombok.Data;

import java.io.Serializable;

/**
 * 邮箱账号 DTO - 兼容旧参数（实际存 aoa_user.settings.accounts JSON）
 */
@Data
public class Mailnumber implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 账号ID */
    private Long mailNumberId;

    /** 账号类型 */
    private Long mailNumberType;

    /** 账号邮箱地址 */
    private String mailNumberAccount;

    /** 账号密码/授权码（旧字段，外部 SMTP 优先用 smtpPwd） */
    private String mailNumberPwd;

    /** 启用状态 */
    private Long status;

    /** 归属用户ID */
    private Long mailUserId;

    /** 账号备注 */
    private String mailNumberDes;

    /** 是否默认账号：1 默认 */
    private Long isDefault;

    /** 0=公司邮箱（仅站内信）；1=外部 SMTP 账号，可投递到真实邮箱 */
    private Integer external;

    /** SMTP 服务器，如 smtp.qq.com */
    private String smtpHost;

    /** SMTP 端口，如 465 */
    private Integer smtpPort;

    /** 1=启用 SSL；0=禁用。465 用 true，587 用 false */
    private Integer smtpSsl;

    /** SMTP 授权码/密码（外部账号必填） */
    private String smtpPwd;

    /** IMAP 服务器，如 imap.qq.com */
    private String imapHost;

    /** IMAP 端口，如 993（SSL）/ 143（明文） */
    private Integer imapPort;

    /** 1=启用 SSL；0=禁用。993 用 1，143 用 0 */
    private Integer imapSsl;

    /** 1=开启定时收信（IMAP 拉取进收件箱）；0=不收信 */
    private Integer receiveEnabled;
}
