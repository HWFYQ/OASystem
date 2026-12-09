package com.oacloud.common.result;

import java.io.Serializable;

/**
 * 统一响应结果封装 (显式 getter/setter)
 *
 * <p>所有微服务对前端的返回值统一使用该结构：HTTP 状态码恒为 200，
 * 成败由 code 字段区分（200 成功），前端按 code 统一处理提示信息。</p>
 *
 * @param <T> data 字段的实际业务数据类型
 */
// implements Serializable：实现序列化接口，R 对象可能经过 RPC/缓存传输，
// serialVersionUID 用于保证序列化版本兼容
public class R<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 响应码：200=成功，其余见 {@link ResultCode} 各业务码 */
    private Integer code;

    /** 响应消息 */
    private String msg;

    /** 响应数据  T:类型占位符，Map<String, Object>*/
    private T data;

    /** 时间戳 */
    private Long timestamp = System.currentTimeMillis();

    public R() {}

    public R(Integer code, String msg, T data) {
        this.code = code;
        this.msg = msg;
        this.data = data;
    }

    /** 成功且不带数据（data 为 null） */
    public static <T> R<T> ok() {
        return ok(null);
    }

    /** 成功并携带数据，code 固定取 ResultCode.SUCCESS */
    public static <T> R<T> ok(T data) {
        return new R<>(ResultCode.SUCCESS.getCode(), ResultCode.SUCCESS.getMsg(), data);
    }

    /** 成功并携带自定义提示消息与数据 */
    public static <T> R<T> ok(String msg, T data) {
        return new R<>(ResultCode.SUCCESS.getCode(), msg, data);
    }

    /** 失败，使用默认错误消息"操作失败" */
    public static <T> R<T> fail() {
        return fail(ResultCode.ERROR.getMsg());
    }

    /** 失败并携带自定义错误消息 */
    public static <T> R<T> fail(String msg) {
        return new R<>(ResultCode.ERROR.getCode(), msg, null);
    }

    /** 失败并指定业务错误码与消息 */
    public static <T> R<T> fail(Integer code, String msg) {
        return new R<>(code, msg, null);
    }

    /** 失败，直接复用 {@link ResultCode} 枚举中的码与消息 */
    public static <T> R<T> fail(ResultCode resultCode) {
        return new R<>(resultCode.getCode(), resultCode.getMsg(), null);
    }

    /** 判断本次响应是否成功（code == 200） */
    public boolean isSuccess() {
        return ResultCode.SUCCESS.getCode().equals(this.code);
    }

    // getter/setter
    public Integer getCode() { return code; }
    public void setCode(Integer code) { this.code = code; }
    public String getMsg() { return msg; }
    public void setMsg(String msg) { this.msg = msg; }
    public T getData() { return data; }
    public void setData(T data) { this.data = data; }
    public Long getTimestamp() { return timestamp; }
    public void setTimestamp(Long timestamp) { this.timestamp = timestamp; }
}
