package com.oacloud.system.audit;

import cn.hutool.json.JSONUtil;
import com.oacloud.common.result.R;
import com.oacloud.system.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Records authenticated mutations handled by the system service. */
@Aspect
@Component
@RequiredArgsConstructor
public class SystemOperationAuditAspect {

    private final AuditService auditService;
    private final AuditClientInfoResolver clientInfoResolver;

    @Around("@annotation(org.springframework.web.bind.annotation.PostMapping) || " +
            "@annotation(org.springframework.web.bind.annotation.PutMapping) || " +
            "@annotation(org.springframework.web.bind.annotation.DeleteMapping) || " +
            "@annotation(org.springframework.web.bind.annotation.PatchMapping)")
    public Object record(ProceedingJoinPoint joinPoint) throws Throwable {
        HttpServletRequest request = currentRequest();
        if (request == null || isDedicatedAuditFlow(request.getRequestURI())) return joinPoint.proceed();
        Long userId = userId(request.getHeader("X-User-Id"));
        if (userId == null) return joinPoint.proceed();

        long startedAt = System.nanoTime();
        int status = 1;
        Integer responseCode = null;
        try {
            Object result = joinPoint.proceed();
            if (result instanceof R<?> response) {
                responseCode = response.getCode();
                status = response.isSuccess() ? 1 : 0;
            }
            return result;
        } catch (Throwable throwable) {
            status = 0;
            throw throwable;
        } finally {
            AuditClientInfo client = clientInfoResolver.resolve(request);
            long durationMs = (System.nanoTime() - startedAt) / 1_000_000;
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("method", request.getMethod());
            extra.put("durationMs", durationMs);
            if (responseCode != null) extra.put("responseCode", responseCode);
            String uri = request.getRequestURI();
            auditService.logOperation(userId, userName(request), title(request.getMethod(), uri), module(uri),
                    uri, client.ip(), client.browser(), client.deviceType(), status, JSONUtil.toJsonStr(extra));
        }
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }

    private boolean isDedicatedAuditFlow(String uri) {
        return uri != null && (uri.endsWith("/login") || uri.contains("/permission/test/"));
    }

    private Long userId(String value) {
        try { return value == null || value.isBlank() ? null : Long.valueOf(value); }
        catch (NumberFormatException ignored) { return null; }
    }

    private String userName(HttpServletRequest request) {
        String value = request.getHeader("X-User-Name");
        if (value == null || value.isBlank()) return null;
        try { return URLDecoder.decode(value, StandardCharsets.UTF_8); }
        catch (IllegalArgumentException ignored) { return value; }
    }

    private String module(String uri) {
        if (uri == null) return "system";
        if (uri.contains("/registration/")) return "registration";
        if (uri.contains("/employee")) return "employee";
        if (uri.contains("/permission")) return "permission";
        if (uri.contains("/role")) return "role";
        if (uri.contains("/menu")) return "menu";
        if (uri.contains("/setting")) return "setting";
        if (uri.contains("/dept")) return "dept";
        if (uri.contains("/dict")) return "dict";
        if (uri.contains("/user")) return "user";
        return "system";
    }

    private String title(String method, String uri) {
        String model = module(uri);
        if ("registration".equals(model)) return "审核注册申请";
        if ("employee".equals(model) && uri.contains("/import")) return "导入员工信息";
        if ("employee".equals(model) && uri.contains("/review")) return "审核员工信息";
        if ("setting".equals(model)) return "修改系统设置";
        if ("permission".equals(model) || ("role".equals(model) && uri.contains("/powers"))) return "修改角色权限";
        String action = switch (method) {
            case "POST" -> "新增";
            case "PUT", "PATCH" -> "修改";
            case "DELETE" -> "删除";
            default -> "操作";
        };
        Map<String, String> names = Map.of(
                "employee", "员工信息", "role", "角色", "menu", "菜单", "dept", "部门",
                "dict", "字典", "user", "用户", "system", "系统数据");
        return action + names.getOrDefault(model, "系统数据");
    }
}
