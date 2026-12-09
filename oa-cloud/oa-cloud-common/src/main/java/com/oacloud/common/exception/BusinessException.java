package com.oacloud.common.exception;

import com.oacloud.common.result.ResultCode;

import java.io.Serializable;

/**
 * 业务异常基类 (显式 getter)
 *
 * <p>Service 层遇到业务规则不满足时抛出（如"权限不足""数据已被引用"），
 * 由 {@link GlobalExceptionHandler} 统一捕获并转成 R{code, msg} 返回给前端。</p>
 *
 * <p>继承 RuntimeException（非受检异常）：业务异常属于编码期可知的错误，
 * 不强制要求每层方法都 throws 声明，避免异常声明污染接口签名。</p>
 */
public class BusinessException extends RuntimeException implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 业务错误码，对应 {@link ResultCode} 中定义的分段码，前端据此做差异化提示 */
    private final Integer code;

    /** 仅指定错误消息，code 使用默认的 500（操作失败） */
    public BusinessException(String message) {
        super(message);
        this.code = ResultCode.ERROR.getCode();
    }

    /** 指定业务码与消息 */
    public BusinessException(Integer code, String message) {
        super(message);
        this.code = code;
    }

    /** 直接复用 ResultCode 枚举的码与默认消息 */
    public BusinessException(ResultCode resultCode) {
        super(resultCode.getMsg());
        this.code = resultCode.getCode();
    }

    /** 使用 ResultCode 的码 + 自定义消息（覆盖枚举默认文案） */
    public BusinessException(ResultCode resultCode, String message) {
        super(message);
        this.code = resultCode.getCode();
    }

    public Integer getCode() {
        return code;
    }
}
