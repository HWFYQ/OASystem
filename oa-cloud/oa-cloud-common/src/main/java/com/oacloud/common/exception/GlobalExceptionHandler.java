package com.oacloud.common.exception;

import com.oacloud.common.result.R;
import com.oacloud.common.result.ResultCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

/**
 * 全局异常处理器 (显式 Logger 声明)
 *
 * <p>集中兜底所有 Controller 抛出的异常，统一转成 R{code, msg} 结构，
 * 保证前端拿到的永远是规范的 JSON 而不是堆栈页。</p>
 */
// @RestControllerAdvice：全局控制器增强 = @ControllerAdvice + @ResponseBody，
//   拦截所有 @RestController 抛出的异常并把返回值直接序列化为 JSON
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 处理业务异常：Service 层主动抛出的 {@link BusinessException}，
     * 只记 warn 日志（属于预期内错误），错误码与消息原样透传给前端。
     */
    // @ExceptionHandler：指定本方法处理哪类异常，优先级高于下面的兜底 Exception 处理器
    @ExceptionHandler(BusinessException.class)
    public R<Void> handleBusinessException(BusinessException e) {
        log.warn("业务异常: {}", e.getMessage());
        return R.fail(e.getCode(), e.getMessage());
    }

    /**
     * 处理参数校验异常 - @Valid @RequestBody
     * （请求体 JSON 校验失败，把所有字段错误消息拼接后返回）
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public R<Void> handleMethodArgumentNotValidException(MethodArgumentNotValidException e) {
        // 用 Stream 把每个字段校验失败的默认消息收集起来，用 "; " 拼接
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        log.warn("参数校验异常: {}", msg);
        return R.fail(ResultCode.BAD_REQUEST.getCode(), msg);
    }

    /**
     * 处理参数绑定异常 - @Valid @ModelAttribute
     * （表单/查询参数对象校验失败，处理方式同上）
     */
    @ExceptionHandler(BindException.class)
    public R<Void> handleBindException(BindException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("; "));
        log.warn("参数绑定异常: {}", msg);
        return R.fail(ResultCode.BAD_REQUEST.getCode(), msg);
    }

    /**
     * 处理约束违反异常 - @Validated @RequestParam
     * （方法参数上的 @NotNull/@Size 等约束未满足）
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public R<Void> handleConstraintViolationException(ConstraintViolationException e) {
        String msg = e.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .collect(Collectors.joining("; "));
        log.warn("约束违反异常: {}", msg);
        return R.fail(ResultCode.BAD_REQUEST.getCode(), msg);
    }

    /**
     * 处理缺少请求参数异常
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public R<Void> handleMissingServletRequestParameterException(MissingServletRequestParameterException e) {
        log.warn("缺少请求参数: {}", e.getParameterName());
        return R.fail(ResultCode.BAD_REQUEST.getCode(), "缺少必要参数: " + e.getParameterName());
    }

    /**
     * 处理参数类型不匹配异常
     * （如路径参数传了字母但方法签名是 Long）
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public R<Void> handleMethodArgumentTypeMismatchException(MethodArgumentTypeMismatchException e) {
        log.warn("参数类型不匹配: {}", e.getName());
        return R.fail(ResultCode.BAD_REQUEST.getCode(), "参数类型错误: " + e.getName());
    }

    /**
     * 处理其他所有异常 (开发阶段附带异常详情, 便于前端/联调时直接看到根因)
     *
     * 注意：oa-cloud-common 不能依赖 spring-webmvc，因此下面用异常全限定名判断，
     * 避免直接 import spring-webmvc 中的 NoHandlerFoundException / NoResourceFoundException。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<R<Void>> handleException(Exception e) {
        // 通过异常类的全限定名字符串判断是否为"接口不存在"类异常
        String cls = e.getClass().getName();
        boolean isNotFound = "org.springframework.web.servlet.NoHandlerFoundException".equals(cls)
                || "org.springframework.web.servlet.resource.NoResourceFoundException".equals(cls);

        // 404 单独处理，避免被包装成 500，同时让前端拿到真正的 404 状态
        if (isNotFound) {
            String req = currentRequest();
            log.warn("接口不存在: {} -> {}", req, e.getMessage());
            // ResponseEntity 允许自定义 HTTP 状态码：这里返回真正的 404
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(R.fail(ResultCode.NOT_FOUND.getCode(), "接口不存在 - " + req));
        }

        // 其余异常按 500 记 error 日志（带完整堆栈），HTTP 仍返回 200，错误信息放响应体
        log.error("系统异常: {} ", currentRequest(), e);
        String detail = e.getMessage() == null ? e.getClass().getSimpleName()
                : e.getClass().getSimpleName() + ": " + e.getMessage();
        return ResponseEntity.status(HttpStatus.OK)
                .body(R.fail(ResultCode.INTERNAL_SERVER_ERROR.getCode(), "服务器内部错误 - " + detail));
    }

    /** 打印当前请求方法与 URI，便于从日志一眼看出是哪个地址 404/500 */
    private String currentRequest() {
        try {
            // RequestContextHolder：从 ThreadLocal 取出当前请求的上下文（仅 Servlet 线程可用）
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs == null) return "unknown";
            HttpServletRequest request = attrs.getRequest();
            String qs = request.getQueryString();
            // 拼成 "GET /api/xxx?a=1" 这种可读形式
            return request.getMethod() + " " + request.getRequestURI() + (qs == null ? "" : "?" + qs);
        } catch (Exception ignore) {
            return "unknown";
        }
    }
}
