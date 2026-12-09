package com.oacloud.mail.service;

import lombok.Data;

/**
 * 单次 IMAP 拉取结果，供定时任务日志与手动收取接口返回。
 */
@Data
public class ReceiveResult {

    /** 拉取归属的用户ID */
    private Long userId;

    /** 拉取的邮箱账号ID */
    private Long accountId;

    /** 收取的邮箱地址 */
    private String email;

    /** 本次拉取是否成功 */
    private boolean success;

    /** 本次扫描到的邮件数（含已存在被跳过的） */
    private int scanned;

    /** 本次新增入库的邮件数 */
    private int fetched;

    /** 结果说明（失败原因等） */
    private String message;
}
