package com.oacloud.common.result;

/**
 * 响应状态码枚举 (显式 getter/构造器，兼容不启用 Lombok AnnotationProcessor 的场景)
 *
 * <p>定义全系统统一的业务码分段规则：2xx/4xx/5xx 对齐 HTTP 语义，
 * 1xxx 登录鉴权、2xxx 数据、3xxx 文件、4xxx 流程审批。</p>
 */
public enum ResultCode {

    SUCCESS(200, "操作成功"),
    ERROR(500, "操作失败"),

    // 客户端错误 4xx
    BAD_REQUEST(400, "请求参数错误"),
    UNAUTHORIZED(401, "未授权或登录已过期"),
    FORBIDDEN(403, "权限不足，禁止访问"),
    NOT_FOUND(404, "请求资源不存在"),
    METHOD_NOT_ALLOWED(405, "请求方法不允许"),

    // 服务端错误 5xx
    INTERNAL_SERVER_ERROR(500, "服务器内部错误"),
    SERVICE_UNAVAILABLE(503, "服务不可用"),

    // 业务错误 1xxx（登录与鉴权域）
    LOGIN_ERROR(1001, "用户名或密码错误"),
    USER_DISABLED(1002, "账号已被禁用"),
    USER_NOT_FOUND(1003, "用户不存在"),
    USER_ALREADY_EXISTS(1004, "用户已存在"),
    TOKEN_INVALID(1005, "Token无效或已过期"),
    TOKEN_MISSING(1006, "缺少Token"),
    CAPTCHA_ERROR(1007, "验证码错误"),

    // 数据错误 2xxx
    DATA_NOT_FOUND(2001, "数据不存在"),
    DATA_ALREADY_EXISTS(2002, "数据已存在"),
    DATA_IN_USE(2003, "数据被引用，无法删除"),

    // 文件错误 3xxx
    FILE_UPLOAD_ERROR(3001, "文件上传失败"),
    FILE_DOWNLOAD_ERROR(3002, "文件下载失败"),
    FILE_NOT_FOUND(3003, "文件不存在"),
    FILE_SIZE_EXCEEDED(3004, "文件大小超过限制"),

    // 流程错误 4xxx
    PROCESS_NOT_FOUND(4001, "流程不存在"),
    PROCESS_STATUS_ERROR(4002, "流程状态错误"),
    NO_PERMISSION_APPROVE(4003, "无审批权限");

    /** 业务状态码 */
    private final Integer code;

    /** 状态码对应的默认提示消息 */
    private final String msg;

    /** 枚举构造器：code 与 msg 一一对应，不可再改 */
    ResultCode(Integer code, String msg) {
        this.code = code;
        this.msg = msg;
    }

    public Integer getCode() {
        return code;
    }

    public String getMsg() {
        return msg;
    }
}
